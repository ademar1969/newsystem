package visao;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfPageEventHelper;
import com.itextpdf.text.pdf.PdfWriter;
import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import java.awt.Desktop;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 1.16.0: relatório simples (lista) dos equipamentos em comodato - ex.: só as chopeiras.
 * Usa as linhas que estão na grade, na mesma ordem e com o mesmo filtro da tela.
 */
public final class RelatorioEquipamentosLista {

    private RelatorioEquipamentosLista() { }

    /** Pergunta o texto da descrição (padrão CHOPEIRA), gera o PDF e abre. */
    public static void perguntarEGerar(JFrame pai, List<Unidade> linhasDaGrade) {
        String filtro = (String) JOptionPane.showInputDialog(pai,
                "Listar os equipamentos cuja descrição contém:\n(deixe em branco para listar tudo o que está na tela)",
                "Relatório - lista simples", JOptionPane.QUESTION_MESSAGE, null, null, "CHOPEIRA");
        if (filtro == null) return;
        filtro = filtro.trim();
        String f = filtro.toUpperCase(Locale.ROOT);

        List<Unidade> lista = new ArrayList<>();
        for (Unidade u : linhasDaGrade) {
            if (u.semUnidade()) continue;
            if (!f.isEmpty() && !nvl(u.descricao).toUpperCase(Locale.ROOT).contains(f)) continue;
            lista.add(u);
        }
        if (lista.isEmpty()) {
            JOptionPane.showMessageDialog(pai, "Nenhum equipamento encontrado" + (f.isEmpty() ? "." : " com \"" + filtro + "\"."),
                    "Relatório", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String titulo = f.isEmpty() ? "RELAÇÃO DE EQUIPAMENTOS" : "RELAÇÃO DE " + plural(f);
        try {
            String carimbo = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            File arq = new File(PedidoA4.pastaPdf(), "RELATORIO_EQUIPAMENTOS_" + carimbo + ".pdf");
            gerarPdf(titulo, lista, arq);
            try {
                Desktop.getDesktop().open(arq);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(pai, "PDF gerado em:\n" + arq.getAbsolutePath(), "Relatório",
                        JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Erro ao gerar o relatório:\n" + e.getMessage(), "Relatório",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void gerarPdf(String titulo, List<Unidade> lista, File arq) throws Exception {
        File pasta = arq.getParentFile();
        if (pasta != null && !pasta.isDirectory()) pasta.mkdirs();

        Document doc = new Document(PageSize.A4, 28, 28, 30, 36);
        try (FileOutputStream out = new FileOutputStream(arq)) {
            PdfWriter w = PdfWriter.getInstance(doc, out);
            final String emitido = new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date());
            w.setPageEvent(new PdfPageEventHelper() {
                @Override public void onEndPage(PdfWriter wr, Document d) {
                    Font fr = new Font(Font.FontFamily.HELVETICA, 7.5f, Font.NORMAL, BaseColor.GRAY);
                    ColumnText.showTextAligned(wr.getDirectContent(), Element.ALIGN_LEFT,
                            new Phrase("Emitido em " + emitido, fr), d.left(), d.bottom() - 18, 0);
                    ColumnText.showTextAligned(wr.getDirectContent(), Element.ALIGN_RIGHT,
                            new Phrase("Página " + wr.getPageNumber(), fr), d.right(), d.bottom() - 18, 0);
                }
            });
            doc.open();

            Font fTit = new Font(Font.FontFamily.HELVETICA, 14, Font.BOLD);
            Font fSub = new Font(Font.FontFamily.HELVETICA, 9, Font.NORMAL, BaseColor.DARK_GRAY);
            Font fCab = new Font(Font.FontFamily.HELVETICA, 8.5f, Font.BOLD, BaseColor.WHITE);
            Font fTxt = new Font(Font.FontFamily.HELVETICA, 8.5f);

            int comCliente = 0, naFabrica = 0;
            for (Unidade u : lista) {
                if (u.noFornecedor()) naFabrica++;
                else if (!u.disponivel()) comCliente++;
            }
            int disponiveis = lista.size() - comCliente - naFabrica;

            Paragraph t = new Paragraph(titulo, fTit);
            t.setAlignment(Element.ALIGN_CENTER);
            doc.add(t);
            Paragraph s = new Paragraph("Total: " + lista.size() + "   |   Disponíveis: " + disponiveis
                    + "   |   Com cliente: " + comCliente + (naFabrica > 0 ? "   |   Na fábrica: " + naFabrica : ""), fSub);
            s.setAlignment(Element.ALIGN_CENTER);
            s.setSpacingAfter(8);
            doc.add(s);

            String[] cab = {"Nº", "Cód.", "Descrição", "Identificação", "Situação", "Cliente"};
            PdfPTable tab = new PdfPTable(new float[]{5, 8, 37, 12, 12, 26});
            tab.setWidthPercentage(100);
            tab.setHeaderRows(1);
            BaseColor azul = new BaseColor(18, 42, 76);
            for (String c : cab) {
                PdfPCell cel = new PdfPCell(new Phrase(c, fCab));
                cel.setBackgroundColor(azul);
                cel.setPadding(4);
                cel.setHorizontalAlignment(Element.ALIGN_CENTER);
                tab.addCell(cel);
            }
            BaseColor zebra = new BaseColor(242, 244, 247);
            int n = 0;
            for (Unidade u : lista) {
                n++;
                BaseColor fundo = n % 2 == 0 ? zebra : BaseColor.WHITE;
                String cliente = u.noFornecedor() ? "FÁBRICA: " + nvl(u.fornecedorNome) : nvl(u.clienteNome);
                celula(tab, String.valueOf(n), fTxt, fundo, Element.ALIGN_CENTER);
                celula(tab, nvl(u.codigoProduto), fTxt, fundo, Element.ALIGN_CENTER);
                celula(tab, nvl(u.descricao), fTxt, fundo, Element.ALIGN_LEFT);
                celula(tab, nvl(u.identificacao), fTxt, fundo, Element.ALIGN_CENTER);
                celula(tab, u.situacaoTexto(), fTxt, fundo, Element.ALIGN_CENTER);
                celula(tab, cliente, fTxt, fundo, Element.ALIGN_LEFT);
            }
            doc.add(tab);
            doc.close();
        }
    }

    private static void celula(PdfPTable tab, String txt, Font f, BaseColor fundo, int alinh) {
        PdfPCell c = new PdfPCell(new Phrase(txt, f));
        c.setBackgroundColor(fundo);
        c.setPadding(3.5f);
        c.setHorizontalAlignment(alinh);
        c.setBorderColor(new BaseColor(205, 210, 218));
        tab.addCell(c);
    }

    private static String plural(String f) {
        return f.endsWith("S") ? f : f + "S";
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
