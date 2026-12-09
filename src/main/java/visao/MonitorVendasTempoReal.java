package visao;

import javax.swing.*;
import javax.swing.border.LineBorder;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;

/*
 * carregarPreVendasCards()
 *
 *
 * */


public class MonitorVendasTempoReal extends JFrame {

    private String dbUrl;
    private String dbUser;
    private String dbPass;

    private JPanel panelCardsContainer;
    private JPanel panelDevedoresCardsContainer;
    private JLabel lblStatusRodape;
    /** Abas em tela inteira: Produtos Controlados | Pré-Vendas | Clientes Devedores. */
    private JTabbedPane abas;
    private static final int ABA_PRODUTOS = 0, ABA_PRE_VENDAS = 1, ABA_DEVEDORES = 2;
    private Timer timerAtualizacao;

    // Referência para a janela principal de vendas
    private SistemaVendasSAPExtendido janelaVendasPrincipal;

    public MonitorVendasTempoReal() {
        this(null);
    }

    // Construtor estendido que recebe a instância do sistema de vendas
    public MonitorVendasTempoReal(SistemaVendasSAPExtendido janelaVendas) {
        super("Monitor do Sistema [ESC: Sair]");
        this.janelaVendasPrincipal = janelaVendas;

        carregarConfiguracoesXML();

        this.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        this.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
        this.setLayout(new BorderLayout(5, 5));

        configurarAtalhoEsc();

        // Cabeçalho
        JPanel panelTopo = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 8));
        panelTopo.setBackground(new Color(10, 42, 74));
        JLabel lblTitulo = new JLabel("MONITOR DE OPERAÇÕES E DEVEDORES");
        lblTitulo.setFont(new Font("SansSerif", Font.BOLD, 18));
        lblTitulo.setForeground(Color.WHITE);
        panelTopo.add(lblTitulo);

        JButton btnAtualizar = new JButton("Atualizar Agora");
        btnAtualizar.addActionListener(e -> atualizarDados());
        panelTopo.add(btnAtualizar);

        this.add(panelTopo, BorderLayout.NORTH);

        // --- ABAS EM TELA INTEIRA (cada area ocupa a tela toda ao clicar na aba) ---
        // Pré-Vendas: Grid com fixação em 5 Colunas
        panelCardsContainer = new JPanel(new GridLayout(0, 5, 8, 8));
        panelCardsContainer.setBackground(new Color(235, 240, 245));

        JPanel wrapperPreVendas = new JPanel(new BorderLayout());
        wrapperPreVendas.setBackground(new Color(235, 240, 245));
        wrapperPreVendas.add(panelCardsContainer, BorderLayout.NORTH);

        JScrollPane scrollCards = new JScrollPane(wrapperPreVendas);
        scrollCards.setBorder(BorderFactory.createTitledBorder("🛒 PRÉ-VENDAS EM ANDAMENTO"));
        scrollCards.getVerticalScrollBar().setUnitIncrement(16);

        // Relatório de Devedores em Grid de 5 Colunas
        JScrollPane scrollDevedores = criarPainelRelatorioDevedores();

        // Produtos Controlados (o PainelProdutosControlados é instalado nesta área pelo título da borda)
        JPanel panelProdutosControlados = criarPainelProdutosControlados();

        abas = new JTabbedPane(JTabbedPane.TOP);
        abas.setFont(new Font("SansSerif", Font.BOLD, 15));
        abas.addTab("PRODUTOS CONTROLADOS", panelProdutosControlados);
        abas.addTab("PRÉ-VENDAS EM ANDAMENTO", scrollCards);
        abas.addTab("CLIENTES DEVEDORES (CREDIÁRIO)", scrollDevedores);
        abas.setToolTipTextAt(ABA_PRODUTOS, "Chopeiras / equipamentos: disponíveis e com cliente");
        abas.setToolTipTextAt(ABA_PRE_VENDAS, "Pré-vendas sendo digitadas nos terminais");
        abas.setToolTipTextAt(ABA_DEVEDORES, "Clientes com saldo em aberto no crediário (duplo clique: baixa de pagamento)");
        abas.setMnemonicAt(ABA_PRODUTOS, KeyEvent.VK_1);
        abas.setMnemonicAt(ABA_PRE_VENDAS, KeyEvent.VK_2);
        abas.setMnemonicAt(ABA_DEVEDORES, KeyEvent.VK_3);

        this.add(abas, BorderLayout.CENTER);

        // Rodapé
        JPanel panelRodape = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        lblStatusRodape = new JLabel("Iniciando monitoramento...");
        lblStatusRodape.setFont(new Font("SansSerif", Font.ITALIC, 12));
        panelRodape.add(lblStatusRodape);
        this.add(panelRodape, BorderLayout.SOUTH);

        // Timer de Atualização Automática (3 segundos)
        timerAtualizacao = new Timer(3000, (ActionEvent e) -> atualizarDados());
        timerAtualizacao.start();

        atualizarDados();
    }

    private JScrollPane criarPainelRelatorioDevedores() {
        panelDevedoresCardsContainer = new JPanel(new GridLayout(0, 5, 8, 8));
        panelDevedoresCardsContainer.setBackground(new Color(245, 235, 235));

        JPanel wrapperDevedores = new JPanel(new BorderLayout());
        wrapperDevedores.setBackground(new Color(245, 235, 235));
        wrapperDevedores.add(panelDevedoresCardsContainer, BorderLayout.NORTH);

        JScrollPane scrollDevedores = new JScrollPane(wrapperDevedores);
        scrollDevedores.setBorder(BorderFactory.createTitledBorder("📋 CLIENTES DEVEDORES (CREDIÁRIO)"));
        scrollDevedores.getVerticalScrollBar().setUnitIncrement(16);

        return scrollDevedores;
    }

    private JPanel criarPainelProdutosControlados() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder("💊 PRODUTOS CONTROLADOS (EM BREVE)"));
        panel.setBackground(Color.WHITE);

        JLabel lblPlaceholder = new JLabel("<html><center><h2>MÓDULO DE PRODUTOS CONTROLADOS</h2><p>Área reservada para a futura implementação.</p></center></html>", SwingConstants.CENTER);
        lblPlaceholder.setForeground(Color.GRAY);

        panel.add(lblPlaceholder, BorderLayout.CENTER);
        return panel;
    }

    private void carregarConfiguracoesXML() {
        // Mesma configuracao de todo o sistema (configuracao.xml localizado por util.Conexao)
        this.dbUrl = util.Conexao.getUrl();
        this.dbUser = util.Conexao.getUsuario();
        this.dbPass = util.Conexao.getSenha();
    }

    private String getValorTag(Element element, String tagName, String valorPadrao) {
        try {
            NodeList nl = element.getElementsByTagName(tagName);
            if (nl != null && nl.getLength() > 0 && nl.item(0) != null) {
                String txt = nl.item(0).getTextContent();
                if (txt != null && !txt.trim().isEmpty()) return txt.trim();
            }
        } catch (Exception ignored) {}
        return valorPadrao;
    }

    private Connection obterConexao() throws Exception {
        return util.Conexao.getConexao();
    }

    private void atualizarDados() {
        carregarPreVendasCards();
        carregarCardsClientesDevedores();
        atualizarTitulosAbas();
    }

    /** Mostra a quantidade em cada aba (para ver sem precisar abrir). */
    private void atualizarTitulosAbas() {
        if (abas == null) return;
        int pre = panelCardsContainer.getComponentCount();
        int dev = panelDevedoresCardsContainer.getComponentCount();
        abas.setTitleAt(ABA_PRE_VENDAS, "PRÉ-VENDAS EM ANDAMENTO" + (pre > 0 ? " (" + pre + ")" : ""));
        abas.setTitleAt(ABA_DEVEDORES, "CLIENTES DEVEDORES (CREDIÁRIO)" + (dev > 0 ? " (" + dev + ")" : ""));
    }

    private void carregarPreVendasCards() {
        panelCardsContainer.removeAll();

        // SQL com TRIM(p.STATUS) para ignorar espaços extras gravados no banco
        String sql = "SELECT " +
                "MIN(p.ID_PRE_VENDA) AS id_venda, " +
                "COALESCE(NULLIF(TRIM(p.IP_TERMINAL), ''), 'LOCAL') AS ip_terminal, " +
                "MAX(COALESCE(NULLIF(TRIM(p.OPERADOR), ''), 'ADMIN')) AS operador, " +
                "COALESCE( " +
                "    (SELECT c.nome FROM cadastro c WHERE c.id = MAX(p.COD_CLIENTE)), " +
                "    'CONSUMIDOR FINAL' " +
                ") AS nome_exibicao, " +
                "SUM(p.VALOR_TOTAL) AS valor_total, " +
                "MAX(p.DATA_HORA) AS data_mov " +
                "FROM pre_vendas p " +
                "WHERE TRIM(p.STATUS) IN ('EM_DIGITACAO', 'PENDENTE') " + // <--- AQUI: TRIM RESOLVE OS ESPAÇOS
                "GROUP BY p.IP_TERMINAL " +
                "ORDER BY data_mov DESC";

        int totalPreVendas = 0;
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                totalPreVendas++;
                long idVenda = rs.getLong("id_venda");
                String ipTerminal = rs.getString("ip_terminal");
                String operador = rs.getString("operador");
                String nomeCliente = rs.getString("nome_exibicao");

                if (nomeCliente == null || nomeCliente.trim().isEmpty() || "0".equals(nomeCliente.trim())) {
                    nomeCliente = "CONSUMIDOR FINAL";
                }

                double valorTotal = rs.getDouble("valor_total");
                java.sql.Timestamp dataMov = rs.getTimestamp("data_mov");

                JPanel card = criarCardVenda(idVenda, ipTerminal, operador, nomeCliente, valorTotal, dataMov);
                panelCardsContainer.add(card);
            }

            lblStatusRodape.setText("Última atualização: " + new SimpleDateFormat("HH:mm:ss").format(new java.util.Date()) + " | Pré-Vendas: " + totalPreVendas);

        } catch (Exception ex) {
            lblStatusRodape.setText("Erro ao carregar pré-vendas: " + ex.getMessage());
            ex.printStackTrace();
        }

        panelCardsContainer.revalidate();
        panelCardsContainer.repaint();
    }

    private void carregarCardsClientesDevedores() {
        panelDevedoresCardsContainer.removeAll();

        String sql = "SELECT " +
                "m.id_cliente AS id_cliente, " +
                "COALESCE(cad.nome, 'CLIENTE SEM NOME') AS nome_cliente, " +
                "COALESCE(cad.cpf_cnpj, '-') AS cpf_cnpj, " +
                "COALESCE(cad.telefone, '-') AS telefone, " +
                "SUM(CASE WHEN m.tipo_transacao = 'DEBITO' THEN m.valor ELSE -m.valor END) AS saldo_devedor " +
                "FROM CREDIARIO_MOVIMENTO m " +
                "LEFT JOIN cadastro cad ON cad.id = m.id_cliente " +
                "GROUP BY m.id_cliente, cad.nome, cad.cpf_cnpj, cad.telefone " +
                "HAVING saldo_devedor > 0 " +
                "ORDER BY saldo_devedor DESC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                String idCliente = rs.getString("id_cliente") != null ? rs.getString("id_cliente") : "-";
                String nomeCliente = rs.getString("nome_cliente");
                String cpfCnpj = rs.getString("cpf_cnpj");
                String telefone = rs.getString("telefone");
                double saldoDevedor = rs.getDouble("saldo_devedor");

                JPanel card = criarCardDevedor(idCliente, nomeCliente, cpfCnpj, telefone, saldoDevedor);
                panelDevedoresCardsContainer.add(card);
            }

        } catch (Exception ex) {
            lblStatusRodape.setText("Erro nos devedores: " + ex.getMessage());
        }

        panelDevedoresCardsContainer.revalidate();
        panelDevedoresCardsContainer.repaint();
    }

    // --- CARDS SUPER COMPACTOS ---
    private JPanel criarCardVenda(long idVenda, String ipTerminal, String operador, String cliente, double valor, java.sql.Timestamp dataMov) {
        JPanel card = new JPanel(new BorderLayout(2, 2));
        card.setPreferredSize(new Dimension(110, 115));
        card.setBackground(Color.WHITE);

        Color corBorda = new Color(230, 126, 34);
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(corBorda, 1, true),
                BorderFactory.createEmptyBorder(2, 2, 2, 2)
        ));

        // Topo
        JPanel headerPanel = new JPanel(new GridLayout(1, 1));
        headerPanel.setOpaque(true);
        headerPanel.setBackground(new Color(254, 249, 231));

        JLabel lblTipo = new JLabel("#" + idVenda + " | " + ipTerminal, SwingConstants.CENTER);
        lblTipo.setFont(new Font("SansSerif", Font.BOLD, 9));
        lblTipo.setForeground(corBorda);
        headerPanel.add(lblTipo);

        // Corpo
        JPanel bodyPanel = new JPanel();
        bodyPanel.setLayout(new BoxLayout(bodyPanel, BoxLayout.Y_AXIS));
        bodyPanel.setOpaque(false);

        JLabel lblIcone = new JLabel("🛒", SwingConstants.CENTER);
        lblIcone.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 14));
        lblIcone.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel lblCliente = new JLabel("<html><center>" + cliente.toUpperCase() + "</center></html>", SwingConstants.CENTER);
        lblCliente.setFont(new Font("SansSerif", Font.PLAIN, 8));
        lblCliente.setAlignmentX(Component.CENTER_ALIGNMENT);

        bodyPanel.add(Box.createVerticalStrut(1));
        bodyPanel.add(lblIcone);
        bodyPanel.add(Box.createVerticalStrut(1));
        bodyPanel.add(lblCliente);

        // Rodapé
        JPanel footerPanel = new JPanel(new BorderLayout());
        footerPanel.setOpaque(false);

        String strData = dataMov != null ? new SimpleDateFormat("HH:mm").format(dataMov) : "--:--";
        JLabel lblHora = new JLabel(strData, SwingConstants.CENTER);
        lblHora.setFont(new Font("SansSerif", Font.PLAIN, 8));

        JLabel lblValor = new JLabel(String.format("R$ %,.2f", valor), SwingConstants.CENTER);
        lblValor.setFont(new Font("SansSerif", Font.BOLD, 10));
        lblValor.setForeground(new Color(15, 110, 40));

        footerPanel.add(lblHora, BorderLayout.NORTH);
        footerPanel.add(lblValor, BorderLayout.CENTER);

        card.add(headerPanel, BorderLayout.NORTH);
        card.add(bodyPanel, BorderLayout.CENTER);
        card.add(footerPanel, BorderLayout.SOUTH);

        card.setCursor(new Cursor(Cursor.HAND_CURSOR));

        // --- AÇÃO DO CLIQUE NO CARD DE PRÉ-VENDA ---
        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (janelaVendasPrincipal != null) {
                    janelaVendasPrincipal.toFront();
                    janelaVendasPrincipal.requestFocus();
                    janelaVendasPrincipal.carregarItensPreVendaBanco(ipTerminal);
                } else {
                    JOptionPane.showMessageDialog(MonitorVendasTempoReal.this,
                            "Abrindo caixa para finalizar Pré-Venda #" + idVenda,
                            "Caixa", JOptionPane.INFORMATION_MESSAGE);
                }
            }
        });

        return card;
    }

    /**
     * 1.9.3: cartão compacto e legível - NOME DO CLIENTE em destaque (negrito, azul-escuro), documento/telefone
     * pequenos, saldo em vermelho. Clique no cartão (ou no nome) abre a ficha do cliente no Crediário.
     */
    private JPanel criarCardDevedor(String idCliente, String nomeCliente, String cpfCnpj, String telefone, double saldo) {
        final Color vermelho = new Color(176, 32, 32), azulNome = new Color(16, 44, 84), cinza = new Color(90, 98, 110);
        final Color fundoNormal = Color.WHITE, fundoHover = new Color(255, 244, 242);

        JPanel card = new JPanel(new BorderLayout(4, 2));
        card.setPreferredSize(new Dimension(110, 84));
        card.setBackground(fundoNormal);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 5, 1, 1, vermelho), // faixa vermelha à esquerda
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));

        // topo: código do cliente (pequeno) e saldo (destaque)
        JPanel topo = new JPanel(new BorderLayout());
        topo.setOpaque(false);
        JLabel lblId = new JLabel("Cód. " + idCliente);
        lblId.setFont(new Font("SansSerif", Font.PLAIN, 11));
        lblId.setForeground(cinza);
        JLabel lblValor = new JLabel(String.format("R$ %,.2f", saldo));
        lblValor.setFont(new Font("SansSerif", Font.BOLD, 14));
        lblValor.setForeground(vermelho);
        topo.add(lblId, BorderLayout.WEST);
        topo.add(lblValor, BorderLayout.EAST);

        // nome do cliente em evidência (até 2 linhas)
        JLabel lblNome = new JLabel("<html><div style='line-height:1.1'>" + escHtml(nomeCliente.toUpperCase()) + "</div></html>");
        lblNome.setFont(new Font("SansSerif", Font.BOLD, 13));
        lblNome.setForeground(azulNome);
        lblNome.setVerticalAlignment(SwingConstants.TOP);

        // linha de baixo: documento e telefone, se houver
        String extra = ((cpfCnpj == null ? "" : cpfCnpj.trim()) + ((telefone == null || telefone.trim().isEmpty()) ? "" : "   " + telefone.trim())).trim();
        JLabel lblExtra = new JLabel(extra.isEmpty() ? "clique para abrir o crediário" : extra);
        lblExtra.setFont(new Font("SansSerif", Font.PLAIN, 11));
        lblExtra.setForeground(cinza);

        card.add(topo, BorderLayout.NORTH);
        card.add(lblNome, BorderLayout.CENTER);
        card.add(lblExtra, BorderLayout.SOUTH);
        card.setCursor(new Cursor(Cursor.HAND_CURSOR));
        card.setToolTipText("<html><b>" + escHtml(nomeCliente) + "</b><br>Saldo devedor: " + String.format("R$ %,.2f", saldo)
                + "<br><i>Clique para abrir a ficha no Crediário</i></html>");

        // --- CLIQUE: abre a ficha do cliente no Crediário ---
        MouseAdapter clique = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { abrirFichaCrediario(idCliente, nomeCliente, saldo); }
            @Override public void mouseEntered(MouseEvent e) {
                card.setBackground(fundoHover);
                lblNome.setText("<html><div style='line-height:1.1'><u>" + escHtml(nomeCliente.toUpperCase()) + "</u></div></html>");
            }
            @Override public void mouseExited(MouseEvent e) {
                card.setBackground(fundoNormal);
                lblNome.setText("<html><div style='line-height:1.1'>" + escHtml(nomeCliente.toUpperCase()) + "</div></html>");
            }
        };
        for (Component c : new Component[]{card, topo, lblId, lblValor, lblNome, lblExtra}) c.addMouseListener(clique);
        return card;
    }

    /** Abre a Manutenção do Crediário já na ficha do cliente; ao fechar, atualiza os devedores. */
    private void abrirFichaCrediario(String idCliente, String nomeCliente, double saldo) {
        int id;
        try { id = Integer.parseInt(idCliente.trim()); } catch (Exception ex) { abrirTelaBaixaPagamento(idCliente, nomeCliente, saldo); return; }
        try {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            // o monitor costuma estar dentro de uma aba do Menu Principal: a janela "dona" é a que aparece na tela
            Window w = SwingUtilities.getWindowAncestor(panelDevedoresCardsContainer);
            Frame dono = w instanceof Frame && w.isShowing() ? (Frame) w : this;
            TelaManutencaoCrediario tela = new TelaManutencaoCrediario(dono, id);
            setCursor(Cursor.getDefaultCursor());
            tela.setVisible(true); // modal: volta aqui quando fechar
        } catch (Exception ex) {
            setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(this, "Não foi possível abrir o crediário: " + ex.getMessage(), "Crediário", JOptionPane.ERROR_MESSAGE);
        }
        atualizarDados();
    }

    private static String escHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // Método para abrir a tela/diálogo de Baixa de Pagamento
    private void abrirTelaBaixaPagamento(String idCliente, String nomeCliente, double saldoDevido) {
        String inputValor = JOptionPane.showInputDialog(
                MonitorVendasTempoReal.this,
                "Cliente: " + nomeCliente + " (ID: " + idCliente + ")\n" +
                        "Saldo Devedor Atual: R$ " + String.format("%.2f", saldoDevido) + "\n\n" +
                        "Informe o valor do pagamento a ser baixado:",
                "Baixa de Pagamento (Crediário)",
                JOptionPane.QUESTION_MESSAGE
        );

        if (inputValor != null && !inputValor.trim().isEmpty()) {
            try {
                double valorPago = Double.parseDouble(inputValor.replace(",", "."));

                if (valorPago <= 0) {
                    JOptionPane.showMessageDialog(this, "Informe um valor válido maior que zero.", "Aviso", JOptionPane.WARNING_MESSAGE);
                    return;
                }

                // Registrar o Crédito no banco
                try (Connection conn = obterConexao();
                     PreparedStatement stmt = conn.prepareStatement(
                             "INSERT INTO CREDIARIO_MOVIMENTO (id_cliente, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) " +
                                     "VALUES (?, 'CREDITO', ?, 'DINHEIRO', NOW(), 'MONITOR', 'Baixa realizada pelo monitor')")) {

                    stmt.setInt(1, Integer.parseInt(idCliente));
                    stmt.setDouble(2, valorPago);
                    stmt.executeUpdate();

                    JOptionPane.showMessageDialog(this, "Pagamento de R$ " + String.format("%.2f", valorPago) + " baixado com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                    atualizarDados(); // Recarrega os devedores na tela
                }
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Valor digitado inválido.", "Erro", JOptionPane.ERROR_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Erro ao registrar baixa: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void configurarAtalhoEsc() {
        JRootPane rootPane = this.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharJanelaEsc");
        rootPane.getActionMap().put("fecharJanelaEsc", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (timerAtualizacao != null && timerAtualizacao.isRunning()) {
                    timerAtualizacao.stop();
                }
                dispose();
            }
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            MonitorVendasTempoReal monitor = new MonitorVendasTempoReal();
            monitor.setVisible(true);
        });
    }
}