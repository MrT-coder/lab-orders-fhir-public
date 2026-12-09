package com.jbmllnube.laborders.order;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.IParser;
import org.hl7.fhir.r4.model.Bundle;

/**
 * XML form of the order document. The XML is the source of truth: it is what gets signed (XAdES),
 * so it is written without pretty printing to keep the signed bytes stable.
 */
public final class OrderDocumentXml {

  private static final FhirContext FHIR = FhirContext.forR4();

  private OrderDocumentXml() {}

  public static String write(Bundle document) {
    return parser().encodeResourceToString(document);
  }

  public static Bundle read(String xml) {
    return parser().parseResource(Bundle.class, xml);
  }

  private static IParser parser() {
    return FHIR.newXmlParser().setPrettyPrint(false);
  }
}
