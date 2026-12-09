package com.jbmllnube.laborders.vault;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Shared helpers of the vault tests: a movable clock, a signed-in doctor and the request builders. */
final class VaultTestSupport {

  static final ObjectMapper JSON = new ObjectMapper();
  static final String ACCOUNT_PASSWORD = "correct horse battery";
  static final String PASSPHRASE = "my own vault passphrase";

  private VaultTestSupport() {}

  /** One movable clock for every vault test, so they share a single Spring context. */
  @TestConfiguration
  static class Clocks {
    @Bean
    @Primary
    MutableClock vaultTestClock() {
      return new MutableClock(Instant.now());
    }
  }

  static final class MutableClock extends Clock {
    private volatile Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration by) {
      now = now.plus(by);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  record SignedIn(UUID id, String token) {
    String bearer() {
      return "Bearer " + token;
    }
  }

  static SignedIn signUpAndLogin(MockMvc mvc) throws Exception {
    String email = "doctor-" + UUID.randomUUID() + "@clinic.example";
    String created = mvc.perform(post("/api/doctors").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("fullName", "Dra. Vault", "email", email, "password", ACCOUNT_PASSWORD))))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    String session = mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(Map.of("email", email, "password", ACCOUNT_PASSWORD))))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return new SignedIn(UUID.fromString(JSON.readTree(created).get("id").asText()),
        JSON.readTree(session).get("token").asText());
  }

  static org.springframework.test.web.servlet.RequestBuilder putCertificate(SignedIn doctor, byte[] file, String password, String passphrase) {
    var request = multipart(HttpMethod.PUT, "/api/me/vault/own-certificate");
    if (file != null) {
      request.file(new MockMultipartFile("file", "doctor.p12", "application/x-pkcs12", file));
    }
    if (password != null) {
      request.param("password", password);
    }
    if (passphrase != null) {
      request.param("passphrase", passphrase);
    }
    return request.header("Authorization", doctor.bearer());
  }

  static Map<String, String> validProfile(String passphrase) {
    return new java.util.LinkedHashMap<>(Map.of("identificationNumber", "1712345678", "fingerCode", "V4343I4444",
        "email", "ana@clinic.example", "cellphoneNumber", "+593987654321", "city", "Quito",
        "address", "Av. Amazonas N24-03 y Colon", "passphrase", passphrase));
  }

  static MockHttpServletRequestBuilder putProfile(SignedIn doctor, Map<String, String> body) throws Exception {
    return put("/api/me/vault/transactional-profile").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(body)).header("Authorization", doctor.bearer());
  }

  static JsonNode json(String body) throws Exception {
    return JSON.readTree(body);
  }

  static MockHttpServletRequestBuilder getVault(SignedIn doctor) {
    return get("/api/me/vault").header("Authorization", doctor.bearer());
  }
}
