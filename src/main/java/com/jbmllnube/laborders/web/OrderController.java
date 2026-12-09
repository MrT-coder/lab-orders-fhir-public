package com.jbmllnube.laborders.web;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.issuing.InvalidOrderException;
import com.jbmllnube.laborders.issuing.Order;
import com.jbmllnube.laborders.issuing.OrderNotFoundException;
import com.jbmllnube.laborders.issuing.OrderTest;
import com.jbmllnube.laborders.issuing.Orders;
import com.jbmllnube.laborders.issuing.Signature;
import com.jbmllnube.laborders.issuing.SignatureStatus;
import com.jbmllnube.laborders.issuing.SigningMethod;
import com.jbmllnube.laborders.issuing.TransactionalStart;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider;
import io.swagger.v3.oas.annotations.Operation;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The issuing API (D13). Any front end or EMR that sends the order in one of the two shapes below is a client: a FHIR
 * R4 source Bundle ({@code application/fhir+json}) or the simple JSON of our own SPA. A doctor sees and signs only
 * their own orders. Passphrases are never logged and never echoed.
 */
@RestController
@RequestMapping("/api/orders")
@Profile("!receiver")
class OrderController {

  private static final Logger LOG = LoggerFactory.getLogger(OrderController.class);
  private static final FhirContext FHIR = FhirContext.forR4();
  private static final int MAX_FHIR_CHARS = 1_000_000;
  static final String FHIR_JSON = "application/fhir+json";

  private final Orders orders;
  private final BearerAuth auth;
  private final String signingUrlTemplate;

  OrderController(Orders orders, BearerAuth auth,
      @Value("${laborders.api.signing-url-template:http://localhost:3000/orders/{id}/sign}") String signingUrlTemplate) {
    this.orders = orders;
    this.auth = auth;
    this.signingUrlTemplate = signingUrlTemplate;
  }

  record SimpleOrderRequest(String patientId, List<String> tests, String note) {}

  record SignatureRequest(String method, String passphrase, String termsAndConditionsId) {

    @Override
    public String toString() {
      return "SignatureRequest[method=" + method + ", passphrase=***]";
    }
  }

  record SignatureResponse(String link, String qrPngBase64, Instant signedAt, String signer) {}

  record TermsResponse(String termsAndConditionsId, String content) {}

  /** The answer of a started transactional request: the doctor now validates their identity at the link. */
  record AwaitingResponse(String status, String validationLink, Instant expiresAt) {}

  /** Where the signature stands; the signed fields have the same shape as {@link SignatureResponse}. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record SignatureStatusResponse(String status, String validationLink, Instant expiresAt, String reason, String link,
      String qrPngBase64, Instant signedAt, String signer) {}

  record PatientView(UUID id, String name, String identifier, LocalDate birthDate) {}

  record TestView(String localSystem, String localCode, String loincCode, String loincDisplay) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record OrderView(UUID id, String status, Instant createdAt, PatientView patient, List<TestView> tests, String note,
      String signingUrl, String link, Instant signedAt, String signer) {}

  @PostMapping(consumes = FHIR_JSON)
  @Operation(summary = "Create an order from a FHIR R4 source order",
      description = "The open port: a Bundle with one Patient, one Practitioner and one ServiceRequest per test, "
          + "coded with the clinic's local codes. Tests without a reviewed LOINC mapping are refused with 422. The "
          + "response carries the signingUrl where the doctor signs.")
  ResponseEntity<OrderView> createFromFhir(@RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody String body) {
    Doctor doctor = auth.authenticate(authorization).doctor();
    return created(orders.createFromSource(doctor, parse(body)));
  }

  @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Create an order from the simple body",
      description = "For the SPA: a patient of the doctor and local test codes of the catalog, plus an optional note "
          + "(kept with the order, not part of the signed document). The server builds the same source Bundle and "
          + "issues it the same way.")
  ResponseEntity<OrderView> createFromSimple(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody SimpleOrderRequest request) {
    Doctor doctor = auth.authenticate(authorization).doctor();
    return created(orders.createFromSimple(doctor, request.patientId(), request.tests(), request.note()));
  }

  @GetMapping
  @Operation(summary = "List the doctor's orders, newest first")
  List<OrderView> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
    return orders.list(auth.authenticate(authorization).doctor().id()).stream().map(this::view).toList();
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get one of the doctor's orders", description = "404 for an order of another doctor.")
  OrderView get(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    return view(orders.get(doctorId, orderId(id)));
  }

  @PostMapping("/{id}/signature")
  @Operation(summary = "Sign a pending order",
      description = "method own-certificate opens the doctor's sealed certificate with the vault passphrase and "
          + "signs: 200 with the SMART Health Link and its QR. Method transactional opens the sealed transactional "
          + "profile, registers a request with the provider using termsAndConditionsId (the terms the doctor "
          + "accepted) and answers 202 with validationLink: the doctor validates their identity there, and "
          + "GET /api/orders/{id}/signature finishes the signing. 501 when the transactional route is not "
          + "configured. 409 when already signed, when a request is in progress or when the terms are not current; "
          + "401 for a wrong passphrase, 423 while the vault is locked, 422 when the provider refuses the data, "
          + "502 when the provider fails.")
  ResponseEntity<Object> sign(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id, @RequestBody SignatureRequest request) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    UUID orderId = orderId(id);
    if (SigningMethod.TRANSACTIONAL.slug().equals(request.method())) {
      return startTransactional(doctorId, orderId, request);
    }
    Order signed = orders.sign(doctorId, orderId, request.method(), request.passphrase());
    Signature signature = signed.signature();
    LOG.info("order signed: order={} doctor={}", signed.id(), doctorId);
    return ResponseEntity.ok(new SignatureResponse(signature.link(),
        Base64.getEncoder().encodeToString(orders.qrPng(doctorId, orderId)), signature.signedAt(), signature.signer()));
  }

  private ResponseEntity<Object> startTransactional(UUID doctorId, UUID orderId, SignatureRequest request) {
    TransactionalStart started = orders.startTransactional(doctorId, orderId, request.passphrase(),
        request.termsAndConditionsId());
    return ResponseEntity.accepted()
        .body(new AwaitingResponse("AWAITING_VALIDATION", started.validationLink(), started.expiresAt()));
  }

  @GetMapping("/{id}/signature")
  @Operation(summary = "Where the signature of an order stands",
      description = "status is PENDING (nothing started), AWAITING_VALIDATION (with validationLink and expiresAt), "
          + "FAILED or EXPIRED (with a reason code; start a new request), or SIGNED (with the link and QR, as the "
          + "own-certificate route answers). While a transactional request waits, each call may ask the provider "
          + "for the result; poll every few seconds. 404 for an order of another doctor.")
  SignatureStatusResponse signatureStatus(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    UUID orderId = orderId(id);
    SignatureStatus status = orders.signatureStatus(doctorId, orderId);
    if (status.signed() == null) {
      return new SignatureStatusResponse(status.state(), status.validationLink(), status.expiresAt(), status.reason(),
          null, null, null, null);
    }
    Signature signature = status.signed().signature();
    return new SignatureStatusResponse(status.state(), null, null, null, signature.link(),
        Base64.getEncoder().encodeToString(orders.qrPng(doctorId, orderId)), signature.signedAt(), signature.signer());
  }

  @GetMapping(path = "/{id}/signature/transactional/validation-qr.png", produces = MediaType.IMAGE_PNG_VALUE)
  @Operation(summary = "QR code of the validation link",
      description = "The link of the request waiting for validation as a QR image, to open it on a phone. 409 when "
          + "no validation is pending.")
  byte[] validationQr(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    return ValidationQr.png(orders.pendingValidationLink(doctorId, orderId(id)));
  }

  @GetMapping("/{id}/signature/transactional/terms")
  @Operation(summary = "The terms and conditions of the transactional signature",
      description = "The version in force, fetched from the provider now: show its HTML content (never run it as "
          + "part of your page) and send termsAndConditionsId back with the signature request once accepted. "
          + "501 when the transactional route is not configured.")
  TermsResponse transactionalTerms(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    TransactionalSignatureProvider.Terms terms = orders.transactionalTerms(doctorId, orderId(id));
    return new TermsResponse(terms.id(), terms.contentHtml());
  }

  @GetMapping(path = "/{id}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
  @Operation(summary = "The QR image of a signed order", description = "409 while the order is not signed.")
  byte[] qr(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("id") String id) {
    UUID doctorId = auth.authenticate(authorization).doctor().id();
    return orders.qrPng(doctorId, orderId(id));
  }

  private ResponseEntity<OrderView> created(Order order) {
    LOG.info("order created: order={} doctor={} tests={}", order.id(), order.doctorId(), order.tests().size());
    return ResponseEntity.status(HttpStatus.CREATED).body(view(order));
  }

  private static Bundle parse(String body) {
    if (body == null || body.isBlank() || body.length() > MAX_FHIR_CHARS) {
      throw new InvalidOrderException("The body must be a FHIR R4 Bundle of at most " + MAX_FHIR_CHARS + " characters");
    }
    try {
      return FHIR.newJsonParser().parseResource(Bundle.class, body);
    } catch (DataFormatException | ClassCastException e) {
      throw new InvalidOrderException("The body is not a valid FHIR R4 Bundle in JSON");
    }
  }

  private static UUID orderId(String id) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      throw new OrderNotFoundException();
    }
  }

  OrderView view(Order order) {
    Signature signature = order.signature();
    boolean signed = signature != null;
    return new OrderView(order.id(), order.status().name(), order.createdAt(),
        new PatientView(order.patientId(), order.patient().name(), order.patient().identifier(),
            order.patient().birthDate()),
        order.tests().stream().map(OrderController::view).toList(), order.note(),
        signed ? null : signingUrlTemplate.replace("{id}", order.id().toString()),
        signed ? signature.link() : null, signed ? signature.signedAt() : null, signed ? signature.signer() : null);
  }

  private static TestView view(OrderTest test) {
    return new TestView(test.localSystem(), test.localCode(), test.loincCode(), test.loincDisplay());
  }
}
