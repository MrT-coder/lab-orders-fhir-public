package com.jbmllnube.laborders.order;

import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * The order as the clinic system sends it: one patient, one requesting practitioner and one
 * ServiceRequest per test from a single encounter, each coded with the clinic's local test code
 * (CIEL in OpenMRS).
 */
record SourceOrder(Patient patient, Practitioner requester, List<ServiceRequest> requests) {

  static SourceOrder from(Bundle source) {
    List<Patient> patients = resources(source, Patient.class);
    if (patients.size() != 1) {
      throw new IllegalArgumentException("Source order must contain exactly one Patient, found " + patients.size());
    }
    List<Practitioner> practitioners = resources(source, Practitioner.class);
    if (practitioners.size() != 1) {
      throw new IllegalArgumentException(
          "Source order must contain exactly one Practitioner, found " + practitioners.size());
    }
    List<ServiceRequest> requests = resources(source, ServiceRequest.class);
    if (requests.isEmpty()) {
      throw new IllegalArgumentException("Source order must contain at least one ServiceRequest");
    }
    // OpenMRS sends no requisition: the encounter is what groups the tests of one order.
    long encounters = requests.stream().map(r -> r.getEncounter().getReference()).distinct().count();
    if (encounters > 1) {
      throw new IllegalArgumentException("Source order must come from one encounter, found " + encounters);
    }
    return new SourceOrder(patients.get(0), practitioners.get(0), requests);
  }

  /** The local test codes, in the order of the ServiceRequests. */
  List<LocalTestCode> localCodes() {
    return requests.stream().map(SourceOrder::localCodeOf).toList();
  }

  static LocalTestCode localCodeOf(ServiceRequest request) {
    return request.getCode().getCoding().stream()
        .filter(c -> c.hasSystem() && c.hasCode() && !LoincMapping.LOINC_SYSTEM.equals(c.getSystem()))
        .findFirst()
        .map(SourceOrder::toLocal)
        .orElseThrow(() -> new IllegalArgumentException(
            "ServiceRequest " + request.getIdElement().getIdPart() + " has no coded test"));
  }

  private static LocalTestCode toLocal(Coding coding) {
    return new LocalTestCode(coding.getSystem(), coding.getCode());
  }

  private static <T> List<T> resources(Bundle bundle, Class<T> type) {
    return bundle.getEntry().stream().map(BundleEntryComponent::getResource)
        .filter(type::isInstance).map(type::cast).toList();
  }
}
