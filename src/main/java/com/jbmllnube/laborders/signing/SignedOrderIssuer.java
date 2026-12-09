package com.jbmllnube.laborders.signing;

/**
 * Signs an issued order (D4): first the XML with XAdES, then a PDF rendered from that signed XML,
 * which prints the SHA-256 of the signed XML bytes, signed with PAdES.
 */
public final class SignedOrderIssuer {

  private final SigningPort signer;

  public SignedOrderIssuer(SigningPort signer) {
    this.signer = signer;
  }

  public SignedOrder sign(byte[] orderXml, SignerCredential credential) {
    byte[] signedXml = signer.signXml(orderXml, credential);
    byte[] pdf = OrderPdf.render(SignedOrderXml.read(signedXml), Sha256.hex(signedXml));
    return new SignedOrder(signedXml, signer.signPdf(pdf, credential));
  }
}
