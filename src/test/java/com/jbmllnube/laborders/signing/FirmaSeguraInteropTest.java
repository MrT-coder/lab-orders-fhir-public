package com.jbmllnube.laborders.signing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Interop with a real FirmaSegura signer: our verifier must accept what the API signs. Opt-in:
 * runs only when FIRMASEGURA_URL, FIRMASEGURA_P12 (path) and FIRMASEGURA_P12_PASSWORD are set, for
 * example against the integration environment with a test certificate. Never runs in CI.
 */
@EnabledIfEnvironmentVariable(named = "FIRMASEGURA_URL", matches = ".+")
class FirmaSeguraInteropTest {

  private final FirmaSeguraSigner signer = new FirmaSeguraSigner(URI.create(System.getenv("FIRMASEGURA_URL")),
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());

  @Test
  void orderSignedByTheApiPassesOurVerifier() throws Exception {
    SignedOrder order = new SignedOrderIssuer(signer).sign(SampleOrder.xml(), credential());

    OrderVerification result = new OrderVerifier().verify(order.xml(), order.pdf());

    assertThat(result.problems()).isEmpty();
    assertThat(result.valid()).isTrue();
    // A signer that still uses SHA-1 is accepted, with a warning.
    assertThat(result.warnings()).allMatch(w -> w.endsWith("weak algorithm: SHA-1"));
    assertThat(SignedOrderXml.read(order.xml()).getEntry()).hasSize(5);
  }

  @Test
  void tamperedApiSignatureIsRejected() throws Exception {
    String signed = new String(signer.signXml(SampleOrder.xml(), credential()), StandardCharsets.UTF_8);
    String tampered = signed.replace("<code value=\"2345-7\"/>", "<code value=\"2345-8\"/>");
    assertThat(tampered).isNotEqualTo(signed);

    assertThat(new XadesVerifier().verify(tampered.getBytes(StandardCharsets.UTF_8)).valid()).isFalse();
  }

  private static SignerCredential credential() throws Exception {
    return new SignerCredential(Files.readAllBytes(Path.of(System.getenv("FIRMASEGURA_P12"))),
        System.getenv("FIRMASEGURA_P12_PASSWORD").toCharArray());
  }
}
