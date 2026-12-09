package com.jbmllnube.laborders.vault;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * A secret as stored: ciphertext plus what is needed to open it again (salt, nonce and the KDF parameters it was
 * derived with, so they can change later) and clear metadata for display. Holds no plaintext.
 */
public record SealedSecret(UUID doctorId, SecretKind kind, byte[] salt, byte[] nonce, byte[] ciphertext,
    int kdfMemoryKib, int kdfIterations, int kdfParallelism, Map<String, String> metadata, Instant updatedAt) {

  @Override
  public String toString() {
    return "SealedSecret[" + kind + "]";
  }

  public SecretInfo info() {
    return new SecretInfo(kind, metadata, updatedAt);
  }
}
