package com.jbmllnube.laborders.issuing;

/** Another signing attempt holds the order (a transactional request waits for validation, or a signing is running). */
public class SigningInProgressException extends RuntimeException {

  public SigningInProgressException() {
    super("A signing attempt is already in progress for this order");
  }
}
