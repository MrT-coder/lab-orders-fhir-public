package com.jbmllnube.laborders.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.emr.EmrNotConfiguredException;
import com.jbmllnube.laborders.emr.OpenMrsImport;
import com.jbmllnube.laborders.emr.OpenMrsImport.Candidate;
import com.jbmllnube.laborders.emr.OpenMrsImport.Match;
import com.jbmllnube.laborders.issuing.Order;
import io.swagger.v3.oas.annotations.Operation;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.Patient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Import of the signed-in doctor's own OpenMRS lab orders (S5). The server reads OpenMRS with its configured service
 * account; the doctor's bearer token is the only credential a client sends. Answers 404 when the link is not
 * configured.
 */
@RestController
@RequestMapping("/api/openmrs/orders")
@Profile("!receiver")
class OpenMrsController {

  private static final Logger LOG = LoggerFactory.getLogger(OpenMrsController.class);
  private static final int MAX_ID_LENGTH = 200;

  private final ObjectProvider<OpenMrsImport> imports;
  private final BearerAuth auth;
  private final OrderController orderController;

  OpenMrsController(ObjectProvider<OpenMrsImport> imports, BearerAuth auth, OrderController orderController) {
    this.imports = imports;
    this.auth = auth;
    this.orderController = orderController;
  }

  record PatientView(String name, String identifier, String gender, LocalDate birthDate) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record TestView(String display, String loincCode, boolean matched, String localCode, String catalogName,
      String reason) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record ImportableOrderView(String id, Instant date, PatientView patient, List<TestView> tests, boolean importable,
      UUID importedOrderId) {}

  @GetMapping
  @Operation(summary = "List the signed-in doctor's OpenMRS lab orders that can be imported",
      description = "Active lab orders whose orderer is the OpenMRS Provider that carries this doctor's id in the "
          + "configured provider attribute. Each test is matched to the catalog by its LOINC coding. 404 when the "
          + "OpenMRS link is not configured, 502 when OpenMRS cannot be read.")
  List<ImportableOrderView> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
    Doctor doctor = auth.authenticate(authorization).doctor();
    return use().importable(doctor).stream().map(OpenMrsController::view).toList();
  }

  @PostMapping("/{openmrsOrderId}/import")
  @Operation(summary = "Import one OpenMRS order as a pending order",
      description = "Creates the same pending order as POST /api/orders and returns it with its signingUrl. 404 when "
          + "the order is not one of this doctor's; 409 when it was already imported; 422 listing the tests that "
          + "have no LOINC coding or are not an orderable catalog test.")
  ResponseEntity<OrderController.OrderView> importOrder(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("openmrsOrderId") String openmrsOrderId) {
    Doctor doctor = auth.authenticate(authorization).doctor();
    OpenMrsImport service = use();
    if (openmrsOrderId.length() > MAX_ID_LENGTH) {
      throw new com.jbmllnube.laborders.emr.EmrOrderNotFoundException();
    }
    Order order = service.importOrder(doctor, openmrsOrderId);
    LOG.info("order imported from OpenMRS: order={} doctor={} tests={}", order.id(), doctor.id(), order.tests().size());
    return ResponseEntity.status(HttpStatus.CREATED).body(orderController.view(order));
  }

  private OpenMrsImport use() {
    OpenMrsImport service = imports.getIfAvailable();
    if (service == null) {
      throw new EmrNotConfiguredException();
    }
    return service;
  }

  private static ImportableOrderView view(Candidate c) {
    Patient p = c.order().patient();
    String identifier = p.hasIdentifier() ? p.getIdentifierFirstRep().getValue() : null;
    LocalDate born = null;
    if (p.hasBirthDate()) {
      try {
        born = LocalDate.parse(p.getBirthDateElement().getValueAsString());
      } catch (java.time.DateTimeException e) {
        // a partial or impossible date is left out of the listing
      }
    }
    String gender = p.hasGender() ? p.getGender().toCode() : null;
    return new ImportableOrderView(c.order().id(), c.order().date(),
        new PatientView(p.getNameFirstRep().getNameAsSingleString(), identifier, gender, born),
        c.matches().stream().map(OpenMrsController::view).toList(), c.importable(), c.importedAs());
  }

  private static TestView view(Match m) {
    return new TestView(m.test().display(), m.loincCode(), m.matched(),
        m.matched() ? m.catalogTest().local().code() : null, m.matched() ? m.catalogTest().name() : null, m.reason());
  }
}
