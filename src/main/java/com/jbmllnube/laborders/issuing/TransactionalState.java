package com.jbmllnube.laborders.issuing;

/** Where an order's transactional signature request stands. A signed order has no state of its own: it is SIGNED. */
public enum TransactionalState {
  /** Registered; the doctor has to complete the identity validation at the provider. */
  AWAITING_VALIDATION,
  /** Unrecoverable for this request (see the reason); the doctor can start a new one. */
  FAILED,
  /** Nobody finished the validation before the request stopped holding the order; the doctor can start a new one. */
  EXPIRED
}
