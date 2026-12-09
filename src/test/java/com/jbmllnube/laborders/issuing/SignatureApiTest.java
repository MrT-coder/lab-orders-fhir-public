package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.jbmllnube.laborders.receiver.OpenShl;
import com.jbmllnube.laborders.receiver.OpenedOrder;
import com.jbmllnube.laborders.shl.ShlFileStore;
import com.jbmllnube.laborders.signing.SignerCredential;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** S2, S4, S6: signing a pending order with the doctor's own certificate gives the SHL link and QR. */
class SignatureApiTest extends IssuingApiTestBase {

  private static final String PROBLEM = "application/problem+json";
  private static final String SUBJECT = "CN=Dra. Signer,O=Synthetic Clinic,C=EC";

  @Autowired
  ShlFileStore store;

  @Autowired
  JdbcClient jdbc;

  @Test
  void aSignedOrderOpensInTheReceiverWithTheDoctorsCertificateAndTheLoincCodes() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU", "HGB", "TSH");

    JsonNode signed = JSON.readTree(mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString());

    String link = signed.get("link").asText();
    assertThat(link).startsWith("shlink:/");
    assertThat(signed.get("signer").asText()).contains("CN=Dra. Signer");
    assertThat(signed.get("signedAt").asText()).isNotBlank();
    assertThat(Base64.getDecoder().decode(signed.get("qrPngBase64").asText())).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');

    OpenedOrder opened = new OpenShl((url, recipient) -> {
      String path = url.getPath();
      return store.get(path.substring(path.lastIndexOf('/') + 1));
    }, "Laboratorio Test", Clock.systemUTC()).open(link);
    assertThat(opened.verification().signerSubject()).contains("CN=Dra. Signer");
    List<String> loinc = opened.order().getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
        .filter(ServiceRequest.class::isInstance).map(r -> ((ServiceRequest) r).getCode().getCodingFirstRep().getCode()).toList();
    assertThat(loinc).containsExactly("2345-7", "718-7", "3016-3");

    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer())).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SIGNED")).andExpect(jsonPath("$.link").value(link))
        .andExpect(jsonPath("$.signer").value(org.hamcrest.Matchers.containsString("CN=Dra. Signer")))
        .andExpect(jsonPath("$.signedAt").exists()).andExpect(jsonPath("$.signingUrl").doesNotExist());
  }

  @Test
  void concurrentSigningRequestsSignOnceAndStoreASingleShlFile(
      @org.springframework.beans.factory.annotation.Value("${laborders.shl.store-dir}") String storeDir) throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    java.nio.file.Path store = java.nio.file.Path.of(storeDir);
    long before;
    try (var files = java.nio.file.Files.list(store)) {
      before = files.count();
    }
    int threads = 8;
    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
    java.util.List<Integer> statuses = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    try {
      java.util.List<java.util.concurrent.Future<?>> done = new java.util.ArrayList<>();
      for (int i = 0; i < threads; i++) {
        done.add(pool.submit(() -> {
          start.await();
          statuses.add(mvc.perform(sign(doctor, id, PASSPHRASE)).andReturn().getResponse().getStatus());
          return null;
        }));
      }
      start.countDown();
      for (java.util.concurrent.Future<?> f : done) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }

    assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
    assertThat(statuses).filteredOn(s -> s != 200).containsOnly(409);
    try (var files = java.nio.file.Files.list(store)) {
      assertThat(files.count()).isEqualTo(before + 1);
    }
  }

  @Test
  void signingTwiceIsRefusedWith409AndKeepsTheFirstLink() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isOk());
    String link = storedLink(id);

    mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isConflict())
        .andExpect(header().string("Content-Type", PROBLEM));

    assertThat(storedLink(id)).isEqualTo(link);
  }

  @Test
  void aWrongPassphraseIsA401WithAGenericMessageAndTheOrderStaysPending() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");

    String body = mvc.perform(sign(doctor, id, "not the right passphrase")).andExpect(status().isUnauthorized())
        .andExpect(header().string("Content-Type", PROBLEM)).andReturn().getResponse().getContentAsString();

    assertThat(body).doesNotContain("not the right passphrase");
    mvc.perform(get("/api/orders/" + id).header("Authorization", doctor.bearer()))
        .andExpect(jsonPath("$.status").value("PENDING_SIGNATURE"));
    // The doctor can still sign with the right one.
    mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isOk());
  }

  @Test
  void tooManyWrongPassphrasesLockTheVaultWith423EvenForTheRightOne() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    for (int i = 0; i < 5; i++) {
      mvc.perform(sign(doctor, id, "wrong passphrase " + i)).andExpect(status().isUnauthorized());
    }

    mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isLocked())
        .andExpect(header().string("Content-Type", PROBLEM)).andExpect(jsonPath("$.lockedUntil").exists());
  }

  @Test
  void theTransactionalRouteIsNotImplementedYetAndBadBodiesAreRejected() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");

    mvc.perform(signWith(doctor, id, Map.of("method", "transactional", "passphrase", PASSPHRASE)))
        .andExpect(status().isNotImplemented()).andExpect(header().string("Content-Type", PROBLEM));
    mvc.perform(signWith(doctor, id, Map.of("method", "carrier-pigeon", "passphrase", PASSPHRASE)))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.method").exists());
    mvc.perform(signWith(doctor, id, Map.of("method", "own-certificate"))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.passphrase").exists());
    mvc.perform(signWith(doctor, id, Map.of("passphrase", PASSPHRASE))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.method").exists());
  }

  @Test
  void signingWithoutAnEnrolledCertificateIsRefusedAndExplained() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");

    mvc.perform(sign(doctor, id, PASSPHRASE)).andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("certificate")));
  }

  @Test
  void aDoctorCannotSignOrReadTheQrOfAnotherDoctorsOrder() throws Exception {
    SignedIn owner = signUpAndLogin();
    SignedIn other = signUpAndLogin();
    enrollCertificate(other, SUBJECT);
    String id = createPendingOrder(owner, "GLU");

    mvc.perform(sign(other, id, PASSPHRASE)).andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/" + id + "/qr.png").header("Authorization", other.bearer()))
        .andExpect(status().isNotFound());
    mvc.perform(sign(owner, UUID.randomUUID().toString(), PASSPHRASE)).andExpect(status().isNotFound());
  }

  @Test
  void signingAndTheQrNeedAToken() throws Exception {
    String id = UUID.randomUUID().toString();
    mvc.perform(post("/api/orders/" + id + "/signature").contentType(MediaType.APPLICATION_JSON)
        .content("{\"method\":\"own-certificate\",\"passphrase\":\"x\"}")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/orders/" + id + "/qr.png")).andExpect(status().isUnauthorized());
  }

  @Test
  void theQrImageDecodesToTheLinkAndOnlyExistsOnceSigned() throws Exception {
    SignedIn doctor = signUpAndLogin();
    enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    mvc.perform(get("/api/orders/" + id + "/qr.png").header("Authorization", doctor.bearer()))
        .andExpect(status().isConflict());
    String link = JSON.readTree(mvc.perform(sign(doctor, id, PASSPHRASE)).andReturn().getResponse().getContentAsString())
        .get("link").asText();

    byte[] png = mvc.perform(get("/api/orders/" + id + "/qr.png").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png")).andReturn().getResponse()
        .getContentAsByteArray();

    BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
    assertThat(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)))).getText())
        .isEqualTo(link);
  }

  @Test
  void noPassphraseCertificateBytesOrPasswordReachTheLogs() throws Exception {
    SignedIn doctor = signUpAndLogin();
    SignerCredential credential = enrollCertificate(doctor, SUBJECT);
    String id = createPendingOrder(doctor, "GLU");
    String secretPassphrase = "a very distinctive passphrase 7731";
    // Enrol again under a distinctive passphrase, then sign (right and wrong) while capturing every log line.
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .multipart(org.springframework.http.HttpMethod.PUT, "/api/me/vault/own-certificate")
        .file(new org.springframework.mock.web.MockMultipartFile("file", "d.p12", "application/x-pkcs12", credential.pkcs12()))
        .param("password", new String(credential.password())).param("passphrase", secretPassphrase)
        .header("Authorization", doctor.bearer())).andExpect(status().isOk());

    Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    Level before = root.getLevel();
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    root.setLevel(Level.DEBUG);
    root.addAppender(appender);
    try {
      mvc.perform(sign(doctor, id, "some wrong passphrase 9911")).andExpect(status().isUnauthorized());
      mvc.perform(sign(doctor, id, secretPassphrase)).andExpect(status().isOk());
    } finally {
      root.detachAppender(appender);
      root.setLevel(before);
    }

    StringBuilder logged = new StringBuilder();
    for (ILoggingEvent event : appender.list) {
      logged.append(event.getFormattedMessage()).append('\n');
      if (event.getThrowableProxy() != null) {
        logged.append(ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(event.getThrowableProxy())).append('\n');
      }
    }
    assertThat(appender.list).isNotEmpty();
    assertThat(logged.toString()).doesNotContain(secretPassphrase).doesNotContain("some wrong passphrase 9911")
        .doesNotContain(new String(credential.password()))
        .doesNotContain(Base64.getEncoder().encodeToString(credential.pkcs12()).substring(0, 60));
  }

  private String storedLink(String id) {
    return jdbc.sql("SELECT shl_link FROM orders WHERE id = ?").param(UUID.fromString(id)).query(String.class).single();
  }

  private MockHttpServletRequestBuilder sign(SignedIn doctor, String id, String passphrase) throws Exception {
    return signWith(doctor, id, Map.of("method", "own-certificate", "passphrase", passphrase));
  }

  private MockHttpServletRequestBuilder signWith(SignedIn doctor, String id, Map<String, String> body) throws Exception {
    return post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
  }
}
