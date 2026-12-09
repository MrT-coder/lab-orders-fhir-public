package com.jbmllnube.laborders.receiver;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Downloads a {@code U}-flag file over HTTP. The URL comes from an untrusted QR, so the download only
 * speaks http(s), follows no redirects, and is bounded in size and in total time, headers and body (S4). It does not stop a link from
 * pointing at a host inside the lab's network (SSRF); that is named in the threat model.
 */
public final class HttpShlFileSource implements ShlFileSource {

  private static final ExecutorService READERS = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r, "shl-download");
    t.setDaemon(true);
    return t;
  });

  private final HttpClient client;
  private final Duration timeout;
  private final int maxBytes;

  public HttpShlFileSource(Duration timeout, int maxBytes) {
    this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(timeout).build();
    this.timeout = timeout;
    this.maxBytes = maxBytes;
  }

  @Override
  public Optional<String> download(URI url, String recipient) {
    if (!"http".equalsIgnoreCase(url.getScheme()) && !"https".equalsIgnoreCase(url.getScheme())) {
      throw new OrderRejectedException("SHL URL must be http or https");
    }
    String param = "recipient=" + URLEncoder.encode(recipient, StandardCharsets.UTF_8);
    // Built from the parts so a fragment in the link cannot swallow the recipient.
    String target = url.getScheme() + "://" + url.getRawAuthority() + (url.getRawPath() == null ? "" : url.getRawPath())
        + "?" + (url.getRawQuery() == null ? "" : url.getRawQuery() + "&") + param;
    HttpRequest request = HttpRequest.newBuilder(URI.create(target)).timeout(timeout).GET().build();
    // One deadline for headers and body: a server that trickles bytes cannot hold the request open.
    CompletableFuture<HttpResponse<InputStream>> sent = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
    CompletableFuture<Optional<String>> result = sent.thenApplyAsync(this::read, READERS);
    try {
      return result.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof OrderRejectedException rejected) {
        throw rejected;
      }
      throw new OrderRejectedException("SHL server unreachable");
    } catch (TimeoutException e) {
      sent.thenAccept(response -> closeQuietly(response.body()));
      sent.cancel(true);
      result.cancel(true);
      throw new OrderRejectedException("SHL server unreachable");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new OrderRejectedException("SHL server unreachable");
    }
  }

  private Optional<String> read(HttpResponse<InputStream> response) {
    try (InputStream body = response.body()) {
      if (response.statusCode() == 404) {
        return Optional.empty();
      }
      if (response.statusCode() != 200) {
        throw new OrderRejectedException("SHL server answered " + response.statusCode());
      }
      byte[] bytes = body.readNBytes(maxBytes + 1);
      if (bytes.length > maxBytes) {
        throw new OrderRejectedException("SHL file is larger than " + maxBytes + " bytes");
      }
      return Optional.of(new String(bytes, StandardCharsets.US_ASCII));
    } catch (IOException e) {
      throw new OrderRejectedException("SHL server unreachable");
    }
  }

  private static void closeQuietly(InputStream in) {
    try {
      in.close();
    } catch (IOException ignored) {
      // The download already failed; nothing more to do.
    }
  }
}
