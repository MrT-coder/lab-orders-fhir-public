package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** S5: what the OpenMRS link logs at startup never holds credentials, and plain HTTP to a remote host is flagged. */
@ExtendWith(OutputCaptureExtension.class)
class OpenMrsConfigurationTest {

  private static void configure(String baseUrl) {
    new OpenMrsConfiguration().openMrsOrders(baseUrl, "service-account", "s3cret", "Lab orders doctor id");
  }

  @Test
  void logsOnlySchemeHostAndPortNeverTheUserinfoOfTheBaseUrl(CapturedOutput output) {
    configure("https://emr-user:emr-secret@emr.example.org:8443/openmrs");

    assertThat(output.getAll()).contains("https://emr.example.org:8443").doesNotContain("emr-user")
        .doesNotContain("emr-secret").doesNotContain("/openmrs");
  }

  @Test
  void warnsWhenTheCredentialsWouldTravelInClearToARemoteHost(CapturedOutput output) {
    configure("http://emr.example.org/openmrs");

    assertThat(output.getAll()).contains("WARN").contains("emr.example.org").contains("cleartext");
  }

  @Test
  void doesNotWarnForHttpsOrForLocalhost(CapturedOutput output) {
    configure("https://emr.example.org/openmrs");
    configure("http://localhost:8080/openmrs");
    configure("http://127.0.0.1:8080/openmrs");

    assertThat(output.getAll()).doesNotContain("cleartext");
  }
}
