package faturamento;

import fiscal.ConfigFiscal;
import fiscal.DestinatarioNfe;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * MODULO FATURAMENTO (independente do PDV).
 *
 *  Parte de cima ....... pesquisa dos pedidos do crediario por cliente, com filtros (em aberto, emitidos,
 *                        a receber, pagos) e outras opcoes ao lado.
 *  Embaixo, esquerda ... pedidos disponiveis (sem nota e sem cupom) -> clicar para selecionar.
 *  Embaixo, direita .... pedidos selecionados para faturar; clicando no pedido mostra os itens.
 *  Botoes .............. Verificar Erros | Pre-visualizar Nota | Dados da Nota / Emitir NF-e.
 */
public class ModuloFaturamento extends JPanel {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String usuario;
    private final Runnable abrirClientes;
    private final Runnable abrirProdutos;
    private final FaturamentoRepository repo = new FaturamentoRepository();
    private final EmissorFaturamentoService emissor = new EmissorFaturamentoService();

    // ---- pesquisa ----
    private final JTextField txtCodCliente = new JTextField(6);
    private final JTextField txtNomeCliente = new JTextField(28);
    private final JTextField txtPedido = new JTextField(10);
    private final JTextField txtDataIni = new JTextField(9);
    private final JTextField txtDataFim = new JTextField(9);
    private final JCheckBox chkSomenteCrediario = new JCheckBox("Somente crediário", true);
    private final JCheckBox chkEmAberto = new JCheckBox("Em aberto (sem nota / cupom)", true);
    private final JCheckBox chkEmitidos = new JCheckBox("Já emitidos (NF-e / NFC-e)", false);
    private final JCheckBox chkAReceber = new JCheckBox("A receber", true);
    private final JCheckBox chkPagos = new JCheckBox("Pagos (quitados)", true);
    private int idClienteFiltro = 0;

    // ---- listas ----
    private final List<PedidoFat> disponiveis = new ArrayList<>();
    private final List<PedidoFat> selecionados = new ArrayList<>();
    private final Map<Long, List<ItemFat>> itensPorPedido = new HashMap<>();

    private final DefaultTableModel mDisp = new DefaultTableModel(
            new String[]{"✓", "Pedido", "Data", "Cliente", "Valor (R$)", "Pago (R$)", "Financeiro", "Nota / Cupom"}, 0) {
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 && r < disponiveis.size() && !disponiveis.get(r).bloqueado; }
    };
    private final JTable tbDisp = new JTable(mDisp);
    private final JLabel lblDisp = new JLabel(" ");

    private final DefaultTableModel mSel = new DefaultTableModel(
            new String[]{"Pedido", "Data", "Cliente", "Valor (R$)", "Itens", "Financeiro"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tbSel = new JTable(mSel);
    private final JLabel lblSel = new JLabel(" ");

    /** Coluna da observacao opcional do item (vai na nota em "informacoes adicionais do produto"). */
    private static final int COL_OBS = 9;
    static final String[] OBS_SUGESTOES = {"", "CONSIGNADO", "COM DEFEITO", "TROCA", "BRINDE"};
    /** Observacao escolhida por item: chave "pedido|posicao do item no pedido". Sobrevive as releituras do banco. */
    private final Map<String, String> obsItens = new HashMap<>();

    private final DefaultTableModel mItens = new DefaultTableModel(
            new String[]{"Pedido", "Código", "Descrição", "Un", "Qtd", "Vl. unit.", "Total", "NCM", "Situação", "Observação (opcional)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c == COL_OBS; }
        @Override public void setValueAt(Object v, int r, int c) {
            if (c == COL_OBS && r >= 0 && r < itensExibidos.size()) {
                String obs = v == null ? "" : v.toString().trim().toUpperCase();
                if (obs.length() > 60) obs = obs.substring(0, 60);
                ItemFat it = itensExibidos.get(r);
                it.observacao = obs;
                String chave = chaveObs(it);
                if (chave != null) { if (obs.isEmpty()) obsItens.remove(chave); else obsItens.put(chave, obs); }
                v = obs;
            }
            super.setValueAt(v, r, c);
        }
    };
    private final JTable tbItens = new JTable(mItens);
    private final List<ItemFat> itensExibidos = new ArrayList<>();
    private final JCheckBox chkTodosItens = new JCheckBox("Mostrar itens de todos os pedidos selecionados");
    private final JLabel lblItens = UiFat.rotuloForte("Itens a faturar", 12, UiFat.AZUL_ESCURO);

    private final JLabel lblStatus = new JLabel(" ");

    public ModuloFaturamento(String usuario, Runnable abrirTelaClientes, Runnable abrirTelaProdutos) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "DESCONHECIDO" : usuario.trim();
        this.abrirClientes = abrirTelaClientes;
        this.abrirProdutos = abrirTelaProdutos;

        setLayout(new BorderLayout(0, 0));
        setBackground(UiFat.FUNDO);
        add(criarCabecalho(), BorderLayout.NORTH);

        JPanel centro = new JPanel(new BorderLayout(0, 6));
        centro.setOpaque(false);
        centro.setBorder(new EmptyBorder(6, 8, 0, 8));
        centro.add(criarPesquisa(), BorderLayout.NORTH);

        JSplitPane direita = new JSplitPane(JSplitPane.VERTICAL_SPLIT, criarSelecionados(), criarItens());
        direita.setResizeWeight(0.45);
        direita.setBorder(null);
        JSplitPane divisao = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, criarDisponiveis(), direita);
        divisao.setResizeWeight(0.47);
        divisao.setBorder(null);
        centro.add(divisao, BorderLayout.CENTER);
        add(centro, BorderLayout.CENTER);
        add(criarAcoes(), BorderLayout.SOUTH);

        txtDataIni.setText(LocalDate.now().minusDays(90).format(DATA));
        txtDataFim.setText(LocalDate.now().format(DATA));
        instalarAtalhos();

        // cria as tabelas do modulo na primeira abertura (so tabelas novas)
        try (java.sql.Connection c = repo.conexao()) {
            FaturamentoRepository.garantirEstrutura(c);
        } catch (Exception e) {
            lblStatus.setText("Atenção: não foi possível preparar as tabelas do faturamento: " + e.getMessage());
        }
    }

    // =====================================================================
    // MONTAGEM DA TELA
    // =====================================================================
    private JComponent criarCabecalho() {
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(UiFat.AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel t = UiFat.rotuloForte("MÓDULO FATURAMENTO", 18, Color.WHITE);
        JLabel s = UiFat.rotuloForte("Faturar pedidos do crediário em NF-e (modelo 55)", 12, new Color(170, 190, 212));
        JPanel txt = new JPanel(new GridLayout(2, 1));
        txt.setOpaque(false);
        txt.add(t);
        txt.add(s);
        topo.add(txt, BorderLayout.WEST);
        String amb;
        try {
            ConfigFiscal.carregar();
            amb = "1".equals(ConfigFiscal.AMBIENTE.trim()) ? "PRODUÇÃO" : "HOMOLOGAÇÃO";
        } catch (Exception e) {
            amb = "configuração fiscal não carregada";
        }
        JLabel a = UiFat.rotuloForte("Ambiente NF-e: " + amb + "   |   Usuário: " + usuario, 12, new Color(200, 215, 230));
        topo.add(a, BorderLayout.EAST);
        return topo;
    }

    private JComponent criarPesquisa() {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setBorder(BorderFactory.createCompoundBorder(UiFat.titulo("Pesquisa de pedidos"), new EmptyBorder(2, 6, 4, 6)));

        JPanel filtros = new JPanel(new GridLayout(3, 1, 0, 2));
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        l1.add(UiFat.rotulo("Cliente:"));
        txtCodCliente.setToolTipText("Código do cliente (Enter)");
        l1.add(txtCodCliente);
        txtNomeCliente.setToolTipText("Digite parte do nome ou CPF/CNPJ e tecle Enter para pesquisar");
        l1.add(txtNomeCliente);
        JButton bBusca = UiFat.botaoLeve("Buscar cliente...");
        JButton bLimpaCli = UiFat.botaoLeve("Todos");
        bLimpaCli.setToolTipText("Pesquisar pedidos de todos os clientes");
        l1.add(bBusca);
        l1.add(bLimpaCli);
        l1.add(Box.createHorizontalStrut(12));
        l1.add(UiFat.rotuloForte("Nº pedido / cód. barras:", 12, UiFat.VERDE));
        txtPedido.setToolTipText("Leia o código de barras do pedido (ou digite o número e tecle Enter): o pedido vai direto para o faturamento");
        txtPedido.setFont(new Font(UiFat.FONTE, Font.BOLD, 14));
        l1.add(txtPedido);

        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        l2.add(UiFat.rotulo("Período:"));
        l2.add(txtDataIni);
        l2.add(UiFat.rotulo("até"));
        l2.add(txtDataFim);
        l2.add(Box.createHorizontalStrut(12));
        l2.add(chkSomenteCrediario);

        JPanel l3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        l3.add(UiFat.rotuloForte("Mostrar:", 12, UiFat.AZUL_ESCURO));
        l3.add(chkEmAberto);
        l3.add(chkEmitidos);
        l3.add(new JSeparator(SwingConstants.VERTICAL));
        l3.add(chkAReceber);
        l3.add(chkPagos);
        JButton bPesq = UiFat.botao("Pesquisar (F5)", UiFat.AZUL);
        l3.add(Box.createHorizontalStrut(10));
        l3.add(bPesq);

        filtros.add(l1);
        filtros.add(l2);
        filtros.add(l3);
        p.add(filtros, BorderLayout.CENTER);

        // ---- outras opcoes, ao lado ----
        JPanel opc = new JPanel(new GridLayout(0, 1, 0, 4));
        opc.setBorder(UiFat.titulo("Outras opções"));
        JButton bNotas = UiFat.botaoLeve("Notas emitidas / reimprimir DANFE");
        JButton bImprimir = UiFat.botaoLeve("Imprimir pedido");
        JButton bMarcar = UiFat.botaoLeve("Marcar como já faturado");
        JButton bDesmarcar = UiFat.botaoLeve("Desfazer marcação");
        bMarcar.setToolTipText("Tira os pedidos marcados da lista de em aberto sem emitir nota (ex.: faturado em outro sistema)");
        JButton bDevolucao = UiFat.botao("Devolução de compra (NF-e ao fornecedor)", UiFat.LARANJA);
        bDevolucao.setToolTipText("Emite a NF-e de devolução de mercadoria ao fornecedor, a partir da nota de compra (Entrada de NF-e)");
        bDevolucao.addActionListener(e -> DialogoDevolucaoCompra.abrir(this, usuario));
        opc.add(bDevolucao);
        opc.add(bNotas);
        opc.add(bImprimir);
        opc.add(bMarcar);
        opc.add(bDesmarcar);
        p.add(opc, BorderLayout.EAST);

        bBusca.addActionListener(e -> escolherCliente(txtNomeCliente.getText()));
        txtNomeCliente.addActionListener(e -> escolherCliente(txtNomeCliente.getText()));
        txtCodCliente.addActionListener(e -> clientePorCodigo());
        bLimpaCli.addActionListener(e -> { idClienteFiltro = 0; txtCodCliente.setText(""); txtNomeCliente.setText(""); pesquisar(); });
        txtPedido.addActionListener(e -> lancarPedidoPeloCodigo());
        // ao abrir o modulo o cursor ja fica no campo do codigo de barras
        txtPedido.addAncestorListener(new javax.swing.event.AncestorListener() {
            @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) {
                SwingUtilities.invokeLater(txtPedido::requestFocusInWindow);
            }
            @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });
        bPesq.addActionListener(e -> pesquisar());
        bNotas.addActionListener(e -> { if (DialogoNotasEmitidas.mostrar(this, idClienteFiltro, emissor, usuario)) pesquisar(); });
        bImprimir.addActionListener(e -> imprimirPedido());
        bMarcar.addActionListener(e -> marcarComoFaturado());
        bDesmarcar.addActionListener(e -> desfazerMarcacao());
        return p;
    }

    private JComponent criarDisponiveis() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(UiFat.titulo("Pedidos em aberto — sem nota e sem cupom (clique para selecionar)"));
        UiFat.estilizar(tbDisp);
        tbDisp.setAutoCreateRowSorter(false);
        UiFat.larguras(tbDisp, 28, 65, 115, 200, 85, 85, 95, 150);
        tbDisp.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                setHorizontalAlignment(c == 4 || c == 5 ? RIGHT : LEFT);
                if (r < disponiveis.size()) {
                    PedidoFat pf = disponiveis.get(r);
                    if (!sel) comp.setBackground(pf.bloqueado ? UiFat.LINHA_BLOQUEADA : Color.WHITE);
                    comp.setForeground(pf.bloqueado ? UiFat.CINZA : Color.BLACK);
                    if (c == 6 && !pf.bloqueado) {
                        comp.setForeground(pf.situacao == PedidoFat.SituacaoFinanceira.A_RECEBER ? UiFat.LARANJA
                                : pf.situacao == PedidoFat.SituacaoFinanceira.PARCIAL ? new Color(138, 109, 0) : UiFat.VERDE);
                    }
                }
                return comp;
            }
        });
        p.add(new JScrollPane(tbDisp), BorderLayout.CENTER);

        JPanel sul = new JPanel(new BorderLayout());
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton bMarcarTodos = UiFat.botaoLeve("Marcar todos");
        JButton bAdd = UiFat.botao("Adicionar marcados  >>", UiFat.VERDE);
        bt.add(bMarcarTodos);
        bt.add(bAdd);
        sul.add(lblDisp, BorderLayout.WEST);
        sul.add(bt, BorderLayout.EAST);
        p.add(sul, BorderLayout.SOUTH);

        bAdd.addActionListener(e -> adicionarMarcados());
        bMarcarTodos.addActionListener(e -> {
            boolean algumDesmarcado = false;
            for (int i = 0; i < disponiveis.size(); i++) if (!disponiveis.get(i).bloqueado && !Boolean.TRUE.equals(mDisp.getValueAt(i, 0))) algumDesmarcado = true;
            for (int i = 0; i < disponiveis.size(); i++) if (!disponiveis.get(i).bloqueado) mDisp.setValueAt(algumDesmarcado, i, 0);
            atualizarRodapeDisp();
        });
        mDisp.addTableModelListener(e -> { if (e.getColumn() == 0) atualizarRodapeDisp(); });
        tbDisp.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int r = tbDisp.rowAtPoint(e.getPoint());
                if (r < 0) return;
                if (e.getClickCount() == 2) {
                    PedidoFat pf = disponiveis.get(r);
                    if (pf.bloqueado) {
                        avisarPedidoBloqueado(pf.idVenda, pf.idCliente, pf.documento);
                        return;
                    }
                    List<PedidoFat> um = new ArrayList<>();
                    um.add(pf);
                    adicionar(um);
                }
            }
        });
        return p;
    }

    private JComponent criarSelecionados() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(UiFat.titulo("Pedidos selecionados para faturar (clique no pedido para ver os itens)"));
        UiFat.estilizar(tbSel);
        tbSel.setAutoCreateRowSorter(false);
        UiFat.larguras(tbSel, 65, 115, 220, 90, 50, 95);
        UiFat.direita(tbSel, 3, 4);
        p.add(new JScrollPane(tbSel), BorderLayout.CENTER);
        JPanel sul = new JPanel(new BorderLayout());
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton bRem = UiFat.botaoLeve("<<  Remover");
        JButton bLimpar = UiFat.botaoLeve("Limpar");
        bt.add(bRem);
        bt.add(bLimpar);
        lblSel.setFont(new Font(UiFat.FONTE, Font.BOLD, 13));
        sul.add(lblSel, BorderLayout.WEST);
        sul.add(bt, BorderLayout.EAST);
        p.add(sul, BorderLayout.SOUTH);
        bRem.addActionListener(e -> removerSelecionado());
        bLimpar.addActionListener(e -> { selecionados.clear(); atualizarSelecionados(); atualizarDisponiveis(); });
        tbSel.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mostrarItens(); });
        tbSel.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) removerSelecionado(); }
        });
        return p;
    }

    private JComponent criarItens() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(UiFat.titulo("Itens a serem faturados"));
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(lblItens, BorderLayout.WEST);
        topo.add(chkTodosItens, BorderLayout.EAST);
        p.add(topo, BorderLayout.NORTH);
        UiFat.estilizar(tbItens);
        tbItens.setAutoCreateRowSorter(false);
        UiFat.larguras(tbItens, 55, 65, 250, 35, 55, 75, 80, 75, 150, 150);
        // Observacao opcional do item: lista com sugestoes, mas aceita texto livre
        JComboBox<String> cbObs = new JComboBox<>(OBS_SUGESTOES);
        cbObs.setEditable(true);
        tbItens.getColumnModel().getColumn(COL_OBS).setCellEditor(new DefaultCellEditor(cbObs));
        tbItens.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tbItens.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                setHorizontalAlignment(c >= 4 && c <= 6 ? RIGHT : LEFT);
                if (!sel && r < itensExibidos.size()) {
                    comp.setBackground(problemaItem(itensExibidos.get(r)).isEmpty() ? Color.WHITE : UiFat.LINHA_ERRO);
                }
                return comp;
            }
        });
        tbItens.setToolTipText("Duplo clique em um item com problema abre o cadastro do produto. "
                + "Na última coluna escolha uma observação opcional (Consignado, Com defeito, Troca, Brinde ou digite).");
        p.add(new JScrollPane(tbItens), BorderLayout.CENTER);
        chkTodosItens.addActionListener(e -> mostrarItens());
        tbItens.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                int r = tbItens.rowAtPoint(e.getPoint());
                if (r < 0 || r >= itensExibidos.size()) return;
                if (tbItens.columnAtPoint(e.getPoint()) == COL_OBS) return;   // coluna da observacao: so edita
                ItemFat it = itensExibidos.get(r);
                if (!it.produtoCadastrado) {
                    if (abrirProdutos != null && JOptionPane.showConfirmDialog(ModuloFaturamento.this,
                            "Produto " + it.codigoProduto + " não está no cadastro. Abrir a tela de Produtos?", "Produto",
                            JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) abrirProdutos.run();
                    return;
                }
                Pendencia pend = new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, it.descricao,
                        problemaItem(it).isEmpty() ? "Conferir cadastro" : problemaItem(it));
                if (DialogoCorrigirCadastro.corrigir(ModuloFaturamento.this, pend, abrirClientes, abrirProdutos)) recarregarItens();
            }
        });
        return p;
    }

    private JComponent criarAcoes() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(Color.WHITE);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiFat.BORDA),
                new EmptyBorder(8, 12, 8, 12)));
        lblStatus.setFont(new Font(UiFat.FONTE, Font.PLAIN, 12));
        lblStatus.setForeground(UiFat.CINZA);
        p.add(lblStatus, BorderLayout.CENTER);
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bt.setOpaque(false);
        JButton bVer = UiFat.botao("Verificar Erros (F6)", UiFat.LARANJA);
        JButton bPrev = UiFat.botao("Pré-visualizar Nota (F7)", UiFat.AZUL);
        JButton bEmitir = UiFat.botao("Dados da Nota / Emitir NF-e (F8)", UiFat.VERDE);
        bt.add(bVer);
        bt.add(bPrev);
        bt.add(bEmitir);
        p.add(bt, BorderLayout.EAST);
        bVer.addActionListener(e -> verificarErros());
        bPrev.addActionListener(e -> previsualizar(null));
        bEmitir.addActionListener(e -> abrirDadosDaNota());
        return p;
    }

    private void instalarAtalhos() {
        InputMap im = getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        ActionMap am = getActionMap();
        atalho(im, am, KeyEvent.VK_F5, "fat_pesq", this::pesquisar);
        atalho(im, am, KeyEvent.VK_F6, "fat_ver", this::verificarErros);
        atalho(im, am, KeyEvent.VK_F7, "fat_prev", () -> previsualizar(null));
        atalho(im, am, KeyEvent.VK_F8, "fat_emit", this::abrirDadosDaNota);
    }

    private static void atalho(InputMap im, ActionMap am, int tecla, String nome, Runnable r) {
        im.put(KeyStroke.getKeyStroke(tecla, 0), nome);
        am.put(nome, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { r.run(); }
        });
    }

    // =====================================================================
    // PESQUISA
    // =====================================================================
    private void escolherCliente(String filtro) {
        FaturamentoRepository.ClienteResumo c = DialogoBuscaCliente.escolher(this, filtro);
        if (c == null) return;
        definirCliente(c.id, c.nome);
    }

    private void clientePorCodigo() {
        String cod = txtCodCliente.getText().replaceAll("[^0-9]", "");
        if (cod.isEmpty()) { escolherCliente(""); return; }
        try {
            List<FaturamentoRepository.ClienteResumo> l = repo.buscarClientes(cod);
            for (FaturamentoRepository.ClienteResumo c : l) {
                if (String.valueOf(c.id).equals(cod)) { definirCliente(c.id, c.nome); return; }
            }
            JOptionPane.showMessageDialog(this, "Cliente " + cod + " não encontrado.", "Cliente", JOptionPane.WARNING_MESSAGE);
        } catch (Exception e) {
            UiFat.erro(this, "Cliente", e);
        }
    }

    private void definirCliente(int id, String nome) {
        idClienteFiltro = id;
        txtCodCliente.setText(String.valueOf(id));
        txtNomeCliente.setText(nome);
        pesquisar();
    }

    private LocalDate lerData(JTextField tf) throws Exception {
        String s = tf.getText().trim();
        if (s.isEmpty()) return null;
        try {
            return LocalDate.parse(s, DATA);
        } catch (Exception e) {
            tf.requestFocusInWindow();
            throw new Exception("Data inválida: " + s + " (use dd/mm/aaaa)");
        }
    }

    public void pesquisar() {
        FaturamentoRepository.Filtro f = new FaturamentoRepository.Filtro();
        try {
            f.idCliente = idClienteFiltro;
            f.dataInicial = lerData(txtDataIni);
            f.dataFinal = lerData(txtDataFim);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Pesquisa", JOptionPane.WARNING_MESSAGE);
            return;
        }
        f.somenteCrediario = chkSomenteCrediario.isSelected();
        f.semDocumento = chkEmAberto.isSelected();
        f.comDocumento = chkEmitidos.isSelected();
        f.aReceber = chkAReceber.isSelected();
        f.pagos = chkPagos.isSelected();
        if (!f.semDocumento && !f.comDocumento) { chkEmAberto.setSelected(true); f.semDocumento = true; }
        if (!f.aReceber && !f.pagos) { chkAReceber.setSelected(true); chkPagos.setSelected(true); f.aReceber = f.pagos = true; }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            List<PedidoFat> lista = repo.listarPedidos(f);
            disponiveis.clear();
            disponiveis.addAll(lista);
            // pedidos ja selecionados que agora tem documento saem da selecao
            List<Long> bloqueadosAgora = new ArrayList<>();
            for (PedidoFat p : lista) if (p.bloqueado) bloqueadosAgora.add(p.idVenda);
            selecionados.removeIf(s -> bloqueadosAgora.contains(s.idVenda));
            atualizarDisponiveis();
            atualizarSelecionados();
            lblStatus.setText(lista.isEmpty() ? "Nenhum pedido encontrado com esses filtros."
                    : lista.size() + " pedido(s) encontrado(s)." + (lista.size() >= 3000 ? " (limite de 3000 — refine a pesquisa)" : ""));
        } catch (Exception e) {
            UiFat.erro(this, "Pesquisar pedidos", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    // =====================================================================
    // LEITURA DO CODIGO DE BARRAS DO PEDIDO
    // =====================================================================
    /**
     * Numero do pedido lido pelo leitor (ou digitado + Enter): o pedido vai direto para a grade
     * "Pedidos selecionados para faturar". Nao depende dos filtros de periodo/situacao.
     */
    private boolean naoPerguntarForaCrediario = false;

    /** Lanca o pedido direto na lista para faturar (usado pelo fechamento do PDV, botao NF-e). */
    public void lancarPedido(long numero) {
        naoPerguntarForaCrediario = true;
        try {
            txtPedido.setText(String.valueOf(numero));
            lancarPedidoPeloCodigo();
        } finally {
            naoPerguntarForaCrediario = false;
        }
    }

    /**
     * Abre o modulo de Nota Fiscal (Faturamento) numa janela, ja com o pedido lancado para emitir a NF-e.
     * Chamado pelo botao "NF-e" do fechamento da venda.
     */
    public static void abrirComPedido(Component pai, String usuario, long idVenda) {
        Window dono = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(dono, "Nota Fiscal (NF-e) - Pedido " + idVenda, Dialog.ModalityType.APPLICATION_MODAL);
        ModuloFaturamento m = new ModuloFaturamento(usuario, null, null);
        d.setContentPane(m);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.setSize(1280, 760);
        d.setLocationRelativeTo(dono);
        SwingUtilities.invokeLater(() -> m.lancarPedido(idVenda));
        d.setVisible(true);
    }

    private void lancarPedidoPeloCodigo() {
        String cod = txtPedido.getText().replaceAll("[^0-9]", "");
        txtPedido.setText("");
        txtPedido.requestFocusInWindow();
        if (cod.isEmpty()) return;
        if (cod.length() > 18) { avisoLeitura("Código lido inválido: " + cod); return; }
        long numero = Long.parseLong(cod);
        if (numero <= 0) { avisoLeitura("Código lido inválido: " + cod); return; }
        if (estaSelecionado(numero)) {
            Toolkit.getDefaultToolkit().beep();
            lblStatus.setText("Pedido " + numero + " já está na lista para faturar.");
            selecionarNaGrade(numero);
            return;
        }

        FaturamentoRepository.Filtro f = new FaturamentoRepository.Filtro();
        f.numeroPedido = numero;
        f.somenteCrediario = false;
        f.semDocumento = f.comDocumento = f.aReceber = f.pagos = true;
        PedidoFat ped;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            List<PedidoFat> l = repo.listarPedidos(f);
            ped = l.isEmpty() ? null : l.get(0);
        } catch (Exception e) {
            UiFat.erro(this, "Leitura do pedido", e);
            return;
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }

        if (ped == null) { avisoLeitura("Pedido " + numero + " não encontrado."); return; }
        if (ped.bloqueado) {
            Toolkit.getDefaultToolkit().beep();
            lblStatus.setText("Pedido " + numero + " já possui documento: " + ped.documento);
            avisarPedidoBloqueado(numero, ped.idCliente, ped.documento);
            return;
        }
        if (!ped.crediario && !naoPerguntarForaCrediario) {
            int op = JOptionPane.showConfirmDialog(this, "Pedido " + numero + " não é de crediário (pagamento: "
                            + (ped.formaPagamento.isEmpty() ? "não informado" : ped.formaPagamento) + ").\nFaturar mesmo assim?",
                    "Pedido fora do crediário", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) { txtPedido.requestFocusInWindow(); return; }
        }
        if (!selecionados.isEmpty() && selecionados.get(0).idCliente != ped.idCliente) {
            avisoLeitura("Pedido " + numero + " é do cliente " + ped.idCliente + " - " + ped.nomeCliente + ".\n"
                    + "Os pedidos da lista são do cliente " + selecionados.get(0).idCliente + " - " + selecionados.get(0).nomeCliente
                    + ".\nUma NF-e é para um único cliente: emita esta nota primeiro ou limpe a lista.");
            return;
        }

        // Primeiro pedido lido: a pesquisa passa a ser desse cliente (mostra os outros pedidos dele em aberto)
        if (selecionados.isEmpty() && idClienteFiltro != ped.idCliente) {
            idClienteFiltro = ped.idCliente;
            txtCodCliente.setText(String.valueOf(ped.idCliente));
            txtNomeCliente.setText(ped.nomeCliente);
            pesquisar();
        }
        List<PedidoFat> um = new ArrayList<>();
        um.add(ped);
        adicionar(um);
        if (estaSelecionado(numero)) {
            selecionarNaGrade(numero);
            lblStatus.setText("Pedido " + numero + " lançado para faturamento (R$ " + UiFat.moeda(ped.valorTotal) + "). "
                    + "Leia o próximo pedido ou tecle F6 para verificar erros.");
        }
        txtPedido.requestFocusInWindow();
    }

    /**
     * Pedido bloqueado por documento. Se for nota do faturamento ainda NAO autorizada (PENDENTE / SEM RESPOSTA /
     * VERIFICAR - "(conferir)"), oferece abrir "Notas emitidas" para liberar os pedidos.
     */
    private void avisarPedidoBloqueado(long idVenda, int idCliente, String documento) {
        String doc = documento == null ? "" : documento;
        if (!doc.contains("(conferir)")) {
            JOptionPane.showMessageDialog(this, "Pedido " + idVenda + " já possui documento:\n" + doc + "\nNão será faturado de novo.",
                    "Pedido já faturado", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] opcoes = {"Abrir Notas emitidas", "Fechar"};
        int op = JOptionPane.showOptionDialog(this,
                "Pedido " + idVenda + " está preso à " + doc + ".\n\n"
                        + "Essa nota NÃO foi autorizada (ficou pendente, por exemplo por erro na tributação).\n"
                        + "Para faturar de novo:\n"
                        + "  1. Abra \"Notas emitidas\" e selecione essa NF-e;\n"
                        + "  2. Clique em \"Conferido: NÃO autorizada (liberar pedidos)\";\n"
                        + "  3. Corrija o erro e emita novamente.\n\n"
                        + "Se a nota aparecer como AUTORIZADA no portal da NF-e, NÃO libere.",
                "Pedido com nota pendente", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, opcoes, opcoes[0]);
        if (op == 0 && DialogoNotasEmitidas.mostrar(this, idCliente, emissor, usuario)) pesquisar();
    }

    private void avisoLeitura(String msg) {
        Toolkit.getDefaultToolkit().beep();
        lblStatus.setText(msg.replace("\n", " "));
        JOptionPane.showMessageDialog(this, msg, "Leitura do pedido", JOptionPane.WARNING_MESSAGE);
        txtPedido.requestFocusInWindow();
    }

    private void selecionarNaGrade(long numero) {
        for (int i = 0; i < selecionados.size(); i++) {
            if (selecionados.get(i).idVenda == numero) {
                tbSel.setRowSelectionInterval(i, i);
                tbSel.scrollRectToVisible(tbSel.getCellRect(i, 0, true));
                return;
            }
        }
    }

    private boolean estaSelecionado(long id) {
        for (PedidoFat p : selecionados) if (p.idVenda == id) return true;
        return false;
    }

    private void atualizarDisponiveis() {
        // os que ja foram para a direita nao aparecem na esquerda
        List<PedidoFat> visiveis = new ArrayList<>();
        for (PedidoFat p : disponiveis) if (!estaSelecionado(p.idVenda)) visiveis.add(p);
        disponiveis.clear();
        disponiveis.addAll(visiveis);
        mDisp.setRowCount(0);
        for (PedidoFat p : disponiveis) {
            mDisp.addRow(new Object[]{false, p.idVenda, UiFat.data(p.data), p.idCliente + " - " + p.nomeCliente,
                    UiFat.moeda(p.valorTotal), UiFat.moeda(p.valorPago), p.situacao.descricao,
                    p.temDocumento() ? p.documento : "—"});
        }
        atualizarRodapeDisp();
    }

    private void atualizarRodapeDisp() {
        int marcados = 0, livres = 0;
        BigDecimal tot = BigDecimal.ZERO, totMarc = BigDecimal.ZERO;
        for (int i = 0; i < disponiveis.size(); i++) {
            PedidoFat p = disponiveis.get(i);
            if (p.bloqueado) continue;
            livres++;
            tot = tot.add(p.valorTotal);
            if (Boolean.TRUE.equals(mDisp.getValueAt(i, 0))) { marcados++; totMarc = totMarc.add(p.valorTotal); }
        }
        lblDisp.setText(livres + " em aberto  |  R$ " + UiFat.moeda(tot)
                + (marcados > 0 ? "     Marcados: " + marcados + " (R$ " + UiFat.moeda(totMarc) + ")" : ""));
    }

    // =====================================================================
    // SELECAO
    // =====================================================================
    private void adicionarMarcados() {
        List<PedidoFat> marcados = new ArrayList<>();
        for (int i = 0; i < disponiveis.size(); i++) {
            if (Boolean.TRUE.equals(mDisp.getValueAt(i, 0)) && !disponiveis.get(i).bloqueado) marcados.add(disponiveis.get(i));
        }
        if (marcados.isEmpty()) {
            int r = tbDisp.getSelectedRow();
            if (r >= 0 && !disponiveis.get(r).bloqueado) marcados.add(disponiveis.get(r));
        }
        if (marcados.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Marque (✓) os pedidos em aberto ou dê duplo clique no pedido.", "Selecionar",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        adicionar(marcados);
    }

    private void adicionar(List<PedidoFat> novos) {
        if (emissor.aguardandoConferencia()) {
            JOptionPane.showMessageDialog(this, "A NF-e " + emissor.getNumeroPendente() + " (pedidos " + emissor.getPedidosEmAndamento()
                            + ") ficou sem resposta.\nEmita novamente com os mesmos pedidos (o sistema consulta a SEFAZ antes) antes de trocar a seleção.",
                    "Nota em andamento", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int cliente = selecionados.isEmpty() ? novos.get(0).idCliente : selecionados.get(0).idCliente;
        List<PedidoFat> ok = new ArrayList<>();
        List<Long> outroCliente = new ArrayList<>();
        for (PedidoFat p : novos) {
            if (p.idCliente != cliente) outroCliente.add(p.idVenda);
            else if (!estaSelecionado(p.idVenda)) ok.add(p);
        }
        if (!outroCliente.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Uma NF-e é para um único cliente.\nPedidos de outro cliente não foram adicionados: "
                    + outroCliente, "Clientes diferentes", JOptionPane.WARNING_MESSAGE);
        }
        if (ok.isEmpty()) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            for (PedidoFat p : ok) {
                itensPorPedido.put(p.idVenda, itensComObs(p.idVenda));
                selecionados.add(p);
            }
        } catch (Exception e) {
            UiFat.erro(this, "Itens do pedido", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        atualizarDisponiveis();
        atualizarSelecionados();
        tbSel.setRowSelectionInterval(selecionados.size() - 1, selecionados.size() - 1);
    }

    private void removerSelecionado() {
        int[] linhas = tbSel.getSelectedRows();
        if (linhas.length == 0) return;
        if (emissor.aguardandoConferencia()) {
            JOptionPane.showMessageDialog(this, "Há uma NF-e sem resposta para estes pedidos. Emita novamente ou confira no painel.",
                    "Nota em andamento", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<PedidoFat> remover = new ArrayList<>();
        for (int r : linhas) remover.add(selecionados.get(r));
        selecionados.removeAll(remover);
        if (tbItens.isEditing()) tbItens.getCellEditor().cancelCellEditing();
        for (PedidoFat p : remover) {
            itensPorPedido.remove(p.idVenda);
            obsItens.keySet().removeIf(k -> k.startsWith(p.idVenda + "|"));
            disponiveis.add(p);
        }
        disponiveis.sort((a, b) -> Long.compare(a.idVenda, b.idVenda));
        atualizarDisponiveis();
        atualizarSelecionados();
    }

    private void atualizarSelecionados() {
        int sel = tbSel.getSelectedRow();
        mSel.setRowCount(0);
        BigDecimal tot = BigDecimal.ZERO;
        for (PedidoFat p : selecionados) {
            List<ItemFat> its = itensPorPedido.get(p.idVenda);
            mSel.addRow(new Object[]{p.idVenda, UiFat.data(p.data), p.idCliente + " - " + p.nomeCliente, UiFat.moeda(p.valorTotal),
                    its == null ? 0 : its.size(), p.situacao.descricao});
            tot = tot.add(p.valorTotal);
        }
        lblSel.setText(selecionados.isEmpty() ? "Nenhum pedido selecionado"
                : selecionados.size() + " pedido(s)  |  Total R$ " + UiFat.moeda(tot));
        lblSel.setForeground(selecionados.isEmpty() ? UiFat.CINZA : UiFat.VERDE);
        if (sel >= 0 && sel < selecionados.size()) tbSel.setRowSelectionInterval(sel, sel);
        mostrarItens();
    }

    private void mostrarItens() {
        itensExibidos.clear();
        int r = tbSel.getSelectedRow();
        boolean todos = chkTodosItens.isSelected() || r < 0;
        if (todos) {
            for (PedidoFat p : selecionados) {
                List<ItemFat> l = itensPorPedido.get(p.idVenda);
                if (l != null) itensExibidos.addAll(l);
            }
            lblItens.setText(selecionados.isEmpty() ? "Itens a faturar" : "Itens de todos os pedidos selecionados");
        } else {
            PedidoFat p = selecionados.get(r);
            List<ItemFat> l = itensPorPedido.get(p.idVenda);
            if (l != null) itensExibidos.addAll(l);
            lblItens.setText("Itens do pedido " + p.idVenda);
        }
        mItens.setRowCount(0);
        int comProblema = 0;
        BigDecimal tot = BigDecimal.ZERO;
        for (ItemFat it : itensExibidos) {
            String prob = problemaItem(it);
            if (!prob.isEmpty()) comProblema++;
            tot = tot.add(it.valorTotal);
            mItens.addRow(new Object[]{it.idVenda, it.codigoNota(), it.descricao,
                    it.unidade, UiFat.QTD.format(it.quantidade), UiFat.moeda(it.valorUnitario), UiFat.moeda(it.valorTotal),
                    it.ncm.isEmpty() ? "—" : it.ncm, prob.isEmpty() ? "OK" : prob, it.observacao});
        }
        if (!itensExibidos.isEmpty()) {
            lblItens.setText(lblItens.getText() + "  —  " + itensExibidos.size() + " item(ns), R$ " + UiFat.moeda(tot)
                    + (comProblema > 0 ? "  —  " + comProblema + " com problema" : ""));
        }
        lblItens.setForeground(comProblema > 0 ? UiFat.VERMELHO : UiFat.AZUL_ESCURO);
    }

    static String problemaItem(ItemFat it) {
        if (!it.produtoCadastrado) return "Produto não cadastrado";
        List<String> p = new ArrayList<>();
        if (!fiscal.EmissorNfceService.ncmValido(it.ncm)) p.add(it.ncm.isEmpty() ? "Sem NCM" : "NCM inválido");
        if (it.quantidade.signum() <= 0) p.add("Qtd zerada");
        if (it.valorUnitario.signum() <= 0) p.add("Unitário zerado");
        if (it.valorTotal.signum() <= 0) p.add("Total zerado");
        return String.join(", ", p);
    }

    /** Chave da observacao do item: pedido + posicao do item dentro do pedido. */
    private String chaveObs(ItemFat it) {
        List<ItemFat> l = itensPorPedido.get(it.idVenda);
        if (l == null) return null;
        for (int i = 0; i < l.size(); i++) if (l.get(i) == it) return it.idVenda + "|" + i;
        return null;
    }

    /** Itens do pedido lidos do banco, com as observacoes ja escolhidas na tela. */
    private List<ItemFat> itensComObs(long idVenda) throws Exception {
        List<ItemFat> l = repo.carregarItens(idVenda);
        for (int i = 0; i < l.size(); i++) {
            String obs = obsItens.get(idVenda + "|" + i);
            if (obs != null) l.get(i).observacao = obs;
        }
        return l;
    }

    private void recarregarItens() {
        if (tbItens.isEditing()) tbItens.getCellEditor().stopCellEditing();
        try {
            for (PedidoFat p : selecionados) itensPorPedido.put(p.idVenda, itensComObs(p.idVenda));
        } catch (Exception e) {
            UiFat.erro(this, "Itens", e);
        }
        atualizarSelecionados();
    }

    // =====================================================================
    // VERIFICAR / PREVIA / EMITIR
    // =====================================================================
    /** Tudo que a verificacao precisa, lido de novo do banco (para refletir correcoes de cadastro). */
    private static class Contexto {
        List<PedidoFat> pedidos;
        List<ItemFat> itens = new ArrayList<>();
        DestinatarioNfe dest;
        String erroDest;
        BigDecimal total;
    }

    private Contexto contexto() {
        if (tbItens.isEditing()) tbItens.getCellEditor().stopCellEditing();   // grava a observacao que esta sendo digitada
        Contexto c = new Contexto();
        c.pedidos = new ArrayList<>(selecionados);
        for (PedidoFat p : c.pedidos) {
            try {
                List<ItemFat> l = itensComObs(p.idVenda);
                itensPorPedido.put(p.idVenda, l);
                c.itens.addAll(l);
            } catch (Exception e) {
                List<ItemFat> l = itensPorPedido.get(p.idVenda);
                if (l != null) c.itens.addAll(l);
            }
        }
        if (!c.pedidos.isEmpty() && c.pedidos.get(0).idCliente > 0) {
            try {
                c.dest = repo.carregarDestinatario(c.pedidos.get(0).idCliente);
            } catch (Exception e) {
                c.erroDest = e.getMessage();
            }
        }
        c.total = NfeFaturamentoNotaBuilder.total(c.itens);
        return c;
    }

    private List<Pendencia> validar(Contexto c, DadosNotaFat dados) {
        return ValidadorFaturamento.validar(c.pedidos, c.itens, c.dest, c.erroDest, dados);
    }

    private boolean temSelecao() {
        if (selecionados.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Selecione pelo menos um pedido (lado esquerdo) para faturar.", "Faturamento",
                    JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        return true;
    }

    public void verificarErros() {
        if (!temSelecao()) return;
        mostrarErros(null);
    }

    /** Mostra a verificacao (com os dados da nota, se informados). Retorna true se nao ha erro. */
    private boolean mostrarErros(DadosNotaFat dados) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        Contexto c;
        List<Pendencia> lista;
        try {
            c = contexto();
            lista = validar(c, dados);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        boolean alterou = DialogoErros.mostrar(this, lista, () -> validar(contexto(), dados),
                () -> previsualizar(dados), abrirClientes, abrirProdutos);
        if (alterou) recarregarItens();
        else atualizarSelecionados();
        return !ValidadorFaturamento.temErro(validar(contexto(), dados));
    }

    /** Dados padrao da nota (usados na pre-visualizacao antes da tela "Dados da Nota"). */
    private DadosNotaFat dadosPadrao(Contexto c) {
        DadosNotaFat d = new DadosNotaFat();
        try { ConfigFiscal.carregar(); } catch (Exception ignored) { }
        boolean fora = c.dest != null && c.dest.uf.trim().length() == 2 && !c.dest.uf.trim().equalsIgnoreCase(ConfigFiscal.UF);
        d.cfop = fora ? "6102" : "5102";
        d.consumidorFinal = c.dest == null || c.dest.indicadorIe() != 1;
        boolean temSaldo = false;
        for (PedidoFat p : c.pedidos) if (p.saldoDevedor().signum() > 0) temSaldo = true;
        if (temSaldo) {
            d.indicadorPagamento = 1;
            d.formaPagamento = "05";
            d.descricaoCondicao = "CREDIÁRIO DA LOJA";
            d.gerarParcelas(c.total, 1, LocalDate.now().plusDays(30), 30);
        } else {
            d.indicadorPagamento = 0;
            d.formaPagamento = "01";
            d.descricaoCondicao = "À VISTA - DINHEIRO";
        }
        return d;
    }

    public void previsualizar(DadosNotaFat dadosInformados) {
        if (!temSelecao()) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            Contexto c = contexto();
            DadosNotaFat d = dadosInformados != null ? dadosInformados : dadosPadrao(c);
            List<Pendencia> pend = validar(c, dadosInformados);
            List<ItemFat> itensNota = NfeFaturamentoNotaBuilder.itensDaNota(c.itens, d.agruparItensIguais);
            List<Long> ids = new ArrayList<>();
            for (PedidoFat p : c.pedidos) ids.add(p.idVenda);
            String html = PreviaNotaHtml.gerar(emissor.numeroPrevisto(), c.dest, itensNota, d, ids, pend);
            Callable<File> danfe = c.dest == null ? null : () -> emissor.previaDanfe(c.pedidos, c.itens, c.dest, d);
            Callable<String> json = c.dest == null ? null : () -> emissor.jsonPrevio(c.pedidos, c.itens, c.dest, d);
            setCursor(Cursor.getDefaultCursor());
            new DialogoPrevia(SwingUtilities.getWindowAncestor(this), html, danfe, json).setVisible(true);
        } catch (Exception e) {
            UiFat.erro(this, "Pré-visualização", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    public void abrirDadosDaNota() {
        if (!temSelecao()) return;
        Contexto c;
        List<Pendencia> pend;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            c = contexto();
            pend = validar(c, null);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        if (ValidadorFaturamento.temErro(pend)) {
            JOptionPane.showMessageDialog(this, "Existem erros que impedem a emissão. Corrija-os primeiro.", "Verificar erros",
                    JOptionPane.WARNING_MESSAGE);
            if (!mostrarErros(null)) return;
            c = contexto();
        }
        if (c.dest == null) return;
        final Contexto ctx = c;
        DialogoDadosNota dlg = new DialogoDadosNota(SwingUtilities.getWindowAncestor(this), ctx.pedidos, ctx.total, ctx.dest,
                dados -> mostrarErros(dados),
                dados -> previsualizar(dados),
                dados -> emitir(dados));
        dlg.setVisible(true);
    }

    /** Emite a NF-e. Retorna true se autorizada (fecha a tela de dados). */
    private boolean emitir(DadosNotaFat dados) {
        Contexto c = contexto();
        List<Pendencia> pend = validar(c, dados);
        if (ValidadorFaturamento.temErro(pend)) {
            mostrarErros(dados);
            return false;
        }
        // guarda a observacao da nota no cliente: volta preenchida no proximo faturamento
        if (!c.pedidos.isEmpty()) repo.salvarObsCliente(c.pedidos.get(0).idCliente, dados.observacao, usuario);
        Window dono = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        EmissorFaturamentoService.Resultado r = executarComEspera(dono != null ? dono : SwingUtilities.getWindowAncestor(this),
                "Transmitindo a NF-e para a SEFAZ... aguarde.",
                () -> emissor.emitir(c.pedidos, c.itens, c.dest, dados, usuario));
        if (r == null) return false;

        if (r.autorizada) {
            lblStatus.setText("NF-e " + r.numero + " AUTORIZADA — chave " + r.chave);
            if (r.pdf != null) imprimirOuAbrir(r.pdf);
            // Mensagem com o botao "Enviar por e-mail" (DANFE + XML para o e-mail do cliente da nota)
            email.EnvioEmail.oferecerEnvio(dono, "NF-e autorizada", "NF-e " + r.numero + " AUTORIZADA!\n\nChave: " + r.chave
                            + "\nProtocolo: " + r.protocolo
                            + (r.pdf == null ? "\n\nO DANFE não foi baixado agora: use 'Notas emitidas / reimprimir DANFE'." : ""),
                    email.EnvioEmail.documento(email.ConfigEmail.Tipo.NFE, String.valueOf(r.numero))
                            .cliente(c.pedidos.isEmpty() ? 0 : c.pedidos.get(0).idCliente, c.dest == null ? "" : c.dest.nome,
                                    c.dest == null ? "" : c.dest.email)
                            .campo("chave", r.chave)
                            .anexo(r.pdf)
                            .anexo(emissor.xmlDaNota(r.chave)));
            selecionados.clear();
            itensPorPedido.clear();
            obsItens.clear();
            pesquisar();
            SwingUtilities.invokeLater(txtPedido::requestFocusInWindow); // pronto para ler o proximo pedido
            return true;
        }
        JTextArea ta = new JTextArea(String.join("\n\n", r.erros), 10, 70);
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        ta.setEditable(false);
        JOptionPane.showMessageDialog(dono, new JScrollPane(ta), "NF-e " + (r.numero > 0 ? r.numero + " " : "") + "não autorizada",
                JOptionPane.ERROR_MESSAGE);
        lblStatus.setText("NF-e não autorizada: " + (r.erros.isEmpty() ? "" : r.erros.get(0)));
        return false;
    }

    private void imprimirOuAbrir(File pdf) {
        try {
            Desktop d = Desktop.getDesktop();
            if ("IMPRIMIR".equals(ConfigFiscal.IMPRESSAO_NFE) && d.isSupported(Desktop.Action.PRINT) && pdf.getName().endsWith(".pdf")) {
                d.print(pdf);
            } else {
                d.open(pdf);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "DANFE salvo em:\n" + pdf.getAbsolutePath(), "DANFE", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /** Executa em segundo plano mostrando uma janela de espera (modal). */
    private static <T> T executarComEspera(Window dono, String mensagem, Callable<T> tarefa) {
        JDialog espera = new JDialog(dono, "Aguarde", Dialog.ModalityType.APPLICATION_MODAL);
        espera.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel p = new JPanel(new BorderLayout(10, 10));
        p.setBorder(new EmptyBorder(18, 22, 18, 22));
        p.add(UiFat.rotuloForte(mensagem, 13, UiFat.AZUL_ESCURO), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar, BorderLayout.CENTER);
        espera.setContentPane(p);
        espera.pack();
        espera.setLocationRelativeTo(dono);
        final Object[] resultado = new Object[1];
        final Throwable[] erro = new Throwable[1];
        SwingWorker<Void, Void> w = new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                try { resultado[0] = tarefa.call(); } catch (Throwable t) { erro[0] = t; }
                return null;
            }
            @Override protected void done() { espera.dispose(); }
        };
        w.execute();
        espera.setVisible(true); // bloqueia ate o done()
        if (erro[0] != null) {
            UiFat.erro(dono, "Faturamento", erro[0]);
            return null;
        }
        @SuppressWarnings("unchecked") T t = (T) resultado[0];
        return t;
    }

    // =====================================================================
    // OUTRAS OPCOES
    // =====================================================================
    private List<PedidoFat> marcadosOuSelecionadoNaEsquerda(boolean somenteLivres) {
        List<PedidoFat> l = new ArrayList<>();
        for (int i = 0; i < disponiveis.size(); i++) {
            if (Boolean.TRUE.equals(mDisp.getValueAt(i, 0)) && (!somenteLivres || !disponiveis.get(i).bloqueado)) l.add(disponiveis.get(i));
        }
        if (l.isEmpty()) {
            int r = tbDisp.getSelectedRow();
            if (r >= 0 && (!somenteLivres || !disponiveis.get(r).bloqueado)) l.add(disponiveis.get(r));
        }
        return l;
    }

    private void imprimirPedido() {
        long id = 0;
        int r = tbSel.getSelectedRow();
        if (r >= 0 && tbSel.isFocusOwner()) id = selecionados.get(r).idVenda;
        if (id == 0) {
            int l = tbDisp.getSelectedRow();
            if (l >= 0) id = disponiveis.get(l).idVenda;
            else if (r >= 0) id = selecionados.get(r).idVenda;
        }
        if (id == 0) {
            JOptionPane.showMessageDialog(this, "Selecione um pedido na lista.", "Imprimir pedido", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            visao.ImpressaoPedido.visualizarEImprimir(this, id);
        } catch (Throwable t) {
            UiFat.erro(this, "Imprimir pedido", t);
        }
    }

    private void marcarComoFaturado() {
        List<PedidoFat> l = marcadosOuSelecionadoNaEsquerda(true);
        if (l.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Marque (✓) os pedidos em aberto que já foram faturados por fora.", "Marcar",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        StringBuilder ids = new StringBuilder();
        for (PedidoFat p : l) ids.append(ids.length() > 0 ? ", " : "").append(p.idVenda);
        String motivo = JOptionPane.showInputDialog(this, "Pedidos: " + ids + "\n\nMotivo (ex.: NF-e 123 emitida em outro sistema):",
                "Marcar como já faturado", JOptionPane.QUESTION_MESSAGE);
        if (motivo == null) return;
        if (motivo.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Informe o motivo.", "Marcar", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            Map<Integer, List<PedidoFat>> porCliente = new LinkedHashMap<>();
            for (PedidoFat p : l) porCliente.computeIfAbsent(p.idCliente, k -> new ArrayList<>()).add(p);
            for (List<PedidoFat> grupo : porCliente.values()) repo.marcarComoFaturado(grupo, motivo.trim(), usuario);
            pesquisar();
        } catch (Exception e) {
            UiFat.erro(this, "Marcar como faturado", e);
        }
    }

    private void desfazerMarcacao() {
        List<PedidoFat> l = marcadosOuSelecionadoNaEsquerda(false);
        List<PedidoFat> manuais = new ArrayList<>();
        for (PedidoFat p : l) if ("Marcado como faturado".equals(p.documento)) manuais.add(p);
        if (manuais.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Selecione um pedido 'Marcado como faturado'.\n"
                            + "(Deixe marcada a opção 'Já emitidos' para ver esses pedidos.)\n\n"
                            + "Notas emitidas pela SEFAZ não podem ser desfeitas aqui.", "Desfazer marcação",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            for (PedidoFat p : manuais) repo.desfazerMarcacao(p.idVenda);
            pesquisar();
        } catch (Exception e) {
            UiFat.erro(this, "Desfazer marcação", e);
        }
    }
}
