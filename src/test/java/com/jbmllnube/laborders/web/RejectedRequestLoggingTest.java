package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.shl.ShlAccess;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Requests that Tomcat or Spring answer before the controller runs must still reach the access log (S6). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RejectedRequestLoggingTest {

  @LocalServerPort
  int port;

  @Autowired
  ShlAccessLog accessLog;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    String dir = Files.createTempDirectory("shl-rejected").toString();
    registry.add("laborders.shl.store-dir", () -> dir);
  }

  @Test
  void malformedEncodingRejectedByTomcatIsLogged() throws Exception {
    int before = accessLog.all().size();

    assertThat(rawGet("/shl/%ZZ?recipient=Lab")).startsWith("HTTP/1.1 400");

    List<ShlAccess> added = accessLog.all().subList(before, accessLog.all().size());
    assertThat(added).singleElement().satisfies(a -> {
      assertThat(a.id()).isEqualTo("%ZZ");
      assertThat(a.status()).isEqualTo(400);
    });
  }

  @Test
  void encodedSlashRejectedByTomcatIsLogged() throws Exception {
    int before = accessLog.all().size();

    assertThat(rawGet("/shl/..%2Fsecret?recipient=Lab")).startsWith("HTTP/1.1 400");

    assertThat(accessLog.all().subList(before, accessLog.all().size())).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(400));
  }

  @Test
  void methodNotAllowedIsLogged() throws Exception {
    int before = accessLog.all().size();

    assertThat(raw("POST", "/shl/" + "A".repeat(43) + "?recipient=Lab")).startsWith("HTTP/1.1 405");

    assertThat(accessLog.all().subList(before, accessLog.all().size())).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(405));
  }

  @Test
  void requestServedByTheControllerIsLoggedOnce() throws Exception {
    int before = accessLog.all().size();

    assertThat(rawGet("/shl/" + "A".repeat(43) + "?recipient=Lab")).startsWith("HTTP/1.1 404");

    assertThat(accessLog.all().subList(before, accessLog.all().size())).singleElement().satisfies(a -> {
      assertThat(a.recipient()).isEqualTo("Lab");
      assertThat(a.status()).isEqualTo(404);
    });
  }

  @Test
  void pathVariantsThatNormalizeUnderShlAreLogged() throws Exception {
    // Verifier probes (L7): Tomcat rejects these before Spring, and the raw URI does not start with /shl/.
    for (String target : new String[] {"/%73hl/%ZZ", "/shl;x=y/%ZZ", "/shl;x=y/a%2Fb", "//shl/%ZZ", "/./shl/%ZZ",
        "/x/../shl/%ZZ", "/shl%2Fa"}) {
      int before = accessLog.all().size();

      assertThat(rawGet(target + "?recipient=Lab")).as(target).startsWith("HTTP/1.1 400");

      assertThat(accessLog.all().subList(before, accessLog.all().size())).as(target).singleElement()
          .satisfies(a -> assertThat(a.status()).isEqualTo(400));
    }
  }

  @Test
  void requestToTheBarePrefixIsLogged() throws Exception {
    int before = accessLog.all().size();

    assertThat(raw("POST", "/shl?recipient=Lab")).startsWith("HTTP/1.1 404");

    assertThat(accessLog.all().subList(before, accessLog.all().size())).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(404));
  }

  @Test
  void requestsOutsideShlAreNotLogged() throws Exception {
    int before = accessLog.all().size();

    rawGet("/other/%ZZ");
    rawGet("/shlx/%ZZ");
    rawGet("/SHL/%ZZ");

    assertThat(accessLog.all()).hasSize(before);
  }

  private String rawGet(String target) throws Exception {
    return raw("GET", target);
  }

  // Raw socket: java.net.URI refuses malformed targets, and the point is to send them as an attacker would.
  private String raw(String method, String target) throws Exception {
    try (Socket socket = new Socket("localhost", port)) {
      OutputStream out = socket.getOutputStream();
      out.write((method + " " + target + " HTTP/1.1\r\nHost: localhost\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
          .getBytes(StandardCharsets.US_ASCII));
      out.flush();
      InputStream in = socket.getInputStream();
      String response = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
      // The access log is written after the response is committed; give Tomcat a moment to finish.
      Thread.sleep(200);
      return response;
    }
  }
}
