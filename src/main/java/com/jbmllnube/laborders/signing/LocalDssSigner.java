package com.jbmllnube.laborders.signing;

import eu.europa.esig.dss.enumerations.DigestAlgorithm;
import eu.europa.esig.dss.enumerations.SignatureLevel;
import eu.europa.esig.dss.enumerations.SignaturePackaging;
import eu.europa.esig.dss.model.DSSDocument;
import eu.europa.esig.dss.model.InMemoryDocument;
import eu.europa.esig.dss.model.SignatureValue;
import eu.europa.esig.dss.model.ToBeSigned;
import eu.europa.esig.dss.pades.PAdESSignatureParameters;
import eu.europa.esig.dss.pades.signature.PAdESService;
import eu.europa.esig.dss.spi.validation.CommonCertificateVerifier;
import eu.europa.esig.dss.token.DSSPrivateKeyEntry;
import eu.europa.esig.dss.token.Pkcs12SignatureToken;
import eu.europa.esig.dss.xades.XAdESSignatureParameters;
import eu.europa.esig.dss.xades.signature.XAdESService;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore.PasswordProtection;
import java.util.List;

/**
 * Local stand-in for the signing API (dev/CI). XML: XAdES-BASELINE-B, enveloped, SHA-256, over the
 * whole document, which is what the API produces when no {@code referenceId} is sent. PDF:
 * PAdES-BASELINE-B, invisible.
 */
public final class LocalDssSigner implements SigningPort {

  @Override
  public byte[] signXml(byte[] xml, SignerCredential credential) {
    try (Pkcs12SignatureToken token =
        new Pkcs12SignatureToken(credential.pkcs12(), new PasswordProtection(credential.password()))) {
      DSSPrivateKeyEntry key = onlyKey(token.getKeys());
      XAdESSignatureParameters parameters = new XAdESSignatureParameters();
      parameters.setSignatureLevel(SignatureLevel.XAdES_BASELINE_B);
      parameters.setSignaturePackaging(SignaturePackaging.ENVELOPED);
      parameters.setDigestAlgorithm(DigestAlgorithm.SHA256);
      parameters.setSigningCertificate(key.getCertificate());
      parameters.setCertificateChain(key.getCertificateChain());

      XAdESService service = new XAdESService(new CommonCertificateVerifier());
      DSSDocument document = new InMemoryDocument(xml);
      ToBeSigned dataToSign = service.getDataToSign(document, parameters);
      SignatureValue value = token.sign(dataToSign, parameters.getDigestAlgorithm(), key);
      return bytes(service.signDocument(document, parameters, value));
    }
  }

  @Override
  public byte[] signPdf(byte[] pdf, SignerCredential credential) {
    try (Pkcs12SignatureToken token =
        new Pkcs12SignatureToken(credential.pkcs12(), new PasswordProtection(credential.password()))) {
      DSSPrivateKeyEntry key = onlyKey(token.getKeys());
      PAdESSignatureParameters parameters = new PAdESSignatureParameters();
      parameters.setSignatureLevel(SignatureLevel.PAdES_BASELINE_B);
      parameters.setDigestAlgorithm(DigestAlgorithm.SHA256);
      parameters.setSigningCertificate(key.getCertificate());
      parameters.setCertificateChain(key.getCertificateChain());

      PAdESService service = new PAdESService(new CommonCertificateVerifier());
      DSSDocument document = new InMemoryDocument(pdf);
      ToBeSigned dataToSign = service.getDataToSign(document, parameters);
      SignatureValue value = token.sign(dataToSign, parameters.getDigestAlgorithm(), key);
      return bytes(service.signDocument(document, parameters, value));
    }
  }

  static DSSPrivateKeyEntry onlyKey(List<DSSPrivateKeyEntry> keys) {
    if (keys.size() != 1) {
      throw new IllegalArgumentException("The certificate file must hold exactly one key, found " + keys.size());
    }
    return keys.get(0);
  }

  static byte[] bytes(DSSDocument document) {
    try (InputStream in = document.openStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new IllegalStateException("Cannot read the signed document", e);
    }
  }
}
