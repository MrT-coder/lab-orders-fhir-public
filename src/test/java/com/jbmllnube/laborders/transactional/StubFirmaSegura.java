package com.jbmllnube.laborders.transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jbmllnube.laborders.signing.SignerCredential;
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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A transactional signature provider as far as the adapter uses it, written from the behavior the integration needs,
 * not from the provider's text. The terms, the registration and the result are served on one local port. The bearer
 * token is checked; the result carries identity photos (a distinctive marker) that the service must never keep.
 */
public final class StubFirmaSegura implements AutoCloseable {

  public static final String TOKEN = "stub-integration-token-5c1f9d";
  /** Base64 text planted where the provider puts identity photos. It must never reach a log, a response or the DB. */
  /** Stands for the person's data in the validation status answer; must never reach a log or a response. */
  public static final String PERSONAL_MARKER = "PERSONAL-MARKER-4471";

  public static final String BIOMETRIC_MARKER = "QklPTUVUUklDLU1BUktFUi05OTcz";

  public enum Result { NOT_PROCESSED, NOT_INITIALIZED, ALREADY_SENT, UNKNOWN_FORBIDDEN, EMPTY_FORBIDDEN, NOT_FOUND, READY }

  public record Seen(String method, String path, String query, String authorization, String body) {}

  private static final ObjectMapper JSON = new ObjectMapper();

  private final HttpServer server;
  private final ExecutorService executor = Executors.newCachedThreadPool();
  private final List<Seen> seen = new CopyOnWriteArrayList<>();
  private final AtomicInteger registrations = new AtomicInteger();
  private final AtomicInteger resultCalls = new AtomicInteger();
  private final AtomicInteger certificatesGiven = new AtomicInteger();
  private volatile String termsId = "terms-v1";
  private volatile String termsContent = "<p>Accept the terms.</p>";
  private volatile int registerStatus = 200;
  private volatile String registerBody = null;
  private volatile Result result = Result.NOT_PROCESSED;
  private volatile SignerCredential certificate;
  private volatile long resultDelayMillis = 0;
  private volatile int resultStatus = 0;
  private volatile boolean requireToken = true;
  private volatile long attachmentBytesAfterCertificate = 0;
  private volatile String requestState = "PENDING";
  private volatile String validationErrorCode = null;
  private volatile String laterErrorCode = null;
  private volatile int validationStatusCode = 200;
  private volatile int validationStatusCalls = 0;

  public StubFirmaSegura() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(executor);
    server.createContext("/", this::handle);
    server.start();
  }

  public String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  public StubFirmaSegura terms(String id, String contentHtml) {
    this.termsId = id;
    this.termsContent = contentHtml;
    return this;
  }

  /** Every registration answers this status with this JSON body (null body: a standard error body). */
  public StubFirmaSegura registerAnswers(int status, String body) {
    this.registerStatus = status;
    this.registerBody = body;
    return this;
  }

  public StubFirmaSegura result(Result result) {
    this.result = result;
    return this;
  }

  public StubFirmaSegura certificate(SignerCredential credential) {
    this.certificate = credential;
    return this;
  }

  public StubFirmaSegura resultDelay(long millis) {
    this.resultDelayMillis = millis;
    return this;
  }

  /** Every result answers this raw status (to test provider failures); 0 clears it. */
  public StubFirmaSegura resultStatus(int status) {
    this.resultStatus = status;
    return this;
  }

  /** A READY answer streams this many bytes of attachment data after the certificate and its password. */
  public StubFirmaSegura attachmentBytesAfterCertificate(long bytes) {
    this.attachmentBytesAfterCertificate = bytes;
    return this;
  }

  /** What the validation status query reports for the request: its state and the error code of its last step. */
  public StubFirmaSegura validationState(String state, String errorCode) {
    this.requestState = state;
    this.validationErrorCode = errorCode;
    return this;
  }

  /** A second failed step after the first one; null for none. */
  public StubFirmaSegura laterValidationError(String errorCode) {
    this.laterErrorCode = errorCode;
    return this;
  }

  /** The HTTP status of the validation status answer (its body stays the same). */
  public StubFirmaSegura validationStatusCode(int status) {
    this.validationStatusCode = status;
    return this;
  }

  public int validationStatusCalls() {
    return validationStatusCalls;
  }

  public StubFirmaSegura requireToken(boolean require) {
    this.requireToken = require;
    return this;
  }

  public List<Seen> seen() {
    return seen;
  }

  public int registrations() {
    return registrations.get();
  }

  public int resultCalls() {
    return resultCalls.get();
  }

  public int certificatesGiven() {
    return certificatesGiven.get();
  }

  public void reset() {
    seen.clear();
    registrations.set(0);
    resultCalls.set(0);
    certificatesGiven.set(0);
    termsId = "terms-v1";
    termsContent = "<p>Accept the terms.</p>";
    registerStatus = 200;
    registerBody = null;
    result = Result.NOT_PROCESSED;
    resultDelayMillis = 0;
    resultStatus = 0;
    requireToken = true;
    attachmentBytesAfterCertificate = 0;
    requestState = "PENDING";
    validationErrorCode = null;
    laterErrorCode = null;
    validationStatusCode = 200;
    validationStatusCalls = 0;
  }

  @Override
  public void close() {
    server.stop(0);
    executor.shutdownNow();
  }

  private void handle(HttpExchange exchange) throws IOException {
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    String auth = exchange.getRequestHeaders().getFirst("Authorization");
    String path = exchange.getRequestURI().getPath();
    seen.add(new Seen(exchange.getRequestMethod(), path, exchange.getRequestURI().getQuery(), auth, body));
    boolean publicTerms = path.equals("/gateway/collector/terms-and-conditions/by-type");
    if (!publicTerms && requireToken && !("Bearer " + TOKEN).equals(auth)) {
      reply(exchange, 401, "{\"message\":\"unauthorized\"}");
      return;
    }
    if (publicTerms) {
      if (!"type=TRANSACTIONAL_SIGNATURE".equals(exchange.getRequestURI().getQuery())) {
        reply(exchange, 400, "{\"message\":\"bad type\"}");
        return;
      }
      ObjectNode terms = JSON.createObjectNode().put("id", termsId).put("content", termsContent);
      reply(exchange, 200, terms.toString());
    } else if (path.equals("/collector/transactional-signature/request")) {
      register(exchange, body);
    } else if (path.equals("/manager/transactional-signature/result")) {
      result(exchange);
    } else if (path.equals("/manager/transactional-signature/validation-status")) {
      validationStatus(exchange);
    } else {
      reply(exchange, 404, "{\"message\":\"unknown\"}");
    }
  }

  private void register(HttpExchange exchange, String body) throws IOException {
    int n = registrations.incrementAndGet();
    if (registerStatus != 200 || registerBody != null) {
      reply(exchange, registerStatus, registerBody != null ? registerBody : "{\"message\":\"refused\"}");
      return;
    }
    String id = "req-" + n + "-" + Integer.toHexString(body.hashCode());
    ObjectNode answer = JSON.createObjectNode().put("transactionalSignatureRequestId", id)
        .put("referenceTransaction", "echo").put("validationLink", "https://validation.example.test/t/" + id)
        .put("registrationDate", "2026-01-01 10:00:00").put("linkExpirationDate", "2026-01-01 10:15:00");
    reply(exchange, 200, answer.toString());
  }

  /** Like the provider's: the person's data beside the state, which the adapter must never read into a log. */
  private void validationStatus(HttpExchange exchange) throws IOException {
    validationStatusCalls++;
    ObjectNode answer = JSON.createObjectNode();
    answer.putObject("request").put("id", "x").put("identificationNumber", PERSONAL_MARKER)
        .put("email", PERSONAL_MARKER + "@example.test").put("status", requestState);
    answer.putArray("faceLivenessAttempts").addObject().put("selfie", BIOMETRIC_MARKER);
    var history = answer.putArray("trackingHistory");
    history.addObject().put("type", "CIVIL_REGISTRY").put("status", "STARTED").put("message", PERSONAL_MARKER);
    if (validationErrorCode != null) {
      history.addObject().put("type", "CIVIL_REGISTRY").put("status", "ERROR").put("message", PERSONAL_MARKER)
          .put("errorCode", validationErrorCode);
    }
    if (laterErrorCode != null) {
      history.addObject().put("type", "FACE_LIVENESS").put("status", "ERROR").put("errorCode", laterErrorCode);
      history.addObject().put("type", "NOTIFICATION").put("status", "DONE");
    }
    reply(exchange, validationStatusCode, answer.toString());
  }

  private void result(HttpExchange exchange) throws IOException {
    resultCalls.incrementAndGet();
    if (resultDelayMillis > 0) {
      try {
        Thread.sleep(resultDelayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    if (resultStatus != 0) {
      reply(exchange, resultStatus, "{\"message\":\"failure\"}");
      return;
    }
    switch (result) {
      case NOT_PROCESSED -> reply(exchange, 403,
          "{\"status\":403,\"message\":\"La solicitud aun no se ha procesado correctamente\"}");
      case NOT_INITIALIZED -> reply(exchange, 403,
          "{\"status\":403,\"message\":\"La solicitud de validación aun no ha sido inicializada por el solicitante.\"}");
      case ALREADY_SENT -> reply(exchange, 403, "{\"status\":403,\"message\":\"El certificado ya ha sido enviado\"}");
      case UNKNOWN_FORBIDDEN -> reply(exchange, 403, "{\"status\":403,\"message\":\"Something else\"}");
      case EMPTY_FORBIDDEN -> reply(exchange, 403, "");
      case NOT_FOUND -> reply(exchange, 404, "{\"message\":\"no such request\"}");
      case READY -> {
        certificatesGiven.incrementAndGet();
        if (attachmentBytesAfterCertificate > 0) {
          streamReady(exchange);
        } else {
          reply(exchange, 200, ready().toString());
        }
      }
    }
  }

  /** The certificate and password first, then a very large attachment, streamed (the client may stop reading). */
  private void streamReady(HttpExchange exchange) throws IOException {
    SignerCredential credential = certificate;
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, 0);
    try (var out = exchange.getResponseBody()) {
      out.write(("{\"certificate\":\"" + Base64.getEncoder().encodeToString(credential.pkcs12()) + "\",\"password\":"
          + JSON.writeValueAsString(new String(credential.password())) + ",\"attachments\":{\"IDENTIFICATION_SELFIE\":"
          + "{\"fileName\":\"s.jpg\",\"file\":\"").getBytes(StandardCharsets.UTF_8));
      byte[] chunk = new byte[64 * 1024];
      java.util.Arrays.fill(chunk, (byte) 'A');
      for (long left = attachmentBytesAfterCertificate; left > 0; left -= chunk.length) {
        out.write(chunk, 0, (int) Math.min(chunk.length, left));
      }
      out.write("\"}}}".getBytes(StandardCharsets.UTF_8));
    } catch (IOException e) {
      // the client stopped reading: that is what the adapter should do once it has what it needs
    }
  }

  private ObjectNode ready() {
    SignerCredential credential = certificate;
    ObjectNode answer = JSON.createObjectNode();
    answer.put("certificate", Base64.getEncoder().encodeToString(credential.pkcs12()));
    answer.put("certificateHash", "00");
    answer.put("password", new String(credential.password()));
    answer.putArray("validationAttempts");
    ArrayNode analyzed = answer.putArray("analyzedAttachments");
    analyzed.addObject().put("type", "IDENTIFICATION_SELFIE").put("valid", true).put("file", BIOMETRIC_MARKER + "-A");
    ObjectNode attachments = answer.putObject("attachments");
    attachments.putObject("IDENTIFICATION_SELFIE").put("fileName", "s.jpg").put("file", BIOMETRIC_MARKER + "-S");
    attachments.putObject("IDENTIFICATION_FRONT").put("fileName", "f.jpg").put("file", BIOMETRIC_MARKER + "-F");
    attachments.putObject("IDENTIFICATION_BACK").put("fileName", "b.jpg").put("file", BIOMETRIC_MARKER + "-B");
    return answer;
  }

  private static void reply(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }
}
