package relatoriofiscal;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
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
import relatoriofiscal.RelatorioFiscalRepository.Linha;
import relatoriofiscal.RelatorioFiscalRepository.Resultado;
import relatoriofiscal.RelatorioFiscalRepository.Secao;
import relatoriofiscal.RelatorioFiscalRepository.Situacao;
import relatoriofiscal.RelatorioFiscalRepository.Totais;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;

/**
 * Relatorio Fiscal em PDF (A4 paisagem, iText 5): notas NF-e / NFC-e do periodo,
 * faixas inutilizadas, numeros sem nota, resumo por serie e TOTAL GERAL no final.
 */
public class RelatorioFiscalPdf {

    /** Dados do emitente para o cabecalho. */
    public static class Emitente {
        public String nome = "", cnpj = "", ie = "", ambiente = "";
    }

    private static final BaseColor AZUL = new BaseColor(10, 42, 74);
    private static final BaseColor CINZA_CAB = new BaseColor(225, 230, 238);
    private static final BaseColor LINHA_PAR = new BaseColor(247, 248, 250);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final BaseFont helv, helvB;
    private final Font f7, f7b, f8, f8b, f9b, f10b, f13b, f7cinza, fBranco8b, fChave;
    private final DecimalFormat moeda = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(new Locale("pt", "BR")));
    private final SimpleDateFormat dataHora = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    /** 1.12.0: sintetico = so o resumo de cada serie e o total geral (sem a lista nota a nota). */
    public boolean sintetico;
    /** Titulo no topo de cada pagina. */
    public String titulo = "RELATÓRIO FISCAL - NF-e (55), NFC-e (65) e NFS-e";

    public RelatorioFiscalPdf() throws Exception {
        helv = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        helvB = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        f7 = new Font(helv, 7);
        f7b = new Font(helvB, 7);
        f8 = new Font(helv, 8);
        f8b = new Font(helvB, 8);
        f9b = new Font(helvB, 9, Font.NORMAL, AZUL);
        f10b = new Font(helvB, 10, Font.NORMAL, AZUL);
        f13b = new Font(helvB, 13, Font.NORMAL, AZUL);
        f7cinza = new Font(helv, 6.5f, Font.NORMAL, new BaseColor(90, 90, 90));
        fBranco8b = new Font(helvB, 8, Font.NORMAL, BaseColor.WHITE);
        fChave = new Font(helv, 5.6f, Font.NORMAL, new BaseColor(70, 70, 70));
    }

    // =====================================================================
    public void gerar(Resultado r, Emitente emit, String usuario, File destino) throws Exception {
        Document doc = new Document(PageSize.A4.rotate(), 28, 28, 70, 36);
        PdfWriter w = PdfWriter.getInstance(doc, new FileOutputStream(destino));
        String periodo = r.filtro.dataInicial.format(DIA) + " a " + r.filtro.dataFinal.format(DIA);
        w.setPageEvent(new Moldura(emit, periodo, usuario));
        doc.addTitle("Relatório Fiscal - NF-e / NFC-e / NFS-e - " + periodo);
        doc.addCreator("NewSystem");
        doc.open();

        if (r.secoes.isEmpty()) {
            Paragraph p = new Paragraph("Nenhuma nota fiscal, inutilização ou número no período " + periodo + ".", f10b);
            p.setSpacingBefore(30);
            doc.add(p);
        }

        for (Secao s : r.secoes) {
            doc.add(cabecalhoSecao(s));
            if (!sintetico) doc.add(tabelaNotas(s));
            doc.add(resumoSecao(s));
        }

        // ---------------- total geral (sempre no final, em pagina propria se nao couber)
        PdfPTable geral = totalGeral(r, periodo);
        geral.setKeepTogether(true);
        geral.setSpacingBefore(14);
        doc.add(geral);
        doc.add(observacoes(r));
        doc.add(assinaturas());
        doc.close();
    }

    // =====================================================================
    private PdfPTable cabecalhoSecao(Secao s) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{2.6f, 5.4f});
        t.setWidthPercentage(100);
        t.setSpacingBefore(8);
        t.setSpacingAfter(3);
        t.setKeepTogether(true);
        PdfPCell a = new PdfPCell(new Phrase(s.nfse() ? "NFS-e (nota de serviço - padrão nacional)  -  Série da DPS " + s.serie
                : s.documento() + "  (modelo " + s.modelo + ")  -  Série " + s.serie, fBranco8b));
        a.setBackgroundColor(AZUL);
        a.setBorder(Rectangle.NO_BORDER);
        a.setPadding(5);
        t.addCell(a);
        String info = "Numeração no período: " + s.menorNumero + " a " + s.maiorNumero
                + "     |     " + s.totais.numerosUsados() + " número(s) usados"
                + (s.totais.qtd(Situacao.SEM_NOTA) > 0 ? "  +  " + s.totais.qtd(Situacao.SEM_NOTA) + " sem nota" : "")
                + (s.ultimoNumeroControle > 0 ? "     |     Último nº no sistema: " + s.ultimoNumeroControle : "");
        PdfPCell b = new PdfPCell(new Phrase(info, fBranco8b));
        b.setBackgroundColor(AZUL);
        b.setBorder(Rectangle.NO_BORDER);
        b.setPadding(5);
        b.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(b);
        return t;
    }

    private PdfPTable tabelaNotas(Secao s) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{50, 64, 70, 138, 160, 64, 170, 70});
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        for (String h : new String[]{"Número", "Data", "Situação", s.nfse() ? "Tomador" : "Destinatário", "Chave de acesso",
                s.nfse() ? "Verificação" : "Protocolo", "Observação", "Valor (R$)"}) {
            PdfPCell c = new PdfPCell(new Phrase(h, f7b));
            c.setBackgroundColor(CINZA_CAB);
            c.setPadding(3);
            c.setBorderColor(BaseColor.LIGHT_GRAY);
            if (h.startsWith("Valor")) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            t.addCell(c);
        }
        if (s.linhas.isEmpty()) {
            PdfPCell c = new PdfPCell(new Phrase("(nenhuma linha para listar com os filtros escolhidos - veja o resumo)", f7cinza));
            c.setColspan(8);
            c.setPadding(4);
            t.addCell(c);
            return t;
        }
        int i = 0;
        for (Linha l : s.linhas) {
            BaseColor fundo = corSituacao(l.situacao, i++ % 2 == 0);
            boolean faixa = l.quantidade() > 1;
            celula(t, l.numeroTexto() + (faixa ? "\n(" + l.quantidade() + " números)" : ""), faixa ? f7b : f7, fundo, Element.ALIGN_LEFT);
            celula(t, l.data == null ? "" : dataHora.format(l.data), f7, fundo, Element.ALIGN_LEFT);
            String sit = l.situacao.curto();
            if (l.situacao == Situacao.NAO_AUTORIZADA && !l.status.isEmpty()) sit = l.status.replace('_', ' ');
            celula(t, sit, new Font(helvB, 7, Font.NORMAL, corTexto(l.situacao)), fundo, Element.ALIGN_LEFT);
            String dest = l.nome.isEmpty() ? "" : l.nome;
            if (!l.cpfCnpj.isEmpty()) dest = (dest.isEmpty() ? "" : dest + "\n") + formatarDoc(l.cpfCnpj);
            if (dest.isEmpty() && "65".equals(l.modelo) && (l.situacao == Situacao.AUTORIZADA || l.situacao == Situacao.CANCELADA)) {
                dest = "Consumidor não identificado";
            }
            celula(t, dest, f7, fundo, Element.ALIGN_LEFT);
            celula(t, formatarChave(l.chave), fChave, fundo, Element.ALIGN_LEFT);
            celula(t, l.protocolo, f7, fundo, Element.ALIGN_LEFT);
            celula(t, observacao(l), f7cinza, fundo, Element.ALIGN_LEFT);
            celula(t, l.valor == null ? "" : moeda.format(l.valor), l.situacao == Situacao.AUTORIZADA ? f7b : f7, fundo, Element.ALIGN_RIGHT);
        }
        return t;
    }

    private PdfPTable resumoSecao(Secao s) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{3.4f, 1.1f, 1.5f, 6.0f});
        t.setWidthPercentage(100);
        t.setSpacingBefore(4);
        t.setSpacingAfter(10);
        t.setKeepTogether(true);
        PdfPCell cab = new PdfPCell(new Phrase("Resumo - " + s.documento() + " série " + s.serie, f8b));
        cab.setColspan(4);
        cab.setBackgroundColor(CINZA_CAB);
        cab.setPadding(3);
        cab.setBorderColor(BaseColor.LIGHT_GRAY);
        t.addCell(cab);
        for (Situacao sit : Situacao.values()) {
            int q = s.totais.qtd(sit);
            if (q == 0) continue;
            celula(t, sit.titulo, f8, null, Element.ALIGN_LEFT);
            celula(t, String.valueOf(q), f8b, null, Element.ALIGN_RIGHT);
            BigDecimal v = s.totais.valor(sit);
            celula(t, v.signum() == 0 && !sit.fatura ? "" : "R$ " + moeda.format(v), sit.fatura ? f8b : f8, null, Element.ALIGN_RIGHT);
            celula(t, explicacao(sit), f7cinza, null, Element.ALIGN_LEFT);
        }
        PdfPCell tot = new PdfPCell(new Phrase("Total de números na sequência (" + s.menorNumero + " a " + s.maiorNumero + ")", f8b));
        tot.setPadding(3);
        tot.setBorderColor(BaseColor.LIGHT_GRAY);
        t.addCell(tot);
        int totalNum = s.totais.numerosUsados() + s.totais.qtd(Situacao.SEM_NOTA);
        celula(t, String.valueOf(totalNum), f8b, null, Element.ALIGN_RIGHT);
        celula(t, "R$ " + moeda.format(s.totais.valor(Situacao.AUTORIZADA)), f8b, null, Element.ALIGN_RIGHT);
        celula(t, "Valor = somente notas AUTORIZADAS (canceladas não entram no faturamento).", f7cinza, null, Element.ALIGN_LEFT);
        return t;
    }

    private PdfPTable totalGeral(Resultado r, String periodo) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{3.6f, 0.9f, 1.5f, 0.9f, 1.5f, 0.9f, 1.5f, 0.9f, 1.6f});
        t.setWidthPercentage(100);
        PdfPCell tit = new PdfPCell(new Phrase("TOTAL GERAL DO PERÍODO - " + periodo, f13b));
        tit.setColspan(9);
        tit.setBorder(Rectangle.NO_BORDER);
        tit.setPaddingBottom(7);
        t.addCell(tit);
        String[] cab = {"Situação", "NF-e qtd", "NF-e valor (R$)", "NFC-e qtd", "NFC-e valor (R$)", "NFS-e qtd", "NFS-e valor (R$)",
                "Total qtd", "Total valor (R$)"};
        for (String h : cab) {
            PdfPCell c = new PdfPCell(new Phrase(h, fBranco8b));
            c.setBackgroundColor(AZUL);
            c.setPadding(4);
            c.setHorizontalAlignment(h.equals("Situação") ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            t.addCell(c);
        }
        int i = 0;
        for (Situacao sit : Situacao.values()) {
            BaseColor fundo = i++ % 2 == 0 ? null : LINHA_PAR;
            celula(t, sit.titulo, sit.fatura ? f8b : f8, fundo, Element.ALIGN_LEFT);
            linhaTotais(t, r.totalNfe, sit, fundo);
            linhaTotais(t, r.totalNfce, sit, fundo);
            linhaTotais(t, r.totalNfse, sit, fundo);
            linhaTotais(t, r.totalGeral, sit, fundo);
        }
        // numeros na sequencia
        BaseColor cinza = CINZA_CAB;
        celula(t, "TOTAL DE NÚMEROS (todas as situações)", f8b, cinza, Element.ALIGN_LEFT);
        for (Totais tt : new Totais[]{r.totalNfe, r.totalNfce, r.totalNfse, r.totalGeral}) {
            celula(t, String.valueOf(tt.numerosUsados() + tt.qtd(Situacao.SEM_NOTA)), f8b, cinza, Element.ALIGN_RIGHT);
            celula(t, "", f8, cinza, Element.ALIGN_RIGHT);
        }
        // faturado
        BaseColor verde = new BaseColor(220, 240, 225);
        Font fTot = new Font(helvB, 10, Font.NORMAL, new BaseColor(15, 90, 45));
        celula(t, "TOTAL FATURADO (notas autorizadas)", fTot, verde, Element.ALIGN_LEFT);
        for (Totais tt : new Totais[]{r.totalNfe, r.totalNfce, r.totalNfse, r.totalGeral}) {
            celula(t, String.valueOf(tt.qtd(Situacao.AUTORIZADA)), fTot, verde, Element.ALIGN_RIGHT);
            celula(t, moeda.format(tt.valor(Situacao.AUTORIZADA)), fTot, verde, Element.ALIGN_RIGHT);
        }
        return t;
    }

    private void linhaTotais(PdfPTable t, Totais tt, Situacao sit, BaseColor fundo) {
        int q = tt.qtd(sit);
        celula(t, q == 0 ? "-" : String.valueOf(q), sit.fatura ? f8b : f8, fundo, Element.ALIGN_RIGHT);
        BigDecimal v = tt.valor(sit);
        boolean mostra = sit.fatura || v.signum() != 0;
        celula(t, mostra ? moeda.format(v) : "", sit.fatura ? f8b : f8, fundo, Element.ALIGN_RIGHT);
    }

    private Paragraph observacoes(Resultado r) {
        Paragraph p = new Paragraph();
        p.setSpacingBefore(8);
        p.setLeading(10);
        p.setKeepTogether(true);
        p.add(new Phrase("Observações para a contabilidade:\n", f8b));
        p.add(new Phrase("• Valor faturado = somente notas AUTORIZADAS. Notas CANCELADAS aparecem com o valor apenas para conferência.\n", f7));
        p.add(new Phrase("• INUTILIZADAS / inativadas: números que não geraram nota (faixas inutilizadas na SEFAZ, com protocolo, ou "
                + "marcados como inativos no sistema).\n", f7));
        int semNota = r.totalGeral.qtd(Situacao.SEM_NOTA);
        int naoAut = r.totalGeral.qtd(Situacao.NAO_AUTORIZADA);
        if (semNota > 0) {
            p.add(new Phrase("• ATENÇÃO: " + semNota + " número(s) SEM NOTA dentro da sequência do período. "
                    + "Se não forem usados, precisam ser INUTILIZADOS na SEFAZ (Vendas > Ferramentas SEFAZ > Inutilizar números).\n",
                    new Font(helvB, 7, Font.NORMAL, new BaseColor(170, 80, 0))));
        }
        if (naoAut > 0) {
            p.add(new Phrase("• ATENÇÃO: " + naoAut + " número(s) NÃO AUTORIZADOS (rejeitados / pendentes / sem resposta). "
                    + "Confira a situação no portal da SEFAZ; se não existirem lá, devem ser reaproveitados ou inutilizados.\n",
                    new Font(helvB, 7, Font.NORMAL, new BaseColor(150, 110, 0))));
        }
        if (!r.filtro.listarNaoAutorizadas) {
            p.add(new Phrase("• As notas não autorizadas foram omitidas da listagem (só entram no resumo).\n", f7cinza));
        }
        if (!r.filtro.listarSemNota) {
            p.add(new Phrase("• Os números sem nota foram omitidos da listagem (só entram no resumo).\n", f7cinza));
        }
        p.add(new Phrase("• Fonte: notas emitidas por este sistema (tabela nfce_notas" + (r.banco.isEmpty() ? "" : ", banco " + r.banco)
                + ") e inutilizações registradas (numeracao_inutilizada). Confira com o XML / portal da SEFAZ.", f7cinza));
        return p;
    }

    private PdfPTable assinaturas() {
        PdfPTable t = new PdfPTable(new float[]{1, 0.3f, 1});
        t.setWidthPercentage(70);
        t.setSpacingBefore(36);
        t.setKeepTogether(true);
        for (String s : new String[]{"Responsável pela emissão", "", "Contabilidade - conferido em ___/___/______"}) {
            PdfPCell c = new PdfPCell(new Phrase(s, f8));
            c.setBorder(s.isEmpty() ? Rectangle.NO_BORDER : Rectangle.TOP);
            c.setHorizontalAlignment(Element.ALIGN_CENTER);
            c.setPaddingTop(3);
            t.addCell(c);
        }
        return t;
    }

    // =====================================================================
    private void celula(PdfPTable t, String texto, Font f, BaseColor fundo, int alinhamento) {
        PdfPCell c = new PdfPCell(new Phrase(texto == null ? "" : texto, f));
        c.setPadding(2.5f);
        c.setBorderColor(BaseColor.LIGHT_GRAY);
        c.setHorizontalAlignment(alinhamento);
        if (fundo != null) c.setBackgroundColor(fundo);
        t.addCell(c);
    }

    private static BaseColor corSituacao(Situacao s, boolean par) {
        switch (s) {
            case CANCELADA: return new BaseColor(253, 232, 232);
            case INUTILIZADA: return new BaseColor(236, 236, 236);
            case DENEGADA: case DESCARTADA: return new BaseColor(243, 234, 250);
            case NAO_AUTORIZADA: return new BaseColor(255, 249, 220);
            case SEM_NOTA: return new BaseColor(255, 236, 214);
            default: return par ? null : LINHA_PAR;
        }
    }

    private static BaseColor corTexto(Situacao s) {
        switch (s) {
            case AUTORIZADA: return new BaseColor(15, 100, 50);
            case CANCELADA: return new BaseColor(180, 30, 30);
            case INUTILIZADA: return new BaseColor(80, 80, 80);
            case SEM_NOTA: return new BaseColor(170, 80, 0);
            case NAO_AUTORIZADA: return new BaseColor(140, 100, 0);
            default: return new BaseColor(100, 40, 130);
        }
    }

    private static String explicacao(Situacao s) {
        switch (s) {
            case AUTORIZADA: return "Notas válidas: entram no faturamento.";
            case CANCELADA: return "Canceladas na SEFAZ (evento 110111). Não entram no faturamento.";
            case INUTILIZADA: return "Números inutilizados na SEFAZ ou inativados no sistema. Não geraram nota.";
            case DENEGADA: return "Uso denegado pela SEFAZ.";
            case DESCARTADA: return "A SEFAZ informou que o número já existia (duplicidade). Conferir no portal.";
            case NAO_AUTORIZADA: return "Rejeitadas / pendentes / sem resposta: conferir na SEFAZ.";
            default: return "Sem nota no sistema: usar ou inutilizar na SEFAZ.";
        }
    }

    private static String observacao(Linha l) {
        String m = l.motivo == null ? "" : l.motivo.trim();
        if (l.situacao == Situacao.AUTORIZADA) {
            // motivo da autorizacao ("100 - Autorizado o uso...") nao interessa ao contador
            if (m.startsWith("100") || m.toUpperCase(Locale.ROOT).startsWith("AUTORIZAD")) m = "";
        }
        return m.length() > 160 ? m.substring(0, 157) + "..." : m;
    }

    static String formatarDoc(String d) {
        String s = d == null ? "" : d.replaceAll("\\D", "");
        if (s.length() == 11) return s.substring(0, 3) + "." + s.substring(3, 6) + "." + s.substring(6, 9) + "-" + s.substring(9);
        if (s.length() == 14) return s.substring(0, 2) + "." + s.substring(2, 5) + "." + s.substring(5, 8) + "/" + s.substring(8, 12) + "-" + s.substring(12);
        return d == null ? "" : d;
    }

    static String formatarChave(String c) {
        if (c == null || c.length() != 44) return c == null ? "" : c;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 44; i += 4) sb.append(i == 0 ? "" : " ").append(c, i, i + 4);
        return sb.toString();
    }

    // =====================================================================
    /** Cabecalho e rodape de todas as paginas ("Pagina x de y"). */
    private class Moldura extends PdfPageEventHelper {
        private final Emitente emit;
        private final String periodo, usuario;
        private PdfTemplate totalPaginas;

        Moldura(Emitente emit, String periodo, String usuario) {
            this.emit = emit;
            this.periodo = periodo;
            this.usuario = usuario == null ? "" : usuario;
        }

        @Override
        public void onOpenDocument(PdfWriter w, Document d) {
            totalPaginas = w.getDirectContent().createTemplate(40, 12);
        }

        @Override
        public void onEndPage(PdfWriter w, Document d) {
            PdfContentByte cb = w.getDirectContent();
            Rectangle pg = d.getPageSize();
            float esq = d.left(), dir = d.right(), topo = pg.getTop() - 24;

            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT,
                    new Phrase(titulo, f13b), esq, topo, 0);
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT,
                    new Phrase("Período: " + periodo, f10b), dir, topo, 0);
            String linha2 = (emit.nome.isEmpty() ? "" : emit.nome + "   ")
                    + (emit.cnpj.isEmpty() ? "" : "CNPJ " + formatarDoc(emit.cnpj) + "   ")
                    + (emit.ie.isEmpty() ? "" : "IE " + emit.ie);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(linha2, f8), esq, topo - 14, 0);
            if (!emit.ambiente.isEmpty()) {
                boolean homolog = emit.ambiente.toUpperCase(Locale.ROOT).contains("HOMOLOG");
                ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, new Phrase("Ambiente: " + emit.ambiente,
                        homolog ? new Font(helvB, 8, Font.NORMAL, new BaseColor(180, 30, 30)) : f8), dir, topo - 14, 0);
            }
            cb.setColorStroke(AZUL);
            cb.setLineWidth(1f);
            cb.moveTo(esq, topo - 20);
            cb.lineTo(dir, topo - 20);
            cb.stroke();

            // rodape
            float base = pg.getBottom() + 18;
            cb.setColorStroke(BaseColor.LIGHT_GRAY);
            cb.setLineWidth(0.5f);
            cb.moveTo(esq, base + 9);
            cb.lineTo(dir, base + 9);
            cb.stroke();
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase("Gerado em " + dataHora.format(new Date())
                    + (usuario.isEmpty() ? "" : " por " + usuario) + " - NewSystem", f7cinza), esq, base, 0);
            String pag = "Página " + w.getPageNumber() + " de ";
            float largura = helv.getWidthPoint(pag, 7);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(pag, f7), dir - largura - 18, base, 0);
            cb.addTemplate(totalPaginas, dir - 18, base);
        }

        @Override
        public void onCloseDocument(PdfWriter w, Document d) {
            ColumnText.showTextAligned(totalPaginas, Element.ALIGN_LEFT,
                    new Phrase(String.valueOf(w.getPageNumber()), f7), 0, 0, 0);
        }
    }
}
