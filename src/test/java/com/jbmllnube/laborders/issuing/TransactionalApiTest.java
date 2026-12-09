package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.receiver.OpenShl;
import com.jbmllnube.laborders.receiver.OpenedOrder;
import com.jbmllnube.laborders.shl.ShlFileStore;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.jbmllnube.laborders.transactional.StubFirmaSegura;
import com.jbmllnube.laborders.transactional.StubFirmaSegura.Result;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * S4: the transactional signing route against a stub provider: terms, registering a request, polling the result
 * (the two 403 answers tell "not yet" from "already taken"), signing once with the certificate the provider hands
 * over, and dropping the identity photos.
 */
@org.springframework.context.annotation.Import(TransactionalApiTest.PauseHook.class)
class TransactionalApiTest extends IssuingApiTestBase {

  /** Lets a test stop a poll right before it claims the order, to restart the request in that gap. */
  static volatile CountDownLatch pollReached;
  static volatile CountDownLatch pollProceed;

  @org.springframework.boot.test.context.TestConfiguration
  static class PauseHook {
    @org.springframework.context.annotation.Bean
    static org.springframework.beans.factory.config.BeanPostProcessor pausePollClaim() {
      return new org.springframework.beans.factory.config.BeanPostProcessor() {
        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
          if (!(bean instanceof OrderRepository repository)) {
            return bean;
          }
          return java.lang.reflect.Proxy.newProxyInstance(OrderRepository.class.getClassLoader(),
              new Class<?>[] {OrderRepository.class}, (proxy, method, args) -> {
                if (method.getName().equals("claimTransactionalPoll") && pollReached != null) {
                  CountDownLatch reached = pollReached;
                  CountDownLatch proceed = pollProceed;
                  pollReached = null;
                  reached.countDown();
                  proceed.await();
                }
                try {
                  return method.invoke(repository, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                  throw e.getCause();
                }
              });
        }
      };
    }
  }

  private static final String PROBLEM = "application/problem+json";
  private static final String SUBJECT = "CN=Dra. Transactional,O=Provider Issued,C=EC";
  private static final StubFirmaSegura PROVIDER = start();

  private static StubFirmaSegura start() {
    try {
      return new StubFirmaSegura();
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void providerProperties(DynamicPropertyRegistry registry) {
    registry.add("laborders.firmasegura.transactional.base-url", PROVIDER::baseUrl);
    registry.add("laborders.firmasegura.transactional.token", () -> StubFirmaSegura.TOKEN);
  }

  @Autowired
  JdbcClient jdbc;

  @Autowired
  ShlFileStore store;

  @Value("${laborders.shl.store-dir}")
  String storeDir;

  @AfterAll
  static void stop() {
    PROVIDER.close();
  }

  @AfterEach
  void reset() {
    PROVIDER.reset();
  }

  // ---- terms --------------------------------------------------------------------------------------------------

  @Test
  void theTermsAreFetchedFromTheProviderAndPassedThroughWithoutBeingStored() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");
    PROVIDER.terms("terms-v7-unique", "<h1>Current terms</h1>");

    mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.termsAndConditionsId").value("terms-v7-unique"))
        .andExpect(jsonPath("$.content").value("<h1>Current terms</h1>"));

    assertThat(PROVIDER.seen()).hasSize(1);
    assertThat(PROVIDER.seen().get(0).authorization()).as("the public terms query gets no token").isNull();
    assertThat(databaseText()).doesNotContain("terms-v7-unique");
  }

  @Test
  void theTermsOfAnotherDoctorsOrderAreNotServed() throws Exception {
    SignedIn owner = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    String id = createPendingOrder(owner, "GLU");

    mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms").header("Authorization", other.bearer()))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms")).andExpect(status().isUnauthorized());
    assertThat(PROVIDER.seen()).isEmpty();
  }

  // ---- registering a request ----------------------------------------------------------------------------------

  @Test
  void aRequestCarriesTheProfileTheAcceptedTermsAndAUniqueReferenceAndAnswers202WithTheLink() throws Exception {
    SignedIn doctor = signUpAndLogin();
    Map<String, String> profile = enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");

    JsonNode started = JSON.readTree(mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("AWAITING_VALIDATION")).andReturn().getResponse().getContentAsString());

    assertThat(started.get("validationLink").asText()).startsWith("https://validation.example.test/");
    assertThat(started.get("expiresAt").asText()).isNotBlank();
    JsonNode sent = JSON.readTree(PROVIDER.seen().get(0).body());
    assertThat(sent.get("identificationNumber").asText()).isEqualTo(profile.get("identificationNumber"));
    assertThat(sent.get("fingerCode").asText()).isEqualTo(profile.get("fingerCode"));
    assertThat(sent.get("email").asText()).isEqualTo(profile.get("email"));
    assertThat(sent.get("cellphoneNumber").asText()).isEqualTo(profile.get("cellphoneNumber"));
    assertThat(sent.get("city").asText()).isEqualTo("Quito");
    assertThat(sent.get("address").asText()).isEqualTo(profile.get("address"));
    assertThat(sent.get("termsAndConditionsId").asText()).isEqualTo("terms-v1");
    assertThat(sent.get("validationLinkLifetime").asText()).isEqualTo("15");
    String reference = sent.get("referenceTransaction").asText();
    assertThat(reference).startsWith("lab-").hasSizeLessThanOrEqualTo(100);
    assertThat(jdbc.sql("SELECT tx_reference FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .single()).isEqualTo(reference);
    assertThat(PROVIDER.seen().get(0).authorization()).isEqualTo("Bearer " + StubFirmaSegura.TOKEN);

    mvc.perform(get("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AWAITING_VALIDATION"))
        .andExpect(jsonPath("$.validationLink").value(started.get("validationLink").asText()));
    // The order itself stays pending and shows the signing page, not a link.
    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer()))
        .andExpect(jsonPath("$.status").value("PENDING_SIGNATURE"));
  }

  @Test
  void theValidationLinkAlsoComesAsAQrImageOnlyWhileARequestWaits() throws Exception {
    SignedIn doctor = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    String qr = "/api/orders/" + id + "/signature/transactional/validation-qr.png";
    mvc.perform(get(qr).header("Authorization", doctor.bearer())).andExpect(status().isConflict());

    String link = started(doctor, id);

    byte[] png = mvc.perform(get(qr).header("Authorization", doctor.bearer())).andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "image/png")).andReturn().getResponse().getContentAsByteArray();
    var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
    assertThat(new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
        new com.google.zxing.common.HybridBinarizer(new com.google.zxing.client.j2se.BufferedImageLuminanceSource(image))))
        .getText()).isEqualTo(link);
    mvc.perform(get(qr).header("Authorization", other.bearer())).andExpect(status().isNotFound());
    mvc.perform(get(qr)).andExpect(status().isUnauthorized());
  }

  @Test
  void everyRequestGetsItsOwnReference() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String first = createPendingOrder(doctor, "GLU");
    String second = createPendingOrder(doctor, "HGB");

    mvc.perform(start(doctor, first, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());
    mvc.perform(start(doctor, second, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());

    List<String> references = PROVIDER.seen().stream().map(s -> JSON_TREE(s.body()).get("referenceTransaction").asText())
        .toList();
    assertThat(references).hasSize(2).doesNotHaveDuplicates();
  }

  @Test
  void theTermsErrorsOfTheProviderAreA409AskingToAcceptTheCurrentTermsAndTheOrderStaysFree() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    PROVIDER.registerAnswers(412, "{\"message\":\"terms not current\"}");

    mvc.perform(start(doctor, id, "terms-old", PASSPHRASE)).andExpect(status().isConflict())
        .andExpect(header().string("Content-Type", PROBLEM)).andExpect(jsonPath("$.code").value("terms-not-current"));

    PROVIDER.registerAnswers(200, null);
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());
  }

  @Test
  void otherProviderRefusalsAre422WithoutPersonalDataAndProviderFailuresAre502() throws Exception {
    SignedIn doctor = signUpAndLogin();
    Map<String, String> profile = enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");

    PROVIDER.registerAnswers(400, "{\"message\":\"bad " + profile.get("identificationNumber")
        + " value\",\"errors\":[{\"field\":\"address\",\"message\":\"too short: " + profile.get("address") + "\"}]}");
    String refused = mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isUnprocessableContent())
        .andExpect(header().string("Content-Type", PROBLEM)).andExpect(jsonPath("$.code").value("provider-rejected"))
        .andExpect(jsonPath("$.fields[0]").value("address")).andReturn().getResponse().getContentAsString();
    assertThat(refused).doesNotContain(profile.get("identificationNumber")).doesNotContain(profile.get("address"))
        .doesNotContain(profile.get("email"));

    PROVIDER.registerAnswers(409, "{\"message\":\"duplicate\"}");
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isUnprocessableContent());

    PROVIDER.registerAnswers(500, "{\"message\":\"boom\"}");
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.code").value("signature-provider-unavailable"));
    // The provider rejecting our token is our problem, not the doctor's: also a 502, and the token is not echoed.
    PROVIDER.registerAnswers(401, "{\"message\":\"unauthorized\"}");
    String unauthorized = mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isBadGateway())
        .andReturn().getResponse().getContentAsString();
    assertThat(unauthorized).doesNotContain(StubFirmaSegura.TOKEN);

    // After all the failures the order was never held.
    PROVIDER.registerAnswers(200, null);
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());
  }

  @Test
  void aWrongPassphraseIsA401WithoutCallingTheProviderAndAMissingProfileIsA422() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("profile-not-enrolled"));

    enrollProfile(doctor);
    mvc.perform(start(doctor, id, "terms-v1", "not the right passphrase")).andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("wrong-passphrase"));
    assertThat(PROVIDER.registrations()).isZero();
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());
  }

  @Test
  void theTermsIdIsRequiredAndAnotherDoctorsOrderIsA404() throws Exception {
    SignedIn doctor = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");

    mvc.perform(post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("method", "transactional", "passphrase", PASSPHRASE))))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.termsAndConditionsId").exists());
    assertThat(PROVIDER.registrations()).isZero();

    mvc.perform(start(other, id, "terms-v1", PASSPHRASE)).andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/" + id + "/signature").header("Authorization", other.bearer()))
        .andExpect(status().isNotFound());
  }

  @Test
  void anOrderAwaitingValidationRefusesAnotherAttemptUntilTheRequestIsReleased() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());

    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("signing-in-progress"));
    // Own-certificate signing is told apart from "already signed": the order is not signed, a request holds it.
    mvc.perform(post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("method", "own-certificate", "passphrase", PASSPHRASE))))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("signing-in-progress"));
    assertThat(PROVIDER.registrations()).isEqualTo(1);

    // Nobody validated before the link expired and the margin passed: the order is released.
    jdbc.sql("UPDATE orders SET tx_release_at = now() - interval '1 minute' WHERE id = ?").param(UUID.fromString(id))
        .update();
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted());
    assertThat(PROVIDER.registrations()).isEqualTo(2);
  }

  // ---- polling ------------------------------------------------------------------------------------------------

  @Test
  void aRequestNotProcessedYetKeepsAwaitingAndItsLinkSurvivesPolling() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    String link = started(doctor, id);

    for (int i = 0; i < 2; i++) {
      mvc.perform(poll(doctor, id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AWAITING_VALIDATION"))
          .andExpect(jsonPath("$.validationLink").value(link));
    }
    assertThat(PROVIDER.resultCalls()).isEqualTo(2);
    String query = PROVIDER.seen().get(PROVIDER.seen().size() - 1).query();
    assertThat(query).startsWith("transactionalSignatureRequestId=req-");
  }

  @Test
  void aValidatedRequestSignsTheOrderWithTheProvidersCertificateAndOpensInTheReceiver() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU", "HGB", "TSH");
    started(doctor, id);
    PROVIDER.certificate(TestCredentials.create(SUBJECT)).result(Result.READY);

    JsonNode signed = JSON.readTree(mvc.perform(poll(doctor, id)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SIGNED")).andReturn().getResponse().getContentAsString());

    String link = signed.get("link").asText();
    assertThat(link).startsWith("shlink:/");
    assertThat(signed.get("signer").asText()).contains("CN=Dra. Transactional");
    assertThat(signed.get("signedAt").asText()).isNotBlank();
    assertThat(java.util.Base64.getDecoder().decode(signed.get("qrPngBase64").asText()))
        .startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
    OpenedOrder opened = new OpenShl((url, recipient) -> {
      String path = url.getPath();
      return store.get(path.substring(path.lastIndexOf('/') + 1));
    }, "Laboratorio Test", Clock.systemUTC()).open(link);
    assertThat(opened.verification().signerSubject()).contains("CN=Dra. Transactional");

    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer()))
        .andExpect(jsonPath("$.status").value("SIGNED")).andExpect(jsonPath("$.link").value(link));
    // Signed: asking again answers from the order and never asks the provider again.
    int calls = PROVIDER.resultCalls();
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("SIGNED")).andExpect(jsonPath("$.link").value(link));
    assertThat(PROVIDER.resultCalls()).isEqualTo(calls);
    mvc.perform(get("/api/orders/" + id + "/qr.png").header("Authorization", doctor.bearer())).andExpect(status().isOk());
    mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isConflict());
  }

  @Test
  void identityPhotosInTheResultNeverReachLogsDatabaseOrResponses() throws Exception {
    SignedIn doctor = signUpAndLogin();
    Map<String, String> profile = enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    SignerCredential credential = TestCredentials.create(SUBJECT);
    PROVIDER.certificate(credential);

    ListAppender<ILoggingEvent> appender = captureLogs();
    List<String> responses = new ArrayList<>();
    try {
      responses.add(mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andReturn().getResponse().getContentAsString());
      PROVIDER.result(Result.READY);
      responses.add(mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("SIGNED")).andReturn()
          .getResponse().getContentAsString());
      responses.add(mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer())).andReturn()
          .getResponse().getContentAsString());
    } finally {
      release(appender);
    }

    assertThat(PROVIDER.certificatesGiven()).isEqualTo(1);
    String logged = logText(appender);
    assertThat(appender.list).isNotEmpty();
    String everything = logged + "\n" + String.join("\n", responses) + "\n" + databaseText();
    assertThat(everything).doesNotContain(StubFirmaSegura.BIOMETRIC_MARKER)
        .doesNotContain(HexFormat.of().formatHex(StubFirmaSegura.BIOMETRIC_MARKER.getBytes()))
        .doesNotContain(new String(credential.password()))
        .doesNotContain(java.util.Base64.getEncoder().encodeToString(credential.pkcs12()).substring(0, 60))
        .doesNotContain(profile.get("identificationNumber")).doesNotContain(profile.get("address"))
        .doesNotContain(profile.get("email")).doesNotContain(profile.get("fingerCode"));
  }

  @Test
  void theTokenNeverReachesLogsOrProblems() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    ListAppender<ILoggingEvent> appender = captureLogs();
    List<String> bodies = new ArrayList<>();
    try {
      bodies.add(mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms")
          .header("Authorization", doctor.bearer())).andReturn().getResponse().getContentAsString());
      for (int status : new int[] {401, 403, 412, 500, 400}) {
        PROVIDER.registerAnswers(status, "{\"message\":\"Bearer " + StubFirmaSegura.TOKEN + "\"}");
        bodies.add(mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andReturn().getResponse().getContentAsString());
      }
      PROVIDER.registerAnswers(200, null);
      started(doctor, id);
      PROVIDER.resultStatus(401);
      bodies.add(mvc.perform(poll(doctor, id)).andExpect(status().isBadGateway()).andReturn().getResponse()
          .getContentAsString());
    } finally {
      release(appender);
    }

    assertThat(appender.list).isNotEmpty();
    assertThat(logText(appender) + String.join("\n", bodies)).doesNotContain(StubFirmaSegura.TOKEN);
  }

  @Test
  void aCertificateAlreadyTakenFailsTheRequestAndTheDoctorCanStartANewOne() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    String firstReference = reference(id);
    PROVIDER.result(Result.ALREADY_SENT);

    mvc.perform(poll(doctor, id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.reason").value("certificate-already-collected"))
        .andExpect(jsonPath("$.validationLink").doesNotExist());
    int calls = PROVIDER.resultCalls();
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("FAILED"));
    assertThat(PROVIDER.resultCalls()).isEqualTo(calls);
    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer()))
        .andExpect(jsonPath("$.status").value("PENDING_SIGNATURE"));

    started(doctor, id);
    assertThat(reference(id)).isNotEqualTo(firstReference);
    PROVIDER.certificate(TestCredentials.create(SUBJECT)).result(Result.READY);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("SIGNED"));
  }

  @Test
  void aRequestNobodyValidatedExpiresAfterTheLinkAndTheMarginAndCanBeRestarted() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);

    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("AWAITING_VALIDATION"));
    jdbc.sql("UPDATE orders SET tx_release_at = now() - interval '1 minute' WHERE id = ?").param(UUID.fromString(id))
        .update();
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("EXPIRED"))
        .andExpect(jsonPath("$.reason").value("validation-expired"));

    started(doctor, id);
  }

  @Test
  void aPollThatReadOneRequestNeverActsOnTheRequestThatReplacedItAfterARestart() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    String firstRequest = requestId(id);
    jdbc.sql("UPDATE orders SET tx_release_at = now() - interval '1 minute' WHERE id = ?").param(UUID.fromString(id))
        .update();
    PROVIDER.result(Result.ALREADY_SENT);
    pollReached = new CountDownLatch(1);
    pollProceed = new CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<String> stale = pool.submit(() -> mvc.perform(poll(doctor, id)).andReturn().getResponse()
          .getContentAsString());
      assertThat(pollReached.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

      // The doctor restarts (allowed: the first request was released) while that poll waits to claim the order.
      started(doctor, id);
      String secondRequest = requestId(id);
      assertThat(secondRequest).isNotEqualTo(firstRequest);
      pollProceed.countDown();
      JsonNode answer = JSON.readTree(stale.get(10, java.util.concurrent.TimeUnit.SECONDS));

      assertThat(answer.get("status").asText()).isEqualTo("AWAITING_VALIDATION");
      assertThat(jdbc.sql("SELECT tx_state FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
          .single()).isEqualTo("AWAITING_VALIDATION");
      assertThat(requestId(id)).isEqualTo(secondRequest);
      assertThat(PROVIDER.seen()).noneMatch(seen -> seen.path().contains("result")
          && seen.query().contains(firstRequest));
    } finally {
      pollProceed.countDown();
      pollReached = null;
      pool.shutdownNow();
    }
  }

  @Test
  void aSignedOrderNoLongerServesTheValidationLinkOrTheTermsAndKeepsNoLink() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    PROVIDER.certificate(TestCredentials.create(SUBJECT)).result(Result.READY);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("SIGNED"));

    mvc.perform(get("/api/orders/" + id + "/signature/transactional/validation-qr.png")
        .header("Authorization", doctor.bearer())).andExpect(status().isConflict());
    mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms").header("Authorization", doctor.bearer()))
        .andExpect(status().isConflict());
    assertThat(jdbc.sql("SELECT tx_link FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .optional()).isEmpty();
  }

  @Test
  void aRequestThatEndsDropsItsStoredLink() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    PROVIDER.result(Result.ALREADY_SENT);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("FAILED"));

    assertThat(jdbc.sql("SELECT tx_link FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .optional()).isEmpty();
  }

  @Test
  void aTooManyRequestsAnswerOfTheProviderIs502AndNotACheckYourProfile422() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);

    PROVIDER.resultStatus(429);
    mvc.perform(poll(doctor, id)).andExpect(status().isBadGateway());
    PROVIDER.resultStatus(409);
    mvc.perform(poll(doctor, id)).andExpect(status().isBadGateway());
    PROVIDER.resultStatus(0).result(Result.NOT_INITIALIZED);
    mvc.perform(poll(doctor, id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AWAITING_VALIDATION"));
  }

  @Test
  void providerFailuresWhilePollingAre502AndLeaveTheRequestAwaiting() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);

    PROVIDER.resultStatus(500);
    mvc.perform(poll(doctor, id)).andExpect(status().isBadGateway());
    PROVIDER.resultStatus(0).result(Result.UNKNOWN_FORBIDDEN);
    mvc.perform(poll(doctor, id)).andExpect(status().isBadGateway());
    PROVIDER.result(Result.NOT_PROCESSED);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("AWAITING_VALIDATION"));

    PROVIDER.result(Result.NOT_FOUND);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.reason").value("request-unknown-to-provider"));
  }

  @Test
  void aRequestTheProviderEndedInErrorFailsSoTheDoctorCanStartAgain() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    PROVIDER.resultStatus(500).validationState("ERROR", "CIVIL_REGISTRY_BLOCKED");

    ListAppender<ILoggingEvent> appender = captureLogs();
    String body;
    try {
      body = mvc.perform(poll(doctor, id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
          .andExpect(jsonPath("$.reason").value("identity-validation-failed"))
          .andReturn().getResponse().getContentAsString();
    } finally {
      release(appender);
    }

    assertThat(body + databaseText()).doesNotContain(StubFirmaSegura.PERSONAL_MARKER);
    assertThat(logText(appender)).contains("CIVIL_REGISTRY_BLOCKED").doesNotContain(StubFirmaSegura.PERSONAL_MARKER)
        .doesNotContain(StubFirmaSegura.BIOMETRIC_MARKER);
    assertThat(jdbc.sql("SELECT tx_link FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .optional()).isEmpty();
    PROVIDER.resultStatus(0).validationState("PENDING", null);
    int before = PROVIDER.registrations();
    started(doctor, id);
    assertThat(PROVIDER.registrations()).isEqualTo(before + 1);
  }

  @Test
  void aCertificateThatCannotSignFailsTheRequestBecauseItCannotBeTakenAgain() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    PROVIDER.certificate(new SignerCredential("not a pkcs12 file".getBytes(), "x".toCharArray())).result(Result.READY);

    mvc.perform(poll(doctor, id)).andExpect(status().is5xxServerError());

    assertThat(PROVIDER.certificatesGiven()).isEqualTo(1);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.reason").value("signing-failed"));
    assertThat(PROVIDER.certificatesGiven()).isEqualTo(1);
  }

  @Test
  void twoPollsArrivingTogetherDownloadAndSignOnce() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollProfile(doctor);
    String id = createPendingOrder(doctor, "GLU");
    started(doctor, id);
    PROVIDER.certificate(TestCredentials.create(SUBJECT)).result(Result.READY).resultDelay(700);
    long before = files();

    int threads = 4;
    CountDownLatch go = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<String> states = Collections.synchronizedList(new ArrayList<>());
    try {
      List<Future<?>> done = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        done.add(pool.submit(() -> {
          go.await();
          states.add(JSON.readTree(mvc.perform(poll(doctor, id)).andReturn().getResponse().getContentAsString())
              .get("status").asText());
          return null;
        }));
      }
      go.countDown();
      for (Future<?> f : done) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }

    assertThat(PROVIDER.resultCalls()).isEqualTo(1);
    assertThat(PROVIDER.certificatesGiven()).isEqualTo(1);
    assertThat(files()).isEqualTo(before + 1);
    assertThat(states).containsOnly("SIGNED", "AWAITING_VALIDATION");
    assertThat(states).filteredOn("SIGNED"::equals).hasSize(1);
    mvc.perform(poll(doctor, id)).andExpect(jsonPath("$.status").value("SIGNED"));
  }

  @Test
  void anOrderWithNoRequestIsPendingAndTheMethodsEndpointShowsTheRouteOn() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");

    mvc.perform(poll(doctor, id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    mvc.perform(get("/api/signing-methods").header("Authorization", doctor.bearer())).andExpect(status().isOk())
        .andExpect(jsonPath("$.transactional").value(true)).andExpect(jsonPath("$.ownCertificate").value(true));
    mvc.perform(get("/api/signing-methods")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/orders/" + id + "/signature")).andExpect(status().isUnauthorized());
  }

  // ---- helpers ------------------------------------------------------------------------------------------------

  /** Seals a profile whose values are unique to this call, so a scan of the shared database can look for them. */
  private Map<String, String> enrollProfile(SignedIn doctor) throws Exception {
    java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
    String suffix = Long.toString(random.nextLong(10_000_000L, 99_999_999L));
    Map<String, String> profile = Map.of("identificationNumber", "17" + suffix, "fingerCode", "V43" + suffix.substring(0, 7),
        "email", "ana" + suffix + "@clinic.example", "cellphoneNumber", "+59398" + suffix.substring(0, 7),
        "city", "Quito", "address", "Calle Unica " + suffix + " y Colon", "passphrase", PASSPHRASE);
    mvc.perform(put("/api/me/vault/transactional-profile").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(profile)).header("Authorization", doctor.bearer()))
        .andExpect(status().isCreated());
    return profile;
  }

  private MockHttpServletRequestBuilder start(SignedIn doctor, String id, String termsId, String passphrase)
      throws Exception {
    return post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(
            Map.of("method", "transactional", "passphrase", passphrase, "termsAndConditionsId", termsId)));
  }

  private MockHttpServletRequestBuilder poll(SignedIn doctor, String id) {
    return get("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer());
  }

  /** Starts a request and returns the validation link. */
  private String started(SignedIn doctor, String id) throws Exception {
    return JSON.readTree(mvc.perform(start(doctor, id, "terms-v1", PASSPHRASE)).andExpect(status().isAccepted())
        .andReturn().getResponse().getContentAsString()).get("validationLink").asText();
  }

  private String requestId(String id) {
    return jdbc.sql("SELECT tx_request_id FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class)
        .single();
  }

  private String reference(String id) {
    return jdbc.sql("SELECT tx_reference FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class).single();
  }

  private long files() throws Exception {
    try (var files = Files.list(Path.of(storeDir))) {
      return files.count();
    }
  }

  private static JsonNode JSON_TREE(String body) {
    try {
      return JSON.readTree(body);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** Every row of every table as text (bytea as hex), to look for anything that must not be stored. */
  private String databaseText() {
    StringBuilder all = new StringBuilder();
    List<String> tables = jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' "
        + "AND table_type = 'BASE TABLE'").query(String.class).list();
    for (String table : tables) {
      for (String row : jdbc.sql("SELECT t::text FROM \"" + table + "\" t").query(String.class).list()) {
        all.append(row).append('\n');
      }
    }
    return all.toString();
  }

  private static ListAppender<ILoggingEvent> captureLogs() {
    Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    root.setLevel(Level.DEBUG);
    root.addAppender(appender);
    return appender;
  }

  private static void release(ListAppender<ILoggingEvent> appender) {
    Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    root.detachAppender(appender);
    root.setLevel(Level.INFO);
  }

  private static String logText(ListAppender<ILoggingEvent> appender) {
    StringBuilder logged = new StringBuilder();
    for (ILoggingEvent event : appender.list) {
      logged.append(event.getFormattedMessage()).append('\n');
      if (event.getThrowableProxy() != null) {
        logged.append(ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(event.getThrowableProxy())).append('\n');
      }
    }
    return logged.toString();
  }
}
