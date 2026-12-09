package com.jbmllnube.laborders.shl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.crypto.DirectDecrypter;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class IssueShlTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
  private static final String BASE = "https://orders.example.org/shl";
  private static SignedOrder order;

  private final MemoryStore store = new MemoryStore();
  private final IssueShl issue = new IssueShl(store, BASE, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(30));

  @BeforeAll
  static void signOrder() {
    order = new SignedOrderIssuer(new LocalDssSigner()).sign(SampleOrder.xml(), TestCredentials.doctor());
  }

  @Test
  void linkFollowsTheShlPayloadRules() throws Exception {
    IssuedShl issued = issue.issue(order);

    assertThat(issued.uri()).startsWith("shlink:/");
    JsonNode payload = payload(issued.uri());
    String url = payload.get("url").asText();
    assertThat(url).startsWith(BASE + "/").hasSizeLessThanOrEqualTo(128);
    String id = url.substring(BASE.length() + 1);
    assertThat(Base64.getUrlDecoder().decode(id)).hasSize(32);
    assertThat(payload.get("key").asText()).hasSize(43);
    assertThat(Base64.getUrlDecoder().decode(payload.get("key").asText())).hasSize(32);
    assertThat(payload.get("flag").asText()).isEqualTo("U");
    assertThat(payload.get("exp").asLong()).isEqualTo(NOW.plus(Duration.ofDays(30)).getEpochSecond());
    assertThat(payload.get("v").asInt()).isEqualTo(1);
    assertThat(payload.has("label")).isFalse();
  }

  @Test
  void qrCarriesNoPatientData() throws Exception {
    IssuedShl issued = issue.issue(order);

    String decoded = new String(Base64.getUrlDecoder().decode(issued.uri().substring("shlink:/".length())),
        StandardCharsets.UTF_8);
    assertThat(decoded).doesNotContain("Synthetic").doesNotContain("Ana");
    assertThat(JSON.readTree(decoded).fieldNames()).toIterable().containsExactlyInAnyOrder("url", "key", "exp", "flag", "v");
  }

  @Test
  void storedFileIsAJweThatOpensToTheSignedOrder() throws Exception {
    IssuedShl issued = issue.issue(order);
    JsonNode payload = payload(issued.uri());
    String url = payload.get("url").asText();

    JWEObject jwe = JWEObject.parse(store.get(url.substring(BASE.length() + 1)).orElseThrow());
    assertThat(jwe.getHeader().getAlgorithm().getName()).isEqualTo("dir");
    assertThat(jwe.getHeader().getEncryptionMethod().getName()).isEqualTo("A256GCM");
    assertThat(jwe.getHeader().getContentType()).isEqualTo("application/fhir+json");
    jwe.decrypt(new DirectDecrypter(Base64.getUrlDecoder().decode(payload.get("key").asText())));

    Bundle file = FhirContext.forR4().newJsonParser().parseResource(Bundle.class, jwe.getPayload().toString());
    assertThat(file.getType()).isEqualTo(Bundle.BundleType.COLLECTION);
    assertThat(file.getEntry()).extracting(e -> e.getResource().fhirType()).containsExactly("Patient", "DocumentReference");
    Patient patient = (Patient) file.getEntry().get(0).getResource();
    DocumentReference document = (DocumentReference) file.getEntry().get(1).getResource();
    assertThat(document.getSubject().getReference()).isEqualTo(file.getEntry().get(0).getFullUrl());
    assertThat(patient.getNameFirstRep().getFamily()).isEqualTo("Synthetic");
    assertThat(document.getContent()).extracting(c -> c.getAttachment().getContentType())
        .containsExactly("application/fhir+xml", "application/pdf");
    assertThat(document.getContent().get(0).getAttachment().getData()).isEqualTo(order.xml());
    assertThat(document.getContent().get(1).getAttachment().getData()).isEqualTo(order.pdf());
  }

  @Test
  void everyLinkHasItsOwnUrlAndKey() throws Exception {
    JsonNode first = payload(issue.issue(order).uri());
    JsonNode second = payload(issue.issue(order).uri());

    assertThat(first.get("url").asText()).isNotEqualTo(second.get("url").asText());
    assertThat(first.get("key").asText()).isNotEqualTo(second.get("key").asText());
  }

  @Test
  void qrDecodesToTheLink() throws Exception {
    IssuedShl issued = issue.issue(order);

    var image = ImageIO.read(new ByteArrayInputStream(issued.qrPng()));
    String text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image))))
        .getText();
    assertThat(text).isEqualTo(issued.uri());
  }

  @Test
  void refusesABaseUrlThatWouldMakeLinksLongerThan128Characters() {
    String longBase = "https://orders.example.org/" + "x".repeat(60);

    assertThatThrownBy(() -> new IssueShl(store, longBase, Clock.systemUTC(), Duration.ofDays(30)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Base URL too long: links would exceed 128 characters");
  }

  private static JsonNode payload(String uri) throws Exception {
    return JSON.readTree(Base64.getUrlDecoder().decode(uri.substring("shlink:/".length())));
  }

  static final class MemoryStore implements ShlFileStore {
    private final Map<String, String> files = new HashMap<>();

    @Override
    public void put(String id, String jwe) {
      files.put(id, jwe);
    }

    @Override
    public Optional<String> get(String id) {
      return Optional.ofNullable(files.get(id));
    }
  }
}
