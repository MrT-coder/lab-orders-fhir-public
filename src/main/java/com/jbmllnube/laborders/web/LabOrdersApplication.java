package com.jbmllnube.laborders.web;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * HTTP adapter of the lab order service. By default it is the issuer (serves SHL files); with the
 * {@code receiver} profile it is the lab's receiver page instead. The core does not depend on Spring.
 */
@SpringBootApplication
public class LabOrdersApplication {

  public static void main(String[] args) {
    SpringApplication.run(LabOrdersApplication.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
