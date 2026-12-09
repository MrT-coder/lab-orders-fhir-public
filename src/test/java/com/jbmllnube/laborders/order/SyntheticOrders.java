package com.jbmllnube.laborders.order;

import com.jbmllnube.laborders.mapping.InMemoryLoincMappingCatalog;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;

/** Synthetic source orders standing in for what a clinic system such as OpenMRS would send. */
final class SyntheticOrders {

  static final String LOCAL_SYSTEM = "urn:example:clinic-tests";
  static final LocalTestCode GLUCOSE = new LocalTestCode(LOCAL_SYSTEM, "GLU");
  static final LocalTestCode HEMOGLOBIN = new LocalTestCode(LOCAL_SYSTEM, "HGB");
  static final LocalTestCode TSH = new LocalTestCode(LOCAL_SYSTEM, "TSH");

  private SyntheticOrders() {}

  static InMemoryLoincMappingCatalog catalog() {
    return new InMemoryLoincMappingCatalog(List.of(
        new LoincMapping(GLUCOSE, "2345-7", "Glucose [Mass/volume] in Serum or Plasma", ReviewStatus.REVIEWED),
        new LoincMapping(HEMOGLOBIN, "718-7", "Hemoglobin [Mass/volume] in Blood", ReviewStatus.REVIEWED),
        new LoincMapping(TSH, "3016-3", "Thyrotropin [Units/volume] in Serum or Plasma", ReviewStatus.PROPOSED)));
  }

  /** A source order whose ids are not UUIDs, like the ones that made OpenELIS fail. */
  static Bundle sourceOrder(LocalTestCode... tests) {
    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);

    Patient patient = new Patient();
    patient.setId("patient-1");
    patient.addIdentifier().setSystem("urn:example:national-id").setValue("0000000001");
    patient.addName(new HumanName().setFamily("Synthetic").addGiven("Ana"));
    patient.setGender(AdministrativeGender.FEMALE);
    bundle.addEntry().setFullUrl("Patient/patient-1").setResource(patient);

    Practitioner doctor = new Practitioner();
    doctor.setId("lab-quito");
    doctor.addName(new HumanName().setFamily("Example").addGiven("Doctor"));
    bundle.addEntry().setFullUrl("Practitioner/lab-quito").setResource(doctor);

    int n = 1;
    for (LocalTestCode test : tests) {
      ServiceRequest request = new ServiceRequest();
      request.setId("sr-" + n);
      request.getCode().addCoding().setSystem(test.system()).setCode(test.code());
      request.setSubject(new Reference("Patient/patient-1"));
      request.setRequester(new Reference("Practitioner/lab-quito"));
      bundle.addEntry().setFullUrl("ServiceRequest/sr-" + n).setResource(request);
      n++;
    }
    return bundle;
  }
}
