package com.jbmllnube.laborders.order;

import static com.jbmllnube.laborders.order.SyntheticOrders.GLUCOSE;
import static com.jbmllnube.laborders.order.SyntheticOrders.HEMOGLOBIN;
import static com.jbmllnube.laborders.order.SyntheticOrders.LOCAL_SYSTEM;
import static com.jbmllnube.laborders.order.SyntheticOrders.TSH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.mapping.UnresolvedTestsException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;

class IssueLabOrderTest {

  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final Instant NOW = Instant.parse("2026-11-26T15:00:00Z");

  private final IssueLabOrder issue = new IssueLabOrder(
      new LoincResolver(SyntheticOrders.catalog()), Clock.fixed(NOW, ZoneOffset.UTC), UUID::randomUUID);

  @Test
  void buildsADocumentBundleWithTheCompositionFirst() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN));

    assertThat(document.getType()).isEqualTo(Bundle.BundleType.DOCUMENT);
    assertThat(document.getIdentifier().getSystem()).isEqualTo("urn:ietf:rfc:3986");
    assertThat(document.getIdentifier().getValue()).startsWith("urn:uuid:");
    assertThat(document.getTimestamp()).isEqualTo(Date.from(NOW));
    assertThat(document.getEntry()).hasSize(5);
    assertThat(document.getEntryFirstRep().getResource()).isInstanceOf(Composition.class);
    assertThat(resources(document, Patient.class)).hasSize(1);
    assertThat(resources(document, Practitioner.class)).hasSize(1);
    assertThat(resources(document, ServiceRequest.class)).hasSize(2);
  }

  @Test
  void compositionActsAsTheOrderSheet() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN));
    Composition sheet = (Composition) document.getEntryFirstRep().getResource();
    Patient patient = resources(document, Patient.class).get(0);
    Practitioner doctor = resources(document, Practitioner.class).get(0);

    assertThat(sheet.getStatus()).isEqualTo(Composition.CompositionStatus.FINAL);
    assertThat(sheet.getDate()).isEqualTo(Date.from(NOW));
    assertThat(sheet.getSubject().getReference()).isEqualTo(fullUrlOf(document, patient));
    assertThat(sheet.getAuthorFirstRep().getReference()).isEqualTo(fullUrlOf(document, doctor));
    assertThat(sheet.getSection()).hasSize(1);
    assertThat(sheet.getSectionFirstRep().getEntry()).extracting(Reference::getReference)
        .containsExactlyElementsOf(resources(document, ServiceRequest.class).stream()
            .map(sr -> fullUrlOf(document, sr)).toList());
  }

  @Test
  void eachTestIsOneServiceRequestCodedWithLoincAndItsLocalCode() {
    Bundle document = issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN));
    List<ServiceRequest> requests = resources(document, ServiceRequest.class);
    Patient patient = resources(document, Patient.class).get(0);
    Practitioner doctor = resources(document, Practitioner.class).get(0);

    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(0).getSystem())
        .containsOnly("http://loinc.org");
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(0).getCode())
        .containsExactly("2345-7", "718-7");
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(1).getSystem())
        .containsOnly(LOCAL_SYSTEM);
    assertThat(requests).extracting(sr -> sr.getCode().getCoding().get(1).getCode())
        .containsExactly("GLU", "HGB");
    assertThat(requests).allSatisfy(sr -> {
      assertThat(sr.getStatus()).isEqualTo(ServiceRequest.ServiceRequestStatus.ACTIVE);
      assertThat(sr.getIntent()).isEqualTo(ServiceRequest.ServiceRequestIntent.ORDER);
      assertThat(sr.getSubject().getReference()).isEqualTo(fullUrlOf(document, patient));
      assertThat(sr.getRequester().getReference()).isEqualTo(fullUrlOf(document, doctor));
      assertThat(sr.getAuthoredOn()).isEqualTo(Date.from(NOW));
    });
    Set<String> requisitions = requests.stream()
        .map(sr -> sr.getRequisition().getSystem() + "|" + sr.getRequisition().getValue())
        .collect(Collectors.toSet());
    assertThat(requisitions).hasSize(1);
    assertThat(requisitions.iterator().next()).startsWith("urn:ietf:rfc:3986|urn:uuid:");
  }

  @Test
  void everyIdAndReferenceIsAFreshUuid() {
    Bundle source = SyntheticOrders.sourceOrder(GLUCOSE, HEMOGLOBIN);
    Bundle document = issue.issue(source);

    Set<String> sourceIds = source.getEntry().stream()
        .map(e -> e.getResource().getIdElement().getIdPart()).collect(Collectors.toSet());
    Set<String> fullUrls = document.getEntry().stream()
        .map(BundleEntryComponent::getFullUrl).collect(Collectors.toSet());

    assertThat(UUID_PATTERN.matcher(document.getIdElement().getIdPart()).matches()).isTrue();
    assertThat(document.getEntry()).allSatisfy(entry -> {
      String id = entry.getResource().getIdElement().getIdPart();
      assertThat(UUID_PATTERN.matcher(id).matches()).as("id %s", id).isTrue();
      assertThat(sourceIds).doesNotContain(id);
      assertThat(entry.getFullUrl()).isEqualTo("urn:uuid:" + id);
    });
    List<String> references = document.getEntry().stream()
        .flatMap(e -> referencesOf(e.getResource()).stream()).toList();
    assertThat(references).isNotEmpty().allSatisfy(ref -> assertThat(fullUrls).contains(ref));
  }

  @Test
  void refusesToIssueWhenAnyTestIsUnresolved() {
    assertThatThrownBy(() -> issue.issue(SyntheticOrders.sourceOrder(GLUCOSE, TSH)))
        .isInstanceOf(UnresolvedTestsException.class)
        .hasMessageContaining("urn:example:clinic-tests|TSH");
  }

  @Test
  void refusesASourceOrderWithoutPatient() {
    Bundle source = SyntheticOrders.sourceOrder(GLUCOSE);
    source.getEntry().removeIf(e -> e.getResource() instanceof Patient);

    assertThatThrownBy(() -> issue.issue(source))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Source order must contain exactly one Patient, found 0");
  }

  @Test
  void refusesAServiceRequestWithoutACode() {
    Bundle source = SyntheticOrders.sourceOrder(GLUCOSE);
    resources(source, ServiceRequest.class).get(0).getCode().getCoding().clear();

    assertThatThrownBy(() -> issue.issue(source))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("ServiceRequest sr-1 has no coded test");
  }

  private static <T> List<T> resources(Bundle bundle, Class<T> type) {
    return bundle.getEntry().stream().map(BundleEntryComponent::getResource)
        .filter(type::isInstance).map(type::cast).toList();
  }

  private static String fullUrlOf(Bundle bundle, org.hl7.fhir.r4.model.Resource resource) {
    return bundle.getEntry().stream().filter(e -> e.getResource() == resource)
        .findFirst().orElseThrow().getFullUrl();
  }

  private static List<String> referencesOf(org.hl7.fhir.r4.model.Resource resource) {
    if (resource instanceof Composition c) {
      List<String> refs = new java.util.ArrayList<>(List.of(c.getSubject().getReference(),
          c.getAuthorFirstRep().getReference()));
      c.getSectionFirstRep().getEntry().forEach(r -> refs.add(r.getReference()));
      return refs;
    }
    if (resource instanceof ServiceRequest sr) {
      return List.of(sr.getSubject().getReference(), sr.getRequester().getReference());
    }
    return List.of();
  }
}
