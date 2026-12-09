package estoque;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.List;

/**
 * 1.10.0 - Menu Estoque > Ficha / Kit dos Equipamentos.
 * Escolhe um equipamento controlado (ex.: CHOPEIRA GEL 2 TORNEIRAS 220V) e monta a ficha do que vai junto:
 * engate (quegue), mangueiras, cilindro de CO2 (peso pela quantidade de chopp), transformador... Na venda, a chopeira
 * sai com esses itens no campo "Acompanha" (observacao). "Ler codigo" = pede o codigo de barras no Controle de Anexos.
 */
public class TelaKitEquipamento extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);

    private final String usuario;
    private final KitEquipamentoRepository repo = new KitEquipamentoRepository();
    private final DefaultListModel<EquipamentoRepository.Produto> modeloProdutos = new DefaultListModel<>();
    private final JList<EquipamentoRepository.Produto> lstProdutos = new JList<>(modeloProdutos);
    private final JTextField txtFiltro = new JTextField(18);
    private final JLabel lblProduto = new JLabel("Escolha um equipamento na lista");
    private final ModeloItens modeloItens = new ModeloItens();
    private final JTable tabItens = new JTable(modeloItens);
    private final ModeloFaixas modeloFaixas = new ModeloFaixas();
    private final JTable tabFaixas = new JTable(modeloFaixas);
    private final JSpinner spLitros = new JSpinner(new SpinnerNumberModel(50, 0, 100000, 10));
    private final JTextArea txtPrevia = new JTextArea(3, 40);
    private List<EquipamentoRepository.Produto> produtos = new ArrayList<>();
    private Set<Integer> comFicha = new HashSet<>();
    private EquipamentoRepository.Produto atual;
    private boolean alterado;

    /** Abre numa janela (do Controle de Equipamentos), ja no equipamento escolhido. */
    public static void abrirJanela(Component pai, String usuario, Integer controle) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(w, "Ficha / Kit do equipamento", Dialog.ModalityType.MODELESS);
        TelaKitEquipamento t = new TelaKitEquipamento(usuario, controle);
        d.setContentPane(t);
        d.setSize(1150, 720);
        d.setLocationRelativeTo(w);
        d.setVisible(true);
    }

    public TelaKitEquipamento(String usuario) { this(usuario, null); }

    public TelaKitEquipamento(String usuario, Integer controleInicial) {
        this.usuario = usuario;
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JLabel tit = new JLabel("<html><div style='width:880px'><span style='font-size:13pt'><b>Ficha / Kit dos Equipamentos</b></span><br>"
                + "O que vai junto com cada equipamento (ex.: chopeira: engate/quegue, mangueiras, cilindro de CO2, transformador). "
                + "Na venda a chopeira sai com estes itens no campo <b>Acompanha</b>; o peso do CO2 segue os litros de chopp do pedido.</div></html>");
        tit.setForeground(AZUL);
        add(tit, BorderLayout.NORTH);

        // ---- esquerda: equipamentos controlados
        JPanel esq = new JPanel(new BorderLayout(4, 4));
        esq.setBorder(new TitledBorder("Equipamentos controlados"));
        JPanel pf = new JPanel(new BorderLayout(4, 0));
        pf.add(new JLabel("Procurar: "), BorderLayout.WEST);
        pf.add(txtFiltro, BorderLayout.CENTER);
        esq.add(pf, BorderLayout.NORTH);
        lstProdutos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lstProdutos.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                EquipamentoRepository.Produto p = (EquipamentoRepository.Produto) v;
                String t = (comFicha.contains(p.controle) ? "✔ " : "    ") + p.controle + " - " + (p.descricao == null ? "" : p.descricao);
                Component c = super.getListCellRendererComponent(l, t, i, s, f);
                if (!s && comFicha.contains(p.controle)) c.setForeground(new Color(46, 125, 50));
                return c;
            }
        });
        esq.add(new JScrollPane(lstProdutos), BorderLayout.CENTER);
        esq.add(new JLabel("<html><small>✔ = já tem ficha</small></html>"), BorderLayout.SOUTH);
        esq.setPreferredSize(new Dimension(360, 100));
        lstProdutos.setToolTipText("Clique no equipamento para ver / montar a ficha");

        // ---- direita: itens da ficha
        JPanel dir = new JPanel(new BorderLayout(6, 6));
        lblProduto.setFont(lblProduto.getFont().deriveFont(Font.BOLD, 14f));
        lblProduto.setForeground(AZUL);
        JPanel pItens = new JPanel(new BorderLayout(4, 4));
        pItens.setBorder(new TitledBorder("Itens que acompanham"));
        tabItens.setRowHeight(24);
        tabItens.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(new JComboBox<>(KitEquipamentoRepository.TIPOS)));
        tabItens.getColumnModel().getColumn(0).setPreferredWidth(110);
        tabItens.getColumnModel().getColumn(1).setPreferredWidth(320);
        tabItens.getColumnModel().getColumn(2).setPreferredWidth(50);
        tabItens.getColumnModel().getColumn(3).setPreferredWidth(80);
        tabItens.getColumnModel().getColumn(4).setPreferredWidth(170);
        tabItens.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        pItens.add(new JScrollPane(tabItens), BorderLayout.CENTER);
        JPanel bi = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton bAdd = new JButton("Adicionar item"), bDel = new JButton("Remover"), bUp = new JButton("▲"), bDown = new JButton("▼"),
                bModelo = new JButton("Usar modelo de chopeira"), bCopiar = new JButton("Copiar de outro..."), bSalvar = new JButton("Salvar ficha");
        bSalvar.setFont(bSalvar.getFont().deriveFont(Font.BOLD));
        bModelo.setToolTipText("Engate (quegue), mangueira de chopp, mangueira de gás com regulador, cilindro de CO2, transformador");
        for (JButton b : new JButton[]{bAdd, bDel, bUp, bDown, bModelo, bCopiar, bSalvar}) bi.add(b);
        pItens.add(bi, BorderLayout.SOUTH);

        // ---- CO2
        JPanel pCo2 = new JPanel(new BorderLayout(4, 4));
        pCo2.setBorder(new TitledBorder("Cilindro de CO2: peso pela quantidade de chopp do pedido (vale para todas as fichas)"));
        tabFaixas.setRowHeight(22);
        tabFaixas.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JScrollPane spF = new JScrollPane(tabFaixas);
        spF.setPreferredSize(new Dimension(330, 120));
        pCo2.add(spF, BorderLayout.WEST);
        JPanel simul = new JPanel(new BorderLayout(4, 4));
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton bFaixaAdd = new JButton("+ faixa"), bFaixaDel = new JButton("- faixa"), bFaixaSalvar = new JButton("Salvar faixas");
        l1.add(bFaixaAdd);
        l1.add(bFaixaDel);
        l1.add(bFaixaSalvar);
        l1.add(new JLabel("     Simular pedido com"));
        l1.add(spLitros);
        l1.add(new JLabel("litros de chopp:"));
        simul.add(l1, BorderLayout.NORTH);
        txtPrevia.setEditable(false);
        txtPrevia.setLineWrap(true);
        txtPrevia.setWrapStyleWord(true);
        txtPrevia.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        simul.add(new JScrollPane(txtPrevia), BorderLayout.CENTER);
        pCo2.add(simul, BorderLayout.CENTER);

        dir.add(lblProduto, BorderLayout.NORTH);
        dir.add(pItens, BorderLayout.CENTER);
        dir.add(pCo2, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        split.setResizeWeight(0.3);
        split.setDividerLocation(360);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);

        // ---- acoes
        lstProdutos.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) escolher(lstProdutos.getSelectedValue()); });
        txtFiltro.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
        });
        bAdd.addActionListener(e -> { parar(); modeloItens.add(new KitEquipamentoRepository.Item()); alterado = true; });
        bDel.addActionListener(e -> { parar(); int r = tabItens.getSelectedRow(); if (r >= 0) { modeloItens.remover(r); alterado = true; } });
        bUp.addActionListener(e -> mover(-1));
        bDown.addActionListener(e -> mover(1));
        bModelo.addActionListener(e -> {
            parar();
            if (!modeloItens.itens.isEmpty() && JOptionPane.showConfirmDialog(this, "Trocar os itens atuais pelo modelo de chopeira?",
                    "Ficha", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            modeloItens.set(KitEquipamentoRepository.modeloChopeira());
            alterado = true;
        });
        bCopiar.addActionListener(e -> copiarDeOutro());
        bSalvar.addActionListener(e -> salvar());
        bFaixaAdd.addActionListener(e -> { pararFaixa(); modeloFaixas.add(new KitEquipamentoRepository.FaixaCo2()); });
        bFaixaDel.addActionListener(e -> { pararFaixa(); int r = tabFaixas.getSelectedRow(); if (r >= 0) modeloFaixas.remover(r); });
        bFaixaSalvar.addActionListener(e -> salvarFaixas());
        spLitros.addChangeListener(e -> atualizarPrevia());
        modeloItens.addTableModelListener(e -> { alterado = true; atualizarPrevia(); });
        modeloFaixas.addTableModelListener(e -> atualizarPrevia());

        carregar(controleInicial);
    }

    private void carregar(Integer controleInicial) {
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                return new Object[]{new EquipamentoRepository(usuario).produtosControlados(), repo.comFicha(), repo.faixasCo2()};
            }

            @SuppressWarnings("unchecked")
            @Override protected void done() {
                try {
                    Object[] o = get();
                    setDados((List<EquipamentoRepository.Produto>) o[0], (Set<Integer>) o[1], (List<KitEquipamentoRepository.FaixaCo2>) o[2]);
                    if (controleInicial != null) selecionar(controleInicial);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(TelaKitEquipamento.this, "Não foi possível carregar:\n" + t.getMessage(), "Ficha", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Tambem usado nos testes (sem banco). */
    void setDados(List<EquipamentoRepository.Produto> ps, Set<Integer> fichas, List<KitEquipamentoRepository.FaixaCo2> faixas) {
        produtos = ps;
        comFicha = fichas;
        modeloFaixas.set(faixas);
        filtrar();
    }

    void selecionar(int controle) {
        for (int i = 0; i < modeloProdutos.size(); i++) {
            if (modeloProdutos.get(i).controle == controle) {
                lstProdutos.setSelectedIndex(i);
                lstProdutos.ensureIndexIsVisible(i);
                return;
            }
        }
    }

    /** Tambem usado nos testes. */
    void mostrarItens(EquipamentoRepository.Produto p, List<KitEquipamentoRepository.Item> itens) {
        atual = p;
        lblProduto.setText(p.controle + " - " + p.descricao + (itens.isEmpty() ? "   (sem ficha - use \"Usar modelo de chopeira\" ou adicione os itens)" : ""));
        modeloItens.set(itens);
        alterado = false;
        atualizarPrevia();
    }

    private void filtrar() {
        String f = txtFiltro.getText().trim().toUpperCase(Locale.ROOT);
        EquipamentoRepository.Produto sel = lstProdutos.getSelectedValue();
        modeloProdutos.clear();
        for (EquipamentoRepository.Produto p : produtos) {
            String t = (p.controle + " " + p.descricao + " " + (p.codigoProduto == null ? "" : p.codigoProduto)).toUpperCase(Locale.ROOT);
            if (f.isEmpty() || t.contains(f)) modeloProdutos.addElement(p);
        }
        if (sel != null) selecionar(sel.controle);
    }

    private void escolher(EquipamentoRepository.Produto p) {
        if (p == null || (atual != null && p.controle == atual.controle)) return;
        parar();
        if (alterado && atual != null) {
            int op = JOptionPane.showConfirmDialog(this, "Salvar a ficha de " + atual.descricao + " antes de trocar?", "Ficha",
                    JOptionPane.YES_NO_CANCEL_OPTION);
            if (op == JOptionPane.CANCEL_OPTION || op == JOptionPane.CLOSED_OPTION) { selecionar(atual.controle); return; }
            if (op == JOptionPane.YES_OPTION && !salvar()) { selecionar(atual.controle); return; }
        }
        try {
            mostrarItens(p, repo.itens(p.controle));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível ler a ficha:\n" + e.getMessage(), "Ficha", JOptionPane.ERROR_MESSAGE);
        }
    }

    private boolean salvar() {
        parar();
        if (atual == null) { JOptionPane.showMessageDialog(this, "Escolha o equipamento na lista.", "Ficha", JOptionPane.INFORMATION_MESSAGE); return false; }
        for (KitEquipamentoRepository.Item i : modeloItens.itens) {
            if (i.quantidade == null || i.quantidade.signum() <= 0) {
                JOptionPane.showMessageDialog(this, "Quantidade inválida em: " + i.descricao, "Ficha", JOptionPane.WARNING_MESSAGE);
                return false;
            }
        }
        try {
            repo.salvar(atual.controle, modeloItens.itens);
            if (modeloItens.itens.isEmpty()) comFicha.remove(atual.controle); else comFicha.add(atual.controle);
            lstProdutos.repaint();
            alterado = false;
            JOptionPane.showMessageDialog(this, "Ficha de " + atual.descricao + " gravada (" + modeloItens.itens.size() + " item(ns)).",
                    "Ficha", JOptionPane.INFORMATION_MESSAGE);
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível gravar:\n" + e.getMessage(), "Ficha", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void copiarDeOutro() {
        parar();
        if (atual == null) return;
        List<EquipamentoRepository.Produto> com = new ArrayList<>();
        for (EquipamentoRepository.Produto p : produtos) if (comFicha.contains(p.controle) && p.controle != atual.controle) com.add(p);
        if (com.isEmpty()) { JOptionPane.showMessageDialog(this, "Nenhum outro equipamento tem ficha ainda.", "Ficha", JOptionPane.INFORMATION_MESSAGE); return; }
        Object o = JOptionPane.showInputDialog(this, "Copiar a ficha de:", "Ficha", JOptionPane.PLAIN_MESSAGE, null, com.toArray(), com.get(0));
        if (o == null) return;
        try {
            modeloItens.set(repo.itens(((EquipamentoRepository.Produto) o).controle));
            alterado = true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Ficha", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void salvarFaixas() {
        pararFaixa();
        try {
            repo.salvarFaixas(modeloFaixas.faixas);
            JOptionPane.showMessageDialog(this, "Faixas do CO2 gravadas.", "Ficha", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível gravar:\n" + e.getMessage(), "Ficha", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void mover(int d) {
        parar();
        int r = tabItens.getSelectedRow(), n = r + d;
        if (r < 0 || n < 0 || n >= modeloItens.itens.size()) return;
        Collections.swap(modeloItens.itens, r, n);
        modeloItens.fireTableDataChanged();
        tabItens.setRowSelectionInterval(n, n);
        alterado = true;
    }

    private void atualizarPrevia() {
        BigDecimal litros = BigDecimal.valueOf(((Number) spLitros.getValue()).longValue());
        BigDecimal kg = KitEquipamentoRepository.pesoCo2(modeloFaixas.faixas, litros);
        String t = KitEquipamentoRepository.textoAcompanha(modeloItens.itens, modeloFaixas.faixas, litros);
        txtPrevia.setText((kg == null ? "" : "Pedido com " + litros + " L de chopp -> cilindro de CO2 de " + KitEquipamentoRepository.qtd(kg) + " kg\n")
                + (t.isEmpty() ? "(sem itens na ficha)" : t));
    }

    private void parar() { if (tabItens.isEditing()) tabItens.getCellEditor().stopCellEditing(); }

    private void pararFaixa() { if (tabFaixas.isEditing()) tabFaixas.getCellEditor().stopCellEditing(); }

    // ------------------------------------------------------------------ tabelas

    private static class ModeloItens extends AbstractTableModel {
        private static final String[] COLS = {"Tipo", "Descrição", "Qtd", "Ler código", "Observação"};
        final List<KitEquipamentoRepository.Item> itens = new ArrayList<>();

        void set(List<KitEquipamentoRepository.Item> l) { itens.clear(); itens.addAll(l); fireTableDataChanged(); }
        void add(KitEquipamentoRepository.Item i) { itens.add(i); fireTableDataChanged(); }
        void remover(int r) { itens.remove(r); fireTableDataChanged(); }

        @Override public int getRowCount() { return itens.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public boolean isCellEditable(int r, int c) { return true; }
        @Override public Class<?> getColumnClass(int c) { return c == 3 ? Boolean.class : String.class; }

        @Override public Object getValueAt(int r, int c) {
            KitEquipamentoRepository.Item i = itens.get(r);
            switch (c) {
                case 0: return i.tipo;
                case 1: return i.descricao;
                case 2: return KitEquipamentoRepository.qtd(i.quantidade);
                case 3: return i.lerCodigo;
                case 4: return i.obs;
                default: return "";
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            KitEquipamentoRepository.Item i = itens.get(r);
            switch (c) {
                case 0: i.tipo = String.valueOf(v); break;
                case 1: i.descricao = String.valueOf(v).toUpperCase(Locale.ROOT); break;
                case 2:
                    try { i.quantidade = new BigDecimal(String.valueOf(v).trim().replace(',', '.')); } catch (Exception e) { i.quantidade = BigDecimal.ZERO; }
                    break;
                case 3: i.lerCodigo = Boolean.TRUE.equals(v); break;
                case 4: i.obs = String.valueOf(v); break;
                default:
            }
            fireTableRowsUpdated(r, r);
        }
    }

    private static class ModeloFaixas extends AbstractTableModel {
        private static final String[] COLS = {"Até (litros)", "Cilindro (kg)", "Obs"};
        final List<KitEquipamentoRepository.FaixaCo2> faixas = new ArrayList<>();

        void set(List<KitEquipamentoRepository.FaixaCo2> l) { faixas.clear(); faixas.addAll(l); fireTableDataChanged(); }
        void add(KitEquipamentoRepository.FaixaCo2 f) { faixas.add(f); fireTableDataChanged(); }
        void remover(int r) { faixas.remove(r); fireTableDataChanged(); }

        @Override public int getRowCount() { return faixas.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public boolean isCellEditable(int r, int c) { return true; }

        @Override public Object getValueAt(int r, int c) {
            KitEquipamentoRepository.FaixaCo2 f = faixas.get(r);
            return c == 0 ? (f.ateLitros <= 0 ? "" : String.valueOf(f.ateLitros)) : c == 1 ? KitEquipamentoRepository.qtd(f.pesoKg) : f.obs;
        }

        @Override public void setValueAt(Object v, int r, int c) {
            KitEquipamentoRepository.FaixaCo2 f = faixas.get(r);
            String s = String.valueOf(v).trim().replace(',', '.');
            try {
                if (c == 0) f.ateLitros = (int) Double.parseDouble(s);
                else if (c == 1) f.pesoKg = new BigDecimal(s);
                else f.obs = String.valueOf(v);
            } catch (Exception ignorado) { }
            fireTableRowsUpdated(r, r);
        }
    }
}
