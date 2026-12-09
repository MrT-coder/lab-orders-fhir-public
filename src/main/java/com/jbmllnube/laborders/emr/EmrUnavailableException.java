package com.jbmllnube.laborders.emr;

/** The EMR could not be read (down, refused the service account, or answered something unexpected). */
public class EmrUnavailableException extends RuntimeException {

  public EmrUnavailableException(String message) {
    super(message);
  }

  public EmrUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
