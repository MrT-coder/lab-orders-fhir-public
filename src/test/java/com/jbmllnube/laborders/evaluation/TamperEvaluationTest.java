package com.jbmllnube.laborders.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbmllnube.laborders.receiver.OpenShl;
import com.jbmllnube.laborders.receiver.OpenedOrder;
import com.jbmllnube.laborders.receiver.OrderRejectedException;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.OrderPdf;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.SignedOrderXml;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectDecrypter;
import com.nimbusds.jose.crypto.DirectEncrypter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Measurement 4: tamper test. A signed 20-test order is issued as a link; then the SHL file is altered the way
 * a link holder could (they have the key, so they can decrypt and re-encrypt) or the way someone without the
 * key could, and the lab receiver opens it. Each case states whether the receiver refused it and why.
 */
class TamperEvaluationTest {

  private static final String BASE = "https://orders.example.org/shl";
  private static final FhirContext FHIR = FhirContext.forR4();
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final int TESTS = 20;

  private static SignerCredential doctor;
  private static SignerCredential stranger;
  private static byte[] unsignedXml;
  private static SignedOrder order;
  private static SignedOrder otherOrder;

  private final EvaluationOrders.Files files = new EvaluationOrders.Files();
  private final IssueShl issue = new IssueShl(files, BASE, Clock.systemUTC(), Duration.ofDays(30));
  private final OpenShl open = new OpenShl(files, "Synthetic Lab", Clock.systemUTC());
  private final List<Map<String, Object>> cases = new ArrayList<>();

  @BeforeAll
  static void signOrders() {
    doctor = TestCredentials.doctor();
    stranger = TestCredentials.create("CN=Someone Else,O=Unknown,C=EC");
    SignedOrderIssuer signer = new SignedOrderIssuer(new LocalDssSigner());
    unsignedXml = EvaluationOrders.orderXml(TESTS);
    order = signer.sign(unsignedXml, doctor);
    otherOrder = signer.sign(EvaluationOrders.orderXml(TESTS), doctor);
  }

  @Test
  void everyAlterationOfTheSignedContentIsRefused() {
    String xml = new String(order.xml(), StandardCharsets.UTF_8);
    LocalDssSigner dss = new LocalDssSigner();

    // A link holder changes what the signed XML says.
    refused("X1", "XML: one test replaced by another (Glucose LOINC 2345-7 by PSA 2857-1)",
        withXml(replaceOnce(xml, "<code value=\"2345-7\"/>", "<code value=\"2857-1\"/>")));
    refused("X2", "XML: patient family name changed",
        withXml(replaceOnce(xml, "<family value=\"Synthetic\"/>", "<family value=\"Forged\"/>")));
    refused("X3", "XML: last ServiceRequest entry removed", withXml(withoutLastServiceRequest(xml)));
    refused("X4", "XML: replaced by another order validly signed by the same doctor (PDF kept)",
        withXml(new String(otherOrder.xml(), StandardCharsets.UTF_8)));

    // A link holder changes the PDF.
    refused("P1", "PDF: one byte inside the signed range changed", withPdf(flipByte(order.pdf(), 200)));
    refused("P2", "PDF: bytes appended after the signature (incremental update)", withPdf(appended(order.pdf())));
    refused("P3", "PDF: replaced by the PDF of another order by the same doctor", withPdf(otherOrder.pdf()));
    byte[] strangerPdf = dss.signPdf(OrderPdf.render(SignedOrderXml.read(order.xml()), sha256Hex(order.xml())),
        stranger);
    refused("P4", "PDF: same content re-signed with another key", withPdf(strangerPdf));

    // Someone without the key.
    IssuedShl link = issue.issue(order);
    String jwe = files.get(link.id()).orElseThrow();
    String[] parts = jwe.split("\\.");
    byte[] cipher = Base64.getUrlDecoder().decode(parts[3]);
    cipher[cipher.length / 2] ^= 0x01;
    parts[3] = Base64.getUrlEncoder().withoutPadding().encodeToString(cipher);
    files.put(link.id(), String.join(".", parts));
    record("E1", "JWE: one ciphertext byte changed without the key", link.uri(), true);

    // Changes the receiver accepts: the outer wrapper is never read for content, and a whole order re-signed by
    // another key verifies (there is no registry of trusted signers; the lab sees the signer's name).
    IssuedShl outer = issue.issue(order);
    rewriteBundle(outer, bundle -> {
      ((Patient) bundle.getEntry().get(0).getResource()).getNameFirstRep().setFamily("Forged");
      return bundle;
    });
    OpenedOrder opened = record("O1", "Outer JSON: patient name changed (not part of the signed content)",
        outer.uri(), false);
    assertThat(((Patient) opened.order().getEntry().get(1).getResource()).getNameFirstRep().getFamily())
        .isEqualTo("Synthetic");

    String forgedXml = replaceOnce(new String(unsignedXml, StandardCharsets.UTF_8), "<code value=\"2345-7\"/>",
        "<code value=\"2857-1\"/>");
    SignedOrder forged = new SignedOrderIssuer(dss).sign(forgedXml.getBytes(StandardCharsets.UTF_8), stranger);
    OpenedOrder reSigned = record("S1", "Whole order changed and re-signed, XML and PDF, by another key",
        issue.issue(forged).uri(), false);
    assertThat(reSigned.verification().signerSubject()).contains("CN=Someone Else").doesNotContain("Synthetic Doctor");

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("measurement", "Tamper test on a signed 20-test order, opened by the lab receiver");
    out.put("cases", cases);
    out.put("refused", cases.stream().filter(c -> Boolean.TRUE.equals(c.get("refused"))).count());
    out.put("total", cases.size());
    EvaluationOutput.write("4-tamper", out);
  }

  private void refused(String id, String change, UnaryOperator<Bundle> rewrite) {
    IssuedShl link = issue.issue(order);
    rewriteBundle(link, rewrite);
    record(id, change, link.uri(), true);
  }

  private OpenedOrder record(String id, String change, String uri, boolean expectRefused) {
    Map<String, Object> c = new LinkedHashMap<>();
    c.put("id", id);
    c.put("change", change);
    OpenedOrder opened = null;
    try {
      opened = open.open(uri);
      c.put("refused", false);
      c.put("signer", opened.verification().signerSubject());
      c.put("warnings", opened.warnings());
    } catch (OrderRejectedException e) {
      c.put("refused", true);
      c.put("reason", e.getMessage());
      c.put("problems", e.problems());
    }
    cases.add(c);
    assertThat(c.get("refused")).as(id + " " + change).isEqualTo(expectRefused);
    return opened;
  }

  private static UnaryOperator<Bundle> withXml(String xml) {
    return bundle -> {
      document(bundle).getContent().get(0).getAttachment().setData(xml.getBytes(StandardCharsets.UTF_8));
      return bundle;
    };
  }

  private static UnaryOperator<Bundle> withPdf(byte[] pdf) {
    return bundle -> {
      document(bundle).getContent().get(1).getAttachment().setData(pdf);
      return bundle;
    };
  }

  private static DocumentReference document(Bundle bundle) {
    return (DocumentReference) bundle.getEntry().get(1).getResource();
  }

  private static String replaceOnce(String text, String from, String to) {
    assertThat(text).contains(from);
    return text.replaceFirst(java.util.regex.Pattern.quote(from), java.util.regex.Matcher.quoteReplacement(to));
  }

  private static String withoutLastServiceRequest(String xml) {
    int request = xml.lastIndexOf("<ServiceRequest");
    int start = xml.lastIndexOf("<entry>", request);
    int end = xml.indexOf("</entry>", request) + "</entry>".length();
    assertThat(start).isPositive();
    return xml.substring(0, start) + xml.substring(end);
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] flipByte(byte[] bytes, int at) {
    byte[] copy = Arrays.copyOf(bytes, bytes.length);
    copy[at] ^= 0x01;
    return copy;
  }

  private static byte[] appended(byte[] pdf) {
    byte[] extra = "\n% appended after signing\n".getBytes(StandardCharsets.US_ASCII);
    byte[] copy = Arrays.copyOf(pdf, pdf.length + extra.length);
    System.arraycopy(extra, 0, copy, pdf.length, extra.length);
    return copy;
  }

  /** Decrypts the SHL file with the link's key, changes the outer Bundle and encrypts it again in place. */
  private void rewriteBundle(IssuedShl link, UnaryOperator<Bundle> change) {
    try {
      String payload = link.uri().substring("shlink:/".length());
      byte[] key = Base64.getUrlDecoder().decode(JSON.readTree(Base64.getUrlDecoder().decode(payload)).get("key").asText());
      JWEObject jwe = JWEObject.parse(files.get(link.id()).orElseThrow());
      jwe.decrypt(new DirectDecrypter(key));
      Bundle bundle = change.apply(FHIR.newJsonParser().parseResource(Bundle.class, jwe.getPayload().toString()));
      JWEObject again = new JWEObject(new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
          .contentType("application/fhir+json").build(), new Payload(FHIR.newJsonParser().encodeResourceToString(bundle)));
      again.encrypt(new DirectEncrypter(key));
      files.put(link.id(), again.serialize());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
