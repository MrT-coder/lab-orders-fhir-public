package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.openmrs.StubOpenMrs;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * S2, S5: a doctor imports their own OpenMRS lab orders. OpenMRS is a stub that answers with responses captured from a
 * live OpenMRS 3 backend; the doctor's id sits in the provider attribute of its {@code admin} provider.
 */
class OpenMrsImportApiTest extends IssuingApiTestBase {

  private static final String PROBLEM = "application/problem+json";
  private static final StubOpenMrs OPENMRS = start();

  private static StubOpenMrs start() {
    try {
      return new StubOpenMrs();
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void openMrsProperties(DynamicPropertyRegistry registry) {
    registry.add("laborders.openmrs.base-url", OPENMRS::baseUrl);
    registry.add("laborders.openmrs.username", () -> StubOpenMrs.USERNAME);
    registry.add("laborders.openmrs.password", () -> StubOpenMrs.PASSWORD);
    registry.add("laborders.openmrs.provider-attribute-type", () -> StubOpenMrs.ATTRIBUTE_TYPE);
  }

  @Autowired
  JdbcClient jdbc;

  @AfterAll
  static void stop() {
    OPENMRS.close();
  }

  @AfterEach
  void reset() {
    OPENMRS.reset();
  }

  /** A doctor whose id is the one OpenMRS holds on its admin provider. */
  private SignedIn linkedDoctor() throws Exception {
    SignedIn doctor = signUpAndLogin();
    OPENMRS.doctorId(doctor.id().toString());
    return doctor;
  }

  private MockHttpServletRequestBuilder list(SignedIn doctor) {
    return get("/api/openmrs/orders").header("Authorization", doctor.bearer());
  }

  private MockHttpServletRequestBuilder importOrder(SignedIn doctor, String openmrsOrderId) {
    return post("/api/openmrs/orders/" + openmrsOrderId + "/import").header("Authorization", doctor.bearer());
  }

  private JsonNode listed(SignedIn doctor) throws Exception {
    return JSON.readTree(mvc.perform(list(doctor)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  }

  private static JsonNode find(JsonNode orders, String id) {
    for (JsonNode order : orders) {
      if (order.get("id").asText().equals(id)) {
        return order;
      }
    }
    throw new AssertionError("No order " + id + " in " + orders);
  }

  @Test
  void listsTheOrdersOfTheProviderThatHoldsTheDoctorIdWithTheirTestMatches() throws Exception {
    SignedIn doctor = linkedDoctor();

    JsonNode orders = listed(doctor);

    assertThat(orders).hasSize(3);
    JsonNode both = find(orders, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE);
    assertThat(both.get("patient").get("name").asText()).isEqualTo("Betty Williams");
    assertThat(both.get("patient").get("birthDate").asText()).isEqualTo("1984-03-12");
    assertThat(both.get("patient").get("gender").asText()).isEqualTo("female");
    assertThat(both.get("date").asText()).isNotBlank();
    assertThat(both.get("importable").asBoolean()).isTrue();
    assertThat(both.has("importedOrderId")).isFalse();
    assertThat(both.get("tests")).hasSize(2).allSatisfy(t -> assertThat(t.get("matched").asBoolean()).isTrue());
    JsonNode glucose = both.get("tests").findParents("localCode").stream()
        .filter(t -> t.get("localCode").asText().equals("GLU")).findFirst().orElseThrow();
    assertThat(glucose.get("loincCode").asText()).isEqualTo("2345-7");
    assertThat(glucose.get("display").asText()).isEqualTo("Serum glucose");
    assertThat(glucose.get("catalogName").asText()).isEqualTo("Glucosa");

    JsonNode unmatched = find(orders, StubOpenMrs.ENCOUNTER_UNMATCHED);
    assertThat(unmatched.get("importable").asBoolean()).isFalse();
    assertThat(unmatched.get("tests")).hasSize(3);
    JsonNode albumin = byDisplay(unmatched, "Albumin, human");
    assertThat(albumin.get("matched").asBoolean()).isFalse();
    assertThat(albumin.get("reason").asText()).isEqualTo("no-loinc");
    JsonNode phosphatase = byDisplay(unmatched, "Acid phosphatase blood test in blood (units/L)");
    assertThat(phosphatase.get("reason").asText()).isEqualTo("not-orderable");
    assertThat(phosphatase.get("loincCode").asText()).isEqualTo("1711-1");
  }

  private static JsonNode byDisplay(JsonNode order, String display) {
    for (JsonNode test : order.get("tests")) {
      if (test.get("display").asText().equals(display)) {
        return test;
      }
    }
    throw new AssertionError(display);
  }

  @Test
  void aDoctorWhoseIdIsOnNoProviderSeesNothingAndCannotImportAnotherDoctorsOrder() throws Exception {
    SignedIn linked = linkedDoctor();
    SignedIn other = signUpAndLogin();
    assertThat(listed(linked)).hasSize(3);

    // The stub's provider attribute still holds the linked doctor's id, so the other doctor has no provider.
    assertThat(listed(other)).isEmpty();
    mvc.perform(importOrder(other, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE)).andExpect(status().isNotFound())
        .andExpect(header().string("Content-Type", PROBLEM));
    assertThat(count(other)).isZero();
  }

  @Test
  void importingCreatesThePendingOrderThroughTheSamePathAsThePostOrdersEndpoint() throws Exception {
    SignedIn doctor = linkedDoctor();

    String body = mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE)).andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("PENDING_SIGNATURE")).andReturn().getResponse().getContentAsString();

    JsonNode order = JSON.readTree(body);
    String id = order.get("id").asText();
    assertThat(order.get("signingUrl").asText()).isEqualTo("http://spa.example.test/orders/" + id + "/sign");
    assertThat(order.get("patient").get("name").asText()).isEqualTo("Betty Williams");
    assertThat(order.get("tests")).extracting(t -> t.get("localCode").asText()).containsExactlyInAnyOrder("GLU", "CREA");
    assertThat(order.get("tests")).extracting(t -> t.get("loincCode").asText()).containsExactlyInAnyOrder("2345-7", "2160-0");
    // It is a normal order of the doctor: the order list and the document are the ones POST /api/orders produces.
    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer())).andExpect(status().isOk());
    String xml = jdbc.sql("SELECT document_xml FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .single();
    assertThat(xml).contains("2345-7").contains("2160-0").contains("Betty").contains("Dra. Issuing")
        .doesNotContain("Signature").doesNotContain("Super User");
    assertThat(jdbc.sql("SELECT openmrs_order_id FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .single()).isEqualTo(StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE);
  }

  @Test
  void anImportedOrderCanBeSignedLikeAnyOther() throws Exception {
    SignedIn doctor = linkedDoctor();
    enrollCertificate(doctor, "CN=Dra Issuing");
    String id = JSON.readTree(mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_CREATININE)).andExpect(status().isCreated())
        .andReturn().getResponse().getContentAsString()).get("id").asText();

    mvc.perform(post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("method", "own-certificate", "passphrase", PASSPHRASE))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.link").value(org.hamcrest.Matchers.startsWith("shlink:/")));
  }

  @Test
  void theSameOpenMrsOrderCannotBeImportedTwiceByTheSameDoctor() throws Exception {
    SignedIn doctor = linkedDoctor();
    String first = JSON.readTree(mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

    mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE)).andExpect(status().isConflict())
        .andExpect(header().string("Content-Type", PROBLEM)).andExpect(jsonPath("$.orderId").value(first));

    assertThat(count(doctor)).isEqualTo(1);
    JsonNode again = find(listed(doctor), StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE);
    assertThat(again.get("importedOrderId").asText()).isEqualTo(first);
    assertThat(again.get("importable").asBoolean()).isFalse();
  }

  @Test
  void importedIdsAreScopedToTheDoctor_anotherDoctorsProviderHoldingTheSameEncounterIsStillImportable() throws Exception {
    SignedIn a = signUpAndLogin();
    SignedIn b = signUpAndLogin();
    // A's provider and B's provider both hold the same OpenMRS encounter (the stub serves the same orders to both).
    OPENMRS.doctorId(a.id().toString()).secondDoctorId(b.id().toString());
    String aOrder = JSON.readTree(mvc.perform(importOrder(a, StubOpenMrs.ENCOUNTER_CREATININE)).andExpect(status().isCreated())
        .andReturn().getResponse().getContentAsString()).get("id").asText();

    JsonNode forB = find(listed(b), StubOpenMrs.ENCOUNTER_CREATININE);
    assertThat(forB.has("importedOrderId")).isFalse();
    assertThat(forB.get("importable").asBoolean()).isTrue();

    String bOrder = JSON.readTree(mvc.perform(importOrder(b, StubOpenMrs.ENCOUNTER_CREATININE)).andExpect(status().isCreated())
        .andReturn().getResponse().getContentAsString()).get("id").asText();
    assertThat(bOrder).isNotEqualTo(aOrder);
    mvc.perform(importOrder(b, StubOpenMrs.ENCOUNTER_CREATININE)).andExpect(status().isConflict())
        .andExpect(jsonPath("$.orderId").value(bOrder));
    assertThat(find(listed(a), StubOpenMrs.ENCOUNTER_CREATININE).get("importedOrderId").asText()).isEqualTo(aOrder);
  }

  @Test
  void twoConcurrentImportsOfTheSameOrderCreateOneOrder() throws Exception {
    SignedIn doctor = linkedDoctor();
    var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
    try {
      List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
      for (int i = 0; i < 4; i++) {
        results.add(pool.submit(() -> mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_CREATININE)).andReturn()
            .getResponse().getStatus()));
      }
      List<Integer> statuses = new java.util.ArrayList<>();
      for (var f : results) {
        statuses.add(f.get());
      }
      assertThat(statuses).containsOnly(201, 409).filteredOn(s -> s == 201).hasSize(1);
    } finally {
      pool.shutdownNow();
    }
    assertThat(count(doctor)).isEqualTo(1);
  }

  @Test
  void anOrderWhoseTestsHaveNoLoincOrAreNotOnTheMenuIsRefusedNamingThem() throws Exception {
    SignedIn doctor = linkedDoctor();

    mvc.perform(importOrder(doctor, StubOpenMrs.ENCOUNTER_UNMATCHED)).andExpect(status().isUnprocessableContent())
        .andExpect(header().string("Content-Type", PROBLEM))
        .andExpect(jsonPath("$.unmatched.length()").value(2))
        .andExpect(jsonPath("$.unmatched[?(@.display == 'Albumin, human')].reason").value("no-loinc"))
        .andExpect(jsonPath("$.unmatched[?(@.display == 'Acid phosphatase blood test in blood (units/L)')].loincCode")
            .value("1711-1"))
        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Albumin, human")));

    assertThat(count(doctor)).isZero();
  }

  @Test
  void anUnknownOpenMrsOrderIs404() throws Exception {
    SignedIn doctor = linkedDoctor();
    mvc.perform(importOrder(doctor, UUID.randomUUID().toString())).andExpect(status().isNotFound());
    mvc.perform(importOrder(doctor, "x".repeat(300))).andExpect(status().isNotFound());
  }

  @Test
  void bothEndpointsNeedTheBearerToken() throws Exception {
    mvc.perform(get("/api/openmrs/orders")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/openmrs/orders/" + StubOpenMrs.ENCOUNTER_CREATININE + "/import"))
        .andExpect(status().isUnauthorized());
    assertThat(OPENMRS.seen()).isEmpty();
  }

  @Test
  void theDoctorSendsNoOpenMrsCredentialAndTheServiceAccountIsUsedOnEveryCall() throws Exception {
    SignedIn doctor = linkedDoctor();
    listed(doctor);

    assertThat(OPENMRS.seen()).isNotEmpty().allSatisfy(s -> assertThat(s.authorization()).startsWith("Basic "));
  }

  @Test
  void anOpenMrsThatCannotBeReadIsA502WithoutLeakingCredentialsInTheAnswerOrTheLogs() throws Exception {
    SignedIn doctor = linkedDoctor();
    OPENMRS.failWith(503);
    Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    root.addAppender(logs);
    try {
      String body = mvc.perform(list(doctor)).andExpect(status().isBadGateway())
          .andExpect(header().string("Content-Type", PROBLEM)).andExpect(jsonPath("$.code").value("openmrs-unavailable"))
          .andReturn().getResponse().getContentAsString();
      assertThat(body).doesNotContain(StubOpenMrs.PASSWORD).doesNotContain(StubOpenMrs.USERNAME);
    } finally {
      root.detachAppender(logs);
    }
    assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
        .noneMatch(m -> m.contains(StubOpenMrs.PASSWORD) || m.contains("c2VydmljZS1hY2NvdW50"));
  }

  private int count(SignedIn doctor) {
    return jdbc.sql("SELECT count(*) FROM orders WHERE doctor_id = ?").param(doctor.id()).query(Integer.class).single();
  }
}
