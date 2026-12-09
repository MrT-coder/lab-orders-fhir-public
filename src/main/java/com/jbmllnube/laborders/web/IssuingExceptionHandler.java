package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.emr.EmrNotConfiguredException;
import com.jbmllnube.laborders.emr.EmrOrderAlreadyImportedException;
import com.jbmllnube.laborders.emr.EmrOrderNotFoundException;
import com.jbmllnube.laborders.emr.EmrUnavailableException;
import com.jbmllnube.laborders.emr.UnmatchedEmrTestsException;
import com.jbmllnube.laborders.issuing.CertificateNotEnrolledException;
import com.jbmllnube.laborders.issuing.InvalidOrderException;
import com.jbmllnube.laborders.issuing.NoValidationPendingException;
import com.jbmllnube.laborders.issuing.OrderAlreadySignedException;
import com.jbmllnube.laborders.issuing.OrderNotFoundException;
import com.jbmllnube.laborders.issuing.OrderNotSignedException;
import com.jbmllnube.laborders.issuing.ProfileNotEnrolledException;
import com.jbmllnube.laborders.issuing.SigningInProgressException;
import com.jbmllnube.laborders.issuing.SigningMethodNotAvailableException;
import com.jbmllnube.laborders.transactional.ProviderRejectedException;
import com.jbmllnube.laborders.transactional.ProviderUnavailableException;
import com.jbmllnube.laborders.transactional.TermsNotAcceptedException;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.UnresolvedTestsException;
import com.jbmllnube.laborders.patient.DuplicatePatientException;
import com.jbmllnube.laborders.patient.InvalidPatientException;
import com.jbmllnube.laborders.signing.SigningFailedException;
import com.jbmllnube.laborders.vault.WrongPassphraseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Errors of the catalog, patient and order APIs as {@code application/problem+json}. Bad bodies, missing tokens and a
 * locked vault are answered by {@link VaultExceptionHandler}, whose scope includes these controllers.
 */
@RestControllerAdvice(assignableTypes = {CatalogController.class, PatientController.class, OrderController.class,
    OpenMrsController.class})
class IssuingExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(IssuingExceptionHandler.class);

  @ExceptionHandler(InvalidPatientException.class)
  ResponseEntity<ProblemDetail> invalidPatient(InvalidPatientException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Some fields are invalid");
    problem.setProperty("errors", e.errors());
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(InvalidOrderException.class)
  ResponseEntity<ProblemDetail> invalidOrder(InvalidOrderException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    if (!e.errors().isEmpty()) {
      problem.setProperty("errors", e.errors());
    }
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(DuplicatePatientException.class)
  ResponseEntity<ProblemDetail> duplicatePatient(DuplicatePatientException e) {
    return problem(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(UnresolvedTestsException.class)
  ResponseEntity<ProblemDetail> unresolved(UnresolvedTestsException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    problem.setProperty("unmapped", e.unmapped().stream().map(LocalTestCode::toString).toList());
    problem.setProperty("unreviewed", e.unreviewed().stream().map(LocalTestCode::toString).toList());
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
  }

  @ExceptionHandler(OrderNotFoundException.class)
  ResponseEntity<ProblemDetail> notFound(OrderNotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler({OrderAlreadySignedException.class, OrderNotSignedException.class, NoValidationPendingException.class})
  ResponseEntity<ProblemDetail> conflict(RuntimeException e) {
    return problem(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(SigningInProgressException.class)
  ResponseEntity<ProblemDetail> inProgress(SigningInProgressException e) {
    return coded(HttpStatus.CONFLICT, e.getMessage(), "signing-in-progress");
  }

  @ExceptionHandler(TermsNotAcceptedException.class)
  ResponseEntity<ProblemDetail> termsNotCurrent(TermsNotAcceptedException e) {
    return coded(HttpStatus.CONFLICT, e.getMessage(), "terms-not-current");
  }

  @ExceptionHandler(ProfileNotEnrolledException.class)
  ResponseEntity<ProblemDetail> noProfile(ProfileNotEnrolledException e) {
    return coded(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage(), "profile-not-enrolled");
  }

  /** The provider refused the data: the doctor's profile is the usual cause. Names fields, never values. */
  @ExceptionHandler(ProviderRejectedException.class)
  ResponseEntity<ProblemDetail> providerRejected(ProviderRejectedException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
        "The signature provider did not accept the request data; check your transactional profile");
    problem.setProperty("code", "provider-rejected");
    if (!e.fields().isEmpty()) {
      problem.setProperty("fields", e.fields());
    }
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
  }

  @ExceptionHandler(ProviderUnavailableException.class)
  ResponseEntity<ProblemDetail> providerUnavailable(ProviderUnavailableException e) {
    LOG.warn("transactional signature provider unavailable: {}", e.getMessage());
    return coded(HttpStatus.BAD_GATEWAY, "The signature provider could not be reached or did not answer properly",
        "signature-provider-unavailable");
  }

  @ExceptionHandler(CertificateNotEnrolledException.class)
  ResponseEntity<ProblemDetail> noCertificate(CertificateNotEnrolledException e) {
    return problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
  }

  @ExceptionHandler(SigningMethodNotAvailableException.class)
  ResponseEntity<ProblemDetail> notImplemented(SigningMethodNotAvailableException e) {
    return problem(HttpStatus.NOT_IMPLEMENTED, e.getMessage());
  }

  /** The passphrase is not the session token, so this carries no {@code WWW-Authenticate}; clients tell it apart by code. */
  @ExceptionHandler(WrongPassphraseException.class)
  ResponseEntity<ProblemDetail> wrongPassphrase(WrongPassphraseException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "The passphrase was not accepted");
    problem.setProperty("code", "wrong-passphrase");
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(problem);
  }

  @ExceptionHandler(SigningFailedException.class)
  ResponseEntity<ProblemDetail> signingFailed(SigningFailedException e) {
    LOG.warn("signing failed: {}", e.getClass().getSimpleName());
    return problem(HttpStatus.BAD_GATEWAY, "The signing service could not sign the order");
  }

  @ExceptionHandler(EmrNotConfiguredException.class)
  ResponseEntity<ProblemDetail> emrOff(EmrNotConfiguredException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    problem.setProperty("code", "openmrs-not-configured");
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
  }

  @ExceptionHandler(EmrOrderNotFoundException.class)
  ResponseEntity<ProblemDetail> emrOrderNotFound(EmrOrderNotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler(EmrOrderAlreadyImportedException.class)
  ResponseEntity<ProblemDetail> alreadyImported(EmrOrderAlreadyImportedException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    if (e.orderId() != null) {
      problem.setProperty("orderId", e.orderId());
    }
    return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
  }

  @ExceptionHandler(UnmatchedEmrTestsException.class)
  ResponseEntity<ProblemDetail> unmatched(UnmatchedEmrTestsException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    problem.setProperty("unmatched", e.unmatched());
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
  }

  @ExceptionHandler(EmrUnavailableException.class)
  ResponseEntity<ProblemDetail> emrUnavailable(EmrUnavailableException e) {
    LOG.warn("OpenMRS unavailable: {}", e.getMessage());
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "OpenMRS could not be read");
    problem.setProperty("code", "openmrs-unavailable");
    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(problem);
  }

  private static ResponseEntity<ProblemDetail> coded(HttpStatus status, String detail, String code) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty("code", code);
    return ResponseEntity.status(status).body(problem);
  }

  private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
    return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
  }
}
