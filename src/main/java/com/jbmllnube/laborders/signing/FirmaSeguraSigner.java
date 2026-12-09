package com.jbmllnube.laborders.signing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;

/**
 * {@link SigningPort} over the FirmaSegura signing API ({@code POST /signer/xades} and
 * {@code POST /signer/pades}). Stateless: the certificate and password travel in each request and are
 * never logged or kept. XML is signed whole: no {@code referenceId} is sent.
 */
public final class FirmaSeguraSigner implements SigningPort {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Duration TIMEOUT = Duration.ofSeconds(60);

  private final URI baseUrl;
  private final HttpClient http;

  /**
   * {@code baseUrl} is the API root, for example {@code https://signer.example.com/api}. The
   * caller owns the {@link HttpClient}: give it a connect timeout and keep redirects off (the default),
   * so the certificate and password are never re-sent to another host. Each request times out after 60 s.
   */
  public FirmaSeguraSigner(URI baseUrl, HttpClient http) {
    this.baseUrl = baseUrl;
    this.http = http;
  }

  @Override
  public byte[] signXml(byte[] xml, SignerCredential credential) {
    return call("/signer/xades", "xmlFileBase64", xml, credential, "signedXmlBase64");
  }

  @Override
  public byte[] signPdf(byte[] pdf, SignerCredential credential) {
    return call("/signer/pades", "pdfFileBase64", pdf, credential, "signedPdfBase64");
  }

  private byte[] call(String path, String documentField, byte[] document, SignerCredential credential,
      String resultField) {
    ObjectNode request = JSON.createObjectNode();
    request.put(documentField, Base64.getEncoder().encodeToString(document));
    request.put("p12FileBase64", Base64.getEncoder().encodeToString(credential.pkcs12()));
    request.put("p12Password", new String(credential.password()));

    HttpResponse<byte[]> response;
    try {
      response = http.send(HttpRequest.newBuilder(URI.create(baseUrl.toString().replaceAll("/+$", "") + path))
              .timeout(TIMEOUT)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(request)))
              .build(),
          HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException e) {
      throw new SigningFailedException(0, null, "Signing API unreachable: " + e.getClass().getSimpleName(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new SigningFailedException(0, null, "Signing API call interrupted", e);
    }

    JsonNode body = parse(response.body());
    if (response.statusCode() != 200) {
      String error = text(body, "error");
      throw new SigningFailedException(response.statusCode(), error,
          "Signing API answered " + response.statusCode() + " " + error + ": " + text(body, "message"), null);
    }
    String signed = text(body, resultField);
    if (signed == null || signed.isEmpty()) {
      throw new SigningFailedException(200, null, "Signing API answered 200 without " + resultField, null);
    }
    try {
      return Base64.getDecoder().decode(signed);
    } catch (IllegalArgumentException e) {
      throw new SigningFailedException(200, null, "Signing API answered 200 with invalid Base64 in " + resultField, e);
    }
  }

  private static JsonNode parse(byte[] body) {
    try {
      return JSON.readTree(body);
    } catch (IOException e) {
      return JSON.createObjectNode();
    }
  }

  private static String text(JsonNode body, String field) {
    JsonNode value = body == null ? null : body.get(field);
    return value == null || value.isNull() ? null : value.asText();
  }
}
