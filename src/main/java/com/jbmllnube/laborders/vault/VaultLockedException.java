package com.jbmllnube.laborders.vault;

import java.time.Instant;

/** Too many wrong passphrases: the vault refuses every passphrase, the right one included, until {@link #lockedUntil()}. */
public class VaultLockedException extends RuntimeException {

  private final Instant lockedUntil;

  public VaultLockedException(Instant lockedUntil) {
    super("The vault is locked after too many wrong passphrases");
    this.lockedUntil = lockedUntil;
  }

  public Instant lockedUntil() {
    return lockedUntil;
  }
}
