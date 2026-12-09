package com.jbmllnube.laborders.signing;

import eu.europa.esig.dss.enumerations.DigestMatcherType;
import eu.europa.esig.dss.model.InMemoryDocument;
import eu.europa.esig.dss.model.ReferenceValidation;
import eu.europa.esig.dss.model.signature.SignatureCryptographicVerification;
import eu.europa.esig.dss.model.x509.CertificateToken;
import eu.europa.esig.dss.spi.signature.AdvancedSignature;
import eu.europa.esig.dss.spi.validation.CommonCertificateVerifier;
import eu.europa.esig.dss.xades.validation.XMLDocumentAnalyzer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Local XAdES check of a signed order (the signing API only validates PDFs). It checks integrity:
 * exactly one signature, placed directly under the root, cryptographically valid, with a reference
 * to the whole document whose only transforms remove the signature itself and canonicalize, so no
 * part of the order can be left out of the digest. Whether the signer's
 * certificate is trusted is a separate question, not answered here.
 */
public final class XadesVerifier {

  private static final String ENVELOPED = "http://www.w3.org/2000/09/xmldsig#enveloped-signature";
  private static final String FILTER2 = "http://www.w3.org/2002/06/xmldsig-filter2";
  private static final Set<String> CANONICALIZATIONS = Set.of(
      "http://www.w3.org/TR/2001/REC-xml-c14n-20010315",
      "http://www.w3.org/TR/2001/REC-xml-c14n-20010315#WithComments",
      "http://www.w3.org/2001/10/xml-exc-c14n#",
      "http://www.w3.org/2001/10/xml-exc-c14n#WithComments",
      "http://www.w3.org/2006/12/xml-c14n11",
      "http://www.w3.org/2006/12/xml-c14n11#WithComments");

  public XadesVerification verify(byte[] signedXml) {
    Document document;
    try {
      document = SecureXml.parse(signedXml);
    } catch (Exception e) {
      return XadesVerification.invalid("Not a readable XML document");
    }
    NodeList found = document.getElementsByTagNameNS(SecureXml.XMLDSIG_NS, "Signature");
    if (found.getLength() != 1) {
      return XadesVerification.invalid("Expected exactly one signature, found " + found.getLength());
    }
    Element signatureElement = (Element) found.item(0);
    if (signatureElement.getParentNode() != document.getDocumentElement()) {
      return XadesVerification.invalid("Signature must be a direct child of the root element");
    }

    List<AdvancedSignature> signatures;
    try {
      XMLDocumentAnalyzer analyzer = new XMLDocumentAnalyzer(new InMemoryDocument(signedXml));
      analyzer.setCertificateVerifier(new CommonCertificateVerifier());
      signatures = analyzer.getSignatures();
    } catch (RuntimeException e) {
      return XadesVerification.invalid("Not a readable XML signature");
    }
    if (signatures.size() != 1) {
      return XadesVerification.invalid("Expected exactly one signature, found " + signatures.size());
    }

    AdvancedSignature signature = signatures.get(0);
    signature.checkSignatureIntegrity();
    SignatureCryptographicVerification crypto = signature.getSignatureCryptographicVerification();
    List<String> problems = new ArrayList<>();
    if (!crypto.isSignatureValid()) {
      problems.add("Signature is not valid: " + crypto.getErrorMessage());
    }
    if (!hasWholeDocumentReference(signatureElement) || !wholeDocumentDigestIntact(signature.getReferenceValidations())) {
      problems.add("Signature does not cover the whole document");
    }
    CertificateToken certificate = signature.getSigningCertificateToken();
    if (certificate == null) {
      problems.add("Signing certificate not found");
    }
    List<String> warnings = usesSha1(signatureElement) ? List.of("Weak algorithm: SHA-1") : List.of();
    return new XadesVerification(problems.isEmpty(),
        certificate == null ? null : certificate.getSubject().getRFC2253(),
        certificate == null ? null : Sha256.hex(certificate.getEncoded()), problems, warnings);
  }

  /**
   * True when the signature method or any digest uses SHA-1. Accepted, because some signers still
   * use it, but reported as a warning.
   */
  private static boolean usesSha1(Element signature) {
    for (String tag : List.of("SignatureMethod", "DigestMethod")) {
      NodeList methods = signature.getElementsByTagNameNS(SecureXml.XMLDSIG_NS, tag);
      for (int i = 0; i < methods.getLength(); i++) {
        String algorithm = ((Element) methods.item(i)).getAttribute("Algorithm").toLowerCase(java.util.Locale.ROOT);
        if (algorithm.endsWith("#sha1") || algorithm.endsWith("-sha1")) {
          return true;
        }
      }
    }
    return false;
  }

  /** A ds:Reference with URI="" whose transforms cannot leave any part of the document out. */
  private static boolean hasWholeDocumentReference(Element signature) {
    NodeList references = signature.getElementsByTagNameNS(SecureXml.XMLDSIG_NS, "Reference");
    for (int i = 0; i < references.getLength(); i++) {
      Element reference = (Element) references.item(i);
      if (!isInSignedInfo(reference, signature) || !reference.hasAttribute("URI")
          || !reference.getAttribute("URI").isEmpty()) {
        continue;
      }
      NodeList transforms = reference.getElementsByTagNameNS(SecureXml.XMLDSIG_NS, "Transform");
      boolean excludesSignature = false;
      boolean onlyAllowed = true;
      for (int t = 0; t < transforms.getLength(); t++) {
        Element transform = (Element) transforms.item(t);
        if (excludesOnlyTheSignature(transform)) {
          excludesSignature = true;
        } else if (!CANONICALIZATIONS.contains(transform.getAttribute("Algorithm"))) {
          onlyAllowed = false;
        }
      }
      if (excludesSignature && onlyAllowed) {
        return true;
      }
    }
    return false;
  }

  /**
   * The enveloped-signature transform, or the XPath Filter 2 form DSS writes for it: one subtract of
   * {@code /descendant::ds:Signature}. With exactly one signature in the document both remove only it.
   */
  private static boolean excludesOnlyTheSignature(Element transform) {
    String algorithm = transform.getAttribute("Algorithm");
    if (ENVELOPED.equals(algorithm)) {
      return true;
    }
    if (!FILTER2.equals(algorithm)) {
      return false;
    }
    List<Element> children = new ArrayList<>();
    for (Node n = transform.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n.getNodeType() == Node.ELEMENT_NODE) {
        children.add((Element) n);
      }
    }
    if (children.size() != 1) {
      return false;
    }
    Element xpath = children.get(0);
    return FILTER2.equals(xpath.getNamespaceURI()) && "XPath".equals(xpath.getLocalName())
        && "subtract".equals(xpath.getAttribute("Filter"))
        && "/descendant::ds:Signature".equals(xpath.getTextContent().trim())
        && SecureXml.XMLDSIG_NS.equals(xpath.lookupNamespaceURI("ds"));
  }

  private static boolean isInSignedInfo(Element reference, Element signature) {
    Node parent = reference.getParentNode();
    return parent != null && SecureXml.XMLDSIG_NS.equals(parent.getNamespaceURI())
        && "SignedInfo".equals(parent.getLocalName()) && parent.getParentNode() == signature;
  }

  private static boolean wholeDocumentDigestIntact(List<ReferenceValidation> references) {
    return references.stream().anyMatch(r -> r.getType() == DigestMatcherType.REFERENCE
        && "".equals(r.getUri()) && r.isFound() && r.isIntact());
  }
}
