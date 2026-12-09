package com.jbmllnube.laborders.issuing;

import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import com.jbmllnube.laborders.patient.ClinicPatient;
import com.jbmllnube.laborders.patient.PatientRepository;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.signing.OrderVerification;
import com.jbmllnube.laborders.signing.OrderVerifier;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.RegistrationRequest;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.Registered;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.ResultOutcome;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.Terms;
import com.jbmllnube.laborders.vault.SecretNotFoundException;
import com.jbmllnube.laborders.vault.TransactionalProfile;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.jbmllnube.laborders.vault.Vault;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * The issuing use case of the open port (D13): a FHIR source order, or the simple body of our own SPA, becomes a
 * pending order; signing it with the doctor's own certificate produces the SHL link and QR. Both ways in go through
 * {@link IssueLabOrder}, so they produce the same document.
 */
public class Orders {

  private static final Logger LOG = LoggerFactory.getLogger(Orders.class);

  static final int MAX_TESTS = 100;
  static final java.time.Duration SIGNING_CLAIM_TIMEOUT = java.time.Duration.ofMinutes(2);
  static final int MAX_NOTE_LENGTH = 1000;

  private final OrderRepository orders;
  private final PatientRepository patients;
  private final IssueLabOrder issue;
  private final Vault vault;
  private final SignedOrderIssuer signer;
  private final IssueShl issueShl;
  private final Clock clock;
  private final String catalogSystem;
  private final OrderVerifier verifier = new OrderVerifier();
  private final TransactionalSignatureProvider transactional;
  private final Duration linkLifetime;
  private final Duration releaseMargin;

  /** @param catalogSystem the local code system of the clinic catalog, used for the simple body's test codes */
  public Orders(OrderRepository orders, PatientRepository patients, IssueLabOrder issue, Vault vault,
      SignedOrderIssuer signer, IssueShl issueShl, Clock clock, String catalogSystem) {
    this(orders, patients, issue, vault, signer, issueShl, clock, catalogSystem, null, Duration.ofMinutes(15),
        Duration.ofMinutes(2));
  }

  /**
   * @param transactional the transactional signature provider, or null when that route is not configured (501)
   * @param linkLifetime how long the doctor has to complete the validation at the provider
   * @param releaseMargin how long after the link expires an unanswered request keeps holding the order
   */
  public Orders(OrderRepository orders, PatientRepository patients, IssueLabOrder issue, Vault vault,
      SignedOrderIssuer signer, IssueShl issueShl, Clock clock, String catalogSystem,
      TransactionalSignatureProvider transactional, Duration linkLifetime, Duration releaseMargin) {
    this.transactional = transactional;
    this.linkLifetime = linkLifetime;
    this.releaseMargin = releaseMargin;
    this.orders = orders;
    this.patients = patients;
    this.issue = issue;
    this.vault = vault;
    this.signer = signer;
    this.issueShl = issueShl;
    this.clock = clock;
    this.catalogSystem = catalogSystem;
  }

  /** Creates a pending order from a FHIR R4 source Bundle sent by an EMR. */
  public Order createFromSource(Doctor doctor, Bundle source) {
    checkSize(source);
    return create(doctor, source, null, null, null);
  }

  /**
   * Creates a pending order from a source Bundle built out of an OpenMRS order. The OpenMRS order id is kept so the
   * same order cannot be imported twice by the same doctor.
   *
   * @throws com.jbmllnube.laborders.emr.EmrOrderAlreadyImportedException when this doctor already imported it
   */
  public Order createFromEmr(Doctor doctor, Bundle source, String openmrsOrderId) {
    checkSize(source);
    return create(doctor, source, null, null, openmrsOrderId);
  }

  /** Which of these OpenMRS order ids the doctor already imported, with the order each one became. */
  public Map<String, UUID> importedOpenMrsOrders(UUID doctorId, java.util.Collection<String> openmrsOrderIds) {
    return orders.importedOpenMrsOrders(doctorId, openmrsOrderIds);
  }

  private static void checkSize(Bundle source) {
    long requests = source.getEntry().stream()
        .filter(e -> e.getResource() instanceof org.hl7.fhir.r4.model.ServiceRequest).count();
    if (requests > MAX_TESTS) {
      throw new InvalidOrderException(Map.of("tests", "must list at most " + MAX_TESTS + " tests"));
    }
  }

  /** Creates a pending order from the SPA's body: a stored patient and local test codes of the catalog. */
  public Order createFromSimple(Doctor doctor, String patientId, List<String> testCodes, String note) {
    Map<String, String> errors = new LinkedHashMap<>();
    ClinicPatient patient = null;
    if (patientId == null || patientId.isBlank()) {
      errors.put("patientId", "is required");
    } else {
      try {
        patient = patients.find(doctor.id(), UUID.fromString(patientId.trim())).orElse(null);
      } catch (IllegalArgumentException e) {
        // fall through: not a UUID is the same as not found
      }
      if (patient == null) {
        errors.put("patientId", "is not one of your patients");
      }
    }
    validateTests(testCodes, errors);
    if (note != null && note.length() > MAX_NOTE_LENGTH) {
      errors.put("note", "must have at most " + MAX_NOTE_LENGTH + " characters");
    }
    if (!errors.isEmpty()) {
      throw new InvalidOrderException(errors);
    }
    String noteText = note == null || note.isBlank() ? null : note.trim();
    return create(doctor, sourceBundle(doctor, patient, testCodes), patient.id(), noteText, null);
  }

  public List<Order> list(UUID doctorId) {
    return orders.list(doctorId);
  }

  public Order get(UUID doctorId, UUID id) {
    return orders.find(doctorId, id).orElseThrow(OrderNotFoundException::new);
  }

  public byte[] qrPng(UUID doctorId, UUID id) {
    Order order = get(doctorId, id);
    if (order.status() != OrderStatus.SIGNED) {
      throw new OrderNotSignedException();
    }
    return orders.qrPng(doctorId, id).orElseThrow(OrderNotSignedException::new);
  }

  /**
   * Signs a pending order with the own-certificate route. The credential read from the vault is
   * cleared as soon as signing ends, whatever the outcome; nothing secret is logged here.
   */
  public Order sign(UUID doctorId, UUID orderId, String method, String passphrase) {
    Map<String, String> errors = new LinkedHashMap<>();
    SigningMethod chosen = method == null ? null : SigningMethod.fromSlug(method).orElse(null);
    if (chosen == null) {
      errors.put("method", "must be one of own-certificate, transactional");
    }
    if (passphrase == null || passphrase.isEmpty()) {
      errors.put("passphrase", "must not be blank");
    }
    if (!errors.isEmpty()) {
      throw new InvalidOrderException(errors);
    }
    Order order = get(doctorId, orderId);
    if (chosen == SigningMethod.TRANSACTIONAL) {
      // Transactional requests start with startTransactional (they also carry the accepted terms).
      throw new SigningMethodNotAvailableException(chosen);
    }
    if (order.status() == OrderStatus.SIGNED) {
      throw new OrderAlreadySignedException();
    }
    String xml = orders.unsignedDocument(doctorId, orderId).orElseThrow(OrderNotFoundException::new);
    // Only one signing attempt per order at a time: the others are refused before the vault is opened and before
    // any SHL file is written. A claim left by a crashed attempt expires.
    Instant now = clock.instant();
    if (!orders.claimSigning(doctorId, orderId, now, now.minus(SIGNING_CLAIM_TIMEOUT))) {
      // Signed meanwhile, or another attempt (a transactional request, a running signing) holds the order.
      throw get(doctorId, orderId).status() == OrderStatus.SIGNED ? new OrderAlreadySignedException()
          : new SigningInProgressException();
    }
    boolean signedOk = false;
    try {
      signAndStore(doctorId, orderId, passphrase, xml);
      signedOk = true;
    } finally {
      if (!signedOk) {
        orders.releaseSigning(doctorId, orderId);
      }
    }
    return get(doctorId, orderId);
  }

  private void signAndStore(UUID doctorId, UUID orderId, String passphrase, String xml) {
    SignerCredential credential;
    try {
      credential = vault.openOwnCertificate(doctorId, passphrase);
    } catch (SecretNotFoundException e) {
      throw new CertificateNotEnrolledException();
    }
    signAndStore(doctorId, orderId, credential, xml, null);
  }

  /** The one signing path of every route: sign, verify, issue the SHL, mark the order. Clears the credential. */
  private void signAndStore(UUID doctorId, UUID orderId, SignerCredential credential, String xml,
      String transactionalRequestId) {
    long start = System.nanoTime();
    SignedOrder signed;
    try {
      signed = signer.sign(xml.getBytes(StandardCharsets.UTF_8), credential);
    } finally {
      Arrays.fill(credential.pkcs12(), (byte) 0);
      Arrays.fill(credential.password(), '\0');
    }
    long signedAt = System.nanoTime();
    OrderVerification verification = verifier.verify(signed.xml(), signed.pdf());
    if (!verification.valid()) {
      throw new IllegalStateException("The signed order does not verify: " + verification.problems());
    }
    long verifiedAt = System.nanoTime();
    IssuedShl shl = issueShl.issue(signed);
    long issuedAt = System.nanoTime();
    Signature signature = new Signature(shl.id(), shl.uri(), shl.exp(), clock.instant(), verification.signerSubject());
    boolean marked = transactionalRequestId == null ? orders.markSigned(doctorId, orderId, signature, shl.qrPng())
        : orders.markSignedByRequest(doctorId, orderId, transactionalRequestId, signature, shl.qrPng());
    if (!marked) {
      throw new OrderAlreadySignedException();
    }
    // Stage durations for the evaluation; no content of the order or the credential.
    LOG.info("order signing timings: order={} route={} signMs={} verifyMs={} shlMs={} totalMs={}", orderId,
        transactionalRequestId == null ? "own-certificate" : "transactional", millis(start, signedAt),
        millis(signedAt, verifiedAt), millis(verifiedAt, issuedAt), millis(start, System.nanoTime()));
  }

  private static String millis(long from, long to) {
    return String.format(java.util.Locale.ROOT, "%.1f", (to - from) / 1_000_000.0);
  }

  // ---- transactional route (D14) ------------------------------------------------------------------------------

  /** Whether the transactional route is configured. */
  public boolean transactionalAvailable() {
    return transactional != null;
  }

  /** The terms and conditions in force, to show the doctor before they start a request. Nothing is stored. */
  public Terms transactionalTerms(UUID doctorId, UUID orderId) {
    if (get(doctorId, orderId).status() == OrderStatus.SIGNED) {
      throw new OrderAlreadySignedException();
    }
    return provider().currentTerms();
  }

  /**
   * Starts a transactional request: opens the doctor's sealed profile, registers the request with the provider (with
   * the terms the doctor accepted) and keeps the provider's request id and the validation link on the order. The order
   * then waits for the doctor to validate their identity at the provider; {@link #signatureStatus} finishes the job.
   *
   * <p>An order that waits for validation cannot start another attempt until the request is answered or released:
   * a request that nobody completes stops holding the order once its link expired and the margin passed.
   */
  public TransactionalStart startTransactional(UUID doctorId, UUID orderId, String passphrase, String termsId) {
    Map<String, String> errors = new LinkedHashMap<>();
    if (passphrase == null || passphrase.isEmpty()) {
      errors.put("passphrase", "must not be blank");
    }
    Order order = get(doctorId, orderId);
    TransactionalSignatureProvider provider = provider();
    if (termsId == null || termsId.isBlank() || termsId.length() > 100) {
      errors.put("termsAndConditionsId", "is required: accept the current terms and conditions");
    }
    if (!errors.isEmpty()) {
      throw new InvalidOrderException(errors);
    }
    if (order.status() == OrderStatus.SIGNED) {
      throw new OrderAlreadySignedException();
    }
    Instant now = clock.instant();
    if (!orders.claimSigning(doctorId, orderId, now, now.minus(SIGNING_CLAIM_TIMEOUT))) {
      throw get(doctorId, orderId).status() == OrderStatus.SIGNED ? new OrderAlreadySignedException()
          : new SigningInProgressException();
    }
    boolean recorded = false;
    try {
      TransactionalProfile profile;
      try {
        profile = vault.openTransactionalProfile(doctorId, passphrase);
      } catch (SecretNotFoundException e) {
        throw new ProfileNotEnrolledException();
      }
      String reference = "lab-" + UUID.randomUUID();
      Registered registered = provider.register(new RegistrationRequest(reference, profile, termsId.trim(), linkLifetime));
      Instant expires = now.plus(linkLifetime);
      recorded = orders.recordTransactionalRequest(doctorId, orderId, new TransactionalRequest(
          TransactionalState.AWAITING_VALIDATION, reference, registered.requestId(), registered.validationLink(),
          expires, expires.plus(releaseMargin), null));
      if (!recorded) {
        throw new OrderAlreadySignedException();
      }
      LOG.info("transactional request registered: order={} doctor={}", orderId, doctorId);
      return new TransactionalStart(registered.validationLink(), expires);
    } finally {
      if (!recorded) {
        orders.releaseSigning(doctorId, orderId);
      }
    }
  }

  /**
   * Where the signature of the order stands. While a transactional request waits, this asks the provider for the
   * result (the service has no webhook): one caller at a time holds the order, so the certificate, which the provider
   * hands over only once, is taken and used by exactly one signing. The certificate and its password are used for that
   * signing and cleared; identity photos in the answer are never read.
   */
  public SignatureStatus signatureStatus(UUID doctorId, UUID orderId) {
    Order order = get(doctorId, orderId);
    if (order.status() == OrderStatus.SIGNED) {
      return SignatureStatus.signed(order);
    }
    TransactionalRequest request = orders.transactionalRequest(doctorId, orderId).orElse(null);
    if (request == null) {
      return SignatureStatus.pending();
    }
    if (request.state() != TransactionalState.AWAITING_VALIDATION) {
      return SignatureStatus.of(request);
    }
    TransactionalSignatureProvider provider = provider();
    Instant now = clock.instant();
    if (!orders.claimTransactionalPoll(doctorId, orderId, request.requestId(), now, now.minus(SIGNING_CLAIM_TIMEOUT))) {
      // Another query holds the order, or it just ended: answer from what is stored, ask the provider nothing.
      return storedStatus(doctorId, orderId);
    }
    boolean ended = false;
    try {
      String xml = orders.unsignedDocument(doctorId, orderId).orElseThrow(OrderNotFoundException::new);
      ResultOutcome outcome = provider.result(request.requestId());
      if (outcome instanceof ResultOutcome.Ready ready) {
        ended = true;
        signWithProviderCertificate(doctorId, orderId, request.requestId(), ready, xml);
      } else if (outcome instanceof ResultOutcome.NotReady) {
        if (!clock.instant().isBefore(request.releaseAt())) {
          ended = orders.endTransactionalRequest(doctorId, orderId, request.requestId(), TransactionalState.EXPIRED,
              "validation-expired");
          LOG.info("transactional request expired: order={} doctor={}", orderId, doctorId);
        }
      } else if (outcome instanceof ResultOutcome.ValidationFailed failed) {
        // The provider ended the request (for example its civil registry check failed): a new request may succeed.
        ended = orders.endTransactionalRequest(doctorId, orderId, request.requestId(), TransactionalState.FAILED,
            "identity-validation-failed");
        LOG.warn("transactional request failed: order={} doctor={} reason=identity-validation-failed providerCode={}",
            orderId, doctorId, failed.code() == null ? "none" : failed.code());
      } else {
        // The certificate was already handed over (and we did not sign), or the provider forgot the request: the
        // certificate cannot be had again, so this request is over and the doctor starts a new one.
        String reason = outcome instanceof ResultOutcome.AlreadyCollected ? "certificate-already-collected"
            : "request-unknown-to-provider";
        ended = orders.endTransactionalRequest(doctorId, orderId, request.requestId(), TransactionalState.FAILED,
            reason);
        LOG.warn("transactional request failed: order={} doctor={} reason={}", orderId, doctorId, reason);
      }
    } finally {
      if (!ended) {
        orders.releaseSigning(doctorId, orderId);
      }
    }
    return storedStatus(doctorId, orderId);
  }

  private void signWithProviderCertificate(UUID doctorId, UUID orderId, String requestId, ResultOutcome.Ready ready,
      String xml) {
    try {
      signAndStore(doctorId, orderId, new SignerCredential(ready.pkcs12(), ready.password()), xml, requestId);
      LOG.info("order signed with a transactional certificate: order={} doctor={}", orderId, doctorId);
    } catch (RuntimeException e) {
      // The provider gave the certificate once and it is gone now: this request cannot be retried.
      orders.endTransactionalRequest(doctorId, orderId, requestId, TransactionalState.FAILED, "signing-failed");
      LOG.warn("transactional signing failed after the certificate was taken: order={} doctor={} cause={}", orderId,
          doctorId, e.getClass().getSimpleName());
      throw e;
    }
  }

  /** The link of the request waiting for the doctor's validation; asks the provider nothing. */
  public String pendingValidationLink(UUID doctorId, UUID orderId) {
    if (get(doctorId, orderId).status() != OrderStatus.PENDING_SIGNATURE) {
      throw new NoValidationPendingException();
    }
    return orders.transactionalRequest(doctorId, orderId)
        .filter(r -> r.state() == TransactionalState.AWAITING_VALIDATION).map(TransactionalRequest::link)
        .orElseThrow(NoValidationPendingException::new);
  }

  private SignatureStatus storedStatus(UUID doctorId, UUID orderId) {
    Order order = get(doctorId, orderId);
    if (order.status() == OrderStatus.SIGNED) {
      return SignatureStatus.signed(order);
    }
    return orders.transactionalRequest(doctorId, orderId).map(SignatureStatus::of).orElseGet(SignatureStatus::pending);
  }

  private TransactionalSignatureProvider provider() {
    if (transactional == null) {
      throw new SigningMethodNotAvailableException(SigningMethod.TRANSACTIONAL);
    }
    return transactional;
  }

  private Order create(Doctor doctor, Bundle source, UUID patientId, String note, String openmrsOrderId) {
    Bundle document;
    try {
      document = issue.issue(source);
    } catch (IllegalArgumentException e) {
      throw new InvalidOrderException(e.getMessage());
    }
    Order order = new Order(UUID.randomUUID(), doctor.id(), OrderStatus.PENDING_SIGNATURE, patientId,
        summary(document), tests(document), note, clock.instant(), null);
    orders.insert(order, OrderDocumentXml.write(document), openmrsOrderId);
    return order;
  }

  private void validateTests(List<String> codes, Map<String, String> errors) {
    if (codes == null || codes.isEmpty()) {
      errors.put("tests", "must list at least one test");
      return;
    }
    if (codes.size() > MAX_TESTS) {
      errors.put("tests", "must list at most " + MAX_TESTS + " tests");
      return;
    }
    Set<String> seen = new HashSet<>();
    for (String code : codes) {
      if (code == null || code.isBlank()) {
        errors.put("tests", "must not contain blank codes");
        return;
      }
      if (!seen.add(code.trim())) {
        errors.put("tests", "must not repeat a test: " + code.trim());
        return;
      }
    }
  }

  /** The source Bundle an EMR would send for the stored patient and the signed-in doctor. */
  private Bundle sourceBundle(Doctor doctor, ClinicPatient stored, List<String> codes) {
    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
    Patient patient = new Patient();
    patient.setId("patient");
    patient.addName(new HumanName().setFamily(stored.familyName()).addGiven(stored.givenName()));
    patient.addIdentifier().setSystem(stored.identifierSystem()).setValue(stored.identifierValue());
    patient.setGender(AdministrativeGender.fromCode(stored.gender()));
    patient.setBirthDateElement(new DateType(stored.birthDate().toString()));
    bundle.addEntry().setResource(patient);
    Practitioner practitioner = new Practitioner();
    practitioner.setId("practitioner");
    practitioner.addName(new HumanName().setText(doctor.fullName()));
    bundle.addEntry().setResource(practitioner);
    for (int i = 0; i < codes.size(); i++) {
      ServiceRequest request = new ServiceRequest();
      request.setId("request-" + (i + 1));
      request.getCode().addCoding().setSystem(catalogSystem).setCode(codes.get(i).trim());
      request.setSubject(new Reference("Patient/patient"));
      request.setRequester(new Reference("Practitioner/practitioner"));
      bundle.addEntry().setResource(request);
    }
    return bundle;
  }

  private static PatientSummary summary(Bundle document) {
    Patient patient = resources(document, Patient.class).get(0);
    String identifier = patient.hasIdentifier() ? patient.getIdentifierFirstRep().getValue() : null;
    String written = patient.hasBirthDate() ? patient.getBirthDateElement().getValueAsString() : null;
    LocalDate born = null;
    if (written != null && written.length() == 10) {
      try {
        born = LocalDate.parse(written);
      } catch (java.time.DateTimeException e) {
        // an impossible date is left out of the summary; the document keeps what the EMR sent
      }
    }
    return new PatientSummary(patient.getNameFirstRep().getNameAsSingleString(), identifier, born);
  }

  private static List<OrderTest> tests(Bundle document) {
    List<OrderTest> tests = new ArrayList<>();
    for (ServiceRequest request : resources(document, ServiceRequest.class)) {
      var loinc = request.getCode().getCoding().get(0);
      var local = request.getCode().getCoding().get(1);
      tests.add(new OrderTest(local.getSystem(), local.getCode(), loinc.getCode(), loinc.getDisplay()));
    }
    return tests;
  }

  private static <T> List<T> resources(Bundle bundle, Class<T> type) {
    return bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource).filter(type::isInstance)
        .map(type::cast).toList();
  }
}
