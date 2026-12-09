package com.jbmllnube.laborders.issuing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An order of one doctor. {@code signature} is null until the order is signed; {@code patientId} when the patient is on file. */
public record Order(UUID id, UUID doctorId, OrderStatus status, UUID patientId, PatientSummary patient,
    List<OrderTest> tests, String note, Instant createdAt, Signature signature) {

  public Order {
    tests = List.copyOf(tests);
  }
}
