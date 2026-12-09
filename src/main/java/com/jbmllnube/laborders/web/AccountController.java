package com.jbmllnube.laborders.web;

import io.swagger.v3.oas.annotations.Operation;
import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.account.DoctorAccounts;
import com.jbmllnube.laborders.account.InvalidCredentialsException;
import com.jbmllnube.laborders.account.IssuedSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Doctor accounts over HTTP: sign-up, login (bearer token), who am I, logout. Never logs passwords or tokens. */
@RestController
@RequestMapping("/api")
@Profile("!receiver")
class AccountController {

  private static final Logger LOG = LoggerFactory.getLogger(AccountController.class);

  private final DoctorAccounts accounts;
  private final BearerAuth auth;

  AccountController(DoctorAccounts accounts, BearerAuth auth) {
    this.accounts = accounts;
    this.auth = auth;
  }

  record SignUpRequest(String fullName, String email, String password) {}

  record LoginRequest(String email, String password) {}

  record SessionResponse(String token, String tokenType, java.time.Instant expiresAt) {}

  @PostMapping("/doctors")
  @Operation(summary = "Sign up a doctor", description = "Open endpoint. 400 with field errors, 409 when the email is taken.")
  @ResponseStatus(HttpStatus.CREATED)
  Doctor signUp(@RequestBody SignUpRequest request) {
    Doctor doctor = accounts.signUp(request.fullName(), request.email(), request.password());
    LOG.info("doctor signed up: {}", doctor.id());
    return doctor;
  }

  @PostMapping("/sessions")
  @Operation(summary = "Log in", description = "Returns a bearer token for the Authorization header. 401 with a generic message for any wrong email or password.")
  @ResponseStatus(HttpStatus.CREATED)
  SessionResponse login(@RequestBody LoginRequest request) {
    IssuedSession session;
    try {
      session = accounts.login(request.email(), request.password());
    } catch (InvalidCredentialsException e) {
      LOG.info("login failed");
      throw e;
    }
    LOG.info("login ok");
    return new SessionResponse(session.token(), "Bearer", session.expiresAt());
  }

  @GetMapping("/me")
  @Operation(summary = "The signed-in doctor")
  Doctor me(@RequestHeader(value = "Authorization", required = false) String authorization) {
    return auth.authenticate(authorization).doctor();
  }

  @DeleteMapping("/sessions/current")
  @Operation(summary = "Log out", description = "Ends the session of the token used.")
  ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
    accounts.logout(auth.authenticate(authorization).token());
    return ResponseEntity.noContent().build();
  }
}
