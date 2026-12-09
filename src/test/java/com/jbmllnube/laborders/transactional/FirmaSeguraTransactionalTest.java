package com.jbmllnube.laborders.transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbmllnube.laborders.signing.TestCredentials;
import com.jbmllnube.laborders.transactional.StubFirmaSegura.Result;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.RegistrationRequest;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider.ResultOutcome;
import com.jbmllnube.laborders.vault.TransactionalProfile;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** S4: the adapter alone, against stub providers: the two 403 answers, redirects, hosts, timeouts and big answers. */
class FirmaSeguraTransactionalTest {

  private StubFirmaSegura provider;
  private FirmaSeguraTransactional adapter;

  @BeforeEach
  void setUp() throws Exception {
    provider = new StubFirmaSegura();
    adapter = adapterTo(provider.baseUrl(), provider.baseUrl(), Duration.ofSeconds(5));
  }

  @AfterEach
  void tearDown() {
    provider.close();
  }

  private static FirmaSeguraTransactional adapterTo(String collector, String manager, Duration timeout) {
    return new FirmaSeguraTransactional(FirmaSeguraTransactional.newHttpClient(), URI.create(collector),
        URI.create(manager), StubFirmaSegura.TOKEN, timeout);
  }

  @Test
  void theThreeForbiddenAnswersAreToldApartByTheirMessage() {
    provider.result(Result.NOT_PROCESSED);
    assertThat(adapter.result("r1")).isInstanceOf(ResultOutcome.NotReady.class);
    // The doctor has not opened the validation link yet: still awaiting, not a provider failure.
    provider.result(Result.NOT_INITIALIZED);
    assertThat(adapter.result("r1")).isInstanceOf(ResultOutcome.NotReady.class);
    provider.result(Result.ALREADY_SENT);
    assertThat(adapter.result("r1")).isInstanceOf(ResultOutcome.AlreadyCollected.class);
  }

  @Test
  void aForbiddenAnswerWithAnUnknownMessageIsNotGuessedAt() {
    provider.result(Result.UNKNOWN_FORBIDDEN);
    assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderUnavailableException.class);
    provider.result(Result.EMPTY_FORBIDDEN);
    assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderUnavailableException.class);
    provider.result(Result.NOT_FOUND);
    assertThat(adapter.result("r1")).isInstanceOf(ResultOutcome.Unknown.class);
  }

  @Test
  void theReadyAnswerGivesTheCertificateAndItsPassword() {
    var credential = TestCredentials.create("CN=Adapter Test,C=EC");
    provider.certificate(credential).result(Result.READY);

    ResultOutcome outcome = adapter.result("r1");

    assertThat(outcome).isInstanceOf(ResultOutcome.Ready.class);
    ResultOutcome.Ready ready = (ResultOutcome.Ready) outcome;
    assertThat(ready.pkcs12()).isEqualTo(credential.pkcs12());
    assertThat(ready.password()).isEqualTo(credential.password());
    assertThat(ready.toString()).doesNotContain(new String(credential.password()));
  }

  @Test
  void theCertificateIsTakenWithoutReadingTheAttachmentsThatFollowIt() {
    var credential = TestCredentials.create("CN=Adapter Test,C=EC");
    // Larger than the body cap: reading on past the certificate would lose the one-time certificate.
    provider.certificate(credential).result(Result.READY).attachmentBytesAfterCertificate(50L * 1024 * 1024);

    ResultOutcome outcome = adapter.result("r1");

    assertThat(outcome).isInstanceOf(ResultOutcome.Ready.class);
    assertThat(((ResultOutcome.Ready) outcome).pkcs12()).isEqualTo(credential.pkcs12());
  }

  @Test
  void aFailedResultQueryOfARequestTheProviderEndedInErrorIsAFailedValidationWithItsCode() {
    provider.resultStatus(500).validationState("ERROR", "CIVIL_REGISTRY_BLOCKED");

    ResultOutcome outcome = adapter.result("r1");

    assertThat(outcome).isEqualTo(new ResultOutcome.ValidationFailed("CIVIL_REGISTRY_BLOCKED"));
    assertThat(provider.seen()).extracting(StubFirmaSegura.Seen::path).containsExactly(
        "/manager/transactional-signature/result", "/manager/transactional-signature/validation-status");
    assertThat(provider.seen().get(1).query()).isEqualTo("transactionalSignatureRequestId=r1");
    assertThat(provider.seen().get(1).authorization()).isEqualTo("Bearer " + StubFirmaSegura.TOKEN);
  }

  @Test
  void aFailedResultQueryOfARequestStillInProgressStaysAProviderFailure() {
    provider.resultStatus(500).validationState("PENDING", null);
    assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderUnavailableException.class);

    provider.resultStatus(0).result(Result.UNKNOWN_FORBIDDEN).validationState("ERROR", null);
    assertThat(adapter.result("r1")).isEqualTo(new ResultOutcome.ValidationFailed(null));
  }

  @Test
  void aValidationStatusThatIsNotAnOkAnswerIsNotReadAsAVerdict() {
    provider.resultStatus(500).validationState("ERROR", "CIVIL_REGISTRY_BLOCKED").validationStatusCode(503);
    assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderUnavailableException.class);
  }

  @Test
  void theCodeOfTheLastFailedStepIsTakenAndAStepWithoutACodeDoesNotEraseIt() {
    provider.resultStatus(500).validationState("ERROR", "CIVIL_REGISTRY_BLOCKED").laterValidationError("FACE_VALIDATION_FAILED");
    assertThat(adapter.result("r1")).isEqualTo(new ResultOutcome.ValidationFailed("FACE_VALIDATION_FAILED"));
  }

  @Test
  void anErrorCodeThatIsNotAPlainCodeIsDropped() {
    provider.resultStatus(500).validationState("ERROR", "<b>" + StubFirmaSegura.PERSONAL_MARKER + "</b>");
    assertThat(adapter.result("r1")).isEqualTo(new ResultOutcome.ValidationFailed(null));
  }

  @Test
  void aTooManyRequestsOrConflictAnswerIsTemporaryNotARefusalOfTheDoctorsData() {
    for (int status : new int[] {429, 409, 408}) {
      provider.resultStatus(status);
      assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderUnavailableException.class);
    }
    provider.resultStatus(400);
    assertThatThrownBy(() -> adapter.result("r1")).isInstanceOf(ProviderRejectedException.class);
  }

  @Test
  void aRedirectIsNeverFollowedSoTheTokenIsNotSentToAnotherHost() throws Exception {
    List<String> hits = new CopyOnWriteArrayList<>();
    HttpServer elsewhere = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    elsewhere.createContext("/", exchange -> {
      hits.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
      exchange.sendResponseHeaders(200, -1);
      exchange.close();
    });
    elsewhere.start();
    HttpServer redirecting = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    redirecting.createContext("/", exchange -> {
      exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + elsewhere.getAddress().getPort() + "/x");
      exchange.sendResponseHeaders(302, -1);
      exchange.close();
    });
    redirecting.start();
    try {
      FirmaSeguraTransactional redirected = adapterTo("http://127.0.0.1:" + redirecting.getAddress().getPort(),
          "http://127.0.0.1:" + redirecting.getAddress().getPort(), Duration.ofSeconds(5));

      assertThatThrownBy(redirected::currentTerms).isInstanceOf(ProviderUnavailableException.class);
      assertThatThrownBy(() -> redirected.result("r1")).isInstanceOf(ProviderUnavailableException.class);
      assertThat(hits).isEmpty();
    } finally {
      redirecting.stop(0);
      elsewhere.stop(0);
    }
  }

  @Test
  void theCurrentTransactionalTermsComeFromThePublicByTypeQueryWithoutTheToken() throws Exception {
    adapterTo(provider.baseUrl(), provider.baseUrl(), Duration.ofSeconds(5)).currentTerms();

    StubFirmaSegura.Seen call = provider.seen().get(0);
    assertThat(call.path()).isEqualTo("/gateway/collector/terms-and-conditions/by-type");
    assertThat(call.query()).isEqualTo("type=TRANSACTIONAL_SIGNATURE");
    assertThat(call.authorization()).isNull();
  }

  @Test
  void theResultGoesToTheManagerBaseAndTheRestToTheCollectorBase() throws Exception {
    try (StubFirmaSegura manager = new StubFirmaSegura()) {
      FirmaSeguraTransactional split = adapterTo(provider.baseUrl(), manager.baseUrl(), Duration.ofSeconds(5));

      split.currentTerms();
      split.result("r1");

      assertThat(provider.seen()).extracting(StubFirmaSegura.Seen::path)
          .containsExactly("/gateway/collector/terms-and-conditions/by-type");
      assertThat(manager.seen()).extracting(StubFirmaSegura.Seen::path)
          .containsExactly("/manager/transactional-signature/result");
    }
  }

  @Test
  void aSlowProviderTimesOutAsUnavailable() {
    provider.result(Result.NOT_PROCESSED).resultDelay(1500);
    FirmaSeguraTransactional impatient = adapterTo(provider.baseUrl(), provider.baseUrl(), Duration.ofMillis(300));

    assertThatThrownBy(() -> impatient.result("r1")).isInstanceOf(ProviderUnavailableException.class);
  }

  @Test
  void aLinkThatIsNotAWebLinkIsNotAccepted() {
    provider.registerAnswers(200, "{\"transactionalSignatureRequestId\":\"r\",\"validationLink\":\"javascript:alert(1)\"}");
    RegistrationRequest request = new RegistrationRequest("lab-1",
        new TransactionalProfile("1712345678", "V4343I4444", "a@b.example", "+593987654321", "Quito", "Some address 123"),
        "terms", Duration.ofMinutes(15));

    assertThatThrownBy(() -> adapter.register(request)).isInstanceOf(ProviderUnavailableException.class);
  }
}
