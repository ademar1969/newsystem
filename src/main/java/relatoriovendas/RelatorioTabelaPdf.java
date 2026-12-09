package relatoriovendas;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.BaseFont;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfPageEventHelper;
import com.itextpdf.text.pdf.PdfTemplate;
import com.itextpdf.text.pdf.PdfWriter;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.util.Date;

/** PDF (iText 5) de qualquer RelatorioTabela: logo e dados da empresa no topo de cada pagina. */
public class RelatorioTabelaPdf {

    private static final BaseColor AZUL = new BaseColor(10, 42, 74);
    private static final BaseColor CINZA_CAB = new BaseColor(225, 230, 238);
    private static final BaseColor GRUPO = new BaseColor(232, 238, 247);
    private static final BaseColor SUBTOTAL = new BaseColor(245, 245, 245);
    private static final BaseColor LINHA_PAR = new BaseColor(250, 251, 252);
    private static final BaseColor VERMELHO = new BaseColor(170, 20, 20);

    private final BaseFont helv, helvB;
    private final Font f7, f7b, f7verm, f8, f8b, f9b, f10b, f13b, f7cinza, fBranco8b;

    public RelatorioTabelaPdf() throws Exception {
        helv = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        helvB = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        f7 = new Font(helv, 7);
        f7b = new Font(helvB, 7);
        f7verm = new Font(helvB, 7, Font.NORMAL, VERMELHO);
        f8 = new Font(helv, 8);
        f8b = new Font(helvB, 8);
        f9b = new Font(helvB, 9, Font.NORMAL, AZUL);
        f10b = new Font(helvB, 10, Font.NORMAL, AZUL);
        f13b = new Font(helvB, 13, Font.NORMAL, AZUL);
        f7cinza = new Font(helv, 6.5f, Font.NORMAL, new BaseColor(90, 90, 90));
        fBranco8b = new Font(helvB, 8, Font.NORMAL, BaseColor.WHITE);
    }

    /** Gera na pasta PASTA_NFCE/relatorios (ou na pasta do usuario) e devolve o arquivo. */
    public static File gerar(RelatorioTabela r, String usuario) throws Exception {
        String pastaBase = System.getProperty("user.home");
        try {
            fiscal.ConfigFiscal.carregar();
            if (!RelatorioTabela.nv(fiscal.ConfigFiscal.PASTA_NFCE).isEmpty()) pastaBase = fiscal.ConfigFiscal.PASTA_NFCE;
        } catch (Throwable ignorado) { }
        File pasta = new File(pastaBase, "relatorios");
        if (!pasta.isDirectory() && !pasta.mkdirs()) pasta = new File(System.getProperty("java.io.tmpdir"));
        File destino = new File(pasta, r.nomeArquivo.replaceAll("[^A-Za-z0-9_.-]", "_")
                + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date()) + ".pdf");
        new RelatorioTabelaPdf().escrever(r, usuario, destino);
        return destino;
    }

    public void escrever(RelatorioTabela r, String usuario, File destino) throws Exception {
        Rectangle tamanho = r.paisagem ? PageSize.A4.rotate() : PageSize.A4;
        Document doc = new Document(tamanho, 26, 26, 78, 34);
        try (FileOutputStream out = new FileOutputStream(destino)) {
            PdfWriter w = PdfWriter.getInstance(doc, out);
            w.setPageEvent(new Moldura(r, usuario));
            doc.addTitle(r.titulo);
            doc.addCreator("NewSystem");
            doc.open();

            if (!r.filtros.isEmpty()) {
                Paragraph p = new Paragraph(String.join("     |     ", r.filtros), f8);
                p.setSpacingAfter(6);
                doc.add(p);
            }
            doc.add(tabela(r));
            if (!r.resumo.isEmpty()) doc.add(resumo(r));
            for (String n : r.notas) {
                Paragraph p = new Paragraph(n, f7cinza);
                p.setSpacingBefore(3);
                doc.add(p);
            }
            doc.close();
        }
    }

    private PdfPTable tabela(RelatorioTabela r) throws Exception {
        int n = r.colunas.size();
        float[] larg = new float[n];
        for (int i = 0; i < n; i++) larg[i] = r.colunas.get(i).largura;
        PdfPTable t = new PdfPTable(larg);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        for (RelatorioTabela.Coluna c : r.colunas) {
            PdfPCell cel = new PdfPCell(new Phrase(c.titulo, f7b));
            cel.setBackgroundColor(CINZA_CAB);
            cel.setPadding(3);
            cel.setBorderColor(BaseColor.LIGHT_GRAY);
            cel.setHorizontalAlignment(c.direita ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            t.addCell(cel);
        }
        if (r.linhas.isEmpty()) {
            PdfPCell vazio = new PdfPCell(new Phrase("Nenhum registro encontrado com estes filtros.", f8));
            vazio.setColspan(n);
            vazio.setPadding(8);
            t.addCell(vazio);
            return t;
        }
        int par = 0;
        for (RelatorioTabela.Linha l : r.linhas) {
            if (l.tipo == RelatorioTabela.Tipo.GRUPO) {
                PdfPCell g = new PdfPCell(new Phrase(l.celulas[0], f8b));
                g.setColspan(n);
                g.setBackgroundColor(GRUPO);
                g.setPadding(4);
                g.setBorderColor(BaseColor.LIGHT_GRAY);
                t.addCell(g);
                par = 0;
                continue;
            }
            boolean total = l.tipo == RelatorioTabela.Tipo.TOTAL, sub = l.tipo == RelatorioTabela.Tipo.SUBTOTAL;
            Font fonte = total ? fBranco8b : sub ? f7b : (l.alerta ? f7verm : f7);
            for (int i = 0; i < n; i++) {
                PdfPCell cel = new PdfPCell(new Phrase(l.celulas[i], fonte));
                cel.setPadding(2.6f);
                cel.setBorderColor(BaseColor.LIGHT_GRAY);
                cel.setHorizontalAlignment(r.colunas.get(i).direita ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                if (total) cel.setBackgroundColor(AZUL);
                else if (sub) cel.setBackgroundColor(SUBTOTAL);
                else if (par % 2 == 1) cel.setBackgroundColor(LINHA_PAR);
                t.addCell(cel);
            }
            par++;
        }
        return t;
    }

    private PdfPTable resumo(RelatorioTabela r) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{3.2f, 1.6f});
        t.setWidthPercentage(r.paisagem ? 42 : 62);
        t.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.setSpacingBefore(12);
        t.setKeepTogether(true);
        PdfPCell cab = new PdfPCell(new Phrase("RESUMO", fBranco8b));
        cab.setColspan(2);
        cab.setBackgroundColor(AZUL);
        cab.setPadding(4);
        t.addCell(cab);
        for (String[] kv : r.resumo) {
            boolean destaque = kv[0].startsWith("=") || kv[0].toUpperCase().startsWith("TOTAL");
            String rot = kv[0].startsWith("=") ? kv[0].substring(1).trim() : kv[0];
            PdfPCell a = new PdfPCell(new Phrase(rot, destaque ? f8b : f8));
            PdfPCell b = new PdfPCell(new Phrase(kv[1], destaque ? f8b : f8));
            for (PdfPCell c : new PdfPCell[]{a, b}) {
                c.setPadding(3);
                c.setBorderColor(BaseColor.LIGHT_GRAY);
                if (destaque) c.setBackgroundColor(CINZA_CAB);
            }
            b.setHorizontalAlignment(Element.ALIGN_RIGHT);
            t.addCell(a);
            t.addCell(b);
        }
        return t;
    }

    // =====================================================================
    private class Moldura extends PdfPageEventHelper {
        private final RelatorioTabela r;
        private final String usuario;
        private PdfTemplate totalPaginas;
        private Image logo;
        private String empresa = "", cnpj = "";

        Moldura(RelatorioTabela r, String usuario) {
            this.r = r;
            this.usuario = usuario == null ? "" : usuario;
            try {
                BufferedImage img = visao.LogoSistema.imagem();
                if (img != null) logo = Image.getInstance(img, null);
            } catch (Throwable semLogo) { logo = null; }
            try {
                fiscal.ConfigFiscal.carregar();
                empresa = RelatorioTabela.nv(fiscal.ConfigFiscal.NOME_EMITENTE);
                cnpj = RelatorioTabela.nv(fiscal.ConfigFiscal.CNPJ_EMITENTE);
            } catch (Throwable semEmitente) { }
        }

        @Override public void onOpenDocument(PdfWriter w, Document d) {
            totalPaginas = w.getDirectContent().createTemplate(40, 12);
        }

        @Override public void onEndPage(PdfWriter w, Document d) {
            try {
                PdfContentByte cb = w.getDirectContent();
                Rectangle pg = d.getPageSize();
                float esq = d.left(), dir = d.right(), topo = pg.getTop() - 16;
                float x = esq;
                if (logo != null) {
                    float h = 46, lw = logo.getWidth() * h / logo.getHeight();
                    if (lw > 120) { lw = 120; h = logo.getHeight() * lw / logo.getWidth(); }
                    logo.scaleAbsolute(lw, h);
                    logo.setAbsolutePosition(esq, topo - h);
                    cb.addImage(logo);
                    x = esq + lw + 10;
                }
                ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(r.titulo, f13b), x, topo - 14, 0);
                String linha2 = empresa + (cnpj.isEmpty() ? "" : (empresa.isEmpty() ? "" : "   ") + "CNPJ " + formatarCnpj(cnpj));
                if (!linha2.isEmpty()) ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(linha2, f8), x, topo - 27, 0);
                if (!r.subtitulo.isEmpty()) {
                    ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(r.subtitulo, f9b), x, topo - 40, 0);
                }
                cb.setColorStroke(AZUL);
                cb.setLineWidth(1f);
                cb.moveTo(esq, topo - 50);
                cb.lineTo(dir, topo - 50);
                cb.stroke();

                float base = pg.getBottom() + 16;
                cb.setColorStroke(BaseColor.LIGHT_GRAY);
                cb.setLineWidth(0.5f);
                cb.moveTo(esq, base + 9);
                cb.lineTo(dir, base + 9);
                cb.stroke();
                ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase("Gerado em "
                        + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date())
                        + (usuario.isEmpty() ? "" : " por " + usuario) + " - NewSystem", f7cinza), esq, base, 0);
                String pag = "Página " + w.getPageNumber() + " de ";
                float largura = helv.getWidthPoint(pag, 7);
                ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(pag, f7), dir - largura - 18, base, 0);
                cb.addTemplate(totalPaginas, dir - 18, base);
            } catch (Exception e) {
                System.err.println("[Relatório] Cabeçalho: " + e.getMessage());
            }
        }

        @Override public void onCloseDocument(PdfWriter w, Document d) {
            ColumnText.showTextAligned(totalPaginas, Element.ALIGN_LEFT,
                    new Phrase(String.valueOf(w.getPageNumber()), f7), 0, 0, 0);
        }
    }

    static String formatarCnpj(String c) {
        String d = c == null ? "" : c.replaceAll("\\D", "");
        if (d.length() == 14) return d.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return c;
    }

    static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
}
