package com.jbmllnube.laborders.signing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.HexFormat;
import java.security.MessageDigest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class OrderPdfTest {

  private final SigningPort signer = new LocalDssSigner();
  private final SignedOrderIssuer issuer = new SignedOrderIssuer(signer);

  @Test
  void pdfShowsTheOrderAndTheHashOfTheSignedXml() throws Exception {
    SignedOrder order = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());

    String text = text(order.pdf());

    assertThat(text).contains("Laboratory order", "Synthetic", "2345-7", "718-7",
        "Glucose [Mass/volume] in Serum or Plasma", "2026-12-06");
    assertThat(text.replaceAll("\\s+", "")).contains("SHA-256:" + sha256(order.xml()));
  }

  @Test
  void signedXmlAndPdfVerifyTogether() {
    SignedOrder order = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());

    OrderVerification result = new OrderVerifier().verify(order.xml(), order.pdf());

    assertThat(result.problems()).isEmpty();
    assertThat(result.valid()).isTrue();
    assertThat(result.signerSubject()).contains("CN=Synthetic Doctor");
    assertThat(result.warnings()).isEmpty();
  }

  @Test
  void pdfOfAnotherOrderIsRejectedByHash() {
    SignedOrder first = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());
    SignedOrder second = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());

    OrderVerification result = new OrderVerifier().verify(first.xml(), second.pdf());

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).containsExactly("PDF does not match the XML: SHA-256 differs");
  }

  @Test
  void alteredPdfIsRejected() {
    SignedOrder order = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());
    byte[] tampered = order.pdf().clone();
    // The binary comment on the second line is inside the signed byte range and harmless to parsers.
    int i = indexOf(tampered, "\n%") + 3;
    tampered[i] ^= 0x01;

    OrderVerification result = new OrderVerifier().verify(order.xml(), tampered);

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).anyMatch(p -> p.startsWith("PDF signature"));
  }

  @Test
  void bytesAppendedAfterThePdfSignatureAreRejected() {
    SignedOrder order = issuer.sign(SampleOrder.xml(), TestCredentials.doctor());
    byte[] extended = java.util.Arrays.copyOf(order.pdf(), order.pdf().length + 10);

    OrderVerification result = new OrderVerifier().verify(order.xml(), extended);

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).contains("PDF signature does not cover the whole file");
  }

  @Test
  void pdfSignedWithAnotherKeyOfTheSameSubjectIsRejected() {
    // Verifier probe A2: signers were compared by subject only.
    SignerCredential sameSubjectOtherKey = TestCredentials.create(TestCredentials.SUBJECT);
    byte[] signedXml = signer.signXml(SampleOrder.xml(), TestCredentials.doctor());
    byte[] pdf = OrderPdf.render(SignedOrderXml.read(signedXml), Sha256.hex(signedXml));
    byte[] signedPdf = signer.signPdf(pdf, sameSubjectOtherKey);

    OrderVerification result = new OrderVerifier().verify(signedXml, signedPdf);

    assertThat(result.valid()).isFalse();
    assertThat(result.problems()).containsExactly("XML and PDF are signed by different certificates");
  }

  private static String text(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }

  private static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  private static int indexOf(byte[] data, String marker) {
    byte[] m = marker.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    outer:
    for (int i = 0; i <= data.length - m.length; i++) {
      for (int j = 0; j < m.length; j++) {
        if (data[i + j] != m[j]) {
          continue outer;
        }
      }
      return i;
    }
    throw new IllegalStateException(marker + " not found");
  }
}
