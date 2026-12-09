package financeiro;


import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grafico de barras simples (Java2D, sem biblioteca): vertical agrupado (uma ou mais series) ou horizontal.
 * Marcas finas com cantos arredondados na ponta, grade discreta, legenda com 2+ series, rotulo de valor so
 * onde cabe e tooltip ao passar o mouse. O mesmo desenho vai para o PDF (imagem()).
 */
public class GraficoBarras extends JComponent {

    /** Paleta categorica (ordem fixa): 1 azul, 2 laranja, 3 verde-agua. */
    public static final Color AZUL = new Color(0x2a78d6), LARANJA = new Color(0xeb6834), AQUA = new Color(0x1baf7a);
    private static final Color TEXTO = new Color(0x0b0b0b), TEXTO2 = new Color(0x52514e), GRADE = new Color(0xE6E5E1), BASE = new Color(0xB4B2AC);

    public static class Serie {
        final String nome;
        final Color cor;
        final double[] valores;
        /** cor para valores negativos (null = mesma cor). */
        Color corNegativo;

        public Serie(String nome, Color cor, double[] valores) {
            this.nome = nome;
            this.cor = cor;
            this.valores = valores;
        }

        public Serie negativo(Color c) { corNegativo = c; return this; }
    }

    private String titulo = "";
    private String subtitulo = "";
    private String[] categorias = new String[0];
    private final List<Serie> series = new ArrayList<>();
    private boolean horizontal;
    private String vazio = "Sem valores no período.";
    /** true = valores sao quantidades (sem R$). */
    private boolean quantidade;

    public GraficoBarras setQuantidade(boolean q) { quantidade = q; repaint(); return this; }

    private String fmt(double v) {
        return quantidade ? Fmt.qtd(BigDecimal.valueOf(v)) : Fmt.reais(BigDecimal.valueOf(v).setScale(2, BigDecimal.ROUND_HALF_UP));
    }
    /** retangulos das barras (para o tooltip): {x, y, w, h, serie, categoria} */
    private final List<double[]> alvos = new ArrayList<>();

    public GraficoBarras() {
        setOpaque(true);
        setBackground(Color.WHITE);
        setToolTipText("");
        setPreferredSize(new Dimension(600, 280));
    }

    public GraficoBarras dados(String titulo, String subtitulo, String[] categorias, boolean horizontal, Serie... s) {
        this.titulo = titulo;
        this.subtitulo = subtitulo == null ? "" : subtitulo;
        this.categorias = categorias;
        this.horizontal = horizontal;
        series.clear();
        for (Serie x : s) series.add(x);
        repaint();
        return this;
    }

    public GraficoBarras vazio(String msg) { vazio = msg; return this; }

    // =====================================================================
    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        desenhar(g, getWidth(), getHeight(), true);
        g.dispose();
    }

    /** Imagem para o PDF (escala 2x para ficar nitida). */
    public BufferedImage imagem(int largura, int altura) {
        int esc = 2;
        BufferedImage img = new BufferedImage(largura * esc, altura * esc, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(esc, esc);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, largura, altura);
        desenhar(g, largura, altura, false);
        g.dispose();
        return img;
    }

    private void desenhar(Graphics2D g, int w, int h, boolean tela) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font base = UIManager.getFont("Label.font") != null ? UIManager.getFont("Label.font") : new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        Font fTit = base.deriveFont(Font.BOLD, 14f), fPeq = base.deriveFont(14f);
        alvos.clear();
        int y = 18;
        g.setFont(fTit);
        g.setColor(TEXTO);
        g.drawString(titulo, 10, y);
        if (!subtitulo.isEmpty()) {
            g.setFont(fPeq);
            g.setColor(TEXTO2);
            g.drawString(subtitulo, 10 + g.getFontMetrics(fTit).stringWidth(titulo) + 10, y);
        }
        // legenda (2+ series)
        int topo = 30;
        if (series.size() >= 2) {
            g.setFont(fPeq);
            int lx = 10;
            for (Serie s : series) {
                g.setColor(s.cor);
                g.fill(new RoundRectangle2D.Double(lx, topo + 1, 10, 10, 3, 3));
                g.setColor(TEXTO2);
                g.drawString(s.nome, lx + 15, topo + 10);
                lx += 15 + g.getFontMetrics().stringWidth(s.nome) + 18;
            }
            topo += 18;
        }
        double max = 0, min = 0;
        for (Serie s : series) for (double v : s.valores) { max = Math.max(max, v); min = Math.min(min, v); }
        if (categorias.length == 0 || (max == 0 && min == 0)) {
            g.setFont(base);
            g.setColor(TEXTO2);
            g.drawString(vazio, 12, topo + 30);
            return;
        }
        if (horizontal) horizontal(g, w, h, topo, max, fPeq, tela);
        else vertical(g, w, h, topo, max, min, fPeq, tela);
    }

    private void vertical(Graphics2D g, int w, int h, int topo, double max, double min, Font f, boolean tela) {
        double[] esc = escala(min, max);
        double lo = esc[0], hi = esc[1], passo = esc[2];
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int esq = 12 + fm.stringWidth(compacto(hi)) + 6;
        esq = Math.max(esq, 12 + fm.stringWidth(compacto(lo)) + 6);
        int dir = w - 12, baixo = h - 26, alto = topo + 8;
        double alturaUtil = baixo - alto;
        java.util.function.DoubleUnaryOperator py = v -> baixo - (v - lo) / (hi - lo) * alturaUtil;
        // grade
        for (double v = lo; v <= hi + passo / 2; v += passo) {
            int yy = (int) Math.round(py.applyAsDouble(v));
            g.setColor(Math.abs(v) < passo / 1000 ? BASE : GRADE);
            g.drawLine(esq, yy, dir, yy);
            g.setColor(TEXTO2);
            String t = compacto(v);
            g.drawString(t, esq - 6 - fm.stringWidth(t), yy + 4);
        }
        int n = categorias.length, ns = series.size();
        double larguraGrupo = (double) (dir - esq) / n;
        double gap = 2;
        double barra = Math.max(2, Math.min(28, (larguraGrupo * 0.72 - gap * (ns - 1)) / ns));
        double zero = py.applyAsDouble(0);
        int cada = Math.max(1, (int) Math.ceil(n / ((dir - esq) / 46.0)));    // rotulos do eixo X sem encavalar
        for (int i = 0; i < n; i++) {
            double gx = esq + i * larguraGrupo + (larguraGrupo - (barra * ns + gap * (ns - 1))) / 2;
            for (int k = 0; k < ns; k++) {
                Serie s = series.get(k);
                double v = s.valores[i];
                if (v == 0) continue;
                double x = gx + k * (barra + gap);
                double yv = py.applyAsDouble(v);
                double top = Math.min(yv, zero), alt = Math.max(1, Math.abs(zero - yv));
                g.setColor(v < 0 && s.corNegativo != null ? s.corNegativo : s.cor);
                barraArredondada(g, x, top, barra, alt, v >= 0);
                alvos.add(new double[]{x - 2, top - 2, barra + 4, alt + 4, k, i});
            }
            if (i % cada == 0) {
                g.setColor(TEXTO2);
                String t = categorias[i];
                double cx = esq + i * larguraGrupo + larguraGrupo / 2;
                g.drawString(t, (int) (cx - fm.stringWidth(t) / 2.0), baixo + 15);
            }
        }
    }

    private void horizontal(Graphics2D g, int w, int h, int topo, double max, Font f, boolean tela) {
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int rot = 0;
        for (String c : categorias) rot = Math.max(rot, fm.stringWidth(c));
        rot = Math.min(rot, w / 3);
        int esq = 12 + rot + 8, dir = w - 12 - fm.stringWidth(fmt(max)) - 8;
        int n = categorias.length;
        double linha = Math.min(26, (h - topo - 14) / (double) n);
        double barra = Math.max(4, linha - 8);
        Serie s = series.get(0);
        for (int i = 0; i < n; i++) {
            double y = topo + 6 + i * linha;
            g.setColor(TEXTO2);
            String c = corta(categorias[i], rot, fm);
            g.drawString(c, esq - 8 - fm.stringWidth(c), (int) (y + barra / 2 + 4));
            double v = s.valores[i];
            double lw = max <= 0 ? 0 : (dir - esq) * v / max;
            g.setColor(s.cor);
            barraHorizontal(g, esq, y, Math.max(1, lw), barra);
            alvos.add(new double[]{esq, y - 2, Math.max(1, lw) + 4, barra + 4, 0, i});
            g.setColor(TEXTO);
            g.drawString(fmt(v), (int) (esq + lw + 6), (int) (y + barra / 2 + 4));
        }
        g.setColor(BASE);
        g.drawLine(esq, topo + 4, esq, (int) (topo + 6 + n * linha));
    }

    /** Barra com a ponta de dados arredondada (4px) e a base reta no eixo. */
    private static void barraArredondada(Graphics2D g, double x, double y, double w, double h, boolean paraCima) {
        double r = Math.min(4, Math.min(w / 2, h));
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        if (paraCima) {
            p.moveTo(x, y + h);
            p.lineTo(x, y + r);
            p.quadTo(x, y, x + r, y);
            p.lineTo(x + w - r, y);
            p.quadTo(x + w, y, x + w, y + r);
            p.lineTo(x + w, y + h);
        } else {
            p.moveTo(x, y);
            p.lineTo(x, y + h - r);
            p.quadTo(x, y + h, x + r, y + h);
            p.lineTo(x + w - r, y + h);
            p.quadTo(x + w, y + h, x + w, y + h - r);
            p.lineTo(x + w, y);
        }
        p.closePath();
        g.fill(p);
    }

    private static void barraHorizontal(Graphics2D g, double x, double y, double w, double h) {
        double r = Math.min(4, Math.min(h / 2, w));
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        p.moveTo(x, y);
        p.lineTo(x + w - r, y);
        p.quadTo(x + w, y, x + w, y + r);
        p.lineTo(x + w, y + h - r);
        p.quadTo(x + w, y + h, x + w - r, y + h);
        p.lineTo(x, y + h);
        p.closePath();
        g.fill(p);
    }

    @Override public String getToolTipText(MouseEvent e) {
        for (double[] a : alvos) {
            if (e.getX() >= a[0] && e.getX() <= a[0] + a[2] && e.getY() >= a[1] && e.getY() <= a[1] + a[3]) {
                Serie s = series.get((int) a[4]);
                int i = (int) a[5];
                return "<html><b>" + categorias[i] + "</b><br>" + (series.size() > 1 || !s.nome.isEmpty() ? s.nome + ": " : "")
                        + fmt(s.valores[i]) + "</html>";
            }
        }
        return null;
    }

    // =====================================================================
    /** {minimo, maximo, passo} com valores "redondos" (1, 2, 2,5 ou 5 x 10^n). */
    static double[] escala(double min, double max) {
        double faixa = Math.max(max - min, 1);
        double bruto = faixa / 4;
        double pot = Math.pow(10, Math.floor(Math.log10(bruto)));
        double[] m = {1, 2, 2.5, 5, 10};
        double passo = pot;
        for (double x : m) if (x * pot >= bruto) { passo = x * pot; break; }
        double lo = Math.floor(min / passo) * passo, hi = Math.ceil(max / passo) * passo;
        if (hi <= 0) hi = passo;
        return new double[]{lo, hi, passo};
    }

    /** 1.234 -> "1,2 mil"; 1.500.000 -> "1,5 mi"; valores pequenos inteiros. */
    static String compacto(double v) {
        DecimalFormat d = new DecimalFormat("#,##0.#", new DecimalFormatSymbols(new Locale("pt", "BR")));
        double a = Math.abs(v);
        if (a >= 1_000_000) return d.format(v / 1_000_000) + " mi";
        if (a >= 1_000) return d.format(v / 1_000) + " mil";
        return new DecimalFormat("#,##0", new DecimalFormatSymbols(new Locale("pt", "BR"))).format(v);
    }

    private static String corta(String s, int max, FontMetrics fm) {
        if (fm.stringWidth(s) <= max) return s;
        String t = s;
        while (t.length() > 3 && fm.stringWidth(t + "…") > max) t = t.substring(0, t.length() - 1);
        return t + "…";
    }
}
