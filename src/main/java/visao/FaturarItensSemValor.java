package visao;

import fiscal.ItemEspecial;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.31.4: FATURAR item sem valor (bonificado / consignado / brinde / troca) que o cliente consumiu.
 * Gera um pedido NOVO (venda efetiva) com o preco, ligado ao pedido de origem, e SEM mexer no estoque
 * (o estoque ja foi baixado quando o item saiu sem valor). Depois emite a nota do pedido novo normalmente.
 * No pedido de origem o item fica marcado: itens_venda.faturado_qtd / faturado_pedidos.
 * Pode faturar parte da quantidade (ex.: consignado de 10, o cliente usou 4) e o resto depois.
 *
 * 1.31.5: DEVOLVER ao estoque a parte que o cliente nao consumiu (itens_venda.devolvido_qtd + Kardex),
 * e a lista de TODOS os consignados em aberto (botao "Faturar Consignado" da tela de vendas).
 */
public class FaturarItensSemValor extends JDialog {

    public static final String[] FORMAS = {"DINHEIRO", "PIX", "CARTAO DEBITO", "CARTAO CREDITO", "CREDIARIO"};
    private static final String TITULO = "Faturar / devolver consignado";

    /** Uma linha sem valor do pedido de origem. */
    public static class Linha {
        public long idItem;
        public int controle;
        public String codigo = "", descricao = "", unidade = "UN", tipo = "";
        public double quantidade, faturado, devolvido, preco;
        public double disponivel() { return Math.max(0, Math.round((quantidade - faturado - devolvido) * 1000.0) / 1000.0); }
    }

    /** Dados do pedido de origem. */
    public static class Origem {
        public long idVenda;
        public int idCliente;
        public String nomeCliente = "";
        public boolean cancelado;
        public final List<Linha> linhas = new ArrayList<>();
    }

    // ------------------------------------------------------------------ dados

    public static Origem carregar(long idVenda) throws Exception {
        Origem o = new Origem();
        o.idVenda = idVenda;
        try (Connection c = util.Conexao.getConexao()) {
            ItemEspecial.garantirColunas(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT id_cliente, nome_cliente FROM vendas WHERE id = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("Pedido " + idVenda + " não encontrado.");
                    o.idCliente = rs.getInt(1);
                    o.nomeCliente = rs.getString(2) == null ? "" : rs.getString(2);
                }
            }
            try {
                if (cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c)) {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM vendas WHERE id = ? AND "
                            + cancelamento.CancelamentoRepository.condicaoCancelado(""))) {
                        ps.setLong(1, idVenda);
                        try (ResultSet rs = ps.executeQuery()) { o.cancelado = rs.next() && rs.getInt(1) > 0; }
                    }
                }
            } catch (Exception semCancelamento) { /* base sem a estrutura de cancelamento */ }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT i.id AS id_item, i.codigo_produto AS cod_item, i.quantidade AS qtd_item, i.tipo_item, "
                            + "i.faturado_qtd, i.devolvido_qtd, p.* FROM itens_venda i "
                            + "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                            + "WHERE i.venda_id = ? AND i.tipo_item IS NOT NULL AND i.tipo_item <> '' ORDER BY i.id")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    java.util.Set<String> cols = colunas(rs);
                    while (rs.next()) {
                        Linha l = lerLinha(rs, cols);
                        if (l != null) o.linhas.add(l);
                    }
                }
            }
        }
        return o;
    }

    private static java.util.Set<String> colunas(ResultSet rs) throws SQLException {
        java.util.Set<String> cols = new java.util.HashSet<>();
        ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i).toLowerCase());
        return cols;
    }

    /** Le uma linha (colunas id_item, cod_item, qtd_item, tipo_item, faturado_qtd, devolvido_qtd + produtos.*). */
    private static Linha lerLinha(ResultSet rs, java.util.Set<String> cols) throws SQLException {
        String tipo = ItemEspecial.normalizar(rs.getString("tipo_item"));
        if (tipo.isEmpty()) return null;
        Linha l = new Linha();
        l.idItem = rs.getLong("id_item");
        l.codigo = rs.getString("cod_item") == null ? "" : rs.getString("cod_item").trim();
        try { l.controle = Integer.parseInt(l.codigo.replaceAll("\\D", "")); } catch (Exception e) { l.controle = 0; }
        int ctrl = (int) numero(rs, cols, "controle");
        if (ctrl > 0) l.controle = ctrl;
        l.quantidade = rs.getDouble("qtd_item");
        l.tipo = tipo;
        l.faturado = rs.getDouble("faturado_qtd");
        l.devolvido = rs.getDouble("devolvido_qtd");
        l.descricao = texto(rs, cols, "descricao");
        if (l.descricao.isEmpty()) l.descricao = "PRODUTO " + l.codigo;
        String un = texto(rs, cols, "unidade");
        l.unidade = un.isEmpty() ? "UN" : un.toUpperCase();
        double margem = numero(rs, cols, "preco_margem");
        double preco = numero(rs, cols, "preco_venda");
        if (preco <= 0) preco = numero(rs, cols, "preco");
        l.preco = margem > 0 ? margem : preco;
        return l;
    }

    private static String texto(ResultSet rs, java.util.Set<String> cols, String c) throws SQLException {
        if (!cols.contains(c)) return "";
        String v = rs.getString(c);
        return v == null ? "" : v.trim();
    }

    private static double numero(ResultSet rs, java.util.Set<String> cols, String c) throws SQLException {
        if (!cols.contains(c)) return 0;
        try { return rs.getDouble(c); } catch (SQLException e) { return 0; }
    }

    /**
     * Grava o pedido novo (vendas + itens_venda, sem mexer no estoque) e marca o faturado no pedido de origem.
     * @param quantidades quantidade a faturar de cada linha (0 = nao fatura)
     * @param precos preco unitario de cada linha
     * @return numero do pedido novo
     */
    public static long faturar(Origem o, double[] quantidades, double[] precos, String forma, String usuario, String ip)
            throws Exception {
        boolean crediario = "CREDIARIO".equalsIgnoreCase(forma);
        if (crediario && o.idCliente <= 1) throw new Exception("Crediário precisa de cliente cadastrado (não serve o consumidor).");
        double total = 0;
        int n = 0;
        for (int i = 0; i < o.linhas.size(); i++) {
            double q = quantidades[i];
            if (q <= 0) continue;
            Linha l = o.linhas.get(i);
            if (q > l.disponivel() + 0.0005)
                throw new Exception(l.descricao + ": só há " + fmtQtd(l.disponivel()) + " para faturar.");
            if (precos[i] <= 0) throw new Exception(l.descricao + ": informe o preço.");
            total += Math.round(q * precos[i] * 100.0) / 100.0;
            n++;
        }
        if (n == 0) throw new Exception("Informe a quantidade a faturar em pelo menos um item.");
        total = Math.round(total * 100.0) / 100.0;

        long idNovo;
        try (Connection c = util.Conexao.getConexao()) {
            ItemEspecial.garantirColunas(c);
            c.setAutoCommit(false);
            try {
                int idCaixa = 0;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id_caixa FROM caixa WHERE status = 'ABERTO' ORDER BY (ip_terminal = ?) DESC, id_caixa DESC LIMIT 1")) {
                    ps.setString(1, ip);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) idCaixa = rs.getInt(1); }
                } catch (SQLException semCaixa) { /* sem tabela caixa */ }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO vendas (id_caixa, id_cliente, nome_cliente, valor_total, "
                        + "forma_pagamento, eh_crediario, usuario, ip_terminal, data_venda) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, idCaixa);
                    ps.setInt(2, o.idCliente);
                    ps.setString(3, o.nomeCliente);
                    ps.setDouble(4, total);
                    ps.setString(5, forma);
                    ps.setBoolean(6, crediario);
                    ps.setString(7, usuario);
                    ps.setString(8, ip);
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (!rs.next()) throw new SQLException("Falha ao obter o número do pedido novo.");
                        idNovo = rs.getLong(1);
                    }
                }
                try (PreparedStatement ins = c.prepareStatement("INSERT INTO itens_venda (venda_id, codigo_produto, quantidade, "
                        + "valor_unitario, valor_total, tipo_item) VALUES (?, ?, ?, ?, ?, NULL)");
                     PreparedStatement upd = c.prepareStatement("UPDATE itens_venda SET faturado_qtd = COALESCE(faturado_qtd, 0) + ?, "
                             + "faturado_pedidos = CONCAT_WS(',', NULLIF(faturado_pedidos, ''), ?) WHERE id = ?")) {
                    for (int i = 0; i < o.linhas.size(); i++) {
                        double q = quantidades[i];
                        if (q <= 0) continue;
                        Linha l = o.linhas.get(i);
                        ins.setLong(1, idNovo);
                        ins.setString(2, l.codigo);
                        ins.setDouble(3, q);
                        ins.setDouble(4, precos[i]);
                        ins.setDouble(5, Math.round(q * precos[i] * 100.0) / 100.0);
                        ins.addBatch();
                        upd.setDouble(1, q);
                        upd.setString(2, String.valueOf(idNovo));
                        upd.setLong(3, l.idItem);
                        upd.addBatch();
                    }
                    ins.executeBatch();
                    upd.executeBatch();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        // ficha do cliente, igual ao fechamento do PDV
        try {
            ControleCrediarioService ficha = new ControleCrediarioService();
            if (crediario) ficha.registrarVendaCrediario(idNovo, o.idCliente, total, usuario);
            else if (o.idCliente > 1) ficha.registrarVendaAVista(idNovo, o.idCliente, total, forma, usuario);
        } catch (Exception e) {
            System.err.println("[Faturar sem valor] Pedido " + idNovo + " gravado, mas a ficha do cliente falhou: " + e.getMessage());
        }
        System.out.println("[Faturar sem valor] Pedido " + o.idVenda + " -> pedido " + idNovo + " (R$ " + total + ", " + forma + ")");
        return idNovo;
    }

    /**
     * 1.31.5: devolve ao estoque a parte que o cliente NAO consumiu (volta para o estoque + Kardex DEVOLUCAO_CLIENTE)
     * e marca itens_venda.devolvido_qtd no pedido de origem. O que sobrar continua em aberto para faturar depois.
     * @return quantas linhas foram devolvidas
     */
    public static int devolver(Origem o, double[] quantidades, String usuario) throws Exception {
        int n = 0;
        for (int i = 0; i < o.linhas.size(); i++) {
            double q = quantidades[i];
            if (q <= 0) continue;
            Linha l = o.linhas.get(i);
            if (q > l.disponivel() + 0.0005)
                throw new Exception(l.descricao + ": só há " + fmtQtd(l.disponivel()) + " em aberto para devolver.");
            n++;
        }
        if (n == 0) return 0;
        try (Connection c = util.Conexao.getConexao()) {
            ItemEspecial.garantirColunas(c);
            c.setAutoCommit(false);
            try (PreparedStatement est = c.prepareStatement("UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, "
                    + "saldo_estoque = COALESCE(saldo_estoque,0) + ? WHERE controle = ?");
                 PreparedStatement upd = c.prepareStatement("UPDATE itens_venda SET devolvido_qtd = COALESCE(devolvido_qtd, 0) + ? "
                         + "WHERE id = ?")) {
                for (int i = 0; i < o.linhas.size(); i++) {
                    double q = quantidades[i];
                    if (q <= 0) continue;
                    Linha l = o.linhas.get(i);
                    if (l.controle > 0) {
                        est.setDouble(1, q);
                        est.setDouble(2, q);
                        est.setInt(3, l.controle);
                        if (est.executeUpdate() > 0) {
                            estoque.Kardex.registrar(c, l.controle, q, estoque.Kardex.DEVOLUCAO_CLIENTE, estoque.Kardex.info()
                                    .doc("PEDIDO " + o.idVenda + " - " + l.tipo + " NAO CONSUMIDO")
                                    .pessoa(o.nomeCliente).usuario(usuario).origem("PDV"));
                        }
                    }
                    upd.setDouble(1, q);
                    upd.setLong(2, l.idItem);
                    upd.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        System.out.println("[Faturar sem valor] Pedido " + o.idVenda + ": " + n + " item(ns) devolvido(s) ao estoque");
        return n;
    }

    static String fmtQtd(double q) {
        return q == Math.rint(q) ? String.valueOf((long) q) : String.format("%.3f", q).replaceAll("0+$", "");
    }

    // ------------------------------------------------------------------ tela do pedido

    /** Pergunta o numero do pedido (sugere o selecionado) e abre a tela. */
    public static void abrir(Component pai, Long sugerido) {
        String s = JOptionPane.showInputDialog(pai, "Número do pedido com o item bonificado / consignado:",
                sugerido == null ? "" : String.valueOf(sugerido));
        if (s == null || s.trim().isEmpty()) return;
        long id;
        try { id = Long.parseLong(s.replaceAll("\\D", "")); } catch (Exception e) { return; }
        abrirPedido(pai, id);
    }

    /** Abre a tela de faturar / devolver de um pedido. */
    public static void abrirPedido(Component pai, long id) {
        Origem o;
        try {
            o = carregar(id);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, e.getMessage(), TITULO, JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (o.cancelado) {
            JOptionPane.showMessageDialog(pai, "O pedido " + id + " está CANCELADO.", TITULO, JOptionPane.WARNING_MESSAGE);
            return;
        }
        boolean temDisponivel = false;
        for (Linha l : o.linhas) if (l.disponivel() > 0) temDisponivel = true;
        if (!temDisponivel) {
            JOptionPane.showMessageDialog(pai, o.linhas.isEmpty()
                            ? "O pedido " + id + " não tem item sem valor (brinde / bonificado / troca / consignado)."
                            : "Os itens sem valor do pedido " + id + " já foram todos faturados ou devolvidos.",
                    TITULO, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        new FaturarItensSemValor(w, o).setVisible(true);
    }

    // colunas da tabela do pedido
    private static final int C_DISP = 4, C_QTD = 5, C_PRECO = 6, C_TOTAL = 7;

    private final Origem origem;
    private final DefaultTableModel modelo;
    private final JTable tabela;
    private final JComboBox<String> cbForma = new JComboBox<>(FORMAS);
    private final JLabel lblTotal = new JLabel();
    private final Component pai;

    /**
     * 1.31.5: uma coluna de QUANTIDADE e dois botoes separados:
     *  - "Faturar (gerar pedido)": o que o cliente pagou vira um pedido novo e segue o processo normal
     *    (escolher o documento e a Ordem de Entrega);
     *  - "Retornar ao estoque": o que voltou sem usar, com aviso de que volta para o estoque.
     */
    private FaturarItensSemValor(Window w, Origem o) {
        super(w, "Consignado / bonificado - pedido " + o.idVenda, ModalityType.APPLICATION_MODAL);
        this.origem = o;
        this.pai = w;
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JLabel topo = new JLabel("<html><b>Pedido " + o.idVenda + " - " + o.nomeCliente.replace("<", "&lt;") + "</b><br>"
                + "Informe a <b>Quantidade</b> de cada item e escolha o que fazer com ela:<br>"
                + "&nbsp;&bull; <b>Faturar (gerar pedido)</b>: o cliente pagou. Gera um pedido novo (venda de hoje) e segue "
                + "o processo normal (documento e Ordem de Entrega).<br>"
                + "&nbsp;&bull; <b>Retornar ao estoque</b>: voltou sem usar. A quantidade <b>volta para o estoque</b>.<br>"
                + "O que sobrar fica em aberto para depois. Quantidade 0 = não mexe no item.</html>");
        raiz.add(topo, BorderLayout.NORTH);

        modelo = new DefaultTableModel(new String[]{"Tipo", "Código", "Descrição", "UN", "Em aberto", "Quantidade",
                "Preço Unit.", "Total"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == C_QTD || c == C_PRECO; }
        };
        for (Linha l : o.linhas) {
            modelo.addRow(new Object[]{l.tipo, l.codigo, l.descricao, l.unidade, fmtQtd(l.disponivel()),
                    fmtQtd(l.disponivel()), String.format("%.2f", l.preco), ""});
        }
        tabela = new JTable(modelo);
        tabela.setRowHeight(26);
        tabela.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(300);
        modelo.addTableModelListener(e -> { if (e.getColumn() != C_TOTAL) recalcular(); });
        recalcular();
        raiz.add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel baixo = new JPanel(new BorderLayout(8, 0));
        JPanel forma = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        forma.add(new JLabel("Forma de pagamento:"));
        forma.add(cbForma);
        forma.add(Box.createHorizontalStrut(16));
        lblTotal.setFont(lblTotal.getFont().deriveFont(Font.BOLD, 15f));
        forma.add(lblTotal);
        baixo.add(forma, BorderLayout.CENTER);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton bFaturar = botao("Faturar (gerar pedido)", new Color(30, 130, 60));
        JButton bRetornar = botao("Retornar ao estoque", new Color(200, 100, 20));
        JButton bCancelar = new JButton("Cancelar");
        bFaturar.addActionListener(e -> faturarTela());
        bRetornar.addActionListener(e -> retornarTela());
        bCancelar.addActionListener(e -> dispose());
        botoes.add(bCancelar);
        botoes.add(bRetornar);
        botoes.add(bFaturar);
        baixo.add(botoes, BorderLayout.EAST);
        raiz.add(baixo, BorderLayout.SOUTH);

        setContentPane(raiz);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1000, 420);
        setLocationRelativeTo(w);
    }

    private static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFont(b.getFont().deriveFont(Font.BOLD, b.getFont().getSize2D() + 1f));
        b.setFocusPainted(false);
        return b;
    }

    private static double num(Object v) {
        if (v == null) return 0;
        String s = v.toString().trim();
        if (s.isEmpty()) return 0;
        if (s.contains(",")) s = s.replace(".", "").replace(',', '.');
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    private void recalcular() {
        double total = 0;
        for (int i = 0; i < modelo.getRowCount(); i++) {
            double t = Math.round(num(modelo.getValueAt(i, C_QTD)) * num(modelo.getValueAt(i, C_PRECO)) * 100.0) / 100.0;
            total += t;
            String txt = String.format("%.2f", t);
            if (!txt.equals(modelo.getValueAt(i, C_TOTAL))) modelo.setValueAt(txt, i, C_TOTAL);
        }
        lblTotal.setText(String.format("TOTAL: R$ %.2f", total));
    }

    /** Le e confere a coluna Quantidade. null = algo errado (ja avisou). */
    private double[] quantidades(StringBuilder resumo) {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        int n = origem.linhas.size();
        double[] q = new double[n];
        boolean algum = false;
        for (int i = 0; i < n; i++) {
            Linha l = origem.linhas.get(i);
            q[i] = num(modelo.getValueAt(i, C_QTD));
            if (q[i] < 0) {
                JOptionPane.showMessageDialog(this, l.descricao + ": quantidade negativa.", TITULO, JOptionPane.WARNING_MESSAGE);
                return null;
            }
            if (q[i] > l.disponivel() + 0.0005) {
                JOptionPane.showMessageDialog(this, l.descricao + ": só há " + fmtQtd(l.disponivel()) + " em aberto.",
                        TITULO, JOptionPane.WARNING_MESSAGE);
                return null;
            }
            if (q[i] > 0) {
                algum = true;
                resumo.append("\n   ").append(fmtQtd(q[i])).append(' ').append(l.unidade).append(" - ").append(l.descricao);
            }
        }
        if (!algum) {
            JOptionPane.showMessageDialog(this, "Informe a quantidade em pelo menos um item.", TITULO, JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return q;
    }

    private static String usuario() {
        try {
            String u = SessaoUsuario.getInstancia().getUsuario();
            return u == null ? "" : u;
        } catch (Exception e) {
            return "";
        }
    }

    /** Botao "Faturar (gerar pedido)": pedido novo e o processo normal (documento + Ordem de Entrega). */
    private void faturarTela() {
        StringBuilder resumo = new StringBuilder();
        double[] q = quantidades(resumo);
        if (q == null) return;
        double[] p = new double[q.length];
        for (int i = 0; i < q.length; i++) p[i] = num(modelo.getValueAt(i, C_PRECO));
        String ip = "127.0.0.1";
        try { ip = java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception ignorado) { }
        long novo;
        try {
            novo = faturar(origem, q, p, String.valueOf(cbForma.getSelectedItem()), usuario(), ip);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), TITULO, JOptionPane.WARNING_MESSAGE);
            return;
        }
        dispose();
        JOptionPane.showMessageDialog(pai, "Pedido N. " + novo + " gerado (origem: pedido " + origem.idVenda + ")." + resumo
                        + "\n\nEntra no faturamento de hoje. Agora escolha o documento.",
                TITULO, JOptionPane.INFORMATION_MESSAGE);
        // processo normal, igual ao fim da venda: documento e depois a Ordem de Entrega
        EscolhaDocumentoVenda.perguntarEEmitir(pai, novo);
        Object[] opOrdem = {"Sim (Térmica ou A4)", "Não"};
        int r = JOptionPane.showOptionDialog(pai, "Pedido N. " + novo + "\n\nEmitir a ORDEM DE ENTREGA?", "Ordem de Entrega",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, opOrdem, opOrdem[0]);
        if (r == 0) EntregaPedido.abrir(pai, novo, usuario());
    }

    /** Botao "Retornar ao estoque": avisa que volta para o estoque e grava. */
    private void retornarTela() {
        StringBuilder resumo = new StringBuilder();
        double[] q = quantidades(resumo);
        if (q == null) return;
        Object[] op = {"Sim, retornar ao estoque", "Cancelar"};
        int r = JOptionPane.showOptionDialog(this, "ATENÇÃO: estes itens vão RETORNAR PARA O ESTOQUE" + resumo
                        + "\n\nNão gera venda nem nota. O estoque desses produtos vai aumentar.\nConfirma?",
                "Retornar ao estoque - pedido " + origem.idVenda, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
                null, op, op[1]);
        if (r != 0) return;
        try {
            devolver(origem, q, usuario());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível retornar ao estoque:\n" + e.getMessage(), TITULO,
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        dispose();
        JOptionPane.showMessageDialog(pai, "Retornado ao estoque:" + resumo, TITULO, JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------ lista dos consignados em aberto

    /** Um pedido com consignado em aberto (para a lista). */
    public static class Pendente {
        public long idVenda;
        public Timestamp data;
        public String cliente = "";
        public final List<String> itens = new ArrayList<>();
        public double qtdAberta, valorEstimado;
    }

    /** 1.31.5: todos os pedidos com item CONSIGNADO ainda em aberto (nem faturado nem devolvido), mais antigos primeiro. */
    public static List<Pendente> consignadosEmAberto() throws Exception {
        Map<Long, Pendente> mapa = new LinkedHashMap<>();
        try (Connection c = util.Conexao.getConexao()) {
            ItemEspecial.garantirColunas(c);
            String semCancelado = "";
            try {
                if (cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c))
                    semCancelado = " AND NOT (" + cancelamento.CancelamentoRepository.condicaoCancelado("v") + ")";
            } catch (Exception ignorado) { }
            String sql = "SELECT v.id AS id_venda, v.data_venda, v.nome_cliente, i.id AS id_item, i.codigo_produto AS cod_item, "
                    + "i.quantidade AS qtd_item, i.tipo_item, i.faturado_qtd, i.devolvido_qtd, p.* "
                    + "FROM itens_venda i JOIN vendas v ON v.id = i.venda_id "
                    + "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                    + "WHERE UPPER(i.tipo_item) = 'CONSIGNADO' "
                    + "AND i.quantidade - COALESCE(i.faturado_qtd, 0) - COALESCE(i.devolvido_qtd, 0) > 0.0005"
                    + semCancelado + " ORDER BY v.data_venda, v.id, i.id";
            try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                java.util.Set<String> cols = colunas(rs);
                while (rs.next()) {
                    Linha l = lerLinha(rs, cols);
                    if (l == null || l.disponivel() <= 0) continue;
                    long id = rs.getLong("id_venda");
                    Pendente pd = mapa.get(id);
                    if (pd == null) {
                        pd = new Pendente();
                        pd.idVenda = id;
                        pd.data = util.DataBanco.ler(rs, "data_venda");
                        String nome = rs.getString("nome_cliente");
                        pd.cliente = nome == null ? "" : nome.trim();
                        mapa.put(id, pd);
                    }
                    pd.itens.add(fmtQtd(l.disponivel()) + " " + l.unidade + " " + l.descricao);
                    pd.qtdAberta += l.disponivel();
                    pd.valorEstimado += Math.round(l.disponivel() * l.preco * 100.0) / 100.0;
                }
            }
        }
        return new ArrayList<>(mapa.values());
    }

    /** 1.31.5: tela com todos os consignados em aberto (botao "Faturar Consignado" da tela de vendas). */
    public static void abrirListaConsignados(Component pai) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        final JDialog d = new JDialog(w, "Consignados em aberto", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        raiz.add(new JLabel("<html><b>Pedidos com CONSIGNADO em aberto</b> (ainda não faturado nem devolvido).<br>"
                + "Selecione o pedido e clique em <b>Abrir pedido</b> (ou dê dois cliques). Lá você escolhe: "
                + "<b>Faturar</b> o que o cliente pagou (vira venda de hoje, entra no faturamento do dia) ou <b>Retornar ao estoque</b> o que voltou.</html>"),
                BorderLayout.NORTH);

        final DefaultTableModel mod = new DefaultTableModel(new String[]{"Pedido", "Data", "Cliente", "Itens em aberto",
                "Qtd", "Valor estimado (R$)"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        final JTable tab = new JTable(mod);
        tab.setRowHeight(26);
        tab.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tab.getColumnModel().getColumn(0).setPreferredWidth(70);
        tab.getColumnModel().getColumn(1).setPreferredWidth(110);
        tab.getColumnModel().getColumn(2).setPreferredWidth(220);
        tab.getColumnModel().getColumn(3).setPreferredWidth(420);
        tab.getColumnModel().getColumn(4).setPreferredWidth(60);
        tab.getColumnModel().getColumn(5).setPreferredWidth(120);
        raiz.add(new JScrollPane(tab), BorderLayout.CENTER);

        final JLabel lblTotal = new JLabel();
        lblTotal.setFont(lblTotal.getFont().deriveFont(Font.BOLD, 15f));
        final java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm");

        final Runnable recarregar = () -> {
            mod.setRowCount(0);
            double total = 0;
            try {
                List<Pendente> lista = consignadosEmAberto();
                for (Pendente pd : lista) {
                    mod.addRow(new Object[]{pd.idVenda, pd.data == null ? "" : df.format(pd.data), pd.cliente,
                            String.join(" | ", pd.itens), fmtQtd(pd.qtdAberta), String.format("%.2f", pd.valorEstimado)});
                    total += pd.valorEstimado;
                }
                lblTotal.setText(String.format("%d pedido(s) em aberto  -  valor estimado: R$ %.2f", lista.size(), total));
            } catch (Exception e) {
                lblTotal.setText("Erro ao carregar: " + e.getMessage());
            }
        };

        final Runnable faturarSelecionado = () -> {
            int v = tab.getSelectedRow();
            if (v < 0) {
                JOptionPane.showMessageDialog(d, "Selecione um pedido da lista.", TITULO, JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            long id = Long.parseLong(mod.getValueAt(tab.convertRowIndexToModel(v), 0).toString());
            abrirPedido(d, id);
            recarregar.run();
        };

        tab.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) faturarSelecionado.run();
            }
        });

        JPanel baixo = new JPanel(new BorderLayout(8, 0));
        baixo.add(lblTotal, BorderLayout.CENTER);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton bAtualizar = new JButton("Atualizar");
        JButton bFaturar = new JButton("Abrir pedido");
        bFaturar.setBackground(new Color(30, 130, 60));
        bFaturar.setForeground(Color.WHITE);
        bFaturar.setFont(bFaturar.getFont().deriveFont(Font.BOLD));
        JButton bFechar = new JButton("Fechar");
        bAtualizar.addActionListener(e -> recarregar.run());
        bFaturar.addActionListener(e -> faturarSelecionado.run());
        bFechar.addActionListener(e -> d.dispose());
        botoes.add(bAtualizar);
        botoes.add(bFechar);
        botoes.add(bFaturar);
        baixo.add(botoes, BorderLayout.EAST);
        raiz.add(baixo, BorderLayout.SOUTH);

        d.setContentPane(raiz);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        recarregar.run();
        d.setSize(1100, 480);
        d.setLocationRelativeTo(w);
        d.setVisible(true);
    }
}
