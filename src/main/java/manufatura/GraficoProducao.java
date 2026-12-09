package manufatura;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.34.0 - Gráfico de barras da produção mensal (litros envasados x litros descartados), um par de barras por mês.
 * Uma escala só (litros), legenda sempre visível, valor escrito só na barra de produção, dica com os números ao
 * passar o mouse.
 */
public class GraficoProducao extends JPanel {

    private static final Color PRODUZIDO = new Color(0x2A6FDB), DESCARTADO = new Color(0xE07B39),
            TEXTO = new Color(0x263238), TEXTO2 = new Color(0x607D8B), GRADE = new Color(0xE3E8EC);

    private List<Object[]> dados = new ArrayList<>();   // {"MM/aaaa", produzido, descartado}
    private final List<Object[]> alvos = new ArrayList<>();   // {Rectangle, texto da dica}

    public GraficoProducao() {
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(900, 300));
        setToolTipText("");
    }

    public void setDados(List<Object[]> d) {
        dados = d == null ? new ArrayList<>() : d;
        repaint();
    }

    @Override public String getToolTipText(MouseEvent e) {
        for (Object[] a : alvos) if (((Rectangle) a[0]).contains(e.getPoint())) return (String) a[1];
        return null;
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        alvos.clear();
        int w = getWidth(), h = getHeight();
        int esq = 70, dir = 20, topo = 46, base = 34;
        g.setFont(getFont().deriveFont(Font.BOLD, 14f));
        g.setColor(TEXTO);
        g.drawString("Produção mensal (litros) - últimos " + dados.size() + " meses", esq, 20);
        // legenda
        g.setFont(getFont().deriveFont(12f));
        int lx = esq;
        for (Object[] it : new Object[][]{{PRODUZIDO, "Envasado (fim da produção)"}, {DESCARTADO, "Descartado"}}) {
            g.setColor((Color) it[0]);
            g.fillRoundRect(lx, 28, 12, 12, 3, 3);
            g.setColor(TEXTO2);
            g.drawString((String) it[1], lx + 17, 39);
            lx += 34 + g.getFontMetrics().stringWidth((String) it[1]);
        }
        if (dados.isEmpty()) { g.dispose(); return; }

        double max = 0;
        for (Object[] d : dados) max = Math.max(max, Math.max((Double) d[1], (Double) d[2]));
        double passo = passoBonito(max / 4);
        double teto = Math.max(passo * 4, passo * Math.ceil(max / passo));
        int altPlot = h - topo - base - 10, larPlot = w - esq - dir, y0 = h - base;

        // grade e eixo
        g.setFont(getFont().deriveFont(11f));
        for (double v = 0; v <= teto + 0.001; v += passo) {
            int y = y0 - (int) Math.round(v / teto * altPlot);
            g.setColor(GRADE);
            g.drawLine(esq, y, w - dir, y);
            g.setColor(TEXTO2);
            String s = ManufaturaRepository.fmt(v);
            g.drawString(s, esq - 8 - g.getFontMetrics().stringWidth(s), y + 4);
        }

        int n = dados.size();
        double col = larPlot / (double) n;
        int barra = (int) Math.max(6, Math.min(28, col * 0.32));
        for (int i = 0; i < n; i++) {
            Object[] d = dados.get(i);
            double prod = (Double) d[1], desc = (Double) d[2];
            int cx = esq + (int) Math.round(col * i + col / 2);
            int x1 = cx - barra - 1, x2 = cx + 1;   // 2 px de intervalo entre as barras do par
            int h1 = (int) Math.round(prod / teto * altPlot), h2 = (int) Math.round(desc / teto * altPlot);
            barraArredondada(g, x1, y0 - h1, barra, h1, PRODUZIDO);
            barraArredondada(g, x2, y0 - h2, barra, h2, DESCARTADO);
            if (prod > 0) {
                g.setColor(TEXTO);
                String s = ManufaturaRepository.fmt(Math.round(prod));
                g.drawString(s, x1 + barra / 2 - g.getFontMetrics().stringWidth(s) / 2, y0 - h1 - 4);
            }
            g.setColor(TEXTO2);
            String m = (String) d[0];
            g.drawString(m, cx - g.getFontMetrics().stringWidth(m) / 2, y0 + 16);
            double pct = prod + desc > 0 ? desc * 100 / (prod + desc) : 0;
            alvos.add(new Object[]{new Rectangle(cx - (int) (col / 2), topo, (int) col, y0 - topo + 4),
                    "<html><b>" + m + "</b><br>Envasado: " + ManufaturaRepository.fmt(prod) + " L<br>Descartado: "
                            + ManufaturaRepository.fmt(desc) + " L (" + ManufaturaRepository.fmt(Math.round(pct * 10) / 10.0)
                            + "%)</html>"});
        }
        g.setColor(new Color(0xB0BEC5));
        g.drawLine(esq, y0, w - dir, y0);
        g.dispose();
    }

    /** Barra presa na base com o topo arredondado (4 px). */
    private static void barraArredondada(Graphics2D g, int x, int y, int w, int h, Color c) {
        if (h <= 0) return;
        int r = Math.min(4, Math.min(w / 2, h));
        Path2D p = new Path2D.Double();
        p.moveTo(x, y + h);
        p.lineTo(x, y + r);
        p.quadTo(x, y, x + r, y);
        p.lineTo(x + w - r, y);
        p.quadTo(x + w, y, x + w, y + r);
        p.lineTo(x + w, y + h);
        p.closePath();
        g.setColor(c);
        g.fill(p);
    }

    private static double passoBonito(double bruto) {
        if (bruto <= 0) return 100;
        double e = Math.pow(10, Math.floor(Math.log10(bruto)));
        double f = bruto / e;
        return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * e;
    }
}
