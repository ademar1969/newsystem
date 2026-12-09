package manufatura.compra;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Copiado do VendasNFe (1.34.0 - Manufatura: entrada de insumo por XML, PDF ou cupom).
 *
 *
 * Le os documentos da NF-e recebida:
 *   procNFe / NFe  - nota completa (cabecalho + itens)
 *   resNFe         - resumo da Distribuicao DF-e (so cabecalho)
 *   resEvento / procEventoNFe - eventos (ex.: cancelamento 110111 feito pelo fornecedor)
 */
public final class LeitorNFe {

    /** Evento lido da Distribuicao DF-e. */
    public static class Evento {
        public String chave = "", tipo = "", descricao = "", protocolo = "";
        public boolean cancelamento() { return "110111".equals(tipo) || "110112".equals(tipo); }
    }

    private LeitorNFe() { }

    public static Document ler(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setExpandEntityReferences(false);
        String x = xml.startsWith("﻿") ? xml.substring(1) : xml;
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(x.getBytes(StandardCharsets.UTF_8)));
    }

    /** procNFe ou NFe completa. */
    public static NotaEntrada nota(String xml) throws Exception {
        Document d = ler(xml);
        Element inf = primeiro(d.getDocumentElement(), "infNFe");
        if (inf == null) throw new Exception("O arquivo não é uma NF-e (falta infNFe).");
        NotaEntrada n = new NotaEntrada();
        n.chave = inf.getAttribute("Id").replaceAll("\\D", "");
        Element ide = primeiro(inf, "ide");
        Element emit = primeiro(inf, "emit");
        Element dest = primeiro(inf, "dest");
        n.numero = inteiro(texto(ide, "nNF"));
        n.serie = inteiro(texto(ide, "serie"));
        n.tipoNf = texto(ide, "tpNF");
        n.naturezaOperacao = texto(ide, "natOp");
        String dh = texto(ide, "dhEmi");
        if (dh.isEmpty()) dh = texto(ide, "dEmi");
        n.dataEmissao = data(dh);
        n.cnpjEmitente = texto(emit, "CNPJ");
        if (n.cnpjEmitente.isEmpty()) n.cnpjEmitente = texto(emit, "CPF");
        n.nomeEmitente = texto(emit, "xNome");
        n.ieEmitente = texto(emit, "IE");
        n.ufEmitente = texto(primeiro(emit, "enderEmit"), "UF");
        if (dest != null) {
            n.cnpjDestinatario = texto(dest, "CNPJ");
            if (n.cnpjDestinatario.isEmpty()) n.cnpjDestinatario = texto(dest, "CPF");
        }
        n.valor = numero(texto(primeiro(primeiro(inf, "total"), "ICMSTot"), "vNF"));
        Element prot = primeiro(d.getDocumentElement(), "infProt");
        if (prot != null) {
            String cStat = texto(prot, "cStat");
            if ("110".equals(cStat) || "301".equals(cStat) || "302".equals(cStat) || "303".equals(cStat)) n.situacaoNfe = NotaEntrada.DENEGADA;
            if (n.chave.isEmpty()) n.chave = texto(prot, "chNFe");
        }

        NodeList dets = inf.getElementsByTagNameNS("*", "det");
        for (int i = 0; i < dets.getLength(); i++) {
            Element det = (Element) dets.item(i);
            Element prod = primeiro(det, "prod");
            if (prod == null) continue;
            NotaEntrada.Item it = new NotaEntrada.Item();
            it.numero = inteiro(det.getAttribute("nItem"));
            if (it.numero == 0) it.numero = i + 1;
            it.codigo = texto(prod, "cProd");
            it.ean = texto(prod, "cEAN");
            if (!it.temEan()) {
                String trib = texto(prod, "cEANTrib");
                if (trib.matches("\\d{8,14}")) it.ean = trib;
            }
            it.descricao = texto(prod, "xProd");
            it.ncm = texto(prod, "NCM");
            it.cest = texto(prod, "CEST");
            it.cfop = texto(prod, "CFOP");
            it.unidade = texto(prod, "uCom");
            it.quantidade = numero(texto(prod, "qCom"));
            it.valorUnitario = numero(texto(prod, "vUnCom"));
            it.valorTotal = numero(texto(prod, "vProd"));
            Element imposto = primeiro(det, "imposto");
            String orig = texto(primeiro(imposto, "ICMS"), "orig");
            it.origem = orig.matches("\\d") ? Integer.parseInt(orig) : 0;
            BigDecimal custo = it.valorTotal
                    .subtract(numero(texto(prod, "vDesc")))
                    .add(numero(texto(prod, "vFrete")))
                    .add(numero(texto(prod, "vSeg")))
                    .add(numero(texto(prod, "vOutro")))
                    .add(numero(texto(primeiro(imposto, "IPI"), "vIPI")))
                    .add(numero(texto(primeiro(imposto, "ICMS"), "vICMSST")));
            it.valorCusto = custo.signum() < 0 ? BigDecimal.ZERO : custo;
            n.itens.add(it);
        }
        n.duplicatas.addAll(duplicatas(inf));
        if (n.chave.length() != 44) throw new Exception("Chave de acesso não encontrada no XML.");
        return n;
    }

    /** Duplicatas (cobr/dup: nDup, dVenc, vDup) do XML da NF-e. Lista vazia se a nota nao tem cobranca. */
    public static List<NotaEntrada.Duplicata> duplicatas(String xml) throws Exception {
        if (xml == null || xml.trim().isEmpty()) return new ArrayList<>();
        Element inf = primeiro(ler(xml).getDocumentElement(), "infNFe");
        return inf == null ? new ArrayList<>() : duplicatas(inf);
    }

    private static List<NotaEntrada.Duplicata> duplicatas(Element inf) {
        List<NotaEntrada.Duplicata> l = new ArrayList<>();
        Element cobr = primeiro(inf, "cobr");
        if (cobr == null) return l;
        NodeList dups = cobr.getElementsByTagNameNS("*", "dup");
        for (int i = 0; i < dups.getLength(); i++) {
            Element e = (Element) dups.item(i);
            NotaEntrada.Duplicata d = new NotaEntrada.Duplicata();
            d.numero = texto(e, "nDup");
            d.vencimento = data(texto(e, "dVenc"));
            d.valor = numero(texto(e, "vDup"));
            if (d.valor.signum() > 0) l.add(d);
        }
        return l;
    }

    /** Forma de pagamento da nota (pag/detPag/tPag) em texto do financeiro: 15 = BOLETO, 17 = PIX... */
    public static String formaPagamento(String xml) {
        try {
            Element inf = primeiro(ler(xml).getDocumentElement(), "infNFe");
            String t = texto(primeiro(primeiro(inf, "pag"), "detPag"), "tPag");
            switch (t) {
                case "01": return "DINHEIRO";
                case "02": return "CHEQUE";
                case "03": return "CARTAO CREDITO";
                case "04": return "CARTAO DEBITO";
                case "05": return "CREDIARIO";
                case "15": return "BOLETO";
                case "16": return "TRANSFERENCIA";
                case "17": return "PIX";
                case "18": return "TRANSFERENCIA";
                default: return "BOLETO";
            }
        } catch (Exception e) {
            return "BOLETO";
        }
    }

    /** resNFe (resumo da Distribuicao DF-e). */
    public static NotaEntrada resumo(String xml) throws Exception {
        Element r = ler(xml).getDocumentElement();
        NotaEntrada n = new NotaEntrada();
        n.chave = texto(r, "chNFe");
        n.cnpjEmitente = texto(r, "CNPJ");
        if (n.cnpjEmitente.isEmpty()) n.cnpjEmitente = texto(r, "CPF");
        n.nomeEmitente = texto(r, "xNome");
        n.ieEmitente = texto(r, "IE");
        n.dataEmissao = data(texto(r, "dhEmi"));
        n.tipoNf = texto(r, "tpNF");
        n.valor = numero(texto(r, "vNF"));
        String sit = texto(r, "cSitNFe");
        n.situacaoNfe = "3".equals(sit) ? NotaEntrada.CANCELADA : "2".equals(sit) ? NotaEntrada.DENEGADA : NotaEntrada.AUTORIZADA;
        if (n.chave.length() == 44) {
            n.serie = inteiro(n.chave.substring(22, 25));
            n.numero = inteiro(n.chave.substring(25, 34));
            if (n.ufEmitente.isEmpty()) n.ufEmitente = "";
        }
        n.status = NotaEntrada.RESUMO;
        return n;
    }

    /** resEvento ou procEventoNFe. */
    public static Evento evento(String xml) throws Exception {
        Element r = ler(xml).getDocumentElement();
        Evento e = new Evento();
        e.chave = texto(r, "chNFe");
        e.tipo = texto(r, "tpEvento");
        e.descricao = texto(r, "xEvento");
        if (e.descricao.isEmpty()) e.descricao = texto(r, "descEvento");
        e.protocolo = texto(r, "nProt");
        return e;
    }

    // =====================================================================
    static Element primeiro(Element raiz, String nome) {
        if (raiz == null) return null;
        NodeList nl = raiz.getElementsByTagNameNS("*", nome);
        return nl.getLength() == 0 ? null : (Element) nl.item(0);
    }

    static String texto(Element raiz, String nome) {
        if (raiz == null) return "";
        NodeList nl = raiz.getElementsByTagNameNS("*", nome);
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            return n.getTextContent() == null ? "" : n.getTextContent().trim();
        }
        return "";
    }

    static BigDecimal numero(String s) {
        if (s == null || s.trim().isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(s.trim()); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    static int inteiro(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (Exception e) { return 0; }
    }

    static Date data(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return Date.from(OffsetDateTime.parse(s).toInstant());
        } catch (Exception e) {
            try { return new java.text.SimpleDateFormat("yyyy-MM-dd").parse(s.substring(0, 10)); } catch (Exception x) { return null; }
        }
    }
}
