package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.emr.EmrOrders;
import com.jbmllnube.laborders.emr.OpenMrsImport;
import com.jbmllnube.laborders.issuing.Orders;
import com.jbmllnube.laborders.mapping.TestCatalog;
import com.jbmllnube.laborders.openmrs.OpenMrsOrders;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * The OpenMRS link (S5). The beans exist only when {@code laborders.openmrs.base-url} is set, so the service starts
 * without it and the import endpoints answer 404. Off in the {@code receiver} profile.
 */
@Configuration
@Profile("!receiver")
@ConditionalOnExpression("!'${laborders.openmrs.base-url:}'.isBlank()")
class OpenMrsConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(OpenMrsConfiguration.class);

  @Bean
  EmrOrders openMrsOrders(@Value("${laborders.openmrs.base-url}") String baseUrl,
      @Value("${laborders.openmrs.username:}") String username,
      @Value("${laborders.openmrs.password:}") String password,
      @Value("${laborders.openmrs.provider-attribute-type:Lab orders doctor id}") String attributeType) {
    if (username.isBlank() || password.isBlank()) {
      throw new IllegalStateException("laborders.openmrs.base-url needs laborders.openmrs.username and password "
          + "(environment variables LABORDERS_OPENMRS_USERNAME and LABORDERS_OPENMRS_PASSWORD)");
    }
    URI base = URI.create(baseUrl.trim());
    // Scheme, host and port only: a base URL may carry userinfo.
    String origin = base.getScheme() + "://" + base.getHost() + (base.getPort() < 0 ? "" : ":" + base.getPort());
    LOG.info("OpenMRS import: on ({})", origin);
    if ("http".equalsIgnoreCase(base.getScheme()) && !isLocal(base.getHost())) {
      LOG.warn("OpenMRS import: {} is plain http, so the service account's Basic credentials travel in cleartext; "
          + "use https", origin);
    }
    return new OpenMrsOrders(OpenMrsOrders.newHttpClient(), base, username, password, attributeType.trim());
  }

  private static boolean isLocal(String host) {
    return host == null || host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
  }

  @Bean
  OpenMrsImport openMrsImport(EmrOrders emr, TestCatalog catalog, Orders orders) {
    return new OpenMrsImport(emr, catalog, orders);
  }
}
