package com.jbmllnube.laborders.receiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.support.DefaultProfileValidationSupport;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ResultSeverityEnum;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrderXml;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.jupiter.api.Test;

/** The order as OpenELIS imports it (S3, read from OpenELIS-Global-2 4755aec). */
class LabOrderMapperTest {

  private static final String OWNER = "11111111-1111-4111-8111-111111111111";
  private static final String OE = "http://openelis-global.org";

  private final LabOrderMapper mapper = new LabOrderMapper(OWNER);
  private final Bundle document = SignedOrderXml.read(SampleOrder.xml());

  @Test
  void taskIsRequestedForTheLabAndBasedOnEveryTest() {
    LabOrder lab = mapper.map(document);

    Task task = lab.task();
    Composition sheet = (Composition) document.getEntryFirstRep().getResource();
    assertThat(task.getIdPart()).isEqualTo(idOf(document.getEntryFirstRep().getFullUrl()));
    assertThat(task.getStatus()).isEqualTo(Task.TaskStatus.REQUESTED);
    assertThat(task.getIntent()).isEqualTo(Task.TaskIntent.ORDER);
    assertThat(task.getOwner().getReference()).isEqualTo("Practitioner/" + OWNER);
    assertThat(task.getFor().getReference()).isEqualTo("Patient/" + lab.patient().getIdPart());
    assertThat(task.getBasedOn()).extracting(r -> r.getReference())
        .containsExactlyElementsOf(lab.requests().stream().map(sr -> "ServiceRequest/" + sr.getIdPart()).toList());
    assertThat(task.getGroupIdentifier().getValue()).isEqualTo(sheet.getIdentifier().getValue());
  }

  @Test
  void idsAreTheDocumentUuidsAndReferencesAreRelative() {
    LabOrder lab = mapper.map(document);

    for (Resource r : lab.resources()) {
      assertThat(UUID.fromString(r.getIdPart())).as(r.fhirType()).isNotNull();
    }
    assertThat(fhirJson(lab)).doesNotContain("urn:uuid:\"").doesNotContain("\"reference\":\"urn:uuid:");
    for (ServiceRequest sr : lab.requests()) {
      assertThat(sr.getSubject().getReference()).isEqualTo("Patient/" + lab.patient().getIdPart());
      assertThat(sr.getRequester().getReference()).isEqualTo("Practitioner/" + lab.requester().getIdPart());
    }
  }

  @Test
  void eachTestKeepsItsLoincAndAnIdentifierOpenElisCanUseAsExternalId() {
    LabOrder lab = mapper.map(document);

    assertThat(lab.requests()).extracting(sr -> sr.getCode().getCodingFirstRep().getSystem()).containsOnly("http://loinc.org");
    assertThat(lab.requests()).extracting(sr -> sr.getCode().getCodingFirstRep().getCode()).containsExactly("2345-7", "718-7");
    assertThat(lab.requests()).allSatisfy(sr -> assertThat(sr.getIdentifierFirstRep().getValue()).isNotBlank().hasSizeLessThanOrEqualTo(60));
  }

  @Test
  void patientCarriesAnExternalIdOpenElisAcceptsAndMatches() {
    Patient patient = mapper.map(document).patient();

    assertThat(patient.getIdentifier()).anySatisfy(id -> {
      assertThat(id.getType().getCodingFirstRep().getSystem()).isEqualTo(OE + "/genIdType");
      assertThat(id.getType().getCodingFirstRep().getCode()).isEqualTo("externalId");
      assertThat(id.getValue()).isEqualTo("MRN-0001");
    });
    assertThat(patient.getIdentifier()).anySatisfy(id -> assertThat(id.getSystem()).isEqualTo("https://clinic.example.org/mrn"));
    assertThat(patient.getGender()).isEqualTo(AdministrativeGender.FEMALE);
  }

  @Test
  void warnsWhenOpenElisWouldRejectThePatient() {
    Patient patient = (Patient) document.getEntry().get(1).getResource();
    patient.setGender(AdministrativeGender.OTHER);
    patient.setBirthDate(null);

    assertThat(mapper.map(document).warnings()).containsExactly(
        "OpenELIS accepts only male or female as gender; it may reject this order",
        "Patient has no birth date; OpenELIS may reject this order");
  }

  @Test
  void refusesAPatientWithoutIdentifier() {
    ((Patient) document.getEntry().get(1).getResource()).getIdentifier().clear();

    assertThatThrownBy(() -> mapper.map(document))
        .isInstanceOf(OrderRejectedException.class)
        .hasMessage("Patient has no identifier the lab can use");
  }

  @Test
  void labResourcesValidateAgainstBaseFhirR4() {
    FhirContext ctx = FhirContext.forR4();
    FhirValidator validator = ctx.newValidator();
    validator.registerValidatorModule(new FhirInstanceValidator(new ValidationSupportChain(
        new DefaultProfileValidationSupport(ctx), new InMemoryTerminologyServerValidationSupport(ctx),
        new CommonCodeSystemsTerminologyService(ctx))));

    for (Resource r : mapper.map(document).resources()) {
      List<String> errors = validator.validateWithResult(r).getMessages().stream()
          .filter(m -> m.getSeverity() == ResultSeverityEnum.ERROR || m.getSeverity() == ResultSeverityEnum.FATAL)
          .map(m -> m.getLocationString() + " " + m.getMessage()).toList();
      assertThat(errors).as(r.fhirType()).isEmpty();
    }
  }

  private static String idOf(String fullUrl) {
    return fullUrl.substring("urn:uuid:".length());
  }

  private static String fhirJson(LabOrder lab) {
    StringBuilder out = new StringBuilder();
    lab.resources().forEach(r -> out.append(FhirContext.forR4().newJsonParser().encodeResourceToString(r)));
    return out.toString();
  }
}
