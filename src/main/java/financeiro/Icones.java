package financeiro;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** Icones simples desenhados em codigo (sem arquivos de imagem). */
public final class Icones {

    public enum Tipo {
        EXECUTAR, CONFIRMAR, PDF, IMPRIMIR, SEFAZ, INFO, PASTA, CANCELAR, NOVO, SALVAR, BUSCAR, PASTA_MENU, TRANSACAO,
        FAVORITO, SUCESSO, AVISO, ERRO, ATUALIZAR, SAIR
    }

    private Icones() { }

    public static Icon de(Tipo t) { return new Desenho(t, 16); }

    public static Icon de(Tipo t, int tamanho) { return new Desenho(t, tamanho); }

    /** Versao branca (para botao azul cheio). */
    public static Icon branco(Tipo t) {
        Desenho d = new Desenho(t, 16);
        d.mono = Color.WHITE;
        return d;
    }

    /** O mesmo desenho numa cor so (texto do botao colorido). Icone que nao e daqui volta igual. */
    public static Icon mono(Icon i, Color cor) {
        if (!(i instanceof Desenho)) return i;
        Desenho o = (Desenho) i;
        Desenho d = new Desenho(o.t, o.s);
        d.mono = cor;
        return d;
    }

    /** E um icone desenhado aqui (Icones.de / branco / mono)? */
    public static boolean nosso(Icon i) { return i instanceof Desenho; }

    /** Cor unica do icone (null se for o colorido normal). */
    public static Color corMono(Icon i) { return i instanceof Desenho ? ((Desenho) i).mono : null; }

    /** Semaforo de status (verde, amarelo, vermelho ou cinza). */
    public static Icon semaforo(Color c) { return new Semaforo(c); }

    public static Icon semaforoStatus(String status) {
        if ("AUTORIZADA".equals(status)) return semaforo(new Color(0x2B, 0x9A, 0x4A));
        if ("CANCELADA".equals(status) || "REJEITADA".equals(status) || "DENEGADA".equals(status)) return semaforo(new Color(0xD0, 0x2B, 0x2B));
        if ("SEM_RETORNO".equals(status) || "PENDENTE".equals(status)) return semaforo(new Color(0xF0, 0xAB, 0x00));
        return semaforo(new Color(0xA0, 0xA6, 0xAC));
    }

    private static final class Semaforo implements Icon {
        private final Color cor;
        Semaforo(Color c) { cor = c; }
        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }
        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(cor);
            g.fill(new Ellipse2D.Double(x + 1, y + 1, 12, 12));
            g.setColor(cor.darker());
            g.draw(new Ellipse2D.Double(x + 1, y + 1, 12, 12));
            g.setColor(new Color(255, 255, 255, 110));
            g.fill(new Ellipse2D.Double(x + 3.5, y + 3, 5, 4));
            g.dispose();
        }
    }

    private static final class Desenho implements Icon {
        private final Tipo t;
        private final int s;
        /** null = colorido normal; senao, tudo nesta cor (botao azul/verde/vermelho: branco; amarelo: escuro). */
        Color mono;
        Desenho(Tipo t, int s) { this.t = t; this.s = s; }
        @Override public int getIconWidth() { return s; }
        @Override public int getIconHeight() { return s; }

        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            g.scale(s / 16.0, s / 16.0);
            boolean ativo = c == null || c.isEnabled();
            boolean branco = mono != null;
            Color unica = !branco ? null : ativo ? mono : new Color(0x7A, 0x87, 0x94);
            Color azul = branco ? unica : ativo ? TemaPadrao.DESTAQUE : new Color(0xB0, 0xB6, 0xBC);
            Color verde = branco ? unica : ativo ? new Color(0x10, 0x7E, 0x3E) : azul;
            Color vermelho = branco ? unica : ativo ? new Color(0xBB, 0x00, 0x00) : azul;
            Color amarelo = branco ? unica : ativo ? new Color(0xE9, 0x73, 0x0C) : azul;
            // detalhe interno (X, check...): branco no icone normal; no icone de uma cor, a cor do botao (efeito vazado)
            Color miolo = branco && c != null && c.getBackground() != null ? c.getBackground() : Color.WHITE;
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (t) {
                case EXECUTAR: {           // relogio com seta (F8 = executar)
                    g.setColor(verde);
                    g.draw(new Ellipse2D.Double(2, 2, 12, 12));
                    Path2D p = new Path2D.Double();
                    p.moveTo(6.5, 5); p.lineTo(11, 8); p.lineTo(6.5, 11); p.closePath();
                    g.fill(p);
                    break;
                }
                case CONFIRMAR:
                case SUCESSO: {
                    g.setColor(verde);
                    if (t == Tipo.SUCESSO) { g.fill(new Ellipse2D.Double(1, 1, 14, 14)); g.setColor(miolo); }
                    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    Path2D p = new Path2D.Double();
                    p.moveTo(4, 8.5); p.lineTo(7, 11.5); p.lineTo(12.5, 4.5);
                    g.draw(p);
                    break;
                }
                case PDF: {
                    folha(g, azul);
                    g.setColor(vermelho);
                    g.fill(new RoundRectangle2D.Double(1, 8, 10, 5, 2, 2));
                    g.setColor(miolo);
                    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 5));
                    g.drawString("PDF", 1.6f, 12.4f);
                    break;
                }
                case IMPRIMIR: {
                    g.setColor(azul);
                    g.draw(new RoundRectangle2D.Double(1.5, 6, 13, 6, 2, 2));
                    g.drawRect(4, 2, 8, 4);
                    g.fillRect(4, 10, 8, 4);
                    g.setColor(miolo);
                    g.fillRect(5, 11, 6, 2);
                    break;
                }
                case SEFAZ: {              // globo
                    g.setColor(azul);
                    g.draw(new Ellipse2D.Double(2, 2, 12, 12));
                    g.draw(new Ellipse2D.Double(5, 2, 6, 12));
                    g.drawLine(2, 8, 14, 8);
                    break;
                }
                case INFO: {
                    g.setColor(azul);
                    g.draw(new Ellipse2D.Double(1.5, 1.5, 13, 13));
                    g.fillRect(7, 7, 2, 5);
                    g.fill(new Ellipse2D.Double(7, 4, 2, 2));
                    break;
                }
                case PASTA:
                case PASTA_MENU: {
                    Color cor = t == Tipo.PASTA_MENU ? (ativo ? new Color(0xE0, 0xA8, 0x20) : azul) : azul;
                    g.setColor(cor);
                    Path2D p = new Path2D.Double();
                    p.moveTo(1.5, 4); p.lineTo(6, 4); p.lineTo(7.5, 5.5); p.lineTo(14.5, 5.5); p.lineTo(14.5, 13); p.lineTo(1.5, 13); p.closePath();
                    if (t == Tipo.PASTA_MENU) g.fill(p); else g.draw(p);
                    break;
                }
                case CANCELAR:
                case ERRO: {
                    g.setColor(vermelho);
                    g.fill(new Ellipse2D.Double(1, 1, 14, 14));
                    g.setColor(miolo);
                    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawLine(5, 5, 11, 11);
                    g.drawLine(11, 5, 5, 11);
                    break;
                }
                case AVISO: {
                    g.setColor(amarelo);
                    Path2D p = new Path2D.Double();
                    p.moveTo(8, 1.5); p.lineTo(15, 14); p.lineTo(1, 14); p.closePath();
                    g.fill(p);
                    g.setColor(miolo);
                    g.fillRect(7, 6, 2, 4);
                    g.fillRect(7, 11, 2, 2);
                    break;
                }
                case NOVO: {
                    folha(g, azul);
                    g.setColor(verde);
                    g.setStroke(new BasicStroke(2f));
                    g.drawLine(11, 9, 11, 15);
                    g.drawLine(8, 12, 14, 12);
                    break;
                }
                case SALVAR: {
                    g.setColor(azul);
                    g.draw(new RoundRectangle2D.Double(2, 2, 12, 12, 2, 2));
                    g.fillRect(5, 2, 6, 4);
                    g.drawRect(4, 9, 8, 5);
                    break;
                }
                case BUSCAR: {
                    g.setColor(azul);
                    g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Ellipse2D.Double(2, 2, 8, 8));
                    g.drawLine(9, 9, 14, 14);
                    break;
                }
                case TRANSACAO: {          // cubo
                    g.setColor(azul);
                    Path2D p = new Path2D.Double();
                    p.moveTo(8, 1.5); p.lineTo(14, 4.5); p.lineTo(14, 11.5); p.lineTo(8, 14.5); p.lineTo(2, 11.5); p.lineTo(2, 4.5); p.closePath();
                    g.draw(p);
                    g.draw(new Line2D.Double(2, 4.5, 8, 7.5));
                    g.draw(new Line2D.Double(14, 4.5, 8, 7.5));
                    g.draw(new Line2D.Double(8, 7.5, 8, 14.5));
                    break;
                }
                case FAVORITO: {
                    g.setColor(ativo ? new Color(0xE0, 0xA8, 0x20) : azul);
                    Path2D p = new Path2D.Double();
                    for (int i = 0; i < 10; i++) {
                        double r = i % 2 == 0 ? 7 : 3, a = Math.PI / 2 + i * Math.PI / 5;
                        double px = 8 + r * Math.cos(a), py = 8.5 - r * Math.sin(a);
                        if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
                    }
                    p.closePath();
                    g.fill(p);
                    break;
                }
                case ATUALIZAR: {
                    g.setColor(azul);
                    g.drawArc(2, 2, 12, 12, 40, 280);
                    Path2D p = new Path2D.Double();
                    p.moveTo(13.5, 1.5); p.lineTo(13.8, 6.2); p.lineTo(9.3, 5.2); p.closePath();
                    g.fill(p);
                    break;
                }
                case SAIR: {
                    g.setColor(vermelho);
                    g.drawRect(2, 2, 8, 12);
                    g.drawLine(7, 8, 14, 8);
                    g.drawLine(11, 5, 14, 8);
                    g.drawLine(11, 11, 14, 8);
                    break;
                }
                default:
                    break;
            }
            g.dispose();
        }

        private static void folha(Graphics2D g, Color cor) {
            g.setColor(cor);
            Path2D p = new Path2D.Double();
            p.moveTo(3, 1.5); p.lineTo(10, 1.5); p.lineTo(13.5, 5); p.lineTo(13.5, 14.5); p.lineTo(3, 14.5); p.closePath();
            g.draw(p);
            g.draw(new Line2D.Double(10, 1.5, 10, 5));
            g.draw(new Line2D.Double(10, 5, 13.5, 5));
        }
    }
}
