package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.vault.InvalidSecretException;
import com.jbmllnube.laborders.vault.SecretNotFoundException;
import com.jbmllnube.laborders.vault.VaultLockedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Errors of the vault API as {@code application/problem+json}. A locked vault answers 423 Locked with the time it
 * unlocks. The signing endpoint of the order API calls the vault, so this advice also covers the catalog, patient and
 * order controllers for bad bodies, missing tokens and a locked vault; their own errors are in {@link IssuingExceptionHandler}.
 */
@RestControllerAdvice(assignableTypes = {VaultController.class, CatalogController.class, PatientController.class,
    OrderController.class, OpenMrsController.class, SigningMethodsController.class})
class VaultExceptionHandler {

  @ExceptionHandler(InvalidSecretException.class)
  ResponseEntity<ProblemDetail> invalid(InvalidSecretException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    problem.setProperty("errors", e.errors());
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
    return ResponseEntity.badRequest()
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The request body is not valid JSON"));
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ResponseEntity<ProblemDetail> tooLarge(MaxUploadSizeExceededException e) {
    return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "The upload is too large"));
  }

  @ExceptionHandler(SecretNotFoundException.class)
  ResponseEntity<ProblemDetail> notFound(SecretNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()));
  }

  @ExceptionHandler(VaultLockedException.class)
  ResponseEntity<ProblemDetail> locked(VaultLockedException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.LOCKED, e.getMessage());
    problem.setProperty("lockedUntil", e.lockedUntil());
    return ResponseEntity.status(HttpStatus.LOCKED).body(problem);
  }

  @ExceptionHandler(BearerAuth.NotAuthenticatedException.class)
  ResponseEntity<ProblemDetail> notAuthenticated(BearerAuth.NotAuthenticatedException e) {
    return AccountExceptionHandler.unauthorized(e.getMessage());
  }
}
