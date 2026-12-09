package com.jbmllnube.laborders.vault;

import static com.jbmllnube.laborders.vault.VaultTestSupport.PASSPHRASE;
import static com.jbmllnube.laborders.vault.VaultTestSupport.getVault;
import static com.jbmllnube.laborders.vault.VaultTestSupport.putCertificate;
import static com.jbmllnube.laborders.vault.VaultTestSupport.putProfile;
import static com.jbmllnube.laborders.vault.VaultTestSupport.signUpAndLogin;
import static com.jbmllnube.laborders.vault.VaultTestSupport.validProfile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.jbmllnube.laborders.vault.VaultTestSupport.MutableClock;
import com.jbmllnube.laborders.vault.VaultTestSupport.SignedIn;
import com.jbmllnube.laborders.web.LabOrdersApplication;
import java.nio.file.Files;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** S4, S6: unsealing through the domain service (the way signing will use it): keys, AAD, tampering, attempt limit. */
@SpringBootTest(classes = LabOrdersApplication.class)
@AutoConfigureMockMvc
@Import(VaultTestSupport.Clocks.class)
@ExtendWith(OutputCaptureExtension.class)
class VaultUnsealTest {

  private static final String WRONG = "not the passphrase!";

  @Autowired
  MockMvc mvc;

  @Autowired
  Vault vault;

  @Autowired
  MutableClock clock;

  @Autowired
  JdbcClient jdbc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    String dir = Files.createTempDirectory("shl-vault-unseal").toString();
    registry.add("laborders.shl.store-dir", () -> dir);
  }

  @Test
  void concurrentWrongPassphrasesCannotGetPastTheAttemptLimit() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.create("CN=Concurrent,C=EC"));
    int threads = 40;
    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.atomic.AtomicInteger wrong = new java.util.concurrent.atomic.AtomicInteger();
    java.util.concurrent.atomic.AtomicInteger locked = new java.util.concurrent.atomic.AtomicInteger();
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
    try {
      java.util.List<java.util.concurrent.Future<?>> done = new java.util.ArrayList<>();
      for (int i = 0; i < threads; i++) {
        done.add(pool.submit(() -> {
          start.await();
          try {
            vault.openOwnCertificate(doctor.id(), WRONG);
          } catch (WrongPassphraseException e) {
            wrong.incrementAndGet();
          } catch (VaultLockedException e) {
            locked.incrementAndGet();
          }
          return null;
        }));
      }
      start.countDown();
      for (java.util.concurrent.Future<?> f : done) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }

    // Only the attempt limit (5) may reach the key derivation; every other attempt is refused as locked.
    assertThat(wrong.get()).isLessThanOrEqualTo(5);
    assertThat(wrong.get() + locked.get()).isEqualTo(threads);
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isInstanceOf(VaultLockedException.class);
  }

  @Test
  void aStoredKdfCostAboveTheBoundIsRefusedWithoutDerivingAKey() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.create("CN=Kdf Bound,C=EC"));
    jdbc.sql("UPDATE vault_secrets SET kdf_memory_kib = 1048576 WHERE doctor_id = ?").param(doctor.id()).update();

    long t0 = System.nanoTime();
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isInstanceOf(WrongPassphraseException.class);
    assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(500);
  }

  @Test
  void theRightPassphraseReturnsTheSamePkcs12AndPassword() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    SignerCredential credential = TestCredentials.create("CN=Round Trip,C=EC");
    enrollCertificate(doctor, credential);

    SignerCredential opened = vault.openOwnCertificate(doctor.id(), PASSPHRASE);

    assertThat(opened.pkcs12()).isEqualTo(credential.pkcs12());
    assertThat(opened.password()).isEqualTo(credential.password());
  }

  @Test
  void theRightPassphraseReturnsTheSameTransactionalProfile() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    mvc.perform(putProfile(doctor, validProfile(PASSPHRASE))).andExpect(status().isCreated());

    TransactionalProfile profile = vault.openTransactionalProfile(doctor.id(), PASSPHRASE);

    assertThat(profile).isEqualTo(new TransactionalProfile("1712345678", "V4343I4444", "ana@clinic.example",
        "+593987654321", "Quito", "Av. Amazonas N24-03 y Colon"));
  }

  @Test
  void aWrongPassphraseFailsAndAMissingSecretIsReportedApart() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE))
        .isInstanceOf(SecretNotFoundException.class);
    enrollCertificate(doctor, TestCredentials.doctor());

    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), null)).isInstanceOf(WrongPassphraseException.class);
  }

  @Test
  void fiveFailuresLockTheVaultEvenForTheRightPassphraseUntilFifteenMinutesPass() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.doctor());

    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);
    }
    mvc.perform(getVault(doctor)).andExpect(jsonPath("$.locked").value(false));
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);

    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isInstanceOf(VaultLockedException.class)
        .satisfies(e -> assertThat(((VaultLockedException) e).lockedUntil())
            .isCloseTo(clock.instant().plus(Duration.ofMinutes(15)), org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS)));
    mvc.perform(getVault(doctor)).andExpect(jsonPath("$.locked").value(true)).andExpect(jsonPath("$.lockedUntil").exists());
    // Kinds share the doctor's lock.
    assertThatThrownBy(() -> vault.openTransactionalProfile(doctor.id(), PASSPHRASE)).isInstanceOf(VaultLockedException.class);

    clock.advance(Duration.ofMinutes(14));
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isInstanceOf(VaultLockedException.class);

    clock.advance(Duration.ofMinutes(1).plusSeconds(1));
    assertThat(vault.openOwnCertificate(doctor.id(), PASSPHRASE).pkcs12()).isEqualTo(TestCredentials.doctor().pkcs12());
    mvc.perform(getVault(doctor)).andExpect(jsonPath("$.locked").value(false));
  }

  @Test
  void aSuccessResetsTheFailureCounter() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.doctor());

    for (int round = 0; round < 3; round++) {
      for (int i = 0; i < 4; i++) {
        assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);
      }
      assertThat(vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isNotNull();
    }
  }

  @Test
  void afterTheLockExpiresTheDoctorGetsAFreshSetOfFiveAttempts() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.doctor());
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);
    }
    clock.advance(Duration.ofMinutes(16));

    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), WRONG)).isInstanceOf(WrongPassphraseException.class);
    }
    assertThat(vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isNotNull();
  }

  @Test
  void aCiphertextCopiedToAnotherDoctorOrKindCannotBeOpenedEvenWithTheRightPassphrase() throws Exception {
    SignedIn alice = signUpAndLogin(mvc);
    SignedIn bob = signUpAndLogin(mvc);
    enrollCertificate(alice, TestCredentials.doctor());
    // Bob's own vault is sealed with the same passphrase, so only the AAD tells the rows apart.
    mvc.perform(putProfile(bob, validProfile(PASSPHRASE))).andExpect(status().isCreated());

    copyRow(alice.id(), "OWN_CERTIFICATE", bob.id(), "OWN_CERTIFICATE");
    copyRow(alice.id(), "OWN_CERTIFICATE", alice.id(), "TRANSACTIONAL_PROFILE");

    assertThatThrownBy(() -> vault.openOwnCertificate(bob.id(), PASSPHRASE)).isInstanceOf(WrongPassphraseException.class);
    assertThatThrownBy(() -> vault.openTransactionalProfile(alice.id(), PASSPHRASE))
        .isInstanceOf(WrongPassphraseException.class);
    assertThat(vault.openOwnCertificate(alice.id(), PASSPHRASE)).isNotNull();
  }

  @Test
  void aCiphertextTamperedInTheDatabaseFailsToOpen() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.doctor());
    jdbc.sql("UPDATE vault_secrets SET ciphertext = set_byte(ciphertext, 10, get_byte(ciphertext, 10) # 1) "
        + "WHERE doctor_id = ?").param(doctor.id()).update();

    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), PASSPHRASE)).isInstanceOf(WrongPassphraseException.class);
  }

  @Test
  void theKdfParametersAreStoredWithEachSealedRow() throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    enrollCertificate(doctor, TestCredentials.doctor());

    var row = jdbc.sql("SELECT kdf_memory_kib, kdf_iterations, kdf_parallelism, length(salt) AS salt, length(nonce) AS nonce "
        + "FROM vault_secrets WHERE doctor_id = ?").param(doctor.id()).query().singleRow();

    assertThat(row).containsEntry("kdf_memory_kib", 65_536).containsEntry("kdf_iterations", 3)
        .containsEntry("kdf_parallelism", 1).containsEntry("salt", 16).containsEntry("nonce", 12);
  }

  @Test
  void secretsNeverReachTheLogs(CapturedOutput output) throws Exception {
    SignedIn doctor = signUpAndLogin(mvc);
    SignerCredential credential = TestCredentials.create("CN=Log Check,C=EC");
    String password = new String(credential.password());
    String p12Base64 = java.util.Base64.getEncoder().encodeToString(credential.pkcs12());
    String uniquePassphrase = "log-check-passphrase-" + UUID.randomUUID();
    String wrong = "log-check-WRONG-" + UUID.randomUUID();

    mvc.perform(putCertificate(doctor, credential.pkcs12(), password, uniquePassphrase)).andExpect(status().isCreated());
    mvc.perform(putProfile(doctor, validProfile(uniquePassphrase))).andExpect(status().isCreated());
    assertThatThrownBy(() -> vault.openOwnCertificate(doctor.id(), wrong)).isInstanceOf(WrongPassphraseException.class);
    vault.openOwnCertificate(doctor.id(), uniquePassphrase);
    vault.openTransactionalProfile(doctor.id(), uniquePassphrase);

    assertThat(output.getAll()).contains("vault").doesNotContain(password).doesNotContain(uniquePassphrase)
        .doesNotContain(wrong).doesNotContain(p12Base64.substring(0, 60)).doesNotContain("1712345678")
        .doesNotContain("V4343I4444").doesNotContain("ana@clinic.example").doesNotContain("987654321")
        .doesNotContain("Amazonas").doesNotContain("dGVzdC1vbmx5LXBlcHBlci1ub3QtYS1zZWNyZXQhISE=")
        .doesNotContain("test-only-pepper");
  }

  private void enrollCertificate(SignedIn doctor, SignerCredential credential) throws Exception {
    mvc.perform(putCertificate(doctor, credential.pkcs12(), new String(credential.password()), PASSPHRASE))
        .andExpect(status().isCreated());
  }

  private void copyRow(UUID fromDoctor, String fromKind, UUID toDoctor, String toKind) {
    jdbc.sql("DELETE FROM vault_secrets WHERE doctor_id = ? AND kind = ?").params(toDoctor, toKind).update();
    jdbc.sql("INSERT INTO vault_secrets (doctor_id, kind, salt, nonce, ciphertext, kdf_memory_kib, kdf_iterations, "
        + "kdf_parallelism, metadata, updated_at) SELECT ?, ?, salt, nonce, ciphertext, kdf_memory_kib, kdf_iterations, "
        + "kdf_parallelism, metadata, updated_at FROM vault_secrets WHERE doctor_id = ? AND kind = ?")
        .params(toDoctor, toKind, fromDoctor, fromKind).update();
  }
}
