package manufatura;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.Barcode128;
import com.itextpdf.text.pdf.BaseFont;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfWriter;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Element;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 1.34.0 - Etiquetas do lote de fabricação em PDF: produto, estilo, lote, fabricação, envase, liberação, validade, conteúdo e
 * código de barras (Code 128) com o número do lote. Formatos em folha A4 (2x5, 3x7) ou uma por página (térmica).
 */
public final class EtiquetaLote {

    /** {nome, largura mm, altura mm, colunas, linhas, margem esquerda mm, margem topo mm, espaço horizontal mm, espaço vertical mm}. */
    public static final Object[][] FORMATOS = {
            {"Folha A4 - 3 colunas x 7 linhas (63,5 x 38,1 mm)", 63.5, 38.1, 3, 7, 7.0, 15.0, 2.5, 0.0},
            {"Folha A4 - 2 colunas x 5 linhas (99 x 57 mm)", 99.0, 57.0, 2, 5, 4.0, 6.0, 4.0, 0.0},
            {"Térmica - 100 x 60 mm (uma por etiqueta)", 100.0, 60.0, 1, 1, 0.0, 0.0, 0.0, 0.0},
            {"Térmica - 60 x 40 mm (uma por etiqueta)", 60.0, 40.0, 1, 1, 0.0, 0.0, 0.0, 0.0},
    };

    public static class Dados {
        public String empresa = "", produto = "", estilo = "", lote = "", conteudo = "", obs = "";
        public Date fabricacao, envase, liberacao, validade;
    }

    private EtiquetaLote() { }

    private static float mm(double v) { return (float) (v * 72 / 25.4); }

    public static File gerar(Dados d, int formato, int quantidade, File destino) throws Exception {
        Object[] f = FORMATOS[formato];
        double w = (Double) f[1], h = (Double) f[2];
        int cols = (Integer) f[3], lins = (Integer) f[4];
        double me = (Double) f[5], mt = (Double) f[6], eh = (Double) f[7], ev = (Double) f[8];
        boolean termica = cols == 1 && lins == 1;
        Rectangle pagina = termica ? new Rectangle(mm(w), mm(h)) : PageSize.A4;
        Document doc = new Document(pagina, 0, 0, 0, 0);
        PdfWriter wr = PdfWriter.getInstance(doc, new FileOutputStream(destino));
        doc.open();
        PdfContentByte cb = wr.getDirectContent();
        BaseFont normal = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
        BaseFont negrito = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.WINANSI, false);
        int porPagina = cols * lins;
        for (int k = 0; k < quantidade; k++) {
            if (k > 0 && k % porPagina == 0) doc.newPage();
            int pos = k % porPagina, c = pos % cols, l = pos / cols;
            float x = mm(me + c * (w + eh)), yTopo = pagina.getHeight() - mm(mt + l * (h + ev));
            desenhar(cb, normal, negrito, d, x, yTopo - mm(h), mm(w), mm(h));
        }
        doc.close();
        return destino;
    }

    private static void desenhar(PdfContentByte cb, BaseFont normal, BaseFont negrito, Dados d, float x, float y, float w, float h)
            throws Exception {
        float pad = Math.min(w, h) * 0.06f, esc = Math.min(w / mm(63.5), h / mm(38.1));
        float tTit = 8.5f * esc, tTxt = 6.3f * esc;
        cb.setColorStroke(new BaseColor(0xB0, 0xBE, 0xC5));
        cb.setLineWidth(0.4f);
        cb.roundRectangle(x + 1, y + 1, w - 2, h - 2, 4);
        cb.stroke();
        float topo = y + h - pad;
        if (!d.empresa.isEmpty()) {
            texto(cb, normal, tTxt * 0.95f, d.empresa.toUpperCase(), x + pad, topo - tTxt, w - 2 * pad);
            topo -= tTxt * 1.25f;
        }
        // nome do produto (até 2 linhas)
        ColumnText ct = new ColumnText(cb);
        ct.setSimpleColumn(new Phrase(d.produto, new Font(negrito, tTit)), x + pad, topo - tTit * 2.4f, x + w - pad, topo,
                tTit * 1.1f, Element.ALIGN_LEFT);
        ct.go();
        float yy = ct.getYLine() - tTxt * 1.45f;
        if (!d.estilo.isEmpty()) {
            texto(cb, normal, tTxt, d.estilo + (d.conteudo.isEmpty() ? "" : "  ·  " + d.conteudo), x + pad, yy, w - 2 * pad);
            yy -= tTxt * 1.35f;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        texto(cb, negrito, tTxt * 1.15f, "LOTE " + d.lote, x + pad, yy, w - 2 * pad);
        yy -= tTxt * 1.4f;
        String datas = (d.fabricacao == null ? "" : "Fab. " + f.format(d.fabricacao))
                + (d.envase == null ? "" : "   Env. " + f.format(d.envase))
                + (d.liberacao == null ? "" : "   Lib. " + f.format(d.liberacao));
        if (!datas.trim().isEmpty()) {
            texto(cb, normal, tTxt, datas.trim(), x + pad, yy, w - 2 * pad);
            yy -= tTxt * 1.3f;
        }
        texto(cb, negrito, tTxt, "VAL. " + (d.validade == null ? "____/____/______" : f.format(d.validade)), x + pad, yy, w - 2 * pad);
        // código de barras do lote no rodapé
        Barcode128 bc = new Barcode128();
        bc.setCode(d.lote);
        bc.setFont(null);
        bc.setBarHeight(Math.max(8f, h * 0.16f));
        bc.setX(Math.max(0.5f, 0.8f * esc));
        Image img = bc.createImageWithBarcode(cb, null, null);
        float bw = Math.min(img.getWidth(), w - 2 * pad);
        img.scaleAbsolute(bw, img.getHeight());
        img.setAbsolutePosition(x + w - pad - bw, y + pad);
        cb.addImage(img);
    }

    private static void texto(PdfContentByte cb, BaseFont bf, float tam, String s, float x, float y, float largMax) {
        String t = s == null ? "" : s;
        while (t.length() > 1 && bf.getWidthPoint(t, tam) > largMax) t = t.substring(0, t.length() - 1);
        cb.beginText();
        cb.setFontAndSize(bf, tam);
        cb.setColorFill(BaseColor.BLACK);
        cb.setTextMatrix(x, y);
        cb.showText(t);
        cb.endText();
    }
}
