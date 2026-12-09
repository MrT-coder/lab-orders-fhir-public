package com.jbmllnube.laborders.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.support.DefaultProfileValidationSupport;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ResultSeverityEnum;
import ca.uhn.fhir.validation.SingleValidationMessage;
import ca.uhn.fhir.validation.ValidationResult;
import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.junit.jupiter.api.Test;

/**
 * Measurement 1: FHIR conformance of the issued order document. Orders of 1, 5 and 20 tests from the
 * synthetic clinic catalog are issued, written as the XML that gets signed, and validated against base
 * FHIR R4 with the HAPI instance validator. No terminology server is used, so LOINC codes are not
 * checked against LOINC itself (a stated limit).
 */
class ConformanceEvaluationTest {

  private static final int[] ORDER_SIZES = {1, 5, 20};

  @Test
  void issuedOrderDocumentsHaveNoValidationErrors() {
    FhirContext ctx = FhirContext.forR4();
    FhirValidator validator = ctx.newValidator();
    validator.registerValidatorModule(new FhirInstanceValidator(new ValidationSupportChain(
        new DefaultProfileValidationSupport(ctx), new InMemoryTerminologyServerValidationSupport(ctx),
        new CommonCodeSystemsTerminologyService(ctx))));
    IssueLabOrder issue = new IssueLabOrder(new LoincResolver(ClinicCatalog.mappings()), Clock.systemUTC(),
        UUID::randomUUID);

    List<Map<String, Object>> runs = new ArrayList<>();
    for (int size : ORDER_SIZES) {
      String xml = OrderDocumentXml.write(issue.issue(ClinicCatalog.sourceOrder(ClinicCatalog.firstTests(size))));
      ValidationResult result = validator.validateWithResult(xml);

      Map<String, Object> run = new LinkedHashMap<>();
      run.put("tests", size);
      run.put("bytes", xml.length());
      for (ResultSeverityEnum severity : ResultSeverityEnum.values()) {
        run.put(severity.getCode(), result.getMessages().stream().filter(m -> m.getSeverity() == severity).count());
      }
      run.put("messages", result.getMessages().stream()
          .filter(m -> m.getSeverity() != ResultSeverityEnum.INFORMATION)
          .map(ConformanceEvaluationTest::describe).distinct().toList());
      runs.add(run);

      assertThat(result.getMessages()).as("order with %d tests", size)
          .noneMatch(m -> m.getSeverity() == ResultSeverityEnum.ERROR || m.getSeverity() == ResultSeverityEnum.FATAL);
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("measurement", "FHIR R4 conformance of the issued order document (HAPI instance validator, base R4)");
    out.put("runs", runs);
    EvaluationOutput.write("1-conformance", out);
  }

  private static String describe(SingleValidationMessage m) {
    return m.getSeverity().getCode() + " " + m.getLocationString() + ": " + m.getMessage();
  }
}
