package com.jbmllnube.laborders.issuing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S4: the transactional route needs a base URL and a token. With only the base URL set it is off: the service starts
 * and every transactional endpoint says 501, while the rest of the signing API still works.
 */
class TransactionalOffApiTest extends IssuingApiTestBase {

  @DynamicPropertySource
  static void onlyTheUrl(DynamicPropertyRegistry registry) {
    registry.add("laborders.firmasegura.transactional.base-url", () -> "http://127.0.0.1:9");
  }

  @Test
  void withoutATokenEveryTransactionalEndpointAnswers501() throws Exception {
    SignedIn doctor = signUpAndLogin();
    String id = createPendingOrder(doctor, "GLU");

    mvc.perform(get("/api/orders/" + id + "/signature/transactional/terms").header("Authorization", doctor.bearer()))
        .andExpect(status().isNotImplemented()).andExpect(header().string("Content-Type", "application/problem+json"));
    mvc.perform(post("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(
            Map.of("method", "transactional", "passphrase", PASSPHRASE, "termsAndConditionsId", "t"))))
        .andExpect(status().isNotImplemented());
    mvc.perform(get("/api/signing-methods").header("Authorization", doctor.bearer())).andExpect(status().isOk())
        .andExpect(jsonPath("$.transactional").value(false)).andExpect(jsonPath("$.ownCertificate").value(true));
    // The status of an order that never started a request still answers.
    mvc.perform(get("/api/orders/" + id + "/signature").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
  }
}
