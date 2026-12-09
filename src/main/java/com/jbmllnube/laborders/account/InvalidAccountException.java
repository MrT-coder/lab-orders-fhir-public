package com.jbmllnube.laborders.account;

import java.util.Map;

/** The sign-up input broke a rule; {@link #errors()} maps each field to what is wrong with it. */
public class InvalidAccountException extends RuntimeException {

  private final Map<String, String> errors;

  public InvalidAccountException(Map<String, String> errors) {
    super("Invalid account data: " + errors.keySet());
    this.errors = Map.copyOf(errors);
  }

  public Map<String, String> errors() {
    return errors;
  }
}
