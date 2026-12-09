package visao;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.*;
import java.util.List;

/*
* carregarPreVendasCards()
*
*
*
* */

public class TelaManutencaoCrediario extends JDialog {

    private JTextField txtBuscaCliente;
    private JLabel lblNomeCliente;
    private JLabel lblSaldoConsolidado;

    // Grid da Esquerda: Clientes Devedores
    private JTable gridDevedores;
    private DefaultTableModel modelDevedores;

    // Grid da Direita: Extrato do Cliente Selecionado
    private JTable gridHistorico;
    private DefaultTableModel modelHistorico;

    private int idClienteSelecionado = -1;
    private final ControleCrediarioService crediarioService = new ControleCrediarioService();

    public TelaManutencaoCrediario(Frame parent) {
        super(parent, "Manutenção e Controle de Crediário do Cliente [ESC: Sair]", true);

        // Define o tamanho inicial padrão
        setSize(1100, 650);
        setLocationRelativeTo(parent);
        setLayout(new BorderLayout(10, 10));

        // MAXIMIZA A TELA (AMPLIADA EM TELA CHEIA)
        setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());


        initComponents();
        configurarAtalhoEsc();
        carregarClientesDevedores();
    }

    /** 1.9.3: abre já na ficha deste cliente (clique no cartão do devedor no Monitor). */
    public TelaManutencaoCrediario(Frame parent, int idCliente) {
        this(parent);
        if (idCliente > 0) selecionarClienteEExibirFicha(idCliente);
    }

    /**
     * MAPEIA A TECLA ESC PARA FECHAR A TELA
     */
    private void configurarAtalhoEsc() {
        JRootPane rootPane = this.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharTelaEsc");
        rootPane.getActionMap().put("fecharTelaEsc", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
    }

    private void initComponents() {
        // --- TOPO: BUSCA DE CLIENTE ---
        JPanel panelTopo = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
        panelTopo.setBorder(BorderFactory.createTitledBorder("Seleção / Pesquisa"));

        txtBuscaCliente = new JTextField(15);
        JButton btnBuscar = new JButton("Buscar Cliente");
        JButton btnAtualizarListagem = new JButton("Atualizar Lista Devedores");

        btnBuscar.setBackground(new Color(30, 80, 130));
        btnBuscar.setForeground(Color.WHITE);

        btnBuscar.addActionListener(e -> buscarClientePorInput());
        txtBuscaCliente.addActionListener(e -> buscarClientePorInput());
        btnAtualizarListagem.addActionListener(e -> carregarClientesDevedores());

        panelTopo.add(new JLabel("Pesquisar Cliente (ID ou Nome):"));
        panelTopo.add(txtBuscaCliente);
        panelTopo.add(btnBuscar);
        panelTopo.add(btnAtualizarListagem);

        add(panelTopo, BorderLayout.NORTH);

        // --- PAINEL DIVIDIDO (SPLIT): ESQUERDA = DEVEDORES | DIREITA = FICHA/EXTRATO ---

        // 1. Painel Esquerdo (Lista de Devedores)
        JPanel panelEsquerda = new JPanel(new BorderLayout(5, 5));
        panelEsquerda.setBorder(BorderFactory.createTitledBorder("Clientes com Débitos em Aberto"));

        String[] colunasDevedores = {"ID", "Cliente", "Saldo Dev. (R$)"};
        modelDevedores = new DefaultTableModel(colunasDevedores, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };

        gridDevedores = new JTable(modelDevedores);
        gridDevedores.setRowHeight(22);
        gridDevedores.getColumnModel().getColumn(0).setPreferredWidth(40);
        gridDevedores.getColumnModel().getColumn(1).setPreferredWidth(180);
        gridDevedores.getColumnModel().getColumn(2).setPreferredWidth(90);

        gridDevedores.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = gridDevedores.getSelectedRow();
                if (row != -1) {
                    int id = Integer.parseInt(gridDevedores.getValueAt(row, 0).toString());
                    selecionarClienteEExibirFicha(id);
                }
            }
        });

        panelEsquerda.add(new JScrollPane(gridDevedores), BorderLayout.CENTER);

        // 2. Painel Direito (Ficha e Extrato Transacional)
        JPanel panelDireita = new JPanel(new BorderLayout(5, 5));
        panelDireita.setBorder(BorderFactory.createTitledBorder("Resumo e Extrato da Conta Corrente"));

        JPanel panelInfo = new JPanel(new GridLayout(1, 2, 10, 10));
        lblNomeCliente = new JLabel("Cliente: Nenhum Selecionado", SwingConstants.LEFT);
        lblNomeCliente.setFont(new Font("SansSerif", Font.BOLD, 13));

        lblSaldoConsolidado = new JLabel("Saldo Devedor: R$ 0,00", SwingConstants.RIGHT);
        lblSaldoConsolidado.setFont(new Font("SansSerif", Font.BOLD, 16));
        lblSaldoConsolidado.setForeground(new Color(180, 40, 40));

        panelInfo.add(lblNomeCliente);
        panelInfo.add(lblSaldoConsolidado);

        panelDireita.add(panelInfo, BorderLayout.NORTH);

        String[] colunasHist = {"Seq.", "Data/Hora", "Tipo", "Nº Venda", "Valor (R$)", "Forma Pagto", "Usuário", "Observação"};
        modelHistorico = new DefaultTableModel(colunasHist, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };

        gridHistorico = new JTable(modelHistorico);
        gridHistorico.setRowHeight(22);
        panelDireita.add(new JScrollPane(gridHistorico), BorderLayout.CENTER);

        // Divisória ajustável
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, panelEsquerda, panelDireita);
        splitPane.setDividerLocation(380);

        add(splitPane, BorderLayout.CENTER);

        // --- RODAPÉ: BOTÕES DE AÇÃO ---
        JPanel panelRodape = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));

        JButton btnBaixar = new JButton("Baixar / Quitar Valor");
        btnBaixar.setBackground(new Color(40, 140, 60));
        btnBaixar.setForeground(Color.WHITE);
        btnBaixar.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnBaixar.addActionListener(e -> realizarBaixaPagamento());

        JButton btnImplantarSaldo = new JButton("Implantar Saldo Inicial [Admin]");
        btnImplantarSaldo.setBackground(new Color(30, 80, 130));
        btnImplantarSaldo.setForeground(Color.WHITE);
        btnImplantarSaldo.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnImplantarSaldo.addActionListener(e -> realizarImplantacaoSaldo());

        JButton btnEstornar = new JButton("Estornar Baixa [Admin]");
        btnEstornar.setBackground(new Color(180, 40, 40));
        btnEstornar.setForeground(Color.WHITE);
        btnEstornar.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnEstornar.addActionListener(e -> realizarEstornoBaixa());

        JButton btnFechar = new JButton("Fechar (ESC)");
        btnFechar.addActionListener(e -> dispose());

        panelRodape.add(btnBaixar);
        panelRodape.add(btnImplantarSaldo);
        panelRodape.add(btnEstornar);
        panelRodape.add(btnFechar);

        add(panelRodape, BorderLayout.SOUTH);
    }

    private void carregarClientesDevedores() {
        modelDevedores.setRowCount(0);
        List<Object[]> devedores = crediarioService.obterClientesComDebito();
        for (Object[] row : devedores) {
            modelDevedores.addRow(row);
        }
    }

    private void selecionarClienteEExibirFicha(int idCliente) {
        this.idClienteSelecionado = idCliente;


        String sql = "SELECT nome FROM cadastro WHERE id = ?";
        try (Connection conn = util.Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            ResultSet rs = stmt.executeQuery();
            if (rs.next()) {
                lblNomeCliente.setText("Cliente: [" + idCliente + "] " + rs.getString("nome"));
            }
        } catch (SQLException ex) {
            ex.printStackTrace();
        }

        carregarFichaEHistorico();
    }

    private void buscarClientePorInput() {
        String termo = txtBuscaCliente.getText().trim();
        if (termo.isEmpty()) return;


        String sql = "SELECT id FROM cadastro WHERE id = ? OR nome LIKE ? LIMIT 1";

        try (Connection conn = util.Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            int idInput = -1;
            try { idInput = Integer.parseInt(termo); } catch (NumberFormatException ignored) {}

            stmt.setInt(1, idInput);
            stmt.setString(2, "%" + termo + "%");

            ResultSet rs = stmt.executeQuery();
            if (rs.next()) {
                selecionarClienteEExibirFicha(rs.getInt("id"));
            } else {
                JOptionPane.showMessageDialog(this, "Cliente não encontrado!", "Aviso", JOptionPane.WARNING_MESSAGE);
            }

        } catch (SQLException ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro SQL: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void carregarFichaEHistorico() {
        if (idClienteSelecionado == -1) return;

        double saldo = crediarioService.obterSaldoConsolidado(idClienteSelecionado);
        lblSaldoConsolidado.setText(String.format("Saldo Devedor: R$ %.2f", saldo));

        modelHistorico.setRowCount(0);
        List<Object[]> historico = crediarioService.obterHistoricoCliente(idClienteSelecionado);
        for (Object[] linha : historico) {
            modelHistorico.addRow(linha);
        }
    }

    private void realizarBaixaPagamento() {
        if (idClienteSelecionado == -1) {
            JOptionPane.showMessageDialog(this, "Selecione um cliente primeiro na tabela da esquerda!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String valStr = JOptionPane.showInputDialog(this, "Informe o valor do pagamento/baixa (R$):", "Baixa no Crediário", JOptionPane.QUESTION_MESSAGE);
        if (valStr == null || valStr.trim().isEmpty()) return;

        try {
            double valorPago = Double.parseDouble(valStr.replace(",", "."));
            if (valorPago <= 0) {
                JOptionPane.showMessageDialog(this, "O valor pago deve ser maior que zero!", "Aviso", JOptionPane.WARNING_MESSAGE);
                return;
            }

            String[] formas = {"DINHEIRO", "PIX", "CARTAO DE DEBITO", "CARTAO DE CREDITO"};
            String forma = (String) JOptionPane.showInputDialog(this, "Forma de Pagamento:", "Baixa", JOptionPane.PLAIN_MESSAGE, null, formas, formas[0]);

            if (forma == null) return;

            // Administrador logado: segue direto. Operador: seleciona um administrador
            // da tabela usuario e ele digita a própria senha.
            String usuarioAutorizador = AutorizacaoAdmin.autorizarSeNecessario(this, "Baixa no Crediário",
                    "Operador sem permissão. Exige autorização de um Administrador.");
            if (usuarioAutorizador == null) return;

            boolean ok = crediarioService.baixarPagamento(idClienteSelecionado, valorPago, forma, usuarioAutorizador, "Baixa efetuada no crediário");
            if (ok) {
                JOptionPane.showMessageDialog(this, "Baixa de R$ " + String.format("%.2f", valorPago) + " efetuada com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                carregarFichaEHistorico();
                carregarClientesDevedores();
            } else {
                JOptionPane.showMessageDialog(this, "Erro ao registrar a baixa no banco de dados.", "Erro", JOptionPane.ERROR_MESSAGE);
            }

        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Valor digitado é inválido!", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void realizarImplantacaoSaldo() {
        if (idClienteSelecionado == -1) {
            JOptionPane.showMessageDialog(this, "Selecione um cliente primeiro na tabela da esquerda!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String userAdminSelecionado = AutorizacaoAdmin.solicitar(this, "Implantação de Saldo",
                "Implantação de Saldo exige autorização de Administrador.");
        if (userAdminSelecionado == null) return;

        String valStr = JOptionPane.showInputDialog(this, "Informe o valor do saldo devedor inicial a implantar (R$):", "Implantação de Saldo", JOptionPane.QUESTION_MESSAGE);
        if (valStr == null || valStr.trim().isEmpty()) return;

        try {
            double valorSaldo = Double.parseDouble(valStr.replace(",", "."));
            if (valorSaldo <= 0) {
                JOptionPane.showMessageDialog(this, "O valor de implantação deve ser maior que zero!", "Aviso", JOptionPane.WARNING_MESSAGE);
                return;
            }

            String obs = JOptionPane.showInputDialog(this, "Observação/Histórico da implantação (Ex: Saldo migrado sistema antigo):", "Histórico", JOptionPane.QUESTION_MESSAGE);

            boolean ok = crediarioService.implantarSaldoInicial(idClienteSelecionado, valorSaldo, userAdminSelecionado, obs);
            if (ok) {
                JOptionPane.showMessageDialog(this, "Saldo devedor inicial de R$ " + String.format("%.2f", valorSaldo) + " implantado com sucesso por " + userAdminSelecionado + "!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                carregarFichaEHistorico();
                carregarClientesDevedores();
            } else {
                JOptionPane.showMessageDialog(this, "Erro ao gravar a implantação de saldo.", "Erro", JOptionPane.ERROR_MESSAGE);
            }

        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Valor digitado é inválido!", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void realizarEstornoBaixa() {
        int row = gridHistorico.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "Selecione a baixa que deseja estornar na tabela de histórico!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String tipoTransacao = gridHistorico.getValueAt(row, 2).toString();
        if (!"CREDITO".equalsIgnoreCase(tipoTransacao)) {
            JOptionPane.showMessageDialog(this, "Apenas lançamentos do tipo 'CREDITO' (baixas efetuadas) podem ser estornados!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int idMovimento = 0;
        try {
            idMovimento = Integer.parseInt(gridHistorico.getValueAt(row, 0).toString());
        } catch (NumberFormatException e) {
            idMovimento = row + 1;
        }

        double valorMovimento = Double.parseDouble(gridHistorico.getValueAt(row, 4).toString().replace(",", "."));

        String userAdminSelecionado = AutorizacaoAdmin.solicitar(this, "Estorno de Baixa",
                "Esta operação exige autorização de Administrador.");
        if (userAdminSelecionado == null) return;

        String motivo = JOptionPane.showInputDialog(this, "Informe o motivo do estorno:", "Motivo do Estorno", JOptionPane.QUESTION_MESSAGE);
        if (motivo == null || motivo.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "O motivo do estorno é obrigatório!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean ok = crediarioService.estornarBaixa(idClienteSelecionado, idMovimento, valorMovimento, userAdminSelecionado, motivo);
        if (ok) {
            JOptionPane.showMessageDialog(this, "Estorno de R$ " + String.format("%.2f", valorMovimento) + " realizado com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            carregarFichaEHistorico();
            carregarClientesDevedores();
        } else {
            JOptionPane.showMessageDialog(this, "Erro ao processar o estorno no banco de dados.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }
}