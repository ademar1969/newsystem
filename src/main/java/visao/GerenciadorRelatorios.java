package visao;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.FontFactory;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.sql.Timestamp;

// Imports do AWT
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;

// Imports do Apache POI
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

public class GerenciadorRelatorios {

    private static Connection obterConexao() throws Exception {
        return util.Conexao.getConexao(); // configuracao.xml (sem endereco fixo)
    }

    public static void exibirTodosOsRelatorios(Component parent) {
        JDialog dialog = new JDialog(getFrame(parent), "Painel Central de Relatórios AGGM [ESC: Sair]", true);

        dialog.setSize(1100, 680);
        dialog.setLocationRelativeTo(parent);
        dialog.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());

        configurarAtalhoEsc(dialog);

        JTabbedPane tabbedPane = new JTabbedPane();

        tabbedPane.addTab("1. Faturamento", carregarPainelFaturamento());
        tabbedPane.addTab("2. Produtos Vendidos", carregarPainelProdutosVendidos());
        tabbedPane.addTab("3. NFe (Mod 55)", carregarPainelNFe());
        tabbedPane.addTab("4. NFCe (Mod 65)", carregarPainelNFCe());
        tabbedPane.addTab("5. Todos os Clientes", carregarPainelClientesGeral());
        tabbedPane.addTab("6. Clientes Devedores", carregarPainelDevedores());
        tabbedPane.addTab("7. Extrato por Cliente", carregarPainelExtratoCliente());

        dialog.add(tabbedPane);
        dialog.setVisible(true);
    }

    private static void configurarAtalhoEsc(JDialog dialog) {
        JRootPane rootPane = dialog.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharJanelaEsc");
        rootPane.getActionMap().put("fecharJanelaEsc", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose();
            }
        });
    }

    /**
     * Filtro "pedido nao cancelado" (Modulo Cancelamento de Pedido). Pedido cancelado nao entra
     * nos totais; nas listagens aparece marcado como CANCELADO.
     */
    private static String filtroNaoCancelado(Connection conn, String alias) {
        return cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)
                ? " AND " + cancelamento.CancelamentoRepository.condicaoNaoCancelado(alias) + " " : " ";
    }

    private static String colunaSituacao(Connection conn, String alias) {
        return cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)
                ? "CASE WHEN " + cancelamento.CancelamentoRepository.condicaoCancelado(alias) + " THEN 'CANCELADO' ELSE 'FINALIZADO' END"
                : "'FINALIZADO'";
    }

    /** Forma de pagamento que e crediario (fiado). */
    private static boolean ehCrediario(String forma) {
        String f = forma == null ? "" : forma.toUpperCase();
        return f.contains("CREDIARIO") || f.contains("CREDIÁRIO") || f.contains("FIADO");
    }

    // 1. FATURAMENTO
    private static JPanel carregarPainelFaturamento() {
        String[] colunas = {"Forma de Pagamento / Origem", "Qtd. Transações", "Total Acumulado (R$)"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);

        double valorAbertura = 0.0;
        double totalGeral = 0.0;
        double totalCrediario = 0.0;

        String sqlCaixa = "SELECT valor_abertura FROM caixa WHERE status = 'ABERTO' ORDER BY id_caixa DESC LIMIT 1";

        String sqlVendas = "SELECT " +
                "  CASE " +
                "    /*EH_CREDIARIO*/" +
                "    WHEN UPPER(forma_pagamento) LIKE '%DINHEIRO%' THEN 'F5 - DINHEIRO' " +
                "    WHEN UPPER(forma_pagamento) LIKE '%PIX%' THEN 'F6 - PIX' " +
                "    WHEN UPPER(forma_pagamento) LIKE '%CREDIARIO%' OR UPPER(forma_pagamento) LIKE '%CREDIÁRIO%' THEN 'F7 - CREDIARIO' " +
                "    WHEN UPPER(forma_pagamento) LIKE '%DEBITO%' OR UPPER(forma_pagamento) LIKE '%DÉBITO%' THEN 'F8 - CARTAO DEBITO' " +
                "    WHEN UPPER(forma_pagamento) LIKE '%CREDITO%' OR UPPER(forma_pagamento) LIKE '%CRÉDITO%' THEN 'CARTAO CREDITO' " +
                "    ELSE UPPER(TRIM(forma_pagamento)) " +
                "  END AS forma_tratada, " +
                "  COUNT(*) as qtd, " +
                "  SUM(valor_total) as total " +
                "FROM vendas " +
                "WHERE DATE(data_venda) = CURDATE() /*NAO_CANCELADO*/" +
                "GROUP BY forma_tratada";

        try (Connection conn = obterConexao()) {
            sqlVendas = sqlVendas.replace("/*NAO_CANCELADO*/", filtroNaoCancelado(conn, ""));
            // 1.28.1: mesma regra do Modulo Faturamento - venda marcada como crediario (eh_crediario = 1)
            // conta como CREDIARIO mesmo que a forma de pagamento gravada seja outra.
            boolean temEhCred = false;
            try (ResultSet rc = conn.getMetaData().getColumns(conn.getCatalog(), null, "vendas", "eh_crediario")) {
                temEhCred = rc.next();
            } catch (Exception ignored) { }
            sqlVendas = sqlVendas.replace("/*EH_CREDIARIO*/", temEhCred ? "WHEN eh_crediario = 1 THEN 'F7 - CREDIARIO' " : "");

            try (PreparedStatement stmtCaixa = conn.prepareStatement(sqlCaixa);
                 ResultSet rsCaixa = stmtCaixa.executeQuery()) {
                if (rsCaixa.next()) {
                    valorAbertura = rsCaixa.getDouble("valor_abertura");
                }
            } catch (Exception exCaixa) {
                valorAbertura = 0.0;
            }

            model.addRow(new Object[]{"ABERTURA DE CAIXA (SUPRIMENTO)", "1", String.format("R$ %,.2f", valorAbertura)});

            // 1.9.11: separa as formas A VISTA (dinheiro, PIX, debito, credito...) do CREDIARIO:
            //   formas a vista -> SUBTOTAL A VISTA -> crediario -> TOTAL GERAL
            java.util.Map<String, double[]> porForma = new java.util.LinkedHashMap<>(); // forma -> {qtd, total}
            try (PreparedStatement stmtVendas = conn.prepareStatement(sqlVendas);
                 ResultSet rsVendas = stmtVendas.executeQuery()) {
                while (rsVendas.next()) {
                    String forma = rsVendas.getString("forma_tratada");
                    if (forma == null || forma.trim().isEmpty()) forma = "NÃO INFORMADO";
                    double[] v = porForma.computeIfAbsent(forma, k -> new double[2]);
                    v[0] += rsVendas.getInt("qtd");
                    v[1] += rsVendas.getDouble("total");
                }
            }
            String[] ordemAVista = {"F5 - DINHEIRO", "F6 - PIX", "F8 - CARTAO DEBITO", "CARTAO CREDITO"};
            double totalAVista = 0.0;
            int qtdAVista = 0;
            model.addRow(new Object[]{"=== RECEBIDO À VISTA ===", "", ""});
            for (String f : ordemAVista) {                       // sempre aparecem, mesmo zeradas
                double[] v = porForma.getOrDefault(f, new double[2]);
                model.addRow(new Object[]{f, (int) v[0], String.format("R$ %,.2f", v[1])});
                totalAVista += v[1];
                qtdAVista += (int) v[0];
            }
            int qtdCrediario = 0;
            for (java.util.Map.Entry<String, double[]> e : porForma.entrySet()) {   // outras formas a vista (se houver)
                String f = e.getKey();
                if (java.util.Arrays.asList(ordemAVista).contains(f) || ehCrediario(f)) continue;
                model.addRow(new Object[]{f, (int) e.getValue()[0], String.format("R$ %,.2f", e.getValue()[1])});
                totalAVista += e.getValue()[1];
                qtdAVista += (int) e.getValue()[0];
            }
            model.addRow(new Object[]{"SUBTOTAL À VISTA (DINHEIRO + PIX + DÉBITO + CRÉDITO)", qtdAVista, String.format("R$ %,.2f", totalAVista)});
            model.addRow(new Object[]{"", "", ""});
            for (java.util.Map.Entry<String, double[]> e : porForma.entrySet()) {
                if (!ehCrediario(e.getKey())) continue;
                totalCrediario += e.getValue()[1];
                qtdCrediario += (int) e.getValue()[0];
            }
            model.addRow(new Object[]{"F7 - CREDIARIO", qtdCrediario, String.format("R$ %,.2f", totalCrediario)});
            totalGeral = totalAVista + totalCrediario;
            model.addRow(new Object[]{"TOTAL GERAL (À VISTA + CREDIÁRIO)", qtdAVista + qtdCrediario, String.format("R$ %,.2f", totalGeral)});
            final double totalAVistaFinal = totalAVista;

            // Pedidos de hoje cancelados (aparecem no relatorio, mas nao somam)
            if (cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)) {
                try (PreparedStatement stmtCanc = conn.prepareStatement(
                        "SELECT COUNT(*) AS qtd, COALESCE(SUM(valor_total),0) AS total FROM vendas "
                                + "WHERE DATE(data_venda) = CURDATE() AND "
                                + cancelamento.CancelamentoRepository.condicaoCancelado(""));
                     ResultSet rsCanc = stmtCanc.executeQuery()) {
                    if (rsCanc.next() && rsCanc.getInt("qtd") > 0) {
                        model.addRow(new Object[]{"PEDIDOS CANCELADOS (NÃO SOMADOS)", rsCanc.getInt("qtd"),
                                String.format("R$ %,.2f", rsCanc.getDouble("total"))});
                    }
                }
            }

            model.addRow(new Object[]{"----------------------------------------", "------------", "--------------------"});
            model.addRow(new Object[]{"TOTAL EM CAIXA (ABERTURA + À VISTA)", "-", String.format("R$ %,.2f", (valorAbertura + totalAVistaFinal))});
            model.addRow(new Object[]{"TOTAL GERAL + ABERTURA", "-", String.format("R$ %,.2f", (valorAbertura + totalGeral))});

        } catch (Exception e) {
            model.addRow(new Object[]{"Erro BD: " + e.getMessage(), 0, 0});
        }

        return criarPainelRelatorio("RELATÓRIO DE FATURAMENTO - DIA ATUAL", model, null);
    }

    // 2. PRODUTOS VENDIDOS (Com Rodapé de Resumo de Recebimentos fora da Grid)
    private static JPanel carregarPainelProdutosVendidos() {
        JPanel mainPanel = new JPanel(new BorderLayout(10, 10));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        String[] colunas = {
                "Cód. Produto", "Descrição do Produto", "Qtd.", "Vlr. Unit.", "Total (R$)",
                "Forma Pagto", "ID Cliente", "Nome Cliente", "Crediário?", "Data Venda", "Situação"
        };
        DefaultTableModel model = new DefaultTableModel(colunas, 0);

        JPanel panelFiltro = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));

        SimpleDateFormat sdfBr = new SimpleDateFormat("dd/MM/yyyy");
        String dataHojeBr = sdfBr.format(new Date());

        JTextField txtDataInicio = new JTextField(dataHojeBr, 8);
        JTextField txtDataFim = new JTextField(dataHojeBr, 8);
        JButton btnFiltrar = new JButton("Filtrar Período");
        JButton btnHoje = new JButton("Hoje");
        JButton btnGraficoReceb = new JButton("Gráfico por Recebimento");
        JButton btnGraficoQtd = new JButton("Gráfico por Qtd. Vendida");

        panelFiltro.add(new JLabel("Data Inicial (DD/MM/YYYY):"));
        panelFiltro.add(txtDataInicio);
        panelFiltro.add(new JLabel("Data Final (DD/MM/YYYY):"));
        panelFiltro.add(txtDataFim);
        panelFiltro.add(btnFiltrar);
        panelFiltro.add(btnHoje);
        panelFiltro.add(btnGraficoReceb);
        panelFiltro.add(btnGraficoQtd);

        // Painel de Rodapé para o Resumo de Recebimentos
        JPanel panelRodape = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 5));
        panelRodape.setBackground(new Color(240, 244, 248));
        panelRodape.setBorder(BorderFactory.createTitledBorder("RESUMO DE RECEBIMENTOS DO PERÍODO SELECIONADO (FORA DA GRID)"));
        JLabel lblResumoRecebimentos = new JLabel("Carregando resumo...");
        lblResumoRecebimentos.setFont(new Font("SansSerif", Font.BOLD, 12));
        lblResumoRecebimentos.setForeground(new Color(10, 42, 74));
        panelRodape.add(lblResumoRecebimentos);

        java.util.Map<String, Double> dadosGraficoRecebimento = new java.util.LinkedHashMap<>();
        java.util.Map<String, Double> dadosGraficoQtd = new java.util.LinkedHashMap<>();

        Runnable carregarDados = () -> {
            model.setRowCount(0);
            dadosGraficoRecebimento.clear();
            dadosGraficoQtd.clear();

            String dInicioBr = txtDataInicio.getText().trim();
            String dFimBr = txtDataFim.getText().trim();

            String sqlItens = "SELECT iv.codigo_produto, " +
                    "COALESCE(p.descricao, 'SEM DESCRICAO NO CADASTRO') AS desc_produto, " +
                    "iv.quantidade, iv.valor_unitario, iv.valor_total, " +
                    "v.forma_pagamento, v.id_cliente, v.nome_cliente, v.eh_crediario, v.data_venda, " +
                    "/*SITUACAO*/ AS situacao " +
                    "FROM itens_venda iv " +
                    "JOIN vendas v ON v.id = iv.venda_id " +
                    "LEFT JOIN produtos p ON p.codigo_produto = iv.codigo_produto OR p.controle = iv.codigo_produto " +
                    "WHERE DATE(v.data_venda) BETWEEN STR_TO_DATE(?, '%d/%m/%Y') AND STR_TO_DATE(?, '%d/%m/%Y') " +
                    "ORDER BY v.data_venda DESC, iv.id DESC";

            String sqlTotaisForma = "SELECT " +
                    "  CASE " +
                    "    WHEN UPPER(forma_pagamento) LIKE '%DINHEIRO%' THEN 'F5 - DINHEIRO' " +
                    "    WHEN UPPER(forma_pagamento) LIKE '%PIX%' THEN 'F6 - PIX' " +
                    "    WHEN UPPER(forma_pagamento) LIKE '%CREDIARIO%' OR UPPER(forma_pagamento) LIKE '%CREDIÁRIO%' THEN 'F7 - CREDIARIO' " +
                    "    WHEN UPPER(forma_pagamento) LIKE '%DEBITO%' OR UPPER(forma_pagamento) LIKE '%DÉBITO%' THEN 'F8 - CARTAO DEBITO' " +
                    "    WHEN UPPER(forma_pagamento) LIKE '%CREDITO%' OR UPPER(forma_pagamento) LIKE '%CRÉDITO%' THEN 'CARTAO CREDITO' " +
                    "    ELSE UPPER(TRIM(forma_pagamento)) " +
                    "  END AS forma_tratada, " +
                    "  SUM(valor_total) as total " +
                    "FROM vendas " +
                    "WHERE DATE(data_venda) BETWEEN STR_TO_DATE(?, '%d/%m/%Y') AND STR_TO_DATE(?, '%d/%m/%Y') " +
                    "/*NAO_CANCELADO*/" +
                    "GROUP BY forma_tratada";

            String sqlAgrupadoQtd = "SELECT " +
                    "COALESCE(p.descricao, iv.codigo_produto) AS produto, " +
                    "SUM(iv.quantidade) AS total_qtd " +
                    "FROM itens_venda iv " +
                    "JOIN vendas v ON v.id = iv.venda_id " +
                    "LEFT JOIN produtos p ON p.codigo_produto = iv.codigo_produto OR p.controle = iv.codigo_produto " +
                    "WHERE DATE(v.data_venda) BETWEEN STR_TO_DATE(?, '%d/%m/%Y') AND STR_TO_DATE(?, '%d/%m/%Y') " +
                    "/*NAO_CANCELADO_V*/" +
                    "GROUP BY produto " +
                    "ORDER BY total_qtd DESC LIMIT 12";

            try (Connection conn = obterConexao()) {
                sqlItens = sqlItens.replace("/*SITUACAO*/", colunaSituacao(conn, "v"));
                sqlTotaisForma = sqlTotaisForma.replace("/*NAO_CANCELADO*/", filtroNaoCancelado(conn, ""));
                sqlAgrupadoQtd = sqlAgrupadoQtd.replace("/*NAO_CANCELADO_V*/", filtroNaoCancelado(conn, "v"));

                // 1. Tabela Detalhada (Apenas produtos vendidos)
                try (PreparedStatement stmt = conn.prepareStatement(sqlItens)) {
                    stmt.setString(1, dInicioBr);
                    stmt.setString(2, dFimBr);

                    try (ResultSet rs = stmt.executeQuery()) {
                        while (rs.next()) {
                            String codProduto = rs.getString("codigo_produto");
                            String descProduto = rs.getString("desc_produto");
                            double qtd = rs.getDouble("quantidade");
                            double vlrUnit = rs.getDouble("valor_unitario");
                            double vlrTotal = rs.getDouble("valor_total");

                            String formaPagto = rs.getString("forma_pagamento");
                            if (formaPagto == null || formaPagto.trim().isEmpty()) {
                                formaPagto = "DINHEIRO";
                            }

                            int idCliente = rs.getInt("id_cliente");
                            String nomeCliente = rs.getString("nome_cliente");
                            if (nomeCliente == null || nomeCliente.trim().isEmpty()) {
                                nomeCliente = "CONSUMIDOR FINAL";
                            }

                            boolean ehCrediario = rs.getBoolean("eh_crediario");
                            String statusCrediario = ehCrediario ? "SIM" : "NÃO";

                            Timestamp ts = util.DataBanco.ler(rs, "data_venda");
                            String dataVendaFormatada = ts != null ? new SimpleDateFormat("dd/MM/yyyy HH:mm").format(ts) : "-";

                            model.addRow(new Object[]{
                                    codProduto,
                                    descProduto.toUpperCase(),
                                    qtd,
                                    String.format("R$ %,.2f", vlrUnit),
                                    String.format("R$ %,.2f", vlrTotal),
                                    formaPagto.toUpperCase(),
                                    idCliente > 0 ? idCliente : "-",
                                    nomeCliente.toUpperCase(),
                                    statusCrediario,
                                    dataVendaFormatada,
                                    rs.getString("situacao")
                            });
                        }
                    }
                }

                // 2. Busca totais de recebimento para o Rodapé e Gráfico
                double totalGeralPeriodo = 0.0, totalAVistaPeriodo = 0.0, totalCredPeriodo = 0.0;
                StringBuilder sbResumo = new StringBuilder("<html>");
                StringBuilder sbCred = new StringBuilder();

                try (PreparedStatement stmtTotais = conn.prepareStatement(sqlTotaisForma)) {
                    stmtTotais.setString(1, dInicioBr);
                    stmtTotais.setString(2, dFimBr);

                    try (ResultSet rsTotais = stmtTotais.executeQuery()) {
                        while (rsTotais.next()) {
                            String forma = rsTotais.getString("forma_tratada");
                            double total = rsTotais.getDouble("total");
                            dadosGraficoRecebimento.put(forma, total);

                            totalGeralPeriodo += total;
                            String txt = "<b>" + forma + ":</b> " + String.format("R$ %,.2f", total) + " &nbsp;|&nbsp; ";
                            if (ehCrediario(forma)) { totalCredPeriodo += total; sbCred.append(txt); }
                            else { totalAVistaPeriodo += total; sbResumo.append(txt); }
                        }
                    }
                }

                if (dadosGraficoRecebimento.isEmpty()) {
                    lblResumoRecebimentos.setText("Nenhum recebimento registrado no período.");
                } else {
                    // a vista -> subtotal -> crediario -> total geral
                    sbResumo.append("<font color='#0A2A4A'><b>SUBTOTAL À VISTA: ").append(String.format("R$ %,.2f", totalAVistaPeriodo)).append("</b></font>");
                    sbResumo.append(" &nbsp;&nbsp;+&nbsp;&nbsp; ").append(sbCred.length() > 0 ? sbCred.toString() : "<b>CREDIÁRIO:</b> R$ 0,00 &nbsp;|&nbsp; ");
                    sbResumo.append("<font color='#006600'><b>TOTAL GERAL: ").append(String.format("R$ %,.2f", totalGeralPeriodo)).append("</b></font></html>");
                    lblResumoRecebimentos.setText(sbResumo.toString());
                }

                // 3. Busca quantidades por produto
                try (PreparedStatement stmtQtd = conn.prepareStatement(sqlAgrupadoQtd)) {
                    stmtQtd.setString(1, dInicioBr);
                    stmtQtd.setString(2, dFimBr);

                    try (ResultSet rsQtd = stmtQtd.executeQuery()) {
                        while (rsQtd.next()) {
                            String prod = rsQtd.getString("produto");
                            double totalQtd = rsQtd.getDouble("total_qtd");
                            dadosGraficoQtd.put(prod.toUpperCase(), totalQtd);
                        }
                    }
                }

            } catch (Exception e) {
                model.addRow(new Object[]{"-", "Erro BD: " + e.getMessage(), 0, 0, 0, "-", "-", "-", "-", "-", "-"});
                lblResumoRecebimentos.setText("Erro ao carregar resumo: " + e.getMessage());
            }
        };

        btnFiltrar.addActionListener(e -> carregarDados.run());
        btnHoje.addActionListener(e -> {
            txtDataInicio.setText(dataHojeBr);
            txtDataFim.setText(dataHojeBr);
            carregarDados.run();
        });

        btnGraficoReceb.addActionListener(e -> {
            if (dadosGraficoRecebimento.isEmpty()) {
                JOptionPane.showMessageDialog(mainPanel, "Nenhum dado de recebimento encontrado para gerar o gráfico!", "Aviso", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            exibirJanelaGraficoRecebimentos(dadosGraficoRecebimento, txtDataInicio.getText().trim(), txtDataFim.getText().trim());
        });

        btnGraficoQtd.addActionListener(e -> {
            if (dadosGraficoQtd.isEmpty()) {
                JOptionPane.showMessageDialog(mainPanel, "Nenhum produto encontrado no período para gerar o gráfico!", "Aviso", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            exibirGraficoProdutosPorQuantidade(dadosGraficoQtd, txtDataInicio.getText().trim(), txtDataFim.getText().trim());
        });

        carregarDados.run();

        JPanel panelTabela = criarPainelRelatorio("RELATÓRIO DETALHADO DE PRODUTOS VENDIDOS", model, null);

        JPanel panelCentro = new JPanel(new BorderLayout(5, 5));
        panelCentro.add(panelTabela, BorderLayout.CENTER);
        panelCentro.add(panelRodape, BorderLayout.SOUTH);

        mainPanel.add(panelFiltro, BorderLayout.NORTH);
        mainPanel.add(panelCentro, BorderLayout.CENTER);

        return mainPanel;
    }

    // Gráfico 1: Recebimentos por Forma de Pagamento (Tela Maximizada e atalho ESC)
    private static void exibirJanelaGraficoRecebimentos(java.util.Map<String, Double> dados, String dInicio, String dFim) {
        JDialog dialog = new JDialog((java.awt.Frame) null, "Gráfico de Recebimentos por Forma de Pagamento (" + dInicio + " a " + dFim + ") [ESC: Fechar]", true);

        // CORREÇÃO: Define o tamanho para ocupar a tela inteira maximizada
        dialog.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
        dialog.setLocationRelativeTo(null);

        configurarAtalhoEsc(dialog);

        JPanel panelGrafico = new JPanel() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);

                int width = getWidth();
                int height = getHeight();
                int paddingBottom = 90;
                int paddingTop = 60;
                int paddingSides = 100;

                int barWidth = (width - (2 * paddingSides)) / Math.max(1, dados.size()) - 40;
                if (barWidth < 20) barWidth = 20;

                double maxValor = 0;
                for (double v : dados.values()) {
                    if (v > maxValor) maxValor = v;
                }
                if (maxValor == 0) maxValor = 1;

                g2.setColor(java.awt.Color.BLACK);
                g2.drawLine(paddingSides, height - paddingBottom, width - paddingSides, height - paddingBottom);
                g2.drawLine(paddingSides, paddingTop, paddingSides, height - paddingBottom);

                int x = paddingSides + 30;
                java.awt.Color[] cores = {
                        new java.awt.Color(46, 204, 113),
                        new java.awt.Color(52, 152, 219),
                        new java.awt.Color(155, 89, 182),
                        new java.awt.Color(241, 196, 15),
                        new java.awt.Color(230, 126, 34)
                };
                int corIndex = 0;

                for (java.util.Map.Entry<String, Double> entry : dados.entrySet()) {
                    double valor = entry.getValue();
                    int barHeight = (int) ((valor / maxValor) * (height - paddingBottom - paddingTop));

                    int y = height - paddingBottom - barHeight;

                    g2.setColor(cores[corIndex % cores.length]);
                    g2.fillRect(x, y, barWidth, barHeight);
                    g2.setColor(java.awt.Color.BLACK);
                    g2.drawRect(x, y, barWidth, barHeight);

                    String strValor = String.format("R$ %,.2f", valor);
                    g2.setFont(new Font("SansSerif", Font.BOLD, 13));
                    g2.drawString(strValor, x + (barWidth / 2) - (g2.getFontMetrics().stringWidth(strValor) / 2), y - 8);

                    String rotulo = entry.getKey().replaceAll("^F\\d+\\s*-\\s*", "");
                    g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
                    g2.drawString(rotulo, x + (barWidth / 2) - (g2.getFontMetrics().stringWidth(rotulo) / 2), height - paddingBottom + 25);

                    x += barWidth + 40;
                    corIndex++;
                }
            }
        };

        dialog.add(panelGrafico);
        dialog.setVisible(true);
    }

    // Gráfico 2: Produtos Mais Vendidos por Quantidade (Tela Maximizada e atalho ESC)
    private static void exibirGraficoProdutosPorQuantidade(java.util.Map<String, Double> dados, String dInicio, String dFim) {
        JDialog dialog = new JDialog((java.awt.Frame) null, "Produtos Mais Vendidos por Quantidade (" + dInicio + " a " + dFim + ") [ESC: Fechar]", true);

        dialog.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
        dialog.setLocationRelativeTo(null);

        configurarAtalhoEsc(dialog);

        JPanel panelGrafico = new JPanel() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);

                int width = getWidth();
                int height = getHeight();

                // Margem inferior para os rótulos inclinados
                int paddingBottom = 140;
                int paddingTop = 60;
                int paddingSides = 80;

                int barWidth = (width - (2 * paddingSides)) / Math.max(1, dados.size()) - 25;
                if (barWidth < 15) barWidth = 15;

                double maxQtd = 0;
                for (double q : dados.values()) {
                    if (q > maxQtd) maxQtd = q;
                }
                if (maxQtd == 0) maxQtd = 1;

                // Paleta de cores para cada coluna do gráfico
                java.awt.Color[] coresColunas = {
                        new java.awt.Color(52, 152, 219),  // Azul
                        new java.awt.Color(46, 204, 113),  // Verde
                        new java.awt.Color(155, 89, 182),  // Roxo
                        new java.awt.Color(241, 196, 15),  // Amarelo
                        new java.awt.Color(230, 126, 34),  // Laranja
                        new java.awt.Color(231, 76, 60),   // Vermelho
                        new java.awt.Color(26, 188, 156),  // Turquesa
                        new java.awt.Color(54, 163, 217),  // Azul Claro
                        new java.awt.Color(232, 67, 147),  // Rosa
                        new java.awt.Color(108, 92, 231)   // Índigo
                };

                // Eixos X e Y
                g2.setColor(java.awt.Color.BLACK);
                g2.drawLine(paddingSides, height - paddingBottom, width - paddingSides, height - paddingBottom);
                g2.drawLine(paddingSides, paddingTop, paddingSides, height - paddingBottom);

                int x = paddingSides + 15;
                int corIndex = 0;

                for (java.util.Map.Entry<String, Double> entry : dados.entrySet()) {
                    double qtd = entry.getValue();
                    int barHeight = (int) ((qtd / maxQtd) * (height - paddingBottom - paddingTop));

                    int y = height - paddingBottom - barHeight;

                    // Seleciona a cor individual da coluna
                    java.awt.Color corAtual = coresColunas[corIndex % coresColunas.length];

                    // Desenha a barra preenchida com a cor da coluna
                    g2.setColor(corAtual);
                    g2.fillRect(x, y, barWidth, barHeight);

                    // Borda da barra
                    g2.setColor(java.awt.Color.BLACK);
                    g2.drawRect(x, y, barWidth, barHeight);

                    // Texto com a quantidade acima da barra
                    String strQtd = String.format("%.0f un", qtd);
                    g2.setFont(new Font("SansSerif", Font.BOLD, 12));
                    g2.drawString(strQtd, x + (barWidth / 2) - (g2.getFontMetrics().stringWidth(strQtd) / 2), y - 6);

                    // --- DESENHO DO NOME DO PRODUTO INCLINADO EM 30 GRAUS ---
                    String nomeProd = entry.getKey();
                    if (nomeProd.length() > 25) {
                        nomeProd = nomeProd.substring(0, 23) + "..";
                    }

                    g2.setFont(new Font("SansSerif", Font.PLAIN, 11));

                    float posX = x + (barWidth / 2.0f);
                    float posY = height - paddingBottom + 15;

                    double anguloRadianos = Math.toRadians(30);

                    // Aplica rotação de 30 graus
                    g2.rotate(anguloRadianos, posX, posY);
                    g2.drawString(nomeProd, posX, posY);

                    // Restaura rotação
                    g2.rotate(-anguloRadianos, posX, posY);

                    x += barWidth + 25;
                    corIndex++; // Avança para a próxima cor da paleta
                }
            }
        };

        dialog.add(panelGrafico);
        dialog.setVisible(true);
    }

    // 3. NFE
    private static JPanel carregarPainelNFe() {
        String[] colunas = {"Num NFe", "Série", "Data/Hora", "Cliente / Destinatário", "Valor Total (R$)", "Status NFe"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);
        String sql = "SELECT numero_nfe, serie, data_emissao, cliente_nome, valor_total, status " +
                "FROM notas_fiscais WHERE tipo_doc = 'NFE' ORDER BY data_emissao DESC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                model.addRow(new Object[]{
                        rs.getString("numero_nfe"),
                        rs.getString("serie"),
                        util.DataBanco.ler(rs, "data_emissao"),
                        rs.getString("cliente_nome"),
                        String.format("R$ %,.2f", rs.getDouble("valor_total")),
                        rs.getString("status")
                });
            }
        } catch (Exception e) {
            model.addRow(new Object[]{"-", "-", "-", "Erro BD: " + e.getMessage(), 0, "-"});
        }

        return criarPainelRelatorio("RELATÓRIO DE NOTAS FISCAIS ELETRÔNICAS (NFe)", model, null);
    }

    // 4. NFCE
    private static JPanel carregarPainelNFCe() {
        String[] colunas = {"Num NFCe", "Caixa / PDV", "Data/Hora", "Chave Acesso", "Valor (R$)", "Status"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);
        String sql = "SELECT numero_nfce, num_caixa, data_emissao, chave_acesso, valor_total, status " +
                "FROM notas_fiscais WHERE tipo_doc = 'NFCE' ORDER BY data_emissao DESC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                model.addRow(new Object[]{
                        rs.getString("numero_nfce"),
                        rs.getInt("num_caixa"),
                        util.DataBanco.ler(rs, "data_emissao"),
                        rs.getString("chave_acesso"),
                        String.format("R$ %,.2f", rs.getDouble("valor_total")),
                        rs.getString("status")
                });
            }
        } catch (Exception e) {
            model.addRow(new Object[]{"-", 0, "-", "Erro BD: " + e.getMessage(), 0, "-"});
        }

        return criarPainelRelatorio("RELATÓRIO DE CUPONS FISCAIS (NFCe)", model, null);
    }

    // 5. TODOS OS CLIENTES
    private static JPanel carregarPainelClientesGeral() {
        String[] colunas = {"ID", "Nome / Razão Social", "CPF / CNPJ", "Telefone", "Cidade/UF", "Status"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);
        String sql = "SELECT id, nome, cpf_cnpj, telefone, cidade, estado, controle FROM cadastro ORDER BY nome ASC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                model.addRow(new Object[]{
                        rs.getInt("id"),
                        rs.getString("nome"),
                        rs.getString("cpf_cnpj"),
                        rs.getString("telefone"),
                        rs.getString("cidade") + "/" + rs.getString("estado"),
                        rs.getString("controle")
                });
            }
        } catch (Exception e) {
            model.addRow(new Object[]{0, "Erro BD: " + e.getMessage(), "-", "-", "-", "-"});
        }

        MouseAdapter eventoClique = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    JTable target = (JTable) e.getSource();
                    int row = target.getSelectedRow();
                    if (row != -1) {
                        Object idObj = target.getValueAt(row, 0);
                        if (idObj instanceof Integer) {
                            int idCliente = (Integer) idObj;
                            String nomeCliente = (String) target.getValueAt(row, 1);
                            exibirDetalhesCliente(target, idCliente, nomeCliente);
                        }
                    }
                }
            }
        };

        return criarPainelRelatorio("RELATÓRIO GERAL DE CLIENTES (DUPLO CLIQUE PARA VER COMPRAS)", model, eventoClique);
    }

    // 6. CLIENTES DEVEDORES
    private static JPanel carregarPainelDevedores() {
        String[] colunas = {"ID Cliente", "Nome do Cliente", "CPF/CNPJ", "Telefone", "Saldo Devedor (R$)"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);

        String sql = "SELECT c.id, c.nome, c.cpf_cnpj, c.telefone, " +
                "SUM(CASE WHEN cm.tipo_transacao = 'DEBITO' THEN cm.valor ELSE -cm.valor END) AS saldo " +
                "FROM cadastro c " +
                "JOIN crediario_movimento cm ON c.id = cm.id_cliente " +
                "GROUP BY c.id, c.nome, c.cpf_cnpj, c.telefone " +
                "HAVING saldo > 0.001 " +
                "ORDER BY saldo DESC";

        double totalGeral = 0.0;

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                int id = rs.getInt("id");
                String nome = rs.getString("nome");
                String cpf = rs.getString("cpf_cnpj");
                String tel = rs.getString("telefone");
                double saldo = rs.getDouble("saldo");
                totalGeral += saldo;

                model.addRow(new Object[]{
                        id,
                        nome.toUpperCase(),
                        cpf != null ? cpf : "-",
                        tel != null ? tel : "-",
                        String.format("R$ %,.2f", saldo)
                });
            }

            model.addRow(new Object[]{"-", "----------------------------------------", "------------", "------------", "--------------------"});
            model.addRow(new Object[]{"-", "TOTAL GERAL DE DÉBITOS EM ABERTO", "-", "-", String.format("R$ %,.2f", totalGeral)});

        } catch (Exception e) {
            model.addRow(new Object[]{0, "Erro BD: " + e.getMessage(), "-", "-", "R$ 0,00"});
        }

        MouseAdapter eventoClique = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    JTable target = (JTable) e.getSource();
                    int row = target.getSelectedRow();
                    if (row != -1) {
                        Object idObj = target.getValueAt(row, 0);
                        if (idObj instanceof Integer) {
                            int idCliente = (Integer) idObj;
                            String nomeCliente = (String) target.getValueAt(row, 1);
                            exibirDetalhesCliente(target, idCliente, nomeCliente);
                        }
                    }
                }
            }
        };

        return criarPainelRelatorio("RELATÓRIO DE CLIENTES DEVEDORES (DUPLO CLIQUE PARA DETALHES)", model, eventoClique);
    }

    // 7. EXTRATO CLIENTE
    private static JPanel carregarPainelExtratoCliente() {
        JPanel mainPanel = new JPanel(new BorderLayout(10, 10));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        String[] colunas = {"ID Mov.", "Data/Hora", "Cliente", "Tipo", "Nº Venda", "Valor (R$)", "Forma Pagto", "Usuário", "Observação"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);

        JPanel panelFiltro = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        panelFiltro.add(new JLabel("Filtrar por ID ou Nome do Cliente:"));
        JTextField txtFiltro = new JTextField(15);
        JButton btnBuscar = new JButton("Filtrar Extrato");
        JButton btnLimpar = new JButton("Mostrar Todos");

        panelFiltro.add(txtFiltro);
        panelFiltro.add(btnBuscar);
        panelFiltro.add(btnLimpar);

        Runnable buscarAcao = () -> {
            model.setRowCount(0);
            String termo = txtFiltro.getText().trim();
            String sql = "SELECT cm.id_movimento, cm.data_movimento, c.nome, cm.tipo_transacao, cm.id_venda, cm.valor, cm.forma_pagamento, cm.usuario, cm.observacao " +
                    "FROM crediario_movimento cm " +
                    "JOIN cadastro c ON c.id = cm.id_cliente ";

            if (!termo.isEmpty()) {
                sql += "WHERE c.id = ? OR c.nome LIKE ? ";
            }
            sql += "ORDER BY cm.id_movimento DESC";

            try (Connection conn = obterConexao();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                if (!termo.isEmpty()) {
                    int idInput = -1;
                    try { idInput = Integer.parseInt(termo); } catch (NumberFormatException ignored) {}
                    stmt.setInt(1, idInput);
                    stmt.setString(2, "%" + termo + "%");
                }

                ResultSet rs = stmt.executeQuery();
                while (rs.next()) {
                    model.addRow(new Object[]{
                            rs.getInt("id_movimento"),
                            util.DataBanco.ler(rs, "data_movimento"),
                            rs.getString("nome").toUpperCase(),
                            rs.getString("tipo_transacao"),
                            rs.getObject("id_venda") != null ? rs.getLong("id_venda") : "-",
                            String.format("R$ %,.2f", rs.getDouble("valor")),
                            rs.getString("forma_pagamento"),
                            rs.getString("usuario"),
                            rs.getString("observacao")
                    });
                }
            } catch (Exception ex) {
                model.addRow(new Object[]{0, "-", "Erro: " + ex.getMessage(), "-", "-", "0,00", "-", "-", "-"});
            }
        };

        btnBuscar.addActionListener(e -> buscarAcao.run());
        txtFiltro.addActionListener(e -> buscarAcao.run());
        btnLimpar.addActionListener(e -> {
            txtFiltro.setText("");
            buscarAcao.run();
        });

        buscarAcao.run();

        JPanel panelTabela = criarPainelRelatorio("EXTRATO DE MOVIMENTAÇÕES DO CREDIÁRIO", model, null);
        mainPanel.add(panelFiltro, BorderLayout.NORTH);
        mainPanel.add(panelTabela, BorderLayout.CENTER);

        return mainPanel;
    }

    private static void exibirDetalhesCliente(Component parent, int idCliente, String nomeCliente) {
        JDialog popup = new JDialog(getFrame(parent), "Histórico de Vendas (À Vista e Crediário) - Cliente: " + nomeCliente, true);
        popup.setSize(950, 500);
        popup.setLocationRelativeTo(parent);

        String[] colunas = {"Nº Venda", "Data/Hora", "Tipo / Origem", "Forma Pagto", "Valor Total (R$)", "Tipo Registro"};
        DefaultTableModel model = new DefaultTableModel(colunas, 0);

        String sql = "SELECT id AS id_transacao, data_venda AS data_mov, 'VENDA' AS origem, forma_pagamento, valor_total, " +
                "CASE WHEN /*CANCELADO*/ THEN 'PEDIDO CANCELADO' WHEN eh_crediario = 1 THEN 'CREDIÁRIO' ELSE 'À VISTA' END AS tipo_reg " +
                "FROM vendas WHERE id_cliente = ? " +
                "UNION ALL " +
                "SELECT cm.id_movimento AS id_transacao, cm.data_movimento AS data_mov, 'MOV. CREDIARIO' AS origem, " +
                "cm.forma_pagamento, cm.valor AS valor_total, cm.tipo_transacao AS tipo_reg " +
                "FROM crediario_movimento cm WHERE cm.id_cliente = ? AND cm.id_venda IS NULL " +
                "ORDER BY data_mov DESC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql.replace("/*CANCELADO*/",
                     cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)
                             ? cancelamento.CancelamentoRepository.condicaoCancelado("") : "1=0"))) {

            stmt.setInt(1, idCliente);
            stmt.setInt(2, idCliente);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    model.addRow(new Object[]{
                            rs.getLong("id_transacao"),
                            util.DataBanco.ler(rs, "data_mov"),
                            rs.getString("origem"),
                            rs.getString("forma_pagamento"),
                            String.format("R$ %,.2f", rs.getDouble("valor_total")),
                            rs.getString("tipo_reg")
                    });
                }
            }
        } catch (Exception e) {
            model.addRow(new Object[]{"-", "-", "Erro: " + e.getMessage(), "-", "0,00", "-"});
        }

        JTable table = new JTable(model);
        table.setRowHeight(22);
        JScrollPane scrollPane = new JScrollPane(table);

        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        JLabel lblInfo = new JLabel("Histórico Geral de Compras e Lançamentos de: " + nomeCliente + " (ID: " + idCliente + ")");
        lblInfo.setFont(new Font("SansSerif", Font.BOLD, 14));
        lblInfo.setForeground(new Color(10, 42, 74));

        panel.add(lblInfo, BorderLayout.NORTH);
        panel.add(scrollPane, BorderLayout.CENTER);

        popup.add(panel);
        popup.setVisible(true);
    }

    private static JPanel criarPainelRelatorio(String titulo, DefaultTableModel model, MouseAdapter mouseAdapter) {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JLabel lblTitulo = new JLabel(titulo, SwingConstants.CENTER);
        lblTitulo.setFont(new Font("SansSerif", Font.BOLD, 15));
        lblTitulo.setForeground(new Color(10, 42, 74));

        JTable table = new JTable(model);
        table.setRowHeight(22);

        if (mouseAdapter != null) {
            table.addMouseListener(mouseAdapter);
        }

        JScrollPane scrollPane = new JScrollPane(table);

        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 5));

        JButton btnExcel = new JButton("Exportar Excel (.xlsx)");
        btnExcel.setBackground(new Color(34, 139, 34));
        btnExcel.setForeground(Color.WHITE);
        btnExcel.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnExcel.addActionListener(e -> exportarExcel(table, titulo));

        JButton btnPDF = new JButton("Exportar PDF (.pdf)");
        btnPDF.setBackground(new Color(178, 34, 34));
        btnPDF.setForeground(Color.WHITE);
        btnPDF.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnPDF.addActionListener(e -> exportarPDF(table, titulo));

        JButton btnTXT = new JButton("Exportar TXT");
        btnTXT.setFont(new Font("SansSerif", Font.PLAIN, 12));
        btnTXT.addActionListener(e -> exportarTabelaParaTXT(table, titulo));

        panelBotoes.add(btnExcel);
        panelBotoes.add(btnPDF);
        panelBotoes.add(btnTXT);

        panel.add(lblTitulo, BorderLayout.NORTH);
        panel.add(scrollPane, BorderLayout.CENTER);
        panel.add(panelBotoes, BorderLayout.SOUTH);

        return panel;
    }

    private static void exportarExcel(JTable table, String titulo) {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Salvar Relatório em Excel");
        fileChooser.setSelectedFile(new File(titulo.replaceAll("[^a-zA-Z0-9]", "_") + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date()) + ".xlsx"));
        fileChooser.setFileFilter(new FileNameExtensionFilter("Arquivos Excel (*.xlsx)", "xlsx"));

        if (fileChooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
            File arquivo = fileChooser.getSelectedFile();
            if (!arquivo.getName().endsWith(".xlsx")) {
                arquivo = new File(arquivo.getAbsolutePath() + ".xlsx");
            }

            try (Workbook workbook = new XSSFWorkbook()) {
                Sheet sheet = workbook.createSheet("Relatório");

                org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
                headerFont.setBold(true);
                headerFont.setColor(IndexedColors.WHITE.getIndex());

                CellStyle headerStyle = workbook.createCellStyle();
                headerStyle.setFont(headerFont);
                headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
                headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                headerStyle.setAlignment(HorizontalAlignment.CENTER);

                Row headerRow = sheet.createRow(0);
                for (int col = 0; col < table.getColumnCount(); col++) {
                    Cell cell = headerRow.createCell(col);
                    cell.setCellValue(table.getColumnName(col));
                    cell.setCellStyle(headerStyle);
                }

                for (int row = 0; row < table.getRowCount(); row++) {
                    Row excelRow = sheet.createRow(row + 1);
                    for (int col = 0; col < table.getColumnCount(); col++) {
                        Object val = table.getValueAt(row, col);
                        excelRow.createCell(col).setCellValue(val != null ? val.toString() : "");
                    }
                }

                for (int col = 0; col < table.getColumnCount(); col++) {
                    sheet.autoSizeColumn(col);
                }

                try (FileOutputStream out = new FileOutputStream(arquivo)) {
                    workbook.write(out);
                }

                JOptionPane.showMessageDialog(null, "Relatório Excel gerado com sucesso!\n" + arquivo.getAbsolutePath(), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(null, "Erro ao exportar Excel: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static void exportarPDF(JTable table, String titulo) {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Salvar Relatório em PDF");
        fileChooser.setSelectedFile(new File(titulo.replaceAll("[^a-zA-Z0-9]", "_") + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date()) + ".pdf"));
        fileChooser.setFileFilter(new FileNameExtensionFilter("Arquivos PDF (*.pdf)", "pdf"));

        if (fileChooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
            File arquivo = fileChooser.getSelectedFile();
            if (!arquivo.getName().endsWith(".pdf")) {
                arquivo = new File(arquivo.getAbsolutePath() + ".pdf");
            }

            Document document = new Document(PageSize.A4.rotate(), 20, 20, 20, 20);

            try {
                PdfWriter.getInstance(document, new FileOutputStream(arquivo));
                document.open();

                com.itextpdf.text.Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, BaseColor.DARK_GRAY);
                Paragraph pTitulo = new Paragraph(titulo, titleFont);
                pTitulo.setAlignment(Element.ALIGN_CENTER);
                pTitulo.setSpacingAfter(10);
                document.add(pTitulo);

                com.itextpdf.text.Font dateFont = FontFactory.getFont(FontFactory.HELVETICA, 9, BaseColor.GRAY);
                Paragraph pData = new Paragraph("Emissão: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()), dateFont);
                pData.setAlignment(Element.ALIGN_RIGHT);
                pData.setSpacingAfter(15);
                document.add(pData);

                PdfPTable pdfTable = new PdfPTable(table.getColumnCount());
                pdfTable.setWidthPercentage(100);

                com.itextpdf.text.Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, BaseColor.WHITE);
                BaseColor headerBgColor = new BaseColor(30, 80, 130);

                for (int col = 0; col < table.getColumnCount(); col++) {
                    PdfPCell cell = new PdfPCell(new Phrase(table.getColumnName(col), headerFont));
                    cell.setBackgroundColor(headerBgColor);
                    cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                    pdfTable.addCell(cell);
                }

                com.itextpdf.text.Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, BaseColor.BLACK);
                for (int row = 0; row < table.getRowCount(); row++) {
                    for (int col = 0; col < table.getColumnCount(); col++) {
                        Object val = table.getValueAt(row, col);
                        PdfPCell cell = new PdfPCell(new Phrase(val != null ? val.toString() : "", cellFont));
                        pdfTable.addCell(cell);
                    }
                }

                document.add(pdfTable);
                document.close();

                JOptionPane.showMessageDialog(null, "Relatório PDF gerado com sucesso!\n" + arquivo.getAbsolutePath(), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(null, "Erro ao exportar PDF: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static void exportarTabelaParaTXT(JTable table, String titulo) {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Salvar Relatório em TXT");
        if (fileChooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
            File file = fileChooser.getSelectedFile();
            if (!file.getName().endsWith(".txt")) {
                file = new File(file.getAbsolutePath() + ".txt");
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file))) {
                out.println("=================================================================");
                out.println("        " + titulo);
                out.println("=================================================================");

                for (int col = 0; col < table.getColumnCount(); col++) {
                    out.print(table.getColumnName(col) + "\t|\t");
                }
                out.println("\n-----------------------------------------------------------------");

                for (int row = 0; row < table.getRowCount(); row++) {
                    for (int col = 0; col < table.getColumnCount(); col++) {
                        out.print(table.getValueAt(row, col) + "\t|\t");
                    }
                    out.println();
                }
                JOptionPane.showMessageDialog(null, "Relatório TXT exportado com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(null, "Erro ao exportar TXT: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static Frame getFrame(Component comp) {
        if (comp == null) return null;
        if (comp instanceof Frame) return (Frame) comp;
        return getFrame(comp.getParent());
    }
}