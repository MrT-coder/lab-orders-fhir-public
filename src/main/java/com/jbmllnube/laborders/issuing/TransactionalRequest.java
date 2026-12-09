package com.jbmllnube.laborders.issuing;

import java.time.Instant;

/**
 * The transactional signature request of an order. {@code reason} is a machine-readable code, set when the request
 * FAILED or EXPIRED. The link is where the doctor validates their identity; it is not printed by {@link #toString()}.
 */
public record TransactionalRequest(TransactionalState state, String reference, String requestId, String link,
    Instant expiresAt, Instant releaseAt, String reason) {

  @Override
  public String toString() {
    return "TransactionalRequest[state=" + state + ", reference=" + reference + "]";
  }
}
