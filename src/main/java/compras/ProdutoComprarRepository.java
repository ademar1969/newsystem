package compras;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.sql.*;
import java.util.*;
import java.util.Date;

/**
 * Produtos a comprar: o vendedor aperta F10 sobre a linha do produto na tela de Vendas e o produto entra na lista
 * (tabela produto_comprar, criada sozinha). A lista sai no relatorio "Produtos a Comprar" (tela, A4, e-mail e termica).
 */
public class ProdutoComprarRepository {

    public static final String PENDENTE = "PENDENTE", COMPRADO = "COMPRADO";

    /** Um produto marcado. */
    public static class Item {
        public int id;
        public int controle;
        public String codigo = "";
        public String descricao = "";
        public String unidade = "";
        public BigDecimal estoqueMarcacao = BigDecimal.ZERO;
        public BigDecimal estoqueAtual = BigDecimal.ZERO;
        public BigDecimal quantidade;          // quanto comprar (opcional)
        public String observacao = "";
        public String status = PENDENTE;
        public Timestamp marcadoEm;
        public String marcadoPor = "";
        public String origem = "";
        public Timestamp compradoEm;
        public String compradoPor = "";
        public String ultimoFornecedor = "";
        public BigDecimal ultimoCusto;
        public Timestamp ultimaEntrada;

        public boolean pendente() { return PENDENTE.equals(status); }
    }

    private static volatile boolean tabelaOk;

    private static Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("Sem conexão com o banco de dados.");
        garantirTabela(c);
        return c;
    }

    private static void garantirTabela(Connection c) throws Exception {
        if (tabelaOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS produto_comprar ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, controle INT NOT NULL, codigo_produto VARCHAR(40) NULL,"
                    + " descricao VARCHAR(255) NULL, unidade VARCHAR(10) NULL, estoque_marcacao DECIMAL(15,3) NULL,"
                    + " quantidade DECIMAL(15,3) NULL, observacao VARCHAR(255) NULL,"
                    + " status VARCHAR(12) NOT NULL DEFAULT 'PENDENTE', marcado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " marcado_por VARCHAR(60) NULL, estacao VARCHAR(80) NULL, origem VARCHAR(40) NULL,"
                    + " comprado_em DATETIME NULL, comprado_por VARCHAR(60) NULL,"
                    + " KEY idx_pc_status (status), KEY idx_pc_controle (controle), KEY idx_pc_data (marcado_em))");
        }
        tabelaOk = true;
    }

    /** Marcacao pendente do produto (null = nao esta na lista). */
    public Item pendente(int controle) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM produto_comprar WHERE controle = ? AND status = 'PENDENTE' ORDER BY id DESC LIMIT 1")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs, false) : null;
            }
        }
    }

    /** Coloca o produto na lista de compras (se ja estiver pendente, nao duplica). Devolve o id. */
    public int marcar(int controle, String codigo, String descricao, BigDecimal estoque, String usuario, String origem)
            throws Exception {
        Item ja = pendente(controle);
        if (ja != null) return ja.id;
        String unidade = "";
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT unidade FROM produtos WHERE controle = ?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) unidade = nv(rs.getString(1)).trim(); }
            } catch (SQLException semColuna) { /* produtos sem a coluna unidade */ }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO produto_comprar (controle, codigo_produto, descricao, "
                    + "unidade, estoque_marcacao, marcado_por, estacao, origem) VALUES (?,?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, controle);
                ps.setString(2, corta(codigo, 40));
                ps.setString(3, corta(descricao, 255));
                ps.setString(4, corta(unidade, 10));
                ps.setBigDecimal(5, estoque);
                ps.setString(6, corta(usuario, 60));
                ps.setString(7, corta(estacao(), 80));
                ps.setString(8, corta(origem, 40));
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) { return rs.next() ? rs.getInt(1) : 0; }
            }
        }
    }

    /**
     * Lista os produtos marcados. status: PENDENTE, COMPRADO ou null (todos). Periodo pela data em que foi marcado
     * (null = sem limite). Traz o estoque atual e o ultimo fornecedor / custo das notas de entrada.
     */
    public List<Item> listar(String status, Date de, Date ate, String filtro) throws Exception {
        String col = entrada.ConfigEntrada.COLUNA_ESTOQUE;
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        List<Object> par = new ArrayList<>();
        if (status != null) { w.append(" AND pc.status = ?"); par.add(status); }
        if (de != null) { w.append(" AND pc.marcado_em >= ?"); par.add(new java.sql.Date(de.getTime())); }
        if (ate != null) { w.append(" AND pc.marcado_em < DATE_ADD(?, INTERVAL 1 DAY)"); par.add(new java.sql.Date(ate.getTime())); }
        String f = filtro == null ? "" : filtro.trim().toLowerCase();
        if (!f.isEmpty()) {
            w.append(" AND LOWER(CONCAT_WS(' ', pc.descricao, pc.codigo_produto, pc.controle, pc.marcado_por, pc.observacao)) LIKE ?");
            par.add("%" + f + "%");
        }
        String base = "SELECT pc.*, p." + col + " AS estoque_atual";
        String fornecedor = ", (SELECT n.NOME_FORNECEDOR FROM notas_entrada_itens i JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA "
                + "  WHERE i.ID_PRODUTO = pc.controle ORDER BY n.DATA_ENTRADA DESC LIMIT 1) AS ult_fornecedor"
                + ", (SELECT i.CUSTO_UNITARIO FROM notas_entrada_itens i JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA "
                + "  WHERE i.ID_PRODUTO = pc.controle ORDER BY n.DATA_ENTRADA DESC LIMIT 1) AS ult_custo"
                + ", (SELECT MAX(n.DATA_ENTRADA) FROM notas_entrada_itens i JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA "
                + "  WHERE i.ID_PRODUTO = pc.controle) AS ult_entrada";
        String resto = " FROM produto_comprar pc LEFT JOIN produtos p ON p.controle = pc.controle" + w
                + " ORDER BY pc.status DESC, pc.descricao, pc.marcado_em";
        try (Connection c = conexao()) {
            try {
                return consultar(c, base + fornecedor + resto, par, true);
            } catch (SQLException semNotas) {
                // sem as tabelas de notas de entrada (ou sem a coluna de estoque): consulta mais simples
                try {
                    return consultar(c, base + resto, par, false);
                } catch (SQLException semEstoque) {
                    return consultar(c, "SELECT pc.*, NULL AS estoque_atual" + resto, par, false);
                }
            }
        }
    }

    private static List<Item> consultar(Connection c, String sql, List<Object> par, boolean comFornecedor) throws SQLException {
        List<Item> l = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Item it = ler(rs, true);
                    if (comFornecedor) {
                        it.ultimoFornecedor = nv(rs.getString("ult_fornecedor")).trim();
                        it.ultimoCusto = rs.getBigDecimal("ult_custo");
                        it.ultimaEntrada = util.DataBanco.ler(rs, "ult_entrada");
                    }
                    l.add(it);
                }
            }
        }
        return l;
    }

    public void marcarComprado(Collection<Integer> ids, String usuario) throws Exception {
        executar("UPDATE produto_comprar SET status = 'COMPRADO', comprado_em = NOW(), comprado_por = ? WHERE id IN (%s)",
                ids, corta(usuario, 60));
    }

    public void voltarPendente(Collection<Integer> ids) throws Exception {
        executar("UPDATE produto_comprar SET status = 'PENDENTE', comprado_em = NULL, comprado_por = NULL WHERE id IN (%s)", ids, null);
    }

    public void excluir(Collection<Integer> ids) throws Exception {
        executar("DELETE FROM produto_comprar WHERE id IN (%s)", ids, null);
    }

    public void desmarcar(int controle) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "DELETE FROM produto_comprar WHERE controle = ? AND status = 'PENDENTE'")) {
            ps.setInt(1, controle);
            ps.executeUpdate();
        }
    }

    public void atualizar(int id, BigDecimal quantidade, String observacao) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE produto_comprar SET quantidade = ?, observacao = ? WHERE id = ?")) {
            ps.setBigDecimal(1, quantidade);
            ps.setString(2, corta(observacao, 255));
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    /** Quantos produtos estao pendentes (para o aviso na tela de vendas). */
    public int totalPendentes() {
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM produto_comprar WHERE status = 'PENDENTE'")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void executar(String sql, Collection<Integer> ids, String primeiro) throws Exception {
        if (ids == null || ids.isEmpty()) return;
        StringBuilder in = new StringBuilder();
        for (int k = 0; k < ids.size(); k++) in.append(k == 0 ? "?" : ",?");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(String.format(sql, in))) {
            int i = 1;
            if (primeiro != null) ps.setString(i++, primeiro);
            for (Integer id : ids) ps.setInt(i++, id);
            ps.executeUpdate();
        }
    }

    private static Item ler(ResultSet rs, boolean comEstoqueAtual) throws SQLException {
        Item it = new Item();
        it.id = rs.getInt("id");
        it.controle = rs.getInt("controle");
        it.codigo = nv(rs.getString("codigo_produto")).trim();
        it.descricao = nv(rs.getString("descricao")).trim();
        it.unidade = nv(rs.getString("unidade")).trim();
        it.estoqueMarcacao = rs.getBigDecimal("estoque_marcacao");
        it.quantidade = rs.getBigDecimal("quantidade");
        it.observacao = nv(rs.getString("observacao"));
        it.status = nv(rs.getString("status"));
        it.marcadoEm = util.DataBanco.ler(rs, "marcado_em");
        it.marcadoPor = nv(rs.getString("marcado_por"));
        it.origem = nv(rs.getString("origem"));
        it.compradoEm = util.DataBanco.ler(rs, "comprado_em");
        it.compradoPor = nv(rs.getString("comprado_por"));
        if (comEstoqueAtual) {
            BigDecimal e = rs.getBigDecimal("estoque_atual");
            it.estoqueAtual = e != null ? e : it.estoqueMarcacao;
        } else {
            it.estoqueAtual = it.estoqueMarcacao;
        }
        return it;
    }

    private static String estacao() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "";
        }
    }

    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        if (s == null) return null;
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
