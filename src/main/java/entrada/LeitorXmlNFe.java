package entrada;

import java.io.File;
import java.math.BigDecimal;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Le o XML da NF-e (nfeProc ou NFe). Usa apenas o Java, sem bibliotecas externas. */
public class LeitorXmlNFe {

    public NotaEntrada ler(File arquivo) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        // Protecao contra XML malicioso (XXE)
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        f.setExpandEntityReferences(false);

        Document doc = f.newDocumentBuilder().parse(arquivo);
        Element infNFe = primeiro(doc.getDocumentElement(), "infNFe");
        if (infNFe == null) throw new Exception("O arquivo nao e um XML de NF-e (tag infNFe nao encontrada).");

        NotaEntrada n = new NotaEntrada();
        n.origem = "XML";

        // Chave: atributo Id="NFe3526..." ou protNFe/chNFe
        n.chave = infNFe.getAttribute("Id").replaceAll("[^0-9]", "");
        if (n.chave.length() != 44) n.chave = texto(doc.getDocumentElement(), "chNFe").replaceAll("[^0-9]", "");
        if (texto(doc.getDocumentElement(), "nProt").isEmpty())
            n.avisos.add("XML sem protocolo de autorizacao (nao e o nfeProc). Confira se a nota foi autorizada.");

        Element ide = primeiro(infNFe, "ide");
        n.numero = texto(ide, "nNF");
        n.serie = texto(ide, "serie");
        n.modelo = texto(ide, "mod");
        String dh = texto(ide, "dhEmi");
        if (dh.isEmpty()) dh = texto(ide, "dEmi");
        n.dataEmissao = dh.length() >= 10 ? dh.substring(0, 10) : dh;

        Element emit = primeiro(infNFe, "emit");
        n.cnpjFornecedor = texto(emit, "CNPJ");
        if (n.cnpjFornecedor.isEmpty()) n.cnpjFornecedor = texto(emit, "CPF");
        n.nomeFornecedor = texto(emit, "xNome");
        n.ieFornecedor = texto(emit, "IE");

        Element dest = primeiro(infNFe, "dest");
        String cnpjDest = dest == null ? "" : texto(dest, "CNPJ");
        n.cnpjDestinatario = cnpjDest;
        if (!ConfigEntrada.CNPJ_LOJA.isEmpty() && !cnpjDest.isEmpty() && !cnpjDest.equals(ConfigEntrada.CNPJ_LOJA)) {
            // 1.14.0: nota de uma filial cadastrada (Cadastros > Empresas) e aceita e entra no mesmo estoque
            LojasEmpresa.Loja filial = LojasEmpresa.porCnpj(cnpjDest);
            if (filial != null) n.lojaDestino = filial.rotulo();
            else n.avisos.add("ATENCAO: o destinatario desta nota (CNPJ " + cnpjDest + ") nao e esta loja ("
                    + ConfigEntrada.CNPJ_LOJA + ") nem uma filial cadastrada em Cadastros > Empresas.");
        }

        Element tot = primeiro(infNFe, "ICMSTot");
        if (tot != null) {
            n.valorProdutos = dec(texto(tot, "vProd"));
            n.valorTotal = dec(texto(tot, "vNF"));
            n.valorFrete = dec(texto(tot, "vFrete"));
            n.valorDesconto = dec(texto(tot, "vDesc"));
            n.valorIpi = dec(texto(tot, "vIPI"));
            n.valorSt = dec(texto(tot, "vST"));
        }

        NodeList dets = infNFe.getElementsByTagNameNS("*", "det");
        for (int i = 0; i < dets.getLength(); i++) {
            Element det = (Element) dets.item(i);
            Element prod = primeiro(det, "prod");
            Element imp = primeiro(det, "imposto");
            ItemEntrada it = new ItemEntrada();
            it.numeroItem = parseInt(det.getAttribute("nItem"), i + 1);
            it.codigoFornecedor = texto(prod, "cProd");
            it.descricao = texto(prod, "xProd");
            it.ean = gtin(texto(prod, "cEAN"));
            if (it.ean.isEmpty()) it.ean = gtin(texto(prod, "cEANTrib"));
            it.ncm = texto(prod, "NCM");
            it.cest = texto(prod, "CEST");
            it.cfop = texto(prod, "CFOP");
            it.unidade = texto(prod, "uCom").toUpperCase();
            it.quantidade = dec(texto(prod, "qCom"));
            it.valorUnitario = dec(texto(prod, "vUnCom"));
            it.valorTotal = dec(texto(prod, "vProd"));
            it.valorFrete = dec(texto(prod, "vFrete"));
            it.valorSeguro = dec(texto(prod, "vSeg"));
            it.valorDesconto = dec(texto(prod, "vDesc"));
            it.valorOutros = dec(texto(prod, "vOutro"));
            if (imp != null) {
                Element ipi = primeiro(imp, "IPI");
                if (ipi != null) it.valorIpi = dec(texto(ipi, "vIPI"));
                Element icms = primeiro(imp, "ICMS");
                if (icms != null) it.valorSt = dec(texto(icms, "vICMSST"));
            }
            n.itens.add(it);
        }
        if (n.itens.isEmpty()) n.avisos.add("Nenhum item encontrado no XML.");
        return n;
    }

    private static Element primeiro(Element pai, String tag) {
        if (pai == null) return null;
        NodeList l = pai.getElementsByTagNameNS("*", tag);
        return l.getLength() == 0 ? null : (Element) l.item(0);
    }

    private static String texto(Element pai, String tag) {
        Element e = primeiro(pai, tag);
        if (e == null) return "";
        Node t = e.getFirstChild();
        return t == null ? "" : e.getTextContent().trim();
    }

    /** "SEM GTIN" e codigos invalidos viram vazio. */
    private static String gtin(String s) {
        String d = s.replaceAll("[^0-9]", "");
        return (d.length() == 8 || d.length() == 12 || d.length() == 13 || d.length() == 14) ? d : "";
    }

    static BigDecimal dec(String s) {
        if (s == null || s.isEmpty()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(s.trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static int parseInt(String s, int padrao) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return padrao; }
    }
}
