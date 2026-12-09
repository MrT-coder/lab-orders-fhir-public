package com.jbmllnube.laborders.issuing;

import java.util.Map;

/** The order input is not acceptable: per-field errors for the simple body, or a message for a source order. */
public class InvalidOrderException extends RuntimeException {

  private final transient Map<String, String> errors;

  public InvalidOrderException(Map<String, String> errors) {
    super("Some fields are invalid");
    this.errors = Map.copyOf(errors);
  }

  public InvalidOrderException(String message) {
    super(message);
    this.errors = Map.of();
  }

  public Map<String, String> errors() {
    return errors;
  }
}
