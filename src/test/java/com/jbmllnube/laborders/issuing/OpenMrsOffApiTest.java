package com.jbmllnube.laborders.issuing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

/** S5: without {@code laborders.openmrs.base-url} the service starts and the import endpoints answer a clear 404. */
class OpenMrsOffApiTest extends IssuingApiTestBase {

  @Test
  void theEndpointsAnswer404WithAMachineReadableCodeWhenTheLinkIsNotConfigured() throws Exception {
    SignedIn doctor = signUpAndLogin();

    mvc.perform(get("/api/openmrs/orders").header("Authorization", doctor.bearer())).andExpect(status().isNotFound())
        .andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.code").value("openmrs-not-configured"));
    mvc.perform(post("/api/openmrs/orders/abc/import").header("Authorization", doctor.bearer()))
        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("openmrs-not-configured"));
  }

  @Test
  void aMissingTokenIsStillA401() throws Exception {
    mvc.perform(get("/api/openmrs/orders")).andExpect(status().isUnauthorized());
  }
}
