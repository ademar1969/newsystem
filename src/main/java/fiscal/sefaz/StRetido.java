package fiscal.sefaz;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;

/**
 * ICMS-ST retido anteriormente nos itens CST 60 / CSOSN 500 (CFOP 5405 / 6404).
 *
 * Rejeicao 938: NF-e modelo 55 com indFinal = 0 (cliente contribuinte) exige vBCSTRet, pST,
 * vICMSSubstituto e vICMSSTRet. Os valores saem da ULTIMA NOTA DE ENTRADA do produto
 * (notas_entrada_itens.ID_PRODUTO = produtos.controle), lendo o XML da compra em
 * sefaz_dfe.xml_completo ou na pasta xmls_baixados\CHAVE.xml, proporcionais a quantidade vendida:
 *   - fornecedor substituto (CST 10/30/70, CSOSN 201/202/203): vBCST, pICMSST+pFCPST, vICMS, vICMSST e FCP-ST;
 *   - fornecedor substituido (CST 60 / CSOSN 500): repassa vBCSTRet, pST, vICMSSubstituto, vICMSSTRet e FCP.
 * Sem nota de entrada com ST, o NfeXml manda os campos zerados (a SEFAZ exige o grupo).
 */
public final class StRetido {

    private static final File PASTA_XML = new File("xmls_baixados");

    /** Valores por unidade de estoque (ja dividido pelo fator da entrada). */
    static class PorUnidade {
        BigDecimal bc = BigDecimal.ZERO, pST = BigDecimal.ZERO, substituto = BigDecimal.ZERO, st = BigDecimal.ZERO;
        BigDecimal fcpBc = BigDecimal.ZERO, pFcp = BigDecimal.ZERO, fcp = BigDecimal.ZERO;
    }

    private StRetido() { }

    /** Preenche os campos de ST retido dos itens CST 60 / CSOSN 500 de uma NF-e (modelo 55). Nunca lanca erro. */
    public static void preencher(NotaFiscal n) {
        if (n == null || n.isNfce()) return;
        Map<Integer, PorUnidade> cache = new HashMap<>();
        Connection c = null;
        try {
            for (NotaFiscal.Item it : n.itens) {
                String cst = it.cstIcms == null ? "" : it.cstIcms.replaceAll("\\D", "");
                if (!"60".equals(cst) && !"500".equals(cst)) continue;
                if (it.vICMSSTRet != null) continue;              // ja informado por quem montou a nota
                int id = it.idProduto > 0 ? it.idProduto : numero(it.codigo);
                if (id <= 0) continue;
                if (!cache.containsKey(id)) {
                    if (c == null) c = util.Conexao.getConexao();
                    cache.put(id, c == null ? null : buscar(c, id));
                }
                PorUnidade u = cache.get(id);
                if (u == null) continue;
                BigDecimal q = it.quantidade == null ? BigDecimal.ZERO : it.quantidade;
                it.vBCSTRet = u.bc.multiply(q).setScale(2, RoundingMode.HALF_UP);
                it.pST = u.pST;
                it.vICMSSubstituto = u.substituto.multiply(q).setScale(2, RoundingMode.HALF_UP);
                it.vICMSSTRet = u.st.multiply(q).setScale(2, RoundingMode.HALF_UP);
                if (u.fcp.signum() > 0) {
                    it.vBCFCPSTRet = u.fcpBc.multiply(q).setScale(2, RoundingMode.HALF_UP);
                    it.pFCPSTRet = u.pFcp;
                    it.vFCPSTRet = u.fcp.multiply(q).setScale(2, RoundingMode.HALF_UP);
                }
            }
        } catch (Exception e) {
            System.err.println("[StRetido] nao foi possivel ler as notas de entrada: " + e.getMessage());
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignore) { }
        }
    }

    private static PorUnidade buscar(Connection c, int idProduto) throws Exception {
        String sql = "SELECT n.CHAVE, i.N_ITEM, i.QUANTIDADE, i.FATOR FROM notas_entrada_itens i"
                + " JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA"
                + " WHERE i.ID_PRODUTO = ? AND n.CHAVE IS NOT NULL AND LENGTH(n.CHAVE) = 44"
                + " ORDER BY n.DATA_EMISSAO DESC, n.ID_NOTA_ENTRADA DESC LIMIT 10";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idProduto);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String chave = rs.getString(1);
                    try {
                        PorUnidade u = doItem(xmlDaNota(c, chave), rs.getInt(2), rs.getBigDecimal(3), rs.getBigDecimal(4));
                        if (u != null) return u;
                    } catch (Exception xmlRuim) {
                        // tenta a compra anterior
                    }
                }
            }
        }
        return null;
    }

    private static String xmlDaNota(Connection c, String chave) {
        try (PreparedStatement ps = c.prepareStatement("SELECT xml_completo FROM sefaz_dfe WHERE chave = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String x = rs.getString(1);
                    if (x != null && x.contains("<det")) return x;
                }
            }
        } catch (Exception semTabela) {
            // banco sem o modulo de notas da SEFAZ
        }
        File f = new File(PASTA_XML, chave + ".xml");
        try {
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception ignore) { }
        return null;
    }

    /** Le o grupo ICMS do item nItem do XML da compra. Null se o item nao tem ST. */
    static PorUnidade doItem(String xml, int nItem, BigDecimal qtd, BigDecimal fator) throws Exception {
        if (xml == null || xml.trim().isEmpty() || qtd == null || qtd.signum() <= 0) return null;
        if (fator == null || fator.signum() <= 0) fator = BigDecimal.ONE;
        BigDecimal unidades = qtd.multiply(fator);

        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setExpandEntityReferences(false);
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignore) { }
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.trim().getBytes(StandardCharsets.UTF_8)));

        NodeList dets = doc.getElementsByTagNameNS("*", "det");
        Element det = null;
        for (int i = 0; i < dets.getLength(); i++) {
            Element d = (Element) dets.item(i);
            if (String.valueOf(nItem).equals(d.getAttribute("nItem"))) { det = d; break; }
        }
        if (det == null) return null;
        Element icms = filho(filho(det, "imposto"), "ICMS");
        Element g = null;
        if (icms != null) {
            for (Node x = icms.getFirstChild(); x != null; x = x.getNextSibling()) {
                if (x instanceof Element) { g = (Element) x; break; }
            }
        }
        if (g == null) return null;

        BigDecimal bc, p, subst, st, fcpBc, pFcp, fcp;
        if (num(g, "vBCSTRet").signum() > 0 || num(g, "vICMSSTRet").signum() > 0) {
            bc = num(g, "vBCSTRet");
            p = num(g, "pST");
            subst = num(g, "vICMSSubstituto");
            st = num(g, "vICMSSTRet");
            fcpBc = num(g, "vBCFCPSTRet");
            pFcp = num(g, "pFCPSTRet");
            fcp = num(g, "vFCPSTRet");
        } else if (num(g, "vBCST").signum() > 0 || num(g, "vICMSST").signum() > 0) {
            // pST = aliquota suportada pelo consumidor final (ICMS-ST + FCP-ST)
            bc = num(g, "vBCST");
            p = num(g, "pICMSST").add(num(g, "pFCPST"));
            subst = num(g, "vICMS");
            st = num(g, "vICMSST");
            fcp = num(g, "vFCPST");
            pFcp = num(g, "pFCPST");
            fcpBc = num(g, "vBCFCPST");
            if (fcpBc.signum() == 0 && fcp.signum() > 0) fcpBc = bc;
        } else {
            return null;
        }
        PorUnidade u = new PorUnidade();
        u.bc = bc.divide(unidades, 10, RoundingMode.HALF_UP);
        u.pST = p.setScale(4, RoundingMode.HALF_UP);
        u.substituto = subst.divide(unidades, 10, RoundingMode.HALF_UP);
        u.st = st.divide(unidades, 10, RoundingMode.HALF_UP);
        if (fcp.signum() > 0) {
            u.fcpBc = fcpBc.divide(unidades, 10, RoundingMode.HALF_UP);
            u.pFcp = pFcp.setScale(4, RoundingMode.HALF_UP);
            u.fcp = fcp.divide(unidades, 10, RoundingMode.HALF_UP);
        }
        return u;
    }

    private static Element filho(Element e, String nome) {
        if (e == null) return null;
        NodeList l = e.getElementsByTagNameNS("*", nome);
        return l.getLength() == 0 ? null : (Element) l.item(0);
    }

    private static BigDecimal num(Element g, String tag) {
        NodeList l = g.getElementsByTagNameNS("*", tag);
        if (l.getLength() == 0) return BigDecimal.ZERO;
        try { return new BigDecimal(l.item(0).getTextContent().trim()); } catch (Exception e) { return BigDecimal.ZERO; }
    }

    private static int numero(String s) {
        if (s == null || !s.trim().matches("\\d{1,9}")) return 0;
        return Integer.parseInt(s.trim());
    }
}
