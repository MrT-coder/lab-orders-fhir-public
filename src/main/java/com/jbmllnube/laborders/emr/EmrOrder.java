package com.jbmllnube.laborders.emr;

import java.time.Instant;
import java.util.List;
import org.hl7.fhir.r4.model.Patient;

/**
 * The lab orders of one EMR encounter, as the EMR holds them. {@code id} is stable for the group (the OpenMRS
 * encounter), so it is what makes an import idempotent.
 */
public record EmrOrder(String id, Instant date, String ordererName, Patient patient, List<EmrTest> tests) {

  public EmrOrder {
    tests = List.copyOf(tests);
  }

  /** One ordered test: the EMR's order number, its display name and every coding the EMR sent. */
  public record EmrTest(String orderNumber, String display, List<EmrCoding> codings) {

    public EmrTest {
      codings = List.copyOf(codings);
    }
  }

  public record EmrCoding(String system, String code) {}
}
