package com.jbmllnube.laborders.vault;

import java.util.Map;

/** The secret or the passphrase offered for sealing is not acceptable; carries one message per field. */
public class InvalidSecretException extends RuntimeException {

  private final transient Map<String, String> errors;

  public InvalidSecretException(Map<String, String> errors) {
    super("Some fields are invalid");
    this.errors = Map.copyOf(errors);
  }

  public Map<String, String> errors() {
    return errors;
  }
}
