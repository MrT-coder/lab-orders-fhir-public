package com.jbmllnube.laborders.receiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The link URL comes from an untrusted QR: the download follows no redirects and is capped in size and time (S4). */
class HttpShlFileSourceTest {

  private HttpServer server;
  private final List<String> queries = new ArrayList<>();
  private final HttpShlFileSource source = new HttpShlFileSource(Duration.ofSeconds(2), 1_000);

  @BeforeEach
  void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/shl/ok", ex -> {
      queries.add(ex.getRequestURI().getRawQuery());
      byte[] body = "header..iv.cipher.tag".getBytes(StandardCharsets.US_ASCII);
      ex.getResponseHeaders().add("Content-Type", "application/jose");
      ex.sendResponseHeaders(200, body.length);
      ex.getResponseBody().write(body);
      ex.close();
    });
    server.createContext("/shl/gone", ex -> {
      ex.sendResponseHeaders(404, -1);
      ex.close();
    });
    server.createContext("/shl/redirect", ex -> {
      ex.getResponseHeaders().add("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/shl/ok");
      ex.sendResponseHeaders(302, -1);
      ex.close();
    });
    server.createContext("/shl/huge", ex -> {
      ex.sendResponseHeaders(200, 0);
      ex.getResponseBody().write(new byte[5_000]);
      ex.close();
    });
    server.createContext("/shl/slow", ex -> {
      try {
        Thread.sleep(5_000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      ex.close();
    });
    server.createContext("/shl/trickle", ex -> {
      ex.sendResponseHeaders(200, 1_000);
      try {
        for (int i = 0; i < 1_000; i++) {
          ex.getResponseBody().write('x');
          ex.getResponseBody().flush();
          Thread.sleep(1_000);
        }
      } catch (Exception e) {
        // client gave up
      }
      ex.close();
    });
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  @Test
  void downloadsTheFileNamingTheRecipient() {
    assertThat(source.download(url("/shl/ok"), "Laboratorio Quito & Co")).contains("header..iv.cipher.tag");
    assertThat(queries).containsExactly("recipient=Laboratorio+Quito+%26+Co");
  }

  @Test
  void keepsAnExistingQueryString() {
    source.download(url("/shl/ok?x=1"), "Lab");

    assertThat(queries).containsExactly("x=1&recipient=Lab");
  }

  @Test
  void missingFileIsEmpty() {
    assertThat(source.download(url("/shl/gone"), "Lab")).isEmpty();
  }

  @Test
  void doesNotFollowRedirects() {
    assertThatThrownBy(() -> source.download(url("/shl/redirect"), "Lab"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL server answered 302");
    assertThat(queries).isEmpty();
  }

  @Test
  void refusesAFileLargerThanTheCap() {
    assertThatThrownBy(() -> source.download(url("/shl/huge"), "Lab"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL file is larger than 1000 bytes");
  }

  @Test
  void givesUpOnASlowServer() {
    assertThatThrownBy(() -> source.download(url("/shl/slow"), "Lab"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL server unreachable");
  }

  // Verifier blocker 2: the time limit covers the whole download, not only the headers.
  @Test
  void givesUpOnABodyThatTrickles() {
    HttpShlFileSource quick = new HttpShlFileSource(Duration.ofSeconds(2), 1_000);

    assertTimeoutPreemptively(Duration.ofSeconds(8), () -> assertThatThrownBy(() -> quick.download(url("/shl/trickle"), "Lab"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL server unreachable"));
  }

  @Test
  void dropsAFragmentAndStillSendsTheRecipient() {
    source.download(url("/shl/ok#frag"), "Lab");

    assertThat(queries).containsExactly("recipient=Lab");
  }

  @Test
  void refusesSchemesOtherThanHttp() {
    assertThatThrownBy(() -> source.download(URI.create("file:///etc/passwd"), "Lab"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL URL must be http or https");
  }

  private URI url(String path) {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
  }
}
