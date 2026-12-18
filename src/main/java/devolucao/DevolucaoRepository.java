package devolucao;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ============================================================================
 *  MODULO DEVOLUCAO / TROCA - banco
 * ============================================================================
 *  Ficha de devolucao (tabelas devolucao / devolucao_item):
 *   - sempre ligada ao PEDIDO DE VENDA original (vendas / itens_venda) e a um
 *     CLIENTE CADASTRADO (consumidor balcao nao recebe credito);
 *   - cada item volta ao ESTOQUE (Kardex DEVOLUCAO_CLIENTE, documento = pedido)
 *     ou, se quebrado/danificado, entra e sai como PERDA (Kardex DEVOLUCAO_CLIENTE
 *     + SAIDA_AVARIA, o saldo final nao muda);
 *   - o valor devolvido vira CREDITO DE TROCA do cliente (tabela credito_troca).
 *
 *  Credito de troca (credito_troca, so INSERT): CREDITO na devolucao, USO na venda.
 *  Saldo do cliente = soma. Na venda (PDV) o credito vira desconto e o pedido sai
 *  como "PRODUTO EM TROCA - SEM EFEITO FISCAL" (nao emite NFC-e / NF-e).
 * ============================================================================
 */
public class DevolucaoRepository {

    public static final String DESTINO_ESTOQUE = "ESTOQUE";
    public static final String DESTINO_PERDA = "PERDA";
    /** Forma de pagamento gravada no pedido pago (total ou em parte) com credito de troca. */
    public static final String FORMA_TROCA = "TROCA";

    private static volatile boolean estruturaOk = false;
    private static String pkVendas = null;

    // =====================================================================
    // MODELO
    // =====================================================================
    public static class ItemPedido {
        public String codigoProduto = "";
        public int controle;
        public String descricao = "";
        public BigDecimal quantidadeVendida = BigDecimal.ZERO;
        public BigDecimal quantidadeJaDevolvida = BigDecimal.ZERO;
        public BigDecimal valorUnitario = BigDecimal.ZERO;

        public BigDecimal disponivel() { return quantidadeVendida.subtract(quantidadeJaDevolvida).max(BigDecimal.ZERO); }
    }

    public static class Pedido {
        public long id;
        public Timestamp data;
        public int idCliente;
        public String nomeCliente = "";
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public String formaPagamento = "";
        public String status = "";
        public final List<ItemPedido> itens = new ArrayList<>();

        public boolean cancelado() { return status != null && status.toUpperCase(Locale.ROOT).contains("CANCEL"); }
    }

    /** Item escolhido para devolver. */
    public static class ItemDevolvido {
        public ItemPedido item;
        public BigDecimal quantidade = BigDecimal.ZERO;
        public String destino = DESTINO_ESTOQUE;     // ESTOQUE ou PERDA
        public String motivoPerda = "";

        public BigDecimal valor() { return item.valorUnitario.multiply(quantidade).setScale(2, RoundingMode.HALF_UP); }
    }

    public static class Devolucao {
        public long id;
        public Timestamp data;
        public long vendaId;
        public int idCliente;
        public String nomeCliente = "";
        public BigDecimal valor = BigDecimal.ZERO;
        public String motivo = "", usuario = "", autorizadoPor = "", itens = "";
    }

    public static class MovCredito {
        public Timestamp data;
        public String tipo = "", obs = "", usuario = "";
        public BigDecimal valor = BigDecimal.ZERO;
        public long devolucaoId, vendaId;
    }

    // =====================================================================
    // ESTRUTURA
    // =====================================================================
    Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        garantirEstrutura();
        return c;
    }

    /** Cria as tabelas (com conexao propria: CREATE TABLE nao pode ficar no meio de uma transacao). */
    public static synchronized void garantirEstrutura() throws SQLException {
        if (estruturaOk) return;
        try (Connection c = util.Conexao.getConexao(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS devolucao ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " data_devolucao DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " venda_id BIGINT NOT NULL, id_cliente INT NOT NULL, nome_cliente VARCHAR(120) NULL,"
                    + " valor_credito DECIMAL(12,2) NOT NULL, motivo VARCHAR(500) NOT NULL,"
                    + " usuario VARCHAR(60) NULL, autorizado_por VARCHAR(130) NULL, ip_terminal VARCHAR(45) NULL,"
                    + " KEY idx_dev_venda (venda_id), KEY idx_dev_cliente (id_cliente), KEY idx_dev_data (data_devolucao))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS devolucao_item ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, devolucao_id INT NOT NULL, venda_id BIGINT NOT NULL,"
                    + " codigo_produto VARCHAR(30) NULL, controle INT NULL, descricao VARCHAR(255) NULL,"
                    + " quantidade DECIMAL(15,3) NOT NULL, valor_unitario DECIMAL(12,4) NOT NULL, valor_total DECIMAL(12,2) NOT NULL,"
                    + " destino VARCHAR(10) NOT NULL, motivo_perda VARCHAR(200) NULL,"
                    + " KEY idx_devitem_dev (devolucao_id), KEY idx_devitem_venda (venda_id, codigo_produto))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS credito_troca ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, data_mov DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " id_cliente INT NOT NULL, tipo VARCHAR(10) NOT NULL,"          // CREDITO | USO | ESTORNO
                    + " valor DECIMAL(12,2) NOT NULL,"                                 // + credito / - uso
                    + " devolucao_id INT NULL, venda_id BIGINT NULL,"
                    + " usuario VARCHAR(60) NULL, observacao VARCHAR(300) NULL,"
                    + " KEY idx_ct_cliente (id_cliente), KEY idx_ct_venda (venda_id))");
        }
        estruturaOk = true;
    }

    // =====================================================================
    // PEDIDO ORIGINAL
    // =====================================================================
    public Pedido carregarPedido(long idVenda) throws SQLException {
        try (Connection c = conexao()) {
            String pk = pk(c);
            Pedido p = null;
            boolean temStatus = colunas(c, "vendas").contains("status");
            try (PreparedStatement ps = c.prepareStatement("SELECT " + pk + " AS id, data_venda, id_cliente, nome_cliente, "
                    + "valor_total, forma_pagamento" + (temStatus ? ", status" : ", '' AS status") + " FROM vendas WHERE " + pk + " = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        p = new Pedido();
                        p.id = rs.getLong("id");
                        p.data = util.DataBanco.ler(rs, "data_venda");
                        p.idCliente = rs.getInt("id_cliente");
                        p.nomeCliente = nv(rs.getString("nome_cliente"));
                        p.valorTotal = nz(rs.getBigDecimal("valor_total"));
                        p.formaPagamento = nv(rs.getString("forma_pagamento"));
                        p.status = nv(rs.getString("status"));
                    }
                }
            }
            if (p == null) return null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT i.codigo_produto, SUM(i.quantidade) AS qtd, SUM(i.valor_total) AS total, "
                            + "(SELECT p.controle FROM produtos p WHERE p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                            + "   OR p.codigo_produto = i.codigo_produto ORDER BY (p.controle = CAST(i.codigo_produto AS UNSIGNED)) DESC LIMIT 1) AS ctrl, "
                            + "(SELECT p.descricao FROM produtos p WHERE p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                            + "   OR p.codigo_produto = i.codigo_produto ORDER BY (p.controle = CAST(i.codigo_produto AS UNSIGNED)) DESC LIMIT 1) AS descr "
                            + "FROM itens_venda i WHERE i.venda_id = ? GROUP BY i.codigo_produto ORDER BY MIN(i.id)")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ItemPedido it = new ItemPedido();
                        it.codigoProduto = nv(rs.getString("codigo_produto")).trim();
                        it.controle = rs.getInt("ctrl");
                        it.descricao = rs.getString("descr") == null ? "PRODUTO " + it.codigoProduto : rs.getString("descr");
                        it.quantidadeVendida = nz(rs.getBigDecimal("qtd"));
                        BigDecimal total = nz(rs.getBigDecimal("total"));
                        it.valorUnitario = it.quantidadeVendida.signum() > 0
                                ? total.divide(it.quantidadeVendida, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                        p.itens.add(it);
                    }
                }
            }
            // quantidade ja devolvida em fichas anteriores deste pedido
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT codigo_produto, SUM(quantidade) FROM devolucao_item WHERE venda_id = ? GROUP BY codigo_produto")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String cod = nv(rs.getString(1)).trim();
                        for (ItemPedido it : p.itens) {
                            if (it.codigoProduto.equals(cod)) it.quantidadeJaDevolvida = nz(rs.getBigDecimal(2));
                        }
                    }
                }
            }
            return p;
        }
    }

    // =====================================================================
    // GRAVAR DEVOLUCAO
    // =====================================================================
    /**
     * Grava a ficha de devolucao numa unica transacao: itens, estoque + Kardex e credito do cliente.
     * @return numero da ficha de devolucao
     */
    public long gravar(Pedido pedido, int idCliente, String nomeCliente, List<ItemDevolvido> itens, String motivo,
                       String usuario, String autorizadoPor) throws Exception {
        if (idCliente <= 1) throw new Exception("A devolução exige um CLIENTE CADASTRADO (não pode ser consumidor balcão).");
        if (motivo == null || motivo.trim().length() < 5) throw new Exception("Informe o motivo da devolução.");
        if (itens.isEmpty()) throw new Exception("Informe a quantidade devolvida de pelo menos um produto.");
        if (pedido.cancelado()) throw new Exception("O pedido " + pedido.id + " está CANCELADO: não aceita devolução.");

        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // confere de novo o saldo a devolver de cada item (outra ficha pode ter sido feita)
                Pedido atual = carregarPedidoParaConferir(c, pedido.id);
                BigDecimal total = BigDecimal.ZERO;
                StringBuilder resumo = new StringBuilder();
                for (ItemDevolvido d : itens) {
                    BigDecimal ja = atual == null ? BigDecimal.ZERO : jaDevolvido(atual, d.item.codigoProduto);
                    BigDecimal disp = d.item.quantidadeVendida.subtract(ja);
                    if (d.quantidade.signum() <= 0) throw new Exception("Quantidade inválida para " + d.item.descricao);
                    if (d.quantidade.compareTo(disp) > 0) {
                        throw new Exception("Produto " + d.item.descricao + ": só pode devolver " + disp.stripTrailingZeros().toPlainString()
                                + " (vendido " + d.item.quantidadeVendida.stripTrailingZeros().toPlainString()
                                + ", já devolvido " + ja.stripTrailingZeros().toPlainString() + ").");
                    }
                    total = total.add(d.valor());
                }

                long idDev;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO devolucao (data_devolucao, venda_id, id_cliente, nome_cliente, valor_credito, motivo, "
                                + "usuario, autorizado_por, ip_terminal) VALUES (NOW(), ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, pedido.id);
                    ps.setInt(2, idCliente);
                    ps.setString(3, corta(nomeCliente, 120));
                    ps.setBigDecimal(4, total);
                    ps.setString(5, corta(motivo.trim(), 500));
                    ps.setString(6, corta(usuario, 60));
                    ps.setString(7, corta(autorizadoPor, 130));
                    ps.setString(8, corta(ipLocal(), 45));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); idDev = rs.getLong(1); }
                }

                Set<String> colsEst = estoque.TabelasEstoque.colunasEstoque(c);
                StringBuilder set = new StringBuilder();
                for (String col : colsEst) {
                    if (set.length() > 0) set.append(", ");
                    set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
                }
                String doc = "DEVOLUÇÃO " + idDev + " - PEDIDO " + pedido.id;
                try (PreparedStatement ins = c.prepareStatement(
                        "INSERT INTO devolucao_item (devolucao_id, venda_id, codigo_produto, controle, descricao, quantidade, "
                                + "valor_unitario, valor_total, destino, motivo_perda) VALUES (?,?,?,?,?,?,?,?,?,?)");
                     PreparedStatement est = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
                    for (ItemDevolvido d : itens) {
                        ins.setLong(1, idDev);
                        ins.setLong(2, pedido.id);
                        ins.setString(3, d.item.codigoProduto);
                        if (d.item.controle > 0) ins.setInt(4, d.item.controle); else ins.setNull(4, java.sql.Types.INTEGER);
                        ins.setString(5, corta(d.item.descricao, 255));
                        ins.setBigDecimal(6, d.quantidade);
                        ins.setBigDecimal(7, d.item.valorUnitario);
                        ins.setBigDecimal(8, d.valor());
                        ins.setString(9, d.destino);
                        ins.setString(10, corta(d.motivoPerda, 200));
                        ins.executeUpdate();
                        resumo.append(d.item.descricao).append(" | qtd ").append(d.quantidade.stripTrailingZeros().toPlainString())
                                .append(" | R$ ").append(d.valor().toPlainString()).append(" | ").append(d.destino).append('\n');

                        if (d.item.controle <= 0) continue; // produto nao achado no cadastro: so o credito
                        // 1) o produto volta (entrada por devolucao, com o numero do pedido)
                        aplicarEstoque(est, colsEst.size(), d.item.controle, d.quantidade.doubleValue());
                        estoque.Kardex.registrar(c, d.item.controle, d.quantidade.doubleValue(), estoque.Kardex.DEVOLUCAO_CLIENTE,
                                estoque.Kardex.info().doc(doc).pessoa(nomeCliente).usuario(usuario).autorizado(autorizadoPor)
                                        .motivo(motivo.trim()).origem("Devolução / Troca"));
                        // 2) quebrado / danificado: sai como perda (nao pode ser vendido)
                        if (DESTINO_PERDA.equals(d.destino)) {
                            aplicarEstoque(est, colsEst.size(), d.item.controle, -d.quantidade.doubleValue());
                            estoque.Kardex.registrar(c, d.item.controle, -d.quantidade.doubleValue(), estoque.Kardex.SAIDA_AVARIA,
                                    estoque.Kardex.info().doc(doc).pessoa(nomeCliente).usuario(usuario).autorizado(autorizadoPor)
                                            .motivo("Devolvido danificado: " + (d.motivoPerda.isEmpty() ? motivo.trim() : d.motivoPerda))
                                            .origem("Devolução / Troca"));
                        }
                    }
                }

                // credito de troca do cliente
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO credito_troca (data_mov, id_cliente, tipo, valor, devolucao_id, venda_id, usuario, observacao) "
                                + "VALUES (NOW(), ?, 'CREDITO', ?, ?, ?, ?, ?)")) {
                    ps.setInt(1, idCliente);
                    ps.setBigDecimal(2, total);
                    ps.setLong(3, idDev);
                    ps.setLong(4, pedido.id);
                    ps.setString(5, corta(usuario, 60));
                    ps.setString(6, corta("Devolução " + idDev + " do pedido " + pedido.id + " - " + motivo.trim(), 300));
                    ps.executeUpdate();
                }
                c.commit();
                return idDev;
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
    }

    private static void aplicarEstoque(PreparedStatement est, int ncols, int controle, double delta) throws SQLException {
        int i = 1;
        for (int k = 0; k < ncols; k++) est.setDouble(i++, delta);
        est.setInt(i, controle);
        est.executeUpdate();
    }

    private Pedido carregarPedidoParaConferir(Connection c, long idVenda) throws SQLException {
        Pedido p = new Pedido();
        p.id = idVenda;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT codigo_produto, SUM(quantidade) FROM devolucao_item WHERE venda_id = ? GROUP BY codigo_produto FOR UPDATE")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemPedido it = new ItemPedido();
                    it.codigoProduto = nv(rs.getString(1)).trim();
                    it.quantidadeJaDevolvida = nz(rs.getBigDecimal(2));
                    p.itens.add(it);
                }
            }
        }
        return p;
    }

    private static BigDecimal jaDevolvido(Pedido p, String codigo) {
        for (ItemPedido it : p.itens) if (it.codigoProduto.equals(codigo)) return it.quantidadeJaDevolvida;
        return BigDecimal.ZERO;
    }

    // =====================================================================
    // CREDITO DE TROCA
    // =====================================================================
    /** Saldo de credito de troca do cliente (0 se nao tiver). */
    public static BigDecimal saldoCredito(int idCliente) {
        if (idCliente <= 1) return BigDecimal.ZERO;
        try {
            garantirEstrutura();
            try (Connection c = util.Conexao.getConexao();
                 PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(valor),0) FROM credito_troca WHERE id_cliente = ?")) {
                ps.setInt(1, idCliente);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? nz(rs.getBigDecimal(1)).max(BigDecimal.ZERO) : BigDecimal.ZERO;
                }
            }
        } catch (Exception e) {
            System.err.println("[Troca] Saldo de credito nao consultado: " + e.getMessage());
            return BigDecimal.ZERO;
        }
    }

    /**
     * Usa o credito no pedido (lancamento USO negativo). Confere o saldo com trava.
     * @throws Exception se o saldo nao for suficiente (outro caixa usou antes)
     */
    public static void usarCredito(Connection c, int idCliente, BigDecimal valor, long idVenda, String usuario) throws SQLException {
        if (valor == null || valor.signum() <= 0) return;
        garantirEstrutura();
        BigDecimal saldo;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(SUM(valor),0) FROM credito_troca WHERE id_cliente = ? FOR UPDATE")) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); saldo = nz(rs.getBigDecimal(1)); }
        }
        if (saldo.compareTo(valor) < 0) {
            throw new SQLException("Crédito de troca insuficiente (saldo R$ " + saldo.setScale(2, RoundingMode.HALF_UP)
                    + ", usar R$ " + valor.setScale(2, RoundingMode.HALF_UP) + ").");
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO credito_troca (data_mov, id_cliente, tipo, valor, venda_id, usuario, observacao) "
                        + "VALUES (NOW(), ?, 'USO', ?, ?, ?, ?)")) {
            ps.setInt(1, idCliente);
            ps.setBigDecimal(2, valor.negate());
            ps.setLong(3, idVenda);
            ps.setString(4, corta(usuario, 60));
            ps.setString(5, "Usado no pedido " + idVenda + " (produto em troca)");
            ps.executeUpdate();
        }
    }

    /** true se o pedido foi pago (no todo ou em parte) com crédito de troca: sem efeito fiscal. */
    public static boolean ehPedidoDeTroca(long idVenda) {
        try (Connection c = util.Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("SELECT forma_pagamento FROM vendas WHERE " + pk(c) + " = ?")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && TrocaCheckout.ehTroca(rs.getString(1));
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Crédito de troca usado num pedido (0 se não usou). */
    public static BigDecimal creditoUsadoNaVenda(long idVenda) {
        try {
            garantirEstrutura();
            try (Connection c = util.Conexao.getConexao();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT COALESCE(-SUM(valor),0) FROM credito_troca WHERE venda_id = ? AND tipo IN ('USO','ESTORNO')")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) { return rs.next() ? nz(rs.getBigDecimal(1)) : BigDecimal.ZERO; }
            }
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    /** true se o pedido teve devolução (ficha de devolução gravada). */
    public static boolean temDevolucao(Connection c, long idVenda) {
        try {
            garantirEstrutura();
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM devolucao WHERE venda_id = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Cancelamento de um pedido de troca: devolve ao cliente o crédito usado nele (lançamento ESTORNO).
     * Chamado dentro da transação do cancelamento.
     */
    public static BigDecimal estornarUsoNoCancelamento(Connection c, long idVenda, String usuario) throws SQLException {
        garantirEstrutura();
        BigDecimal usado;
        int idCli = 0;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(-SUM(valor),0), MAX(id_cliente) FROM credito_troca WHERE venda_id = ? AND tipo IN ('USO','ESTORNO')")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); usado = nz(rs.getBigDecimal(1)); idCli = rs.getInt(2); }
        }
        if (usado.signum() <= 0 || idCli <= 0) return BigDecimal.ZERO;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO credito_troca (data_mov, id_cliente, tipo, valor, venda_id, usuario, observacao) "
                        + "VALUES (NOW(), ?, 'ESTORNO', ?, ?, ?, ?)")) {
            ps.setInt(1, idCli);
            ps.setBigDecimal(2, usado);
            ps.setLong(3, idVenda);
            ps.setString(4, corta(usuario, 60));
            ps.setString(5, "Pedido " + idVenda + " cancelado: crédito de troca devolvido ao cliente");
            ps.executeUpdate();
        }
        return usado;
    }

    public List<MovCredito> extratoCredito(int idCliente) throws SQLException {
        List<MovCredito> l = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("SELECT * FROM credito_troca WHERE id_cliente = ? ORDER BY data_mov, id")) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MovCredito m = new MovCredito();
                    m.data = util.DataBanco.ler(rs, "data_mov");
                    m.tipo = nv(rs.getString("tipo"));
                    m.valor = nz(rs.getBigDecimal("valor"));
                    m.devolucaoId = rs.getLong("devolucao_id");
                    m.vendaId = rs.getLong("venda_id");
                    m.usuario = nv(rs.getString("usuario"));
                    m.obs = nv(rs.getString("observacao"));
                    l.add(m);
                }
            }
        }
        return l;
    }

    public List<Devolucao> listar(java.util.Date ini, java.util.Date fim) throws SQLException {
        List<Devolucao> l = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("SELECT d.*, (SELECT GROUP_CONCAT(CONCAT(descricao,' x', "
                     + "TRIM(TRAILING '.' FROM TRIM(TRAILING '0' FROM quantidade)),' (',destino,')') SEPARATOR '; ') "
                     + "FROM devolucao_item i WHERE i.devolucao_id = d.id) AS itens FROM devolucao d "
                     + "WHERE d.data_devolucao >= ? AND d.data_devolucao < DATE_ADD(?, INTERVAL 1 DAY) ORDER BY d.data_devolucao DESC")) {
            util.DataBanco.definir(ps, 1, new Timestamp(ini.getTime()));
            ps.setDate(2, new java.sql.Date(fim.getTime()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Devolucao d = new Devolucao();
                    d.id = rs.getLong("id");
                    d.data = util.DataBanco.ler(rs, "data_devolucao");
                    d.vendaId = rs.getLong("venda_id");
                    d.idCliente = rs.getInt("id_cliente");
                    d.nomeCliente = nv(rs.getString("nome_cliente"));
                    d.valor = nz(rs.getBigDecimal("valor_credito"));
                    d.motivo = nv(rs.getString("motivo"));
                    d.usuario = nv(rs.getString("usuario"));
                    d.autorizadoPor = nv(rs.getString("autorizado_por"));
                    d.itens = nv(rs.getString("itens"));
                    l.add(d);
                }
            }
        }
        return l;
    }

    // =====================================================================
    // CLIENTE (cadastro rapido)
    // =====================================================================
    /** Cadastro rapido na tabela cadastro (nome, CPF/CNPJ e telefone). Retorna o codigo do cliente. */
    public int cadastrarClienteRapido(String nome, String cpfCnpj, String telefone) throws SQLException {
        try (Connection c = util.Conexao.getConexao()) {
            // CPF/CNPJ já cadastrado: usa o cliente existente (não duplica)
            try {
                util.ClienteDocumento.Existente ja = util.ClienteDocumento.buscar(c, cpfCnpj, 0);
                if (ja != null) return ja.id;
            } catch (Exception e) {
                throw new SQLException("Não foi possível conferir o CPF/CNPJ: " + e.getMessage());
            }
            String filial = "";
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT filial FROM cadastro WHERE filial IS NOT NULL AND filial <> '' LIMIT 1")) {
                if (rs.next()) filial = nv(rs.getString(1));
            } catch (SQLException ignored) { }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO cadastro (nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, "
                            + "complemento, controle, filial) VALUES (?, ?, '', ?, '', '', '', '', '', '', '', 'Ativo', ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, nome.trim().toUpperCase(Locale.ROOT));
                ps.setString(2, cpfCnpj == null ? "" : cpfCnpj.replaceAll("[^0-9]", ""));
                ps.setString(3, telefone == null ? "" : telefone.trim());
                ps.setString(4, filial);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Cliente gravado, mas o código não foi retornado. Pesquise pelo nome.");
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    static synchronized String pk(Connection c) {
        if (pkVendas != null) return pkVendas;
        try (ResultSet rs = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, "vendas")) {
            if (rs.next()) pkVendas = rs.getString("COLUMN_NAME");
        } catch (Exception ignored) { }
        if (pkVendas == null) pkVendas = colunas(c, "vendas").contains("id_venda") && !colunas(c, "vendas").contains("id") ? "id_venda" : "id";
        return pkVendas;
    }

    static Set<String> colunas(Connection c, String tabela) {
        Set<String> s = new HashSet<>();
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, tabela, null)) {
            while (rs.next()) s.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
        } catch (Exception ignored) { }
        return s;
    }

    static String ipLocal() {
        try { return java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception e) { return ""; }
    }

    static String corta(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }
}
