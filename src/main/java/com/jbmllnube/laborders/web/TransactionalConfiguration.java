package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.transactional.FirmaSeguraTransactional;
import com.jbmllnube.laborders.transactional.TransactionalSignatureProvider;
import java.net.URI;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * The transactional signature route (D14). The provider bean exists only when both
 * {@code laborders.firmasegura.transactional.base-url} and {@code laborders.firmasegura.transactional.token} are set;
 * without them the service starts and the route answers 501. The token is an external secret for the integration
 * environment: it has no default and is never logged. Off in the {@code receiver} profile.
 */
@Configuration
@Profile("!receiver")
@ConditionalOnExpression("!'${laborders.firmasegura.transactional.base-url:}'.isBlank() "
    + "&& !'${laborders.firmasegura.transactional.token:}'.isBlank()")
class TransactionalConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(TransactionalConfiguration.class);

  @Bean
  TransactionalSignatureProvider transactionalSignatureProvider(
      @Value("${laborders.firmasegura.transactional.base-url}") String baseUrl,
      @Value("${laborders.firmasegura.transactional.manager-base-url:}") String managerBaseUrl,
      @Value("${laborders.firmasegura.transactional.token}") String token) {
    URI collector = URI.create(baseUrl.trim());
    URI manager = managerBaseUrl.isBlank() ? collector : URI.create(managerBaseUrl.trim());
    LOG.info("Transactional signature: on ({})", origin(collector));
    if (!"https".equalsIgnoreCase(collector.getScheme()) && !isLocal(collector.getHost())) {
      LOG.warn("Transactional signature: {} is not https, so the bearer token travels in cleartext", origin(collector));
    }
    return new FirmaSeguraTransactional(FirmaSeguraTransactional.newHttpClient(), collector, manager, token.trim(),
        Duration.ofSeconds(20));
  }

  /** Scheme, host and port only: a base URL may carry userinfo. */
  private static String origin(URI uri) {
    return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
  }

  private static boolean isLocal(String host) {
    return host == null || host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
  }
}
