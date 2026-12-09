package com.jbmllnube.laborders.vault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbmllnube.laborders.web.LabOrdersApplication;
import java.nio.file.Files;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** S4: the pepper is required to start the default profile, and never by the receiver profile. */
class VaultStartupTest {

  @Test
  void aMissingPepperStopsTheStartupWithAClearMessage() {
    assertThatThrownBy(() -> start("--laborders.vault.pepper=")).hasStackTraceContaining("LABORDERS_VAULT_PEPPER")
        .hasStackTraceContaining("openssl rand -base64 32");
  }

  @Test
  void aPepperThatIsNotBase64OrIsShorterThan32BytesStopsTheStartup() {
    String shortPepper = Base64.getEncoder().encodeToString(new byte[31]);
    assertThatThrownBy(() -> start("--laborders.vault.pepper=" + shortPepper))
        .hasStackTraceContaining("at least 32 bytes").satisfies(e -> assertThat(trace(e)).doesNotContain(shortPepper));
    assertThatThrownBy(() -> start("--laborders.vault.pepper=***not base64***"))
        .hasStackTraceContaining("LABORDERS_VAULT_PEPPER").satisfies(e -> assertThat(trace(e)).doesNotContain("***not base64***"));
  }

  @Test
  void theReceiverProfileStartsWithoutAPepperAndWithoutTheVault() throws Exception {
    String dir = Files.createTempDirectory("shl-vault-receiver").toString();
    try (ConfigurableApplicationContext context = new SpringApplicationBuilder(LabOrdersApplication.class)
        .profiles("receiver").web(WebApplicationType.NONE)
        .run("--laborders.vault.pepper=", "--laborders.shl.store-dir=" + dir, "--laborders.receiver.lab-name=Lab",
            "--laborders.receiver.fhir-url=http://unused",
            "--laborders.receiver.owner-id=11111111-1111-4111-8111-111111111111", "--server.port=0")) {
      assertThat(context.getBeanNamesForType(Vault.class)).isEmpty();
    }
  }

  private static String trace(Throwable e) {
    java.io.StringWriter out = new java.io.StringWriter();
    e.printStackTrace(new java.io.PrintWriter(out));
    return out.toString();
  }

  private static void start(String pepperArgument) throws Exception {
    String dir = Files.createTempDirectory("shl-vault-startup").toString();
    new SpringApplicationBuilder(LabOrdersApplication.class).web(WebApplicationType.NONE)
        .run(pepperArgument, "--laborders.shl.store-dir=" + dir, "--server.port=0").close();
  }
}
