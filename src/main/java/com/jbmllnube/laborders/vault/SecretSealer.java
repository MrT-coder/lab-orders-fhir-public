package com.jbmllnube.laborders.vault;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/**
 * Seals and opens secrets. The key is Argon2id(passphrase, random salt) with a server-side pepper as the Argon2
 * secret value, so a stolen database alone cannot be attacked offline. The data is encrypted with AES-256-GCM and a
 * random nonce; the authenticated data is the doctor id and the kind, so a row cannot be moved to another doctor or kind.
 */
public final class SecretSealer {

  public static final int MIN_PEPPER_BYTES = 32;
  static final int MEMORY_KIB = 65_536;
  static final int ITERATIONS = 3;
  static final int PARALLELISM = 1;
  static final int SALT_BYTES = 16;
  static final int NONCE_BYTES = 12;
  private static final int KEY_BYTES = 32;
  private static final int TAG_BITS = 128;
  /** Bounds for parameters read back from storage, so a damaged row cannot ask for absurd work. */
  private static final int MAX_MEMORY_KIB = 1 << 17;
  private static final int MAX_ITERATIONS = 6;
  private static final int MAX_PARALLELISM = 4;

  private final byte[] pepper;
  private final SecureRandom random = new SecureRandom();

  public SecretSealer(byte[] pepper) {
    if (pepper == null || pepper.length < MIN_PEPPER_BYTES) {
      throw new IllegalArgumentException("The pepper must have at least " + MIN_PEPPER_BYTES + " bytes");
    }
    this.pepper = pepper.clone();
  }

  SealedSecret seal(UUID doctorId, SecretKind kind, String passphrase, byte[] plaintext, Map<String, String> metadata,
      Instant now) {
    byte[] salt = new byte[SALT_BYTES];
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(salt);
    random.nextBytes(nonce);
    byte[] key = derive(passphrase, salt, MEMORY_KIB, ITERATIONS, PARALLELISM);
    try {
      byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, key, nonce, aad(doctorId, kind), plaintext);
      return new SealedSecret(doctorId, kind, salt, nonce, ciphertext, MEMORY_KIB, ITERATIONS, PARALLELISM, metadata, now);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot seal the secret", e);
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /** The plaintext; the caller clears it after use. */
  byte[] open(SealedSecret sealed, String passphrase) throws CannotOpenException {
    if (sealed.kdfMemoryKib() < 8 || sealed.kdfMemoryKib() > MAX_MEMORY_KIB || sealed.kdfIterations() < 1
        || sealed.kdfIterations() > MAX_ITERATIONS || sealed.kdfParallelism() < 1
        || sealed.kdfParallelism() > MAX_PARALLELISM || sealed.nonce().length != NONCE_BYTES) {
      throw new CannotOpenException(null);
    }
    byte[] key = derive(passphrase, sealed.salt(), sealed.kdfMemoryKib(), sealed.kdfIterations(), sealed.kdfParallelism());
    try {
      return crypt(Cipher.DECRYPT_MODE, key, sealed.nonce(), aad(sealed.doctorId(), sealed.kind()), sealed.ciphertext());
    } catch (GeneralSecurityException e) {
      throw new CannotOpenException(e);
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  private byte[] derive(String passphrase, byte[] salt, int memoryKib, int iterations, int parallelism) {
    Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
        .withVersion(Argon2Parameters.ARGON2_VERSION_13).withSalt(salt).withSecret(pepper.clone())
        .withMemoryAsKB(memoryKib).withIterations(iterations).withParallelism(parallelism).build();
    byte[] password = passphrase.getBytes(StandardCharsets.UTF_8);
    byte[] key = new byte[KEY_BYTES];
    try {
      Argon2BytesGenerator generator = new Argon2BytesGenerator();
      generator.init(parameters);
      generator.generateBytes(password, key);
      return key;
    } finally {
      Arrays.fill(password, (byte) 0);
      parameters.clear();
    }
  }

  private static byte[] crypt(int mode, byte[] key, byte[] nonce, byte[] aad, byte[] input)
      throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
    cipher.updateAAD(aad);
    return cipher.doFinal(input);
  }

  private static byte[] aad(UUID doctorId, SecretKind kind) {
    return ("laborders-vault-v1|" + doctorId + "|" + kind.name()).getBytes(StandardCharsets.UTF_8);
  }
}
