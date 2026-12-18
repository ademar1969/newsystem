package etiqueta;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.Date;

/**
 * Banco do modulo de Etiquetas:
 *  - busca de produtos (codigo, controle, EAN ou descricao) com estoque e localizacao;
 *  - historico das impressoes (tabela etiqueta_impressao, criada sozinha): cada impressao e um LOTE
 *    com os produtos/textos e as quantidades, para reimprimir e lembrar a ultima quantidade de cada produto.
 */
public class EtiquetaRepository {

    /** Um produto para etiqueta. */
    public static class Produto {
        public int controle;
        public long codigo;
        public String descricao = "";
        public String unidade = "";
        public String ean = "";
        public BigDecimal estoque = BigDecimal.ZERO;
        public BigDecimal preco = BigDecimal.ZERO;
        public String localizacao = "";
    }

    /** Uma linha do historico. */
    public static class Registro {
        public long id;
        public String lote = "";
        public Timestamp data;
        public String usuario = "";
        public String estacao = "";
        public String origem = "";
        public int controle;
        public long codigo;
        public String descricao = "";
        public String localizacao = "";
        public String texto;
        public String barras;
        public int quantidade;

        public boolean textoLivre() { return texto != null; }
    }

    /** Resumo de um lote (uma impressao). */
    public static class Lote {
        public String lote = "";
        public Timestamp data;
        public String usuario = "";
        public String origem = "";
        public int itens;
        public int etiquetas;
    }

    private static volatile boolean tabelaOk;

    private static Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("Sem conexão com o banco de dados.");
        return c;
    }

    // =====================================================================
    // PRODUTOS
    // =====================================================================

    /** Busca por codigo, controle ou EAN exatos, ou pela descricao (todas as palavras). Ate 300 produtos. */
    public List<Produto> buscarProdutos(String termo) throws Exception {
        String t = termo == null ? "" : termo.trim();
        List<Produto> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            Set<String> cols = colunas(c, "produtos");
            String colEstoque = cols.contains(entrada.ConfigEntrada.COLUNA_ESTOQUE.toLowerCase())
                    ? entrada.ConfigEntrada.COLUNA_ESTOQUE : null;
            boolean temEan = cols.contains("ean");
            StringBuilder sql = new StringBuilder("SELECT controle, codigo_produto, descricao, "
                    + (cols.contains("unidade") ? "unidade" : "''") + " AS unidade, "
                    + (temEan ? "ean" : "''") + " AS ean, "
                    + (colEstoque != null ? colEstoque : "0") + " AS estoque, "
                    + (cols.contains("preco") ? "preco" : "0") + " AS preco FROM produtos WHERE 1=1");
            List<Object> par = new ArrayList<>();
            if (!t.isEmpty()) {
                StringBuilder ou = new StringBuilder();
                if (t.matches("\\d{1,18}")) {
                    ou.append("CAST(codigo_produto AS CHAR) = ? OR CAST(controle AS CHAR) = ?");
                    par.add(t); par.add(t);
                    if (temEan) { ou.append(" OR ean = ?"); par.add(t); }
                }
                StringBuilder palavras = new StringBuilder();
                for (String p : t.toLowerCase().split("\\s+")) {
                    if (p.isEmpty()) continue;
                    palavras.append(palavras.length() == 0 ? "" : " AND ").append("LOWER(descricao) LIKE ?");
                    par.add("%" + p + "%");
                }
                if (palavras.length() > 0) ou.append(ou.length() == 0 ? "" : " OR ").append("(").append(palavras).append(")");
                sql.append(" AND (").append(ou).append(")");
            }
            if (cols.contains("ativo")) sql.append(" AND (ativo IS NULL OR ativo <> 0)");
            sql.append(" ORDER BY descricao LIMIT 300");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Produto p = new Produto();
                        p.controle = rs.getInt("controle");
                        p.codigo = rs.getLong("codigo_produto");
                        p.descricao = nv(rs.getString("descricao")).trim();
                        p.unidade = nv(rs.getString("unidade")).trim();
                        p.ean = nv(rs.getString("ean")).trim();
                        p.estoque = zero(rs.getBigDecimal("estoque"));
                        p.preco = zero(rs.getBigDecimal("preco"));
                        lista.add(p);
                    }
                }
            }
        }
        preencherLocalizacao(lista);
        return lista;
    }

    private static void preencherLocalizacao(List<Produto> lista) {
        if (lista.isEmpty()) return;
        List<Integer> ctrls = new ArrayList<>();
        for (Produto p : lista) ctrls.add(p.controle);
        Map<Integer, String> loc = new entrada.ConsultaEntradaRepository().localizacoes(ctrls);
        for (Produto p : lista) p.localizacao = nv(loc.get(p.controle));
    }

    private static Set<String> colunas(Connection c, String tabela) {
        Set<String> s = new HashSet<>();
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, tabela, null)) {
            while (rs.next()) s.add(rs.getString("COLUMN_NAME").toLowerCase());
        } catch (Exception ignorado) { }
        if (s.isEmpty()) s.addAll(Arrays.asList("controle", "codigo_produto", "descricao", "unidade", "preco"));
        return s;
    }

    // =====================================================================
    // HISTORICO
    // =====================================================================

    private static void garantirTabela(Connection c) throws Exception {
        if (tabelaOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS etiqueta_impressao ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY, lote VARCHAR(30) NOT NULL,"
                    + " data DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, usuario VARCHAR(60) NULL, estacao VARCHAR(80) NULL,"
                    + " origem VARCHAR(120) NULL, controle INT NULL, codigo_produto BIGINT NULL, descricao VARCHAR(255) NULL,"
                    + " localizacao VARCHAR(120) NULL, texto TEXT NULL, barras VARCHAR(80) NULL, quantidade INT NOT NULL DEFAULT 1,"
                    + " KEY idx_etq_lote (lote), KEY idx_etq_data (data), KEY idx_etq_controle (controle))");
        }
        tabelaOk = true;
    }

    /** Grava uma impressao (um lote). Nao impede a impressao se o banco falhar: devolve o erro para avisar. */
    public String gravarLote(String usuario, String origem, List<ImpressoraEtiqueta.Dados> itens) {
        String lote = new SimpleDateFormat("yyyyMMddHHmmssSSS").format(new Date());
        try (Connection c = conexao()) {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO etiqueta_impressao (lote, usuario, estacao, origem, "
                    + "controle, codigo_produto, descricao, localizacao, texto, barras, quantidade) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
                for (ImpressoraEtiqueta.Dados d : itens) {
                    if (d.copias <= 0 || d.moldura) continue;
                    ps.setString(1, lote);
                    ps.setString(2, corta(usuario, 60));
                    ps.setString(3, corta(estacao(), 80));
                    ps.setString(4, corta(origem, 120));
                    if (d.texto != null) {
                        ps.setNull(5, Types.INTEGER);
                        ps.setNull(6, Types.BIGINT);
                        ps.setString(7, corta(DesenhoEtiqueta.linhasTexto(d.texto).get(0), 255));
                        ps.setNull(8, Types.VARCHAR);
                        ps.setString(9, d.texto);
                        ps.setString(10, corta(d.barras, 80));
                    } else {
                        ps.setInt(5, d.controle);
                        ps.setLong(6, d.codigo);
                        ps.setString(7, corta(d.descricao, 255));
                        ps.setString(8, corta(d.localizacao, 120));
                        ps.setNull(9, Types.VARCHAR);
                        ps.setNull(10, Types.VARCHAR);
                    }
                    ps.setInt(11, d.copias);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    /** Ultimos lotes (mais recentes primeiro). filtro = descricao, codigo, texto, origem ou usuario. */
    public List<Lote> lotes(Date de, Date ate, String filtro, int limite) throws Exception {
        List<Lote> l = new ArrayList<>();
        String f = filtro == null ? "" : filtro.trim().toLowerCase();
        try (Connection c = conexao()) {
            garantirTabela(c);
            String sql = "SELECT lote, MIN(data) data, MAX(usuario) usuario, MAX(origem) origem, COUNT(*) itens, SUM(quantidade) etq "
                    + "FROM etiqueta_impressao WHERE data >= ? AND data < DATE_ADD(?, INTERVAL 1 DAY)"
                    + (f.isEmpty() ? "" : " AND lote IN (SELECT lote FROM etiqueta_impressao WHERE LOWER(CONCAT_WS(' ', descricao, "
                    + "codigo_produto, texto, origem, usuario)) LIKE ?)")
                    + " GROUP BY lote ORDER BY MIN(data) DESC LIMIT " + Math.max(1, limite);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDate(1, new java.sql.Date(de.getTime()));
                ps.setDate(2, new java.sql.Date(ate.getTime()));
                if (!f.isEmpty()) ps.setString(3, "%" + f + "%");
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Lote x = new Lote();
                        x.lote = rs.getString("lote");
                        x.data = util.DataBanco.ler(rs, "data");
                        x.usuario = nv(rs.getString("usuario"));
                        x.origem = nv(rs.getString("origem"));
                        x.itens = rs.getInt("itens");
                        x.etiquetas = rs.getInt("etq");
                        l.add(x);
                    }
                }
            }
        }
        return l;
    }

    /** Itens de um lote; lote vazio = o ultimo lote impresso. */
    public List<Registro> itensDoLote(String lote) throws Exception {
        List<Registro> l = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirTabela(c);
            String sql = lote == null || lote.isEmpty()
                    ? "SELECT * FROM etiqueta_impressao WHERE lote = (SELECT lote FROM etiqueta_impressao ORDER BY id DESC LIMIT 1) ORDER BY id"
                    : "SELECT * FROM etiqueta_impressao WHERE lote = ? ORDER BY id";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (lote != null && !lote.isEmpty()) ps.setString(1, lote);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) l.add(ler(rs));
                }
            }
        }
        return l;
    }

    /** Ultima quantidade impressa de cada produto (controle -> quantidade). */
    public Map<Integer, Integer> ultimaQuantidade(Collection<Integer> controles) {
        Map<Integer, Integer> m = new HashMap<>();
        if (controles == null || controles.isEmpty()) return m;
        StringBuilder in = new StringBuilder();
        for (int k = 0; k < controles.size(); k++) in.append(k == 0 ? "?" : ",?");
        try (Connection c = conexao()) {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT e.controle, e.quantidade FROM etiqueta_impressao e "
                    + "JOIN (SELECT controle, MAX(id) id FROM etiqueta_impressao WHERE controle IN (" + in + ") GROUP BY controle) u "
                    + "ON u.id = e.id")) {
                int k = 1;
                for (Integer ctrl : controles) ps.setInt(k++, ctrl);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) m.put(rs.getInt(1), rs.getInt(2));
                }
            }
        } catch (Exception e) {
            System.err.println("[Etiquetas] Última quantidade não carregada: " + e.getMessage());
        }
        return m;
    }

    private static Registro ler(ResultSet rs) throws SQLException {
        Registro r = new Registro();
        r.id = rs.getLong("id");
        r.lote = nv(rs.getString("lote"));
        r.data = util.DataBanco.ler(rs, "data");
        r.usuario = nv(rs.getString("usuario"));
        r.estacao = nv(rs.getString("estacao"));
        r.origem = nv(rs.getString("origem"));
        r.controle = rs.getInt("controle");
        r.codigo = rs.getLong("codigo_produto");
        r.descricao = nv(rs.getString("descricao"));
        r.localizacao = nv(rs.getString("localizacao"));
        r.texto = rs.getString("texto");
        r.barras = rs.getString("barras");
        r.quantidade = rs.getInt("quantidade");
        return r;
    }

    // =====================================================================
    private static String estacao() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "";
        }
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static BigDecimal zero(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    private static String corta(String s, int max) {
        if (s == null) return null;
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
