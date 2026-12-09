package com.jbmllnube.laborders.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import com.jbmllnube.laborders.mapping.InMemoryLoincMappingCatalog;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import com.jbmllnube.laborders.mapping.UnresolvedTestsException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;

/**
 * Source orders as OpenMRS fhir2 4.3.0 really returns them: one encounter's lab orders fetched with
 * {@code GET /ServiceRequest?encounter=<uuid>&_include=ServiceRequest:patient&_include=ServiceRequest:requester}.
 * The fixture is the recorded response for an order placed in O3 (research/openmrs-evidence/2026-12-06).
 */
class OpenMrsSourceOrderTest {

  private static final String CIEL = "https://cielterminology.org";
  private static final LocalTestCode ALBUMIN = new LocalTestCode(CIEL, "70445");
  private static final LocalTestCode ACID_PHOSPHATASE = new LocalTestCode(CIEL, "163443");
  private static final LocalTestCode SUSCEPTIBILITY = new LocalTestCode(CIEL, "166550");
  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  // LOINC codes are the ones OpenMRS itself returned for these CIEL concepts; reviewed for the test.
  private final IssueLabOrder issue = issuer();

  static IssueLabOrder issuer() {
    return new IssueLabOrder(
      new LoincResolver(new InMemoryLoincMappingCatalog(List.of(
          new LoincMapping(ACID_PHOSPHATASE, "1711-1", "Acid phosphatase", ReviewStatus.REVIEWED),
          new LoincMapping(SUSCEPTIBILITY, "50546-1", "Antibiotic susceptibility", ReviewStatus.REVIEWED)))),
      Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC), UUID::randomUUID);
  }

  @Test
  void refusesTheRealOrderWhileAlbuminHasNoReviewedLoinc() {
    assertThatThrownBy(() -> issue.issue(recordedOrder()))
        .isInstanceOf(UnresolvedTestsException.class)
        .hasMessageContaining(CIEL + "|70445")
        .hasMessageNotContaining("163443")
        .hasMessageNotContaining("166550");
  }

  @Test
  void issuesTheRealOrderCodedWithLoincAndCiel() {
    Bundle document = issue.issue(withoutAlbumin(recordedOrder()));

    List<ServiceRequest> requests = resources(document, ServiceRequest.class);
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(0).getCode())
        .containsExactly("1711-1", "50546-1");
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(1).getSystem()).containsOnly(CIEL);
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(1).getCode())
        .containsExactly("163443", "166550");
  }

  @Test
  void noOpenMrsUuidLeaksIntoTheDocument() {
    Bundle source = withoutAlbumin(recordedOrder());
    String sourceJson = json(source);
    String documentXml = OrderDocumentXml.write(issue.issue(source));

    Matcher m = UUID_PATTERN.matcher(sourceJson);
    while (m.find()) {
      assertThat(documentXml).as("source uuid %s", m.group()).doesNotContain(m.group());
    }
  }

  @Test
  void refusesServiceRequestsFromDifferentEncounters() {
    Bundle source = recordedOrder();
    resources(source, ServiceRequest.class).get(1)
        .setEncounter(new Reference("Encounter/00000000-0000-0000-0000-000000000001"));

    assertThatThrownBy(() -> issue.issue(source))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Source order must come from one encounter, found 2");
  }

  static Bundle recordedOrder() {
    try (InputStream in = OpenMrsSourceOrderTest.class.getResourceAsStream("/openmrs/encounter-lab-order.json")) {
      return FhirContext.forR4().newJsonParser()
          .parseResource(Bundle.class, new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  static Bundle withoutAlbumin(Bundle source) {
    source.getEntry().removeIf(e -> e.getResource() instanceof ServiceRequest sr
        && sr.getCode().getCoding().stream().anyMatch(c -> CIEL.equals(c.getSystem()) && "70445".equals(c.getCode())));
    return source;
  }

  private static String json(Bundle bundle) {
    return FhirContext.forR4().newJsonParser().encodeResourceToString(bundle);
  }

  private static <T> List<T> resources(Bundle bundle, Class<T> type) {
    return bundle.getEntry().stream().map(BundleEntryComponent::getResource)
        .filter(type::isInstance).map(type::cast).toList();
  }
}
