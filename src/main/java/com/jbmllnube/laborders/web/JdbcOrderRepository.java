package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.emr.EmrOrderAlreadyImportedException;
import com.jbmllnube.laborders.issuing.Order;
import com.jbmllnube.laborders.issuing.OrderRepository;
import com.jbmllnube.laborders.issuing.OrderStatus;
import com.jbmllnube.laborders.issuing.OrderTest;
import com.jbmllnube.laborders.issuing.PatientSummary;
import com.jbmllnube.laborders.issuing.Signature;
import com.jbmllnube.laborders.issuing.TransactionalRequest;
import com.jbmllnube.laborders.issuing.TransactionalState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

class JdbcOrderRepository implements OrderRepository {

  private static final String COLUMNS = "id, doctor_id, status, patient_id, patient_name, patient_identifier, "
      + "patient_birth_date, note, created_at, shl_id, shl_link, shl_exp, signed_at, signer_subject";

  private final JdbcClient jdbc;
  private final TransactionTemplate transaction;

  JdbcOrderRepository(JdbcClient jdbc, TransactionTemplate transaction) {
    this.jdbc = jdbc;
    this.transaction = transaction;
  }

  @Override
  public void insert(Order order, String documentXml, String openmrsOrderId) {
    try {
      insertInTransaction(order, documentXml, openmrsOrderId);
    } catch (org.springframework.dao.DuplicateKeyException e) {
      if (openmrsOrderId == null) {
        throw e;
      }
      throw new EmrOrderAlreadyImportedException(
          importedOpenMrsOrders(order.doctorId(), List.of(openmrsOrderId)).get(openmrsOrderId));
    }
  }

  @Override
  public Map<String, UUID> importedOpenMrsOrders(UUID doctorId, java.util.Collection<String> openmrsOrderIds) {
    Map<String, UUID> imported = new LinkedHashMap<>();
    if (openmrsOrderIds.isEmpty()) {
      return imported;
    }
    jdbc.sql("SELECT openmrs_order_id, id FROM orders WHERE doctor_id = :doctor AND openmrs_order_id IN (:ids)")
        .param("doctor", doctorId).param("ids", openmrsOrderIds).query(rs -> {
          imported.put(rs.getString("openmrs_order_id"), rs.getObject("id", UUID.class));
        });
    return imported;
  }

  private void insertInTransaction(Order order, String documentXml, String openmrsOrderId) {
    transaction.executeWithoutResult(status -> {
      jdbc.sql("INSERT INTO orders (id, doctor_id, status, document_xml, patient_id, patient_name, patient_identifier, "
          + "patient_birth_date, note, created_at, openmrs_order_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
          .params(order.id(), order.doctorId(), order.status().name(), documentXml, order.patientId(),
              order.patient().name(), order.patient().identifier(), order.patient().birthDate(), order.note(),
              time(order.createdAt()), openmrsOrderId)
          .update();
      int position = 0;
      for (OrderTest test : order.tests()) {
        jdbc.sql("INSERT INTO order_tests (order_id, position, local_system, local_code, loinc_code, loinc_display) "
            + "VALUES (?, ?, ?, ?, ?, ?)")
            .params(order.id(), position++, test.localSystem(), test.localCode(), test.loincCode(), test.loincDisplay())
            .update();
      }
    });
  }

  @Override
  public Optional<Order> find(UUID doctorId, UUID id) {
    List<Order> found = jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE doctor_id = ? AND id = ?")
        .params(doctorId, id).query((rs, n) -> order(rs, List.of())).list();
    return found.stream().findFirst().map(o -> withTests(o, tests(List.of(o.id())).getOrDefault(o.id(), List.of())));
  }

  @Override
  public List<Order> list(UUID doctorId) {
    List<Order> orders = jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE doctor_id = ? ORDER BY created_at DESC, id")
        .params(doctorId).query((rs, n) -> order(rs, List.of())).list();
    if (orders.isEmpty()) {
      return orders;
    }
    Map<UUID, List<OrderTest>> tests = tests(orders.stream().map(Order::id).toList());
    return orders.stream().map(o -> withTests(o, tests.getOrDefault(o.id(), List.of()))).toList();
  }

  @Override
  public Optional<String> unsignedDocument(UUID doctorId, UUID id) {
    return jdbc.sql("SELECT document_xml FROM orders WHERE doctor_id = ? AND id = ?").params(doctorId, id)
        .query(String.class).optional();
  }

  @Override
  public Optional<byte[]> qrPng(UUID doctorId, UUID id) {
    return jdbc.sql("SELECT shl_qr_png FROM orders WHERE doctor_id = ? AND id = ? AND shl_qr_png IS NOT NULL")
        .params(doctorId, id).query(byte[].class).optional();
  }

  @Override
  public boolean claimSigning(UUID doctorId, UUID id, java.time.Instant now, java.time.Instant staleBefore) {
    return jdbc.sql("UPDATE orders SET signing_claimed_at = ? WHERE doctor_id = ? AND id = ? "
        + "AND status = 'PENDING_SIGNATURE' AND (signing_claimed_at IS NULL OR signing_claimed_at < ?) "
        + "AND (tx_state IS DISTINCT FROM 'AWAITING_VALIDATION' OR tx_release_at <= ?)")
        .params(time(now), doctorId, id, time(staleBefore), time(now)).update() == 1;
  }

  @Override
  public Optional<TransactionalRequest> transactionalRequest(UUID doctorId, UUID id) {
    return jdbc.sql("SELECT tx_state, tx_reference, tx_request_id, tx_link, tx_expires_at, tx_release_at, tx_reason "
        + "FROM orders WHERE doctor_id = ? AND id = ? AND tx_state IS NOT NULL").params(doctorId, id)
        .query((rs, n) -> new TransactionalRequest(TransactionalState.valueOf(rs.getString("tx_state")),
            rs.getString("tx_reference"), rs.getString("tx_request_id"), rs.getString("tx_link"),
            instant(rs, "tx_expires_at"), instant(rs, "tx_release_at"), rs.getString("tx_reason")))
        .optional();
  }

  @Override
  public boolean recordTransactionalRequest(UUID doctorId, UUID id, TransactionalRequest r) {
    return jdbc.sql("UPDATE orders SET tx_state = 'AWAITING_VALIDATION', tx_reference = ?, tx_request_id = ?, "
        + "tx_link = ?, tx_expires_at = ?, tx_release_at = ?, tx_reason = NULL, signing_claimed_at = NULL "
        + "WHERE doctor_id = ? AND id = ? AND status = 'PENDING_SIGNATURE'")
        .params(r.reference(), r.requestId(), r.link(), time(r.expiresAt()), time(r.releaseAt()), doctorId, id)
        .update() == 1;
  }

  @Override
  public boolean claimTransactionalPoll(UUID doctorId, UUID id, String requestId, Instant now, Instant staleBefore) {
    return jdbc.sql("UPDATE orders SET signing_claimed_at = ? WHERE doctor_id = ? AND id = ? "
        + "AND status = 'PENDING_SIGNATURE' AND tx_state = 'AWAITING_VALIDATION' AND tx_request_id = ? "
        + "AND (signing_claimed_at IS NULL OR signing_claimed_at < ?)")
        .params(time(now), doctorId, id, requestId, time(staleBefore)).update() == 1;
  }

  @Override
  public boolean endTransactionalRequest(UUID doctorId, UUID id, String requestId, TransactionalState state,
      String reason) {
    return jdbc.sql("UPDATE orders SET tx_state = ?, tx_reason = ?, tx_link = NULL, signing_claimed_at = NULL "
        + "WHERE doctor_id = ? AND id = ? AND status = 'PENDING_SIGNATURE' AND tx_state = 'AWAITING_VALIDATION' "
        + "AND tx_request_id = ?").params(state.name(), reason, doctorId, id, requestId).update() == 1;
  }

  @Override
  public void releaseSigning(UUID doctorId, UUID id) {
    jdbc.sql("UPDATE orders SET signing_claimed_at = NULL WHERE doctor_id = ? AND id = ? AND status = 'PENDING_SIGNATURE'")
        .params(doctorId, id).update();
  }

  @Override
  public boolean markSigned(UUID doctorId, UUID id, Signature s, byte[] qrPng) {
    return jdbc.sql("UPDATE orders SET status = 'SIGNED', shl_id = ?, shl_link = ?, shl_exp = ?, shl_qr_png = ?, "
        + "signed_at = ?, signer_subject = ?, signing_claimed_at = NULL, tx_link = NULL "
        + "WHERE doctor_id = ? AND id = ? AND status = 'PENDING_SIGNATURE'")
        .params(s.shlId(), s.link(), time(s.exp()), qrPng, time(s.signedAt()), s.signer(), doctorId, id).update() == 1;
  }

  @Override
  public boolean markSignedByRequest(UUID doctorId, UUID id, String requestId, Signature s, byte[] qrPng) {
    return jdbc.sql("UPDATE orders SET status = 'SIGNED', shl_id = ?, shl_link = ?, shl_exp = ?, shl_qr_png = ?, "
        + "signed_at = ?, signer_subject = ?, signing_claimed_at = NULL, tx_link = NULL "
        + "WHERE doctor_id = ? AND id = ? AND status = 'PENDING_SIGNATURE' AND tx_state = 'AWAITING_VALIDATION' "
        + "AND tx_request_id = ?")
        .params(s.shlId(), s.link(), time(s.exp()), qrPng, time(s.signedAt()), s.signer(), doctorId, id, requestId)
        .update() == 1;
  }

  private Map<UUID, List<OrderTest>> tests(List<UUID> ids) {
    Map<UUID, List<OrderTest>> byOrder = new LinkedHashMap<>();
    jdbc.sql("SELECT order_id, local_system, local_code, loinc_code, loinc_display FROM order_tests "
        + "WHERE order_id IN (:ids) ORDER BY order_id, position").param("ids", ids).query(rs -> {
          byOrder.computeIfAbsent(rs.getObject("order_id", UUID.class), k -> new ArrayList<>())
              .add(new OrderTest(rs.getString("local_system"), rs.getString("local_code"), rs.getString("loinc_code"),
                  rs.getString("loinc_display")));
        });
    return byOrder;
  }

  private static Order withTests(Order o, List<OrderTest> tests) {
    return new Order(o.id(), o.doctorId(), o.status(), o.patientId(), o.patient(), tests, o.note(), o.createdAt(),
        o.signature());
  }

  private static Order order(ResultSet rs, List<OrderTest> tests) throws SQLException {
    Signature signature = rs.getString("shl_link") == null ? null : new Signature(rs.getString("shl_id"),
        rs.getString("shl_link"), instant(rs, "shl_exp"), instant(rs, "signed_at"), rs.getString("signer_subject"));
    return new Order(rs.getObject("id", UUID.class), rs.getObject("doctor_id", UUID.class),
        OrderStatus.valueOf(rs.getString("status")), rs.getObject("patient_id", UUID.class),
        new PatientSummary(rs.getString("patient_name"), rs.getString("patient_identifier"),
            rs.getObject("patient_birth_date", LocalDate.class)),
        tests, rs.getString("note"), instant(rs, "created_at"), signature);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }

  private static OffsetDateTime time(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
