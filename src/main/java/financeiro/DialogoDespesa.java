package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Confere e lanca o documento lido (cupom NFC-e, DANFE em PDF, XML) ou digitado:
 * fornecedor, itens (viram BENS DE CONSUMO - cadastro BC01, separado dos produtos de venda) e pagamento (pago no caixa ou a pagar).
 */
public class DialogoDespesa extends JDialog {

    private static final String[] MODELOS = {"65 - NFC-e (cupom fiscal)", "55 - NF-e", "57 - CT-e (frete)", "NFS-e (serviço)",
            "Boleto / conta / fatura", "Recibo / outro documento"};
    private static final String[] COD_MODELO = {"65", "55", "57", DocumentoCompra.NFSE, DocumentoCompra.BOLETO, ""};

    private static int indiceModelo(String m) {
        for (int i = 0; i < COD_MODELO.length; i++) if (COD_MODELO[i].equals(m)) return i;
        return 5;
    }
    private final DocumentoCompra d;
    private final DespesaDAO dao = new DespesaDAO();
    private boolean feito;

    private final JComboBox<String> cbModelo = new JComboBox<>(MODELOS);
    private final JTextField txtNumero = new JTextField(8);
    private final JTextField txtSerie = new JTextField(4);
    private final JTextField txtEmissao = new JTextField(9);
    private final JTextField txtChave = new JTextField(36);
    private final JTextField txtDoc = new JTextField(16);
    private final JTextField txtNome = new JTextField(34);
    private final JLabel lblFornecedor = new JLabel(" ");
    private final JLabel lblDestino = new JLabel(" ");
    private final JLabel lblAvisos = new JLabel(" ");

    private final Itens itens = new Itens();
    private final JTable tabela = new JTable(itens);

    private final JCheckBox chkCadastrar = new JCheckBox("Cadastrar os itens novos como BENS DE CONSUMO (BC01 - não são produtos de venda)", true);
    private final JCheckBox chkEstoque = new JCheckBox("Somar no saldo dos bens de consumo", true);
    private final JComboBox<String> cbCategoria = new JComboBox<>();
    private final JRadioButton rbPago = new JRadioButton("Já pago - lançar no caixa como PAGO", true);
    private final JRadioButton rbAPagar = new JRadioButton("A pagar - gerar contas a pagar");
    private final JTextField txtDataPag = new JTextField(9);
    private final JComboBox<String> cbForma = new JComboBox<>(Titulo.FORMAS);
    private final JComboBox<BancoDAO.ContaBanco> cbConta = ContasBanco.combo();
    private final JSpinner spParcelas = new JSpinner(new SpinnerNumberModel(1, 1, 60, 1));
    private final JTextField txtVenc = new JTextField(9);
    private final JLabel lblParcelas = new JLabel(" ");
    private final JTextField txtTotal = new JTextField(10);
    private final JLabel lblSoma = new JLabel(" ");
    private final JTextField txtObs = new JTextField(30);

    public static boolean abrir(Component pai, DocumentoCompra d) {
        DialogoDespesa x = new DialogoDespesa(pai, d);
        x.setVisible(true);
        return x.feito;
    }

    private DialogoDespesa(Component pai, DocumentoCompra d) {
        super(SwingUtilities.getWindowAncestor(pai), "Lançar documento - despesa / bens de consumo"
                + (d.arquivo.isEmpty() ? "" : " - " + d.arquivo), ModalityType.APPLICATION_MODAL);
        this.d = d;

        // ---------- documento
        cbModelo.setSelectedIndex(d.origem.equals(DocumentoCompra.MANUAL) && d.modelo.isEmpty() ? 5 : indiceModelo(d.modelo));
        txtNumero.setText(d.numero > 0 ? String.valueOf(d.numero) : "");
        txtSerie.setText(d.serie > 0 ? String.valueOf(d.serie) : "");
        txtEmissao.setText(d.emissao == null ? Fmt.data(new Date()) : Fmt.data(d.emissao));
        txtChave.setText(d.chave.replaceAll("(.{4})", "$1 ").trim());
        txtChave.putClientProperty("JTextField.placeholderText", "44 números (Enter preenche fornecedor, número e data)");
        txtChave.addActionListener(e -> aplicarChave());
        txtChave.setFont(new Font(Font.MONOSPACED, Font.PLAIN, txtChave.getFont().getSize()));
        JButton btnChave = Ui.botao("Aplicar", Icones.Tipo.EXECUTAR);
        btnChave.addActionListener(e -> aplicarChave());
        JPanel chave = new JPanel(new BorderLayout(4, 0));
        chave.setOpaque(false);
        chave.add(txtChave, BorderLayout.CENTER);
        chave.add(btnChave, BorderLayout.EAST);

        txtDoc.setText(Fmt.documento(d.emitente.cpfCnpj));
        txtNome.setText(d.emitente.nome);
        txtNome.setFont(txtNome.getFont().deriveFont(Font.BOLD));
        JButton btnReceita = Ui.botao("Receita", Icones.Tipo.BUSCAR);
        btnReceita.setToolTipText("Busca a razão social e o endereço do CNPJ na Receita Federal");
        btnReceita.addActionListener(e -> receita(true));
        txtDoc.addActionListener(e -> fornecedorPeloDocumento(true));
        JPanel doc = new JPanel(new BorderLayout(4, 0));
        doc.setOpaque(false);
        doc.add(txtDoc, BorderLayout.CENTER);
        doc.add(btnReceita, BorderLayout.EAST);

        Ui.Form f = new Ui.Form();
        f.secao("Documento");
        f.campo("Tipo:", cbModelo, 1, 0).campo("Número:", txtNumero, 1, 0).campo("Série:", txtSerie, 1, 0).campo("Emissão:", txtEmissao, 1, 0).linha();
        f.campo("Chave de acesso:", chave, 7, 1).linha();
        f.secao("Fornecedor (emitente)");
        JButton btnForn = Ui.botao("Buscar  F6", Icones.Tipo.BUSCAR);
        btnForn.setToolTipText("Buscar no cadastro de fornecedores por código, CNPJ, nome, parte do nome ou apelido");
        btnForn.addActionListener(e -> buscarFornecedor());
        JPanel nome = new JPanel(new BorderLayout(4, 0));
        nome.setOpaque(false);
        nome.add(txtNome, BorderLayout.CENTER);
        nome.add(btnForn, BorderLayout.EAST);
        f.campo("CPF / CNPJ:", doc, 1, 0).campo("Razão social:", nome, 5, 1).linha();
        f.campo("", lblFornecedor, 7, 1).linha();
        f.campo("Emitida para:", lblDestino, 7, 1).linha();
        lblFornecedor.setForeground(Ui.CINZA);

        // ---------- itens
        tabela.setRowHeight(24);
        tabela.setFillsViewportHeight(true);
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.getTableHeader().setFont(tabela.getTableHeader().getFont().deriveFont(Font.BOLD));
        tabela.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] larg = {48, 105, 280, 75, 40, 65, 80, 85, 250, 95};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean fo, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, fo, row, col);
                setHorizontalAlignment(col >= 5 && col <= 7 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (!s && row < d.itens.size()) {
                    DocumentoCompra.Item it = d.itens.get(row);
                    Color c = it.lancar ? TemaPadrao.TEXTO : Ui.CINZA;
                    if (col == 8 && it.bemId == 0) c = Ui.LARANJA;
                    if (col == 9) c = it.bemId == 0 ? Ui.LARANJA : Ui.VERDE;
                    setForeground(c);
                    setBackground(itens.isCellEditable(row, col) && col != 0 ? new Color(0xFF, 0xFB, 0xE6) : t.getBackground());
                }
                return this;
            }
        };
        tabela.setDefaultRenderer(Object.class, r);
        JScrollPane sp = new JScrollPane(tabela);
        sp.setPreferredSize(new Dimension(1100, 200));
        JToolBar bi = Ui.barraAplicacao();
        bi.add(Ui.botaoBarra("Incluir item", Icones.Tipo.NOVO, this::incluirItem));
        bi.add(Ui.botaoBarra("Remover item", Icones.Tipo.CANCELAR, this::removerItem));
        bi.add(Ui.botaoBarra("Escolher bem de consumo  F7", Icones.Tipo.BUSCAR, this::escolherProduto));
        bi.add(Ui.botaoBarra("Cadastrar como novo (desvincular)", Icones.Tipo.NOVO, this::desvincular));
        bi.addSeparator();
        bi.add(Ui.botaoBarra("Um item só com o valor total", Icones.Tipo.TRANSACAO, this::itemUnico));
        JPanel pItens = new JPanel(new BorderLayout(0, 2));
        pItens.setOpaque(false);
        pItens.add(bi, BorderLayout.NORTH);
        pItens.add(sp, BorderLayout.CENTER);
        lblSoma.setBorder(new EmptyBorder(2, 4, 0, 0));
        pItens.add(lblSoma, BorderLayout.SOUTH);

        // ---------- lancamento
        cbCategoria.setEditable(true);
        try {
            for (String c : new FinanceiroDAO().categorias(Titulo.PAGAR)) cbCategoria.addItem(c);
        } catch (Exception ignorado) { }
        cbCategoria.setSelectedItem(categoriaSugerida(d));
        txtObs.setText(d.observacao.length() > 250 ? d.observacao.substring(0, 250) : d.observacao);
        ButtonGroup g = new ButtonGroup();
        g.add(rbPago);
        g.add(rbAPagar);
        for (AbstractButton b : new AbstractButton[]{rbPago, rbAPagar, chkCadastrar, chkEstoque}) b.setOpaque(false);
        rbPago.setFont(rbPago.getFont().deriveFont(Font.BOLD));
        rbAPagar.setFont(rbAPagar.getFont().deriveFont(Font.BOLD));
        txtDataPag.setText(txtEmissao.getText());
        cbForma.setSelectedItem(d.formaPagamento.isEmpty() ? "DINHEIRO" : d.formaPagamento);
        boolean temDup = !d.duplicatas.isEmpty();
        if (temDup || d.vencimento != null || "BOLETO".equals(d.formaPagamento) || "CREDIARIO".equals(d.formaPagamento)) rbAPagar.setSelected(true);
        spParcelas.setValue(Math.max(1, d.duplicatas.size()));
        txtVenc.setText(d.vencimento != null && !temDup ? Fmt.data(d.vencimento) : temDup && d.duplicatas.get(0).vencimento != null ? Fmt.data(d.duplicatas.get(0).vencimento)
                : Fmt.data(DialogoTitulo.mais(d.emissao == null ? new Date() : d.emissao, 30)));
        txtTotal.setText(Fmt.moeda(d.valorTotal));
        txtTotal.setFont(txtTotal.getFont().deriveFont(Font.BOLD));
        txtTotal.setHorizontalAlignment(SwingConstants.RIGHT);
        Runnable rp = this::atualizar;
        rbPago.addActionListener(e -> rp.run());
        rbAPagar.addActionListener(e -> rp.run());
        spParcelas.addChangeListener(e -> rp.run());
        txtVenc.addActionListener(e -> rp.run());
        txtTotal.addActionListener(e -> rp.run());
        txtTotal.addFocusListener(new java.awt.event.FocusAdapter() { @Override public void focusLost(java.awt.event.FocusEvent e) { rp.run(); } });
        txtVenc.addFocusListener(new java.awt.event.FocusAdapter() { @Override public void focusLost(java.awt.event.FocusEvent e) { rp.run(); } });

        Ui.Form l = new Ui.Form();
        l.secao("Bens de consumo (itens)");
        JPanel op = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        op.setOpaque(false);
        op.add(chkCadastrar);
        op.add(chkEstoque);
        l.campo("", op, 5, 1).linha();
        l.campo("Categoria:", cbCategoria, 1, 1).campo("Valor total (R$):", txtTotal, 1, 0).campo("Obs.:", txtObs, 1, 1).linha();
        l.secao("Pagamento");
        JPanel pg1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pg1.setOpaque(false);
        pg1.add(rbPago);
        pg1.add(Ui.rotulo("  em"));
        pg1.add(txtDataPag);
        pg1.add(Ui.rotulo("forma"));
        pg1.add(cbForma);
        pg1.add(Ui.rotulo("conta"));
        pg1.add(cbConta);
        JPanel pg2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pg2.setOpaque(false);
        pg2.add(rbAPagar);
        pg2.add(Ui.rotulo("  parcelas"));
        ((JSpinner.DefaultEditor) spParcelas.getEditor()).getTextField().setColumns(2);
        pg2.add(spParcelas);
        pg2.add(Ui.rotulo("1º vencimento"));
        pg2.add(txtVenc);
        pg2.add(lblParcelas);
        l.campo("", pg1, 5, 1).linha();
        l.campo("", pg2, 5, 1).linha();

        JPanel norte = new JPanel(new BorderLayout(0, 6));
        norte.add(f, BorderLayout.CENTER);
        lblAvisos.setBorder(new EmptyBorder(0, 4, 0, 4));
        norte.add(lblAvisos, BorderLayout.SOUTH);
        JPanel conteudo = new JPanel(new BorderLayout(0, 6));
        conteudo.add(norte, BorderLayout.NORTH);
        conteudo.add(Ui.quadro("Itens do documento", pItens), BorderLayout.CENTER);
        conteudo.add(l, BorderLayout.SOUTH);

        JButton btnOk = Ui.icone(Ui.botaoPrincipal("Lançar despesa"), Icones.Tipo.CONFIRMAR);
        JButton btnCancelar = Ui.botao("Cancelar", Icones.Tipo.CANCELAR);
        btnOk.addActionListener(e -> lancar());
        btnCancelar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnOk);
        bts.add(btnCancelar);
        setContentPane(Ui.janela(conteudo, bts));
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::dispose);
        Ui.atalho(getRootPane(), KeyEvent.VK_F7, 0, this::escolherProduto);
        Ui.atalho(getRootPane(), KeyEvent.VK_F6, 0, this::buscarFornecedor);
        mostrarAvisos();
        destino();
        atualizar();
        pack();
        Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(Math.max(getWidth(), 1180), tela.width - 30), Math.min(getHeight(), tela.height - 30));
        setLocationRelativeTo(pai);
        SwingUtilities.invokeLater(this::carregarDados);
    }

    // =====================================================================
    /** Em segundo plano: ja lancado? fornecedor cadastrado? produtos do sistema; Receita (se o nome nao veio). */
    private void carregarDados() {
        Ui.segundoPlano(this, () -> {
            String ja = dao.jaLancado(d.chave);
            dao.sugerirBens(d);
            return ja;
        }, ja -> {
            itens.fireTableDataChanged();
            atualizar();
            if (ja != null) Ui.aviso(this, "Atenção: este documento " + ja + ".\nNão lance de novo.");
            fornecedorPeloDocumento(false);
        }, e -> fornecedorPeloDocumento(false));
    }

    /** Categoria pelo tipo do documento (o usuario pode trocar). */
    private static String categoriaSugerida(DocumentoCompra d) {
        String t = d.tipoTexto == null ? "" : d.tipoTexto;
        if (t.startsWith("Conta de energia") || t.startsWith("Conta de água") || t.startsWith("Telefone")) return "Energia / água / telefone";
        if (t.startsWith("Aluguel")) return "Aluguel";
        if (DocumentoCompra.NFSE.equals(d.modelo) || "57".equals(d.modelo)) return "Serviços de terceiros";
        if (d.itens.isEmpty() && !d.modelo.equals("55") && !d.modelo.equals("65")) return "Outras despesas";
        return "Material de uso e consumo";
    }

    private void buscarFornecedor() {
        String t = txtNome.getText().trim().isEmpty() ? Fmt.numeros(txtDoc.getText()) : txtNome.getText().trim();
        DialogoBusca.Fornecedor fo = DialogoBusca.fornecedor(this, t.length() > 30 ? t.substring(0, 30) : t);
        if (fo == null) return;
        txtNome.setText(fo.nome);
        txtDoc.setText(Fmt.documento(fo.cpfCnpj));
        d.emitente.cpfCnpj = fo.cpfCnpj;
        d.emitente.nome = fo.nome;
        lblFornecedor.setText("<html><font color='#107E3E'>✓ Fornecedor do cadastro (FN01 código " + fo.id + ")</font></html>");
    }

    private void fornecedorPeloDocumento(boolean consultarReceita) {
        String cnpj = Fmt.numeros(txtDoc.getText());
        if (cnpj.isEmpty()) {
            lblFornecedor.setText("Sem CPF/CNPJ: o fornecedor será cadastrado pelo nome.");
            return;
        }
        Ui.segundoPlano(this, () -> new FornecedorDAO().porDocumento(cnpj), fo -> {
            if (fo != null) {
                if (txtNome.getText().trim().isEmpty() || !DocumentoCompra.XML.equals(d.origem)) txtNome.setText(fo.nome);
                lblFornecedor.setText("<html><font color='#107E3E'>✓ Fornecedor já cadastrado (FN01 código " + fo.id + ")</font>"
                        + (fo.municipio.isEmpty() ? "" : " &nbsp; " + DialogoBaixa.esc(fo.municipio) + "/" + fo.uf) + "</html>");
            } else {
                lblFornecedor.setText("<html><font color='#E9730C'>Fornecedor novo: será cadastrado (FN01) ao lançar.</font></html>");
                if (Documento.cnpjValido(cnpj) && (consultarReceita || !DocumentoCompra.XML.equals(d.origem))) receita(false);
            }
        }, e -> { });
    }

    private void receita(boolean avisarErro) {
        String cnpj = Fmt.numeros(txtDoc.getText());
        if (!Documento.cnpjValido(cnpj)) {
            if (avisarErro) Ui.aviso(this, "Digite um CNPJ válido (a Receita só consulta CNPJ).");
            return;
        }
        lblFornecedor.setText("Consultando o CNPJ na Receita...");
        Ui.segundoPlano(this, () -> ConsultaCnpj.consultar(cnpj), r -> {
            txtNome.setText(r.razaoSocial.toUpperCase());
            Fornecedor e = d.emitente;
            e.cpfCnpj = cnpj;
            e.nome = r.razaoSocial.toUpperCase();
            e.fantasia = r.fantasia;
            e.logradouro = r.logradouro;
            e.numero = r.numero;
            e.bairro = r.bairro;
            e.municipio = r.municipio;
            e.uf = r.uf;
            e.cep = r.cep;
            if (!r.telefone.isEmpty()) e.telefone = r.telefone;
            lblFornecedor.setText("<html><font color='#107E3E'>Receita: " + DialogoBaixa.esc(r.razaoSocial) + " - " + r.situacao + "</font> &nbsp; "
                    + DialogoBaixa.esc(r.municipio) + "/" + r.uf + " &nbsp;<font color='#2E4F7A'>(será cadastrado ao lançar)</font></html>");
        }, ex -> {
            lblFornecedor.setText("<html><font color='#2E4F7A'>Receita indisponível agora - confira o nome do fornecedor.</font></html>");
            if (avisarErro) Ui.erro(this, ex.getMessage() == null ? ex.toString() : ex.getMessage());
        });
    }

    private void aplicarChave() {
        String c = Fmt.numeros(txtChave.getText());
        if (c.isEmpty()) return;
        if (!DocumentoCompra.chaveValida(c)) {
            Ui.aviso(this, "Chave de acesso inválida (" + c.length() + " números" + (c.length() == 44 ? ", dígito não confere" : "") + ").");
            return;
        }
        d.emitente.cpfCnpj = "";
        Date antes = d.emissao;
        d.emissao = null;
        d.aplicarChave(c);
        if (antes != null && new SimpleDateFormat("yyMM").format(antes).equals(c.substring(2, 6))) d.emissao = antes;
        cbModelo.setSelectedIndex(indiceModelo(d.modelo));
        txtNumero.setText(String.valueOf(d.numero));
        txtSerie.setText(String.valueOf(d.serie));
        txtEmissao.setText(Fmt.data(d.emissao));
        txtDoc.setText(Fmt.documento(d.emitente.cpfCnpj));
        txtChave.setText(c.replaceAll("(.{4})", "$1 ").trim());
        Ui.status(this, "Chave aplicada: confira o DIA da emissão.", Ui.MSG_INFO);
        fornecedorPeloDocumento(true);
        Ui.segundoPlano(this, () -> dao.jaLancado(c), ja -> { if (ja != null) Ui.aviso(this, "Atenção: este documento " + ja + "."); }, e -> { });
    }

    private void destino() {
        String dest = Fmt.numeros(d.destinatarioDoc);
        String emp = "";
        try {
            emp = Fmt.numeros(Emitente.carregar().cnpj);
        } catch (Exception ignorado) { }
        String nome = d.destinatarioNome.isEmpty() ? "" : " " + DialogoBaixa.esc(d.destinatarioNome);
        if (dest.isEmpty()) {
            lblDestino.setText("<html><font color='#2E4F7A'>consumidor não identificado / não informado</font></html>");
        } else if (dest.equals(emp) && !"55".equals(d.modelo) && !"65".equals(d.modelo)) {
            lblDestino.setText("<html><font color='#107E3E'>✓ a própria empresa (" + Fmt.documento(dest) + ") - pagador / tomador</font></html>");
        } else if (dest.equals(emp)) {
            lblDestino.setText("<html><font color='#E9730C'><b>CNPJ da empresa</b> " + Fmt.documento(dest) + " - se for mercadoria para revenda, "
                    + "use NE01 Notas de entrada (crédito de imposto).</font></html>");
        } else {
            lblDestino.setText("<html><font color='#0A6ED1'><b>" + (dest.length() == 11 ? "CPF " : "CNPJ ") + Fmt.documento(dest) + "</b>" + nome
                    + "</font> &nbsp;<font color='#2E4F7A'>(fora do CNPJ da empresa: entra só como despesa)</font></html>");
        }
    }

    private void mostrarAvisos() {
        if (d.avisos.isEmpty()) {
            lblAvisos.setText(d.origem.equals(DocumentoCompra.MANUAL) ? "<html><font color='#2E4F7A'>Lançamento digitado: preencha os dados e os itens.</font></html>"
                    : "<html><font color='#107E3E'>✓ " + (DocumentoCompra.XML.equals(d.origem) ? "XML" : DocumentoCompra.APP.equals(d.origem) ? "Cupom do aplicativo" : "PDF") + " lido sem pendências - confira e lance.</font></html>");
            return;
        }
        StringBuilder sb = new StringBuilder("<html><font color='#B55A00'><b>Confira:</b>");
        for (String a : d.avisos) sb.append("<br>• ").append(DialogoBaixa.esc(a));
        lblAvisos.setText(sb.append("</font></html>").toString());
    }

    private void atualizar() {
        BigDecimal total = Fmt.ler(txtTotal.getText());
        BigDecimal soma = d.somaItens();
        int novos = 0;
        for (DocumentoCompra.Item it : d.itens) if (it.lancar && it.bemId == 0) novos++;
        String s = "<html>" + d.itens.size() + " item(ns) &nbsp;|&nbsp; soma dos itens <b>" + Fmt.reais(soma) + "</b>";
        if (total != null && soma.signum() > 0 && soma.compareTo(total) != 0) {
            BigDecimal dif = soma.subtract(total);
            s += dif.signum() > 0 ? " &nbsp;<font color='#2E4F7A'>desconto de " + Fmt.reais(dif) + " no total</font>"
                    : " &nbsp;<font color='#BB0000'><b>faltam " + Fmt.reais(dif.negate()) + " nos itens</b></font>";
        }
        if (novos > 0) s += " &nbsp;|&nbsp; <font color='#E9730C'>" + novos + " bem(ns) novo(s)" + (chkCadastrar.isSelected() ? " serão cadastrados como bens de consumo" : "") + "</font>";
        lblSoma.setText(s + "</html>");
        boolean ap = rbAPagar.isSelected();
        txtDataPag.setEnabled(!ap);
        cbForma.setEnabled(!ap);
        cbConta.setEnabled(!ap);
        spParcelas.setEnabled(ap);
        txtVenc.setEnabled(ap);
        List<Parcelamento.Parcela> p = parcelas();
        if (!ap) lblParcelas.setText(" ");
        else if (p == null) lblParcelas.setText("<html><font color='#BB0000'>informe valor e vencimento</font></html>");
        else {
            StringBuilder b = new StringBuilder("<html><font color='#2E4F7A'>");
            for (int i = 0; i < p.size() && i < 4; i++) b.append(i == 0 ? "" : " • ").append(Fmt.data(p.get(i).vencimento)).append(' ').append(Fmt.moeda(p.get(i).valor));
            if (p.size() > 4) b.append(" ...");
            lblParcelas.setText(b.append(d.duplicatas.size() == p.size() && !d.duplicatas.isEmpty() ? " (duplicatas da nota)" : "").append("</font></html>").toString());
        }
    }

    /** Parcelas a pagar: as duplicatas da nota (se a quantidade nao mudou) ou divididas pelo total. */
    private List<Parcelamento.Parcela> parcelas() {
        BigDecimal total = Fmt.ler(txtTotal.getText());
        if (total == null || total.signum() <= 0) return null;
        int n = (Integer) spParcelas.getValue();
        if (!d.duplicatas.isEmpty() && n == d.duplicatas.size()) {
            List<Parcelamento.Parcela> l = new ArrayList<>();
            BigDecimal soma = BigDecimal.ZERO;
            for (int i = 0; i < n; i++) {
                NotaEntrada.Duplicata du = d.duplicatas.get(i);
                Date v = du.vencimento != null ? du.vencimento : DialogoTitulo.mais(new Date(), 30 * (i + 1));
                l.add(new Parcelamento.Parcela(i + 1, Titulo.zerar(v), Fmt.duas(du.valor)));
                soma = soma.add(Fmt.duas(du.valor));
            }
            if (soma.compareTo(Fmt.duas(total)) == 0) return l;
        }
        Date v = DialogoTitulo.lerData(txtVenc.getText());
        if (v == null) return null;
        try {
            return Parcelamento.gerar(total, n, v, 0);
        } catch (Exception e) {
            return null;
        }
    }

    // =====================================================================
    private DocumentoCompra.Item selecionado() {
        int i = tabela.getSelectedRow();
        return i < 0 || i >= d.itens.size() ? null : d.itens.get(i);
    }

    private void incluirItem() {
        DocumentoCompra.Item it = new DocumentoCompra.Item();
        it.descricao = "";
        it.quantidade = BigDecimal.ONE;
        d.itens.add(it);
        int i = d.itens.size() - 1;
        itens.fireTableRowsInserted(i, i);
        tabela.setRowSelectionInterval(i, i);
        tabela.editCellAt(i, 2);
        Component ed = tabela.getEditorComponent();
        if (ed != null) ed.requestFocusInWindow();
        atualizar();
    }

    private void removerItem() {
        int i = tabela.getSelectedRow();
        if (i < 0) return;
        if (tabela.isEditing()) tabela.getCellEditor().cancelCellEditing();
        d.itens.remove(i);
        itens.fireTableRowsDeleted(i, i);
        atualizar();
    }

    private void escolherProduto() {
        DocumentoCompra.Item it = selecionado();
        if (it == null) {
            Ui.avisoStatus(this, "Selecione o item.");
            return;
        }
        BemConsumo p = DialogoBusca.bem(this, it.descricao.split(" ")[0]);
        if (p == null) return;
        it.bemId = p.id;
        it.bemTexto = p.codigo + " - " + p.descricao;
        it.vinculo = "MANUAL";
        itens.fireTableDataChanged();
        atualizar();
    }

    private void desvincular() {
        DocumentoCompra.Item it = selecionado();
        if (it == null) return;
        it.bemId = 0;
        it.bemTexto = "";
        it.vinculo = "";
        itens.fireTableDataChanged();
        atualizar();
    }

    /** Substitui os itens por um so (despesa sem detalhe: refeicao, combustivel, servico...). */
    private void itemUnico() {
        BigDecimal total = Fmt.ler(txtTotal.getText());
        if (total == null || total.signum() <= 0) {
            Ui.aviso(this, "Informe o valor total primeiro.");
            return;
        }
        String desc = JOptionPane.showInputDialog(this, "Descrição do item (ex.: MATERIAL DE LIMPEZA, LANCHE, COMBUSTÍVEL):", "Um item só",
                JOptionPane.QUESTION_MESSAGE);
        if (desc == null || desc.trim().isEmpty()) return;
        d.itens.clear();
        DocumentoCompra.Item it = new DocumentoCompra.Item();
        it.descricao = desc.trim().toUpperCase();
        it.quantidade = BigDecimal.ONE;
        it.valorUnitario = Fmt.duas(total);
        it.valorTotal = Fmt.duas(total);
        d.itens.add(it);
        itens.fireTableDataChanged();
        Ui.segundoPlano(this, () -> { dao.sugerirBens(d); return 0; }, x -> { itens.fireTableDataChanged(); atualizar(); }, e -> atualizar());
    }

    // =====================================================================
    private void lancar() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        List<String> erros = new ArrayList<>();
        String nome = txtNome.getText().trim();
        String doc = Fmt.numeros(txtDoc.getText());
        Date emissao = DialogoTitulo.lerData(txtEmissao.getText());
        BigDecimal total = Fmt.ler(txtTotal.getText());
        if (nome.length() < 2) erros.add("Informe o fornecedor (razão social).");
        if (!doc.isEmpty() && !Documento.cpfCnpjValido(doc)) erros.add("CPF/CNPJ do fornecedor inválido.");
        if (emissao == null) erros.add("Data de emissão inválida.");
        if (total == null || total.signum() <= 0) erros.add("Informe o valor total.");
        String chave = Fmt.numeros(txtChave.getText());
        if (!chave.isEmpty() && !DocumentoCompra.chaveValida(chave)) erros.add("Chave de acesso inválida (deixe em branco se não tiver).");
        int lancar = 0;
        for (DocumentoCompra.Item it : d.itens) {
            if (!it.lancar) continue;
            lancar++;
            if (it.descricao.trim().isEmpty()) erros.add("Há item sem descrição.");
            if (it.valorTotal == null || it.valorTotal.signum() <= 0) erros.add("O item \"" + it.descricao + "\" está sem valor.");
        }
        Date dataPag = DialogoTitulo.lerData(txtDataPag.getText());
        if (rbPago.isSelected() && dataPag == null) erros.add("Data do pagamento inválida.");
        List<Parcelamento.Parcela> p = rbAPagar.isSelected() ? parcelas() : null;
        if (rbAPagar.isSelected() && p == null) erros.add("Informe o 1º vencimento.");
        if (!erros.isEmpty()) {
            Ui.lista(this, "Corrija antes de lançar:", erros, JOptionPane.WARNING_MESSAGE);
            return;
        }
        BigDecimal soma = d.somaItens();
        if (lancar == 0 && !d.itens.isEmpty() && !Ui.confirma(this, "Nenhum item marcado: lançar só o valor no financeiro (sem bens de consumo)?")) return;
        if (lancar > 0 && soma.compareTo(total) < 0
                && !Ui.confirma(this, "A soma dos itens (" + Fmt.reais(soma) + ") é MENOR que o valor total (" + Fmt.reais(total) + ").\nLançar assim mesmo?")) return;
        d.emitente.nome = nome;
        d.emitente.cpfCnpj = doc;
        d.emissao = emissao;
        d.chave = chave;
        d.numero = (int) Math.min(Integer.MAX_VALUE, Fmt.lerOuZero(txtNumero.getText()).longValue());
        d.serie = Fmt.lerOuZero(txtSerie.getText()).intValue();
        d.modelo = COD_MODELO[cbModelo.getSelectedIndex()];
        if (!d.modelo.equals(DocumentoCompra.BOLETO) && !d.modelo.isEmpty()) d.tipoTexto = "";
        d.valorTotal = Fmt.duas(total);
        DespesaDAO.Opcoes o = new DespesaDAO.Opcoes();
        o.cadastrarBens = chkCadastrar.isSelected();
        o.controlarSaldo = chkEstoque.isSelected();
        o.pago = rbPago.isSelected();
        o.dataPagamento = dataPag == null ? new Date() : dataPag;
        o.forma = String.valueOf(cbForma.getSelectedItem());
        o.contaId = o.pago ? ContasBanco.escolhida(cbConta) : 0;
        if (p != null) o.parcelas.addAll(p);
        Object cat = cbCategoria.getEditor().getItem();
        o.categoria = cat == null || cat.toString().trim().isEmpty() ? "Material de uso e consumo" : cat.toString().trim();
        o.observacao = txtObs.getText().trim();
        String resumo = d.documentoTexto() + " - " + nome + " - " + Fmt.reais(d.valorTotal) + "\n\n"
                + (lancar > 0 ? lancar + " item(ns)" + (o.controlarSaldo ? " somados no saldo dos bens de consumo" : "") + "\n" : "")
                + (o.pago ? "PAGO em " + Fmt.data(o.dataPagamento) + " (" + o.forma + ") - entra no caixa / fluxo de caixa" : "A PAGAR em " + o.parcelas.size()
                + " parcela(s) - FI01 Contas a pagar") + "\nCategoria: " + o.categoria;
        if (!Ui.confirma(this, "Lançar a despesa?\n\n" + resumo)) return;
        Ui.segundoPlano(this, () -> dao.lancar(d, o, Sessao.login()), id -> {
            feito = true;
            d.id = id;   // quem abriu (ex.: cupons do aplicativo) fica sabendo o numero da despesa
            Ui.sucesso(getOwner(), "Despesa " + id + " lançada: " + nome + " - " + Fmt.reais(d.valorTotal) + (o.pago ? " (paga)" : " (a pagar)") + ".");
            dispose();
        }, (Throwable e) -> Ui.erro(this, "Não foi possível lançar:\n" + e.getMessage()));
    }

    // =====================================================================
    private class Itens extends AbstractTableModel {
        private final String[] col = {"Lançar", "Cód. fornec.", "Descrição", "NCM", "Un", "Qtd", "Vl. unit.", "Vl. total", "Bem de consumo (BC01)", "Vínculo"};

        @Override public int getRowCount() { return d.itens.size(); }
        @Override public int getColumnCount() { return col.length; }
        @Override public String getColumnName(int c) { return col[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }
        @Override public boolean isCellEditable(int r, int c) { return c <= 7; }

        @Override public Object getValueAt(int r, int c) {
            DocumentoCompra.Item it = d.itens.get(r);
            switch (c) {
                case 0: return it.lancar;
                case 1: return it.codigo;
                case 2: return it.descricao;
                case 3: return it.ncm;
                case 4: return it.unidade;
                case 5: return Fmt.qtd(it.quantidade);
                case 6: return Fmt.moeda(it.valorUnitario);
                case 7: return Fmt.moeda(it.valorTotal);
                case 8: return it.bemId > 0 ? it.bemTexto : (chkCadastrar.isSelected() ? "(novo: cadastrar como bem de consumo)" : "(sem cadastro)");
                default:
                    switch (it.vinculo) {
                        case "FORNECEDOR": return "pelo fornecedor";
                        case "EAN": return "cód. barras";
                        case "NOME": return "mesmo nome";
                        case "MANUAL": return "escolhido";
                        default: return it.bemId > 0 ? "" : "novo";
                    }
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            DocumentoCompra.Item it = d.itens.get(r);
            String s = String.valueOf(v).trim();
            switch (c) {
                case 0: it.lancar = Boolean.TRUE.equals(v); break;
                case 1: it.codigo = s; if (s.matches("\\d{8,14}")) it.ean = s; break;
                case 2: it.descricao = s.toUpperCase(); break;
                case 3: it.ncm = Fmt.numeros(s); break;
                case 4: it.unidade = s.toUpperCase(); break;
                case 5: {
                    BigDecimal q = Fmt.ler(s);
                    if (q == null || q.signum() <= 0) { Toolkit.getDefaultToolkit().beep(); return; }
                    it.quantidade = q;
                    if (it.valorUnitario.signum() > 0) it.valorTotal = q.multiply(it.valorUnitario).setScale(2, RoundingMode.HALF_UP);
                    break;
                }
                case 6: {
                    BigDecimal u = Fmt.ler(s);
                    if (u == null || u.signum() < 0) { Toolkit.getDefaultToolkit().beep(); return; }
                    it.valorUnitario = u;
                    it.valorTotal = it.quantidade.multiply(u).setScale(2, RoundingMode.HALF_UP);
                    break;
                }
                case 7: {
                    BigDecimal t = Fmt.ler(s);
                    if (t == null || t.signum() < 0) { Toolkit.getDefaultToolkit().beep(); return; }
                    it.valorTotal = t.setScale(2, RoundingMode.HALF_UP);
                    if (it.quantidade.signum() > 0) it.valorUnitario = t.divide(it.quantidade, 4, RoundingMode.HALF_UP);
                    break;
                }
                default:
            }
            fireTableRowsUpdated(r, r);
            atualizar();
        }
    }
}
