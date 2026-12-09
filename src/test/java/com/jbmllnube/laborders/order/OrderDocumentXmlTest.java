package com.jbmllnube.laborders.order;

import static com.jbmllnube.laborders.order.SyntheticOrders.GLUCOSE;
import static com.jbmllnube.laborders.order.SyntheticOrders.HEMOGLOBIN;
import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.support.DefaultProfileValidationSupport;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ResultSeverityEnum;
import ca.uhn.fhir.validation.SingleValidationMessage;
import ca.uhn.fhir.validation.ValidationResult;
import com.jbmllnube.laborders.mapping.LoincResolver;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OrderDocumentXmlTest {

  private static FhirValidator validator;

  private final IssueLabOrder issue = new IssueLabOrder(new LoincResolver(SyntheticOrders.catalog()),
      Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"), ZoneOffset.UTC), UUID::randomUUID);

  @BeforeAll
  static void createValidator() {
    FhirContext ctx = FhirContext.forR4();
    ValidationSupportChain chain = new ValidationSupportChain(
        new DefaultProfileValidationSupport(ctx),
        new InMemoryTerminologyServerValidationSupport(ctx),
        new CommonCodeSystemsTerminologyService(ctx));
    validator = ctx.newValidator();
    validator.registerValidatorModule(new FhirInstanceValidator(chain));
  }

  @Test
  void writesXmlThatParsesBackToTheSameOrder() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN));

    String xml = OrderDocumentXml.write(document);
    Bundle parsed = OrderDocumentXml.read(xml);

    assertThat(xml).startsWith("<Bundle xmlns=\"http://hl7.org/fhir\">");
    assertThat(parsed.getType()).isEqualTo(Bundle.BundleType.DOCUMENT);
    assertThat(parsed.getIdentifier().getValue()).isEqualTo(document.getIdentifier().getValue());
    assertThat(parsed.getEntryFirstRep().getResource()).isInstanceOf(Composition.class);
    assertThat(parsed.getEntry()).extracting(Bundle.BundleEntryComponent::getFullUrl)
        .containsExactlyElementsOf(document.getEntry().stream().map(Bundle.BundleEntryComponent::getFullUrl).toList());
    assertThat(parsed.getEntry()).extracting(e -> e.getResource().fhirType())
        .containsExactly("Composition", "Patient", "Practitioner", "ServiceRequest", "ServiceRequest");
    List<String> loinc = parsed.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
        .filter(ServiceRequest.class::isInstance).map(ServiceRequest.class::cast)
        .map(sr -> sr.getCode().getCodingFirstRep().getCode()).toList();
    assertThat(loinc).containsExactly("2345-7", "718-7");
  }

  @Test
  void validatorRejectsADocumentWithoutCompositionFirst() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE));
    document.getEntry().remove(0);

    ValidationResult result = validator.validateWithResult(OrderDocumentXml.write(document));

    assertThat(result.getMessages())
        .anySatisfy(m -> {
          assertThat(m.getSeverity()).isEqualTo(ResultSeverityEnum.ERROR);
          assertThat(m.getMessage()).contains("bdl-11");
        });
  }

  @Test
  void writesDatesInUtcWhateverTheMachineTimeZone() {
    String xml = OrderDocumentXml.write(issue.issue(SyntheticOrders.sourceOrder(GLUCOSE)));

    assertThat(xml)
        .contains("<timestamp value=\"2026-11-26T15:00:00.000Z\"/>")
        .contains("<date value=\"2026-11-26T15:00:00Z\"/>")
        .contains("<authoredOn value=\"2026-11-26T15:00:00Z\"/>");
  }

  @Test
  void issuedDocumentValidatesAgainstBaseFhirR4WithoutErrors() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN));

    ValidationResult result = validator.validateWithResult(OrderDocumentXml.write(document));

    List<SingleValidationMessage> errors = result.getMessages().stream()
        .filter(m -> m.getSeverity() == ResultSeverityEnum.ERROR || m.getSeverity() == ResultSeverityEnum.FATAL)
        .toList();
    assertThat(errors)
        .as("validation errors: %s", errors.stream().map(m -> m.getLocationString() + " " + m.getMessage()).toList())
        .isEmpty();
  }

  @Test
  void documentIssuedFromARealOpenMrsOrderValidatesWithoutErrors() {
    Bundle source = OpenMrsSourceOrderTest.withoutAlbumin(OpenMrsSourceOrderTest.recordedOrder());
    Bundle document = OpenMrsSourceOrderTest.issuer().issue(source);

    ValidationResult result = validator.validateWithResult(OrderDocumentXml.write(document));

    List<SingleValidationMessage> errors = result.getMessages().stream()
        .filter(m -> m.getSeverity() == ResultSeverityEnum.ERROR || m.getSeverity() == ResultSeverityEnum.FATAL)
        .toList();
    assertThat(errors)
        .as("validation errors: %s", errors.stream().map(m -> m.getLocationString() + " " + m.getMessage()).toList())
        .isEmpty();
  }
}
