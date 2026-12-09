package etiqueta;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Desenho da etiqueta num retangulo (x, y, largura, altura) de qualquer Graphics2D:
 * usado pela previa na tela e pela impressao grafica (driver do Windows), para sairem iguais.
 *
 * Tres tipos de etiqueta:
 *  - produto: descricao / codigo e controle / localizacao / codigo de barras;
 *  - texto livre: as linhas digitadas, no maior tamanho que couber, e um codigo de barras opcional;
 *  - moldura (teste de medida): borda na medida configurada, o tamanho escrito e marcas de centro.
 */
public final class DesenhoEtiqueta {

    private DesenhoEtiqueta() { }

    /** Desenha a etiqueta. margem = espaco interno (mesma unidade do Graphics). */
    public static void desenhar(Graphics2D g, ConfigEtiqueta cfg, ImpressoraEtiqueta.Dados d,
                                double x0, double y0, double lw, double lh, double margemX, double margemY) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.BLACK);
        if (d == null) return;
        if (d.moldura) { moldura(g, cfg, x0, y0, lw, lh); return; }
        if (d.regua) { regua(g, cfg, d.numero, x0, y0, lw, lh); return; }
        if (d.texto != null) { textoLivre(g, d, x0 + margemX, y0 + margemY, lw - 2 * margemX, lh - 2 * margemY); return; }
        produto(g, cfg, d, x0 + margemX, y0 + margemY, lw - 2 * margemX, lh - 2 * margemY, !cfg.zpl());
    }

    // ---------------------------------------------------------------------
    private static void produto(Graphics2D g, ConfigEtiqueta cfg, ImpressoraEtiqueta.Dados d,
                                double x, double y0, double util, double alt, boolean centro) {
        double base = alt / 7.5;
        double y = y0;
        if (cfg.descricao) {
            // maior letra (ate o tamanho padrao) em que a descricao inteira cabe nas linhas configuradas
            double tam = base * (cfg.descricaoGrande || cfg.usaTamanho() ? 1.0 : 0.82);
            List<String> linhasDesc = null;
            for (int i = 0; i < 12; i++) {
                g.setFont(fonte(Font.BOLD, tam));
                linhasDesc = quebrarMedindo(g, d.descricao.toUpperCase(), util, cfg.linhasDescricao);
                if (linhasDesc != null) break;
                tam *= 0.92;
            }
            if (linhasDesc == null) linhasDesc = cortarUltima(g, d.descricao.toUpperCase(), util, cfg.linhasDescricao);
            for (String l : linhasDesc) {
                y += g.getFontMetrics().getAscent();
                escrever(g, l, x, util, y, centro);
                y += g.getFontMetrics().getDescent();
            }
            y += base * 0.12;
        }
        String cod = ImpressoraEtiqueta.linhaCodigo(cfg, d);
        if (!cod.isEmpty()) {
            g.setFont(fonteQueCabe(g, Font.BOLD, base * 1.1, cod, util));
            y += g.getFontMetrics().getAscent();
            escrever(g, cod, x, util, y, centro);
            y += g.getFontMetrics().getDescent() + base * 0.1;
        }
        if (cfg.localizacao) {
            String loc = d.localizacao.isEmpty() ? "SEM LOCALIZACAO" : d.localizacao;
            g.setFont(fonteQueCabe(g, Font.PLAIN, base * 0.78, "Local: " + loc, util));
            List<String> linhasLoc = quebrarMedindo(g, "Local: " + loc, util, cfg.usaTamanho() ? 1 : 2);
            if (linhasLoc == null) linhasLoc = cortarUltima(g, "Local: " + loc, util, cfg.usaTamanho() ? 1 : 2);
            for (String l : linhasLoc) {
                y += g.getFontMetrics().getAscent();
                escrever(g, l, x, util, y, centro);
            }
            y += base * 0.15;
        }
        if (cfg.codigoBarras && d.codigo > 0) barras(g, String.valueOf(d.codigo), x, y, util, y0 + alt - y, centro);
    }

    private static void textoLivre(Graphics2D g, ImpressoraEtiqueta.Dados d, double x, double y0, double util, double alt) {
        List<String> linhas = linhasTexto(d.texto);
        boolean temBarras = d.barras != null && !d.barras.trim().isEmpty();
        double altTexto = temBarras ? alt * 0.62 : alt;
        // maior fonte em que todas as linhas cabem na largura e na altura
        double tam = altTexto / Math.max(1, linhas.size()) * 0.82;
        for (int i = 0; i < 40; i++) {
            g.setFont(fonte(Font.BOLD, tam));
            FontMetrics fm = g.getFontMetrics();
            int maior = 0;
            for (String l : linhas) maior = Math.max(maior, fm.stringWidth(l));
            if (maior <= util && fm.getHeight() * linhas.size() <= altTexto + 1) break;
            tam *= 0.92;
        }
        FontMetrics fm = g.getFontMetrics();
        double bloco = fm.getHeight() * linhas.size();
        double y = y0 + Math.max(0, (altTexto - bloco) / 2);
        for (String l : linhas) {
            y += fm.getAscent();
            escrever(g, l, x, util, y, true);
            y += fm.getDescent() + fm.getLeading();
        }
        if (temBarras) barras(g, d.barras.trim(), x, y0 + altTexto + alt * 0.04, util, alt * 0.34, true);
    }

    private static void moldura(Graphics2D g, ConfigEtiqueta cfg, double x0, double y0, double lw, double lh) {
        float esp = (float) Math.max(1, lw / 160);
        g.setStroke(new BasicStroke(esp));
        double m = esp / 2 + lw / 120;
        g.draw(new java.awt.geom.Rectangle2D.Double(x0 + m, y0 + m, lw - 2 * m, lh - 2 * m));
        double cx = x0 + lw / 2, cy = y0 + lh / 2, t = Math.min(lw, lh) / 12;
        g.draw(new java.awt.geom.Line2D.Double(cx - t, cy, cx + t, cy));
        g.draw(new java.awt.geom.Line2D.Double(cx, cy - t, cx, cy + t));
        g.setFont(fonte(Font.BOLD, lh / 7));
        String s = medida(cfg) + " mm";
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, (float) (cx - fm.stringWidth(s) / 2.0), (float) (y0 + lh * 0.3));
        g.setFont(fonte(Font.PLAIN, lh / 11));
        fm = g.getFontMetrics();
        String s2 = "TESTE DE MEDIDA";
        g.drawString(s2, (float) (cx - fm.stringWidth(s2) / 2.0), (float) (y0 + lh * 0.82));
    }

    /**
     * Teste de distancia: borda da etiqueta, regua em mm em cima e na esquerda (traco maior a cada 5 mm,
     * numero a cada 10 mm) e o numero da etiqueta. Se a borda ou a regua "andar" de uma etiqueta para a outra,
     * a distancia entre etiquetas (ou a altura) esta errada.
     */
    private static void regua(Graphics2D g, ConfigEtiqueta cfg, int numero, double x0, double y0, double lw, double lh) {
        double larg = cfg.larguraEtiquetaMm();
        double pmm = lw / Math.max(1, larg);
        float esp = (float) Math.max(0.6, pmm * 0.25);
        g.setStroke(new BasicStroke(esp));
        g.draw(new java.awt.geom.Rectangle2D.Double(x0 + esp / 2, y0 + esp / 2, lw - esp, lh - esp));
        g.setFont(fonte(Font.PLAIN, pmm * 2.2));
        FontMetrics fm = g.getFontMetrics();
        for (int mm = 1; mm < larg; mm++) {
            double px = x0 + mm * pmm, tam = pmm * (mm % 10 == 0 ? 4 : mm % 5 == 0 ? 2.5 : 1.2);
            g.draw(new java.awt.geom.Line2D.Double(px, y0, px, y0 + tam));
            if (mm % 10 == 0) {
                String s = String.valueOf(mm);
                g.drawString(s, (float) (px - fm.stringWidth(s) / 2.0), (float) (y0 + tam + fm.getAscent()));
            }
        }
        for (int mm = 1; mm < cfg.alturaMm; mm++) {
            double py = y0 + mm * pmm, tam = pmm * (mm % 10 == 0 ? 4 : mm % 5 == 0 ? 2.5 : 1.2);
            g.draw(new java.awt.geom.Line2D.Double(x0, py, x0 + tam, py));
            if (mm % 10 == 0) g.drawString(String.valueOf(mm), (float) (x0 + tam + pmm * 0.5), (float) (py + fm.getAscent() / 2.0));
        }
        g.setFont(fonte(Font.BOLD, lh / 3.2));
        fm = g.getFontMetrics();
        String n = String.valueOf(numero);
        g.drawString(n, (float) (x0 + (lw - fm.stringWidth(n)) / 2), (float) (y0 + lh * 0.62));
        // informacao a direita da regua da esquerda, sem encostar nos numeros
        double livreX = x0 + pmm * 9, livreW = lw - pmm * 10;
        String s = medida(cfg) + " mm  dist. " + ImpressoraEtiqueta.fmt(cfg.distanciaMm) + " mm";
        g.setFont(fonteQueCabe(g, Font.PLAIN, lh / 12, s, livreW));
        fm = g.getFontMetrics();
        g.drawString(s, (float) (livreX + (livreW - fm.stringWidth(s)) / 2), (float) (y0 + lh - pmm * 1.5));
    }

    // ---------------------------------------------------------------------
    /** Linhas do texto livre (ate 8), sem linhas vazias no comeco e no fim. */
    public static List<String> linhasTexto(String texto) {
        List<String> l = new ArrayList<>();
        for (String s : (texto == null ? "" : texto).replace("\r", "").split("\n", -1)) l.add(s.trim());
        while (!l.isEmpty() && l.get(0).isEmpty()) l.remove(0);
        while (!l.isEmpty() && l.get(l.size() - 1).isEmpty()) l.remove(l.size() - 1);
        if (l.isEmpty()) l.add("");
        return l.size() > 8 ? new ArrayList<>(l.subList(0, 8)) : l;
    }

    /** Quebra pelas larguras reais da fonte; null se nao couber em maxLinhas. */
    static List<String> quebrarMedindo(Graphics2D g, String texto, double util, int maxLinhas) {
        FontMetrics fm = g.getFontMetrics();
        List<String> linhas = new ArrayList<>();
        StringBuilder atual = new StringBuilder();
        for (String p : texto.trim().split("\\s+")) {
            if (p.isEmpty()) continue;
            if (fm.stringWidth(p) > util) return null;
            String teste = atual.length() == 0 ? p : atual + " " + p;
            if (fm.stringWidth(teste) <= util) {
                atual.setLength(0);
                atual.append(teste);
            } else {
                linhas.add(atual.toString());
                atual.setLength(0);
                atual.append(p);
            }
        }
        if (atual.length() > 0) linhas.add(atual.toString());
        if (linhas.isEmpty()) linhas.add("");
        return linhas.size() <= maxLinhas ? linhas : null;
    }

    /** Ultimo recurso (descricao enorme): enche as linhas e termina a ultima com "...". */
    private static List<String> cortarUltima(Graphics2D g, String texto, double util, int maxLinhas) {
        FontMetrics fm = g.getFontMetrics();
        List<String> linhas = new ArrayList<>();
        String resto = texto.trim();
        while (!resto.isEmpty() && linhas.size() < maxLinhas) {
            int n = resto.length();
            while (n > 1 && fm.stringWidth(resto.substring(0, n)) > util) n--;
            int corte = n;
            if (n < resto.length()) { int esp = resto.lastIndexOf(' ', n); if (esp > n / 2) corte = esp; }
            linhas.add(resto.substring(0, corte).trim());
            resto = resto.substring(corte).trim();
        }
        if (!resto.isEmpty() && !linhas.isEmpty()) {
            String u = linhas.get(linhas.size() - 1);
            while (u.length() > 1 && fm.stringWidth(u + "...") > util) u = u.substring(0, u.length() - 1);
            linhas.set(linhas.size() - 1, u + "...");
        }
        return linhas;
    }

    private static void barras(Graphics2D g, String conteudo, double x, double y, double util, double alt, boolean centro) {
        if (alt < 4) return;
        try {
            BitMatrix m = new Code128Writer().encode(conteudo, BarcodeFormat.CODE_128, 0, 1);
            double mod = Math.min(util * 0.9 / m.getWidth(), util / 80.0 * 1.6);
            mod = Math.max(mod, util * 0.5 / m.getWidth());
            double bw = m.getWidth() * mod;
            double bx = centro ? x + (util - bw) / 2 : x;
            for (int i = 0; i < m.getWidth(); i++) {
                if (m.get(i, 0)) g.fill(new java.awt.geom.Rectangle2D.Double(bx + i * mod, y, mod, alt));
            }
        } catch (Exception ignorado) { /* conteudo invalido para CODE 128 */ }
    }

    /** "34 x 23" (largura de cada etiqueta x altura). */
    static String medida(ConfigEtiqueta cfg) {
        return ImpressoraEtiqueta.fmt(Math.round(cfg.larguraEtiquetaMm() * 10) / 10.0) + " x " + cfg.alturaMm;
    }

    /** A fonte no tamanho pedido ou menor (ate 60%), para o texto caber na largura sem cortar. */
    private static Font fonteQueCabe(Graphics2D g, int estilo, double tamanho, String texto, double util) {
        double t = tamanho;
        Font f = fonte(estilo, t);
        while (t > tamanho * 0.6 && g.getFontMetrics(f).stringWidth(texto) > util) {
            t *= 0.94;
            f = fonte(estilo, t);
        }
        return f;
    }

    private static Font fonte(int estilo, double tamanho) {
        return new Font(Font.SANS_SERIF, estilo, 1).deriveFont((float) Math.max(4, tamanho));
    }

    private static int colunas(Graphics2D g, double util) {
        return Math.max(8, (int) (util / Math.max(1, g.getFontMetrics().charWidth('M') * 0.78)));
    }

    private static void escrever(Graphics2D g, String s, double x, double util, double y, boolean centro) {
        FontMetrics fm = g.getFontMetrics();
        String t = s;
        while (fm.stringWidth(t) > util && t.length() > 3) t = t.substring(0, t.length() - 1);
        double px = centro ? x + (util - fm.stringWidth(t)) / 2 : x;
        g.drawString(t, (float) px, (float) y);
    }
}
