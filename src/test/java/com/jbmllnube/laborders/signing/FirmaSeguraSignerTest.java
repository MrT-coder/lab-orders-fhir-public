package com.jbmllnube.laborders.signing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The FirmaSegura adapter against a local stub that answers like the documented API. No real calls. */
class FirmaSeguraSignerTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final SignerCredential CREDENTIAL =
      new SignerCredential(new byte[] {1, 2, 3, 4}, "s3cret-pass".toCharArray());

  private HttpServer server;
  private final AtomicReference<String> path = new AtomicReference<>();
  private final AtomicReference<String> contentType = new AtomicReference<>();
  private final AtomicReference<JsonNode> body = new AtomicReference<>();

  @AfterEach
  void stop() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void signsXmlThroughTheXadesEndpointWithoutReferenceId() throws Exception {
    byte[] signed = "<signed/>".getBytes(StandardCharsets.UTF_8);
    FirmaSeguraSigner signer = stub(200, "{\"signedXmlBase64\":\"" + b64(signed)
        + "\",\"downloadUrl\":null,\"message\":\"Documento XML firmado exitosamente\",\"expiresInSeconds\":null}");

    byte[] result = signer.signXml("<order/>".getBytes(StandardCharsets.UTF_8), CREDENTIAL);

    assertThat(result).isEqualTo(signed);
    assertThat(path.get()).isEqualTo("/api/signer/xades");
    assertThat(contentType.get()).startsWith("application/json");
    assertThat(body.get().get("xmlFileBase64").asText()).isEqualTo(b64("<order/>".getBytes(StandardCharsets.UTF_8)));
    assertThat(body.get().get("p12FileBase64").asText()).isEqualTo("AQIDBA==");
    assertThat(body.get().get("p12Password").asText()).isEqualTo("s3cret-pass");
    assertThat(body.get().has("referenceId")).isFalse();
  }

  @Test
  void signsPdfThroughThePadesEndpoint() throws Exception {
    byte[] signed = "%PDF-signed".getBytes(StandardCharsets.US_ASCII);
    FirmaSeguraSigner signer = stub(200, "{\"signedPdfBase64\":\"" + b64(signed) + "\",\"message\":\"Documento firmado exitosamente\"}");

    byte[] result = signer.signPdf("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), CREDENTIAL);

    assertThat(result).isEqualTo(signed);
    assertThat(path.get()).isEqualTo("/api/signer/pades");
    assertThat(body.get().get("pdfFileBase64").asText()).isEqualTo(b64("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));
    assertThat(body.get().get("pdfFileBase64").asText()).doesNotContain("\n");
  }

  @Test
  void apiErrorIsReportedByStatusAndErrorWithoutThePassword() throws Exception {
    // Response captured from the integration environment (capturas.json, xades_clave_mala).
    FirmaSeguraSigner signer = stub(400, "{\"timestamp\":\"2026-11-09T19:39:13.160284Z\",\"status\":400,"
        + "\"error\":\"Invalid Certificate\",\"message\":\"Invalid P12 password\",\"path\":\"/signer/xades\"}");

    assertThatThrownBy(() -> signer.signXml("<order/>".getBytes(StandardCharsets.UTF_8), CREDENTIAL))
        .isInstanceOfSatisfying(SigningFailedException.class, e -> {
          assertThat(e.status()).isEqualTo(400);
          assertThat(e.error()).isEqualTo("Invalid Certificate");
          assertThat(e.getMessage()).isEqualTo("Signing API answered 400 Invalid Certificate: Invalid P12 password");
          assertThat(e.getMessage()).doesNotContain("s3cret-pass");
        });
  }

  @Test
  void okResponseWithoutTheSignedDocumentIsAnError() throws Exception {
    FirmaSeguraSigner signer = stub(200, "{\"message\":\"Documento XML firmado exitosamente\"}");

    assertThatThrownBy(() -> signer.signXml("<order/>".getBytes(StandardCharsets.UTF_8), CREDENTIAL))
        .isInstanceOf(SigningFailedException.class)
        .hasMessage("Signing API answered 200 without signedXmlBase64");
  }

  @Test
  void okResponseWithInvalidBase64IsAnError() throws Exception {
    // Verifier probe A3: this surfaced as IllegalArgumentException instead of SigningFailedException.
    FirmaSeguraSigner signer = stub(200, "{\"signedXmlBase64\":\"not base64!\"}");

    assertThatThrownBy(() -> signer.signXml("<order/>".getBytes(StandardCharsets.UTF_8), CREDENTIAL))
        .isInstanceOf(SigningFailedException.class)
        .hasMessage("Signing API answered 200 with invalid Base64 in signedXmlBase64");
  }

  @Test
  void unreachableApiIsReportedWithoutThePassword() {
    FirmaSeguraSigner signer = new FirmaSeguraSigner(URI.create("http://127.0.0.1:1/api"),
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());

    assertThatThrownBy(() -> signer.signXml("<order/>".getBytes(StandardCharsets.UTF_8), CREDENTIAL))
        .isInstanceOf(SigningFailedException.class)
        .hasMessageStartingWith("Signing API unreachable")
        .satisfies(e -> assertThat(e.getMessage()).doesNotContain("s3cret-pass"));
  }

  private FirmaSeguraSigner stub(int status, String response) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      path.set(exchange.getRequestURI().getPath());
      contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
      body.set(JSON.readTree(exchange.getRequestBody().readAllBytes()));
      byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    });
    server.start();
    URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
    return new FirmaSeguraSigner(base, HttpClient.newHttpClient());
  }

  private static String b64(byte[] bytes) {
    return Base64.getEncoder().encodeToString(bytes);
  }
}
