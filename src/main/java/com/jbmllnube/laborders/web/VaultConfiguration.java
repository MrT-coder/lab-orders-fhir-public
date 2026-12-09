package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.vault.SecretSealer;
import com.jbmllnube.laborders.vault.Vault;
import com.jbmllnube.laborders.vault.VaultRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The credential vault (D14). It needs the database and the server-side pepper, so it is off in the {@code receiver}
 * profile. The pepper has no default anywhere: without a valid one the application does not start.
 */
@Configuration
@Profile("!receiver")
class VaultConfiguration {

  private static final String HINT = "Set laborders.vault.pepper (environment variable LABORDERS_VAULT_PEPPER) to a "
      + "base64 string of at least 32 random bytes, for example: openssl rand -base64 32";

  @Bean
  VaultRepository vaultRepository(JdbcClient jdbc) {
    return new JdbcVaultRepository(jdbc);
  }

  @Bean
  SecretSealer secretSealer(@Value("${laborders.vault.pepper:}") String pepper) {
    return new SecretSealer(decode(pepper));
  }

  @Bean
  Vault vault(VaultRepository repository, SecretSealer sealer, Clock clock,
      @Value("${laborders.vault.max-failures:5}") int maxFailures,
      @Value("${laborders.vault.lock-duration:15m}") Duration lockDuration) {
    return new Vault(repository, sealer, clock, maxFailures, lockDuration);
  }

  /** Never echoes the value: it is a secret even when malformed. */
  static byte[] decode(String pepper) {
    if (pepper == null || pepper.isBlank()) {
      throw new IllegalStateException("The vault pepper is missing. " + HINT);
    }
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(pepper.trim());
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("The vault pepper is not valid base64. " + HINT);
    }
    if (bytes.length < SecretSealer.MIN_PEPPER_BYTES) {
      throw new IllegalStateException("The vault pepper has " + bytes.length + " bytes; it needs at least "
          + SecretSealer.MIN_PEPPER_BYTES + " bytes. " + HINT);
    }
    return bytes;
  }
}
