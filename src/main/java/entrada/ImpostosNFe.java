package entrada;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Detalhes fiscais da NF-e que nao cabem no NotaEntrada: calculo do imposto (totais),
 * impostos de cada item, dados completos do emitente, informacoes adicionais e duplicatas.
 * Lido do mesmo XML, separado do LeitorXmlNFe para nao alterar as classes existentes.
 */
public class ImpostosNFe {

    /** Impostos de um item (det). */
    public static class Item {
        public int nItem;
        public String origem = "";     // 0 nacional, 1/2/3/8 importado...
        public String cst = "";        // CST (regime normal) ou CSOSN (Simples)
        public boolean csosn;          // true quando o fornecedor e do Simples
        public BigDecimal vBC = BigDecimal.ZERO, pICMS = BigDecimal.ZERO, vICMS = BigDecimal.ZERO;
        public BigDecimal vBCST = BigDecimal.ZERO, pMVAST = BigDecimal.ZERO, pICMSST = BigDecimal.ZERO,
                vICMSST = BigDecimal.ZERO, vFCPST = BigDecimal.ZERO;
        public BigDecimal pIPI = BigDecimal.ZERO, vIPI = BigDecimal.ZERO;
        public BigDecimal vPIS = BigDecimal.ZERO, vCOFINS = BigDecimal.ZERO, vTotTrib = BigDecimal.ZERO;

        public String descricaoCst() {
            return cst.isEmpty() ? "" : origem + cst + (csosn ? " (CSOSN)" : "");
        }
    }

    /** Duplicata (parcela a pagar). */
    public static class Duplicata {
        public String numero = "", vencimento = "";
        public BigDecimal valor = BigDecimal.ZERO;
    }

    // Totais (grupo ICMSTot) - mesmos campos do quadro "Calculo do imposto" do DANFE
    public BigDecimal vBC = BigDecimal.ZERO, vICMS = BigDecimal.ZERO, vICMSDeson = BigDecimal.ZERO;
    public BigDecimal vBCST = BigDecimal.ZERO, vST = BigDecimal.ZERO, vFCPST = BigDecimal.ZERO;
    public BigDecimal vProd = BigDecimal.ZERO, vFrete = BigDecimal.ZERO, vSeg = BigDecimal.ZERO,
            vDesc = BigDecimal.ZERO, vOutro = BigDecimal.ZERO, vII = BigDecimal.ZERO;
    public BigDecimal vIPI = BigDecimal.ZERO, vIPIDevol = BigDecimal.ZERO;
    public BigDecimal vPIS = BigDecimal.ZERO, vCOFINS = BigDecimal.ZERO, vTotTrib = BigDecimal.ZERO;
    public BigDecimal vNF = BigDecimal.ZERO;

    public final Map<Integer, Item> itens = new HashMap<>();
    public final List<Duplicata> duplicatas = new ArrayList<>();
    public final DadosFornecedor emitente = new DadosFornecedor();
    public String infCpl = "", infAdFisco = "", naturezaOperacao = "";

    /** Soma que deve dar o total da nota (regra da SEFAZ). */
    public BigDecimal totalCalculado() {
        return vProd.subtract(vDesc).subtract(vICMSDeson).add(vST).add(vFCPST).add(vFrete).add(vSeg)
                .add(vOutro).add(vII).add(vIPI).add(vIPIDevol);
    }

    public static ImpostosNFe ler(File arquivo) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        f.setExpandEntityReferences(false);
        Document doc = f.newDocumentBuilder().parse(arquivo);

        Element inf = primeiro(doc.getDocumentElement(), "infNFe");
        if (inf == null) throw new Exception("XML sem infNFe.");
        ImpostosNFe r = new ImpostosNFe();
        r.naturezaOperacao = texto(primeiro(inf, "ide"), "natOp");

        // Emitente
        Element emit = primeiro(inf, "emit");
        DadosFornecedor e = r.emitente;
        e.cnpj = texto(emit, "CNPJ");
        if (e.cnpj.isEmpty()) e.cnpj = texto(emit, "CPF");
        e.razaoSocial = texto(emit, "xNome");
        e.fantasia = texto(emit, "xFant");
        e.ie = texto(emit, "IE");
        e.crt = texto(emit, "CRT");
        Element end = primeiro(emit, "enderEmit");
        e.endereco = texto(end, "xLgr");
        e.numero = texto(end, "nro");
        e.complemento = texto(end, "xCpl");
        e.bairro = texto(end, "xBairro");
        e.codMunicipio = texto(end, "cMun");
        e.cidade = texto(end, "xMun");
        e.uf = texto(end, "UF");
        e.cep = texto(end, "CEP");
        e.telefone = texto(end, "fone");

        // Totais
        Element t = primeiro(inf, "ICMSTot");
        r.vBC = dec(t, "vBC");
        r.vICMS = dec(t, "vICMS");
        r.vICMSDeson = dec(t, "vICMSDeson");
        r.vBCST = dec(t, "vBCST");
        r.vST = dec(t, "vST");
        r.vFCPST = dec(t, "vFCPST");
        r.vProd = dec(t, "vProd");
        r.vFrete = dec(t, "vFrete");
        r.vSeg = dec(t, "vSeg");
        r.vDesc = dec(t, "vDesc");
        r.vII = dec(t, "vII");
        r.vIPI = dec(t, "vIPI");
        r.vIPIDevol = dec(t, "vIPIDevol");
        r.vPIS = dec(t, "vPIS");
        r.vCOFINS = dec(t, "vCOFINS");
        r.vOutro = dec(t, "vOutro");
        r.vNF = dec(t, "vNF");
        r.vTotTrib = dec(t, "vTotTrib");

        // Itens
        NodeList dets = inf.getElementsByTagNameNS("*", "det");
        for (int i = 0; i < dets.getLength(); i++) {
            Element det = (Element) dets.item(i);
            Element imp = primeiro(det, "imposto");
            Item it = new Item();
            try { it.nItem = Integer.parseInt(det.getAttribute("nItem").trim()); } catch (Exception ex) { it.nItem = i + 1; }
            if (imp != null) {
                it.vTotTrib = dec(imp, "vTotTrib");
                Element icms = primeiro(imp, "ICMS");
                if (icms != null) {
                    it.origem = texto(icms, "orig");
                    it.cst = texto(icms, "CST");
                    if (it.cst.isEmpty()) {
                        it.cst = texto(icms, "CSOSN");
                        it.csosn = !it.cst.isEmpty();
                    }
                    it.vBC = dec(icms, "vBC");
                    it.pICMS = dec(icms, "pICMS");
                    it.vICMS = dec(icms, "vICMS");
                    it.vBCST = dec(icms, "vBCST");
                    it.pMVAST = dec(icms, "pMVAST");
                    it.pICMSST = dec(icms, "pICMSST");
                    it.vICMSST = dec(icms, "vICMSST");
                    it.vFCPST = dec(icms, "vFCPST");
                }
                Element ipi = primeiro(imp, "IPI");
                if (ipi != null) {
                    it.pIPI = dec(ipi, "pIPI");
                    it.vIPI = dec(ipi, "vIPI");
                }
                Element pis = primeiro(imp, "PIS");
                if (pis != null) it.vPIS = dec(pis, "vPIS");
                Element cof = primeiro(imp, "COFINS");
                if (cof != null) it.vCOFINS = dec(cof, "vCOFINS");
            }
            r.itens.put(it.nItem, it);
        }

        // Duplicatas
        NodeList dups = inf.getElementsByTagNameNS("*", "dup");
        for (int i = 0; i < dups.getLength(); i++) {
            Element d = (Element) dups.item(i);
            Duplicata dp = new Duplicata();
            dp.numero = texto(d, "nDup");
            dp.vencimento = texto(d, "dVenc");
            dp.valor = dec(d, "vDup");
            r.duplicatas.add(dp);
        }

        Element adic = primeiro(inf, "infAdic");
        r.infCpl = texto(adic, "infCpl");
        r.infAdFisco = texto(adic, "infAdFisco");
        return r;
    }

    private static Element primeiro(Element pai, String tag) {
        if (pai == null) return null;
        NodeList l = pai.getElementsByTagNameNS("*", tag);
        return l.getLength() == 0 ? null : (Element) l.item(0);
    }

    private static String texto(Element pai, String tag) {
        Element e = primeiro(pai, tag);
        return e == null ? "" : e.getTextContent().trim();
    }

    private static BigDecimal dec(Element pai, String tag) {
        String s = texto(pai, tag);
        if (s.isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(s); } catch (Exception ex) { return BigDecimal.ZERO; }
    }
}
