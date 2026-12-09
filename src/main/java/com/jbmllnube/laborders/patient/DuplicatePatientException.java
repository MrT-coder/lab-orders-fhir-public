package com.jbmllnube.laborders.patient;

/** The doctor already has a patient with this identifier. */
public class DuplicatePatientException extends RuntimeException {

  public DuplicatePatientException() {
    super("You already have a patient with this identifier");
  }
}
