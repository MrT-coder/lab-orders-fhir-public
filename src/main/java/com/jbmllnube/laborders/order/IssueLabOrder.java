package com.jbmllnube.laborders.order;

import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.LoincResolver;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * Use case: turn a source order into a FHIR R4 document Bundle ready to be signed.
 *
 * <p>The document has a Composition first (the order sheet), then the Patient, the requesting
 * Practitioner and one ServiceRequest per test sharing one requisition identifier. Every test must
 * have a reviewed LOINC mapping. All ids are fresh UUIDs and all references are {@code urn:uuid:}
 * full URLs, because receiving systems such as OpenELIS reject ids that are not UUIDs.
 */
public final class IssueLabOrder {

  static final String URI_SYSTEM = "urn:ietf:rfc:3986";

  private final LoincResolver resolver;
  private final Clock clock;
  private final Supplier<UUID> uuids;

  public IssueLabOrder(LoincResolver resolver, Clock clock, Supplier<UUID> uuids) {
    this.resolver = resolver;
    this.clock = clock;
    this.uuids = uuids;
  }

  public Bundle issue(Bundle sourceBundle) {
    SourceOrder source = SourceOrder.from(sourceBundle);
    List<LocalTestCode> codes = source.localCodes();
    Map<LocalTestCode, LoincMapping> loinc = resolver.resolveAll(codes);
    Date now = Date.from(clock.instant());

    Patient patient = copyPatient(source.patient());
    Practitioner requester = copyPractitioner(source.requester());
    Identifier requisition = uuidIdentifier();

    Bundle document = new Bundle();
    document.setId(newId());
    document.setType(Bundle.BundleType.DOCUMENT);
    document.setIdentifier(uuidIdentifier());
    document.setTimestamp(now);
    // Signed bytes must not depend on the server's time zone.
    document.getTimestampElement().setTimeZoneZulu(true);

    Composition sheet = new Composition();
    sheet.setId(newId());
    sheet.setIdentifier(requisition.copy());
    sheet.setStatus(Composition.CompositionStatus.FINAL);
    // TODO: code the document type once a LOINC document code is verified; text only for now.
    sheet.setType(new CodeableConcept().setText("Laboratory order"));
    sheet.setTitle("Laboratory order");
    sheet.setDate(now);
    sheet.getDateElement().setTimeZoneZulu(true);
    sheet.setSubject(referenceTo(patient));
    sheet.addAuthor(referenceTo(requester));
    Composition.SectionComponent tests = sheet.addSection().setTitle("Requested tests");

    document.addEntry().setFullUrl(fullUrl(sheet)).setResource(sheet);
    document.addEntry().setFullUrl(fullUrl(patient)).setResource(patient);
    document.addEntry().setFullUrl(fullUrl(requester)).setResource(requester);

    for (int i = 0; i < codes.size(); i++) {
      ServiceRequest request = newRequest(source.requests().get(i), codes.get(i), loinc.get(codes.get(i)),
          patient, requester, requisition, now);
      tests.addEntry(referenceTo(request));
      document.addEntry().setFullUrl(fullUrl(request)).setResource(request);
    }
    return document;
  }

  private ServiceRequest newRequest(ServiceRequest original, LocalTestCode local, LoincMapping mapping,
      Patient patient, Practitioner requester, Identifier requisition, Date now) {
    ServiceRequest request = new ServiceRequest();
    request.setId(newId());
    request.addIdentifier(uuidIdentifier());
    request.setRequisition(requisition.copy());
    request.setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
    request.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
    if (original.hasPriority()) {
      request.setPriority(original.getPriority());
    }
    CodeableConcept code = request.getCode();
    code.addCoding().setSystem(LoincMapping.LOINC_SYSTEM).setCode(mapping.loincCode())
        .setDisplay(mapping.loincDisplay());
    code.addCoding().setSystem(local.system()).setCode(local.code());
    code.setText(mapping.loincDisplay());
    request.setSubject(referenceTo(patient));
    request.setRequester(referenceTo(requester));
    request.setAuthoredOn(now);
    request.getAuthoredOnElement().setTimeZoneZulu(true);
    return request;
  }

  private Patient copyPatient(Patient original) {
    Patient patient = new Patient();
    patient.setId(newId());
    original.getIdentifier().forEach(id -> patient.addIdentifier(portable(id)));
    original.getName().forEach(name -> patient.addName(portable(name)));
    if (original.hasGender()) {
      patient.setGender(original.getGender());
    }
    if (original.hasBirthDate()) {
      patient.setBirthDate(original.getBirthDate());
    }
    return patient;
  }

  private Practitioner copyPractitioner(Practitioner original) {
    Practitioner practitioner = new Practitioner();
    practitioner.setId(newId());
    original.getIdentifier().forEach(id -> practitioner.addIdentifier(portable(id)));
    original.getName().forEach(name -> practitioner.addName(portable(name)));
    return practitioner;
  }

  /**
   * The identifier without what only makes sense inside the source system: element ids, extensions
   * (OpenMRS points them at its own Locations) and type codings without a code system.
   */
  private static Identifier portable(Identifier original) {
    Identifier id = original.copy();
    id.setId(null);
    id.getExtension().clear();
    if (id.hasType()) {
      id.getType().getCoding().removeIf(c -> !c.hasSystem());
      id.getType().setId(null);
    }
    id.setAssigner(null);
    return id;
  }

  private static HumanName portable(HumanName original) {
    HumanName name = original.copy();
    name.setId(null);
    name.getExtension().clear();
    return name;
  }

  private String newId() {
    return uuids.get().toString();
  }

  private Identifier uuidIdentifier() {
    return new Identifier().setSystem(URI_SYSTEM).setValue("urn:uuid:" + newId());
  }

  private static String fullUrl(Resource resource) {
    return "urn:uuid:" + resource.getIdElement().getIdPart();
  }

  private static Reference referenceTo(Resource resource) {
    return new Reference(fullUrl(resource));
  }
}
