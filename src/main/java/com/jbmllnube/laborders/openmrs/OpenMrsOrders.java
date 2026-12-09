package com.jbmllnube.laborders.openmrs;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbmllnube.laborders.emr.EmrOrder;
import com.jbmllnube.laborders.emr.EmrOrder.EmrCoding;
import com.jbmllnube.laborders.emr.EmrOrder.EmrTest;
import com.jbmllnube.laborders.emr.EmrOrders;
import com.jbmllnube.laborders.emr.EmrUnavailableException;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * Reads OpenMRS over HTTP with one service account (Basic auth, never logged). Two steps, both checked against a live
 * OpenMRS 3 backend:
 *
 * <ol>
 *   <li>REST {@code provider}: the Providers whose non-voided attribute of the configured type holds the doctor id.
 *   <li>fhir2 {@code ServiceRequest?requester=<provider uuid>&_include=ServiceRequest:patient}: their lab orders
 *       with their patients. fhir2 has no {@code status} search parameter, so only the active orders are kept here,
 *       grouped by encounter (one importable order per encounter).
 * </ol>
 *
 * OpenMRS stays unmodified: the only OpenMRS-side setup is a provider attribute type and its value.
 */
public class OpenMrsOrders implements EmrOrders {

  private static final FhirContext FHIR = FhirContext.forR4Cached();
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final int PAGE = 100;
  private static final int MAX_PAGES = 50;
  private static final Duration TIMEOUT = Duration.ofSeconds(20);

  private final HttpClient http;
  private final String base;
  private final String authorization;
  private final String attributeType;
  private final Duration timeout;

  /** The client the service uses: no redirects, so the service account's credentials are never re-sent elsewhere. */
  public static HttpClient newHttpClient() {
    return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  /** @param baseUrl the OpenMRS web root, for example {@code https://emr.example.org/openmrs} */
  public OpenMrsOrders(HttpClient http, URI baseUrl, String username, String password, String attributeType) {
    this(http, baseUrl, username, password, attributeType, TIMEOUT);
  }

  public OpenMrsOrders(HttpClient http, URI baseUrl, String username, String password, String attributeType,
      Duration requestTimeout) {
    this.http = http;
    this.timeout = requestTimeout;
    String root = baseUrl.toString();
    this.base = root.endsWith("/") ? root.substring(0, root.length() - 1) : root;
    this.authorization = "Basic "
        + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    this.attributeType = attributeType;
  }

  @Override
  public List<EmrOrder> activeFor(String doctorId) {
    List<EmrOrder> orders = new ArrayList<>();
    for (String provider : providersOf(doctorId)) {
      orders.addAll(ordersOf(provider));
    }
    orders.sort(Comparator.comparing(EmrOrder::date, Comparator.nullsLast(Comparator.reverseOrder())));
    return orders;
  }

  /** The uuids of the Providers whose attribute holds {@code doctorId}. */
  List<String> providersOf(String doctorId) {
    List<String> found = new ArrayList<>();
    String wanted = doctorId.trim().toLowerCase(Locale.ROOT);
    String next = base + "/ws/rest/v1/provider?v=" + enc(
        "custom:(uuid,retired,attributes:(attributeType:(uuid,name),value,voided))") + "&limit=" + PAGE;
    for (int page = 0; next != null && page < MAX_PAGES; page++) {
      JsonNode body = getJson(next);
      for (JsonNode provider : body.path("results")) {
        if (!provider.path("retired").asBoolean(false) && holds(provider, wanted)) {
          found.add(provider.path("uuid").asText());
        }
      }
      String link = nextLink(body);
      next = link == null ? null : rebase(link);
    }
    return found;
  }

  private boolean holds(JsonNode provider, String wanted) {
    for (JsonNode attribute : provider.path("attributes")) {
      JsonNode type = attribute.path("attributeType");
      boolean right = attributeType.equalsIgnoreCase(type.path("name").asText())
          || attributeType.equalsIgnoreCase(type.path("uuid").asText());
      if (right && !attribute.path("voided").asBoolean(false)
          && wanted.equals(attribute.path("value").asText("").trim().toLowerCase(Locale.ROOT))) {
        return true;
      }
    }
    return false;
  }

  private static String nextLink(JsonNode body) {
    for (JsonNode link : body.path("links")) {
      if ("next".equals(link.path("rel").asText())) {
        return link.path("uri").asText(null);
      }
    }
    return null;
  }

  private List<EmrOrder> ordersOf(String providerUuid) {
    Map<String, List<ServiceRequest>> byEncounter = new LinkedHashMap<>();
    Map<String, Patient> patients = new LinkedHashMap<>();
    String next = base + "/ws/fhir2/R4/ServiceRequest?requester=" + enc(providerUuid)
        + "&_include=ServiceRequest:patient&_count=" + PAGE;
    for (int page = 0; next != null && page < MAX_PAGES; page++) {
      Bundle bundle = getBundle(next);
      for (Bundle.BundleEntryComponent entry : bundle.getEntry()) {
        Resource resource = entry.getResource();
        // fhir2 is asked for this provider's orders, but a fail-open server must not widen what the doctor sees.
        if (resource instanceof ServiceRequest request && isLabOrder(request)
            && providerUuid.equals(idOf(request.getRequester()))) {
          byEncounter.computeIfAbsent(idOf(request.getEncounter()), k -> new ArrayList<>()).add(request);
        } else if (resource instanceof Patient patient) {
          patients.put(patient.getIdElement().getIdPart(), patient);
        }
      }
      Bundle.BundleLinkComponent link = bundle.getLink(Bundle.LINK_NEXT);
      next = link == null ? null : rebase(link.getUrl());
    }
    List<EmrOrder> orders = new ArrayList<>();
    for (Map.Entry<String, List<ServiceRequest>> group : byEncounter.entrySet()) {
      EmrOrder order = toOrder(group.getKey(), group.getValue(), patients);
      if (order != null) {
        orders.add(order);
      }
    }
    return orders;
  }

  private static boolean isLabOrder(ServiceRequest request) {
    return request.getIntent() == ServiceRequest.ServiceRequestIntent.ORDER
        && request.getStatus() == ServiceRequest.ServiceRequestStatus.ACTIVE && request.hasCode();
  }

  /** One group per encounter; a group whose patient was not returned is skipped (nothing safe to import). */
  private static EmrOrder toOrder(String encounter, List<ServiceRequest> requests, Map<String, Patient> patients) {
    Patient patient = patients.get(idOf(requests.get(0).getSubject()));
    if (patient == null || encounter.isEmpty()) {
      return null;
    }
    Set<String> subjects = new LinkedHashSet<>();
    requests.forEach(r -> subjects.add(idOf(r.getSubject())));
    if (subjects.size() != 1) {
      return null;
    }
    List<EmrTest> tests = new ArrayList<>();
    Instant date = null;
    for (ServiceRequest request : requests) {
      List<EmrCoding> codings = new ArrayList<>();
      for (Coding coding : request.getCode().getCoding()) {
        codings.add(new EmrCoding(coding.getSystem(), coding.getCode()));
      }
      String display = request.getCode().hasText() ? request.getCode().getText()
          : request.getCode().getCodingFirstRep().getDisplay();
      String number = request.getIdentifierFirstRep().getValue();
      tests.add(new EmrTest(number, display == null ? "(unnamed test)" : display, codings));
      Instant when = request.hasOccurrencePeriod() && request.getOccurrencePeriod().hasStart()
          ? request.getOccurrencePeriod().getStart().toInstant() : null;
      if (when != null && (date == null || when.isBefore(date))) {
        date = when;
      }
    }
    String orderer = requests.get(0).getRequester().getDisplay();
    return new EmrOrder(encounter, date, orderer, patient, tests);
  }

  private static String idOf(Reference reference) {
    String ref = reference.getReference();
    if (ref == null || ref.isBlank()) {
      return "";
    }
    return ref.substring(ref.lastIndexOf('/') + 1);
  }

  private Bundle getBundle(String url) {
    try {
      return FHIR.newJsonParser().parseResource(Bundle.class, get(url));
    } catch (DataFormatException | ClassCastException e) {
      throw new EmrUnavailableException("OpenMRS answered something that is not a FHIR Bundle");
    }
  }

  private JsonNode getJson(String url) {
    try {
      return JSON.readTree(get(url));
    } catch (IOException e) {
      throw new EmrUnavailableException("OpenMRS answered something that is not JSON");
    }
  }

  /** Never puts the credentials, the URL's query or the body in a message or log. */
  private String get(String url) {
    HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).header("Authorization", authorization)
        .header("Accept", "application/json").GET().build();
    try {
      HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() == 401 || response.statusCode() == 403) {
        throw new EmrUnavailableException("OpenMRS refused the service account (HTTP " + response.statusCode() + ")");
      }
      if (response.statusCode() != 200) {
        throw new EmrUnavailableException("OpenMRS answered HTTP " + response.statusCode());
      }
      return response.body();
    } catch (IOException e) {
      throw new EmrUnavailableException("OpenMRS could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EmrUnavailableException("Interrupted while reading OpenMRS", e);
    }
  }

  /**
   * A paging link comes from OpenMRS and may name the host it sees (a container, a proxy). Only its path and query are
   * kept and sent to the configured host, so the credentials never go anywhere else.
   */
  private String rebase(String link) {
    URI root = URI.create(base);
    URI uri;
    try {
      uri = URI.create(link);
    } catch (IllegalArgumentException e) {
      throw new EmrUnavailableException("OpenMRS answered a paging link that is not a URI");
    }
    String origin = root.getScheme() + "://" + root.getRawAuthority();
    return origin + uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
  }

  private static String enc(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
