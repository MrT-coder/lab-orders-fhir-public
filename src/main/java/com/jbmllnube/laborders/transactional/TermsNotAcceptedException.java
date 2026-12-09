package com.jbmllnube.laborders.transactional;

/** The provider refused the accepted terms: missing, unknown or no longer in force. The doctor must accept the current ones. */
public class TermsNotAcceptedException extends RuntimeException {

  public TermsNotAcceptedException() {
    super("The terms and conditions were not accepted or are no longer current; read and accept the current ones");
  }
}
