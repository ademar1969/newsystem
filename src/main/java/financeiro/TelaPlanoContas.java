package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * CT01 - Plano de contas gerencial e centros de custo. As contas analiticas recebem os lancamentos (contas a pagar,
 * a receber, despesas); as sinteticas so somam. Cada categoria do financeiro aponta para uma conta - assim os
 * titulos antigos e os novos ja caem no DRE gerencial (RL06) sem precisar reclassificar um por um.
 */
public class TelaPlanoContas extends JPanel {

    private final GerencialDAO dao = new GerencialDAO();
    private final JTabbedPane abas = new JTabbedPane();

    // --- plano
    private final DefaultTableModel mPlano = Ui.modelo("Código", "Conta", "Tipo", "Espécie", "Situação");
    private final JTable tPlano = Ui.tabela(mPlano, new int[]{80, 330, 80, 85, 70});
    private final List<GerencialDAO.Conta> plano = new ArrayList<>();
    private GerencialDAO.Conta contaAtual = new GerencialDAO.Conta();
    private final JLabel lblConta = new JLabel("(nova)");
    private final JTextField txtCodigo = new JTextField(8);
    private final JTextField txtNome = new JTextField(26);
    private final JComboBox<String> cbTipo = new JComboBox<>(new String[]{"R - Receita", "D - Custo / despesa"});
    private final JComboBox<String> cbEspecie = new JComboBox<>(new String[]{"Analítica (recebe lançamentos)", "Sintética (só soma)"});
    private final JCheckBox chkAtiva = new JCheckBox("Ativa", true);

    // --- centros
    private final DefaultTableModel mCentro = Ui.modelo("Código", "Centro de custo", "Situação");
    private final JTable tCentro = Ui.tabela(mCentro, new int[]{80, 300, 80});
    private final List<GerencialDAO.Centro> centros = new ArrayList<>();
    private GerencialDAO.Centro centroAtual = new GerencialDAO.Centro();
    private final JLabel lblCentro = new JLabel("(novo)");
    private final JTextField txtCcCodigo = new JTextField(6);
    private final JTextField txtCcNome = new JTextField(24);
    private final JCheckBox chkCcAtivo = new JCheckBox("Ativo", true);

    // --- categorias
    private final DefaultTableModel mCat = new DefaultTableModel(new Object[]{"Tipo", "Categoria do financeiro", "Conta do plano"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c == 2; }
    };
    private final JTable tCat = new JTable(mCat);
    private final List<Object[]> categorias = new ArrayList<>();
    private boolean carregando;

    public TelaPlanoContas() {
        super(new BorderLayout(0, 0));
        abas.addTab("Plano de contas", abaPlano());
        abas.addTab("Centros de custo", abaCentros());
        abas.addTab("Categorias × conta", abaCategorias());
        abas.setBorder(new EmptyBorder(6, 6, 6, 6));

        JToolBar barra = Ui.barraAplicacao();
        barra.add(Ui.botaoBarra("Novo  F7", Icones.Tipo.NOVO, this::novo));
        JButton btnSalvar = Ui.icone(Ui.botaoPrincipal("Salvar  F8"), Icones.Tipo.SALVAR);
        btnSalvar.setFocusable(false);
        btnSalvar.addActionListener(e -> salvar());
        barra.add(btnSalvar);
        barra.addSeparator();
        barra.add(Ui.botaoBarra("DRE gerencial (RL06)", Icones.Tipo.TRANSACAO, () -> {
            Window w = SwingUtilities.getWindowAncestor(this);
            if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar("RL06");
        }));
        barra.add(Box.createHorizontalGlue());
        barra.add(Ui.botaoBarra("Atualizar", Icones.Tipo.ATUALIZAR, this::consultar));
        add(barra, BorderLayout.NORTH);
        add(abas, BorderLayout.CENTER);
        abas.addChangeListener(e -> btnSalvar.setEnabled(abas.getSelectedIndex() < 2));
        Ui.atalho(this, KeyEvent.VK_F7, 0, this::novo);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::salvar);
        if (!Sessao.admin()) {
            btnSalvar.setEnabled(false);
            btnSalvar.setToolTipText("Só o administrador altera o plano de contas");
        }
        consultar();
    }

    private JComponent abaPlano() {
        tPlano.setAutoCreateRowSorter(false);
        tPlano.setRowSorter(null);
        tPlano.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                int i = t.convertRowIndexToModel(row);
                if (i < plano.size()) {
                    GerencialDAO.Conta c = plano.get(i);
                    setFont(getFont().deriveFont(c.analitica ? Font.PLAIN : Font.BOLD));
                    setBorder(new EmptyBorder(0, col == 1 ? 6 + 18 * (c.nivel() - 1) : 4, 0, 4));
                    if (!s) setForeground(!c.ativo ? Ui.CINZA : col == 2 ? (c.tipo.equals("R") ? Ui.VERDE : Ui.VERMELHO) : TemaPadrao.TEXTO);
                }
                return this;
            }
        });
        tPlano.getSelectionModel().addListSelectionListener(e -> {
            int i = Ui.linha(tPlano);
            if (!e.getValueIsAdjusting() && i >= 0 && i < plano.size()) editarConta(plano.get(i));
        });
        txtNome.setFont(txtNome.getFont().deriveFont(Font.BOLD));
        txtCodigo.putClientProperty("JTextField.placeholderText", "ex.: 3.2.3");
        chkAtiva.setOpaque(false);
        Ui.Form f = new Ui.Form();
        f.secao("Conta");
        f.campo("Código:", txtCodigo, 1, 0).linha();
        f.campo("Nome:", txtNome, 3, 1).linha();
        f.campo("Tipo:", cbTipo, 3, 0).linha();
        f.campo("Espécie:", cbEspecie, 3, 0).linha();
        f.campo("", chkAtiva, 1, 0).linha();
        JLabel dica = new JLabel("<html><small>O código define a hierarquia: 3 é o grupo, 3.2 é subgrupo de 3, 3.2.1 é conta de 3.2. "
                + "Contas sintéticas somam as filhas no DRE. Use <b>Novo</b> com uma conta selecionada para sugerir o próximo código filho.</small></html>");
        dica.setForeground(Ui.CINZA);
        return dividir(Ui.quadro("Plano de contas gerencial", new JScrollPane(tPlano)),
                Ui.formulario(Ui.cabecalhoObjeto("Conta", lblConta, null), f, dica));
    }

    private JComponent abaCentros() {
        tCentro.getSelectionModel().addListSelectionListener(e -> {
            int i = Ui.linha(tCentro);
            if (!e.getValueIsAdjusting() && i >= 0 && i < centros.size()) editarCentro(centros.get(i));
        });
        chkCcAtivo.setOpaque(false);
        txtCcNome.setFont(txtCcNome.getFont().deriveFont(Font.BOLD));
        Ui.Form f = new Ui.Form();
        f.secao("Centro de custo");
        f.campo("Código:", txtCcCodigo, 1, 0).linha();
        f.campo("Nome:", txtCcNome, 3, 1).linha();
        f.campo("", chkCcAtivo, 1, 0).linha();
        JLabel dica = new JLabel("<html><small>Centro de custo = área da empresa (loja, administrativo, delivery, filial...). "
                + "Informe no título (FI01 / FI02) para ver o DRE por centro de custo.</small></html>");
        dica.setForeground(Ui.CINZA);
        return dividir(Ui.quadro("Centros de custo", new JScrollPane(tCentro)), Ui.formulario(Ui.cabecalhoObjeto("Centro", lblCentro, null), f, dica));
    }

    private JComponent abaCategorias() {
        tCat.setRowHeight(24);
        tCat.getTableHeader().setReorderingAllowed(false);
        tCat.getTableHeader().setFont(tCat.getTableHeader().getFont().deriveFont(Font.BOLD));
        tCat.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tCat.getColumnModel().getColumn(0).setPreferredWidth(80);
        tCat.getColumnModel().getColumn(0).setMaxWidth(110);
        tCat.getColumnModel().getColumn(1).setPreferredWidth(280);
        tCat.getColumnModel().getColumn(2).setPreferredWidth(380);
        tCat.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                if (!s) {
                    boolean sem = col == 2 && (v == null || String.valueOf(v).isEmpty() || String.valueOf(v).startsWith("("));
                    setForeground(sem ? Ui.LARANJA : col == 0 ? Ui.CINZA : TemaPadrao.TEXTO);
                    setBackground(col == 2 ? new Color(0xFF, 0xFB, 0xE6) : t.getBackground());
                }
                return this;
            }
        });
        // editor: so contas analiticas do mesmo tipo da categoria
        tCat.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(new JComboBox<String>()) {
            @Override public Component getTableCellEditorComponent(JTable t, Object v, boolean s, int row, int col) {
                @SuppressWarnings("unchecked") JComboBox<String> cb = (JComboBox<String>) getComponent();
                cb.removeAllItems();
                cb.addItem("(sem conta - vai para 9 NÃO CLASSIFICADO)");
                String tipo = (String) categorias.get(row)[0];
                for (GerencialDAO.Conta c : plano) if (c.analitica && c.ativo && c.tipo.equals(tipo)) cb.addItem(c.toString());
                return super.getTableCellEditorComponent(t, v, s, row, col);
            }
        });
        mCat.addTableModelListener(e -> {
            if (carregando || e.getColumn() != 2 || e.getFirstRow() < 0 || e.getFirstRow() >= categorias.size()) return;
            int r = e.getFirstRow();
            Object[] cat = categorias.get(r);
            String v = String.valueOf(mCat.getValueAt(r, 2));
            int id = 0;
            for (GerencialDAO.Conta c : plano) if (c.toString().equals(v)) id = c.id;
            if (!Sessao.admin()) {
                Ui.avisoStatus(this, "Só o administrador altera o vínculo das categorias.");
                SwingUtilities.invokeLater(this::consultar);
                return;
            }
            try {
                dao.vincularCategoria((String) cat[0], (String) cat[1], id);
                cat[2] = id;
                Ui.sucesso(this, "Categoria " + cat[1] + " → " + (id == 0 ? "sem conta" : v));
            } catch (Exception ex) {
                Ui.erro(this, "Vincular categoria", ex);
            }
        });
        JLabel dica = new JLabel("<html><small>Clique na coluna <b>Conta do plano</b> para escolher. Títulos sem conta própria usam a conta da categoria; "
                + "categorias sem conta caem em 9.1 / 9.2 (NÃO CLASSIFICADO) no DRE.</small></html>");
        dica.setForeground(Ui.CINZA);
        dica.setBorder(new EmptyBorder(4, 4, 0, 4));
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JScrollPane(tCat), BorderLayout.CENTER);
        p.add(dica, BorderLayout.SOUTH);
        return Ui.quadro("Categorias do financeiro e a conta do plano", p);
    }

    private static JComponent dividir(JComponent esq, JComponent dir) {
        JSplitPane s = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        s.setResizeWeight(0.6);
        s.setDividerLocation(680);
        s.setBorder(null);
        return s;
    }

    private void consultar() {
        int selConta = contaAtual.id, selCentro = centroAtual.id;
        Ui.segundoPlano(this, () -> new Object[]{dao.planoContas(false), dao.centros(false), dao.categoriasPlano()}, r -> {
            @SuppressWarnings("unchecked") List<GerencialDAO.Conta> p = (List<GerencialDAO.Conta>) r[0];
            @SuppressWarnings("unchecked") List<GerencialDAO.Centro> c = (List<GerencialDAO.Centro>) r[1];
            @SuppressWarnings("unchecked") List<Object[]> k = (List<Object[]>) r[2];
            mostrar(p, c, k, selConta, selCentro);
        }, "Plano de contas");
    }

    void mostrar(List<GerencialDAO.Conta> p, List<GerencialDAO.Centro> c, List<Object[]> k, int selConta, int selCentro) {
        plano.clear();
        plano.addAll(p);
        mPlano.setRowCount(0);
        for (GerencialDAO.Conta x : p)
            mPlano.addRow(new Object[]{x.codigo, x.nome, x.tipo.equals("R") ? "Receita" : "Despesa", x.analitica ? "Analítica" : "Sintética", x.ativo ? "Ativa" : "Inativa"});
        for (int i = 0; i < p.size(); i++) if (p.get(i).id == selConta && selConta > 0) tPlano.setRowSelectionInterval(i, i);
        centros.clear();
        centros.addAll(c);
        mCentro.setRowCount(0);
        for (GerencialDAO.Centro x : c) mCentro.addRow(new Object[]{x.codigo, x.nome, x.ativo ? "Ativo" : "Inativo"});
        for (int i = 0; i < c.size(); i++) if (c.get(i).id == selCentro && selCentro > 0) tCentro.setRowSelectionInterval(i, i);
        carregando = true;
        try {
            categorias.clear();
            categorias.addAll(k);
            mCat.setRowCount(0);
            for (Object[] x : k) {
                String conta = "(sem conta - vai para 9 NÃO CLASSIFICADO)";
                for (GerencialDAO.Conta pc : p) if (pc.id == (Integer) x[2]) conta = pc.toString();
                mCat.addRow(new Object[]{"R".equals(x[0]) ? "Receber" : "Pagar", x[1], conta});
            }
        } finally {
            carregando = false;
        }
    }

    private void novo() {
        if (abas.getSelectedIndex() == 0) {
            GerencialDAO.Conta pai = Ui.linha(tPlano) >= 0 && Ui.linha(tPlano) < plano.size() ? plano.get(Ui.linha(tPlano)) : null;
            tPlano.clearSelection();
            GerencialDAO.Conta n = new GerencialDAO.Conta();
            if (pai != null) {
                GerencialDAO.Conta base = pai.analitica && pai.codigo.contains(".") ? null : pai;
                String prefixo = base != null ? base.codigo : pai.codigo.substring(0, pai.codigo.lastIndexOf('.'));
                n.codigo = proximoFilho(prefixo);
                n.tipo = pai.tipo;
            }
            editarConta(n);
            txtNome.requestFocusInWindow();
        } else if (abas.getSelectedIndex() == 1) {
            tCentro.clearSelection();
            GerencialDAO.Centro n = new GerencialDAO.Centro();
            int max = 0;
            for (GerencialDAO.Centro c : centros) try { max = Math.max(max, Integer.parseInt(c.codigo)); } catch (NumberFormatException ignorado) { }
            n.codigo = String.format("%02d", max + 1);
            editarCentro(n);
            txtCcNome.requestFocusInWindow();
        }
    }

    /** Proximo codigo livre debaixo do prefixo (3.2 -> 3.2.3). */
    String proximoFilho(String prefixo) {
        int max = 0, nivel = prefixo.split("\\.").length + 1;
        for (GerencialDAO.Conta c : plano) {
            if (c.codigo.startsWith(prefixo + ".") && c.nivel() == nivel) {
                try { max = Math.max(max, Integer.parseInt(c.codigo.substring(prefixo.length() + 1))); } catch (NumberFormatException ignorado) { }
            }
        }
        return prefixo + "." + (max + 1);
    }

    void editarConta(GerencialDAO.Conta c) {
        contaAtual = c;
        lblConta.setText(c.id == 0 ? "(nova)" : c.codigo + "  -  " + c.nome);
        txtCodigo.setText(c.codigo);
        txtNome.setText(c.nome);
        cbTipo.setSelectedIndex("R".equals(c.tipo) ? 0 : 1);
        cbEspecie.setSelectedIndex(c.analitica ? 0 : 1);
        chkAtiva.setSelected(c.ativo);
    }

    void editarCentro(GerencialDAO.Centro c) {
        centroAtual = c;
        lblCentro.setText(c.id == 0 ? "(novo)" : c.codigo + "  -  " + c.nome);
        txtCcCodigo.setText(c.codigo);
        txtCcNome.setText(c.nome);
        chkCcAtivo.setSelected(c.ativo);
    }

    private void salvar() {
        if (!Sessao.admin()) { Ui.aviso(this, "Só o administrador altera o plano de contas e os centros de custo."); return; }
        try {
            if (abas.getSelectedIndex() == 0) {
                GerencialDAO.Conta c = new GerencialDAO.Conta();
                c.id = contaAtual.id;
                c.codigo = txtCodigo.getText().trim();
                c.nome = txtNome.getText().trim();
                c.tipo = cbTipo.getSelectedIndex() == 0 ? "R" : "D";
                c.analitica = cbEspecie.getSelectedIndex() == 0;
                c.ativo = chkAtiva.isSelected();
                if (c.nome.isEmpty()) { Ui.aviso(this, "Informe o nome da conta."); return; }
                dao.salvarConta(c);
                contaAtual = c;
                Ui.sucesso(this, "Conta " + c.codigo + " - " + c.nome + " gravada.");
            } else if (abas.getSelectedIndex() == 1) {
                GerencialDAO.Centro c = new GerencialDAO.Centro();
                c.id = centroAtual.id;
                c.codigo = txtCcCodigo.getText().trim().toUpperCase();
                c.nome = txtCcNome.getText().trim();
                c.ativo = chkCcAtivo.isSelected();
                if (c.codigo.isEmpty() || c.nome.isEmpty()) { Ui.aviso(this, "Informe código e nome do centro de custo."); return; }
                dao.salvarCentro(c);
                centroAtual = c;
                Ui.sucesso(this, "Centro de custo " + c.codigo + " - " + c.nome + " gravado.");
            }
            consultar();
        } catch (Exception e) {
            Ui.erro(this, "Salvar", e);
        }
    }
}
