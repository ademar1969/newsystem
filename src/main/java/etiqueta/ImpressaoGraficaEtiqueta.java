package etiqueta;

import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.PrintRequestAttributeSet;
import javax.print.attribute.standard.JobName;
import javax.print.attribute.standard.MediaPrintableArea;
import java.awt.*;
import java.awt.print.*;
import java.util.List;
import java.util.Locale;

/**
 * Impressao das etiquetas pelo DRIVER da impressora no Windows (modo grafico): serve para qualquer impressora
 * de etiquetas com driver instalado (Elgin, Argox, Zebra, Bematech...) e ate impressora comum.
 * Cada LINHA do rolo e uma pagina: largura = colunas x largura + espacos entre colunas; altura = a da etiqueta
 * (+ a distancia entre etiquetas no papel continuo). Corte "em cada etiqueta" = um trabalho por linha
 * (no driver, deixe o corte "ao final do trabalho/documento").
 */
public final class ImpressaoGraficaEtiqueta {

    private ImpressaoGraficaEtiqueta() { }

    /** Pontos de impressao do Java (1/72 de polegada) por milimetro. */
    static final double PT_POR_MM = 72.0 / 25.4;

    public static int imprimir(ConfigEtiqueta cfg, List<ImpressoraEtiqueta.Dados> lista) throws Exception {
        final List<List<ImpressoraEtiqueta.Dados>> linhas = ImpressoraEtiqueta.linhas(lista, cfg.colunas());
        if (linhas.isEmpty()) return 0;

        PrintService ps = servico(cfg.impressora);
        if (ps == null) throw new Exception("Impressora \"" + cfg.impressora + "\" não encontrada no Windows.\n"
                + "Confira o nome em Etiquetas > Impressora.");

        final double wEtq = cfg.larguraEtiquetaMm() * PT_POR_MM, hEtq = cfg.alturaMm * PT_POR_MM;
        final double passo = (cfg.larguraEtiquetaMm() + Math.max(0, cfg.espacoColunasMm)) * PT_POR_MM;
        final double wPag = cfg.larguraLinhaMm() * PT_POR_MM;
        final double hPagMm = cfg.alturaMm + (cfg.continuo() ? cfg.distanciaMm : 0);
        final double hPag = hPagMm * PT_POR_MM;
        Paper papel = new Paper();
        papel.setSize(wPag, hPag);
        papel.setImageableArea(0, 0, wPag, hPag);
        final PageFormat pf = new PageFormat();
        pf.setPaper(papel);
        // retrato sempre: nas impressoras de etiqueta a "pagina" e a propria linha de etiquetas,
        // mesmo quando a largura e maior que a altura
        pf.setOrientation(PageFormat.PORTRAIT);
        // margens da configuracao estao em pontos da impressora (dpi): converte para 1/72"
        final double mx = cfg.margemX * 72.0 / Math.max(72, cfg.dpi);
        final double my = cfg.margemY * 72.0 / Math.max(72, cfg.dpi);

        boolean umTrabalhoPorLinha = "CADA".equals(cfg.corte) && linhas.size() > 1;
        int inicio = 0;
        while (inicio < linhas.size()) {
            final int de = inicio;
            final int ate = umTrabalhoPorLinha ? inicio + 1 : linhas.size();
            Printable desenho = (g, formato, pagina) -> {
                int idx = de + pagina;
                if (idx >= ate) return Printable.NO_SUCH_PAGE;
                Graphics2D g2 = (Graphics2D) g;
                g2.translate(formato.getImageableX(), formato.getImageableY());
                g2.setColor(Color.WHITE);
                g2.fill(new java.awt.geom.Rectangle2D.Double(0, 0, wPag, hPag));
                List<ImpressoraEtiqueta.Dados> linha = linhas.get(idx);
                for (int c = 0; c < linha.size(); c++) {
                    DesenhoEtiqueta.desenhar(g2, cfg, linha.get(c), c * passo, 0, wEtq, hEtq, mx, my);
                }
                return Printable.PAGE_EXISTS;
            };
            PrinterJob job = PrinterJob.getPrinterJob();
            job.setPrintService(ps);
            job.setJobName("Etiquetas NewSystem");
            Book livro = new Book();
            livro.append(desenho, pf, ate - de);
            job.setPageable(livro);
            PrintRequestAttributeSet at = new HashPrintRequestAttributeSet();
            at.add(new JobName("Etiquetas NewSystem", Locale.getDefault()));
            at.add(new MediaPrintableArea(0, 0, (float) cfg.larguraLinhaMm(), (float) hPagMm, MediaPrintableArea.MM));
            job.print(at);
            inicio = ate;
        }
        int total = 0;
        for (List<ImpressoraEtiqueta.Dados> l : linhas) total += l.size();
        return total;
    }

    /** Impressora instalada pelo nome (igual, sem diferenciar maiusculas; ou que contenha o nome). */
    static PrintService servico(String nome) {
        String n = nome == null ? "" : nome.trim();
        if (n.isEmpty()) return PrintServiceLookup.lookupDefaultPrintService();
        PrintService[] todas = PrintServiceLookup.lookupPrintServices(null, null);
        for (PrintService ps : todas) if (ps.getName().equalsIgnoreCase(n)) return ps;
        for (PrintService ps : todas) if (ps.getName().toLowerCase().contains(n.toLowerCase())) return ps;
        return null;
    }
}
