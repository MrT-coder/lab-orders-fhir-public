package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.account.DuplicateEmailException;
import com.jbmllnube.laborders.account.InvalidAccountException;
import com.jbmllnube.laborders.account.InvalidCredentialsException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errors of the account API as {@code application/problem+json}. Scoped to that controller only. */
@RestControllerAdvice(assignableTypes = AccountController.class)
class AccountExceptionHandler {

  @ExceptionHandler(InvalidAccountException.class)
  ResponseEntity<ProblemDetail> invalid(InvalidAccountException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Some fields are invalid");
    problem.setProperty("errors", e.errors());
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
    return ResponseEntity.badRequest()
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The request body is not valid JSON"));
  }

  @ExceptionHandler(DuplicateEmailException.class)
  ResponseEntity<ProblemDetail> duplicate(DuplicateEmailException e) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage()));
  }

  @ExceptionHandler(InvalidCredentialsException.class)
  ResponseEntity<ProblemDetail> badCredentials(InvalidCredentialsException e) {
    return unauthorized(e.getMessage());
  }

  @ExceptionHandler(BearerAuth.NotAuthenticatedException.class)
  ResponseEntity<ProblemDetail> notAuthenticated(BearerAuth.NotAuthenticatedException e) {
    return unauthorized(e.getMessage());
  }

  static ResponseEntity<ProblemDetail> unauthorized(String detail) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, detail));
  }
}
