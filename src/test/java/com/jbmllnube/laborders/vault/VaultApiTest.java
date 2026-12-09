package com.jbmllnube.laborders.vault;

import static com.jbmllnube.laborders.vault.VaultTestSupport.PASSPHRASE;
import static com.jbmllnube.laborders.vault.VaultTestSupport.getVault;
import static com.jbmllnube.laborders.vault.VaultTestSupport.json;
import static com.jbmllnube.laborders.vault.VaultTestSupport.putCertificate;
import static com.jbmllnube.laborders.vault.VaultTestSupport.putProfile;
import static com.jbmllnube.laborders.vault.VaultTestSupport.signUpAndLogin;
import static com.jbmllnube.laborders.vault.VaultTestSupport.validProfile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.jbmllnube.laborders.vault.VaultTestSupport.SignedIn;
import com.jbmllnube.laborders.web.LabOrdersApplication;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** S4, S6: the doctor's credential vault over HTTP (bearer auth, enrolment, listing, deletion). */
@SpringBootTest(classes = LabOrdersApplication.class)
@AutoConfigureMockMvc
@Import(VaultTestSupport.Clocks.class)
class VaultApiTest {

  private static final String CONTENT_TYPE = "Content-Type";
  private static final String PROBLEM = "application/problem+json";

  @Autowired
  MockMvc mvc;

  @Autowired
  JdbcClient jdbc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    String dir = Files.createTempDirectory("shl-vault").toString();
    registry.add("laborders.shl.store-dir", () -> dir);
  }

  @Test
  void enrollingAnOwnCertificateReturnsItsMetadataAndNoSecret() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    SignerCredential credential = TestCredentials.create("CN=Dra. Vault,O=Synthetic Clinic,C=EC");
    String password = new String(credential.password());

    String body = mvc.perform(putCertificate(doctor, credential.pkcs12(), password, PASSPHRASE))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("OWN_CERTIFICATE"))
        .andExpect(jsonPath("$.metadata.subject").value(org.hamcrest.Matchers.containsString("CN=Dra. Vault")))
        .andExpect(jsonPath("$.metadata.notAfter").exists()).andReturn().getResponse().getContentAsString();

    assertThat(body).doesNotContain(password).doesNotContain(PASSPHRASE)
        .doesNotContain(java.util.Base64.getEncoder().encodeToString(credential.pkcs12()).substring(0, 40));
    // Nothing readable is stored: no p12 bytes and no password in the sealed row.
    byte[] stored = jdbc.sql("SELECT ciphertext FROM vault_secrets WHERE doctor_id = ?").param(doctor.id())
        .query(byte[].class).single();
    assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(password);
    assertThat(stored.length).isGreaterThan(credential.pkcs12().length);
  }

  @Test
  void aBrokenPkcs12OrAWrongPasswordOrBadFieldsAreRejectedWith400() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    SignerCredential credential = TestCredentials.doctor();
    String password = new String(credential.password());

    mvc.perform(putCertificate(doctor, "not a pkcs12".getBytes(StandardCharsets.UTF_8), password, PASSPHRASE))
        .andExpect(status().isBadRequest()).andExpect(header().string(CONTENT_TYPE, PROBLEM))
        .andExpect(jsonPath("$.errors.file").exists());
    mvc.perform(putCertificate(doctor, credential.pkcs12(), "wrong-password", PASSPHRASE))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.file").exists());
    mvc.perform(putCertificate(doctor, credential.pkcs12(), password, "short")).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.passphrase").exists());
    mvc.perform(putCertificate(doctor, credential.pkcs12(), password, "x".repeat(129)))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.passphrase").exists());
    mvc.perform(putCertificate(doctor, new byte[64 * 1024 + 1], password, PASSPHRASE))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.file").exists());
    mvc.perform(putCertificate(doctor, null, null, null)).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.file").exists()).andExpect(jsonPath("$.errors.password").exists())
        .andExpect(jsonPath("$.errors.passphrase").exists());

    mvc.perform(getVault(doctor)).andExpect(jsonPath("$.secrets").isEmpty());
  }

  @Test
  void enrollingAnotherCertificateReplacesTheFirstWithFreshSaltAndNonce() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    SignerCredential credential = TestCredentials.doctor();
    String password = new String(credential.password());
    mvc.perform(putCertificate(doctor, credential.pkcs12(), password, PASSPHRASE)).andExpect(status().isCreated());
    byte[] firstSalt = salt(doctor, "OWN_CERTIFICATE");

    mvc.perform(putCertificate(doctor, credential.pkcs12(), password, PASSPHRASE)).andExpect(status().isOk());

    assertThat(salt(doctor, "OWN_CERTIFICATE")).hasSize(16).isNotEqualTo(firstSalt);
    assertThat(jdbc.sql("SELECT count(*) FROM vault_secrets WHERE doctor_id = ?").param(doctor.id()).query(Long.class)
        .single()).isEqualTo(1);
  }

  @Test
  void enrollingATransactionalProfileReturnsOnlyMaskedMetadata() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);

    String body = mvc.perform(putProfile(doctor, validProfile(PASSPHRASE))).andExpect(status().isCreated())
        .andExpect(jsonPath("$.kind").value("TRANSACTIONAL_PROFILE"))
        .andExpect(jsonPath("$.metadata.identificationNumber").value("*******678"))
        .andReturn().getResponse().getContentAsString();

    assertThat(body).doesNotContain("1712345678").doesNotContain("V4343I4444").doesNotContain("ana@clinic.example")
        .doesNotContain("987654321").doesNotContain("Amazonas").doesNotContain(PASSPHRASE);
    String stored = jdbc.sql("SELECT metadata FROM vault_secrets WHERE doctor_id = ?").param(doctor.id())
        .query(String.class).single();
    assertThat(stored).doesNotContain("1712345678").doesNotContain("V4343I4444").doesNotContain("Amazonas");
    mvc.perform(putProfile(doctor, validProfile(PASSPHRASE))).andExpect(status().isOk());
  }

  @Test
  void aTransactionalProfileWithBadFormatsGetsFieldErrors() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    Map<String, String> bad = validProfile("short");
    bad.put("identificationNumber", "12345");
    bad.put("fingerCode", "abc");
    bad.put("email", "nope");
    bad.put("cellphoneNumber", "0987654321");
    bad.put("city", " ");
    bad.put("address", "too short");

    mvc.perform(putProfile(doctor, bad)).andExpect(status().isBadRequest())
        .andExpect(header().string(CONTENT_TYPE, PROBLEM)).andExpect(jsonPath("$.errors.identificationNumber").exists())
        .andExpect(jsonPath("$.errors.fingerCode").exists()).andExpect(jsonPath("$.errors.email").exists())
        .andExpect(jsonPath("$.errors.cellphoneNumber").exists()).andExpect(jsonPath("$.errors.city").exists())
        .andExpect(jsonPath("$.errors.address").exists()).andExpect(jsonPath("$.errors.passphrase").exists());

    Map<String, String> edges = validProfile(PASSPHRASE);
    edges.put("address", "x".repeat(101));
    mvc.perform(putProfile(doctor, edges)).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.address").exists());
    edges.put("address", "x".repeat(15));
    mvc.perform(putProfile(doctor, edges)).andExpect(status().isCreated());
    edges.put("address", "x".repeat(100));
    mvc.perform(putProfile(doctor, edges)).andExpect(status().isOk());
    mvc.perform(badJsonPut("/api/me/vault/transactional-profile", doctor)).andExpect(status().isBadRequest());
  }

  @Test
  void theVaultListsWhichKindsExistWithTheirMetadataAndTheLockState() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    mvc.perform(getVault(doctor)).andExpect(status().isOk()).andExpect(jsonPath("$.secrets").isEmpty())
        .andExpect(jsonPath("$.locked").value(false)).andExpect(jsonPath("$.lockedUntil").isEmpty());

    SignerCredential credential = TestCredentials.doctor();
    mvc.perform(putCertificate(doctor, credential.pkcs12(), new String(credential.password()), PASSPHRASE))
        .andExpect(status().isCreated());
    mvc.perform(putProfile(doctor, validProfile(PASSPHRASE))).andExpect(status().isCreated());

    String body = mvc.perform(getVault(doctor)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    JsonNode secrets = json(body).get("secrets");
    assertThat(secrets).hasSize(2);
    assertThat(secrets.findValuesAsText("kind")).containsExactlyInAnyOrder("OWN_CERTIFICATE", "TRANSACTIONAL_PROFILE");
    assertThat(body).doesNotContain("1712345678").doesNotContain(PASSPHRASE);
  }

  @Test
  void deletingAKindRemovesItAndTheSecondDeleteIs404() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    mvc.perform(putProfile(doctor, validProfile(PASSPHRASE))).andExpect(status().isCreated());

    mvc.perform(delete("/api/me/vault/transactional-profile").header("Authorization", doctor.bearer()))
        .andExpect(status().isNoContent());

    mvc.perform(getVault(doctor)).andExpect(jsonPath("$.secrets").isEmpty());
    mvc.perform(delete("/api/me/vault/transactional-profile").header("Authorization", doctor.bearer()))
        .andExpect(status().isNotFound()).andExpect(header().string(CONTENT_TYPE, PROBLEM));
    mvc.perform(delete("/api/me/vault/unknown-kind").header("Authorization", doctor.bearer()))
        .andExpect(status().isNotFound());
  }

  @Test
  void aDoctorCannotSeeOrDeleteAnotherDoctorsVaultAndAnonymousCallsAreRefused() throws Exception {
    SignedIn owner = signUpAndLogin(mvc);
    SignedIn other = signUpAndLogin(mvc);
    mvc.perform(putProfile(owner, validProfile(PASSPHRASE))).andExpect(status().isCreated());

    mvc.perform(getVault(other)).andExpect(jsonPath("$.secrets").isEmpty());
    mvc.perform(delete("/api/me/vault/transactional-profile").header("Authorization", other.bearer()))
        .andExpect(status().isNotFound());
    mvc.perform(getVault(owner)).andExpect(jsonPath("$.secrets.length()").value(1));

    mvc.perform(get("/api/me/vault")).andExpect(status().isUnauthorized()).andExpect(header().exists("WWW-Authenticate"));
    mvc.perform(delete("/api/me/vault/transactional-profile")).andExpect(status().isUnauthorized());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/me/vault/transactional-profile").contentType("application/json").content("{}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .multipart(org.springframework.http.HttpMethod.PUT, "/api/me/vault/own-certificate"))
        .andExpect(status().isUnauthorized());
  }

  private byte[] salt(SignedIn doctor, String kind) {
    return jdbc.sql("SELECT salt FROM vault_secrets WHERE doctor_id = ? AND kind = ?").params(doctor.id(), kind)
        .query(byte[].class).single();
  }

  private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder badJsonPut(String url,
      SignedIn doctor) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
        .contentType("application/json").content("{not json").header("Authorization", doctor.bearer());
  }
}
