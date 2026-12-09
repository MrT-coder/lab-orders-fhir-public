package com.jbmllnube.laborders.shl;

import ca.uhn.fhir.context.FhirContext;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderXml;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Enumerations.DocumentReferenceStatus;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;

/**
 * The outer SHL file (D12): an {@code application/fhir+json} collection Bundle with the Patient and a
 * DocumentReference whose attachments embed the signed XML (the order) and its PDF, byte for byte.
 * The receiver trusts only the signed XML; this wrapper is never a source of order content.
 */
final class ShlFile {

  private static final FhirContext FHIR = FhirContext.forR4();

  private ShlFile() {}

  static byte[] json(SignedOrder order) {
    Patient patient = SignedOrderXml.read(order.xml()).getEntry().stream()
        .map(Bundle.BundleEntryComponent::getResource).filter(Patient.class::isInstance).map(Patient.class::cast)
        .findFirst().orElseThrow(() -> new IllegalArgumentException("Signed order has no Patient"));
    Patient outerPatient = patient.copy();
    String patientUrl = "urn:uuid:" + UUID.randomUUID();
    outerPatient.setId((String) null);

    DocumentReference document = new DocumentReference();
    document.setStatus(DocumentReferenceStatus.CURRENT);
    document.setType(new CodeableConcept().setText("Laboratory order (signed)"));
    document.setSubject(new Reference(patientUrl));
    document.addContent().getAttachment().setContentType("application/fhir+xml")
        .setTitle("Laboratory order, XAdES-signed FHIR document").setData(order.xml());
    document.addContent().getAttachment().setContentType("application/pdf")
        .setTitle("Laboratory order, PAdES-signed PDF").setData(order.pdf());

    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
    bundle.addEntry().setFullUrl(patientUrl).setResource(outerPatient);
    bundle.addEntry().setFullUrl("urn:uuid:" + UUID.randomUUID()).setResource(document);
    return FHIR.newJsonParser().encodeResourceToString(bundle).getBytes(StandardCharsets.UTF_8);
  }
}
