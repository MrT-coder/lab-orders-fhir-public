package com.jbmllnube.laborders.issuing;

/** The order has no transactional request waiting for the doctor's validation. */
public class NoValidationPendingException extends RuntimeException {

  public NoValidationPendingException() {
    super("No validation is pending for this order");
  }
}
