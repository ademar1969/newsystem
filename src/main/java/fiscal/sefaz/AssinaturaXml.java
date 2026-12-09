package fiscal.sefaz;

import org.w3c.dom.Element;
import servico.CertificadoA1Service;

import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Assinatura XMLDSig "enveloped" no padrao da NF-e (C14N + RSA-SHA1 + SHA1),
 * a mesma usada na Manifestacao do Destinatario.
 * A tag Signature e incluida como ULTIMO filho do elemento pai do elemento assinado
 * (NFe, evento, inutNFe).
 */
public final class AssinaturaXml {

    static {
        // Sem quebras de linha (e sem "&#13;") no SignatureValue / X509Certificate (Java 9+ quebra a cada 76 colunas)
        System.setProperty("com.sun.org.apache.xml.internal.security.ignoreLineBreaks", "true");
        System.setProperty("org.apache.xml.security.ignoreLineBreaks", "true");
    }

    private AssinaturaXml() { }

    /**
     * Serializa o XML assinado sem declaracao, sem indentacao e sem quebras de linha
     * (o base64 da assinatura nao muda de valor; a SEFAZ rejeita "&#13;" e quebras).
     */
    public static String serializar(org.w3c.dom.Node no) throws Exception {
        return servico.XmlUtil.serializar(no).replace("&#13;", "").replace("\r", "").replace("\n", "");
    }

    /** Assina o elemento que tem o atributo Id (infNFe, infEvento, infInut). */
    public static void assinar(Element elementoComId, CertificadoA1Service cert) throws Exception {
        String id = elementoComId.getAttribute("Id");
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("Elemento sem atributo Id para assinar.");
        elementoComId.setIdAttribute("Id", true);

        XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
        List<Transform> transforms = Arrays.asList(
                fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null),
                fac.newTransform(CanonicalizationMethod.INCLUSIVE, (TransformParameterSpec) null));
        Reference ref = fac.newReference("#" + id, fac.newDigestMethod(DigestMethod.SHA1, null), transforms, null, null);
        SignedInfo si = fac.newSignedInfo(
                fac.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                fac.newSignatureMethod(SignatureMethod.RSA_SHA1, null),
                Collections.singletonList(ref));

        KeyInfoFactory kif = fac.getKeyInfoFactory();
        X509Data x509 = kif.newX509Data(Collections.singletonList(cert.getCertificado()));
        KeyInfo ki = kif.newKeyInfo(Collections.singletonList(x509));

        XMLSignature assinatura = fac.newXMLSignature(si, ki);
        assinatura.sign(new DOMSignContext(cert.getChavePrivada(), elementoComId.getParentNode()));
    }
}
