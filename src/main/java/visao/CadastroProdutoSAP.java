package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import util.Conexao;
import estoque.ProdutoComplementoRepository;
import estoque.TabelasEstoque;

public class CadastroProdutoSAP extends JFrame {

    // Campo Oculto/Controle para Edição no Form
    private JTextField txtControle; // ID/Chave Primária

    // Componentes de Entrada de Dados (Formulário)
    private JTextField txtLoja;
    private JTextField txtCodigoProduto; // Cód. Produto Interno
    private JTextField txtEan;           // Código EAN / Cód. Barras
    private JTextField txtDescricao;
    private JTextField txtCusto;
    private JTextField txtMargem;
    private JTextField txtPreco;
    private JTextField txtPrecoMargem;   // PREÇO VENDA + MARGEM %
    private JComboBox<String> cbUnidade;
    private JTextField txtGrupo;
    private JTextField txtFornecedor;
    private JTextField txtNcm;
    private JTextField txtCfop;

    // Componentes de Estoque
    private JTextField txtSaldoEstoque;
    private JTextField txtEstoqueMinimo;
    private JTextField txtEstoqueMaximo;

    // Componentes de Impostos
    private JTextField txtAliqIcms;
    private JTextField txtAliqIpi;
    private JTextField txtAliqPis;
    private JTextField txtAliqCofins;

    // Localização no armazém e controle de equipamentos (tabela produto_complemento)
    private JTextField txtArmazem;
    private JTextField txtCorredor;
    private JTextField txtPrateleira;
    private JTextField txtPosicao;
    private JCheckBox chkControlaUnidades;
    /** 1.27.0: resumo da regra produto origem do produto carregado. */
    private final JLabel lblOrigemResumo = new JLabel(" ");
    /** 1.13.0: servico (NFS-e). */
    private nfse.PainelServicoProduto painelServico;
    // 1.9.5: produto ativo / inativo (inativo não aparece para vender)
    private final JCheckBox chkAtivo = new JCheckBox("Produto ATIVO", true);
    private final java.util.Set<Integer> controlesInativos = new java.util.HashSet<>();
    private boolean carregandoAtivo = false;
    private JLabel lblResumoEquip;
    private final String usuarioLogado;

    // Componentes da Grid e Pesquisa
    private JTextField txtPesquisaGrid;
    private JTable tabelaProdutos;
    private DefaultTableModel modelTabela;

    // Controle de Eventos da Grid
    private boolean isCarregandoGrid = false;
    private boolean executandoCalculoForm = false;
    private int ultimaLinhaEditada = -1;

    // Estilização SAP / Fontes
    private final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    private final Color SAP_BLUE_HEADER = new Color(24, 76, 120);
    private final Color SAP_BG_LIGHT = new Color(245, 247, 250);
    private final Font FONT_LABEL = new Font("SansSerif", Font.BOLD, 14);
    private final Font FONT_FIELD = new Font("SansSerif", Font.PLAIN, 14);

    public CadastroProdutoSAP(String usuarioAutorizador) {
        this.usuarioLogado = usuarioAutorizador;
        inicializarComponentes();
        configurarNavegacaoAtalhos();
    }

    public CadastroProdutoSAP() {
        this("ADMIN_PADRAO");
    }

    private void inicializarComponentes() {
        setTitle("AGGM SD - Gestão e Manutenção Mestre de Produtos");
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setMinimumSize(new Dimension(1150, 750));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        // Cria as tabelas de localização/equipamentos se ainda não existirem
        try (Connection conn = Conexao.getConexao()) {
            TabelasEstoque.garantir(conn);
        } catch (Exception e) {
            System.err.println("Aviso: não foi possível criar/verificar as tabelas de localização: " + e.getMessage());
        }

        // Cabeçalho
        add(criarPainelTopo(), BorderLayout.NORTH);

        // Painel Dividido (SplitPane - Metade Form, Metade Grid)
        // TELA DIVIDIDA: ficha do produto em cima, grid embaixo
        JPanel painelFicha = criarPainelFormularioSuperior();
        JPanel painelGrid = criarPainelGridInferior();
        painelFicha.setMinimumSize(new Dimension(200, 180)); // a ficha nunca some por completo
        painelGrid.setMinimumSize(new Dimension(200, 150));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, painelFicha, painelGrid);
        splitPane.setResizeWeight(0.0);          // espaço extra da janela vai para a GRID
        splitPane.setContinuousLayout(true);
        splitPane.setDividerSize(8);
        splitPane.setBorder(null);

        // Posiciona o divisor quando a tela aparece (também dentro de abas do painel principal):
        // a ficha fica com a altura que precisa, limitada a 55% da tela.
        splitPane.addHierarchyListener(new java.awt.event.HierarchyListener() {
            private boolean posicionado = false;
            @Override
            public void hierarchyChanged(java.awt.event.HierarchyEvent e) {
                if (posicionado || (e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0
                        || !splitPane.isShowing()) return;
                posicionado = true;
                SwingUtilities.invokeLater(() -> posicionarDivisor(splitPane, painelFicha));
            }
        });
        splitPane.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                // se a ficha foi "esmagada" (divisor lá em cima), devolve o tamanho dela
                if (splitPane.getHeight() > 0 && splitPane.getDividerLocation() < 150) {
                    posicionarDivisor(splitPane, painelFicha);
                }
            }
        });

        add(splitPane, BorderLayout.CENTER);

        // Inicia com o campo de busca em branco e carrega a lista inicial
        txtPesquisaGrid.setText("");
        carregarGridProdutos("");

        // Já deixa o próximo Cód. Produto preenchido para um cadastro novo
        txtCodigoProduto.setText(proximoCodigoProduto());

        // FOCO INICIAL: POSICIONA NO CAMPO DE PESQUISA ASSIM QUE A TELA ABRIR
        SwingUtilities.invokeLater(() -> txtPesquisaGrid.requestFocusInWindow());
    }

    /** Ficha com a altura que precisa (máx. 55% da área), grid com o restante. */
    private void posicionarDivisor(JSplitPane split, JComponent ficha) {
        int alturaTotal = split.getHeight();
        if (alturaTotal <= 0) return;
        int desejada = ficha.getPreferredSize().height + 4;
        int maximo = (int) (alturaTotal * 0.55);
        split.setDividerLocation(Math.max(180, Math.min(desejada, maximo)));
    }

    private JPanel criarPainelTopo() {
        JPanel panelTopo = new JPanel(new BorderLayout());
        panelTopo.setBackground(SAP_BLUE_DARK);
        panelTopo.setPreferredSize(new Dimension(800, 45));
        panelTopo.setBorder(new EmptyBorder(8, 15, 8, 15));

        JLabel lblTitulo = new JLabel("MÓDULO DE CADASTRO E MANUTENÇÃO DE PRODUTOS");
        lblTitulo.setFont(new Font("SansSerif", Font.BOLD, 16));
        lblTitulo.setForeground(Color.WHITE);

        JLabel lblTCode = new JLabel("Transação: MM02 / MM03");
        lblTCode.setFont(new Font("SansSerif", Font.ITALIC, 12));
        lblTCode.setForeground(Color.LIGHT_GRAY);

        panelTopo.add(lblTitulo, BorderLayout.WEST);
        panelTopo.add(lblTCode, BorderLayout.EAST);

        return panelTopo;
    }

    // =========================================================================
    // CONFIGURAÇÃO DOS ATALHOS DE NAVEGAÇÃO (ENTER / ESC)
    // =========================================================================
    private void configurarNavegacaoAtalhos() {
        // ENTER NO CAMPO DE PESQUISA -> FOCA NA PRIMEIRA LINHA DA GRID
        txtPesquisaGrid.addActionListener(e -> focarPrimeiraLinhaGrid());

        // ESC NO CAMPO DE PESQUISA -> FECHA A TELA E VOLTA PRO MENU
        txtPesquisaGrid.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharTelaMenu");
        txtPesquisaGrid.getActionMap().put("fecharTelaMenu", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });

        // ESC NA GRID -> CANCELA EDIÇÃO, POSICIONA NA PESQUISA E LIMPA O CAMPO
        tabelaProdutos.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "voltarPesquisaELimpar");

        tabelaProdutos.getActionMap().put("voltarPesquisaELimpar", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (tabelaProdutos.isEditing()) {
                    tabelaProdutos.getCellEditor().cancelCellEditing();
                }
                txtPesquisaGrid.setText("");
                txtPesquisaGrid.requestFocus();
            }
        });
    }

    private void focarPrimeiraLinhaGrid() {
        if (tabelaProdutos.getRowCount() > 0) {
            tabelaProdutos.requestFocus();
            tabelaProdutos.setRowSelectionInterval(0, 0);
            tabelaProdutos.setColumnSelectionInterval(0, 0);
        }
    }

    // =========================================================================
    // PARTE 1 (SUPERIOR): FORMULÁRIO DE CADASTRO / EDIÇÃO
    // =========================================================================
    private JPanel criarPainelFormularioSuperior() {
        JPanel panelPrincipal = new JPanel(new BorderLayout());
        panelPrincipal.setBackground(SAP_BG_LIGHT);

        JPanel panelForm = new JPanel(new GridBagLayout());
        panelForm.setBackground(SAP_BG_LIGHT);
        panelForm.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER, 2),
                " 1. FORMULÁRIO DE CADASTRO / EDIÇÃO ",
                TitledBorder.LEFT,
                TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 14),
                SAP_BLUE_HEADER
        ));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 8, 4, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtControle = new JTextField(); // Oculto (ID)

        // LINHA 0: Loja, Código Produto e EAN
        gbc.gridx = 0; gbc.gridy = 0;
        panelForm.add(criarLabel("Loja:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0;
        txtLoja = criarCampoTexto("1", 6);
        panelForm.add(txtLoja, gbc);

        gbc.gridx = 2; gbc.gridy = 0;
        panelForm.add(criarLabel("Cód. Produto:"), gbc);
        gbc.gridx = 3; gbc.gridy = 0;
        txtCodigoProduto = criarCampoTexto("", 12);
        panelForm.add(txtCodigoProduto, gbc);

        gbc.gridx = 4; gbc.gridy = 0;
        panelForm.add(criarLabel("Cód. EAN / Barras:"), gbc);
        gbc.gridx = 5; gbc.gridy = 0;
        txtEan = criarCampoTexto("", 15);
        panelForm.add(txtEan, gbc);

        // LINHA 1: Descrição
        gbc.gridx = 0; gbc.gridy = 1;
        panelForm.add(criarLabel("Descrição: *"), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.gridwidth = 5;
        txtDescricao = criarCampoTexto("", 50);
        panelForm.add(txtDescricao, gbc);
        gbc.gridwidth = 1;

        // LINHA 2: Grupo, Unidade e Fornecedor
        gbc.gridx = 0; gbc.gridy = 2;
        panelForm.add(criarLabel("Grupo:"), gbc);
        gbc.gridx = 1; gbc.gridy = 2;
        txtGrupo = criarCampoTexto("GERAL", 12);
        panelForm.add(txtGrupo, gbc);

        gbc.gridx = 2; gbc.gridy = 2;
        panelForm.add(criarLabel("Unidade:"), gbc);
        gbc.gridx = 3; gbc.gridy = 2;
        String[] unidades = {"UN", "KG", "CX", "L", "M", "PC", "FD"};
        cbUnidade = new JComboBox<>(unidades);
        cbUnidade.setFont(FONT_FIELD);
        panelForm.add(cbUnidade, gbc);

        gbc.gridx = 4; gbc.gridy = 2;
        panelForm.add(criarLabel("Fornecedor:"), gbc);
        gbc.gridx = 5; gbc.gridy = 2;
        txtFornecedor = criarCampoTexto("", 20);
        panelForm.add(txtFornecedor, gbc);

        // LINHA 3: Custo, Margem, Preço e Preço+Margem
        gbc.gridx = 0; gbc.gridy = 3;
        panelForm.add(criarLabel("Preço Custo (R$):"), gbc);
        gbc.gridx = 1; gbc.gridy = 3;
        txtCusto = criarCampoTexto("0.00", 10);
        panelForm.add(txtCusto, gbc);

        gbc.gridx = 2; gbc.gridy = 3;
        panelForm.add(criarLabel("Margem (%):"), gbc);
        gbc.gridx = 3; gbc.gridy = 3;
        txtMargem = criarCampoTexto("5.00", 10);
        txtMargem.setFont(new Font("SansSerif", Font.BOLD, 14));
        panelForm.add(txtMargem, gbc);

        gbc.gridx = 4; gbc.gridy = 3;
        panelForm.add(criarLabel("Preço Venda (R$): *"), gbc);
        gbc.gridx = 5; gbc.gridy = 3;
        txtPreco = criarCampoTexto("0.00", 10);
        panelForm.add(txtPreco, gbc);

        // LINHA 4: Preço + Margem, NCM/CFOP, Saldo Estoque
        gbc.gridx = 0; gbc.gridy = 4;
        panelForm.add(criarLabel("Preço + Margem:"), gbc);
        gbc.gridx = 1; gbc.gridy = 4;
        txtPrecoMargem = criarCampoTexto("0.00", 10);
        txtPrecoMargem.setEditable(false);
        txtPrecoMargem.setBackground(new Color(230, 240, 250));
        txtPrecoMargem.setFont(new Font("SansSerif", Font.BOLD, 14));
        panelForm.add(txtPrecoMargem, gbc);

        gbc.gridx = 2; gbc.gridy = 4;
        panelForm.add(criarLabel("NCM / CFOP:"), gbc);
        gbc.gridx = 3; gbc.gridy = 4;
        JPanel panelFiscal = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        panelFiscal.setBackground(SAP_BG_LIGHT);
        txtNcm = criarCampoTexto("", 8);
        txtCfop = criarCampoTexto("", 5); // 1.10.0: sem padrao (vazio = CFOP da Configuracao do Emitente na NF-e / NFC-e)
        txtCfop.setToolTipText("CFOP do produto (opcional). Em branco, a NF-e / NFC-e usa o CFOP padrão da Configuração do Emitente.");
        panelFiscal.add(txtNcm);
        panelFiscal.add(new JLabel("/"));
        panelFiscal.add(txtCfop);
        panelForm.add(panelFiscal, gbc);

        gbc.gridx = 4; gbc.gridy = 4;
        panelForm.add(criarLabel("Saldo Estoque:"), gbc);
        gbc.gridx = 5; gbc.gridy = 4;
        txtSaldoEstoque = criarCampoTexto("0.00", 10);
        panelForm.add(txtSaldoEstoque, gbc);

        // LINHA 5: Estoque Min/Max e Impostos
        gbc.gridx = 0; gbc.gridy = 5;
        panelForm.add(criarLabel("Mínimo / Máximo:"), gbc);
        gbc.gridx = 1; gbc.gridy = 5;
        JPanel panelMinMax = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        panelMinMax.setBackground(SAP_BG_LIGHT);
        txtEstoqueMinimo = criarCampoTexto("0.00", 5);
        txtEstoqueMaximo = criarCampoTexto("0.00", 5);
        panelMinMax.add(txtEstoqueMinimo);
        panelMinMax.add(new JLabel("/"));
        panelMinMax.add(txtEstoqueMaximo);
        panelForm.add(panelMinMax, gbc);

        gbc.gridx = 2; gbc.gridy = 5;
        panelForm.add(criarLabel("Impostos (%):"), gbc);
        gbc.gridx = 3; gbc.gridy = 5; gbc.gridwidth = 3;
        JPanel panelImpostos = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        panelImpostos.setBackground(SAP_BG_LIGHT);
        txtAliqIcms = criarCampoTexto("0", 3);
        txtAliqIpi = criarCampoTexto("0", 3);
        txtAliqPis = criarCampoTexto("0", 3);
        txtAliqCofins = criarCampoTexto("0", 3);
        panelImpostos.add(new JLabel("ICMS:")); panelImpostos.add(txtAliqIcms);
        panelImpostos.add(new JLabel("IPI:")); panelImpostos.add(txtAliqIpi);
        panelImpostos.add(new JLabel("PIS:")); panelImpostos.add(txtAliqPis);
        panelImpostos.add(new JLabel("COF:")); panelImpostos.add(txtAliqCofins);
        panelForm.add(panelImpostos, gbc);
        gbc.gridwidth = 1;

        // LINHA 6: Localização no armazém
        gbc.gridx = 0; gbc.gridy = 6;
        panelForm.add(criarLabel("Localização:"), gbc);
        gbc.gridx = 1; gbc.gridy = 6; gbc.gridwidth = 5;
        JPanel panelLocal = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        panelLocal.setBackground(SAP_BG_LIGHT);
        txtArmazem = criarCampoTexto("", 8);
        txtCorredor = criarCampoTexto("", 5);
        txtPrateleira = criarCampoTexto("", 5);
        txtPosicao = criarCampoTexto("", 5);
        txtArmazem.setToolTipText("Armazém / depósito (ex.: A1, CAMARA FRIA)");
        txtCorredor.setToolTipText("Corredor / rua (ex.: 03)");
        txtPrateleira.setToolTipText("Prateleira / nível (ex.: P2)");
        txtPosicao.setToolTipText("Posição / caixa na prateleira (ex.: 05)");
        panelLocal.add(new JLabel("Armazém:")); panelLocal.add(txtArmazem);
        panelLocal.add(new JLabel("  Corredor:")); panelLocal.add(txtCorredor);
        panelLocal.add(new JLabel("  Prateleira:")); panelLocal.add(txtPrateleira);
        panelLocal.add(new JLabel("  Posição:")); panelLocal.add(txtPosicao);
        panelForm.add(panelLocal, gbc);
        gbc.gridwidth = 1;

        // LINHA 7: Equipamento controlado por unidade (comodato)
        gbc.gridx = 0; gbc.gridy = 7;
        panelForm.add(criarLabel("Equipamento:"), gbc);
        gbc.gridx = 1; gbc.gridy = 7; gbc.gridwidth = 5;
        JPanel panelEquip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        panelEquip.setBackground(SAP_BG_LIGHT);
        chkControlaUnidades = new JCheckBox("Controlar por unidade (chopeira, barril, freezer em comodato)");
        chkControlaUnidades.setFont(FONT_FIELD);
        chkControlaUnidades.setBackground(SAP_BG_LIGHT);
        chkControlaUnidades.addActionListener(e -> atualizarEstadoControleUnidades());
        JButton btnEquip = new JButton("Controle de Equipamentos...");
        btnEquip.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnEquip.addActionListener(e -> abrirControleEquipamentos());
        lblResumoEquip = new JLabel(" ");
        lblResumoEquip.setFont(new Font("SansSerif", Font.BOLD, 13));
        JButton btnLote = new JButton("Marcar controlados em lote...");
        btnLote.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnLote.setToolTipText("Ex.: todas as CHOPEIRAS de uma vez, sem abrir produto por produto");
        btnLote.addActionListener(e -> {
            estoque.MarcarControladosLote.abrir(this, usuarioLogado);
            if (!txtControle.getText().trim().isEmpty()) {
                try { carregarComplemento(Integer.parseInt(txtControle.getText().trim())); } catch (Exception ignored) { }
            }
        });
        chkAtivo.setFont(new Font("SansSerif", Font.BOLD, 13));
        chkAtivo.setBackground(SAP_BG_LIGHT);
        chkAtivo.setForeground(new Color(16, 126, 62));
        chkAtivo.setToolTipText("Desmarque para INATIVAR: o produto some do PDV, do orçamento e do celular (o histórico continua)");
        chkAtivo.addActionListener(e -> alternarAtivo());
        panelEquip.add(chkAtivo);
        panelEquip.add(Box.createHorizontalStrut(14));
        panelEquip.add(chkControlaUnidades);
        panelEquip.add(btnEquip);
        panelEquip.add(btnLote);
        panelEquip.add(lblResumoEquip);
        // 1.27.0: produto origem (ex.: barril de chopp tira os litros do chopp a granel)
        JPanel panelOrigem = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        panelOrigem.setBackground(SAP_BG_LIGHT);
        JButton btnOrigem = new JButton("Produto origem (baixa de outro estoque)...");
        btnOrigem.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnOrigem.setToolTipText("Ex.: CHOPP BARRIL 50L baixa 50 L do CHOPP PILSEN a granel a cada unidade vendida");
        btnOrigem.addActionListener(e -> {
            int ctrl = 0;
            try { ctrl = Integer.parseInt(txtControle.getText().trim()); } catch (Exception ignored) { }
            if (ctrl <= 0 && JOptionPane.showConfirmDialog(this, "Nenhum produto carregado no cadastro.\nAbrir a tela para escolher o produto vendido e ver as regras?",
                    "Produto origem", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            estoque.ProdutoOrigemDialog.abrir(this, ctrl, usuarioLogado);
            lblOrigemResumo.setText(estoque.ProdutoOrigemDialog.resumo(ctrl));
        });
        lblOrigemResumo.setFont(new Font("SansSerif", Font.BOLD, 13));
        lblOrigemResumo.setForeground(new Color(0, 90, 160));
        panelOrigem.add(btnOrigem);
        panelOrigem.add(lblOrigemResumo);
        JPanel blocoEquip = new JPanel(new GridLayout(2, 1, 0, 2));
        blocoEquip.setBackground(SAP_BG_LIGHT);
        blocoEquip.add(panelEquip);
        blocoEquip.add(panelOrigem);
        panelForm.add(blocoEquip, gbc);
        gbc.gridwidth = 1;

        // LINHA 8: 1.13.0 - servico (sai na NFS-e, nao na NF-e / NFC-e)
        gbc.gridx = 0; gbc.gridy = 8;
        panelForm.add(criarLabel("Serviço:"), gbc);
        gbc.gridx = 1; gbc.gridy = 8; gbc.gridwidth = 5;
        painelServico = new nfse.PainelServicoProduto(SAP_BG_LIGHT, FONT_FIELD);
        panelForm.add(painelServico, gbc);
        gbc.gridwidth = 1;

        configurarCalculoAutomacao();

        JScrollPane scrollForm = new JScrollPane(panelForm);
        scrollForm.getVerticalScrollBar().setUnitIncrement(10);

        panelPrincipal.add(scrollForm, BorderLayout.CENTER);
        panelPrincipal.add(criarPainelBotoesFormulario(), BorderLayout.SOUTH);

        return panelPrincipal;
    }

    /** 1.9.5: mostra a situação do produto carregado (sem gravar). */
    private void mostrarAtivo(boolean ativo) {
        carregandoAtivo = true;
        chkAtivo.setSelected(ativo);
        chkAtivo.setText(ativo ? "Produto ATIVO" : "Produto INATIVO (não aparece para vender)");
        chkAtivo.setForeground(ativo ? new Color(16, 126, 62) : new Color(187, 0, 0));
        carregandoAtivo = false;
    }

    /** 1.9.5: marcou / desmarcou "Produto ATIVO": grava na hora. */
    private void alternarAtivo() {
        if (carregandoAtivo) return;
        boolean ativo = chkAtivo.isSelected();
        String ctrl = txtControle.getText().trim();
        if (ctrl.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Salve o produto primeiro; depois é possível inativá-lo.", "Produto", JOptionPane.INFORMATION_MESSAGE);
            mostrarAtivo(true);
            return;
        }
        int op = JOptionPane.showConfirmDialog(this, (ativo ? "REATIVAR" : "INATIVAR") + " o produto " + ctrl + " - "
                        + txtDescricao.getText().trim() + "?\n\n" + (ativo ? "Ele volta a aparecer no PDV, orçamento e celular."
                        : "Ele deixa de aparecer no PDV, orçamento e celular. O cadastro e o histórico continuam."),
                "Situação do produto", JOptionPane.YES_NO_OPTION);
        if (op != JOptionPane.YES_OPTION) { mostrarAtivo(!ativo); return; }
        try (Connection conn = Conexao.getConexao()) {
            int controle = Integer.parseInt(ctrl);
            util.ProdutoAtivo.definir(conn, controle, ativo);
            mostrarAtivo(ativo);
            if (ativo) controlesInativos.remove(controle); else controlesInativos.add(controle);
            tabelaProdutos.repaint();
        } catch (Exception ex) {
            mostrarAtivo(!ativo);
            JOptionPane.showMessageDialog(this, "Não foi possível alterar a situação:\n" + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private JLabel criarLabel(String texto) {
        JLabel label = new JLabel(texto);
        label.setFont(FONT_LABEL);
        return label;
    }

    private JTextField criarCampoTexto(String valorPadrao, int colunas) {
        JTextField tf = new JTextField(valorPadrao, colunas);
        tf.setFont(FONT_FIELD);
        return tf;
    }

    // =========================================================================
    // PARTE 2 (INFERIOR): GRID DE PRODUTOS
    // =========================================================================
    private JPanel criarPainelGridInferior() {
        JPanel panelGrid = new JPanel(new BorderLayout(5, 5));
        panelGrid.setBackground(SAP_BG_LIGHT);
        panelGrid.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER, 2),
                " 2. GRID DE PRODUTOS (PESQUISA INSTANTÂNEA E EDIÇÃO DIRETA) ",
                TitledBorder.LEFT,
                TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 14),
                SAP_BLUE_HEADER
        ));

        JPanel panelBusca = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        panelBusca.setBackground(SAP_BG_LIGHT);

        JLabel lblPesquisa = new JLabel("Pesquisa Instantânea:");
        lblPesquisa.setFont(FONT_LABEL);

        txtPesquisaGrid = new JTextField("", 25);
        txtPesquisaGrid.setFont(FONT_FIELD);

        txtPesquisaGrid.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { executarBuscaInstantanea(); }
            @Override
            public void removeUpdate(DocumentEvent e) { executarBuscaInstantanea(); }
            @Override
            public void changedUpdate(DocumentEvent e) { executarBuscaInstantanea(); }

            private void executarBuscaInstantanea() {
                SwingUtilities.invokeLater(() -> carregarGridProdutos(txtPesquisaGrid.getText().trim()));
            }
        });

        JButton btnCarregarParaEdicao = new JButton("Carregar no Form Superior");
        btnCarregarParaEdicao.setFont(FONT_LABEL);
        btnCarregarParaEdicao.addActionListener(e -> carregarProdutoSelecionadoParaEdicao(true));

        panelBusca.add(lblPesquisa);
        panelBusca.add(txtPesquisaGrid);
        panelBusca.add(btnCarregarParaEdicao);

        String[] colunas = {
                "ID", "Cód. Produto", "EAN / Barras", "Descrição", "Custo",
                "Margem %", "Preço Venda", "Preço + Margem", "Estoque", "NCM"
        };

        modelTabela = new DefaultTableModel(colunas, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column != 0 && column != 7;
            }
        };

        tabelaProdutos = new JTable(modelTabela) {
            // 1.9.5: produto inativo aparece em cinza, riscado na descrição
            @Override
            public Component prepareRenderer(javax.swing.table.TableCellRenderer r, int row, int column) {
                Component c = super.prepareRenderer(r, row, column);
                Object id = getValueAt(row, 0);
                boolean inativo = id instanceof Integer && controlesInativos.contains(id);
                if (!isRowSelected(row)) {
                    c.setForeground(inativo ? new Color(150, 150, 150) : Color.BLACK);
                    if (!inativo) c.setBackground(Color.WHITE); else c.setBackground(new Color(245, 245, 245));
                }
                if (inativo && column == 3 && c instanceof JLabel) {
                    ((JLabel) c).setText("<html><s>" + String.valueOf(getValueAt(row, 3)).replace("<", "&lt;") + "</s>  <b>(INATIVO)</b></html>");
                }
                return c;
            }

            // Grid ocupa toda a largura da tela; se a janela ficar estreita, aparece a barra de rolagem
            @Override
            public boolean getScrollableTracksViewportWidth() {
                Container pai = getParent();
                return pai instanceof JViewport && getPreferredSize().width < pai.getWidth();
            }
        };
        tabelaProdutos.setFillsViewportHeight(true); // área vazia da grid também fica branca/clicável
        tabelaProdutos.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tabelaProdutos.setRowHeight(24);
        tabelaProdutos.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        tabelaProdutos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabelaProdutos.setSurrendersFocusOnKeystroke(true);
        // 1.9.3: saiu da grade (clicou na pesquisa, num botão, em outra aba...) com uma célula em edição: confirma o
        // valor digitado, e o listener abaixo grava no cadastro. Antes o valor ficava só na célula e se perdia.
        tabelaProdutos.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tabelaProdutos.addAncestorListener(new javax.swing.event.AncestorListener() {
            @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) {
                if (tabelaProdutos.isEditing() && tabelaProdutos.getCellEditor() != null) tabelaProdutos.getCellEditor().stopCellEditing();
            }
            @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) { }
            @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });

        TableColumnModel colModel = tabelaProdutos.getColumnModel();

        colModel.getColumn(0).setPreferredWidth(50);   // ID
        colModel.getColumn(1).setPreferredWidth(100);  // Cód. Produto
        colModel.getColumn(2).setPreferredWidth(120);  // EAN
        colModel.getColumn(3).setPreferredWidth(350);  // DESCRIÇÃO
        colModel.getColumn(4).setPreferredWidth(85);   // Custo
        colModel.getColumn(5).setPreferredWidth(80);   // Margem %
        colModel.getColumn(6).setPreferredWidth(95);   // Preço Venda
        colModel.getColumn(7).setPreferredWidth(110);  // Preço + Margem
        colModel.getColumn(8).setPreferredWidth(85);   // Estoque
        colModel.getColumn(9).setPreferredWidth(90);   // NCM

        // Sobra de largura vai para a Descrição; as demais colunas mantêm o tamanho
        colModel.getColumn(0).setMinWidth(40);
        tabelaProdutos.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        for (int i = 0; i < colModel.getColumnCount(); i++) {
            if (i != 3) colModel.getColumn(i).setMaxWidth(colModel.getColumn(i).getPreferredWidth() + 60);
        }

        modelTabela.addTableModelListener(new TableModelListener() {
            @Override
            public void tableChanged(TableModelEvent e) {
                if (isCarregandoGrid) return;

                if (e.getType() == TableModelEvent.UPDATE) {
                    int row = e.getFirstRow();
                    int column = e.getColumn();

                    if (column == 5 || column == 6) {
                        atualizarPrecoMargemGrid(row);
                    }

                    salvarAlteracaoLinhaGrid(row);
                }
            }
        });

        // MOVIMENTAÇÃO NA GRID: ATUALIZA AUTOMATICAMENTE O FORMULÁRIO SUPERIOR EM TEMPO REAL
        tabelaProdutos.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    int linhaAtual = tabelaProdutos.getSelectedRow();

                    if (ultimaLinhaEditada != -1 && ultimaLinhaEditada != linhaAtual && ultimaLinhaEditada < modelTabela.getRowCount()) {
                        if (tabelaProdutos.isEditing()) {
                            tabelaProdutos.getCellEditor().stopCellEditing();
                        }
                        salvarAlteracaoLinhaGrid(ultimaLinhaEditada);
                    }
                    ultimaLinhaEditada = linhaAtual;

                    if (linhaAtual != -1 && !isCarregandoGrid) {
                        carregarProdutoSelecionadoParaEdicao(false);
                    }
                }
            }
        });

        tabelaProdutos.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && tabelaProdutos.getSelectedColumn() == 0) {
                    carregarProdutoSelecionadoParaEdicao(true);
                }
            }
        });

        JScrollPane scrollTable = new JScrollPane(tabelaProdutos);

        panelGrid.add(panelBusca, BorderLayout.NORTH);
        panelGrid.add(scrollTable, BorderLayout.CENTER);

        return panelGrid;
    }

    // =========================================================================
    // CONSULTA INSTANTÂNEA E CARREGAMENTO
    // =========================================================================
    private void carregarGridProdutos(String termoBusca) {
        isCarregandoGrid = true;
        modelTabela.setRowCount(0);

        String colAtivo = "1";
        try (Connection c0 = Conexao.getConexao()) { colAtivo = util.ProdutoAtivo.coluna(c0, ""); } catch (Exception ignored) { }
        StringBuilder sql = new StringBuilder(
                "SELECT controle, codigo_produto, ean, descricao, custo, margem, preco, preco_margem, saldo_estoque, ncm, "
                        + colAtivo + " AS ativo FROM produtos WHERE 1=1 "
        );
        controlesInativos.clear();

        if (termoBusca != null && !termoBusca.trim().isEmpty()) {
            termoBusca = termoBusca.trim();

            if (termoBusca.matches("\\d+")) {
                sql.append("AND (controle = ").append(termoBusca)
                        .append(" OR codigo_produto LIKE '%").append(termoBusca).append("%' ")
                        .append(" OR ean LIKE '%").append(termoBusca).append("%') ");
            } else {
                String[] palavras = termoBusca.split("\\s+");
                for (String palavra : palavras) {
                    sql.append("AND (descricao LIKE '%").append(palavra).append("%' ")
                            .append("OR grupo LIKE '%").append(palavra).append("%' ")
                            .append("OR fornecedor LIKE '%").append(palavra).append("%' ")
                            .append("OR controle IN (SELECT controle FROM produto_complemento ")
                            .append("WHERE CONCAT_WS(' ', armazem, corredor, prateleira, posicao) LIKE '%")
                            .append(palavra).append("%')) ");
                }
            }
        }

        sql.append("ORDER BY controle DESC LIMIT 100");

        try (Connection conn = Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql.toString());
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                double precoVenda = rs.getDouble("preco");
                double margem = rs.getDouble("margem");
                double precoMargem = rs.getDouble("preco_margem");

                // SE PREÇO + MARGEM ESTIVER ZERADO, CALCULA BASEADO NO PREÇO DE VENDA + MARGEM %
                if (precoMargem <= 0 && precoVenda > 0) {
                    precoMargem = precoVenda * (1 + (margem / 100.0));
                }

                if (!util.ProdutoAtivo.ativo(rs)) controlesInativos.add(rs.getInt("controle"));
                modelTabela.addRow(new Object[]{
                        rs.getInt("controle"),
                        rs.getString("codigo_produto") != null ? rs.getString("codigo_produto") : "",
                        rs.getString("ean") != null ? rs.getString("ean") : "",
                        rs.getString("descricao"),
                        String.format("%.2f", rs.getDouble("custo")).replace(",", "."),
                        String.format("%.2f", margem).replace(",", "."),
                        String.format("%.2f", precoVenda).replace(",", "."),
                        String.format("%.2f", precoMargem).replace(",", "."),
                        String.format("%.2f", rs.getDouble("saldo_estoque")).replace(",", "."),
                        rs.getString("ncm") != null ? rs.getString("ncm") : ""
                });
            }

        } catch (Exception e) {
            System.err.println("Erro na busca instantânea: " + e.getMessage());
        } finally {
            isCarregandoGrid = false;
        }
    }

    private void atualizarPrecoMargemGrid(int row) {
        try {
            double precoVenda = parseDouble(modelTabela.getValueAt(row, 6).toString());
            double margem = parseDouble(modelTabela.getValueAt(row, 5).toString());
            double precoMargemCalculado = precoVenda * (1 + (margem / 100.0));
            modelTabela.setValueAt(String.format("%.2f", precoMargemCalculado).replace(",", "."), row, 7);
        } catch (Exception ignored) {}
    }

    // =========================================================================
    // SALVAMENTO AUTOMÁTICO NA GRID
    // =========================================================================
    private void salvarAlteracaoLinhaGrid(int row) {
        if (row < 0 || row >= modelTabela.getRowCount()) return;

        String sql = "UPDATE produtos SET " +
                "codigo_produto=?, ean=?, descricao=?, custo=?, margem=?, preco=?, preco_margem=?, saldo_estoque=?, ncm=? " +
                "WHERE controle=?";

        try (Connection conn = Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            int controleId = Integer.parseInt(modelTabela.getValueAt(row, 0).toString());

            stmt.setString(1, modelTabela.getValueAt(row, 1).toString().trim());
            stmt.setString(2, modelTabela.getValueAt(row, 2).toString().trim());
            stmt.setString(3, modelTabela.getValueAt(row, 3).toString().trim());
            stmt.setDouble(4, parseDouble(modelTabela.getValueAt(row, 4).toString()));
            stmt.setDouble(5, parseDouble(modelTabela.getValueAt(row, 5).toString()));
            stmt.setDouble(6, parseDouble(modelTabela.getValueAt(row, 6).toString()));
            stmt.setDouble(7, parseDouble(modelTabela.getValueAt(row, 7).toString()));
            stmt.setDouble(8, parseDouble(modelTabela.getValueAt(row, 8).toString()));
            stmt.setString(9, modelTabela.getValueAt(row, 9).toString().trim());
            stmt.setInt(10, controleId);

            double saldoAntes = estoque.Kardex.saldoAtual(conn, controleId);
            stmt.executeUpdate();
            // Ficha Kardex: saldo alterado direto no cadastro (grade)
            double saldoDepois = estoque.Kardex.saldoAtual(conn, controleId);
            estoque.Kardex.registrar(conn, controleId, saldoDepois - saldoAntes, estoque.Kardex.ALTERACAO_CADASTRO,
                    estoque.Kardex.info().doc("CADASTRO DE PRODUTOS (grade)").origem("Cadastro de Produtos")
                            .motivo("Saldo alterado no cadastro de " + saldoAntes + " para " + saldoDepois));
            SistemaVendasSAPExtendido.notificarProdutosAlterados(); // tela de vendas aberta mostra na hora

        } catch (Exception e) {
            System.err.println("Erro ao atualizar registro no banco via Grid: " + e.getMessage());
            // 1.9.3: antes o erro so ia para o console e o usuario achava que tinha gravado
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                    "A alteração NÃO foi gravada no cadastro:\n" + e.getMessage(), "Cadastro de Produtos", JOptionPane.ERROR_MESSAGE));
        }
    }

    // =========================================================================
    // CARREGAR REGISTRO DA TABELA PARA O FORMULÁRIO SUPERIOR
    // =========================================================================
    private void carregarProdutoSelecionadoParaEdicao(boolean exibirMensagem) {
        int linhaSelecionada = tabelaProdutos.getSelectedRow();
        if (linhaSelecionada == -1) {
            if (exibirMensagem) {
                JOptionPane.showMessageDialog(this, "Selecione uma linha na tabela para carregar no formulário!", "Aviso", JOptionPane.WARNING_MESSAGE);
            }
            return;
        }

        int controleId = Integer.parseInt(tabelaProdutos.getValueAt(linhaSelecionada, 0).toString());

        String sql = "SELECT * FROM produtos WHERE controle = ?";

        try (Connection conn = Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, controleId);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                executandoCalculoForm = true; // Desativa listeners temporariamente para evitar recálculo automático

                txtControle.setText(String.valueOf(rs.getInt("controle")));
                txtLoja.setText(String.valueOf(rs.getInt("loja")));
                txtCodigoProduto.setText(rs.getString("codigo_produto"));
                txtEan.setText(rs.getString("ean"));
                txtDescricao.setText(rs.getString("descricao"));
                txtFornecedor.setText(rs.getString("fornecedor") != null ? rs.getString("fornecedor") : "");

                double preco = rs.getDouble("preco");
                double margem = rs.getDouble("margem");
                double precoMargem = rs.getDouble("preco_margem");

                // CALCULA PREÇO + MARGEM BASEADO NO PREÇO DE VENDA
                if (precoMargem <= 0 && preco > 0) {
                    precoMargem = preco * (1 + (margem / 100.0));
                }

                txtCusto.setText(String.format("%.2f", rs.getDouble("custo")).replace(",", "."));
                txtMargem.setText(String.format("%.2f", margem).replace(",", "."));
                txtPreco.setText(String.format("%.2f", preco).replace(",", "."));
                txtPrecoMargem.setText(String.format("%.2f", precoMargem).replace(",", "."));

                cbUnidade.setSelectedItem(rs.getString("unidade"));
                txtNcm.setText(rs.getString("ncm"));
                txtCfop.setText(rs.getString("cfop") == null ? "" : rs.getString("cfop").trim());
                txtGrupo.setText(rs.getString("grupo"));
                txtSaldoEstoque.setText(String.format("%.2f", rs.getDouble("saldo_estoque")).replace(",", "."));
                txtEstoqueMinimo.setText(String.format("%.2f", rs.getDouble("estoque_minimo")).replace(",", "."));
                txtEstoqueMaximo.setText(String.format("%.2f", rs.getDouble("estoque_maximo")).replace(",", "."));
                txtAliqIcms.setText(String.format("%.2f", rs.getDouble("aliq_icms")).replace(",", "."));
                txtAliqIpi.setText(String.format("%.2f", rs.getDouble("aliq_ipi")).replace(",", "."));
                txtAliqPis.setText(String.format("%.2f", rs.getDouble("aliq_pis")).replace(",", "."));
                txtAliqCofins.setText(String.format("%.2f", rs.getDouble("aliq_cofins")).replace(",", "."));

                executandoCalculoForm = false; // Reativa listeners

                mostrarAtivo(util.ProdutoAtivo.ativo(rs));
                carregarComplemento(controleId);

                if (exibirMensagem) {
                    JOptionPane.showMessageDialog(this, "Produto [ " + rs.getString("descricao") + " ] carregado no formulário!", "Modo de Edição", JOptionPane.INFORMATION_MESSAGE);
                }
            }

        } catch (Exception e) {
            executandoCalculoForm = false;
            if (exibirMensagem) {
                JOptionPane.showMessageDialog(this, "Erro ao carregar produto para o formulário: " + e.getMessage(), "Erro BD", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // =========================================================================
    // SALVAR OU ATUALIZAR VIA FORMULÁRIO SUPERIOR
    // =========================================================================
    private JPanel criarPainelBotoesFormulario() {
        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 8));
        panelBotoes.setBackground(SAP_BG_LIGHT);

        JButton btnSalvar = new JButton("Salvar / Atualizar no Banco");
        btnSalvar.setFont(FONT_LABEL);
        btnSalvar.setBackground(SAP_BLUE_HEADER);
        btnSalvar.setForeground(Color.WHITE);
        btnSalvar.addActionListener(this::salvarProdutoAction);

        JButton btnNovo = new JButton("Novo / Limpar");
        btnNovo.setFont(FONT_LABEL);
        btnNovo.addActionListener(e -> limparCampos());

        JButton btnFechar = new JButton("Fechar");
        btnFechar.setFont(FONT_LABEL);
        btnFechar.addActionListener(e -> dispose());

        // 1.9.12: excluir produto (só se nunca foi usado: pedido, nota, compra, estoque...; senão só inativar)
        JButton btnExcluir = new JButton("Excluir produto");
        btnExcluir.setFont(FONT_LABEL);
        btnExcluir.setForeground(new Color(170, 0, 0));
        btnExcluir.setToolTipText("<html>Exclui o produto carregado <b>somente se ele nunca foi usado</b> (só administrador)<br>"
                + "(venda, pedido, nota, compra, devolução, estoque, orçamento, equipamento).<br>"
                + "Se já foi usado, ele só pode ser INATIVADO. O excluído fica em \"Produtos excluídos\" e pode ser restaurado.</html>");
        btnExcluir.addActionListener(e -> excluirProduto());
        JButton btnExcluidos = new JButton("Produtos excluídos...");
        btnExcluidos.setFont(FONT_LABEL);
        btnExcluidos.addActionListener(e -> cadastro.ExclusaoCadastro.abrirExcluidos(this, "Produtos excluídos", "produtos",
                new String[]{"controle", "codigo_produto", "descricao", "ean", "preco"},
                new String[]{"Controle", "Código", "Descrição", "EAN", "Preço"},
                () -> carregarGridProdutos(txtPesquisaGrid.getText().trim())));

        panelBotoes.add(btnExcluidos);
        panelBotoes.add(btnExcluir);
        panelBotoes.add(Box.createHorizontalStrut(20));
        panelBotoes.add(btnSalvar);
        panelBotoes.add(btnNovo);
        panelBotoes.add(btnFechar);

        return panelBotoes;
    }

    /**
     * 1.9.12: exclui o produto carregado SE ele nunca foi usado. Se tem qualquer registro (venda, pedido, nota,
     * compra, devolucao, estoque, orcamento, equipamento) nao exclui: oferece INATIVAR.
     * O excluido vai para produtos_excluido (com data e usuario) e pode ser restaurado em "Produtos excluidos".
     */
    private void excluirProduto() {
        String ctrl = txtControle.getText().trim();
        if (ctrl.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Carregue um produto primeiro (duplo clique na lista).", "Excluir produto", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int controle = Integer.parseInt(ctrl);
        String cod = txtCodigoProduto.getText().trim();
        String nome = cod + " - " + txtDescricao.getText().trim();
        try (Connection conn = Conexao.getConexao()) {
            java.util.List<String> usos = cadastro.ExclusaoCadastro.usosProduto(conn, controle, cod);
            if (!usos.isEmpty()) {
                boolean ativo = chkAtivo.isSelected();
                String msg = "O produto " + nome + " NÃO pode ser excluído: ele já foi usado no sistema:\n\n• "
                        + String.join("\n• ", usos) + "\n\nPara ele não aparecer mais para vender, INATIVE o produto"
                        + (ativo ? "." : " (ele já está inativo).");
                if (!ativo) {
                    JOptionPane.showMessageDialog(this, msg, "Excluir produto", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                Object[] op = {"Inativar agora", "Cancelar"};
                int r = JOptionPane.showOptionDialog(this, msg, "Excluir produto", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[0]);
                if (r == 0) {
                    util.ProdutoAtivo.definir(conn, controle, false);
                    mostrarAtivo(false);
                    controlesInativos.add(controle);
                    tabelaProdutos.repaint();
                    JOptionPane.showMessageDialog(this, "Produto " + nome + " INATIVADO.\nEle não aparece mais no PDV, orçamento e celular; o histórico continua.",
                            "Produto inativado", JOptionPane.INFORMATION_MESSAGE);
                }
                return;
            }
            if (JOptionPane.showConfirmDialog(this, "Excluir o produto " + nome + "?\n\n"
                            + "Ele nunca foi usado (nenhuma venda, pedido, nota, compra ou movimento de estoque).\n"
                            + "Fica guardado em \"Produtos excluídos\" e pode ser restaurado depois.",
                    "Excluir produto", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            // 1.9.12: so ADMINISTRADOR exclui (logado como admin, ou a senha de um administrador)
            String admin = AutorizacaoAdmin.autorizarSeNecessario(this, "Excluir produto",
                    "Excluir o produto " + nome + " exige um administrador.");
            if (admin == null) return;
            cadastro.ExclusaoCadastro.excluir(conn, "produtos", "controle", controle, admin);
            controlesInativos.remove(controle);
            limparCampos();
            carregarGridProdutos(txtPesquisaGrid.getText().trim());
            JOptionPane.showMessageDialog(this, "Produto " + nome + " excluído (fica em \"Produtos excluídos\").", "Excluir produto",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível excluir:\n" + ex.getMessage(), "Excluir produto", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void salvarProdutoAction(ActionEvent event) {
        String descricao = txtDescricao.getText().trim();

        if (descricao.isEmpty()) {
            JOptionPane.showMessageDialog(this, "A descrição do produto é obrigatória!", "Aviso", JOptionPane.WARNING_MESSAGE);
            txtDescricao.requestFocus();
            return;
        }

        if (painelServico != null && painelServico.validar() != null) {
            JOptionPane.showMessageDialog(this, painelServico.validar(), "Serviço (NFS-e)", JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean isUpdate = txtControle.getText() != null && !txtControle.getText().trim().isEmpty();
        String sql;

        if (isUpdate) {
            sql = "UPDATE produtos SET " +
                    "loja=?, codigo_produto=?, ean=?, descricao=?, preco=?, preco_margem=?, custo=?, margem=?, " +
                    "unidade=?, ncm=?, cfop=?, grupo=?, fornecedor=?, estoque_minimo=?, estoque_maximo=?, " +
                    "saldo_estoque=?, aliq_icms=?, aliq_ipi=?, aliq_pis=?, aliq_cofins=?, estoque=? " +
                    "WHERE controle=?";
        } else {
            sql = "INSERT INTO produtos (" +
                    "loja, codigo_produto, ean, descricao, preco, preco_margem, custo, margem, " +
                    "unidade, ncm, cfop, grupo, fornecedor, estoque_minimo, estoque_maximo, " +
                    "saldo_estoque, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, data_cadastro, estoque" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        }

        try (Connection conn = Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            double saldoEstoqueVal = parseDouble(txtSaldoEstoque.getText());
            String fornecedor = txtFornecedor.getText().trim();

            stmt.setObject(1, parseInt(txtLoja.getText()));

            if (!isUpdate) {
                // Produto novo: se o código ficou vazio ou outro usuário já usou este número, pega o próximo livre
                Long cod = parseLong(txtCodigoProduto.getText());
                if (cod == null || codigoProdutoJaExiste(conn, cod)) {
                    String anterior = txtCodigoProduto.getText().trim();
                    txtCodigoProduto.setText(proximoCodigoProduto());
                    if (!anterior.isEmpty()) {
                        JOptionPane.showMessageDialog(this,
                                "O Cód. Produto " + anterior + " já estava em uso.\n" +
                                        "O produto será gravado com o código " + txtCodigoProduto.getText() + ".",
                                "Cód. Produto", JOptionPane.INFORMATION_MESSAGE);
                    }
                }
            }

            Long codigoProdLong = parseLong(txtCodigoProduto.getText());
            if (codigoProdLong != null) {
                stmt.setLong(2, codigoProdLong);
            } else {
                stmt.setNull(2, java.sql.Types.BIGINT);
            }

            stmt.setString(3, txtEan.getText().trim().isEmpty() ? null : txtEan.getText().trim());
            stmt.setString(4, descricao);
            stmt.setDouble(5, parseDouble(txtPreco.getText()));
            stmt.setDouble(6, parseDouble(txtPrecoMargem.getText()));
            stmt.setDouble(7, parseDouble(txtCusto.getText()));
            stmt.setDouble(8, parseDouble(txtMargem.getText()));
            stmt.setString(9, (String) cbUnidade.getSelectedItem());
            stmt.setString(10, txtNcm.getText().trim());
            stmt.setString(11, txtCfop.getText().trim());
            stmt.setString(12, txtGrupo.getText().trim());
            stmt.setString(13, fornecedor.isEmpty() ? null : fornecedor);
            stmt.setDouble(14, parseDouble(txtEstoqueMinimo.getText()));
            stmt.setDouble(15, parseDouble(txtEstoqueMaximo.getText()));
            stmt.setDouble(16, saldoEstoqueVal);
            stmt.setDouble(17, parseDouble(txtAliqIcms.getText()));
            stmt.setDouble(18, parseDouble(txtAliqIpi.getText()));
            stmt.setDouble(19, parseDouble(txtAliqPis.getText()));
            stmt.setDouble(20, parseDouble(txtAliqCofins.getText()));

            if (isUpdate) {
                stmt.setDouble(21, saldoEstoqueVal);
                stmt.setInt(22, Integer.parseInt(txtControle.getText().trim()));
            } else {
                stmt.setDate(21, Date.valueOf(LocalDate.now()));
                stmt.setDouble(22, saldoEstoqueVal);
            }

            int controleAlterado = isUpdate ? Integer.parseInt(txtControle.getText().trim()) : 0;
            double saldoAntes = isUpdate ? estoque.Kardex.saldoAtual(conn, controleAlterado) : 0;
            int linhas = stmt.executeUpdate();
            if (linhas > 0) {
                salvarComplemento(conn, stmt, isUpdate);

                // Ficha Kardex: saldo inicial do produto novo / saldo alterado no cadastro
                try {
                    if (!isUpdate) {
                        try (PreparedStatement pk = conn.prepareStatement(
                                "SELECT MAX(controle) FROM produtos WHERE codigo_produto = ?")) {
                            pk.setString(1, txtCodigoProduto.getText().trim());
                            try (ResultSet rk = pk.executeQuery()) {
                                if (rk.next()) controleAlterado = rk.getInt(1);
                            }
                        }
                    }
                    if (controleAlterado > 0) {
                        double saldoDepois = estoque.Kardex.saldoAtual(conn, controleAlterado);
                        estoque.Kardex.registrar(conn, controleAlterado, saldoDepois - saldoAntes,
                                isUpdate ? estoque.Kardex.ALTERACAO_CADASTRO : estoque.Kardex.SALDO_INICIAL,
                                estoque.Kardex.info().doc("CADASTRO DE PRODUTOS").origem("Cadastro de Produtos")
                                        .motivo(isUpdate ? "Saldo alterado no cadastro de " + saldoAntes + " para " + saldoDepois
                                                         : "Produto cadastrado com saldo " + saldoDepois));
                    }
                } catch (Exception semKardex) {
                    System.err.println("[Kardex] Cadastro: " + semKardex.getMessage());
                }
                SistemaVendasSAPExtendido.notificarProdutosAlterados(); // tela de vendas aberta mostra na hora

                JOptionPane.showMessageDialog(this,
                        (isUpdate ? "Produto atualizado com sucesso!"
                                : "Produto cadastrado com sucesso!\nCód. Produto: " + txtCodigoProduto.getText().trim()),
                        "Sucesso", JOptionPane.INFORMATION_MESSAGE);

                limparCampos();
                carregarGridProdutos(txtPesquisaGrid.getText().trim());
            }

        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Erro ao gravar no banco de dados: " + e.getMessage(), "Erro BD", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =========================================================================
    // LOCALIZAÇÃO E EQUIPAMENTOS (tabela produto_complemento)
    // =========================================================================
    private void carregarComplemento(int controle) {
        try {
            ProdutoComplementoRepository.Complemento comp = ProdutoComplementoRepository.carregar(controle);
            txtArmazem.setText(comp.armazem);
            txtCorredor.setText(comp.corredor);
            txtPrateleira.setText(comp.prateleira);
            txtPosicao.setText(comp.posicao);
            chkControlaUnidades.setSelected(comp.controlaUnidades);
            atualizarResumoEquipamento(controle);
            lblOrigemResumo.setText(estoque.ProdutoOrigemDialog.resumo(controle));
            if (painelServico != null) painelServico.carregar(controle);
        } catch (Exception e) {
            System.err.println("Erro ao carregar localização: " + e.getMessage());
        }
        atualizarEstadoControleUnidades();
    }

    private void atualizarResumoEquipamento(int controle) {
        if (!chkControlaUnidades.isSelected()) {
            lblResumoEquip.setText(" ");
            return;
        }
        try {
            int[] r = ProdutoComplementoRepository.resumoUnidades(controle);
            if (r[0] == 0) {
                lblResumoEquip.setForeground(Color.DARK_GRAY);
                lblResumoEquip.setText("Nenhuma unidade cadastrada ainda");
            } else {
                lblResumoEquip.setForeground(r[2] > 0 ? new Color(170, 0, 0) : new Color(0, 110, 30));
                lblResumoEquip.setText(r[0] + " unid.:  " + r[1] + " disponível(is)  |  " + r[2] + " com cliente");
            }
        } catch (Exception e) {
            lblResumoEquip.setText(" ");
        }
    }

    /** Produto controlado: o saldo vem das unidades, então o campo fica só para leitura. */
    private void atualizarEstadoControleUnidades() {
        boolean controlado = chkControlaUnidades.isSelected();
        txtSaldoEstoque.setEditable(!controlado);
        txtSaldoEstoque.setBackground(controlado ? new Color(230, 230, 230) : Color.WHITE);
        txtSaldoEstoque.setToolTipText(controlado
                ? "Equipamento controlado por unidade: o saldo é atualizado pelo Controle de Equipamentos"
                : null);
    }

    private void salvarComplemento(Connection conn, PreparedStatement stmt, boolean isUpdate) {
        try {
            int controle;
            if (isUpdate) {
                controle = Integer.parseInt(txtControle.getText().trim());
            } else {
                controle = -1;
                try (ResultSet rk = stmt.getGeneratedKeys()) {
                    if (rk.next()) controle = rk.getInt(1);
                }
                if (controle <= 0) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery("SELECT MAX(controle) FROM produtos")) {
                        if (rs.next()) controle = rs.getInt(1);
                    }
                }
            }

            ProdutoComplementoRepository.Complemento comp = new ProdutoComplementoRepository.Complemento();
            comp.armazem = txtArmazem.getText();
            comp.corredor = txtCorredor.getText();
            comp.prateleira = txtPrateleira.getText();
            comp.posicao = txtPosicao.getText();
            comp.controlaUnidades = chkControlaUnidades.isSelected();

            if (!comp.controlaUnidades) {
                int[] r = ProdutoComplementoRepository.resumoUnidades(controle);
                if (r[2] > 0) {
                    comp.controlaUnidades = true;
                    JOptionPane.showMessageDialog(this,
                            "Este produto tem " + r[2] + " unidade(s) com cliente.\n" +
                                    "O controle por unidade foi mantido. Devolva as unidades antes de desmarcar.",
                            "Controle de Equipamentos", JOptionPane.WARNING_MESSAGE);
                }
            }

            ProdutoComplementoRepository.salvar(conn, controle, comp);
            if (painelServico != null && controle > 0) {
                try {
                    painelServico.gravar(conn, controle);
                } catch (Exception eServ) {
                    JOptionPane.showMessageDialog(this, "Produto gravado, mas não foi possível gravar os dados de serviço (NFS-e):\n"
                            + eServ.getMessage(), "Serviço", JOptionPane.WARNING_MESSAGE);
                }
            }

            if (comp.controlaUnidades && ProdutoComplementoRepository.resumoUnidades(controle)[0] > 0) {
                new estoque.EquipamentoRepository(usuarioLogado).recalcularEstoque(controle);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this,
                    "O produto foi salvo, mas a localização/controle não foi gravada:\n" + e.getMessage(),
                    "Aviso", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void abrirControleEquipamentos() {
        Integer controle = null;
        if (txtControle.getText() != null && !txtControle.getText().trim().isEmpty()) {
            controle = Integer.parseInt(txtControle.getText().trim());
        }
        final Integer controleFinal = controle;
        ModuloEquipamentos tela = new ModuloEquipamentos(usuarioLogado, controleFinal);
        tela.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                // atualiza saldo e resumo depois de enviar/devolver equipamentos
                carregarGridProdutos(txtPesquisaGrid.getText().trim());
                if (controleFinal != null) {
                    txtSaldoEstoque.setText(buscarSaldo(controleFinal));
                    carregarComplemento(controleFinal);
                }
            }
        });
        tela.setVisible(true);
    }

    private String buscarSaldo(int controle) {
        try (Connection conn = Conexao.getConexao();
             PreparedStatement ps = conn.prepareStatement("SELECT saldo_estoque FROM produtos WHERE controle=?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return String.format("%.2f", rs.getDouble(1)).replace(",", ".");
            }
        } catch (Exception ignored) {}
        return txtSaldoEstoque.getText();
    }

    // =========================================================================
    // UTILITÁRIOS E CÁLCULOS AUTOMÁTICOS CORRIGIDOS
    // =========================================================================
    private void configurarCalculoAutomacao() {
        DocumentListener listenerRecalculo = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { recalcular(); }
            public void removeUpdate(DocumentEvent e) { recalcular(); }
            public void changedUpdate(DocumentEvent e) { recalcular(); }

            private void recalcular() {
                if (executandoCalculoForm) return;
                executandoCalculoForm = true;
                SwingUtilities.invokeLater(() -> {
                    try {
                        // PREÇO + MARGEM = PREÇO VENDA * (1 + MARGEM / 100)
                        double precoVenda = parseDouble(txtPreco.getText());
                        double margem = parseDouble(txtMargem.getText());

                        if (precoVenda > 0) {
                            double precoMargem = precoVenda * (1 + (margem / 100.0));
                            txtPrecoMargem.setText(String.format("%.2f", precoMargem).replace(",", "."));
                        }
                    } catch (Exception ignored) {
                    } finally {
                        executandoCalculoForm = false;
                    }
                });
            }
        };

        // O CÁLCULO DE PREÇO + MARGEM AGORA RESPONDE AO PREÇO DE VENDA E À MARGEM (%)
        txtPreco.getDocument().addDocumentListener(listenerRecalculo);
        txtMargem.getDocument().addDocumentListener(listenerRecalculo);
    }

    private void limparCampos() {
        executandoCalculoForm = true;
        txtControle.setText("");
        txtCodigoProduto.setText(proximoCodigoProduto()); // NOVO: já mostra o próximo código
        txtEan.setText("");
        txtDescricao.setText("");
        txtFornecedor.setText("");
        txtCusto.setText("0.00");
        txtMargem.setText("5.00");
        txtPreco.setText("0.00");
        txtPrecoMargem.setText("0.00");
        txtNcm.setText("");
        txtCfop.setText(""); // 1.10.0: sem padrao
        txtSaldoEstoque.setText("0.00");
        txtEstoqueMinimo.setText("0.00");
        txtEstoqueMaximo.setText("0.00");
        txtAliqIcms.setText("0.00");
        txtAliqIpi.setText("0.00");
        txtAliqPis.setText("0.00");
        txtAliqCofins.setText("0.00");
        cbUnidade.setSelectedIndex(0);
        txtArmazem.setText("");
        txtCorredor.setText("");
        txtPrateleira.setText("");
        txtPosicao.setText("");
        chkControlaUnidades.setSelected(false);
        if (painelServico != null) painelServico.limpar();
        mostrarAtivo(true);
        lblResumoEquip.setText(" ");
        atualizarEstadoControleUnidades();
        executandoCalculoForm = false;

        // código já veio preenchido: o cursor vai direto para a descrição
        txtDescricao.requestFocus();
    }

    // =========================================================================
    // CÓDIGO DO PRODUTO AUTOMÁTICO (MAIOR CÓDIGO + 1)
    // =========================================================================
    /**
     * Códigos a partir deste valor são tratados como EAN/código de barras
     * (alguns produtos antigos têm o EAN gravado no Cód. Produto) e são ignorados
     * no cálculo, para o próximo código não virar um número de 13 dígitos.
     */
    private static final long LIMITE_CODIGO_INTERNO = 10_000_000L;

    /** Maior Cód. Produto numérico já cadastrado + 1 (ou "1" se ainda não houver nenhum). */
    private String proximoCodigoProduto() {
        String sql = "SELECT MAX(CAST(codigo_produto AS UNSIGNED)) FROM produtos " +
                "WHERE codigo_produto REGEXP '^[0-9]+$' AND CAST(codigo_produto AS UNSIGNED) < ?";
        try (Connection conn = Conexao.getConexao();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, LIMITE_CODIGO_INTERNO);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return String.valueOf(rs.getLong(1) + 1);
            }
        } catch (Exception e) {
            System.err.println("Erro ao calcular o próximo código do produto: " + e.getMessage());
        }
        return "";
    }

    private boolean codigoProdutoJaExiste(Connection conn, long codigo) throws java.sql.SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM produtos WHERE codigo_produto = ? LIMIT 1")) {
            ps.setLong(1, codigo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private double parseDouble(String valor) {
        try {
            if (valor == null) return 0.0;
            return Double.parseDouble(valor.replace(",", ".").trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private Integer parseInt(String valor) {
        try {
            if (valor == null || valor.trim().isEmpty()) return null;
            return Integer.parseInt(valor.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Long parseLong(String valor) {
        try {
            if (valor == null || valor.trim().isEmpty()) return null;
            return Long.parseLong(valor.trim());
        } catch (Exception e) {
            return null;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            new CadastroProdutoSAP("ADMIN_TESTE").setVisible(true);
        });
    }
}
