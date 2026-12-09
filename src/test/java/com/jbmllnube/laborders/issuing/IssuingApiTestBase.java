package com.jbmllnube.laborders.issuing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbmllnube.laborders.evaluation.ClinicCatalog;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.jbmllnube.laborders.web.LabOrdersApplication;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** One Spring context shared by the issuing API tests, plus the small helpers they all use. */
@SpringBootTest(classes = LabOrdersApplication.class)
@AutoConfigureMockMvc
abstract class IssuingApiTestBase {

  static final ObjectMapper JSON = new ObjectMapper();
  static final String ACCOUNT_PASSWORD = "correct horse battery";
  static final String PASSPHRASE = "my own vault passphrase";
  static final String FHIR_JSON = "application/fhir+json";
  static final String SIGNING_URL_TEMPLATE = "http://spa.example.test/orders/{id}/sign";

  @Autowired
  MockMvc mvc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    String dir = Files.createTempDirectory("shl-issuing").toString();
    registry.add("laborders.shl.store-dir", () -> dir);
    registry.add("laborders.api.signing-url-template", () -> SIGNING_URL_TEMPLATE);
  }

  record SignedIn(UUID id, String token) {
    String bearer() {
      return "Bearer " + token;
    }
  }

  SignedIn signUpAndLogin() throws Exception {
    String email = "doctor-" + UUID.randomUUID() + "@clinic.example";
    String created = mvc.perform(post("/api/doctors").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("fullName", "Dra. Issuing", "email", email, "password", ACCOUNT_PASSWORD))))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    String session = mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("email", email, "password", ACCOUNT_PASSWORD))))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return new SignedIn(UUID.fromString(JSON.readTree(created).get("id").asText()),
        JSON.readTree(session).get("token").asText());
  }

  /** Enrols a throwaway certificate with the given subject; returns the credential used. */
  SignerCredential enrollCertificate(SignedIn doctor, String subject) throws Exception {
    SignerCredential credential = TestCredentials.create(subject);
    mvc.perform(multipart(HttpMethod.PUT, "/api/me/vault/own-certificate")
        .file(new MockMultipartFile("file", "doctor.p12", "application/x-pkcs12", credential.pkcs12()))
        .param("password", new String(credential.password())).param("passphrase", PASSPHRASE)
        .header("Authorization", doctor.bearer())).andExpect(status().isCreated());
    return credential;
  }

  JsonNode createPatient(SignedIn doctor, String given, String family, String identifier) throws Exception {
    String body = mvc.perform(post("/api/patients").header("Authorization", doctor.bearer())
        .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(patientBody(given, family, identifier))))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return JSON.readTree(body);
  }

  static Map<String, Object> patientBody(String given, String family, String identifier) {
    return Map.of("givenName", given, "familyName", family, "identifierSystem", "urn:example:national-id",
        "identifierValue", identifier, "gender", "female", "birthDate", "1990-05-17");
  }

  /** The SPA's simple order body. */
  MockHttpServletRequestBuilder simpleOrder(SignedIn doctor, Object patientId, List<String> tests) throws Exception {
    Map<String, Object> body = new java.util.LinkedHashMap<>();
    body.put("patientId", patientId);
    body.put("tests", tests);
    return post("/api/orders").header("Authorization", doctor.bearer()).contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(body));
  }

  /** A FHIR R4 source Bundle as an EMR sends it, for the clinic tests with the given local codes. */
  MockHttpServletRequestBuilder fhirOrder(SignedIn doctor, String... codes) {
    List<ClinicCatalog.Entry> entries = java.util.Arrays.stream(codes)
        .map(code -> ClinicCatalog.ENTRIES.stream().filter(e -> e.code().equals(code)).findFirst().orElseThrow()).toList();
    return fhirOrderJson(doctor, FhirContext.forR4().newJsonParser().encodeResourceToString(ClinicCatalog.sourceOrder(entries)));
  }

  MockHttpServletRequestBuilder fhirOrderJson(SignedIn doctor, String json) {
    return post("/api/orders").header("Authorization", doctor.bearer()).contentType(FHIR_JSON).content(json);
  }

  /** Creates a pending order through the FHIR path and returns its id. */
  String createPendingOrder(SignedIn doctor, String... codes) throws Exception {
    String body = mvc.perform(fhirOrder(doctor, codes)).andExpect(status().isCreated()).andReturn().getResponse()
        .getContentAsString();
    return JSON.readTree(body).get("id").asText();
  }
}
