package com.jbmllnube.laborders.signing;

/** Signs documents with the signer's certificate: the FirmaSegura API in production, a local mock in dev/CI. */
public interface SigningPort {

  /** Signs the whole XML document with an enveloped XAdES signature and returns the signed bytes. */
  byte[] signXml(byte[] xml, SignerCredential credential);

  /** Signs the PDF with PAdES and returns the signed bytes. */
  byte[] signPdf(byte[] pdf, SignerCredential credential);
}
