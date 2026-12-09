package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FI05 - Bancos e caixa: cadastro das contas (caixa da loja, bancos, poupanca, cartao), saldo atual, lancamentos
 * manuais, transferencia entre contas e o EXTRATO de cada conta - toda baixa (pagamento / recebimento) feita
 * informando o banco entra no extrato e no saldo.
 */
public class TelaBancos extends JPanel {

    static final String[] TIPOS = {"CAIXA", "BANCO", "POUPANCA", "CARTAO", "OUTROS"};
    private final BancoDAO dao = new BancoDAO();
    private final DefaultTableModel mContas = Ui.modelo("Conta", "Tipo", "Saldo atual");
    private final JTable tContas = Ui.tabela(mContas, new int[]{220, 70, 100}, 2);
    private final List<BancoDAO.ContaBanco> contas = new ArrayList<>();
    private final JCheckBox chkInativas = new JCheckBox("Mostrar inativas");

    private BancoDAO.ContaBanco atual = new BancoDAO.ContaBanco();
    private final JLabel lblCab = new JLabel("(nova)");
    private final JTextField txtNome = new JTextField(16);
    private final JComboBox<String> cbTipo = new JComboBox<>(TIPOS);
    private final JTextField txtBanco = new JTextField(10);
    private final JTextField txtAgencia = new JTextField(6);
    private final JTextField txtNumero = new JTextField(10);
    private final JTextField txtSaldoIni = new JTextField(9);
    private final JTextField txtDataSaldo = new JTextField(8);
    private final JTextField txtObs = new JTextField(16);
    private final JCheckBox chkPadrao = new JCheckBox("Conta padrão nas baixas");
    private final JCheckBox chkAtivo = new JCheckBox("Ativa", true);
    private final JLabel lblSaldo = new JLabel(" ");

    private final Periodo periodo = new Periodo(0);
    private final DefaultTableModel mExt = Ui.modelo("Data", "Histórico", "Documento", "Origem", "Entrada", "Saída", "Saldo");
    private final JTable tExt = Ui.tabela(mExt, new int[]{92, 290, 85, 80, 90, 90, 100}, 4, 5, 6);
    private final List<BancoDAO.LinhaExtrato> extrato = new ArrayList<>();
    private BigDecimal saldoAnterior = BigDecimal.ZERO;
    private final JLabel lblExt = new JLabel(" ");
    private final JLabel lblTitExt = new JLabel("Extrato");

    public TelaBancos() {
        super(new BorderLayout(0, 0));
        tContas.setAutoCreateRowSorter(false);
        tContas.setRowSorter(null);
        tExt.setAutoCreateRowSorter(false);
        tExt.setRowSorter(null);
        tContas.getSelectionModel().addListSelectionListener(e -> {
            int i = Ui.linha(tContas);
            if (!e.getValueIsAdjusting() && i >= 0 && i < contas.size()) {
                editar(contas.get(i));
                consultarExtrato();
            }
        });
        tContas.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                int i = t.convertRowIndexToModel(row);
                setHorizontalAlignment(col == 2 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (i < contas.size()) {
                    BancoDAO.ContaBanco c = contas.get(i);
                    setFont(getFont().deriveFont(col == 2 || c.padrao ? Font.BOLD : Font.PLAIN));
                    if (!s) setForeground(!c.ativo ? Ui.CINZA : col == 2 && c.saldoAtual.signum() < 0 ? Ui.VERMELHO : TemaPadrao.TEXTO);
                }
                return this;
            }
        });
        tExt.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                setHorizontalAlignment(col >= 4 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                int i = row - 1;   // linha 0 = saldo anterior
                boolean saldo = row == 0;
                setFont(getFont().deriveFont(saldo || col == 6 ? Font.BOLD : Font.PLAIN));
                if (!s) {
                    Color c = TemaPadrao.TEXTO;
                    if (col == 4) c = Ui.VERDE;
                    if (col == 5) c = Ui.VERMELHO;
                    if (col == 6 && v != null && String.valueOf(v).startsWith("-")) c = Ui.VERMELHO;
                    if (saldo && col < 4) c = Ui.CINZA;
                    if (!saldo && i < extrato.size() && extrato.get(i).movId > 0 && col == 3) c = Ui.AZUL;
                    setForeground(c);
                    setBackground(saldo ? TemaPadrao.BARRA : t.getBackground());
                }
                return this;
            }
        });

        JPanel listaC = new JPanel(new BorderLayout(0, 4));
        listaC.setOpaque(false);
        JScrollPane spC = new JScrollPane(tContas);
        spC.setPreferredSize(new Dimension(420, 170));
        listaC.add(spC, BorderLayout.CENTER);
        chkInativas.setOpaque(false);
        chkInativas.addActionListener(e -> consultar());
        listaC.add(chkInativas, BorderLayout.SOUTH);

        txtNome.setFont(txtNome.getFont().deriveFont(Font.BOLD));
        txtBanco.putClientProperty("JTextField.placeholderText", "ex.: 001 Banco do Brasil");
        Ui.Form f = new Ui.Form();
        f.secao("Conta");
        f.campo("Nome:", txtNome, 3, 1).linha();
        f.campo("Tipo:", cbTipo, 1, 0).campo("Banco:", txtBanco, 1, 1).linha();
        f.campo("Agência:", txtAgencia, 1, 0).campo("Conta nº:", txtNumero, 1, 1).linha();
        f.secao("Saldo");
        f.campo("Saldo inicial:", txtSaldoIni, 1, 0).campo("em:", txtDataSaldo, 1, 0).linha();
        f.campo("Saldo atual:", lblSaldo, 3, 1).linha();
        f.secao("Outros");
        f.campo("Observação:", txtObs, 3, 1).linha();
        f.campo("", chkPadrao, 1, 0).campo("", chkAtivo, 1, 0).linha();
        chkPadrao.setOpaque(false);
        chkAtivo.setOpaque(false);
        JPanel esqTopo = new JPanel(new BorderLayout(0, 6));
        esqTopo.add(Ui.quadro("Contas (bancos e caixa)", listaC), BorderLayout.NORTH);
        esqTopo.add(Ui.cabecalhoObjeto("Conta", lblCab, null), BorderLayout.CENTER);
        JPanel esq = new JPanel(new BorderLayout(0, 4));
        esq.add(esqTopo, BorderLayout.NORTH);
        esq.add(f, BorderLayout.CENTER);
        JLabel dica = new JLabel("<html><small>Saldo atual = saldo inicial + recebimentos − pagamentos baixados nesta conta (FI01 / FI02 / FI04) "
                + "+ créditos − débitos manuais, a partir da data do saldo inicial.</small></html>");
        dica.setForeground(Ui.CINZA);
        esq.add(dica, BorderLayout.SOUTH);
        esq.setMinimumSize(new Dimension(380, 200));

        lblTitExt.setFont(lblTitExt.getFont().deriveFont(Font.BOLD, 14f));
        JPanel dirTopo = new JPanel(new BorderLayout(0, 2));
        dirTopo.add(periodo.criterios(this::consultarExtrato), BorderLayout.CENTER);
        lblTitExt.setBorder(new EmptyBorder(2, 10, 2, 0));
        dirTopo.add(lblTitExt, BorderLayout.SOUTH);
        JPanel dir = new JPanel(new BorderLayout(0, 4));
        dir.add(dirTopo, BorderLayout.NORTH);
        JScrollPane spExt = new JScrollPane(tExt);
        spExt.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(0, 8, 0, 8), spExt.getBorder()));
        dir.add(spExt, BorderLayout.CENTER);
        lblExt.setBorder(new EmptyBorder(4, 10, 4, 10));
        dir.add(lblExt, BorderLayout.SOUTH);

        JToolBar barra = Ui.barraAplicacao();
        barra.add(Ui.botaoBarra("Nova conta  F7", Icones.Tipo.NOVO, this::novo));
        JButton btnSalvar = Ui.icone(Ui.botaoPrincipal("Salvar  F8"), Icones.Tipo.SALVAR);
        btnSalvar.setFocusable(false);
        btnSalvar.addActionListener(e -> salvar());
        barra.add(btnSalvar);
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Crédito (entrada)", Icones.Tipo.CONFIRMAR, () -> lancamento("C")));
        barra.add(Ui.botaoBarra("Débito (saída)", Icones.Tipo.CANCELAR, () -> lancamento("D")));
        barra.add(Ui.botaoBarra("Transferência", Icones.Tipo.TRANSACAO, this::transferencia));
        barra.add(Ui.botaoBarra("Estornar lançamento", Icones.Tipo.ERRO, this::estornar));
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Extrato (PDF)", Icones.Tipo.PDF, this::pdf));
        barra.add(Box.createHorizontalGlue());
        barra.add(Ui.botaoBarra("Atualizar", Icones.Tipo.ATUALIZAR, this::consultar));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        split.setResizeWeight(0.3);
        split.setDividerLocation(500);
        split.setBorder(new EmptyBorder(6, 6, 6, 0));
        add(barra, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        Ui.atalho(this, KeyEvent.VK_F7, 0, this::novo);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::salvar);
        novo();
        consultar();
    }

    private void consultar() {
        boolean ativas = !chkInativas.isSelected();
        int sel = atual.id;
        Ui.segundoPlano(this, () -> dao.contas(ativas), l -> mostrarContas(l, sel), "Bancos e caixa");
    }

    void mostrarContas(List<BancoDAO.ContaBanco> l, int selecionar) {
        contas.clear();
        contas.addAll(l);
        mContas.setRowCount(0);
        BigDecimal total = BigDecimal.ZERO;
        for (BancoDAO.ContaBanco c : l) {
            mContas.addRow(new Object[]{c.toString() + (c.padrao ? "  ★" : ""), c.tipo, Fmt.moeda(c.saldoAtual)});
            if (c.ativo) total = total.add(c.saldoAtual);
        }
        mContas.addRow(new Object[]{"SALDO TOTAL", "", Fmt.moeda(total)});
        int alvo = -1;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == selecionar && selecionar > 0) alvo = i;
        if (alvo < 0 && !l.isEmpty() && selecionar == 0) alvo = 0;
        if (alvo >= 0) tContas.setRowSelectionInterval(alvo, alvo);
    }

    private void novo() {
        tContas.clearSelection();
        editar(new BancoDAO.ContaBanco());
        extrato.clear();
        mExt.setRowCount(0);
        lblTitExt.setText("Extrato");
        lblExt.setText(" ");
        txtNome.requestFocusInWindow();
    }

    void editar(BancoDAO.ContaBanco c) {
        atual = c;
        lblCab.setText(c.id == 0 ? "(nova)" : c.nome);
        txtNome.setText(c.nome);
        cbTipo.setSelectedItem(c.tipo);
        txtBanco.setText(c.banco);
        txtAgencia.setText(c.agencia);
        txtNumero.setText(c.numero);
        txtSaldoIni.setText(Fmt.moeda(c.saldoInicial));
        txtDataSaldo.setText(Fmt.data(c.dataSaldo == null ? Titulo.hoje() : c.dataSaldo));
        txtObs.setText(c.observacao);
        chkPadrao.setSelected(c.padrao);
        chkAtivo.setSelected(c.ativo);
        lblSaldo.setText(c.id == 0 ? " " : "<html><b><font color='" + (c.saldoAtual.signum() < 0 ? "#BB0000" : "#107E3E") + "'>" + Fmt.reais(c.saldoAtual) + "</font></b></html>");
    }

    private void salvar() {
        BancoDAO.ContaBanco c = new BancoDAO.ContaBanco();
        c.id = atual.id;
        c.nome = txtNome.getText().trim().toUpperCase();
        c.tipo = String.valueOf(cbTipo.getSelectedItem());
        c.banco = txtBanco.getText().trim();
        c.agencia = txtAgencia.getText().trim();
        c.numero = txtNumero.getText().trim();
        c.saldoInicial = Fmt.lerOuZero(txtSaldoIni.getText());
        c.dataSaldo = DialogoTitulo.lerData(txtDataSaldo.getText());
        c.observacao = txtObs.getText().trim();
        c.padrao = chkPadrao.isSelected();
        c.ativo = chkAtivo.isSelected();
        if (c.nome.isEmpty()) { Ui.aviso(this, "Informe o nome da conta."); return; }
        if (c.dataSaldo == null) { Ui.aviso(this, "Data do saldo inicial inválida (dd/mm/aaaa)."); return; }
        try {
            dao.salvar(c);
            atual = c;
            Ui.sucesso(this, "Conta " + c.nome + " gravada.");
            consultar();
        } catch (Exception e) {
            Ui.erro(this, "Salvar conta", e);
        }
    }

    private boolean exigeConta() {
        if (atual.id == 0) { Ui.aviso(this, "Selecione uma conta na lista."); return false; }
        return true;
    }

    private void lancamento(String tipo) {
        if (!exigeConta()) return;
        JTextField data = new JTextField(Fmt.data(Titulo.hoje()), 8), valor = new JTextField(9), hist = new JTextField(28), doc = new JTextField(10);
        hist.setText(tipo.equals("C") ? "DEPÓSITO" : "TARIFA BANCÁRIA");
        Ui.Form f = new Ui.Form();
        f.secao((tipo.equals("C") ? "Crédito (entrada) em " : "Débito (saída) de ") + atual.nome);
        f.campo("Data:", data, 1, 0).campo("Valor:", valor, 1, 0).linha();
        f.campo("Histórico:", hist, 3, 1).linha();
        f.campo("Documento:", doc, 1, 0).linha();
        while (true) {
            if (JOptionPane.showConfirmDialog(this, f, tipo.equals("C") ? "Lançar crédito" : "Lançar débito", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                    != JOptionPane.OK_OPTION) return;
            Date d = DialogoTitulo.lerData(data.getText());
            BigDecimal v = Fmt.lerOuZero(valor.getText());
            if (d == null || v.signum() <= 0 || hist.getText().trim().isEmpty()) {
                Ui.aviso(this, "Informe data, valor maior que zero e o histórico.");
                continue;
            }
            try {
                dao.lancar(atual.id, d, tipo, v, hist.getText().trim().toUpperCase(), doc.getText().trim(), Sessao.login());
                Ui.sucesso(this, (tipo.equals("C") ? "Crédito" : "Débito") + " de " + Fmt.reais(v) + " lançado em " + atual.nome + ".");
                consultar();
                consultarExtrato();
            } catch (Exception e) {
                Ui.erro(this, "Lançamento", e);
            }
            return;
        }
    }

    private void transferencia() {
        if (!exigeConta()) return;
        JComboBox<BancoDAO.ContaBanco> cbPara = new JComboBox<>();
        for (BancoDAO.ContaBanco c : contas) if (c.id != atual.id && c.ativo) cbPara.addItem(c);
        if (cbPara.getItemCount() == 0) { Ui.aviso(this, "Cadastre outra conta para transferir."); return; }
        JTextField data = new JTextField(Fmt.data(Titulo.hoje()), 8), valor = new JTextField(9), hist = new JTextField(28);
        hist.setText("TRANSFERÊNCIA");
        Ui.Form f = new Ui.Form();
        f.secao("Transferir de " + atual.nome);
        f.campo("Para:", cbPara, 3, 1).linha();
        f.campo("Data:", data, 1, 0).campo("Valor:", valor, 1, 0).linha();
        f.campo("Histórico:", hist, 3, 1).linha();
        while (true) {
            if (JOptionPane.showConfirmDialog(this, f, "Transferência entre contas", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            Date d = DialogoTitulo.lerData(data.getText());
            BigDecimal v = Fmt.lerOuZero(valor.getText());
            if (d == null || v.signum() <= 0) { Ui.aviso(this, "Informe data e valor maior que zero."); continue; }
            BancoDAO.ContaBanco para = (BancoDAO.ContaBanco) cbPara.getSelectedItem();
            try {
                dao.transferir(atual.id, para.id, d, v, hist.getText().trim().toUpperCase(), Sessao.login());
                Ui.sucesso(this, "Transferido " + Fmt.reais(v) + " de " + atual.nome + " para " + para.nome + ".");
                consultar();
                consultarExtrato();
            } catch (Exception e) {
                Ui.erro(this, "Transferência", e);
            }
            return;
        }
    }

    private void estornar() {
        int r = Ui.linha(tExt) - 1;
        if (r < 0 || r >= extrato.size()) { Ui.aviso(this, "Selecione no extrato o lançamento manual a estornar."); return; }
        BancoDAO.LinhaExtrato l = extrato.get(r);
        if (l.movId <= 0) {
            Ui.aviso(this, "Só lançamentos manuais e transferências podem ser estornados aqui.\nPara pagamentos e recebimentos, estorne a baixa no título (FI01 / FI02).");
            return;
        }
        if (!Ui.confirma(this, "Estornar o lançamento \"" + l.historico + "\" de " + Fmt.reais(l.entrada.add(l.saida)) + "?\n(transferência: estorna os dois lados)")) return;
        try {
            dao.estornarLancamento(l.movId);
            Ui.sucesso(this, "Lançamento estornado.");
            consultar();
            consultarExtrato();
        } catch (Exception e) {
            Ui.erro(this, "Estornar", e);
        }
    }

    private void consultarExtrato() {
        if (atual.id == 0 || !periodo.valido(this)) return;
        int id = atual.id;
        Date de = periodo.de(), ate = periodo.ate();
        Ui.segundoPlano(this, () -> dao.extrato(id, de, ate), r -> {
            @SuppressWarnings("unchecked") List<BancoDAO.LinhaExtrato> l = (List<BancoDAO.LinhaExtrato>) r[1];
            mostrarExtrato((BigDecimal) r[0], l);
        }, "Extrato");
    }

    void mostrarExtrato(BigDecimal anterior, List<BancoDAO.LinhaExtrato> l) {
        saldoAnterior = anterior;
        extrato.clear();
        extrato.addAll(l);
        mExt.setRowCount(0);
        mExt.addRow(new Object[]{"", "SALDO ANTERIOR", "", "", "", "", Fmt.moeda(anterior)});
        BigDecimal ent = BigDecimal.ZERO, sai = BigDecimal.ZERO, saldo = anterior;
        for (BancoDAO.LinhaExtrato x : l) {
            mExt.addRow(new Object[]{Fmt.data(x.data), x.historico, x.documento, x.origem, x.entrada.signum() == 0 ? "" : Fmt.moeda(x.entrada),
                    x.saida.signum() == 0 ? "" : Fmt.moeda(x.saida), Fmt.moeda(x.saldo)});
            ent = ent.add(x.entrada);
            sai = sai.add(x.saida);
            saldo = x.saldo;
        }
        lblTitExt.setText("Extrato  -  " + atual.nome + "   (" + periodo.texto() + ")");
        lblExt.setText("<html>saldo anterior <b>" + Fmt.reais(anterior) + "</b> &nbsp;|&nbsp; <font color='#107E3E'>entradas <b>" + Fmt.reais(ent)
                + "</b></font> &nbsp;|&nbsp; <font color='#BB0000'>saídas <b>" + Fmt.reais(sai) + "</b></font> &nbsp;|&nbsp; saldo final <b>" + Fmt.reais(saldo)
                + "</b> &nbsp;<font color='#2E4F7A'>(" + l.size() + " lançamento(s); origem em azul = manual, pode estornar)</font></html>");
    }

    private void pdf() {
        if (atual.id == 0) { Ui.aviso(this, "Selecione uma conta."); return; }
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"", "SALDO ANTERIOR", "", "", "", "", Fmt.moeda(saldoAnterior)});
        BigDecimal ent = BigDecimal.ZERO, sai = BigDecimal.ZERO, saldo = saldoAnterior;
        for (BancoDAO.LinhaExtrato x : extrato) {
            l.add(new String[]{Fmt.data(x.data), x.historico, x.documento, x.origem, x.entrada.signum() == 0 ? "" : Fmt.moeda(x.entrada),
                    x.saida.signum() == 0 ? "" : Fmt.moeda(x.saida), Fmt.moeda(x.saldo)});
            ent = ent.add(x.entrada);
            sai = sai.add(x.saida);
            saldo = x.saldo;
        }
        l.add(new String[]{"**TOTAIS", "", "", "", Fmt.moeda(ent), Fmt.moeda(sai), Fmt.moeda(saldo)});
        Map<String, String> ind = new LinkedHashMap<>();
        ind.put("Saldo anterior", Fmt.reais(saldoAnterior));
        ind.put("Entradas", Fmt.reais(ent));
        ind.put("Saídas", Fmt.reais(sai));
        ind.put("Saldo final", Fmt.reais(saldo));
        String conta = atual.toString(), per = periodo.texto();
        Ui.segundoPlano(this, () -> Relatorios.generico("Extrato - " + conta, "Período: " + per, "extrato_conta", ind, null,
                new String[]{"Data", "Histórico", "Documento", "Origem", "Entrada", "Saída", "Saldo"},
                new float[]{9, 33, 11, 11, 12, 12, 12}, l, new int[]{4, 5, 6},
                "Entradas = recebimentos baixados nesta conta + créditos manuais. Saídas = pagamentos baixados nesta conta + débitos manuais."),
                (File f) -> TelaPreVendas.abrirArquivo(this, f), "Erro ao gerar o PDF");
    }
}
