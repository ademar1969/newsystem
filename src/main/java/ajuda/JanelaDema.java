package ajuda;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;

/**
 * Janela do Dema: o boneco a esquerda e o balao de fala a direita.
 * Nao trava o sistema (a pessoa pode seguir as instrucoes com ele aberto).
 * Pode ser arrastada. Esc fecha, setas/Enter passam as falas.
 */
final class JanelaDema extends JDialog {

    private static JanelaDema aberta;

    private static final Color AZUL = new Color(0x0A, 0x6E, 0xD1);
    private static final Color AZUL_ESCURO = new Color(0x1D, 0x2D, 0x3E);
    private static final Color BALAO = new Color(0xFF, 0xFF, 0xFF);
    private static final Color BALAO_BORDA = new Color(0x9F, 0xB6, 0xCD);
    private static final Color TEXTO = new Color(0x22, 0x2B, 0x33);
    private static final Color SUAVE = new Color(0x6A, 0x6D, 0x70);
    private static final int LARGURA_TEXTO = 330;

    private final Dema dema = new Dema();
    private final JLabel lblTitulo = new JLabel();
    private final JLabel lblTexto = new JLabel();
    private final JLabel lblPagina = new JLabel();
    private final JLabel lblAviso = new JLabel();
    private final JButton btnVoltar = new JButton("Voltar");
    private final JButton btnProximo = new JButton("Próximo");
    private final JToggleButton btnVoz = new JToggleButton();
    /** Ultima fala: "a ajuda nao resolveu" -> o Dema oferece um treinamento no modulo. */
    private final JButton btnAinda = new JButton("Ainda com dúvida?");
    private final boolean transparente;
    private Ajuda.Topico topico;
    private String chave = "";
    private int pagina;
    private boolean emOferta;
    private String ofertaTexto = "";
    private javax.swing.Timer bocaSemVoz;

    private JanelaDema(Window dono) {
        super(dono, "Dema - ajuda", ModalityType.MODELESS);
        setUndecorated(true);
        GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        transparente = gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        if (transparente) setBackground(new Color(0, 0, 0, 0));

        Fundo raiz = new Fundo();
        raiz.setLayout(new BorderLayout());
        raiz.setBorder(new EmptyBorder(10, 6, 10, 12));

        JPanel esq = new JPanel(new BorderLayout());
        esq.setOpaque(false);
        dema.setPreferredSize(new Dimension(150, 180));
        esq.add(dema, BorderLayout.SOUTH);
        JLabel nome = new JLabel("Dema", SwingConstants.CENTER);
        nome.setFont(nome.getFont().deriveFont(Font.BOLD, 13f));
        nome.setForeground(AZUL_ESCURO);
        esq.add(nome, BorderLayout.NORTH);
        raiz.add(esq, BorderLayout.WEST);

        JPanel balao = new JPanel(new BorderLayout(0, 8));
        balao.setOpaque(false);
        balao.setBorder(new EmptyBorder(14, 44, 12, 18));

        JPanel topo = new JPanel(new BorderLayout());
        topo.setOpaque(false);
        lblTitulo.setFont(lblTitulo.getFont().deriveFont(Font.BOLD, 15f));
        lblTitulo.setForeground(AZUL);
        topo.add(lblTitulo, BorderLayout.CENTER);
        JButton fechar = new JButton("×");
        fechar.setFont(fechar.getFont().deriveFont(Font.BOLD, 18f));
        fechar.setForeground(SUAVE);
        fechar.setToolTipText("Fechar (Esc)");
        fechar.setBorderPainted(false);
        fechar.setContentAreaFilled(false);
        fechar.setFocusable(false);
        fechar.setMargin(new Insets(0, 4, 0, 0));
        fechar.addActionListener(e -> fechar());
        topo.add(fechar, BorderLayout.EAST);
        balao.add(topo, BorderLayout.NORTH);

        lblTexto.setFont(lblTexto.getFont().deriveFont(13.5f));
        lblTexto.setForeground(TEXTO);
        lblTexto.setVerticalAlignment(SwingConstants.TOP);
        balao.add(lblTexto, BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout(6, 0));
        rodape.setOpaque(false);
        JPanel esqRod = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        esqRod.setOpaque(false);
        btnVoz.setIcon(new IconeVoz(false));
        btnVoz.setSelectedIcon(new IconeVoz(true));
        btnVoz.setFocusable(false);
        btnVoz.setMargin(new Insets(2, 4, 2, 4));
        btnVoz.setSelected(Voz.ligada());
        btnVoz.addActionListener(e -> {
            Voz.setLigada(btnVoz.isSelected());
            atualizarVoz();
            if (btnVoz.isSelected()) falar();
            else calar();
        });
        esqRod.add(btnVoz);
        // Manual completo em PDF (todos os módulos, com os textos do Dema)
        JButton btnManual = new JButton("Manual (PDF)");
        btnManual.setToolTipText("Abre o manual do sistema em PDF, com a explicação de cada módulo");
        btnManual.setFocusable(false);
        btnManual.setMargin(new Insets(2, 6, 2, 6));
        btnManual.setForeground(AZUL);
        btnManual.addActionListener(e -> ManualPdf.gerarEAbrir(this));
        esqRod.add(btnManual);
        lblPagina.setForeground(SUAVE);
        esqRod.add(lblPagina);
        rodape.add(esqRod, BorderLayout.WEST);
        JPanel dirRod = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dirRod.setOpaque(false);
        btnVoltar.addActionListener(e -> {
            if (emOferta) ir(topico.falas.size() - 1);
            else ir(pagina - 1);
        });
        btnProximo.addActionListener(e -> {
            if (emOferta) agendarTreinamento();
            else if (pagina >= topico.falas.size() - 1) fechar();
            else ir(pagina + 1);
        });
        btnAinda.setToolTipText("A explicação não resolveu? O Dema agenda um treinamento com a equipe");
        btnAinda.setForeground(new Color(0xB8, 0x26, 0x2D));
        btnAinda.setBorderPainted(false);
        btnAinda.setContentAreaFilled(false);
        btnAinda.setFocusable(false);
        btnAinda.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnAinda.addActionListener(e -> mostrarOferta());
        dirRod.add(btnAinda);
        dirRod.add(btnVoltar);
        dirRod.add(btnProximo);
        rodape.add(dirRod, BorderLayout.EAST);
        lblAviso.setFont(lblAviso.getFont().deriveFont(11f));
        lblAviso.setForeground(SUAVE);
        JPanel sul = new JPanel(new BorderLayout(0, 4));
        sul.setOpaque(false);
        sul.add(lblAviso, BorderLayout.NORTH);
        sul.add(rodape, BorderLayout.SOUTH);
        balao.add(sul, BorderLayout.SOUTH);
        raiz.add(balao, BorderLayout.CENTER);

        setContentPane(raiz);
        getRootPane().setDefaultButton(btnProximo);

        // teclado
        JRootPane r = getRootPane();
        r.registerKeyboardAction(e -> fechar(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> { if (!emOferta && pagina < topico.falas.size() - 1) ir(pagina + 1); },
                KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> ir(pagina - 1), KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        // arrastar pela janela inteira
        MouseAdapter arrasto = new MouseAdapter() {
            private Point inicio;
            @Override public void mousePressed(MouseEvent e) { inicio = e.getPoint(); }
            @Override public void mouseDragged(MouseEvent e) {
                if (inicio == null) return;
                Point p = getLocation();
                setLocation(p.x + e.getX() - inicio.x, p.y + e.getY() - inicio.y);
            }
        };
        raiz.addMouseListener(arrasto);
        raiz.addMouseMotionListener(arrasto);
        dema.addMouseListener(arrasto);
        dema.addMouseMotionListener(arrasto);
        dema.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        dema.setToolTipText("Arraste para mudar o Dema de lugar");

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                calar();
                dema.parar();
                if (aberta == JanelaDema.this) aberta = null;
            }
        });
    }

    /** Abre (ou reaproveita) a janela do Dema sobre a janela dona. chave = codigo da tela (para a oferta de treinamento). */
    static void mostrar(Window dono, Ajuda.Topico t, String chave) {
        if (aberta != null && aberta.getOwner() != dono) {
            aberta.dispose();
            aberta = null;
        }
        boolean nova = aberta == null;
        if (nova) aberta = new JanelaDema(dono);
        aberta.topico = t;
        aberta.chave = chave == null ? "" : chave;
        aberta.lblTitulo.setText(t.titulo);
        aberta.ir(0);
        aberta.pack();
        if (nova) aberta.posicionar(dono);
        aberta.setVisible(true);
        aberta.toFront();
    }

    private void posicionar(Window dono) {
        Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = getWidth(), h = getHeight();
        if (dono instanceof Dialog && dono.isShowing()) {
            // janela de dialogo: o Dema fica do lado, sem cobrir (direita, esquerda, embaixo, em cima)
            Rectangle d = dono.getBounds();
            Point[] lugares = {
                    new Point(d.x + d.width + 8, d.y + Math.max(0, d.height - h)),
                    new Point(d.x - w - 8, d.y + Math.max(0, d.height - h)),
                    new Point(d.x + (d.width - w) / 2, d.y + d.height + 8),
                    new Point(d.x + (d.width - w) / 2, d.y - h - 8)};
            for (Point p : lugares) {
                Rectangle r = new Rectangle(p.x, p.y, w, h);
                if (tela.contains(r)) {
                    setLocation(p);
                    return;
                }
            }
        }
        // janela principal (ou sem espaco): canto de baixo a direita
        Rectangle area = dono != null && dono.isShowing() && !(dono instanceof Dialog) ? dono.getBounds().intersection(tela) : tela;
        if (area.isEmpty()) area = tela;
        int x = area.x + area.width - w - 24;
        int y = area.y + area.height - h - 56;
        x = Math.max(tela.x, Math.min(x, tela.x + tela.width - w));
        y = Math.max(tela.y, Math.min(y, tela.y + tela.height - h));
        setLocation(x, y);
    }

    private void ir(int p) {
        if (topico == null || p < 0 || p >= topico.falas.size()) return;
        pagina = p;
        emOferta = false;
        Ajuda.Fala f = topico.falas.get(p);
        dema.setHumor(f.humor);
        lblTitulo.setText(topico.titulo);
        lblTexto.setText("<html><div style='width:" + LARGURA_TEXTO + "px'>" + f.html + "</div></html>");
        int n = topico.falas.size();
        lblPagina.setText(n > 1 ? (p + 1) + " de " + n : "");
        btnVoltar.setText("Voltar");
        btnVoltar.setVisible(n > 1);
        btnVoltar.setEnabled(p > 0);
        btnProximo.setText(p >= n - 1 ? "Entendi!" : "Próximo");
        btnAinda.setVisible(p >= n - 1 && Ajuda.ofereceTreinamento(chave));
        atualizarVoz();
        if (isShowing()) {
            pack();
            Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            if (getY() + getHeight() > tela.y + tela.height) setLocation(getX(), tela.y + tela.height - getHeight());
        }
        falar();
    }

    private void atualizarVoz() {
        btnVoz.setSelected(Voz.ligada());
        btnVoz.setEnabled(Voz.disponivel());
        btnVoz.setToolTipText(!Voz.disponivel() ? "Voz indisponível neste computador"
                : Voz.ligada() ? "Voz ligada (clique para silenciar)" : "Voz desligada (clique para ouvir)");
        lblAviso.setText(System.getProperty("os.name", "").toLowerCase().contains("win") && !Voz.disponivel()
                ? "Este computador não tem voz em português instalada; o Dema fala só pelo balão." : "");
    }

    private void falar() {
        falar(emOferta ? ofertaTexto : topico.falas.get(pagina).texto);
    }

    private void falar(String texto) {
        calar();
        if (Voz.disponivel() && Voz.ligada()) {
            dema.setFalando(true);
            Voz.falar(texto, codigo -> {
                dema.setFalando(false);
                if (codigo == Voz.SEM_VOZ_PT) {
                    atualizarVoz();
                    pack();
                    mexerBoca(texto);
                }
            });
        } else {
            mexerBoca(texto);
        }
    }

    // =====================================================================
    // Oferta de treinamento (a ajuda nao resolveu)
    // =====================================================================
    /** Nome do modulo para o treinamento: o titulo do topico (telas gerais viram "Geral"). */
    private String modulo() {
        String k = chave == null ? "" : chave.toUpperCase(java.util.Locale.ROOT);
        if (k.equals("BEMVINDO") || k.equals("MENU") || k.isEmpty()) return "Geral (vários módulos)";
        return topico.titulo;
    }

    private void mostrarOferta() {
        Ajuda.OfertaTreinamento o = Ajuda.ofertaTreinamento();
        if (o == null) return;
        emOferta = true;
        String mod = modulo(), valor = o.valorHora();
        // o texto pode ser trocado no ajuda.txt (topico TREINAMENTO, com %MODULO% e %VALOR%)
        Ajuda.Topico t = Ajuda.topico("TREINAMENTO");
        String html, texto;
        if (t != null && !t.falas.isEmpty()) {
            Ajuda.Fala f = t.falas.get(0);
            html = f.html.replace("%MODULO%", esc(mod)).replace("%VALOR%", esc(valor));
            texto = f.texto.replace("%MODULO%", mod).replace("%VALOR%", valor);
            dema.setHumor(f.humor);
        } else {
            html = "Sem problema, tem coisa que fica mais fácil vendo junto! Posso agendar um <b>treinamento ao vivo</b> com a nossa equipe sobre <b>"
                    + esc(mod) + "</b>.<br><br>É <b>" + esc(valor) + " por hora</b>, pago no PIX. Você escolhe o dia e o horário na agenda e,"
                    + " assim que o PIX cai, o treinamento fica confirmado. Dá para reagendar depois.";
            texto = "Sem problema, tem coisa que fica mais fácil vendo junto! Posso agendar um treinamento ao vivo com a nossa equipe sobre "
                    + mod + ". É " + valor + " por hora, pago no PIX. Você escolhe o dia e o horário na agenda e, assim que o PIX cai,"
                    + " o treinamento fica confirmado.";
            dema.setHumor(Dema.Humor.DICA);
        }
        ofertaTexto = texto;
        lblTitulo.setText("Treinamento: " + mod);
        lblTexto.setText("<html><div style='width:" + LARGURA_TEXTO + "px'>" + html + "</div></html>");
        lblPagina.setText("");
        btnAinda.setVisible(false);
        btnVoltar.setVisible(true);
        btnVoltar.setEnabled(true);
        btnProximo.setText("Agendar treinamento");
        if (isShowing()) pack();
        falar();
    }

    private void agendarTreinamento() {
        Ajuda.OfertaTreinamento o = Ajuda.ofertaTreinamento();
        Window dono = getOwner();
        String mod = modulo(), cod = chave;
        String duvida = "Pedi ajuda ao Dema na tela " + (cod == null || cod.isEmpty() ? "" : cod + " - ") + topico.titulo + " e ainda tenho dúvida.";
        fechar();
        if (o != null) SwingUtilities.invokeLater(() -> o.abrir(dono, mod, cod, duvida));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Sem voz: o Dema "fala" pelo tempo aproximado de leitura do texto. */
    private void mexerBoca(String texto) {
        dema.setFalando(true);
        int ms = Math.max(1200, Math.min(6000, texto.length() * 45));
        bocaSemVoz = new javax.swing.Timer(ms, e -> dema.setFalando(false));
        bocaSemVoz.setRepeats(false);
        bocaSemVoz.start();
    }

    private void calar() {
        Voz.parar();
        if (bocaSemVoz != null) bocaSemVoz.stop();
        dema.setFalando(false);
    }

    private void fechar() {
        calar();
        dispose();
    }

    // =====================================================================
    // Fundo: balao com rabicho apontando para o Dema
    // =====================================================================
    private final class Fundo extends JPanel {
        Fundo() { setOpaque(!transparente); setBackground(new Color(0xEE, 0xF3, 0xF8)); }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int x0 = 162, y0 = 6, w = getWidth() - x0 - 8, h = getHeight() - 14;
            RoundRectangle2D caixa = new RoundRectangle2D.Double(x0 + 14, y0, w - 14, h, 22, 22);
            Path2D rabo = new Path2D.Double();
            rabo.moveTo(x0 + 16, h - 70);
            rabo.lineTo(x0 - 4, h - 40);
            rabo.lineTo(x0 + 18, h - 48);
            rabo.closePath();
            Area a = new Area(caixa);
            a.add(new Area(rabo));
            // sombra
            g.setColor(new Color(0, 0, 0, transparente ? 40 : 18));
            g.translate(2, 3);
            g.fill(a);
            g.translate(-2, -3);
            g.setColor(BALAO);
            g.fill(a);
            g.setColor(BALAO_BORDA);
            g.setStroke(new BasicStroke(1.4f));
            g.draw(a);
            g.dispose();
        }
    }

    /** Alto-falante desenhado (sem depender de fonte com emoji). */
    private static final class IconeVoz implements Icon {
        private final boolean ligado;

        IconeVoz(boolean ligado) { this.ligado = ligado; }

        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, y);
            g.setColor(c.isEnabled() ? AZUL_ESCURO : Color.GRAY);
            Path2D f = new Path2D.Double();
            f.moveTo(2, 7); f.lineTo(6, 7); f.lineTo(11, 3); f.lineTo(11, 17); f.lineTo(6, 13); f.lineTo(2, 13);
            f.closePath();
            g.fill(f);
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (ligado) {
                g.draw(new Arc2D.Double(9, 6, 7, 8, -55, 110, Arc2D.OPEN));
                g.draw(new Arc2D.Double(9, 3, 11, 14, -55, 110, Arc2D.OPEN));
            } else {
                g.setColor(new Color(0xBB, 0x00, 0x00));
                g.draw(new Line2D.Double(14, 7, 19, 13));
                g.draw(new Line2D.Double(19, 7, 14, 13));
            }
            g.dispose();
        }

        @Override public int getIconWidth() { return 21; }

        @Override public int getIconHeight() { return 20; }
    }
}
