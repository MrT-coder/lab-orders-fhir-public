package com.jbmllnube.laborders.receiver;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;

/**
 * Turns a verified order document into the resources OpenELIS imports (S3; OpenELIS-Global-2 4755aec):
 * one {@code requested} Task owned by the lab and based on every ServiceRequest, with ids taken from the
 * document's {@code urn:uuid:} full URLs and references rewritten as {@code Type/<uuid>}, which is all
 * OpenELIS resolves. The Patient gains an {@code externalId} identifier, the only kind OpenELIS both
 * accepts and matches returning patients by (S4 assumption).
 */
public final class LabOrderMapper {

  static final String OPENELIS_SYSTEM = "http://openelis-global.org";
  private static final int MAX_EXTERNAL_ID = 60;
  private static final FhirContext FHIR = FhirContext.forR4();

  private final String ownerId;

  /** @param ownerId UUID of the lab Practitioner OpenELIS polls for ({@code remote.source.identifier}) */
  public LabOrderMapper(String ownerId) {
    this.ownerId = UUID.fromString(ownerId).toString();
  }

  public LabOrder map(Bundle document) {
    Map<String, String> references = new HashMap<>();
    Map<String, Resource> byFullUrl = new HashMap<>();
    for (Bundle.BundleEntryComponent entry : document.getEntry()) {
      if (!entry.hasResource()) {
        throw new OrderRejectedException("Order document has an entry without a resource");
      }
      if (byFullUrl.containsKey(entry.getFullUrl())) {
        throw new OrderRejectedException("Order document has duplicate ids");
      }
      String id = uuidOf(entry.getFullUrl());
      references.put(entry.getFullUrl(), entry.getResource().fhirType() + "/" + id);
      byFullUrl.put(entry.getFullUrl(), entry.getResource());
    }
    if (!(document.getEntryFirstRep().getResource() instanceof Composition sheet)) {
      throw new OrderRejectedException("Order document has no Composition first");
    }

    Patient patient = (Patient) copy(byFullUrl, sheet.getSubject(), Patient.class, references);
    Practitioner requester = (Practitioner) copy(byFullUrl, sheet.getAuthorFirstRep(), Practitioner.class, references);
    List<ServiceRequest> requests = new ArrayList<>();
    for (Bundle.BundleEntryComponent entry : document.getEntry()) {
      if (entry.getResource() instanceof ServiceRequest) {
        ServiceRequest request = (ServiceRequest) withLocalReferences(entry.getResource(), entry.getFullUrl(), references);
        String externalId = request.getIdentifierFirstRep().getValue();
        if (externalId == null || externalId.isBlank() || externalId.length() > MAX_EXTERNAL_ID) {
          throw new OrderRejectedException("A test has no identifier OpenELIS can use");
        }
        requests.add(request);
      }
    }
    if (requests.isEmpty()) {
      throw new OrderRejectedException("Order has no tests");
    }

    List<String> warnings = new ArrayList<>();
    addExternalId(patient);
    if (patient.getGender() != AdministrativeGender.MALE && patient.getGender() != AdministrativeGender.FEMALE) {
      warnings.add("OpenELIS accepts only male or female as gender; it may reject this order");
    }
    if (!patient.hasBirthDate()) {
      warnings.add("Patient has no birth date; OpenELIS may reject this order");
    }

    Task task = new Task();
    task.setId(uuidOf(document.getEntryFirstRep().getFullUrl()));
    task.setStatus(Task.TaskStatus.REQUESTED);
    task.setIntent(Task.TaskIntent.ORDER);
    task.setGroupIdentifier(sheet.getIdentifier().copy());
    task.setFor(new Reference("Patient/" + patient.getIdPart()));
    task.setRequester(new Reference("Practitioner/" + requester.getIdPart()));
    task.setOwner(new Reference("Practitioner/" + ownerId));
    task.setAuthoredOnElement(sheet.getDateElement().copy());
    requests.forEach(r -> task.addBasedOn(new Reference("ServiceRequest/" + r.getIdPart())));
    return new LabOrder(task, patient, requester, requests, warnings);
  }

  private static Resource copy(Map<String, Resource> byFullUrl, Reference reference, Class<? extends Resource> type,
      Map<String, String> references) {
    Resource resource = byFullUrl.get(reference.getReference());
    if (!type.isInstance(resource)) {
      throw new OrderRejectedException("Order document has no " + type.getSimpleName() + " in its Composition");
    }
    return withLocalReferences(resource, reference.getReference(), references);
  }

  /** A copy with its id from the full URL and every {@code urn:uuid:} reference rewritten as {@code Type/<uuid>}. */
  private static Resource withLocalReferences(Resource resource, String fullUrl, Map<String, String> references) {
    Resource copy = resource.copy();
    copy.setId(uuidOf(fullUrl));
    for (Reference ref : FHIR.newTerser().getAllPopulatedChildElementsOfType(copy, Reference.class)) {
      if (ref.hasReference()) {
        String local = references.get(ref.getReference());
        if (local == null) {
          throw new OrderRejectedException("Order document has a reference that does not resolve");
        }
        ref.setReference(local);
      }
    }
    return copy;
  }

  private static void addExternalId(Patient patient) {
    String value = patient.getIdentifier().stream().map(Identifier::getValue)
        .filter(v -> v != null && !v.isBlank()).findFirst()
        .orElseThrow(() -> new OrderRejectedException("Patient has no identifier the lab can use"));
    Identifier externalId = patient.addIdentifier().setValue(value);
    externalId.getType().addCoding().setSystem(OPENELIS_SYSTEM + "/genIdType").setCode("externalId");
  }

  private static String uuidOf(String fullUrl) {
    if (fullUrl == null || !fullUrl.startsWith("urn:uuid:")) {
      throw new OrderRejectedException("Order ids are not UUIDs");
    }
    try {
      return UUID.fromString(fullUrl.substring("urn:uuid:".length())).toString();
    } catch (IllegalArgumentException e) {
      throw new OrderRejectedException("Order ids are not UUIDs");
    }
  }
}
