package orcamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
 * MÓDULO DE ORÇAMENTOS (independente).
 *
 *  - Cliente por NOME e/ou TELEFONE (ou buscado no cadastro)
 *  - Mesmas regras de preço do PDV (visao.ControlePreco):
 *      abaixo do custo           -> entra com aviso; ao SALVAR pede a senha de 2 administradores
 *      abaixo do preço de venda  -> entra com aviso; ao SALVAR pede a senha de 1 administrador
 *      preço de venda até o preço margem, ou acima -> liberado
 *  - NÃO baixa estoque
 *  - Impressão: PDF A4 (modelo completo) e cupom 80 mm (térmica)
 *  - Fechou negócio? "Converter em Venda": os itens vão para o PDV deste
 *    computador como pré-venda e o estoque é baixado
 *
 * Abrir:  new ModuloOrcamento(usuario, aoConverter).setVisible(true);
 *         (aoConverter = recebe a pré-venda criada, ex.: abrir a Tela de Vendas já com os itens)
 */
public class ModuloOrcamento extends JFrame {

    public static int DIAS_VALIDADE = 7;
    // Liberação de itens abaixo do preço de venda / do custo: administrador(es) selecionado(s) na lista da
    // tabela usuario + a própria senha (visao.AutorizacaoAdmin). Sem senha fixa no código.

    private static final Color AZUL_ESCURO = new Color(10, 42, 74);
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color FUNDO = new Color(245, 247, 250);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(180, 40, 40);
    private static final Color LARANJA = new Color(214, 96, 20);
    private static final Color AMARELO_CLARO = new Color(255, 243, 205);
    private static final Font F_LABEL = new Font("SansSerif", Font.BOLD, 13);
    private static final Font F_CAMPO = new Font("SansSerif", Font.PLAIN, 13);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private final String usuario;
    private final java.util.function.Consumer<OrcamentoRepository.Conversao> aoConverter;
    private final OrcamentoRepository repo = new OrcamentoRepository();

    private List<Orcamento.Produto> produtos = new ArrayList<>();
    private Orcamento atual = novoOrcamento();
    private boolean alterado = false;
    // Senhas já dadas para este orçamento: 0 = nenhuma, 1 = um administrador (abaixo do preço de venda),
    // 2 = dois administradores (abaixo do custo). Se o orçamento passar a exigir mais, pede de novo ao salvar.
    private int senhasAutorizadas = 0;

    // ---- editor
    private final JLabel lblNumero = new JLabel();
    private final JTextField txtNome = new JTextField(28);
    private final JTextField txtTelefone = new JTextField(14);
    private final JTextField txtDoc = new JTextField(14);
    private final JTextField txtCodCliente = new JTextField(6);
    private final JTextField txtEmail = new JTextField(26);
    private final JTextField txtValidade = new JTextField(9);
    private final JTextField txtBusca = new JTextField(30);
    private final ModeloProdutos modeloProdutos = new ModeloProdutos();
    private final JTable tabProdutos = new JTable(modeloProdutos);
    private final ModeloItens modeloItens = new ModeloItens();
    private final JTable tabItens = new JTable(modeloItens);
    private final JTextArea txtObs = new JTextArea(2, 40);
    private final JLabel lblTotal = new JLabel();
    private final JLabel lblAviso = new JLabel(" ");
    private final List<JComponent> editaveis = new ArrayList<>();

    // ---- consulta
    private final JComboBox<String> cbStatus = new JComboBox<>(new String[]{"Abertos", "Convertidos", "Cancelados", "Todos"});
    private final JTextField txtFiltro = new JTextField(20);
    private final JTextField txtDe = new JTextField(9);
    private final JTextField txtAte = new JTextField(9);
    private final ModeloConsulta modeloConsulta = new ModeloConsulta();
    private final JTable tabConsulta = new JTable(modeloConsulta);
    private final JTabbedPane abas = new JTabbedPane();

    public ModuloOrcamento(String usuario, java.util.function.Consumer<OrcamentoRepository.Conversao> aoConverter) {
        this.usuario = usuario == null ? "" : usuario;
        this.aoConverter = aoConverter;
        setTitle("AGGM SD - Orçamentos");
        // Tamanho ajustado à área útil da tela (resoluções menores, ex.: 1024x768 ou 1366x768)
        Rectangle util = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1280, util.width), Math.min(780, util.height));
        setMinimumSize(new Dimension(Math.min(900, util.width), Math.min(560, util.height)));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(criarTopo(), BorderLayout.NORTH);
        abas.setFont(new Font("SansSerif", Font.BOLD, 13));
        abas.addTab("  Orçamento  ", criarEditor());
        abas.addTab("  Consultar Orçamentos  ", criarConsulta());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) pesquisar(); });
        add(abas, BorderLayout.CENTER);

        configurarAtalhos();
        carregarProdutos();
        mostrar(atual);
        // Ao abrir, o cursor já fica na pesquisa de produtos. Quando a tela é aberta como aba no menu
        // principal ela não é "mostrada" como janela, então espera o campo aparecer na tela.
        SwingUtilities.invokeLater(this::focarPesquisa);
        txtBusca.addHierarchyListener(new java.awt.event.HierarchyListener() {
            @Override public void hierarchyChanged(java.awt.event.HierarchyEvent e) {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && txtBusca.isShowing()) {
                    txtBusca.removeHierarchyListener(this);
                    SwingUtilities.invokeLater(ModuloOrcamento.this::focarPesquisa);
                }
            }
        });
    }

    private static Orcamento novoOrcamento() {
        Orcamento o = new Orcamento();
        o.data = new Timestamp(System.currentTimeMillis());
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, DIAS_VALIDADE);
        o.validade = c.getTime();
        return o;
    }

    // =========================================================================
    // TELA
    // =========================================================================
    private JPanel criarTopo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(AZUL_ESCURO);
        p.setBorder(new EmptyBorder(8, 15, 8, 15));
        JLabel t = new JLabel("ORÇAMENTOS");
        t.setFont(new Font("SansSerif", Font.BOLD, 17));
        t.setForeground(Color.WHITE);
        JLabel d = new JLabel("Não baixa estoque  •  F2 Cliente  •  F3 Produto  •  F5 Salvar  •  F6 PDF A4  •  F7 Térmica 80mm  •  F8 Converter Selecionados  •  F9 Converter em Venda  •  F4 Novo");
        d.setFont(new Font("SansSerif", Font.ITALIC, 12));
        d.setForeground(new Color(200, 210, 225));
        d.setHorizontalAlignment(SwingConstants.RIGHT);
        d.setToolTipText(d.getText());
        d.setMinimumSize(new Dimension(0, 0));
        t.setBorder(new EmptyBorder(0, 0, 0, 20));
        p.add(t, BorderLayout.WEST);
        p.add(d, BorderLayout.CENTER);   // em tela menor o texto é abreviado com "..." (não sobrepõe o título)
        return p;
    }

    /**
     * Tela do orçamento em 3 partes:
     *   - TOPO (~10%): dados do cliente, em 2 linhas compactas
     *   - ESQUERDA: pesquisa de produtos
     *   - DIREITA: itens do orçamento (com observações e total logo abaixo)
     *   - rodapé: botões de ação
     */
    private JComponent criarEditor() {
        JPanel raiz = new JPanel(new BorderLayout(6, 4));
        raiz.setBackground(FUNDO);
        raiz.setBorder(new EmptyBorder(4, 8, 4, 8));

        raiz.add(criarBlocoCliente(), BorderLayout.NORTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, criarBlocoProdutos(), criarBlocoItens());
        split.setResizeWeight(0.4);        // pesquisa 40% (esquerda) / itens 60% (direita), mantido ao redimensionar
        split.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                if (split.getWidth() > 0) {
                    split.removeComponentListener(this);
                    split.setDividerLocation(0.4);   // posição inicial (só dá para definir depois de ter tamanho)
                }
            }
        });
        split.setContinuousLayout(true);
        split.setOneTouchExpandable(true);
        split.setBorder(null);
        raiz.add(split, BorderLayout.CENTER);

        raiz.add(criarBotoesEditor(), BorderLayout.SOUTH);
        return raiz;
    }

    /** TOPO: dados do cliente em 2 linhas (cerca de 10% da altura da tela). */
    private JComponent criarBlocoCliente() {
        JPanel cli = new JPanel(new GridBagLayout());
        cli.setBackground(FUNDO);
        cli.setBorder(borda(" CLIENTE "));
        lblNumero.setFont(new Font("SansSerif", Font.BOLD, 14));
        lblNumero.setForeground(AZUL_ESCURO);
        lblNumero.setHorizontalAlignment(SwingConstants.LEFT);   // em tela menor corta só o final (data de emissão)
        txtCodCliente.setEditable(false);
        txtCodCliente.setToolTipText("Código do cadastro (preenchido pela busca). Sem código, a venda sai como Consumidor Padrão.");
        String dicaPre = "Nome, telefone e e-mail ficam guardados (pré-cadastro) até o cliente informar CPF/CNPJ.";
        txtNome.setToolTipText(dicaPre);
        txtTelefone.setToolTipText(dicaPre);
        txtEmail.setToolTipText(dicaPre);
        fixarLargura(txtNome, 220);
        fixarLargura(txtEmail, 200);
        fixarLargura(txtTelefone, 130);
        fixarLargura(txtDoc, 150);
        fixarLargura(txtCodCliente, 70);
        fixarLargura(txtValidade, 95);
        // tela menor (ex.: 1024): Nome / E-mail encolhem primeiro e o Nº do orçamento continua visível
        for (JTextField t : new JTextField[]{txtNome, txtEmail}) {
            t.setMinimumSize(new Dimension(110, t.getPreferredSize().height));
        }
        lblNumero.setMinimumSize(new Dimension(230, 20));   // altura > 0: senão o layout esconde o rótulo em tela menor

        JButton btnBuscaCli = botao("Buscar no cadastro (F2)", AZUL);
        btnBuscaCli.addActionListener(e -> buscarCliente());
        editaveis.add(btnBuscaCli);
        JButton btnCadastrar = botao("Cadastrar cliente (CPF/CNPJ)", new Color(28, 122, 88));
        btnCadastrar.setToolTipText("Com CPF ou CNPJ preenchido, coloca o cliente no Cadastro de Clientes");
        btnCadastrar.addActionListener(e -> cadastrarCliente());
        editaveis.add(btnCadastrar);

        // linha 1: Nome (estica) | CPF/CNPJ | Cód. | Validade | [Buscar no cadastro]
        cli.add(rotulo("Nome:"), gbcCli(0, 0, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtNome), gbcCli(1, 0, 1, 1.0, GridBagConstraints.HORIZONTAL));
        cli.add(rotulo("CPF/CNPJ:"), gbcCli(2, 0, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtDoc), gbcCli(3, 0, 1, 0, GridBagConstraints.HORIZONTAL));
        cli.add(rotulo("Cód.:"), gbcCli(4, 0, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtCodCliente), gbcCli(5, 0, 1, 0, GridBagConstraints.HORIZONTAL));
        cli.add(rotulo("Validade:"), gbcCli(6, 0, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtValidade), gbcCli(7, 0, 1, 0, GridBagConstraints.HORIZONTAL));
        cli.add(btnBuscaCli, gbcCli(8, 0, 1, 0, GridBagConstraints.HORIZONTAL));
        // linha 2: E-mail (estica) | Telefone | Nº / situação do orçamento | [Cadastrar cliente]
        cli.add(rotulo("E-mail:"), gbcCli(0, 1, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtEmail), gbcCli(1, 1, 1, 1.0, GridBagConstraints.HORIZONTAL));
        cli.add(rotulo("Telefone:"), gbcCli(2, 1, 1, 0, GridBagConstraints.NONE));
        cli.add(campo(txtTelefone), gbcCli(3, 1, 1, 0, GridBagConstraints.HORIZONTAL));
        cli.add(lblNumero, gbcCli(4, 1, 4, 0, GridBagConstraints.HORIZONTAL));
        cli.add(btnCadastrar, gbcCli(8, 1, 1, 0, GridBagConstraints.HORIZONTAL));

        for (JTextField t : new JTextField[]{txtNome, txtTelefone, txtDoc, txtValidade, txtEmail}) {
            editaveis.add(t);
            t.getDocument().addDocumentListener(simples(() -> alterado = true));
        }
        return cli;
    }

    /** DIREITA: itens do orçamento + observações, aviso de preço e total. */
    private JComponent criarBlocoItens() {
        JPanel itens = new JPanel(new BorderLayout(4, 4));
        itens.setBackground(FUNDO);
        itens.setBorder(borda(" ITENS DO ORÇAMENTO (✔ marca para converter • Qtd e Preço editáveis • Delete remove) "));
        estilo(tabItens);
        tabItens.setDefaultRenderer(Object.class, new RenderItens());
        tabItens.setDefaultRenderer(Boolean.class, new RenderSel());
        larguras(tabItens, 26, 30, 55, 70, 230, 30, 45, 62, 62, 75, 230);
        tabItens.getColumnModel().getColumn(C_SEL).setMaxWidth(32);
        // clique no cabeçalho "✔": marca / desmarca todos os itens liberados
        tabItens.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (tabItens.columnAtPoint(e.getPoint()) != C_SEL) return;
                boolean marcar = false;
                for (Orcamento.Item it : atual.itens) if (selecionavel(it) && !it.selecionado) { marcar = true; break; }
                for (Orcamento.Item it : atual.itens) if (selecionavel(it)) it.selecionado = marcar;
                modeloItens.fireTableDataChanged();
                atualizarTotal();
            }
        });
        tabItens.getTableHeader().setToolTipText("Clique no ✔ para marcar / desmarcar todos os itens liberados");
        tabItens.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "remover");
        tabItens.getActionMap().put("remover", acao(this::removerItem));
        JScrollPane rolagem = new JScrollPane(tabItens);
        rolagem.setMinimumSize(new Dimension(300, 120));
        itens.add(rolagem, BorderLayout.CENTER);

        // observações / aviso de preço / total, logo abaixo dos itens
        JPanel sul = new JPanel(new BorderLayout(8, 2));
        sul.setBackground(FUNDO);
        JPanel obs = new JPanel(new BorderLayout(4, 2));
        obs.setBackground(FUNDO);
        obs.add(rotulo("Observações (saem no orçamento):"), BorderLayout.NORTH);
        txtObs.setLineWrap(true);
        txtObs.setWrapStyleWord(true);
        txtObs.setFont(F_CAMPO);
        txtObs.getDocument().addDocumentListener(simples(() -> alterado = true));
        editaveis.add(txtObs);
        obs.add(new JScrollPane(txtObs), BorderLayout.CENTER);
        lblAviso.setFont(new Font("SansSerif", Font.BOLD, 12));
        lblAviso.setForeground(LARANJA);
        lblAviso.setMinimumSize(new Dimension(0, 0));
        sul.add(obs, BorderLayout.CENTER);
        sul.add(lblAviso, BorderLayout.SOUTH);   // aviso de senha na largura toda dos itens

        lblTotal.setFont(new Font("SansSerif", Font.BOLD, 22));
        lblTotal.setForeground(AZUL_ESCURO);
        lblTotal.setHorizontalAlignment(SwingConstants.RIGHT);
        lblTotal.setBorder(new EmptyBorder(0, 6, 0, 6));
        sul.add(lblTotal, BorderLayout.EAST);
        itens.add(sul, BorderLayout.SOUTH);
        return itens;
    }

    /** ESQUERDA: pesquisa de produtos (EAN13, controle, código do produto ou partes da descrição). */
    private JComponent criarBlocoProdutos() {
        JPanel pesq = new JPanel(new BorderLayout(4, 4));
        pesq.setBackground(FUNDO);
        pesq.setBorder(borda(" PESQUISA DE PRODUTOS (Enter ou duplo clique para incluir) "));

        JPanel linhaBusca = new JPanel(new BorderLayout(6, 2));
        linhaBusca.setBackground(FUNDO);
        linhaBusca.add(rotulo("Pesquisar (F3):"), BorderLayout.WEST);
        txtBusca.setFont(F_CAMPO);
        txtBusca.setToolTipText("EAN13, controle, código do produto ou partes da descrição (ex.: \"tom 110\" acha TOMADA 110V)");
        linhaBusca.add(txtBusca, BorderLayout.CENTER);
        JButton btnRecarregar = botao("Recarregar", Color.GRAY);
        btnRecarregar.setToolTipText("Recarregar produtos");
        btnRecarregar.addActionListener(e -> carregarProdutos());
        linhaBusca.add(btnRecarregar, BorderLayout.EAST);
        JLabel dica = new JLabel("EAN13, controle, código do produto ou partes da descrição — ex.: \"tom 110\" acha TOMADA 110V");
        dica.setFont(new Font("SansSerif", Font.ITALIC, 11));
        dica.setForeground(Color.GRAY);
        dica.setMinimumSize(new Dimension(0, 0));
        linhaBusca.add(dica, BorderLayout.SOUTH);
        editaveis.add(txtBusca);
        pesq.add(linhaBusca, BorderLayout.NORTH);

        estilo(tabProdutos);
        larguras(tabProdutos, 250, 70, 55, 30, 62, 62, 55);
        tabProdutos.getColumnModel().getColumn(0).setMaxWidth(900);
        JScrollPane rolagem = new JScrollPane(tabProdutos);
        rolagem.setMinimumSize(new Dimension(280, 120));
        pesq.add(rolagem, BorderLayout.CENTER);

        txtBusca.getDocument().addDocumentListener(simples(this::filtrarProdutos));
        txtBusca.addActionListener(e -> {
            if (tabProdutos.getRowCount() > 0) {
                tabProdutos.setRowSelectionInterval(0, 0);
                tabProdutos.requestFocusInWindow();
            }
        });
        // seta para baixo na pesquisa desce direto para a lista
        txtBusca.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "irParaLista");
        txtBusca.getActionMap().put("irParaLista", acao(() -> {
            if (tabProdutos.getRowCount() > 0) {
                tabProdutos.setRowSelectionInterval(0, 0);
                tabProdutos.requestFocusInWindow();
            }
        }));
        tabProdutos.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) incluirSelecionado(); }
        });
        tabProdutos.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "incluir");
        tabProdutos.getActionMap().put("incluir", acao(this::incluirSelecionado));
        return pesq;
    }

    /** Rodapé: botões de ação do orçamento. */
    private JComponent criarBotoesEditor() {
        JPanel bot = new JPanel(new FlowQuebra(FlowLayout.RIGHT, 6, 4));
        bot.setBackground(FUNDO);
        JButton bNovo = botao("Novo (F4)", Color.GRAY);
        JButton bRemover = botao("Remover Item (Del)", Color.DARK_GRAY);
        JButton bSalvar = botao("Salvar (F5)", AZUL);
        JButton bA4 = botao("PDF A4 (F6)", AZUL_ESCURO);
        JButton b80 = botao("Térmica 80mm (F7)", AZUL_ESCURO);
        JButton bSel = botao("Converter Selecionados (F8)", new Color(20, 100, 70));
        bSel.setToolTipText("Abre um NOVO orçamento só com os itens marcados (✔). O orçamento de origem continua com todos os itens.");
        JButton bConv = botao("Converter em Venda (F9)", VERDE);
        JButton bCanc = botao("Cancelar Orçamento", VERMELHO);
        JButton bVoltar = botao("Voltar p/ Orçamento", new Color(180, 110, 20));
        bVoltar.setToolTipText("Desfaz a conversão em venda (se a venda ainda não foi finalizada): "
                + "os itens saem do PDV, voltam ao estoque e o orçamento fica ABERTO.");
        bVoltar.addActionListener(e -> voltarParaOrcamento());
        JButton bFechar = botao("Fechar (Esc)", Color.GRAY);
        JButton bClonar = botao("Clonar Pedido", new Color(90, 60, 140));
        bClonar.setToolTipText("Cria um orçamento NOVO com o cliente e os itens de um pedido de venda, "
                + "em qualquer situação (inclusive CANCELADO). Não mexe no estoque nem no pedido.");
        bClonar.addActionListener(e -> clonarPedido());
        bNovo.addActionListener(e -> novo());
        bRemover.addActionListener(e -> removerItem());
        bSalvar.addActionListener(e -> salvar(true));
        bA4.addActionListener(e -> imprimirA4());
        b80.addActionListener(e -> imprimir80());
        bSel.addActionListener(e -> converterSelecionados());
        bConv.addActionListener(e -> converter());
        bCanc.addActionListener(e -> cancelarAtual());
        bFechar.addActionListener(e -> fecharTela());
        editaveis.add(bRemover);
        editaveis.add(bSalvar);
        editaveis.add(bSel);
        editaveis.add(bConv);
        editaveis.add(bCanc);
        JButton bEmail = email.EnvioEmail.botao("E-mail", this::documentoEmail);
        for (JButton b : new JButton[]{bNovo, bClonar, bRemover, bSalvar, bA4, b80, bEmail, bSel, bConv, bVoltar, bCanc, bFechar}) bot.add(b);
        return bot;
    }

    /** Constraints compactas da área do cliente (menos espaço vertical que gbc()). */
    private static GridBagConstraints gbcCli(int x, int y, int largura, double peso, int fill) {
        GridBagConstraints g = gbc(x, y, largura, peso, fill);
        g.insets = new Insets(1, 4, 1, 4);
        return g;
    }

    /** Coloca o cursor na pesquisa de produtos. */
    private void focarPesquisa() {
        abas.setSelectedIndex(0);
        txtBusca.requestFocusInWindow();
        txtBusca.selectAll();
    }

    /**
     * Esc / botão Fechar: fecha a tela (também quando ela está aberta como aba no menu principal).
     * Se houver itens não salvos, confirma antes para não perder o orçamento por engano.
     */
    private void fecharTela() {
        if (alterado && !atual.itens.isEmpty() && Orcamento.ABERTO.equals(atual.status)) {
            int r = JOptionPane.showConfirmDialog(this,
                    "O orçamento tem alterações não salvas.\nSalvar antes de fechar?", "Fechar Orçamentos",
                    JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
            if (r == JOptionPane.YES_OPTION && !salvar(false)) return;
        }
        // mesmo caminho do "X": a aba do menu principal é removida quando a janela é descartada
        dispatchEvent(new java.awt.event.WindowEvent(this, java.awt.event.WindowEvent.WINDOW_CLOSING));
        if (isDisplayable()) dispose();
    }

    private JComponent criarConsulta() {
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBackground(FUNDO);
        raiz.setBorder(new EmptyBorder(6, 8, 6, 8));
        JPanel filtros = new JPanel(new FlowQuebra(FlowLayout.LEFT, 8, 4));
        filtros.setBackground(FUNDO);
        filtros.setBorder(borda(" FILTROS "));
        filtros.add(rotulo("Situação:"));
        filtros.add(cbStatus);
        filtros.add(rotulo("Cliente / telefone / Nº:"));
        filtros.add(campo(txtFiltro));
        filtros.add(rotulo("De:"));
        filtros.add(campo(txtDe));
        filtros.add(rotulo("Até:"));
        filtros.add(campo(txtAte));
        JButton bPesq = botao("Pesquisar", AZUL);
        bPesq.addActionListener(e -> pesquisar());
        filtros.add(bPesq);
        txtFiltro.addActionListener(e -> pesquisar());
        cbStatus.addActionListener(e -> pesquisar());
        raiz.add(filtros, BorderLayout.NORTH);

        estilo(tabConsulta);
        tabConsulta.setDefaultRenderer(Object.class, new RenderConsulta());
        larguras(tabConsulta, 60, 120, 90, 380, 130, 50, 110, 110, 110);
        tabConsulta.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) abrirSelecionado(); }
        });
        raiz.add(new JScrollPane(tabConsulta), BorderLayout.CENTER);

        JPanel bot = new JPanel(new FlowQuebra(FlowLayout.RIGHT, 6, 4));
        bot.setBackground(FUNDO);
        JButton bAbrir = botao("Abrir (duplo clique)", AZUL);
        JButton bA4 = botao("PDF A4", AZUL_ESCURO);
        JButton b80 = botao("Térmica 80mm", AZUL_ESCURO);
        JButton bConv = botao("Converter em Venda", VERDE);
        JButton bCanc = botao("Cancelar Orçamento", VERMELHO);
        bAbrir.addActionListener(e -> abrirSelecionado());
        bA4.addActionListener(e -> { if (abrirSelecionado()) imprimirA4(); });
        b80.addActionListener(e -> { if (abrirSelecionado()) imprimir80(); });
        bConv.addActionListener(e -> { if (abrirSelecionado()) converter(); });
        bCanc.addActionListener(e -> { if (abrirSelecionado()) cancelarAtual(); });
        JButton bVoltar = botao("Voltar p/ Orçamento", new Color(180, 110, 20));
        bVoltar.addActionListener(e -> { if (abrirSelecionado()) { voltarParaOrcamento(); pesquisar(); } });
        JButton bEmail = email.EnvioEmail.botao("E-mail", () -> abrirSelecionado() ? documentoEmail() : null);
        JButton bClonarC = botao("Clonar Pedido", new Color(90, 60, 140));
        bClonarC.addActionListener(e -> clonarPedido());
        for (JButton b : new JButton[]{bClonarC, bAbrir, bA4, b80, bEmail, bConv, bVoltar, bCanc}) bot.add(b);
        raiz.add(bot, BorderLayout.SOUTH);
        return raiz;
    }

    private void configurarAtalhos() {
        JRootPane r = getRootPane();
        atalho(r, KeyEvent.VK_F2, this::buscarCliente);
        atalho(r, KeyEvent.VK_F3, this::focarPesquisa);
        atalho(r, KeyEvent.VK_F4, this::novo);
        atalho(r, KeyEvent.VK_F5, () -> salvar(true));
        atalho(r, KeyEvent.VK_F6, this::imprimirA4);
        atalho(r, KeyEvent.VK_F7, this::imprimir80);
        atalho(r, KeyEvent.VK_F8, this::converterSelecionados);
        atalho(r, KeyEvent.VK_F9, this::converter);
        atalho(r, KeyEvent.VK_ESCAPE, this::fecharTela);
    }

    // =========================================================================
    // PRODUTOS
    // =========================================================================
    private void carregarProdutos() {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<List<Orcamento.Produto>, Void>() {
            @Override protected List<Orcamento.Produto> doInBackground() throws Exception { return repo.carregarProdutos(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    produtos = get();
                    filtrarProdutos();
                } catch (Exception e) {
                    erro("Não foi possível carregar os produtos", e);
                }
            }
        }.execute();
    }

    /**
     * Pesquisa de produtos: EAN13, controle, código do produto ou PARTES da descrição, em qualquer ordem
     * e sem acentos (ex.: "tom 110" acha "TOMADA 110V"; "eletrica" acha "ELÉTRICA").
     * Ordem: código exato (EAN / controle / código do produto) primeiro, depois descrições que começam
     * com o 1º termo, depois as demais.
     */
    private void filtrarProdutos() {
        String texto = OrcamentoRepository.normalizarBusca(txtBusca.getText().trim());
        String[] termos = texto.isEmpty() ? new String[0] : texto.split("\\s+");
        List<Orcamento.Produto> exatos = new ArrayList<>();
        List<Orcamento.Produto> comecam = new ArrayList<>();
        List<Orcamento.Produto> demais = new ArrayList<>();
        for (Orcamento.Produto p : produtos) {
            boolean ok = true;
            for (String t : termos) if (!termoEncontrado(p, t)) { ok = false; break; }
            if (!ok) continue;
            if (termos.length == 1 && codigoExato(p, termos[0])) exatos.add(p);
            else if (termos.length > 0 && p.descricaoBusca.startsWith(termos[0])) comecam.add(p);
            else demais.add(p);
        }
        List<Orcamento.Produto> r = new ArrayList<>(exatos);
        r.addAll(comecam);
        r.addAll(demais);
        modeloProdutos.setDados(r.size() > 400 ? new ArrayList<>(r.subList(0, 400)) : r);
    }

    /**
     * Um termo da pesquisa bate com o produto se:
     *  - está em qualquer parte da DESCRIÇÃO ("tom" acha TOMADA, "110" acha 110V); ou
     *  - é o EAN / controle / código do produto exato (zeros à esquerda ignorados); ou
     *  - é PARTE de um código, quando tem letras (ex.: "tm-1") ou 5+ dígitos (parte do EAN13).
     * Números curtos ("110") não procuram dentro dos códigos, senão "tom 110" traria
     * também produtos de controle 1102, 11050 etc.
     */
    private static boolean termoEncontrado(Orcamento.Produto p, String termo) {
        if (p.descricaoBusca.contains(termo)) return true;
        if (codigoExato(p, termo)) return true;
        boolean parteDeCodigo = termo.length() >= 5 || (termo.length() >= 2 && !termo.matches("\\d+"));
        if (!parteDeCodigo) return false;
        for (String c : new String[]{p.ean, String.valueOf(p.controle), p.codigoProduto}) {
            if (c != null && OrcamentoRepository.normalizarBusca(c).contains(termo)) return true;
        }
        return false;
    }

    /** true se o termo for exatamente o EAN, o controle ou o código do produto (zeros à esquerda ignorados). */
    private static boolean codigoExato(Orcamento.Produto p, String termo) {
        for (String c : new String[]{p.ean, String.valueOf(p.controle), p.codigoProduto}) {
            if (c == null || c.trim().isEmpty()) continue;
            String a = c.trim().toLowerCase(java.util.Locale.ROOT);
            if (a.equals(termo)) return true;
            if (a.matches("\\d+") && termo.matches("\\d+")
                    && a.replaceFirst("^0+(?=\\d)", "").equals(termo.replaceFirst("^0+(?=\\d)", ""))) return true;
        }
        return false;
    }

    private void incluirSelecionado() {
        if (!podeEditar()) return;
        int l = tabProdutos.getSelectedRow();
        if (l < 0) return;
        Orcamento.Produto p = modeloProdutos.get(tabProdutos.convertRowIndexToModel(l));
        fichaInclusao(p);
    }


    /** Mesma ficha do PDV: quantidade e valor, com as regras de custo / preço tabela. */
    private void fichaInclusao(Orcamento.Produto p) {
        JPanel f = new JPanel(new GridLayout(0, 2, 6, 5));
        f.add(new JLabel("Código / Controle:"));
        f.add(new JLabel((p.codigoProduto.isEmpty() ? "-" : p.codigoProduto) + "  /  " + p.controle));
        f.add(new JLabel("Descrição:"));
        f.add(new JLabel(p.descricao));
        f.add(new JLabel("Estoque atual (informativo):"));
        f.add(new JLabel(OrcamentoPdf.QTD.format(p.estoque) + "   (o orçamento não baixa estoque)"));
        f.add(new JLabel("Preço de Venda - abaixo pede senha (R$):"));
        f.add(new JLabel(String.format("%.2f", p.precoTabela)));
        f.add(new JLabel("Preço Margem (R$):"));
        f.add(new JLabel(String.format("%.2f", p.precoMargem)));
        f.add(new JLabel("Quantidade:"));
        JTextField tq = new JTextField("1");
        f.add(tq);
        f.add(new JLabel("Valor unitário (R$):"));
        JTextField tv = new JTextField(String.format("%.2f", p.precoMargem));
        f.add(tv);
        // 1.9.3: só teclado - abre na Quantidade já selecionada (azul, é só digitar por cima); Enter vai para o
        // Valor unitário (também selecionado); Enter vai para o OK; Enter no OK grava. ESC fecha sem incluir.
        if (!visao.DialogoQuantidadeValor.mostrar(this, "Incluir no orçamento", f, tq, tv)) return;
        double qtd = numero(tq.getText(), 1);
        if (qtd <= 0) qtd = 1;
        double valor = numero(tv.getText(), p.precoTabela);
        if (valor <= 0) {
            JOptionPane.showMessageDialog(this, "Informe um valor maior que zero.", "Valor Inválido", JOptionPane.ERROR_MESSAGE);
            fichaInclusao(p);
            return;
        }

        // Abaixo do custo (2 senhas) ou do preço de venda (1 senha): só avisa, as senhas são pedidas ao salvar
        visao.ControlePreco.Faixa faixa = visao.ControlePreco.avisar(this, p.descricao, valor, p.precoTabela, p.custo,
                "ao SALVAR o orçamento");
        if (faixa.senhas > 0) senhasAutorizadas = 0;
        Orcamento.Item it = new Orcamento.Item();
        it.controle = p.controle;
        it.codigoProduto = p.codigoProduto;
        it.descricao = p.descricao;
        it.unidade = p.unidade;
        it.quantidade = qtd;
        it.precoTabela = p.precoTabela;
        it.precoUnitario = valor;
        it.custo = p.custo;
        atual.itens.add(it);
        alterado = true;
        modeloItens.fireTableDataChanged();
        if (tabItens.getRowCount() > 0) { // o item novo fica na 1ª linha: destaca e mostra
            int v = tabItens.convertRowIndexToView(0);
            if (v >= 0) { tabItens.setRowSelectionInterval(v, v); tabItens.scrollRectToVisible(tabItens.getCellRect(v, 0, true)); }
        }
        atualizarTotal();
        txtBusca.requestFocusInWindow();
        txtBusca.selectAll();
    }

    private void removerItem() {
        if (!podeEditar()) return;
        int l = tabItens.getSelectedRow();
        if (l < 0) { aviso("Selecione o item a remover."); return; }
        if (tabItens.isEditing()) tabItens.getCellEditor().cancelCellEditing();
        Orcamento.Item it = itemDaLinha(tabItens.convertRowIndexToModel(l));
        if (!it.liberado()) {
            aviso("Este item não pode ser removido daqui:\n" + modeloItens.getValueAt(tabItens.convertRowIndexToModel(l), C_SITUACAO)
                    + (Orcamento.Item.EM_CONVERSAO.equals(it.situacao)
                    ? "\n\nPara devolvê-lo, exclua o item no orçamento Nº " + it.convOrcamentoId + " ou cancele aquela conversão." : ""));
            return;
        }
        if (atual.ehConversaoParcial()) {
            // conversão parcial: o item excluído volta LIBERADO para o orçamento de origem
            if (atual.itens.size() == 1) {
                int r = JOptionPane.showConfirmDialog(this, "É o último item desta conversão.\n"
                                + "Cancelar a conversão? O item volta LIBERADO para o orçamento Nº " + atual.origemId + ".",
                        "Remover item", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (r == JOptionPane.YES_OPTION) cancelarConversao();
                return;
            }
            int r = JOptionPane.showConfirmDialog(this, "Remover \"" + it.descricao + "\" desta conversão?\n"
                            + "O item volta LIBERADO para o orçamento Nº " + atual.origemId + ".",
                    "Remover item", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
            atual.itens.remove(it);
            alterado = true;
            modeloItens.fireTableDataChanged();
            atualizarTotal();
            if (atual.id != 0) salvar(false);   // grava já: a origem passa a ver o item liberado
            return;
        }
        atual.itens.remove(it);
        alterado = true;
        modeloItens.fireTableDataChanged();
        atualizarTotal();
    }

    /**
     * CONVERSÃO PARCIAL: os itens marcados (✔) vão para um NOVO orçamento, que abre na tela para conferir.
     * No orçamento de origem eles ficam EM CONVERSÃO; ao converter o novo em venda ficam FATURADOS
     * (vermelho riscado, com a nota e o dia). Excluir o item no novo orçamento ou cancelá-lo devolve
     * o item LIBERADO (verde) para nova conversão.
     */
    private void converterSelecionados() {
        if (!Orcamento.ABERTO.equals(atual.status)) {
            aviso("Só orçamento ABERTO pode ter itens convertidos (este está " + atual.status + ").");
            return;
        }
        if (atual.ehConversaoParcial()) {
            aviso("Este orçamento já é a conversão de itens do orçamento Nº " + atual.origemId + ".\n"
                    + "Confira os itens e use Converter em Venda (F9), ou remova os itens que não vão agora.");
            return;
        }
        if (tabItens.isEditing()) tabItens.getCellEditor().stopCellEditing();
        List<String> uids = new ArrayList<>();
        double total = 0;
        for (Orcamento.Item it : atual.itens) {
            if (it.selecionado && it.liberado()) {
                uids.add(it.uid);
                total += it.total();
            }
        }
        if (uids.isEmpty()) {
            aviso("Marque (✔) os itens que vão ser convertidos.\nClique no ✔ do cabeçalho para marcar todos os liberados.");
            return;
        }
        if (!garantirSalvo()) return;
        String cliAtual = atual.clienteNome.isEmpty() ? "(sem cliente)" : atual.clienteNome;
        Object[] opCli = {"Sim, para " + abreviar(cliAtual, 30), "Sim, para OUTRO cliente...", "Não"};
        int r = JOptionPane.showOptionDialog(this, "Abrir um NOVO orçamento com " + uids.size() + " item(ns) - "
                        + OrcamentoPdf.MOEDA.format(total) + "?\n\n"
                        + "O orçamento Nº " + atual.id + " continua com todos os itens (referência).\n"
                        + "No novo orçamento você confere, altera ou exclui itens e converte em venda (F9).\n\n"
                        + "Para qual cliente? (ex.: orçamento da matriz que será faturado para a filial: escolha OUTRO cliente)",
                "Converter Selecionados", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opCli, opCli[0]);
        if (r != 0 && r != 1) return;
        DialogoClienteOrcamento.Escolha outroCli = null;
        if (r == 1) {
            outroCli = DialogoClienteOrcamento.escolher(this, repo, "");
            if (outroCli == null) return;
            if (!outroCli.codigoCadastro.matches("\\d+")) {
                aviso("Escolha um cliente do cadastro (com código) para faturar.");
                return;
            }
        }
        try {
            long origem = atual.id;
            Orcamento novo = repo.criarConversaoParcial(origem, uids, usuario);
            Orcamento aberto = repo.carregar(novo.id);
            atual = aberto != null ? aberto : novo;
            senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(atual.autorizadoPor);
            mostrar(atual);
            abas.setSelectedIndex(0);
            if (outroCli != null) {              // 1.12.1: o novo orcamento fica no nome do outro cliente (ex.: filial)
                usarCliente(outroCli);
                if (!salvar(false)) return;
            }
            JOptionPane.showMessageDialog(this, "Orçamento Nº " + atual.id + " criado com os itens do orçamento Nº " + origem
                            + (outroCli != null ? " para o cliente " + outroCli.nome : "") + ".\n\n"
                            + "Confira: altere quantidade / preço, exclua o que não vai agora (volta para o Nº " + origem + ")\n"
                            + "e converta em venda com F9. Cancelar este orçamento devolve todos os itens.",
                    "Converter Selecionados", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível converter os itens", e);
        }
    }

    /** Cancela a conversão parcial aberta: todos os itens voltam LIBERADOS para a origem, que é reaberta. */
    private void cancelarConversao() {
        long origem = atual.origemId;
        try {
            repo.cancelar(atual.id);
            atual.status = Orcamento.CANCELADO;
            Orcamento o = repo.carregar(origem);
            if (o != null) {
                atual = o;
                senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(o.autorizadoPor);
            }
            mostrar(atual);
            JOptionPane.showMessageDialog(this, "Conversão cancelada. Os itens voltaram LIBERADOS para o orçamento Nº " + origem + ".",
                    "Orçamento", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível cancelar", e);
        }
    }

    // =========================================================================
    // CLIENTE
    // =========================================================================
    private void buscarCliente() {
        if (!podeEditar()) return;
        abas.setSelectedIndex(0);
        String inicial = !txtTelefone.getText().trim().isEmpty() ? txtTelefone.getText() : txtNome.getText();
        // 1.9.3: mesma tela de consulta do F2 da Tela de Vendas (grade com nome, CPF/CNPJ, telefone e cidade); ESC fecha
        DialogoClienteOrcamento.Escolha esc = DialogoClienteOrcamento.escolher(this, repo, inicial);
        if (esc == null) return;
        txtNome.setText(esc.nome);
        if (!esc.telefone.isEmpty()) txtTelefone.setText(esc.telefone);
        if (!esc.email.isEmpty()) txtEmail.setText(esc.email);
        if (!esc.doc.isEmpty()) txtDoc.setText(esc.doc);
        txtCodCliente.setText(esc.codigoCadastro);
        alterado = true;
        txtTelefone.requestFocusInWindow();
    }

    /** 1.12.1: coloca o orçamento no nome do cliente escolhido (todos os campos, inclusive os vazios). */
    private void usarCliente(DialogoClienteOrcamento.Escolha esc) {
        txtNome.setText(esc.nome);
        txtTelefone.setText(esc.telefone);
        txtEmail.setText(esc.email);
        txtDoc.setText(esc.doc);
        txtCodCliente.setText(esc.codigoCadastro);
        alterado = true;
    }

    private static String abreviar(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 3) + "..."; }

    /** Cliente informou CPF/CNPJ: vai para o Cadastro de Clientes e o orçamento fica ligado ao código. */
    private boolean cadastrarCliente() {
        if (!podeEditar()) return false;
        String doc = txtDoc.getText().replaceAll("\\D", "");
        if (doc.length() != 11 && doc.length() != 14) {
            aviso("Preencha o CPF (11 dígitos) ou CNPJ (14 dígitos) do cliente para cadastrar.");
            txtDoc.requestFocusInWindow();
            return false;
        }
        if (txtNome.getText().trim().isEmpty()) { aviso("Preencha o nome do cliente."); return false; }
        if (!txtCodCliente.getText().trim().isEmpty()) {
            aviso("Este orçamento já está ligado ao cliente de código " + txtCodCliente.getText().trim() + ".");
            return true;
        }
        try {
            String cod = repo.cadastrarCliente(txtNome.getText(), txtDoc.getText(), txtTelefone.getText(), txtEmail.getText());
            txtCodCliente.setText(cod);
            alterado = true;
            if (atual.itens.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Cliente cadastrado com o código " + cod + ".");
            } else if (salvar(false)) {
                JOptionPane.showMessageDialog(this, "Cliente cadastrado com o código " + cod + " e ligado ao orçamento Nº " + atual.id + ".");
            }
            return true;
        } catch (Exception e) {
            erro("Não foi possível cadastrar o cliente", e);
            return false;
        }
    }

    // =========================================================================
    // AÇÕES
    // =========================================================================
    private void novo() {
        if (alterado && !atual.itens.isEmpty() && Orcamento.ABERTO.equals(atual.status)) {
            int r = JOptionPane.showConfirmDialog(this, "O orçamento atual tem alterações não salvas.\nSalvar antes?",
                    "Novo orçamento", JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
            if (r == JOptionPane.YES_OPTION && !salvar(false)) return;
        }
        atual = novoOrcamento();
        senhasAutorizadas = 0;
        mostrar(atual);
        abas.setSelectedIndex(0);
        txtNome.requestFocusInWindow();
    }

    /** Abre o orçamento informado na aba de edição (usado pela clonagem no Cancelamento de Pedido). */
    public void abrirOrcamento(long id) {
        if (alterado && !atual.itens.isEmpty() && Orcamento.ABERTO.equals(atual.status) && atual.id != id) {
            int r = JOptionPane.showConfirmDialog(this, "O orçamento atual tem alterações não salvas.\nSalvar antes?",
                    "Abrir orçamento " + id, JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
            if (r == JOptionPane.YES_OPTION && !salvar(false)) return;
        }
        try {
            Orcamento o = repo.carregar(id);
            if (o == null) { aviso("Orçamento " + id + " não encontrado."); return; }
            atual = o;
            senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(o.autorizadoPor);
            mostrar(o);
            abas.setSelectedIndex(0);
        } catch (Exception e) {
            erro("Não foi possível abrir o orçamento " + id, e);
        }
    }

    /** Pergunta o Nº do pedido de venda e cria um orçamento novo com o cliente e os itens dele. */
    private void clonarPedido() {
        String n = JOptionPane.showInputDialog(this,
                "Nº do pedido de venda para clonar\n(qualquer situação, inclusive CANCELADO):",
                "Clonar pedido para orçamento", JOptionPane.QUESTION_MESSAGE);
        if (n == null) return;
        n = n.replaceAll("\\D", "");
        if (n.isEmpty()) { aviso("Informe o número do pedido."); return; }
        clonarPedido(Long.parseLong(n));
    }

    /**
     * Cria um orçamento novo a partir do pedido de venda e abre ele na tela para alterar.
     * Também é chamado pelo Cancelamento de Pedido.
     */
    public void clonarPedido(long idVenda) {
        if (alterado && !atual.itens.isEmpty() && Orcamento.ABERTO.equals(atual.status)) {
            int r = JOptionPane.showConfirmDialog(this, "O orçamento atual tem alterações não salvas.\nSalvar antes?",
                    "Clonar pedido", JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
            if (r == JOptionPane.YES_OPTION && !salvar(false)) return;
        }
        int ok = JOptionPane.showConfirmDialog(this,
                "Criar um orçamento NOVO com o cliente e os itens do pedido Nº " + idVenda + "?\n\n"
                        + "O pedido, o estoque e a ficha do cliente NÃO são alterados.",
                "Clonar pedido para orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) return;
        Calendar val = Calendar.getInstance();
        val.add(Calendar.DAY_OF_MONTH, DIAS_VALIDADE);
        try {
            OrcamentoRepository.Clonagem r = repo.clonarPedido(idVenda, val.getTime(), usuario);
            Orcamento o = repo.carregar(r.orcamento.id);
            atual = o != null ? o : r.orcamento;
            senhasAutorizadas = 0;
            mostrar(atual);
            abas.setSelectedIndex(0);
            String msg = "Orçamento Nº " + atual.id + " criado a partir do pedido Nº " + idVenda
                    + " (" + r.statusPedido + ").\nAltere o que precisar e salve (F5).";
            if (!r.itensFora.isEmpty())
                msg += "\n\nAtenção: itens não encontrados no cadastro de produtos ficaram de fora:\n"
                        + String.join("\n", r.itensFora);
            JOptionPane.showMessageDialog(this, msg, "Clonar pedido", r.itensFora.isEmpty()
                    ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível clonar o pedido " + idVenda, e);
        }
    }

    /** Passa os campos da tela para o orçamento e valida. */
    private boolean lerTela() {
        if (tabItens.isEditing()) tabItens.getCellEditor().stopCellEditing();
        atual.clienteNome = txtNome.getText().trim();
        atual.clienteTelefone = txtTelefone.getText().trim();
        atual.clienteDoc = txtDoc.getText().trim();
        atual.clienteEmail = txtEmail.getText().trim();
        if (!atual.clienteEmail.isEmpty() && !atual.clienteEmail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            aviso("E-mail inválido.");
            txtEmail.requestFocusInWindow();
            return false;
        }
        atual.clienteId = txtCodCliente.getText().trim();
        atual.observacoes = txtObs.getText().trim();
        if (atual.usuario == null || atual.usuario.isEmpty()) atual.usuario = usuario;
        String v = txtValidade.getText().trim();
        if (v.isEmpty()) {
            atual.validade = null;
        } else {
            try {
                SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
                f.setLenient(false);
                atual.validade = f.parse(v);
            } catch (Exception e) {
                aviso("Validade inválida. Use dd/mm/aaaa.");
                txtValidade.requestFocusInWindow();
                return false;
            }
        }
        if (atual.clienteNome.isEmpty() && atual.clienteTelefone.isEmpty()) {
            aviso("Informe o NOME e/ou o TELEFONE do cliente.");
            txtNome.requestFocusInWindow();
            return false;
        }
        if (atual.itens.isEmpty()) {
            aviso("Inclua pelo menos um produto no orçamento.");
            txtBusca.requestFocusInWindow();
            return false;
        }
        return true;
    }

    /** Salva (pedindo 1 administrador se houver item abaixo do preço de venda; 2 se abaixo do custo). */
    private boolean salvar(boolean avisar) {
        if (!Orcamento.ABERTO.equals(atual.status)) {
            if (avisar) aviso("Este orçamento está " + atual.status + " e não pode mais ser alterado.");
            return atual.id != 0;
        }
        if (!lerTela()) return false;
        List<String> abaixoCusto = new ArrayList<>();
        List<String> abaixoVenda = new ArrayList<>();
        for (int i = 0; i < atual.itens.size(); i++) {
            Orcamento.Item it = atual.itens.get(i);
            if (it.abaixoDoCusto()) {
                abaixoCusto.add(String.format("Item %d - %s: R$ %.2f (custo R$ %.2f)",
                        i + 1, it.descricao, it.precoUnitario, it.custo));
            } else if (it.abaixoDaTabela()) {
                abaixoVenda.add(String.format("Item %d - %s: R$ %.2f (preço de venda R$ %.2f)",
                        i + 1, it.descricao, it.precoUnitario, it.precoTabela));
            }
        }
        int senhasNecessarias = !abaixoCusto.isEmpty() ? 2 : !abaixoVenda.isEmpty() ? 1 : 0;
        if (senhasNecessarias > senhasAutorizadas) {
            String admin = visao.ControlePreco.autorizar(this, abaixoCusto, abaixoVenda, "Orçamento");
            if (admin == null) {
                JOptionPane.showMessageDialog(this, "Orçamento não autorizado. Não foi salvo.", "Acesso Negado",
                        JOptionPane.ERROR_MESSAGE);
                return false;
            }
            atual.autorizadoPor = admin;
            senhasAutorizadas = senhasNecessarias;
        }
        if (senhasNecessarias == 0) {
            atual.autorizadoPor = "";
            senhasAutorizadas = 0;
        }
        try {
            repo.salvar(atual);
            alterado = false;
            mostrarCabecalho();
            if (avisar) {
                JOptionPane.showMessageDialog(this, "Orçamento Nº " + atual.id + " salvo.\nTotal: "
                        + OrcamentoPdf.MOEDA.format(atual.total()), "Orçamento", JOptionPane.INFORMATION_MESSAGE);
            }
            return true;
        } catch (Exception e) {
            erro("Não foi possível salvar o orçamento", e);
            return false;
        }
    }

    private boolean garantirSalvo() {
        if (Orcamento.ABERTO.equals(atual.status) && (alterado || atual.id == 0)) return salvar(false);
        if (atual.id == 0) { aviso("Monte e salve o orçamento primeiro."); return false; }
        return true;
    }

    private void imprimirA4() {
        if (!garantirSalvo()) return;
        try {
            File arq = new File(OrcamentoPdf.pasta(), "ORCAMENTO_" + atual.id + ".pdf");
            OrcamentoPdf.gerar(atual, OrcamentoPdf.carregarEmpresa(), arq);
            try {
                Desktop.getDesktop().open(arq);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "PDF gerado em:\n" + arq.getAbsolutePath());
            }
        } catch (Exception e) {
            erro("Erro ao gerar o PDF", e);
        }
    }

    /** Orcamento atual para o botao "E-mail": gera o PDF A4 e traz o e-mail do cliente (ou deixa livre). */
    private email.EnvioEmail.Documento documentoEmail() {
        if (!garantirSalvo()) return null;
        try {
            File arq = new File(OrcamentoPdf.pasta(), "ORCAMENTO_" + atual.id + ".pdf");
            OrcamentoPdf.gerar(atual, OrcamentoPdf.carregarEmpresa(), arq);
            return email.EnvioEmail.documento(email.ConfigEmail.Tipo.ORCAMENTO, String.valueOf(atual.id))
                    .cliente(atual.clienteId, atual.clienteNome, atual.clienteEmail)
                    .campo("valor", OrcamentoPdf.MOEDA.format(atual.total()))
                    .anexo(arq);
        } catch (Exception e) {
            erro("Erro ao gerar o PDF", e);
            return null;
        }
    }

    private void imprimir80() {
        if (!garantirSalvo()) return;
        OrcamentoCupom80.mostrarPrevia(this, atual, OrcamentoPdf.carregarEmpresa());
    }

    /** Fechou negócio: transfere para o PDV e baixa o estoque. */
    private void converter() {
        if (!Orcamento.ABERTO.equals(atual.status)) {
            aviso("Só orçamento ABERTO pode ser convertido em venda (este está " + atual.status + ").");
            return;
        }
        if (!atual.ehConversaoParcial() && atual.temHistoricoConversao()) {
            aviso("Este orçamento já tem itens faturados ou em conversão.\n"
                    + "Marque (✔) os itens LIBERADOS e use Converter Selecionados (F8).");
            return;
        }
        if (!garantirSalvo()) return;

        if (atual.vencido()) {
            int r = JOptionPane.showConfirmDialog(this, "Este orçamento está VENCIDO (validade "
                    + DATA.format(atual.validade) + ").\nOs preços podem ter mudado. Converter assim mesmo?",
                    "Orçamento vencido", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }
        try {
            if (repo.existePreVendaAberta(OrcamentoRepository.ipLocal())) {
                JOptionPane.showMessageDialog(this, "Já existe uma venda sendo digitada no PDV deste computador.\n"
                        + "Finalize essa venda ou cancele com \"Nova Venda (F1)\" na tela de Vendas\n"
                        + "(os itens voltam para o estoque) antes de converter o orçamento.",
                        "PDV ocupado", JOptionPane.WARNING_MESSAGE);
                return;
            }
        } catch (Exception e) {
            erro("Não foi possível verificar o PDV", e);
            return;
        }

        // equipamentos controlados (chopeira etc.): precisa haver unidade livre
        for (Orcamento.Item it : atual.itens) {
            double qtd = 0;
            for (Orcamento.Item x : atual.itens) if (x.controle == it.controle) qtd += x.quantidade;
            if (!estoque.AvisoEquipamento.podeVender(this, it.controle, qtd, usuario)) return;
        }

        // estoque (informativo, igual ao PDV: avisa e deixa seguir)
        StringBuilder semEstoque = new StringBuilder();
        for (Orcamento.Item it : atual.itens) {
            Orcamento.Produto p = produto(it.controle);
            if (p != null && p.estoque < it.quantidade) {
                semEstoque.append("\n• ").append(it.descricao).append("  (estoque ")
                        .append(OrcamentoPdf.QTD.format(p.estoque)).append(", pedido ")
                        .append(OrcamentoPdf.QTD.format(it.quantidade)).append(")");
            }
        }
        if (semEstoque.length() > 0) {
            int r = JOptionPane.showConfirmDialog(this, "Produtos com estoque insuficiente:" + semEstoque
                    + "\n\nConverter assim mesmo?", "Estoque", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }

        int codCliente = 1;
        if (atual.clienteId.matches("\\d+")) {
            codCliente = Integer.parseInt(atual.clienteId);
        } else {
            String doc = atual.clienteDoc.replaceAll("\\D", "");
            boolean temDoc = doc.length() == 11 || doc.length() == 14;
            Object[] op = temDoc
                    ? new Object[]{"Cadastrar com o CPF/CNPJ", "Buscar no cadastro", "Usar Consumidor Padrão", "Voltar"}
                    : new Object[]{"Buscar no cadastro", "Usar Consumidor Padrão", "Voltar"};
            int r = JOptionPane.showOptionDialog(this, "O cliente \"" + atual.clienteNome + "\" não está no cadastro de clientes.\n"
                            + (temDoc ? "Como o CPF/CNPJ foi informado, ele pode ser cadastrado agora."
                            : "Sem CPF/CNPJ, os dados continuam guardados como pré-cadastro."), "Cliente da venda",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
            if (!temDoc && r >= 0) r++; // alinha as opções
            if (r == 0) {
                if (!cadastrarCliente()) return;
                if (!txtCodCliente.getText().trim().matches("\\d+")) return;
                if (!salvar(false)) return;
                codCliente = Integer.parseInt(atual.clienteId);
            } else if (r == 1) {
                buscarCliente();
                if (!txtCodCliente.getText().trim().matches("\\d+")) return;
                if (!salvar(false)) return;
                codCliente = Integer.parseInt(atual.clienteId);
            } else if (r != 2) {
                return;
            }
        }

        // 1.12.1: faturar para outro cliente (ex.: orcamento da matriz faturado agora para a filial)
        String nomeFaturar = atual.clienteNome.isEmpty() ? "Consumidor Padrão" : atual.clienteNome;
        while (true) {
            Object[] op = {"Sim, transferir", "Faturar para OUTRO cliente...", "Não"};
            int ok = JOptionPane.showOptionDialog(this, "Transferir o orçamento Nº " + atual.id + " para o PDV?\n\n"
                            + atual.itens.size() + " item(ns) - " + OrcamentoPdf.MOEDA.format(atual.total())
                            + "\nCliente da venda: " + codCliente + " - " + nomeFaturar
                            + "\nO ESTOQUE dos produtos será baixado agora.", "Converter em Venda",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
            if (ok == 0) break;
            if (ok != 1) return;
            DialogoClienteOrcamento.Escolha esc = DialogoClienteOrcamento.escolher(this, repo, "");
            if (esc == null) continue;
            if (!esc.codigoCadastro.matches("\\d+")) { aviso("Escolha um cliente do cadastro (com código)."); continue; }
            usarCliente(esc);                    // o orcamento fica registrado no nome de quem foi faturado
            if (!salvar(false)) return;
            codCliente = Integer.parseInt(esc.codigoCadastro);
            nomeFaturar = esc.nome;
        }

        try {
            OrcamentoRepository.Conversao cv = repo.converterEmVenda(atual, codCliente, usuario);
            mostrar(atual);
            carregarProdutos(); // estoque atualizado
            JOptionPane.showMessageDialog(this, "Orçamento Nº " + atual.id + " CONVERTIDO!\n\n"
                            + (atual.ehConversaoParcial() ? "No orçamento Nº " + atual.origemId
                            + " estes itens ficam FATURADOS (vermelho) e os demais continuam LIBERADOS.\n\n" : "")
                            + "A Tela de Vendas vai abrir com os itens do orçamento.\n"
                            + "Confira e finalize com F12.",
                    "Converter em Venda", JOptionPane.INFORMATION_MESSAGE);
            if (aoConverter != null) SwingUtilities.invokeLater(() -> aoConverter.accept(cv));
        } catch (Exception e) {
            erro("Não foi possível converter", e);
        }
    }

    private void cancelarAtual() {
        if (atual.id == 0) { aviso("Este orçamento ainda não foi salvo."); return; }
        if (!Orcamento.ABERTO.equals(atual.status)) { aviso("Só orçamento ABERTO pode ser cancelado."); return; }
        if (atual.ehConversaoParcial()) {
            int r = JOptionPane.showConfirmDialog(this, "Cancelar a conversão Nº " + atual.id + "?\n"
                            + "Todos os itens voltam LIBERADOS para o orçamento Nº " + atual.origemId + ".", "Cancelar conversão",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r == JOptionPane.YES_OPTION) cancelarConversao();
            return;
        }
        int r = JOptionPane.showConfirmDialog(this, "Cancelar o orçamento Nº " + atual.id + "?"
                        + (atual.temHistoricoConversao() ? "\nOs itens já faturados continuam nas vendas; só os liberados deixam de valer." : ""),
                "Cancelar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        try {
            repo.cancelar(atual.id);
            atual.status = Orcamento.CANCELADO;
            mostrar(atual);
        } catch (Exception e) {
            erro("Não foi possível cancelar", e);
        }
    }

    /**
     * "Voltar para Orçamento": desfaz a conversão em venda enquanto a venda não foi finalizada no PDV
     * (convertido por engano ou o cliente desistiu). Os itens saem do PDV, o estoque volta e o
     * orçamento fica ABERTO de novo. No orçamento de origem de uma conversão parcial, desfaz a
     * conversão dos itens FATURADOS (se houver mais de uma, pergunta qual).
     */
    private void voltarParaOrcamento() {
        if (atual == null || atual.id == 0) { aviso("Abra um orçamento convertido em venda."); return; }
        if (Orcamento.CANCELADO.equals(atual.status)) { aviso("Este orçamento está CANCELADO."); return; }

        long alvo;
        if (Orcamento.CONVERTIDO.equals(atual.status) && !temConversaoFilha()) {
            alvo = atual.id;
        } else {
            java.util.TreeSet<Long> conv = new java.util.TreeSet<>();
            for (Orcamento.Item it : atual.itens) {
                if (Orcamento.Item.FATURADO.equals(it.situacao) && it.convOrcamentoId != 0 && it.convOrcamentoId != atual.id) {
                    conv.add(it.convOrcamentoId);
                }
            }
            if (conv.isEmpty()) {
                if (Orcamento.CONVERTIDO.equals(atual.status)) {
                    alvo = atual.id;
                } else if (Orcamento.ABERTO.equals(atual.status) && atual.ehConversaoParcial()) {
                    // conversão (filho) ainda aberta: devolve os itens ao pai e encerra o filho
                    int r = JOptionPane.showConfirmDialog(this, "Este orçamento Nº " + atual.id + " é uma conversão do orçamento Nº "
                                    + atual.origemId + ".\nDevolver os itens para o orçamento Nº " + atual.origemId
                                    + " (ficam LIBERADOS) e encerrar a conversão Nº " + atual.id + "?",
                            "Voltar para Orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                    if (r == JOptionPane.YES_OPTION) cancelarConversao();
                    return;
                } else {
                    aviso("Este orçamento não tem itens convertidos em venda para voltar.");
                    return;
                }
            } else if (conv.size() == 1) {
                alvo = conv.first();
            } else {
                Object[] op = new Object[conv.size()];
                int i = 0;
                for (Long id : conv) op[i++] = "Conversão Nº " + id;
                Object esc = JOptionPane.showInputDialog(this, "Este orçamento tem mais de uma conversão em venda.\n"
                                + "Qual delas deve voltar para o orçamento?", "Voltar para Orçamento",
                        JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
                if (esc == null) return;
                alvo = Long.parseLong(esc.toString().replaceAll("\\D", ""));
            }
        }

        int r = JOptionPane.showConfirmDialog(this,
                "Voltar o orçamento Nº " + alvo + " para ABERTO?\n\n"
                        + "• Os itens deste orçamento que estão no PDV saem da venda e VOLTAM PARA O ESTOQUE.\n"
                        + "• O orçamento volta a ficar ABERTO, com os itens LIBERADOS para converter de novo.\n"
                        + "• Só é possível se a venda ainda NÃO foi finalizada (pedido / nota).",
                "Voltar para Orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;

        try {
            OrcamentoRepository.Desfeita d = repo.desfazerConversao(alvo, usuario);
            // Tela de Vendas aberta neste computador: tira os itens da tela sem mexer de novo no estoque
            visao.SistemaVendasSAPExtendido.recarregarPreVendaSeAberta();

            Orcamento o = repo.carregar(atual.id);
            if (o != null) {
                atual = o;
                senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(o.autorizadoPor);
                mostrar(o);
            }
            String resumo = "Orçamento Nº " + alvo + " voltou para ABERTO."
                    + (d.linhasDevolvidas > 0 ? "\n" + d.linhasDevolvidas + " item(ns) saíram do PDV e voltaram para o estoque." : "")
                    + (d.linhasJaFora > 0 ? "\n" + d.linhasJaFora + " item(ns) já tinham saído do PDV (estoque já devolvido)." : "")
                    + (d.origemReaberta ? "\nO orçamento de origem também voltou a ABERTO." : "");

            // Conversão parcial (orçamento filho): oferece devolver os itens ao orçamento pai e encerrar o filho
            if (d.origemId != 0) {
                int r2 = JOptionPane.showConfirmDialog(this, resumo + "\n\n"
                                + "Este orçamento Nº " + alvo + " é uma conversão do orçamento Nº " + d.origemId + ".\n"
                                + "Devolver os itens para o orçamento Nº " + d.origemId + " (ficam LIBERADOS)\n"
                                + "e encerrar a conversão Nº " + alvo + "?",
                        "Voltar para Orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (r2 == JOptionPane.YES_OPTION) {
                    repo.cancelar(alvo);
                    Orcamento pai = repo.carregar(d.origemId);
                    if (pai != null) {
                        atual = pai;
                        senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(pai.autorizadoPor);
                        mostrar(pai);
                        abas.setSelectedIndex(0);
                    }
                    JOptionPane.showMessageDialog(this, "Itens devolvidos para o orçamento Nº " + d.origemId
                                    + " (LIBERADOS).\nA conversão Nº " + alvo + " foi encerrada (fica só no histórico, em Cancelados).",
                            "Voltar para Orçamento", JOptionPane.INFORMATION_MESSAGE);
                }
                return;
            }
            JOptionPane.showMessageDialog(this, resumo, "Voltar para Orçamento", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível voltar para o orçamento", e);
        }
    }

    /** O orçamento atual tem itens faturados por outro orçamento (conversão parcial)? */
    private boolean temConversaoFilha() {
        for (Orcamento.Item it : atual.itens) {
            if (it.convOrcamentoId != 0 && it.convOrcamentoId != atual.id) return true;
        }
        return false;
    }

    // =========================================================================
    // CONSULTA
    // =========================================================================
    private void pesquisar() {
        String st = null;
        switch (cbStatus.getSelectedIndex()) {
            case 0: st = Orcamento.ABERTO; break;
            case 1: st = Orcamento.CONVERTIDO; break;
            case 2: st = Orcamento.CANCELADO; break;
            default: break;
        }
        try {
            modeloConsulta.setDados(repo.listar(st, txtFiltro.getText(), data(txtDe.getText()), data(txtAte.getText())));
        } catch (Exception e) {
            erro("Erro na consulta", e);
        }
    }

    private boolean abrirSelecionado() {
        int l = tabConsulta.getSelectedRow();
        if (l < 0) { aviso("Selecione um orçamento na lista."); return false; }
        long id = modeloConsulta.get(tabConsulta.convertRowIndexToModel(l)).id;
        if (alterado && Orcamento.ABERTO.equals(atual.status) && !atual.itens.isEmpty() && atual.id != id) {
            int r = JOptionPane.showConfirmDialog(this, "Descartar as alterações do orçamento atual?", "Abrir",
                    JOptionPane.YES_NO_OPTION);
            if (r != JOptionPane.YES_OPTION) return false;
        }
        try {
            Orcamento o = repo.carregar(id);
            if (o == null) { aviso("Orçamento não encontrado."); return false; }
            atual = o;
            senhasAutorizadas = visao.ControlePreco.senhasNoAutorizador(o.autorizadoPor);
            mostrar(o);
            abas.setSelectedIndex(0);
            return true;
        } catch (Exception e) {
            erro("Não foi possível abrir", e);
            return false;
        }
    }

    // =========================================================================
    // EXIBIÇÃO
    // =========================================================================
    private void mostrar(Orcamento o) {
        txtNome.setText(o.clienteNome);
        txtTelefone.setText(o.clienteTelefone);
        txtDoc.setText(o.clienteDoc);
        txtEmail.setText(o.clienteEmail);
        txtCodCliente.setText(o.clienteId);
        txtValidade.setText(o.validade != null ? DATA.format(o.validade) : "");
        txtObs.setText(o.observacoes);
        modeloItens.fireTableDataChanged();
        boolean edit = Orcamento.ABERTO.equals(o.status);
        for (JComponent c : editaveis) c.setEnabled(edit);
        mostrarCabecalho();
        atualizarTotal();
        alterado = false;
    }

    private void mostrarCabecalho() {
        Orcamento o = atual;
        String num = o.id == 0 ? "NOVO ORÇAMENTO" : "ORÇAMENTO Nº " + o.id;
        String cor = Orcamento.ABERTO.equals(o.status) ? (o.vencido() ? "#D66014" : "#1C7A58")
                : Orcamento.CONVERTIDO.equals(o.status) ? "#184C78" : "#B42828";
        String sit = Orcamento.ABERTO.equals(o.status) && o.vencido() ? "ABERTO - VENCIDO" : o.status;
        lblNumero.setText("<html><nobr>" + num + " &nbsp; <font color='" + cor + "'>[" + sit + "]</font>"
                + " &nbsp; <font size='3' color='#64707F'>Emissão: " + DATA_HORA.format(o.data)
                + (o.dataConversao != null ? " &nbsp; Convertido em " + DATA_HORA.format(o.dataConversao) : "")
                + (o.autorizadoPor.isEmpty() ? "" : " &nbsp; Autorizado por " + o.autorizadoPor)
                + "</font>" + resumoConversao(o) + "</nobr></html>");
    }

    /** "itens do orçamento Nº X" (conversão) ou "3 faturado(s) • 1 em conversão • 7 liberado(s)" (origem). */
    private static String resumoConversao(Orcamento o) {
        if (o.ehConversaoParcial()) return " &nbsp; <font color='#184C78'><b>[itens do orçamento Nº " + o.origemId + "]</b></font>";
        if (!o.temHistoricoConversao()) return "";
        int fat = 0, conv = 0, lib = 0;
        for (Orcamento.Item it : o.itens) {
            if (Orcamento.Item.FATURADO.equals(it.situacao)) fat++;
            else if (Orcamento.Item.EM_CONVERSAO.equals(it.situacao)) conv++;
            else lib++;
        }
        return " &nbsp; <b><font color='#B42828'>" + fat + " faturado(s)</font>"
                + (conv > 0 ? " • <font color='#184C78'>" + conv + " em conversão</font>" : "")
                + " • <font color='#1C7A58'>" + lib + " liberado(s)</font></b>";
    }

    private void atualizarTotal() {
        double marcado = 0;
        int qtdMarcados = 0;
        for (Orcamento.Item it : atual.itens) if (it.selecionado && selecionavel(it)) { marcado += it.total(); qtdMarcados++; }
        String extra = "";
        if (qtdMarcados > 0) {
            extra = "<br><font size='4' color='#146446'>✔ " + qtdMarcados + " marcado(s): " + OrcamentoPdf.MOEDA.format(marcado) + "</font>";
        } else if (!atual.ehConversaoParcial() && atual.temHistoricoConversao()) {
            extra = "<br><font size='4' color='#1C7A58'>Liberado: " + OrcamentoPdf.MOEDA.format(atual.totalLiberado()) + "</font>";
        }
        lblTotal.setText(extra.isEmpty() ? "TOTAL  " + OrcamentoPdf.MOEDA.format(atual.total())
                : "<html><div style='text-align:right'>TOTAL  " + OrcamentoPdf.MOEDA.format(atual.total()) + extra + "</div></html>");
        int abaixoCusto = 0, abaixoVenda = 0;
        for (Orcamento.Item it : atual.itens) {
            if (it.abaixoDoCusto()) abaixoCusto++;
            else if (it.abaixoDaTabela()) abaixoVenda++;
        }
        int senhasNecessarias = abaixoCusto > 0 ? 2 : abaixoVenda > 0 ? 1 : 0;
        StringBuilder aviso = new StringBuilder();
        if (abaixoCusto > 0) aviso.append(abaixoCusto).append(" item(ns) abaixo do CUSTO");
        if (abaixoVenda > 0) {
            if (aviso.length() > 0) aviso.append(" e ");
            aviso.append(abaixoVenda).append(" item(ns) abaixo do preço de venda");
        }
        lblAviso.setForeground(abaixoCusto > 0 ? VERMELHO : LARANJA);
        lblAviso.setText(senhasNecessarias == 0 ? " " : "⚠ " + aviso
                + (senhasAutorizadas >= senhasNecessarias
                ? " - autorizado por " + (atual.autorizadoPor.isEmpty() ? "administrador" : atual.autorizadoPor)
                : senhasNecessarias == 2 ? " - será pedida a senha de 2 administradores ao salvar"
                : " - será pedida a senha de 1 administrador ao salvar"));
    }

    private boolean podeEditar() {
        if (!Orcamento.ABERTO.equals(atual.status)) {
            aviso("Este orçamento está " + atual.status + ". Clique em Novo (F4) para fazer outro.");
            return false;
        }
        return true;
    }

    private Orcamento.Produto produto(int controle) {
        for (Orcamento.Produto p : produtos) if (p.controle == controle) return p;
        return null;
    }

    // =========================================================================
    // MODELOS DAS GRADES
    // =========================================================================
    private static class ModeloProdutos extends AbstractTableModel {
        private final String[] cols = {"Descrição do Material", "Cód. Produto", "Controle", "Un", "Preço Venda", "Preço Margem", "Estoque"};
        private List<Orcamento.Produto> dados = new ArrayList<>();
        void setDados(List<Orcamento.Produto> d) { dados = d; fireTableDataChanged(); }
        Orcamento.Produto get(int i) { return dados.get(i); }
        public int getRowCount() { return dados.size(); }
        public int getColumnCount() { return cols.length; }
        public String getColumnName(int c) { return cols[c]; }
        public Object getValueAt(int r, int c) {
            Orcamento.Produto p = dados.get(r);
            switch (c) {
                case 0: return p.descricao;
                case 1: return p.codigoProduto;
                case 2: return p.controle;
                case 3: return p.unidade;
                case 4: return String.format("%.2f", p.precoTabela);
                case 5: return String.format("%.2f", p.precoMargem);
                default: return OrcamentoPdf.QTD.format(p.estoque);
            }
        }
    }

    /** Colunas da grade de itens (a 1ª é a marcação para a conversão parcial). */
    private static final int C_SEL = 0, C_QTD = 6, C_PRECO = 8, C_TOTAL = 9, C_SITUACAO = 10;

    /**
     * 1.9.3: a grade mostra os itens do MAIS NOVO para o mais antigo (o produto recém-incluído aparece em cima).
     * A ordem gravada, a do PDF e a numeração "Item" continuam na ordem em que os produtos entraram.
     */
    private Orcamento.Item itemDaLinha(int linhaModelo) {
        return atual.itens.get(atual.itens.size() - 1 - linhaModelo);
    }

    /** O item pode ser marcado para conversão parcial? (orçamento de origem ABERTO e item LIBERADO) */
    private boolean selecionavel(Orcamento.Item it) {
        return Orcamento.ABERTO.equals(atual.status) && !atual.ehConversaoParcial() && it.liberado();
    }

    private class ModeloItens extends AbstractTableModel {
        private final String[] cols = {"✔", "Item", "Controle", "Cód. Produto", "Descrição", "Un", "Qtd",
                "Preço Venda", "Preço Unit.", "Total (R$)", "Situação"};
        public int getRowCount() { return atual.itens.size(); }
        public int getColumnCount() { return cols.length; }
        public String getColumnName(int c) { return cols[c]; }
        public Class<?> getColumnClass(int c) { return c == C_SEL ? Boolean.class : Object.class; }
        public boolean isCellEditable(int r, int c) {
            Orcamento.Item it = itemDaLinha(r);
            if (c == C_SEL) return selecionavel(it);
            // item em conversão ou faturado não muda na origem (é conferido no orçamento de conversão)
            return (c == C_QTD || c == C_PRECO) && Orcamento.ABERTO.equals(atual.status) && it.liberado();
        }
        public Object getValueAt(int r, int c) {
            Orcamento.Item it = itemDaLinha(r);
            switch (c) {
                case C_SEL: return it.selecionado && selecionavel(it);
                case 1: return atual.itens.size() - r; // numero do item na ordem em que entrou (o mais novo fica em cima)
                case 2: return it.controle;
                case 3: return it.codigoProduto;
                case 4: return it.descricao;
                case 5: return it.unidade;
                case C_QTD: return OrcamentoPdf.QTD.format(it.quantidade);
                case 7: return String.format("%.2f", it.precoTabela);
                case C_PRECO: return String.format("%.2f", it.precoUnitario);
                case C_TOTAL: return String.format("%.2f", it.total());
                default:
                    if (Orcamento.Item.FATURADO.equals(it.situacao)) return "FATURADO - " + it.convInfo;
                    if (Orcamento.Item.EM_CONVERSAO.equals(it.situacao)) return it.convInfo;
                    if (it.abaixoDoCusto()) return "ABAIXO DO CUSTO - 2 SENHAS";
                    if (it.abaixoDaTabela()) return "ABAIXO DO PREÇO DE VENDA";
                    return atual.temHistoricoConversao() ? "LIBERADO" : "";
            }
        }
        public void setValueAt(Object v, int r, int c) {
            Orcamento.Item it = itemDaLinha(r);
            if (c == C_SEL) {
                it.selecionado = Boolean.TRUE.equals(v);
                fireTableRowsUpdated(r, r);
                atualizarTotal();
                return;
            }
            double n = numero(String.valueOf(v), -1);
            if (n <= 0) { Toolkit.getDefaultToolkit().beep(); return; }
            if (c == C_QTD) {
                it.quantidade = n;
            } else if (c == C_PRECO) {
                boolean mudou = Math.abs(n - it.precoUnitario) > 0.001;
                it.precoUnitario = n;
                if (mudou) {
                    // Só avisa; as senhas são pedidas ao salvar. Valor alterado para uma faixa com senha: pede de novo.
                    if (visao.ControlePreco.classificar(n, it.precoTabela, it.custo).senhas > 0) senhasAutorizadas = 0;
                    final double valor = n;
                    SwingUtilities.invokeLater(() -> visao.ControlePreco.avisar(ModuloOrcamento.this, it.descricao, valor,
                            it.precoTabela, it.custo, "ao SALVAR o orçamento"));
                }
            }
            alterado = true;
            fireTableRowsUpdated(r, r);
            atualizarTotal();
        }
    }

    private static class ModeloConsulta extends AbstractTableModel {
        private final String[] cols = {"Nº", "Data", "Validade", "Cliente", "Telefone", "Itens", "Total (R$)", "Situação", "Atendente"};
        private List<OrcamentoRepository.Resumo> dados = new ArrayList<>();
        void setDados(List<OrcamentoRepository.Resumo> d) { dados = d; fireTableDataChanged(); }
        OrcamentoRepository.Resumo get(int i) { return dados.get(i); }
        public int getRowCount() { return dados.size(); }
        public int getColumnCount() { return cols.length; }
        public String getColumnName(int c) { return cols[c]; }
        public Object getValueAt(int r, int c) {
            OrcamentoRepository.Resumo x = dados.get(r);
            switch (c) {
                case 0: return x.id;
                case 1: return x.data == null ? "" : DATA_HORA.format(x.data);
                case 2: return x.validade == null ? "" : DATA.format(x.validade);
                case 3: return x.cliente;
                case 4: return x.telefone;
                case 5: return x.itens;
                case 6: return String.format("%.2f", x.total);
                case 7: return (vencido(x) ? "VENCIDO" : x.status) + (x.origemId != 0 ? " (do Nº " + x.origemId + ")" : "");
                default: return x.usuario;
            }
        }
        static boolean vencido(OrcamentoRepository.Resumo x) {
            if (!Orcamento.ABERTO.equals(x.status) || x.validade == null) return false;
            Calendar c = Calendar.getInstance();
            c.setTime(x.validade);
            c.add(Calendar.DAY_OF_MONTH, 1);
            return new Date().after(c.getTime());
        }
    }

    private static final Color FUNDO_FATURADO = new Color(253, 232, 232);
    private static final Color FUNDO_EM_CONVERSAO = new Color(222, 233, 248);
    private static final Color FUNDO_LIBERADO = new Color(220, 242, 228);

    /** Cor de fundo da linha conforme a situação do item. */
    private Color fundoItem(Orcamento.Item it) {
        if (Orcamento.Item.FATURADO.equals(it.situacao)) return FUNDO_FATURADO;
        if (Orcamento.Item.EM_CONVERSAO.equals(it.situacao)) return FUNDO_EM_CONVERSAO;
        if (it.abaixoDoCusto()) return new Color(255, 205, 210);
        if (it.abaixoDaTabela()) return AMARELO_CLARO;
        return atual.temHistoricoConversao() ? FUNDO_LIBERADO : Color.WHITE;
    }

    /**
     * Faturado: linha em vermelho riscada (a Situação mostra a nota e o dia, sem risco, para ler fácil).
     * Em conversão: azul. Liberado (quando o orçamento já teve conversão parcial): verde.
     */
    private class RenderItens extends DefaultTableCellRenderer {
        public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
            Orcamento.Item it = itemDaLinha(t.convertRowIndexToModel(r));
            boolean faturado = Orcamento.Item.FATURADO.equals(it.situacao);
            boolean emConversao = Orcamento.Item.EM_CONVERSAO.equals(it.situacao);
            if (!s) {
                comp.setBackground(fundoItem(it));
                Color texto = Color.BLACK;
                if (faturado) texto = VERMELHO;
                else if (emConversao) texto = AZUL;
                else if (c == C_SITUACAO) texto = it.abaixoDoCusto() ? VERMELHO : it.abaixoDaTabela() ? LARANJA : VERDE;
                comp.setForeground(texto);
            }
            setHorizontalAlignment(c >= C_QTD && c <= C_TOTAL ? SwingConstants.RIGHT : SwingConstants.LEFT);
            Font fonte = t.getFont().deriveFont(c == C_TOTAL || c == C_SITUACAO ? Font.BOLD : Font.PLAIN);
            if (faturado && c != C_SITUACAO) {
                java.util.Map<java.awt.font.TextAttribute, Object> risco = new java.util.HashMap<>();
                risco.put(java.awt.font.TextAttribute.STRIKETHROUGH, java.awt.font.TextAttribute.STRIKETHROUGH_ON);
                fonte = fonte.deriveFont(risco);
            }
            setFont(fonte);
            setToolTipText(faturado || emConversao ? String.valueOf(modeloItens.getValueAt(t.convertRowIndexToModel(r), C_SITUACAO)) : null);
            return comp;
        }
    }

    /** Marcação da conversão parcial: só aparece nos itens liberados; segue a cor da linha. */
    private class RenderSel extends JCheckBox implements javax.swing.table.TableCellRenderer {
        RenderSel() { setHorizontalAlignment(SwingConstants.CENTER); setBorderPainted(false); setOpaque(true); }
        public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            Orcamento.Item it = itemDaLinha(t.convertRowIndexToModel(r));
            setSelected(Boolean.TRUE.equals(v));
            setVisible(true);
            setEnabled(selecionavel(it));
            setBackground(s ? t.getSelectionBackground() : fundoItem(it));
            if (!selecionavel(it)) {
                // item faturado / em conversão (ou orçamento fechado): célula vazia
                JLabel vazio = new JLabel();
                vazio.setOpaque(true);
                vazio.setBackground(getBackground());
                return vazio;
            }
            return this;
        }
    }

    private class RenderConsulta extends DefaultTableCellRenderer {
        public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
            OrcamentoRepository.Resumo x = modeloConsulta.get(t.convertRowIndexToModel(r));
            if (!s) {
                Color fundo = Color.WHITE;
                if (Orcamento.CONVERTIDO.equals(x.status)) fundo = new Color(220, 242, 228);
                else if (Orcamento.CANCELADO.equals(x.status)) fundo = new Color(235, 235, 235);
                else if (ModeloConsulta.vencido(x)) fundo = AMARELO_CLARO;
                comp.setBackground(fundo);
                comp.setForeground(Color.BLACK);
            }
            setHorizontalAlignment(c == 6 ? SwingConstants.RIGHT : c == 0 || c == 5 ? SwingConstants.CENTER : SwingConstants.LEFT);
            return comp;
        }
    }

    // =========================================================================
    // UTILITÁRIOS
    // =========================================================================
    private static double numero(String s, double padrao) {
        try {
            s = s.trim();
            if (s.contains(",")) s = s.replace(".", "").replace(",", ".");
            return Double.parseDouble(s);
        } catch (Exception e) {
            return padrao;
        }
    }

    private static Date data(String s) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            return s == null || s.trim().isEmpty() ? null : f.parse(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static TitledBorder borda(String t) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(AZUL, 2), t,
                TitledBorder.LEFT, TitledBorder.TOP, new Font("SansSerif", Font.BOLD, 13), AZUL);
    }

    private static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(F_LABEL);
        return l;
    }

    /** Largura mínima/preferida fixa: o GridBagLayout não "esmaga" o campo quando a janela fica menor. */
    private static void fixarLargura(JComponent c, int largura) {
        int h = c.getPreferredSize().height;
        c.setPreferredSize(new Dimension(largura, h));
        c.setMinimumSize(new Dimension(Math.min(largura, 160), h));
    }

    private static GridBagConstraints gbc(int x, int y, int largura, double peso, int fill) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = x;
        g.gridy = y;
        g.gridwidth = largura;
        g.weightx = peso;
        g.fill = fill;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(3, 5, 3, 5);
        return g;
    }

    /** FlowLayout que quebra linha (os botões descem para a linha de baixo em vez de sumirem da tela). */
    static class FlowQuebra extends FlowLayout {
        FlowQuebra(int alinhamento, int hgap, int vgap) { super(alinhamento, hgap, vgap); }

        @Override public Dimension preferredLayoutSize(Container alvo) { return medir(alvo, true); }

        @Override public Dimension minimumLayoutSize(Container alvo) {
            Dimension d = medir(alvo, false);
            d.width -= getHgap() + 1;
            return d;
        }

        private Dimension medir(Container alvo, boolean preferido) {
            synchronized (alvo.getTreeLock()) {
                int larguraAlvo = alvo.getSize().width;
                Container c = alvo;
                while (larguraAlvo == 0 && c.getParent() != null) {
                    c = c.getParent();
                    larguraAlvo = c.getSize().width;
                }
                if (larguraAlvo == 0) larguraAlvo = Integer.MAX_VALUE;
                Insets in = alvo.getInsets();
                int max = larguraAlvo - (in.left + in.right + getHgap() * 2);
                Dimension total = new Dimension(0, 0);
                int lw = 0, lh = 0;
                for (Component m : alvo.getComponents()) {
                    if (!m.isVisible()) continue;
                    Dimension d = preferido ? m.getPreferredSize() : m.getMinimumSize();
                    if (lw + d.width > max && lw > 0) {
                        total.width = Math.max(total.width, lw);
                        total.height += lh + getVgap();
                        lw = 0;
                        lh = 0;
                    }
                    if (lw != 0) lw += getHgap();
                    lw += d.width;
                    lh = Math.max(lh, d.height);
                }
                total.width = Math.max(total.width, lw);
                total.height += lh;
                total.width += in.left + in.right + getHgap() * 2;
                total.height += in.top + in.bottom + getVgap() * 2;
                return total;
            }
        }
    }

    private static JTextField campo(JTextField t) {
        t.setFont(F_CAMPO);
        return t;
    }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        return b;
    }

    private static void estilo(JTable t) {
        t.setFont(new Font("SansSerif", Font.PLAIN, 13));
        t.setRowHeight(24);
        t.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        t.getTableHeader().setReorderingAllowed(false);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    }

    private static void larguras(JTable t, int... w) {
        for (int i = 0; i < w.length && i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
    }

    private static AbstractAction acao(Runnable r) {
        return new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } };
    }

    private static void atalho(JComponent c, int tecla, Runnable r) {
        String nome = "orc_" + tecla;
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), nome);
        c.getActionMap().put(nome, acao(r));
    }

    private static DocumentListener simples(Runnable r) {
        return new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { r.run(); }
            public void removeUpdate(DocumentEvent e) { r.run(); }
            public void changedUpdate(DocumentEvent e) { r.run(); }
        };
    }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Orçamento", JOptionPane.WARNING_MESSAGE); }

    private void erro(String t, Exception e) {
        JOptionPane.showMessageDialog(this, t + ":\n" + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ModuloOrcamento("TESTE", null).setVisible(true));
    }
}
