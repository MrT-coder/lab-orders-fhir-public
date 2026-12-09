package com.jbmllnube.laborders.patient;

import java.util.Map;

/** The patient input broke a rule; {@link #errors()} maps each field to what is wrong with it. */
public class InvalidPatientException extends RuntimeException {

  private final transient Map<String, String> errors;

  public InvalidPatientException(Map<String, String> errors) {
    super("Invalid patient data: " + errors.keySet());
    this.errors = Map.copyOf(errors);
  }

  public Map<String, String> errors() {
    return errors;
  }
}
