package financeiro;

import financeiro.DialogoBusca.Cliente;
import financeiro.DialogoBusca.Fornecedor;


import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Lancamento de conta a pagar / a receber. Na inclusao divide em parcelas (mensal ou a cada N dias;
 * os vencimentos e valores podem ser ajustados na grade). Na alteracao mexe em um titulo so.
 */
public class DialogoTitulo extends JDialog {

    private static final String[] INTERVALOS = {"Mensal (mesmo dia)", "7 dias", "10 dias", "14 dias", "15 dias", "21 dias", "28 dias", "30 dias"};
    private static final int[] DIAS = {0, 7, 10, 14, 15, 21, 28, 30};

    private final String tipo;
    private final Titulo base;          // dados comuns (inclusao) ou o titulo em alteracao
    private final boolean alteracao;
    private final FinanceiroDAO dao = new FinanceiroDAO();

    private final JTextField txtPessoa = new JTextField(30);
    private final JTextField txtCpfCnpj = new JTextField(16);
    private final JTextField txtDocumento = new JTextField(12);
    private final JTextField txtEmissao = new JTextField(9);
    private final JTextField txtDescricao = new JTextField(40);
    private final JComboBox<String> cbCategoria = new JComboBox<>();
    private final JComboBox<Object> cbPlano = new JComboBox<>();
    private final JComboBox<Object> cbCentro = new JComboBox<>();
    private final java.util.Map<String, Integer> planoPorCategoria = new java.util.HashMap<>();
    private final JComboBox<String> cbForma = new JComboBox<>(Titulo.FORMAS);
    private final JTextField txtObs = new JTextField(40);

    private final JTextField txtValor = new JTextField(10);
    private final JSpinner spParcelas = new JSpinner(new SpinnerNumberModel(1, 1, 120, 1));
    private final JTextField txtPrimeiro = new JTextField(9);
    private final JComboBox<String> cbIntervalo = new JComboBox<>(INTERVALOS);
    private final ModeloParcelas parcelas = new ModeloParcelas();
    private final JTable tabParcelas = new JTable(parcelas);
    private final JLabel lblSoma = new JLabel(" ");

    private String nomeCliente = "";
    private boolean feito;

    /** Nova conta. modelo (opcional) traz pessoa, documento, origem...; iniciais (opcional) traz parcelas prontas (ex.: duplicatas da NF-e). */
    public static boolean novo(Component pai, String tipo, Titulo modelo, List<Parcelamento.Parcela> iniciais) {
        Titulo t = modelo != null ? modelo : new Titulo();
        t.tipo = tipo;
        DialogoTitulo d = new DialogoTitulo(pai, t, false, iniciais);
        d.setVisible(true);
        return d.feito;
    }

    public static boolean editar(Component pai, Titulo t) {
        DialogoTitulo d = new DialogoTitulo(pai, t, true, null);
        d.setVisible(true);
        return d.feito;
    }

    private DialogoTitulo(Component pai, Titulo t, boolean alteracao, List<Parcelamento.Parcela> iniciais) {
        super(SwingUtilities.getWindowAncestor(pai), titulo(t, alteracao), ModalityType.APPLICATION_MODAL);
        this.tipo = t.tipo;
        this.base = t;
        this.alteracao = alteracao;
        boolean pagar = Titulo.PAGAR.equals(tipo);

        cbCategoria.setEditable(true);
        try {
            for (String c : dao.categorias(tipo)) cbCategoria.addItem(c);
        } catch (Exception ignorado) { }
        cbCategoria.setSelectedItem(t.categoria.isEmpty() ? (pagar ? "" : "Vendas") : t.categoria);
        // plano de contas (so analiticas do tipo) e centro de custo
        cbPlano.addItem("(pela categoria)");
        cbCentro.addItem("(sem centro de custo)");
        try {
            GerencialDAO g = new GerencialDAO();
            for (GerencialDAO.Conta x : g.planoContas(true)) {
                if (!x.analitica || !(pagar ? "D" : "R").equals(x.tipo)) continue;
                cbPlano.addItem(x);
                if (x.id == t.planoContaId) cbPlano.setSelectedItem(x);
            }
            for (GerencialDAO.Centro x : g.centros(true)) {
                cbCentro.addItem(x);
                if (x.id == t.centroCustoId) cbCentro.setSelectedItem(x);
            }
            for (Object[] o : g.categoriasPlano()) if (tipo.equals(o[0])) planoPorCategoria.put((String) o[1], (Integer) o[2]);
        } catch (Exception ignorado) { }
        cbCategoria.addActionListener(e -> {      // a categoria sugere a conta do plano
            Object o = cbCategoria.getEditor().getItem();
            Integer pc = o == null ? null : planoPorCategoria.get(o.toString().trim());
            if (pc == null || pc == 0) return;
            for (int i = 0; i < cbPlano.getItemCount(); i++) {
                Object x = cbPlano.getItemAt(i);
                if (x instanceof GerencialDAO.Conta && ((GerencialDAO.Conta) x).id == pc) { cbPlano.setSelectedIndex(i); break; }
            }
        });
        if (!t.forma.isEmpty()) cbForma.setSelectedItem(t.forma); else cbForma.setSelectedItem("BOLETO");

        txtPessoa.setText(t.pessoa);
        nomeCliente = t.clienteId > 0 ? t.pessoa : "";
        txtCpfCnpj.setText(Fmt.documento(t.cpfCnpj));
        txtDocumento.setText(t.documento);
        txtEmissao.setText(Fmt.data(t.emissao != null ? t.emissao : new Date()));
        txtDescricao.setText(t.descricao);
        txtObs.setText(t.observacao);
        txtPessoa.putClientProperty("JTextField.placeholderText", pagar ? "nome, parte do nome, apelido, CNPJ ou código + Enter (F7 busca)" : "nome do cliente (F7 busca)");
        txtDocumento.putClientProperty("JTextField.placeholderText", "nº nota, boleto...");
        txtDescricao.putClientProperty("JTextField.placeholderText", pagar ? "ex.: compra de mercadorias, conta de luz" : "ex.: venda a prazo");

        JButton btnBuscar = Ui.botao(pagar ? "Buscar fornecedor  F7" : "Buscar cliente  F7", Icones.Tipo.BUSCAR);
        btnBuscar.setToolTipText(pagar ? "Busca no cadastro de fornecedores por código, CNPJ, nome, parte do nome ou apelido (F7 ou Enter no nome)"
                : "Buscar no cadastro de clientes (F7)");
        if (pagar) txtPessoa.addActionListener(e -> { if (!txtPessoa.getText().trim().isEmpty() && txtCpfCnpj.getText().trim().isEmpty()) buscarPessoa(); });
        btnBuscar.addActionListener(e -> buscarPessoa());
        JPanel pessoa = new JPanel(new BorderLayout(6, 0));
        pessoa.setOpaque(false);
        pessoa.add(txtPessoa, BorderLayout.CENTER);
        pessoa.add(btnBuscar, BorderLayout.EAST);

        Ui.Form f = new Ui.Form();
        f.secao(pagar ? "Fornecedor / favorecido" : "Cliente");
        f.campo(pagar ? "Nome:" : "Cliente:", pessoa, 3, 1).linha();
        f.campo("CPF / CNPJ:", txtCpfCnpj, 1, 0).linha();
        f.secao("Documento");
        f.campo("Documento:", txtDocumento, 1, 0).campo("Emissão:", txtEmissao, 1, 0).linha();
        f.campo("Descrição:", txtDescricao, 3, 1).linha();
        f.campo("Categoria:", cbCategoria, 1, 1).campo("Forma:", cbForma, 1, 0).linha();
        f.campo("Plano de contas:", cbPlano, 1, 1).campo("Centro de custo:", cbCentro, 1, 1).linha();
        f.campo("Observação:", txtObs, 3, 1).linha();

        if (alteracao) {
            f.secao("Vencimento e valor  (parcela " + t.parcelaTexto() + ")");
            txtPrimeiro.setText(Fmt.data(t.vencimento));
            txtValor.setText(Fmt.moeda(t.valor));
            f.campo("Vencimento:", txtPrimeiro, 1, 0).campo("Valor (R$):", txtValor, 1, 0).linha();
        } else {
            f.secao("Valor e parcelas");
            f.campo("Valor total (R$):", txtValor, 1, 0).campo("Parcelas:", spParcelas, 1, 0).linha();
            f.campo("1º vencimento:", txtPrimeiro, 1, 0).campo("Intervalo:", cbIntervalo, 1, 0).linha();
            ((JSpinner.DefaultEditor) spParcelas.getEditor()).getTextField().setColumns(3);
        }

        JPanel conteudo = new JPanel(new BorderLayout(0, 8));
        conteudo.add(f, BorderLayout.NORTH);
        if (!alteracao) {
            tabParcelas.setRowHeight(24);
            tabParcelas.setFillsViewportHeight(true);
            tabParcelas.getTableHeader().setReorderingAllowed(false);
            tabParcelas.getTableHeader().setFont(tabParcelas.getTableHeader().getFont().deriveFont(Font.BOLD));
            tabParcelas.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
            tabParcelas.getColumnModel().getColumn(0).setPreferredWidth(60);
            tabParcelas.getColumnModel().getColumn(1).setPreferredWidth(120);
            tabParcelas.getColumnModel().getColumn(2).setPreferredWidth(120);
            DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
            dir.setHorizontalAlignment(SwingConstants.RIGHT);
            tabParcelas.getColumnModel().getColumn(2).setCellRenderer(dir);
            JScrollPane sp = new JScrollPane(tabParcelas);
            sp.setPreferredSize(new Dimension(320, 150));
            JPanel pp = new JPanel(new BorderLayout(0, 4));
            pp.setOpaque(false);
            pp.add(sp, BorderLayout.CENTER);
            JLabel dica = new JLabel("Dê dois cliques no vencimento ou no valor para ajustar uma parcela.");
            dica.setForeground(Ui.CINZA);
            JPanel sul = new JPanel(new GridLayout(0, 1));
            sul.setOpaque(false);
            sul.add(lblSoma);
            sul.add(dica);
            pp.add(sul, BorderLayout.SOUTH);
            conteudo.add(Ui.quadro("Parcelas geradas", pp), BorderLayout.CENTER);

            if (iniciais != null && !iniciais.isEmpty()) {
                BigDecimal tot = BigDecimal.ZERO;
                for (Parcelamento.Parcela p : iniciais) tot = tot.add(p.valor);
                txtValor.setText(Fmt.moeda(tot));
                spParcelas.setValue(iniciais.size());
                txtPrimeiro.setText(Fmt.data(iniciais.get(0).vencimento));
                parcelas.lista.addAll(iniciais);
                parcelas.fireTableDataChanged();
                atualizarSoma();
                ultimaChave = chave();
            } else {
                if (t.valor.signum() > 0) txtValor.setText(Fmt.moeda(t.valor));
                Date v = t.vencimento != null ? t.vencimento : mais(new Date(), 30);
                txtPrimeiro.setText(Fmt.data(v));
                gerar();
            }
            Runnable regerar = this::gerar;
            spParcelas.addChangeListener(e -> regerar.run());
            cbIntervalo.addActionListener(e -> regerar.run());
            txtValor.addActionListener(e -> regerar.run());
            txtPrimeiro.addActionListener(e -> regerar.run());
            FocusAdapter fa = new FocusAdapter() {
                @Override public void focusLost(FocusEvent e) { regerar.run(); }
            };
            txtValor.addFocusListener(fa);
            txtPrimeiro.addFocusListener(fa);
        }

        JButton btnOk = Ui.icone(Ui.botaoPrincipal(alteracao ? "Salvar alteração" : "Lançar"), Icones.Tipo.SALVAR);
        JButton btnCancelar = Ui.botao("Cancelar", Icones.Tipo.CANCELAR);
        btnOk.addActionListener(e -> salvar());
        btnCancelar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnOk);
        bts.add(btnCancelar);
        setContentPane(Ui.janela(conteudo, bts));
        getRootPane().setDefaultButton(btnOk);
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::dispose);
        Ui.atalho(getRootPane(), KeyEvent.VK_F7, 0, this::buscarPessoa);
        pack();
        setMinimumSize(new Dimension(640, getHeight()));
        setLocationRelativeTo(pai);
    }

    private static String titulo(Titulo t, boolean alteracao) {
        String o = Titulo.PAGAR.equals(t.tipo) ? "conta a pagar" : "conta a receber";
        return alteracao ? "Alterar " + o + " #" + t.id : "Nova " + o;
    }

    // =====================================================================
    private void buscarPessoa() {
        if (Titulo.RECEBER.equals(tipo)) {
            Cliente c = DialogoBusca.cliente(this, txtPessoa.getText().trim());
            if (c == null) return;
            base.clienteId = c.id;
            nomeCliente = c.nome;
            txtPessoa.setText(c.nome);
            txtCpfCnpj.setText(Fmt.documento(c.cpfCnpj));
            return;
        }
        Fornecedor f = DialogoBusca.fornecedor(this, txtPessoa.getText().trim());
        if (f == null) return;
        txtPessoa.setText(f.nome);
        txtCpfCnpj.setText(Fmt.documento(f.cpfCnpj));
        txtDocumento.requestFocusInWindow();
    }

    /** So refaz as parcelas quando valor, quantidade, 1o vencimento ou intervalo mudaram (preserva ajustes feitos na grade). */
    private String chave() {
        BigDecimal v = Fmt.ler(txtValor.getText());
        return (v == null ? "" : Fmt.duas(v).toPlainString()) + "|" + spParcelas.getValue() + "|" + txtPrimeiro.getText().trim() + "|" + cbIntervalo.getSelectedIndex();
    }

    private String ultimaChave = "";

    private void gerar() {
        if (alteracao) return;
        String k = chave();
        if (k.equals(ultimaChave) && !parcelas.lista.isEmpty()) return;
        ultimaChave = k;
        BigDecimal v = Fmt.ler(txtValor.getText());
        Date d = lerData(txtPrimeiro.getText());
        parcelas.lista.clear();
        if (v != null && v.signum() > 0 && d != null) {
            try {
                parcelas.lista.addAll(Parcelamento.gerar(v, (Integer) spParcelas.getValue(), d, DIAS[cbIntervalo.getSelectedIndex()]));
            } catch (Exception ignorado) { }
            txtValor.setText(Fmt.moeda(Fmt.duas(v)));
            ultimaChave = chave();
        }
        parcelas.fireTableDataChanged();
        atualizarSoma();
    }

    private void atualizarSoma() {
        BigDecimal s = BigDecimal.ZERO;
        for (Parcelamento.Parcela p : parcelas.lista) s = s.add(p.valor);
        BigDecimal v = Fmt.ler(txtValor.getText());
        if (parcelas.lista.isEmpty()) {
            lblSoma.setText("<html><font color='#2E4F7A'>Informe o valor total e o 1º vencimento.</font></html>");
        } else if (v != null && s.compareTo(Fmt.duas(v)) != 0) {
            lblSoma.setText("<html>Soma das parcelas: <b>" + Fmt.reais(s) + "</b> &nbsp; <font color='#BB0000'><b>diferença de "
                    + Fmt.reais(Fmt.duas(v).subtract(s)) + "</b> para o valor total</font></html>");
        } else {
            lblSoma.setText("<html>" + parcelas.lista.size() + " parcela(s) &nbsp; soma <b>" + Fmt.reais(s)
                    + "</b> &nbsp; <font color='#107E3E'>✓ confere com o total</font></html>");
        }
    }

    private void salvar() {
        if (tabParcelas.isEditing()) tabParcelas.getCellEditor().stopCellEditing();
        String pessoa = txtPessoa.getText().trim();
        if (pessoa.isEmpty()) {
            Ui.aviso(this, Titulo.PAGAR.equals(tipo) ? "Informe o fornecedor / favorecido." : "Informe o cliente.");
            txtPessoa.requestFocus();
            return;
        }
        String doc = Fmt.numeros(txtCpfCnpj.getText());
        if (!doc.isEmpty() && doc.length() != 11 && doc.length() != 14) {
            Ui.aviso(this, "CPF / CNPJ inválido (11 ou 14 números) — ou deixe em branco.");
            txtCpfCnpj.requestFocus();
            return;
        }
        String emissaoTxt = txtEmissao.getText().trim();
        Date emissao = emissaoTxt.isEmpty() ? null : lerData(emissaoTxt);
        if (!emissaoTxt.isEmpty() && emissao == null) {
            Ui.aviso(this, "Data de emissão inválida (dd/mm/aaaa).");
            return;
        }
        BigDecimal valor = Fmt.ler(txtValor.getText());
        if (valor == null || valor.signum() <= 0) {
            Ui.aviso(this, "Informe o valor.");
            txtValor.requestFocus();
            return;
        }
        valor = Fmt.duas(valor);
        Object cat = cbCategoria.getEditor().getItem();
        base.pessoa = pessoa;
        base.cpfCnpj = doc;
        if (base.clienteId > 0 && !pessoa.equalsIgnoreCase(nomeCliente)) base.clienteId = 0;
        base.documento = txtDocumento.getText().trim();
        base.emissao = emissao;
        base.descricao = txtDescricao.getText().trim();
        base.categoria = cat == null ? "" : cat.toString().trim();
        base.forma = String.valueOf(cbForma.getSelectedItem());
        base.observacao = txtObs.getText().trim();
        Object pl = cbPlano.getSelectedItem(), cc = cbCentro.getSelectedItem();
        base.planoContaId = pl instanceof GerencialDAO.Conta ? ((GerencialDAO.Conta) pl).id : 0;
        base.centroCustoId = cc instanceof GerencialDAO.Centro ? ((GerencialDAO.Centro) cc).id : 0;
        try {
            if (alteracao) {
                Date venc = lerData(txtPrimeiro.getText());
                if (venc == null) {
                    Ui.aviso(this, "Vencimento inválido (dd/mm/aaaa).");
                    return;
                }
                base.vencimento = venc;
                base.valor = valor;
                dao.alterar(base);
                Ui.sucesso(getOwner(), "Título #" + base.id + " alterado.");
            } else {
                gerarSeVazio();
                if (parcelas.lista.isEmpty()) {
                    Ui.aviso(this, "Informe o 1º vencimento.");
                    return;
                }
                BigDecimal s = BigDecimal.ZERO;
                for (Parcelamento.Parcela p : parcelas.lista) {
                    if (p.valor == null || p.valor.signum() <= 0) {
                        Ui.aviso(this, "A parcela " + p.numero + " está sem valor.");
                        return;
                    }
                    s = s.add(p.valor);
                }
                if (s.compareTo(valor) != 0) {
                    Ui.aviso(this, "A soma das parcelas (" + Fmt.reais(s) + ") não confere com o valor total (" + Fmt.reais(valor) + ").\n"
                            + "Ajuste as parcelas ou altere o total.");
                    return;
                }
                if (base.descricao.isEmpty()) base.descricao = base.categoria;
                List<Parcelamento.Parcela> l = new ArrayList<>(parcelas.lista);
                dao.incluir(base, l, Sessao.login());
                Ui.sucesso(getOwner(), (l.size() == 1 ? "Conta lançada: " : l.size() + " parcelas lançadas: ") + pessoa + " — " + Fmt.reais(valor));
            }
            feito = true;
            dispose();
        } catch (Exception e) {
            Ui.erro(this, "Não foi possível salvar", e);
        }
    }

    private void gerarSeVazio() {
        if (parcelas.lista.isEmpty()) gerar();
    }

    // =====================================================================
    /** Le dd/mm/aaaa (ou ddmmaaaa); null se invalida. */
    static Date lerData(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.matches("\\d{8}")) t = t.substring(0, 2) + "/" + t.substring(2, 4) + "/" + t.substring(4);
        if (t.matches("\\d{1,2}/\\d{1,2}/\\d{2}")) t = t.substring(0, t.lastIndexOf('/') + 1) + "20" + t.substring(t.lastIndexOf('/') + 1);
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            Date d = f.parse(t);
            return t.matches("\\d{1,2}/\\d{1,2}/\\d{4}") ? d : null;
        } catch (Exception e) {
            return null;
        }
    }

    static Date mais(Date d, int dias) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(Titulo.zerar(d));
        c.add(java.util.Calendar.DAY_OF_MONTH, dias);
        return c.getTime();
    }

    private class ModeloParcelas extends AbstractTableModel {
        final List<Parcelamento.Parcela> lista = new ArrayList<>();
        private final String[] col = {"Parcela", "Vencimento", "Valor (R$)"};

        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return col[c]; }
        @Override public boolean isCellEditable(int r, int c) { return c > 0; }

        @Override public Object getValueAt(int r, int c) {
            Parcelamento.Parcela p = lista.get(r);
            if (c == 0) return p.numero + "/" + lista.size();
            if (c == 1) return Fmt.data(p.vencimento);
            return Fmt.moeda(p.valor);
        }

        @Override public void setValueAt(Object v, int r, int c) {
            Parcelamento.Parcela p = lista.get(r);
            if (c == 1) {
                Date d = lerData(String.valueOf(v));
                if (d == null) { Toolkit.getDefaultToolkit().beep(); return; }
                p.vencimento = d;
            } else if (c == 2) {
                BigDecimal b = Fmt.ler(String.valueOf(v));
                if (b == null || b.signum() <= 0) { Toolkit.getDefaultToolkit().beep(); return; }
                p.valor = Fmt.duas(b);
            }
            fireTableRowsUpdated(r, r);
            atualizarSoma();
        }
    }
}
