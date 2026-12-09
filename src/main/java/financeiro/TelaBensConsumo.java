package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * BC01 - Bens de consumo: material de uso e consumo da empresa (limpeza, escritorio, copa, manutencao...).
 * Cadastro SEPARADO dos produtos de venda. Os itens entram sozinhos pelas despesas (FI04 - cupom, nota, XML);
 * aqui da para ver o saldo, o ultimo custo e fornecedor, registrar o consumo e ver o historico.
 */
public class TelaBensConsumo extends JPanel {

    private final BemConsumoDAO dao = new BemConsumoDAO();
    private final JTextField txtBusca = new JTextField(20);
    private final JCheckBox chkInativos = new JCheckBox("Mostrar inativos");
    private final DefaultTableModel modelo = Ui.modelo("Código", "Descrição", "Un", "Saldo", "Últ. custo", "Categoria");
    private final JTable tabela = Ui.tabela(modelo, new int[]{78, 230, 42, 55, 70, 110}, 3, 4);
    private final List<BemConsumo> lista = new ArrayList<>();

    private BemConsumo atual = new BemConsumo();
    private final JLabel lblCab = new JLabel("(novo)");
    private final JTextField txtCodigo = new JTextField(8);
    private final JTextField txtDescricao = new JTextField(30);
    private final JComboBox<String> cbUnidade = new JComboBox<>(new String[]{"UN", "PC", "PCT", "CX", "KG", "G", "LT", "ML", "M", "RL", "FD", "DZ", "PAR", "KIT", "SC", "GL"});
    private final JComboBox<String> cbCategoria = new JComboBox<>();
    private final JTextField txtEan = new JTextField(14);
    private final JTextField txtNcm = new JTextField(9);
    private final JTextField txtMinimo = new JTextField(8);
    private final JTextField txtObs = new JTextField(30);
    private final JCheckBox chkAtivo = new JCheckBox("Ativo", true);
    private final JLabel lblSaldo = new JLabel(" ");
    private final JLabel lblCompra = new JLabel(" ");

    public TelaBensConsumo() {
        super(new BorderLayout(0, 0));
        chkInativos.addActionListener(e -> consultar());
        javax.swing.Timer espera = new javax.swing.Timer(400, e -> consultar());
        espera.setRepeats(false);
        txtBusca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
        });
        tabela.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && Ui.linha(tabela) >= 0 && Ui.linha(tabela) < lista.size()) editar(lista.get(Ui.linha(tabela)));
        });
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                int mc = t.convertColumnIndexToModel(col);
                setHorizontalAlignment(mc == 3 || mc == 4 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                int i = t.convertRowIndexToModel(row);
                if (!s && i < lista.size()) {
                    BemConsumo b = lista.get(i);
                    boolean baixo = b.minimo.signum() > 0 && b.saldo.compareTo(b.minimo) < 0;
                    setForeground(!b.ativo ? Ui.CINZA : mc == 3 && (baixo || b.saldo.signum() < 0) ? Ui.LARANJA : TemaPadrao.TEXTO);
                }
                return this;
            }
        });
        JPanel esqC = new JPanel(new BorderLayout(4, 6));
        esqC.setOpaque(false);
        esqC.add(Ui.linhaBusca(txtBusca, "código, código de barras, descrição, categoria ou fornecedor", this::consultar, chkInativos), BorderLayout.NORTH);
        esqC.add(new JScrollPane(tabela), BorderLayout.CENTER);
        JPanel esq = Ui.quadro("Bens de consumo (não são produtos de venda)", esqC);

        cbUnidade.setEditable(true);
        cbCategoria.setEditable(true);
        cbCategoria.addItem("");
        try {
            for (String c : new FinanceiroDAO().categorias(Titulo.PAGAR)) cbCategoria.addItem(c);
        } catch (Exception ignorado) { }
        for (String c : new String[]{"Limpeza", "Escritório", "Copa / cozinha", "Manutenção", "Embalagens de uso interno", "Ferramentas", "EPI / uniformes"}) cbCategoria.addItem(c);
        txtDescricao.setFont(txtDescricao.getFont().deriveFont(Font.BOLD));
        txtCodigo.putClientProperty("JTextField.placeholderText", "automático");
        txtMinimo.setHorizontalAlignment(SwingConstants.RIGHT);
        Ui.Form f = new Ui.Form();
        f.secao("Bem de consumo");
        f.campo("Código:", txtCodigo, 1, 1).campo("Unidade:", cbUnidade, 1, 1).linha();
        f.campo("Descrição:", txtDescricao, 3, 1).linha();
        f.campo("Categoria:", cbCategoria, 3, 1).linha();
        f.campo("Cód. barras:", txtEan, 1, 1).campo("NCM:", txtNcm, 1, 1).linha();
        f.secao("Saldo e compras");
        f.campo("Saldo:", lblSaldo, 1, 1).campo("Mínimo:", txtMinimo, 1, 1).linha();
        f.campo("Última compra:", lblCompra, 3, 1).linha();
        f.secao("Outros");
        f.campo("Observação:", txtObs, 3, 1).linha();
        f.campo("", chkAtivo, 1, 0).linha();
        JLabel dica = new JLabel("<html><small>Os bens entram sozinhos ao lançar uma despesa (FI04) a partir do cupom, nota, boleto ou XML. "
                + "Não aparecem na pré-venda nem saem em NF-e.</small></html>");
        dica.setForeground(Ui.CINZA);

        JToolBar barra = Ui.barraAplicacao();
        barra.add(Ui.botaoBarra("Novo  F7", Icones.Tipo.NOVO, this::novo));
        JButton btnSalvar = Ui.icone(Ui.botaoPrincipal("Salvar  F8"), Icones.Tipo.SALVAR);
        btnSalvar.setFocusable(false);
        btnSalvar.addActionListener(e -> salvar());
        barra.add(btnSalvar);
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Registrar consumo (saída)", Icones.Tipo.CANCELAR, () -> movimentar(BemConsumoDAO.CONSUMO)));
        barra.add(Ui.botaoBarra("Ajustar saldo", Icones.Tipo.TRANSACAO, () -> movimentar(BemConsumoDAO.AJUSTE)));
        barra.add(Ui.botaoBarra("Histórico", Icones.Tipo.INFO, this::historico));
        barra.addSeparator();
        JButton btnExcluir = Ui.botaoPerigo("Excluir", Icones.Tipo.ERRO);
        btnExcluir.setFocusable(false);
        btnExcluir.setToolTipText("Exclui de vez o bem de consumo selecionado (pede senha de administrador).");
        btnExcluir.addActionListener(e -> excluir());
        barra.add(btnExcluir);
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Ler documento (FI04)", Icones.Tipo.PDF, () -> abrirTela("FI04")));
        barra.add(Box.createHorizontalGlue());
        barra.add(Ui.botaoBarra("Atualizar lista", Icones.Tipo.ATUALIZAR, this::consultar));

        JScrollPane dir = Ui.formulario(Ui.cabecalhoObjeto("Bem de consumo", lblCab, null), f, dica);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        split.setResizeWeight(0.5);
        split.setDividerLocation(560);
        split.setBorder(new EmptyBorder(6, 6, 6, 6));
        add(barra, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        Ui.atalho(this, KeyEvent.VK_F7, 0, this::novo);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::salvar);
        novo();
        consultar();
    }

    private void abrirTela(String cod) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar(cod);
    }

    private void consultar() {
        String t = txtBusca.getText();
        boolean ativos = !chkInativos.isSelected();
        int sel = atual.id;
        Ui.segundoPlano(this, () -> dao.buscar(t, ativos), l -> mostrar(l, sel), "Bens de consumo");
    }

    void mostrar(List<BemConsumo> l, int selecionar) {
        lista.clear();
        lista.addAll(l);
        modelo.setRowCount(0);
        for (BemConsumo b : l) modelo.addRow(new Object[]{b.codigo, b.descricao, b.unidade, Fmt.qtd(b.saldo), Fmt.moeda(b.ultimoCusto), b.categoria});
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).id == selecionar && selecionar > 0) {
                int v = tabela.convertRowIndexToView(i);
                tabela.setRowSelectionInterval(v, v);
            }
        }
    }

    /** Exclui de vez o bem selecionado, com senha de administrador. */
    private void excluir() {
        BemConsumo b = atual;
        if (b == null || b.id == 0) { Ui.aviso(this, "Selecione na lista o bem de consumo que deseja excluir."); return; }
        if (!Ui.confirma(this, "EXCLUIR DE VEZ o bem de consumo\n" + b.codigo + "  -  " + b.descricao + "?\n\n"
                + "O histórico de consumo/ajustes dele também será apagado.\n"
                + "As despesas já lançadas continuam no sistema.\n\n"
                + "Se quiser só esconder da lista, desmarque \"Ativo\" e salve.")) return;
        if (!Autorizacao.pedir(this, "Excluir o bem de consumo " + b.codigo)) return;
        try {
            dao.excluir(b.id);
            Ui.sucesso(this, "Bem de consumo excluído.");
            novo();
            consultar();
        } catch (Exception e) {
            Ui.erro(this, "Não foi possível excluir", e);
        }
    }

    private void novo() {
        tabela.clearSelection();
        editar(new BemConsumo());
        txtDescricao.requestFocusInWindow();
    }

    void editar(BemConsumo b) {
        atual = b;
        lblCab.setText(b.id == 0 ? "(novo)" : b.codigo + "  -  " + b.descricao);
        txtCodigo.setText(b.codigo);
        txtDescricao.setText(b.descricao);
        cbUnidade.setSelectedItem(b.unidade);
        cbCategoria.setSelectedItem(b.categoria);
        txtEan.setText(b.ean);
        txtNcm.setText(b.ncm);
        txtMinimo.setText(b.minimo.signum() == 0 ? "" : Fmt.qtd(b.minimo));
        txtObs.setText(b.observacao);
        chkAtivo.setSelected(b.ativo);
        boolean baixo = b.minimo.signum() > 0 && b.saldo.compareTo(b.minimo) < 0;
        lblSaldo.setText("<html><b>" + Fmt.qtd(b.saldo) + " " + DialogoBaixa.esc(b.unidade) + "</b>" + (baixo ? " &nbsp;<font color='#E9730C'>abaixo do mínimo</font>" : "")
                + " &nbsp;<font color='#2E4F7A'>(muda pelas compras, consumo e ajuste)</font></html>");
        lblCompra.setText(b.ultimaCompra == null ? "<html><font color='#2E4F7A'>nenhuma compra lançada</font></html>"
                : "<html>" + Fmt.data(b.ultimaCompra) + " &nbsp; " + DialogoBaixa.esc(b.ultimoFornecedor) + " &nbsp; custo <b>" + Fmt.reais(b.ultimoCusto) + "</b></html>");
    }

    private void salvar() {
        BemConsumo b = new BemConsumo();
        b.id = atual.id;
        b.codigo = txtCodigo.getText().trim().toUpperCase();
        b.descricao = txtDescricao.getText().trim();
        Object un = cbUnidade.getEditor().getItem();
        b.unidade = un == null ? "UN" : un.toString().trim().toUpperCase();
        Object cat = cbCategoria.getEditor().getItem();
        b.categoria = cat == null ? "" : cat.toString().trim();
        b.ean = Fmt.numeros(txtEan.getText());
        b.ncm = Fmt.numeros(txtNcm.getText());
        b.minimo = Fmt.lerOuZero(txtMinimo.getText());
        b.observacao = txtObs.getText().trim();
        b.ativo = chkAtivo.isSelected();
        List<String> erros = new ArrayList<>();
        if (b.descricao.length() < 2) erros.add("Informe a descrição.");
        if (b.unidade.isEmpty() || b.unidade.length() > 6) erros.add("Unidade com 1 a 6 letras.");
        if (!b.ean.isEmpty() && !b.ean.matches("\\d{8,14}")) erros.add("Código de barras com 8 a 14 números (ou em branco).");
        if (!b.ncm.isEmpty() && b.ncm.length() != 8) erros.add("NCM com 8 números (ou em branco).");
        if (!erros.isEmpty()) {
            Ui.lista(this, "Corrija antes de salvar:", erros, JOptionPane.WARNING_MESSAGE);
            return;
        }
        Ui.segundoPlano(this, () -> { dao.salvar(b); return b; }, s -> {
            atual = s;
            consultar();
            Ui.sucesso(this, "Bem de consumo " + s.codigo + " gravado.");
        }, "Não foi possível salvar");
    }

    private void movimentar(String tipo) {
        if (atual.id == 0) {
            Ui.avisoStatus(this, "Selecione o bem de consumo na lista.");
            return;
        }
        boolean consumo = BemConsumoDAO.CONSUMO.equals(tipo);
        JTextField qtd = new JTextField(consumo ? "1" : Fmt.qtd(atual.saldo), 8);
        JTextField obs = new JTextField(26);
        obs.putClientProperty("JTextField.placeholderText", consumo ? "ex.: limpeza da loja, setor, quem retirou" : "motivo do ajuste");
        Ui.Form f = new Ui.Form();
        f.secao(atual.codigo + " - " + atual.descricao);
        f.campo("Saldo atual:", new JLabel(Fmt.qtd(atual.saldo) + " " + atual.unidade), 1, 1).linha();
        f.campo(consumo ? "Quantidade usada:" : "Novo saldo (contado):", qtd, 1, 0).linha();
        f.campo("Observação:", obs, 1, 1).linha();
        while (true) {
            if (JOptionPane.showConfirmDialog(this, f, consumo ? "Registrar consumo" : "Ajustar saldo", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            BigDecimal q = Fmt.ler(qtd.getText());
            if (q == null || q.signum() < 0 || (consumo && q.signum() == 0)) {
                Ui.aviso(this, "Quantidade inválida.");
                continue;
            }
            int id = atual.id;
            Ui.segundoPlano(this, () -> { dao.movimentar(id, tipo, q, obs.getText().trim(), Sessao.login()); return id; }, x -> {
                Ui.sucesso(this, consumo ? "Consumo registrado." : "Saldo ajustado.");
                consultar();
            }, "Não foi possível registrar");
            return;
        }
    }

    private void historico() {
        if (atual.id == 0) {
            Ui.avisoStatus(this, "Selecione o bem de consumo na lista.");
            return;
        }
        BemConsumo b = atual;
        Ui.segundoPlano(this, () -> dao.movimentos(b.id), l -> {
            DefaultTableModel m = Ui.modelo("Data", "Movimento", "Quantidade", "Saldo após", "Custo unit.", "Documento", "Usuário", "Observação");
            for (Object[] o : l) {
                String tp = String.valueOf(o[1]);
                tp = "COMPRA".equals(tp) ? "Compra" : "CONSUMO".equals(tp) ? "Consumo" : "AJUSTE".equals(tp) ? "Ajuste" : "ESTORNO".equals(tp) ? "Estorno (cancel.)" : tp;
                m.addRow(new Object[]{Fmt.dataHora((Date) o[0]), tp, Fmt.qtd((BigDecimal) o[2]), o[3] == null ? "" : Fmt.qtd((BigDecimal) o[3]),
                        o[4] == null ? "" : Fmt.moeda((BigDecimal) o[4]), o[5], o[6], o[7]});
            }
            JTable t = Ui.tabela(m, new int[]{115, 110, 80, 80, 80, 230, 80, 220}, 2, 3, 4);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(1000, 320));
            JOptionPane.showMessageDialog(this, sp, "Histórico - " + b.codigo + " " + b.descricao, JOptionPane.PLAIN_MESSAGE);
        }, "Histórico");
    }
}
