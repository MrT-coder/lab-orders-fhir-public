package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** S4, S7: the receiver profile never wires the transactional route, even if its settings are present. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("receiver")
@TestPropertySource(properties = {"laborders.receiver.lab-name=Lab", "laborders.receiver.fhir-url=http://unused",
    "laborders.receiver.owner-id=11111111-1111-4111-8111-111111111111",
    "laborders.firmasegura.transactional.base-url=http://127.0.0.1:9",
    "laborders.firmasegura.transactional.token=receiver-must-ignore-this"})
class ReceiverWithTransactionalSettingsTest {

  @Autowired
  ApplicationContext context;

  @Autowired
  MockMvc mvc;

  @Test
  void theReceiverHasNoTransactionalProviderAndNoSigningApi() throws Exception {
    assertThat(context.getBeanNamesForType(TransactionalSignatureProvider.class)).isEmpty();
    mvc.perform(get("/api/signing-methods")).andExpect(status().isNotFound());
    mvc.perform(get("/receiver")).andExpect(status().isOk());
  }
}
