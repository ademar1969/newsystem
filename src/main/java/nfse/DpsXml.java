package nfse;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * Monta o XML da DPS (Declaracao de Prestacao de Servico) da NFS-e Nacional e o pedido de
 * cancelamento (pedRegEvento e101101). Dois leiautes:
 *  - V101: producao (XSD 1.01): cServ = cTribNac, cTribMun?, xDescServ, cNBS?
 *  - PRODREST: producao restrita desde 20/10/2026: finNFSe dentro de infDPS e cServ = cTribNac, cTribMun?, cNBS?, xDescServ
 */
public final class DpsXml {

    public static final String NS = "http://www.sped.fazenda.gov.br/nfse";
    public static final String VERSAO = "1.01";

    public enum Leiaute { V101, PRODREST }

    private DpsXml() { }

    /** Dados do prestador (emitente). */
    public static class Prestador {
        public String cnpj = "";
        public String im = "";
        public String fone = "";
        public String email = "";
    }

    /** Tomador (null / sem documento = nao identificado). */
    public static class Tomador {
        public String documento = "";
        public String im = "";
        public String nome = "";
        public String codMunicipio = "";
        public String cep = "";
        public String logradouro = "";
        public String numero = "";
        public String complemento = "";
        public String bairro = "";
        public String fone = "";
        public String email = "";
    }

    /** Servico (um codigo de tributacao por DPS). */
    public static class Servico {
        public String cTribNac = "";
        public String cTribMun = "";
        public String cNbs = "";
        public String descricao = "";
        public String localPrestacao = "";
        public BigDecimal valor = BigDecimal.ZERO;
        public BigDecimal descontoIncondicionado = BigDecimal.ZERO;
    }

    public static String idDps(String codMun, String cnpjCpf, String serie, long numero) {
        String doc = so(cnpjCpf);
        String tipo = doc.length() == 11 ? "1" : "2";
        return "DPS" + codMun + tipo + zeros(doc, 14) + zeros(so(serie), 5) + zeros(String.valueOf(numero), 15);
    }

    public static String dataHora(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX");
        f.setTimeZone(TimeZone.getTimeZone("GMT-03:00"));
        return f.format(d);
    }

    private static String data(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
        f.setTimeZone(TimeZone.getTimeZone("GMT-03:00"));
        return f.format(d);
    }

    /** XML da DPS (sem assinatura). */
    public static String dps(Leiaute leiaute, ConfigNfse cf, Prestador p, Tomador t, Servico s, String serie, long numero,
                             Date dhEmi, String verAplic) {
        StringBuilder x = new StringBuilder(4000);
        x.append("<DPS xmlns=\"").append(NS).append("\" versao=\"").append(VERSAO).append("\">");
        x.append("<infDPS Id=\"").append(idDps(cf.codMunicipio, p.cnpj, serie, numero)).append("\">");
        tag(x, "tpAmb", cf.ambiente);
        tag(x, "dhEmi", dataHora(dhEmi));
        tag(x, "verAplic", corta(verAplic, 20));
        tag(x, "serie", so(serie));
        tag(x, "nDPS", String.valueOf(numero));
        tag(x, "dCompet", data(dhEmi));
        tag(x, "tpEmit", "1");
        if (leiaute == Leiaute.PRODREST) tag(x, "finNFSe", "0");
        tag(x, "cLocEmi", cf.codMunicipio);

        // ---- prestador
        x.append("<prest>");
        String doc = so(p.cnpj);
        tag(x, doc.length() == 11 ? "CPF" : "CNPJ", doc);
        opc(x, "IM", limpo(p.im, 15));
        opc(x, "fone", fone(p.fone));
        opc(x, "email", email(p.email));
        x.append("<regTrib>");
        tag(x, "opSimpNac", cf.opSimpNac);
        if ("3".equals(cf.opSimpNac)) opc(x, "regApTribSN", cf.regApTribSN);
        tag(x, "regEspTrib", "0");
        x.append("</regTrib></prest>");

        // ---- tomador
        if (t != null && !so(t.documento).isEmpty()) {
            x.append("<toma>");
            String td = so(t.documento);
            tag(x, td.length() == 11 ? "CPF" : "CNPJ", td);
            opc(x, "IM", limpo(t.im, 15));
            tag(x, "xNome", corta(limpo(t.nome, 300), 300));
            String cMun = so(t.codMunicipio), cep = so(t.cep);
            if (cMun.length() == 7 && cep.length() == 8 && !limpo(t.logradouro, 255).isEmpty()) {
                x.append("<end><endNac>");
                tag(x, "cMun", cMun);
                tag(x, "CEP", cep);
                x.append("</endNac>");
                tag(x, "xLgr", limpo(t.logradouro, 255));
                tag(x, "nro", limpo(t.numero, 60).isEmpty() ? "S/N" : limpo(t.numero, 60));
                opc(x, "xCpl", limpo(t.complemento, 156));
                tag(x, "xBairro", limpo(t.bairro, 60).isEmpty() ? "NAO INFORMADO" : limpo(t.bairro, 60));
                x.append("</end>");
            }
            opc(x, "fone", fone(t.fone));
            opc(x, "email", email(t.email));
            x.append("</toma>");
        }

        // ---- servico
        x.append("<serv><locPrest>");
        tag(x, "cLocPrestacao", s.localPrestacao.isEmpty() ? cf.codMunicipio : s.localPrestacao);
        x.append("</locPrest><cServ>");
        tag(x, "cTribNac", so(s.cTribNac));
        opc(x, "cTribMun", so(s.cTribMun));
        String desc = limpo(s.descricao, 2000);
        if (leiaute == Leiaute.PRODREST) {
            opc(x, "cNBS", so(s.cNbs));
            tag(x, "xDescServ", desc);
        } else {
            tag(x, "xDescServ", desc);
            opc(x, "cNBS", so(s.cNbs));
        }
        x.append("</cServ></serv>");

        // ---- valores (Simples Nacional: ISS e federais apurados no DAS)
        x.append("<valores><vServPrest>");
        tag(x, "vServ", dec(s.valor));
        x.append("</vServPrest>");
        if (s.descontoIncondicionado != null && s.descontoIncondicionado.signum() > 0) {
            x.append("<vDescCondIncond>");
            tag(x, "vDescIncond", dec(s.descontoIncondicionado));
            x.append("</vDescCondIncond>");
        }
        x.append("<trib><tribMun>");
        tag(x, "tribISSQN", "1");
        tag(x, "tpRetISSQN", "1");
        x.append("</tribMun><tribFed><piscofins>");
        tag(x, "CST", "08");
        x.append("</piscofins></tribFed><totTrib>");
        if ("1".equals(cf.opSimpNac)) {
            // nao optante: indTotTrib e pTotTribSN sao proibidos (E0713) -> percentuais aproximados (Lei 12.741)
            BigDecimal pt = cf.pTotTribSN == null ? BigDecimal.ZERO : cf.pTotTribSN;
            x.append("<pTotTrib>");
            tag(x, "pTotTribFed", dec(pt));
            tag(x, "pTotTribEst", "0.00");
            tag(x, "pTotTribMun", "0.00");
            x.append("</pTotTrib>");
        } else {
            tag(x, "pTotTribSN", dec(cf.pTotTribSN == null ? BigDecimal.ZERO : cf.pTotTribSN));
        }
        x.append("</totTrib></trib></valores>");
        x.append("</infDPS></DPS>");
        return x.toString();
    }

    /**
     * Pedido de cancelamento (evento 101101). cMotivo: 1 = erro na emissao, 2 = servico nao prestado, 9 = outros.
     */
    public static String cancelamento(String ambiente, String cnpjAutor, String chave, String cMotivo, String motivo,
                                      Date dhEvento, String verAplic) {
        StringBuilder x = new StringBuilder(800);
        x.append("<pedRegEvento xmlns=\"").append(NS).append("\" versao=\"").append(VERSAO).append("\">");
        x.append("<infPedReg Id=\"PRE").append(chave).append("101101\">");
        tag(x, "tpAmb", ambiente);
        tag(x, "verAplic", corta(verAplic, 20));
        tag(x, "dhEvento", dataHora(dhEvento));
        String doc = so(cnpjAutor);
        tag(x, doc.length() == 11 ? "CPFAutor" : "CNPJAutor", doc);
        tag(x, "chNFSe", chave);
        x.append("<e101101>");
        tag(x, "xDesc", "Cancelamento de NFS-e");
        tag(x, "cMotivo", cMotivo);
        tag(x, "xMotivo", limpo(motivo, 255));
        x.append("</e101101></infPedReg></pedRegEvento>");
        return x.toString();
    }

    // ------------------------------------------------------------------ utilitarios

    /** Divide o desconto total proporcionalmente aos valores (o ultimo leva a diferenca). */
    public static List<BigDecimal> ratear(BigDecimal total, List<BigDecimal> bases) {
        List<BigDecimal> r = new ArrayList<>();
        BigDecimal soma = BigDecimal.ZERO;
        for (BigDecimal b : bases) soma = soma.add(b);
        BigDecimal usado = BigDecimal.ZERO;
        for (int i = 0; i < bases.size(); i++) {
            BigDecimal v;
            if (soma.signum() == 0 || total.signum() == 0) v = BigDecimal.ZERO;
            else if (i == bases.size() - 1) v = total.subtract(usado);
            else v = total.multiply(bases.get(i)).divide(soma, 2, RoundingMode.HALF_UP);
            usado = usado.add(v);
            r.add(v);
        }
        return r;
    }

    private static void tag(StringBuilder x, String nome, String valor) {
        x.append('<').append(nome).append('>').append(esc(valor)).append("</").append(nome).append('>');
    }

    private static void opc(StringBuilder x, String nome, String valor) {
        if (valor != null && !valor.isEmpty()) tag(x, nome, valor);
    }

    static String dec(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    static String so(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }

    private static String zeros(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = s.length(); i < n; i++) b.append('0');
        return b.append(s).toString();
    }

    private static String fone(String f) {
        String d = so(f);
        return d.length() >= 6 && d.length() <= 20 ? d : "";
    }

    private static String email(String e) {
        String t = e == null ? "" : e.trim();
        return t.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") && t.length() <= 80 ? t : "";
    }

    /** Sem quebras / caracteres de controle e sem espacos repetidos (a Sefin rejeita). */
    static String limpo(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        return corta(t, max);
    }

    private static String corta(String s, int n) {
        return s.length() > n ? s.substring(0, n).trim() : s;
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                case '\'': b.append("&#39;"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }
}
