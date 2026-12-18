package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;


import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Cadastro de bens de consumo, separado dos produtos de venda:
 *   bem_consumo      - o bem (codigo B..., descricao, unidade, ultimo custo, saldo)
 *   bem_fornecedor   - codigo do item no fornecedor -> bem (o sistema reconhece na proxima compra)
 *   bem_consumo_mov  - historico: COMPRA (despesa), CONSUMO (saida para uso), AJUSTE, ESTORNO
 */
public class BemConsumoDAO {

    public static final String COMPRA = "COMPRA", CONSUMO = "CONSUMO", AJUSTE = "AJUSTE", ESTORNO = "ESTORNO";

    private static boolean estrutura;

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estrutura) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS bem_consumo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " codigo VARCHAR(20) NOT NULL, ean VARCHAR(14) NULL,"
                    + " descricao VARCHAR(150) NOT NULL, unidade VARCHAR(6) NOT NULL DEFAULT 'UN', ncm VARCHAR(8) NULL,"
                    + " categoria VARCHAR(60) NOT NULL DEFAULT '',"
                    + " ultimo_custo DECIMAL(15,4) NOT NULL DEFAULT 0, saldo DECIMAL(15,4) NOT NULL DEFAULT 0, minimo DECIMAL(15,4) NOT NULL DEFAULT 0,"
                    + " ultimo_fornecedor VARCHAR(120) NOT NULL DEFAULT '', ultima_compra DATETIME NULL,"
                    + " observacao VARCHAR(255) NOT NULL DEFAULT '', ativo TINYINT(1) NOT NULL DEFAULT 1,"
                    + " criado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE KEY uk_bem_codigo (codigo), KEY idx_bem_desc (descricao), KEY idx_bem_ean (ean)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS bem_fornecedor ("
                    + " cnpj VARCHAR(14) NOT NULL, codigo VARCHAR(60) NOT NULL, bem_id INT NOT NULL,"
                    + " atualizado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " PRIMARY KEY (cnpj, codigo)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS bem_consumo_mov ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, data DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " bem_id INT NOT NULL, tipo VARCHAR(10) NOT NULL, quantidade DECIMAL(15,4) NOT NULL, saldo DECIMAL(15,4) NULL,"
                    + " custo_unitario DECIMAL(15,4) NULL, documento VARCHAR(80) NULL, despesa_id INT NULL,"
                    + " usuario VARCHAR(40) NULL, observacao VARCHAR(255) NULL,"
                    + " KEY idx_bem_mov (bem_id, data)) ENGINE=InnoDB");
        }
        estrutura = true;
    }

    private static Connection conexao() throws Exception {
        Connection c = Conexao.getConexao();
        garantirEstrutura(c);
        return c;
    }

    // =====================================================================
    /** Busca por codigo, EAN, descricao (palavras em qualquer ordem) ou categoria. */
    public List<BemConsumo> buscar(String termo, boolean somenteAtivos) throws Exception {
        String t = termo == null ? "" : termo.trim();
        StringBuilder sql = new StringBuilder("SELECT * FROM bem_consumo WHERE 1=1");
        List<String> par = new ArrayList<>();
        if (somenteAtivos) sql.append(" AND ativo = 1");
        if (!t.isEmpty()) {
            sql.append(" AND (codigo = ? OR ean = ? OR (1=1");
            par.add(t.toUpperCase());
            par.add(t);
            for (String w : t.split("\\s+")) {
                sql.append(" AND (descricao LIKE ? OR categoria LIKE ? OR ultimo_fornecedor LIKE ?)");
                par.add("%" + w + "%");
                par.add("%" + w + "%");
                par.add("%" + w + "%");
            }
            sql.append("))");
        }
        sql.append(" ORDER BY descricao LIMIT 2000");
        List<BemConsumo> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < par.size(); i++) ps.setString(i + 1, par.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(ler(rs));
            }
        }
        return l;
    }

    public int salvar(BemConsumo b) throws Exception {
        try (Connection c = conexao()) {
            if (b.codigo == null || b.codigo.trim().isEmpty()) b.codigo = proximoCodigo(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM bem_consumo WHERE codigo = ? AND id <> ?")) {
                ps.setString(1, b.codigo.trim().toUpperCase());
                ps.setInt(2, b.id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) throw new Exception("O código " + b.codigo + " já é de outro bem de consumo.");
                }
            }
            String campos = "codigo=?, ean=?, descricao=?, unidade=?, ncm=?, categoria=?, minimo=?, observacao=?, ativo=?";
            try (PreparedStatement ps = c.prepareStatement(b.id == 0 ? "INSERT INTO bem_consumo SET " + campos : "UPDATE bem_consumo SET " + campos + " WHERE id = ?",
                    Statement.RETURN_GENERATED_KEYS)) {
                int i = 1;
                ps.setString(i++, corta(b.codigo, 20).toUpperCase());
                ps.setString(i++, b.ean == null || !b.ean.matches("\\d{8,14}") ? null : b.ean);
                ps.setString(i++, corta(b.descricao, 150).toUpperCase());
                ps.setString(i++, corta(b.unidade.isEmpty() ? "UN" : b.unidade, 6).toUpperCase());
                ps.setString(i++, b.ncm == null || !b.ncm.matches("\\d{8}") ? null : b.ncm);
                ps.setString(i++, corta(b.categoria, 60));
                ps.setBigDecimal(i++, b.minimo == null ? BigDecimal.ZERO : b.minimo);
                ps.setString(i++, corta(b.observacao, 255));
                ps.setBoolean(i++, b.ativo);
                if (b.id != 0) ps.setInt(i, b.id);
                ps.executeUpdate();
                if (b.id == 0) {
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (k.next()) b.id = k.getInt(1);
                    }
                }
            }
        }
        return b.id;
    }

    /** Saida para uso (consumo) ou ajuste do saldo. quantidade > 0 = sai (consumo); ajuste = novo saldo. */
    public void movimentar(int bemId, String tipo, BigDecimal quantidade, String observacao, String usuario) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                BigDecimal saldo;
                try (PreparedStatement ps = c.prepareStatement("SELECT saldo FROM bem_consumo WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, bemId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new Exception("Bem de consumo não encontrado.");
                        saldo = rs.getBigDecimal(1);
                    }
                }
                BigDecimal q = AJUSTE.equals(tipo) ? quantidade.subtract(saldo) : quantidade.negate();
                if (q.signum() == 0) { c.rollback(); return; }
                atualizarSaldo(c, bemId, q, null, null, null);
                mov(c, bemId, tipo, q, null, AJUSTE.equals(tipo) ? "Ajuste de saldo" : "Consumo / uso interno", null, observacao, usuario);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Historico: {data, tipo, quantidade, saldo, custo, documento, usuario, observacao}. */
    /**
     * Exclui o bem de consumo de vez: apaga o historico de movimentos e os codigos de fornecedor dele.
     * As despesas ja lancadas continuam (o item da despesa so perde o vinculo com o cadastro).
     */
    public void excluir(int bemId) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                for (String sql : new String[]{"DELETE FROM bem_consumo_mov WHERE bem_id = ?", "DELETE FROM bem_fornecedor WHERE bem_id = ?"}) {
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setInt(1, bemId);
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE despesa_item SET bem_id = NULL WHERE bem_id = ?")) {
                    ps.setInt(1, bemId);
                    ps.executeUpdate();
                } catch (Exception semTabelaDespesa) { /* ainda nao ha despesas */ }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM bem_consumo WHERE id = ?")) {
                    ps.setInt(1, bemId);
                    if (ps.executeUpdate() == 0) throw new Exception("Bem de consumo não encontrado (já foi excluído?).");
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public List<Object[]> movimentos(int bemId) throws Exception {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT data, tipo, quantidade, saldo, custo_unitario, documento, usuario, observacao "
                + "FROM bem_consumo_mov WHERE bem_id = ? ORDER BY data DESC, id DESC LIMIT 1000")) {
            ps.setInt(1, bemId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{util.DataBanco.ler(rs, 1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5),
                        nv(rs.getString(6)), nv(rs.getString(7)), nv(rs.getString(8))});
            }
        }
        return l;
    }

    // =====================================================================
    // usados pelo lancamento de despesas (na transacao de quem chama)
    // =====================================================================

    static String proximoCodigo(Connection c) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(CAST(SUBSTRING(codigo, 2) AS UNSIGNED)), 0) + 1 FROM bem_consumo WHERE codigo REGEXP '^B[0-9]+$'");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return "B" + String.format("%05d", rs.getLong(1));
        }
    }

    /** Cadastra o bem do item da nota (se o EAN ja existir, usa o mesmo). */
    static int criar(Connection c, DocumentoCompra.Item it, String categoria) throws Exception {
        garantirEstrutura(c);
        if (it.temEan()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM bem_consumo WHERE ean = ? LIMIT 1")) {
                ps.setString(1, it.ean);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO bem_consumo (codigo, ean, descricao, unidade, ncm, categoria) VALUES (?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, proximoCodigo(c));
            ps.setString(2, it.temEan() ? it.ean : null);
            ps.setString(3, corta(it.descricao, 150).toUpperCase());
            ps.setString(4, corta(it.unidade.isEmpty() ? "UN" : it.unidade, 6).toUpperCase());
            ps.setString(5, it.ncm != null && it.ncm.matches("\\d{8}") ? it.ncm : null);
            ps.setString(6, corta(categoria, 60));
            ps.executeUpdate();
            try (ResultSet k = ps.getGeneratedKeys()) {
                k.next();
                return k.getInt(1);
            }
        }
    }

    static void vincular(Connection c, String cnpj, String codigo, int bemId) throws Exception {
        if (cnpj == null || cnpj.isEmpty() || codigo == null || codigo.isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO bem_fornecedor (cnpj, codigo, bem_id) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE bem_id = VALUES(bem_id), atualizado_em = NOW()")) {
            ps.setString(1, cnpj);
            ps.setString(2, corta(codigo, 60));
            ps.setInt(3, bemId);
            ps.executeUpdate();
        }
    }

    /** Soma (ou tira) do saldo; na compra grava tambem ultimo custo / fornecedor / data. */
    static void atualizarSaldo(Connection c, int bemId, BigDecimal q, BigDecimal custo, String fornecedor, Date data) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("UPDATE bem_consumo SET saldo = saldo + ?"
                + (custo != null ? ", ultimo_custo = ?, ultimo_fornecedor = ?, ultima_compra = ?" : "") + " WHERE id = ?")) {
            int i = 1;
            ps.setBigDecimal(i++, q);
            if (custo != null) {
                ps.setBigDecimal(i++, custo);
                ps.setString(i++, corta(fornecedor, 120));
                ps.setTimestamp(i++, new java.sql.Timestamp((data == null ? new Date() : data).getTime()));
            }
            ps.setInt(i, bemId);
            if (ps.executeUpdate() == 0) throw new Exception("Bem de consumo " + bemId + " não existe mais.");
        }
    }

    static void mov(Connection c, int bemId, String tipo, BigDecimal q, BigDecimal custo, String doc, Integer despesaId, String obs, String usuario) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO bem_consumo_mov (bem_id, tipo, quantidade, saldo, custo_unitario, documento, despesa_id, usuario, observacao) "
                + "VALUES (?, ?, ?, (SELECT saldo FROM bem_consumo WHERE id = ?), ?, ?, ?, ?, ?)")) {
            ps.setInt(1, bemId);
            ps.setString(2, tipo);
            ps.setBigDecimal(3, q);
            ps.setInt(4, bemId);
            ps.setBigDecimal(5, custo);
            ps.setString(6, corta(doc, 80));
            if (despesaId == null) ps.setNull(7, java.sql.Types.INTEGER); else ps.setInt(7, despesaId);
            ps.setString(8, corta(usuario, 40));
            ps.setString(9, corta(obs, 255));
            ps.executeUpdate();
        }
    }

    /** Procura o bem de cada item: codigo do fornecedor, codigo de barras ou mesma descricao. */
    static void sugerir(Connection c, DocumentoCompra d) throws Exception {
        garantirEstrutura(c);
        String cnpj = d.emitente.cpfCnpj == null ? "" : d.emitente.cpfCnpj.replaceAll("\\D", "");
        for (DocumentoCompra.Item it : d.itens) {
            if (it.bemId > 0) continue;
            if (!cnpj.isEmpty() && !it.codigo.isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement("SELECT b.id, b.codigo, b.descricao FROM bem_fornecedor f JOIN bem_consumo b ON b.id = f.bem_id "
                        + "WHERE f.cnpj = ? AND f.codigo = ? AND b.ativo = 1")) {
                    ps.setString(1, cnpj);
                    ps.setString(2, corta(it.codigo, 60));
                    if (achou(ps, it, "FORNECEDOR")) continue;
                }
            }
            if (it.temEan()) {
                try (PreparedStatement ps = c.prepareStatement("SELECT id, codigo, descricao FROM bem_consumo WHERE ean = ? AND ativo = 1 LIMIT 1")) {
                    ps.setString(1, it.ean);
                    if (achou(ps, it, "EAN")) continue;
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT id, codigo, descricao FROM bem_consumo WHERE descricao = ? AND ativo = 1 LIMIT 1")) {
                ps.setString(1, corta(it.descricao, 150).toUpperCase());
                achou(ps, it, "NOME");
            }
        }
    }

    private static boolean achou(PreparedStatement ps, DocumentoCompra.Item it, String como) throws Exception {
        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return false;
            it.bemId = rs.getInt(1);
            it.bemTexto = rs.getString(2) + " - " + rs.getString(3);
            it.vinculo = como;
            return true;
        }
    }

    static BemConsumo ler(ResultSet rs) throws Exception {
        BemConsumo b = new BemConsumo();
        b.id = rs.getInt("id");
        b.codigo = nv(rs.getString("codigo"));
        b.ean = nv(rs.getString("ean"));
        b.descricao = nv(rs.getString("descricao"));
        b.unidade = nv(rs.getString("unidade"));
        b.ncm = nv(rs.getString("ncm"));
        b.categoria = nv(rs.getString("categoria"));
        b.ultimoCusto = rs.getBigDecimal("ultimo_custo");
        b.saldo = rs.getBigDecimal("saldo");
        b.minimo = rs.getBigDecimal("minimo");
        b.ultimoFornecedor = nv(rs.getString("ultimo_fornecedor"));
        b.ultimaCompra = rs.getTimestamp("ultima_compra");
        b.observacao = nv(rs.getString("observacao"));
        b.ativo = rs.getBoolean("ativo");
        return b;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
