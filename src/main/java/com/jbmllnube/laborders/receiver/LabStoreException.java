package com.jbmllnube.laborders.receiver;

/** The lab's FHIR store could not be read or written; the order was verified but not stored. */
public final class LabStoreException extends RuntimeException {

  public LabStoreException(String message) {
    super(message);
  }
}
