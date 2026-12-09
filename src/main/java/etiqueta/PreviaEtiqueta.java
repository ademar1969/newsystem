package etiqueta;

import javax.swing.*;
import java.awt.*;

/**
 * Previa da etiqueta, para conferir os campos antes de imprimir. Usa o mesmo desenho da impressao
 * pelo driver do Windows (DesenhoEtiqueta), na proporcao do tamanho configurado.
 */
public class PreviaEtiqueta extends JComponent {

    private ConfigEtiqueta cfg;
    private ImpressoraEtiqueta.Dados dados;

    public PreviaEtiqueta(ConfigEtiqueta cfg) {
        this.cfg = cfg;
        setPreferredSize(new Dimension(300, 200));
        setToolTipText("Prévia aproximada da etiqueta");
    }

    public void mostrar(ConfigEtiqueta c, ImpressoraEtiqueta.Dados d) {
        this.cfg = c;
        this.dados = d;
        repaint();
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int W = getWidth(), H = getHeight();
        // proporcao: linha de etiquetas (ZPL / Windows, com as colunas); ESC/POS = bobina (largura fixa, altura livre)
        int n = cfg.colunas();
        double larguraLinha = cfg.usaTamanho() ? cfg.larguraLinhaMm() : 1;
        double prop = cfg.usaTamanho() ? cfg.alturaMm / larguraLinha : 0.62;
        int rw = Math.min(W - 16, (int) ((H - 16) / prop));
        int lh = (int) (rw * prop);
        double mmPx = cfg.usaTamanho() ? rw / larguraLinha : 0;
        int lw = cfg.usaTamanho() ? (int) Math.round(cfg.larguraEtiquetaMm() * mmPx) : rw;
        double passo = cfg.usaTamanho() ? (cfg.larguraEtiquetaMm() + Math.max(0, cfg.espacoColunasMm)) * mmPx : 0;
        int xr = (W - rw) / 2, y0 = (H - lh) / 2;
        for (int c = 0; c < n; c++) {
            int xc = xr + (int) Math.round(c * passo);
            g.setColor(new Color(0, 0, 0, 30));
            g.fillRoundRect(xc + 3, y0 + 3, lw, lh, 10, 10);
            g.setColor(Color.WHITE);
            g.fillRoundRect(xc, y0, lw, lh, 10, 10);
            g.setColor(new Color(170, 170, 170));
            g.drawRoundRect(xc, y0, lw, lh, 10, 10);
        }
        int x0 = xr;
        if (dados == null) {
            g.setColor(Color.GRAY);
            g.drawString("Selecione um item", x0 + 10, y0 + lh / 2);
            g.dispose();
            return;
        }
        double esc = cfg.usaTamanho() ? lw / (cfg.larguraEtiquetaMm() * ImpressaoGraficaEtiqueta.PT_POR_MM) : 1;
        double mx = cfg.usaTamanho() ? cfg.margemX * 72.0 / Math.max(72, cfg.dpi) * esc : Math.max(6, lw / 30.0);
        double my = cfg.usaTamanho() ? cfg.margemY * 72.0 / Math.max(72, cfg.dpi) * esc : Math.max(6, lw / 30.0);
        for (int c = 0; c < n; c++) DesenhoEtiqueta.desenhar(g, cfg, dados, x0 + c * passo, y0, lw, lh, mx, my);
        g.dispose();
    }
}
