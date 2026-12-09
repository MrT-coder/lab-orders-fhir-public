package com.jbmllnube.laborders.signing;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.order.OrderDocumentXml;
import java.nio.charset.StandardCharsets;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;

class XadesSigningTest {

  private final SigningPort signer = new LocalDssSigner();
  private final XadesVerifier verifier = new XadesVerifier();

  @Test
  void signedOrderVerifiesAndNamesTheSigner() {
    byte[] signed = signer.signXml(SampleOrder.xml(), TestCredentials.doctor());

    XadesVerification result = verifier.verify(signed);

    assertThat(result.problems()).isEmpty();
    assertThat(result.valid()).isTrue();
    assertThat(result.signerSubject()).contains("CN=Synthetic Doctor");
    assertThat(result.warnings()).isEmpty();
  }

  @Test
  void sha1SignatureIsValidButWarned() throws Exception {
    // SHA-1 is accepted with a warning: some signers still use it.
    byte[] signed = JdkXmlSignatures.signEnvelopedSha1(SampleOrder.xml(), TestCredentials.doctor());

    XadesVerification result = verifier.verify(signed);

    assertThat(result.problems()).isEmpty();
    assertThat(result.valid()).isTrue();
    assertThat(result.warnings()).containsExactly("Weak algorithm: SHA-1");
  }

  @Test
  void signatureIsEnvelopedInTheOrderXml() {
    String signed = new String(signer.signXml(SampleOrder.xml(), TestCredentials.doctor()), StandardCharsets.UTF_8);

    assertThat(signed).contains("<Bundle xmlns=\"http://hl7.org/fhir\"")
        .contains("http://www.w3.org/2000/09/xmldsig#")
        .contains("http://uri.etsi.org/01903/v1.3.2#");
  }

  @Test
  void alteringATestInTheSignedXmlIsDetected() {
    String signed = new String(signer.signXml(SampleOrder.xml(), TestCredentials.doctor()), StandardCharsets.UTF_8);
    String tampered = signed.replace("<code value=\"2345-7\"/>", "<code value=\"2345-8\"/>");
    assertThat(tampered).isNotEqualTo(signed);

    XadesVerification result = verifier.verify(tampered.getBytes(StandardCharsets.UTF_8));

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).isNotEmpty();
  }

  @Test
  void unsignedXmlIsNotValid() {
    XadesVerification result = verifier.verify(SampleOrder.xml());

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).containsExactly("Expected exactly one signature, found 0");
  }

  @Test
  void verifiedOrderParsesBackWithoutTheSignature() {
    byte[] unsigned = SampleOrder.xml();
    byte[] signed = signer.signXml(unsigned, TestCredentials.doctor());

    Bundle order = SignedOrderXml.read(signed);

    Bundle original = OrderDocumentXml.read(new String(unsigned, StandardCharsets.UTF_8));
    assertThat(order.getIdentifier().getValue()).isEqualTo(original.getIdentifier().getValue());
    assertThat(order.getEntry()).hasSameSizeAs(original.getEntry());
    assertThat(order.getEntry().stream().map(e -> e.getResource()).filter(ServiceRequest.class::isInstance))
        .hasSize(2);
    assertThat(OrderDocumentXml.write(order)).doesNotContain("xmldsig");
  }

  @Test
  void plainEnvelopedSignatureOverTheWholeDocumentIsAccepted() throws Exception {
    byte[] signed = JdkXmlSignatures.signEnveloped(SampleOrder.xml(), TestCredentials.doctor());

    XadesVerification result = verifier.verify(signed);

    assertThat(result.problems()).isEmpty();
    assertThat(result.valid()).isTrue();
  }

  @Test
  void signatureThatLeavesPartOfTheDocumentOutIsRejected() throws Exception {
    // Verifier probe B1: URI="" plus an XPath filter excluding every display let a forged display pass.
    String filtered = new String(JdkXmlSignatures.signWithoutDisplays(SampleOrder.xml(), TestCredentials.doctor()),
        StandardCharsets.UTF_8);
    String forged = filtered.replace("<display value=\"Hemoglobin [Mass/volume] in Blood\"/>", "<display value=\"FORGED\"/>");
    assertThat(forged).isNotEqualTo(filtered);

    XadesVerification result = verifier.verify(forged.getBytes(StandardCharsets.UTF_8));

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).contains("Signature does not cover the whole document");
  }

  @Test
  void signatureMovedInsideTheDocumentIsRejected() {
    // Verifier probe A1: a signature moved into an entry still verified; it must sit right under the root.
    String signed = new String(signer.signXml(SampleOrder.xml(), TestCredentials.doctor()), StandardCharsets.UTF_8);
    int start = signed.indexOf("<ds:Signature");
    int end = signed.indexOf("</ds:Signature>") + "</ds:Signature>".length();
    String signature = signed.substring(start, end);
    String withoutSignature = signed.substring(0, start) + signed.substring(end);
    int secondEntry = withoutSignature.indexOf("<entry>", withoutSignature.indexOf("<entry>") + 1) + "<entry>".length();
    String moved = withoutSignature.substring(0, secondEntry) + signature + withoutSignature.substring(secondEntry);

    XadesVerification result = verifier.verify(moved.getBytes(StandardCharsets.UTF_8));

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).containsExactly("Signature must be a direct child of the root element");
  }
}
