package com.jbmllnube.laborders.account;

import java.time.Instant;
import java.util.Optional;

/** Port: where doctor accounts live. Emails are stored already normalized. */
public interface DoctorRepository {

  /** @throws DuplicateEmailException when the email is already registered */
  Doctor insert(String fullName, String email, String passwordHash, Instant now);

  Optional<StoredDoctor> findByEmail(String email);

  /** A doctor with the stored hash, for login only. */
  record StoredDoctor(Doctor doctor, String passwordHash) {}
}
