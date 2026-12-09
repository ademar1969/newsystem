package nfse;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Assinatura XMLDSig enveloped da DPS / pedido de evento da NFS-e Nacional
 * (mesmo padrao da NF-e: C14N 2001, RSA-SHA1, digest SHA1, X509 no KeyInfo; Signature depois do elemento assinado).
 */
public final class AssinadorDps {

    private static final String C14N = "http://www.w3.org/TR/2001/REC-xml-c14n-20010315";

    private AssinadorDps() { }

    public static String assinar(String xml, String elemento, PrivateKey chave, X509Certificate cert) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setExpandEntityReferences(false);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        Element alvo = (Element) doc.getElementsByTagNameNS(DpsXml.NS, elemento).item(0);
        if (alvo == null) throw new Exception("XML sem " + elemento + ".");
        alvo.setIdAttribute("Id", true);
        String id = alvo.getAttribute("Id");

        XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
        List<Transform> transforms = new ArrayList<>();
        transforms.add(fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null));
        transforms.add(fac.newTransform(C14N, (TransformParameterSpec) null));
        Reference ref = fac.newReference("#" + id, fac.newDigestMethod(DigestMethod.SHA1, null), transforms, null, null);
        SignedInfo si = fac.newSignedInfo(
                fac.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                fac.newSignatureMethod(SignatureMethod.RSA_SHA1, null),
                Collections.singletonList(ref));
        KeyInfoFactory kif = fac.getKeyInfoFactory();
        X509Data x509 = kif.newX509Data(Collections.singletonList(cert));
        KeyInfo ki = kif.newKeyInfo(Collections.singletonList(x509));
        fac.newXMLSignature(si, ki).sign(new DOMSignContext(chave, alvo.getParentNode()));

        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        t.setOutputProperty(OutputKeys.INDENT, "no");
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        StringWriter w = new StringWriter();
        t.transform(new DOMSource(doc.getDocumentElement()), new StreamResult(w));
        return semQuebras(w.toString());
    }

    /** O Java pode quebrar o base64 com "&#13;" + quebra de linha: a Sefin rejeita caracteres de formatacao. */
    static String semQuebras(String xml) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<(SignatureValue|X509Certificate|DigestValue)>([^<]*)</\\1>").matcher(xml);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String limpo = m.group(2).replace("&#13;", "").replace("\r", "").replace("\n", "").replace(" ", "");
            m.appendReplacement(sb, "<" + m.group(1) + ">" + java.util.regex.Matcher.quoteReplacement(limpo) + "</" + m.group(1) + ">");
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
