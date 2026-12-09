package com.jbmllnube.laborders.vault;

/** The doctor has no secret of that kind. */
public class SecretNotFoundException extends RuntimeException {

  public SecretNotFoundException() {
    super("No secret of that kind is stored");
  }
}
