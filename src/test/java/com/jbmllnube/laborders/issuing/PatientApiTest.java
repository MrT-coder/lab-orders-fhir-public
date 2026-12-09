package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** S6: each doctor keeps their own patients, created and searched through the API. */
class PatientApiTest extends IssuingApiTestBase {

  @Test
  void aDoctorCreatesAPatientAndGetsItBack() throws Exception {
    SignedIn doctor = signUpAndLogin();

    JsonNode patient = createPatient(doctor, "Ana", "Synthetic", "1712345678");

    assertThat(patient.get("id").asText()).isNotBlank();
    assertThat(patient.get("givenName").asText()).isEqualTo("Ana");
    assertThat(patient.get("familyName").asText()).isEqualTo("Synthetic");
    assertThat(patient.get("identifierSystem").asText()).isEqualTo("urn:example:national-id");
    assertThat(patient.get("identifierValue").asText()).isEqualTo("1712345678");
    assertThat(patient.get("gender").asText()).isEqualTo("female");
    assertThat(patient.get("birthDate").asText()).isEqualTo("1990-05-17");
    assertThat(patient.has("doctorId")).isFalse();
  }

  @Test
  void badFieldsGetFieldErrorsAsProblemJson() throws Exception {
    SignedIn doctor = signUpAndLogin();

    mvc.perform(post("/api/patients").header("Authorization", doctor.bearer()).contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("givenName", " ", "gender", "robot", "birthDate", "2999-01-01"))))
        .andExpect(status().isBadRequest()).andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.errors.givenName").exists()).andExpect(jsonPath("$.errors.familyName").exists())
        .andExpect(jsonPath("$.errors.identifierSystem").exists()).andExpect(jsonPath("$.errors.identifierValue").exists())
        .andExpect(jsonPath("$.errors.gender").exists()).andExpect(jsonPath("$.errors.birthDate").exists());
    mvc.perform(post("/api/patients").header("Authorization", doctor.bearer()).contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("givenName", "Ana", "familyName", "X", "identifierSystem", "urn:a",
            "identifierValue", "1", "gender", "female", "birthDate", "not-a-date"))))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.birthDate").exists());
  }

  @Test
  void searchFindsByNameOrIdentifierAndWithoutQueryListsAll() throws Exception {
    SignedIn doctor = signUpAndLogin();
    createPatient(doctor, "Ana", "Paredes", "0911111111");
    createPatient(doctor, "Luis", "Mora", "0922222222");

    assertThat(search(doctor, "par")).containsExactly("Ana Paredes");
    assertThat(search(doctor, "luis mora")).containsExactly("Luis Mora");
    assertThat(search(doctor, "0922")).containsExactly("Luis Mora");
    assertThat(search(doctor, "zzz")).isEmpty();
    assertThat(search(doctor, "%")).isEmpty();
    assertThat(search(doctor, null)).containsExactlyInAnyOrder("Ana Paredes", "Luis Mora");
  }

  @Test
  void aDoctorNeverSeesAnotherDoctorsPatients() throws Exception {
    SignedIn first = signUpAndLogin();
    SignedIn second = signUpAndLogin();
    createPatient(first, "Private", "Patient", "0933333333");

    assertThat(search(second, "Private")).isEmpty();
    assertThat(search(second, "0933")).isEmpty();
    assertThat(search(second, null)).isEmpty();
    // The same identifier is fine for another doctor; for the same doctor it is a conflict.
    createPatient(second, "Private", "Patient", "0933333333");
    mvc.perform(post("/api/patients").header("Authorization", first.bearer()).contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(patientBody("Again", "Patient", "0933333333"))))
        .andExpect(status().isConflict());
  }

  @Test
  void patientEndpointsNeedAToken() throws Exception {
    mvc.perform(get("/api/patients")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/patients").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(patientBody("A", "B", "1")))).andExpect(status().isUnauthorized());
  }

  private java.util.List<String> search(SignedIn doctor, String q) throws Exception {
    var request = get("/api/patients").header("Authorization", doctor.bearer());
    if (q != null) {
      request.param("q", q);
    }
    JsonNode found = JSON.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    java.util.List<String> names = new java.util.ArrayList<>();
    found.forEach(p -> names.add(p.get("givenName").asText() + " " + p.get("familyName").asText()));
    return names;
  }
}
