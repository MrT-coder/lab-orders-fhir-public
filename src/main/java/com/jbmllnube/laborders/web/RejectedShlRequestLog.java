package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.shl.ShlAccess;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayDeque;
import org.apache.catalina.AccessLog;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;

/**
 * Logs requests under {@code /shl/} that were answered before {@link ShlController} ran (S6): Tomcat's
 * 400 for malformed encoding or encoded slashes, Spring's 405, and similar. Tomcat calls access logs
 * even when it rejects a request before any servlet, which a servlet filter cannot see. Requests the
 * controller handled carry {@link #HANDLED} and are skipped, so each request is logged once.
 */
final class RejectedShlRequestLog extends ValveBase implements AccessLog {

  static final String HANDLED = RejectedShlRequestLog.class.getName() + ".handled";
  private static final String PREFIX = "/shl/";

  private final ShlAccessLog log;
  private final Clock clock;
  private boolean requestAttributesEnabled;

  RejectedShlRequestLog(ShlAccessLog log, Clock clock) {
    super(true);
    this.log = log;
    this.clock = clock;
  }

  @Override
  public void invoke(Request request, Response response) throws IOException, ServletException {
    getNext().invoke(request, response);
  }

  @Override
  public void log(Request request, Response response, long time) {
    String uri = request.getRequestURI();
    if (uri == null || request.getAttribute(HANDLED) != null || !isUnderShl(uri)) {
      return;
    }
    // Raw values are logged: the request may be malformed. The id is the raw remainder after /shl/, or
    // the whole raw path when only its normalized form is under /shl/.
    String id = uri.startsWith(PREFIX) ? uri.substring(PREFIX.length()) : uri;
    log.record(new ShlAccess(clock.instant(), id, recipient(request.getQueryString()), response.getStatus()));
  }

  /**
   * Whether the path, normalized the way a lenient server might read it, is {@code /shl} or under it:
   * percent-escapes decoded where valid, path parameters dropped, empty and {@code .} segments removed,
   * {@code ..} either resolved or kept. Case-sensitive, like the mapping. Prevents logging being skipped
   * by a variant such as {@code //shl/%ZZ} or {@code /%73hl/%ZZ} that Tomcat rejects before any servlet
   * runs. An audit log errs on logging too much: {@code /shl/..%2Fx} counts as under {@code /shl}.
   */
  static boolean isUnderShl(String rawPath) {
    return firstSegmentIsShl(rawPath, true) || firstSegmentIsShl(rawPath, false);
  }

  private static boolean firstSegmentIsShl(String rawPath, boolean resolveDotDot) {
    ArrayDeque<String> segments = new ArrayDeque<>();
    for (String segment : lenientDecode(rawPath).split("/")) {
      int params = segment.indexOf(';');
      String name = params >= 0 ? segment.substring(0, params) : segment;
      if (name.isEmpty() || name.equals(".")) {
        continue;
      }
      if (name.equals("..") && resolveDotDot) {
        segments.pollLast();
      } else {
        segments.addLast(name);
      }
    }
    return "shl".equals(segments.peekFirst());
  }

  private static String lenientDecode(String raw) {
    StringBuilder out = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c == '%' && i + 2 < raw.length()
          && Character.digit(raw.charAt(i + 1), 16) >= 0 && Character.digit(raw.charAt(i + 2), 16) >= 0) {
        out.append((char) Integer.parseInt(raw.substring(i + 1, i + 3), 16));
        i += 2;
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static String recipient(String query) {
    if (query == null) {
      return null;
    }
    for (String pair : query.split("&")) {
      if (pair.startsWith("recipient=")) {
        String value = pair.substring("recipient=".length());
        try {
          return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
          return value;
        }
      }
    }
    return null;
  }

  @Override
  public void setRequestAttributesEnabled(boolean requestAttributesEnabled) {
    this.requestAttributesEnabled = requestAttributesEnabled;
  }

  @Override
  public boolean getRequestAttributesEnabled() {
    return requestAttributesEnabled;
  }
}
