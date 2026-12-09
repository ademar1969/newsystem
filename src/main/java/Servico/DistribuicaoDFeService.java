package servico;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * Webservice NFeDistribuicaoDFe do Ambiente Nacional.
 * Retorna os documentos em que o CNPJ do certificado é parte interessada (normalmente o destinatário).
 */
public class DistribuicaoDFeService implements ConsultaDFe {

    public static final String URL_PRODUCAO =
            "https://www1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx";
    public static final String URL_HOMOLOGACAO =
            "https://hom1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx";
    private static final String SOAP_ACTION =
            "http://www.portalfiscal.inf.br/nfe/wsdl/NFeDistribuicaoDFe/nfeDistDFeInteresse";

    private final SefazHttp http;
    private final boolean producao;
    private final String cUF;
    private final String cnpj;

    /**
     * @param cUF código IBGE da UF da SUA empresa (ex.: 35 = SP, 33 = RJ, 31 = MG, 41 = PR, 43 = RS).
     */
    public DistribuicaoDFeService(CertificadoA1Service cert, boolean producao, String cUF) throws Exception {
        this(cert, producao, cUF, null);
    }

    /**
     * @param cnpjConsulta CNPJ da loja a consultar (null = o do certificado). Pode ser uma FILIAL,
     *                     desde que tenha a mesma raiz (8 primeiros dígitos) do certificado.
     */
    public DistribuicaoDFeService(CertificadoA1Service cert, boolean producao, String cUF, String cnpjConsulta)
            throws Exception {
        String cnpjCert = cert.getCnpjTitular();
        if (cnpjCert.isEmpty()) {
            throw new Exception("Não foi possível identificar o CNPJ no certificado A1 (é um e-CNPJ?).");
        }
        String alvo = XmlUtil.vazio(cnpjConsulta) ? cnpjCert : cnpjConsulta.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        if (!CertificadoSessao.raizCnpj(alvo).equals(CertificadoSessao.raizCnpj(cnpjCert))) {
            throw new Exception("O certificado é do CNPJ " + cnpjCert + " e não pode consultar o CNPJ " + alvo
                    + " (a raiz - 8 primeiros dígitos - precisa ser a mesma).");
        }
        if (cUF == null || !cUF.trim().matches("\\d{2}")) throw new Exception("Código da UF inválido: " + cUF);
        this.http = new SefazHttp(cert);
        this.producao = producao;
        this.cUF = cUF.trim();
        this.cnpj = alvo;
    }

    public static class DocumentoDFe {
        public final String nsu;
        public final String schema;
        public final String xml;

        DocumentoDFe(String nsu, String schema, String xml) {
            this.nsu = nsu;
            this.schema = schema;
            this.xml = xml;
        }

        /** XML completo da nota com protocolo de autorização. */
        public boolean isNotaCompleta() { return schema.startsWith("procNFe"); }

        /** Apenas o resumo: é preciso manifestar para liberar o XML completo. */
        public boolean isResumoNota() { return schema.startsWith("resNFe"); }
    }

    public static class Retorno {
        public String cStat = "";
        public String xMotivo = "";
        public String ultNSU = "";
        public String maxNSU = "";
        public final List<DocumentoDFe> documentos = new ArrayList<>();

        public DocumentoDFe notaCompleta() {
            for (DocumentoDFe d : documentos) if (d.isNotaCompleta()) return d;
            return null;
        }

        /** 656 = consumo indevido: a SEFAZ bloqueia novas consultas por cerca de 1 hora. */
        public boolean consumoIndevido() { return "656".equals(cStat); }

        /** 137 = nenhum documento novo: a SEFAZ pede para esperar 1 hora antes de consultar de novo. */
        public boolean semDocumentos() { return "137".equals(cStat); }

        /** 138 = documentos localizados. */
        public boolean comDocumentos() { return "138".equals(cStat); }
    }

    @Override
    public Retorno consultarPorChave(String chave) throws Exception {
        if (chave == null || !chave.matches("\\d{44}")) throw new Exception("Chave de acesso inválida.");
        return enviar("<consChNFe><chNFe>" + chave + "</chNFe></consChNFe>");
    }

    /** Busca todos os documentos novos a partir do último NSU recebido (use "0" na primeira vez). */
    @Override
    public Retorno consultarPorNSU(String ultNSU) throws Exception {
        long n = XmlUtil.vazio(ultNSU) ? 0 : Long.parseLong(ultNSU.trim());
        return enviar("<distNSU><ultNSU>" + String.format("%015d", n) + "</ultNSU></distNSU>");
    }

    private Retorno enviar(String consulta) throws Exception {
        String distDFeInt =
                "<distDFeInt xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao=\"1.01\">" +
                "<tpAmb>" + (producao ? "1" : "2") + "</tpAmb>" +
                "<cUFAutor>" + cUF + "</cUFAutor>" +
                "<CNPJ>" + cnpj + "</CNPJ>" +
                consulta +
                "</distDFeInt>";

        String envelope =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<soap12:Envelope xmlns:soap12=\"http://www.w3.org/2003/05/soap-envelope\">" +
                "<soap12:Body>" +
                "<nfeDistDFeInteresse xmlns=\"http://www.portalfiscal.inf.br/nfe/wsdl/NFeDistribuicaoDFe\">" +
                "<nfeDadosMsg>" + distDFeInt + "</nfeDadosMsg>" +
                "</nfeDistDFeInteresse>" +
                "</soap12:Body>" +
                "</soap12:Envelope>";

        String resposta = http.postSoap12(producao ? URL_PRODUCAO : URL_HOMOLOGACAO, SOAP_ACTION, envelope);
        return interpretar(resposta);
    }

    /** Lê a resposta SOAP da SEFAZ (público para os testes). */
    public static Retorno interpretar(String resposta) throws Exception {
        Document doc = XmlUtil.parse(resposta);
        Element ret = XmlUtil.primeiro(doc, "retDistDFeInt");
        if (ret == null) {
            throw new Exception("Resposta inesperada da SEFAZ (retDistDFeInt ausente).");
        }

        Retorno r = new Retorno();
        r.cStat = XmlUtil.texto(ret, "cStat");
        r.xMotivo = XmlUtil.texto(ret, "xMotivo");
        r.ultNSU = XmlUtil.texto(ret, "ultNSU");
        r.maxNSU = XmlUtil.texto(ret, "maxNSU");

        NodeList zips = ret.getElementsByTagNameNS("*", "docZip");
        for (int i = 0; i < zips.getLength(); i++) {
            Element z = (Element) zips.item(i);
            r.documentos.add(new DocumentoDFe(
                    z.getAttribute("NSU"),
                    z.getAttribute("schema"),
                    descompactar(z.getTextContent())));
        }
        return r;
    }

    /** docZip = XML compactado em GZIP e codificado em Base64. */
    static String descompactar(String base64) throws Exception {
        byte[] gz = Base64.getMimeDecoder().decode(base64.trim());
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return new String(XmlUtil.lerTudo(in), StandardCharsets.UTF_8);
        }
    }
}
