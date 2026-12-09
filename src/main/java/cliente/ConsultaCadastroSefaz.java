package cliente;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import servico.CertificadoA1Service;
import servico.SefazHttp;
import servico.XmlUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Consulta Cadastro de Contribuintes do ICMS na SEFAZ (web service CadConsultaCadastro4, leiaute 2.00).
 *
 * Devolve a Inscricao Estadual, a situacao (habilitado / nao habilitado), o regime de apuracao
 * e o endereco que a SEFAZ da UF tem para o CNPJ, CPF ou IE informado.
 *
 * - Exige o certificado A1 do emitente (o mesmo usado na NF-e: CERT_PATH / CERT_PASSWORD).
 * - So consulta contribuintes da UF do web service: o CNPJ de SP e consultado na SEFAZ-SP.
 * - Usa sempre o ambiente de PRODUCAO (consulta nao gera nenhum documento fiscal).
 * - Nao grava nada: quem chama decide o que usar.
 */
public final class ConsultaCadastroSefaz {

    private static final String NS_WSDL = "http://www.portalfiscal.inf.br/nfe/wsdl/CadConsultaCadastro4";
    private static final String ACAO = NS_WSDL + "/consultaCadastro";

    private ConsultaCadastroSefaz() { }

    /** Um contribuinte encontrado (o CNPJ pode ter mais de uma IE na UF). */
    public static class Contribuinte {
        public String ie = "";
        public String cnpj = "";
        public String cpf = "";
        public String uf = "";
        /** 0 = nao habilitado, 1 = habilitado. */
        public String cSit = "";
        public String nome = "";
        public String fantasia = "";
        public String regime = "";
        public String cnae = "";
        public String inicioAtividade = "";
        public String dataSituacao = "";
        public String logradouro = "";
        public String numero = "";
        public String complemento = "";
        public String bairro = "";
        public String codMunicipio = "";
        public String municipio = "";
        public String cep = "";

        public boolean habilitado() { return "1".equals(cSit); }

        public String situacaoTexto() { return habilitado() ? "HABILITADO" : "0".equals(cSit) ? "NAO HABILITADO" : cSit; }

        public String enderecoComNumero() {
            String l = logradouro.trim();
            String n = numero.trim();
            return n.isEmpty() ? l : l + ", " + n;
        }
    }

    /** Resposta da SEFAZ. */
    public static class Resultado {
        public String cStat = "";
        public String xMotivo = "";
        public final List<Contribuinte> contribuintes = new ArrayList<>();

        /** 111 = uma ocorrencia, 112 = varias ocorrencias. */
        public boolean encontrou() { return ("111".equals(cStat) || "112".equals(cStat)) && !contribuintes.isEmpty(); }

        /** O habilitado, se houver; senao o primeiro. */
        public Contribuinte principal() {
            for (Contribuinte c : contribuintes) if (c.habilitado()) return c;
            return contribuintes.isEmpty() ? null : contribuintes.get(0);
        }
    }

    /**
     * Endereco do web service de consulta cadastro da UF (producao), ou "" se a UF nao estiver configurada.
     * SP conferido no Portal da Fazenda SP. Demais UFs: confira no portal da SEFAZ da UF se mudar.
     */
    public static String url(String uf) {
        String u = uf == null ? "" : uf.trim().toUpperCase();
        switch (u) {
            case "SP": return "https://nfe.fazenda.sp.gov.br/ws/cadconsultacadastro4.asmx";
            case "RS": return "https://cad.sefazrs.rs.gov.br/ws/cadconsultacadastro/cadconsultacadastro4.asmx";
            // UFs atendidas pela SVRS (Sefaz Virtual do RS)
            case "AC": case "PB": case "RN": case "SC":
                return "https://cad.svrs.rs.gov.br/ws/cadconsultacadastro/cadconsultacadastro4.asmx";
            default: return "";
        }
    }

    public static boolean ufAtendida(String uf) { return !url(uf).isEmpty(); }

    /**
     * Consulta pelo documento.
     * @param uf        UF do contribuinte (ex.: SP)
     * @param documento CNPJ (14), CPF (11) ou IE (qualquer outro tamanho); pontuacao e ignorada
     */
    public static Resultado consultar(String uf, String documento, CertificadoA1Service cert) throws Exception {
        String u = uf == null ? "" : uf.trim().toUpperCase();
        String url = url(u);
        if (url.isEmpty()) {
            throw new IllegalStateException("Consulta cadastro na SEFAZ nao configurada para a UF " + (u.isEmpty() ? "(vazia)" : u)
                    + ". Use o botao Sintegra para conferir a Inscricao Estadual.");
        }
        String d = documento == null ? "" : documento.replaceAll("[^0-9]", "");
        if (d.isEmpty()) throw new IllegalArgumentException("Informe o CNPJ, CPF ou IE para consultar na SEFAZ.");
        String tag = d.length() == 14 ? "CNPJ" : d.length() == 11 ? "CPF" : "IE";

        String consCad = "<ConsCad xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao=\"2.00\"><infCons>"
                + "<xServ>CONS-CAD</xServ><UF>" + u + "</UF><" + tag + ">" + d + "</" + tag + ">"
                + "</infCons></ConsCad>";
        String envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<soap12:Envelope xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                + "xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" xmlns:soap12=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap12:Body><nfeDadosMsg xmlns=\"" + NS_WSDL + "\">" + consCad + "</nfeDadosMsg></soap12:Body>"
                + "</soap12:Envelope>";

        String resposta = new SefazHttp(cert).postSoap12(url, ACAO, envelope);
        return ler(resposta);
    }

    static Resultado ler(String xml) throws Exception {
        Document doc = XmlUtil.parse(xml);
        Resultado r = new Resultado();
        Element infCons = XmlUtil.primeiro(doc, "infCons");
        Element base = infCons != null ? infCons : XmlUtil.primeiro(doc, "retConsCad");
        r.cStat = XmlUtil.texto(base != null ? base : doc, "cStat");
        r.xMotivo = XmlUtil.texto(base != null ? base : doc, "xMotivo");
        if (r.cStat.isEmpty()) {
            String fault = XmlUtil.texto(doc, "Text");
            throw new Exception("Resposta inesperada da SEFAZ" + (fault.isEmpty() ? "." : ": " + fault));
        }
        NodeList nl = doc.getElementsByTagNameNS("*", "infCad");
        for (int i = 0; i < nl.getLength(); i++) {
            Element e = (Element) nl.item(i);
            Contribuinte c = new Contribuinte();
            c.ie = XmlUtil.texto(e, "IE");
            c.cnpj = XmlUtil.texto(e, "CNPJ");
            c.cpf = XmlUtil.texto(e, "CPF");
            c.uf = XmlUtil.texto(e, "UF");
            c.cSit = XmlUtil.texto(e, "cSit");
            c.nome = XmlUtil.texto(e, "xNome");
            c.fantasia = XmlUtil.texto(e, "xFant");
            c.regime = XmlUtil.texto(e, "xRegApur");
            c.cnae = XmlUtil.texto(e, "CNAE");
            c.inicioAtividade = XmlUtil.texto(e, "dIniAtiv");
            c.dataSituacao = XmlUtil.texto(e, "dUltSit");
            Element end = XmlUtil.primeiro(e, "ender");
            if (end != null) {
                c.logradouro = XmlUtil.texto(end, "xLgr");
                c.numero = XmlUtil.texto(end, "nro");
                c.complemento = XmlUtil.texto(end, "xCpl");
                c.bairro = XmlUtil.texto(end, "xBairro");
                c.codMunicipio = XmlUtil.texto(end, "cMun");
                c.municipio = XmlUtil.texto(end, "xMun");
                c.cep = XmlUtil.texto(end, "CEP");
            }
            r.contribuintes.add(c);
        }
        return r;
    }
}
