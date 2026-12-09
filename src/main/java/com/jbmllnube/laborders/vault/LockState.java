package com.jbmllnube.laborders.vault;

import java.time.Instant;

/** Consecutive wrong passphrases of a doctor and, once the limit was reached, until when the vault stays locked. */
public record LockState(int failures, Instant lockedUntil) {

  public static final LockState NONE = new LockState(0, null);

  public boolean lockedAt(Instant now) {
    return lockedUntil != null && lockedUntil.isAfter(now);
  }
}
