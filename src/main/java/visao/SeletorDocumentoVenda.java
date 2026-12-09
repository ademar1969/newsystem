package visao;

import java.awt.*;
import java.awt.event.*;
import java.util.EnumSet;
import java.util.Set;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * ============================================================================
 *  SELETOR DO DOCUMENTO DA VENDA (tela de finalizacao)
 * ============================================================================
 *   F9  - Cupom Fiscal (NFC-e)
 *   F10 - Nota Fiscal (NF-e)
 *   F11 - Pedido (sem valor fiscal)
 *   F1  - Nenhum (finaliza sem emitir/imprimir)
 *   ESC - Cancela e volta para a venda
 *
 *  Troca direta do JOptionPane "Emitir Documento" (devolve 0,1,2,3 ou -1):
 *
 *     int opcao = SeletorDocumentoVenda.escolherDocumentoPedido(this, numeroPedido);
 *
 *  Ou, usando o tipo:
 *
 *     SeletorDocumentoVenda.Tipo tipo = SeletorDocumentoVenda.escolher(this, "R$ 150,00");
 *     if (tipo == null) return;                 // ESC: volta para a venda
 *     switch (tipo) {
 *         case CUPOM_NFCE: ... transmitirNFCe(...) ...; break;
 *         case NFE:        ... ; break;
 *         case PEDIDO:     ... imprimir pedido ...; break;
 *         case NENHUM:     ... so grava a venda ...; break;
 *     }
 * ============================================================================
 */
public class SeletorDocumentoVenda extends JDialog {

    public enum Tipo {
        CUPOM_NFCE(KeyEvent.VK_F9,  "F9",  "Cupom Fiscal", "NFC-e - consumidor final"),
        NFE       (KeyEvent.VK_F10, "F10", "Nota Fiscal",  "NF-e - cliente com CPF/CNPJ"),
        PEDIDO    (KeyEvent.VK_F11, "F11", "Pedido",       "Comprovante sem valor fiscal"),
        NENHUM    (KeyEvent.VK_F1,  "F1",  "Nenhum",       "Apenas registra a venda");

        public final int tecla;
        public final String rotuloTecla;
        public final String titulo;
        public final String descricao;

        Tipo(int tecla, String rotuloTecla, String titulo, String descricao) {
            this.tecla = tecla;
            this.rotuloTecla = rotuloTecla;
            this.titulo = titulo;
            this.descricao = descricao;
        }
    }

    private static final Color AZUL_ESCURO = new Color(10, 42, 74);
    private static final Color TEXTO = new Color(30, 38, 50);
    private static final Color TEXTO_SUAVE = new Color(100, 112, 128);
    private static final Color BORDA = new Color(214, 221, 230);
    private static final Color FUNDO = new Color(242, 245, 249);
    private static final String FONTE = "Segoe UI";

    private static final Color[] CORES = {
            new Color(28, 122, 88),   // Cupom
            new Color(24, 76, 120),   // NF-e
            new Color(214, 96, 20),   // Pedido
            new Color(84, 98, 116)    // Nenhum
    };

    private Tipo escolhido;

    // ==================================================================
    // USO
    // ==================================================================

    /** Mostra o seletor com todas as opcoes. Devolve a opcao ou null (ESC). */
    public static Tipo escolher(Component pai, String totalFormatado) {
        return escolher(pai, totalFormatado, EnumSet.allOf(Tipo.class));
    }

    /**
     * SUBSTITUTO DIRETO do JOptionPane.showOptionDialog de "Emitir Documento".
     * Devolve o MESMO numero que o JOptionPane devolvia:
     *   0 = Cupom NFC-e (F9) | 1 = NF-e (F10) | 2 = Pedido (F11) | 3 = Nenhum (F1)
     *   JOptionPane.CLOSED_OPTION (-1) = ESC / fechou a janela
     */
    public static int escolherDocumentoPedido(Component pai, Object numeroPedido) {
        Tipo t = mostrar(pai, "Pedido N. " + numeroPedido, "Qual documento deseja emitir?",
                null, EnumSet.allOf(Tipo.class));
        return t == null ? JOptionPane.CLOSED_OPTION : t.ordinal();
    }

    /**
     * Mostra o seletor so com algumas opcoes habilitadas
     * (ex.: sem NF-e quando a venda nao tem cliente identificado).
     */
    public static Tipo escolher(Component pai, String totalFormatado, Set<Tipo> habilitados) {
        return mostrar(pai, "Como deseja finalizar a venda?", null,
                (totalFormatado == null || totalFormatado.trim().isEmpty()) ? null : "Total: " + totalFormatado,
                habilitados);
    }

    private static Tipo mostrar(Component pai, String titulo, String subtitulo, String destaque, Set<Tipo> habilitados) {
        Window dono = pai == null ? null
                : (pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai));
        return mostrar(dono, dono, titulo, subtitulo, destaque, habilitados);
    }

    private static Tipo mostrar(Window dono, Component centralizarEm, String titulo, String subtitulo,
                                String destaque, Set<Tipo> habilitados) {
        SeletorDocumentoVenda d = new SeletorDocumentoVenda(dono, titulo, subtitulo, destaque, habilitados);
        d.setLocationRelativeTo(centralizarEm);
        d.setVisible(true); // modal: espera a escolha
        return d.escolhido;
    }

    // ==================================================================
    // TELA
    // ==================================================================
    private SeletorDocumentoVenda(Window dono, String titulo, String subtitulo, String destaque,
                                  Set<Tipo> habilitados) {
        super(dono, "Emitir Documento", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        // 1.31.1: "Entregar" (F12) quando a janela e de um pedido ja gravado: grava o endereco / datas de entrega e
        // imprime a Ordem de Entrega (termica ou A4); a janela continua aberta para escolher o documento
        final long pedido = numeroPedido(titulo);
        final Runnable entregar = pedido <= 0 ? null : () -> EntregaPedido.abrir(this, pedido, usuarioLogado());
        setContentPane(criarPainel(titulo, subtitulo, destaque, habilitados, tipo -> {
            escolhido = tipo;
            dispose();
        }, entregar));

        // Teclas F9, F10, F11, F1 e ESC valem na janela toda
        JRootPane rp = getRootPane();
        InputMap im = rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = rp.getActionMap();
        for (Tipo t : Tipo.values()) {
            if (!habilitados.contains(t)) continue;
            im.put(KeyStroke.getKeyStroke(t.tecla, 0), "doc_" + t.name());
            am.put("doc_" + t.name(), new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) {
                    escolhido = t;
                    dispose();
                }
            });
        }
        if (entregar != null) {
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0), "entregar");
            am.put("entregar", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { entregar.run(); }
            });
        }
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelar");
        am.put("cancelar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                escolhido = null;
                dispose();
            }
        });

        pack();
        setLocationRelativeTo(dono);
    }

    interface AoEscolher { void escolheu(Tipo t); }

    /** 1.31.1: numero do pedido no titulo "Pedido N. 366" (0 = sem pedido). */
    static long numeroPedido(String titulo) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)pedido\\s*n\\D{0,3}(\\d+)").matcher(titulo == null ? "" : titulo);
        return m.find() ? Long.parseLong(m.group(1)) : 0;
    }

    private static String usuarioLogado() {
        try {
            String u = SessaoUsuario.getInstancia().getUsuario();
            return u == null ? "" : u;
        } catch (Exception e) {
            return "";
        }
    }

    /** Monta o conteudo (separado para poder ser reaproveitado/testado). */
    static JPanel criarPainel(String tituloTexto, String subtitulo, String destaque,
                              Set<Tipo> habilitados, AoEscolher aoEscolher, Runnable aoEntregar) {
        JPanel raiz = new JPanel(new BorderLayout());
        raiz.setBackground(FUNDO);

        // Cabecalho com o total
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(14, 20, 14, 20));
        JPanel textosTopo = new JPanel();
        textosTopo.setOpaque(false);
        textosTopo.setLayout(new BoxLayout(textosTopo, BoxLayout.Y_AXIS));
        JLabel titulo = new JLabel(tituloTexto);
        titulo.setFont(new Font(FONTE, Font.BOLD, 16));
        titulo.setForeground(Color.WHITE);
        textosTopo.add(titulo);
        if (subtitulo != null) {
            JLabel sub = new JLabel(subtitulo);
            sub.setFont(new Font(FONTE, Font.PLAIN, 13));
            sub.setForeground(new Color(170, 190, 212));
            textosTopo.add(Box.createVerticalStrut(2));
            textosTopo.add(sub);
        }
        topo.add(textosTopo, BorderLayout.WEST);
        if (destaque != null) {
            JLabel lblTotal = new JLabel(destaque);
            lblTotal.setFont(new Font(FONTE, Font.BOLD, 18));
            lblTotal.setForeground(new Color(255, 214, 102));
            topo.add(lblTotal, BorderLayout.EAST);
        }
        raiz.add(topo, BorderLayout.NORTH);

        // Opcoes
        JPanel grade = new JPanel(new GridLayout(2, 2, 14, 14));
        grade.setOpaque(false);
        grade.setBorder(new EmptyBorder(18, 20, 10, 20));
        // F1 (Nenhum) primeiro e os documentos fiscais por último, para não emitir cupom / NF-e sem querer
        Tipo[] ordem = {Tipo.NENHUM, Tipo.PEDIDO, Tipo.NFE, Tipo.CUPOM_NFCE};
        for (Tipo t : ordem) {
            grade.add(new Opcao(t.rotuloTecla, t.titulo, t.descricao, CORES[t.ordinal()], habilitados.contains(t), () -> aoEscolher.escolheu(t)));
        }
        JPanel centro = new JPanel(new BorderLayout());
        centro.setOpaque(false);
        centro.add(grade, BorderLayout.CENTER);
        if (aoEntregar != null) {
            JPanel linha = new JPanel(new BorderLayout());
            linha.setOpaque(false);
            linha.setBorder(new EmptyBorder(4, 20, 10, 20));
            linha.add(new Opcao("F12", "Entregar", "Ordem de Entrega com endereço e data (térmica ou A4)",
                    new Color(124, 58, 160), true, aoEntregar), BorderLayout.CENTER);
            centro.add(linha, BorderLayout.SOUTH);
        }
        raiz.add(centro, BorderLayout.CENTER);

        JLabel rodape = new JLabel("Pressione a tecla da opção  •  ESC volta para a venda", SwingConstants.CENTER);
        rodape.setFont(new Font(FONTE, Font.PLAIN, 12));
        rodape.setForeground(TEXTO_SUAVE);
        rodape.setBorder(new EmptyBorder(0, 0, 14, 0));
        raiz.add(rodape, BorderLayout.SOUTH);
        return raiz;
    }

    /**
     * 1.31.4: "Imprimir na termica?" no mesmo visual da tela Emitir Documento.
     * F1 = Imprimir, F2 = Nao imprimir. "Nao imprimir" vem MARCADO: Enter, ESC ou fechar = nao imprime.
     */
    public static boolean perguntarImprimir(Component pai, String titulo, String pergunta) {
        Window dono = pai == null ? null : (pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai));
        final boolean[] imprimir = {false};
        JDialog d = new JDialog(dono, "Imprimir na térmica?", ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        d.setResizable(false);

        JPanel raiz = new JPanel(new BorderLayout());
        raiz.setBackground(FUNDO);
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(14, 20, 14, 20));
        JPanel textosTopo = new JPanel();
        textosTopo.setOpaque(false);
        textosTopo.setLayout(new BoxLayout(textosTopo, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(titulo);
        t.setFont(new Font(FONTE, Font.BOLD, 16));
        t.setForeground(Color.WHITE);
        textosTopo.add(t);
        JLabel sub = new JLabel(pergunta);
        sub.setFont(new Font(FONTE, Font.PLAIN, 13));
        sub.setForeground(new Color(170, 190, 212));
        textosTopo.add(Box.createVerticalStrut(2));
        textosTopo.add(sub);
        topo.add(textosTopo, BorderLayout.WEST);
        raiz.add(topo, BorderLayout.NORTH);

        JPanel grade = new JPanel(new GridLayout(1, 2, 14, 14));
        grade.setOpaque(false);
        grade.setBorder(new EmptyBorder(18, 20, 10, 20));
        grade.add(new Opcao("F1", "Imprimir", "Imprime na impressora térmica", new Color(22, 128, 61), true,
                () -> { imprimir[0] = true; d.dispose(); }));
        Opcao nao = new Opcao("F2", "Não imprimir", "Marcado  •  Enter confirma", new Color(90, 98, 110), true,
                () -> { imprimir[0] = false; d.dispose(); });
        nao.marcada = true;
        grade.add(nao);
        raiz.add(grade, BorderLayout.CENTER);
        JLabel rodape = new JLabel("F1 imprime  •  F2, Enter ou ESC não imprime", SwingConstants.CENTER);
        rodape.setFont(new Font(FONTE, Font.PLAIN, 12));
        rodape.setForeground(TEXTO_SUAVE);
        rodape.setBorder(new EmptyBorder(0, 0, 14, 0));
        raiz.add(rodape, BorderLayout.SOUTH);
        d.setContentPane(raiz);

        JRootPane rp = d.getRootPane();
        rp.registerKeyboardAction(e -> { imprimir[0] = true; d.dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        for (int tecla : new int[]{KeyEvent.VK_F2, KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE}) {
            rp.registerKeyboardAction(e -> { imprimir[0] = false; d.dispose(); },
                    KeyStroke.getKeyStroke(tecla, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        d.pack();
        d.setLocationRelativeTo(dono);
        d.setVisible(true);
        return imprimir[0];
    }

    /** Botao grande com a tecla em destaque. */
    private static class Opcao extends JPanel {
        private final Color cor;
        private final boolean ativo;
        private boolean destaque;
        /** 1.31.4: opcao ja marcada (borda colorida mesmo sem o mouse em cima). */
        boolean marcada;

        Opcao(String rotuloTecla, String titulo, String descricao, Color cor, boolean ativo, Runnable acao) {
            this.cor = cor;
            this.ativo = ativo;
            setOpaque(false);
            setLayout(new BorderLayout(14, 0));
            setBorder(new EmptyBorder(14, 16, 14, 16));
            setPreferredSize(new Dimension(290, 84));
            if (ativo) setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            JLabel tecla = new JLabel(rotuloTecla, SwingConstants.CENTER) {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(ativo ? cor : BORDA);
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            tecla.setFont(new Font(FONTE, Font.BOLD, 18));
            tecla.setForeground(Color.WHITE);
            tecla.setPreferredSize(new Dimension(58, 52));
            add(tecla, BorderLayout.WEST);

            JPanel textos = new JPanel();
            textos.setOpaque(false);
            textos.setLayout(new BoxLayout(textos, BoxLayout.Y_AXIS));
            JLabel t = new JLabel(titulo);
            t.setFont(new Font(FONTE, Font.BOLD, 16));
            t.setForeground(ativo ? TEXTO : TEXTO_SUAVE);
            JLabel d = new JLabel(ativo ? descricao : "Indisponível para esta venda");
            d.setFont(new Font(FONTE, Font.PLAIN, 12));
            d.setForeground(TEXTO_SUAVE);
            textos.add(Box.createVerticalGlue());
            textos.add(t);
            textos.add(Box.createVerticalStrut(3));
            textos.add(d);
            textos.add(Box.createVerticalGlue());
            add(textos, BorderLayout.CENTER);

            if (ativo) {
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { destaque = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e)  { destaque = false; repaint(); }
                    @Override public void mouseReleased(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) acao.run();
                    }
                });
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            boolean realce = destaque || marcada;
            g2.setColor(!ativo ? new Color(236, 239, 243) : realce ? new Color(248, 251, 255) : Color.WHITE);
            g2.fillRoundRect(0, 0, w - 1, h - 1, 14, 14);
            g2.setColor(realce ? cor : BORDA);
            g2.setStroke(new BasicStroke(marcada ? 3f : destaque ? 2f : 1f));
            g2.drawRoundRect(0, 0, w - 1, h - 1, 14, 14);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // ==================================================================
    // SUBSTITUICAO AUTOMATICA DA JANELA ANTIGA "Emitir Documento"
    // ------------------------------------------------------------------
    // Chame UMA vez ao iniciar o sistema (o TelaMenuPrincipal ja chama):
    //     SeletorDocumentoVenda.instalarSubstituicaoAutomatica();
    //
    // Sempre que qualquer tela abrir o JOptionPane antigo com o titulo
    // "Emitir Documento" e 4 botoes (Cupom, NF-e, Pedido, Nenhum), ele e
    // escondido e esta tela moderna aparece no lugar. A escolha e devolvida
    // ao JOptionPane antigo, entao o codigo que o chamou continua igual.
    // ==================================================================
    private static boolean substituicaoInstalada = false;

    public static synchronized void instalarSubstituicaoAutomatica() {
        if (substituicaoInstalada) return;
        substituicaoInstalada = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(evento -> {
            if (evento.getID() != WindowEvent.WINDOW_OPENED) return;
            Object origem = evento.getSource();
            if (!(origem instanceof JDialog) || origem instanceof SeletorDocumentoVenda) return;
            JDialog antigo = (JDialog) origem;
            if (!"Emitir Documento".equalsIgnoreCase(String.valueOf(antigo.getTitle()).trim())) return;

            JOptionPane pane = localizarOptionPane(antigo.getContentPane());
            if (pane == null || pane.getOptions() == null || pane.getOptions().length != 4) return;

            // Tira a janela antiga da vista (ela continua "aberta" esperando a resposta)
            Component referencia = antigo.getOwner() != null ? antigo.getOwner() : null;
            antigo.setLocation(-10000, -10000);

            String[] linhas = textoDaMensagem(pane.getMessage()).split("\\r?\\n");
            String titulo = linhas.length > 0 && !linhas[0].trim().isEmpty() ? linhas[0].trim() : "Emitir Documento";
            String subtitulo = linhas.length > 1 ? linhas[1].trim() : "Qual documento deseja emitir?";

            SwingUtilities.invokeLater(() -> {
                Tipo t = null;
                try {
                    t = mostrar(antigo, referencia, titulo, subtitulo, null, EnumSet.allOf(Tipo.class));
                } catch (Throwable erro) {
                    erro.printStackTrace();
                } finally {
                    Object[] opcoes = pane.getOptions();
                    // Mesma ordem dos botoes antigos: 0 Cupom, 1 NF-e, 2 Pedido, 3 Nenhum
                    pane.setValue(t == null ? null : opcoes[t.ordinal()]);
                    // 1.31.4: fechou no X / ESC (valor null): o JOptionPane nao se fecha sozinho com null e a janela
                    // antiga ficava aberta FORA DA TELA, travando o sistema. Fecha sempre.
                    antigo.setVisible(false);
                    antigo.dispose();
                }
            });
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    /** Extrai o texto da mensagem do JOptionPane (String, HTML, JLabel ou lista). */
    private static String textoDaMensagem(Object msg) {
        if (msg == null) return "";
        if (msg instanceof Object[]) {
            StringBuilder sb = new StringBuilder();
            for (Object o : (Object[]) msg) sb.append(textoDaMensagem(o)).append("\n");
            return sb.toString();
        }
        String t = (msg instanceof JLabel) ? ((JLabel) msg).getText() : String.valueOf(msg);
        if (t == null) return "";
        if (t.trim().toLowerCase().startsWith("<html")) {
            t = t.replaceAll("(?i)<br\\s*/?>|</p>|</div>", "\n").replaceAll("<[^>]+>", "");
        }
        return t.trim();
    }

    private static JOptionPane localizarOptionPane(Container c) {
        for (Component filho : c.getComponents()) {
            if (filho instanceof JOptionPane) return (JOptionPane) filho;
            if (filho instanceof Container) {
                JOptionPane achou = localizarOptionPane((Container) filho);
                if (achou != null) return achou;
            }
        }
        return null;
    }

    /** Teste isolado. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) { }
            int opcao = escolherDocumentoPedido(null, 89);
            JOptionPane.showMessageDialog(null, "Retorno: " + opcao
                    + (opcao < 0 ? " (ESC)" : " (" + Tipo.values()[opcao].titulo + ")"));
            System.exit(0);
        });
    }
}
