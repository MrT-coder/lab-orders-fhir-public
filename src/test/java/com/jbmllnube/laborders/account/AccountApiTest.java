package com.jbmllnube.laborders.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.web.LabOrdersApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** S2, S6: doctor sign-up, login with a bearer token, "who am I", logout and CORS for the SPA. */
@SpringBootTest(classes = LabOrdersApplication.class)
@AutoConfigureMockMvc
@Import(AccountApiTest.Clocks.class)
@ExtendWith(OutputCaptureExtension.class)
class AccountApiTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String PASSWORD = "correct horse battery";
  private static final String ORIGIN = "http://localhost:3000";

  @Autowired
  MockMvc mvc;

  @Autowired
  MutableClock clock;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    String dir = Files.createTempDirectory("shl-account").toString();
    registry.add("laborders.shl.store-dir", () -> dir);
    registry.add("laborders.api.session-ttl", () -> "12h");
  }

  @TestConfiguration
  static class Clocks {
    @Bean
    @Primary
    MutableClock testClock() {
      return new MutableClock(Instant.now());
    }
  }

  @Test
  void signUpCreatesTheDoctorWithoutExposingThePassword() throws Exception {
    String email = email();

    MvcResult result = mvc.perform(signUp("Dra. Ana Pérez", email, PASSWORD)).andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").exists()).andExpect(jsonPath("$.fullName").value("Dra. Ana Pérez"))
        .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.password").doesNotExist())
        .andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn();

    assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD).doesNotContain("argon2");
  }

  @Test
  void duplicateEmailIgnoringCaseIsRejectedWith409() throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());

    mvc.perform(signUp("Otra Persona", email.toUpperCase(), PASSWORD)).andExpect(status().isConflict())
        .andExpect(header().string("Content-Type", "application/problem+json"));
  }

  @Test
  void shortPasswordAndBadFieldsAreRejectedWithFieldErrors() throws Exception {
    mvc.perform(signUp("", "not-an-email", "short")).andExpect(status().isBadRequest())
        .andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.errors.fullName").exists()).andExpect(jsonPath("$.errors.email").exists())
        .andExpect(jsonPath("$.errors.password").exists());
    mvc.perform(post("/api/doctors").contentType(MediaType.APPLICATION_JSON).content("{not json"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void oversizedEmailAndNameAreRejectedWithFieldErrors() throws Exception {
    String longEmail = "a".repeat(255) + "@example.org";
    mvc.perform(signUp("x".repeat(201), longEmail, PASSWORD)).andExpect(status().isBadRequest())
        .andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.errors.fullName").exists()).andExpect(jsonPath("$.errors.email").exists());
    // The limits themselves are accepted.
    mvc.perform(signUp("x".repeat(200), "a".repeat(242) + "@example.org", PASSWORD)).andExpect(status().isCreated());
  }

  @Test
  void loginReturnsABearerTokenThatIdentifiesTheDoctor() throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());

    JsonNode session = login(email, PASSWORD);

    assertThat(session.get("tokenType").asText()).isEqualTo("Bearer");
    assertThat(session.get("token").asText()).matches("[A-Za-z0-9_-]{43}");
    assertThat(Instant.parse(session.get("expiresAt").asText())).isAfter(clock.instant().plus(Duration.ofHours(11)))
        .isBefore(clock.instant().plus(Duration.ofHours(13)));
    mvc.perform(get("/api/me").header("Authorization", "Bearer " + session.get("token").asText()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email))
        .andExpect(jsonPath("$.passwordHash").doesNotExist());
  }

  @Test
  void wrongPasswordAndUnknownEmailGetTheSameGenericAnswer() throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());

    String wrongPassword = mvc.perform(loginRequest(email, "wrong password!!")).andExpect(status().isUnauthorized())
        .andReturn().getResponse().getContentAsString();
    String unknownEmail = mvc.perform(loginRequest(email(), PASSWORD)).andExpect(status().isUnauthorized())
        .andReturn().getResponse().getContentAsString();

    assertThat(JSON.readTree(wrongPassword)).isEqualTo(JSON.readTree(unknownEmail));
    assertThat(wrongPassword).doesNotContain(email);
  }

  @Test
  void meRejectsMissingUnknownAndExpiredTokens() throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());
    String token = login(email, PASSWORD).get("token").asText();

    mvc.perform(get("/api/me")).andExpect(status().isUnauthorized()).andExpect(header().exists("WWW-Authenticate"));
    mvc.perform(get("/api/me").header("Authorization", "Bearer " + "A".repeat(43))).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/me").header("Authorization", "Basic abc")).andExpect(status().isUnauthorized());

    clock.advance(Duration.ofHours(13));
    mvc.perform(get("/api/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    clock.advance(Duration.ofHours(-13));
  }

  @Test
  void logoutRevokesTheToken() throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());
    String token = login(email, PASSWORD).get("token").asText();
    String other = login(email, PASSWORD).get("token").asText();

    mvc.perform(delete("/api/sessions/current").header("Authorization", "Bearer " + token))
        .andExpect(status().isNoContent());

    mvc.perform(get("/api/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/me").header("Authorization", "Bearer " + other)).andExpect(status().isOk());
    mvc.perform(delete("/api/sessions/current")).andExpect(status().isUnauthorized());
  }

  @Test
  void preflightFromTheAllowedOriginPassesAndFromAnotherOriginIsRefused() throws Exception {
    mvc.perform(options("/api/me").header("Origin", ORIGIN).header("Access-Control-Request-Method", "GET")
        .header("Access-Control-Request-Headers", "authorization")).andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
        .andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.containsStringIgnoringCase("authorization")))
        .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));

    mvc.perform(options("/api/me").header("Origin", "https://evil.example").header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/me").header("Origin", "https://evil.example")).andExpect(status().isForbidden());
  }

  @Test
  void corsDoesNotApplyOutsideTheApi() throws Exception {
    mvc.perform(get("/shl/" + "A".repeat(43)).header("Origin", ORIGIN)).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @Test
  void passwordsAndTokensNeverReachTheLogs(CapturedOutput output) throws Exception {
    String email = email();
    mvc.perform(signUp("Dra. Ana", email, PASSWORD)).andExpect(status().isCreated());

    mvc.perform(loginRequest(email, "wrong password!!")).andExpect(status().isUnauthorized());
    String token = login(email, PASSWORD).get("token").asText();
    mvc.perform(get("/api/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    mvc.perform(delete("/api/sessions/current").header("Authorization", "Bearer " + token));

    assertThat(output.getAll()).contains("login failed").contains("login ok").doesNotContain(PASSWORD)
        .doesNotContain("wrong password!!").doesNotContain(token).doesNotContain(sha256(token))
        .doesNotContain("argon2");
  }

  private JsonNode login(String email, String password) throws Exception {
    String body = mvc.perform(loginRequest(email, password)).andExpect(status().isCreated()).andReturn().getResponse()
        .getContentAsString();
    return JSON.readTree(body);
  }

  private static MockHttpServletRequestBuilder signUp(String fullName, String email, String password) throws Exception {
    return post("/api/doctors").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(java.util.Map.of("fullName", fullName, "email", email, "password", password)));
  }

  private static MockHttpServletRequestBuilder loginRequest(String email, String password) throws Exception {
    return post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
        .content(JSON.writeValueAsString(java.util.Map.of("email", email, "password", password)));
  }

  private static String email() {
    return "doctor-" + UUID.randomUUID() + "@clinic.example";
  }

  private static String sha256(String text) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
  }

  /** A clock the test can move, to check expiry without sleeping. */
  static final class MutableClock extends Clock {
    private volatile Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration by) {
      now = now.plus(by);
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
