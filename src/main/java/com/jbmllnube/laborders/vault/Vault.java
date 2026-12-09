package com.jbmllnube.laborders.vault;

import com.jbmllnube.laborders.signing.SignerCredential;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The doctor's credential vault: seals a PKCS#12 and its password, or the data of a transactional signature request,
 * under a passphrase only the doctor knows (D14). Opening is not an HTTP operation: signing calls
 * {@link #openOwnCertificate} or {@link #openTransactionalProfile} and must clear what it gets after use.
 *
 * <p>Wrong passphrases are counted per doctor; at the limit the vault refuses every passphrase until the lock
 * expires. Nothing secret is ever logged.
 */
public class Vault {

  public static final int MIN_PASSPHRASE_LENGTH = 10;
  public static final int MAX_PASSPHRASE_LENGTH = 128;
  public static final int MAX_PKCS12_BYTES = 64 * 1024;
  private static final Logger LOG = LoggerFactory.getLogger(Vault.class);
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
  private static final Pattern IDENTIFICATION = Pattern.compile("\\d{10}");
  private static final Pattern FINGER_CODE = Pattern.compile("[A-Za-z0-9]{10}");
  private static final Pattern CELLPHONE = Pattern.compile("\\+593\\d{9}");
  private static final String ERR_NOT_BLANK = "must not be blank";

  private final VaultRepository repository;
  private final SecretSealer sealer;
  private final Clock clock;
  private final int maxFailures;
  private final Duration lockDuration;

  public Vault(VaultRepository repository, SecretSealer sealer, Clock clock, int maxFailures, Duration lockDuration) {
    this.repository = repository;
    this.sealer = sealer;
    this.clock = clock;
    this.maxFailures = maxFailures;
    this.lockDuration = lockDuration;
  }

  // ---- enrolment -------------------------------------------------------------------------------------------

  /** Verifies that the PKCS#12 opens with its password and holds a key and a certificate, then seals both. */
  public Enrolled enrollOwnCertificate(UUID doctorId, byte[] pkcs12, String password, String passphrase) {
    Map<String, String> errors = new LinkedHashMap<>();
    Map<String, String> metadata = new LinkedHashMap<>();
    if (pkcs12 == null || pkcs12.length == 0) {
      errors.put("file", "is required");
    } else if (pkcs12.length > MAX_PKCS12_BYTES) {
      errors.put("file", "must have at most " + MAX_PKCS12_BYTES + " bytes");
    }
    if (password == null) {
      errors.put("password", "is required");
    }
    checkPassphrase(passphrase, errors);
    if (!errors.containsKey("file") && !errors.containsKey("password")) {
      readCertificate(pkcs12, password.toCharArray(), metadata, errors);
    }
    if (!errors.isEmpty()) {
      throw new InvalidSecretException(errors);
    }
    byte[] passwordBytes = password.getBytes(StandardCharsets.UTF_8);
    byte[] plain = pack(pkcs12, passwordBytes);
    try {
      return store(doctorId, SecretKind.OWN_CERTIFICATE, passphrase, plain, metadata);
    } finally {
      Arrays.fill(plain, (byte) 0);
      Arrays.fill(passwordBytes, (byte) 0);
    }
  }

  /** Validates the formats FirmaSegura expects, then seals the data; only the last 3 digits of the id stay in clear. */
  public Enrolled enrollTransactionalProfile(UUID doctorId, TransactionalProfile profile, String passphrase) {
    Map<String, String> errors = new LinkedHashMap<>();
    TransactionalProfile clean = validate(profile, errors);
    checkPassphrase(passphrase, errors);
    if (!errors.isEmpty()) {
      throw new InvalidSecretException(errors);
    }
    byte[][] fields = {clean.identificationNumber().getBytes(StandardCharsets.UTF_8),
        clean.fingerCode().getBytes(StandardCharsets.UTF_8), clean.email().getBytes(StandardCharsets.UTF_8),
        clean.cellphoneNumber().getBytes(StandardCharsets.UTF_8), clean.city().getBytes(StandardCharsets.UTF_8),
        clean.address().getBytes(StandardCharsets.UTF_8)};
    byte[] plain = pack(fields);
    String id = clean.identificationNumber();
    Map<String, String> metadata = Map.of("identificationNumber", "*".repeat(id.length() - 3) + id.substring(id.length() - 3));
    try {
      return store(doctorId, SecretKind.TRANSACTIONAL_PROFILE, passphrase, plain, metadata);
    } finally {
      Arrays.fill(plain, (byte) 0);
      for (byte[] field : fields) {
        Arrays.fill(field, (byte) 0);
      }
    }
  }

  // ---- overview and removal --------------------------------------------------------------------------------

  public VaultOverview overview(UUID doctorId) {
    LockState state = repository.lockState(doctorId);
    boolean locked = state.lockedAt(clock.instant());
    return new VaultOverview(repository.findAll(doctorId).stream().map(SealedSecret::info).toList(), locked,
        locked ? state.lockedUntil() : null);
  }

  /** Removes a secret; the passphrase is not needed to destroy data. Throws when there was none. */
  public void delete(UUID doctorId, SecretKind kind) {
    if (!repository.delete(doctorId, kind)) {
      throw new SecretNotFoundException();
    }
  }

  // ---- opening (domain only, for signing) ------------------------------------------------------------------

  /** The doctor's PKCS#12 and password. The caller clears both arrays after use. */
  public SignerCredential openOwnCertificate(UUID doctorId, String passphrase) {
    byte[] plain = unseal(doctorId, SecretKind.OWN_CERTIFICATE, passphrase);
    try {
      byte[][] parts = unpack(plain, 2);
      CharBuffer chars = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(parts[1]));
      char[] password = new char[chars.remaining()];
      chars.get(password);
      Arrays.fill(chars.array(), '\0');
      Arrays.fill(parts[1], (byte) 0);
      return new SignerCredential(parts[0], password);
    } finally {
      Arrays.fill(plain, (byte) 0);
    }
  }

  public TransactionalProfile openTransactionalProfile(UUID doctorId, String passphrase) {
    byte[] plain = unseal(doctorId, SecretKind.TRANSACTIONAL_PROFILE, passphrase);
    try {
      byte[][] parts = unpack(plain, 6);
      TransactionalProfile profile = new TransactionalProfile(text(parts[0]), text(parts[1]), text(parts[2]),
          text(parts[3]), text(parts[4]), text(parts[5]));
      for (byte[] part : parts) {
        Arrays.fill(part, (byte) 0);
      }
      return profile;
    } finally {
      Arrays.fill(plain, (byte) 0);
    }
  }

  private byte[] unseal(UUID doctorId, SecretKind kind, String passphrase) {
    Instant now = clock.instant();
    LockState current = repository.lockState(doctorId);
    if (current.lockedAt(now)) {
      LOG.info("vault locked: doctor={} kind={}", doctorId, kind);
      throw new VaultLockedException(current.lockedUntil());
    }
    SealedSecret sealed = repository.find(doctorId, kind).orElseThrow(SecretNotFoundException::new);
    LockState attempt = repository.reserveAttempt(doctorId, now);
    if (attempt.lockedAt(now)) {
      LOG.info("vault locked: doctor={} kind={}", doctorId, kind);
      throw new VaultLockedException(attempt.lockedUntil());
    }
    if (attempt.failures() > maxFailures) {
      // Attempts that were already in flight used up the limit: lock without deriving a key.
      repository.lock(doctorId, now.plus(lockDuration));
      LOG.warn("vault locked until {}: doctor={}", now.plus(lockDuration), doctorId);
      throw new VaultLockedException(now.plus(lockDuration));
    }
    try {
      if (passphrase == null || passphrase.length() > MAX_PASSPHRASE_LENGTH) {
        throw new CannotOpenException(null);
      }
      byte[] plain = sealer.open(sealed, passphrase);
      repository.reset(doctorId);
      LOG.info("vault opened: doctor={} kind={}", doctorId, kind);
      return plain;
    } catch (CannotOpenException e) {
      LOG.info("vault open failed: doctor={} kind={} failures={}", doctorId, kind, attempt.failures());
      if (attempt.failures() >= maxFailures) {
        repository.lock(doctorId, now.plus(lockDuration));
        LOG.warn("vault locked until {}: doctor={}", now.plus(lockDuration), doctorId);
      }
      throw new WrongPassphraseException();
    }
  }

  // ---- helpers ---------------------------------------------------------------------------------------------

  private Enrolled store(UUID doctorId, SecretKind kind, String passphrase, byte[] plain, Map<String, String> metadata) {
    boolean replaced = repository.find(doctorId, kind).isPresent();
    SealedSecret sealed = sealer.seal(doctorId, kind, passphrase, plain, Collections.unmodifiableMap(metadata), clock.instant());
    repository.save(sealed);
    LOG.info("vault sealed: doctor={} kind={} replaced={}", doctorId, kind, replaced);
    return new Enrolled(sealed.info(), replaced);
  }

  private static void checkPassphrase(String passphrase, Map<String, String> errors) {
    if (passphrase == null || passphrase.length() < MIN_PASSPHRASE_LENGTH) {
      errors.put("passphrase", "must have at least " + MIN_PASSPHRASE_LENGTH + " characters");
    } else if (passphrase.length() > MAX_PASSPHRASE_LENGTH) {
      errors.put("passphrase", "must have at most " + MAX_PASSPHRASE_LENGTH + " characters");
    }
  }

  /** Opens the PKCS#12 to prove it is usable; never says whether the file or the password was the problem. */
  private static void readCertificate(byte[] pkcs12, char[] password, Map<String, String> metadata,
      Map<String, String> errors) {
    try {
      KeyStore store = KeyStore.getInstance("PKCS12");
      store.load(new ByteArrayInputStream(pkcs12), password);
      for (String alias : Collections.list(store.aliases())) {
        Key key = store.isKeyEntry(alias) ? store.getKey(alias, password) : null;
        if (key instanceof PrivateKey && store.getCertificate(alias) instanceof X509Certificate certificate) {
          metadata.put("subject", certificate.getSubjectX500Principal().getName());
          metadata.put("notBefore", certificate.getNotBefore().toInstant().toString());
          metadata.put("notAfter", certificate.getNotAfter().toInstant().toString());
          return;
        }
      }
      errors.put("file", "must hold a private key and its certificate");
    } catch (Exception e) {
      errors.put("file", "is not a PKCS#12 file, or the password is wrong");
    } finally {
      Arrays.fill(password, '\0');
    }
  }

  private static TransactionalProfile validate(TransactionalProfile profile, Map<String, String> errors) {
    TransactionalProfile p = profile == null ? new TransactionalProfile(null, null, null, null, null, null) : profile;
    String id = trim(p.identificationNumber());
    String finger = trim(p.fingerCode());
    String email = trim(p.email());
    String phone = trim(p.cellphoneNumber());
    String city = trim(p.city());
    String address = trim(p.address());
    if (!IDENTIFICATION.matcher(id).matches()) {
      errors.put("identificationNumber", "must be 10 digits");
    }
    if (!FINGER_CODE.matcher(finger).matches()) {
      errors.put("fingerCode", "must be 10 letters or digits");
    }
    if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
      errors.put("email", "must be a valid email address of at most 254 characters");
    }
    if (!CELLPHONE.matcher(phone).matches()) {
      errors.put("cellphoneNumber", "must be +593 followed by 9 digits");
    }
    if (city.isEmpty()) {
      errors.put("city", ERR_NOT_BLANK);
    } else if (city.length() > 100) {
      errors.put("city", "must have at most 100 characters");
    }
    if (address.length() < 15 || address.length() > 100) {
      errors.put("address", "must have between 15 and 100 characters");
    }
    return new TransactionalProfile(id, finger, email, phone, city, address);
  }

  private static String trim(String value) {
    return value == null ? "" : value.trim();
  }

  private static String text(byte[] bytes) {
    return new String(bytes, StandardCharsets.UTF_8);
  }

  /** Length-prefixed chunks, so a value can hold any bytes. */
  private static byte[] pack(byte[]... chunks) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeInt(chunks.length);
      for (byte[] chunk : chunks) {
        out.writeInt(chunk.length);
        out.write(chunk);
      }
      out.flush();
      return bytes.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[][] unpack(byte[] packed, int expected) {
    try {
      DataInputStream in = new DataInputStream(new ByteArrayInputStream(packed));
      if (in.readInt() != expected) {
        throw new IllegalStateException("Unexpected secret layout");
      }
      byte[][] chunks = new byte[expected][];
      for (int i = 0; i < expected; i++) {
        chunks[i] = new byte[in.readInt()];
        in.readFully(chunks[i]);
      }
      return chunks;
    } catch (IOException e) {
      throw new IllegalStateException("Unexpected secret layout", e);
    }
  }
}
