package com.jbmllnube.laborders.issuing;

/** The doctor chose the own-certificate route but has not enrolled a certificate. */
public class CertificateNotEnrolledException extends RuntimeException {

  public CertificateNotEnrolledException() {
    super("No own certificate is enrolled; enrol a certificate first");
  }
}
