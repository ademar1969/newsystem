package cadastro;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;

/**
 * 1.9.4: visual das telas de cadastro igual ao do VendasNFe:
 *  barra de botões no topo, LISTA à esquerda (busca + grade) e FICHA à direita (cabeçalho + seções), com divisória.
 */
public final class EstiloCadastro {

    public static final Color AZUL = new Color(10, 110, 209), AZUL_ESCURO = new Color(16, 44, 84);
    public static final Color FUNDO = new Color(245, 246, 247), BORDA = new Color(217, 217, 217), CINZA = new Color(106, 109, 112);
    public static final Color VERDE = new Color(16, 126, 62), LARANJA = new Color(180, 95, 0), VERMELHO = new Color(187, 0, 0);
    public static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 13), FONTE_B = new Font("Segoe UI", Font.BOLD, 13);

    private EstiloCadastro() { }

    /** Barra de botões no topo. */
    public static JToolBar barra() {
        JToolBar b = new JToolBar();
        b.setFloatable(false);
        b.setBackground(Color.WHITE);
        b.setBorder(new CompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDA), new EmptyBorder(4, 6, 4, 6)));
        return b;
    }

    /** Botão da barra (leve). */
    public static JButton botaoBarra(String texto, Runnable acao) {
        JButton b = new JButton(texto);
        b.setFont(FONTE);
        b.setFocusable(false);
        b.setBackground(Color.WHITE);
        b.setBorder(new CompoundBorder(new LineBorder(BORDA, 1, true), new EmptyBorder(5, 12, 5, 12)));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (acao != null) b.addActionListener(e -> acao.run());
        return b;
    }

    /** Botão principal (azul, ex.: Salvar). */
    public static JButton botaoPrincipal(String texto, Runnable acao) {
        JButton b = botaoBarra(texto, acao);
        b.setBackground(AZUL);
        b.setForeground(Color.WHITE);
        b.setFont(FONTE_B);
        b.setOpaque(true);
        b.setBorder(new CompoundBorder(new LineBorder(AZUL, 1, true), new EmptyBorder(5, 14, 5, 14)));
        return b;
    }

    /** Botão pequeno ao lado de um campo (ex.: Receita, Buscar CEP). */
    public static JButton botaoCampo(String texto, Runnable acao) {
        JButton b = botaoBarra(texto, acao);
        b.setBorder(new CompoundBorder(new LineBorder(BORDA, 1, true), new EmptyBorder(3, 8, 3, 8)));
        return b;
    }

    /** Quadro com título (ex.: "Lista de clientes"). */
    public static JPanel quadro(String titulo, JComponent conteudo) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBackground(Color.WHITE);
        p.setBorder(new CompoundBorder(new LineBorder(BORDA, 1, true), new EmptyBorder(8, 10, 10, 10)));
        JLabel t = new JLabel(titulo);
        t.setFont(FONTE_B.deriveFont(14f));
        t.setForeground(AZUL_ESCURO);
        p.add(t, BorderLayout.NORTH);
        conteudo.setOpaque(false);
        p.add(conteudo, BorderLayout.CENTER);
        return p;
    }

    /** Linha de busca: campo + botão Buscar + extras (ex.: "Mostrar inativos"). Enter no campo busca. */
    public static JPanel linhaBusca(JTextField campo, String dica, Runnable buscar, JComponent... extras) {
        JPanel p = new JPanel(new BorderLayout(6, 4));
        p.setOpaque(false);
        campo.setFont(FONTE);
        campo.setToolTipText("Pesquisar por " + dica);
        campo.addActionListener(e -> buscar.run());
        JButton b = botaoCampo("Buscar", buscar);
        JPanel l = new JPanel(new BorderLayout(6, 0));
        l.setOpaque(false);
        l.add(campo);
        l.add(b, BorderLayout.EAST);
        p.add(l, BorderLayout.NORTH);
        JLabel d = new JLabel("pesquisar por " + dica);
        d.setFont(FONTE.deriveFont(11.5f));
        d.setForeground(CINZA);
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        sul.setOpaque(false);
        sul.add(d);
        for (JComponent x : extras) { sul.add(Box.createHorizontalStrut(14)); x.setOpaque(false); x.setFont(FONTE); sul.add(x); }
        p.add(sul, BorderLayout.SOUTH);
        return p;
    }

    public static DefaultTableModel modelo(String... colunas) {
        return new DefaultTableModel(colunas, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
    }

    public static JTable tabela(DefaultTableModel m, int... larguras) {
        JTable t = new JTable(m);
        t.setFont(FONTE);
        t.setRowHeight(24);
        t.getTableHeader().setFont(FONTE_B);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setShowVerticalLines(false);
        t.setGridColor(new Color(235, 235, 235));
        t.setSelectionBackground(new Color(220, 235, 252));
        t.setSelectionForeground(Color.BLACK);
        t.setFillsViewportHeight(true);
        for (int i = 0; i < larguras.length && i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        return t;
    }

    /** Cabeçalho da ficha: "Cliente  código 12" à esquerda e um aviso (ex.: situação para NF-e) à direita. */
    public static JPanel cabecalho(String objeto, JLabel codigo, JLabel direita) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        p.setBorder(new CompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDA), new EmptyBorder(2, 2, 8, 2)));
        JLabel t = new JLabel(objeto);
        t.setFont(FONTE_B.deriveFont(18f));
        t.setForeground(AZUL_ESCURO);
        codigo.setFont(FONTE_B);
        codigo.setForeground(CINZA);
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        esq.setOpaque(false);
        esq.add(t);
        esq.add(codigo);
        p.add(esq, BorderLayout.WEST);
        direita.setFont(FONTE.deriveFont(12f));
        direita.setHorizontalAlignment(SwingConstants.RIGHT);
        p.add(direita, BorderLayout.CENTER);
        return p;
    }

    /** Monta a ficha em seções, com rótulo à esquerda de cada campo (GridBag de 6 colunas). */
    public static final class Form extends JPanel {
        private int y = 0, x = 0;

        public Form() {
            super(new GridBagLayout());
            setOpaque(false);
        }

        public Form secao(String titulo) {
            if (x > 0) linha();
            JLabel l = new JLabel(titulo);
            l.setFont(FONTE_B.deriveFont(14f));
            l.setForeground(AZUL_ESCURO);
            l.setBorder(new CompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDA), new EmptyBorder(y == 0 ? 2 : 12, 0, 4, 0)));
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0; g.gridy = y++; g.gridwidth = 6; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
            g.insets = new Insets(4, 0, 6, 0);
            add(l, g);
            return this;
        }

        /** Rótulo + campo ocupando 'largura' colunas (de 6); peso = quanto o campo cresce. */
        public Form campo(String rotulo, JComponent campo, int largura, double peso) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridy = y; g.insets = new Insets(4, x == 0 ? 0 : 12, 4, 4); g.anchor = GridBagConstraints.WEST;
            g.gridx = x++;
            JLabel l = new JLabel(rotulo);
            l.setFont(FONTE);
            l.setForeground(CINZA);
            add(l, g);
            g.gridx = x; g.gridwidth = largura; g.weightx = peso; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(4, 4, 4, 4);
            campo.setFont(campo.getFont() == null || campo.getFont().isBold() ? campo.getFont() : FONTE);
            add(campo, g);
            x += largura;
            return this;
        }

        public Form linha() { y++; x = 0; return this; }

        /** Espaço que empurra tudo para cima. */
        public Form fim() {
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0; g.gridy = y + 1; g.weighty = 1; g.gridwidth = 6;
            add(Box.createVerticalGlue(), g);
            return this;
        }
    }

    /** Ficha à direita: cabeçalho + formulário (com rolagem) + conteúdo extra embaixo. */
    public static JScrollPane ficha(JComponent cabecalho, Form form, JComponent extra) {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBackground(Color.WHITE);
        p.setBorder(new EmptyBorder(10, 14, 14, 14));
        p.add(cabecalho, BorderLayout.NORTH);
        p.add(form, BorderLayout.CENTER);
        if (extra != null) p.add(extra, BorderLayout.SOUTH);
        JScrollPane sp = new JScrollPane(p);
        sp.setBorder(new LineBorder(BORDA, 1, true));
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    /** Lista à esquerda + ficha à direita, com divisória. */
    public static JSplitPane divisao(JComponent esquerda, JComponent direita) {
        JSplitPane s = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esquerda, direita);
        s.setResizeWeight(0.42);
        s.setDividerLocation(440);
        s.setBorder(new EmptyBorder(6, 6, 6, 6));
        s.setBackground(FUNDO);
        return s;
    }

    /** Atalho de teclado na janela/aba. */
    public static void atalho(JComponent c, int tecla, Runnable acao) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), "at" + tecla);
        c.getActionMap().put("at" + tecla, new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { acao.run(); }
        });
    }

    /** CPF/CNPJ formatado. */
    public static String documento(String d) {
        String n = d == null ? "" : d.replaceAll("\\D", "");
        if (n.length() == 14) return n.substring(0, 2) + "." + n.substring(2, 5) + "." + n.substring(5, 8) + "/" + n.substring(8, 12) + "-" + n.substring(12);
        if (n.length() == 11) return n.substring(0, 3) + "." + n.substring(3, 6) + "." + n.substring(6, 9) + "-" + n.substring(9);
        return d == null ? "" : d;
    }
}
