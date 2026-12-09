package entrada;

import etiqueta.ConfigEtiqueta;
import etiqueta.DialogoConfigEtiqueta;
import etiqueta.ImpressoraEtiqueta;
import etiqueta.PreviaEtiqueta;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Impressao das etiquetas de identificacao (descricao, codigo_produto, controle e localizacao)
 * dos produtos de uma nota de entrada ou da relacao de produtos novos.
 * Quantidade: a quantidade que entrou no estoque (1 etiqueta por unidade) ou apenas 1 de cada item.
 */
public class DialogoEtiquetas extends JDialog {

    /** Um produto na lista de etiquetas. */
    public static class Linha {
        public boolean imprimir = true;
        public int controle;
        public long codigoProduto;
        public String descricao = "";
        public String localizacao = "";
        public BigDecimal qtdEntrada = BigDecimal.ONE;
        public int etiquetas = 1;

        static Linha de(ConsultaEntradaRepository.ItemLancado it) {
            Linha l = new Linha();
            l.controle = it.controle == null ? 0 : it.controle;
            l.codigoProduto = it.codigoProduto;
            l.descricao = it.descricaoProduto;
            l.localizacao = it.localizacao;
            l.qtdEntrada = it.qtdEstoque;
            return l;
        }

        /** Etiquetas pela quantidade de entrada: inteiro = a quantidade; fracionado (KG, M...) = 1. */
        int etiquetasPelaEntrada() {
            BigDecimal q = qtdEntrada == null ? BigDecimal.ONE : qtdEntrada.stripTrailingZeros();
            if (q.signum() <= 0) return 1;
            if (q.scale() > 0) return 1;
            return Math.max(1, Math.min(q.intValue(), 9999));
        }
    }

    private static final int AVISO_QUANTIDADE = 200;

    private final List<Linha> linhas;
    /** Nota / relacao de onde vieram as etiquetas (vai para o historico do modulo Etiquetas). */
    private final String origem;
    private final Modelo modelo = new Modelo();
    private final JTable tabela = new JTable(modelo);
    private final JRadioButton rbEntrada = new JRadioButton("Quantidade que entrou (1 etiqueta por unidade)", true);
    private final JRadioButton rbUma = new JRadioButton("Apenas 1 etiqueta de cada item");
    private final JLabel lblTotal = new JLabel(" ");
    private final JLabel lblDestino = new JLabel(" ");
    private ConfigEtiqueta cfg = ConfigEtiqueta.carregar();
    private final PreviaEtiqueta previa = new PreviaEtiqueta(cfg);

    /** Abre com os itens de uma nota ja gravada (busca codigo, estoque e localizacao no banco). */
    public static void abrirDaEntrada(Window dono, int idNota) {
        try {
            List<Linha> l = new ArrayList<>();
            String titulo = "Entrada nº " + idNota;
            for (ConsultaEntradaRepository.ItemLancado it : new ConsultaEntradaRepository().itensDaNota(idNota)) {
                if (!it.temProduto()) continue;
                l.add(Linha.de(it));
                titulo = "Nota " + it.numeroNota + " - " + it.fornecedor;
            }
            if (l.isEmpty()) {
                JOptionPane.showMessageDialog(dono, "Nenhum produto para etiquetar nesta nota.", "Etiquetas",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            new DialogoEtiquetas(dono, titulo, l).setVisible(true);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(dono, "Não foi possível carregar os itens da nota:\n" + e.getMessage(),
                    "Etiquetas", JOptionPane.ERROR_MESSAGE);
        }
    }

    public DialogoEtiquetas(Window dono, String origem, List<Linha> linhas) {
        super(dono, "Etiquetas de identificação - " + origem, ModalityType.APPLICATION_MODAL);
        this.linhas = linhas;
        this.origem = origem;
        completarLocalizacao();
        for (Linha l : linhas) l.etiquetas = l.etiquetasPelaEntrada();

        ButtonGroup g = new ButtonGroup();
        g.add(rbEntrada);
        g.add(rbUma);
        rbEntrada.addActionListener(e -> aplicarQuantidade());
        rbUma.addActionListener(e -> aplicarQuantidade());
        JPanel qtd = new JPanel(new GridBagLayout());
        GridBagConstraints gq = new GridBagConstraints();
        gq.anchor = GridBagConstraints.WEST;
        gq.insets = new Insets(0, 4, 0, 8);
        JLabel lq = new JLabel("Quantidade de etiquetas:");
        lq.setFont(lq.getFont().deriveFont(Font.BOLD));
        gq.gridx = 0; gq.gridy = 0; gq.gridheight = 2;
        qtd.add(lq, gq);
        gq.gridheight = 1; gq.gridx = 1;
        qtd.add(rbEntrada, gq);
        gq.gridy = 1;
        qtd.add(rbUma, gq);
        JLabel dica = new JLabel("A coluna Etiquetas pode ser alterada item a item  •  quantidade fracionada (KG, M...) = 1 etiqueta");
        dica.setFont(dica.getFont().deriveFont(11f));
        dica.setForeground(Color.GRAY);
        gq.gridx = 0; gq.gridy = 2; gq.gridwidth = 2; gq.weightx = 1;
        qtd.add(dica, gq);

        tabela.setRowHeight(22);
        tabela.getTableHeader().setReorderingAllowed(false);
        int[] larg = {55, 60, 55, 250, 170, 70, 65};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c : new int[]{1, 2, 5}) tabela.getColumnModel().getColumn(c).setCellRenderer(dir);
        tabela.getColumnModel().getColumn(6).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                setHorizontalAlignment(SwingConstants.RIGHT);
                setFont(getFont().deriveFont(Font.BOLD));
                return this;
            }
        });
        tabela.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                boolean vazio = v == null || v.toString().isEmpty();
                if (vazio) setText("(sem localização)");
                if (!s) setForeground(vazio ? new Color(176, 80, 0) : Color.BLACK);
                return this;
            }
        });
        tabela.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tabela.setSurrendersFocusOnKeystroke(true);
        tabela.getSelectionModel().addListSelectionListener(e -> mostrarPrevia());
        // duplo clique na Localizacao: edita a localizacao daquele produto
        tabela.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                int r = tabela.rowAtPoint(e.getPoint()), c = tabela.columnAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && r >= 0 && c == 4) {
                    List<Linha> um = new ArrayList<>();
                    um.add(linhas.get(r));
                    editarLocalizacao(um, false);
                }
            }
        });

        JButton btnTodos = botao("Marcar todos");
        JButton btnNenhum = botao("Desmarcar todos");
        btnTodos.addActionListener(e -> marcar(true));
        btnNenhum.addActionListener(e -> marcar(false));
        JButton btnLocal = botao("Incluir localização...");
        btnLocal.setToolTipText("Armazém, corredor, prateleira e posição dos produtos (grava no cadastro do produto)");
        btnLocal.addActionListener(e -> editarLocalizacao(semLocalizacao(), true));
        JPanel marcar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        marcar.add(btnTodos);
        marcar.add(btnNenhum);
        marcar.add(btnLocal);
        marcar.add(lblTotal);

        JPanel centro = new JPanel(new BorderLayout(4, 4));
        centro.add(qtd, BorderLayout.NORTH);
        centro.add(new JScrollPane(tabela), BorderLayout.CENTER);
        centro.add(marcar, BorderLayout.SOUTH);

        previa.setPreferredSize(new Dimension(270, 180));
        JPanel dir2 = new JPanel(new BorderLayout(4, 4));
        dir2.setBorder(BorderFactory.createTitledBorder("Prévia"));
        dir2.add(previa, BorderLayout.CENTER);
        lblDestino.setFont(lblDestino.getFont().deriveFont(11f));
        lblDestino.setForeground(new Color(80, 80, 80));
        dir2.add(lblDestino, BorderLayout.SOUTH);

        JButton btnConfig = botao("Configurar etiqueta...");
        JButton btnImprimir = botao("Imprimir [F12]");
        JButton btnFechar = botao("Fechar [ESC]");
        btnImprimir.setFont(btnImprimir.getFont().deriveFont(Font.BOLD, 13f));
        btnImprimir.setBackground(new Color(40, 167, 69));
        btnImprimir.setForeground(Color.WHITE);
        btnConfig.addActionListener(e -> configurar());
        btnImprimir.addActionListener(e -> imprimir());
        btnFechar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnConfig);
        bts.add(btnImprimir);
        bts.add(btnFechar);

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(8, 10, 8, 10));
        raiz.add(centro, BorderLayout.CENTER);
        raiz.add(dir2, BorderLayout.EAST);
        raiz.add(bts, BorderLayout.SOUTH);
        setContentPane(raiz);

        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> imprimir(), KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        atualizarTotal();
        atualizarDestino();
        if (!linhas.isEmpty()) tabela.setRowSelectionInterval(0, 0);
        setSize(1000, 560);
        setMinimumSize(new Dimension(900, 420));
        setLocationRelativeTo(dono);
        // ao abrir: oferece incluir a localizacao dos produtos que ainda nao tem
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) {
                SwingUtilities.invokeLater(() -> {
                    List<Linha> sem = semLocalizacao();
                    if (!sem.isEmpty()) editarLocalizacao(sem, true);
                });
            }
        });
    }

    /** Produtos (com controle) ainda sem localizacao, sem repetir o mesmo controle. */
    private List<Linha> semLocalizacao() {
        List<Linha> r = new ArrayList<>();
        Set<Integer> vistos = new LinkedHashSet<>();
        for (Linha l : linhas) {
            if (l.controle <= 0 || (l.localizacao != null && !l.localizacao.isEmpty())) continue;
            if (vistos.add(l.controle)) r.add(l);
        }
        return r;
    }

    /**
     * Janela para incluir a localizacao (armazem, corredor, prateleira, posicao) dos produtos.
     * Grava em produto_complemento (mesmo lugar da tela de produtos), mantendo a observacao e o controle de unidades.
     */
    private void editarLocalizacao(List<Linha> alvo, boolean soSemLocal) {
        parar();
        if (alvo.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Todos os produtos já têm localização.\n"
                    + "Para alterar a de um produto, dê duplo clique na coluna Localização.", "Localização",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final String[] cols = {"Controle", "Descrição", "Armazém", "Corredor", "Prateleira", "Posição"};
        final int[] tam = {0, 0, 30, 10, 10, 10};
        final List<estoque.ProdutoComplementoRepository.Complemento> comps = new ArrayList<>();
        for (Linha l : alvo) {
            estoque.ProdutoComplementoRepository.Complemento c;
            try {
                c = estoque.ProdutoComplementoRepository.carregar(l.controle);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Não foi possível ler a localização do produto " + l.controle
                        + ":\n" + ex.getMessage(), "Localização", JOptionPane.ERROR_MESSAGE);
                return;
            }
            comps.add(c);
        }
        AbstractTableModel m = new AbstractTableModel() {
            @Override public int getRowCount() { return alvo.size(); }
            @Override public int getColumnCount() { return cols.length; }
            @Override public String getColumnName(int c) { return cols[c]; }
            @Override public boolean isCellEditable(int r, int c) { return c >= 2; }
            @Override public Object getValueAt(int r, int c) {
                estoque.ProdutoComplementoRepository.Complemento k = comps.get(r);
                switch (c) {
                    case 0: return alvo.get(r).controle;
                    case 1: return alvo.get(r).descricao;
                    case 2: return k.armazem;
                    case 3: return k.corredor;
                    case 4: return k.prateleira;
                    default: return k.posicao;
                }
            }
            @Override public void setValueAt(Object v, int r, int c) {
                String s = v == null ? "" : v.toString().trim().toUpperCase();
                if (s.length() > tam[c]) s = s.substring(0, tam[c]);
                estoque.ProdutoComplementoRepository.Complemento k = comps.get(r);
                if (c == 2) k.armazem = s;
                if (c == 3) k.corredor = s;
                if (c == 4) k.prateleira = s;
                if (c == 5) k.posicao = s;
                fireTableRowsUpdated(r, r);
            }
        };
        JTable t = new JTable(m);
        t.setRowHeight(24);
        t.getTableHeader().setReorderingAllowed(false);
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        t.setSurrendersFocusOnKeystroke(true);
        int[] larg = {65, 300, 110, 80, 80, 80};
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        t.getColumnModel().getColumn(0).setCellRenderer(dir);
        DefaultTableCellRenderer edit = new DefaultTableCellRenderer();
        edit.setBackground(new Color(255, 252, 225));
        for (int c = 2; c < cols.length; c++) t.getColumnModel().getColumn(c).setCellRenderer(edit);

        JDialog d = new JDialog(this, "Incluir localização dos produtos", ModalityType.APPLICATION_MODAL);
        JLabel topo = new JLabel("<html><b>" + alvo.size() + " produto(s)" + (soSemLocal ? " sem localização" : "")
                + ".</b> Digite armazém, corredor, prateleira e posição (deixe em branco o que não usar).<br>"
                + "<span style='color:gray'>A localização é gravada no cadastro do produto e sai na etiqueta.</span></html>");
        JButton btnCopiar = botao("Repetir a linha selecionada nas de baixo");
        btnCopiar.setToolTipText("Copia armazém, corredor, prateleira e posição da linha selecionada para as linhas abaixo dela");
        btnCopiar.addActionListener(e -> {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            int r = t.getSelectedRow();
            if (r < 0) return;
            estoque.ProdutoComplementoRepository.Complemento o = comps.get(r);
            for (int i = r + 1; i < comps.size(); i++) {
                estoque.ProdutoComplementoRepository.Complemento k = comps.get(i);
                k.armazem = o.armazem; k.corredor = o.corredor; k.prateleira = o.prateleira; k.posicao = o.posicao;
            }
            m.fireTableDataChanged();
            t.setRowSelectionInterval(r, r);
        });
        btnCopiar.setEnabled(alvo.size() > 1);
        JButton btnGravar = botao("Gravar");
        JButton btnAgora = botao("Agora não");
        btnGravar.setFont(btnGravar.getFont().deriveFont(Font.BOLD));
        btnGravar.setBackground(new Color(40, 167, 69));
        btnGravar.setForeground(Color.WHITE);
        btnAgora.addActionListener(e -> d.dispose());
        btnGravar.addActionListener(e -> {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            int gravados = 0;
            try {
                for (int i = 0; i < alvo.size(); i++) {
                    estoque.ProdutoComplementoRepository.Complemento k = comps.get(i);
                    String novo = k.resumo();
                    Linha l = alvo.get(i);
                    String antigo = l.localizacao == null ? "" : l.localizacao;
                    if (novo.equals(antigo)) continue;
                    estoque.ProdutoComplementoRepository.salvar(l.controle, k);
                    for (Linha x : linhas) if (x.controle == l.controle) x.localizacao = novo;
                    gravados++;
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Não foi possível gravar a localização:\n" + ex.getMessage(),
                        "Localização", JOptionPane.ERROR_MESSAGE);
                return;
            } finally {
                modelo.fireTableDataChanged();
                if (!linhas.isEmpty() && tabela.getSelectedRow() < 0) tabela.setRowSelectionInterval(0, 0);
                mostrarPrevia();
            }
            d.dispose();
            if (gravados > 0) {
                JOptionPane.showMessageDialog(this, "Localização gravada em " + gravados + " produto(s).",
                        "Localização", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        esq.add(btnCopiar);
        JPanel dirB = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dirB.add(btnGravar);
        dirB.add(btnAgora);
        JPanel sul = new JPanel(new BorderLayout());
        sul.add(esq, BorderLayout.WEST);
        sul.add(dirB, BorderLayout.EAST);
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(8, 10, 8, 10));
        p.add(topo, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        p.add(sul, BorderLayout.SOUTH);
        d.setContentPane(p);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.getRootPane().setDefaultButton(null);
        d.setSize(820, Math.min(560, 170 + alvo.size() * 24));
        d.setMinimumSize(new Dimension(700, 260));
        d.setLocationRelativeTo(this);
        if (!alvo.isEmpty()) {
            t.setRowSelectionInterval(0, 0);
            SwingUtilities.invokeLater(() -> { t.editCellAt(0, 2); t.requestFocusInWindow();
                Component ed = t.getEditorComponent(); if (ed != null) ed.requestFocusInWindow(); });
        }
        d.setVisible(true);
    }

    private static JButton botao(String t) {
        JButton b = new JButton(t);
        b.setMargin(new Insets(3, 10, 3, 10));
        return b;
    }

    /** Itens vindos da tela da nota (sem a localizacao): busca no cadastro. */
    private void completarLocalizacao() {
        Set<Integer> faltando = new LinkedHashSet<>();
        for (Linha l : linhas) if (l.localizacao == null || l.localizacao.isEmpty()) faltando.add(l.controle);
        if (faltando.isEmpty()) return;
        Map<Integer, String> m = new ConsultaEntradaRepository().localizacoes(faltando);
        for (Linha l : linhas) {
            String loc = m.get(l.controle);
            if (loc != null && (l.localizacao == null || l.localizacao.isEmpty())) l.localizacao = loc;
        }
    }

    private void aplicarQuantidade() {
        parar();
        for (Linha l : linhas) l.etiquetas = rbUma.isSelected() ? 1 : l.etiquetasPelaEntrada();
        modelo.fireTableDataChanged();
        atualizarTotal();
    }

    private void marcar(boolean v) {
        parar();
        for (Linha l : linhas) l.imprimir = v;
        modelo.fireTableDataChanged();
        atualizarTotal();
    }

    private int total() {
        int t = 0;
        for (Linha l : linhas) if (l.imprimir) t += Math.max(0, l.etiquetas);
        return t;
    }

    private void atualizarTotal() {
        int itens = 0;
        for (Linha l : linhas) if (l.imprimir && l.etiquetas > 0) itens++;
        lblTotal.setText("<html>&nbsp;&nbsp;<b>" + total() + "</b> etiqueta(s) de <b>" + itens + "</b> produto(s)</html>");
    }

    private void atualizarDestino() {
        lblDestino.setText("<html><div style='width:250px'><b>" + (cfg.zpl() ? "ZPL " + cfg.larguraMm + "x" + cfg.alturaMm
                + " mm" : "ESC/POS (bobina)") + "</b><br>" + cfg.descricaoDestino() + "</div></html>");
        mostrarPrevia();
    }

    private ImpressoraEtiqueta.Dados dados(Linha l, int copias) {
        return new ImpressoraEtiqueta.Dados(l.descricao, l.codigoProduto, l.controle, l.localizacao, copias);
    }

    private void mostrarPrevia() {
        int v = tabela.getSelectedRow();
        previa.mostrar(cfg, v < 0 ? null : dados(linhas.get(v), 1));
    }

    private void configurar() {
        int v = tabela.getSelectedRow();
        ConfigEtiqueta copia = ConfigEtiqueta.carregar();
        DialogoConfigEtiqueta d = new DialogoConfigEtiqueta(this, copia, v < 0 ? null : dados(linhas.get(v), 1));
        d.setVisible(true);
        cfg = ConfigEtiqueta.carregar(); // salvo ou nao, vale o que esta no arquivo
        atualizarDestino();
    }

    private void parar() {
        if (tabela.isEditing() && tabela.getCellEditor() != null) tabela.getCellEditor().stopCellEditing();
    }

    private void imprimir() {
        parar();
        int total = total();
        if (total == 0) {
            JOptionPane.showMessageDialog(this, "Nenhuma etiqueta marcada.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!ConfigEtiqueta.ARQUIVO.toFile().exists()) {
            int op = JOptionPane.showConfirmDialog(this, "A etiqueta ainda não foi configurada neste computador.\n"
                    + "Configurar agora (campos, formato e impressora)?", "Etiquetas", JOptionPane.YES_NO_CANCEL_OPTION);
            if (op == JOptionPane.CANCEL_OPTION || op == JOptionPane.CLOSED_OPTION) return;
            if (op == JOptionPane.YES_OPTION) {
                configurar();
                if (!ConfigEtiqueta.ARQUIVO.toFile().exists()) return;
            }
        }
        String msg = "Imprimir " + total + " etiqueta(s)?\n\n" + cfg.descricaoDestino();
        if (total > AVISO_QUANTIDADE) msg += "\n\nATENÇÃO: são muitas etiquetas. Confira as quantidades.";
        if (JOptionPane.showConfirmDialog(this, msg, "Etiquetas", JOptionPane.YES_NO_OPTION,
                total > AVISO_QUANTIDADE ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;

        List<ImpressoraEtiqueta.Dados> lista = new ArrayList<>();
        for (Linha l : linhas) if (l.imprimir && l.etiquetas > 0) lista.add(dados(l, l.etiquetas));
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        final ConfigEtiqueta c = cfg;
        new SwingWorker<Integer, Void>() {
            @Override protected Integer doInBackground() throws Exception {
                int n = ImpressoraEtiqueta.imprimir(c, lista);
                // guarda no historico (Estoque > ETQ - Etiquetas > Historico) para poder reimprimir depois
                new etiqueta.EtiquetaRepository().gravarLote(usuarioLogado(), "Entrada NF-e: " + origem, lista);
                return n;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int n = get();
                    JOptionPane.showMessageDialog(DialogoEtiquetas.this, n + " etiqueta(s) enviada(s) para a impressora.",
                            "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(DialogoEtiquetas.this, "Não foi possível imprimir:\n" + t.getMessage()
                            + "\n\nConfira em \"Configurar etiqueta...\".", "Etiquetas", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static String usuarioLogado() {
        try {
            String u = visao.SessaoUsuario.getInstancia().getUsuario();
            return u == null || u.trim().isEmpty() ? "" : u;
        } catch (Throwable t) {
            return "";
        }
    }

    private class Modelo extends AbstractTableModel {
        private final String[] col = {"Imprimir", "Código", "Controle", "Descrição", "Localização", "Qtd entrada", "Etiquetas"};

        @Override public int getRowCount() { return linhas.size(); }
        @Override public int getColumnCount() { return col.length; }
        @Override public String getColumnName(int c) { return col[c]; }
        @Override public Class<?> getColumnClass(int c) {
            return c == 0 ? Boolean.class : c == 6 ? Integer.class : Object.class;
        }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 6; }

        @Override public Object getValueAt(int r, int c) {
            Linha l = linhas.get(r);
            switch (c) {
                case 0: return l.imprimir;
                case 1: return l.codigoProduto;
                case 2: return l.controle;
                case 3: return l.descricao;
                case 4: return l.localizacao;
                case 5: return UiConsulta.num(l.qtdEntrada);
                default: return l.etiquetas;
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            Linha l = linhas.get(r);
            if (c == 0) l.imprimir = Boolean.TRUE.equals(v);
            if (c == 6 && v instanceof Integer) l.etiquetas = Math.max(0, Math.min(9999, (Integer) v));
            fireTableRowsUpdated(r, r);
            atualizarTotal();
        }
    }
}
