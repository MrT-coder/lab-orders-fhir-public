package com.jbmllnube.laborders.issuing;

import java.time.Instant;

/**
 * Where the signature of an order stands. {@code state} is PENDING (nothing started), AWAITING_VALIDATION, FAILED,
 * EXPIRED or SIGNED. A transactional request that is not finished carries its link and expiry; a failed or expired one
 * its reason code; a signed one the order itself.
 */
public record SignatureStatus(String state, String validationLink, Instant expiresAt, String reason, Order signed) {

  static SignatureStatus pending() {
    return new SignatureStatus("PENDING", null, null, null, null);
  }

  static SignatureStatus signed(Order order) {
    return new SignatureStatus("SIGNED", null, null, null, order);
  }

  static SignatureStatus of(TransactionalRequest request) {
    boolean awaiting = request.state() == TransactionalState.AWAITING_VALIDATION;
    return new SignatureStatus(request.state().name(), awaiting ? request.link() : null,
        awaiting ? request.expiresAt() : null, request.reason(), null);
  }
}
