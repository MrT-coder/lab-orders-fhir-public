package com.jbmllnube.laborders.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Doctor sign-up, login with an opaque bearer token, token lookup and logout. */
public class DoctorAccounts {

  public static final int MIN_PASSWORD_LENGTH = 12;
  static final int MAX_PASSWORD_LENGTH = 128;
  /** RFC 5321 limits a forward path to 256 octets, so a usable address is at most 254 characters. */
  static final int MAX_EMAIL_LENGTH = 254;
  static final int MAX_NAME_LENGTH = 200;
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
  private static final int TOKEN_BYTES = 32;

  private final DoctorRepository doctors;
  private final SessionRepository sessions;
  private final PasswordHasher hasher;
  private final Clock clock;
  private final Duration sessionTtl;
  private final SecureRandom random = new SecureRandom();
  /** Checked when the email is unknown, so a missing account takes as long to refuse as a wrong password. */
  private final String decoyHash;

  public DoctorAccounts(DoctorRepository doctors, SessionRepository sessions, PasswordHasher hasher, Clock clock,
      Duration sessionTtl) {
    this.doctors = doctors;
    this.sessions = sessions;
    this.hasher = hasher;
    this.clock = clock;
    this.sessionTtl = sessionTtl;
    this.decoyHash = hasher.hash("decoy-" + random.nextLong());
  }

  public Doctor signUp(String fullName, String email, String password) {
    Map<String, String> errors = new LinkedHashMap<>();
    String name = fullName == null ? "" : fullName.trim();
    String normalized = normalize(email);
    if (name.isEmpty()) {
      errors.put("fullName", "must not be blank");
    } else if (name.length() > MAX_NAME_LENGTH) {
      errors.put("fullName", "must have at most " + MAX_NAME_LENGTH + " characters");
    }
    if (normalized.length() > MAX_EMAIL_LENGTH) {
      errors.put("email", "must have at most " + MAX_EMAIL_LENGTH + " characters");
    } else if (!EMAIL.matcher(normalized).matches()) {
      errors.put("email", "must be a valid email address");
    }
    if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
      errors.put("password", "must have at least " + MIN_PASSWORD_LENGTH + " characters");
    } else if (password.length() > MAX_PASSWORD_LENGTH) {
      errors.put("password", "must have at most " + MAX_PASSWORD_LENGTH + " characters");
    }
    if (!errors.isEmpty()) {
      throw new InvalidAccountException(errors);
    }
    return doctors.insert(name, normalized, hasher.hash(password), clock.instant());
  }

  public IssuedSession login(String email, String password) {
    Optional<DoctorRepository.StoredDoctor> stored = doctors.findByEmail(normalize(email));
    String candidate = password == null || password.length() > MAX_PASSWORD_LENGTH ? "" : password;
    boolean ok = hasher.matches(candidate, stored.map(DoctorRepository.StoredDoctor::passwordHash).orElse(decoyHash));
    if (stored.isEmpty() || !ok) {
      throw new InvalidCredentialsException();
    }
    byte[] bytes = new byte[TOKEN_BYTES];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    Instant now = clock.instant();
    Instant expiresAt = now.plus(sessionTtl);
    sessions.save(hash(token), stored.get().doctor().id(), now, expiresAt);
    return new IssuedSession(token, expiresAt);
  }

  /** The doctor behind a bearer token, or empty when it is unknown, expired or revoked. */
  public Optional<Doctor> authenticate(String token) {
    return sessions.findDoctor(hash(token), clock.instant());
  }

  public void logout(String token) {
    sessions.delete(hash(token));
  }

  private static String normalize(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }

  private static String hash(String token) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
