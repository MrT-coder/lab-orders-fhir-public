package com.jbmllnube.laborders.signing;

import com.jbmllnube.laborders.mapping.InMemoryLoincMappingCatalog;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.Enumerations;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;

/** An issued order document (glucose and hemoglobin) as XML bytes, ready to sign. */
public final class SampleOrder {

  private static final LocalTestCode GLUCOSE = new LocalTestCode("urn:example:clinic-tests", "GLU");
  private static final LocalTestCode HEMOGLOBIN = new LocalTestCode("urn:example:clinic-tests", "HGB");

  private SampleOrder() {}

  public static String xmlString() {
    return new String(xml(), java.nio.charset.StandardCharsets.UTF_8);
  }

  public static byte[] xml() {
    IssueLabOrder issue = new IssueLabOrder(new LoincResolver(new InMemoryLoincMappingCatalog(List.of(
        new LoincMapping(GLUCOSE, "2345-7", "Glucose [Mass/volume] in Serum or Plasma", ReviewStatus.REVIEWED),
        new LoincMapping(HEMOGLOBIN, "718-7", "Hemoglobin [Mass/volume] in Blood", ReviewStatus.REVIEWED)))),
        Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC), UUID::randomUUID);
    return OrderDocumentXml.write(issue.issue(source())).getBytes(StandardCharsets.UTF_8);
  }

  private static Bundle source() {
    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
    Patient patient = new Patient();
    patient.setId("p1");
    patient.addName(new HumanName().setFamily("Synthetic").addGiven("Ana"));
    patient.addIdentifier().setSystem("https://clinic.example.org/mrn").setValue("MRN-0001");
    patient.setGender(Enumerations.AdministrativeGender.FEMALE);
    patient.setBirthDateElement(new DateType("1990-05-17"));
    bundle.addEntry().setResource(patient);
    Practitioner doctor = new Practitioner();
    doctor.setId("d1");
    doctor.addName(new HumanName().setFamily("Doctor").addGiven("Synthetic"));
    bundle.addEntry().setResource(doctor);
    int n = 1;
    for (LocalTestCode test : List.of(GLUCOSE, HEMOGLOBIN)) {
      ServiceRequest request = new ServiceRequest();
      request.setId("sr" + n++);
      request.getCode().addCoding().setSystem(test.system()).setCode(test.code());
      request.setSubject(new Reference("Patient/p1"));
      request.setRequester(new Reference("Practitioner/d1"));
      bundle.addEntry().setResource(request);
    }
    return bundle;
  }
}
