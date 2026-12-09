package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.account.DoctorAccounts;
import com.jbmllnube.laborders.account.DoctorRepository;
import com.jbmllnube.laborders.account.PasswordHasher;
import com.jbmllnube.laborders.account.SessionRepository;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Doctor accounts (needs the database, so off in the {@code receiver} profile) and CORS for the SPA. The API uses
 * bearer tokens in the {@code Authorization} header and no cookies, so there is nothing for CORS to expose and no CSRF.
 */
@Configuration
@Profile("!receiver")
class AccountConfiguration implements WebMvcConfigurer {

  private final String[] corsOrigins;

  AccountConfiguration(@Value("${laborders.api.cors-origins:http://localhost:3000}") String[] corsOrigins) {
    this.corsOrigins = corsOrigins;
  }

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry.addMapping("/api/**").allowedOrigins(corsOrigins).allowedMethods("GET", "POST", "PUT", "DELETE")
        .allowedHeaders("Authorization", "Content-Type").allowCredentials(false).maxAge(3600);
  }

  @Bean
  DoctorRepository doctorRepository(JdbcClient jdbc) {
    return new JdbcDoctorRepository(jdbc);
  }

  @Bean
  SessionRepository sessionRepository(JdbcClient jdbc) {
    return new JdbcSessionRepository(jdbc);
  }

  @Bean
  PasswordHasher passwordHasher() {
    return new Argon2PasswordHasher();
  }

  @Bean
  DoctorAccounts doctorAccounts(DoctorRepository doctors, SessionRepository sessions, PasswordHasher hasher, Clock clock,
      @Value("${laborders.api.session-ttl:12h}") Duration sessionTtl) {
    return new DoctorAccounts(doctors, sessions, hasher, clock, sessionTtl);
  }
}
