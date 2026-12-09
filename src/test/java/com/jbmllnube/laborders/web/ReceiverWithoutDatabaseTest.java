package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** S7: labs run the receiver standalone, so that profile starts with no database and no account API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("receiver")
@TestPropertySource(properties = {"laborders.receiver.lab-name=Lab", "laborders.receiver.fhir-url=http://unused",
    "laborders.receiver.owner-id=11111111-1111-4111-8111-111111111111"})
class ReceiverWithoutDatabaseTest {

  @Autowired
  ApplicationContext context;

  @Autowired
  MockMvc mvc;

  @Test
  void receiverProfileHasNoDataSourceAndNoAccountApi() throws Exception {
    assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
    mvc.perform(get("/receiver")).andExpect(status().isOk());
    mvc.perform(get("/api/me")).andExpect(status().isNotFound());
  }
}
