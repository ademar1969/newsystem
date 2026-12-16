package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;

public class TelaRecebimentoCheckout extends JDialog {

    private final double valorTotalVenda;

    // Variáveis mutáveis do cliente recebidas do PDV
    private int idCliente;
    // Cliente dono da pré-venda aberta (não muda se o CPF do cupom for trocado)
    private final int idClientePreVenda;
    private String nomeCliente;
    private String cpfCnpjCliente;

    // Controle para impedir que os listeners de texto alterem o cliente durante a abertura da tela
    private boolean inicializandoInterface = true;

    // Componentes de Controle de Pagamento
    private JLabel lblTotalVenda;
    private JLabel lblClienteInfo;
    private JTextField txtValorRecebido;
    private JLabel lblTroco;
    private JComboBox<String> cbTipoPagamento;
    private JComboBox<String> cbDocumentoFiscal;

    // Painéis de Opções Fiscais (NFC-e / NF-e)
    private JTabbedPane tabbedPaneFiscal;
    private JTextField txtCpfCnpjNfce;
    private JComboBox<String> cbCfop;
    private JComboBox<String> cbCondicaoPagamento;
    private JTextField txtTransportadora;
    private JTextArea txtJsonVisualizador;
    private JTextArea txtLogErros;

    // Dados completos do cliente e itens do pedido
    private JPanel painelDadosCliente;
    // Campo opcional mostrado nos Dados do Cliente quando o cliente não tem CPF/CNPJ
    private final JTextField txtCpfCnpjOpcional = new JTextField(16);
    private final DefaultTableModel modeloItens = new DefaultTableModel() {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private JTable tabelaItens;
    private JLabel lblResumoItens;
    private boolean itensInformadosPeloPdv = false;

    // Botoes de pagamento / documento (layout novo do fechamento)
    private static final double LIMITE_SEM_SENHA = 1000.00;   // acima disso: senha de administrador
    private static final Color COR_BOTAO = new Color(245, 247, 250);
    private static final Color COR_SELECIONADO = new Color(255, 214, 102);
    private JButton[] btnPagamento;
    private JButton btnDocNfce, btnDocPedido, btnDocNfe;
    private JPanel painelValores;
    private JPanel blocoDocumento;
    private JLabel lblInfoPagamento;
    private JLabel lblAvisoValor;
    private boolean pagamentoEscolhido = false;
    private String adminAutorizouValor = null;   // senha pedida uma vez por venda (nova tentativa nao pede de novo)

    // Indicadores do resultado
    private boolean vendaFinalizadaComSucesso = false;
    private String formaPagamentoEscolhida = "DINHEIRO";
    private boolean ehCrediario = false;

    // ===== NFC-e =====
    // Uma instancia por tela: se a SEFAZ rejeitar, a nova tentativa usa o mesmo numero
    private final fiscal.EmissorNfceService emissorNfce = new fiscal.EmissorNfceService();
    private final fiscal.EmissorNfeService emissorNfe = new fiscal.EmissorNfeService();
    // IP do terminal (o mesmo gravado em pre_vendas.IP_TERMINAL). Evita misturar vendas de caixas diferentes.
    private String ipTerminal = null;
    // ID gerado em pedidos_finalizados quando a NFC-e e autorizada (0 = nao gerado aqui)
    private int idPedidoGerado = 0;
    private boolean emitindo = false;

    // ===== PIX (pacote pix): QR Code gerado no F12 e baixa quando o banco confirma =====
    private boolean pixRecebido = false;
    private String txidPix = "";

    public TelaRecebimentoCheckout(Frame parent, double valorTotal, int idCliente, String nomeCliente, String cpfCnpj) {
        super(parent, "Recebimento e Finalização de Venda [F12] - NFC-e " + fiscal.EmissorNfceService.VERSAO, true);
        this.valorTotalVenda = valorTotal;

        // PRIORIDADE DADOS DA PRÉ-VENDA: Respeita ID, Nome e CPF/CNPJ informados
        this.idCliente = idCliente;
        this.nomeCliente = (nomeCliente != null && !nomeCliente.trim().isEmpty()) ? nomeCliente : "CONSUMIDOR / BALCAO";
        this.cpfCnpjCliente = (cpfCnpj != null) ? cpfCnpj.trim() : "";

        // Se nenhum ID for repassado e não houver nome, define padrão 1
        if (this.idCliente <= 0 && "CONSUMIDOR / BALCAO".equals(this.nomeCliente)) {
            this.idCliente = 1;
        }
        this.idClientePreVenda = this.idCliente;

        // IP do caixa: vem do TERMINAL do emitente.properties (pode ser trocado com setIpTerminal)
        String terminal = fiscal.ConfigFiscal.terminalConfigurado();
        this.ipTerminal = terminal.isEmpty() ? null : terminal;

        setSize(1150, 800);
        setMinimumSize(new Dimension(980, 680));
        setLocationRelativeTo(parent);
        setLayout(new BorderLayout(10, 10));

        // Construção da UI
        initComponents();

        // Atualização da interface com os dados recebidos no construtor
        atualizarHeaderCliente();
        carregarDadosCompletosCliente();
        carregarItensDoPedido();
        gerarEVisualizarJson();

        configurarAtalhosTeclado();
        configurarCampoCpfOpcional();
        liberarTeclasDeFuncao(getContentPane());

        // Libera as consultas automáticas via digitação apenas após a janela estar totalmente montada
        this.inicializandoInterface = false;

        // Ao abrir: se a pre_vendas tiver itens que nao batem com o total, pede para conferir
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                SwingUtilities.invokeLater(() -> conferirItensDaVenda());
            }
        });
    }

    private void initComponents() {
        DecimalFormat df = new DecimalFormat("R$ #,##0.00");

        // --- PAINEL SUPERIOR: CABEÇALHO ---
        JPanel panelTopo = new JPanel(new GridLayout(1, 2, 10, 10));
        panelTopo.setBorder(new EmptyBorder(10, 15, 10, 15));
        panelTopo.setBackground(new Color(240, 243, 246));

        lblClienteInfo = new JLabel();
        atualizarHeaderCliente();
        lblClienteInfo.setFont(new Font("SansSerif", Font.PLAIN, 14));

        lblTotalVenda = new JLabel("TOTAL: " + df.format(valorTotalVenda), SwingConstants.RIGHT);
        lblTotalVenda.setFont(new Font("SansSerif", Font.BOLD, 22));
        lblTotalVenda.setForeground(new Color(0, 102, 204));

        panelTopo.add(lblClienteInfo);
        panelTopo.add(lblTotalVenda);
        add(panelTopo, BorderLayout.NORTH);

        // --- PAINEL CENTRO: SELEÇÃO DE PAGAMENTO & FISCAL ---
        JPanel panelCentro = new JPanel(new BorderLayout(10, 10));
        panelCentro.setBorder(new EmptyBorder(5, 15, 5, 15));

        // Painel Esquerdo: 1) forma de pagamento (botoes)  2) documento (aparece depois do pagamento)
        // Os combos continuam existindo (sem aparecer) porque o resto da tela usa os indices deles.
        // Pagamento: 0 DINHEIRO | 1 PIX | 2 CREDIARIO | 3 CARTAO DEBITO | 4 CARTAO CREDITO
        cbTipoPagamento = new JComboBox<>(new String[]{"F5 - DINHEIRO", "F6 - PIX", "F7 - CREDIARIO", "F4 - CARTAO DEBITO", "F8 - CARTAO CREDITO"});
        cbTipoPagamento.addActionListener(e -> atualizarCamposPorFormaPagamento());
        // Documento: 0 NFC-e | 1 NF-e | 2 Pedido | 3 Nenhum
        cbDocumentoFiscal = new JComboBox<>(new String[]{
                "F9 - NFC-e (Cupom Eletrônico)",
                "F10 - NF-e (Nota Fiscal)",
                "F11 - Pedido (sem valor fiscal)",
                "F1 - Nenhum (sem documento)"});
        cbDocumentoFiscal.setSelectedIndex(3);

        JPanel panelPagamento = new JPanel();
        panelPagamento.setLayout(new BoxLayout(panelPagamento, BoxLayout.Y_AXIS));
        panelPagamento.setPreferredSize(new Dimension(560, 300));

        // ---- 1. Forma de pagamento ----
        JPanel blocoPag = new JPanel(new BorderLayout(6, 6));
        blocoPag.setBorder(BorderFactory.createTitledBorder("1 - Forma de pagamento"));
        JPanel gradePag = new JPanel(new GridLayout(1, 5, 6, 0));
        String[][] pag = {
                {"F5", "DINHEIRO", "0"},
                {"F6", "PIX", "1"},
                {"F7", "CREDIÁRIO<br><small>faturar depois</small>", "2"},
                {"F8", "CARTÃO<br>CRÉDITO", "4"},
                {"F4", "CARTÃO<br>DÉBITO", "3"}};
        btnPagamento = new JButton[5];
        for (String[] b : pag) {
            final int indice = Integer.parseInt(b[2]);
            JButton bt = new JButton("<html><center><b>" + b[0] + "</b><br>" + b[1] + "</center></html>");
            bt.setFont(new Font("SansSerif", Font.PLAIN, 13));
            bt.setPreferredSize(new Dimension(100, 62));
            bt.setFocusPainted(false);
            bt.setBackground(COR_BOTAO);
            bt.addActionListener(e -> escolherPagamento(indice));
            btnPagamento[indice] = bt;
            gradePag.add(bt);
        }
        blocoPag.add(gradePag, BorderLayout.NORTH);

        // Dinheiro: valor recebido + troco (calcula enquanto digita)
        painelValores = new JPanel(new CardLayout());
        JPanel cardDinheiro = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0;
        JLabel lRec = new JLabel("Valor recebido (R$):");
        lRec.setFont(new Font("SansSerif", Font.BOLD, 14));
        cardDinheiro.add(lRec, g);
        g.gridx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
        txtValorRecebido = new JTextField(String.format("%.2f", valorTotalVenda), 10);
        txtValorRecebido.setFont(new Font("SansSerif", Font.BOLD, 20));
        txtValorRecebido.setHorizontalAlignment(SwingConstants.RIGHT);
        txtValorRecebido.addActionListener(e -> { calcularTroco(); focarPrimeiroDocumento(); });
        txtValorRecebido.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { calcularTroco(); }
            public void removeUpdate(DocumentEvent e) { calcularTroco(); }
            public void changedUpdate(DocumentEvent e) { calcularTroco(); }
        });
        txtValorRecebido.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { SwingUtilities.invokeLater(txtValorRecebido::selectAll); }
        });
        cardDinheiro.add(txtValorRecebido, g);
        g.gridx = 2; g.fill = GridBagConstraints.NONE; g.weightx = 0;
        JButton btnCalcularTroco = new JButton("Calcular troco");
        btnCalcularTroco.addActionListener(e -> calcularTroco());
        cardDinheiro.add(btnCalcularTroco, g);
        g.gridx = 0; g.gridy = 1;
        JLabel lTroco = new JLabel("Troco (R$):");
        lTroco.setFont(new Font("SansSerif", Font.BOLD, 14));
        cardDinheiro.add(lTroco, g);
        g.gridx = 1; g.gridwidth = 2;
        lblTroco = new JLabel("R$ 0,00");
        lblTroco.setFont(new Font("SansSerif", Font.BOLD, 22));
        lblTroco.setForeground(new Color(0, 128, 0));
        cardDinheiro.add(lblTroco, g);
        painelValores.add(cardDinheiro, "DINHEIRO");
        lblInfoPagamento = new JLabel(" ");
        lblInfoPagamento.setFont(new Font("SansSerif", Font.PLAIN, 14));
        lblInfoPagamento.setBorder(new EmptyBorder(6, 6, 6, 6));
        painelValores.add(lblInfoPagamento, "INFO");
        JLabel lblEscolha = new JLabel("<html><font color='#555555'>Escolha a forma de pagamento: F5, F6, F7, F8 ou F4.</font></html>");
        lblEscolha.setFont(new Font("SansSerif", Font.PLAIN, 14));
        lblEscolha.setBorder(new EmptyBorder(6, 6, 6, 6));
        painelValores.add(lblEscolha, "VAZIO");
        ((CardLayout) painelValores.getLayout()).show(painelValores, "VAZIO");
        blocoPag.add(painelValores, BorderLayout.CENTER);
        panelPagamento.add(blocoPag);

        // ---- 2. Documento (so aparece depois de escolher o pagamento) ----
        blocoDocumento = new JPanel(new BorderLayout(4, 4));
        blocoDocumento.setBorder(BorderFactory.createTitledBorder("2 - Documento (emite e imprime na hora)"));
        JPanel gradeDoc = new JPanel(new GridLayout(1, 3, 6, 0));
        btnDocNfce = botaoDocumento("F9", "NFC-e CUPOM", "transmite e imprime<br>(térmica ou A4)", new Color(0, 102, 204));
        btnDocPedido = botaoDocumento("F11", "SÓ PEDIDO", "imprime<br>na térmica", new Color(90, 90, 90));
        btnDocNfe = botaoDocumento("F10", "NF-e", "abre o módulo<br>de nota fiscal", new Color(120, 60, 150));
        btnDocNfce.addActionListener(e -> executarDocumento(0));
        btnDocPedido.addActionListener(e -> executarDocumento(2));
        btnDocNfe.addActionListener(e -> executarDocumento(1));
        gradeDoc.add(btnDocNfce);
        gradeDoc.add(btnDocPedido);
        gradeDoc.add(btnDocNfe);
        blocoDocumento.add(gradeDoc, BorderLayout.CENTER);
        lblAvisoValor = new JLabel(" ");
        lblAvisoValor.setFont(new Font("SansSerif", Font.BOLD, 12));
        lblAvisoValor.setForeground(new Color(176, 0, 0));
        if (valorTotalVenda > LIMITE_SEM_SENHA) {
            lblAvisoValor.setText("Venda acima de R$ " + String.format("%,.2f", LIMITE_SEM_SENHA)
                    + ": será pedida a senha de um administrador.");
        }
        blocoDocumento.add(lblAvisoValor, BorderLayout.SOUTH);
        blocoDocumento.setVisible(false);
        panelPagamento.add(blocoDocumento);
        panelPagamento.add(Box.createVerticalGlue());

        panelCentro.add(panelPagamento, BorderLayout.WEST);

        // Painel Direito: Abas Fiscais
        tabbedPaneFiscal = new JTabbedPane();

        // Aba 1: Dados NFC-e / CPF
        JPanel panelAbaNfce = new JPanel(new GridLayout(4, 1, 5, 5));
        panelAbaNfce.setBorder(new EmptyBorder(10, 10, 10, 10));
        panelAbaNfce.add(new JLabel("CPF/CNPJ no Cupom (opcional - em branco = consumidor não identificado):"));

        txtCpfCnpjNfce = new JTextField();
        txtCpfCnpjNfce.setText(this.cpfCnpjCliente);

        txtCpfCnpjNfce.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (inicializandoInterface) return;
                String docEditado = txtCpfCnpjNfce.getText().trim();
                if (!docEditado.equals(cpfCnpjCliente)) {
                    if (!docEditado.isEmpty()) {
                        buscarClientePorCpf(docEditado);
                    } else {
                        cpfCnpjCliente = "";
                        atualizarHeaderCliente();
                        gerarEVisualizarJson();
                    }
                }
            }
        });

        txtCpfCnpjNfce.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { processar(); }
            public void removeUpdate(DocumentEvent e) { processar(); }
            public void changedUpdate(DocumentEvent e) { processar(); }

            private void processar() {
                if (inicializandoInterface || !isVisible()) return;

                String doc = txtCpfCnpjNfce.getText().replaceAll("[^0-9]", "");
                if (doc.length() == 11 || doc.length() == 14) {
                    buscarClientePorCpf(doc);
                }
            }
        });

        panelAbaNfce.add(txtCpfCnpjNfce);
        tabbedPaneFiscal.addTab("NFC-e / CPF", panelAbaNfce);

        // Aba 2: CFOP & Operação
        JPanel panelAbaCfop = new JPanel(new GridLayout(4, 1, 5, 5));
        panelAbaCfop.setBorder(new EmptyBorder(10, 10, 10, 10));
        panelAbaCfop.add(new JLabel("Selecione a Operação / CFOP:"));
        cbCfop = new JComboBox<>(new String[]{"5102 - Venda de mercadoria adquirida de terceiros", "5405 - Venda de mercadoria ST", "6102 - Venda Interestadual"});
        fiscal.ConfigFiscal.selecionarCfopPadrao(cbCfop);   // abre no CFOP do emitente (ex.: 5405)
        panelAbaCfop.add(cbCfop);
        tabbedPaneFiscal.addTab("CFOP", panelAbaCfop);

        // Aba 3: Condição de Pagamento / Transportadora
        JPanel panelAbaCondicoes = new JPanel(new GridLayout(4, 2, 5, 5));
        panelAbaCondicoes.setBorder(new EmptyBorder(10, 10, 10, 10));
        panelAbaCondicoes.add(new JLabel("Cond. Pagamento:"));
        cbCondicaoPagamento = new JComboBox<>(new String[]{"À Vista", "30 Dias", "30/60 Dias", "30/60/90 Dias"});
        panelAbaCondicoes.add(cbCondicaoPagamento);

        panelAbaCondicoes.add(new JLabel("Transportadora:"));
        txtTransportadora = new JTextField("NOSSO TRANSPORTE / RETIRADA");
        panelAbaCondicoes.add(txtTransportadora);
        tabbedPaneFiscal.addTab("Condição / Transp.", panelAbaCondicoes);

        // Aba 4: XML do Documento
        txtJsonVisualizador = new JTextArea();
        txtJsonVisualizador.setEditable(false);
        txtJsonVisualizador.setFont(new Font("Monospaced", Font.PLAIN, 11));
        tabbedPaneFiscal.addTab("Visualizar XML", new JScrollPane(txtJsonVisualizador));

        // Aba 5: Erros / Validação
        txtLogErros = new JTextArea("Nenhum erro detectado na validação prévia.");
        txtLogErros.setEditable(false);
        txtLogErros.setForeground(Color.RED);
        tabbedPaneFiscal.addTab("Aba Erros", new JScrollPane(txtLogErros));

        panelCentro.add(tabbedPaneFiscal, BorderLayout.CENTER);
        tabbedPaneFiscal.addChangeListener(e -> {
            if (tabbedPaneFiscal.getSelectedIndex() == 3 && !emitindo) gerarEVisualizarJson();
        });
        cbDocumentoFiscal.addActionListener(e -> gerarEVisualizarJson());

        // Parte de cima: dados completos do cliente + itens do pedido.
        // Parte de baixo: pagamento e fiscal. A divisória pode ser arrastada.
        JSplitPane divisao = new JSplitPane(JSplitPane.VERTICAL_SPLIT, criarPainelClienteEItens(), panelCentro);
        divisao.setResizeWeight(0.55);
        divisao.setDividerLocation(330);
        divisao.setBorder(null);
        divisao.setContinuousLayout(true);
        add(divisao, BorderLayout.CENTER);

        // --- PAINEL INFERIOR: BOTÕES DE AÇÃO E DICAS DE TECLAS ---
        JPanel panelRodape = new JPanel(new BorderLayout());
        panelRodape.setBorder(new EmptyBorder(10, 15, 10, 15));

        JLabel lblAtalhos = new JLabel("<html><b>Pagamento:</b> [F5] Dinheiro | [F6] PIX | [F7] Crediário | [F8] Crédito | [F4] Débito"
                + "<br><b>Documento:</b> [F9] NFC-e cupom | [F11] Só pedido | [F10] NF-e &nbsp;&nbsp; [ESC] Cancelar</html>");
        panelRodape.add(lblAtalhos, BorderLayout.WEST);

        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));

        JButton btnEmitirDanfe = new JButton("Visualizar XML");
        btnEmitirDanfe.addActionListener(e -> { tabbedPaneFiscal.setSelectedIndex(3); gerarEVisualizarJson(); });

        JButton btnCancelar = new JButton("Cancelar (ESC)");
        btnCancelar.addActionListener(e -> cancelar());

        panelBotoes.add(btnEmitirDanfe);
        panelBotoes.add(btnCancelar);

        panelRodape.add(panelBotoes, BorderLayout.EAST);
        add(panelRodape, BorderLayout.SOUTH);
    }

    public void atualizarDadosClienteExibicao(int idCliente, String nomeCliente, String cpfCnpj) {
        if (idCliente > 0) {
            this.idCliente = idCliente;
        }
        if (nomeCliente != null && !nomeCliente.trim().isEmpty()) {
            this.nomeCliente = nomeCliente;
        }
        if (cpfCnpj != null) {
            this.cpfCnpjCliente = cpfCnpj.trim();
            if (txtCpfCnpjNfce != null) {
                txtCpfCnpjNfce.setText(this.cpfCnpjCliente);
            }
        }

        atualizarHeaderCliente();
        carregarDadosCompletosCliente();
        gerarEVisualizarJson();
    }

    private void buscarClientePorCpf(String doc) {
        if (inicializandoInterface) {
            return;
        }

        String apenasNumeros = doc.replaceAll("[^0-9]", "").trim();

        if (apenasNumeros.isEmpty()) {
            return;
        }

        String sql = "SELECT id, nome, cpf_cnpj FROM cadastro " +
                "WHERE REPLACE(REPLACE(REPLACE(cpf_cnpj, '.', ''), '-', ''), '/', '') = ? LIMIT 1";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, apenasNumeros);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    // Se encontrar o CPF no banco de dados, atualiza ID e Nome
                    this.idCliente = rs.getInt("id");
                    this.nomeCliente = rs.getString("nome");
                    this.cpfCnpjCliente = rs.getString("cpf_cnpj");
                } else {
                    // Se não encontrar, apenas atualiza a string do CPF e preserva o idCliente/nomeCliente existentes
                    this.cpfCnpjCliente = apenasNumeros;
                }
            }
            atualizarHeaderCliente();
            carregarDadosCompletosCliente();
            gerarEVisualizarJson();

        } catch (Exception ex) {
            // Em caso de falha de conexão ou erro no SQL, mantém o idCliente/nomeCliente intactos
            this.cpfCnpjCliente = apenasNumeros;
            atualizarHeaderCliente();
            gerarEVisualizarJson();
        }
    }

    private void atualizarHeaderCliente() {
        if (lblClienteInfo != null) {
            lblClienteInfo.setText("<html><b>Cliente:</b> " + idCliente + " - " + nomeCliente +
                    "<br><b>CPF/CNPJ:</b> " + (cpfCnpjCliente.isEmpty() ? "Não informado (opcional)" : cpfCnpjCliente) + "</html>");
        }
    }

    // Usa a conexão padrão do sistema (configuracao.xml)
    private Connection obterConexao() throws Exception {
        Connection con = util.Conexao.getConexao();
        if (con == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return con;
    }

    private void configurarAtalhosTeclado() {
        JRootPane rootPane = this.getRootPane();
        InputMap im = rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = rootPane.getActionMap();

        // Pagamento: F5 Dinheiro | F6 PIX | F7 Crediario | F8 Cartao credito | F4 Cartao debito
        int[][] teclasPag = {{KeyEvent.VK_F5, 0}, {KeyEvent.VK_F6, 1}, {KeyEvent.VK_F7, 2}, {KeyEvent.VK_F8, 4}, {KeyEvent.VK_F4, 3}};
        for (int[] t : teclasPag) {
            final int indice = t[1];
            String nome = "PAG_" + indice;
            im.put(KeyStroke.getKeyStroke(t[0], 0), nome);
            am.put(nome, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { escolherPagamento(indice); }
            });
        }

        // Documento: F9 NFC-e cupom | F11 So pedido | F10 NF-e (so depois de escolher o pagamento)
        int[][] teclasDoc = {{KeyEvent.VK_F9, 0}, {KeyEvent.VK_F11, 2}, {KeyEvent.VK_F10, 1}};
        for (int[] t : teclasDoc) {
            final int indice = t[1];
            String nome = "DOC_" + indice;
            im.put(KeyStroke.getKeyStroke(t[0], 0), nome);
            am.put(nome, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { executarDocumento(indice); }
            });
        }

        // F12 dentro da tela: leva para o passo que falta (pagamento ou documento). Nunca emite sozinho.
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0), "F12_ACTION");
        am.put("F12_ACTION", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!pagamentoEscolhido) {
                    Toolkit.getDefaultToolkit().beep();
                    if (btnPagamento[0] != null) btnPagamento[0].requestFocusInWindow();
                } else {
                    focarPrimeiroDocumento();
                }
            }
        });

        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "ESC_ACTION");
        am.put("ESC_ACTION", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                cancelar();
            }
        });
    }

    /** Botao grande de documento: tecla, nome e o que ele faz. */
    private static JButton botaoDocumento(String tecla, String nome, String detalhe, Color cor) {
        JButton b = new JButton("<html><center><font size='+1'><b>" + tecla + " - " + nome + "</b></font><br>"
                + "<font size='-1'>" + detalhe + "</font></center></html>");
        b.setPreferredSize(new Dimension(170, 74));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setOpaque(true);
        b.setFocusPainted(true);
        return b;
    }

    /** Clique / tecla de pagamento: marca o botao, mostra o campo de valor (dinheiro) e libera os documentos. */
    private void escolherPagamento(int indice) {
        if (emitindo) return;
        if (pixRecebido && indice != 1) {
            JOptionPane.showMessageDialog(this, "O PIX desta venda já foi RECEBIDO (ID " + txidPix + ").\n"
                    + "A forma de pagamento não pode ser trocada.", "PIX", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // 1.36.0: crediário só com a senha do operador logado (uma vez por venda)
        if (indice == 2 && !crediarioAutorizado) {
            if (!pedirSenhaOperadorCrediario()) return;   // cancelou / errou: a forma de pagamento não muda
            crediarioAutorizado = true;
        }
        pagamentoEscolhido = true;
        if (cbTipoPagamento.getSelectedIndex() == indice) atualizarCamposPorFormaPagamento();
        else cbTipoPagamento.setSelectedIndex(indice);   // dispara atualizarCamposPorFormaPagamento()
    }

    // ===== 1.36.0: senha do operador no crediário e tela vermelha =====
    private boolean crediarioAutorizado = false;
    private static final Color COR_CREDIARIO = new Color(225, 60, 60);
    private final Map<JComponent, Color> coresOriginais = new java.util.IdentityHashMap<>();
    private boolean telaVermelha = false;

    /**
     * Pede a senha do OPERADOR LOGADO (só ele: não aceita a de outro usuário nem a de administrador).
     * @return true se a senha conferiu
     */
    private boolean pedirSenhaOperadorCrediario() {
        String operador = AutorizacaoAdmin.usuarioLogado();
        if (operador == null) {
            JOptionPane.showMessageDialog(this, "Não há operador logado no sistema.\nEntre de novo no sistema para vender no crediário.",
                    "Crediário", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        JPasswordField pf = new JPasswordField(14);
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("<html>Venda no <b>CREDIÁRIO</b> de " + new DecimalFormat("R$ #,##0.00").format(valorTotalVenda)
                + "<br>Operador: <b>" + operador + "</b><br><br>Digite a SUA senha para confirmar:</html>"), BorderLayout.NORTH);
        p.add(pf, BorderLayout.CENTER);
        JOptionPane op = new JOptionPane(p, JOptionPane.WARNING_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
        JDialog d = op.createDialog(this, "Crediário - senha do operador");
        d.addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override public void windowGainedFocus(java.awt.event.WindowEvent e) { pf.requestFocusInWindow(); }
        });
        pf.addActionListener(e -> { op.setValue(JOptionPane.OK_OPTION); d.dispose(); });
        d.setVisible(true);
        Object v = op.getValue();
        char[] senha = pf.getPassword();
        try {
            if (!(v instanceof Integer) || (Integer) v != JOptionPane.OK_OPTION) return false;
            if (senha.length == 0 || ManutencaoUsuario.autenticar(operador, senha) == null) {
                Toolkit.getDefaultToolkit().beep();
                JOptionPane.showMessageDialog(this, "Senha incorreta. A venda não foi para o crediário.",
                        "Crediário", JOptionPane.ERROR_MESSAGE);
                return false;
            }
            System.out.println("[Checkout] Crediário confirmado pelo operador " + operador);
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível conferir a senha: " + e.getMessage(),
                    "Crediário", JOptionPane.ERROR_MESSAGE);
            return false;
        } finally {
            java.util.Arrays.fill(senha, '\0');
        }
    }

    /** Crediário escolhido: fundo da tela em vermelho; outra forma de pagamento: volta às cores normais. */
    private void aplicarCorCrediario(boolean vermelho) {
        if (vermelho == telaVermelha) return;
        telaVermelha = vermelho;
        if (vermelho) {
            pintarPaineis((JComponent) getContentPane());
        } else {
            for (Map.Entry<JComponent, Color> e : coresOriginais.entrySet()) e.getKey().setBackground(e.getValue());
            coresOriginais.clear();
            for (Map.Entry<JComponent, Color> e : coresOriginaisTexto.entrySet()) e.getKey().setForeground(e.getValue());
            coresOriginaisTexto.clear();
        }
        getContentPane().repaint();
    }

    private void pintarPaineis(JComponent c) {
        if (c instanceof JPanel || c instanceof JSplitPane || c instanceof JViewport || c == getContentPane()) {
            coresOriginais.put(c, c.isBackgroundSet() ? c.getBackground() : null);
            c.setBackground(COR_CREDIARIO);
        }
        for (Component x : c.getComponents()) {
            // botões, campos, tabelas e listas continuam com as cores deles
            if (x instanceof JPanel || x instanceof JSplitPane || x instanceof JTabbedPane) {
                pintarPaineis((JComponent) x);
            } else if (x instanceof JScrollPane) {
                JViewport vp = ((JScrollPane) x).getViewport();
                if (vp != null && vp.getView() instanceof JPanel) pintarPaineis(vp);   // painel com rolagem (não tabela)
            } else if (x == lblTotalVenda) {
                // TOTAL azul não aparece no vermelho: fica branco enquanto for crediário
                coresOriginaisTexto.put(lblTotalVenda, lblTotalVenda.getForeground());
                lblTotalVenda.setForeground(Color.WHITE);
            }
        }
    }

    private final Map<JComponent, Color> coresOriginaisTexto = new java.util.IdentityHashMap<>();

    private void focarPrimeiroDocumento() {
        if (blocoDocumento != null && blocoDocumento.isVisible()) btnDocNfce.requestFocusInWindow();
    }

    private void atualizarCamposPorFormaPagamento() {
        int idx = cbTipoPagamento.getSelectedIndex();
        // PIX ja recebido no banco: a forma de pagamento nao pode mais mudar
        if (pixRecebido && idx != 1) {
            cbTipoPagamento.setSelectedIndex(1);
            return;
        }
        if (inicializandoInterface || !pagamentoEscolhido) return;

        CardLayout cards = (CardLayout) painelValores.getLayout();
        String total = new DecimalFormat("R$ #,##0.00").format(valorTotalVenda);
        if (idx == 0) {
            this.formaPagamentoEscolhida = "DINHEIRO";
            this.ehCrediario = false;
            txtValorRecebido.setEnabled(true);
            cards.show(painelValores, "DINHEIRO");
            calcularTroco();
            SwingUtilities.invokeLater(() -> { txtValorRecebido.requestFocusInWindow(); txtValorRecebido.selectAll(); });
        } else {
            txtValorRecebido.setText(String.format("%.2f", idx == 2 ? 0.0 : valorTotalVenda));
            txtValorRecebido.setEnabled(false);
            lblTroco.setText("R$ 0,00");
            if (idx == 1) {
                this.formaPagamentoEscolhida = "PIX";
                this.ehCrediario = false;
                lblInfoPagamento.setText("<html><b>PIX - " + total + "</b><br>O QR Code aparece ao escolher o documento. "
                        + "O documento só sai depois que o banco confirmar o pagamento.</html>");
            } else if (idx == 2) {
                this.formaPagamentoEscolhida = "CREDIARIO";
                this.ehCrediario = true;
                lblInfoPagamento.setText("<html><b>CREDIÁRIO - " + total + " (faturar depois)</b><br>O valor vai para a ficha "
                        + "do cliente e não entra no caixa do dia. A NF-e pode ser emitida depois pelo Faturamento.</html>");
            } else if (idx == 3) {
                this.formaPagamentoEscolhida = "CARTAO DEBITO";
                this.ehCrediario = false;
                lblInfoPagamento.setText("<html><b>CARTÃO DE DÉBITO - " + total + "</b><br>Passe o cartão na maquininha "
                        + "e escolha o documento depois de aprovado.</html>");
            } else {
                this.formaPagamentoEscolhida = "CARTAO CREDITO";
                this.ehCrediario = false;
                lblInfoPagamento.setText("<html><b>CARTÃO DE CRÉDITO - " + total + "</b><br>Passe o cartão na maquininha "
                        + "e escolha o documento depois de aprovado.</html>");
            }
            cards.show(painelValores, "INFO");
            SwingUtilities.invokeLater(this::focarPrimeiroDocumento);
        }
        for (int i = 0; i < btnPagamento.length; i++) {
            if (btnPagamento[i] != null) btnPagamento[i].setBackground(i == idx ? COR_SELECIONADO : COR_BOTAO);
        }
        // 1.36.2: a tela vermelha no crediário foi retirada a pedido do usuário (cores normais); a senha do operador continua
        aplicarCorCrediario(false);
        blocoDocumento.setVisible(true);
        blocoDocumento.revalidate();
        blocoDocumento.repaint();
        gerarEVisualizarJson();
    }

    private void calcularTroco() {
        if (lblTroco == null || txtValorRecebido == null) return;
        String t = txtValorRecebido.getText().trim();
        if (t.isEmpty()) { lblTroco.setText("Informe o valor"); lblTroco.setForeground(Color.RED); return; }
        java.math.BigDecimal recebido = lerValorRecebido();
        if (recebido.signum() <= 0 && !t.matches("[0,\\.]+")) {
            lblTroco.setText("Valor inválido");
            lblTroco.setForeground(Color.RED);
            return;
        }
        double troco = recebido.doubleValue() - valorTotalVenda;
        if (troco < -0.004) {
            lblTroco.setText("Falta: " + new DecimalFormat("R$ #,##0.00").format(Math.abs(troco)));
            lblTroco.setForeground(Color.RED);
        } else {
            lblTroco.setText(new DecimalFormat("R$ #,##0.00").format(Math.max(0, troco)));
            lblTroco.setForeground(new Color(0, 128, 0));
        }
    }

    private void gerarEVisualizarJson() {
        // NF-e: XML real que vai para a SEFAZ (sem assinatura)
        if (cbDocumentoFiscal != null && cbDocumentoFiscal.getSelectedIndex() == 1 && txtJsonVisualizador != null) {
            if (inicializandoInterface || tabbedPaneFiscal == null || tabbedPaneFiscal.getSelectedIndex() != 3) {
                txtJsonVisualizador.setText("Abra esta aba para ver o XML da NF-e exatamente como será enviado.");
                return;
            }
            try {
                txtJsonVisualizador.setText("<!-- PRÉVIA - XML da NF-e (número previsto, sem assinatura; nada foi gravado) -->\n"
                        + emissorNfe.previaJson(idClientePreVenda, idCliente, ipEfetivo(), getCpfCnpjDocumento(),
                        (String) cbCfop.getSelectedItem(), formaPagamentoEscolhida, valorTotalVenda));
            } catch (Exception ex) {
                txtJsonVisualizador.setText("Não foi possível montar a prévia da NF-e:\n" + ex.getMessage());
            }
            txtJsonVisualizador.setCaretPosition(0);
            return;
        }
        // NFC-e: mostra o XML REAL que vai para a SEFAZ (com os itens, sem assinatura).
        // So monta quando a aba "Visualizar XML" esta aberta, para nao consultar o banco a cada tecla.
        if (cbDocumentoFiscal != null && cbDocumentoFiscal.getSelectedIndex() == 0 && txtJsonVisualizador != null) {
            if (inicializandoInterface || tabbedPaneFiscal == null || tabbedPaneFiscal.getSelectedIndex() != 3) {
                txtJsonVisualizador.setText("Abra esta aba para ver o XML da NFC-e exatamente como será enviado.");
                return;
            }
            try {
                String json = emissorNfce.previaJson(idClientePreVenda, ipEfetivo(), getCpfCnpjDocumento(),
                        nomeCliente, formaPagamentoEscolhida);
                txtJsonVisualizador.setText("<!-- PRÉVIA - XML que será enviado à SEFAZ (número previsto, sem assinatura; nada foi gravado) -->\n" + json);
            } catch (Exception ex) {
                txtJsonVisualizador.setText("Não foi possível montar a prévia da NFC-e:\n" + ex.getMessage());
            }
            txtJsonVisualizador.setCaretPosition(0);
            return;
        }
        String docFiscal = (String) cbDocumentoFiscal.getSelectedItem();
        String cfopStr = (String) cbCfop.getSelectedItem();
        // Sem CPF/CNPJ = consumidor não identificado (campo fica vazio, não um CPF fictício)
        String cpfCnpjFinal = (txtCpfCnpjNfce != null && !txtCpfCnpjNfce.getText().trim().isEmpty())
                ? txtCpfCnpjNfce.getText().trim() : "";

        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"Emissao\": \"").append(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date())).append("\",\n");
        json.append("  \"TipoDocumento\": \"").append(docFiscal).append("\",\n");
        json.append("  \"Cliente\": {\n");
        json.append("    \"Id\": ").append(idCliente).append(",\n");
        json.append("    \"Nome\": \"").append(nomeCliente).append("\",\n");
        json.append("    \"CPF_CNPJ\": \"").append(cpfCnpjFinal).append("\"\n");
        json.append("  },\n");
        json.append("  \"Valores\": {\n");
        json.append("    \"Total\": ").append(valorTotalVenda).append(",\n");
        json.append("    \"FormaPagamento\": \"").append(formaPagamentoEscolhida).append("\",\n");
        json.append("    \"EhCrediario\": ").append(ehCrediario).append("\n");
        json.append("  },\n");
        json.append("  \"Fiscal\": {\n");
        json.append("    \"CFOP\": \"").append(cfopStr).append("\",\n");
        json.append("    \"Transportadora\": \"").append(txtTransportadora.getText()).append("\"\n");
        json.append("  }\n");
        json.append("}");

        if (txtJsonVisualizador != null) {
            txtJsonVisualizador.setText(json.toString());
        }
    }

    // Método responsável por atualizar o status na tabela pre_vendas
    private void atualizarStatusPreVendaNoBanco() {
        String sql = "UPDATE pre_vendas " +
                "SET STATUS = 'PEDIDO_FINALIZADO' " +
                "WHERE COD_CLIENTE = ? AND TRIM(STATUS) IN ('EM_DIGITACAO', 'PENDENTE')";
        String ip = ipEfetivo();
        if (ip != null) sql += " AND TRIM(IP_TERMINAL) = ?";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            if (ip != null) stmt.setString(2, ip);

            // Finaliza a pré-venda do cliente que abriu o pedido
            // (mesmo que o CPF do cupom tenha sido trocado nesta tela)
            stmt.setInt(1, this.idClientePreVenda);
            stmt.executeUpdate();

        } catch (Exception ex) {
            System.err.println("Erro ao atualizar status da pre-venda: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    /**
     * Botao de documento (depois de escolher o pagamento):
     *   0 = NFC-e cupom (transmite e imprime na termica) | 2 = So pedido (termica) | 1 = NF-e (modulo de nota fiscal).
     * Venda acima de R$ 1.000,00 pede a senha de um administrador (evita transmitir valor errado).
     */
    private void executarDocumento(int indiceDoc) {
        if (emitindo) return;
        if (!pagamentoEscolhido) {
            Toolkit.getDefaultToolkit().beep();
            JOptionPane.showMessageDialog(this, "Escolha primeiro a forma de pagamento:\n"
                    + "F5 Dinheiro | F6 PIX | F7 Crediário | F8 Cartão crédito | F4 Cartão débito", "Pagamento",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        cbDocumentoFiscal.setSelectedIndex(indiceDoc);

        // Itens em aberto precisam bater com o total da venda
        if (!conferirItensDaVenda()) return;

        // CPF/CNPJ é OPCIONAL. Só é conferido se tiver sido digitado.
        sincronizarCpfOpcional();
        String doc = getCpfCnpjDocumento();
        if (!doc.isEmpty() && !cpfCnpjValido(doc)) {
            JOptionPane.showMessageDialog(this,
                    "O CPF/CNPJ informado é inválido.\nCorrija ou deixe o campo em branco.",
                    "CPF/CNPJ", JOptionPane.WARNING_MESSAGE);
            (txtCpfCnpjOpcional.isShowing() ? txtCpfCnpjOpcional : txtCpfCnpjNfce).requestFocusInWindow();
            return;
        }
        if (indiceDoc == 1 && idCliente <= 1) {
            JOptionPane.showMessageDialog(this,
                    "A NF-e precisa de um cliente cadastrado (com CPF/CNPJ e endereço).\n\n"
                  + "Informe o CPF/CNPJ do cliente cadastrado, ou escolha NFC-e cupom (F9) ou Só pedido (F11).",
                    "NF-e", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if ("DINHEIRO".equals(formaPagamentoEscolhida)) {
            java.math.BigDecimal recebido = lerValorRecebido();
            if (recebido.signum() <= 0) {
                JOptionPane.showMessageDialog(this, "Informe o valor recebido em dinheiro.", "Dinheiro", JOptionPane.WARNING_MESSAGE);
                txtValorRecebido.requestFocusInWindow();
                return;
            }
            if (recebido.doubleValue() + 0.004 < valorTotalVenda) {
                JOptionPane.showMessageDialog(this, "O valor recebido é menor que o valor total da venda!", "Dinheiro", JOptionPane.WARNING_MESSAGE);
                txtValorRecebido.requestFocusInWindow();
                return;
            }
        }

        // Venda acima de R$ 1.000,00: senha de administrador (uma vez por venda)
        if (valorTotalVenda > LIMITE_SEM_SENHA && adminAutorizouValor == null) {
            String nomeDoc = indiceDoc == 0 ? "NFC-e" : indiceDoc == 1 ? "NF-e" : "Pedido";
            String admin = AutorizacaoAdmin.solicitar(this, "Venda acima de R$ " + String.format("%,.2f", LIMITE_SEM_SENHA),
                    "Venda de " + new DecimalFormat("R$ #,##0.00").format(valorTotalVenda) + " (" + formaPagamentoEscolhida + ", "
                            + nomeDoc + ").\nConfira os itens e quantidades antes de autorizar.");
            if (admin == null) {
                txtLogErros.setForeground(Color.RED);
                txtLogErros.setText("Venda acima de R$ " + String.format("%,.2f", LIMITE_SEM_SENHA)
                        + " não autorizada pelo administrador - nada foi emitido.");
                return;
            }
            adminAutorizouValor = admin;
            lblAvisoValor.setForeground(new Color(0, 128, 0));
            lblAvisoValor.setText("Valor autorizado por " + admin + ".");
            System.out.println("[Checkout] Venda de R$ " + valorTotalVenda + " autorizada por " + admin);
        }

        // PIX: gera o QR Code e só segue quando o banco confirmar o pagamento (baixa automática).
        // Se a NFC-e for rejeitada depois, a nova tentativa NÃO cobra de novo.
        if ("PIX".equals(formaPagamentoEscolhida) && !pixRecebido) {
            pix.PixCheckout.Resultado resPix = pix.PixCheckout.receber(this, valorTotalVenda, idCliente, nomeCliente,
                    getCpfCnpjDocumento(), ipEfetivo(), "Venda PDV");
            if (!resPix.pago) {
                txtLogErros.setForeground(Color.RED);
                txtLogErros.setText("PIX não recebido - a venda continua aberta.\n"
                        + "Escolha o documento de novo para gerar outro QR Code, ou troque a forma de pagamento.");
                return;
            }
            pixRecebido = true;
            txidPix = resPix.txid == null ? "" : resPix.txid;
            for (int i = 0; i < btnPagamento.length; i++) if (btnPagamento[i] != null && i != 1) btnPagamento[i].setEnabled(false);
            txtLogErros.setForeground(new Color(0, 128, 0));
            txtLogErros.setText("PIX RECEBIDO" + (resPix.baixaManual ? " (baixa manual)" : "") + "\nID (txid): " + txidPix
                    + (resPix.e2eid == null || resPix.e2eid.isEmpty() ? "" : "\nE2E: " + resPix.e2eid));
        }

        // NFC-e: transmite, imprime na térmica e só finaliza depois da autorização da SEFAZ
        if (indiceDoc == 0) {
            emitirNfce();
            return;
        }

        // Só pedido / NF-e: a venda é gravada pelo PDV ao fechar esta tela.
        //   Só pedido -> o PDV manda o pedido direto para a impressora térmica.
        //   NF-e      -> o PDV abre o módulo de Nota Fiscal (Faturamento) já com este pedido.
        atualizarStatusPreVendaNoBanco();

        if (ehCrediario) {
            JOptionPane.showMessageDialog(this,
                    "Venda registrada no CREDIÁRIO do cliente.\n\n" +
                            "• Este valor NÃO será somado no caixa do dia.\n" +
                            "• O débito foi adicionado à ficha do cliente para baixas futuras/faturamento.",
                    "Registro de Crediário", JOptionPane.INFORMATION_MESSAGE);
        }

        this.vendaFinalizadaComSucesso = true;
        dispose();
    }

    // =========================================================================
    // CONFERENCIA DOS ITENS (sobras de vendas anteriores na pre_vendas)
    // =========================================================================
    /** Linha em aberto da pre_vendas. */
    private static class LinhaAberta {
        int id; String dataHora; String ip; long produto; String descricao;
        java.math.BigDecimal quantidade; java.math.BigDecimal valor;
    }

    private java.util.List<LinhaAberta> linhasEmAberto(String ip) throws Exception {
        String sql = "SELECT ID_PRE_VENDA, DATA_HORA, IP_TERMINAL, COD_PRODUTO, "
                + "COALESCE(NULLIF(TRIM(DESCRICAO),''), PRODUTO) AS DESCR, QUANTIDADE, VALOR_TOTAL "
                + "FROM pre_vendas WHERE COD_CLIENTE = ? AND TRIM(STATUS) IN ('EM_DIGITACAO', 'PENDENTE')"
                + (ip != null ? " AND TRIM(IP_TERMINAL) = ?" : "")
                + " ORDER BY ID_PRE_VENDA DESC";
        java.util.List<LinhaAberta> lista = new java.util.ArrayList<>();
        try (Connection conn = obterConexao(); PreparedStatement st = conn.prepareStatement(sql)) {
            st.setInt(1, idClientePreVenda);
            if (ip != null) st.setString(2, ip);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    LinhaAberta l = new LinhaAberta();
                    l.id = rs.getInt("ID_PRE_VENDA");
                    java.sql.Timestamp t = rs.getTimestamp("DATA_HORA");
                    l.dataHora = t == null ? "" : new SimpleDateFormat("dd/MM HH:mm:ss").format(t);
                    l.ip = rs.getString("IP_TERMINAL") == null ? "" : rs.getString("IP_TERMINAL").trim();
                    l.produto = rs.getLong("COD_PRODUTO");
                    l.descricao = rs.getString("DESCR") == null ? "" : rs.getString("DESCR").trim();
                    l.quantidade = rs.getBigDecimal("QUANTIDADE");
                    l.valor = rs.getBigDecimal("VALOR_TOTAL") == null ? java.math.BigDecimal.ZERO : rs.getBigDecimal("VALOR_TOTAL");
                    lista.add(l);
                }
            }
        }
        return lista;
    }

    private static double soma(java.util.List<LinhaAberta> linhas, boolean[] marcadas) {
        double t = 0;
        for (int i = 0; i < linhas.size(); i++) if (marcadas == null || marcadas[i]) t += linhas.get(i).valor.doubleValue();
        return t;
    }

    /**
     * Se a soma dos itens em aberto for diferente do total da venda, mostra as linhas para
     * o operador confirmar quais são desta venda. As não marcadas são CANCELADAS na pre_vendas.
     * Retorna true se os itens batem com o total (ou foram acertados).
     */
    private boolean conferirItensDaVenda() {
        if (itensInformadosPeloPdv) return true;
        String ip = ipEfetivo();
        java.util.List<LinhaAberta> linhas;
        try {
            linhas = linhasEmAberto(ip);
        } catch (Exception e) {
            return true; // se nao conseguir ler, segue o fluxo normal (a emissao valida de novo)
        }
        if (linhas.isEmpty() || Math.abs(soma(linhas, null) - valorTotalVenda) <= 0.009) return true;

        // Sem filtro de IP e com itens de mais de um caixa: nao mexe em nada
        java.util.Set<String> ips = new java.util.HashSet<>();
        for (LinhaAberta l : linhas) ips.add(l.ip);
        if (ip == null && ips.size() > 1) {
            JOptionPane.showMessageDialog(this,
                    "Este cliente tem itens em aberto em mais de um caixa " + ips + ".\n"
                            + "O total não confere com a venda. Finalize ou cancele as vendas em aberto dos outros caixas.",
                    "Itens em aberto", JOptionPane.WARNING_MESSAGE);
            return false;
        }

        // Pre-marca as linhas mais recentes que somam o total da venda
        boolean[] marcadas = new boolean[linhas.size()];
        double acumulado = 0;
        for (int i = 0; i < linhas.size(); i++) {
            double v = linhas.get(i).valor.doubleValue();
            if (acumulado + v <= valorTotalVenda + 0.009) { marcadas[i] = true; acumulado += v; }
        }
        if (Math.abs(acumulado - valorTotalVenda) > 0.009) java.util.Arrays.fill(marcadas, false);

        // Janela de conferencia
        DecimalFormat df = new DecimalFormat("#,##0.00");
        DefaultTableModel m = new DefaultTableModel(
                new String[]{"Desta venda", "ID", "Data/Hora", "Produto", "Descrição", "Qtd", "Valor"}, 0) {
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }
            @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        };
        for (int i = 0; i < linhas.size(); i++) {
            LinhaAberta l = linhas.get(i);
            m.addRow(new Object[]{marcadas[i], l.id, l.dataHora, l.produto, l.descricao,
                    l.quantidade == null ? "" : new DecimalFormat("#,##0.###").format(l.quantidade), df.format(l.valor)});
        }
        JTable t = new JTable(m);
        t.setRowHeight(22);
        t.getColumnModel().getColumn(4).setPreferredWidth(320);
        JLabel lblSoma = new JLabel();
        Runnable atualizar = () -> {
            double s = 0;
            for (int i = 0; i < m.getRowCount(); i++) if (Boolean.TRUE.equals(m.getValueAt(i, 0))) s += linhas.get(i).valor.doubleValue();
            boolean ok = Math.abs(s - valorTotalVenda) <= 0.009;
            lblSoma.setText("<html><b>Marcados: R$ " + df.format(s) + "</b> &nbsp; | &nbsp; Total da venda: R$ "
                    + df.format(valorTotalVenda) + (ok ? " &nbsp; <font color='green'>✔ confere</font>"
                    : " &nbsp; <font color='red'>✘ não confere</font>") + "</html>");
        };
        m.addTableModelListener(e -> atualizar.run());
        atualizar.run();

        JPanel painel = new JPanel(new BorderLayout(6, 6));
        painel.add(new JLabel("<html>Existem itens em aberto na pré-venda que <b>não são desta venda</b> "
                + "(sobras de vendas anteriores ou gravadas mais de uma vez).<br>"
                + "Deixe marcados só os itens <b>desta venda</b>. Os desmarcados serão <b>CANCELADOS</b>.</html>"),
                BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(760, Math.min(320, 60 + 22 * linhas.size())));
        painel.add(sp, BorderLayout.CENTER);
        painel.add(lblSoma, BorderLayout.SOUTH);

        while (true) {
            int op = JOptionPane.showConfirmDialog(this, painel, "Conferir itens da venda",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            if (op != JOptionPane.OK_OPTION) return false;

            java.util.List<Integer> cancelar = new java.util.ArrayList<>();
            double s = 0;
            for (int i = 0; i < m.getRowCount(); i++) {
                if (Boolean.TRUE.equals(m.getValueAt(i, 0))) s += linhas.get(i).valor.doubleValue();
                else cancelar.add(linhas.get(i).id);
            }
            if (Math.abs(s - valorTotalVenda) > 0.009) {
                JOptionPane.showMessageDialog(this, "A soma dos itens marcados (R$ " + df.format(s)
                        + ") precisa ser igual ao total da venda (R$ " + df.format(valorTotalVenda) + ").",
                        "Conferir itens", JOptionPane.ERROR_MESSAGE);
                continue;
            }
            try {
                cancelarLinhas(cancelar);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível cancelar as sobras: " + e.getMessage(),
                        "Erro", JOptionPane.ERROR_MESSAGE);
                return false;
            }
            carregarItensDoPedido();
            return true;
        }
    }

    private void cancelarLinhas(java.util.List<Integer> ids) throws Exception {
        if (ids.isEmpty()) return;
        try (Connection conn = obterConexao(); PreparedStatement st = conn.prepareStatement(
                "UPDATE pre_vendas SET STATUS = 'CANCELADO' WHERE ID_PRE_VENDA = ? "
                        + "AND TRIM(STATUS) IN ('EM_DIGITACAO', 'PENDENTE')")) {
            for (Integer id : ids) {
                st.setInt(1, id);
                st.addBatch();
            }
            st.executeBatch();
        }
    }

    // =========================================================================
    // ESCOLHA DO DOCUMENTO (F12)
    // =========================================================================
    /**
     * Janela de escolha do documento: F9 NFC-e | F10 NF-e | F11 Pedido | F1 Sem documento | ESC Voltar.
     * Retorna o índice do combo (0 a 3) ou -1 se o usuário voltou.
     */
    private int escolherDocumento() {
        final int[] resultado = {-1};
        final JDialog d = new JDialog(this, "Finalizar venda - escolha o documento", true);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JPanel conteudo = new JPanel(new BorderLayout(10, 10));
        conteudo.setBorder(new EmptyBorder(14, 18, 14, 18));

        String cpf = getCpfCnpjDocumento();
        JLabel resumo = new JLabel("<html><div style='font-size:13px'>"
                + "<b>Total:</b> " + new DecimalFormat("R$ #,##0.00").format(valorTotalVenda)
                + " &nbsp;&nbsp; <b>Pagamento:</b> " + formaPagamentoEscolhida
                + "<br><b>Cliente:</b> " + escaparHtml(nomeCliente)
                + " &nbsp;&nbsp; <b>CPF/CNPJ:</b> " + (cpf.isEmpty() ? "não informado" : cpf)
                + "</div></html>");
        conteudo.add(resumo, BorderLayout.NORTH);

        // Índices do documento (cbDocumentoFiscal): 0 = NFC-e | 1 = NF-e | 2 = Pedido | 3 = Nenhum
        String[] textos = {
                "<html><b>[F9]</b> &nbsp;Emitir NFC-e (cupom fiscal) <font color='#b00000'>- documento fiscal</font></html>",
                "<html><b>[F10]</b> NF-e (nota fiscal) <font color='#b00000'>- documento fiscal</font></html>",
                "<html><b>[F11]</b> Pedido (sem valor fiscal)</html>",
                "<html><b>[F1]</b> &nbsp;Sem documento</html>"};
        int[] teclas = {KeyEvent.VK_F9, KeyEvent.VK_F10, KeyEvent.VK_F11, KeyEvent.VK_F1};
        // Ordem na tela: F1 primeiro e os documentos fiscais por último (evita emitir cupom/NF-e sem querer)
        int[] ordemNaTela = {3, 2, 1, 0};

        JPanel botoes = new JPanel(new GridLayout(0, 1, 6, 6));
        JButton[] bts = new JButton[textos.length];
        for (int i : ordemNaTela) {
            final int indice = i;
            JButton b = new JButton(textos[i]);
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.setFont(new Font("SansSerif", Font.PLAIN, 14));
            b.setPreferredSize(new Dimension(360, 40));
            b.addActionListener(e -> { resultado[0] = indice; d.dispose(); });
            botoes.add(b);
            bts[i] = b;
            d.getRootPane().registerKeyboardAction(e -> { resultado[0] = indice; d.dispose(); },
                    KeyStroke.getKeyStroke(teclas[i], 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        JButton voltar = new JButton("<html><b>[ESC]</b> Voltar</html>");
        voltar.addActionListener(e -> d.dispose());
        botoes.add(voltar);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        conteudo.add(botoes, BorderLayout.CENTER);

        JLabel dica = new JLabel("Use as teclas de função ou as setas + Enter.");
        dica.setForeground(new Color(110, 110, 110));
        conteudo.add(dica, BorderLayout.SOUTH);

        // Sempre começa em F1 (Sem documento): Enter sozinho NUNCA emite cupom ou NF-e.
        // As teclas F9 / F10 continuam funcionando quando o operador quer o documento fiscal.
        final int atual = 3;
        d.getRootPane().setDefaultButton(bts[atual]);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) { bts[atual].requestFocusInWindow(); }
        });
        // setas para cima/baixo entre os botões
        for (JButton b : bts) {
            b.registerKeyboardAction(e -> b.transferFocus(), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);
            b.registerKeyboardAction(e -> b.transferFocusBackward(), KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), JComponent.WHEN_FOCUSED);
            b.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { d.getRootPane().setDefaultButton(b); }
            });
        }

        d.setContentPane(conteudo);
        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
        return resultado[0];
    }

    /**
     * IP usado para filtrar a pre_vendas. Testa, nesta ordem, o IP informado pelo PDV
     * (setIpTerminal) ou o TERMINAL do emitente.properties, e os IPs desta máquina.
     * Usa o primeiro que tiver itens em aberto. Se nenhum tiver, não filtra por IP.
     */
    private String ipEfetivo() {
        java.util.LinkedHashSet<String> candidatos = new java.util.LinkedHashSet<>();
        if (ipTerminal != null && !ipTerminal.trim().isEmpty()) candidatos.add(ipTerminal.trim());
        candidatos.addAll(ipsDestaMaquina());
        if (candidatos.isEmpty()) return null;

        String sql = "SELECT COUNT(*) FROM pre_vendas WHERE COD_CLIENTE = ? "
                + "AND TRIM(STATUS) IN ('EM_DIGITACAO', 'PENDENTE') AND TRIM(IP_TERMINAL) = ?";
        try (Connection conn = obterConexao(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (String ip : candidatos) {
                stmt.setInt(1, idClientePreVenda);
                stmt.setString(2, ip);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) return ip;
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static java.util.List<String> ipsDestaMaquina() {
        java.util.List<String> ips = new java.util.ArrayList<>();
        try {
            ips.add(java.net.InetAddress.getLocalHost().getHostAddress());
        } catch (Exception ignored) { }
        try {
            java.util.Enumeration<java.net.NetworkInterface> placas = java.net.NetworkInterface.getNetworkInterfaces();
            while (placas != null && placas.hasMoreElements()) {
                java.net.NetworkInterface ni = placas.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> ends = ni.getInetAddresses();
                while (ends.hasMoreElements()) {
                    java.net.InetAddress a = ends.nextElement();
                    if (a instanceof java.net.Inet4Address && !ips.contains(a.getHostAddress())) ips.add(a.getHostAddress());
                }
            }
        } catch (Exception ignored) { }
        return ips;
    }

    /**
     * Antes de transmitir: se algum produto da venda estiver sem NCM, pede o NCM
     * e grava no cadastro do produto. Retorna false se o usuário desistir.
     */
    private boolean completarNcmFaltante(String ip) {
        java.util.List<fiscal.ItemNfce> semNcm;
        try {
            semNcm = emissorNfce.itensSemNcm(idClientePreVenda, ip);
        } catch (Exception e) {
            return true; // o erro (ex.: nenhum item) aparece na própria emissão, com o diagnóstico
        }
        for (fiscal.ItemNfce it : semNcm) {
            while (true) {
                String digitado = (String) JOptionPane.showInputDialog(this,
                        "<html>O produto abaixo está <b>sem NCM</b> no cadastro.<br>"
                                + "Sem NCM a NFC-e não é autorizada.<br><br>"
                                + "<b>" + it.idProduto + " - " + escaparHtml(it.descricao) + "</b><br><br>"
                                + "Digite o NCM (8 números). Ele será gravado no cadastro do produto:</html>",
                        "Produto sem NCM", JOptionPane.WARNING_MESSAGE, null, null, "");
                if (digitado == null) return false; // cancelou
                String ncm = digitado.replaceAll("[^0-9]", "");
                if (!fiscal.EmissorNfceService.ncmValido(ncm)) {
                    JOptionPane.showMessageDialog(this, "NCM inválido. Digite os 8 números do NCM (não use 00000000 nem 99999999).",
                            "NCM", JOptionPane.ERROR_MESSAGE);
                    continue;
                }
                try {
                    emissorNfce.gravarNcm(it.idProduto, ncm);
                    break;
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this, "Não foi possível gravar o NCM: " + e.getMessage(),
                            "NCM", JOptionPane.ERROR_MESSAGE);
                    return false;
                }
            }
        }
        return true;
    }

    // =========================================================================
    // EMISSAO DA NFC-e
    // =========================================================================
    private void emitirNfce() {
        if (emitindo) return;

        final String ip = ipEfetivo();

        // Esta venda ja tem NFC-e? Entao nao emite de novo: so permite reimprimir.
        fiscal.NfceRepository.NotaResumo jaEmitida = emissorNfce.vendaJaEmitida(idClientePreVenda, ip);
        if (jaEmitida != null && !tratarVendaJaEmitida(jaEmitida, ip, 0)) return;

        if (!completarNcmFaltante(ip)) {
            txtLogErros.setForeground(Color.RED);
            txtLogErros.setText("Emissão cancelada: existe produto sem NCM.");
            tabbedPaneFiscal.setSelectedIndex(4);
            return;
        }
        emitindo = true;

        final String doc = getCpfCnpjDocumento();
        final String nome = nomeCliente;
        final String forma = formaPagamentoEscolhida;

        txtLogErros.setForeground(new Color(0, 90, 160));
        txtLogErros.setText("Transmitindo NFC-e para a SEFAZ, aguarde...");
        tabbedPaneFiscal.setSelectedIndex(4);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        getRootPane().setEnabled(false);

        new SwingWorker<fiscal.EmissorNfceService.Resultado, Void>() {
            @Override
            protected fiscal.EmissorNfceService.Resultado doInBackground() {
                return emissorNfce.emitir(idClientePreVenda, ip, doc, nome, forma, valorTotalVenda);
            }

            @Override
            protected void done() {
                emitindo = false;
                setCursor(Cursor.getDefaultCursor());
                getRootPane().setEnabled(true);

                fiscal.EmissorNfceService.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    txtLogErros.setForeground(Color.RED);
                    txtLogErros.setText("Erro inesperado: " + ex.getMessage());
                    return;
                }
                if (!r.jsonEnviado.isEmpty()) txtJsonVisualizador.setText(r.jsonEnviado);

                if (!r.autorizada) {
                    txtLogErros.setForeground(Color.RED);
                    txtLogErros.setText("NFC-e NÃO EMITIDA - a venda continua aberta.\n"
                            + "Corrija e aperte F12 de novo, ou escolha outro documento.\n\n"
                            + String.join("\n", r.erros));
                    txtLogErros.setCaretPosition(0);
                    tabbedPaneFiscal.setSelectedIndex(4);
                    if (DialogoNcmRejeitado.ehRejeicaoNcm(r.erros)) {          // 1.12.1: corrige o NCM aqui mesmo
                        DialogoNcmRejeitado.Acao a = DialogoNcmRejeitado.corrigir(TelaRecebimentoCheckout.this, r.erros, r.itensEnviados);
                        if (a == DialogoNcmRejeitado.Acao.GRAVADO_TRANSMITIR) { SwingUtilities.invokeLater(() -> emitirNfce()); return; }
                        if (a == DialogoNcmRejeitado.Acao.GRAVADO) {
                            txtLogErros.setText("NCM corrigido no cadastro do produto. Aperte F12 de novo (mesmo número).\n\n" + txtLogErros.getText());
                            return;
                        }
                    }
                    JOptionPane.showMessageDialog(TelaRecebimentoCheckout.this,
                            "A NFC-e não foi emitida.\nVeja o motivo na aba \"Aba Erros\".",
                            "NFC-e", JOptionPane.ERROR_MESSAGE);
                    return;
                }

                idPedidoGerado = r.idPedido;
                avisarServicos(r);
                txtLogErros.setForeground(new Color(0, 128, 0));
                txtLogErros.setText("NFC-e AUTORIZADA\nNúmero: " + r.numero + "\nChave: " + r.chave
                        + "\nProtocolo: " + r.protocolo + "\nPedido: " + r.idPedido);

                // Troco no cupom (dinheiro recebido a mais)
                if (r.cupom != null) {
                    java.math.BigDecimal recebido = lerValorRecebido();
                    if ("DINHEIRO".equalsIgnoreCase(formaPagamentoEscolhida) && recebido.compareTo(r.cupom.total) > 0) {
                        r.cupom.valorPago = recebido;
                        r.cupom.troco = recebido.subtract(r.cupom.total);
                    }
                }
                // Pergunta: Térmica (80mm) / A4 / Não imprimir
                ImpressaoNfceAutorizada.perguntarEImprimir(TelaRecebimentoCheckout.this, r);

                // Mensagem com o botao "Enviar por e-mail" (DANFCE + XML; cliente identificado traz o e-mail)
                email.EnvioEmail.oferecerEnvio(TelaRecebimentoCheckout.this, "Sucesso",
                        "NFC-e nº " + r.numero + " autorizada!\nRecebimento via " + formaPagamentoEscolhida + ".",
                        documentoEmail(email.ConfigEmail.Tipo.NFCE, String.valueOf(r.numero), r.pdf, r.chave, "nfce"));
                vendaFinalizadaComSucesso = true;
                dispose();
            }
        }.execute();
    }

    /**
     * IMPRESSAO_NFCE=IMPRIMIR no emitente.properties: manda direto para a impressora padrao.
     * Senao (ou se a impressao direta nao for suportada), abre o PDF para imprimir pelo leitor.
     */
    private void abrirOuImprimirCupom(java.io.File pdf) throws Exception {
        Desktop d = Desktop.getDesktop();
        if ("IMPRIMIR".equals(fiscal.ConfigFiscal.IMPRESSAO_NFCE) && d.isSupported(Desktop.Action.PRINT)) {
            try {
                d.print(pdf);
                return;
            } catch (Exception semLeitorParaImprimir) {
                System.err.println("[NFC-e] Impressao direta falhou, abrindo o PDF: " + semLeitorParaImprimir);
            }
        }
        d.open(pdf);
    }

    /**
     * Encontrou uma nota autorizada recente com o mesmo cliente, caixa, total e itens.
     * PERGUNTA ao operador se e a mesma venda (o sistema nao tem como saber: o PDV nao grava numero de venda).
     * Retorna true se for OUTRA venda (a emissao continua). indiceDoc: 0 = NFC-e, 1 = NF-e.
     */
    private boolean tratarVendaJaEmitida(fiscal.NfceRepository.NotaResumo n, String ip, int indiceDoc) {
        String quando = n.data == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(n.data);
        String tipoExistente = "55".equals(n.modelo) ? "NF-e" : "NFC-e";
        String tipoNovo = indiceDoc == 1 ? "NF-e" : "NFC-e";
        String proximo = "";
        try {
            int num = new fiscal.NfceRepository().proximoNumeroPrevisto(indiceDoc == 1 ? "55" : "65",
                    indiceDoc == 1 ? fiscal.ConfigFiscal.SERIE_NFE : fiscal.ConfigFiscal.SERIE);
            if (num > 0) proximo = " nº " + num;
        } catch (Exception ignorado) { }

        String avisoModelo = !tipoExistente.equals(tipoNovo)
                ? "<br><font color='#b00000'><b>Atenção:</b> se o cliente pediu " + tipoNovo + " <u>no lugar</u> da "
                  + tipoExistente + ", cancele antes a " + tipoExistente + " nº " + n.numero
                  + " (Ferramentas SEFAZ &gt; Cancelar nota).<br>Senão a mesma mercadoria fica com duas notas.</font><br>"
                : "";

        Object[] opcoes = {
                "Não, é outra venda: emitir " + tipoNovo + proximo,
                "Sim, é a mesma: reimprimir " + ("55".equals(n.modelo) ? "DANFE" : "cupom"),
                "Voltar"};
        int op = JOptionPane.showOptionDialog(this,
                "<html>Encontrei uma <b>" + tipoExistente + " autorizada há pouco</b> com o mesmo cliente, "
                        + "caixa, total e itens:<br><br>"
                        + tipoExistente + " nº <b>" + n.numero + "</b> &nbsp; Série " + n.serie + " &nbsp; " + quando
                        + " &nbsp; Pedido " + n.idPedido + "<br>"
                        + "Chave: " + (n.chave == null ? "" : n.chave) + "<br>" + avisoModelo + "<br>"
                        + "<b>Esta venda é a mesma dessa nota?</b></html>",
                "Venda já emitida?", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opcoes, opcoes[2]);

        if (op == 0) return true;   // outra venda: emite
        if (op != 1) return false;  // voltar

        // Reimprime a nota existente
        if ("55".equals(n.modelo)) {
            java.io.File pdf = fiscal.EmissorNfeService.pdfDaChave(n.chave);
            try {
                if (pdf != null && pdf.exists()) abrirPdfNfe(pdf);
                else JOptionPane.showMessageDialog(this, "O DANFE desta NF-e não está salvo neste computador.\n"
                        + "O XML também não foi encontrado na pasta xml (chave " + n.chave + ").", "Reimpressão", JOptionPane.WARNING_MESSAGE);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível abrir o DANFE:\n" + e.getMessage());
            }
        } else
        try {
            fiscal.ConfigFiscal.carregar();
            fiscal.CupomNfce cupom = new fiscal.NfceRepository().carregarCupom(n.idNota);
            if ("ESCPOS".equals(fiscal.ConfigFiscal.IMPRESSAO_NFCE) && !cupom.itens.isEmpty()) {
                fiscal.DanfeNfceEscPos.imprimir(cupom);
            } else if (n.caminhoPdf != null && new java.io.File(n.caminhoPdf).exists()) {
                abrirOuImprimirCupom(new java.io.File(n.caminhoPdf));
            } else {
                JOptionPane.showMessageDialog(this, "Não foi possível reimprimir por aqui.\n"
                        + "Use Vendas > Reimprimir NFC-e (Ctrl+R).", "Reimpressão",
                        JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível reimprimir:\n" + e.getMessage(),
                    "Reimpressão", JOptionPane.WARNING_MESSAGE);
        }

        // Encerra: as linhas em aberto sao a mesma venda gravada de novo pelo PDV -> canceladas
        try {
            java.util.List<Integer> ids = new java.util.ArrayList<>();
            for (LinhaAberta l : linhasEmAberto(ip)) ids.add(l.id);
            cancelarLinhas(ids);
        } catch (Exception e) {
            System.err.println("[NFC-e] Nao foi possivel cancelar as linhas repetidas: " + e);
        }
        idPedidoGerado = n.idPedido;
        vendaFinalizadaComSucesso = true;
        dispose();
        return false;
    }

    // =========================================================================
    // EMISSAO DA NF-e (F10)
    // =========================================================================
    private void emitirNfe() {
        if (emitindo) return;
        final String ip = ipEfetivo();

        fiscal.NfceRepository.NotaResumo jaEmitida = emissorNfce.vendaJaEmitida(idClientePreVenda, ip);
        if (jaEmitida != null && !tratarVendaJaEmitida(jaEmitida, ip, 1)) return;
        if (!completarNcmFaltante(ip)) {
            txtLogErros.setForeground(Color.RED);
            txtLogErros.setText("Emissão cancelada: existe produto sem NCM.");
            tabbedPaneFiscal.setSelectedIndex(4);
            return;
        }
        emitindo = true;
        final String doc = getCpfCnpjDocumento();
        final String cfop = (String) cbCfop.getSelectedItem();
        final String forma = formaPagamentoEscolhida;

        txtLogErros.setForeground(new Color(0, 90, 160));
        txtLogErros.setText("Transmitindo NF-e para a SEFAZ, aguarde...");
        tabbedPaneFiscal.setSelectedIndex(4);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        getRootPane().setEnabled(false);

        new SwingWorker<fiscal.EmissorNfceService.Resultado, Void>() {
            @Override
            protected fiscal.EmissorNfceService.Resultado doInBackground() {
                return emissorNfe.emitir(idClientePreVenda, idCliente, ip, doc, cfop, forma, valorTotalVenda);
            }

            @Override
            protected void done() {
                emitindo = false;
                setCursor(Cursor.getDefaultCursor());
                getRootPane().setEnabled(true);
                fiscal.EmissorNfceService.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    txtLogErros.setForeground(Color.RED);
                    txtLogErros.setText("Erro inesperado: " + ex.getMessage());
                    return;
                }
                if (!r.jsonEnviado.isEmpty()) txtJsonVisualizador.setText(r.jsonEnviado);
                if (!r.autorizada) {
                    txtLogErros.setForeground(Color.RED);
                    txtLogErros.setText("NF-e NÃO EMITIDA - a venda continua aberta.\n\n" + String.join("\n", r.erros));
                    txtLogErros.setCaretPosition(0);
                    tabbedPaneFiscal.setSelectedIndex(4);
                    if (DialogoNcmRejeitado.ehRejeicaoNcm(r.erros)) {          // 1.12.1: corrige o NCM aqui mesmo
                        DialogoNcmRejeitado.Acao a = DialogoNcmRejeitado.corrigir(TelaRecebimentoCheckout.this, r.erros, r.itensEnviados);
                        if (a == DialogoNcmRejeitado.Acao.GRAVADO_TRANSMITIR) { SwingUtilities.invokeLater(() -> emitirNfe()); return; }
                        if (a == DialogoNcmRejeitado.Acao.GRAVADO) {
                            txtLogErros.setText("NCM corrigido no cadastro do produto. Emita a NF-e de novo (mesmo número).\n\n" + txtLogErros.getText());
                            return;
                        }
                    }
                    JOptionPane.showMessageDialog(TelaRecebimentoCheckout.this,
                            "A NF-e não foi emitida.\nVeja o motivo na aba \"Aba Erros\".", "NF-e", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                idPedidoGerado = r.idPedido;
                avisarServicos(r);
                txtLogErros.setForeground(new Color(0, 128, 0));
                txtLogErros.setText("NF-e AUTORIZADA\nNúmero: " + r.numero + "\nChave: " + r.chave
                        + "\nProtocolo: " + r.protocolo + "\nPedido: " + r.idPedido);
                if (r.pdf != null) {
                    try {
                        abrirPdfNfe(r.pdf);
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(TelaRecebimentoCheckout.this,
                                "NF-e autorizada, mas não foi possível abrir o DANFE:\n" + r.pdf.getAbsolutePath());
                    }
                }
                email.EnvioEmail.oferecerEnvio(TelaRecebimentoCheckout.this, "Sucesso", "NF-e nº " + r.numero + " autorizada!",
                        documentoEmail(email.ConfigEmail.Tipo.NFE, String.valueOf(r.numero), r.pdf, r.chave, "nfe"));
                vendaFinalizadaComSucesso = true;
                dispose();
            }
        }.execute();
    }

    /** Documento para o botao de e-mail: PDF + XML; cliente identificado (nao balcao) traz o e-mail do cadastro. */
    private email.EnvioEmail.Documento documentoEmail(email.ConfigEmail.Tipo tipo, String numero, java.io.File pdf,
                                                      String chave, String sufixoXml) {
        boolean balcao = idCliente <= 1 || (nomeCliente != null && nomeCliente.toUpperCase().contains("CONSUMIDOR"));
        email.EnvioEmail.Documento d = email.EnvioEmail.documento(tipo, numero)
                .anexo(pdf)
                .anexo(chave == null ? null : email.EnvioEmail.xmlFiscal(chave, sufixoXml));
        if (!balcao) d.cliente(idCliente, nomeCliente, null);
        else {
            String[] cli = email.EnvioEmail.clientePorDocumento(cpfCnpjCliente);
            if (cli != null) d.cliente(cli[0], cli[1], cli[2]);
        }
        return d;
    }

    /** DANFE da NF-e (A4): IMPRESSAO_NFE=IMPRIMIR manda para a impressora padrao; senao abre o PDF. */
    private void abrirPdfNfe(java.io.File pdf) throws Exception {
        Desktop d = Desktop.getDesktop();
        if ("IMPRIMIR".equals(fiscal.ConfigFiscal.IMPRESSAO_NFE) && d.isSupported(Desktop.Action.PRINT)) {
            try { d.print(pdf); return; } catch (Exception ignorado) { /* abre */ }
        }
        d.open(pdf);
    }

    /** Valor recebido digitado na tela ("10,52" ou "1.234,56"). */
    private java.math.BigDecimal lerValorRecebido() {
        try {
            String t = txtValorRecebido.getText().trim().replace("R$", "").trim();
            if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
            return new java.math.BigDecimal(t);
        } catch (Exception e) {
            return java.math.BigDecimal.ZERO;
        }
    }

    private void cancelar() {
        if (emitindo) return; // nao fecha no meio da transmissao
        if (emissorNfe.temNumeroPendente()) {
            int op = JOptionPane.showConfirmDialog(this,
                    "A NF-e nº " + emissorNfe.getNumeroPendente() + " não foi autorizada.\n"
                            + "Se sair agora, esse número será reaproveitado na próxima NF-e.\n\nSair mesmo assim?",
                    "NF-e pendente", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        if (emissorNfce.temNumeroPendente()) {
            int op = JOptionPane.showConfirmDialog(this,
                    "A NFC-e nº " + emissorNfce.getNumeroPendente() + " foi rejeitada e não foi reenviada.\n"
                            + "Se sair agora, esse número será reaproveitado na próxima NFC-e.\n\nSair mesmo assim?",
                    "NFC-e pendente", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        if (pixRecebido) {
            int op = JOptionPane.showConfirmDialog(this,
                    "O PIX desta venda JÁ FOI RECEBIDO no banco (ID " + txidPix + ").\n\n"
                            + "Se sair agora a venda fica sem finalizar e o valor precisará ser devolvido\n"
                            + "ao cliente ou a venda refeita. Prefira escolher F11 (Só pedido).\n\n"
                            + "Sair mesmo assim?",
                    "PIX recebido", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            new pix.PixRepository().anotar(txidPix, "ATENCAO: CHECKOUT FECHADO SEM FINALIZAR A VENDA");
            System.err.println("[PIX] Checkout fechado com PIX recebido e venda NAO finalizada. txid=" + txidPix);
        }
        dispose();
    }

    /** txid do PIX recebido nesta venda ("" se não foi PIX ou se a baixa foi sem conta cadastrada). */
    public String getTxidPix() {
        return txidPix;
    }

    public boolean isPixRecebido() {
        return pixRecebido;
    }

    /**
     * Opcional: por padrão a tela usa o TERMINAL do emitente.properties.
     * Use este método só se o PDV grava em pre_vendas.IP_TERMINAL um valor diferente.
     */
    public void setIpTerminal(String ip) {
        this.ipTerminal = ip;
        if (!itensInformadosPeloPdv) carregarItensDoPedido();
    }

    /** ID gerado em pedidos_finalizados pela NFC-e (0 = nenhum). Se > 0, o PDV NÃO deve gravar o pedido de novo. */
    public int getIdPedidoGerado() {
        return idPedidoGerado;
    }

    public boolean isVendaFinalizadaComSucesso() {
        return vendaFinalizadaComSucesso;
    }

    public boolean isEhCrediario() {
        return ehCrediario;
    }

    public String getFormaPagamentoEscolhida() {
        return formaPagamentoEscolhida;
    }

    public int getIdCliente() {
        return idCliente;
    }

    public String getNomeCliente() {
        return nomeCliente;
    }

    /** 0 = NFC-e | 1 = NF-e | 2 = Pedido | 3 = Nenhum */
    public int getIndiceDocumento() {
        return cbDocumentoFiscal.getSelectedIndex();
    }

    /** "NFCE", "NFE", "PEDIDO" ou "NENHUM" */
    public String getDocumentoEscolhido() {
        switch (cbDocumentoFiscal.getSelectedIndex()) {
            case 0: return "NFCE";
            case 1: return "NFE";
            case 2: return "PEDIDO";
            default: return "NENHUM";
        }
    }

    /** CPF/CNPJ digitado para sair no documento (vazio = consumidor não identificado). */
    public String getCpfCnpjDocumento() {
        return txtCpfCnpjNfce.getText().replaceAll("[^0-9]", "");
    }

    /** Itens exibidos na tela (para usar na emissão da NFC-e / NF-e). */
    public TableModel getItensPedido() {
        return modeloItens;
    }

    // =========================================================================
    // DADOS COMPLETOS DO CLIENTE + ITENS DO PEDIDO
    // =========================================================================
    private JComponent criarPainelClienteEItens() {
        // ---- Cliente ----
        painelDadosCliente = new JPanel(new GridBagLayout());
        painelDadosCliente.setBackground(Color.WHITE);
        painelDadosCliente.setBorder(new EmptyBorder(8, 10, 8, 10));
        JPanel envolveCliente = new JPanel(new BorderLayout());
        envolveCliente.setBackground(Color.WHITE);
        envolveCliente.add(painelDadosCliente, BorderLayout.NORTH);
        JScrollPane scrollCliente = new JScrollPane(envolveCliente);
        scrollCliente.setBorder(BorderFactory.createTitledBorder("Dados do Cliente"));
        scrollCliente.getVerticalScrollBar().setUnitIncrement(14);

        // ---- Itens ----
        tabelaItens = new JTable(modeloItens);
        tabelaItens.setRowHeight(22);
        tabelaItens.setAutoCreateRowSorter(true);
        tabelaItens.setFillsViewportHeight(true);
        tabelaItens.getTableHeader().setReorderingAllowed(false);
        tabelaItens.setDefaultRenderer(Object.class, new RenderizadorItens());

        lblResumoItens = new JLabel(" ");
        lblResumoItens.setFont(new Font("SansSerif", Font.BOLD, 12));
        lblResumoItens.setBorder(new EmptyBorder(4, 4, 2, 4));

        JPanel painelItens = new JPanel(new BorderLayout());
        painelItens.setBorder(BorderFactory.createTitledBorder("Itens do Pedido"));
        painelItens.add(new JScrollPane(tabelaItens), BorderLayout.CENTER);
        painelItens.add(lblResumoItens, BorderLayout.SOUTH);

        JSplitPane lados = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, scrollCliente, painelItens);
        lados.setResizeWeight(0.38);
        lados.setDividerLocation(420);
        lados.setBorder(new EmptyBorder(5, 15, 0, 15));
        lados.setContinuousLayout(true);
        return lados;
    }

    /** Lê TODAS as colunas do cadastro do cliente e mostra as que estão preenchidas. */
    private void carregarDadosCompletosCliente() {
        if (painelDadosCliente == null) return;

        Map<String, String> dados = new LinkedHashMap<>();
        String erro = null;

        if (idCliente > 0) {
            try (Connection conn = obterConexao();
                 PreparedStatement stmt = conn.prepareStatement("SELECT * FROM cadastro WHERE id = ? LIMIT 1")) {
                stmt.setInt(1, idCliente);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        ResultSetMetaData md = rs.getMetaData();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            String coluna = md.getColumnLabel(i);
                            if (colunaOculta(coluna, md.getColumnType(i))) continue;
                            String valor = formatarValor(rs.getObject(i), coluna);
                            if (!valor.isEmpty()) dados.put(rotulo(coluna), valor);
                        }
                    }
                }
            } catch (Exception ex) {
                erro = ex.getMessage();
            }
        }

        // Sem cadastro encontrado: mostra pelo menos o que veio do PDV
        if (dados.isEmpty()) {
            dados.put("Código", String.valueOf(idCliente));
            dados.put("Nome", nomeCliente);
            dados.put("CPF/CNPJ", cpfCnpjCliente.isEmpty() ? "Não informado" : cpfCnpjCliente);
        }

        // Cliente sem CPF/CNPJ: mostra um campo NÃO obrigatório para digitar, se quiser
        boolean semDocumento = cpfCnpjCliente == null || cpfCnpjCliente.replaceAll("[^0-9]", "").isEmpty();
        dados.remove("CPF/CNPJ");

        painelDadosCliente.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(2, 2, 2, 8);
        int linha = 0;

        c.gridy = linha++;
        c.gridx = 0;
        JLabel lblDoc = new JLabel("CPF/CNPJ:");
        lblDoc.setFont(new Font("SansSerif", Font.BOLD, 12));
        lblDoc.setForeground(new Color(90, 100, 115));
        painelDadosCliente.add(lblDoc, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        if (semDocumento) {
            JPanel linhaDoc = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            linhaDoc.setOpaque(false);
            txtCpfCnpjOpcional.setText("");
            txtCpfCnpjOpcional.setToolTipText("Opcional. Em branco = consumidor não identificado.");
            linhaDoc.add(txtCpfCnpjOpcional);
            JLabel opc = new JLabel("  (opcional)");
            opc.setFont(new Font("SansSerif", Font.ITALIC, 11));
            opc.setForeground(new Color(120, 130, 145));
            linhaDoc.add(opc);
            painelDadosCliente.add(linhaDoc, c);
        } else {
            JLabel v = new JLabel(escaparHtml(cpfCnpjCliente));
            v.setFont(new Font("SansSerif", Font.PLAIN, 12));
            painelDadosCliente.add(v, c);
        }
        for (Map.Entry<String, String> d : dados.entrySet()) {
            c.gridy = linha++;
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            JLabel l = new JLabel(d.getKey() + ":");
            l.setFont(new Font("SansSerif", Font.BOLD, 12));
            l.setForeground(new Color(90, 100, 115));
            painelDadosCliente.add(l, c);

            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            JLabel v = new JLabel("<html>" + escaparHtml(d.getValue()) + "</html>");
            v.setFont(new Font("SansSerif", Font.PLAIN, 12));
            painelDadosCliente.add(v, c);
        }
        if (erro != null) {
            c.gridy = linha;
            c.gridx = 0;
            c.gridwidth = 2;
            JLabel e = new JLabel("<html><i>Não foi possível ler o cadastro completo: " + escaparHtml(erro) + "</i></html>");
            e.setForeground(Color.RED);
            painelDadosCliente.add(e, c);
        }
        painelDadosCliente.revalidate();
        painelDadosCliente.repaint();
    }

    /**
     * Alguns componentes do Swing "roubam" teclas de função antes da janela:
     * JSplitPane usa F6 e F8, JTable usa F8 etc. Por isso F6 (PIX) e F8 (Débito)
     * não funcionavam. Aqui essas teclas são liberadas em todos os componentes
     * da tela, para chegarem sempre aos atalhos do recebimento.
     */
    private static void liberarTeclasDeFuncao(Container raiz) {
        int[] teclas = {KeyEvent.VK_F1, KeyEvent.VK_F5, KeyEvent.VK_F6, KeyEvent.VK_F7, KeyEvent.VK_F8,
                KeyEvent.VK_F9, KeyEvent.VK_F10, KeyEvent.VK_F11, KeyEvent.VK_F12};
        if (raiz instanceof JComponent && !(raiz instanceof JRootPane)) {
            JComponent jc = (JComponent) raiz;
            for (int condicao : new int[]{JComponent.WHEN_FOCUSED, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT}) {
                InputMap im = jc.getInputMap(condicao);
                for (int t : teclas) im.put(KeyStroke.getKeyStroke(t, 0), "none");
            }
        }
        for (Component filho : raiz.getComponents()) {
            if (filho instanceof Container) liberarTeclasDeFuncao((Container) filho);
        }
    }

    /** Liga o campo opcional ao campo do cupom (chamado uma vez ao montar a tela). */
    private void configurarCampoCpfOpcional() {
        txtCpfCnpjOpcional.addActionListener(e -> sincronizarCpfOpcional());
        txtCpfCnpjOpcional.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!e.isTemporary()) SwingUtilities.invokeLater(() -> sincronizarCpfOpcional());
            }
        });
    }

    /** Leva o que foi digitado no campo opcional para o CPF/CNPJ do cupom e busca o cliente. */
    private void sincronizarCpfOpcional() {
        if (!txtCpfCnpjOpcional.isShowing()) return;
        String digitos = txtCpfCnpjOpcional.getText().replaceAll("[^0-9]", "");
        if (digitos.isEmpty()) return; // continua sem documento: tudo certo, é opcional
        if (digitos.equals(txtCpfCnpjNfce.getText().replaceAll("[^0-9]", ""))) return;

        txtCpfCnpjNfce.setText(digitos);
        if (digitos.length() == 11 || digitos.length() == 14) {
            buscarClientePorCpf(digitos);
        } else {
            this.cpfCnpjCliente = digitos;
            atualizarHeaderCliente();
            gerarEVisualizarJson();
        }
    }

    /** Confere os dígitos verificadores de CPF (11) ou CNPJ (14). */
    private static boolean cpfCnpjValido(String doc) {
        String d = doc == null ? "" : doc.replaceAll("[^0-9]", "");
        if (d.length() != 11 && d.length() != 14) return false;
        if (d.chars().distinct().count() == 1) return false;
        if (d.length() == 11) {
            for (int pos = 9; pos <= 10; pos++) {
                int soma = 0;
                for (int i = 0; i < pos; i++) soma += (d.charAt(i) - '0') * (pos + 1 - i);
                int dv = (soma * 10) % 11;
                if (dv == 10) dv = 0;
                if (dv != d.charAt(pos) - '0') return false;
            }
            return true;
        }
        for (int pos = 12; pos <= 13; pos++) {
            int soma = 0, peso = 2;
            for (int i = pos - 1; i >= 0; i--) {
                soma += (d.charAt(i) - '0') * peso;
                peso = peso == 9 ? 2 : peso + 1;
            }
            int resto = soma % 11;
            int dv = resto < 2 ? 0 : 11 - resto;
            if (dv != d.charAt(pos) - '0') return false;
        }
        return true;
    }

    /**
     * O PDV pode passar os itens que estão na tela dele (o modelo da JTable do carrinho).
     * Chame ANTES do setVisible(true). Se não for chamado, os itens são lidos da tabela pre_vendas.
     */
    public void setItensPedido(TableModel itensDoPdv) {
        if (itensDoPdv == null) return;
        modeloItens.setRowCount(0);
        modeloItens.setColumnCount(0);
        for (int c = 0; c < itensDoPdv.getColumnCount(); c++) {
            modeloItens.addColumn(itensDoPdv.getColumnName(c));
        }
        for (int r = 0; r < itensDoPdv.getRowCount(); r++) {
            Object[] linha = new Object[itensDoPdv.getColumnCount()];
            for (int c = 0; c < linha.length; c++) linha[c] = itensDoPdv.getValueAt(r, c);
            modeloItens.addRow(linha);
        }
        itensInformadosPeloPdv = true;
        atualizarResumoItens(null);
    }

    /** Lê os itens da pré-venda em aberto deste cliente (mesmo filtro usado ao finalizar). */
    private void carregarItensDoPedido() {
        if (itensInformadosPeloPdv) return;

        String ipFiltro = ipEfetivo();
        boolean filtraIp = ipFiltro != null;
        String sql = "SELECT * FROM pre_vendas WHERE COD_CLIENTE = ? AND TRIM(STATUS) IN ('EM_DIGITACAO', 'PENDENTE')"
                + (filtraIp ? " AND TRIM(IP_TERMINAL) = ?" : "");
        modeloItens.setRowCount(0);
        modeloItens.setColumnCount(0);

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, idClientePreVenda);
            if (filtraIp) stmt.setString(2, ipFiltro);
            try (ResultSet rs = stmt.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                java.util.List<Integer> colunasVisiveis = new java.util.ArrayList<>();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    String col = md.getColumnLabel(i);
                    if (col.equalsIgnoreCase("COD_CLIENTE") || col.equalsIgnoreCase("STATUS")
                            || col.equalsIgnoreCase("ID_PEDIDO")
                            || colunaOculta(col, md.getColumnType(i))) continue;
                    colunasVisiveis.add(i);
                    modeloItens.addColumn(rotulo(col));
                }
                while (rs.next()) {
                    Object[] linha = new Object[colunasVisiveis.size()];
                    for (int k = 0; k < linha.length; k++) linha[k] = rs.getObject(colunasVisiveis.get(k));
                    modeloItens.addRow(linha);
                }
            }
            atualizarResumoItens(null);
        } catch (Exception ex) {
            atualizarResumoItens("Não foi possível carregar os itens: " + ex.getMessage());
        }
    }

    private void atualizarResumoItens(String erro) {
        if (lblResumoItens == null) return;
        if (erro != null) {
            lblResumoItens.setForeground(Color.RED);
            lblResumoItens.setText(erro);
            return;
        }
        int linhas = modeloItens.getRowCount();

        // soma a coluna de quantidade, se existir (QTD, QUANT...)
        Double qtdTotal = null;
        for (int c = 0; c < modeloItens.getColumnCount(); c++) {
            String nome = modeloItens.getColumnName(c).toUpperCase().replace(" ", "");
            if (nome.startsWith("QTD") || nome.startsWith("QUANT")) {
                double soma = 0;
                for (int r = 0; r < linhas; r++) {
                    Object v = modeloItens.getValueAt(r, c);
                    try {
                        soma += (v instanceof Number) ? ((Number) v).doubleValue()
                                : Double.parseDouble(String.valueOf(v).replace(",", "."));
                    } catch (Exception ignored) { }
                }
                qtdTotal = soma;
                break;
            }
        }

        DecimalFormat df = new DecimalFormat("R$ #,##0.00");
        DecimalFormat dq = new DecimalFormat("#,##0.###");
        lblResumoItens.setForeground(new Color(30, 38, 50));
        lblResumoItens.setText(linhas == 0
                ? "Nenhum item encontrado para este pedido."
                : linhas + " item(ns)"
                  + (qtdTotal != null ? "   |   Quantidade total: " + dq.format(qtdTotal) : "")
                  + "   |   Total do pedido: " + df.format(valorTotalVenda));
    }

    /** Não mostra senhas, imagens e campos binários. */
    private static boolean colunaOculta(String coluna, int tipoSql) {
        String c = coluna.toLowerCase();
        if (c.contains("senha") || c.contains("password") || c.contains("foto") || c.contains("imagem")) return true;
        return tipoSql == Types.BLOB || tipoSql == Types.BINARY || tipoSql == Types.VARBINARY
                || tipoSql == Types.LONGVARBINARY;
    }

    /** Transforma o nome da coluna em um rótulo legível (cpf_cnpj -> CPF/CNPJ, data_nasc -> Data Nasc). */
    private static String rotulo(String coluna) {
        String c = coluna.toLowerCase();
        switch (c) {
            case "id": return "Código";
            case "cpf_cnpj": return "CPF/CNPJ";
            case "cpf": return "CPF";
            case "cnpj": return "CNPJ";
            case "rg": return "RG";
            case "ie": case "inscricao_estadual": return "Inscrição Estadual";
            case "rg_ie": return "RG/IE";
            case "cep": return "CEP";
            case "uf": return "UF";
            case "email": case "e_mail": return "E-mail";
            case "ibge": case "cod_ibge": case "codigo_ibge": return "Código IBGE";
            default:
                StringBuilder sb = new StringBuilder();
                for (String parte : c.split("[_\\s]+")) {
                    if (parte.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(Character.toUpperCase(parte.charAt(0))).append(parte.substring(1));
                }
                return sb.length() == 0 ? coluna : sb.toString();
        }
    }

    private static String formatarValor(Object v, String coluna) {
        if (v == null) return "";
        if (v instanceof java.sql.Timestamp) return new SimpleDateFormat("dd/MM/yyyy HH:mm").format((Date) v);
        if (v instanceof java.util.Date) return new SimpleDateFormat("dd/MM/yyyy").format((Date) v);
        if (v instanceof Boolean) return ((Boolean) v) ? "Sim" : "Não";
        if (v instanceof Number) {
            String c = coluna.toLowerCase();
            if (c.contains("valor") || c.contains("limite") || c.contains("saldo")
                    || c.contains("credito") || c.contains("debito") || c.contains("preco")) {
                return new DecimalFormat("R$ #,##0.00").format(((Number) v).doubleValue());
            }
            return String.valueOf(v);
        }
        return String.valueOf(v).trim();
    }

    private static String escaparHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Números alinhados à direita e com casas decimais; zebra nas linhas. */
    private static class RenderizadorItens extends DefaultTableCellRenderer {
        private final DecimalFormat numero = new DecimalFormat("#,##0.00#");

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            Object mostrar = v;
            if (v instanceof Number && !(v instanceof Integer) && !(v instanceof Long)) {
                mostrar = numero.format(((Number) v).doubleValue());
            } else if (v instanceof java.sql.Timestamp) {
                mostrar = new SimpleDateFormat("dd/MM/yyyy HH:mm").format((Date) v);
            }
            super.getTableCellRendererComponent(t, mostrar, sel, foco, r, c);
            setHorizontalAlignment(v instanceof Number ? SwingConstants.RIGHT : SwingConstants.LEFT);
            if (!sel) setBackground(r % 2 == 0 ? Color.WHITE : new Color(245, 248, 252));
            return this;
        }
    }

    /** 1.13.0: os servicos do pedido nao entram na NFC-e / NF-e; lembra de emitir a NFS-e. */
    private void avisarServicos(fiscal.EmissorNfceService.Resultado r) {
        if (r == null || r.valorServicos == null || r.valorServicos.signum() <= 0) return;
        final String v = String.format("R$ %,.2f", r.valorServicos);
        final int ped = r.idPedido;
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(TelaRecebimentoCheckout.this,
                "Os SERVIÇOS desta venda (" + v + ") não entraram na nota de produtos.\n\n"
                        + "Emita a NFS-e (nota de serviço) do pedido " + (ped > 0 ? String.valueOf(ped) : "") + " em:\n"
                        + "  - Pedidos Finalizados: duplo clique no pedido > NFS-e, ou\n"
                        + "  - Vendas > Consulta de Notas Fiscais > Emitir NFS-e de um pedido.",
                "NFS-e dos serviços", JOptionPane.INFORMATION_MESSAGE));
    }
}
