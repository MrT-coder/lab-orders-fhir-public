package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.account.DoctorAccounts;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** The one place that reads an {@code Authorization: Bearer} header and finds the doctor behind it. */
@Component
@Profile("!receiver")
class BearerAuth {

  private static final String BEARER = "Bearer ";

  private final DoctorAccounts accounts;

  BearerAuth(DoctorAccounts accounts) {
    this.accounts = accounts;
  }

  record Authenticated(String token, Doctor doctor) {}

  /** The authenticated doctor, or {@link NotAuthenticatedException} when the header is missing, unknown or expired. */
  Authenticated authenticate(String authorization) {
    if (authorization == null || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
      throw new NotAuthenticatedException();
    }
    String token = authorization.substring(BEARER.length()).trim();
    Optional<Doctor> doctor = token.isEmpty() ? Optional.empty() : accounts.authenticate(token);
    return new Authenticated(token, doctor.orElseThrow(NotAuthenticatedException::new));
  }

  static final class NotAuthenticatedException extends RuntimeException {
    NotAuthenticatedException() {
      super("Missing, unknown or expired token");
    }
  }
}
