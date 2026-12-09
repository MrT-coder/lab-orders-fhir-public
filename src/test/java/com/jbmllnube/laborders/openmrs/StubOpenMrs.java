package com.jbmllnube.laborders.openmrs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * An OpenMRS 3 backend as far as the import reads it, answering with responses captured from a live OpenMRS
 * (reference application backend, 2026-12-08): the REST {@code provider} list with its attributes and the fhir2
 * {@code ServiceRequest} search with {@code _include=ServiceRequest:patient}. Basic auth is checked.
 */
public final class StubOpenMrs implements AutoCloseable {

  /** The doctor id the captured fixture holds on the {@code admin} provider; tests swap it for a real doctor id. */
  public static final String CAPTURED_DOCTOR_ID = "3f2b8c1e-5d4a-4e6f-9a7b-1c2d3e4f5a6b";
  public static final String ADMIN_PROVIDER = "99c41752-d2cb-4f7a-80de-6c305629d0fe";
  public static final String USERNAME = "service-account";
  public static final String PASSWORD = "s3cret-service-password";
  /** A second provider of the captured list; its attribute holds {@link #secondDoctorId(String)}. */
  public static final String DOCTOR_PROVIDER = "705f5791-07a7-44b8-932f-a81f3526fc98";
  private static final String CAPTURED_SECOND_DOCTOR_ID = "bbbbbbbb-0000-4000-8000-000000000002";
  public static final String ATTRIBUTE_TYPE = "Lab orders doctor id";
  public static final String ATTRIBUTE_TYPE_UUID = "1d8862e0-5a0b-4f11-a55a-3e8722c1a8d6";

  /** Encounters of the captured admin orders: two importable, one with tests that cannot be matched. */
  public static final String ENCOUNTER_CREATININE = "9b64c304-e2a8-40b8-bf2d-2daf9ab172bc";
  public static final String ENCOUNTER_GLUCOSE_CREATININE = "e05eb316-d70b-4be6-852d-2c3c2b40818d";
  public static final String ENCOUNTER_UNMATCHED = "b9d690a5-c607-4e8f-ab5a-57c81a1e2bca";

  public record Seen(String path, String query, String authorization) {}

  private static final ObjectMapper JSON = new ObjectMapper();

  private final HttpServer server;
  private final List<Seen> seen = new CopyOnWriteArrayList<>();
  private final String providers;
  private final String serviceRequests;
  private volatile String doctorId = CAPTURED_DOCTOR_ID;
  private volatile int failWith = 0;
  private volatile int providerPageSize = 0;
  private volatile String nextLinkPrefix = null;
  private volatile String secondDoctorId = CAPTURED_SECOND_DOCTOR_ID;
  private volatile Consumer<ObjectNode> providersEdit = null;
  private volatile Consumer<ObjectNode> serviceRequestsEdit = null;
  private volatile long delayMillis = 0;
  private volatile String redirectTo = null;
  private final ExecutorService executor = Executors.newCachedThreadPool();

  public StubOpenMrs() throws IOException {
    providers = Fixtures.read("provider-list.json");
    serviceRequests = Fixtures.read("service-requests-admin.json");
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(executor);
    server.createContext("/openmrs/", this::handle);
    server.start();
  }

  public String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/openmrs";
  }

  /** The doctor id the {@code admin} provider's attribute holds from now on. */
  public StubOpenMrs doctorId(String id) {
    this.doctorId = id;
    return this;
  }

  /** Every answer is this HTTP status (to test an unreachable or refusing OpenMRS). */
  public StubOpenMrs failWith(int status) {
    this.failWith = status;
    return this;
  }

  /**
   * Splits the provider list into pages of this size; the next link starts with {@code prefix}, for example
   * {@code http://container:8080} (as a container would name itself).
   */
  public StubOpenMrs providerPages(int size, String prefix) {
    this.providerPageSize = size;
    this.nextLinkPrefix = prefix;
    return this;
  }

  /** The doctor id the {@code doctor} provider's attribute holds from now on. */
  public StubOpenMrs secondDoctorId(String id) {
    this.secondDoctorId = id;
    return this;
  }

  /** Edits the captured provider list before it is served (voided attributes, retired providers, ...). */
  public StubOpenMrs editProviders(Consumer<ObjectNode> edit) {
    this.providersEdit = edit;
    return this;
  }

  /** Edits the captured ServiceRequest bundle before it is served (statuses, requesters, ...). */
  public StubOpenMrs editServiceRequests(Consumer<ObjectNode> edit) {
    this.serviceRequestsEdit = edit;
    return this;
  }

  /** Every answer waits this long first. */
  public StubOpenMrs delayMillis(long millis) {
    this.delayMillis = millis;
    return this;
  }

  /** Every answer is a 302 to this URL. */
  public StubOpenMrs redirectTo(String url) {
    this.redirectTo = url;
    return this;
  }

  public List<Seen> seen() {
    return seen;
  }

  public void reset() {
    doctorId = CAPTURED_DOCTOR_ID;
    failWith = 0;
    providerPageSize = 0;
    nextLinkPrefix = null;
    secondDoctorId = CAPTURED_SECOND_DOCTOR_ID;
    providersEdit = null;
    serviceRequestsEdit = null;
    delayMillis = 0;
    redirectTo = null;
    seen.clear();
  }

  @Override
  public void close() {
    server.stop(0);
    executor.shutdownNow();
  }

  private void handle(HttpExchange exchange) throws IOException {
    String path = exchange.getRequestURI().getRawPath();
    String query = exchange.getRequestURI().getRawQuery();
    String auth = exchange.getRequestHeaders().getFirst("Authorization");
    seen.add(new Seen(path, query, auth));
    String expected = "Basic " + Base64.getEncoder().encodeToString((USERNAME + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));
    if (delayMillis > 0) {
      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    if (redirectTo != null) {
      exchange.getResponseHeaders().add("Location", redirectTo);
      exchange.sendResponseHeaders(302, -1);
      exchange.close();
    } else if (failWith != 0) {
      reply(exchange, failWith, "{\"error\":{\"message\":\"stub failure\"}}");
    } else if (!expected.equals(auth)) {
      reply(exchange, 401, "{\"error\":{\"message\":\"User is not logged in\"}}");
    } else if (path.equals("/openmrs/ws/rest/v1/provider")) {
      reply(exchange, 200, providerPage(query));
    } else if (path.equals("/openmrs/ws/fhir2/R4/ServiceRequest")) {
      reply(exchange, 200, serviceRequestsFor(query));
    } else {
      reply(exchange, 404, "{}");
    }
  }

  private String providerPage(String query) throws IOException {
    ObjectNode body = (ObjectNode) JSON.readTree(providers.replace(CAPTURED_DOCTOR_ID, doctorId)
        .replace(CAPTURED_SECOND_DOCTOR_ID, secondDoctorId));
    if (providersEdit != null) {
      providersEdit.accept(body);
    }
    if (providerPageSize == 0) {
      return body.toString();
    }
    int start = 0;
    if (query != null && query.contains("startIndex=")) {
      start = Integer.parseInt(query.replaceAll(".*startIndex=(\\d+).*", "$1"));
    }
    ArrayNode all = (ArrayNode) body.get("results");
    ArrayNode page = JSON.createArrayNode();
    for (int i = start; i < Math.min(all.size(), start + providerPageSize); i++) {
      page.add(all.get(i));
    }
    ObjectNode out = JSON.createObjectNode();
    out.set("results", page);
    if (start + providerPageSize < all.size()) {
      out.putArray("links").addObject().put("rel", "next").put("uri",
          nextLinkPrefix + "/openmrs/ws/rest/v1/provider?v=custom%3A%28uuid%29&limit=" + providerPageSize
              + "&startIndex=" + (start + providerPageSize));
    }
    return out.toString();
  }

  private String serviceRequestsFor(String query) throws IOException {
    String requester = query == null ? null : query.contains("requester=" + ADMIN_PROVIDER) ? ADMIN_PROVIDER
        : query.contains("requester=" + DOCTOR_PROVIDER) ? DOCTOR_PROVIDER : null;
    // The captured orders are the admin provider's; the doctor provider gets the same orders as its own.
    JsonNode body = JSON.readTree(requester == null ? serviceRequests : serviceRequests.replace(ADMIN_PROVIDER, requester));
    if (requester != null) {
      if (serviceRequestsEdit != null) {
        serviceRequestsEdit.accept((ObjectNode) body);
      }
      return body.toString();
    }
    ObjectNode empty = (ObjectNode) body.deepCopy();
    empty.putArray("entry");
    empty.put("total", 0);
    return empty.toString();
  }

  private static void reply(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }
}
