package com.jbmllnube.laborders.vault;

/** The passphrase does not open the secret (or the stored secret was altered or moved). Counts as a failure. */
public class WrongPassphraseException extends RuntimeException {

  public WrongPassphraseException() {
    super("The passphrase is wrong");
  }
}
