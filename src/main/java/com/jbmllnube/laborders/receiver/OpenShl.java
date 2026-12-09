package com.jbmllnube.laborders.receiver;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import com.jbmllnube.laborders.signing.OrderVerification;
import com.jbmllnube.laborders.signing.OrderVerifier;
import com.jbmllnube.laborders.signing.SignedOrderXml;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.crypto.DirectDecrypter;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Attachment;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DocumentReference;

/**
 * Opens a SMART Health Link at the lab (build plan step 4, D11/D12): downloads the file with the lab
 * as {@code recipient}, decrypts it, takes the signed XML and PDF from the outer Bundle, verifies both
 * signatures and the hash that binds them, and parses the order from the signed XML only. The outer
 * JSON only says where the signed bytes are; none of its content is used.
 */
public final class OpenShl {

  private static final FhirContext FHIR = FhirContext.forR4();

  private final ShlFileSource source;
  private final String recipient;
  private final Clock clock;
  private final OrderVerifier verifier = new OrderVerifier();

  public OpenShl(ShlFileSource source, String recipient, Clock clock) {
    this.source = source;
    this.recipient = recipient;
    this.clock = clock;
  }

  public OpenedOrder open(String linkText) {
    ShlLink link = ShlLink.parse(linkText);
    List<String> warnings = new ArrayList<>();
    if (link.exp() != null && link.exp().isBefore(clock.instant())) {
      warnings.add("Link expired at " + link.exp());
    }
    String jwe = source.download(link.url(), recipient)
        .orElseThrow(() -> new OrderRejectedException("SHL file not found"));
    Bundle file = parseFile(decrypt(jwe, link.key()));
    DocumentReference document = onlyDocumentReference(file);
    byte[] xml = attachment(document, "application/fhir+xml");
    byte[] pdf = attachment(document, "application/pdf");

    OrderVerification verification = verifier.verify(xml, pdf);
    if (!verification.valid()) {
      throw new OrderRejectedException("The order failed verification", verification.problems());
    }
    warnings.addAll(verification.warnings());
    return new OpenedOrder(SignedOrderXml.read(xml), xml, pdf, verification, warnings);
  }

  private static String decrypt(String compact, byte[] key) {
    try {
      JWEObject jwe = JWEObject.parse(compact.strip());
      if (!JWEAlgorithm.DIR.equals(jwe.getHeader().getAlgorithm())
          || !EncryptionMethod.A256GCM.equals(jwe.getHeader().getEncryptionMethod())) {
        throw new OrderRejectedException("SHL file is not encrypted with dir and A256GCM");
      }
      jwe.decrypt(new DirectDecrypter(key));
      return jwe.getPayload().toString();
    } catch (OrderRejectedException e) {
      throw e;
    } catch (Exception e) {
      throw new OrderRejectedException("Cannot decrypt the SHL file");
    }
  }

  private static Bundle parseFile(String json) {
    try {
      Bundle file = FHIR.newJsonParser().parseResource(Bundle.class, json);
      if (file.getType() != Bundle.BundleType.COLLECTION) {
        throw new OrderRejectedException("SHL file is not a collection Bundle");
      }
      return file;
    } catch (DataFormatException | ClassCastException e) {
      throw new OrderRejectedException("SHL file is not a FHIR Bundle");
    }
  }

  private static DocumentReference onlyDocumentReference(Bundle file) {
    List<DocumentReference> documents = file.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
        .filter(DocumentReference.class::isInstance).map(DocumentReference.class::cast).toList();
    if (documents.size() != 1) {
      throw new OrderRejectedException("SHL file must hold exactly one DocumentReference, found " + documents.size());
    }
    return documents.get(0);
  }

  private static byte[] attachment(DocumentReference document, String contentType) {
    List<Attachment> matches = document.getContent().stream().map(DocumentReference.DocumentReferenceContentComponent::getAttachment)
        .filter(a -> contentType.equals(a.getContentType())).toList();
    if (matches.size() != 1 || !matches.get(0).hasData()) {
      throw new OrderRejectedException("SHL file must embed exactly one " + contentType + " attachment");
    }
    return matches.get(0).getData();
  }
}
