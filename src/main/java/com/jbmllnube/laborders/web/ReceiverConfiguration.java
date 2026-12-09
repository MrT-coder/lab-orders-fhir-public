package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.receiver.HapiLabFhirStore;
import com.jbmllnube.laborders.receiver.HttpShlFileSource;
import com.jbmllnube.laborders.receiver.LabFhirStore;
import com.jbmllnube.laborders.receiver.LabOrderMapper;
import com.jbmllnube.laborders.receiver.OpenShl;
import com.jbmllnube.laborders.receiver.ReceiveOrder;
import com.jbmllnube.laborders.receiver.ShlFileSource;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.util.unit.DataSize;

/** The lab side (build plan step 4): the receiver page, its download client and the lab's FHIR store. */
@Configuration
@Profile("receiver")
class ReceiverConfiguration {

  @Bean
  ShlFileSource shlFileSource(@Value("${laborders.receiver.download-timeout:10s}") Duration timeout,
      @Value("${laborders.receiver.max-file-size:5MB}") DataSize maxSize) {
    return new HttpShlFileSource(timeout, Math.toIntExact(maxSize.toBytes()));
  }

  @Bean
  LabFhirStore labFhirStore(@Value("${laborders.receiver.fhir-url}") String fhirUrl) {
    return new HapiLabFhirStore(fhirUrl);
  }

  @Bean
  ReceiveOrder receiveOrder(ShlFileSource source, LabFhirStore store, Clock clock,
      @Value("${laborders.receiver.lab-name}") String labName,
      @Value("${laborders.receiver.owner-id}") String ownerId) {
    return new ReceiveOrder(new OpenShl(source, labName, clock), new LabOrderMapper(ownerId), store, labName);
  }
}
