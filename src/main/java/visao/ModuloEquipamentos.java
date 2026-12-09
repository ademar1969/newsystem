package visao;

import estoque.ClienteBusca;
import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.ClienteComEquipamento;
import estoque.EquipamentoRepository.Movimento;
import estoque.EquipamentoRepository.Produto;
import estoque.EquipamentoRepository.Unidade;
import estoque.VendaEquipamentoSync;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Controle de equipamentos por unidade (comodato): chopeiras, barris, freezers...
 *
 *  VERDE    = disponível no estoque
 *  VERMELHO = está com cliente
 *
 * Pode ser aberta pelo Cadastro de Produtos (botão "Equipamentos") ou pelo menu:
 *     new ModuloEquipamentos(usuario, null).setVisible(true);
 */
public class ModuloEquipamentos extends JFrame {

    private static final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    private static final Color SAP_BLUE_HEADER = new Color(24, 76, 120);
    private static final Color SAP_BG_LIGHT = new Color(245, 247, 250);
    private static final Color VERDE = new Color(198, 239, 206);
    private static final Color VERDE_SEL = new Color(120, 200, 135);
    private static final Color VERDE_TXT = new Color(0, 110, 30);
    private static final Color VERMELHO = new Color(255, 199, 206);
    private static final Color VERMELHO_SEL = new Color(230, 120, 130);
    private static final Color VERMELHO_TXT = new Color(170, 0, 0);
    private static final Color AZUL_FORN = new Color(204, 224, 255), AZUL_FORN_SEL = new Color(110, 150, 220), AZUL_FORN_TXT = new Color(0, 60, 150);
    private static final Font FONT_LABEL = new Font("SansSerif", Font.BOLD, 14);
    private static final Font FONT_FIELD = new Font("SansSerif", Font.PLAIN, 14);
    private static final SimpleDateFormat FMT_DATA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private static final String TODOS_PRODUTOS = "(Todos os equipamentos)";
    private static final String[] FILTRO_STATUS = {"Todos", "Disponíveis (verde)", "Com cliente (vermelho)", "Na fábrica / fornecedor (azul)"};

    private final EquipamentoRepository repo;
    private final String usuarioAtual;
    private final VendaEquipamentoSync sincronizador;
    private final JLabel lblPendencias = new JLabel(" ");
    private List<String> pendencias = new ArrayList<>();
    private final JComboBox<Object> cbProduto = new JComboBox<>();
    private final JComboBox<String> cbStatus = new JComboBox<>(FILTRO_STATUS);
    private final JTextField txtCliente = new JTextField(18);
    private final JLabel lblTotal = new JLabel();
    private final JLabel lblDisponiveis = new JLabel();
    private final JLabel lblComCliente = new JLabel();
    private final ModeloUnidades modelo = new ModeloUnidades();
    private final JTable tabela = new JTable(modelo);
    private boolean carregandoFiltros = false;

    public ModuloEquipamentos(String usuario, Integer controleInicial) {
        this.repo = new EquipamentoRepository(usuario);
        this.usuarioAtual = usuario;
        this.sincronizador = new VendaEquipamentoSync(usuario);

        setTitle("AGGM SD - Controle de Equipamentos (Comodato)");
        setSize(1200, 700);
        setMinimumSize(new Dimension(1000, 550));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(criarTopo(), BorderLayout.NORTH);

        JPanel centro = new JPanel(new BorderLayout(5, 5));
        centro.setBackground(SAP_BG_LIGHT);
        centro.setBorder(new EmptyBorder(6, 8, 6, 8));
        centro.add(criarFiltros(), BorderLayout.NORTH);
        centro.add(criarGrid(), BorderLayout.CENTER);
        add(centro, BorderLayout.CENTER);
        add(criarBotoes(), BorderLayout.SOUTH);

        configurarAtalhos();

        // Ao voltar para esta aba (ou janela), recarrega: pega produtos recém-cadastrados e vendas novas
        getRootPane().addHierarchyListener(new java.awt.event.HierarchyListener() {
            private boolean primeiraVez = true;
            @Override public void hierarchyChanged(java.awt.event.HierarchyEvent e) {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) return;
                if (!getRootPane().isShowing()) return;
                if (primeiraVez) { primeiraVez = false; return; }
                SwingUtilities.invokeLater(() -> recarregarTudo());
            }
        });
        sincronizarVendas(true);   // traz as vendas do PDV antes de mostrar a lista
        carregarProdutos(controleInicial);
        atualizar();
    }

    // =========================================================================
    // MONTAGEM DA TELA
    // =========================================================================
    private JPanel criarTopo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BLUE_DARK);
        p.setPreferredSize(new Dimension(800, 45));
        p.setBorder(new EmptyBorder(8, 15, 8, 15));
        JLabel titulo = new JLabel("CONTROLE DE EQUIPAMENTOS EM COMODATO");
        titulo.setFont(new Font("SansSerif", Font.BOLD, 16));
        titulo.setForeground(Color.WHITE);
        JLabel legenda = new JLabel("Verde = disponível   |   Vermelho = com cliente");
        legenda.setFont(new Font("SansSerif", Font.ITALIC, 12));
        legenda.setForeground(Color.LIGHT_GRAY);
        p.add(titulo, BorderLayout.WEST);
        p.add(legenda, BorderLayout.EAST);
        return p;
    }

    private JPanel criarFiltros() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BG_LIGHT);
        p.setBorder(borda(" FILTROS "));

        JPanel campos = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        campos.setBackground(SAP_BG_LIGHT);
        cbProduto.setFont(FONT_FIELD);
        cbProduto.setPrototypeDisplayValue("0000 - CHOPEIRA ELETRICA 200 LITROS 1 TORNEIRA GELO");
        cbStatus.setFont(FONT_FIELD);
        txtCliente.setFont(FONT_FIELD);

        campos.add(label("Equipamento:"));
        campos.add(cbProduto);
        campos.add(label("Situação:"));
        campos.add(cbStatus);
        campos.add(label("Cliente:"));
        campos.add(txtCliente);
        JButton btnAtualizar = botao("Atualizar", SAP_BLUE_HEADER);
        btnAtualizar.addActionListener(e -> recarregarTudo());
        campos.add(btnAtualizar);

        cbProduto.addActionListener(e -> { if (!carregandoFiltros) atualizar(); });
        cbStatus.addActionListener(e -> atualizar());
        txtCliente.addActionListener(e -> atualizar());

        JPanel resumo = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 2));
        resumo.setBackground(SAP_BG_LIGHT);
        lblTotal.setFont(FONT_LABEL);
        lblDisponiveis.setFont(FONT_LABEL);
        lblDisponiveis.setForeground(VERDE_TXT);
        lblComCliente.setFont(FONT_LABEL);
        lblComCliente.setForeground(VERMELHO_TXT);
        resumo.add(lblTotal);
        resumo.add(lblDisponiveis);
        resumo.add(lblComCliente);
        JLabel dica = new JLabel("  Duplo clique: verde = enviar  |  vermelho = devolver   •   Ctrl/Shift + clique seleciona várias");
        dica.setForeground(Color.DARK_GRAY);
        resumo.add(dica);

        lblPendencias.setFont(new Font("SansSerif", Font.BOLD, 13));
        lblPendencias.setForeground(new Color(200, 100, 0));
        lblPendencias.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lblPendencias.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { mostrarPendencias(); }
        });
        JPanel pPend = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        pPend.setBackground(SAP_BG_LIGHT);
        pPend.add(lblPendencias);

        JPanel sul = new JPanel(new BorderLayout());
        sul.setBackground(SAP_BG_LIGHT);
        sul.add(resumo, BorderLayout.NORTH);
        sul.add(pPend, BorderLayout.SOUTH);

        p.add(campos, BorderLayout.NORTH);
        p.add(sul, BorderLayout.SOUTH);
        return p;
    }

    private JScrollPane criarGrid() {
        tabela.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tabela.setRowHeight(26);
        tabela.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tabela.setDefaultRenderer(Object.class, new RenderizadorSituacao());
        tabela.setDefaultRenderer(Integer.class, new RenderizadorSituacao());
        tabela.setDefaultRenderer(Long.class, new RenderizadorSituacao());
        javax.swing.table.TableRowSorter<ModeloUnidades> ordenador = new javax.swing.table.TableRowSorter<>(modelo);
        java.util.List<RowSorter.SortKey> chaves = new ArrayList<>();
        chaves.add(new RowSorter.SortKey(2, SortOrder.ASCENDING)); // Descrição
        chaves.add(new RowSorter.SortKey(3, SortOrder.ASCENDING)); // Identificação
        ordenador.setSortKeys(chaves);
        ordenador.setSortsOnUpdates(true);
        tabela.setRowSorter(ordenador);

        int[] larguras = {115, 90, 300, 110, 100, 70, 260, 125, 45, 90, 180};
        for (int i = 0; i < larguras.length; i++) {
            tabela.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        }

        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                int linha = tabela.rowAtPoint(e.getPoint());
                if (linha < 0) return;
                tabela.setRowSelectionInterval(linha, linha);
                Unidade u = modelo.get(tabela.convertRowIndexToModel(linha));
                if (u.semUnidade()) novaUnidade(u.controle);
                else if (u.disponivel()) enviarParaCliente();
                else devolverSelecionadas();
            }
        });
        JScrollPane sp = new JScrollPane(tabela);
        // 1.16.0: coluna fixa "Nº" à esquerda, 1, 2, 3... na ordem em que as linhas aparecem
        // (segue a ordenação e o filtro; fica fora do modelo para não mudar os índices das colunas)
        sp.setRowHeaderView(criarColunaNumero());
        JLabel cantoNumero = new JLabel("Nº", SwingConstants.CENTER);
        cantoNumero.setFont(tabela.getTableHeader().getFont());
        cantoNumero.setBorder(UIManager.getBorder("TableHeader.cellBorder"));
        sp.setCorner(JScrollPane.UPPER_LEFT_CORNER, cantoNumero);
        return sp;
    }

    private JTable criarColunaNumero() {
        AbstractTableModel m = new AbstractTableModel() {
            @Override public int getRowCount() { return tabela.getRowCount(); }
            @Override public int getColumnCount() { return 1; }
            @Override public Object getValueAt(int r, int c) { return r + 1; }
        };
        JTable num = new JTable(m);
        num.setFocusable(false);
        num.setRowSelectionAllowed(false);
        num.setFont(tabela.getFont());
        num.setRowHeight(tabela.getRowHeight());
        num.setGridColor(tabela.getGridColor());
        num.setBackground(new Color(236, 239, 244));
        num.setTableHeader(null);
        DefaultTableCellRenderer centro = new DefaultTableCellRenderer();
        centro.setHorizontalAlignment(SwingConstants.CENTER);
        num.setDefaultRenderer(Object.class, centro);
        num.getColumnModel().getColumn(0).setPreferredWidth(42);
        num.setPreferredScrollableViewportSize(new Dimension(42, 0));
        // clique no número seleciona a linha correspondente da grade
        num.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                int r = num.rowAtPoint(e.getPoint());
                if (r >= 0 && r < tabela.getRowCount()) tabela.setRowSelectionInterval(r, r);
            }
        });
        // atualiza a contagem quando a grade muda (recarregar, filtrar, ordenar)
        tabela.getRowSorter().addRowSorterListener(e -> m.fireTableDataChanged());
        modelo.addTableModelListener(e -> m.fireTableDataChanged());
        return num;
    }

    private JPanel criarBotoes() {
        // 1.9.4: 11 botões em 2 linhas (numa linha só, em tela menor, os da ponta sumiam)
        JPanel p = new JPanel(new GridLayout(2, 0, 6, 6));
        p.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        p.setBackground(SAP_BG_LIGHT);

        JButton btnNova = botao("Nova Unidade", SAP_BLUE_HEADER);
        JButton btnEnviar = botao("Enviar p/ Cliente (F5)", new Color(180, 40, 40));
        JButton btnDevolver = botao("Devolver Selecionadas (F6)", new Color(40, 140, 60));
        JButton btnDevolverTodas = botao("Devolver Todas do Cliente (F7)", new Color(30, 110, 50));
        JButton btnHistorico = botao("Histórico (F8)", SAP_BLUE_DARK);
        JButton btnExcluir = botao("Excluir Unidade", Color.DARK_GRAY);
        JButton btnFabrica = botao("Enviar p/ Fábrica", new Color(30, 80, 170));
        btnFabrica.setToolTipText("Unidades VERDES selecionadas vão para a fábrica / fornecedor (ex.: barril para encher): saem do estoque");
        btnFabrica.addActionListener(e -> enviarParaFabrica());
        JButton btnRetornoFabrica = botao("Retorno da Fábrica", new Color(20, 60, 130));
        btnRetornoFabrica.setToolTipText("Unidades AZUIS selecionadas voltaram da fábrica: entram no estoque de novo");
        btnRetornoFabrica.addActionListener(e -> retornoDaFabrica());
        JButton btnPlaca = botao("Placa de Ativo", new Color(90, 60, 140));
        btnPlaca.setToolTipText("Informar ou alterar a placa de ativo fixo (patrimônio) da unidade selecionada");
        btnPlaca.addActionListener(e -> alterarPlacaAtivo());
        JButton btnPedidoA4 = botao("Ordem de Entrega A4", new Color(214, 96, 20));
        btnPedidoA4.setToolTipText("Pedido A4 em PDF da venda da unidade selecionada (com data de retorno e termo de comodato)");
        btnPedidoA4.addActionListener(e -> emitirPedidoA4());
        JButton btnAgenda = botao("Datas / Agenda (F9)", new Color(0, 121, 107));
        btnAgenda.setToolTipText("Entrega prevista, dia do evento e retirada das unidades VERMELHAS selecionadas (vão para o Calendário)");
        btnAgenda.addActionListener(e -> agendarSelecionadas());
        JButton btnEtiqueta = botao("Etiqueta (cód. barras)", new Color(55, 71, 79));
        btnEtiqueta.setToolTipText("Etiqueta com o código de barras das unidades selecionadas (chopeira, cilindro, barril...)");
        btnEtiqueta.addActionListener(e -> etiqueta.EtiquetaEquipamento.perguntarEImprimir(this, usuarioAtual, selecionadas()));
        JButton btnKit = botao("Ficha / Kit", new Color(121, 85, 72));
        btnKit.setToolTipText("O que vai junto com este equipamento (engate, mangueiras, cilindro de CO2, transformador...)");
        btnKit.addActionListener(e -> abrirFichaKit());
        JButton btnRelatorio = botao("Relatório (lista)", new Color(69, 90, 100));
        btnRelatorio.setToolTipText("Lista simples em PDF (ex.: só as chopeiras) do que está na grade, com Nº, código, descrição, situação e cliente");
        btnRelatorio.addActionListener(e -> {
            List<Unidade> linhas = new ArrayList<>();
            for (int i = 0; i < tabela.getRowCount(); i++) linhas.add(modelo.get(tabela.convertRowIndexToModel(i)));
            RelatorioEquipamentosLista.perguntarEGerar(this, linhas);
        });
        JButton btnFechar = botao("Fechar", Color.GRAY);

        btnNova.addActionListener(e -> novaUnidade());
        btnEnviar.addActionListener(e -> enviarParaCliente());
        btnDevolver.addActionListener(e -> devolverSelecionadas());
        btnDevolverTodas.addActionListener(e -> devolverTodasDoCliente());
        btnHistorico.addActionListener(e -> mostrarHistorico());
        btnExcluir.addActionListener(e -> excluirUnidade());
        btnFechar.addActionListener(e -> dispose());

        p.add(btnNova);
        p.add(btnEnviar);
        p.add(btnDevolver);
        p.add(btnDevolverTodas);
        p.add(btnAgenda);
        p.add(btnFabrica);
        p.add(btnRetornoFabrica);
        p.add(btnHistorico);
        p.add(btnPedidoA4);
        p.add(btnPlaca);
        p.add(btnEtiqueta);
        p.add(btnKit);
        p.add(btnRelatorio);
        p.add(btnExcluir);
        p.add(btnFechar);
        return p;
    }

    private void configurarAtalhos() {
        JRootPane raiz = getRootPane();
        atalho(raiz, KeyEvent.VK_F5, "enviar", this::enviarParaCliente);
        atalho(raiz, KeyEvent.VK_F6, "devolver", this::devolverSelecionadas);
        atalho(raiz, KeyEvent.VK_F7, "devolverTodas", this::devolverTodasDoCliente);
        atalho(raiz, KeyEvent.VK_F8, "historico", this::mostrarHistorico);
        atalho(raiz, KeyEvent.VK_F9, "agenda", this::agendarSelecionadas);
        atalho(raiz, KeyEvent.VK_ESCAPE, "fechar", this::dispose);
    }

    private static void atalho(JComponent comp, int tecla, String nome, Runnable acao) {
        comp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), nome);
        comp.getActionMap().put(nome, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { acao.run(); }
        });
    }

    // =========================================================================
    // CARGA DE DADOS
    // =========================================================================
    private void carregarProdutos(Integer selecionar) {
        carregandoFiltros = true;
        try {
            Object atual = cbProduto.getSelectedItem();
            cbProduto.removeAllItems();
            cbProduto.addItem(TODOS_PRODUTOS);
            List<Produto> produtos = repo.produtosControlados();
            boolean achou = false;
            for (Produto p : produtos) cbProduto.addItem(p);

            if (selecionar != null) {
                for (Produto p : produtos) {
                    if (p.controle == selecionar) { cbProduto.setSelectedItem(p); achou = true; break; }
                }
                if (!achou) {
                    // produto ainda sem unidades: entra na lista para já poder cadastrar
                    Produto p = repo.buscarProduto(selecionar);
                    if (p != null) { cbProduto.addItem(p); cbProduto.setSelectedItem(p); }
                }
            } else if (atual instanceof Produto) {
                for (Produto p : produtos) {
                    if (p.controle == ((Produto) atual).controle) { cbProduto.setSelectedItem(p); break; }
                }
            }
        } catch (Exception e) {
            erro("Erro ao carregar equipamentos", e);
        } finally {
            carregandoFiltros = false;
        }
    }

    private Integer produtoFiltro() {
        Object o = cbProduto.getSelectedItem();
        return (o instanceof Produto) ? ((Produto) o).controle : null;
    }

    private String statusFiltro() {
        switch (cbStatus.getSelectedIndex()) {
            case 1: return EquipamentoRepository.DISPONIVEL;
            case 2: return EquipamentoRepository.EM_CLIENTE;
            case 3: return EquipamentoRepository.NO_FORNECEDOR;
            default: return null;
        }
    }

    private void atualizar() {
        try {
            List<Unidade> dados = repo.listar(produtoFiltro(), statusFiltro(), txtCliente.getText());

            // produtos controlados ainda SEM unidade também aparecem (linha amarela)
            List<Unidade> semUnidade = repo.produtosSemUnidade(produtoFiltro());
            if (statusFiltro() == null && txtCliente.getText().trim().isEmpty()) dados.addAll(semUnidade);
            modelo.setDados(dados);

            // resumo sempre do produto inteiro (independente do filtro de situação/cliente)
            List<Unidade> todas = repo.listar(produtoFiltro(), null, null);
            int disp = 0, cli = 0;
            for (Unidade u : todas) {
                if (u.disponivel()) disp++;
                else if (u.comCliente()) cli++;
            }
            lblTotal.setText("Total: " + todas.size()
                    + (semUnidade.isEmpty() ? "" : "   |   Sem unidade cadastrada: " + semUnidade.size()));
            lblDisponiveis.setText("● Disponíveis: " + disp);
            lblComCliente.setText("● Com cliente: " + cli);
        } catch (Exception e) {
            erro("Erro ao carregar unidades", e);
        }
    }

    /** Unidades selecionadas (as linhas amarelas "sem unidade" ficam de fora). */
    private List<Unidade> selecionadas() {
        List<Unidade> lista = new ArrayList<>();
        for (int linha : tabela.getSelectedRows()) {
            Unidade u = modelo.get(tabela.convertRowIndexToModel(linha));
            if (!u.semUnidade()) lista.add(u);
        }
        return lista;
    }

    /** Linha amarela selecionada (produto controlado sem unidade), ou null. */
    /** 1.10.0: ficha (kit) do produto da unidade selecionada (ou a lista toda). */
    private void abrirFichaKit() {
        Integer controle = null;
        List<Unidade> sel = selecionadas();
        if (!sel.isEmpty()) controle = sel.get(0).controle;
        else if (selecionadaSemUnidade() != null) controle = selecionadaSemUnidade().controle;
        estoque.TelaKitEquipamento.abrirJanela(this, usuarioAtual, controle);
    }

    /** 1.10.0: entrega / evento / retirada das unidades com cliente selecionadas. */
    private void agendarSelecionadas() {
        List<Integer> ids = new ArrayList<>();
        StringBuilder nomes = new StringBuilder();
        Unidade primeira = null;
        for (Unidade u : selecionadas()) {
            if (!u.comCliente()) continue;
            if (primeira == null) primeira = u;
            ids.add(u.id);
            nomes.append(u.identificacao).append(" - ").append(nvl(u.descricao)).append("  →  ").append(nvl(u.clienteNome)).append("\n");
        }
        if (ids.isEmpty()) {
            aviso("Selecione na lista a(s) unidade(s) VERMELHA(S) (com cliente) para marcar as datas.");
            return;
        }
        if (estoque.PainelAgendaEquipamento.editar(this, repo, ids, nomes.toString().trim(),
                primeira.dataEntrega == null ? null : primeira.dataEntrega.toLocalDate(),
                primeira.dataEvento == null ? null : primeira.dataEvento.toLocalDate(),
                primeira.dataRetirada == null ? null : primeira.dataRetirada.toLocalDate())) {
            atualizar();
        }
    }

    private Unidade selecionadaSemUnidade() {
        for (int linha : tabela.getSelectedRows()) {
            Unidade u = modelo.get(tabela.convertRowIndexToModel(linha));
            if (u.semUnidade()) return u;
        }
        return null;
    }

    /** Relê as vendas, a lista de equipamentos (produtos recém-cadastrados) e a grid. */
    private void recarregarTudo() {
        sincronizarVendas(true);
        carregarProdutos(produtoFiltro());
        atualizar();
    }

    // =========================================================================
    // AÇÕES
    // =========================================================================
    private void novaUnidade() {
        Unidade amarela = selecionadaSemUnidade();
        novaUnidade(amarela != null ? Integer.valueOf(amarela.controle) : produtoFiltro());
    }

    private void novaUnidade(Integer controleSugerido) {
        try {
            Integer controle = controleSugerido;
            JTextField txtProduto = new JTextField(controle != null ? String.valueOf(controle) : "", 8);
            JTextField txtIdent = new JTextField(controle != null ? repo.sugerirIdentificacao(controle) : "", 15);
            JTextField txtPlaca = new JTextField(15);
            JTextField txtObs = new JTextField(25);
            JLabel lblDescricao = new JLabel(" ");
            lblDescricao.setForeground(SAP_BLUE_HEADER);

            txtProduto.addActionListener(e -> {
                try {
                    Produto p = repo.buscarProduto(Integer.parseInt(txtProduto.getText().trim()));
                    lblDescricao.setText(p != null ? p.descricao : "Produto não encontrado");
                    if (p != null && txtIdent.getText().trim().isEmpty()) {
                        txtIdent.setText(repo.sugerirIdentificacao(p.controle));
                    }
                } catch (Exception ex) {
                    lblDescricao.setText("Código inválido");
                }
            });
            if (controle != null) {
                Produto pSug = repo.buscarProduto(controle);
                if (pSug != null) lblDescricao.setText(pSug.descricao);
            }

            JPanel painel = new JPanel(new GridLayout(0, 1, 2, 2));
            painel.add(new JLabel("Código do produto (controle) — tecle ENTER para conferir:"));
            painel.add(txtProduto);
            painel.add(lblDescricao);
            painel.add(new JLabel("Identificação da unidade (patrimônio / nº de série):"));
            painel.add(txtIdent);
            painel.add(new JLabel("Placa de ativo fixo (patrimônio da empresa) - opcional:"));
            painel.add(txtPlaca);
            painel.add(new JLabel("Observação (opcional):"));
            painel.add(txtObs);

            int op = JOptionPane.showConfirmDialog(this, painel, "Nova unidade de equipamento",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (op != JOptionPane.OK_OPTION) return;

            int ctrl;
            try {
                ctrl = Integer.parseInt(txtProduto.getText().trim());
            } catch (NumberFormatException ex) {
                aviso("Informe o código (controle) do produto.");
                return;
            }
            Produto p = repo.buscarProduto(ctrl);
            if (p == null) { aviso("Produto " + ctrl + " não encontrado no cadastro."); return; }
            if (txtIdent.getText().trim().isEmpty()) { aviso("Informe a identificação da unidade."); return; }

            repo.cadastrarUnidade(ctrl, txtIdent.getText(), txtPlaca.getText(), txtObs.getText());
            sincronizarVendas(true);   // se havia venda esperando unidade, ela já vai para o cliente
            carregarProdutos(ctrl);
            atualizar();
            JOptionPane.showMessageDialog(this, "Unidade " + txtIdent.getText().trim().toUpperCase()
                    + " cadastrada em " + p.descricao + ".\nO estoque do produto foi atualizado.");
        } catch (Exception e) {
            erro("Não foi possível cadastrar a unidade", e);
        }
    }

    private void enviarParaCliente() {
        List<Unidade> sel = selecionadas();
        List<Integer> ids = new ArrayList<>();
        List<Unidade> locadas = new ArrayList<>();
        StringBuilder nomes = new StringBuilder();
        for (Unidade u : sel) {
            if (!u.disponivel()) { locadas.add(u); continue; }
            ids.add(u.id);
            nomes.append("\n   • ").append(u.identificacao).append(" - ").append(nvl(u.descricao));
        }
        if (ids.isEmpty()) {
            if (sel.isEmpty() && selecionadaSemUnidade() != null) {
                aviso("Este produto ainda não tem unidade cadastrada.\nCadastre a unidade primeiro (Nova Unidade ou duplo clique na linha amarela).");
            } else if (sel.isEmpty()) {
                aviso("Selecione na lista a(s) unidade(s) VERDE(S) que vão para o cliente.");
            } else {
                JOptionPane.showMessageDialog(this,
                        "Este equipamento já está LOCADO e não pode ir para outro cliente:\n\n"
                                + estoque.AvisoEquipamento.descreverLocadas(locadas)
                                + "\nRegistre a devolução primeiro (botão Devolver) ou escolha uma unidade verde.",
                        "Equipamento locado", JOptionPane.WARNING_MESSAGE);
            }
            return;
        }
        if (!locadas.isEmpty()) {
            nomes.append("\n\nIgnoradas (já locadas):\n").append(estoque.AvisoEquipamento.descreverLocadas(locadas));
        }

        DialogoCliente dlg = new DialogoCliente(this, "Enviar " + ids.size() + " equipamento(s) para o cliente",
                "Equipamentos:" + nomes);
        dlg.setVisible(true);
        if (!dlg.confirmado) return;

        try {
            int n = repo.enviar(ids, dlg.clienteId, dlg.clienteNome, dlg.pedido, dlg.obs, dlg.entrega, dlg.evento, dlg.retirada);
            atualizar();
            JOptionPane.showMessageDialog(this, n + " equipamento(s) enviado(s) para " + dlg.clienteNome.toUpperCase()
                    + ".\nO estoque foi baixado.");
        } catch (Exception e) {
            erro("Não foi possível enviar", e);
            atualizar();
        }
    }

    private void devolverSelecionadas() {
        List<Unidade> sel = selecionadas();
        List<Integer> ids = new ArrayList<>();
        StringBuilder nomes = new StringBuilder();
        for (Unidade u : sel) {
            if (!u.comCliente()) continue;
            ids.add(u.id);
            nomes.append("\n   • ").append(u.identificacao).append(" - ").append(nvl(u.descricao))
                    .append("  (").append(u.clienteNome).append(")");
        }
        if (ids.isEmpty()) {
            aviso(sel.isEmpty() ? "Selecione na lista a(s) unidade(s) VERMELHA(S) que voltaram."
                    : "As unidades selecionadas já estão no estoque (verdes).");
            return;
        }
        devolver(ids, "Confirmar a devolução de " + ids.size() + " equipamento(s)?" + nomes);
    }

    // =========================================================================
    // 1.9.4: FÁBRICA / FORNECEDOR (ex.: barril vazio vai para encher)
    // =========================================================================
    /** Envia as unidades VERDES selecionadas para a fábrica: saem do estoque até voltar. */
    private void enviarParaFabrica() {
        List<Unidade> sel = selecionadas();
        List<Integer> ids = new ArrayList<>();
        StringBuilder nomes = new StringBuilder();
        for (Unidade u : sel) {
            if (!u.disponivel()) continue;
            ids.add(u.id);
            nomes.append("\n   • ").append(u.identificacao)
                    .append(u.placaAtivo == null || u.placaAtivo.isEmpty() ? "" : "  (placa " + u.placaAtivo + ")")
                    .append(" - ").append(nvl(u.descricao));
        }
        if (ids.isEmpty()) {
            aviso(sel.isEmpty() ? "Selecione na lista a(s) unidade(s) VERDE(S) que vão para a fábrica (use Ctrl ou Shift para várias)."
                    : "Só unidades disponíveis (verdes) podem ir para a fábrica.");
            return;
        }
        JComboBox<String> cbForn = new JComboBox<>();
        cbForn.setEditable(true);
        cbForn.setFont(FONT_FIELD);
        try { for (String f : repo.fornecedoresUsados()) cbForn.addItem(f); } catch (Exception ignorado) { }
        JTextField txtDoc = new JTextField(15);
        JTextField txtObs = new JTextField(30);
        JTextArea lista = new JTextArea("Enviar " + ids.size() + " unidade(s) para a fábrica / fornecedor?" + nomes
                + "\n\nO estoque baixa " + ids.size() + " e cada unidade fica no extrato (Histórico F8).");
        lista.setEditable(false);
        lista.setOpaque(false);
        lista.setFont(FONT_FIELD);
        JPanel campos = new JPanel(new GridLayout(0, 1, 2, 2));
        campos.add(new JLabel("Fábrica / fornecedor (digite ou escolha):"));
        campos.add(cbForn);
        campos.add(new JLabel("Documento (NF de remessa, romaneio, pedido) - opcional:"));
        campos.add(txtDoc);
        campos.add(new JLabel("Observação (ex.: para encher, manutenção) - opcional:"));
        campos.add(txtObs);
        JPanel painel = new JPanel(new BorderLayout(4, 8));
        painel.add(new JScrollPane(lista) {{ setBorder(null); setPreferredSize(new Dimension(520, Math.min(260, 70 + 18 * ids.size()))); }}, BorderLayout.NORTH);
        painel.add(campos);
        while (true) {
            int op = JOptionPane.showConfirmDialog(this, painel, "Enviar para a fábrica", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.OK_OPTION) return;
            Object f = cbForn.getEditor().getItem();
            if (f == null || f.toString().trim().isEmpty()) { aviso("Informe a fábrica / fornecedor."); continue; }
            try {
                int n = repo.enviarParaFornecedor(ids, f.toString(), txtDoc.getText(), txtObs.getText());
                atualizar();
                JOptionPane.showMessageDialog(this, n + " unidade(s) enviada(s) para " + f.toString().trim().toUpperCase()
                        + ".\nO estoque foi baixado. No retorno, use \"Retorno da Fábrica\".");
            } catch (Exception e) {
                erro("Não foi possível enviar para a fábrica", e);
                atualizar();
            }
            return;
        }
    }

    /** Retorno da fábrica: as unidades AZUIS selecionadas voltam para o estoque. */
    private void retornoDaFabrica() {
        List<Unidade> sel = selecionadas();
        List<Integer> ids = new ArrayList<>();
        StringBuilder nomes = new StringBuilder();
        for (Unidade u : sel) {
            if (!u.noFornecedor()) continue;
            ids.add(u.id);
            nomes.append("\n   • ").append(u.identificacao).append(" - ").append(nvl(u.descricao))
                    .append("  (").append(nvl(u.fornecedorNome)).append(")");
        }
        if (ids.isEmpty()) {
            aviso(sel.isEmpty() ? "Selecione na lista a(s) unidade(s) AZUL(IS) que voltaram da fábrica (filtro \"Na fábrica\")."
                    : "As unidades selecionadas não estão na fábrica.");
            return;
        }
        JTextField txtObs = new JTextField("Cheio", 30);
        JPanel painel = new JPanel(new BorderLayout(4, 6));
        JTextArea t = new JTextArea("Confirmar o retorno de " + ids.size() + " unidade(s) da fábrica?" + nomes
                + "\n\nO estoque volta a somar essas unidades.");
        t.setEditable(false);
        t.setOpaque(false);
        t.setFont(FONT_FIELD);
        painel.add(t, BorderLayout.NORTH);
        JPanel pObs = new JPanel(new BorderLayout(4, 0));
        pObs.add(new JLabel("Observação do retorno (ex.: cheio, vazio, avariado):"), BorderLayout.NORTH);
        pObs.add(txtObs);
        painel.add(pObs, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, painel, "Retorno da fábrica", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE)
                != JOptionPane.YES_OPTION) return;
        try {
            int n = repo.retornarDoFornecedor(ids, txtObs.getText());
            atualizar();
            JOptionPane.showMessageDialog(this, n + " unidade(s) de volta ao estoque.");
        } catch (Exception e) {
            erro("Não foi possível registrar o retorno", e);
            atualizar();
        }
    }

    private void devolverTodasDoCliente() {
        try {
            String cliente = null;
            List<Unidade> sel = selecionadas();
            if (sel.size() == 1 && sel.get(0).comCliente()) {
                cliente = sel.get(0).clienteNome;
            } else {
                List<ClienteComEquipamento> clientes = repo.clientesComEquipamento();
                if (clientes.isEmpty()) { aviso("Nenhum cliente está com equipamento no momento."); return; }
                Object escolha = JOptionPane.showInputDialog(this, "Qual cliente está devolvendo tudo?",
                        "Devolver todas do cliente", JOptionPane.QUESTION_MESSAGE, null,
                        clientes.toArray(), clientes.get(0));
                if (escolha == null) return;
                cliente = ((ClienteComEquipamento) escolha).clienteNome;
            }

            List<Integer> ids = repo.idsComCliente(cliente);
            if (ids.isEmpty()) { aviso("O cliente " + cliente + " não tem equipamentos em aberto."); return; }
            devolver(ids, "Devolver TODOS os " + ids.size() + " equipamento(s) de " + cliente + " para o estoque?");
        } catch (Exception e) {
            erro("Erro ao devolver", e);
        }
    }

    /** 1.9.4: estado da devolução escolhido numa lista fixa; "Outros" deixa digitar. */
    private static final String OUTROS_ESTADO = "Outros (digitar)";
    private static final String[] ESTADOS_DEVOLUCAO = {"Bom estado", "Suja", "Chopeira com defeito", "Quebrada", OUTROS_ESTADO};

    private void devolver(List<Integer> ids, String pergunta) {
        JComboBox<String> cbEstado = new JComboBox<>(ESTADOS_DEVOLUCAO);
        cbEstado.setFont(FONT_FIELD);
        JTextField txtObs = new JTextField(30);
        txtObs.setFont(FONT_FIELD);
        txtObs.setEnabled(false);
        cbEstado.addActionListener(e -> {
            boolean outros = OUTROS_ESTADO.equals(cbEstado.getSelectedItem());
            txtObs.setEnabled(outros);
            if (outros) txtObs.requestFocusInWindow(); else txtObs.setText("");
        });
        JPanel painel = new JPanel(new BorderLayout(4, 6));
        JTextArea texto = new JTextArea(pergunta);
        texto.setEditable(false);
        texto.setOpaque(false);
        texto.setFont(FONT_FIELD);
        painel.add(texto, BorderLayout.NORTH);
        JPanel pObs = new JPanel(new GridLayout(0, 1, 0, 4));
        pObs.add(new JLabel("Estado do equipamento na devolução:"));
        pObs.add(cbEstado);
        pObs.add(new JLabel("Se escolher \"Outros\", descreva:"));
        pObs.add(txtObs);
        painel.add(pObs, BorderLayout.SOUTH);

        String obs;
        while (true) {
            int op = JOptionPane.showConfirmDialog(this, painel, "Devolução", JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            if (OUTROS_ESTADO.equals(cbEstado.getSelectedItem())) {
                obs = txtObs.getText().trim();
                if (obs.isEmpty()) { aviso("Você escolheu \"Outros\": descreva o estado do equipamento."); continue; }
            } else {
                obs = String.valueOf(cbEstado.getSelectedItem());
            }
            break;
        }
        try {
            int n = repo.devolver(ids, obs);
            sincronizarVendas(true);
            atualizar();
            JOptionPane.showMessageDialog(this, n + " equipamento(s) devolvido(s). O estoque foi atualizado.");
        } catch (Exception e) {
            erro("Não foi possível devolver", e);
            atualizar();
        }
    }

    /** 1.9.4: informa / altera a placa de ativo fixo da unidade selecionada (vazio = apaga). */
    private void alterarPlacaAtivo() {
        List<Unidade> sel = selecionadas();
        if (sel.size() != 1 || sel.get(0).semUnidade()) { aviso("Selecione UMA unidade cadastrada para informar a placa de ativo."); return; }
        Unidade u = sel.get(0);
        Object r = JOptionPane.showInputDialog(this, "Placa de ativo fixo da unidade " + u.identificacao
                        + "\n" + nvl(u.descricao) + "\n\n(deixe em branco para apagar)", "Placa de Ativo",
                JOptionPane.PLAIN_MESSAGE, null, null, nvl(u.placaAtivo));
        if (r == null) return;
        try {
            repo.alterarPlacaAtivo(u.id, r.toString());
            atualizar();
        } catch (Exception e) {
            erro("Não foi possível gravar a placa de ativo", e);
        }
    }

    private void excluirUnidade() {
        List<Unidade> sel = selecionadas();
        if (sel.size() != 1) { aviso("Selecione uma unidade para excluir."); return; }
        Unidade u = sel.get(0);
        int op = JOptionPane.showConfirmDialog(this, "Excluir a unidade " + u.identificacao + " ("
                        + nvl(u.descricao) + ")?\nUse só para unidade cadastrada por engano.",
                "Excluir unidade", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return;
        try {
            repo.excluirUnidade(u.id);
            atualizar();
        } catch (Exception e) {
            erro("Não foi possível excluir", e);
        }
    }

    private void mostrarHistorico() {
        try {
            List<Unidade> sel = selecionadas();
            Integer unidadeId = null;
            String cliente = txtCliente.getText().trim();
            String titulo = "Histórico de movimentações";
            if (sel.size() == 1) {
                unidadeId = sel.get(0).id;
                cliente = null;
                titulo += " - unidade " + sel.get(0).identificacao;
            } else if (!cliente.isEmpty()) {
                titulo += " - cliente contendo \"" + cliente + "\"";
            }

            List<Movimento> movs = repo.historico(unidadeId, cliente);
            String[] cols = {"Data", "Movimento", "Produto", "Unidade", "Cliente", "Pedido", "Usuário", "Obs"};
            DefaultTableModel m = new DefaultTableModel(cols, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            for (Movimento mv : movs) {
                m.addRow(new Object[]{
                        mv.data != null ? FMT_DATA.format(mv.data) : "",
                        traduzirTipo(mv.tipo), mv.controle, mv.identificacao,
                        nvl(mv.clienteNome), nvl(mv.pedido), nvl(mv.usuario), nvl(mv.obs)
                });
            }
            JTable t = new JTable(m);
            t.setRowHeight(22);
            t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int r, int c) {
                    Component comp = super.getTableCellRendererComponent(tb, v, s, f, r, c);
                    if (!s) {
                        String tipo = String.valueOf(tb.getValueAt(r, 1));
                        comp.setBackground(tipo.startsWith("Saída") ? VERMELHO
                                : tipo.startsWith("Devolução") ? VERDE : Color.WHITE);
                    }
                    return comp;
                }
            });
            int[] larg = {120, 110, 60, 110, 250, 80, 90, 250};
            for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

            JDialog d = new JDialog(this, titulo, true);
            d.add(new JScrollPane(t));
            d.setSize(1050, 450);
            d.setLocationRelativeTo(this);
            d.getRootPane().registerKeyboardAction(e -> d.dispose(),
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
            d.setVisible(true);
        } catch (Exception e) {
            erro("Erro ao carregar histórico", e);
        }
    }

    // =========================================================================
    // VENDAS DO PDV -> EQUIPAMENTOS
    // =========================================================================
    private void sincronizarVendas(boolean avisar) {
        VendaEquipamentoSync.Resultado r = sincronizador.sincronizar();
        pendencias = r.pendencias;
        if (pendencias.isEmpty()) {
            lblPendencias.setText(" ");
        } else {
            lblPendencias.setText("⚠ " + pendencias.size() + " venda(s) aguardando unidade disponível "
                    + "(cadastre em Nova Unidade)  —  clique aqui para ver");
        }
        if (r.erro != null) {
            lblPendencias.setText("⚠ Não foi possível ler as vendas do PDV: " + r.erro);
        }
        if (avisar && r.houveMudanca()) {
            StringBuilder msg = new StringBuilder("Vendas do PDV processadas:\n");
            if (r.unidadesCriadas > 0) msg.append("\n• ").append(r.unidadesCriadas)
                    .append(" unidade(s) cadastrada(s) automaticamente (não havia unidade cadastrada)");
            if (r.enviadas > 0) msg.append("\n• ").append(r.enviadas).append(" equipamento(s) enviado(s) para cliente");
            if (r.devolvidasPorCancelamento > 0) msg.append("\n• ").append(r.devolvidasPorCancelamento)
                    .append(" equipamento(s) devolvido(s) por venda cancelada");
            JOptionPane.showMessageDialog(this, msg.toString(), "Controle de Equipamentos",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void mostrarPendencias() {
        if (pendencias.isEmpty()) return;
        StringBuilder sb = new StringBuilder("Estas vendas têm equipamento, mas não havia unidade disponível:\n\n");
        for (String p : pendencias) sb.append("• ").append(p).append("\n");
        sb.append("\nCadastre a unidade (Nova Unidade) ou registre a devolução de outra;")
                .append("\nela vai automaticamente para o cliente da venda.");
        JTextArea area = new JTextArea(sb.toString());
        area.setEditable(false);
        area.setFont(FONT_FIELD);
        JScrollPane sp = new JScrollPane(area);
        sp.setPreferredSize(new Dimension(700, 260));
        JOptionPane.showMessageDialog(this, sp, "Vendas aguardando equipamento", JOptionPane.WARNING_MESSAGE);
    }

    /** Ordem de Entrega A4 da venda da unidade selecionada (ou pergunta o número do pedido). */
    private void emitirPedidoA4() {
        List<Unidade> sel = selecionadas();
        if (sel.size() == 1 && sel.get(0).pedido != null && sel.get(0).pedido.toUpperCase().startsWith("VENDA")) {
            try {
                long venda = Long.parseLong(sel.get(0).pedido.replaceAll("\\D", ""));
                PedidoA4.emitir(this, venda, usuarioAtual);
                return;
            } catch (NumberFormatException ignored) { }
        }
        PedidoA4.emitirPerguntandoPedido(this, usuarioAtual);
    }

    private static String traduzirTipo(String tipo) {
        if ("SAIDA".equals(tipo)) return "Saída";
        if ("DEVOLUCAO".equals(tipo)) return "Devolução";
        if ("CADASTRO".equals(tipo)) return "Cadastro";
        if (EquipamentoRepository.MOV_ENVIO_FORNECEDOR.equals(tipo)) return "Envio p/ fábrica";
        if (EquipamentoRepository.MOV_RETORNO_FORNECEDOR.equals(tipo)) return "Retorno da fábrica";
        return nvl(tipo);
    }

    // =========================================================================
    // GRID
    // =========================================================================
    private static class ModeloUnidades extends AbstractTableModel {
        private static final String[] COLS = {"Situação", "Cód. Produto", "Descrição", "Identificação", "Placa Ativo",
                "Controle", "Cliente", "Saída", "Dias", "Pedido", "Observação", "Agenda (entrega / evento / retirada)"};
        private List<Unidade> dados = new ArrayList<>();

        void setDados(List<Unidade> d) {
            dados = d;
            fireTableDataChanged();
        }

        Unidade get(int linha) { return dados.get(linha); }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public boolean isCellEditable(int r, int c) { return false; }

        @Override public Object getValueAt(int r, int c) {
            Unidade u = dados.get(r);
            switch (c) {
                case 0: return u.situacaoTexto();
                case 1: return nvl(u.codigoProduto);
                case 2: return nvl(u.descricao);
                case 3: return u.identificacao;
                case 4: return nvl(u.placaAtivo);
                case 5: return u.controle;
                case 6: return u.noFornecedor() ? "FÁBRICA: " + nvl(u.fornecedorNome) : nvl(u.clienteNome);
                case 7: {
                    java.sql.Timestamp d = u.noFornecedor() ? u.dataFornecedor : u.dataSaida;
                    return d != null ? FMT_DATA.format(d) : "";
                }
                case 8: {
                    java.sql.Timestamp d = u.noFornecedor() ? u.dataFornecedor : u.dataSaida;
                    if (d == null) return "";
                    return TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - d.getTime());
                }
                case 9: return nvl(u.pedido);
                case 10: return nvl(u.obs) + (nvl(u.acompanha).isEmpty() ? "" : (nvl(u.obs).isEmpty() ? "" : "  |  ") + u.acompanha);
                case 11: {
                    if (!u.temAgenda()) return "";
                    return (u.dataEntrega == null ? "" : "entr. " + estoque.DatasEquipamento.fmt(u.dataEntrega) + "  ")
                            + (u.dataEvento == null ? "" : "evento " + estoque.DatasEquipamento.fmt(u.dataEvento) + "  ")
                            + (u.dataRetirada == null ? "" : "retirar " + estoque.DatasEquipamento.fmt(u.dataRetirada));
                }
                default: return "";
            }
        }
    }

    private class RenderizadorSituacao extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco,
                                                                 int linha, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, linha, col);
            Unidade u = modelo.get(t.convertRowIndexToModel(linha));
            boolean disp = u.disponivel();
            if (u.semUnidade()) {
                c.setBackground(sel ? new Color(230, 200, 90) : new Color(255, 240, 170));
                c.setForeground(col == 0 ? new Color(150, 90, 0) : Color.BLACK);
            } else if (u.noFornecedor()) { // 1.9.4: na fábrica / fornecedor = azul
                c.setBackground(sel ? AZUL_FORN_SEL : AZUL_FORN);
                c.setForeground(col == 0 ? AZUL_FORN_TXT : Color.BLACK);
            } else if (!sel && PainelProdutosControlados.situacaoRetirada(u) == 2) { // 1.10.0: retirada atrasada
                c.setBackground(new Color(255, 183, 77));
                c.setForeground(col == 0 ? new Color(191, 54, 12) : Color.BLACK);
            } else {
                c.setBackground(sel ? (disp ? VERDE_SEL : VERMELHO_SEL) : (disp ? VERDE : VERMELHO));
                c.setForeground(col == 0 ? (disp ? VERDE_TXT : VERMELHO_TXT) : Color.BLACK);
            }
            if (sel && col == 0) c.setForeground(Color.WHITE);
            setFont(col == 0 ? getFont().deriveFont(Font.BOLD) : getFont().deriveFont(Font.PLAIN));
            setHorizontalAlignment(col == 1 || col == 4 || col == 5 || col == 8 ? SwingConstants.CENTER : SwingConstants.LEFT);
            return c;
        }
    }

    // =========================================================================
    // DIÁLOGO DE ESCOLHA DO CLIENTE
    // =========================================================================
    private static class DialogoCliente extends JDialog {
        boolean confirmado = false;
        String clienteId, clienteNome, pedido, obs;
        java.time.LocalDate entrega, evento, retirada;
        private final estoque.PainelAgendaEquipamento agenda = new estoque.PainelAgendaEquipamento();

        private final JTextField txtBusca = new JTextField(30);
        private final DefaultListModel<ClienteBusca.Cliente> modeloLista = new DefaultListModel<>();
        private final JList<ClienteBusca.Cliente> lista = new JList<>(modeloLista);
        private final JTextField txtPedido = new JTextField(12);
        private final JTextField txtObs = new JTextField(30);
        private final JLabel lblEscolhido = new JLabel("Nenhum cliente escolhido");
        private final Timer atraso;

        DialogoCliente(JFrame dono, String titulo, String equipamentos) {
            super(dono, titulo, true);
            setLayout(new BorderLayout(6, 6));
            getRootPane().setBorder(new EmptyBorder(8, 8, 8, 8));

            JTextArea txtEquip = new JTextArea(equipamentos);
            txtEquip.setEditable(false);
            txtEquip.setOpaque(false);
            txtEquip.setFont(FONT_FIELD);
            add(txtEquip, BorderLayout.NORTH);

            boolean temTabela = ClienteBusca.disponivel();
            JPanel centro = new JPanel(new BorderLayout(4, 4));
            JPanel busca = new JPanel(new BorderLayout(4, 0));
            busca.add(new JLabel(temTabela ? "Cliente (nome, código ou CPF/CNPJ):" : "Nome do cliente:"),
                    BorderLayout.NORTH);
            txtBusca.setFont(FONT_FIELD);
            busca.add(txtBusca, BorderLayout.CENTER);
            centro.add(busca, BorderLayout.NORTH);

            lista.setFont(FONT_FIELD);
            lista.setVisibleRowCount(8);
            lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            if (temTabela) centro.add(new JScrollPane(lista), BorderLayout.CENTER);
            JLabel info = new JLabel(ClienteBusca.descricaoDeteccao());
            info.setFont(new Font("SansSerif", Font.ITALIC, 11));
            info.setForeground(Color.GRAY);
            centro.add(info, BorderLayout.SOUTH);
            add(centro, BorderLayout.CENTER);

            JPanel sul = new JPanel(new GridLayout(0, 1, 2, 2));
            lblEscolhido.setFont(FONT_LABEL);
            lblEscolhido.setForeground(VERMELHO_TXT);
            sul.add(lblEscolhido);
            JPanel pPed = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            pPed.add(new JLabel("Pedido / Nº venda (opcional):"));
            pPed.add(txtPedido);
            sul.add(pPed);
            JPanel pObs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            pObs.add(new JLabel("Observação:"));
            pObs.add(txtObs);
            sul.add(pObs);
            JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            JButton ok = new JButton("Confirmar envio");
            JPanel sulTudo = new JPanel(new BorderLayout(4, 4));
            sulTudo.add(agenda, BorderLayout.NORTH);
            JButton cancelar = new JButton("Cancelar");
            botoes.add(ok);
            botoes.add(cancelar);
            sul.add(botoes);
            sulTudo.add(sul, BorderLayout.CENTER);
            add(sulTudo, BorderLayout.SOUTH);

            atraso = new Timer(300, e -> buscar());
            atraso.setRepeats(false);
            txtBusca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { mudou(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { mudou(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { mudou(); }
                private void mudou() {
                    if (temTabela) atraso.restart();
                    else escolherTextoLivre();
                }
            });
            txtBusca.addActionListener(e -> {
                if (temTabela && modeloLista.size() > 0) {
                    lista.setSelectedIndex(0);
                    lista.requestFocus();
                } else {
                    txtPedido.requestFocus();
                }
            });
            lista.addListSelectionListener(e -> {
                ClienteBusca.Cliente c = lista.getSelectedValue();
                if (c != null) {
                    clienteId = c.id;
                    clienteNome = c.nome;
                    lblEscolhido.setText("Cliente: " + c);
                }
            });
            lista.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) txtPedido.requestFocus();
                }
            });
            lista.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "irPedido");
            lista.getActionMap().put("irPedido", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { txtPedido.requestFocus(); }
            });
            txtPedido.addActionListener(e -> txtObs.requestFocus());
            txtObs.addActionListener(e -> confirmar());

            ok.addActionListener(e -> confirmar());
            cancelar.addActionListener(e -> dispose());
            getRootPane().registerKeyboardAction(e -> dispose(),
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

            if (temTabela) buscar();
            pack();
            setMinimumSize(new Dimension(560, getHeight()));
            setLocationRelativeTo(dono);
        }

        private void escolherTextoLivre() {
            String t = txtBusca.getText().trim();
            clienteId = null;
            clienteNome = t.isEmpty() ? null : t;
            lblEscolhido.setText(t.isEmpty() ? "Nenhum cliente escolhido" : "Cliente: " + t.toUpperCase());
        }

        private void buscar() {
            modeloLista.clear();
            for (ClienteBusca.Cliente c : ClienteBusca.buscar(txtBusca.getText())) modeloLista.addElement(c);
        }

        private void confirmar() {
            if (clienteNome == null || clienteNome.trim().isEmpty()) {
                String digitado = txtBusca.getText().trim();
                if (!digitado.isEmpty() && ClienteBusca.disponivel()) {
                    int op = JOptionPane.showConfirmDialog(this,
                            "Nenhum cliente da lista foi escolhido.\nUsar o nome digitado \"" + digitado.toUpperCase() + "\"?",
                            "Cliente", JOptionPane.YES_NO_OPTION);
                    if (op != JOptionPane.YES_OPTION) return;
                    clienteId = null;
                    clienteNome = digitado;
                } else {
                    JOptionPane.showMessageDialog(this, "Informe o cliente.", "Aviso", JOptionPane.WARNING_MESSAGE);
                    return;
                }
            }
            String erroAgenda = agenda.validar();
            if (erroAgenda != null) {
                JOptionPane.showMessageDialog(this, erroAgenda, "Agenda", JOptionPane.WARNING_MESSAGE);
                return;
            }
            entrega = agenda.getEntrega();
            evento = agenda.getEvento();
            retirada = agenda.getRetirada();
            pedido = txtPedido.getText().trim();
            obs = txtObs.getText().trim();
            confirmado = true;
            dispose();
        }
    }

    // =========================================================================
    // UTILITÁRIOS
    // =========================================================================
    private static TitledBorder borda(String titulo) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(SAP_BLUE_HEADER, 2), titulo,
                TitledBorder.LEFT, TitledBorder.TOP, new Font("SansSerif", Font.BOLD, 13), SAP_BLUE_HEADER);
    }

    private static JLabel label(String t) {
        JLabel l = new JLabel(t);
        l.setFont(FONT_LABEL);
        return l;
    }

    private static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        return b;
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Aviso", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String titulo, Exception e) {
        JOptionPane.showMessageDialog(this, titulo + ":\n" + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
    }

    private static String nvl(String s) { return s == null ? "" : s; }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            new ModuloEquipamentos("ADMIN_TESTE", null).setVisible(true);
        });
    }
}
