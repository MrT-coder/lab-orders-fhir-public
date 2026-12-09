package com.jbmllnube.laborders.vault;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port: sealed secrets and the per-doctor attempt counter. */
public interface VaultRepository {

  /** Inserts the secret, or replaces the one of the same doctor and kind. */
  void save(SealedSecret secret);

  Optional<SealedSecret> find(UUID doctorId, SecretKind kind);

  List<SealedSecret> findAll(UUID doctorId);

  /** True when a secret was removed. */
  boolean delete(UUID doctorId, SecretKind kind);

  LockState lockState(UUID doctorId);

  /**
   * Counts one attempt before the key is derived, atomically: an expired lock starts over at one attempt. Returns
   * the attempts counted so far and the lock, so concurrent attempts cannot all pass a check made before any of
   * them is recorded.
   */
  LockState reserveAttempt(UUID doctorId, Instant now);

  void lock(UUID doctorId, Instant until);

  /** Back to no failures and no lock. */
  void reset(UUID doctorId);
}
