package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;

/** S2, S6: the open issuing port. A FHIR source order or the SPA's simple body becomes a pending order. */
class OrderApiTest extends IssuingApiTestBase {

  private static final String PROBLEM = "application/problem+json";

  @Autowired
  JdbcClient jdbc;

  @Test
  void aFhirSourceOrderWithMoreThan100TestsIsA400() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String[] codes = new String[101];
    java.util.Arrays.fill(codes, "GLU");
    mvc.perform(fhirOrder(doctor, codes)).andExpect(status().isBadRequest());
  }

  @Test
  void aFhirSourceOrderBecomesAPendingOrderWithASigningLink() throws Exception {
    SignedIn doctor = signUpAndLogin();

    String body = mvc.perform(fhirOrder(doctor, "GLU", "HGB")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("PENDING_SIGNATURE")).andReturn().getResponse().getContentAsString();

    JsonNode order = JSON.readTree(body);
    String id = order.get("id").asText();
    assertThat(order.get("signingUrl").asText()).isEqualTo("http://spa.example.test/orders/" + id + "/sign");
    assertThat(order.get("createdAt").asText()).isNotBlank();
    assertThat(order.get("patient").get("name").asText()).isEqualTo("Ana Synthetic");
    assertThat(order.get("patient").get("identifier").asText()).isEqualTo("MRN-0001");
    assertThat(order.get("tests")).hasSize(2);
    assertThat(order.get("tests").get(0).get("localSystem").asText()).isEqualTo("urn:example:clinic-tests");
    assertThat(order.get("tests").get(0).get("localCode").asText()).isEqualTo("GLU");
    assertThat(order.get("tests").get(0).get("loincCode").asText()).isEqualTo("2345-7");
    assertThat(order.get("tests").get(0).get("loincDisplay").asText()).isEqualTo("Glucose [Mass/volume] in Serum or Plasma");
    assertThat(order.get("tests").get(1).get("loincCode").asText()).isEqualTo("718-7");
    assertThat(order.has("link")).isFalse();

    // The unsigned document is what waits for the signature.
    String xml = documentXml(id);
    assertThat(xml).contains("2345-7").contains("718-7").doesNotContain("Signature");
    assertThat(jdbc.sql("SELECT status FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class).single())
        .isEqualTo("PENDING_SIGNATURE");
  }

  @Test
  void theSimpleBodyOfTheSpaGivesTheSameTestsAndTheSameDocumentShape() throws Exception {
    SignedIn doctor = signUpAndLogin();
    JsonNode patient = createPatient(doctor, "Ana", "Synthetic", "1712345678");

    JsonNode fromFhir = JSON.readTree(mvc.perform(fhirOrder(doctor, "GLU", "HGB", "TSH")).andExpect(status().isCreated())
        .andReturn().getResponse().getContentAsString());
    JsonNode fromSpa = JSON.readTree(mvc.perform(simpleOrder(doctor, patient.get("id").asText(), List.of("GLU", "HGB", "TSH")))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_SIGNATURE")).andReturn()
        .getResponse().getContentAsString());

    assertThat(fromSpa.get("tests")).isEqualTo(fromFhir.get("tests"));
    assertThat(fromSpa.get("signingUrl").asText()).endsWith("/sign").contains(fromSpa.get("id").asText());
    assertThat(fromSpa.get("patient").get("id").asText()).isEqualTo(patient.get("id").asText());
    assertThat(fromSpa.get("patient").get("name").asText()).isEqualTo("Ana Synthetic");
    assertThat(shape(documentXml(fromSpa.get("id").asText()))).isEqualTo(shape(documentXml(fromFhir.get("id").asText())));
    // The requester of the SPA order is the signed-in doctor.
    assertThat(documentXml(fromSpa.get("id").asText())).contains("Dra. Issuing");
  }

  @Test
  void theSimpleBodyKeepsTheNote() throws Exception {
    SignedIn doctor = signUpAndLogin();
    JsonNode patient = createPatient(doctor, "Ana", "Synthetic", "1712345678");

    mvc.perform(post("/api/orders").header("Authorization", doctor.bearer()).contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("patientId", patient.get("id").asText(), "tests", List.of("GLU"),
            "note", "fasting"))))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.note").value("fasting"));
  }

  @Test
  void testsWithoutAReviewedLoincAreRefusedWith422NamingThem() throws Exception {
    SignedIn doctor = signUpAndLogin();
    JsonNode patient = createPatient(doctor, "Ana", "Synthetic", "1712345678");

    // EMO is only proposed, COPRO has no mapping, NOPE is not in the catalog.
    mvc.perform(simpleOrder(doctor, patient.get("id").asText(), List.of("GLU", "EMO", "COPRO", "NOPE")))
        .andExpect(status().isUnprocessableContent()).andExpect(header().string("Content-Type", PROBLEM))
        .andExpect(jsonPath("$.unreviewed[0]").value("urn:example:clinic-tests|EMO"))
        .andExpect(jsonPath("$.unmapped[0]").value("urn:example:clinic-tests|COPRO"))
        .andExpect(jsonPath("$.unmapped[1]").value("urn:example:clinic-tests|NOPE"))
        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("COPRO")));
    mvc.perform(fhirOrder(doctor, "GLU", "EMO")).andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.unreviewed[0]").value("urn:example:clinic-tests|EMO"));

    assertThat(count(doctor)).isZero();
  }

  @Test
  void anOpenMrsOrderWithCodesTheCatalogDoesNotKnowIsRefusedNamingThem() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String recorded = new String(getClass().getResourceAsStream("/openmrs/encounter-lab-order.json").readAllBytes(),
        StandardCharsets.UTF_8);

    mvc.perform(fhirOrderJson(doctor, recorded)).andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.unmapped[?(@ == 'https://cielterminology.org|70445')]").exists());
  }

  @Test
  void badOrderBodiesGet400WithAProblem() throws Exception {
    SignedIn doctor = signUpAndLogin();
    JsonNode patient = createPatient(doctor, "Ana", "Synthetic", "1712345678");

    mvc.perform(fhirOrderJson(doctor, "{not json")).andExpect(status().isBadRequest())
        .andExpect(header().string("Content-Type", PROBLEM));
    // A Bundle with no ServiceRequest, and a resource that is not a Bundle.
    Bundle empty = new Bundle().setType(Bundle.BundleType.COLLECTION);
    mvc.perform(fhirOrderJson(doctor, FhirContext.forR4().newJsonParser().encodeResourceToString(empty)))
        .andExpect(status().isBadRequest()).andExpect(header().string("Content-Type", PROBLEM));
    mvc.perform(fhirOrderJson(doctor, "{\"resourceType\":\"Patient\"}")).andExpect(status().isBadRequest());

    mvc.perform(simpleOrder(doctor, null, List.of())).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.patientId").exists()).andExpect(jsonPath("$.errors.tests").exists());
    mvc.perform(simpleOrder(doctor, patient.get("id").asText(), List.of("GLU", "GLU")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.tests").exists());
    mvc.perform(simpleOrder(doctor, UUID.randomUUID().toString(), List.of("GLU"))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.patientId").exists());
    mvc.perform(simpleOrder(doctor, "not-a-uuid", List.of("GLU"))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.patientId").exists());
  }

  @Test
  void aDoctorCannotOrderForAnotherDoctorsPatient() throws Exception {
    SignedIn owner = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    JsonNode patient = createPatient(owner, "Ana", "Synthetic", "1712345678");

    mvc.perform(simpleOrder(other, patient.get("id").asText(), List.of("GLU"))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.patientId").exists());
  }

  @Test
  void ordersAreListedNewestFirstAndOnlyForTheirDoctor() throws Exception {
    SignedIn doctor = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    String first = createPendingOrder(doctor, "GLU");
    String second = createPendingOrder(doctor, "HGB");
    createPendingOrder(other, "TSH");

    JsonNode mine = JSON.readTree(mvc.perform(get("/api/orders").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    List<String> ids = new ArrayList<>();
    mine.forEach(o -> ids.add(o.get("id").asText()));
    assertThat(ids).containsExactly(second, first);

    mvc.perform(get("/api/orders/" + first).header("Authorization", doctor.bearer())).andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(first)).andExpect(jsonPath("$.status").value("PENDING_SIGNATURE"))
        .andExpect(jsonPath("$.tests[0].localCode").value("GLU"));
  }

  @Test
  void anotherDoctorsOrderIsNotFound() throws Exception {
    SignedIn owner = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    String id = createPendingOrder(owner, "GLU");

    mvc.perform(get("/api/orders/" + id).header("Authorization", other.bearer())).andExpect(status().isNotFound())
        .andExpect(header().string("Content-Type", PROBLEM));
    mvc.perform(get("/api/orders/" + UUID.randomUUID()).header("Authorization", owner.bearer()))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/not-a-uuid").header("Authorization", owner.bearer())).andExpect(status().isNotFound());
  }

  @Test
  void orderEndpointsNeedAToken() throws Exception {
    mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/orders/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/orders").contentType(FHIR_JSON).content("{}")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
  }

  private long count(SignedIn doctor) {
    return jdbc.sql("SELECT count(*) FROM orders WHERE doctor_id = ?").param(doctor.id()).query(Long.class).single();
  }

  private String documentXml(String id) {
    return jdbc.sql("SELECT document_xml FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class).single();
  }

  /** What two documents must share: the order of their resources and the codings of their tests. */
  private static List<String> shape(String xml) {
    Bundle document = OrderDocumentXml.read(xml);
    List<String> shape = new ArrayList<>();
    document.getEntry().forEach(e -> {
      shape.add(e.getResource().fhirType());
      if (e.getResource() instanceof ServiceRequest request) {
        request.getCode().getCoding().forEach(c -> shape.add(c.getSystem() + "|" + c.getCode() + "|" + c.getDisplay()));
      }
    });
    return shape;
  }
}
