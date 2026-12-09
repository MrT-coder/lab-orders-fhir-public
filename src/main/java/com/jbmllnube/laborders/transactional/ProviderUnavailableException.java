package com.jbmllnube.laborders.transactional;

/** The provider could not be reached, timed out, refused our credentials or answered something unusable. */
public class ProviderUnavailableException extends RuntimeException {

  public ProviderUnavailableException(String reason) {
    super(reason);
  }

  public ProviderUnavailableException(String reason, Throwable cause) {
    super(reason, cause);
  }
}
