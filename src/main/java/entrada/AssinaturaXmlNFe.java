package entrada;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.crypto.AlgorithmMethod;
import javax.xml.crypto.KeySelector;
import javax.xml.crypto.KeySelectorException;
import javax.xml.crypto.KeySelectorResult;
import javax.xml.crypto.XMLCryptoContext;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import java.security.Key;
import java.security.cert.X509Certificate;

/**
 * Confere a assinatura digital da NF-e / NFC-e (XMLDSig do infNFe).
 *
 *  VALIDA          : o XML não foi alterado depois de assinado E o certificado que assinou
 *                    é do mesmo CNPJ (raiz) do emitente da nota;
 *  INVALIDA        : conteúdo alterado, assinatura quebrada ou assinada por outro CNPJ;
 *  SEM_ASSINATURA  : XML sem a tag Signature.
 *
 * Importante para os XML que chegam por e-mail/arquivo: um XML "editado" (valores, itens)
 * aparece como INVALIDA e o módulo não deixa integrar sem confirmação do administrador.
 */
public final class AssinaturaXmlNFe {

    public static final String VALIDA = "VALIDA";
    public static final String INVALIDA = "INVALIDA";
    public static final String SEM_ASSINATURA = "SEM_ASSINATURA";

    private AssinaturaXmlNFe() { }

    public static String verificar(Document doc, String cnpjEmitente) {
        try {
            Element infNFe = servico.XmlUtil.primeiro(doc, "infNFe");
            if (infNFe == null) return SEM_ASSINATURA;
            infNFe.setIdAttribute("Id", true);

            // A assinatura da NF-e fica dentro de <NFe>, irmã do <infNFe>
            Element nfe = (Element) infNFe.getParentNode();
            NodeList assinaturas = nfe.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
            if (assinaturas.getLength() == 0) return SEM_ASSINATURA;

            SeletorCertificado seletor = new SeletorCertificado();
            DOMValidateContext ctx = new DOMValidateContext(seletor, assinaturas.item(0));
            // A NF-e usa RSA-SHA1 (padrão do leiaute); o Java 17+ bloqueia SHA-1 no modo "secureValidation".
            ctx.setProperty("org.jcp.xml.dsig.secureValidation", Boolean.FALSE);

            XMLSignature assinatura = XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(ctx);
            if (!assinatura.validate(ctx)) return INVALIDA;

            // Quem assinou precisa ser o emitente (mesma raiz de CNPJ)
            String cnpjAssinante = cnpjDoCertificado(seletor.certificado);
            if (!cnpjAssinante.isEmpty() && cnpjEmitente != null && cnpjEmitente.length() >= 8
                    && !servico.CertificadoSessao.raizCnpj(cnpjAssinante).equals(servico.CertificadoSessao.raizCnpj(cnpjEmitente))) {
                return INVALIDA;
            }
            return VALIDA;
        } catch (Exception e) {
            return INVALIDA;
        }
    }

    /** No e-CNPJ ICP-Brasil o CN costuma ser "RAZAO SOCIAL:12345678000199". */
    static String cnpjDoCertificado(X509Certificate c) {
        if (c == null) return "";
        String dn = c.getSubjectX500Principal().getName();
        for (String parte : dn.split(",")) {
            parte = parte.trim();
            if (parte.startsWith("CN=")) {
                String cn = parte.substring(3);
                int p = cn.lastIndexOf(':');
                if (p >= 0) {
                    String d = cn.substring(p + 1).replaceAll("[^0-9A-Za-z]", "");
                    if (d.length() == 14) return d.toUpperCase();
                }
            }
        }
        return "";
    }

    /** Usa a chave pública do certificado que vem dentro do próprio XML (KeyInfo/X509Data). */
    private static class SeletorCertificado extends KeySelector {
        X509Certificate certificado;

        @Override
        public KeySelectorResult select(KeyInfo keyInfo, Purpose purpose, AlgorithmMethod method,
                                        XMLCryptoContext context) throws KeySelectorException {
            if (keyInfo != null) {
                for (Object o : keyInfo.getContent()) {
                    if (o instanceof X509Data) {
                        for (Object x : ((X509Data) o).getContent()) {
                            if (x instanceof X509Certificate) {
                                certificado = (X509Certificate) x;
                                final Key k = certificado.getPublicKey();
                                return () -> k;
                            }
                        }
                    }
                }
            }
            throw new KeySelectorException("Certificado não encontrado na assinatura.");
        }
    }
}
