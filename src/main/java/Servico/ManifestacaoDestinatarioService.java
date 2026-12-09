package servico;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Manifestação do Destinatário (eventos 2102xx) no Ambiente Nacional.
 * A "Ciência da Operação" libera o download do XML completo pela Distribuição DF-e.
 */
public class ManifestacaoDestinatarioService {

    public static final String URL_PRODUCAO =
            "https://www.nfe.fazenda.gov.br/NFeRecepcaoEvento4/NFeRecepcaoEvento4.asmx";
    public static final String URL_HOMOLOGACAO =
            "https://hom1.nfe.fazenda.gov.br/NFeRecepcaoEvento4/NFeRecepcaoEvento4.asmx";
    private static final String SOAP_ACTION =
            "http://www.portalfiscal.inf.br/nfe/wsdl/NFeRecepcaoEvento4/nfeRecepcaoEvento";

    public static final String CONFIRMACAO = "210200";
    public static final String CIENCIA = "210210";
    public static final String DESCONHECIMENTO = "210220";
    public static final String NAO_REALIZADA = "210240";

    private final CertificadoA1Service cert;
    private final SefazHttp http;
    private final boolean producao;
    private final String cnpj;

    public ManifestacaoDestinatarioService(CertificadoA1Service cert, boolean producao) throws Exception {
        this(cert, producao, null);
    }

    /** cnpjAutor: CNPJ da loja destinatária (null = o do certificado). Mesma raiz do certificado. */
    public ManifestacaoDestinatarioService(CertificadoA1Service cert, boolean producao, String cnpjAutor) throws Exception {
        String cnpjCert = cert.getCnpjTitular();
        if (cnpjCert.isEmpty()) {
            throw new Exception("Não foi possível identificar o CNPJ no certificado A1.");
        }
        String alvo = XmlUtil.vazio(cnpjAutor) ? cnpjCert : cnpjAutor.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        if (!CertificadoSessao.raizCnpj(alvo).equals(CertificadoSessao.raizCnpj(cnpjCert))) {
            throw new Exception("O certificado é do CNPJ " + cnpjCert + " e não pode manifestar pelo CNPJ " + alvo + ".");
        }
        this.cert = cert;
        this.http = new SefazHttp(cert);
        this.producao = producao;
        this.cnpj = alvo;
    }

    public static class Resultado {
        public final boolean sucesso;
        public final String cStat;
        public final String xMotivo;
        public final String protocolo;

        Resultado(boolean sucesso, String cStat, String xMotivo, String protocolo) {
            this.sucesso = sucesso;
            this.cStat = cStat;
            this.xMotivo = xMotivo;
            this.protocolo = protocolo;
        }
    }

    public Resultado cienciaDaOperacao(String chave) throws Exception {
        return manifestar(chave, CIENCIA, "Ciencia da Operacao", null);
    }

    public Resultado confirmacaoDaOperacao(String chave) throws Exception {
        return manifestar(chave, CONFIRMACAO, "Confirmacao da Operacao", null);
    }

    /** justificativa: obrigatória (15 a 255 caracteres) apenas para "Operação não Realizada". */
    public Resultado manifestar(String chave, String tpEvento, String descEvento, String justificativa) throws Exception {
        if (chave == null || !chave.matches("\\d{44}")) throw new Exception("Chave de acesso inválida.");
        String id = "ID" + tpEvento + chave + "01";
        String dhEvento = OffsetDateTime.now(ZoneId.of("America/Sao_Paulo"))
                .truncatedTo(ChronoUnit.SECONDS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String idLote = String.valueOf(System.currentTimeMillis() % 1_000_000_000_000_000L);

        String envEvento =
                "<envEvento xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao=\"1.00\">" +
                "<idLote>" + idLote + "</idLote>" +
                "<evento versao=\"1.00\">" +
                "<infEvento Id=\"" + id + "\">" +
                "<cOrgao>91</cOrgao>" +
                "<tpAmb>" + (producao ? "1" : "2") + "</tpAmb>" +
                "<CNPJ>" + cnpj + "</CNPJ>" +
                "<chNFe>" + chave + "</chNFe>" +
                "<dhEvento>" + dhEvento + "</dhEvento>" +
                "<tpEvento>" + tpEvento + "</tpEvento>" +
                "<nSeqEvento>1</nSeqEvento>" +
                "<verEvento>1.00</verEvento>" +
                "<detEvento versao=\"1.00\">" +
                "<descEvento>" + descEvento + "</descEvento>" +
                (!XmlUtil.vazio(justificativa)
                        ? "<xJust>" + XmlUtil.escapar(justificativa.trim()) + "</xJust>" : "") +
                "</detEvento>" +
                "</infEvento>" +
                "</evento>" +
                "</envEvento>";

        Document doc = XmlUtil.parse(envEvento);
        Element infEvento = XmlUtil.primeiro(doc, "infEvento");
        infEvento.setIdAttribute("Id", true);
        assinar((Element) infEvento.getParentNode(), id);

        String envelope =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<soap12:Envelope xmlns:soap12=\"http://www.w3.org/2003/05/soap-envelope\">" +
                "<soap12:Body>" +
                "<nfeDadosMsg xmlns=\"http://www.portalfiscal.inf.br/nfe/wsdl/NFeRecepcaoEvento4\">" +
                XmlUtil.serializar(doc.getDocumentElement()) +
                "</nfeDadosMsg>" +
                "</soap12:Body>" +
                "</soap12:Envelope>";

        String resposta = http.postSoap12(producao ? URL_PRODUCAO : URL_HOMOLOGACAO, SOAP_ACTION, envelope);
        return interpretar(resposta);
    }

    /** Assinatura XMLDSig enveloped no padrão da NF-e (C14N + RSA-SHA1), inserida dentro de <evento>. */
    private void assinar(Element evento, String id) throws Exception {
        XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");

        List<Transform> transforms = Arrays.asList(
                fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null),
                fac.newTransform(CanonicalizationMethod.INCLUSIVE, (TransformParameterSpec) null));

        Reference ref = fac.newReference("#" + id,
                fac.newDigestMethod(DigestMethod.SHA1, null), transforms, null, null);

        SignedInfo si = fac.newSignedInfo(
                fac.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                fac.newSignatureMethod(SignatureMethod.RSA_SHA1, null),
                Collections.singletonList(ref));

        KeyInfoFactory kif = fac.getKeyInfoFactory();
        X509Data x509 = kif.newX509Data(Collections.singletonList(cert.getCertificado()));
        KeyInfo ki = kif.newKeyInfo(Collections.singletonList(x509));

        XMLSignature assinatura = fac.newXMLSignature(si, ki);
        assinatura.sign(new DOMSignContext(cert.getChavePrivada(), evento));
    }

    private Resultado interpretar(String resposta) throws Exception {
        Document doc = XmlUtil.parse(resposta);
        Element retEnv = XmlUtil.primeiro(doc, "retEnvEvento");
        if (retEnv == null) throw new Exception("Resposta inesperada da SEFAZ (retEnvEvento ausente).");

        String cStatLote = XmlUtil.texto(retEnv, "cStat");
        if (!"128".equals(cStatLote)) { // 128 = lote de evento processado
            return new Resultado(false, cStatLote, XmlUtil.texto(retEnv, "xMotivo"), "");
        }

        Element infRet = XmlUtil.primeiro(XmlUtil.primeiro(retEnv, "retEvento"), "infEvento");
        String cStat = XmlUtil.texto(infRet, "cStat");
        String xMotivo = XmlUtil.texto(infRet, "xMotivo");
        // 135/136 = evento registrado; 573 = duplicidade (a nota já tinha sido manifestada)
        boolean ok = "135".equals(cStat) || "136".equals(cStat) || "573".equals(cStat);
        return new Resultado(ok, cStat, xMotivo, XmlUtil.texto(infRet, "nProt"));
    }
}
