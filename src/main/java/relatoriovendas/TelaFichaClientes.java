package relatoriovendas;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;

/**
 * Menu: Relatorios > Ficha de Movimentacao por Cliente (sintetico / analitico, com resumo por tipo e embalagem).
 */
public class TelaFichaClientes extends PainelRelatorio {

    private JTextField txtCliente, txtProduto;
    private JComboBox<String> cbSituacao, cbOrdem;
    private JCheckBox ckSemTipo, ckExtras;
    private JLabel lblNomeCliente;

    public TelaFichaClientes(String usuario) {
        super(usuario, "Ficha de Movimentação por Cliente",
                "Pedidos de cada cliente no período (faturado ou não), com o resumo por tipo e embalagem em litros no final.<br>"
                        + "<i>Dê duplo clique sobre um cliente no relatório para ver só a ficha dele.</i>");
        rbSintetico.setText("Sintético (um cliente por linha)");
        rbAnalitico.setText("Analítico (pedidos e itens de cada cliente)");
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F2, 0), "pesqCliente");
        getActionMap().put("pesqCliente", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { pesquisarCliente(); }
        });
    }

    /** F2 / botao: abre a pesquisa de clientes (nome, CPF/CNPJ ou codigo). */
    private void pesquisarCliente() {
        String atual = txtCliente.getText().trim();
        faturamento.FaturamentoRepository.ClienteResumo c = faturamento.DialogoBuscaCliente.escolher(this, atual.matches("\\d+") ? "" : atual);
        if (c == null) return;
        txtCliente.setText(String.valueOf(c.id));
        lblNomeCliente.setText(c.nome);
    }

    /** Codigo digitado: mostra o nome do cliente ao lado. */
    private void conferirCodigo() {
        String cod = txtCliente.getText().trim();
        if (cod.isEmpty()) { lblNomeCliente.setText("(todos os clientes)"); return; }
        if (!cod.matches("\\d{1,9}")) { lblNomeCliente.setText("código inválido"); return; }
        try {
            for (faturamento.FaturamentoRepository.ClienteResumo c : new faturamento.FaturamentoRepository().buscarClientes(cod)) {
                if (String.valueOf(c.id).equals(cod)) { lblNomeCliente.setText(c.nome); return; }
            }
            lblNomeCliente.setText("cliente não encontrado");
        } catch (Exception e) {
            lblNomeCliente.setText(" ");
        }
    }

    /** Duplo clique sobre um cliente no relatorio: refaz a ficha so dele. */
    @Override protected void aoDuploClique(RelatorioTabela.Linha linha) {
        txtCliente.setText(linha.chave);
        conferirCodigo();
        visualizar();
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        txtCliente = new JTextField(7);
        txtCliente.setToolTipText("Código do cliente (vazio = todos). F2 pesquisa. Duplo clique num cliente do relatório mostra só ele.");
        lblNomeCliente = new JLabel("(todos os clientes)");
        lblNomeCliente.setForeground(AZUL);
        lblNomeCliente.setFont(lblNomeCliente.getFont().deriveFont(Font.BOLD));
        lblNomeCliente.setPreferredSize(new Dimension(260, lblNomeCliente.getPreferredSize().height));
        txtCliente.addActionListener(e -> conferirCodigo());
        txtCliente.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { conferirCodigo(); }
        });
        JButton bPesq = new JButton("Pesquisar (F2)");
        bPesq.setToolTipText("Abre a pesquisa de clientes por nome, CPF/CNPJ ou código");
        bPesq.addActionListener(e -> pesquisarCliente());
        JButton bTodos = new JButton("Todos");
        bTodos.setToolTipText("Limpa o cliente e mostra todos de novo");
        bTodos.addActionListener(e -> { txtCliente.setText(""); lblNomeCliente.setText("(todos os clientes)"); visualizar(); });
        txtProduto = new JTextField(20);
        txtProduto.setToolTipText("Código do produto ou parte da descrição (vazio = todos)");
        cbSituacao = new JComboBox<>(new String[]{"Todos os pedidos", "Somente faturados", "Somente NÃO faturados"});
        cbOrdem = new JComboBox<>(new String[]{"Nome do cliente", "Maior valor", "Mais litros"});
        ckSemTipo = new JCheckBox("Resumo: incluir produtos sem tipo (copos, garrafas...)");
        ckExtras = new JCheckBox("No fim: equipamentos controlados (comodato) e crediário", true);
        JButton bTipos = new JButton("Tipos dos produtos...");
        bTipos.setToolTipText("Qual produto é chopp claro, escuro, vinho... e quantos litros tem cada unidade (barril 50 L = 50)");
        bTipos.addActionListener(e -> new TelaMapaTipos.DialogoTipos(SwingUtilities.getWindowAncestor(this)).setVisible(true));

        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(txtCliente);
        l1.add(bPesq);
        l1.add(bTodos);
        l1.add(lblNomeCliente);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Cliente (código):"), c);
        c.gridx = 1; p.add(l1, c);

        JPanel l0 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l0.add(cbSituacao);
        l0.add(new JLabel("   Ordem:"));
        l0.add(cbOrdem);
        linha++;
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Pedidos:"), c);
        c.gridx = 1; p.add(l0, c);

        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l2.add(txtProduto);
        l2.add(new JLabel("   "));
        l2.add(ckSemTipo);
        l2.add(bTipos);
        c.gridx = 0; c.gridy = linha + 1; p.add(new JLabel("Produto (código ou descrição):"), c);
        c.gridx = 1; p.add(l2, c);
        c.gridx = 1; c.gridy = linha + 2; p.add(ckExtras, c);
        return linha + 3;
    }

    @Override protected String validar() {
        String cli = txtCliente.getText().trim();
        if (!cli.isEmpty() && !cli.matches("\\d{1,9}")) return "Código do cliente inválido (somente números) ou deixe vazio.";
        return null;
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        FichaClientesRepository.Filtro f = new FichaClientesRepository.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        String cli = txtCliente.getText().trim();
        f.idCliente = cli.isEmpty() ? 0 : Integer.parseInt(cli);
        f.produto = txtProduto.getText();
        f.incluirSemTipo = ckSemTipo.isSelected();
        f.equipamentosCrediario = ckExtras.isSelected();
        int s = cbSituacao.getSelectedIndex();
        f.situacao = s == 1 ? ProdutosAgrupadosRepository.Situacao.FATURADOS
                : s == 2 ? ProdutosAgrupadosRepository.Situacao.NAO_FATURADOS : ProdutosAgrupadosRepository.Situacao.TODOS;
        int o = cbOrdem.getSelectedIndex();
        f.ordem = o == 1 ? FichaClientesRepository.Ordem.VALOR : o == 2 ? FichaClientesRepository.Ordem.LITROS : FichaClientesRepository.Ordem.NOME;
        return new FichaClientesRepository().gerar(f);
    }
}
