package com.jbmllnube.laborders.signing;

import java.util.List;

/**
 * Outcome of checking a signed order XML: valid only when there are no problems. Warnings do not make
 * it invalid; they flag what is accepted today but should change, such as SHA-1.
 */
public record XadesVerification(boolean valid, String signerSubject, String signerCertificateSha256,
    List<String> problems, List<String> warnings) {

  public XadesVerification {
    problems = List.copyOf(problems);
    warnings = List.copyOf(warnings);
  }

  static XadesVerification invalid(String problem) {
    return new XadesVerification(false, null, null, List.of(problem), List.of());
  }
}
