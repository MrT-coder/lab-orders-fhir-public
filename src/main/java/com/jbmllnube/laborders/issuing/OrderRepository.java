package com.jbmllnube.laborders.issuing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port: orders are stored per doctor and every query is scoped to one. */
public interface OrderRepository {

  /** Stores a new pending order with its unsigned document. */
  default void insert(Order order, String documentXml) {
    insert(order, documentXml, null);
  }

  /**
   * Stores a new pending order imported from an OpenMRS order ({@code openmrsOrderId}, or null for none).
   *
   * @throws com.jbmllnube.laborders.emr.EmrOrderAlreadyImportedException when the doctor already imported that id
   */
  void insert(Order order, String documentXml, String openmrsOrderId);

  /** The orders this doctor created from the given OpenMRS order ids, by OpenMRS id. */
  java.util.Map<String, UUID> importedOpenMrsOrders(UUID doctorId, java.util.Collection<String> openmrsOrderIds);

  Optional<Order> find(UUID doctorId, UUID id);

  /** The doctor's orders, newest first. */
  List<Order> list(UUID doctorId);

  /** The unsigned document of an order, as written when it was created. */
  Optional<String> unsignedDocument(UUID doctorId, UUID id);

  /** The QR image of a signed order. */
  Optional<byte[]> qrPng(UUID doctorId, UUID id);

  /** Marks the order signed only if it is still pending; false when it was not (someone signed it first). */
  /**
   * Claims a pending order for one signing attempt, atomically. Returns false when it is signed, another attempt
   * holds a claim newer than {@code staleBefore}, or a transactional request still holds the order (it waits for
   * validation and its release time is after {@code now}).
   */
  boolean claimSigning(UUID doctorId, UUID id, java.time.Instant now, java.time.Instant staleBefore);

  /** The transactional request of the order, if one was ever started. */
  Optional<TransactionalRequest> transactionalRequest(UUID doctorId, UUID id);

  /**
   * Stores a freshly registered request (state AWAITING_VALIDATION, overwriting an older failed or expired one) and
   * drops the signing claim. False when the order is no longer pending.
   */
  boolean recordTransactionalRequest(UUID doctorId, UUID id, TransactionalRequest request);

  /**
   * Claims the awaiting request {@code requestId} (the provider's id, as the caller read it) for one result query,
   * atomically, so only one caller downloads the certificate. False when the order is not awaiting that request (it
   * ended or was restarted meanwhile) or another query holds a claim newer than {@code staleBefore}.
   */
  boolean claimTransactionalPoll(UUID doctorId, UUID id, String requestId, java.time.Instant now,
      java.time.Instant staleBefore);

  /**
   * Ends the awaiting request {@code requestId} as FAILED or EXPIRED with a reason code, drops the claim and the
   * stored link. False when the order no longer awaits that request.
   */
  boolean endTransactionalRequest(UUID doctorId, UUID id, String requestId, TransactionalState state, String reason);

  /** Drops the claim of a failed signing attempt. */
  void releaseSigning(UUID doctorId, UUID id);

  /** As above, and drops the stored validation link. */
  boolean markSigned(UUID doctorId, UUID id, Signature signature, byte[] qrPng);

  /**
   * As {@link #markSigned(UUID, UUID, Signature, byte[])}, but only while the order still awaits the transactional
   * request {@code requestId}: a signing from a request that was replaced meanwhile marks nothing.
   */
  boolean markSignedByRequest(UUID doctorId, UUID id, String requestId, Signature signature, byte[] qrPng);
}
