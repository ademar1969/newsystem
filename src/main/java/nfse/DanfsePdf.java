package nfse;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.BarcodeQRCode;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfGState;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * DANFSe gerado pelo sistema a partir do XML da NFS-e autorizada (NT 008/2026: o DANFSe local e o recomendado;
 * o do ADN continua disponivel pela consulta publica do QR Code).
 */
public final class DanfsePdf {

    private static final Font T = new Font(Font.FontFamily.HELVETICA, 6.5f, Font.NORMAL, BaseColor.DARK_GRAY);
    private static final Font V = new Font(Font.FontFamily.HELVETICA, 8.5f, Font.NORMAL);
    private static final Font VB = new Font(Font.FontFamily.HELVETICA, 8.5f, Font.BOLD);
    private static final Font TIT = new Font(Font.FontFamily.HELVETICA, 12, Font.BOLD);
    private static final Font SEC = new Font(Font.FontFamily.HELVETICA, 8, Font.BOLD, BaseColor.WHITE);

    private DanfsePdf() { }

    public static byte[] gerar(Nfse n) throws Exception {
        org.w3c.dom.Document x = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(n.xmlNfse.getBytes(StandardCharsets.UTF_8)));
        Node raiz = x.getDocumentElement();
        Node inf = primeiro(raiz, "infNFSe");
        Node emit = primeiro(inf, "emit");
        Node dps = primeiro(inf, "infDPS");
        Node toma = primeiro(dps, "toma");
        Node serv = primeiro(dps, "serv");
        Node val = primeiro(inf, "valores");
        Node valDps = primeiro(dps, "valores");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 28, 28, 28, 28);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        doc.open();

        // ---------- cabecalho
        PdfPTable cab = new PdfPTable(new float[]{1.3f, 3.2f, 1.4f});
        cab.setWidthPercentage(100);
        Image logo = null;
        try {
            java.awt.image.BufferedImage li = visao.LogoSistema.imagem();
            if (li != null) logo = Image.getInstance(li, null);
        } catch (Throwable ignorar) { }
        PdfPCell cLogo = logo == null ? new PdfPCell(new Phrase("NFS-e", TIT)) : new PdfPCell(logo, true);
        cLogo.setFixedHeight(70);
        cLogo.setPadding(4);
        cLogo.setHorizontalAlignment(Element.ALIGN_CENTER);
        cLogo.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cab.addCell(cLogo);
        PdfPCell meio = new PdfPCell();
        meio.setPadding(4);
        meio.addElement(new Phrase("DANFSe v1.0\n", TIT));
        meio.addElement(new Phrase("Documento Auxiliar da NFS-e (Nota Fiscal de Serviço eletrônica - padrão nacional)\n", V));
        meio.addElement(new Phrase("Chave de acesso: " + agrupar(n.chave) + "\n", VB));
        meio.addElement(new Phrase("Município emissor: " + txt(inf, "xLocEmi") + "   Local da prestação: " + txt(inf, "xLocPrestacao"), V));
        cab.addCell(meio);
        BarcodeQRCode qr = new BarcodeQRCode(ConfigNfse.urlConsultaPublica(n.chave), 110, 110, null);
        PdfPCell cQr = new PdfPCell(qr.getImage(), true);
        cQr.setFixedHeight(70);
        cQr.setPadding(3);
        cQr.setHorizontalAlignment(Element.ALIGN_CENTER);
        cab.addCell(cQr);
        doc.add(cab);

        PdfPTable id = tabela(4);
        campo(id, "Número da NFS-e", txt(inf, "nNFSe"), 1);
        campo(id, "Competência", dataBr(txt(dps, "dCompet")), 1);
        campo(id, "Data e hora da emissão (autorização)", dataHoraBr(txt(inf, "dhProc")), 1);
        campo(id, "Número / série da DPS", txt(dps, "nDPS") + " / " + txt(dps, "serie"), 1);
        doc.add(id);

        // ---------- prestador
        secao(doc, "PRESTADOR DO SERVIÇO");
        PdfPTable pr = tabela(4);
        campo(pr, "CNPJ / CPF", doc(txt(emit, "CNPJ") + txt(emit, "CPF")), 1);
        campo(pr, "Inscrição municipal", vazio(txt(emit, "IM")), 1);
        campo(pr, "Telefone", vazio(txt(emit, "fone")), 1);
        campo(pr, "E-mail", vazio(txt(emit, "email")), 1);
        campo(pr, "Nome / razão social", txt(emit, "xNome"), 4);
        Node en = primeiro(emit, "enderNac");
        campo(pr, "Endereço", txt(en, "xLgr") + ", " + txt(en, "nro") + (txt(en, "xCpl").isEmpty() ? "" : " " + txt(en, "xCpl"))
                + " - " + txt(en, "xBairro") + " - CEP " + txt(en, "CEP") + " - " + txt(inf, "xLocEmi") + "/" + txt(en, "UF"), 3);
        String op = txt(primeiro(dps, "regTrib"), "opSimpNac");
        campo(pr, "Simples Nacional", "3".equals(op) ? "Optante - ME/EPP" : "2".equals(op) ? "Optante - MEI" : "Não optante", 1);
        doc.add(pr);

        // ---------- tomador
        secao(doc, "TOMADOR DO SERVIÇO");
        PdfPTable tm = tabela(4);
        if (toma == null) {
            campo(tm, "Tomador", "NÃO IDENTIFICADO NA NFS-e", 4);
        } else {
            campo(tm, "CNPJ / CPF", doc(txt(toma, "CNPJ") + txt(toma, "CPF")), 1);
            campo(tm, "Nome / razão social", txt(toma, "xNome"), 2);
            campo(tm, "Telefone", vazio(txt(toma, "fone")), 1);
            Node te = primeiro(toma, "end");
            campo(tm, "Endereço", te == null ? "-" : txt(te, "xLgr") + ", " + txt(te, "nro") + (txt(te, "xCpl").isEmpty() ? "" : " " + txt(te, "xCpl"))
                    + " - " + txt(te, "xBairro") + " - CEP " + txt(te, "CEP"), 3);
            campo(tm, "E-mail", vazio(txt(toma, "email")), 1);
        }
        doc.add(tm);

        // ---------- servico
        secao(doc, "SERVIÇO PRESTADO");
        PdfPTable sv = tabela(4);
        campo(sv, "Código de tributação nacional", txt(serv, "cTribNac") + " - " + txt(inf, "xTribNac"), 3);
        campo(sv, "Código NBS", vazio(txt(serv, "cNBS")), 1);
        campo(sv, "Descrição do serviço", txt(serv, "xDescServ"), 4);
        doc.add(sv);

        // ---------- valores
        secao(doc, "VALORES");
        PdfPTable vl = tabela(4);
        BigDecimal vServ = num(txt(valDps, "vServ"));
        BigDecimal desc = num(txt(valDps, "vDescIncond"));
        campo(vl, "Valor do serviço", "R$ " + moeda(vServ), 1);
        campo(vl, "Desconto incondicionado", "R$ " + moeda(desc), 1);
        campo(vl, "ISSQN", "3".equals(op) || "2".equals(op) ? "Apurado no Simples Nacional" : "R$ " + moeda(num(txt(val, "vISSQN"))), 1);
        campo(vl, "Retenção do ISSQN", "Não retido", 1);
        String pTot = txt(dps, "pTotTribSN");
        campo(vl, "Tributos aproximados (Lei 12.741/2012)", pTot.isEmpty() ? "-" : pTot.replace('.', ',') + "% (Simples Nacional)", 2);
        PdfPCell liq = new PdfPCell();
        liq.setColspan(2);
        liq.setPadding(3);
        liq.addElement(new Phrase("VALOR LÍQUIDO DA NFS-e", T));
        liq.addElement(new Phrase("R$ " + moeda(num(txt(val, "vLiq")).signum() > 0 ? num(txt(val, "vLiq")) : vServ.subtract(desc)), TIT));
        vl.addCell(liq);
        doc.add(vl);

        secao(doc, "INFORMAÇÕES COMPLEMENTARES");
        PdfPTable ic = tabela(1);
        campo(ic, "", "Consulte a autenticidade em https://www.nfse.gov.br/ConsultaPublica (chave de acesso acima)."
                + (n.codVerificacao.isEmpty() ? "" : "  Código de verificação: " + n.codVerificacao), 1);
        doc.add(ic);

        // ---------- marcas d'agua
        String marca = Nfse.CANCELADA.equals(n.status) ? "CANCELADA" : "2".equals(txt(dps, "tpAmb")) ? "SEM VALOR FISCAL" : null;
        if (marca != null) {
            PdfContentByte cb = w.getDirectContent();
            cb.saveState();
            PdfGState gs = new PdfGState();
            gs.setFillOpacity(0.18f);
            cb.setGState(gs);
            ColumnText.showTextAligned(cb, Element.ALIGN_CENTER, new Phrase(marca, new Font(Font.FontFamily.HELVETICA, 60, Font.BOLD, BaseColor.RED)),
                    PageSize.A4.getWidth() / 2, PageSize.A4.getHeight() / 2, 40);
            cb.restoreState();
        }
        doc.close();
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ montagem

    private static PdfPTable tabela(int col) {
        PdfPTable t = new PdfPTable(col);
        t.setWidthPercentage(100);
        return t;
    }

    private static void campo(PdfPTable t, String titulo, String valor, int colspan) {
        PdfPCell c = new PdfPCell();
        c.setColspan(colspan);
        c.setPadding(3);
        c.setPaddingTop(1);
        c.setBorderColor(BaseColor.GRAY);
        if (!titulo.isEmpty()) c.addElement(new Phrase(titulo, T));
        c.addElement(new Phrase(valor == null || valor.isEmpty() ? "-" : valor, V));
        t.addCell(c);
    }

    private static void secao(Document d, String titulo) throws Exception {
        PdfPTable t = tabela(1);
        t.setSpacingBefore(4);
        PdfPCell c = new PdfPCell(new Phrase(titulo, SEC));
        c.setBackgroundColor(new BaseColor(60, 60, 60));
        c.setBorder(Rectangle.NO_BORDER);
        c.setPadding(2);
        t.addCell(c);
        d.add(t);
    }

    // ------------------------------------------------------------------ XML

    /** Primeiro elemento com esse nome local dentro do no (busca em profundidade). */
    static Node primeiro(Node pai, String nome) {
        if (pai == null) return null;
        NodeList l = pai.getChildNodes();
        for (int i = 0; i < l.getLength(); i++) {
            Node c = l.item(i);
            if (c.getNodeType() != Node.ELEMENT_NODE) continue;
            String ln = c.getLocalName() == null ? c.getNodeName().replaceAll("^.*:", "") : c.getLocalName();
            if (nome.equals(ln)) return c;
            Node r = primeiro(c, nome);
            if (r != null) return r;
        }
        return null;
    }

    static String txt(Node pai, String nome) {
        Node n = primeiro(pai, nome);
        return n == null ? "" : n.getTextContent().trim();
    }

    private static String vazio(String s) { return s.isEmpty() ? "-" : s; }

    private static BigDecimal num(String s) {
        try {
            return s.isEmpty() ? BigDecimal.ZERO : new BigDecimal(s);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static String moeda(BigDecimal v) {
        return new java.text.DecimalFormat("#,##0.00", new java.text.DecimalFormatSymbols(new java.util.Locale("pt", "BR"))).format(v == null ? BigDecimal.ZERO : v);
    }

    static String doc(String d) {
        String n = d == null ? "" : d.replaceAll("[^0-9]", "");
        if (n.length() == 14) return n.substring(0, 2) + "." + n.substring(2, 5) + "." + n.substring(5, 8) + "/" + n.substring(8, 12) + "-" + n.substring(12);
        if (n.length() == 11) return n.substring(0, 3) + "." + n.substring(3, 6) + "." + n.substring(6, 9) + "-" + n.substring(9);
        return n;
    }

    private static String agrupar(String chave) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < chave.length(); i++) {
            if (i > 0 && i % 4 == 0) b.append(' ');
            b.append(chave.charAt(i));
        }
        return b.toString();
    }

    private static String dataBr(String iso) {
        return iso.length() >= 10 ? iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) : iso;
    }

    private static String dataHoraBr(String iso) {
        Date d = EmissorNfse.lerData(iso);
        return d == null ? iso : new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(d);
    }
}
