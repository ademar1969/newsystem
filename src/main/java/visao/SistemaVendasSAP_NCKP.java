package visao;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/*abrirPopupBuscaCliente*/
/*btnAlterarCli*/
/*btnRelatorios*/
/*JMenuBar CREDIARIO*/

/**
 * LocalizarTabelaClientes
 */


public class SistemaVendasSAP_NCKP extends JFrame {

    // Configurações do Banco de Dados Dinâmicas (Lidas do XML)
    // Preenchidos pelo util.Conexao (configuracao.xml na pasta do sistema; <servidor> ou <host>)
    public static String DB_URL = util.Conexao.getUrl();
    public static String DB_USER = util.Conexao.getUsuario();
    public static String DB_PASS = util.Conexao.getSenha();
    // Em SistemaVendasSAP.java

    public static String perfilAcessoLogado = "1"; // Ou int perfilAcessoLogado = 1;

    // Cores Padrão SAP (SAP Fiori / Classic Theme)
    public final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    public final Color SAP_BLUE_HEADER = new Color(30, 80, 130);
    public final Color SAP_BG_LIGHT = new Color(240, 243, 246);
    public final Color SAP_BTN_GREEN = new Color(40, 140, 60);
    public final Color SAP_BTN_RED = new Color(180, 40, 40);

    // Controle de Pisca-Pisca (Timer)
    public Timer timerPisca;
    public boolean piscaVisivel = true;

    // Liberação de desconto excedente: o operador seleciona um administrador da
    // tabela usuario e ele digita a própria senha (AutorizacaoAdmin). Sem senha fixa no código.
    /** Nome do administrador que autorizou a última liberação (para auditoria/log). */
    public String adminAutorizadorDesconto = null;

    // Variáveis da Sessão
    public String usuarioLogado = "ADMIN";

    // Componentes Gerais / Abas
    public JTabbedPane tabbedPane;

    // Componentes da Venda - Header
    public JTextField txtOperador;
    public JTextField txtCliNome, txtCliDoc, txtCliTel, txtCliEmail, txtCliEnd, txtCliComplemento, txtCliBairro, txtCliCep, txtCliCidadeUf, txtCliTipo, txtCliStatus;

    // Componentes da Ficha do Cliente (Acessíveis externamente)
    public JTextField txtBuscaCliente;
    public JTextField txtCpfCnpj, txtRgIe, txtNome, txtTelefone, txtEmail, txtEndereco, txtBairro, txtCidade, txtEstado, txtCep, txtComplemento;
    public JComboBox<String> cbTipoPessoa, cbStatusCliente;
    public JLabel lblStatusDoc;

    // Componentes de Produtos e Pedido
    public JTextField txtFiltroProd;
    public JTable gridProdutos;
    public DefaultTableModel tableModelProdutos;
    public JTable gridItensPedido;
    public DefaultTableModel tableModelItens;
    public JLabel lblTotalPedido;
    public double totalVenda = 0.00;

    // Base de Dados de Produtos em Memória
    public Object[][] baseProdutos;

    // Base de Dados Fictícia de Clientes (Fallback)
    public Object[][] baseClientes = {
            {"CLIENTE PADRÃO - CONSUMIDOR FINAL", "000.000.000-00", "(00) 0000-0000", "CONSUMIDOR@AGGM.COM", "BALCÃO DE VENDAS", "CENTRO", "SÃO PAULO", "SP", "01000-000", "", "Cliente", "Ativo"}
    };

    public SistemaVendasSAP_NCKP() {
        setTitle("Sistema de Vendas PDV - Interface AGGM SD [ESC: Ir p/ Busca | F1: Nova Venda | F2: Ficha Cliente | F3: Selecionar p/ Venda | F12: Finalizar]");
        setSize(1280, 768);
        setMinimumSize(new Dimension(1024, 700));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        carregarConfiguracoesXML();
        carregarProdutosDoBanco();

        add(criarPainelSuperior(), BorderLayout.NORTH);
        add(criarPainelCentral(), BorderLayout.CENTER);
        add(criarPainelInferior(), BorderLayout.SOUTH);

        configurarAtalhosTeclado();
        iniciarTimerPisca();
    }

    public void carregarConfiguracoesXML() {
        // Antes lia so a tag <host>: com <servidor> o host ficava vazio e o driver ia para localhost.
        util.Conexao.carregar();
        DB_URL = util.Conexao.getUrl();
        DB_USER = util.Conexao.getUsuario();
        DB_PASS = util.Conexao.getSenha();
        System.out.println("Banco: " + util.Conexao.descricao());
    }

    public String getTagValue(String tag, Element element) {
        try {
            return element.getElementsByTagName(tag).item(0).getTextContent().trim();
        } catch (Exception e) {
            return "";
        }
    }

    public void carregarProdutosDoBanco() {
        List<Object[]> lista = new ArrayList<>();
        String sql = "SELECT * FROM produtos";

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                String codigo = getValOrEmpty(rs, "controle", "id", "codigo", "codigo_produto");
                String ean = getValOrEmpty(rs, "codigo_barras", "ean", "ean13");
                String descricao = getValOrEmpty(rs, "descricao", "nome", "produto");
                double precoTabela = getDoubleOrZero(rs, "preco_venda", "preco", "valor");
                double precoMinimo = getDoubleOrZero(rs, "preco_custo", "preco_minimo");
                double estoque = getDoubleOrZero(rs, "saldo_estoque", "saldoestoque", "estoque", "quantidade", "qtd");

                if (precoMinimo == 0) {
                    precoMinimo = precoTabela * 0.90;
                }

                lista.add(new Object[]{
                        codigo,
                        ean,
                        descricao.toUpperCase(),
                        precoTabela,
                        precoMinimo,
                        estoque
                });
            }
        } catch (Exception e) {
            System.err.println("Erro ao carregar produtos do banco de dados: " + e.getMessage());
        }

        baseProdutos = lista.toArray(new Object[0][0]);
    }

    public String getValOrEmpty(ResultSet rs, String... colNames) {
        for (String col : colNames) {
            try {
                String val = rs.getString(col);
                if (val != null) return val;
            } catch (Exception ignored) {}
        }
        return "";
    }

    public double getDoubleOrZero(ResultSet rs, String... colNames) {
        for (String col : colNames) {
            try {
                return rs.getDouble(col);
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    public void iniciarTimerPisca() {
        timerPisca = new Timer(500, e -> {
            piscaVisivel = !piscaVisivel;
            if (gridItensPedido != null) {
                gridItensPedido.repaint();
            }
        });
        timerPisca.start();
    }

    @Override
    public void dispose() {
        if (timerPisca != null && timerPisca.isRunning()) {
            timerPisca.stop();
        }
        super.dispose();
    }

    public void configurarAtalhosTeclado() {
        JRootPane rootPane = this.getRootPane();

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "atalhoEscBuscaProduto");
        rootPane.getActionMap().put("atalhoEscBuscaProduto", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { focarPesquisaProduto(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), "atalhoF1NovaVenda");
        rootPane.getActionMap().put("atalhoF1NovaVenda", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarNovaVendaF1(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "atalhoF2FichaCliente");
        rootPane.getActionMap().put("atalhoF2FichaCliente", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarAberturaFichaF2(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), "atalhoF3SelecionarCliente");
        rootPane.getActionMap().put("atalhoF3SelecionarCliente", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarSelecionarClienteParaVenda(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0), "atalhoF12Finalizar");
        rootPane.getActionMap().put("atalhoF12Finalizar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { finalizarVenda(); }
        });
    }

    public void focarPesquisaProduto() {
        if (tabbedPane != null) tabbedPane.setSelectedIndex(0);
        if (txtFiltroProd != null) {
            txtFiltroProd.requestFocusInWindow();
            txtFiltroProd.selectAll();
        }
    }

    public void executarNovaVendaF1() {
        int qtdItens = tableModelItens != null ? tableModelItens.getRowCount() : 0;

        if (qtdItens > 0) {
            int opcao = JOptionPane.showConfirmDialog(
                    this,
                    "Existem itens digitados na venda atual.\nDeseja cancelar esta venda e iniciar uma NOVA VENDA?",
                    "Confirmação - Nova Venda (F1)",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );

            if (opcao != JOptionPane.YES_OPTION) return;

            tableModelItens.setRowCount(0);
            atualizarGridProdutos();
        }

        carregarClientePadrao();
        atualizarTotalVenda();
        focarPesquisaProduto();
    }

    public void executarAberturaFichaF2() {
        if (tabbedPane != null) {
            tabbedPane.setSelectedIndex(1);
            if (txtBuscaCliente != null) txtBuscaCliente.requestFocus();
        }
    }

    public void executarSelecionarClienteParaVenda() {
        if (cbStatusCliente != null && cbStatusCliente.getSelectedItem() != null &&
                "Inativo".equalsIgnoreCase(cbStatusCliente.getSelectedItem().toString())) {
            JOptionPane.showMessageDialog(this, "Não é possível selecionar cliente INATIVO!", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (txtNome != null && txtNome.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nenhum cliente carregado para selecionar para a venda!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        txtCliNome.setText(txtNome.getText().trim());
        txtCliDoc.setText(txtCpfCnpj.getText().trim());
        txtCliTel.setText(txtTelefone.getText().trim());
        txtCliEmail.setText(txtEmail.getText().trim());
        txtCliEnd.setText(txtEndereco.getText().trim());
        txtCliComplemento.setText(txtComplemento.getText().trim());
        txtCliBairro.setText(txtBairro.getText().trim());
        txtCliCep.setText(txtCep.getText().trim());
        txtCliCidadeUf.setText(txtCidade.getText().trim() + "/" + txtEstado.getText().trim());
        txtCliTipo.setText(cbTipoPessoa.getSelectedItem() != null ? cbTipoPessoa.getSelectedItem().toString() : "");
        txtCliStatus.setText(cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "");

        focarPesquisaProduto();
        JOptionPane.showMessageDialog(this, "Cliente selecionado com sucesso para a venda!");
    }

    public JTextField criarCampoSomenteLeitura(int colunas) {
        JTextField tf = new JTextField(colunas);
        tf.setEditable(false);
        tf.setBackground(new Color(245, 245, 245));
        tf.setFont(new Font("SansSerif", Font.PLAIN, 11));
        return tf;
    }

    public void validarEmTempoReal() {
        if (txtCpfCnpj == null || lblStatusDoc == null) return;
        String doc = txtCpfCnpj.getText().replaceAll("\\D", "");
        if (doc.length() == 11 || doc.length() == 14) {
            lblStatusDoc.setText("VÁLIDO");
            lblStatusDoc.setForeground(new Color(0, 130, 0));
        } else {
            lblStatusDoc.setText("Status Doc");
            lblStatusDoc.setForeground(Color.GRAY);
        }
    }

    public void carregarClientePadrao() {
        if (baseClientes.length > 0) {
            Object[] cli = baseClientes[0];
            if (txtCliNome != null) txtCliNome.setText(cli[0].toString());
            if (txtCliDoc != null) txtCliDoc.setText(cli[1].toString());
            if (txtCliTel != null) txtCliTel.setText(cli[2].toString());
            if (txtCliEmail != null) txtCliEmail.setText(cli[3].toString());
            if (txtCliEnd != null) txtCliEnd.setText(cli[4].toString());
            if (txtCliBairro != null) txtCliBairro.setText(cli[5].toString());
            if (txtCliCidadeUf != null) txtCliCidadeUf.setText(cli[6].toString() + "/" + cli[7].toString());
            if (txtCliCep != null) txtCliCep.setText(cli[8].toString());
            if (txtCliComplemento != null) txtCliComplemento.setText(cli[9].toString());
            if (txtCliTipo != null) txtCliTipo.setText(cli[10].toString());
            if (txtCliStatus != null) txtCliStatus.setText(cli[11].toString());
        }
    }

    public Border criarBordaTituloSAP(String titulo) {
        return BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER, 1),
                titulo,
                0, 0,
                new Font("SansSerif", Font.BOLD, 12),
                SAP_BLUE_DARK
        );
    }

    public void estilarBotao(JButton btn, Color bg) {
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFont(new Font("SansSerif", Font.BOLD, 11));
        btn.setFocusPainted(false);
    }

    public void estilarTabela(JTable table) {
        table.setRowHeight(22);
        table.setFont(new Font("SansSerif", Font.PLAIN, 11));
        JTableHeader header = table.getTableHeader();
        header.setBackground(SAP_BLUE_HEADER);
        header.setForeground(Color.WHITE);
        header.setFont(new Font("SansSerif", Font.BOLD, 11));
    }

    public JPanel criarPainelSuperior() {
        JPanel panelSuperior = new JPanel(new BorderLayout());
        panelSuperior.setBorder(criarBordaTituloSAP("Cabeçalho do Documento - AGGM SD"));
        panelSuperior.setBackground(SAP_BG_LIGHT);

        tabbedPane = new JTabbedPane();
        tabbedPane.setFont(new Font("SansSerif", Font.BOLD, 11));

        JPanel panelGerais = new JPanel(new GridBagLayout());
        panelGerais.setBackground(Color.WHITE);
        panelGerais.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        GridBagConstraints gbcGerais = new GridBagConstraints();
        gbcGerais.insets = new Insets(2, 4, 2, 4);
        gbcGerais.fill = GridBagConstraints.HORIZONTAL;

        txtOperador = new JTextField(usuarioLogado, 6);
        txtOperador.setEditable(false);
        txtOperador.setFont(new Font("SansSerif", Font.BOLD, 11));

        txtCliNome = criarCampoSomenteLeitura(14);
        txtCliDoc = criarCampoSomenteLeitura(11);
        txtCliTel = criarCampoSomenteLeitura(9);
        txtCliEmail = criarCampoSomenteLeitura(13);
        txtCliEnd = criarCampoSomenteLeitura(14);
        txtCliComplemento = criarCampoSomenteLeitura(8);
        txtCliBairro = criarCampoSomenteLeitura(9);
        txtCliCep = criarCampoSomenteLeitura(7);
        txtCliCidadeUf = criarCampoSomenteLeitura(9);
        txtCliTipo = criarCampoSomenteLeitura(8);
        txtCliStatus = criarCampoSomenteLeitura(6);

        JButton btnUsarPadrao = new JButton("Usar Consumidor Padrão");
        estilarBotao(btnUsarPadrao, SAP_BLUE_DARK);
        btnUsarPadrao.addActionListener(e -> carregarClientePadrao());

        gbcGerais.gridx = 0; gbcGerais.gridy = 0; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("Operador:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 0; panelGerais.add(txtOperador, gbcGerais);
        gbcGerais.gridx = 2; gbcGerais.gridy = 0; panelGerais.add(btnUsarPadrao, gbcGerais);
        gbcGerais.gridx = 3; gbcGerais.gridy = 0; panelGerais.add(new JLabel("Cliente:"), gbcGerais);
        gbcGerais.gridx = 4; gbcGerais.gridy = 0; gbcGerais.weightx = 0.3; panelGerais.add(txtCliNome, gbcGerais);
        gbcGerais.gridx = 5; gbcGerais.gridy = 0; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("CPF/CNPJ:"), gbcGerais);
        gbcGerais.gridx = 6; gbcGerais.gridy = 0; gbcGerais.weightx = 0.2; panelGerais.add(txtCliDoc, gbcGerais);

        gbcGerais.gridx = 0; gbcGerais.gridy = 1; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("Telefone:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 1; gbcGerais.gridwidth = 2; panelGerais.add(txtCliTel, gbcGerais);
        gbcGerais.gridwidth = 1;
        gbcGerais.gridx = 3; gbcGerais.gridy = 1; panelGerais.add(new JLabel("E-mail:"), gbcGerais);
        gbcGerais.gridx = 4; gbcGerais.gridy = 1; panelGerais.add(txtCliEmail, gbcGerais);
        gbcGerais.gridx = 5; gbcGerais.gridy = 1; panelGerais.add(new JLabel("End./Compl:"), gbcGerais);

        JPanel panelEndComp = new JPanel(new BorderLayout(2, 0));
        panelEndComp.setBackground(Color.WHITE);
        panelEndComp.add(txtCliEnd, BorderLayout.CENTER);
        panelEndComp.add(txtCliComplemento, BorderLayout.EAST);
        gbcGerais.gridx = 6; gbcGerais.gridy = 1; panelGerais.add(panelEndComp, gbcGerais);

        gbcGerais.gridx = 0; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Bairro:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 2; gbcGerais.gridwidth = 2; panelGerais.add(txtCliBairro, gbcGerais);
        gbcGerais.gridwidth = 1;
        gbcGerais.gridx = 3; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Cidade/CEP:"), gbcGerais);

        JPanel panelCepCid = new JPanel(new BorderLayout(2, 0));
        panelCepCid.setBackground(Color.WHITE);
        panelCepCid.add(txtCliCidadeUf, BorderLayout.CENTER);
        panelCepCid.add(txtCliCep, BorderLayout.EAST);
        gbcGerais.gridx = 4; gbcGerais.gridy = 2; panelGerais.add(panelCepCid, gbcGerais);

        gbcGerais.gridx = 5; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Tipo/Status:"), gbcGerais);
        JPanel panelTipoStatus = new JPanel(new BorderLayout(2, 0));
        panelTipoStatus.setBackground(Color.WHITE);
        panelTipoStatus.add(txtCliTipo, BorderLayout.CENTER);
        panelTipoStatus.add(txtCliStatus, BorderLayout.EAST);
        gbcGerais.gridx = 6; gbcGerais.gridy = 2; panelGerais.add(panelTipoStatus, gbcGerais);

        carregarClientePadrao();

        JPanel panelGeraisWrapper = new JPanel(new BorderLayout());
        panelGeraisWrapper.setBackground(Color.WHITE);
        panelGeraisWrapper.add(panelGerais, BorderLayout.NORTH);

        JPanel panelFichaContainer = new JPanel(new BorderLayout(2, 2));
        panelFichaContainer.setBackground(Color.WHITE);
        panelFichaContainer.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JPanel panelBuscaCliente = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        panelBuscaCliente.setBackground(Color.WHITE);
        txtBuscaCliente = new JTextField(15);
        JButton btnBuscarCliente = new JButton("Buscar (Popup)");
        JButton btnLimparBuscaCliente = new JButton("Limpar");
        estilarBotao(btnBuscarCliente, SAP_BLUE_DARK);
        estilarBotao(btnLimparBuscaCliente, Color.GRAY);

        panelBuscaCliente.add(new JLabel("Pesquisar Cliente:"));
        panelBuscaCliente.add(txtBuscaCliente);
        panelBuscaCliente.add(btnBuscarCliente);
        panelBuscaCliente.add(btnLimparBuscaCliente);

        btnBuscarCliente.addActionListener(e -> abrirPopupBuscaCliente());
        txtBuscaCliente.addActionListener(e -> abrirPopupBuscaCliente());
        btnLimparBuscaCliente.addActionListener(e -> txtBuscaCliente.setText(""));

        JPanel panelFichaCampos = new JPanel(new GridBagLayout());
        panelFichaCampos.setBackground(Color.WHITE);
        panelFichaCampos.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER), "Ficha do Cliente", 0, 0, new Font("SansSerif", Font.BOLD, 10), SAP_BLUE_DARK));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 4, 2, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtCpfCnpj = new JTextField(10);
        txtRgIe = new JTextField(10);
        txtNome = new JTextField(16);
        txtTelefone = new JTextField(9);
        txtEmail = new JTextField(14);
        txtEndereco = new JTextField(16);
        txtBairro = new JTextField(10);
        txtCidade = new JTextField(10);
        txtEstado = new JTextField(2);
        txtCep = new JTextField(7);
        txtComplemento = new JTextField(7);

        cbTipoPessoa = new JComboBox<>(new String[]{"Cliente", "Fornecedor", "Vendedor", "Transportadora"});
        cbStatusCliente = new JComboBox<>(new String[]{"Ativo", "Inativo"});

        lblStatusDoc = new JLabel("Status Doc");
        lblStatusDoc.setFont(new Font("SansSerif", Font.BOLD, 10));
        lblStatusDoc.setForeground(Color.GRAY);

        txtCpfCnpj.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { validarEmTempoReal(); }
            @Override public void removeUpdate(DocumentEvent e) { validarEmTempoReal(); }
            @Override public void changedUpdate(DocumentEvent e) { validarEmTempoReal(); }
        });

        JPanel panelDoc = new JPanel(new BorderLayout(3, 0));
        panelDoc.setBackground(Color.WHITE);
        panelDoc.add(txtCpfCnpj, BorderLayout.CENTER);
        panelDoc.add(lblStatusDoc, BorderLayout.EAST);

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("CNPJ/CPF:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 0.5; panelFichaCampos.add(panelDoc, gbc);
        gbc.gridx = 2; gbc.gridy = 0; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Nome:"), gbc);
        gbc.gridx = 3; gbc.gridy = 0; gbc.weightx = 0.5; panelFichaCampos.add(txtNome, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("RG/IE:"), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 0.5; panelFichaCampos.add(txtRgIe, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Telefone:"), gbc);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 0.5; panelFichaCampos.add(txtTelefone, gbc);
        gbc.gridx = 2; gbc.gridy = 2; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("E-mail:"), gbc);
        gbc.gridx = 3; gbc.gridy = 2; gbc.weightx = 0.5; panelFichaCampos.add(txtEmail, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Endereço:"), gbc);
        gbc.gridx = 1; gbc.gridy = 3; gbc.weightx = 0.5; panelFichaCampos.add(txtEndereco, gbc);
        gbc.gridx = 2; gbc.gridy = 3; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Bairro:"), gbc);
        gbc.gridx = 3; gbc.gridy = 3; gbc.weightx = 0.5; panelFichaCampos.add(txtBairro, gbc);

        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Cidade/UF:"), gbc);
        JPanel panelCidUf = new JPanel(new BorderLayout(2, 0));
        panelCidUf.setBackground(Color.WHITE);
        panelCidUf.add(txtCidade, BorderLayout.CENTER);
        panelCidUf.add(txtEstado, BorderLayout.EAST);
        txtEstado.setPreferredSize(new Dimension(30, 20));
        gbc.gridx = 1; gbc.gridy = 4; gbc.weightx = 0.5; panelFichaCampos.add(panelCidUf, gbc);

        gbc.gridx = 2; gbc.gridy = 4; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("CEP/Compl:"), gbc);
        JPanel panelCepComp = new JPanel(new BorderLayout(2, 0));
        panelCepComp.setBackground(Color.WHITE);
        panelCepComp.add(txtCep, BorderLayout.WEST);
        panelCepComp.add(txtComplemento, BorderLayout.CENTER);
        txtCep.setPreferredSize(new Dimension(75, 20));
        gbc.gridx = 3; gbc.gridy = 4; gbc.weightx = 0.5; panelFichaCampos.add(panelCepComp, gbc);

        gbc.gridx = 0; gbc.gridy = 5; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Tipo:"), gbc);
        gbc.gridx = 1; gbc.gridy = 5; gbc.weightx = 0.5; panelFichaCampos.add(cbTipoPessoa, gbc);
        gbc.gridx = 2; gbc.gridy = 5; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Status:"), gbc);
        gbc.gridx = 3; gbc.gridy = 5; gbc.weightx = 0.5; panelFichaCampos.add(cbStatusCliente, gbc);

        JPanel panelBotoesCliente = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        panelBotoesCliente.setBackground(Color.WHITE);

        JButton btnSelecionarCli = new JButton("Selecionar p/ Venda (F3)");
        JButton btnNovoCli = new JButton("Novo");
        JButton btnIncluirCli = new JButton("Incluir");
        JButton btnAlterarCli = new JButton("Alterar");
        JButton btnInativarCli = new JButton("Inativar");

        estilarBotao(btnSelecionarCli, SAP_BLUE_HEADER);
        estilarBotao(btnNovoCli, new Color(70, 130, 180));
        estilarBotao(btnIncluirCli, SAP_BTN_GREEN);
        estilarBotao(btnAlterarCli, SAP_BLUE_DARK);
        estilarBotao(btnInativarCli, SAP_BTN_RED);

        // AÇÃO DO BOTÃO INCLUIR
        btnIncluirCli.addActionListener(e -> {
            String nome = txtNome.getText().trim();
            String endereco = txtEndereco.getText().trim();
            String cpfCnpj = txtCpfCnpj.getText().trim();

            if (nome.isEmpty()) {
                JOptionPane.showMessageDialog(this, "O campo Nome é obrigatório!", "Aviso", JOptionPane.WARNING_MESSAGE);
                txtNome.requestFocus();
                return;
            }

            String rgIe = txtRgIe.getText().trim();

            String sql = "INSERT INTO cadastro (nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle, filial) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                conn.setAutoCommit(true);

                stmt.setString(1, nome);
                stmt.setString(2, cpfCnpj);
                stmt.setString(3, rgIe);
                stmt.setString(4, txtTelefone.getText().trim());
                stmt.setString(5, txtEmail.getText().trim());
                stmt.setString(6, endereco);
                stmt.setString(7, txtBairro.getText().trim());
                stmt.setString(8, txtCidade.getText().trim());
                stmt.setString(9, txtEstado.getText().trim());
                stmt.setString(10, txtCep.getText().trim());
                stmt.setString(11, txtComplemento.getText().trim());

                String status = cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "Ativo";
                stmt.setString(12, status);
                stmt.setString(13, "000701");

                int linhasAfetadas = stmt.executeUpdate();

                if (linhasAfetadas > 0) {
                    JOptionPane.showMessageDialog(this, "Cliente '" + nome + "' gravado com sucesso na tabela cadastro!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                    btnNovoCli.doClick();
                } else {
                    JOptionPane.showMessageDialog(this, "O comando foi executado, mas nenhuma linha foi inserida no banco.", "Aviso", JOptionPane.WARNING_MESSAGE);
                }

            } catch (SQLException ex) {
                ex.printStackTrace();
                JOptionPane.showMessageDialog(this, "Erro SQL ao gravar cliente:\n" + ex.getMessage(), "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
            }
        });

        // AÇÃO DO BOTÃO ALTERAR IMPLEMENTADA
        // AÇÃO DO BOTÃO ALTERAR (CORRIGIDA E COMPATÍVEL COM O BANCO)
        // AÇÃO DO BOTÃO ALTERAR (CORRIGIDA - GRAVANDO CNPJ/CPF)
        btnAlterarCli.addActionListener(e -> {
            String nome = txtNome.getText().trim();
            String cpfCnpj = txtCpfCnpj.getText().trim();

            if (nome.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Selecione um cliente ou preencha o Nome para alterar!", "Aviso", JOptionPane.WARNING_MESSAGE);
                txtNome.requestFocus();
                return;
            }

            int resposta = JOptionPane.showConfirmDialog(this,
                    "Deseja realmente salvar as alterações para o cliente '" + nome + "'?",
                    "Confirmar Alteração",
                    JOptionPane.YES_NO_OPTION);

            if (resposta != JOptionPane.YES_OPTION) return;

            String rgIe = txtRgIe.getText().trim();

            // Incluído 'cpf_cnpj = ?' e 'rg_ie = ?' na cláusula SET para gravar a alteração do documento
            String sql = "UPDATE cadastro SET cpf_cnpj = ?, rg_ie = ?, nome = ?, telefone = ?, email = ?, endereco = ?, " +
                    "bairro = ?, cidade = ?, estado = ?, cep = ?, complemento = ?, controle = ? " +
                    "WHERE (cpf_cnpj = ? AND cpf_cnpj <> '') OR nome = ?";

            try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, cpfCnpj); // Grava o novo CPF/CNPJ digitado
                stmt.setString(2, rgIe);
                stmt.setString(3, nome);
                stmt.setString(4, txtTelefone.getText().trim());
                stmt.setString(5, txtEmail.getText().trim());
                stmt.setString(6, txtEndereco.getText().trim());
                stmt.setString(7, txtBairro.getText().trim());
                stmt.setString(8, txtCidade.getText().trim());
                stmt.setString(9, txtEstado.getText().trim());
                stmt.setString(10, txtCep.getText().trim());
                stmt.setString(11, txtComplemento.getText().trim());

                String status = cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "Ativo";
                stmt.setString(12, status);

                // Condições de busca no WHERE
                stmt.setString(13, cpfCnpj);
                stmt.setString(14, nome);

                int rows = stmt.executeUpdate();
                if (rows > 0) {
                    JOptionPane.showMessageDialog(this, "Cliente '" + nome + "' e CNPJ/CPF atualizados com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this, "Nenhum registro localizado para alterar com o CPF/CNPJ ou Nome informado.", "Aviso", JOptionPane.WARNING_MESSAGE);
                }

            } catch (SQLException ex) {
                ex.printStackTrace();
                JOptionPane.showMessageDialog(this, "Erro SQL ao alterar dados:\n" + ex.getMessage(), "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
            }
        });

        btnNovoCli.addActionListener(e -> {
            txtCpfCnpj.setText(""); txtRgIe.setText(""); txtNome.setText(""); txtTelefone.setText("");
            txtEmail.setText(""); txtEndereco.setText(""); txtBairro.setText("");
            txtCidade.setText(""); txtEstado.setText(""); txtCep.setText("");
            txtComplemento.setText(""); cbTipoPessoa.setSelectedIndex(0);
            cbStatusCliente.setSelectedIndex(0); lblStatusDoc.setText("Status Doc");
            lblStatusDoc.setForeground(Color.GRAY); txtCpfCnpj.requestFocus();
        });

        btnSelecionarCli.addActionListener(e -> executarSelecionarClienteParaVenda());

        panelBotoesCliente.add(btnSelecionarCli);
        panelBotoesCliente.add(btnNovoCli);
        panelBotoesCliente.add(btnIncluirCli);
        panelBotoesCliente.add(btnAlterarCli);
        panelBotoesCliente.add(btnInativarCli);

        JScrollPane scrollFichaCampos = new JScrollPane(panelFichaCampos);
        scrollFichaCampos.setBorder(null);

        panelFichaContainer.add(panelBuscaCliente, BorderLayout.NORTH);
        panelFichaContainer.add(scrollFichaCampos, BorderLayout.CENTER);
        panelFichaContainer.add(panelBotoesCliente, BorderLayout.SOUTH);

        tabbedPane.addTab("Dados da Venda", panelGeraisWrapper);
        tabbedPane.addTab("Ficha / Cadastro de Cliente", panelFichaContainer);
        tabbedPane.setPreferredSize(new Dimension(800, 230));

        panelSuperior.add(tabbedPane, BorderLayout.CENTER);
        return panelSuperior;
    }

    public void abrirPopupBuscaCliente() {
        JDialog popup = new JDialog(this, "Consulta de Clientes - Seleção", true);
        popup.setSize(850, 480); // Largura expandida para evitar cortes de texto
        popup.setLocationRelativeTo(this);
        popup.setLayout(new BorderLayout(5, 5));

        String[] colunasGridCli = {"ID", "Razão Social / Nome", "CPF / CNPJ", "Telefone", "Cidade/UF"};
        DefaultTableModel modelPopup = new DefaultTableModel(colunasGridCli, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };

        JTable tablePopup = new JTable(modelPopup);
        estilarTabela(tablePopup);

        // --- MELHORIAS DE VISUAL E LARGURA DE COLUNAS ---
        tablePopup.setShowGrid(true);
        tablePopup.setGridColor(new Color(220, 220, 220));
        tablePopup.setSelectionBackground(SAP_BLUE_HEADER);
        tablePopup.setSelectionForeground(Color.WHITE);

        // Ajuste fino das larguras para eliminar o corte de texto (ex: "CONDOMINIO...")
        tablePopup.getColumnModel().getColumn(0).setPreferredWidth(60);   // ID
        tablePopup.getColumnModel().getColumn(1).setPreferredWidth(350);  // Razão Social / Nome
        tablePopup.getColumnModel().getColumn(2).setPreferredWidth(140);  // CPF / CNPJ
        tablePopup.getColumnModel().getColumn(3).setPreferredWidth(120);  // Telefone
        tablePopup.getColumnModel().getColumn(4).setPreferredWidth(130);  // Cidade/UF

        String termo = txtBuscaCliente.getText().trim();

        String sql = "SELECT * FROM cadastro " +
                "WHERE (nome LIKE ? OR cpf_cnpj LIKE ? OR id = ?) " +
                "ORDER BY nome ASC";

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            String busca = "%" + termo + "%";
            stmt.setString(1, busca);
            stmt.setString(2, busca);

            int idBusca = 0;
            try {
                idBusca = Integer.parseInt(termo);
            } catch (NumberFormatException ignored) {}

            stmt.setInt(3, idBusca);

            ResultSet rs = stmt.executeQuery();
            modelPopup.setRowCount(0);

            while (rs.next()) {
                modelPopup.addRow(new Object[]{
                        rs.getInt("id"),
                        getValOrEmpty(rs, "nome"),
                        getValOrEmpty(rs, "cpf_cnpj"),
                        getValOrEmpty(rs, "telefone"),
                        getValOrEmpty(rs, "cidade") + "/" + getValOrEmpty(rs, "estado")
                });
            }

        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao buscar clientes: " + e.getMessage(), "Erro SQL", JOptionPane.ERROR_MESSAGE);
        }

        // --- AÇÃO DE CONFIRMAÇÃO E CARREGAMENTO ---
        Runnable carregarClienteSelecionado = () -> {
            int viewRow = tablePopup.getSelectedRow();

            if (viewRow != -1) {
                int modelRow = tablePopup.convertRowIndexToModel(viewRow);
                int idSel = Integer.parseInt(modelPopup.getValueAt(modelRow, 0).toString());

                String sqlDet = "SELECT * FROM cadastro WHERE id = ?";

                try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
                     PreparedStatement stmtDet = conn.prepareStatement(sqlDet)) {

                    stmtDet.setInt(1, idSel);
                    ResultSet rs = stmtDet.executeQuery();

                    if (rs.next()) {
                        txtNome.setText(getValOrEmpty(rs, "nome"));
                        txtCpfCnpj.setText(getValOrEmpty(rs, "cpf_cnpj"));
                        txtRgIe.setText(getValOrEmpty(rs, "rg_ie"));
                        txtTelefone.setText(getValOrEmpty(rs, "telefone"));
                        txtEmail.setText(getValOrEmpty(rs, "email"));
                        txtEndereco.setText(getValOrEmpty(rs, "endereco"));
                        txtBairro.setText(getValOrEmpty(rs, "bairro"));
                        txtCidade.setText(getValOrEmpty(rs, "cidade"));
                        txtEstado.setText(getValOrEmpty(rs, "estado"));
                        txtCep.setText(getValOrEmpty(rs, "cep"));
                        txtComplemento.setText(getValOrEmpty(rs, "complemento"));

                        String status = getValOrEmpty(rs, "controle");
                        if ("Inativo".equalsIgnoreCase(status)) {
                            cbStatusCliente.setSelectedItem("Inativo");
                        } else {
                            cbStatusCliente.setSelectedItem("Ativo");
                        }
                    }
                } catch (Exception ex) {
                    ex.printStackTrace();
                }

                popup.dispose();
            }
        };

        // --- EVENTOS DE TECLADO E RATO (ENTER / DUPLO CLIQUE) ---
        tablePopup.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) carregarClienteSelecionado.run();
            }
        });

        tablePopup.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    e.consume(); // Impede a quebra/avanço padrão da tabela
                    carregarClienteSelecionado.run();
                }
            }
        });

        // --- EVENTO NO CAMPO DE BUSCA SUPERIOR (ENTER VAI PARA A GRID) ---
        txtBuscaCliente.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (tablePopup.getRowCount() > 0) {
                        tablePopup.requestFocusInWindow();
                        tablePopup.setRowSelectionInterval(0, 0);
                    }
                }
            }
        });

        JButton btnConfirmar = new JButton("Confirmar Seleção (Enter / Duplo Clique)");
        estilarBotao(btnConfirmar, SAP_BLUE_HEADER);
        btnConfirmar.addActionListener(e -> carregarClienteSelecionado.run());

        popup.add(new JScrollPane(tablePopup), BorderLayout.CENTER);
        popup.add(btnConfirmar, BorderLayout.SOUTH);

        // --- POSICIONA E SELECIONA A PRIMEIRA LINHA AO ABRIR ---
        if (tablePopup.getRowCount() > 0) {
            tablePopup.setRowSelectionInterval(0, 0);
            SwingUtilities.invokeLater(() -> tablePopup.requestFocusInWindow());
        }

        popup.setVisible(true);
    }

    public JPanel criarPainelCentral() {
        JPanel panelCentral = new JPanel(new GridLayout(2, 1, 5, 5));
        panelCentral.setBackground(SAP_BG_LIGHT);

        JPanel panelBuscaProd = new JPanel(new BorderLayout(5, 5));
        panelBuscaProd.setBorder(criarBordaTituloSAP("Consulta de Materiais / Estoque"));
        panelBuscaProd.setBackground(Color.WHITE);

        JPanel panelFiltro = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        panelFiltro.setBackground(Color.WHITE);

        txtFiltroProd = new JTextField(25);
        JButton btnPesquisar = new JButton("Pesquisar / Filtrar");
        JButton btnLimparFiltro = new JButton("Limpar Filtro");

        estilarBotao(btnPesquisar, SAP_BLUE_DARK);
        estilarBotao(btnLimparFiltro, Color.GRAY);

        panelFiltro.add(new JLabel("Pesquisar Produto (Código, EAN13 ou Descrição):"));
        panelFiltro.add(txtFiltroProd);
        panelFiltro.add(btnPesquisar);
        panelFiltro.add(btnLimparFiltro);

        String[] colunasProdutos = {"Código", "EAN-13", "Descrição do Material", "Preço Tabela (R$)", "Preço Mínimo (R$)", "Qtd Estoque"};
        tableModelProdutos = new DefaultTableModel(colunasProdutos, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };

        gridProdutos = new JTable(tableModelProdutos);
        gridProdutos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        estilarTabela(gridProdutos);
        atualizarGridProdutos();

        txtFiltroProd.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filtrarGridProdutos(); }
            @Override public void removeUpdate(DocumentEvent e) { filtrarGridProdutos(); }
            @Override public void changedUpdate(DocumentEvent e) { filtrarGridProdutos(); }
        });

        txtFiltroProd.addActionListener(e -> focarPrimeiroItemGridProdutos());
        btnPesquisar.addActionListener(e -> focarPrimeiroItemGridProdutos());

        btnLimparFiltro.addActionListener(e -> {
            txtFiltroProd.setText("");
            atualizarGridProdutos();
        });

        gridProdutos.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 || e.getClickCount() == 1) {
                    abrirFichaDoMaterialSelecionado();
                }
            }
        });

        gridProdutos.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    e.consume();
                    abrirFichaDoMaterialSelecionado();
                }
            }
        });

        panelBuscaProd.add(panelFiltro, BorderLayout.NORTH);
        panelBuscaProd.add(new JScrollPane(gridProdutos), BorderLayout.CENTER);

        JPanel panelItens = new JPanel(new BorderLayout(5, 5));
        panelItens.setBorder(criarBordaTituloSAP("Itens do Pedido de Venda"));
        panelItens.setBackground(Color.WHITE);

        String[] colunasItens = {"Item", "Código", "Descrição do Material", "Qtd", "Preço Tab.", "Preço Praticado", "Subtotal (R$)"};
        tableModelItens = new DefaultTableModel(colunasItens, 0) {
            @Override public boolean isCellEditable(int row, int column) { return column == 3 || column == 5; }
        };

        gridItensPedido = new JTable(tableModelItens);
        estilarTabela(gridItensPedido);

        gridItensPedido.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        gridItensPedido.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "confirmarEdicaoEnter");

        gridItensPedido.getActionMap().put("confirmarEdicaoEnter", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (gridItensPedido.isEditing()) {
                    gridItensPedido.getCellEditor().stopCellEditing();
                }
            }
        });

        tableModelItens.addTableModelListener(e -> {
            if (e.getType() == javax.swing.event.TableModelEvent.UPDATE) {
                int row = e.getFirstRow();
                int col = e.getColumn();
                if (col == 3 || col == 5) {
                    SwingUtilities.invokeLater(() -> recalculaLinhaItem(row, col));
                }
            }
        });

        panelItens.add(new JScrollPane(gridItensPedido), BorderLayout.CENTER);

        panelCentral.add(panelBuscaProd);
        panelCentral.add(panelItens);

        return panelCentral;
    }

    public void atualizarGridProdutos() {
        if (tableModelProdutos == null) return;
        tableModelProdutos.setRowCount(0);
        for (Object[] prod : baseProdutos) {
            tableModelProdutos.addRow(new Object[]{
                    prod[0],
                    prod[1],
                    prod[2],
                    String.format("%.2f", (Double) prod[3]),
                    String.format("%.2f", (Double) prod[4]),
                    prod[5]
            });
        }
    }

    public void filtrarGridProdutos() {
        if (tableModelProdutos == null || baseProdutos == null) return;
        String termo = txtFiltroProd.getText().trim().toLowerCase();
        tableModelProdutos.setRowCount(0);

        if (termo.isEmpty()) {
            for (Object[] prod : baseProdutos) {
                tableModelProdutos.addRow(new Object[]{
                        prod[0],
                        prod[1],
                        prod[2],
                        String.format("%.2f", (Double) prod[3]),
                        String.format("%.2f", (Double) prod[4]),
                        prod[5]
                });
            }
            return;
        }

        String[] termosBusca = termo.split("\\s+");

        for (Object[] prod : baseProdutos) {
            String codigo = prod[0] != null ? prod[0].toString().toLowerCase() : "";
            String ean = prod[1] != null ? prod[1].toString().toLowerCase() : "";
            String desc = prod[2] != null ? prod[2].toString().toLowerCase() : "";

            String textoCompleto = codigo + " " + ean + " " + desc;

            boolean atendeTodosOsTermos = true;
            for (String t : termosBusca) {
                if (!textoCompleto.contains(t)) {
                    atendeTodosOsTermos = false;
                    break;
                }
            }

            if (atendeTodosOsTermos) {
                tableModelProdutos.addRow(new Object[]{
                        prod[0],
                        prod[1],
                        prod[2],
                        String.format("%.2f", (Double) prod[3]),
                        String.format("%.2f", (Double) prod[4]),
                        prod[5]
                });
            }
        }
    }

    public void focarPrimeiroItemGridProdutos() {
        if (gridProdutos.getRowCount() > 0) {
            gridProdutos.setRowSelectionInterval(0, 0);
            gridProdutos.requestFocus();
        } else {
            JOptionPane.showMessageDialog(this, "Nenhum produto encontrado.", "Aviso", JOptionPane.WARNING_MESSAGE);
        }
    }

    public void abrirFichaDoMaterialSelecionado() {
        int selRow = gridProdutos.getSelectedRow();
        if (selRow != -1) {
            String codGrid = gridProdutos.getValueAt(selRow, 0).toString();
            for (Object[] prod : baseProdutos) {
                if (prod[0].toString().equals(codGrid)) {
                    exibirFichaEInserirItem(prod);
                    break;
                }
            }
        }
    }

    public double converterQuantidade(String valStr) {
        try {
            return Double.parseDouble(valStr.replace(",", "."));
        } catch (Exception e) {
            return 1.0;
        }
    }

    public void recalculaLinhaItem(int row, int colAlterada) {
        if (row < 0 || row >= tableModelItens.getRowCount()) return;

        String codProd = tableModelItens.getValueAt(row, 1).toString();
        Object[] prodOriginal = null;
        for (Object[] p : baseProdutos) {
            if (p[0].toString().equals(codProd)) {
                prodOriginal = p;
                break;
            }
        }

        if (prodOriginal == null) return;

        double precoTab = (Double) prodOriginal[3];
        double qtd = converterQuantidade(tableModelItens.getValueAt(row, 3).toString());
        double precoPraticado;

        try {
            precoPraticado = Double.parseDouble(tableModelItens.getValueAt(row, 5).toString().replace(",", "."));
        } catch (Exception e) {
            precoPraticado = precoTab;
        }

        double subtotal = qtd * precoPraticado;
        tableModelItens.setValueAt(String.format("%.2f", subtotal), row, 6);
        atualizarTotalVenda();
    }

    public void atualizarTotalVenda() {
        totalVenda = 0.0;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            try {
                totalVenda += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));
            } catch (Exception ignored) {}
        }
        if (lblTotalPedido != null) {
            lblTotalPedido.setText(String.format("TOTAL DO PEDIDO: R$ %.2f", totalVenda));
        }
    }

    public JPanel criarPainelInferior() {
        JPanel panelInferior = new JPanel(new BorderLayout(5, 5));
        panelInferior.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        lblTotalPedido = new JLabel(String.format("TOTAL DO PEDIDO: R$ %.2f", totalVenda));
        lblTotalPedido.setFont(new Font("SansSerif", Font.BOLD, 18));
        lblTotalPedido.setForeground(SAP_BLUE_DARK);

        JPanel panelBotoesAcao = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 5));
        JButton btnFinalizar = new JButton("Finalizar Venda (F12)");
        JButton btnRemoverItem = new JButton("Remover Item");

        estilarBotao(btnFinalizar, SAP_BTN_GREEN);
        estilarBotao(btnRemoverItem, SAP_BTN_RED);

        btnFinalizar.addActionListener(e -> finalizarVenda());
        btnRemoverItem.addActionListener(e -> removerItemSelecionado());

        panelBotoesAcao.add(btnRemoverItem);
        panelBotoesAcao.add(btnFinalizar);

        panelInferior.add(lblTotalPedido, BorderLayout.WEST);
        panelInferior.add(panelBotoesAcao, BorderLayout.EAST);

        return panelInferior;
    }

    public void removerItemSelecionado() {
        int selRow = gridItensPedido.getSelectedRow();
        if (selRow != -1) {
            String codProd = tableModelItens.getValueAt(selRow, 1).toString();
            double qtd = converterQuantidade(tableModelItens.getValueAt(selRow, 3).toString());

            for (Object[] prod : baseProdutos) {
                if (prod[0].toString().equals(codProd)) {
                    double est = Double.parseDouble(prod[5].toString());
                    prod[5] = est + qtd;
                    break;
                }
            }

            tableModelItens.removeRow(selRow);
            atualizarGridProdutos();
            atualizarTotalVenda();
        } else {
            JOptionPane.showMessageDialog(this, "Selecione um item da lista para remover.", "Aviso", JOptionPane.WARNING_MESSAGE);
        }
    }

    public void finalizarVenda() {
        if (tableModelItens.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Não há itens no pedido para finalizar a venda!", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        boolean precisaSenhaAdmin = false;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            String codProd = tableModelItens.getValueAt(i, 1).toString();
            double precoPraticado = Double.parseDouble(tableModelItens.getValueAt(i, 5).toString().replace(",", "."));

            for (Object[] prod : baseProdutos) {
                if (prod[0].toString().equals(codProd)) {
                    double precoMinimo = (Double) prod[4];
                    if (precoPraticado < precoMinimo) {
                        precisaSenhaAdmin = true;
                        break;
                    }
                }
            }
            if (precisaSenhaAdmin) break;
        }

        if (precisaSenhaAdmin) {
            String admin = AutorizacaoAdmin.solicitar(this, "Venda abaixo da tabela",
                    "Existem itens com valores abaixo do preço da tabela/mínimo!");
            if (admin == null) {
                JOptionPane.showMessageDialog(this, "Venda não autorizada. Não foi possível finalizar a venda.", "Acesso Negado", JOptionPane.ERROR_MESSAGE);
                return;
            }
            adminAutorizadorDesconto = admin;
        }

        JOptionPane.showMessageDialog(this,
                String.format("Venda realizada com sucesso!\nCliente: %s\nTotal: R$ %.2f", txtCliNome.getText(), totalVenda),
                "Sucesso",
                JOptionPane.INFORMATION_MESSAGE);

        tableModelItens.setRowCount(0);
        atualizarTotalVenda();
        focarPesquisaProduto();
    }

    public void exibirFichaEInserirItem(Object[] prod) {
        double precoTabela = (Double) prod[3];
        double precoMinimo = (Double) prod[4];
        double estoqueAtual = Double.parseDouble(prod[5].toString());

        JPanel panelFicha = new JPanel(new GridLayout(6, 2, 5, 5));
        panelFicha.add(new JLabel("Código:"));
        panelFicha.add(new JLabel(prod[0].toString()));

        panelFicha.add(new JLabel("Descrição:"));
        panelFicha.add(new JLabel(prod[2].toString()));

        panelFicha.add(new JLabel("Estoque Atual:"));
        panelFicha.add(new JLabel(String.valueOf(estoqueAtual)));

        panelFicha.add(new JLabel("Preço Tabela (R$):"));
        panelFicha.add(new JLabel(String.format("%.2f", precoTabela)));

        panelFicha.add(new JLabel("Quantidade desejada:"));
        JTextField txtQtdInput = new JTextField("1");
        panelFicha.add(txtQtdInput);

        panelFicha.add(new JLabel("Valor de Venda (R$):"));
        JTextField txtValorVendaInput = new JTextField(String.format("%.2f", precoTabela));
        panelFicha.add(txtValorVendaInput);

        SwingUtilities.invokeLater(txtQtdInput::requestFocusInWindow);
        txtQtdInput.selectAll();

        int res = JOptionPane.showConfirmDialog(this, panelFicha, "Ficha do Material - Confirmar Inclusão", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (res == JOptionPane.OK_OPTION) {
            double qtd;
            try {
                qtd = Double.parseDouble(txtQtdInput.getText().replace(",", "."));
                if (qtd <= 0) qtd = 1;
            } catch (Exception e) {
                qtd = 1;
            }

            double valorVendaPraticado;
            try {
                valorVendaPraticado = Double.parseDouble(txtValorVendaInput.getText().replace(",", "."));
            } catch (Exception e) {
                valorVendaPraticado = precoTabela;
            }

            if (valorVendaPraticado < precoMinimo) {
                JOptionPane.showMessageDialog(this,
                        String.format("Atenção: O valor digitado (R$ %.2f) está abaixo do mínimo da tabela (R$ %.2f).\n" +
                                        "O produto será adicionado, mas no momento de FINALIZAR A VENDA o Administrador precisará digitar a senha para autorizar.",
                                valorVendaPraticado, precoMinimo),
                        "Aviso - Desconto Excedente",
                        JOptionPane.WARNING_MESSAGE);
            }

            if (estoqueAtual <= 0) {
                JOptionPane.showMessageDialog(this, "Atenção: Produto com estoque zerado (" + estoqueAtual + "). Registrando assim mesmo.", "Aviso de Estoque", JOptionPane.WARNING_MESSAGE);
            }

            int itemNum = tableModelItens.getRowCount() + 1;
            double subtotal = qtd * valorVendaPraticado;

            tableModelItens.addRow(new Object[]{
                    itemNum,
                    prod[0],
                    prod[2],
                    qtd,
                    String.format("%.2f", precoTabela),
                    String.format("%.2f", valorVendaPraticado),
                    String.format("%.2f", subtotal)
            });

            prod[5] = estoqueAtual - qtd;

            txtFiltroProd.setText("");
            filtrarGridProdutos();
            atualizarTotalVenda();

            focarPesquisaProduto();

            int novaLinha = tableModelItens.getRowCount() - 1;
            gridItensPedido.setRowSelectionInterval(novaLinha, novaLinha);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            new SistemaVendasSAP_NCKP().setVisible(true);
            // Abre o painel com as 5 abas ativas

            GerenciadorRelatorios.exibirTodosOsRelatorios(null);
        });
    }


}