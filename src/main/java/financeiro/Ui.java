package financeiro;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;

/** Componentes e mensagens padrao das telas. */
public final class Ui {

    // cores (positivo, negativo, critico, neutro)
    public static final Color AZUL = TemaPadrao.AZUL_ESCURO;
    public static final Color VERDE = new Color(0x10, 0x7E, 0x3E);
    public static final Color VERMELHO = new Color(0xBB, 0x00, 0x00);
    public static final Color LARANJA = new Color(0xE9, 0x73, 0x0C);
    public static final Color CINZA = TemaPadrao.TEXTO_SUAVE;

    private Ui() { }

    public static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setForeground(TemaPadrao.TEXTO_SUAVE);
        return l;
    }

    public static JLabel titulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 15f));
        l.setForeground(TemaPadrao.TEXTO);
        l.setBorder(new EmptyBorder(0, 0, 6, 0));
        return l;
    }

    public static JButton botao(String t) {
        JButton b = new JButton(t);
        b.setMargin(new Insets(4, 12, 4, 12));
        return b;
    }

    public static JButton botao(String t, Icones.Tipo icone) {
        JButton b = botao(t);
        b.setIcon(Icones.branco(icone));   // todos os botoes sao azuis: icone branco
        b.setIconTextGap(6);
        return b;
    }

    /** Botao de destaque (azul cheio, botao da acao principal da tela). */
    public static JButton botaoPrincipal(String t) {
        JButton b = botao(t);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.putClientProperty("FlatLaf.style", "background:#0A6ED1;foreground:#FFFFFF;borderColor:#0A6ED1;"
                + "hoverBackground:#085CAF;hoverBorderColor:#085CAF;pressedBackground:#0854A0;focusedBackground:#0A6ED1");
        b.setBackground(TemaPadrao.DESTAQUE);
        b.setForeground(Color.WHITE);
        b.putClientProperty("vn.principal", Boolean.TRUE);
        return b;
    }

    /** Botao de acao irreversivel (cancelar nota, excluir): vermelho cheio com texto branco. */
    public static JButton botaoPerigo(String t, Icones.Tipo icone) {
        JButton b = icone == null ? botao(t) : botao(t, icone);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.putClientProperty("FlatLaf.style", "background:#BB0000;foreground:#FFFFFF;borderColor:#BB0000;hoverBackground:#990000;"
                + "hoverBorderColor:#990000;pressedBackground:#7A0000;focusedBackground:#BB0000;"
                + "toolbar.hoverBackground:#990000;toolbar.pressedBackground:#7A0000");
        b.setBackground(new Color(0xBB, 0x00, 0x00));
        b.setForeground(Color.WHITE);
        b.putClientProperty("vn.perigo", Boolean.TRUE);
        b.putClientProperty(CoresBotoes.CHAVE, CoresBotoes.PERIGO);
        return b;
    }

    /**
     * Botao dentro de uma barra (JToolBar): o FlatLaf deixa o fundo transparente e so pinta no hover;
     * aqui o fundo fica sempre azul com texto branco, igual aos outros botoes.
     */
    public static void estiloBotaoBarra(JButton b) {
        CoresBotoes.colorir(b);   // cor pela funcao, com fundo explicito (a barra tambem pinta)
    }

    /** Pinta de azul os botoes que forem colocados nesta barra (inclusive os adicionados depois). */
    public static void barraAzul(JToolBar tb) {
        for (Component c : tb.getComponents()) if (c instanceof JButton) estiloBotaoBarra((JButton) c);
        tb.addContainerListener(new java.awt.event.ContainerAdapter() {
            @Override public void componentAdded(java.awt.event.ContainerEvent e) {
                if (e.getChild() instanceof JButton) estiloBotaoBarra((JButton) e.getChild());
            }
        });
    }

    /** Barra de aplicacao (botoes de acao logo abaixo do titulo). */
    public static JToolBar barraAplicacao() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setRollover(true);
        tb.setLayout(new WrapLayout(FlowLayout.LEFT, 2, 1));   // 1.39.10: quebra linha em 1024 x 768
        tb.setBackground(TemaPadrao.BARRA);
        tb.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, TemaPadrao.BORDA),
                new EmptyBorder(3, 6, 3, 6)));
        barraAzul(tb);
        return tb;
    }

    /** Botao da barra de aplicacao (icone + texto, sem foco). */
    public static JButton botaoBarra(String t, Icones.Tipo icone, Runnable acao) {
        JButton b = botao(t, icone);
        b.setFocusable(false);
        b.setMargin(new Insets(3, 8, 3, 8));
        if (acao != null) b.addActionListener(e -> acao.run());
        return b;
    }

    /** Grupo "Criterios de selecao" (borda com titulo). */
    public static JPanel grupo(String titulo, JComponent conteudo) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(bordaGrupo(titulo));
        p.add(conteudo, BorderLayout.CENTER);
        return p;
    }

    public static final int MSG_SUCESSO = 0, MSG_INFO = 1, MSG_AVISO = 2, MSG_ERRO = 3;

    /** Mensagem na barra de status da janela principal (linha de mensagens). */
    public static void status(Component origem, String msg, int tipo) {
        Window w = origem == null ? null : SwingUtilities.getWindowAncestor(origem);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).mensagem(msg, tipo);
    }

    public static DefaultTableModel modelo(String... colunas) {
        return new DefaultTableModel(colunas, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    public static JTable tabela(DefaultTableModel m, int[] larguras, int... direita) {
        JTable t = new JTable(m);
        t.setRowHeight(25);
        t.setFillsViewportHeight(true);
        t.getTableHeader().setFont(t.getTableHeader().getFont().deriveFont(Font.BOLD));
        t.setAutoCreateRowSorter(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        for (int i = 0; i < larguras.length && i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        DefaultTableCellRenderer d = new DefaultTableCellRenderer();
        d.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c : direita) t.getColumnModel().getColumn(c).setCellRenderer(d);
        // Enter na tabela nao pula de linha (as telas usam Enter para abrir o registro)
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "abrir");
        return t;
    }

    /** Linha selecionada no modelo (-1 = nenhuma). */
    public static int linha(JTable t) {
        int v = t.getSelectedRow();
        return v < 0 ? -1 : t.convertRowIndexToModel(v);
    }

    public static void erro(Component pai, String msg) {
        JOptionPane.showMessageDialog(pai, msg, "VendasNFe", JOptionPane.ERROR_MESSAGE);
    }

    public static void erro(Component pai, String titulo, Exception e) {
        JOptionPane.showMessageDialog(pai, titulo + ":\n" + (e.getMessage() == null ? e.toString() : e.getMessage()),
                "VendasNFe", JOptionPane.ERROR_MESSAGE);
    }

    public static void aviso(Component pai, String msg) {
        JOptionPane.showMessageDialog(pai, msg, "VendasNFe", JOptionPane.WARNING_MESSAGE);
    }

    public static void info(Component pai, String msg) {
        JOptionPane.showMessageDialog(pai, msg, "VendasNFe", JOptionPane.INFORMATION_MESSAGE);
    }

    public static boolean confirma(Component pai, String msg) {
        return JOptionPane.showConfirmDialog(pai, msg, "VendasNFe", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    /** Mensagem com uma lista rolavel (erros de validacao da NF-e). */
    public static void lista(Component pai, String titulo, List<String> itens, int tipo) {
        JTextArea a = new JTextArea(String.join("\n", prefixar(itens)), Math.min(14, Math.max(4, itens.size() + 1)), 60);
        a.setEditable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.add(new JLabel(titulo), BorderLayout.NORTH);
        p.add(new JScrollPane(a), BorderLayout.CENTER);
        JOptionPane.showMessageDialog(pai, p, "VendasNFe", tipo);
    }

    private static List<String> prefixar(List<String> l) {
        List<String> r = new java.util.ArrayList<>();
        for (String s : l) r.add("• " + s);
        return r;
    }

    /** Atalho de teclado na janela inteira. */
    public static void atalho(JComponent c, int tecla, int mod, Runnable acao) {
        c.registerKeyboardAction(e -> acao.run(), KeyStroke.getKeyStroke(tecla, mod), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Executa em segundo plano com cursor de espera; volta ao EDT com o resultado ou o erro. */
    public interface Tarefa<T> { T executar() throws Exception; }

    public interface Retorno<T> { void ok(T valor); }

    public static <T> void segundoPlano(Component pai, Tarefa<T> tarefa, Retorno<T> ok, String erroTitulo) {
        segundoPlano(pai, tarefa, ok, c -> erro(pai, erroTitulo + ":\n" + (c.getMessage() == null ? c.toString() : c.getMessage())));
    }

    public interface Falha { void falhou(Throwable causa); }

    /** Igual ao anterior, mas quem chama decide o que fazer no erro. */
    public static <T> void segundoPlano(Component pai, Tarefa<T> tarefa, Retorno<T> ok, Falha falha) {
        Window w = pai == null ? null : SwingUtilities.getWindowAncestor(pai);
        if (w != null) w.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return tarefa.executar(); }
            @Override protected void done() {
                if (w != null) w.setCursor(Cursor.getDefaultCursor());
                try {
                    ok.ok(get());
                } catch (Exception e) {
                    falha.falhou(e.getCause() != null ? e.getCause() : e);
                }
            }
        }.execute();
    }

    /**
     * Painel de cadastro: titulo e formulario no topo, botoes embaixo. Acompanha a largura
     * da area visivel (sem barra horizontal) e so rola na vertical se faltar altura.
     */
    public static JScrollPane formulario(JComponent titulo, JComponent form, JComponent sul) {
        Rolavel p = new Rolavel();
        p.setLayout(new BorderLayout(4, 8));
        p.setBorder(new EmptyBorder(0, 6, 0, 6));
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(titulo, BorderLayout.NORTH);
        topo.add(form, BorderLayout.CENTER);
        p.add(topo, BorderLayout.NORTH);
        p.add(sul, BorderLayout.SOUTH);
        JScrollPane sp = new JScrollPane(p, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    private static class Rolavel extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }

    /**
     * Formulario: cada secao vira um QUADRO COM TITULO (grupo); dentro do quadro,
     * rotulo + campo em varias colunas. Campos antes da primeira secao ficam num quadro sem titulo.
     */
    public static class Form extends JPanel {
        private JPanel grupo;
        private GridBagConstraints g;
        private int x = 0, y = 0, grupos = 0;

        public Form() {
            super(new GridBagLayout());
            setOpaque(false);
            novoGrupo(null);
        }

        private void novoGrupo(String titulo) {
            JPanel p = new JPanel(new GridBagLayout());
            p.setOpaque(false);
            if (titulo != null) p.setBorder(bordaGrupo(titulo));
            GridBagConstraints o = new GridBagConstraints();
            o.gridx = 0;
            o.gridy = grupos++;
            o.weightx = 1;
            o.fill = GridBagConstraints.HORIZONTAL;
            o.anchor = GridBagConstraints.NORTHWEST;
            o.insets = new Insets(grupos == 1 ? 0 : 8, 0, 0, 0);
            add(p, o);
            // coluna "folga" de peso minimo: se nenhum campo estica, o quadro fica alinhado a esquerda
            GridBagConstraints folga = new GridBagConstraints();
            folga.gridx = 60;
            folga.gridy = 0;
            folga.weightx = 0.0001;
            p.add(Box.createHorizontalStrut(0), folga);
            grupo = p;
            x = 0;
            y = 0;
            g = new GridBagConstraints();
            g.insets = new Insets(3, 4, 3, 4);
            g.anchor = GridBagConstraints.WEST;
            g.fill = GridBagConstraints.HORIZONTAL;
        }

        /** Adiciona rotulo + campo ocupando 'largura' colunas de campo. */
        public Form campo(String rotulo, JComponent c, int largura, double peso) {
            g.gridx = x; g.gridy = y; g.gridwidth = 1; g.weightx = 0;
            grupo.add(rotulo(rotulo), g);
            g.gridx = x + 1; g.gridwidth = largura; g.weightx = peso;
            grupo.add(c, g);
            x += 1 + largura;
            return this;
        }

        public Form linha() {
            x = 0;
            y++;
            return this;
        }

        /** Novo quadro com titulo (o primeiro, se ainda vazio, so recebe o titulo). */
        public Form secao(String t) {
            if (grupo.getComponentCount() <= 1 && grupo.getBorder() == null) grupo.setBorder(bordaGrupo(t));
            else novoGrupo(t);
            return this;
        }
    }

    /**
     * Borda de grupo (secao com titulo), igual em todas as telas: quadro de canto arredondado com uma
     * FAIXA AZUL CLARA no topo, filete azul a esquerda e o titulo em azul escuro negrito.
     */
    public static javax.swing.border.Border bordaGrupo(String titulo) {
        return new BordaSecao(titulo);
    }

    /** Borda das secoes (ver {@link #bordaGrupo(String)}). */
    public static final class BordaSecao extends javax.swing.border.AbstractBorder {
        private static final int ARCO = 8, FILETE = 4;
        private final String titulo;

        public BordaSecao(String titulo) { this.titulo = titulo == null ? "" : titulo.trim(); }

        public String getTitulo() { return titulo; }

        private Font fonte(Component c) {
            Font f = UIManager.getFont("Label.font");
            if (f == null) f = c.getFont();
            return f.deriveFont(Font.BOLD);
        }

        private int alturaFaixa(Component c) {
            return titulo.isEmpty() ? 0 : c.getFontMetrics(fonte(c)).getHeight() + 8;
        }

        @Override public Insets getBorderInsets(Component c, Insets in) {
            in.top = alturaFaixa(c) + 6;
            in.left = 8;
            in.right = 8;
            in.bottom = 8;
            return in;
        }

        @Override public boolean isBorderOpaque() { return false; }

        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int fh = alturaFaixa(c);
            java.awt.geom.RoundRectangle2D caixa = new java.awt.geom.RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w - 1f, h - 1f, ARCO, ARCO);
            if (fh > 0) {
                Shape antes = g.getClip();
                g.clip(caixa);
                g.setColor(TemaPadrao.FAIXA);
                g.fillRect(x, y, w, fh);
                g.setColor(TemaPadrao.DESTAQUE);
                g.fillRect(x, y, FILETE, fh);
                g.setColor(TemaPadrao.BORDA);
                g.drawLine(x, y + fh, x + w, y + fh);
                g.setClip(antes);
                Font f = fonte(c);
                g.setFont(f);
                FontMetrics fm = g.getFontMetrics();
                g.setColor(TemaPadrao.AZUL_ESCURO);
                g.drawString(titulo, x + FILETE + 8, y + (fh - fm.getHeight()) / 2 + fm.getAscent());
            }
            g.setColor(TemaPadrao.BORDA);
            g.draw(caixa);
            g.dispose();
        }
    }

    /** Painel com quadro com titulo em volta de um componente. */
    public static JPanel quadro(String titulo, JComponent conteudo) {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setOpaque(false);
        p.setBorder(bordaGrupo(titulo));
        p.add(conteudo, BorderLayout.CENTER);
        return p;
    }

    /**
     * Rodape padrao das janelas: faixa cinza com linha em cima e os botoes a direita.
     * Recebe o painel de botoes que a janela ja montou.
     */
    public static JPanel rodapeDialogo(JComponent botoes) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(TemaPadrao.BARRA);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, TemaPadrao.BORDA),
                new EmptyBorder(8, 10, 8, 10)));
        if (botoes instanceof JPanel) ((JPanel) botoes).setOpaque(false);
        p.add(botoes, BorderLayout.CENTER);
        return p;
    }

    /** Conteudo da janela: area com margem + rodape padrao com os botoes. */
    public static JPanel janela(JComponent conteudo, JComponent botoes) {
        JPanel raiz = new JPanel(new BorderLayout());
        JPanel c = new JPanel(new BorderLayout());
        c.setBorder(new EmptyBorder(10, 12, 8, 12));
        c.add(conteudo, BorderLayout.CENTER);
        raiz.add(c, BorderLayout.CENTER);
        raiz.add(rodapeDialogo(botoes), BorderLayout.SOUTH);
        return raiz;
    }

    /** Coloca icone num botao ja criado (✓ confirma, ✗ cancela...). */
    public static JButton icone(JButton b, Icones.Tipo t) {
        b.setIcon(Icones.branco(t));   // todos os botoes sao azuis (ou vermelhos): icone branco
        b.setIconTextGap(6);
        return b;
    }

    /**
     * Mensagem de SUCESSO: vai para a barra de status (sem janela para clicar OK).
     * Fora da janela principal (ex.: login), mostra a janela normal.
     */
    public static void sucesso(Component origem, String msg) {
        Window w = origem == null ? null : (origem instanceof Window ? (Window) origem : SwingUtilities.getWindowAncestor(origem));
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).mensagem(msg.replace("\n", "  "), MSG_SUCESSO);
        else info(origem, msg);
    }

    /** Aviso na barra de status (sem janela). */
    public static void avisoStatus(Component origem, String msg) {
        Window w = origem == null ? null : SwingUtilities.getWindowAncestor(origem);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).mensagem(msg, MSG_AVISO);
        else aviso(origem, msg);
    }

    /**
     * Cabecalho do objeto ("Cliente  123  NOME"): rotulo do objeto em cinza,
     * chave em negrito; 'extra' fica a direita (status, avisos).
     */
    public static JPanel cabecalhoObjeto(String objeto, JLabel chave, JComponent extra) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(2, 2, 6, 2));
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        esq.setOpaque(false);
        JLabel o = new JLabel(objeto + "  ");
        o.setForeground(TemaPadrao.TEXTO_SUAVE);
        o.setFont(o.getFont().deriveFont(14f));
        chave.setFont(chave.getFont().deriveFont(Font.BOLD, 14f));
        chave.setForeground(TemaPadrao.TEXTO);
        esq.add(o);
        esq.add(chave);
        p.add(esq, BorderLayout.WEST);
        if (extra != null) p.add(extra, BorderLayout.CENTER);
        return p;
    }

    /** Linha de busca padrao: campo + botao Executar (lupa) + componentes extras. */
    public static JPanel linhaBusca(JTextField campo, String dica, Runnable executar, JComponent... extras) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setOpaque(false);
        campo.putClientProperty("JTextField.placeholderText", dica);
        campo.putClientProperty("JTextField.showClearButton", true);
        campo.addActionListener(e -> executar.run());
        JButton b = botao("Executar", Icones.Tipo.EXECUTAR);
        b.setToolTipText("Executar a busca (Enter)");
        b.addActionListener(e -> executar.run());
        p.add(campo, BorderLayout.CENTER);
        p.add(b, BorderLayout.EAST);
        if (extras.length == 0) return p;
        JPanel extra = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        extra.setOpaque(false);
        for (JComponent c : extras) extra.add(c);
        JPanel duas = new JPanel(new BorderLayout(0, 4));
        duas.setOpaque(false);
        duas.add(p, BorderLayout.NORTH);
        duas.add(extra, BorderLayout.SOUTH);
        return duas;
    }
}
