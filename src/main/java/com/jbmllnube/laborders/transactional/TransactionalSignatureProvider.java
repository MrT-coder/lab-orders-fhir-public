package com.jbmllnube.laborders.transactional;

import com.jbmllnube.laborders.vault.TransactionalProfile;
import java.time.Duration;

/**
 * Port to a transactional signature provider (D14): the doctor proves their identity on the provider's site for one
 * order and the provider hands over a certificate once. The service never keeps what comes back: the certificate and
 * its password are used for one signing and cleared, and any identity or biometric data in the answer is dropped.
 */
public interface TransactionalSignatureProvider {

  /** The terms and conditions currently in force; the requester must see and accept them before a request. */
  Terms currentTerms();

  /**
   * Registers a request for the doctor.
   *
   * @throws TermsNotAcceptedException when the provider refuses the accepted terms
   * @throws ProviderRejectedException when the provider refuses the request data
   * @throws ProviderUnavailableException when the provider cannot be reached or fails
   */
  Registered register(RegistrationRequest request);

  /**
   * Asks for the result of a registered request. The certificate can be taken only once.
   *
   * @throws ProviderRejectedException when the provider refuses the question
   * @throws ProviderUnavailableException when the provider cannot be reached or fails
   */
  ResultOutcome result(String requestId);

  /** Terms in force: their identifier (to send back once accepted) and the HTML to show. */
  record Terms(String id, String contentHtml) {}

  /** What a request carries. {@code profile} is personal data and never printed. */
  record RegistrationRequest(String referenceTransaction, TransactionalProfile profile, String termsId,
      Duration linkLifetime) {

    @Override
    public String toString() {
      return "RegistrationRequest[reference=" + referenceTransaction + ", profile=***]";
    }
  }

  /** A registered request: the provider's id for it and the link where the doctor validates their identity. */
  record Registered(String requestId, String validationLink) {}

  /** What asking for a result can give. */
  sealed interface ResultOutcome {

    /** The doctor has not finished the validation. */
    record NotReady() implements ResultOutcome {}

    /** The certificate was already handed over once; it cannot be taken again. */
    record AlreadyCollected() implements ResultOutcome {}

    /**
     * The provider ended the request in error during the identity validation (for example the civil registry check).
     * {@code code} is the provider's error code of the failed step, only when it is a plain code; null otherwise.
     */
    record ValidationFailed(String code) implements ResultOutcome {}

    /** The provider does not know the request. */
    record Unknown() implements ResultOutcome {}

    /** The certificate (PKCS#12) and its password, taken once. The caller clears both arrays. */
    record Ready(byte[] pkcs12, char[] password) implements ResultOutcome {

      @Override
      public String toString() {
        return "Ready[***]";
      }
    }
  }
}
