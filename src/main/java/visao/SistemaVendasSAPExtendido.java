package visao;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;

/*filtrarProdutosMateriaisEstoque*/

public class SistemaVendasSAPExtendido extends SistemaVendasSAP {

    protected String ipTerminalLocal;
    protected boolean ehAdmin;
    protected JTable gridPreVendasAtivas;
    protected DefaultTableModel modelPreVendas;

    // Dados do Cliente Selecionado em Memória
    protected Integer idClienteSelecionado = 1;
    protected String nomeClienteSelecionado = "CONSUMIDOR / BALCAO";
    protected double limiteCreditoCliente = 0.0;
    protected double saldoDevedorCliente = 0.0;
    protected String statusCliente = "LIBERADO";

    protected String formaPagamentoEscolhida = "Dinheiro";
    protected String tipoDocumentoEscolhido = "Cupom Fiscal";

    private final Map<Long, Double> quantidadesAnterioresGrid = new HashMap<>();
    private final Map<Long, Double> precosOriginaisGrid = new HashMap<>();
    private boolean sincronizandoBanco = false;

    protected Integer idCaixaAtual = null;

    /**
     * Ligado pelo módulo de Orçamentos: na próxima abertura da Tela de Vendas a pré-venda
     * deste terminal é carregada direto, sem a pergunta "Continuar Pré-Venda".
     */
    public static volatile boolean CARREGAR_PRE_VENDA_SEM_PERGUNTAR = false;

    // Pedidos finalizados / documentos fiscais
    protected PainelPedidosFinalizados painelPedidosFinalizados;
    protected long ultimoIdVendaGerado = -1;

    /** Tela de Vendas aberta neste computador (para o Orçamento avisar quando tirar itens da pré-venda). */
    private static volatile java.lang.ref.WeakReference<SistemaVendasSAPExtendido> telaAberta =
            new java.lang.ref.WeakReference<>(null);

    /**
     * Chamado pelo Orçamento depois de "Voltar para Orçamento": a pré-venda deste terminal mudou no banco
     * (o estoque já foi devolvido lá). Recarrega os itens da tela a partir do banco, SEM mexer no estoque.
     */
    public static void recarregarPreVendaSeAberta() {
        SistemaVendasSAPExtendido t = telaAberta.get();
        if (t == null) return;
        SwingUtilities.invokeLater(() -> {
            try {
                t.carregarItensPreVendaBanco(t.ipTerminalLocal);
                t.recarregarGridMateriaisEstoque();
                t.carregarPreVendasAtivasDoBanco();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    public SistemaVendasSAPExtendido(String usuario, boolean ehAdmin) {
        super();
        telaAberta = new java.lang.ref.WeakReference<>(this);
        this.usuarioLogado = usuario;
        this.ehAdmin = ehAdmin;

        this.ipTerminalLocal = obterIpLocal();
        setTitle("AGGM SD - Vendas & Pré-Vendas [" + usuario + "] - IP: " + ipTerminalLocal);
        setLocationRelativeTo(null);

        garantirEstruturaGridItens();
        configurarAtalhoExclusaoItem();
        configurarBotaoRemoverItem();
        configurarBotaoNovaVenda();
        configurarF9ItemSemValor();
        configurarBotaoFaturarConsignado();
        configurarListenerMudancaGrid();
        configurarSetasQuantidade();
        configurarEventoBuscaCliente();

        configurarAtalhoF12Fechamento();
        configurarAtalhoF10Monitor();
        configurarF10ProdutoComprar();

        montarPainelLateralPreVendas();

        carregarPreVendasAtivasDoBanco();
        recuperarPreVendaAbertaDoIpLocal();
        iniciarAtualizacaoAutomaticaProdutos();
        configurarBotaoConsumidorPadrao();
        configurarListenersCamposCliente();

        SwingUtilities.invokeLater(() -> {
            if (this.idClienteSelecionado == null || this.idClienteSelecionado == 1) {
                carregarClientePadrao();
            }
        });
    }

    private void configurarBotaoConsumidorPadrao() {
        JButton btnConsumidor = localizarBotao(this.getContentPane(), "Usar Consumidor Padrão");
        if (btnConsumidor != null) {
            for (ActionListener al : btnConsumidor.getActionListeners()) {
                btnConsumidor.removeActionListener(al);
            }
            btnConsumidor.addActionListener(e -> {
                carregarClientePadrao();
                salvarPreVendaNoBanco();
            });
        }
    }

    private void configurarListenersCamposCliente() {
        if (txtCpfCnpj != null) {
            txtCpfCnpj.addActionListener(e -> {
                String valor = txtCpfCnpj.getText().trim();
                if (!valor.isEmpty()) {
                    boolean achou = buscarClientePorCpfCnpj(valor);
                    // CNPJ que ainda não está no cadastro: oferece trazer a ficha preenchida da Receita
                    if (!achou && consulta.DialogoConsultaCnpj.isCnpjCompleto(valor)
                            && JOptionPane.showConfirmDialog(this,
                                    "Este CNPJ não está no cadastro de clientes.\nConsultar na Receita Federal e preencher a ficha?",
                                    "Cliente novo", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                        idClienteCarregadoNaFicha = 0;
                        consultarReceitaParaFicha();
                    }
                    salvarPreVendaNoBanco();
                }
            });
        }
    }

    public Connection obterConexao() throws Exception {
        return util.Conexao.getConexao(); // configuracao.xml (sem endereco fixo)
    }

    private String obterIpLocal() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private void garantirEstruturaGridItens() {
        if (tableModelItens != null) {
            boolean temObs = false;
            for (int i = 0; i < tableModelItens.getColumnCount(); i++) {
                if ("Observação".equalsIgnoreCase(tableModelItens.getColumnName(i))) {
                    temObs = true;
                    break;
                }
            }
            if (!temObs) {
                tableModelItens.addColumn("Observação");
            }
            // Controle / Produto / EAN depois da Observação (não altera os índices usados no código)
            garantirColunasIdentificacao();
        }
        // 1.31.4: colunas do tipo do item sem valor (pre_vendas.TIPO_ITEM / itens_venda.tipo_item)
        try (Connection c = obterConexao()) {
            fiscal.ItemEspecial.garantirColunas(c);
        } catch (Exception e) {
            System.err.println("[PDV] Colunas do item sem valor: " + e.getMessage());
        }
    }

    /** 1.31.4: ao carregar a pré-venda do banco, a última linha incluída recebe o tipo do item sem valor. */
    private void definirTipoSemValorAoCarregar(DefaultTableModel model, String tipo) {
        String t = fiscal.ItemEspecial.normalizar(tipo);
        int col = getIndiceColunaObservacao();
        if (t.isEmpty() || model == null || col < 0 || model.getRowCount() == 0) return;
        model.setValueAt(t, model.getRowCount() - 1, col);
    }

    /**
     * 1.31.4: F9 (e o botão ao lado do Remover Item): o item selecionado do pedido vira BRINDE, BONIFICADO, TROCA
     * ou CONSIGNADO e fica com valor zero. O estoque continua baixado. Na nota o item não vai (vai nas observações);
     * na Ordem de Entrega sai na linha do produto.
     */
    private void configurarF9ItemSemValor() {
        JRootPane rootPane = this.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0), "F9_ITEM_SEM_VALOR");
        rootPane.getActionMap().put("F9_ITEM_SEM_VALOR", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                marcarItemSemValor();
            }
        });

        JButton btnRemover = localizarBotao(this.getContentPane(), "Remover Item");
        if (btnRemover == null || btnRemover.getParent() == null) return;
        String texto = "F9 Brinde / Troca / Bonificado";
        if (localizarBotao(this.getContentPane(), texto) != null) return;
        JButton btn = new JButton(texto);
        estilarBotao(btn, new Color(110, 50, 150));
        btn.setToolTipText("Item selecionado sem valor: brinde, bonificado, troca ou consignado");
        btn.addActionListener(e -> marcarItemSemValor());
        Container painel = btnRemover.getParent();
        int pos = painel.getComponentCount();
        for (int i = 0; i < painel.getComponentCount(); i++) {
            if (painel.getComponent(i) == btnRemover) { pos = i + 1; break; }
        }
        painel.add(btn, pos);
        painel.revalidate();
        painel.repaint();
    }

    /** 1.31.5: botões de ação da tela de vendas 15% maiores (letra e espaço interno). */
    private static final float AUMENTO_BOTOES = 1.15f;
    private static final String TXT_FATURAR_CONSIGNADO = "Faturar Consignado";

    private void aumentarBotao(JButton b) {
        if (b == null || Boolean.TRUE.equals(b.getClientProperty("aumentado131_5"))) return;
        Font f = b.getFont();
        b.setFont(f.deriveFont(Math.round(f.getSize2D() * AUMENTO_BOTOES * 2f) / 2f));
        Insets m = b.getMargin();
        if (m == null) m = new Insets(2, 14, 2, 14);
        b.setMargin(new Insets(Math.round(m.top * AUMENTO_BOTOES) + 2, Math.round(m.left * AUMENTO_BOTOES),
                Math.round(m.bottom * AUMENTO_BOTOES) + 2, Math.round(m.right * AUMENTO_BOTOES)));
        b.putClientProperty("aumentado131_5", Boolean.TRUE);
    }

    /**
     * 1.31.5: botão "Faturar Consignado" (1.31.6: na mesma linha) junto dos botões Nova Venda / Remover Item / F9 / Finalizar:
     * lista todos os pedidos com consignado em aberto para faturar o que o cliente pagou (vira venda do dia)
     * e devolver ao estoque o que voltou. Também deixa os quatro botões 15% maiores.
     */
    private void configurarBotaoFaturarConsignado() {
        JButton btnRemover = localizarBotao(this.getContentPane(), "Remover Item");
        if (btnRemover == null || btnRemover.getParent() == null) return;
        for (String t : new String[]{"Nova Venda (F1)", "Remover Item", "F9 Brinde / Troca / Bonificado", "Finalizar Venda (F12)"}) {
            aumentarBotao(localizarBotao(this.getContentPane(), t));
        }
        if (localizarBotao(this.getContentPane(), TXT_FATURAR_CONSIGNADO) != null) return;

        JButton btn = new JButton(TXT_FATURAR_CONSIGNADO);
        estilarBotao(btn, new Color(0, 105, 120));
        aumentarBotao(btn);
        btn.setToolTipText("Pedidos com consignado em aberto: faturar o que o cliente pagou e devolver ao estoque o que voltou");
        btn.addActionListener(e -> FaturarItensSemValor.abrirListaConsignados(this));

        // 1.31.6: na MESMA linha dos outros botões, antes do Nova Venda (o Finalizar continua por último)
        Container painel = btnRemover.getParent();
        JButton btnNova = localizarBotao(this.getContentPane(), "Nova Venda (F1)");
        int pos = 0;
        if (btnNova != null && btnNova.getParent() == painel) {
            for (int i = 0; i < painel.getComponentCount(); i++) {
                if (painel.getComponent(i) == btnNova) { pos = i; break; }
            }
        } else {
            for (int i = 0; i < painel.getComponentCount(); i++) {
                if (painel.getComponent(i) == btnRemover) { pos = i; break; }
            }
        }
        painel.add(btn, pos);
        painel.revalidate();
        painel.repaint();
        ajustarRodapeTotal(painel);
    }

    /**
     * 1.31.7: com os 5 botões na mesma linha, o "TOTAL DO PEDIDO" ficava cortado (os botões passavam por cima).
     * Se não couber tudo na largura da janela, o total sobe para a linha de cima, à esquerda; cabendo, volta ao lado.
     */
    private void ajustarRodapeTotal(Container painelBotoes) {
        Container pai = painelBotoes.getParent();
        if (lblTotalPedido == null || pai == null || lblTotalPedido.getParent() != pai
                || !(pai.getLayout() instanceof BorderLayout)) {
            // rodapé diferente do esperado: o Converter em Orçamento vai junto dos outros botões
            if (btnConverterOrcamento != null && btnConverterOrcamento.getParent() == null) painelBotoes.add(btnConverterOrcamento, 0);
            return;
        }
        // 1.36.0: linha de cima do rodapé: o TOTAL (quando não cabe ao lado dos botões) à esquerda
        // e o "Converter em Orçamento" à direita
        final JPanel linhaDeCima = new JPanel(new BorderLayout(8, 0));
        linhaDeCima.setOpaque(false);
        if (btnConverterOrcamento != null) linhaDeCima.add(btnConverterOrcamento, BorderLayout.EAST);
        pai.add(linhaDeCima, BorderLayout.NORTH);
        final Runnable ajustar = () -> {
            int precisa = lblTotalPedido.getPreferredSize().width + painelBotoes.getPreferredSize().width + 20;
            boolean cabe = pai.getWidth() <= 0 || pai.getWidth() >= precisa;
            boolean emCima = lblTotalPedido.getParent() == linhaDeCima;
            if (cabe != emCima) return;
            lblTotalPedido.getParent().remove(lblTotalPedido);
            if (cabe) pai.add(lblTotalPedido, BorderLayout.WEST);
            else linhaDeCima.add(lblTotalPedido, BorderLayout.WEST);
            pai.revalidate();
            pai.repaint();
        };
        pai.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { ajustar.run(); }
            @Override public void componentShown(java.awt.event.ComponentEvent e) { ajustar.run(); }
        });
        // o valor cresce (R$ 9,00 -> R$ 1.250,00): o texto fica mais largo
        lblTotalPedido.addPropertyChangeListener("text", e -> SwingUtilities.invokeLater(ajustar));
        SwingUtilities.invokeLater(ajustar);
    }

    private void marcarItemSemValor() {
        JTable tabela = localizarTabelaItens(getContentPane());
        if (tabela == null || tableModelItens == null || tableModelItens.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Lance o produto no pedido e depois aperte F9 com ele selecionado.",
                    "Brinde / Troca / Bonificado", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        int linhaView = tabela.getSelectedRow();
        if (linhaView < 0) linhaView = 0;   // sem seleção: o último item lançado (fica no topo)
        int row = tabela.convertRowIndexToModel(linhaView);
        int colObs = getIndiceColunaObservacao();
        if (row < 0 || colObs < 0) return;

        String atual = tipoItemSemValor(row);
        Object desc = tableModelItens.getValueAt(row, 2);
        java.util.List<String> opcoes = new java.util.ArrayList<>(java.util.Arrays.asList(fiscal.ItemEspecial.TIPOS));
        if (!atual.isEmpty()) opcoes.add("Voltar ao preço normal");
        opcoes.add("Cancelar");
        String msg = "<html><b>" + (desc == null ? "" : desc.toString().replace("<", "&lt;")) + "</b><br>"
                + "Qtd: " + tableModelItens.getValueAt(row, 3)
                + (atual.isEmpty() ? "" : "<br>Hoje está como: <b>" + atual + "</b>")
                + "<br><br>O item fica no pedido com <b>valor zero</b> (o estoque continua baixado).<br>"
                + "Na nota fiscal ele não vai como item: vai escrito nas observações.<br>"
                + "Na Ordem de Entrega sai na linha do produto.</html>";
        int esc = JOptionPane.showOptionDialog(this, msg, "F9 - Item sem valor", JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, opcoes.toArray(), opcoes.get(0));
        if (esc < 0 || "Cancelar".equals(opcoes.get(esc))) return;
        String escolha = opcoes.get(esc);

        if (escolha.startsWith("Voltar")) {
            tableModelItens.setValueAt("", row, colObs);
            Object[] prod = buscarProdutoPorCodigo(String.valueOf(tableModelItens.getValueAt(row, 1)));
            double preco = 0.0;
            if (prod != null) {
                preco = (Double) prod[4];
                if (preco <= 0) preco = (Double) prod[3];
            }
            tableModelItens.setValueAt(String.format("%.2f", preco), row, 5);
        } else {
            // primeiro o tipo (a linha deixa de ser conferida pelo preço), depois o valor zero
            tableModelItens.setValueAt(escolha, row, colObs);
            tableModelItens.setValueAt(String.format("%.2f", 0.0), row, 5);
        }
        tabela.repaint();
        int v = tabela.convertRowIndexToView(row);
        if (v >= 0) tabela.setRowSelectionInterval(v, v);
    }

    public void abrirMonitorVendas() {
        MonitorVendasTempoReal monitor = new MonitorVendasTempoReal(this);
        PainelProdutosControlados.instalarNoMonitor(monitor, usuarioLogado); // ícones das chopeiras
        monitor.setVisible(true);
    }

    private void configurarAtalhoF10Monitor() {
        JRootPane rootPane = this.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0), "ABRIR_MONITOR_F10");
        rootPane.getActionMap().put("ABRIR_MONITOR_F10", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                abrirMonitorVendas();
            }
        });
    }

    // =====================================================================
    // F10 sobre a linha do produto: marca o produto para COMPRAR (relatorio Produtos a Comprar).
    // A tecla vale na grade de produtos da pesquisa e na grade de itens do pedido; fora delas o F10
    // continua abrindo o Monitor de vendas (o atalho da grade tem preferencia sobre o da janela).
    // =====================================================================
    private void configurarF10ProdutoComprar() {
        AbstractAction marcar = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (e.getSource() instanceof JTable) marcarProdutoParaComprar((JTable) e.getSource());
            }
        };
        if (getTitle() != null && !getTitle().contains("Comprar")) setTitle(getTitle() + "   |   F10 na grade: Produto a Comprar");
        for (JTable t : new JTable[]{gridProdutos}) {
            if (t != null) t.setToolTipText("F10 sobre a linha: marca o produto para comprar");
        }
        KeyStroke f10 = KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0);
        JTable itens = gridItensPedido != null ? gridItensPedido : localizarTabelaItens(getContentPane());
        for (JTable t : new JTable[]{gridProdutos, itens}) {
            if (t == null) continue;
            t.getInputMap(JComponent.WHEN_FOCUSED).put(f10, "MARCAR_PRODUTO_COMPRAR");
            t.getActionMap().put("MARCAR_PRODUTO_COMPRAR", marcar);
        }
    }

    private void marcarProdutoParaComprar(JTable t) {
        int v = t.getSelectedRow();
        if (v < 0) {
            JOptionPane.showMessageDialog(this, "Selecione a linha do produto e aperte F10.", "Produtos a comprar",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int r = t.convertRowIndexToModel(v);
        javax.swing.table.TableModel m = t.getModel();
        final int controle;
        final String codigo, descricao;
        BigDecimal estoque = null;
        try {
            if (m == tableModelProdutos) {
                // Descricao, Preco Venda, Preco Min., Estoque, Controle, Cod. Produto, EAN, ...
                controle = Integer.parseInt(String.valueOf(m.getValueAt(r, 4)).trim());
                codigo = String.valueOf(m.getValueAt(r, 5) == null ? "" : m.getValueAt(r, 5)).trim();
                descricao = String.valueOf(m.getValueAt(r, 0)).trim();
                estoque = numero(m.getValueAt(r, 3));
            } else {
                // Item, Controle, Descricao do Material, Qtd, ...
                controle = Integer.parseInt(String.valueOf(m.getValueAt(r, 1)).trim());
                codigo = "";
                descricao = String.valueOf(m.getValueAt(r, 2)).trim();
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível identificar o produto desta linha.", "Produtos a comprar",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        final BigDecimal est = estoque;
        final String usuario = usuarioLogado;
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                compras.ProdutoComprarRepository repo = new compras.ProdutoComprarRepository();
                compras.ProdutoComprarRepository.Item ja = repo.pendente(controle);
                if (ja != null) return new Object[]{ja, 0};
                String cod = codigo;
                if (cod.isEmpty()) {
                    try (Connection c = obterConexao(); PreparedStatement ps = c.prepareStatement(
                            "SELECT codigo_produto FROM produtos WHERE controle = ?")) {
                        ps.setInt(1, controle);
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) cod = String.valueOf(rs.getObject(1)); }
                    } catch (Exception ignorado) { }
                }
                repo.marcar(controle, cod, descricao, est, usuario, "VENDAS");
                return new Object[]{null, repo.totalPendentes()};
            }
            @Override protected void done() {
                try {
                    Object[] res = get();
                    compras.ProdutoComprarRepository.Item ja = (compras.ProdutoComprarRepository.Item) res[0];
                    if (ja != null) {
                        int op = JOptionPane.showConfirmDialog(SistemaVendasSAPExtendido.this, descricao
                                + "\njá está na lista de produtos a comprar"
                                + (ja.marcadoEm == null ? "" : " (marcado em " + new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm")
                                .format(ja.marcadoEm) + (ja.marcadoPor.isEmpty() ? "" : " por " + ja.marcadoPor) + ")")
                                + ".\n\nTirar da lista?", "Produtos a comprar", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                        if (op == JOptionPane.YES_OPTION) {
                            new compras.ProdutoComprarRepository().desmarcar(controle);
                            avisoRapido("Retirado da lista de compras: " + descricao, t);
                        }
                    } else {
                        avisoRapido("✔ Marcado para COMPRAR: " + descricao + "   (" + res[1] + " na lista)", t);
                    }
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(SistemaVendasSAPExtendido.this, "Não foi possível marcar o produto:\n"
                            + c.getMessage(), "Produtos a comprar", JOptionPane.ERROR_MESSAGE);
                }
                t.requestFocusInWindow();
            }
        }.execute();
    }

    /** Aviso que some sozinho (nao para o vendedor): faixa verde sobre a grade por 2 segundos. */
    private void avisoRapido(String texto, JComponent perto) {
        JWindow w = new JWindow(this);
        JLabel l = new JLabel(texto);
        l.setOpaque(true);
        l.setBackground(new Color(0x2E, 0x7D, 0x32));
        l.setForeground(Color.WHITE);
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() + 2f));
        l.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
        w.getContentPane().add(l);
        w.pack();
        try {
            Point p = perto.getLocationOnScreen();
            Rectangle vis = perto.getVisibleRect();
            w.setLocation(p.x + Math.max(0, (vis.width - w.getWidth()) / 2), p.y + vis.y + 8);
        } catch (Exception e) {
            w.setLocationRelativeTo(this);
        }
        w.setVisible(true);
        javax.swing.Timer timer = new javax.swing.Timer(2000, e -> w.dispose());
        timer.setRepeats(false);
        timer.start();
    }

    private static BigDecimal numero(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return new BigDecimal(v.toString());
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        if (s.contains(",")) s = s.replace(".", "").replace(',', '.');
        try { return new BigDecimal(s); } catch (Exception e) { return null; }
    }

    public void carregarItensPreVendaBanco(String ipTerminal) {
        String sql = "SELECT ID_PRE_VENDA, COD_PRODUTO, DESCRICAO, QUANTIDADE, UNIDADE, PRECO_UNITARIO, VALOR_TOTAL, COD_CLIENTE, TIPO_ITEM " +
                "FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO' ORDER BY ID_PRE_VENDA ASC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, ipTerminal);
            try (ResultSet rs = stmt.executeQuery()) {
                DefaultTableModel model = tableModelItens;
                if (model == null) {
                    JTable t = localizarTabelaItens(getContentPane());
                    if (t != null) model = (DefaultTableModel) t.getModel();
                }

                if (model != null) {
                    sincronizandoBanco = true;

                    model.setRowCount(0);
                    quantidadesAnterioresGrid.clear();
                    precosOriginaisGrid.clear();

                    int itemNum = 1;
                    String codClienteEncontrado = null;

                    while (rs.next()) {
                        if (codClienteEncontrado == null) {
                            codClienteEncontrado = rs.getString("COD_CLIENTE");
                        }

                        long codProd = rs.getLong("COD_PRODUTO");
                        double qtd = rs.getDouble("QUANTIDADE");
                        double preco = rs.getDouble("PRECO_UNITARIO");

                        // Preço Tab. vem do cadastro do produto (antes ia a unidade nesta coluna)
                        Object[] prodBase = buscarProdutoPorCodigo(String.valueOf(codProd));
                        double precoTab = prodBase != null ? (Double) prodBase[3] : preco;
                        java.math.BigDecimal totalLinha = rs.getBigDecimal("VALOR_TOTAL");
                        model.addRow(new Object[]{
                                itemNum++,
                                codProd,
                                rs.getString("DESCRICAO"),
                                qtd,
                                String.format("%.2f", precoTab),
                                String.format("%.2f", preco),
                                String.format("%.2f", totalLinha != null ? totalLinha.doubleValue() : qtd * preco)
                        });

                        quantidadesAnterioresGrid.put(codProd, qtd);
                        precosOriginaisGrid.put(codProd, preco);
                        definirTipoSemValorAoCarregar(model, rs.getString("TIPO_ITEM"));
                    }

                    if (codClienteEncontrado != null && !codClienteEncontrado.trim().isEmpty()) {
                        try {
                            int id = Integer.parseInt(codClienteEncontrado.trim());
                            buscarClienteNoBanco(id);
                        } catch (Exception ignored) {
                            carregarClientePadrao();
                        }
                    } else {
                        carregarClientePadrao();
                    }

                    atualizarObservacoesTodasLinhas();
                    preencherIdentificacaoTodasLinhas();
                    atualizarTotalVenda();
                    sincronizandoBanco = false;
                }
            }
        } catch (Exception e) {
            sincronizandoBanco = false;
            e.printStackTrace();
        }
    }

    public void carregarItensPreVendaBanco(String ipTerminal, String codCliente, java.sql.Timestamp dataHora) {
        String sql = "SELECT ID_PRE_VENDA, COD_PRODUTO, DESCRICAO, QUANTIDADE, UNIDADE, PRECO_UNITARIO, VALOR_TOTAL, TIPO_ITEM " +
                "FROM pre_vendas " +
                "WHERE IP_TERMINAL = ? " +
                "  AND COD_CLIENTE = ? " +
                "  AND DATA_HORA = ? " +
                "  AND STATUS = 'EM_DIGITACAO' " +
                "ORDER BY ID_PRE_VENDA ASC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, ipTerminal);
            stmt.setString(2, codCliente);
            stmt.setTimestamp(3, dataHora);

            try (ResultSet rs = stmt.executeQuery()) {
                DefaultTableModel model = tableModelItens;
                if (model == null) {
                    JTable t = localizarTabelaItens(getContentPane());
                    if (t != null) model = (DefaultTableModel) t.getModel();
                }

                if (model != null) {
                    sincronizandoBanco = true;
                    model.setRowCount(0);
                    quantidadesAnterioresGrid.clear();
                    precosOriginaisGrid.clear();

                    int itemNum = 1;

                    while (rs.next()) {
                        long codProd = rs.getLong("COD_PRODUTO");
                        double qtd = rs.getDouble("QUANTIDADE");
                        double preco = rs.getDouble("PRECO_UNITARIO");

                        // Preço Tab. vem do cadastro do produto (antes ia a unidade nesta coluna)
                        Object[] prodBase = buscarProdutoPorCodigo(String.valueOf(codProd));
                        double precoTab = prodBase != null ? (Double) prodBase[3] : preco;
                        java.math.BigDecimal totalLinha = rs.getBigDecimal("VALOR_TOTAL");
                        model.addRow(new Object[]{
                                itemNum++,
                                codProd,
                                rs.getString("DESCRICAO"),
                                qtd,
                                String.format("%.2f", precoTab),
                                String.format("%.2f", preco),
                                String.format("%.2f", totalLinha != null ? totalLinha.doubleValue() : qtd * preco)
                        });

                        quantidadesAnterioresGrid.put(codProd, qtd);
                        precosOriginaisGrid.put(codProd, preco);
                        definirTipoSemValorAoCarregar(model, rs.getString("TIPO_ITEM"));
                    }

                    if (codCliente != null && !codCliente.trim().isEmpty()) {
                        try {
                            int id = Integer.parseInt(codCliente.trim());
                            buscarClienteNoBanco(id);
                        } catch (Exception ignored) {
                            carregarClientePadrao();
                        }
                    } else {
                        carregarClientePadrao();
                    }

                    atualizarObservacoesTodasLinhas();
                    preencherIdentificacaoTodasLinhas();
                    atualizarTotalVenda();
                    sincronizandoBanco = false;
                }
            }
        } catch (Exception e) {
            sincronizandoBanco = false;
            e.printStackTrace();
            JOptionPane.showMessageDialog(this,
                    "Erro ao carregar itens da pré-venda: " + e.getMessage(),
                    "Erro SQL",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    public void carregarClientePadrao() {
        this.idClienteSelecionadoVenda = 1;
        this.idClienteCarregadoNaFicha = 1;
        this.idClienteSelecionado = 1;
        this.nomeClienteSelecionado = "CONSUMIDOR / BALCAO";

        String sql = "SELECT * FROM cadastro WHERE id = 1 OR controle = '1' LIMIT 1";
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                preencherDadosClienteResultSet(rs);
            } else {
                aplicarClientePadraoCampos();
            }
        } catch (Exception e) {
            aplicarClientePadraoCampos();
        }
    }

    private void aplicarClientePadraoCampos() {
        if (txtCliCodigo != null) txtCliCodigo.setText("1");
        if (txtCliNome != null) txtCliNome.setText("CONSUMIDOR / BALCAO");
        if (txtCliDoc != null) txtCliDoc.setText("");
        if (txtNome != null) txtNome.setText("CONSUMIDOR / BALCAO");
        if (txtCpfCnpj != null) txtCpfCnpj.setText("");
        if (txtTelefone != null) txtTelefone.setText("");
        if (txtEmail != null) txtEmail.setText("");
        if (txtEndereco != null) txtEndereco.setText("");
        if (txtBairro != null) txtBairro.setText("");
        if (txtCidade != null) txtCidade.setText("");
        if (txtEstado != null) txtEstado.setText("");
        if (txtCep != null) txtCep.setText("");
    }

    public void carregarClienteNaAbertura() {
        if (this.idClienteSelecionadoVenda > 1) {
            String sql = "SELECT * FROM cadastro WHERE id = ?";
            try (Connection conn = obterConexao();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setInt(1, this.idClienteSelecionadoVenda);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        preencherDadosClienteResultSet(rs);
                        return;
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        carregarClientePadrao();
    }

    public void buscarClienteNoBanco(int idCliente) {
        String sql = "SELECT * FROM cadastro WHERE id = ? OR controle = ? LIMIT 1";
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            stmt.setString(2, String.valueOf(idCliente));

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    preencherDadosClienteResultSet(rs);
                } else {
                    JOptionPane.showMessageDialog(this, "Cliente " + idCliente + " não encontrado!", "Aviso", JOptionPane.WARNING_MESSAGE);
                    carregarClientePadrao();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** @return true se encontrou e carregou o cliente. */
    private boolean buscarClientePorCpfCnpj(String cpfCnpj) {
        String sql = "SELECT * FROM cadastro WHERE REPLACE(REPLACE(REPLACE(cpf_cnpj, '.', ''), '/', ''), '-', '') = ? LIMIT 1";
        String limpo = cpfCnpj.replaceAll("[^0-9]", "");

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, limpo);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    preencherDadosClienteResultSet(rs);
                    return true;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    public void preencherDadosClienteResultSet(ResultSet rs) throws SQLException {
        int idDoBanco = 1;
        try {
            idDoBanco = rs.getInt("id");
        } catch (SQLException e) {
            try {
                idDoBanco = Integer.parseInt(getValOrEmpty(rs, "controle"));
            } catch (Exception ignored) {}
        }

        this.idClienteSelecionado = idDoBanco;
        this.idClienteSelecionadoVenda = idDoBanco;
        this.idClienteCarregadoNaFicha = idDoBanco;

        String nome = getValOrEmpty(rs, "nome");
        if (nome.isEmpty()) nome = getValOrEmpty(rs, "razao_social");
        if (nome.isEmpty()) nome = "CONSUMIDOR / BALCAO";

        this.nomeClienteSelecionado = nome;

        String cpfCnpjVal = getValOrEmpty(rs, "cpf_cnpj");
        if (cpfCnpjVal.isEmpty()) cpfCnpjVal = getValOrEmpty(rs, "cpf");
        if (cpfCnpjVal.isEmpty()) cpfCnpjVal = getValOrEmpty(rs, "cnpj");

        String telefone = getValOrEmpty(rs, "telefone");
        if (telefone.isEmpty()) telefone = getValOrEmpty(rs, "celular");

        String email = getValOrEmpty(rs, "email");
        String endereco = getValOrEmpty(rs, "endereco");
        if (endereco.isEmpty()) endereco = getValOrEmpty(rs, "logradouro");

        String bairro = getValOrEmpty(rs, "bairro");
        String cidade = getValOrEmpty(rs, "cidade");
        String estado = getValOrEmpty(rs, "estado");
        if (estado.isEmpty()) estado = getValOrEmpty(rs, "uf");

        String cep = getValOrEmpty(rs, "cep");
        String complemento = getValOrEmpty(rs, "complemento");

        if (txtCliCodigo != null) txtCliCodigo.setText(String.valueOf(idDoBanco));
        if (txtCliNome != null) txtCliNome.setText(this.nomeClienteSelecionado);
        if (txtCliDoc != null) txtCliDoc.setText(cpfCnpjVal);

        if (txtNome != null) txtNome.setText(this.nomeClienteSelecionado);
        if (txtCpfCnpj != null) txtCpfCnpj.setText(cpfCnpjVal);
        if (txtTelefone != null) txtTelefone.setText(telefone);
        if (txtEmail != null) txtEmail.setText(email);
        if (txtEndereco != null) txtEndereco.setText(endereco);
        if (txtBairro != null) txtBairro.setText(bairro);
        if (txtCidade != null) txtCidade.setText(cidade);
        if (txtEstado != null) txtEstado.setText(estado);
        if (txtCep != null) txtCep.setText(cep);
        if (txtComplemento != null) txtComplemento.setText(complemento);

        String idENomeFormatado = "[" + this.idClienteSelecionado + "] " + this.nomeClienteSelecionado;
        atribuirTextoGenerico("txtClienteDoc", idENomeFormatado);
        atribuirTextoGenerico("txtCliente", idENomeFormatado);
        atribuirTextoGenerico("txtCodigoCliente", String.valueOf(this.idClienteSelecionado));
        atribuirTextoGenerico("txtNomeCliente", this.nomeClienteSelecionado);
        atribuirTextoGenerico("txtCpfCnpjDoc", cpfCnpjVal);
        atribuirTextoGenerico("txtTelefoneDoc", telefone);
        atribuirTextoGenerico("txtEmailDoc", email);
        atribuirTextoGenerico("txtEnderecoDoc", endereco);
        atribuirTextoGenerico("txtBairroDoc", bairro);
        atribuirTextoGenerico("txtCidadeDoc", cidade);
        atribuirTextoGenerico("txtCepDoc", cep);

        atualizarFichaClienteVisual();
    }

    private String getValOrEmpty(ResultSet rs, String columnName) {
        try {
            String val = rs.getString(columnName);
            return val != null ? val.trim() : "";
        } catch (SQLException e) {
            return "";
        }
    }

    private void atribuirTextoGenerico(String nomeComponente, String valor) {
        JTextField tf = localizarTextField(getContentPane(), nomeComponente);
        if (tf != null) {
            tf.setText(valor);
        }
    }

    public int obterIdClienteDaGrid() {
        return (this.idClienteSelecionado != null && this.idClienteSelecionado > 0) ? this.idClienteSelecionado : 1;
    }

    public String obterNomeClienteSelecionado() {
        return (this.nomeClienteSelecionado != null && !this.nomeClienteSelecionado.isEmpty())
                ? this.nomeClienteSelecionado : "CONSUMIDOR / BALCAO";
    }

    /**
     * O botao "Finalizar Venda (F12)" da tela chama finalizarVenda(): aqui ele faz o MESMO fechamento
     * da tecla F12 (checkout, gravacao do pedido, ficha do cliente, troca e documento). Antes o clique
     * com o mouse usava a rotina antiga, que so limpava a tela sem gravar a venda.
     */
    @Override
    public void finalizarVenda() {
        abrirJanelaFechamentoVenda();
    }

    private void abrirJanelaFechamentoVenda() {
        if (tableModelItens == null || tableModelItens.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Não há itens na venda para finalizar!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Valida custo (bloqueia) e preço tabela (pede senha do administrador)
        if (!validarPrecosParaFinalizacao()) {
            return;
        }

        // Equipamentos controlados (chopeira): confere de novo, outro caixa pode ter vendido
        if (!conferirEquipamentosDoPedido()) {
            return;
        }

        double totalVenda = 0.0;
        try {
            for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                totalVenda += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }

        int idClienteFinal = 1;
        if (txtCliCodigo != null && !txtCliCodigo.getText().trim().isEmpty()) {
            try {
                idClienteFinal = Integer.parseInt(txtCliCodigo.getText().trim());
            } catch (NumberFormatException e) {
                idClienteFinal = (this.idClienteSelecionadoVenda > 0) ? this.idClienteSelecionadoVenda : 1;
            }
        } else if (this.idClienteSelecionadoVenda > 0) {
            idClienteFinal = this.idClienteSelecionadoVenda;
        } else if (this.idClienteCarregadoNaFicha > 0) {
            idClienteFinal = this.idClienteCarregadoNaFicha;
        }

        String nomeClienteFinal = "CONSUMIDOR / BALCAO";
        if (txtCliNome != null && !txtCliNome.getText().trim().isEmpty()) {
            nomeClienteFinal = txtCliNome.getText().trim();
        } else if (txtNome != null && !txtNome.getText().trim().isEmpty()) {
            nomeClienteFinal = txtNome.getText().trim();
        } else if (this.nomeClienteSelecionado != null && !this.nomeClienteSelecionado.isEmpty()) {
            nomeClienteFinal = this.nomeClienteSelecionado;
        }

        String cpfCnpjCliente = "";
        if (txtCliDoc != null && !txtCliDoc.getText().trim().isEmpty()) {
            cpfCnpjCliente = txtCliDoc.getText().trim();
        } else if (txtCpfCnpj != null && !txtCpfCnpj.getText().trim().isEmpty()) {
            cpfCnpjCliente = txtCpfCnpj.getText().trim();
        } else {
            JTextField tfCpf = localizarTextField(getContentPane(), "txtCpfCnpjDoc");
            if (tfCpf != null) cpfCnpjCliente = tfCpf.getText().trim();
        }

        this.idClienteSelecionadoVenda = idClienteFinal;

        // ===== DEVOLUÇÃO / TROCA: cliente com crédito de troca -> desconto no pedido, sem cupom/NF =====
        if (idClienteFinal > 1 && totalVenda > 0.0) {
            java.math.BigDecimal saldoTroca = devolucao.DevolucaoRepository.saldoCredito(idClienteFinal);
            if (saldoTroca.signum() > 0) {
                devolucao.TrocaCheckout troca = devolucao.TrocaCheckout.mostrar(this, idClienteFinal + " - " + nomeClienteFinal,
                        saldoTroca, java.math.BigDecimal.valueOf(totalVenda).setScale(2, java.math.RoundingMode.HALF_UP));
                if (troca.getResultado() == devolucao.TrocaCheckout.Resultado.CANCELADO) {
                    return;
                }
                if (troca.getResultado() == devolucao.TrocaCheckout.Resultado.USAR_CREDITO) {
                    finalizarPedidoDeTroca(idClienteFinal, nomeClienteFinal, troca);
                    return;
                }
                // VENDA_NORMAL: segue o checkout de sempre (o crédito continua guardado)
            }
        }

        TelaRecebimentoCheckout dialogCheckout = new TelaRecebimentoCheckout(
                this,
                totalVenda,
                idClienteFinal,
                nomeClienteFinal,
                cpfCnpjCliente
        );

        dialogCheckout.atualizarDadosClienteExibicao(idClienteFinal, nomeClienteFinal, cpfCnpjCliente);
        dialogCheckout.setVisible(true);

        if (dialogCheckout.isVendaFinalizadaComSucesso()) {
            String formaPagamento = dialogCheckout.getFormaPagamentoEscolhida();
            boolean ehCrediario = dialogCheckout.isEhCrediario();

            ultimoIdVendaGerado = -1;
            boolean gravouComSucesso = salvarVendaDefinitivaNoBanco(idClienteFinal, nomeClienteFinal, formaPagamento, ehCrediario);

            if (gravouComSucesso) {
                // PIX recebido no F12: liga a cobrança (pix_cobranca) à venda e ao pedido gerados
                if (dialogCheckout.isPixRecebido()) {
                    pix.PixCheckout.vincularVenda(dialogCheckout.getTxidPix(), ultimoIdVendaGerado);
                    pix.PixCheckout.vincularPedido(dialogCheckout.getTxidPix(), dialogCheckout.getIdPedidoGerado());
                }
                limparVendaAposFechamento();
                JOptionPane.showMessageDialog(this, "Venda finalizada com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);

                // Equipamentos controlados vendidos (chopeira): já ficam registrados com o cliente
                boolean vendaComComodato = registrarEquipamentosDaVenda();

                // Pergunta qual documento emitir (NFC-e, NF-e ou Pedido)
                if (painelPedidosFinalizados != null) painelPedidosFinalizados.atualizar();
                if (ultimoIdVendaGerado > 0) {
                    String docEscolhido = dialogCheckout.getDocumentoEscolhido();
                    boolean soPedido = "PEDIDO".equals(docEscolhido);
                    // F11 (So pedido): pergunta se imprime na termica - ja vem marcado SIM (Enter = imprime)
                    boolean imprimirPedido = !soPedido || perguntarImprimirNaTermica(ultimoIdVendaGerado, ehCrediario);

                    // Crediário: comprovante com assinatura da pessoa autorizada, RG e código de barras do pedido.
                    // Sai primeiro, direto na impressora (só pergunta a quantidade de vias).
                    if (ehCrediario && imprimirPedido) {
                        ComprovanteCrediario.emitir(this, ultimoIdVendaGerado, true);
                    }
                    // O documento ja foi escolhido no fechamento:
                    //   NFC-e     -> ja transmitida e impressa na termica pela tela de fechamento
                    //   So pedido -> pergunta e imprime na termica (crediario: o comprovante acima ja e o pedido)
                    //   NF-e      -> abre o modulo de Nota Fiscal (Faturamento) com este pedido
                    if (soPedido) {
                        if (!ehCrediario && imprimirPedido) ImpressaoPedido.imprimirNaTermica(this, ultimoIdVendaGerado);
                    } else if ("NFE".equals(docEscolhido)) {
                        faturamento.ModuloFaturamento.abrirComPedido(this, usuarioLogado, ultimoIdVendaGerado);
                    } else if (!"NFCE".equals(docEscolhido)) {
                        EscolhaDocumentoVenda.perguntarEEmitir(this, ultimoIdVendaGerado);
                    }

                    // Venda com equipamento em comodato: oferece a Ordem de Entrega A4 (PDF)
                    if (vendaComComodato) {
                        int op = JOptionPane.showConfirmDialog(this,
                                "Esta venda tem equipamento em COMODATO.\n\nEmitir a ORDEM DE ENTREGA (Pedido A4 em PDF)\n"
                                        + "com a data de retorno e o termo de devolução?",
                                "Pedido A4 / Ordem de Entrega", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                        if (op == JOptionPane.YES_OPTION) {
                            PedidoA4.emitir(this, ultimoIdVendaGerado, usuarioLogado);
                        }
                    } else {
                        // 1.31.5: toda venda finalizada pergunta se emite a Ordem de Entrega. Sim = abre a mesma
                        // tela do "Entregar" (F12): endereco, datas de entrega / retirada, observacoes e
                        // impressao na Termica (80mm) ou em A4 (PDF).
                        Object[] opOrdem = {"Sim (Térmica ou A4)", "Não"};
                        int op = JOptionPane.showOptionDialog(this,
                                "Pedido N. " + ultimoIdVendaGerado + "\n\nEmitir a ORDEM DE ENTREGA?",
                                "Ordem de Entrega", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE,
                                null, opOrdem, opOrdem[0]);
                        if (op == 0) {
                            EntregaPedido.abrir(this, ultimoIdVendaGerado, usuarioLogado);
                        }
                    }
                }
                focarPesquisaProduto();
            }
        }
    }

    /**
     * Pedido de PRODUTO EM TROCA: usa o crédito de devolução do cliente como desconto,
     * recebe só a diferença (ou nada) e NÃO emite cupom/NF (imposto já pago na venda original).
     */
    private void finalizarPedidoDeTroca(int idClienteFinal, String nomeClienteFinal, devolucao.TrocaCheckout troca) {
        ultimoIdVendaGerado = -1;
        boolean ok = salvarVendaDefinitivaNoBanco(idClienteFinal, nomeClienteFinal, troca.getFormaPagamentoVenda(),
                troca.isDiferencaNoCrediario(), troca.getCreditoUsado().doubleValue(), troca.getFormaDiferenca());
        if (!ok) return;
        limparVendaAposFechamento();
        String msg = "Pedido " + ultimoIdVendaGerado + " finalizado como PRODUTO EM TROCA.\n\n"
                + "Crédito usado: R$ " + String.format("%,.2f", troca.getCreditoUsado()) + "\n"
                + (troca.getDiferenca().signum() > 0
                    ? "Diferença paga: R$ " + String.format("%,.2f", troca.getDiferenca()) + " (" + troca.getFormaDiferenca() + ")"
                    : "Cliente não pagou nada (crédito cobriu o pedido).")
                + "\n\nSem efeito fiscal: não é emitido cupom NFC-e nem NF-e.";
        JOptionPane.showMessageDialog(this, msg, "Troca finalizada", JOptionPane.INFORMATION_MESSAGE);
        registrarEquipamentosDaVenda();
        if (painelPedidosFinalizados != null) painelPedidosFinalizados.atualizar();
        if (ultimoIdVendaGerado > 0) {
            // Diferença no crediário: o pedido já sai como comprovante (assinatura, RG e código de barras)
            ImpressaoPedido.visualizarEImprimir(this, ultimoIdVendaGerado);
        }
        focarPesquisaProduto();
    }

    /** Confere todos os equipamentos controlados do pedido antes do fechamento (F12). */
    private boolean conferirEquipamentosDoPedido() {
        java.util.Set<String> conferidos = new java.util.HashSet<>();
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            Object cod = tableModelItens.getValueAt(i, 1);
            if (cod == null) continue;
            String codProd = cod.toString().trim();
            if (!conferidos.add(codProd)) continue;
            if (!verificarEquipamentoControlado(codProd, quantidadeNoPedido(codProd, -1))) {
                return false;
            }
        }
        return true;
    }

    /** Depois de gravar a venda: as chopeiras vendidas vão para o cliente no Controle de Equipamentos. */
    /** @return true se a venda levou equipamento em comodato */
    private boolean registrarEquipamentosDaVenda() {
        try {
            estoque.VendaEquipamentoSync.Resultado r = new estoque.VendaEquipamentoSync(usuarioLogado).sincronizar();
            if (ultimoIdVendaGerado > 0) estoque.EquipamentoRepository.aplicarAgendaDaVenda(ultimoIdVendaGerado); // 1.10.0
            atualizarStatusEquipamentos(true); // 1.10.0: lista de produtos com a situacao nova das chopeiras
            if (!r.detalhes.isEmpty()) {
                StringBuilder msg = new StringBuilder("Equipamento(s) registrado(s) com o cliente:\n");
                for (String d : r.detalhes) msg.append("\n• ").append(d);
                msg.append("\n\nNa devolução, use o Controle de Equipamentos.");
                JOptionPane.showMessageDialog(this, msg.toString(), "Controle de Equipamentos",
                        JOptionPane.INFORMATION_MESSAGE);
            }
            if (!r.pendencias.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "Atenção: equipamento vendido sem unidade disponível:\n\n• "
                                + String.join("\n• ", r.pendencias),
                        "Controle de Equipamentos", JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception ex) {
            System.err.println("[Equipamentos] Não foi possível registrar os equipamentos da venda: " + ex.getMessage());
        }
        return vendaTemComodato(ultimoIdVendaGerado);
    }

    /** A venda levou algum produto controlado (chopeira etc.)? */
    private boolean vendaTemComodato(long idVenda) {
        if (idVenda <= 0) return false;
        String sql = "SELECT COUNT(*) FROM itens_venda i "
                + "JOIN produto_complemento c ON c.controle = CAST(i.codigo_produto AS UNSIGNED) AND c.controla_unidades = 1 "
                + "WHERE i.venda_id = ?";
        try (Connection conn = util.Conexao.getConexao();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private void atualizarFichaClienteVisual() {
        JTextField txtCod = localizarTextField(getContentPane(), "txtCodigoCliente");
        JTextField txtNomeComp = localizarTextField(getContentPane(), "txtNomeCliente");

        if (txtCod != null) txtCod.setText(String.valueOf(this.idClienteSelecionado));
        if (txtNomeComp != null) txtNomeComp.setText(this.nomeClienteSelecionado);
    }

    private void configurarEventoBuscaCliente() {
        JTextField txtCod = localizarTextField(getContentPane(), "txtCodigoCliente");
        if (txtCod != null) {
            txtCod.addActionListener(e -> {
                try {
                    int cod = Integer.parseInt(txtCod.getText().trim());
                    buscarClienteNoBanco(cod);
                } catch (NumberFormatException ex) {
                    carregarClientePadrao();
                }
            });
        }
    }

    private void recuperarPreVendaAbertaDoIpLocal() {
        String sqlVerifica = "SELECT p.COD_CLIENTE, p.DATA_HORA, COUNT(*) AS total_itens " +
                "FROM pre_vendas p " +
                "INNER JOIN (" +
                "    SELECT IP_TERMINAL, COD_CLIENTE, DATA_HORA " +
                "    FROM pre_vendas " +
                "    WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO' " +
                "    ORDER BY DATA_HORA DESC, ID_PRE_VENDA DESC LIMIT 1" +
                ") ult ON p.IP_TERMINAL = ult.IP_TERMINAL AND p.COD_CLIENTE = ult.COD_CLIENTE AND p.DATA_HORA = ult.DATA_HORA " +
                "WHERE p.STATUS = 'EM_DIGITACAO' " +
                "GROUP BY p.COD_CLIENTE, p.DATA_HORA";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sqlVerifica)) {

            stmt.setString(1, this.ipTerminalLocal);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String codCliente = rs.getString("COD_CLIENTE");
                    java.sql.Timestamp dataHora = rs.getTimestamp("DATA_HORA");
                    int totalItens = rs.getInt("total_itens");

                    if (CARREGAR_PRE_VENDA_SEM_PERGUNTAR) {
                        CARREGAR_PRE_VENDA_SEM_PERGUNTAR = false;
                        carregarItensPreVendaBanco(this.ipTerminalLocal, codCliente, dataHora);
                        return;
                    }

                    Object[] opcoes = {"Continuar Pré-Venda", "Cancelar e Estornar Estoque"};
                    int escolha = JOptionPane.showOptionDialog(
                            this,
                            "Existe uma pré-venda não finalizada para este terminal.\n" +
                                    "Cliente: " + codCliente + " | Itens: " + totalItens + " | Data/Hora: " + dataHora + "\n\n" +
                                    "Deseja continuar a digitação ou cancelar a operação e estornar o estoque?",
                            "Pré-Venda Pendente Encontrada",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.QUESTION_MESSAGE,
                            null,
                            opcoes,
                            opcoes[0]
                    );

                    if (escolha == JOptionPane.NO_OPTION) {
                        cancelarPreVendaEEstornarEstoque(this.ipTerminalLocal, codCliente, dataHora);
                        carregarClientePadrao();
                    } else {
                        // "Continuar" ou fechou a janela no X: carrega a pré-venda. Assim ela nunca fica
                        // esquecida no banco (com o estoque baixado) e é substituída na próxima gravação.
                        carregarItensPreVendaBanco(this.ipTerminalLocal, codCliente, dataHora);
                    }
                } else {
                    carregarClientePadrao();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            carregarClientePadrao();
        }
    }

    /**
     * F1 / botão "Nova Venda": cancela a venda que está sendo digitada neste terminal,
     * DEVOLVE o estoque dos itens e apaga a pré-venda (EM_DIGITACAO) do banco.
     * Antes o F1 só limpava a tela: o estoque ficava baixado e a pré-venda continuava
     * no banco, travando a conversão de orçamentos ("PDV ocupado").
     */
    @Override
    public void executarNovaVendaF1() {
        limparAgendaEquipamentos(); // 1.10.0
        JTable tabela = localizarTabelaItens(getContentPane());
        if (tabela != null && tabela.isEditing() && tabela.getCellEditor() != null) {
            tabela.getCellEditor().cancelCellEditing();
        }

        int qtdItens = tableModelItens != null ? tableModelItens.getRowCount() : 0;
        int qtdBanco = contarPreVendaEmDigitacao();

        if (qtdItens > 0 || qtdBanco > 0) {
            int opcao = JOptionPane.showConfirmDialog(
                    this,
                    "Existem itens digitados na venda atual.\n"
                            + "Deseja cancelar esta venda, DEVOLVER os itens ao estoque e iniciar uma NOVA VENDA?",
                    "Confirmação - Nova Venda (F1)",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (opcao != JOptionPane.YES_OPTION) return;

            if (!cancelarVendaAtualEEstornarEstoque()) return;
        }

        carregarClientePadrao();
        atualizarTotalVenda();
        focarPesquisaProduto();
    }

    /** Quantas linhas EM_DIGITACAO este terminal ainda tem na pre_vendas. */
    private int contarPreVendaEmDigitacao() {
        try (Connection conn = obterConexao();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'")) {
            ps.setString(1, ipTerminalLocal);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return 0;
        }
    }

    /**
     * Devolve o estoque da venda atual e apaga TODA a pré-venda EM_DIGITACAO deste terminal.
     * O estoque devolvido é o dos itens da tela (é o que foi baixado). Se a tela estiver vazia
     * mas houver pré-venda no banco (não carregada), devolve a última pré-venda gravada,
     * do mesmo jeito que "Cancelar e Estornar Estoque" na abertura da tela.
     */
    private boolean cancelarVendaAtualEEstornarEstoque() {
        limparAgendaEquipamentos(); // 1.10.0
        try {
            if (tableModelItens != null && tableModelItens.getRowCount() > 0) {
                for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                    Object cod = tableModelItens.getValueAt(i, 1);
                    Object qtd = tableModelItens.getValueAt(i, 3);
                    if (cod == null || qtd == null) continue;
                    String codTxt = cod.toString().replaceAll("[^0-9]", "");
                    if (codTxt.isEmpty()) continue;
                    double q = converterQuantidade(qtd.toString());
                    if (q > 0) devolverEstoqueBanco(Long.parseLong(codTxt), q);
                }
            } else {
                devolverEstoqueUltimaPreVendaDoBanco();
            }

            try (Connection conn = obterConexao();
                 PreparedStatement ps = conn.prepareStatement(
                         "DELETE FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'")) {
                ps.setString(1, ipTerminalLocal);
                ps.executeUpdate();
            }

            quantidadesAnterioresGrid.clear();
            precosOriginaisGrid.clear();

            sincronizandoBanco = true;
            try {
                if (tableModelItens != null) tableModelItens.setRowCount(0);
            } finally {
                sincronizandoBanco = false;
            }

            atualizarTotalVenda();
            recarregarGridMateriaisEstoque();
            carregarPreVendasAtivasDoBanco();
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao cancelar a venda e devolver o estoque: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    /** Devolve o estoque da última pré-venda EM_DIGITACAO deste terminal (mesmo critério da abertura). */
    private void devolverEstoqueUltimaPreVendaDoBanco() throws Exception {
        String sql = "SELECT p.COD_PRODUTO, p.QUANTIDADE FROM pre_vendas p "
                + "INNER JOIN (SELECT IP_TERMINAL, COD_CLIENTE, DATA_HORA FROM pre_vendas "
                + "            WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO' "
                + "            ORDER BY DATA_HORA DESC, ID_PRE_VENDA DESC LIMIT 1) ult "
                + "ON p.IP_TERMINAL = ult.IP_TERMINAL AND p.COD_CLIENTE = ult.COD_CLIENTE AND p.DATA_HORA = ult.DATA_HORA "
                + "WHERE p.STATUS = 'EM_DIGITACAO'";
        try (Connection conn = obterConexao();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ipTerminalLocal);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double q = rs.getDouble("QUANTIDADE");
                    if (q > 0) devolverEstoqueBanco(rs.getLong("COD_PRODUTO"), q);
                }
            }
        }
    }

    /** Botão "Nova Venda (F1)" ao lado do "Remover Item" (faz o mesmo que a tecla F1). */
    private void configurarBotaoNovaVenda() {
        JButton btnRemover = localizarBotao(this.getContentPane(), "Remover Item");
        if (btnRemover == null || btnRemover.getParent() == null) return;
        if (localizarBotao(this.getContentPane(), "Nova Venda (F1)") != null) return;

        JButton btnNova = new JButton("Nova Venda (F1)");
        estilarBotao(btnNova, new Color(90, 90, 90));
        btnNova.setToolTipText("Cancela a venda atual, devolve os itens ao estoque e começa uma nova");
        btnNova.addActionListener(e -> executarNovaVendaF1());

        Container painel = btnRemover.getParent();
        int pos = 0;
        for (int i = 0; i < painel.getComponentCount(); i++) {
            if (painel.getComponent(i) == btnRemover) { pos = i; break; }
        }
        painel.add(btnNova, pos);

        // 1.36.0: cliente desistiu da compra: a venda em digitação vira orçamento.
        // Fica na linha de cima, à direita (ver ajustarRodapeTotal): na linha dos botões não cabe em 1366 px.
        btnConverterOrcamento = new JButton("Converter em Orçamento");
        estilarBotao(btnConverterOrcamento, new Color(150, 90, 20));
        btnConverterOrcamento.setToolTipText("O cliente desistiu: guarda os itens num orçamento (para reabrir depois) "
                + "e devolve tudo ao estoque");
        btnConverterOrcamento.addActionListener(e -> converterVendaEmOrcamento());
        painel.revalidate();
        painel.repaint();
    }

    /**
     * 1.36.0: o cliente desistiu da venda que está sendo digitada. Os itens vão para um orçamento
     * (o mesmo de onde a venda veio, se for o caso), o estoque volta pelo mesmo caminho do F1 e a tela fica limpa.
     */
    private JButton btnConverterOrcamento;

    private void converterVendaEmOrcamento() {
        JTable tabela = localizarTabelaItens(getContentPane());
        if (tabela != null && tabela.isEditing() && tabela.getCellEditor() != null) {
            tabela.getCellEditor().stopCellEditing();
        }
        int qtdItens = tableModelItens != null ? tableModelItens.getRowCount() : 0;
        if (qtdItens == 0) {
            JOptionPane.showMessageDialog(this, "Não há itens na venda para converter em orçamento.",
                    "Converter em Orçamento", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // grava a tela na pre_vendas antes (é dela que saem os itens e as quantidades baixadas)
        if (!salvarPreVendaNoBanco()) {
            JOptionPane.showMessageDialog(this, "Não foi possível gravar a venda atual no banco. Nada foi alterado.",
                    "Converter em Orçamento", JOptionPane.ERROR_MESSAGE);
            return;
        }
        double total = 0;
        for (int i = 0; i < qtdItens; i++) {
            try { total += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", ".")); }
            catch (Exception ignored) { }
        }
        String cliente = txtCliNome != null && !txtCliNome.getText().trim().isEmpty()
                ? txtCliNome.getText().trim() : (nomeClienteSelecionado == null ? "" : nomeClienteSelecionado);
        int r = JOptionPane.showConfirmDialog(this,
                "Converter esta venda em ORÇAMENTO?\n\n"
                        + "Cliente: " + (cliente.isEmpty() ? "-" : cliente) + "\n"
                        + qtdItens + " item(ns) - R$ " + String.format("%,.2f", total) + "\n\n"
                        + "Os itens ficam guardados no orçamento (para reabrir depois), voltam para o estoque\n"
                        + "e a tela fica livre para uma nova venda.",
                "Converter em Orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;

        String clienteId = txtCliCodigo != null && !txtCliCodigo.getText().trim().isEmpty()
                ? txtCliCodigo.getText().trim() : String.valueOf(idClienteSelecionadoVenda);
        String usuario = txtOperador != null && !txtOperador.getText().trim().isEmpty()
                ? txtOperador.getText().trim() : usuarioLogado;
        orcamento.OrcamentoRepository.PreVendaConvertida res;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            res = new orcamento.OrcamentoRepository().converterPreVendaEmOrcamento(ipTerminalLocal, clienteId, cliente, usuario);
        } catch (Exception ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Não foi possível converter em orçamento:\n" + ex.getMessage()
                    + "\n\nNada foi alterado.", "Converter em Orçamento", JOptionPane.ERROR_MESSAGE);
            return;
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }

        // tela limpa (o banco já foi atualizado: não regrava a pré-venda)
        limparAgendaEquipamentos();
        quantidadesAnterioresGrid.clear();
        precosOriginaisGrid.clear();
        sincronizandoBanco = true;
        try {
            tableModelItens.setRowCount(0);
        } finally {
            sincronizandoBanco = false;
        }
        atualizarTotalVenda();
        recarregarGridMateriaisEstoque();
        carregarPreVendasAtivasDoBanco();
        carregarClientePadrao();

        JOptionPane.showMessageDialog(this,
                (res.reaberto
                        ? "A venda tinha vindo do ORÇAMENTO Nº " + res.orcamentoId + ": ele voltou a ficar ABERTO, com os itens da tela."
                        : "ORÇAMENTO Nº " + res.orcamentoId + " criado com os itens da venda.")
                        + (res.origemReaberta ? "\nO orçamento de origem Nº " + res.origemId + " também voltou a ficar ABERTO." : "")
                        + "\n\n" + res.itens + " item(ns) devolvido(s) ao estoque.\n"
                        + "Para retomar, abra o orçamento no módulo de Orçamentos e converta em venda.",
                "Converter em Orçamento", JOptionPane.INFORMATION_MESSAGE);
        focarPesquisaProduto();
    }

    public void cancelarPreVendaEEstornarEstoque(String ipTerminal, String codCliente, java.sql.Timestamp dataHora) {
        String sqlItens = "SELECT COD_PRODUTO, QUANTIDADE FROM pre_vendas " +
                "WHERE IP_TERMINAL = ? AND COD_CLIENTE = ? AND DATA_HORA = ? AND STATUS = 'EM_DIGITACAO'";
        // Estorna só a última gravação (é a venda que estava na tela) e apaga TODAS as gravações
        // em digitação deste terminal, para a mensagem não voltar com cópias antigas.
        String sqlDelete = "DELETE FROM pre_vendas " +
                "WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'";

        try (Connection conn = obterConexao()) {
            conn.setAutoCommit(false);

            try (PreparedStatement stmtItens = conn.prepareStatement(sqlItens)) {
                stmtItens.setString(1, ipTerminal);
                stmtItens.setString(2, codCliente);
                stmtItens.setTimestamp(3, dataHora);

                try (ResultSet rs = stmtItens.executeQuery()) {
                    while (rs.next()) {
                        long codProd = rs.getLong("COD_PRODUTO");
                        double qtd = rs.getDouble("QUANTIDADE");
                        devolverEstoqueBanco(codProd, qtd);
                    }
                }
            }

            try (PreparedStatement stmtDel = conn.prepareStatement(sqlDelete)) {
                stmtDel.setString(1, ipTerminal);
                stmtDel.executeUpdate();
            }

            conn.commit();

            if (tableModelItens != null) tableModelItens.setRowCount(0);
            atualizarTotalVenda();
            recarregarGridMateriaisEstoque();
            carregarPreVendasAtivasDoBanco();

            JOptionPane.showMessageDialog(this, "Pré-venda cancelada e estoque estornado com sucesso!", "Cancelamento Concluído", JOptionPane.INFORMATION_MESSAGE);

        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao estornar pré-venda: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Largura da lateral direita (Pré-Vendas + Pedidos Finalizados). */
    protected static final int LARGURA_LATERAL = 380;

    /**
     * Lateral DIREITA ocupando toda a altura da tela:
     *   30% em cima  = Pré-Vendas em Aberto
     *   70% embaixo  = Pedidos Finalizados
     * O restante da tela de vendas (topo, itens e rodapé) fica à esquerda.
     */
    protected void montarPainelLateralPreVendas() {
        JPanel painelPreVendas = new JPanel(new BorderLayout(4, 4));
        painelPreVendas.setBorder(BorderFactory.createTitledBorder("Pré-Vendas em Aberto"));

        String[] colunas = {"IP / Terminal", "Itens", "Total R$"};
        modelPreVendas = new DefaultTableModel(colunas, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };

        gridPreVendasAtivas = new JTable(modelPreVendas);
        gridPreVendasAtivas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        gridPreVendasAtivas.setRowHeight(22);
        gridPreVendasAtivas.getColumnModel().getColumn(0).setPreferredWidth(170);
        gridPreVendasAtivas.getColumnModel().getColumn(1).setPreferredWidth(50);
        gridPreVendasAtivas.getColumnModel().getColumn(2).setPreferredWidth(90);
        javax.swing.table.DefaultTableCellRenderer direita = new javax.swing.table.DefaultTableCellRenderer();
        direita.setHorizontalAlignment(SwingConstants.RIGHT);
        gridPreVendasAtivas.getColumnModel().getColumn(1).setCellRenderer(direita);
        gridPreVendasAtivas.getColumnModel().getColumn(2).setCellRenderer(direita);

        gridPreVendasAtivas.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    carregarPreVendaSelecionadaParaPedido();
                }
            }
        });

        painelPreVendas.add(new JScrollPane(gridPreVendasAtivas), BorderLayout.CENTER);

        // Botões numa linha só (antes eram 3 linhas e apertavam a lista)
        JPanel painelBotoes = new JPanel(new GridLayout(1, 3, 3, 0));
        JButton btnPuxar = botaoLateral("Carregar", "Carregar a pré-venda selecionada (duplo clique também)");
        btnPuxar.addActionListener(e -> carregarPreVendaSelecionadaParaPedido());
        JButton btnAtualizar = botaoLateral("Atualizar", "Atualizar a lista de pré-vendas");
        btnAtualizar.addActionListener(e -> carregarPreVendasAtivasDoBanco());
        JButton btnMonitor = botaoLateral("Monitor F10", "Monitor de terminais em tempo real (F10)");
        btnMonitor.addActionListener(e -> abrirMonitorVendas());
        painelBotoes.add(btnPuxar);
        painelBotoes.add(btnAtualizar);
        painelBotoes.add(btnMonitor);
        painelPreVendas.add(painelBotoes, BorderLayout.SOUTH);

        painelPedidosFinalizados = new PainelPedidosFinalizados();

        painelPreVendas.setMinimumSize(new Dimension(0, 110));
        painelPedidosFinalizados.setMinimumSize(new Dimension(0, 160));
        final JSplitPane lateral = new JSplitPane(JSplitPane.VERTICAL_SPLIT, painelPreVendas, painelPedidosFinalizados);
        lateral.setResizeWeight(0.30);          // 30% pré-vendas / 70% pedidos
        lateral.setOneTouchExpandable(true);
        lateral.setContinuousLayout(true);
        lateral.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        lateral.setPreferredSize(new Dimension(LARGURA_LATERAL, 0));
        // Ao aparecer pela primeira vez, posiciona a divisão exatamente em 30% da altura
        lateral.addComponentListener(new java.awt.event.ComponentAdapter() {
            private boolean posicionado = false;
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                if (!posicionado && lateral.getHeight() > 0) {
                    posicionado = true;
                    lateral.setDividerLocation(0.30);
                }
            }
        });

        // Reorganiza a tela: a lateral ocupa TODA a altura à direita e o conteúdo
        // original (topo, centro e rodapé) fica à esquerda.
        Container cp = this.getContentPane();
        LayoutManager lm = cp.getLayout();
        JPanel conteudoVendas = new JPanel(new BorderLayout());
        if (lm instanceof BorderLayout) {
            BorderLayout bl = (BorderLayout) lm;
            Component norte = bl.getLayoutComponent(BorderLayout.NORTH);
            Component centro = bl.getLayoutComponent(BorderLayout.CENTER);
            Component sul = bl.getLayoutComponent(BorderLayout.SOUTH);
            Component leste = bl.getLayoutComponent(BorderLayout.EAST);
            Component oeste = bl.getLayoutComponent(BorderLayout.WEST);
            if (norte != null) { cp.remove(norte); conteudoVendas.add(norte, BorderLayout.NORTH); }
            if (centro != null) { cp.remove(centro); conteudoVendas.add(centro, BorderLayout.CENTER); }
            if (sul != null) { cp.remove(sul); conteudoVendas.add(sul, BorderLayout.SOUTH); }
            if (leste != null) { cp.remove(leste); conteudoVendas.add(leste, BorderLayout.EAST); }
            if (oeste != null) { cp.remove(oeste); conteudoVendas.add(oeste, BorderLayout.WEST); }
            cp.add(lateral, BorderLayout.EAST);
            cp.add(conteudoVendas, BorderLayout.CENTER);
        } else {
            cp.add(lateral, BorderLayout.EAST);
        }
        this.revalidate();
        this.repaint();
    }

    private JButton botaoLateral(String texto, String dica) {
        JButton b = new JButton(texto);
        b.setToolTipText(dica);
        b.setMargin(new Insets(3, 4, 3, 4));
        b.setFont(b.getFont().deriveFont(Font.PLAIN, 12f));
        b.setFocusable(false);
        return b;
    }

    public void carregarPreVendasAtivasDoBanco() {
        if (modelPreVendas == null) return;
        modelPreVendas.setRowCount(0);

        String sql = "SELECT IP_TERMINAL, COUNT(*) as qtd_itens, SUM(VALOR_TOTAL) as total " +
                "FROM pre_vendas WHERE STATUS = 'EM_DIGITACAO' GROUP BY IP_TERMINAL";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                String ip = rs.getString("IP_TERMINAL");
                int qtd = rs.getInt("qtd_itens");
                double tot = rs.getDouble("total");
                modelPreVendas.addRow(new Object[]{ip, qtd, String.format("%.2f", tot)});
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void carregarPreVendaSelecionadaParaPedido() {
        int row = gridPreVendasAtivas.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "Selecione uma pré-venda no painel lateral!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String ipSelecionado = gridPreVendasAtivas.getValueAt(row, 0).toString();
        int resp = JOptionPane.showConfirmDialog(this,
                "Deseja carregar a pré-venda do terminal " + ipSelecionado + "?",
                "Carregar Pré-Venda", JOptionPane.YES_NO_OPTION);

        if (resp == JOptionPane.YES_OPTION) {
            carregarItensPreVendaBanco(ipSelecionado);
        }
    }

    public boolean salvarPreVendaNoBanco() {
        int idClientePreVenda = 1;
        if (txtCliCodigo != null && !txtCliCodigo.getText().trim().isEmpty()) {
            try {
                idClientePreVenda = Integer.parseInt(txtCliCodigo.getText().trim());
            } catch (NumberFormatException e) {
                idClientePreVenda = (this.idClienteSelecionadoVenda > 0) ? this.idClienteSelecionadoVenda : 1;
            }
        } else if (this.idClienteSelecionadoVenda > 0) {
            idClientePreVenda = this.idClienteSelecionadoVenda;
        } else if (this.idClienteCarregadoNaFicha > 0) {
            idClientePreVenda = this.idClienteCarregadoNaFicha;
        }

        String nomeClientePreVenda = "CONSUMIDOR / BALCAO";
        if (txtCliNome != null && !txtCliNome.getText().trim().isEmpty()) {
            nomeClientePreVenda = txtCliNome.getText().trim();
        } else if (txtNome != null && !txtNome.getText().trim().isEmpty()) {
            nomeClientePreVenda = txtNome.getText().trim();
        } else if (this.nomeClienteSelecionado != null && !this.nomeClienteSelecionado.isEmpty()) {
            nomeClientePreVenda = this.nomeClienteSelecionado;
        }

        double totalVendaPreVenda = 0.0;
        if (tableModelItens != null) {
            try {
                for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                    totalVendaPreVenda += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));
                }
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }

        return salvarPreVendaNoBanco(idClientePreVenda, nomeClientePreVenda, totalVendaPreVenda);
    }

    public boolean salvarPreVendaNoBanco(int idCliente, String nomeCliente, double totalVenda) {
        if (sincronizandoBanco || tableModelItens == null || tableModelItens.getRowCount() == 0) {
            return false;
        }

        String ipTerminal = "127.0.0.1";
        try {
            ipTerminal = java.net.InetAddress.getLocalHost().getHostAddress();
        } catch (Exception ignored) {}

        String operador = "CAIXA";
        if (txtOperador != null && !txtOperador.getText().trim().isEmpty()) {
            operador = txtOperador.getText().trim();
        }

        String sql = "INSERT INTO PRE_VENDAS "
                + "(IP_TERMINAL, COD_CLIENTE, COD_PRODUTO, QUANTIDADE, UNIDADE, PRECO_UNITARIO, VALOR_TOTAL, STATUS, OPERADOR, DESCRICAO, PRODUTO, DATA_HORA, TIPO_ITEM) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 'EM_DIGITACAO', ?, ?, ?, ?, ?)";

        Connection conn = null;
        PreparedStatement stmt = null;

        try {
            conn = obterConexao();
            fiscal.ItemEspecial.garantirColunas(conn);   // 1.31.4: pre_vendas.TIPO_ITEM
            conn.setAutoCommit(false);

            // A pré-venda é gravada inteira a cada alteração. As linhas que JÁ EXISTEM no banco são
            // ATUALIZADAS (mesmo produto), as novas são incluídas e as que saíram da tela são apagadas.
            // Assim não acumulam cópias (antes 1 item virava 2, 3... linhas) e o ID_PRE_VENDA não muda:
            // é por ele que o orçamento convertido acha a venda e a nota.
            java.util.List<long[]> existentes = new java.util.ArrayList<>(); // {ID_PRE_VENDA, COD_PRODUTO}
            try (PreparedStatement sel = conn.prepareStatement(
                    "SELECT ID_PRE_VENDA, COD_PRODUTO FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO' "
                            + "ORDER BY ID_PRE_VENDA FOR UPDATE")) {
                sel.setString(1, ipTerminal);
                try (ResultSet rs = sel.executeQuery()) {
                    while (rs.next()) existentes.add(new long[]{rs.getLong(1), rs.getLong(2)});
                }
            }
            // mesma data/hora em todas as linhas: é por ela que a "Pré-Venda Pendente" agrupa a venda
            java.sql.Timestamp agora = new java.sql.Timestamp((System.currentTimeMillis() / 1000) * 1000);
            PreparedStatement upd = conn.prepareStatement(
                    "UPDATE pre_vendas SET COD_CLIENTE=?, QUANTIDADE=?, PRECO_UNITARIO=?, VALOR_TOTAL=?, OPERADOR=?, "
                            + "DESCRICAO=?, PRODUTO=?, DATA_HORA=?, TIPO_ITEM=? WHERE ID_PRE_VENDA=?");

            stmt = conn.prepareStatement(sql);

            for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                int codProduto = 0;
                Object objCod = tableModelItens.getValueAt(i, 1);
                if (objCod != null) {
                    try {
                        codProduto = Integer.parseInt(objCod.toString().replaceAll("[^0-9]", ""));
                    } catch (NumberFormatException ignored) {}
                }

                String descricao = "";
                Object objDesc = tableModelItens.getValueAt(i, 2);
                if (objDesc != null) {
                    descricao = objDesc.toString();
                }

                double quantidade = Double.parseDouble(tableModelItens.getValueAt(i, 3).toString().replace(",", "."));
                double valUnit    = Double.parseDouble(tableModelItens.getValueAt(i, 5).toString().replace(",", "."));
                double totalItem  = Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));

                String unidade = "UN";
                try {
                    if (tableModelItens.getColumnCount() > 4 && tableModelItens.getValueAt(i, 4) != null) {
                        unidade = tableModelItens.getValueAt(i, 4).toString();
                    }
                } catch (Exception ignored) {}

                String tipoItem = tipoItemSemValor(i);   // 1.31.4: brinde / bonificado / troca / consignado

                // linha já gravada do mesmo produto? atualiza (mantém o ID)
                long idExistente = 0;
                for (java.util.Iterator<long[]> it = existentes.iterator(); it.hasNext(); ) {
                    long[] e = it.next();
                    if (e[1] == codProduto) { idExistente = e[0]; it.remove(); break; }
                }
                if (idExistente > 0) {
                    upd.setInt(1, idCliente);
                    upd.setDouble(2, quantidade);
                    upd.setDouble(3, valUnit);
                    upd.setDouble(4, totalItem);
                    upd.setString(5, operador);
                    upd.setString(6, descricao);
                    upd.setString(7, descricao);
                    upd.setTimestamp(8, agora);
                    upd.setString(9, tipoItem.isEmpty() ? null : tipoItem);
                    upd.setLong(10, idExistente);
                    upd.addBatch();
                    continue;
                }

                stmt.setString(1, ipTerminal);
                stmt.setInt(2, idCliente);
                stmt.setInt(3, codProduto);
                stmt.setDouble(4, quantidade);
                stmt.setString(5, unidade);
                stmt.setDouble(6, valUnit);
                stmt.setDouble(7, totalItem);
                stmt.setString(8, operador);
                stmt.setString(9, descricao);
                stmt.setString(10, descricao);
                stmt.setTimestamp(11, agora);
                stmt.setString(12, tipoItem.isEmpty() ? null : tipoItem);

                stmt.addBatch();
            }

            upd.executeBatch();
            upd.close();
            stmt.executeBatch();
            // linhas que não estão mais na tela (sobras / cópias antigas)
            if (!existentes.isEmpty()) {
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM pre_vendas WHERE ID_PRE_VENDA = ?")) {
                    for (long[] e : existentes) { del.setLong(1, e[0]); del.addBatch(); }
                    del.executeBatch();
                }
            }
            conn.commit();

            return true;

        } catch (Exception e) {
            if (conn != null) {
                try { conn.rollback(); } catch (SQLException ignored) {}
            }
            e.printStackTrace();
            return false;

        } finally {
            try { if (stmt != null) stmt.close(); } catch (SQLException ignored) {}
            try { if (conn != null) { conn.setAutoCommit(true); conn.close(); } } catch (SQLException ignored) {}
        }
    }

    public Integer obterOuAbrirCaixaAtual() {
        if (idCaixaAtual != null) {
            return idCaixaAtual;
        }

        String sqlBusca = "SELECT id_caixa FROM caixa WHERE ip_terminal = ? AND status = 'ABERTO' ORDER BY id_caixa DESC LIMIT 1";
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sqlBusca)) {

            stmt.setString(1, ipTerminalLocal);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    idCaixaAtual = rs.getInt("id_caixa");
                    return idCaixaAtual;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        String input = JOptionPane.showInputDialog(
                this,
                "Nenhum caixa aberto para este terminal.\nInforme o valor de ABERTURA DE CAIXA (R$):",
                "Abertura de Caixa",
                JOptionPane.QUESTION_MESSAGE
        );

        if (input == null || input.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "É necessário abrir o caixa para realizar vendas!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return null;
        }

        double valorAbertura = 0.0;
        try {
            valorAbertura = Double.parseDouble(input.replace(",", "."));
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Valor digitado é inválido!", "Erro", JOptionPane.ERROR_MESSAGE);
            return null;
        }

        String sqlInsert = "INSERT INTO caixa (usuario, valor_abertura, status, data_abertura, ip_terminal) VALUES (?, ?, 'ABERTO', NOW(), ?)";
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sqlInsert, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setString(1, usuarioLogado);
            stmt.setDouble(2, valorAbertura);
            stmt.setString(3, ipTerminalLocal);
            stmt.executeUpdate();

            try (ResultSet rsKeys = stmt.getGeneratedKeys()) {
                if (rsKeys.next()) {
                    idCaixaAtual = rsKeys.getInt(1);
                    JOptionPane.showMessageDialog(this, "Caixa N° " + idCaixaAtual + " aberto com sucesso!\nValor Inicial: R$ " + String.format("%.2f", valorAbertura), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao registrar abertura de caixa: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }

        return idCaixaAtual;
    }

    private void configurarAtalhoF12Fechamento() {
        JRootPane rootPane = this.getRootPane();
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0), "ABRIR_FECHAMENTO_F12");
        rootPane.getActionMap().put("ABRIR_FECHAMENTO_F12", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                abrirJanelaFechamentoVenda();
            }
        });
    }

    private boolean salvarVendaDefinitivaNoBanco(int idClienteFinal, String nomeClienteFinal, String formaPagamento, boolean ehCrediario) {
        return salvarVendaDefinitivaNoBanco(idClienteFinal, nomeClienteFinal, formaPagamento, ehCrediario, 0.0, null);
    }

    /**
     * @param creditoTroca valor do crédito de devolução usado como desconto (0 = venda normal)
     * @param formaDiferenca forma da diferença paga na troca (DINHEIRO, PIX, CREDIARIO...); vazio = nada a pagar
     */
    private boolean salvarVendaDefinitivaNoBanco(int idClienteFinal, String nomeClienteFinal, String formaPagamento, boolean ehCrediario,
                                                 double creditoTroca, String formaDiferenca) {
        Integer idCaixa = obterOuAbrirCaixaAtual();
        if (idCaixa == null) {
            return false;
        }

        String sqlVenda = "INSERT INTO vendas (id_caixa, id_cliente, nome_cliente, valor_total, forma_pagamento, eh_crediario, usuario, ip_terminal, data_venda) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW())";
        String sqlItem = "INSERT INTO itens_venda (venda_id, codigo_produto, quantidade, valor_unitario, valor_total, tipo_item) VALUES (?, ?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = obterConexao();
            fiscal.ItemEspecial.garantirColunas(conn);   // 1.31.4: itens_venda.tipo_item
            conn.setAutoCommit(false);

            long idVendaGerado = -1;
            double totalVenda = 0.0;

            for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                totalVenda += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));
            }

            try (PreparedStatement stmtVenda = conn.prepareStatement(sqlVenda, Statement.RETURN_GENERATED_KEYS)) {
                stmtVenda.setInt(1, idCaixa);
                stmtVenda.setInt(2, idClienteFinal);
                stmtVenda.setString(3, nomeClienteFinal);
                stmtVenda.setDouble(4, totalVenda);
                stmtVenda.setString(5, formaPagamento);
                stmtVenda.setBoolean(6, ehCrediario);
                stmtVenda.setString(7, usuarioLogado);
                stmtVenda.setString(8, ipTerminalLocal);

                stmtVenda.executeUpdate();

                try (ResultSet rsKeys = stmtVenda.getGeneratedKeys()) {
                    if (rsKeys.next()) {
                        idVendaGerado = rsKeys.getLong(1);
                    }
                }
            }

            if (idVendaGerado == -1) {
                throw new SQLException("Falha ao obter o ID gerado para a venda.");
            }

            try (PreparedStatement stmtItem = conn.prepareStatement(sqlItem)) {
                for (int i = 0; i < tableModelItens.getRowCount(); i++) {
                    long codProd = Long.parseLong(tableModelItens.getValueAt(i, 1).toString().trim());
                    double qtd = converterQuantidade(tableModelItens.getValueAt(i, 3).toString());
                    double precoUnit = Double.parseDouble(tableModelItens.getValueAt(i, 5).toString().replace(",", "."));
                    double valorTotal = Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));

                    stmtItem.setLong(1, idVendaGerado);
                    stmtItem.setString(2, String.valueOf(codProd));
                    stmtItem.setDouble(3, qtd);
                    stmtItem.setDouble(4, precoUnit);
                    stmtItem.setDouble(5, valorTotal);
                    String tipoItem = tipoItemSemValor(i);   // 1.31.4: brinde / bonificado / troca / consignado
                    stmtItem.setString(6, tipoItem.isEmpty() ? null : tipoItem);

                    stmtItem.addBatch();
                }
                stmtItem.executeBatch();
            }

            // crédito de troca: baixa do saldo do cliente na MESMA transação da venda (trava contra uso duplo)
            if (creditoTroca > 0.0) {
                devolucao.DevolucaoRepository.usarCredito(conn, idClienteFinal,
                        java.math.BigDecimal.valueOf(creditoTroca).setScale(2, java.math.RoundingMode.HALF_UP), idVendaGerado, usuarioLogado);
            }

            conn.commit();
            ultimoIdVendaGerado = idVendaGerado;
            gravarAgendaEquipamentosDaVenda(idVendaGerado, idClienteFinal, nomeClienteFinal); // 1.10.0: datas, kit e anexos da chopeira

            if (creditoTroca > 0.0) {
                ControleCrediarioService fichaTroca = new ControleCrediarioService();
                // parte paga com o crédito de devolução: débito + crédito "TROCA" na ficha (não altera o saldo devedor)
                if (!fichaTroca.registrarVendaAVista(idVendaGerado, idClienteFinal, creditoTroca, "TROCA", usuarioLogado)) {
                    System.err.println("Atenção: troca do pedido " + idVendaGerado + " não lançada na ficha do cliente.");
                }
                double diferenca = Math.round((totalVenda - creditoTroca) * 100.0) / 100.0;
                if (diferenca > 0.0) {
                    boolean okDif = ehCrediario
                            ? fichaTroca.registrarVendaCrediario(idVendaGerado, idClienteFinal, diferenca, usuarioLogado)
                            : fichaTroca.registrarVendaAVista(idVendaGerado, idClienteFinal, diferenca,
                                    formaDiferenca == null || formaDiferenca.isEmpty() ? "DINHEIRO" : formaDiferenca, usuarioLogado);
                    if (!okDif) {
                        System.err.println("Atenção: diferença da troca do pedido " + idVendaGerado + " não lançada na ficha.");
                    }
                }
                return true;
            }

            if (ehCrediario) {
                ControleCrediarioService crediarioService = new ControleCrediarioService();
                boolean okCrediario = crediarioService.registrarVendaCrediario(
                        idVendaGerado,
                        idClienteFinal,
                        totalVenda,
                        usuarioLogado
                );

                if (!okCrediario) {
                    System.err.println("Atenção: A venda " + idVendaGerado + " foi gravada, mas o lançamento no crediário falhou.");
                }
            } else if (idClienteFinal > 1) {
                // Pedido à vista de cliente identificado: débito + pagamento na ficha do cliente
                // (fica registrado na ficha; o saldo devedor não muda). Consumidor balcão (1) não tem ficha.
                boolean ok = new ControleCrediarioService().registrarVendaAVista(
                        idVendaGerado, idClienteFinal, totalVenda, formaPagamento, usuarioLogado);
                if (!ok) {
                    System.err.println("Atenção: A venda " + idVendaGerado + " foi gravada, mas o lançamento na ficha do cliente falhou.");
                }
            }

            return true;

        } catch (Exception ex) {
            if (conn != null) {
                try { conn.rollback(); } catch (SQLException ignored) {}
            }
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao gravar venda no banco de dados:\n" + ex.getMessage(), "Erro de Gravação", JOptionPane.ERROR_MESSAGE);
            return false;
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException ignored) {}
            }
        }
    }

    /**
     * F11 (So pedido): pergunta se imprime o pedido na termica.
     * Ja vem com SIM selecionado (Enter imprime). S = Sim, N = Nao. Fechar/ESC = nao imprime.
     */
    private boolean perguntarImprimirNaTermica(long idVenda, boolean crediario) {
        final String SIM = "Sim, imprimir";
        final String NAO = "Não imprimir";
        String oQue = crediario ? "o comprovante do CREDIÁRIO (pedido com assinatura)" : "o pedido";
        JOptionPane pane = new JOptionPane(
                "<html>Pedido <b>" + idVenda + "</b> gravado.<br><br>"
                        + "Deseja imprimir " + oQue + " na <b>impressora térmica</b>?</html>",
                JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_OPTION, null,
                new Object[]{SIM, NAO}, SIM);
        JDialog d = pane.createDialog(this, "Imprimir na térmica?");
        // Atalhos S / N
        JRootPane rp = d.getRootPane();
        rp.registerKeyboardAction(e -> { pane.setValue(SIM); d.dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_S, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        rp.registerKeyboardAction(e -> { pane.setValue(NAO); d.dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_N, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.setVisible(true);
        d.dispose();
        boolean imprimir = SIM.equals(pane.getValue());
        System.out.println("[PDV] Pedido " + idVenda + " (So pedido): imprimir na termica = " + imprimir);
        return imprimir;
    }

    private void limparVendaAposFechamento() {
        sincronizandoBanco = true;
        if (tableModelItens != null) tableModelItens.setRowCount(0);
        quantidadesAnterioresGrid.clear();
        precosOriginaisGrid.clear();
        sincronizandoBanco = false;

        String sqlDelete = "DELETE FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'";
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sqlDelete)) {
            stmt.setString(1, ipTerminalLocal);
            stmt.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }

        atualizarTotalVenda();
        carregarPreVendasAtivasDoBanco();
        carregarClientePadrao();
        if (txtFiltroProd != null) txtFiltroProd.setText(""); // venda nova começa sem pesquisa
        recarregarGridMateriaisEstoque();
    }

    /**
     * Tecla MAIS (+): +1 na quantidade do item selecionado.
     * Tecla MENOS (-): -1 (mínimo 1, não permite zero).
     * Funciona no teclado normal e no teclado numérico.
     * As setas continuam navegando entre os itens.
     * O estoque é ajustado pelo listener da grade (debita/devolve a diferença).
     */
    private void configurarSetasQuantidade() {
        JTable tabela = localizarTabelaItens(getContentPane());
        if (tabela == null) return;

        InputMap im = tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        ActionMap am = tabela.getActionMap();

        // Tecla digitada '+' / '-' (vale para teclado normal e numérico, sem duplicar)
        im.put(KeyStroke.getKeyStroke('+'), "QTD_MAIS_UM");
        im.put(KeyStroke.getKeyStroke('-'), "QTD_MENOS_UM");

        am.put("QTD_MAIS_UM", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                alterarQuantidadeItemSelecionado(tabela, +1);
            }
        });
        am.put("QTD_MENOS_UM", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                alterarQuantidadeItemSelecionado(tabela, -1);
            }
        });
    }

    private void alterarQuantidadeItemSelecionado(JTable tabela, int delta) {
        if (tabela == null || tableModelItens == null || tableModelItens.getRowCount() == 0) return;
        if (tabela.isEditing()) return; // durante a digitação o + e o - não alteram a quantidade

        int viewRow = tabela.getSelectedRow();
        if (viewRow == -1) {
            JOptionPane.showMessageDialog(this, "Selecione um item para alterar a quantidade.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int modelRow = tabela.convertRowIndexToModel(viewRow);

        long codProd;
        try {
            codProd = Long.parseLong(tableModelItens.getValueAt(modelRow, 1).toString().trim());
        } catch (Exception ex) {
            return;
        }

        double qtdAtual = converterQuantidade(tableModelItens.getValueAt(modelRow, 3).toString());
        double novaQtd = qtdAtual + delta;

        if (novaQtd < 1) {
            Toolkit.getDefaultToolkit().beep();
            JOptionPane.showMessageDialog(this,
                    "A quantidade não pode ser zero.\nPara retirar o item, use o botão Remover ou a tecla Delete.",
                    "Quantidade Mínima", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Equipamento controlado (chopeira): não deixa passar das unidades disponíveis
        if (delta > 0 && !verificarEquipamentoControlado(String.valueOf(codProd),
                quantidadeNoPedido(String.valueOf(codProd), -1) + delta)) {
            return;
        }

        // Garante que a diferença de estoque seja calculada a partir DESTA linha
        // (evita erro quando o mesmo produto aparece em mais de uma linha)
        quantidadesAnterioresGrid.put(codProd, qtdAtual);

        // O listener da grade debita/devolve o estoque, recalcula subtotal e salva a pré-venda
        tableModelItens.setValueAt(novaQtd, modelRow, 3);

        // Mantém o mesmo item selecionado
        int novaView = tabela.convertRowIndexToView(modelRow);
        if (novaView >= 0) {
            tabela.setRowSelectionInterval(novaView, novaView);
            tabela.scrollRectToVisible(tabela.getCellRect(novaView, 0, true));
        }
    }

    private void configurarListenerMudancaGrid() {
        if (tableModelItens == null) return;
        tableModelItens.addTableModelListener(e -> {
            if (sincronizandoBanco) return;

            int row = e.getFirstRow();
            int col = e.getColumn();

            if (e.getType() == TableModelEvent.UPDATE && row >= 0 && row < tableModelItens.getRowCount()) {
                try {
                    sincronizandoBanco = true;

                    long codProd = Long.parseLong(tableModelItens.getValueAt(row, 1).toString().trim());
                    double qtd = converterQuantidade(tableModelItens.getValueAt(row, 3).toString());
                    double precoAtual = Double.parseDouble(tableModelItens.getValueAt(row, 5).toString().replace(",", "."));

                    if (col == 3) {
                        double qtdAnterior = quantidadesAnterioresGrid.getOrDefault(codProd, 0.0);
                        double diferenca = qtd - qtdAnterior;

                        // Equipamento controlado: quantidade maior que as unidades livres volta ao valor anterior
                        if (diferenca > 0 && !verificarEquipamentoControlado(String.valueOf(codProd),
                                quantidadeNoPedido(String.valueOf(codProd), -1))) {
                            qtd = qtdAnterior > 0 ? qtdAnterior : 1.0;
                            tableModelItens.setValueAt(qtd, row, 3);
                            diferenca = qtd - qtdAnterior;
                        }

                        if (diferenca > 0) {
                            debitarEstoqueBanco(codProd, diferenca);
                        } else if (diferenca < 0) {
                            devolverEstoqueBanco(codProd, Math.abs(diferenca));
                        }
                        quantidadesAnterioresGrid.put(codProd, qtd);
                    }

                    // Valor abaixo do custo / do preço de venda NÃO volta mais: a tela base (recalculaLinhaItem)
                    // mostra o aviso e as senhas são pedidas no F12 (validarPrecosParaFinalizacao).

                    if (col == 5) {
                        double precoOrig = precosOriginaisGrid.getOrDefault(codProd, precoAtual);
                        if (Math.abs(precoAtual - precoOrig) > 0.001 && !isLinhaAbaixoPrecoTabela(row)
                                && tipoItemSemValor(row).isEmpty()) {
                            String obsTexto = String.format("Val. Alterado de R$ %.2f para R$ %.2f", precoOrig, precoAtual);
                            int colObs = getIndiceColunaObservacao();
                            if (colObs >= 0) {
                                tableModelItens.setValueAt(obsTexto, row, colObs);
                            }
                        }
                    }

                    // 1.32.0: subtotal = quantidade x preço - desconto do item (coluna Desconto)
                    double totalLinha = Math.round(qtd * precoAtual * 100.0) / 100.0 - descontoLinha(row);
                    tableModelItens.setValueAt(String.format("%.2f", totalLinha), row, 6);

                } catch (Exception ex) {
                    ex.printStackTrace();
                } finally {
                    sincronizandoBanco = false;
                }

                salvarPreVendaNoBanco();
                atualizarTotalVenda();
                recarregarGridMateriaisEstoque();

            } else if (e.getType() == TableModelEvent.INSERT) {
                salvarPreVendaNoBanco();
                atualizarTotalVenda();
            }
        });
    }

    /**
     * Item incluído (ficha do material ou leitor de código): baixa o estoque no banco
     * e guarda a quantidade/preço da linha (base para as alterações seguintes na grade).
     */
    @Override
    protected void aposIncluirItem(String codProduto, double qtd, double preco) {
        long cod;
        try {
            cod = Long.parseLong(codProduto.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return;
        }
        debitarEstoqueBanco(cod, qtd);
        quantidadesAnterioresGrid.put(cod, qtd);
        precosOriginaisGrid.put(cod, preco);
        // O estoque em tela já foi baixado na memória; não recarrega o cadastro inteiro
        // a cada leitura (deixaria o leitor de código lento).
    }

    private void debitarEstoqueBanco(long codProduto, double qtdDebito) {
        String sql = "UPDATE produtos SET estoque = COALESCE(estoque,0) - ?, saldo_estoque = COALESCE(saldo_estoque,0) - ? WHERE codigo_produto = ? OR controle = ?";
        executarAtualizacaoEstoque(sql, qtdDebito, codProduto, -qtdDebito, estoque.Kardex.VENDA_PDV);
    }

    private void devolverEstoqueBanco(long codProduto, double qtdDevolucao) {
        String sql = "UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, saldo_estoque = COALESCE(saldo_estoque,0) + ? WHERE codigo_produto = ? OR controle = ?";
        executarAtualizacaoEstoque(sql, qtdDevolucao, codProduto, qtdDevolucao, estoque.Kardex.RETORNO_PDV);
    }

    /** Atualiza o estoque e registra o movimento na ficha Kardex (mesma conexão). */
    private void executarAtualizacaoEstoque(String sql, double qtd, long codProduto, double movimento, String tipoKardex) {
        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setDouble(1, qtd);
            stmt.setDouble(2, qtd);
            stmt.setLong(3, codProduto);
            stmt.setLong(4, codProduto);
            String cliente = (txtCliNome != null && !txtCliNome.getText().trim().isEmpty())
                    ? txtCliNome.getText().trim() : nomeClienteSelecionado;
            if (movimento < 0) {
                // 1.27.0: produto com origem (barril de chopp): transfere da origem o que falta, antes da baixa
                estoque.ProdutoOrigem.abastecerPorCodigo(conn, codProduto, -movimento, estoque.Kardex.info()
                        .doc("PDV terminal " + ipTerminalLocal).pessoa(cliente).usuario(usuarioLogado).origem("PDV"));
            }
            if (stmt.executeUpdate() > 0) {
                estoque.Kardex.registrarPorCodigo(conn, codProduto, movimento, tipoKardex, estoque.Kardex.info()
                        .doc("PDV terminal " + ipTerminalLocal)
                        .pessoa(cliente)
                        .usuario(usuarioLogado)
                        .origem("PDV"));
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private void configurarBotaoRemoverItem() {
        JButton btnRemover = localizarBotao(this.getContentPane(), "Remover Item");
        if (btnRemover == null) btnRemover = localizarBotao(this.getContentPane(), "Remover");

        if (btnRemover != null) {
            for (ActionListener al : btnRemover.getActionListeners()) {
                btnRemover.removeActionListener(al);
            }
            btnRemover.addActionListener(e -> excluirItemSelecionadoGrid(localizarTabelaItens(getContentPane())));
        }
    }

    private void configurarAtalhoExclusaoItem() {
        Action acaoExcluir = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                excluirItemSelecionadoGrid(localizarTabelaItens(getContentPane()));
            }
        };

        JTable tabelaItens = localizarTabelaItens(this.getContentPane());
        if (tabelaItens != null) {
            tabelaItens.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "excluirItemGrid");
            tabelaItens.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "excluirItemGrid");
            tabelaItens.getActionMap().put("excluirItemGrid", acaoExcluir);
        }
    }

    /**
     * Remove o item selecionado na grid, realiza a exclusão física do registro
     * correspondente na tabela `pre_vendas` e estorna o estoque.
     */
    private void excluirItemSelecionadoGrid(JTable tabelaItens) {
        if (tabelaItens == null) tabelaItens = localizarTabelaItens(this.getContentPane());
        if (tableModelItens == null || tableModelItens.getRowCount() == 0) return;

        int viewRow = (tabelaItens != null) ? tabelaItens.getSelectedRow() : -1;

        // Sem seleção: remove o último item lançado
        int modelRow = (viewRow == -1) ? tableModelItens.getRowCount() - 1
                : ((tabelaItens != null && viewRow < tabelaItens.getRowCount())
                    ? tabelaItens.convertRowIndexToModel(viewRow) : viewRow);

        if (modelRow < 0 || modelRow >= tableModelItens.getRowCount()) return;

        try {
            long codProd = Long.parseLong(tableModelItens.getValueAt(modelRow, 1).toString().trim());
            double qtdExcluir = converterQuantidade(tableModelItens.getValueAt(modelRow, 3).toString());

            // 1. Estorna a quantidade de volta ao estoque
            devolverEstoqueBanco(codProd, qtdExcluir);

            // 2. Remove fisicamente o item da tabela pre_vendas no BD
            String sqlDeletePreVendaItem = "DELETE FROM pre_vendas " +
                    "WHERE IP_TERMINAL = ? AND COD_PRODUTO = ? AND STATUS = 'EM_DIGITACAO' LIMIT 1";

            try (Connection conn = obterConexao();
                 PreparedStatement stmtDel = conn.prepareStatement(sqlDeletePreVendaItem)) {
                stmtDel.setString(1, this.ipTerminalLocal);
                stmtDel.setLong(2, codProd);
                stmtDel.executeUpdate();
            }

            quantidadesAnterioresGrid.remove(codProd);
            precosOriginaisGrid.remove(codProd);

            // 3. Remove a linha da interface sem acionar re-salvamentos desnecessários
            sincronizandoBanco = true;
            tableModelItens.removeRow(modelRow);
            reordenarNumeracaoItens();
            sincronizandoBanco = false;

            atualizarTotalVenda();
            recarregarGridMateriaisEstoque();
            carregarPreVendasAtivasDoBanco();

        } catch (Exception ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao deletar item da pré-venda: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    public String obterObservacaoDaLinha(int row) {
        if (tableModelItens != null && row >= 0 && row < tableModelItens.getRowCount() && tableModelItens.getColumnCount() >= 8) {
            Object val = tableModelItens.getValueAt(row, 7);
            return val != null ? val.toString() : "";
        }
        return "";
    }

    protected void recarregarGridMateriaisEstoque() {
        carregarProdutosDoBanco();
        reaplicarFiltroProdutos(); // 1.9.3: mantém a pesquisa digitada (antes voltava a mostrar todos os produtos)
    }

    // =====================================================================
    // 1.9.3: PRODUTOS SEMPRE ATUALIZADOS NA TELA DE VENDAS
    // Produto novo ou alterado (preco, descricao, estoque) no cadastro, na entrada de nota, na integracao ou em
    // OUTRO computador aparece na grade sem precisar fechar a tela: confere a cada 30 s (CHECKSUM da tabela
    // produtos, leve) e recarrega so quando mudou. O filtro digitado e o produto selecionado continuam.
    // =====================================================================
    private static final int INTERVALO_CONFERENCIA_MS = 30_000;
    /** Coluna "Controle" da grade de produtos (ver linhaGridProduto). */
    private static final int COL_CONTROLE_GRID = 4;
    private javax.swing.Timer timerProdutos;
    private volatile String assinaturaProdutos;
    private volatile boolean recarregandoProdutos;

    /** Chamado por quem grava produto neste computador (cadastro, entrada de NF, integracao): atualiza na hora. */
    public static void notificarProdutosAlterados() {
        SistemaVendasSAPExtendido t = telaAberta.get();
        if (t != null) t.recarregarProdutosEmSegundoPlano(true);
    }

    private void iniciarAtualizacaoAutomaticaProdutos() {
        new Thread(() -> assinaturaProdutos = lerAssinaturaProdutos(), "pdv-assinatura").start();
        timerProdutos = new javax.swing.Timer(INTERVALO_CONFERENCIA_MS, e -> {
            if (telaAberta.get() != this) { timerProdutos.stop(); return; } // tela fechada ou outra aberta
            recarregarProdutosEmSegundoPlano(false);
        });
        timerProdutos.setRepeats(true);
        timerProdutos.start();
    }

    /** Assinatura do conteudo da tabela produtos (muda quando qualquer produto muda). null se falhar. */
    private String lerAssinaturaProdutos() {
        try (Connection c = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("CHECKSUM TABLE produtos")) {
            return rs.next() ? String.valueOf(rs.getObject(2)) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** forcar = true: recarrega mesmo sem conferir a assinatura (aviso vindo deste computador). */
    private void recarregarProdutosEmSegundoPlano(boolean forcar) {
        if (recarregandoProdutos) return;
        recarregandoProdutos = true;
        new Thread(() -> {
            try {
                String nova = lerAssinaturaProdutos();
                if (!forcar && (nova == null || nova.equals(assinaturaProdutos))) return;
                Object[][] antes = baseProdutos;
                carregarProdutosDoBanco(); // troca baseProdutos (lido inteiro antes de trocar)
                if (baseProdutos == null || baseProdutos.length == 0) { baseProdutos = antes; return; }
                assinaturaProdutos = nova;
                SwingUtilities.invokeLater(this::reaplicarFiltroProdutos);
            } finally {
                recarregandoProdutos = false;
            }
        }, "pdv-recarregar-produtos").start();
    }

    /** Refaz a grade de produtos com o filtro atual e volta a selecionar o mesmo produto. */
    private void reaplicarFiltroProdutos() {
        if (tableModelProdutos == null) return;
        String codigoSelecionado = null;
        JTable grade = gridProdutos;
        if (grade != null && grade.getSelectedRow() >= 0) {
            Object v = tableModelProdutos.getValueAt(grade.convertRowIndexToModel(grade.getSelectedRow()), COL_CONTROLE_GRID);
            codigoSelecionado = v == null ? null : v.toString();
        }
        if (txtFiltroProd != null) filtrarGridProdutos(); else atualizarGridProdutos();
        if (grade != null && codigoSelecionado != null) {
            for (int i = 0; i < tableModelProdutos.getRowCount(); i++) {
                Object v = tableModelProdutos.getValueAt(i, COL_CONTROLE_GRID);
                if (v != null && codigoSelecionado.equals(v.toString())) {
                    int r = grade.convertRowIndexToView(i);
                    if (r >= 0) grade.setRowSelectionInterval(r, r);
                    break;
                }
            }
        }
    }

    protected void reordenarNumeracaoItens() {
        if (tableModelItens == null) return;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            tableModelItens.setValueAt(i + 1, i, 0);
        }
    }

    private JTable localizarTabelaItens(Container container) {
        if (container == null) return null;
        for (Component c : container.getComponents()) {
            if (c instanceof JTable && c != gridPreVendasAtivas) {
                JTable tabela = (JTable) c;
                if (tabela.getModel() == tableModelItens) return tabela;
            }
            if (c instanceof Container) {
                JTable res = localizarTabelaItens((Container) c);
                if (res != null) return res;
            }
        }
        return null;
    }

    private JButton localizarBotao(Container container, String texto) {
        if (container == null) return null;
        for (Component c : container.getComponents()) {
            if (c instanceof JButton) {
                JButton b = (JButton) c;
                if (b.getText() != null && b.getText().equalsIgnoreCase(texto)) return b;
            }
            if (c instanceof Container) {
                JButton res = localizarBotao((Container) c, texto);
                if (res != null) return res;
            }
        }
        return null;
    }

    private JTextField localizarTextField(Container container, String nomeComponente) {
        if (container == null) return null;
        for (Component c : container.getComponents()) {
            if (c instanceof JTextField) {
                JTextField tf = (JTextField) c;
                if (nomeComponente.equals(tf.getName())) return tf;
            }
            if (c instanceof Container) {
                JTextField res = localizarTextField((Container) c, nomeComponente);
                if (res != null) return res;
            }
        }
        return null;
    }
}