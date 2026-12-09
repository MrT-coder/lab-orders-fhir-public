package com.jbmllnube.laborders.transactional;

import com.fasterxml.jackson.core.Base64Variants;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The FirmaSegura transactional signature API (https://firmaseguraec.com). Three calls: the current terms, the
 * registration of a request and the result of a request. The bearer token goes only to the two configured bases, the
 * client follows no redirect, every call has a timeout, and nothing here logs a body, a header or the token.
 *
 * <p>The result answer carries the identity photos and the selfie of the person. They are never read into memory: the
 * answer is streamed and only the certificate and its password are taken.
 */
public class FirmaSeguraTransactional implements TransactionalSignatureProvider {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final long MAX_SMALL_BODY = 2L * 1024 * 1024;
  private static final long MAX_RESULT_BODY = 48L * 1024 * 1024;
  private static final int MAX_PKCS12_BYTES = 256 * 1024;
  private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,39}");
  private static final String COLLECTOR = "/collector";
  private static final Pattern ERROR_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
  private static final String MANAGER = "/manager";

  private final HttpClient http;
  private final String collectorBase;
  private final String managerBase;
  private final String authorization;
  private final Duration timeout;

  /** The client the service uses: no redirects, so the token is never re-sent to another host. */
  public static HttpClient newHttpClient() {
    return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  /**
   * @param collectorBase where the terms and the registration live (no trailing slash needed)
   * @param managerBase where the result lives; may be the same as {@code collectorBase}
   */
  public FirmaSeguraTransactional(HttpClient http, URI collectorBase, URI managerBase, String token,
      Duration requestTimeout) {
    this.http = http;
    this.collectorBase = trimSlash(collectorBase.toString());
    this.managerBase = trimSlash(managerBase.toString());
    this.authorization = "Bearer " + token;
    this.timeout = requestTimeout;
  }

  @Override
  public Terms currentTerms() {
    // The public query by type answers without a token; the provider's token-protected terms path needs a
    // permission integrations may not be granted (seen live on 2026-12-08).
    Reply reply = send(HttpRequest.newBuilder(URI.create(collectorBase + "/gateway" + COLLECTOR
        + "/terms-and-conditions/by-type?type=TRANSACTIONAL_SIGNATURE")).GET(), MAX_SMALL_BODY, false);
    try (reply) {
      requireOk(reply);
      JsonNode body = JSON.readTree(reply.body());
      String id = text(body, "id");
      String content = text(body, "content");
      if (id == null || content == null) {
        throw new ProviderUnavailableException("The provider's terms answer is incomplete");
      }
      return new Terms(id, content);
    } catch (IOException e) {
      throw new ProviderUnavailableException("The provider's terms answer cannot be read", e);
    }
  }

  @Override
  public Registered register(RegistrationRequest request) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("referenceTransaction", request.referenceTransaction());
    body.put("identificationNumber", request.profile().identificationNumber());
    body.put("fingerCode", request.profile().fingerCode());
    body.put("email", request.profile().email());
    body.put("city", request.profile().city());
    body.put("address", request.profile().address());
    body.put("cellphoneNumber", request.profile().cellphoneNumber());
    body.put("termsAndConditionsId", request.termsId());
    body.put("validationLinkLifetime", Long.toString(Math.max(1, request.linkLifetime().toMinutes())));
    byte[] json;
    try {
      json = JSON.writeValueAsBytes(body);
    } catch (IOException e) {
      throw new IllegalStateException("Cannot encode the request", e);
    }
    Reply reply = send(HttpRequest.newBuilder(URI.create(collectorBase + COLLECTOR + "/transactional-signature/request"))
        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(json)), MAX_SMALL_BODY);
    try (reply) {
      int status = reply.status();
      if (status == 412) {
        throw new TermsNotAcceptedException();
      }
      if (status >= 400 && status < 500 && status != 401 && status != 403) {
        throw new ProviderRejectedException(offendingFields(reply));
      }
      requireOk(reply);
      JsonNode answer = JSON.readTree(reply.body());
      String requestId = text(answer, "transactionalSignatureRequestId");
      String link = text(answer, "validationLink");
      if (requestId == null || link == null || !isWebLink(link)) {
        throw new ProviderUnavailableException("The provider's registration answer is incomplete");
      }
      return new Registered(requestId, link);
    } catch (IOException e) {
      throw new ProviderUnavailableException("The provider's registration answer cannot be read", e);
    }
  }

  @Override
  public ResultOutcome result(String requestId) {
    try {
      return askResult(requestId);
    } catch (ProviderUnavailableException unavailable) {
      // The provider answers a request it ended in error (for example a failed civil registry check) with a generic
      // 500 to the result query; its validation status says why. Anything else stays a provider failure.
      ResultOutcome.ValidationFailed failed = failedValidation(requestId);
      if (failed != null) {
        return failed;
      }
      throw unavailable;
    }
  }

  private ResultOutcome askResult(String requestId) {
    Reply reply = send(HttpRequest.newBuilder(URI.create(managerBase + MANAGER
        + "/transactional-signature/result?transactionalSignatureRequestId="
        + URLEncoder.encode(requestId, StandardCharsets.UTF_8))).GET(), MAX_RESULT_BODY);
    try (reply) {
      switch (reply.status()) {
        case 200:
          return takeCertificate(reply);
        case 403:
          return forbidden(reply);
        case 404:
          return new ResultOutcome.Unknown();
        default:
          // 408, 409 and 429 are the provider's temporary refusals, not a verdict on the doctor's data.
          if (reply.status() >= 400 && reply.status() < 500 && reply.status() != 401 && reply.status() != 408
              && reply.status() != 409 && reply.status() != 429) {
            throw new ProviderRejectedException(List.of());
          }
          throw new ProviderUnavailableException("The provider answered " + reply.status() + " to a result request");
      }
    }
  }

  /**
   * Reads the provider's validation status of a request and answers a failed validation when the request ended in
   * error, null otherwise (including when the status cannot be read). The answer carries the person's data and the
   * liveness attempts: they are skipped unread; only the request state and the last error code are taken.
   */
  private ResultOutcome.ValidationFailed failedValidation(String requestId) {
    Reply reply;
    try {
      reply = send(HttpRequest.newBuilder(URI.create(managerBase + MANAGER
          + "/transactional-signature/validation-status?transactionalSignatureRequestId="
          + URLEncoder.encode(requestId, StandardCharsets.UTF_8))).GET(), MAX_RESULT_BODY);
    } catch (ProviderUnavailableException e) {
      return null;
    }
    try (reply; JsonParser parser = JSON.getFactory().createParser(reply.body())) {
      if (reply.status() != 200 || parser.nextToken() != JsonToken.START_OBJECT) {
        return null;
      }
      String state = null;
      String code = null;
      while (parser.nextToken() == JsonToken.FIELD_NAME) {
        String name = parser.currentName();
        JsonToken value = parser.nextToken();
        if ("request".equals(name) && value == JsonToken.START_OBJECT) {
          state = stringField(parser, "status");
        } else if ("trackingHistory".equals(name) && value == JsonToken.START_ARRAY) {
          while (parser.nextToken() == JsonToken.START_OBJECT) {
            String found = stringField(parser, "errorCode");
            if (found != null) {
              code = found;
            }
          }
        } else {
          parser.skipChildren();
        }
      }
      if (!"ERROR".equals(state)) {
        return null;
      }
      return new ResultOutcome.ValidationFailed(code != null && ERROR_CODE.matcher(code).matches() ? code : null);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  /** Reads the object the parser is in, keeping only one top-level text field; everything else is skipped unread. */
  private static String stringField(JsonParser parser, String wanted) throws IOException {
    String found = null;
    while (parser.nextToken() == JsonToken.FIELD_NAME) {
      String name = parser.currentName();
      JsonToken value = parser.nextToken();
      if (wanted.equals(name) && value == JsonToken.VALUE_STRING) {
        found = parser.getText();
      } else {
        parser.skipChildren();
      }
    }
    return found;
  }

  /**
   * The provider answers 403 for three different reasons and tells them apart only by the message: the doctor has not
   * opened the validation link yet, has not finished the validation yet (both mean "still waiting"), or the certificate
   * was already handed over. Any other 403 is not guessed at.
   */
  private static ResultOutcome forbidden(Reply reply) {
    String message = "";
    try {
      String found = text(JSON.readTree(reply.body()), "message");
      message = found == null ? "" : found.toLowerCase(Locale.ROOT);
    } catch (IOException e) {
      // an unreadable message is an unknown 403
    }
    if (message.contains("enviado") || message.contains("already sent")) {
      return new ResultOutcome.AlreadyCollected();
    }
    if (message.contains("procesad") || message.contains("not processed") || message.contains("inicializad")
        || message.contains("not initialized")) {
      return new ResultOutcome.NotReady();
    }
    throw new ProviderUnavailableException("The provider refused a result request for an unknown reason");
  }

  /** Streams the answer and keeps only the certificate and its password; photos and analysis are skipped unread. */
  private static ResultOutcome takeCertificate(Reply reply) {
    byte[] pkcs12 = null;
    char[] password = null;
    try (JsonParser parser = JSON.getFactory().createParser(reply.body())) {
      if (parser.nextToken() != JsonToken.START_OBJECT) {
        throw new ProviderUnavailableException("The provider's result answer is not an object");
      }
      while (parser.nextToken() == JsonToken.FIELD_NAME) {
        String name = parser.currentName();
        JsonToken value = parser.nextToken();
        if ("certificate".equals(name) && value == JsonToken.VALUE_STRING) {
          pkcs12 = parser.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS);
        } else if ("password".equals(name) && value == JsonToken.VALUE_STRING) {
          int length = parser.getTextLength();
          password = new char[length];
          System.arraycopy(parser.getTextCharacters(), parser.getTextOffset(), password, 0, length);
        } else {
          parser.skipChildren();
        }
        if (pkcs12 != null && password != null) {
          // The photos may follow and are never needed; reading on could exceed the body cap and lose the one-time
          // certificate.
          break;
        }
      }
    } catch (IOException | RuntimeException e) {
      clear(pkcs12, password);
      if (e instanceof ProviderUnavailableException unavailable) {
        throw unavailable;
      }
      throw new ProviderUnavailableException("The provider's result answer cannot be read");
    }
    if (pkcs12 == null || password == null || pkcs12.length == 0 || pkcs12.length > MAX_PKCS12_BYTES) {
      clear(pkcs12, password);
      throw new ProviderUnavailableException("The provider's result answer has no usable certificate");
    }
    return new ResultOutcome.Ready(pkcs12, password);
  }

  private static void clear(byte[] pkcs12, char[] password) {
    if (pkcs12 != null) {
      java.util.Arrays.fill(pkcs12, (byte) 0);
    }
    if (password != null) {
      java.util.Arrays.fill(password, '\0');
    }
  }

  /** Names of the fields a 400 answer points at, when it lists them; never their values or the provider's message. */
  private static List<String> offendingFields(Reply reply) {
    List<String> fields = new ArrayList<>();
    try {
      for (JsonNode error : JSON.readTree(reply.body()).path("errors")) {
        String field = text(error, "field");
        if (field != null && FIELD_NAME.matcher(field).matches() && !fields.contains(field)) {
          fields.add(field);
        }
      }
    } catch (IOException e) {
      // no field names: the doctor only learns that the data was refused
    }
    return fields;
  }

  private void requireOk(Reply reply) {
    if (reply.status() != 200) {
      // 401 and 403 mean our own credentials are not accepted: that is the integration's problem, not the doctor's.
      throw new ProviderUnavailableException("The provider answered " + reply.status());
    }
  }

  private Reply send(HttpRequest.Builder request, long maxBody) {
    return send(request, maxBody, true);
  }

  private Reply send(HttpRequest.Builder request, long maxBody, boolean withToken) {
    request.timeout(timeout).header("Accept", "application/json");
    if (withToken) {
      request.header("Authorization", authorization);
    }
    HttpRequest built = request.build();
    try {
      HttpResponse<InputStream> response = http.send(built, HttpResponse.BodyHandlers.ofInputStream());
      return new Reply(response.statusCode(), new BoundedStream(response.body(), maxBody));
    } catch (IOException e) {
      throw new ProviderUnavailableException("The provider cannot be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ProviderUnavailableException("The call to the provider was interrupted", e);
    }
  }

  private static boolean isWebLink(String link) {
    try {
      String scheme = URI.create(link).getScheme();
      return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node.path(field);
    return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
  }

  private static String trimSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private record Reply(int status, InputStream body) implements AutoCloseable {
    @Override
    public void close() {
      try {
        body.close();
      } catch (IOException e) {
        // nothing to release
      }
    }
  }

  /** Refuses to read past a limit, so a hostile or broken answer cannot fill the memory. */
  private static final class BoundedStream extends java.io.FilterInputStream {

    private long left;

    BoundedStream(InputStream in, long limit) {
      super(in);
      this.left = limit;
    }

    @Override
    public int read() throws IOException {
      int b = super.read();
      if (b >= 0 && --left < 0) {
        throw new IOException("The answer is too large");
      }
      return b;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      int n = super.read(buffer, offset, length);
      if (n > 0 && (left -= n) < 0) {
        throw new IOException("The answer is too large");
      }
      return n;
    }
  }
}
