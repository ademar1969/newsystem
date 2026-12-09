package fiscal;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfPageEventHelper;
import com.itextpdf.text.pdf.PdfWriter;
import servico.XmlUtil;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * DACCe - Documento Auxiliar da Carta de Correcao Eletronica (A4), gerado a partir do procEventoNFe.
 * Mesmo estilo do DANFE (DanfeNfePdf), com o logo do emitente (LOGO_DANFE) quando existir.
 */
public final class DaccePdf {

    private static final Font ROT = new Font(Font.FontFamily.HELVETICA, 6f);
    private static final Font VAL = new Font(Font.FontFamily.HELVETICA, 8.5f);
    private static final Font VALB = new Font(Font.FontFamily.HELVETICA, 8.5f, Font.BOLD);
    private static final Font TIT = new Font(Font.FontFamily.HELVETICA, 13f, Font.BOLD);
    private static final Font SUB = new Font(Font.FontFamily.HELVETICA, 7.5f);
    private static final Font CORR = new Font(Font.FontFamily.HELVETICA, 10f);
    private static final Font PEQ = new Font(Font.FontFamily.HELVETICA, 7f);

    private DaccePdf() { }

    public static File gerar(String procEventoXml, CancelamentoNotaService.Nota nota, File destino) throws Exception {
        Files.write(destino.toPath(), gerar(procEventoXml, nota));
        return destino;
    }

    public static byte[] gerar(String procEventoXml, CancelamentoNotaService.Nota nota) throws Exception {
        org.w3c.dom.Document d = XmlUtil.parse(procEventoXml);
        org.w3c.dom.Element inf = XmlUtil.primeiro(d, "infEvento");               // do evento enviado
        if (inf == null) throw new IllegalArgumentException("XML sem infEvento.");
        org.w3c.dom.Element det = XmlUtil.primeiro(inf, "detEvento");
        org.w3c.dom.Element ret = XmlUtil.primeiro(d, "retEvento");
        org.w3c.dom.Element infRet = ret == null ? null : XmlUtil.primeiro(ret, "infEvento");

        String chave = XmlUtil.texto(inf, "chNFe");
        String seq = XmlUtil.texto(inf, "nSeqEvento");
        String dhEvento = XmlUtil.texto(inf, "dhEvento");
        String correcao = XmlUtil.texto(det, "xCorrecao");
        String condUso = XmlUtil.texto(det, "xCondUso");
        String protocolo = infRet == null ? "" : XmlUtil.texto(infRet, "nProt");
        String dhRegistro = infRet == null ? "" : XmlUtil.texto(infRet, "dhRegEvento");
        String situacao = infRet == null ? "" : XmlUtil.texto(infRet, "cStat") + " - " + XmlUtil.texto(infRet, "xMotivo");
        boolean homologacao = "2".equals(XmlUtil.texto(inf, "tpAmb"));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 28, 28, 28, 28);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        if (homologacao) {
            w.setPageEvent(new PdfPageEventHelper() {
                @Override public void onEndPage(PdfWriter writer, Document document) {
                    PdfContentByte cb = writer.getDirectContentUnder();
                    Font f = new Font(Font.FontFamily.HELVETICA, 36, Font.BOLD, new BaseColor(220, 220, 220));
                    ColumnText.showTextAligned(cb, Element.ALIGN_CENTER, new Phrase("SEM VALOR FISCAL - HOMOLOGAÇÃO", f), 297, 421, 45);
                }
            });
        }
        doc.addTitle("CC-e " + seq + " - NF-e " + (nota == null ? "" : nota.numero));
        doc.open();

        // ---------- Cabecalho: emitente | titulo ----------
        PdfPTable cab = new PdfPTable(new float[]{58, 42});
        cab.setWidthPercentage(100);
        Phrase pe = new Phrase();
        pe.add(new Chunk(ConfigFiscal.NOME_EMITENTE + "\n", VALB));
        pe.add(new Chunk(ConfigFiscal.ENDERECO + (ConfigFiscal.NRO.isEmpty() ? "" : ", " + ConfigFiscal.NRO) + "\n"
                + ConfigFiscal.BAIRRO + (ConfigFiscal.CEP.isEmpty() ? "" : " - CEP " + ConfigFiscal.CEP) + "\n"
                + ConfigFiscal.MUNICIPIO + " - " + ConfigFiscal.UF + "\n"
                + "CNPJ " + DanfcePdf.cnpj(ConfigFiscal.CNPJ_EMITENTE) + "   IE " + ConfigFiscal.IE_EMITENTE, VAL));
        PdfPCell ce;
        Image logo = logo();
        if (logo != null) {
            PdfPTable t = new PdfPTable(new float[]{28, 72});
            t.setWidthPercentage(100);
            PdfPCell cl = new PdfPCell(logo, true);
            cl.setBorder(Rectangle.NO_BORDER);
            cl.setFixedHeight(64);
            cl.setPadding(2);
            cl.setHorizontalAlignment(Element.ALIGN_CENTER);
            cl.setVerticalAlignment(Element.ALIGN_MIDDLE);
            t.addCell(cl);
            PdfPCell ct = new PdfPCell(pe);
            ct.setBorder(Rectangle.NO_BORDER);
            ct.setVerticalAlignment(Element.ALIGN_MIDDLE);
            ct.setPaddingLeft(4);
            t.addCell(ct);
            ce = new PdfPCell(t);
            ce.setPadding(3);
        } else {
            ce = new PdfPCell(pe);
            ce.setPadding(5);
        }
        cab.addCell(ce);
        Phrase pt = new Phrase();
        pt.add(new Chunk("CARTA DE CORREÇÃO\nELETRÔNICA\n", TIT));
        pt.add(new Chunk("DACCe - Documento Auxiliar da Carta de Correção Eletrônica\n\n", SUB));
        pt.add(new Chunk("CC-e nº " + seq + "   (substitui as anteriores)", VALB));
        PdfPCell ctit = new PdfPCell(pt);
        ctit.setHorizontalAlignment(Element.ALIGN_CENTER);
        ctit.setVerticalAlignment(Element.ALIGN_MIDDLE);
        ctit.setPadding(6);
        cab.addCell(ctit);
        doc.add(cab);
        espaco(doc);

        // ---------- NF-e corrigida ----------
        titulo(doc, "NF-e CORRIGIDA");
        PdfPTable nf = new PdfPTable(new float[]{18, 12, 70});
        nf.setWidthPercentage(100);
        nf.addCell(campo("NÚMERO", nota == null ? numeroDaChave(chave) : numero(nota.numero)));
        nf.addCell(campo("SÉRIE", nota == null ? String.valueOf(Integer.parseInt(chave.substring(22, 25))) : String.valueOf(nota.serie)));
        nf.addCell(campo("CHAVE DE ACESSO", DanfcePdf.chaveFormatada(chave)));
        doc.add(nf);
        PdfPTable nf2 = new PdfPTable(new float[]{70, 30});
        nf2.setWidthPercentage(100);
        nf2.addCell(campo("DESTINATÁRIO", nota == null ? "" : nota.cliente));
        nf2.addCell(campo("CPF / CNPJ", nota == null ? "" : doc(nota.cpfCnpj)));
        doc.add(nf2);
        espaco(doc);

        // ---------- Evento ----------
        titulo(doc, "EVENTO");
        PdfPTable ev = new PdfPTable(new float[]{18, 26, 26, 30});
        ev.setWidthPercentage(100);
        ev.addCell(campo("SEQUÊNCIA", seq));
        ev.addCell(campo("DATA / HORA DO EVENTO", dataHora(dhEvento)));
        ev.addCell(campo("REGISTRO NA SEFAZ", dataHora(dhRegistro)));
        ev.addCell(campo("PROTOCOLO", protocolo));
        doc.add(ev);
        PdfPTable ev2 = new PdfPTable(1);
        ev2.setWidthPercentage(100);
        ev2.addCell(campo("SITUAÇÃO", situacao + (homologacao ? "   (AMBIENTE DE HOMOLOGAÇÃO)" : "")));
        doc.add(ev2);
        espaco(doc);

        // ---------- Correcao ----------
        titulo(doc, "CORREÇÃO");
        PdfPTable cc = new PdfPTable(1);
        cc.setWidthPercentage(100);
        PdfPCell ccc = new PdfPCell(new Phrase(correcao, CORR));
        ccc.setPadding(8);
        ccc.setMinimumHeight(180);
        cc.addCell(ccc);
        doc.add(cc);
        espaco(doc);

        // ---------- Condicoes de uso ----------
        titulo(doc, "CONDIÇÕES DE USO");
        PdfPTable cu = new PdfPTable(1);
        cu.setWidthPercentage(100);
        PdfPCell cuc = new PdfPCell(new Phrase(condUso, PEQ));
        cuc.setPadding(6);
        cu.addCell(cuc);
        doc.add(cu);

        Paragraph rod = new Paragraph("Consulte a NF-e e seus eventos em www.nfe.fazenda.gov.br/portal pela chave de acesso.", PEQ);
        rod.setSpacingBefore(8);
        rod.setAlignment(Element.ALIGN_CENTER);
        doc.add(rod);
        doc.close();
        return out.toByteArray();
    }

    private static Image logo() {
        try {
            String c = ConfigFiscal.LOGO_DANFE == null ? "" : ConfigFiscal.LOGO_DANFE.trim();
            if (c.isEmpty() || !new File(c).isFile()) return null;
            return Image.getInstance(new File(c).getAbsolutePath());
        } catch (Exception e) {
            return null;
        }
    }

    private static void titulo(Document doc, String t) throws Exception {
        Paragraph p = new Paragraph(t, new Font(Font.FontFamily.HELVETICA, 7.5f, Font.BOLD));
        p.setSpacingAfter(1);
        doc.add(p);
    }

    private static void espaco(Document doc) throws Exception {
        Paragraph p = new Paragraph(" ", new Font(Font.FontFamily.HELVETICA, 4f));
        doc.add(p);
    }

    private static PdfPCell campo(String rotulo, String valor) {
        Phrase p = new Phrase();
        p.add(new Chunk(rotulo + "\n", ROT));
        p.add(new Chunk(valor == null ? "" : valor, VAL));
        PdfPCell c = new PdfPCell(p);
        c.setPadding(3);
        c.setPaddingBottom(5);
        return c;
    }

    private static String numero(int n) {
        String s = String.format("%09d", n);
        return s.substring(0, 3) + "." + s.substring(3, 6) + "." + s.substring(6);
    }

    private static String numeroDaChave(String chave) {
        try { return numero(Integer.parseInt(chave.substring(25, 34))); } catch (Exception e) { return ""; }
    }

    private static String doc(String d) {
        String n = d == null ? "" : d.replaceAll("[^0-9]", "");
        if (n.length() == 14) return DanfcePdf.cnpj(n);
        if (n.length() == 11) return n.replaceAll("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        return n;
    }

    private static String dataHora(String iso) {
        try {
            return OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        } catch (Exception e) {
            return iso == null ? "" : iso;
        }
    }
}
