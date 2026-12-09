package com.jbmllnube.laborders.signing;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.List;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.crypto.dsig.spec.XPathFilter2ParameterSpec;
import javax.xml.crypto.dsig.spec.XPathType;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;

/** Plain XMLDSig signatures made with the JDK, to build hostile inputs the DSS signer never produces. */
final class JdkXmlSignatures {

  private JdkXmlSignatures() {}

  /** Signs the whole document with the plain enveloped-signature transform. */
  static byte[] signEnveloped(byte[] xml, SignerCredential credential) throws Exception {
    XMLSignatureFactory f = XMLSignatureFactory.getInstance("DOM");
    return sign(xml, credential, List.of(f.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null)));
  }

  /**
   * Signs the whole document the way some signers still do: rsa-sha1, sha1 digest,
   * enveloped-signature transform, inclusive C14N 1.0.
   */
  static byte[] signEnvelopedSha1(byte[] xml, SignerCredential credential) throws Exception {
    XMLSignatureFactory f = XMLSignatureFactory.getInstance("DOM");
    return sign(xml, credential, List.of(f.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null)),
        DigestMethod.SHA1, "http://www.w3.org/2000/09/xmldsig#rsa-sha1", CanonicalizationMethod.INCLUSIVE);
  }

  /** Signs the root with URI="" but an XPath Filter 2 that leaves every {@code display} out of the digest. */
  static byte[] signWithoutDisplays(byte[] xml, SignerCredential credential) throws Exception {
    XMLSignatureFactory f = XMLSignatureFactory.getInstance("DOM");
    Transform enveloped = f.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null);
    Transform subtract = f.newTransform(Transform.XPATH2, new XPathFilter2ParameterSpec(List.of(new XPathType(
        "//*[local-name()='display'] | //*[local-name()='display']/@*", XPathType.Filter.SUBTRACT))));
    return sign(xml, credential, List.of(enveloped, subtract));
  }

  private static byte[] sign(byte[] xml, SignerCredential credential, List<Transform> transforms) throws Exception {
    return sign(xml, credential, transforms, DigestMethod.SHA256, "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256",
        CanonicalizationMethod.EXCLUSIVE);
  }

  private static byte[] sign(byte[] xml, SignerCredential credential, List<Transform> transforms, String digest,
      String signatureMethod, String canonicalization) throws Exception {
    KeyStore store = KeyStore.getInstance("PKCS12");
    store.load(new ByteArrayInputStream(credential.pkcs12()), credential.password());
    String alias = store.aliases().nextElement();
    PrivateKey key = (PrivateKey) store.getKey(alias, credential.password());
    X509Certificate certificate = (X509Certificate) store.getCertificate(alias);

    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));

    XMLSignatureFactory f = XMLSignatureFactory.getInstance("DOM");
    Reference reference = f.newReference("", f.newDigestMethod(digest, null), transforms, null, null);
    SignedInfo info = f.newSignedInfo(
        f.newCanonicalizationMethod(canonicalization, (C14NMethodParameterSpec) null),
        f.newSignatureMethod(signatureMethod, null), List.of(reference));
    KeyInfoFactory keys = f.getKeyInfoFactory();
    f.newXMLSignature(info, keys.newKeyInfo(List.of(keys.newX509Data(List.of(certificate)))))
        .sign(new DOMSignContext(key, document.getDocumentElement()));

    var transformer = TransformerFactory.newInstance().newTransformer();
    transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    transformer.transform(new DOMSource(document), new StreamResult(out));
    return out.toByteArray();
  }
}
