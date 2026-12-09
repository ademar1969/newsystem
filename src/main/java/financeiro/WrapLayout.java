package financeiro;

import javax.swing.*;
import java.awt.*;

/**
 * 1.39.10: FlowLayout que quebra linha. Usado nas barras de botoes (Ui.barraAplicacao) para a tela caber em
 * 1024 x 768: os botoes que nao cabem descem para uma segunda linha em vez de sumirem cortados a direita.
 */
public class WrapLayout extends FlowLayout {

    public WrapLayout(int alinhamento, int hgap, int vgap) {
        super(alinhamento, hgap, vgap);
    }

    @Override public Dimension preferredLayoutSize(Container alvo) { return tamanho(alvo, true); }

    @Override public Dimension minimumLayoutSize(Container alvo) {
        Dimension d = tamanho(alvo, false);
        d.width -= getHgap() + 1;
        return d;
    }

    private Dimension tamanho(Container alvo, boolean preferido) {
        synchronized (alvo.getTreeLock()) {
            // largura disponivel: a do proprio container ou, antes do 1o layout, a do primeiro pai que ja tem tamanho
            Container c = alvo;
            while (c.getSize().width == 0 && c.getParent() != null) c = c.getParent();
            int largura = c.getSize().width;
            if (largura == 0) largura = Integer.MAX_VALUE;
            Insets in = alvo.getInsets();
            int hg = getHgap(), vg = getVgap();
            int max = largura - (in.left + in.right + hg * 2);

            Dimension dim = new Dimension(0, 0);
            int lw = 0, lh = 0;
            for (int i = 0; i < alvo.getComponentCount(); i++) {
                Component m = alvo.getComponent(i);
                if (!m.isVisible()) continue;
                Dimension d = preferido ? m.getPreferredSize() : m.getMinimumSize();
                if (lw > 0 && lw + hg + d.width > max) {
                    linha(dim, lw, lh, vg);
                    lw = 0;
                    lh = 0;
                }
                if (lw > 0) lw += hg;
                lw += d.width;
                lh = Math.max(lh, d.height);
            }
            linha(dim, lw, lh, vg);
            dim.width += in.left + in.right + hg * 2;
            dim.height += in.top + in.bottom + vg * 2;
            if (SwingUtilities.getAncestorOfClass(JScrollPane.class, alvo) != null && alvo.isValid()) dim.width -= hg + 1;
            return dim;
        }
    }

    private static void linha(Dimension dim, int lw, int lh, int vg) {
        dim.width = Math.max(dim.width, lw);
        if (dim.height > 0 && lh > 0) dim.height += vg;
        dim.height += lh;
    }

    /** Ao estreitar a janela, a altura da barra muda: pede um novo layout ao pai (uma vez por altura). */
    @Override public void layoutContainer(Container alvo) {
        super.layoutContainer(alvo);
        if (!(alvo instanceof JComponent) || alvo.getWidth() == 0) return;
        JComponent j = (JComponent) alvo;
        int h = preferredLayoutSize(alvo).height;
        Object pedido = j.getClientProperty("vn.wrap.altura");
        if (h != alvo.getHeight() && !Integer.valueOf(h).equals(pedido)) {
            j.putClientProperty("vn.wrap.altura", h);
            SwingUtilities.invokeLater(() -> {
                alvo.invalidate();
                Container p = alvo.getParent();
                if (p != null) { p.revalidate(); p.repaint(); }
            });
        }
    }
}
