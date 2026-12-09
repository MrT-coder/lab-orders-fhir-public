package com.jbmllnube.laborders;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import org.junit.jupiter.api.Test;

class SmokeTest {

  @Test
  void fhirR4ContextLoads() {
    assertThat(FhirContext.forR4().getVersion().getVersion().getFhirVersionString()).isEqualTo("4.0.1");
  }
}
