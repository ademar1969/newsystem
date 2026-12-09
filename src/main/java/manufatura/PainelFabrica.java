package manufatura;

import manufatura.FabricaRepository.Equipamento;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.34.0 - Desenho da fábrica: caldeira e tanques por etapa, da esquerda para a direita
 * (Caldeira -> Brassagem -> Resfriamento -> Fermentação -> Maturação -> Envase).
 *
 * Cores (equipamento EM USO): caldeira, brassagem e resfriamento em andamento = VERMELHO (trilha), tempo da etapa concluído = AMARELO,
 * fermentação = LARANJA, maturação = AZUL, envase = VERDE. Livre = cinza claro, limpeza = azul claro, manutenção = cinza.
 * O nível do líquido acompanha volume / capacidade. Clique no equipamento para as ações.
 */
public class PainelFabrica extends JPanel {

    public static final Color VERMELHO = new Color(0xE53935), AMARELO = new Color(0xFDD835), LARANJA = new Color(0xFB8C00),
            AZUL = new Color(0x1E88E5), VERDE = new Color(0x43A047), LIVRE = new Color(0xECEFF1), LIMPEZA = new Color(0xB3E5FC),
            MANUTENCAO = new Color(0x9E9E9E), INOX = new Color(0xCFD8DC), INOX_ESCURO = new Color(0x78909C);

    private static final int LARG_COL = 200, LARG_TANQUE = 110, ALT_TANQUE = 150, ALT_ITEM = 330, TOPO = 96;

    /** Quem trata o clique (o módulo abre o menu de ações). */
    public interface Acao { void clicou(Equipamento e, Component origem, int x, int y); }

    private List<Equipamento> lista = new ArrayList<>();
    private final Map<Equipamento, Rectangle> areas = new LinkedHashMap<>();
    private final Acao acao;
    private boolean pisca;

    public PainelFabrica(Acao acao) {
        this.acao = acao;
        setBackground(new Color(0xF7F9FB));
        setToolTipText("");
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent ev) {
                Equipamento e = noPonto(ev.getPoint());
                if (e != null && PainelFabrica.this.acao != null) PainelFabrica.this.acao.clicou(e, PainelFabrica.this, ev.getX(), ev.getY());
            }
        });
        // chama da caldeira em batelada piscando (só enquanto o painel está na tela)
        pisca_timer = new Timer(550, ev -> {
            pisca = !pisca;
            boolean temCaldeira = false;
            for (Equipamento e : lista) temCaldeira |= e.emUso() && FabricaRepository.CALDEIRA.equals(e.tipo);
            if (temCaldeira && isShowing()) repaint();
        });
    }

    private final Timer pisca_timer;

    @Override public void addNotify() { super.addNotify(); pisca_timer.start(); }

    @Override public void removeNotify() { pisca_timer.stop(); super.removeNotify(); }

    public void setEquipamentos(List<Equipamento> l) {
        lista = l == null ? new ArrayList<>() : l;
        revalidate();
        repaint();
    }

    private Equipamento noPonto(Point p) {
        for (Map.Entry<Equipamento, Rectangle> e : areas.entrySet()) if (e.getValue().contains(p)) return e.getKey();
        return null;
    }

    @Override public String getToolTipText(MouseEvent ev) {
        Equipamento e = noPonto(ev.getPoint());
        if (e == null) return null;
        return "<html><b>" + e.codigo + " - " + e.nome + "</b><br>" + FabricaRepository.nomeTipo(e.tipo) + " · capacidade "
                + ManufaturaRepository.fmt(e.capacidade) + " L<br>Situação: <b>" + FabricaRepository.nomeStatus(e.status) + "</b>"
                + (e.emUso() ? "<br>Lote " + e.loteNumero + " - " + e.produto + "<br>" + ManufaturaRepository.fmt(e.volume) + " L" : "")
                + (e.temperatura != null ? "<br>Temperatura: " + ManufaturaRepository.fmt(e.temperatura) + " °C" : "")
                + "<br><i>Clique para as ações</i></html>";
    }

    /** Colunas na ordem do processo, só dos tipos que a fábrica tem. */
    private Map<String, List<Equipamento>> colunas() {
        Map<String, List<Equipamento>> m = new LinkedHashMap<>();
        for (String t : FabricaRepository.TIPOS) m.put(t, new ArrayList<>());
        for (Equipamento e : lista) if (e.ativo && m.containsKey(e.tipo)) m.get(e.tipo).add(e);
        m.values().removeIf(List::isEmpty);
        return m;
    }

    @Override public Dimension getPreferredSize() {
        Map<String, List<Equipamento>> cols = colunas();
        int maxLinhas = 1;
        for (List<Equipamento> l : cols.values()) maxLinhas = Math.max(maxLinhas, l.size());
        return new Dimension(Math.max(900, 40 + cols.size() * LARG_COL), TOPO + 30 + maxLinhas * ALT_ITEM);
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        areas.clear();
        legenda(g);

        Map<String, List<Equipamento>> cols = colunas();
        if (cols.isEmpty()) {
            g.setColor(Color.DARK_GRAY);
            g.drawString("Nenhum equipamento cadastrado. Use \"Novo equipamento\".", 30, TOPO + 40);
            g.dispose();
            return;
        }
        int x0 = 20, c = 0;
        for (Map.Entry<String, List<Equipamento>> col : cols.entrySet()) {
            int x = x0 + c * LARG_COL;
            // título da etapa
            g.setColor(new Color(0x1F4E79));
            g.setFont(getFont().deriveFont(Font.BOLD, 14f));
            centro(g, FabricaRepository.nomeTipo(col.getKey()).toUpperCase(), x + LARG_COL / 2, TOPO - 26);
            // seta para a próxima etapa
            if (c < cols.size() - 1) seta(g, x + LARG_COL - 22, TOPO + 95, x + LARG_COL + 8, TOPO + 95);
            int y = TOPO;
            for (Equipamento e : col.getValue()) {
                Rectangle r = new Rectangle(x + (LARG_COL - LARG_TANQUE) / 2 - 20, y, LARG_TANQUE + 40, ALT_ITEM - 20);
                areas.put(e, r);
                if (FabricaRepository.CALDEIRA.equals(e.tipo)) caldeira(g, e, x + (LARG_COL - LARG_TANQUE) / 2, y + 10);
                else tanque(g, e, x + (LARG_COL - LARG_TANQUE) / 2, y + 10);
                textos(g, e, x + LARG_COL / 2, y + ALT_TANQUE + 58);
                y += ALT_ITEM;
            }
            c++;
        }
        g.dispose();
    }

    // ------------------------------------------------------------------ desenhos

    /** Cor do equipamento pela situação e pelo tipo. */
    public static Color cor(Equipamento e) {
        switch (e.status) {
            case FabricaRepository.LIMPEZA: return LIMPEZA;
            case FabricaRepository.MANUTENCAO: return MANUTENCAO;
            case FabricaRepository.EM_USO:
                if (e.pronto()) return AMARELO;            // tempo da etapa concluído: pode passar para o próximo tanque
                switch (e.tipo) {
                    case FabricaRepository.CALDEIRA:
                    case FabricaRepository.BRASSAGEM:
                    case FabricaRepository.RESFRIAMENTO: return VERMELHO;   // etapa quente em andamento
                    case FabricaRepository.FERMENTACAO: return LARANJA;
                    case FabricaRepository.MATURACAO: return AZUL;
                    default: return VERDE;
                }
            default: return LIVRE;
        }
    }

    private void caldeira(Graphics2D g, Equipamento e, int x, int y) {
        Color cor = cor(e);
        int w = LARG_TANQUE, h = ALT_TANQUE - 20;
        // chaminé
        g.setColor(INOX_ESCURO);
        g.fillRect(x + w - 30, y - 5, 14, 30);
        // corpo (horizontal arredondado)
        RoundRectangle2D corpo = new RoundRectangle2D.Double(x - 10, y + 20, w + 20, h - 20, 50, 50);
        g.setPaint(new GradientPaint(x, y, cor.brighter(), x, y + h, e.emUso() ? cor.darker() : INOX));
        g.fill(corpo);
        g.setColor(INOX_ESCURO);
        g.setStroke(new BasicStroke(2f));
        g.draw(corpo);
        // fornalha e chama
        int fx = x + w / 2 - 22, fy = y + h - 30;
        g.setColor(new Color(0x37474F));
        g.fillRoundRect(fx, fy, 44, 26, 8, 8);
        if (e.emUso()) {
            GeneralPath chama = new GeneralPath();
            int alt = pisca ? 22 : 16;
            chama.moveTo(fx + 8, fy + 24);
            chama.curveTo(fx + 6, fy + 10, fx + 18, fy + 14, fx + 22, fy + 24 - alt);
            chama.curveTo(fx + 26, fy + 14, fx + 38, fy + 10, fx + 36, fy + 24);
            chama.closePath();
            g.setColor(pisca ? new Color(0xFFEB3B) : new Color(0xFF7043));
            g.fill(chama);
        }
        // manômetro
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(x + 6, y + 34, 26, 26));
        g.setColor(INOX_ESCURO);
        g.draw(new Ellipse2D.Double(x + 6, y + 34, 26, 26));
        g.drawLine(x + 19, y + 47, x + (e.emUso() ? 28 : 12), y + (e.emUso() ? 40 : 42));
        // pés
        g.fillRect(x, y + h, 10, 14);
        g.fillRect(x + w - 10, y + h, 10, 14);
        selo(g, e, x + w / 2, y + 2);
    }

    private void tanque(Graphics2D g, Equipamento e, int x, int y) {
        Color cor = cor(e);
        int w = LARG_TANQUE, corpoH = ALT_TANQUE - 50, cone = 34, topo = 16;
        int yCorpo = y + topo / 2;
        // pés
        g.setColor(INOX_ESCURO);
        g.setStroke(new BasicStroke(3f));
        g.drawLine(x + 8, yCorpo + corpoH, x + 2, yCorpo + corpoH + cone + 16);
        g.drawLine(x + w - 8, yCorpo + corpoH, x + w - 2, yCorpo + corpoH + cone + 16);
        // contorno do corpo + cone
        GeneralPath forma = new GeneralPath();
        forma.moveTo(x, yCorpo);
        forma.lineTo(x + w, yCorpo);
        forma.lineTo(x + w, yCorpo + corpoH);
        forma.lineTo(x + w / 2 + 8, yCorpo + corpoH + cone);
        forma.lineTo(x + w / 2 - 8, yCorpo + corpoH + cone);
        forma.lineTo(x, yCorpo + corpoH);
        forma.closePath();
        g.setPaint(new GradientPaint(x, 0, INOX.brighter(), x + w, 0, INOX));
        g.fill(forma);
        // líquido: nível = volume / capacidade
        if (e.emUso() || FabricaRepository.LIMPEZA.equals(e.status) || FabricaRepository.MANUTENCAO.equals(e.status)) {
            double nivel = e.emUso() ? Math.max(0.08, Math.min(1, e.capacidade > 0 ? e.volume / e.capacidade : 0)) : 1;
            int altTotal = corpoH + cone;
            int yNivel = yCorpo + altTotal - (int) Math.round(altTotal * nivel);
            Shape antes = g.getClip();
            g.clip(forma);
            g.setPaint(new GradientPaint(x, yNivel, cor.brighter(), x + w, yNivel, cor));
            g.fillRect(x, yNivel, w, altTotal + 2);
            if (e.emUso()) {   // espuma / superfície
                g.setColor(new Color(255, 255, 255, 120));
                g.fillRect(x, yNivel, w, 4);
            }
            g.setClip(antes);
        }
        g.setColor(e.emUso() ? cor.darker() : INOX_ESCURO);
        g.setStroke(new BasicStroke(e.emUso() ? 3f : 2f));
        g.draw(forma);
        // tampa (elipse)
        g.setColor(INOX);
        g.fill(new Ellipse2D.Double(x, y, w, topo));
        g.setColor(INOX_ESCURO);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Ellipse2D.Double(x, y, w, topo));
        // válvula de saída
        g.fillRect(x + w / 2 - 4, yCorpo + corpoH + cone, 8, 10);
        // termômetro (se tem temperatura)
        if (e.temperatura != null) {
            g.setColor(Color.WHITE);
            g.fillRoundRect(x + w - 34, yCorpo + 8, 30, 16, 6, 6);
            g.setColor(Color.DARK_GRAY);
            g.setFont(getFont().deriveFont(Font.BOLD, 10f));
            centro(g, ManufaturaRepository.fmt(e.temperatura) + "°", x + w - 19, yCorpo + 20);
        }
        selo(g, e, x + w / 2, y - 4);
    }

    /** Etiqueta com o código em cima do equipamento. */
    private void selo(Graphics2D g, Equipamento e, int cx, int y) {
        g.setFont(getFont().deriveFont(Font.BOLD, 12f));
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(e.codigo) + 14;
        g.setColor(new Color(0x263238));
        g.fillRoundRect(cx - w / 2, y - 16, w, 18, 9, 9);
        g.setColor(Color.WHITE);
        centro(g, e.codigo, cx, y - 3);
    }

    private void textos(Graphics2D g, Equipamento e, int cx, int y) {
        g.setColor(new Color(0x263238));
        g.setFont(getFont().deriveFont(Font.BOLD, 12f));
        centro(g, corta(e.nome, 26), cx, y);
        // situação em "pílula" colorida
        String st = e.pronto() ? "TEMPO CONCLUÍDO" : FabricaRepository.CALDEIRA.equals(e.tipo) && e.emUso() ? "EM BATELADA" : FabricaRepository.nomeStatus(e.status).toUpperCase();
        Color cor = cor(e);
        g.setFont(getFont().deriveFont(Font.BOLD, 11f));
        int w = g.getFontMetrics().stringWidth(st) + 16;
        g.setColor(cor);
        g.fillRoundRect(cx - w / 2, y + 6, w, 18, 9, 9);
        g.setColor(escuro(cor) ? Color.WHITE : new Color(0x263238));
        centro(g, st, cx, y + 19);
        g.setFont(getFont().deriveFont(11f));
        g.setColor(new Color(0x37474F));
        int linha = y + 38;
        if (e.emUso()) {
            centro(g, "Lote " + e.loteNumero, cx, linha);
            centro(g, corta(e.produto, 28), cx, linha + 14);
            centro(g, ManufaturaRepository.fmt(e.volume) + " / " + ManufaturaRepository.fmt(e.capacidade) + " L", cx, linha + 28);
            centro(g, tempo(e.desde) + (e.previstoFim == null ? "" : " · " + falta(e.previstoFim)), cx, linha + 42);
        } else {
            centro(g, "Capacidade " + ManufaturaRepository.fmt(e.capacidade) + " L", cx, linha);
            if (e.desde != null) centro(g, tempo(e.desde), cx, linha + 14);
        }
    }

    private void legenda(Graphics2D g) {
        Object[][] itens = {{VERMELHO, "Batelada, brassagem e resfriamento em andamento"}, {AMARELO, "Tempo da etapa concluído"}, {LARANJA, "Fermentação"},
                {AZUL, "Maturação"}, {VERDE, "Envase"}, {LIVRE, "Livre"}, {LIMPEZA, "Limpeza"}, {MANUTENCAO, "Manutenção"}};
        g.setFont(getFont().deriveFont(12f));
        int x = 20, y = 22;
        for (Object[] it : itens) {
            g.setColor((Color) it[0]);
            g.fillRoundRect(x, y - 11, 16, 14, 4, 4);
            g.setColor(INOX_ESCURO);
            g.drawRoundRect(x, y - 11, 16, 14, 4, 4);
            g.setColor(new Color(0x263238));
            g.drawString((String) it[1], x + 22, y);
            x += 34 + g.getFontMetrics().stringWidth((String) it[1]);
        }
    }

    private void seta(Graphics2D g, int x1, int y1, int x2, int y2) {
        g.setColor(new Color(0x90A4AE));
        g.setStroke(new BasicStroke(3f));
        g.drawLine(x1, y1, x2, y2);
        g.fillPolygon(new int[]{x2, x2 - 10, x2 - 10}, new int[]{y2, y2 - 7, y2 + 7}, 3);
    }

    private static void centro(Graphics2D g, String s, int cx, int y) {
        g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2, y);
    }

    private static boolean escuro(Color c) { return (c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114) / 1000 < 140; }

    private static String corta(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max - 1) + "…" : s; }

    /** "faltam 2 h 10 min" até o fim previsto da etapa, ou "PRONTO". */
    static String falta(Date fim) {
        if (fim == null) return "";
        long min = (fim.getTime() - System.currentTimeMillis() + 59999) / 60000;
        if (min <= 0) return "PRONTO";
        if (min < 60) return "faltam " + min + " min";
        if (min < 48 * 60) return "faltam " + (min / 60) + " h" + (min % 60 > 0 ? " " + (min % 60) + " min" : "");
        return "faltam " + (min / 1440) + " dias" + (min % 1440 >= 60 ? " " + (min % 1440 / 60) + " h" : "");
    }

    /** "há 3 h" / "há 2 dias" desde a última mudança. */
    static String tempo(Date d) {
        if (d == null) return "";
        long min = Math.max(0, (System.currentTimeMillis() - d.getTime()) / 60000);
        if (min < 60) return "há " + min + " min";
        if (min < 48 * 60) return "há " + (min / 60) + " h";
        return "há " + (min / 1440) + " dias";
    }
}
