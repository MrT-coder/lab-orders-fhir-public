package com.jbmllnube.laborders.signing;

/**
 * The signing API refused or could not be reached. Callers decide by {@link #status()} and
 * {@link #error()}; the API's message is informative only and may change.
 */
public final class SigningFailedException extends RuntimeException {

  private final int status;
  private final String error;

  SigningFailedException(int status, String error, String message, Throwable cause) {
    super(message, cause);
    this.status = status;
    this.error = error;
  }

  /** HTTP status, or 0 when the API could not be reached. */
  public int status() {
    return status;
  }

  /** The API's {@code error} field, or null. */
  public String error() {
    return error;
  }
}
