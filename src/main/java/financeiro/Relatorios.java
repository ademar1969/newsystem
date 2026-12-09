package financeiro;

import com.itextpdf.text.BaseColor;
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

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Relatorios em PDF (A4):
 *  - Vendas por periodo (pre-vendas finalizadas/faturadas), com totais por forma de pagamento;
 *  - NF-e emitidas por periodo, com totais por situacao;
 *  - Vendas por produto (quantidade e valor, ja com o desconto geral rateado).
 */
public final class Relatorios {

    private static final Font F7 = new Font(Font.FontFamily.HELVETICA, 7.5f);
    private static final Font F7B = new Font(Font.FontFamily.HELVETICA, 7.5f, Font.BOLD);
    private static final Font F8B = new Font(Font.FontFamily.HELVETICA, 8.5f, Font.BOLD);
    private static final Font F9 = new Font(Font.FontFamily.HELVETICA, 9);
    private static final Font F13B = new Font(Font.FontFamily.HELVETICA, 13, Font.BOLD, new BaseColor(31, 78, 140));
    private static final BaseColor CINZA = new BaseColor(235, 239, 245);
    private static final SimpleDateFormat DIA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DH = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private Relatorios() { }

    // =====================================================================
    // FINANCEIRO
    // =====================================================================

    /** Lista de contas a pagar / a receber exatamente como esta na tela (filtro ja aplicado). */
    public static File titulos(String tipo, java.util.List<Titulo> lista, String filtro, Date de, Date ate) throws Exception {
        boolean pagar = Titulo.PAGAR.equals(tipo);
        Doc d = new Doc((pagar ? "Contas a pagar" : "Contas a receber") + "  -  " + filtro, de, ate, pagar ? "contas_pagar" : "contas_receber");
        PdfPTable t = d.tabela(new float[]{9, 6, 25, 10, 6, 17, 10, 10, 10}, "Vencto.", "Dias", pagar ? "Fornecedor / favorecido" : "Cliente",
                "Documento", "Parc.", "Descrição", "Valor", pagar ? "Pago" : "Recebido", "Saldo");
        BigDecimal tv = BigDecimal.ZERO, tp = BigDecimal.ZERO, ts = BigDecimal.ZERO, venc = BigDecimal.ZERO;
        int n = 0;
        for (Titulo x : lista) {
            boolean canc = Titulo.CANCELADO.equals(x.status);
            int dias = x.dias();
            d.linha(t, canc, DIA.format(x.vencimento), x.emAberto() && dias != 0 ? String.valueOf(dias) : "", x.pessoa, x.documento,
                    x.parcelaTexto(), x.descricao.isEmpty() ? x.categoria : x.descricao, Fmt.moeda(x.valor), Fmt.moeda(x.valorPago), Fmt.moeda(x.saldo()));
            if (canc) continue;
            n++;
            tv = tv.add(x.valor);
            tp = tp.add(x.valorPago);
            ts = ts.add(x.saldo());
            if (x.vencido()) venc = venc.add(x.saldo());
        }
        d.vazio(t, lista.size());
        d.doc.add(t);
        Map<String, String> ind = new LinkedHashMap<>();
        ind.put("Títulos", String.valueOf(n));
        ind.put("Valor", Fmt.reais(tv));
        ind.put(pagar ? "Pago" : "Recebido", Fmt.reais(tp));
        ind.put("Saldo em aberto", Fmt.reais(ts));
        ind.put("Vencido", Fmt.reais(venc));
        d.indicadores(ind);
        return d.fechar();
    }

    /** Fluxo de caixa por dia. linhas: {data(String), aReceber, aPagar, recebido, pago, saldoDia, acumulado}. */
    public static File fluxo(Date de, Date ate, BigDecimal saldoInicial, java.util.List<Object[]> linhas, BigDecimal[] totais) throws Exception {
        Doc d = new Doc("Fluxo de caixa", de, ate, "fluxo_caixa");
        PdfPTable t = d.tabela(new float[]{16, 14, 14, 14, 14, 14, 14}, "Dia", "A receber", "A pagar", "Recebido", "Pago", "Saldo do dia", "Saldo acumulado");
        d.linha(t, false, "Saldo inicial", "", "", "", "", "", Fmt.moeda(saldoInicial));
        for (Object[] o : linhas) {
            String[] v = new String[7];
            v[0] = String.valueOf(o[0]);
            for (int i = 1; i < 7; i++) v[i] = o[i] == null ? "" : Fmt.moeda((BigDecimal) o[i]);
            d.linha(t, false, v);
        }
        d.doc.add(t);
        Map<String, String> ind = new LinkedHashMap<>();
        ind.put("Saldo inicial", Fmt.reais(saldoInicial));
        ind.put("Entradas (previstas + realizadas)", Fmt.reais(totais[0]));
        ind.put("Saídas (previstas + realizadas)", Fmt.reais(totais[1]));
        ind.put("Saldo final", Fmt.reais(totais[2]));
        d.indicadores(ind);
        return d.fechar();
    }

    /** Relatorio de graficos do fluxo de caixa: indicadores + graficos de barras + tabelas por categoria. */
    public static File fluxoGraficos(Date de, Date ate, BigDecimal saldoInicial, BigDecimal[] totais, java.awt.image.BufferedImage[] graficos,
                                     Map<String, BigDecimal> catPagar, Map<String, BigDecimal> catReceber) throws Exception {
        Doc d = new Doc("Fluxo de caixa - gráficos", de, ate, "fluxo_graficos");
        Map<String, String> ind = new LinkedHashMap<>();
        ind.put("Saldo inicial", Fmt.reais(saldoInicial));
        ind.put("Entradas", Fmt.reais(totais[0]));
        ind.put("Saídas", Fmt.reais(totais[1]));
        ind.put("Saldo final previsto", Fmt.reais(totais[2]));
        d.indicadores(ind);
        float largura = PageSize.A4.getWidth() - 48;
        for (int i = 0; i < graficos.length; i++) {
            if (i == 2) d.doc.newPage();
            Image img = Image.getInstance(graficos[i], null);
            img.scaleToFit(largura, 330);
            img.setSpacingBefore(10);
            d.doc.add(img);
        }
        for (int k = 0; k < 2; k++) {
            Map<String, BigDecimal> m = k == 0 ? catPagar : catReceber;
            if (m.isEmpty()) continue;
            BigDecimal tot = BigDecimal.ZERO;
            for (BigDecimal v : m.values()) tot = tot.add(v);
            PdfPTable r = d.resumo(k == 0 ? "Saídas por categoria" : "Entradas por categoria", "Categoria", "", "Valor", "%");
            for (Map.Entry<String, BigDecimal> e : m.entrySet()) d.linhaResumo(r, e.getKey(), "", Fmt.moeda(e.getValue()), pct(e.getValue(), tot));
            d.totalResumo(r, "TOTAL", "", Fmt.moeda(tot), "100,0%");
            d.doc.add(r);
        }
        return d.fechar();
    }

    // =====================================================================
    // GENERICO (relatorios gerenciais 1.9)
    // =====================================================================

    /**
     * Relatorio generico: indicadores, imagens (graficos) e uma tabela. Linha cujo 1o texto comeca com "**" sai em
     * negrito com fundo cinza (subtotal / total); com "##" vira um titulo de grupo ocupando a linha inteira.
     * Colunas cujo indice esta em direita ficam alinhadas a direita.
     */
    public static File generico(String titulo, String subtitulo, String nome, Map<String, String> indicadores, java.util.List<java.awt.image.BufferedImage> imagens,
                                String[] colunas, float[] larguras, java.util.List<String[]> linhas, int[] direita, String rodape) throws Exception {
        Doc d = new Doc(titulo, subtitulo, nome);
        if (indicadores != null && !indicadores.isEmpty()) d.indicadores(indicadores);
        if (imagens != null) {
            float largura = PageSize.A4.getWidth() - 48;
            for (java.awt.image.BufferedImage bi : imagens) {
                Image img = Image.getInstance(bi, null);
                img.scaleToFit(largura, 300);
                img.setSpacingBefore(8);
                d.doc.add(img);
                d.cupom.centro("(gráfico disponível só no PDF)", Cupom.Tamanho.PEQUENO, false);
            }
        }
        if (colunas != null) {
            PdfPTable t = d.tabela(larguras, colunas);
            t.setSpacingBefore(10);
            java.util.Set<Integer> dir = new java.util.HashSet<>();
            if (direita != null) for (int i : direita) dir.add(i);
            Font fb = F7B;
            for (String[] l : linhas) {
                boolean grupo = l.length > 0 && l[0] != null && l[0].startsWith("##");
                boolean neg = l.length > 0 && l[0] != null && l[0].startsWith("**");
                if (grupo) {
                    d.cupom.separador();
                    d.cupom.texto(l[0].substring(2), Cupom.Alinha.ESQUERDA, Cupom.Tamanho.PEQUENO, true);
                    PdfPCell c = new PdfPCell(new Phrase(l[0].substring(2), F8B));
                    c.setColspan(colunas.length);
                    c.setPadding(4);
                    c.setBorder(Rectangle.BOTTOM);
                    c.setBorderColor(BaseColor.GRAY);
                    t.addCell(c);
                    continue;
                }
                String[] copia = new String[colunas.length];
                for (int i = 0; i < colunas.length; i++) copia[i] = i < l.length && l[i] != null ? l[i] : "";
                if (neg) copia[0] = copia[0].substring(2);
                d.linhaCupom(copia, neg, false);
                for (int i = 0; i < colunas.length; i++) {
                    String v = i < l.length && l[i] != null ? l[i] : "";
                    if (i == 0 && neg) v = v.substring(2);
                    PdfPCell c = new PdfPCell(new Phrase(v, neg ? fb : F7));
                    c.setPadding(2.5f);
                    c.setBorderColor(BaseColor.LIGHT_GRAY);
                    if (neg) c.setBackgroundColor(CINZA);
                    if (dir.contains(i)) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    t.addCell(c);
                }
            }
            d.vazio(t, linhas.size());
            d.doc.add(t);
        }
        if (rodape != null && !rodape.isEmpty()) {
            d.cupom.separador();
            d.cupom.texto(rodape, Cupom.Alinha.ESQUERDA, Cupom.Tamanho.PEQUENO, false);
            Paragraph obs = new Paragraph(rodape, F7);
            obs.setSpacingBefore(6);
            d.doc.add(obs);
        }
        return d.fechar();
    }

    private static BigDecimal z(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    private static String n(String s) { return s == null ? "" : s; }

    private static String pct(BigDecimal v, BigDecimal total) {
        if (total.signum() == 0) return "";
        return v.multiply(new BigDecimal(100)).divide(total, 1, RoundingMode.HALF_UP).toString().replace('.', ',') + "%";
    }

    /** Documento com cabecalho (logo, empresa, titulo, periodo) e rodape com pagina. */
    private static final class Doc {
        final Document doc = new Document(PageSize.A4, 28, 28, 30, 32);
        final File arquivo;
        /** Mesmo relatorio em linhas de cupom (impressora termica 80 mm). */
        final Cupom cupom = new Cupom();

        Doc(String titulo, Date de, Date ate, String nome) throws Exception {
            this(titulo, "Período: " + DIA.format(de) + " a " + DIA.format(ate), nome + "_" + new SimpleDateFormat("yyyyMMdd").format(de) + "_"
                    + new SimpleDateFormat("yyyyMMdd").format(ate));
        }

        Doc(String titulo, String subtitulo, String nome) throws Exception {
            File pasta = new File(Conexao.pastaParaNovoArquivo(), "relatorios");
            if (!pasta.isDirectory()) pasta.mkdirs();
            arquivo = new File(pasta, nome + "_" + new SimpleDateFormat("yyyyMMdd_HHmmssSSS").format(new Date()) + ".pdf");
            cabecalhoCupom(titulo, subtitulo);
            PdfWriter w = PdfWriter.getInstance(doc, new FileOutputStream(arquivo));
            final String emissao = "Emitido em " + DH.format(new Date()) + " por " + Sessao.login() + "  ·  NewSystem";
            w.setPageEvent(new PdfPageEventHelper() {
                @Override public void onEndPage(PdfWriter wr, Document d) {
                    PdfContentByte cb = wr.getDirectContent();
                    float l = d.left(), r = d.right(), top = d.getPageSize().getHeight() - 14;
                    cb.saveState();
                    cb.setColorFill(DocumentoComercial.MARINHO);
                    cb.rectangle(l, top, r - l, 5);
                    cb.fill();
                    cb.setColorFill(DocumentoComercial.MARINHO_CLARO);
                    cb.rectangle(l, top - 2, r - l, 2);
                    cb.fill();
                    cb.setColorStroke(DocumentoComercial.LINHA);
                    cb.setLineWidth(0.5f);
                    cb.moveTo(l, 25);
                    cb.lineTo(r, 25);
                    cb.stroke();
                    cb.restoreState();
                    ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(emissao, DocumentoComercial.MINI), l, 16, 0);
                    ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, new Phrase("Página " + wr.getPageNumber(), DocumentoComercial.MINI), r, 16, 0);
                }
            });
            doc.open();

            // cabecalho: logo + empresa a esquerda, quadro marinho com o titulo do relatorio a direita
            PdfPTable cab = new PdfPTable(new float[]{58, 42});
            cab.setWidthPercentage(100);
            cab.setSpacingAfter(10);
            PdfPTable emp;
            Image logo = null;
            try {
                File lf = Emitente.arquivo();
                if (lf != null) {
                    logo = Image.getInstance(lf.getAbsolutePath());
                    logo.scaleToFit(60, 46);
                }
            } catch (Exception ignorado) { }
            PdfPCell dados = new PdfPCell();
            dados.setBorder(Rectangle.NO_BORDER);
            dados.setPadding(0);
            try {
                Emitente e = Emitente.carregar();
                String fant = e.fantasia.isEmpty() ? e.nome : e.fantasia;
                Paragraph p1 = new Paragraph(fant.toUpperCase(), new Font(Font.FontFamily.HELVETICA, 14, Font.BOLD, DocumentoComercial.MARINHO));
                p1.setLeading(17);
                dados.addElement(p1);
                Paragraph p2 = new Paragraph((e.fantasia.isEmpty() ? "" : e.nome + "\n") + "CNPJ: " + Fmt.documento(e.cnpj) + (e.ie.isEmpty() ? "" : "     IE: " + e.ie),
                        new Font(Font.FontFamily.HELVETICA, 7.5f, Font.NORMAL, DocumentoComercial.CINZA));
                p2.setLeading(9.5f);
                dados.addElement(p2);
            } catch (Exception ignorado) { }
            if (logo != null) {
                emp = new PdfPTable(new float[]{20, 80});
                PdfPCell cl = new PdfPCell(logo, false);
                cl.setBorder(Rectangle.NO_BORDER);
                cl.setVerticalAlignment(Element.ALIGN_MIDDLE);
                emp.addCell(cl);
            } else {
                emp = new PdfPTable(1);
            }
            emp.setWidthPercentage(100);
            emp.addCell(dados);
            PdfPCell ce = new PdfPCell();
            ce.setBorder(Rectangle.NO_BORDER);
            ce.setPadding(0);
            ce.setPaddingTop(4);
            ce.addElement(emp);
            cab.addCell(ce);
            PdfPCell ct = new PdfPCell();
            ct.setBorder(Rectangle.NO_BORDER);
            ct.setBackgroundColor(DocumentoComercial.MARINHO);
            ct.setPadding(8);
            ct.setPaddingBottom(10);
            Paragraph t1 = new Paragraph(titulo.toUpperCase(), new Font(Font.FontFamily.HELVETICA, 11, Font.BOLD, BaseColor.WHITE));
            t1.setLeading(14);
            ct.addElement(t1);
            Paragraph t2 = new Paragraph(subtitulo, new Font(Font.FontFamily.HELVETICA, 7.5f, Font.NORMAL, new BaseColor(0xC9, 0xD6, 0xE8)));
            t2.setLeading(10);
            ct.addElement(t2);
            cab.addCell(ct);
            doc.add(cab);
        }

        private void cabecalhoCupom(String titulo, String subtitulo) {
            Cupom.Tamanho P = Cupom.Tamanho.PEQUENO, N = Cupom.Tamanho.NORMAL;
            cupom.logo();
            try {
                Emitente e = Emitente.carregar();
                cupom.centro((e.fantasia.isEmpty() ? e.nome : e.fantasia).toUpperCase(), N, true);
                cupom.centro("CNPJ: " + Fmt.documento(e.cnpj), P, false);
            } catch (Exception ignorado) { }
            cupom.separador();
            cupom.centro(titulo.toUpperCase(), N, true);
            if (subtitulo != null && !subtitulo.isEmpty()) cupom.centro(subtitulo, P, false);
            cupom.centro("Emitido em " + DH.format(new Date()) + " por " + Sessao.login(), P, false);
        }

        /** Linha da tabela no cupom: colunas da esquerda juntas, a ultima a direita. */
        void linhaCupom(String[] valores, boolean negrito, boolean apagada) {
            if (valores.length == 0) return;
            StringBuilder esq = new StringBuilder();
            for (int i = 0; i < valores.length - 1; i++) {
                String v = valores[i] == null ? "" : valores[i].trim();
                if (!v.isEmpty()) esq.append(esq.length() == 0 ? "" : "  ").append(v);
            }
            if (apagada) esq.append("  (cancelada)");
            String dir = valores[valores.length - 1] == null ? "" : valores[valores.length - 1];
            cupom.par(esq.toString(), dir, Cupom.Tamanho.PEQUENO, negrito);
        }

        PdfPTable tabela(float[] larguras, String... titulos) {
            cupom.separador();
            cupom.par(String.join("  ", java.util.Arrays.copyOf(titulos, Math.max(0, titulos.length - 1))),
                    titulos.length == 0 ? "" : titulos[titulos.length - 1], Cupom.Tamanho.PEQUENO, true);
            cupom.separador();
            PdfPTable t = new PdfPTable(larguras);
            t.setWidthPercentage(100);
            t.setHeaderRows(1);
            for (String s : titulos) {
                PdfPCell c = new PdfPCell(new Phrase(s, new Font(Font.FontFamily.HELVETICA, 7, Font.BOLD, BaseColor.WHITE)));
                c.setBackgroundColor(DocumentoComercial.MARINHO);
                c.setBorderColor(DocumentoComercial.MARINHO);
                c.setPadding(4);
                t.addCell(c);
            }
            return t;
        }

        /** 1.39.6: linha inteira com a chave de acesso (para consulta na SEFAZ / gov.br). */
        void chave(PdfPTable t, String rotulo, String chave) {
            if (chave == null || chave.trim().isEmpty()) return;
            StringBuilder b = new StringBuilder();
            String k = chave.trim();
            for (int i = 0; i < k.length(); i++) {
                if (i > 0 && i % 4 == 0) b.append(' ');
                b.append(k.charAt(i));
            }
            cupom.texto(k, Cupom.Alinha.ESQUERDA, Cupom.Tamanho.PEQUENO, false);
            PdfPCell c = new PdfPCell(new Phrase(rotulo + ": " + b, new Font(Font.FontFamily.COURIER, 7, Font.NORMAL, BaseColor.DARK_GRAY)));
            c.setColspan(t.getNumberOfColumns());
            c.setPadding(2f);
            c.setPaddingLeft(12f);
            c.setBorderColor(BaseColor.LIGHT_GRAY);
            c.setBorderWidthTop(0);
            t.addCell(c);
        }

        void linha(PdfPTable t, boolean apagada, String... valores) {
            linhaCupom(valores, false, apagada);
            Font f = apagada ? new Font(Font.FontFamily.HELVETICA, 7.5f, Font.STRIKETHRU, BaseColor.GRAY) : F7;
            for (int i = 0; i < valores.length; i++) {
                String v = valores[i] == null ? "" : valores[i];
                PdfPCell c = new PdfPCell(new Phrase(v, f));
                c.setPadding(2.5f);
                c.setBorderColor(BaseColor.LIGHT_GRAY);
                if (i == valores.length - 1 || v.matches("[-0-9.,%]+")) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
                t.addCell(c);
            }
        }

        void vazio(PdfPTable t, int linhas) {
            if (linhas > 0) return;
            cupom.centro("Nenhum registro no período.", Cupom.Tamanho.PEQUENO, false);
            PdfPCell c = new PdfPCell(new Phrase("Nenhum registro no período.", F7));
            c.setColspan(t.getNumberOfColumns());
            c.setPadding(6);
            c.setHorizontalAlignment(Element.ALIGN_CENTER);
            t.addCell(c);
        }

        PdfPTable resumo(String titulo, String... col) {
            PdfPTable r = new PdfPTable(new float[]{40, 15, 25, 20});
            r.setWidthPercentage(60);
            r.setHorizontalAlignment(Element.ALIGN_LEFT);
            r.setSpacingBefore(12);
            cupom.separador();
            cupom.texto(titulo.toUpperCase(), Cupom.Alinha.ESQUERDA, Cupom.Tamanho.PEQUENO, true);
            PdfPCell tc = new PdfPCell(new Phrase(titulo, F8B));
            tc.setColspan(4);
            tc.setBorder(Rectangle.NO_BORDER);
            tc.setPaddingBottom(4);
            r.addCell(tc);
            for (String s : col) {
                PdfPCell c = new PdfPCell(new Phrase(s, F7B));
                c.setBackgroundColor(CINZA);
                c.setPadding(3);
                r.addCell(c);
            }
            return r;
        }

        void linhaResumo(PdfPTable r, String... v) {
            linha(r, false, v);
        }

        void totalResumo(PdfPTable r, String... v) {
            linhaCupom(v, true, false);
            for (int i = 0; i < v.length; i++) {
                PdfPCell c = new PdfPCell(new Phrase(v[i], F7B));
                c.setPadding(3);
                c.setBackgroundColor(CINZA);
                if (i > 0) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
                r.addCell(c);
            }
        }

        void indicadores(Map<String, String> m) throws Exception {
            cupom.separador();
            for (Map.Entry<String, String> e : m.entrySet()) cupom.par(e.getKey(), e.getValue(), Cupom.Tamanho.NORMAL, true);
            PdfPTable t = new PdfPTable(m.size());
            t.setWidthPercentage(100);
            t.setSpacingBefore(12);
            for (Map.Entry<String, String> e : m.entrySet()) {
                PdfPCell c = new PdfPCell();
                c.setPadding(6);
                c.setBorderColor(BaseColor.LIGHT_GRAY);
                c.addElement(new Paragraph(e.getKey(), F7));
                c.addElement(new Paragraph(e.getValue(), F13B));
                t.addCell(c);
            }
            doc.add(t);
        }

        File fechar() {
            doc.close();
            cupom.separador();
            return arquivo;
        }
    }
}
