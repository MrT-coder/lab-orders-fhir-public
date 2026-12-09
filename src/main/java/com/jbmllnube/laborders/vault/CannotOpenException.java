package com.jbmllnube.laborders.vault;

/** The ciphertext did not authenticate with the derived key: wrong passphrase, wrong pepper, tampering or a moved row. */
class CannotOpenException extends Exception {

  CannotOpenException(Throwable cause) {
    super("Cannot open the sealed secret", cause);
  }
}
