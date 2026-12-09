package com.jbmllnube.laborders.signing;

import com.jbmllnube.laborders.order.OrderDocumentXml;
import java.io.StringWriter;
import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.hl7.fhir.r4.model.Bundle;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Reads a signed order as FHIR. The enveloped {@code ds:Signature} is not part of the FHIR Bundle, so
 * it is removed before parsing. Call only after {@link XadesVerifier} accepted the same bytes.
 */
public final class SignedOrderXml {

  private SignedOrderXml() {}

  public static Bundle read(byte[] signedXml) {
    try {
      Document document = SecureXml.parse(signedXml);

      Element root = document.getDocumentElement();
      for (Node child = root.getFirstChild(); child != null; ) {
        Node next = child.getNextSibling();
        if (child.getNodeType() == Node.ELEMENT_NODE && SecureXml.XMLDSIG_NS.equals(child.getNamespaceURI())
            && "Signature".equals(child.getLocalName())) {
          root.removeChild(child);
        }
        child = next;
      }

      TransformerFactory transformers = TransformerFactory.newInstance();
      transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
      var transformer = transformers.newTransformer();
      transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
      StringWriter out = new StringWriter();
      transformer.transform(new DOMSource(document), new StreamResult(out));
      return OrderDocumentXml.read(out.toString());
    } catch (Exception e) {
      throw new IllegalArgumentException("Not a signed order XML: " + e.getMessage(), e);
    }
  }
}
