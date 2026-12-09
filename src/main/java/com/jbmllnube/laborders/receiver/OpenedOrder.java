package com.jbmllnube.laborders.receiver;

import com.jbmllnube.laborders.signing.OrderVerification;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;

/** A verified order: the document Bundle parsed from the signed XML, the signed bytes, and what verification said. */
public record OpenedOrder(Bundle order, byte[] signedXml, byte[] signedPdf, OrderVerification verification,
    List<String> warnings) {

  public OpenedOrder {
    warnings = List.copyOf(warnings);
  }
}
