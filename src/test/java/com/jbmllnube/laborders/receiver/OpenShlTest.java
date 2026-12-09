package com.jbmllnube.laborders.receiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.shl.ShlFileStore;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectDecrypter;
import com.nimbusds.jose.crypto.DirectEncrypter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OpenShlTest {

  private static final String BASE = "https://orders.example.org/shl";
  private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
  private static final FhirContext FHIR = FhirContext.forR4();
  private static final ObjectMapper JSON = new ObjectMapper();
  private static SignedOrder order;
  private static SignedOrder otherOrder;

  private final Files files = new Files();
  private final IssueShl issue = new IssueShl(files, BASE, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(30));
  private final OpenShl open = new OpenShl(files, "Laboratorio Quito", Clock.fixed(NOW, ZoneOffset.UTC));

  @BeforeAll
  static void signOrders() {
    SignedOrderIssuer signer = new SignedOrderIssuer(new LocalDssSigner());
    order = signer.sign(SampleOrder.xml(), TestCredentials.doctor());
    otherOrder = signer.sign(SampleOrder.xml(), TestCredentials.doctor());
  }

  @Test
  void opensAValidLinkAndReadsTheOrderFromTheSignedXml() {
    IssuedShl issued = issue.issue(order);

    OpenedOrder opened = open.open(issued.uri());

    assertThat(opened.verification().valid()).isTrue();
    assertThat(opened.verification().signerSubject()).contains("CN=Synthetic Doctor");
    assertThat(opened.signedXml()).isEqualTo(order.xml());
    assertThat(opened.order().getType()).isEqualTo(Bundle.BundleType.DOCUMENT);
    assertThat(opened.order().getEntry()).extracting(e -> e.getResource().fhirType())
        .containsExactly("Composition", "Patient", "Practitioner", "ServiceRequest", "ServiceRequest");
    assertThat(files.recipients).containsExactly("Laboratorio Quito");
    assertThat(opened.warnings()).isEmpty();
  }

  @Test
  void acceptsTheLinkInsideAViewerUrl() {
    IssuedShl issued = issue.issue(order);

    OpenedOrder opened = open.open("https://viewer.example.org/#" + issued.uri());

    assertThat(opened.verification().valid()).isTrue();
  }

  @Test
  void refusesAnOrderWhoseXmlWasChanged() {
    IssuedShl issued = issue.issue(order);
    String tampered = new String(order.xml(), StandardCharsets.UTF_8)
        .replace("<code value=\"2345-7\"/>", "<code value=\"2345-8\"/>");
    assertThat(tampered).isNotEqualTo(new String(order.xml(), StandardCharsets.UTF_8));
    rewrite(issued, doc -> doc.getContent().get(0).getAttachment().setData(tampered.getBytes(StandardCharsets.UTF_8)));

    assertThatThrownBy(() -> open.open(issued.uri()))
        .isInstanceOf(OrderRejectedException.class)
        .satisfies(e -> assertThat(((OrderRejectedException) e).problems()).isNotEmpty());
  }

  @Test
  void refusesAPdfThatBelongsToAnotherOrder() {
    IssuedShl issued = issue.issue(order);
    rewrite(issued, doc -> doc.getContent().get(1).getAttachment().setData(otherOrder.pdf()));

    assertThatThrownBy(() -> open.open(issued.uri()))
        .isInstanceOf(OrderRejectedException.class)
        .satisfies(e -> assertThat(((OrderRejectedException) e).problems())
            .contains("PDF does not match the XML: SHA-256 differs"));
  }

  @Test
  void outerJsonIsNeverTrustedForContent() {
    IssuedShl issued = issue.issue(order);
    rewriteBundle(issued, bundle -> {
      ((Patient) bundle.getEntry().get(0).getResource()).getNameFirstRep().setFamily("Forged");
      return bundle;
    });

    OpenedOrder opened = open.open(issued.uri());

    Patient patient = (Patient) opened.order().getEntry().get(1).getResource();
    assertThat(patient.getNameFirstRep().getFamily()).isEqualTo("Synthetic");
  }

  @Test
  void refusesALinkWithTheWrongKey() throws Exception {
    IssuedShl issued = issue.issue(order);
    ObjectNode payload = payload(issued.uri());
    payload.put("key", Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));

    assertThatThrownBy(() -> open.open(link(payload)))
        .isInstanceOf(OrderRejectedException.class)
        .hasMessage("Cannot decrypt the SHL file");
  }

  @Test
  void refusesLinksItCannotOpen() throws Exception {
    ObjectNode passcode = payload(issue.issue(order).uri());
    passcode.put("flag", "P");

    assertThatThrownBy(() -> open.open(link(passcode)))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Only links with the U flag are supported");
    assertThatThrownBy(() -> open.open("hello"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Not a SMART Health Link");
    assertThatThrownBy(() -> open.open("shlink:/" + "%%%"))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Not a SMART Health Link");
  }

  @Test
  void refusesALinkWhoseFileIsGone() throws Exception {
    ObjectNode payload = payload(issue.issue(order).uri());
    payload.put("url", BASE + "/" + "A".repeat(43));

    assertThatThrownBy(() -> open.open(link(payload)))
        .isInstanceOf(OrderRejectedException.class).hasMessage("SHL file not found");
  }

  @Test
  void expiredLinkStillOpensWithAWarning() throws Exception {
    // exp is only a staleness hint (SHL spec, D7): warn, do not refuse.
    ObjectNode payload = payload(issue.issue(order).uri());
    payload.put("exp", NOW.minusSeconds(60).getEpochSecond());

    OpenedOrder opened = open.open(link(payload));

    assertThat(opened.warnings()).containsExactly("Link expired at 2026-12-06T11:59:00Z");
  }

  private void rewrite(IssuedShl issued, java.util.function.Consumer<DocumentReference> change) {
    rewriteBundle(issued, bundle -> {
      change.accept((DocumentReference) bundle.getEntry().get(1).getResource());
      return bundle;
    });
  }

  private void rewriteBundle(IssuedShl issued, UnaryOperator<Bundle> change) {
    try {
      byte[] key = Base64.getUrlDecoder().decode(payload(issued.uri()).get("key").asText());
      JWEObject jwe = JWEObject.parse(files.get(issued.id()).orElseThrow());
      jwe.decrypt(new DirectDecrypter(key));
      Bundle bundle = change.apply(FHIR.newJsonParser().parseResource(Bundle.class, jwe.getPayload().toString()));
      JWEObject again = new JWEObject(new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
          .contentType("application/fhir+json").build(), new Payload(FHIR.newJsonParser().encodeResourceToString(bundle)));
      again.encrypt(new DirectEncrypter(key));
      files.put(issued.id(), again.serialize());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static ObjectNode payload(String uri) throws Exception {
    return (ObjectNode) JSON.readTree(Base64.getUrlDecoder().decode(uri.substring("shlink:/".length())));
  }

  private static String link(ObjectNode payload) throws Exception {
    return "shlink:/" + Base64.getUrlEncoder().withoutPadding().encodeToString(JSON.writeValueAsBytes(payload));
  }

  /** The issuer's store and the receiver's download in one: what the HTTP round trip does, without HTTP. */
  static final class Files implements ShlFileStore, ShlFileSource {
    private final Map<String, String> files = new HashMap<>();
    final List<String> recipients = new ArrayList<>();

    @Override
    public void put(String id, String jwe) {
      files.put(id, jwe);
    }

    @Override
    public Optional<String> get(String id) {
      return Optional.ofNullable(files.get(id));
    }

    @Override
    public Optional<String> download(URI url, String recipient) {
      recipients.add(recipient);
      String path = url.toString();
      return get(path.substring(path.lastIndexOf('/') + 1));
    }
  }
}
