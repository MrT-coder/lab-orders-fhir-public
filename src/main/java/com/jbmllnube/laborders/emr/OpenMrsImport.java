package com.jbmllnube.laborders.emr;

import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.emr.EmrOrder.EmrCoding;
import com.jbmllnube.laborders.emr.EmrOrder.EmrTest;
import com.jbmllnube.laborders.issuing.Order;
import com.jbmllnube.laborders.issuing.Orders;
import com.jbmllnube.laborders.mapping.CatalogTest;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.TestCatalog;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * S5: a doctor imports their own OpenMRS lab orders. Tests are matched to our catalog by the LOINC coding the EMR
 * emits, and the order is created through {@link Orders}, the same path as {@code POST /api/orders}. The order is
 * requested by the signed-in doctor, as on the SPA path; OpenMRS only supplies the patient and the tests.
 */
public class OpenMrsImport {

  /** One test of an importable order: {@code catalogTest} is null when it cannot be ordered here. */
  public record Match(EmrTest test, String loincCode, CatalogTest catalogTest, String reason) {
    public boolean matched() {
      return catalogTest != null;
    }
  }

  /** An OpenMRS order of the doctor with how its tests match; {@code importedAs} is set once it was imported. */
  public record Candidate(EmrOrder order, List<Match> matches, UUID importedAs) {
    public boolean importable() {
      return importedAs == null && matches.stream().allMatch(Match::matched);
    }
  }

  private final EmrOrders emr;
  private final TestCatalog catalog;
  private final Orders orders;

  public OpenMrsImport(EmrOrders emr, TestCatalog catalog, Orders orders) {
    this.emr = emr;
    this.catalog = catalog;
    this.orders = orders;
  }

  public List<Candidate> importable(Doctor doctor) {
    List<EmrOrder> found = emr.activeFor(doctor.id().toString());
    Map<String, UUID> imported = orders.importedOpenMrsOrders(doctor.id(), found.stream().map(EmrOrder::id).toList());
    List<CatalogTest> menu = catalog.tests();
    return found.stream().map(o -> new Candidate(o, match(o, menu), imported.get(o.id()))).toList();
  }

  public Order importOrder(Doctor doctor, String openmrsOrderId) {
    EmrOrder order = emr.activeFor(doctor.id().toString()).stream().filter(o -> o.id().equals(openmrsOrderId))
        .findFirst().orElseThrow(EmrOrderNotFoundException::new);
    List<Match> matches = match(order, catalog.tests());
    List<UnmatchedEmrTestsException.Unmatched> unmatched = matches.stream().filter(m -> !m.matched())
        .map(m -> new UnmatchedEmrTestsException.Unmatched(m.test().display(), m.loincCode(), m.reason())).toList();
    if (!unmatched.isEmpty()) {
      throw new UnmatchedEmrTestsException(unmatched);
    }
    return orders.createFromEmr(doctor, sourceBundle(doctor, order, matches), openmrsOrderId);
  }

  private static List<Match> match(EmrOrder order, List<CatalogTest> menu) {
    List<Match> matches = new ArrayList<>();
    for (EmrTest test : order.tests()) {
      Optional<String> loinc = test.codings().stream()
          .filter(c -> LoincMapping.LOINC_SYSTEM.equals(c.system()) && c.code() != null && !c.code().isBlank())
          .map(EmrCoding::code).findFirst();
      if (loinc.isEmpty()) {
        matches.add(new Match(test, null, null, "no-loinc"));
        continue;
      }
      Optional<CatalogTest> found = menu.stream()
          .filter(t -> t.orderable() && t.mapping().loincCode().equals(loinc.get())).findFirst();
      matches.add(new Match(test, loinc.get(), found.orElse(null), found.isPresent() ? null : "not-orderable"));
    }
    return matches;
  }

  private Bundle sourceBundle(Doctor doctor, EmrOrder order, List<Match> matches) {
    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
    org.hl7.fhir.r4.model.Patient patient = order.patient().copy();
    patient.setId("patient");
    bundle.addEntry().setResource(patient);
    Practitioner practitioner = new Practitioner();
    practitioner.setId("practitioner");
    practitioner.addName(new HumanName().setText(doctor.fullName()));
    bundle.addEntry().setResource(practitioner);
    // Two OpenMRS orders can match the same catalog test; the document lists it once.
    Set<String> seen = new LinkedHashSet<>();
    int n = 0;
    for (Match match : matches) {
      var local = match.catalogTest().local();
      if (!seen.add(local.system() + "|" + local.code())) {
        continue;
      }
      ServiceRequest request = new ServiceRequest();
      request.setId("request-" + (++n));
      request.getCode().addCoding().setSystem(local.system()).setCode(local.code());
      request.setSubject(new Reference("Patient/patient"));
      request.setRequester(new Reference("Practitioner/practitioner"));
      bundle.addEntry().setResource(request);
    }
    return bundle;
  }
}
