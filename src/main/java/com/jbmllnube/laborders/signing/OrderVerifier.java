package com.jbmllnube.laborders.signing;

import eu.europa.esig.dss.enumerations.DigestAlgorithm;
import eu.europa.esig.dss.model.InMemoryDocument;
import eu.europa.esig.dss.model.signature.SignatureCryptographicVerification;
import eu.europa.esig.dss.pades.validation.ByteRange;
import eu.europa.esig.dss.pades.validation.PAdESSignature;
import eu.europa.esig.dss.pades.validation.PDFDocumentAnalyzer;
import eu.europa.esig.dss.spi.signature.AdvancedSignature;
import eu.europa.esig.dss.spi.validation.CommonCertificateVerifier;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * What the lab checks before importing (D4): the XAdES signature of the XML, the PAdES signature of
 * the PDF, that both come from the same certificate (compared by its SHA-256 fingerprint), and that the PDF stamp carries the SHA-256 of
 * these exact XML bytes. Certificate trust is not checked here.
 */
public final class OrderVerifier {

  private final XadesVerifier xades = new XadesVerifier();

  public OrderVerification verify(byte[] signedXml, byte[] signedPdf) {
    List<String> problems = new ArrayList<>();
    XadesVerification xml = xades.verify(signedXml);
    xml.problems().forEach(p -> problems.add("XML " + lowerFirst(p)));

    String pdfSigner = checkPdfSignature(signedPdf, problems);
    if (xml.signerCertificateSha256() != null && pdfSigner != null && !xml.signerCertificateSha256().equals(pdfSigner)) {
      problems.add("XML and PDF are signed by different certificates");
    }

    String stamped = stampedHash(signedPdf);
    if (stamped == null) {
      problems.add("PDF carries no XML hash");
    } else if (!stamped.equalsIgnoreCase(Sha256.hex(signedXml))) {
      problems.add("PDF does not match the XML: SHA-256 differs");
    }
    List<String> warnings = new ArrayList<>();
    xml.warnings().forEach(w -> warnings.add("XML " + lowerFirst(w)));
    if (pdfUsesSha1(signedPdf)) {
      warnings.add("PDF weak algorithm: SHA-1");
    }
    return new OrderVerification(problems.isEmpty(), xml.signerSubject(), problems, warnings);
  }

  /** Returns the SHA-256 fingerprint of the PDF signer's certificate, or null. */
  private static String checkPdfSignature(byte[] pdf, List<String> problems) {
    List<AdvancedSignature> signatures;
    try {
      PDFDocumentAnalyzer analyzer = new PDFDocumentAnalyzer(new InMemoryDocument(pdf));
      analyzer.setCertificateVerifier(new CommonCertificateVerifier());
      signatures = analyzer.getSignatures();
    } catch (RuntimeException e) {
      problems.add("PDF signature cannot be read");
      return null;
    }
    if (signatures.size() != 1) {
      problems.add("PDF signature: expected exactly one, found " + signatures.size());
      return null;
    }
    AdvancedSignature signature = signatures.get(0);
    signature.checkSignatureIntegrity();
    SignatureCryptographicVerification crypto = signature.getSignatureCryptographicVerification();
    if (!crypto.isSignatureValid()) {
      problems.add("PDF signature is not valid: " + crypto.getErrorMessage());
    }
    if (signature instanceof PAdESSignature pades && !coversWholeFile(pades, pdf.length)) {
      problems.add("PDF signature does not cover the whole file");
    }
    if (!(signature instanceof PAdESSignature)) {
      problems.add("PDF signature is not a PAdES signature");
    }
    return signature.getSigningCertificateToken() == null ? null
        : Sha256.hex(signature.getSigningCertificateToken().getEncoded());
  }

  private static boolean pdfUsesSha1(byte[] pdf) {
    try {
      PDFDocumentAnalyzer analyzer = new PDFDocumentAnalyzer(new InMemoryDocument(pdf));
      analyzer.setCertificateVerifier(new CommonCertificateVerifier());
      return analyzer.getSignatures().stream().anyMatch(s -> s.getDigestAlgorithm() == DigestAlgorithm.SHA1);
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static boolean coversWholeFile(PAdESSignature signature, int length) {
    ByteRange range = signature.getPdfRevision().getPdfSigDictInfo().getByteRange();
    var parts = range.toBigIntegerList();
    return parts.size() == 4 && parts.get(0).intValue() == 0
        && parts.get(2).intValue() + parts.get(3).intValue() == length;
  }

  private static String stampedHash(byte[] pdf) {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return document.getDocumentInformation().getCustomMetadataValue(OrderPdf.XML_HASH_KEY);
    } catch (IOException e) {
      return null;
    }
  }

  private static String lowerFirst(String text) {
    return Objects.requireNonNull(text).isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
  }
}
