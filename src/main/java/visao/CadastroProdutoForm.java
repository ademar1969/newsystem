package visao;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.*;
import java.time.LocalDate;

public class CadastroProdutoForm extends JFrame {

    // Configurações de Conexão com o Banco de Dados
    private String dbUrl;
    private String dbUser;
    private String dbPass;

    // Cores Padrão da Interface
    private final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    private final Color SAP_BLUE_HEADER = new Color(30, 80, 130);
    private final Color SAP_BG_LIGHT = new Color(240, 243, 246);

    // Mapeamento dos Campos da Tabela 'produtos'
    private JTextField txtControle, txtLoja, txtCodigoProduto, txtDescricao;
    private JTextField txtPreco, txtCusto, txtUnidade, txtNcm, txtCfop, txtGrupo;
    private JTextField txtEstoqueMin, txtEstoqueMax, txtSaldoEstoque;
    private JTextField txtAliqIcms, txtAliqIpi, txtAliqPis, txtAliqCofins;
    private JTextField txtDataCadastro, txtConsulta;

    // Componentes da Tabela/Grid de Consulta
    private JTable gridProdutos;
    private DefaultTableModel tableModel;

    public CadastroProdutoForm(String dbUrl, String dbUser, String dbPass) {
        this.dbUrl = dbUrl;
        this.dbUser = dbUser;
        this.dbPass = dbPass;

        setTitle("AGGM SD - Cadastro e Manutenção de Produtos");
        setSize(950, 650);
        setMinimumSize(new Dimension(850, 580));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(5, 5));

        add(criarPainelCampos(), BorderLayout.NORTH);
        add(criarPainelGrid(), BorderLayout.CENTER);
        add(criarPainelBotoes(), BorderLayout.SOUTH);

        configurarNavegacaoTeclas();

        limparCampos();
        carregarTabela("");

        // Foco inicial garantido no campo de Pesquisa
        SwingUtilities.invokeLater(() -> {
            txtConsulta.requestFocus();
            txtConsulta.selectAll();
        });
    }

    private Border criarBordaSAP(String titulo) {
        return BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER, 1),
                titulo, 0, 0,
                new Font("SansSerif", Font.BOLD, 12),
                SAP_BLUE_DARK
        );
    }

    private void estilarBotao(JButton btn, Color bg) {
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFont(new Font("SansSerif", Font.BOLD, 11));
        btn.setFocusPainted(false);
    }

    private JPanel criarPainelCampos() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(criarBordaSAP("Ficha de Cadastro do Produto"));
        panel.setBackground(Color.WHITE);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 5, 3, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtControle = new JTextField(8);
        txtControle.setEditable(false);
        txtControle.setBackground(new Color(235, 235, 235));

        txtLoja = new JTextField("1", 5);
        txtCodigoProduto = new JTextField(12);
        txtDescricao = new JTextField(25);

        txtPreco = new JTextField("0.00", 8);
        txtCusto = new JTextField("0.00", 8);
        txtUnidade = new JTextField("UN", 5);
        txtNcm = new JTextField(8);
        txtCfop = new JTextField("", 6); // 1.10.0: sem padrao (vazio = CFOP da Configuracao do Emitente)
        txtGrupo = new JTextField("GERAL", 12);

        txtEstoqueMin = new JTextField("0.00", 6);
        txtEstoqueMax = new JTextField("0.00", 6);
        txtSaldoEstoque = new JTextField("0.00", 6);

        txtAliqIcms = new JTextField("0.00", 5);
        txtAliqIpi = new JTextField("0.00", 5);
        txtAliqPis = new JTextField("0.00", 5);
        txtAliqCofins = new JTextField("0.00", 5);
        txtDataCadastro = new JTextField(10);

        // Linha 0
        gbc.gridx = 0; gbc.gridy = 0; panel.add(new JLabel("Controle (ID):"), gbc);
        gbc.gridx = 1; panel.add(txtControle, gbc);
        gbc.gridx = 2; panel.add(new JLabel("Loja:"), gbc);
        gbc.gridx = 3; panel.add(txtLoja, gbc);
        gbc.gridx = 4; panel.add(new JLabel("Cód. Produto (EAN):"), gbc);
        gbc.gridx = 5; panel.add(txtCodigoProduto, gbc);

        // Linha 1
        gbc.gridx = 0; gbc.gridy = 1; panel.add(new JLabel("Descrição:"), gbc);
        gbc.gridx = 1; gbc.gridwidth = 3; panel.add(txtDescricao, gbc);
        gbc.gridwidth = 1;
        gbc.gridx = 4; panel.add(new JLabel("Grupo:"), gbc);
        gbc.gridx = 5; panel.add(txtGrupo, gbc);

        // Linha 2
        gbc.gridx = 0; gbc.gridy = 2; panel.add(new JLabel("Preço Venda:"), gbc);
        gbc.gridx = 1; panel.add(txtPreco, gbc);
        gbc.gridx = 2; panel.add(new JLabel("Preço Custo:"), gbc);
        gbc.gridx = 3; panel.add(txtCusto, gbc);
        gbc.gridx = 4; panel.add(new JLabel("Unidade / NCM:"), gbc);
        JPanel pUnNcm = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        pUnNcm.setBackground(Color.WHITE);
        pUnNcm.add(txtUnidade);
        pUnNcm.add(txtNcm);
        gbc.gridx = 5; panel.add(pUnNcm, gbc);

        // Linha 3
        gbc.gridx = 0; gbc.gridy = 3; panel.add(new JLabel("Estoque Saldo:"), gbc);
        gbc.gridx = 1; panel.add(txtSaldoEstoque, gbc);
        gbc.gridx = 2; panel.add(new JLabel("Estoque Mín:"), gbc);
        gbc.gridx = 3; panel.add(txtEstoqueMin, gbc);
        gbc.gridx = 4; panel.add(new JLabel("Estoque Máx / CFOP:"), gbc);
        JPanel pMaxCfop = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        pMaxCfop.setBackground(Color.WHITE);
        pMaxCfop.add(txtEstoqueMax);
        pMaxCfop.add(txtCfop);
        gbc.gridx = 5; panel.add(pMaxCfop, gbc);

        // Linha 4
        gbc.gridx = 0; gbc.gridy = 4; panel.add(new JLabel("Aliq. ICMS/IPI (%):"), gbc);
        JPanel pIcmsIpi = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        pIcmsIpi.setBackground(Color.WHITE);
        pIcmsIpi.add(txtAliqIcms);
        pIcmsIpi.add(txtAliqIpi);
        gbc.gridx = 1; panel.add(pIcmsIpi, gbc);

        gbc.gridx = 2; panel.add(new JLabel("Aliq. PIS/COFINS (%):"), gbc);
        JPanel pPisCof = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        pPisCof.setBackground(Color.WHITE);
        pPisCof.add(txtAliqPis);
        pPisCof.add(txtAliqCofins);
        gbc.gridx = 3; panel.add(pPisCof, gbc);

        gbc.gridx = 4; panel.add(new JLabel("Data Cadastro:"), gbc);
        gbc.gridx = 5; panel.add(txtDataCadastro, gbc);

        return panel;
    }

    private JPanel criarPainelGrid() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(criarBordaSAP("Produtos Cadastrados (Edição rápida: Cód. Produto, Preço, Estoque e NCM)"));
        panel.setBackground(Color.WHITE);

        JPanel pFiltro = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        pFiltro.setBackground(Color.WHITE);
        txtConsulta = new JTextField(20);
        JButton btnConsultar = new JButton("Consultar");
        estilarBotao(btnConsultar, SAP_BLUE_DARK);

        btnConsultar.addActionListener(e -> carregarTabela(txtConsulta.getText().trim()));
        txtConsulta.addActionListener(e -> carregarTabela(txtConsulta.getText().trim()));

        pFiltro.add(new JLabel("Pesquisar (Controle, Cód ou Descrição):"));
        pFiltro.add(txtConsulta);
        pFiltro.add(btnConsultar);

        // COLUNAS DA GRID EXIBIDAS NA TELA
        String[] colunas = {"Controle (ID)", "Loja", "Cód. Produto (EAN)", "Descrição", "Preço Venda", "Saldo Estoque", "Unidade", "NCM"};

        tableModel = new DefaultTableModel(colunas, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                // Editáveis: Cód. Produto (2), Preço (4), Saldo Estoque (5) e NCM (7)
                return column == 2 || column == 4 || column == 5 || column == 7;
            }
        };

        gridProdutos = new JTable(tableModel);
        gridProdutos.setRowHeight(22);
        gridProdutos.getTableHeader().setBackground(SAP_BLUE_HEADER);
        gridProdutos.getTableHeader().setForeground(Color.WHITE);

        gridProdutos.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        tableModel.addTableModelListener(e -> {
            if (e.getType() == javax.swing.event.TableModelEvent.UPDATE) {
                int row = e.getFirstRow();
                int col = e.getColumn();

                if (col == 2 || col == 4 || col == 5 || col == 7) {
                    atualizarCampoGridNoBanco(row, col);
                }
            }
        });

        gridProdutos.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!gridProdutos.isEditing()) {
                    carregarProdutoSelecionado();
                }
            }
        });

        panel.add(pFiltro, BorderLayout.NORTH);
        panel.add(new JScrollPane(gridProdutos), BorderLayout.CENTER);
        return panel;
    }

    private JPanel criarPainelBotoes() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 5));
        panel.setBackground(SAP_BG_LIGHT);

        JButton btnNovo = new JButton("Novo");
        JButton btnIncluir = new JButton("Incluir / Salvar");
        JButton btnExcluir = new JButton("Excluir");
        JButton btnFechar = new JButton("Fechar");

        estilarBotao(btnNovo, SAP_BLUE_HEADER);
        estilarBotao(btnIncluir, new Color(40, 140, 60));
        estilarBotao(btnExcluir, new Color(180, 40, 40));
        estilarBotao(btnFechar, Color.GRAY);

        btnNovo.addActionListener(e -> limparCampos());
        btnIncluir.addActionListener(e -> salvarOuAtualizar());
        btnExcluir.addActionListener(e -> excluirProduto());
        btnFechar.addActionListener(e -> dispose());

        panel.add(btnNovo);
        panel.add(btnIncluir);
        panel.add(btnExcluir);
        panel.add(btnFechar);

        return panel;
    }

    private void configurarNavegacaoTeclas() {
        JTextField[] camposSeq = {
                txtConsulta, txtLoja, txtCodigoProduto, txtDescricao, txtGrupo,
                txtPreco, txtCusto, txtUnidade, txtNcm, txtSaldoEstoque,
                txtEstoqueMin, txtEstoqueMax, txtCfop, txtAliqIcms, txtAliqIpi,
                txtAliqPis, txtAliqCofins, txtDataCadastro
        };

        for (int i = 0; i < camposSeq.length; i++) {
            final int indexAtual = i;
            camposSeq[i].addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                        txtConsulta.requestFocus();
                        txtConsulta.selectAll();
                    } else if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                        int proximoIndex = (indexAtual + 1) % camposSeq.length;
                        camposSeq[proximoIndex].requestFocus();
                        camposSeq[proximoIndex].selectAll();
                    } else if (e.getKeyCode() == KeyEvent.VK_UP) {
                        int indexAnterior = (indexAtual - 1 + camposSeq.length) % camposSeq.length;
                        camposSeq[indexAnterior].requestFocus();
                        camposSeq[indexAnterior].selectAll();
                    }
                }
            });
        }
    }

    private Connection getConexao() throws SQLException {
        return DriverManager.getConnection(dbUrl, dbUser, dbPass);
    }

    private void limparCampos() {
        txtControle.setText("");
        txtControle.setEditable(false);
        txtLoja.setText("1");
        txtCodigoProduto.setText("");
        txtDescricao.setText("");
        txtPreco.setText("0.00");
        txtCusto.setText("0.00");
        txtUnidade.setText("UN");
        txtNcm.setText("");
        txtCfop.setText(""); // 1.10.0: sem padrao
        txtGrupo.setText("GERAL");
        txtEstoqueMin.setText("0.00");
        txtEstoqueMax.setText("0.00");
        txtSaldoEstoque.setText("0.00");
        txtAliqIcms.setText("0.00");
        txtAliqIpi.setText("0.00");
        txtAliqPis.setText("0.00");
        txtAliqCofins.setText("0.00");
        txtDataCadastro.setText(LocalDate.now().toString());

        SwingUtilities.invokeLater(() -> {
            txtConsulta.requestFocus();
            txtConsulta.selectAll();
        });
    }

    private int obterProximoControle(Connection conn) throws SQLException {
        String sql = "SELECT COALESCE(MAX(controle), 0) + 1 FROM produtos";
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getInt(1);
            }
        }
        return 1;
    }

    private void salvarOuAtualizar() {
        if (txtDescricao.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "A descrição do produto é obrigatória!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean ehEdicao = !txtControle.getText().trim().isEmpty();

        try (Connection conn = getConexao()) {
            if (ehEdicao) {
                String sql = "UPDATE produtos SET loja=?, codigo_produto=?, descricao=?, preco=?, custo=?, unidade=?, ncm=?, cfop=?, grupo=?, estoque_minimo=?, estoque_maximo=?, saldo_estoque=?, aliq_icms=?, aliq_ipi=?, aliq_pis=?, aliq_cofins=?, data_cadastro=? WHERE controle=?";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    preencherPreparedStatement(ps);
                    ps.setInt(18, Integer.parseInt(txtControle.getText().trim()));
                    ps.executeUpdate();
                }
            } else {
                try {
                    String sql = "INSERT INTO produtos (loja, codigo_produto, descricao, preco, custo, unidade, ncm, cfop, grupo, estoque_minimo, estoque_maximo, saldo_estoque, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, data_cadastro) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        preencherPreparedStatement(ps);
                        ps.executeUpdate();
                    }
                } catch (SQLException ex) {
                    if (ex.getMessage().contains("controle") || ex.getErrorCode() == 1364) {
                        int novoControle = obterProximoControle(conn);
                        String sqlComId = "INSERT INTO produtos (controle, loja, codigo_produto, descricao, preco, custo, unidade, ncm, cfop, grupo, estoque_minimo, estoque_maximo, saldo_estoque, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, data_cadastro) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
                        try (PreparedStatement ps = conn.prepareStatement(sqlComId)) {
                            ps.setInt(1, novoControle);
                            ps.setInt(2, parseInteger(txtLoja.getText()));
                            ps.setObject(3, parseLong(txtCodigoProduto.getText()), Types.BIGINT);
                            ps.setString(4, txtDescricao.getText().trim().toUpperCase());
                            ps.setDouble(5, parseDouble(txtPreco.getText()));
                            ps.setDouble(6, parseDouble(txtCusto.getText()));
                            ps.setString(7, txtUnidade.getText().trim().toUpperCase());
                            ps.setString(8, txtNcm.getText().trim());
                            ps.setString(9, txtCfop.getText().trim());
                            ps.setString(10, txtGrupo.getText().trim().toUpperCase());
                            ps.setDouble(11, parseDouble(txtEstoqueMin.getText()));
                            ps.setDouble(12, parseDouble(txtEstoqueMax.getText()));
                            ps.setDouble(13, parseDouble(txtSaldoEstoque.getText()));
                            ps.setDouble(14, parseDouble(txtAliqIcms.getText()));
                            ps.setDouble(15, parseDouble(txtAliqIpi.getText()));
                            ps.setDouble(16, parseDouble(txtAliqPis.getText()));
                            ps.setDouble(17, parseDouble(txtAliqCofins.getText()));

                            try {
                                ps.setDate(18, Date.valueOf(txtDataCadastro.getText().trim()));
                            } catch (Exception e) {
                                ps.setDate(18, Date.valueOf(LocalDate.now()));
                            }
                            ps.executeUpdate();
                        }
                    } else {
                        throw ex;
                    }
                }
            }

            JOptionPane.showMessageDialog(this, "Produto salvo com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            limparCampos();
            carregarTabela(txtConsulta.getText().trim());

        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao salvar produto: " + ex.getMessage(), "Erro BD", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void preencherPreparedStatement(PreparedStatement ps) throws SQLException {
        ps.setInt(1, parseInteger(txtLoja.getText()));
        ps.setObject(2, parseLong(txtCodigoProduto.getText()), Types.BIGINT);
        ps.setString(3, txtDescricao.getText().trim().toUpperCase());
        ps.setDouble(4, parseDouble(txtPreco.getText()));
        ps.setDouble(5, parseDouble(txtCusto.getText()));
        ps.setString(6, txtUnidade.getText().trim().toUpperCase());
        ps.setString(7, txtNcm.getText().trim());
        ps.setString(8, txtCfop.getText().trim());
        ps.setString(9, txtGrupo.getText().trim().toUpperCase());
        ps.setDouble(10, parseDouble(txtEstoqueMin.getText()));
        ps.setDouble(11, parseDouble(txtEstoqueMax.getText()));
        ps.setDouble(12, parseDouble(txtSaldoEstoque.getText()));
        ps.setDouble(13, parseDouble(txtAliqIcms.getText()));
        ps.setDouble(14, parseDouble(txtAliqIpi.getText()));
        ps.setDouble(15, parseDouble(txtAliqPis.getText()));
        ps.setDouble(16, parseDouble(txtAliqCofins.getText()));

        try {
            ps.setDate(17, Date.valueOf(txtDataCadastro.getText().trim()));
        } catch (Exception e) {
            ps.setDate(17, Date.valueOf(LocalDate.now()));
        }
    }

    private void excluirProduto() {
        if (txtControle.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Selecione um produto cadastrado para excluir.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int op = JOptionPane.showConfirmDialog(this, "Tem certeza que deseja excluir o produto de controle nº " + txtControle.getText() + "?", "Exclusão", JOptionPane.YES_NO_OPTION);
        if (op == JOptionPane.YES_OPTION) {
            String sql = "DELETE FROM produtos WHERE controle = ?";
            try (Connection conn = getConexao();
                 PreparedStatement ps = conn.prepareStatement(sql)) {

                ps.setInt(1, Integer.parseInt(txtControle.getText().trim()));
                ps.executeUpdate();

                JOptionPane.showMessageDialog(this, "Produto excluído com sucesso!");
                limparCampos();
                carregarTabela(txtConsulta.getText().trim());

            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Erro ao excluir: " + ex.getMessage(), "Erro BD", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void atualizarCampoGridNoBanco(int row, int col) {
        try {
            int controle = Integer.parseInt(tableModel.getValueAt(row, 0).toString());
            Object novoValorObj = tableModel.getValueAt(row, col);

            String colunaSql = "";
            String sql;

            if (col == 2) { // Cód. Produto (EAN)
                colunaSql = "codigo_produto";
                Long novoValor = parseLong(novoValorObj != null ? novoValorObj.toString() : "");
                sql = "UPDATE produtos SET " + colunaSql + " = ? WHERE controle = ?";

                try (Connection conn = getConexao();
                     PreparedStatement ps = conn.prepareStatement(sql)) {

                    ps.setObject(1, novoValor, Types.BIGINT);
                    ps.setInt(2, controle);
                    ps.executeUpdate();
                }
            } else if (col == 4) { // Preço Venda
                colunaSql = "preco";
                double novoValor = parseDouble(novoValorObj.toString().replace(",", "."));
                sql = "UPDATE produtos SET " + colunaSql + " = ? WHERE controle = ?";

                try (Connection conn = getConexao();
                     PreparedStatement ps = conn.prepareStatement(sql)) {

                    ps.setDouble(1, novoValor);
                    ps.setInt(2, controle);
                    ps.executeUpdate();
                }
            } else if (col == 5) { // Saldo Estoque
                colunaSql = "saldo_estoque";
                double novoValor = parseDouble(novoValorObj.toString().replace(",", "."));
                sql = "UPDATE produtos SET " + colunaSql + " = ? WHERE controle = ?";

                try (Connection conn = getConexao();
                     PreparedStatement ps = conn.prepareStatement(sql)) {

                    ps.setDouble(1, novoValor);
                    ps.setInt(2, controle);
                    ps.executeUpdate();
                }
            } else if (col == 7) { // NCM
                colunaSql = "ncm";
                String novoValor = novoValorObj != null ? novoValorObj.toString().trim() : "";
                sql = "UPDATE produtos SET " + colunaSql + " = ? WHERE controle = ?";

                try (Connection conn = getConexao();
                     PreparedStatement ps = conn.prepareStatement(sql)) {

                    ps.setString(1, novoValor);
                    ps.setInt(2, controle);
                    ps.executeUpdate();
                }
            }

            // Recarrega a tabela com os dados atualizados do BD
            carregarTabela(txtConsulta.getText().trim());

            // Procura a linha recarregada correspondente ao produto editado e refaz a seleção
            for (int i = 0; i < gridProdutos.getRowCount(); i++) {
                int idLinha = Integer.parseInt(tableModel.getValueAt(i, 0).toString());
                if (idLinha == controle) {
                    gridProdutos.setRowSelectionInterval(i, i);
                    carregarProdutoSelecionado();
                    break;
                }
            }

        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Erro ao atualizar valor no banco de dados: " + ex.getMessage(),
                    "Erro BD", JOptionPane.ERROR_MESSAGE);
            carregarTabela(txtConsulta.getText().trim());
        }
    }

    private void carregarTabela(String filtro) {
        tableModel.setRowCount(0);
        String sql = "SELECT * FROM produtos WHERE LOWER(descricao) LIKE ? OR controle LIKE ? OR codigo_produto LIKE ? ORDER BY controle DESC LIMIT 100";

        try (Connection conn = getConexao();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            String term = "%" + filtro.toLowerCase() + "%";
            ps.setString(1, term);
            ps.setString(2, term);
            ps.setString(3, term);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                tableModel.addRow(new Object[]{
                        rs.getInt("controle"),
                        rs.getInt("loja"),
                        rs.getObject("codigo_produto") != null ? rs.getObject("codigo_produto") : "",
                        rs.getString("descricao"),
                        String.format("%.2f", rs.getDouble("preco")).replace(",", "."),
                        String.format("%.2f", rs.getDouble("saldo_estoque")).replace(",", "."),
                        rs.getString("unidade"),
                        rs.getString("ncm")
                });
            }

        } catch (Exception e) {
            System.err.println("Erro ao carregar tabela de produtos: " + e.getMessage());
        }
    }

    private void carregarProdutoSelecionado() {
        int row = gridProdutos.getSelectedRow();
        if (row != -1) {
            int controle = (int) tableModel.getValueAt(row, 0);
            String sql = "SELECT * FROM produtos WHERE controle = ?";

            try (Connection conn = getConexao();
                 PreparedStatement ps = conn.prepareStatement(sql)) {

                ps.setInt(1, controle);
                ResultSet rs = ps.executeQuery();

                if (rs.next()) {
                    txtControle.setText(String.valueOf(rs.getInt("controle")));
                    txtControle.setEditable(false);
                    txtLoja.setText(String.valueOf(rs.getInt("loja")));
                    txtCodigoProduto.setText(rs.getString("codigo_produto") != null ? rs.getString("codigo_produto") : "");
                    txtDescricao.setText(rs.getString("descricao"));
                    txtPreco.setText(String.format("%.2f", rs.getDouble("preco")).replace(",", "."));
                    txtCusto.setText(String.format("%.2f", rs.getDouble("custo")).replace(",", "."));
                    txtUnidade.setText(rs.getString("unidade"));
                    txtNcm.setText(rs.getString("ncm"));
                    txtCfop.setText(rs.getString("cfop"));
                    txtGrupo.setText(rs.getString("grupo"));
                    txtEstoqueMin.setText(String.format("%.2f", rs.getDouble("estoque_minimo")).replace(",", "."));
                    txtEstoqueMax.setText(String.format("%.2f", rs.getDouble("estoque_maximo")).replace(",", "."));
                    txtSaldoEstoque.setText(String.format("%.2f", rs.getDouble("saldo_estoque")).replace(",", "."));
                    txtAliqIcms.setText(String.format("%.2f", rs.getDouble("aliq_icms")).replace(",", "."));
                    txtAliqIpi.setText(String.format("%.2f", rs.getDouble("aliq_ipi")).replace(",", "."));
                    txtAliqPis.setText(String.format("%.2f", rs.getDouble("aliq_pis")).replace(",", "."));
                    txtAliqCofins.setText(String.format("%.2f", rs.getDouble("aliq_cofins")).replace(",", "."));

                    Date dt = rs.getDate("data_cadastro");
                    txtDataCadastro.setText(dt != null ? dt.toString() : LocalDate.now().toString());
                }

            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Erro ao carregar dados do produto: " + e.getMessage());
            }
        }
    }

    private double parseDouble(String val) {
        try { return Double.parseDouble(val.replace(",", ".")); } catch (Exception e) { return 0.0; }
    }
    private int parseInteger(String val) {
        try { return Integer.parseInt(val); } catch (Exception e) { return 1; }
    }
    private Long parseLong(String val) {
        try { return Long.parseLong(val.trim()); } catch (Exception e) { return null; }
    }
}