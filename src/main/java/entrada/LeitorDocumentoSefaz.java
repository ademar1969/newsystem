package entrada;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import servico.XmlUtil;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Lê os documentos devolvidos pela Distribuição DF-e (e os XML importados de arquivo):
 *  - resNFe        : resumo da NF-e (antes da manifestação)
 *  - procNFe / NFe : XML completo (NF-e 55 ou NFC-e 65)
 *  - resEvento / procEventoNFe : eventos (cancelamento, manifestação, carta de correção)
 * O parser bloqueia DTD/entidades externas (XmlUtil, proteção contra XXE).
 */
public final class LeitorDocumentoSefaz {

    private LeitorDocumentoSefaz() { }

    /** Evento ligado a uma nota (cancelamento, ciência, confirmação...). */
    public static class Evento {
        public String chave = "";
        public String tpEvento = "";
        public String cnpjAutor = "";
        public Timestamp dataEvento;
    }

    /** Lê o documento: devolve NotaSefaz, Evento ou null (tipo não usado pelo sistema). */
    public static Object ler(String xml) throws Exception {
        if (xml == null || xml.trim().isEmpty()) return null;
        Document doc = XmlUtil.parse(xml);
        String raiz = doc.getDocumentElement().getLocalName();
        if (raiz == null) raiz = doc.getDocumentElement().getNodeName();
        switch (raiz) {
            case "resNFe":
                return lerResumo(doc, xml);
            case "nfeProc":
            case "NFe":
                return lerNotaCompleta(doc, xml);
            case "resEvento":
            case "procEventoNFe":
            case "evento":
                return lerEvento(doc);
            default:
                return null;
        }
    }

    private static NotaSefaz lerResumo(Document doc, String xml) {
        Element r = doc.getDocumentElement();
        NotaSefaz n = new NotaSefaz();
        n.chave = XmlUtil.texto(r, "chNFe");
        n.cnpjEmitente = XmlUtil.texto(r, "CNPJ");
        if (n.cnpjEmitente.isEmpty()) n.cnpjEmitente = XmlUtil.texto(r, "CPF");
        n.nomeEmitente = XmlUtil.texto(r, "xNome");
        n.ieEmitente = XmlUtil.texto(r, "IE");
        n.dataEmissao = dataHora(XmlUtil.texto(r, "dhEmi"));
        n.tipoNF = XmlUtil.texto(r, "tpNF");
        n.valor = decimal(XmlUtil.texto(r, "vNF"));
        n.protocolo = XmlUtil.texto(r, "nProt");
        n.situacao = situacao(XmlUtil.texto(r, "cSitNFe"));
        n.xmlResumo = xml;
        n.completarPelaChave();
        return n;
    }

    /** XML completo (nfeProc com protocolo ou NFe sem protocolo). Também usado para NFC-e. */
    public static NotaSefaz lerNotaCompleta(Document doc, String xml) throws Exception {
        Element infNFe = XmlUtil.primeiro(doc, "infNFe");
        if (infNFe == null) throw new Exception("O XML não é de NF-e/NFC-e (tag infNFe não encontrada).");
        NotaSefaz n = new NotaSefaz();
        n.chave = infNFe.getAttribute("Id").replaceAll("[^0-9]", "");
        if (n.chave.length() != 44) n.chave = XmlUtil.texto(doc, "chNFe").replaceAll("[^0-9]", "");

        Element ide = XmlUtil.primeiro(infNFe, "ide");
        n.modelo = XmlUtil.texto(ide, "mod");
        n.serie = XmlUtil.texto(ide, "serie");
        n.numero = XmlUtil.texto(ide, "nNF");
        n.tipoNF = XmlUtil.texto(ide, "tpNF");
        String dh = XmlUtil.texto(ide, "dhEmi");
        n.dataEmissao = dataHora(dh.isEmpty() ? XmlUtil.texto(ide, "dEmi") : dh);

        Element emit = XmlUtil.primeiro(infNFe, "emit");
        n.cnpjEmitente = XmlUtil.texto(emit, "CNPJ");
        if (n.cnpjEmitente.isEmpty()) n.cnpjEmitente = XmlUtil.texto(emit, "CPF");
        n.nomeEmitente = XmlUtil.texto(emit, "xNome");
        n.ieEmitente = XmlUtil.texto(emit, "IE");

        Element dest = XmlUtil.primeiro(infNFe, "dest");
        if (dest != null) {
            n.cnpjDestinatario = XmlUtil.texto(dest, "CNPJ");
            if (n.cnpjDestinatario.isEmpty()) n.cnpjDestinatario = XmlUtil.texto(dest, "CPF");
        }
        Element tot = XmlUtil.primeiro(infNFe, "ICMSTot");
        n.valor = decimal(tot == null ? "" : XmlUtil.texto(tot, "vNF"));

        Element prot = XmlUtil.primeiro(doc, "infProt");
        if (prot != null) {
            n.protocolo = XmlUtil.texto(prot, "nProt");
            String cStat = XmlUtil.texto(prot, "cStat");
            // 100/150 autorizada; 110/301/302/303 denegada
            if (cStat.matches("110|301|302|303")) n.situacao = NotaSefaz.DENEGADA;
        }
        n.xmlCompleto = xml;
        n.assinatura = AssinaturaXmlNFe.verificar(doc, n.cnpjEmitente);
        n.completarPelaChave();
        return n;
    }

    private static Evento lerEvento(Document doc) {
        Evento e = new Evento();
        e.chave = XmlUtil.texto(doc, "chNFe");
        e.tpEvento = XmlUtil.texto(doc, "tpEvento");
        e.cnpjAutor = XmlUtil.texto(doc, "CNPJ");
        e.dataEvento = dataHora(XmlUtil.texto(doc, "dhEvento"));
        return e;
    }

    /** cSitNFe do resumo: 1 = autorizada, 2 = denegada, 3 = cancelada. */
    static String situacao(String cSit) {
        if ("3".equals(cSit)) return NotaSefaz.CANCELADA;
        if ("2".equals(cSit)) return NotaSefaz.DENEGADA;
        return NotaSefaz.AUTORIZADA;
    }

    static Timestamp dataHora(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        String t = s.trim();
        try {
            return Timestamp.from(OffsetDateTime.parse(t).toInstant());
        } catch (Exception ignored) { }
        try {
            return Timestamp.valueOf(LocalDate.parse(t.substring(0, 10)).atStartOfDay());
        } catch (Exception ignored) { }
        return null;
    }

    static BigDecimal decimal(String s) {
        try {
            return s == null || s.trim().isEmpty() ? BigDecimal.ZERO : new BigDecimal(s.trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }
}
