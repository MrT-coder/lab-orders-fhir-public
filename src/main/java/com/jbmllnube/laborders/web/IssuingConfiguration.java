package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.issuing.OrderRepository;
import com.jbmllnube.laborders.issuing.Orders;
import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.mapping.TestCatalog;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.patient.PatientRepository;
import com.jbmllnube.laborders.patient.Patients;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.signing.FirmaSeguraSigner;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.SigningPort;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider;
import com.jbmllnube.laborders.vault.Vault;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The issuing API (D13): test catalog, patients and orders on the database, and the signing provider chosen by
 * {@code laborders.signing.provider}. Off in the {@code receiver} profile, which has no database.
 */
@Configuration
@Profile("!receiver")
class IssuingConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(IssuingConfiguration.class);

  @Bean
  TestCatalog testCatalog(JdbcClient jdbc) {
    return new JdbcTestCatalog(jdbc);
  }

  @Bean
  PatientRepository patientRepository(JdbcClient jdbc) {
    return new JdbcPatientRepository(jdbc);
  }

  @Bean
  Patients patients(PatientRepository repository, Clock clock) {
    return new Patients(repository, clock);
  }

  @Bean
  OrderRepository orderRepository(JdbcClient jdbc, PlatformTransactionManager transactions) {
    return new JdbcOrderRepository(jdbc, new TransactionTemplate(transactions));
  }

  /** {@code local} signs with a throwaway-grade DSS signer (demo); {@code firmasegura} calls the signing API. */
  @Bean
  SigningPort signingPort(@Value("${laborders.signing.provider:local}") String provider,
      @Value("${laborders.signing.firmasegura.base-url:}") String firmaSeguraBaseUrl) {
    switch (provider.trim().toLowerCase(java.util.Locale.ROOT)) {
      case "local":
        LOG.info("Signing provider: local (demo signer, not a qualified signature)");
        return new LocalDssSigner();
      case "firmasegura":
        if (firmaSeguraBaseUrl.isBlank()) {
          throw new IllegalStateException("laborders.signing.provider=firmasegura needs "
              + "laborders.signing.firmasegura.base-url (environment variable LABORDERS_FIRMASEGURA_BASE_URL)");
        }
        LOG.info("Signing provider: firmasegura");
        // No redirects: the certificate and password must never be re-sent to another host.
        return new FirmaSeguraSigner(URI.create(firmaSeguraBaseUrl.trim()),
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER)
                .build());
      default:
        throw new IllegalStateException("laborders.signing.provider must be 'local' or 'firmasegura'");
    }
  }

  @Bean
  SignedOrderIssuer signedOrderIssuer(SigningPort signingPort) {
    return new SignedOrderIssuer(signingPort);
  }

  @Bean
  Orders orders(OrderRepository orders, PatientRepository patients, TestCatalog catalog, Vault vault,
      SignedOrderIssuer signer, IssueShl issueShl, Clock clock,
      @Value("${laborders.catalog.local-system:urn:example:clinic-tests}") String catalogSystem,
      ObjectProvider<TransactionalSignatureProvider> transactional,
      @Value("${laborders.firmasegura.transactional.link-lifetime:15m}") Duration linkLifetime,
      @Value("${laborders.firmasegura.transactional.release-margin:2m}") Duration releaseMargin) {
    IssueLabOrder issue = new IssueLabOrder(new LoincResolver(catalog), clock, UUID::randomUUID);
    return new Orders(orders, patients, issue, vault, signer, issueShl, clock, catalogSystem,
        transactional.getIfAvailable(), linkLifetime, releaseMargin);
  }
}
