package com.jbmllnube.laborders.issuing;

/** The signing route is known but not implemented by this service yet. */
public class SigningMethodNotAvailableException extends RuntimeException {

  public SigningMethodNotAvailableException(SigningMethod method) {
    super("The signing method '" + method.slug() + "' is not available yet");
  }
}
