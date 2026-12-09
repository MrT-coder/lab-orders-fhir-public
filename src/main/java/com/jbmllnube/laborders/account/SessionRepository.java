package com.jbmllnube.laborders.account;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port: login sessions, keyed by the SHA-256 of the bearer token; the token itself is never stored. */
public interface SessionRepository {

  void save(String tokenHash, UUID doctorId, Instant createdAt, Instant expiresAt);

  /** The doctor of a session that exists and has not expired at {@code now}. */
  Optional<Doctor> findDoctor(String tokenHash, Instant now);

  void delete(String tokenHash);
}
