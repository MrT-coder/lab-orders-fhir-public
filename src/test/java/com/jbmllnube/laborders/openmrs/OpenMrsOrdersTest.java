package com.jbmllnube.laborders.openmrs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbmllnube.laborders.emr.EmrOrder;
import com.jbmllnube.laborders.emr.EmrUnavailableException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** S5: the OpenMRS adapter, against responses captured from a live OpenMRS 3 backend. */
class OpenMrsOrdersTest {

  private static StubOpenMrs openmrs;

  @BeforeAll
  static void start() throws Exception {
    openmrs = new StubOpenMrs();
  }

  @AfterAll
  static void stop() {
    openmrs.close();
  }

  @AfterEach
  void reset() {
    openmrs.reset();
  }

  private OpenMrsOrders adapter(String attributeType) {
    return new OpenMrsOrders(HttpClient.newHttpClient(), URI.create(openmrs.baseUrl() + "/"), StubOpenMrs.USERNAME,
        StubOpenMrs.PASSWORD, attributeType);
  }

  @Test
  void findsTheProviderWhoseAttributeHoldsTheDoctorIdByTypeNameOrUuid() {
    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID))
        .containsExactly(StubOpenMrs.ADMIN_PROVIDER);
    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE_UUID).providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID.toUpperCase()))
        .containsExactly(StubOpenMrs.ADMIN_PROVIDER);
  }

  @Test
  void aDoctorIdNobodyHoldsFindsNoProviderAndAskesForNoOrders() {
    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor("00000000-0000-4000-8000-000000000000")).isEmpty();
    assertThat(openmrs.seen()).noneMatch(s -> s.path().contains("fhir2"));
  }

  @Test
  void anotherAttributeTypeMatchesNothing() {
    assertThat(adapter("Some other attribute").providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID)).isEmpty();
  }

  @Test
  void groupsTheProvidersActiveLabOrdersByEncounterWithTheirPatientAndAllCodings() {
    List<EmrOrder> orders = adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID);

    assertThat(orders).extracting(EmrOrder::id).containsExactlyInAnyOrder(StubOpenMrs.ENCOUNTER_CREATININE,
        StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE, StubOpenMrs.ENCOUNTER_UNMATCHED);
    EmrOrder both = byId(orders, StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE);
    assertThat(both.patient().getNameFirstRep().getNameAsSingleString()).isEqualTo("Betty Williams");
    assertThat(both.patient().getBirthDateElement().getValueAsString()).isEqualTo("1984-03-12");
    assertThat(both.date()).isNotNull();
    assertThat(both.tests()).extracting(EmrOrder.EmrTest::display)
        .containsExactlyInAnyOrder("Serum creatinine (mg/dL)", "Serum glucose");
    assertThat(both.tests().stream().flatMap(t -> t.codings().stream()))
        .contains(new EmrOrder.EmrCoding("http://loinc.org", "2345-7"), new EmrOrder.EmrCoding("http://loinc.org", "2160-0"),
            new EmrOrder.EmrCoding("https://cielterminology.org", "887"));
    EmrOrder unmatched = byId(orders, StubOpenMrs.ENCOUNTER_UNMATCHED);
    assertThat(unmatched.patient().getNameFirstRep().getNameAsSingleString()).isEqualTo("Carlos Mendez");
    assertThat(unmatched.tests()).hasSize(3);
  }

  @Test
  void asksOpenMrsForTheProvidersOrdersAndTheirPatientInOneSearch() {
    adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID);

    assertThat(openmrs.seen()).filteredOn(s -> s.path().equals("/openmrs/ws/fhir2/R4/ServiceRequest")).singleElement()
        .satisfies(s -> assertThat(s.query()).contains("requester=" + StubOpenMrs.ADMIN_PROVIDER)
            .contains("_include=ServiceRequest:patient"));
  }

  @Test
  void sendsBasicAuthFromTheServiceAccountOnEveryRequest() {
    adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID);

    String expected = "Basic " + java.util.Base64.getEncoder()
        .encodeToString((StubOpenMrs.USERNAME + ":" + StubOpenMrs.PASSWORD).getBytes());
    assertThat(openmrs.seen()).isNotEmpty().allSatisfy(s -> assertThat(s.authorization()).isEqualTo(expected));
  }

  @Test
  void followsPagingLinksOnTheConfiguredHostOnly() {
    // The link names a host OpenMRS sees (a container name); the credentials must still go to the configured host.
    openmrs.providerPages(2, "http://openmrs-internal.invalid:8080");

    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID))
        .containsExactly(StubOpenMrs.ADMIN_PROVIDER);
    assertThat(openmrs.seen().stream().filter(s -> s.path().endsWith("/provider")).count()).isEqualTo(3);
  }

  @Test
  void aRefusedServiceAccountIsReportedWithoutTheCredentials() {
    OpenMrsOrders wrong = new OpenMrsOrders(HttpClient.newHttpClient(), URI.create(openmrs.baseUrl()), "someone",
        "wrong-password-xyz", StubOpenMrs.ATTRIBUTE_TYPE);

    assertThatThrownBy(() -> wrong.activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID)).isInstanceOf(EmrUnavailableException.class)
        .hasMessageContaining("refused the service account").hasMessageNotContaining("wrong-password-xyz")
        .hasMessageNotContaining("someone");
  }

  @Test
  void aServerErrorAndAnUnreachableServerAreEmrUnavailable() {
    openmrs.failWith(500);
    assertThatThrownBy(() -> adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor("x")).isInstanceOf(EmrUnavailableException.class)
        .hasMessageContaining("HTTP 500");

    OpenMrsOrders down = new OpenMrsOrders(HttpClient.newHttpClient(), URI.create("http://127.0.0.1:1/openmrs"),
        StubOpenMrs.USERNAME, StubOpenMrs.PASSWORD, StubOpenMrs.ATTRIBUTE_TYPE);
    assertThatThrownBy(() -> down.activeFor("x")).isInstanceOf(EmrUnavailableException.class)
        .hasMessageNotContaining(StubOpenMrs.PASSWORD);
  }

  private static final ObjectMapper JSON = new ObjectMapper();

  private static ObjectNode provider(String uuid, boolean retired, String typeName, boolean voided, String value) {
    ObjectNode p = JSON.createObjectNode().put("uuid", uuid).put("retired", retired);
    ObjectNode attribute = p.putArray("attributes").addObject();
    attribute.putObject("attributeType").put("uuid", "t-" + typeName).put("name", typeName);
    attribute.put("value", value).put("voided", voided);
    return p;
  }

  @Test
  void aVoidedAttributeARetiredProviderAndAnAttributeOfAnotherTypeNeverMatch() {
    openmrs.editProviders(body -> {
      ArrayNode results = body.putArray("results");
      results.add(provider("voided-attribute", false, StubOpenMrs.ATTRIBUTE_TYPE, true, "dr-1"));
      results.add(provider("retired-provider", true, StubOpenMrs.ATTRIBUTE_TYPE, false, "dr-1"));
      results.add(provider("other-type", false, "Some other attribute", false, "dr-1"));
      results.add(provider("the-valid-one", false, StubOpenMrs.ATTRIBUTE_TYPE, false, "dr-1"));
    });

    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).providersOf("dr-1")).containsExactly("the-valid-one");
  }

  @Test
  void aRedirectIsNeverFollowedSoTheCredentialsDoNotLeaveTheConfiguredHost() throws Exception {
    List<String> hitOnTheOtherHost = new CopyOnWriteArrayList<>();
    HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    other.createContext("/", exchange -> {
      hitOnTheOtherHost.add(exchange.getRequestURI().getPath() + " auth=" + exchange.getRequestHeaders().getFirst("Authorization"));
      exchange.sendResponseHeaders(200, -1);
      exchange.close();
    });
    other.start();
    try {
      openmrs.redirectTo("http://127.0.0.1:" + other.getAddress().getPort() + "/stolen");
      OpenMrsOrders redirected = new OpenMrsOrders(OpenMrsOrders.newHttpClient(), URI.create(openmrs.baseUrl()),
          StubOpenMrs.USERNAME, StubOpenMrs.PASSWORD, StubOpenMrs.ATTRIBUTE_TYPE);

      assertThatThrownBy(() -> redirected.activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID))
          .isInstanceOf(EmrUnavailableException.class).hasMessageContaining("HTTP 302");
      assertThat(hitOnTheOtherHost).isEmpty();
    } finally {
      other.stop(0);
    }
  }

  @Test
  void aMalformedPagingLinkIsEmrUnavailableNotARawException() {
    openmrs.providerPages(2, "http://[bad");

    assertThatThrownBy(() -> adapter(StubOpenMrs.ATTRIBUTE_TYPE).providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID))
        .isInstanceOf(EmrUnavailableException.class);
  }

  @Test
  void aPagingLinkWithAnotherHostAsNetworkPathIsSentToTheConfiguredHost() {
    openmrs.providerPages(2, "//evil.invalid");

    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).providersOf(StubOpenMrs.CAPTURED_DOCTOR_ID))
        .containsExactly(StubOpenMrs.ADMIN_PROVIDER);
    assertThat(openmrs.seen().stream().filter(s -> s.path().endsWith("/provider")).count()).isEqualTo(3);
  }

  @Test
  void anOrderWhoseRequesterIsNotTheQueriedProviderIsDropped() {
    openmrs.editServiceRequests(body -> {
      for (var entry : body.get("entry")) {
        var resource = entry.get("resource");
        if (resource.path("encounter").path("reference").asText().endsWith(StubOpenMrs.ENCOUNTER_CREATININE)) {
          ((ObjectNode) resource.get("requester")).put("reference", "Practitioner/someone-else");
        }
      }
    });

    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID)).extracting(EmrOrder::id)
        .containsExactlyInAnyOrder(StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE, StubOpenMrs.ENCOUNTER_UNMATCHED);
  }

  @Test
  void aServiceRequestThatIsNotActiveIsNotListed() {
    openmrs.editServiceRequests(body -> {
      for (var entry : body.get("entry")) {
        var resource = entry.get("resource");
        if (resource.path("encounter").path("reference").asText().endsWith(StubOpenMrs.ENCOUNTER_CREATININE)) {
          ((ObjectNode) resource).put("status", "completed");
        }
      }
    });

    assertThat(adapter(StubOpenMrs.ATTRIBUTE_TYPE).activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID)).extracting(EmrOrder::id)
        .containsExactlyInAnyOrder(StubOpenMrs.ENCOUNTER_GLUCOSE_CREATININE, StubOpenMrs.ENCOUNTER_UNMATCHED);
  }

  @Test
  void anOpenMrsThatAnswersSlowerThanTheRequestTimeoutIsEmrUnavailableQuickly() {
    openmrs.delayMillis(4000);
    OpenMrsOrders impatient = new OpenMrsOrders(OpenMrsOrders.newHttpClient(), URI.create(openmrs.baseUrl()),
        StubOpenMrs.USERNAME, StubOpenMrs.PASSWORD, StubOpenMrs.ATTRIBUTE_TYPE, Duration.ofMillis(300));

    long start = System.nanoTime();
    assertThatThrownBy(() -> impatient.activeFor(StubOpenMrs.CAPTURED_DOCTOR_ID))
        .isInstanceOf(EmrUnavailableException.class);
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
  }

  private static EmrOrder byId(List<EmrOrder> orders, String id) {
    return orders.stream().filter(o -> o.id().equals(id)).findFirst().orElseThrow();
  }
}
