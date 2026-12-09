package manufatura;

import manufatura.FabricaRepository.Equipamento;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.34.0 - TRILHA DE PRODUÇÃO: seis quadros clicáveis no topo da aba Fábrica.
 *
 *   1 Novo lote -> 2 Brassagem -> 3 Resfriamento -> 4 Fermentação -> 5 Maturação -> 6 Envase / Quarentena
 *
 * Cada quadro mostra quantos lotes estão na etapa e quanto falta para o próximo terminar.
 * Cores: etapa com lote em andamento = VERMELHO; algum lote com o tempo concluído = AMARELO;
 * vazia = cinza claro. O quadro 1 é azul (ação) e o 6 verde quando há lote em quarentena.
 */
public class TrilhaProducao extends JPanel {

    public static final int NOVO = 0, BRASSAGEM = 1, RESFRIAMENTO = 2, FERMENTACAO = 3, MATURACAO = 4, ENVASE = 5;
    private static final String[] TITULOS = {"1. NOVO LOTE", "2. BRASSAGEM", "3. RESFRIAMENTO", "4. FERMENTAÇÃO", "5. MATURAÇÃO",
            "6. ENVASE / QUARENTENA"};
    private static final Color AZUL = new Color(0x1E88E5), VAZIO = new Color(0xECEFF1), VERDE = new Color(0x43A047),
            TEXTO = new Color(0x263238);
    private static final int ALT = 96, SETA = 26;

    /** Quem trata o clique no quadro (o módulo). */
    public interface Acao { void clicou(int etapa, Component origem, int x, int y); }

    private final Acao acao;
    private final String[] linha1 = new String[6], linha2 = new String[6];
    private final Color[] cores = new Color[6];
    private final Rectangle[] areas = new Rectangle[6];

    public TrilhaProducao(Acao acao) {
        this.acao = acao;
        setBackground(new Color(0xF7F9FB));
        setToolTipText("");
        for (int i = 0; i < 6; i++) { linha1[i] = ""; linha2[i] = ""; cores[i] = VAZIO; }
        linha1[NOVO] = "Clique para abrir";
        linha2[NOVO] = "e escolher o produto";
        cores[NOVO] = AZUL;
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent ev) {
                int i = noPonto(ev.getPoint());
                if (i >= 0 && TrilhaProducao.this.acao != null) TrilhaProducao.this.acao.clicou(i, TrilhaProducao.this, ev.getX(), ev.getY());
            }
        });
        addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent ev) {
                setCursor(Cursor.getPredefinedCursor(noPonto(ev.getPoint()) >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
        });
    }

    /** Etapa da trilha de um tipo de equipamento (caldeira conta como brassagem). */
    public static int etapa(String tipo) {
        switch (tipo == null ? "" : tipo) {
            case FabricaRepository.CALDEIRA:
            case FabricaRepository.BRASSAGEM: return BRASSAGEM;
            case FabricaRepository.RESFRIAMENTO: return RESFRIAMENTO;
            case FabricaRepository.FERMENTACAO: return FERMENTACAO;
            case FabricaRepository.MATURACAO: return MATURACAO;
            default: return ENVASE;
        }
    }

    /**
     * Atualiza os quadros.
     * @param equip equipamentos (os em uso contam na etapa do seu tipo)
     * @param semTanque lotes em PRODUCAO que não estão em nenhum equipamento
     * @param emQuarentena lotes em QUARENTENA
     */
    public void atualizar(List<Equipamento> equip, int semTanque, int emQuarentena) {
        int[] qtd = new int[6], prontos = new int[6];
        long[] menorFalta = new long[6];
        java.util.Arrays.fill(menorFalta, Long.MAX_VALUE);
        for (Equipamento e : equip == null ? new ArrayList<Equipamento>() : equip) {
            if (!e.ativo || !e.emUso()) continue;
            int i = etapa(e.tipo);
            qtd[i]++;
            if (e.pronto()) prontos[i]++;
            else if (e.previstoFim != null) menorFalta[i] = Math.min(menorFalta[i], e.previstoFim.getTime());
        }
        linha1[NOVO] = "Clique para abrir";
        linha2[NOVO] = semTanque > 0 ? semTanque + " lote(s) sem tanque" : "e escolher o produto";
        for (int i = BRASSAGEM; i <= MATURACAO; i++) {
            linha1[i] = qtd[i] == 0 ? "vazio" : qtd[i] + (qtd[i] == 1 ? " lote" : " lotes");
            if (prontos[i] > 0) linha2[i] = "PRONTO: " + prontos[i] + " (clique p/ avançar)";
            else if (menorFalta[i] != Long.MAX_VALUE) linha2[i] = PainelFabrica.falta(new java.util.Date(menorFalta[i]));
            else linha2[i] = qtd[i] == 0 ? "" : "sem tempo definido";
            cores[i] = qtd[i] == 0 ? VAZIO : prontos[i] > 0 ? PainelFabrica.AMARELO : PainelFabrica.VERMELHO;
        }
        linha1[ENVASE] = emQuarentena == 0 ? "nenhum em quarentena" : emQuarentena + " em quarentena";
        linha2[ENVASE] = qtd[MATURACAO] > 0 ? "clique: fim da produção" : "";
        cores[ENVASE] = emQuarentena > 0 ? VERDE : VAZIO;
        repaint();
    }

    private int noPonto(Point p) {
        for (int i = 0; i < 6; i++) if (areas[i] != null && areas[i].contains(p)) return i;
        return -1;
    }

    @Override public String getToolTipText(MouseEvent ev) {
        switch (noPonto(ev.getPoint())) {
            case NOVO: return "Abre um lote (baixa dos insumos) e já coloca no primeiro tanque de brassagem livre";
            case ENVASE: return "Fim da produção: o lote sai da maturação e vai para a quarentena";
            case -1: return null;
            default: return "Lotes nesta etapa: avançar para o próximo tanque, ver o lote";
        }
    }

    @Override public Dimension getPreferredSize() { return new Dimension(6 * 150 + 5 * SETA + 40, ALT + 24); }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int larg = Math.max(130, (getWidth() - 40 - 5 * SETA) / 6), x = 20, y = 12;
        for (int i = 0; i < 6; i++) {
            areas[i] = new Rectangle(x, y, larg, ALT);
            Color c = cores[i];
            g.setColor(c);
            g.fillRoundRect(x, y, larg, ALT, 14, 14);
            g.setColor(c == VAZIO ? new Color(0xB0BEC5) : c.darker());
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(x, y, larg, ALT, 14, 14);
            Color txt = escuro(c) ? Color.WHITE : TEXTO;
            g.setColor(txt);
            g.setFont(getFont().deriveFont(Font.BOLD, 13f));
            centro(g, TITULOS[i], x + larg / 2, y + 28, larg - 10);
            g.setFont(getFont().deriveFont(Font.BOLD, 12f));
            centro(g, linha1[i], x + larg / 2, y + 54, larg - 10);
            g.setFont(getFont().deriveFont(11f));
            centro(g, linha2[i], x + larg / 2, y + 74, larg - 10);
            if (i < 5) {
                int sx = x + larg + 4, sy = y + ALT / 2;
                g.setColor(new Color(0x90A4AE));
                g.setStroke(new BasicStroke(3f));
                g.drawLine(sx, sy, sx + SETA - 10, sy);
                g.fillPolygon(new int[]{sx + SETA - 4, sx + SETA - 13, sx + SETA - 13}, new int[]{sy, sy - 7, sy + 7}, 3);
            }
            x += larg + SETA;
        }
        g.dispose();
    }

    private static void centro(Graphics2D g, String s, int cx, int y, int max) {
        if (s == null || s.isEmpty()) return;
        FontMetrics fm = g.getFontMetrics();
        while (s.length() > 3 && fm.stringWidth(s) > max) s = s.substring(0, s.length() - 2) + "…";
        g.drawString(s, cx - fm.stringWidth(s) / 2, y);
    }

    private static boolean escuro(Color c) { return (c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114) / 1000 < 140; }
}
