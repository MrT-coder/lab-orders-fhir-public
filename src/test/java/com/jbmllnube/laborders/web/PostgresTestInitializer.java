package com.jbmllnube.laborders.web;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Gives every Spring test context except the {@code receiver} profile (which runs without a database) one
 * throwaway PostgreSQL started once per JVM, so no test depends on a manually started database.
 */
public class PostgresTestInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  private static PostgreSQLContainer postgres;

  @Override
  public void initialize(ConfigurableApplicationContext context) {
    if (context.getEnvironment().matchesProfiles("receiver")) {
      return;
    }
    PostgreSQLContainer db = container();
    TestPropertyValues.of("spring.datasource.url=" + db.getJdbcUrl(), "spring.datasource.username=" + db.getUsername(),
        "spring.datasource.password=" + db.getPassword()).applyTo(context);
  }

  private static synchronized PostgreSQLContainer container() {
    if (postgres == null) {
      postgres = new PostgreSQLContainer("postgres:17-alpine");
      postgres.start();
    }
    return postgres;
  }
}
