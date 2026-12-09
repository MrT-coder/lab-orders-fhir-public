package com.jbmllnube.laborders.signing;

import java.util.List;

/**
 * Outcome of checking a signed order's XML and PDF together: valid only when there are no problems.
 * Warnings do not make it invalid.
 */
public record OrderVerification(boolean valid, String signerSubject, List<String> problems, List<String> warnings) {

  public OrderVerification {
    problems = List.copyOf(problems);
    warnings = List.copyOf(warnings);
  }
}
