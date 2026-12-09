package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import com.jbmllnube.laborders.shl.ShlFileStore;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.util.unit.DataSize;

/** The issuer side: SHL file store, access log and serving. Off in the {@code receiver} profile. */
@Configuration
@Profile("!receiver")
class ShlConfiguration {

  @Bean
  ShlFileStore shlFileStore(@Value("${laborders.shl.store-dir}") Path dir) {
    return new FileSystemShlFileStore(dir);
  }

  @Bean
  ShlAccessLog shlAccessLog(@Value("${laborders.shl.store-dir}") Path dir,
      @Value("${laborders.shl.access-log.max-size:10MB}") DataSize maxSize,
      @Value("${laborders.shl.access-log.keep:5}") int keep) {
    return new FileShlAccessLog(dir.resolve("access.log"), maxSize.toBytes(), keep);
  }

  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> rejectedShlRequestLog(ShlAccessLog log, Clock clock) {
    return factory -> factory.addEngineValves(new RejectedShlRequestLog(log, clock));
  }

  @Bean
  IssueShl issueShl(ShlFileStore store, @Value("${laborders.shl.base-url}") String baseUrl, Clock clock,
      @Value("${laborders.shl.exp-hint:30d}") Duration expHint) {
    return new IssueShl(store, baseUrl, clock, expHint);
  }
}
