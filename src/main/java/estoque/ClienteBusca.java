package estoque;

import util.Conexao;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Procura clientes no cadastro existente SEM precisar saber o nome exato da tabela:
 * na primeira busca olha o banco e escolhe a tabela (clientes/cliente) e as colunas
 * de código, nome e CPF/CNPJ mais prováveis.
 *
 * Se não achar nada, a tela deixa digitar o nome do cliente livremente.
 * Para forçar nomes específicos, preencha as constantes FORCAR_* abaixo.
 */
public final class ClienteBusca {

    // Deixe null para detectar sozinho. Ex.: FORCAR_TABELA = "clientes";
    public static final String FORCAR_TABELA = null;
    public static final String FORCAR_COL_ID = null;
    public static final String FORCAR_COL_NOME = null;
    public static final String FORCAR_COL_DOC = null;

    private static final String[] TABELAS = {"cadastro", "clientes", "cliente", "cad_clientes", "cadastro_clientes"};
    private static final String[] COLS_ID = {"id", "codigo", "cod_cliente", "codigo_cliente", "id_cliente", "controle"};
    private static final String[] COLS_NOME = {"nome", "razao_social", "nome_cliente", "razao", "nome_razao", "fantasia", "nome_fantasia"};
    private static final String[] COLS_DOC = {"cpf_cnpj", "cnpj_cpf", "cnpj", "cpf", "documento"};

    private static boolean detectado = false;
    private static String tabela, colId, colNome, colDoc;

    private ClienteBusca() {}

    public static class Cliente {
        public final String id;
        public final String nome;
        public final String doc;

        public Cliente(String id, String nome, String doc) {
            this.id = id;
            this.nome = nome;
            this.doc = doc;
        }

        @Override public String toString() {
            StringBuilder sb = new StringBuilder();
            if (id != null && !id.isEmpty()) sb.append(id).append(" - ");
            sb.append(nome);
            if (doc != null && !doc.isEmpty()) sb.append("   (").append(doc).append(")");
            return sb.toString();
        }
    }

    /** true se encontrou uma tabela de clientes no banco. */
    public static synchronized boolean disponivel() {
        detectar();
        return tabela != null && colNome != null;
    }

    public static synchronized String descricaoDeteccao() {
        detectar();
        if (!disponivel()) return "Tabela de clientes não encontrada: digite o nome do cliente.";
        return "Clientes: tabela " + tabela + " (nome: " + colNome + (colId != null ? ", código: " + colId : "") + ")";
    }

    public static List<Cliente> buscar(String termo) {
        List<Cliente> lista = new ArrayList<>();
        if (!disponivel()) return lista;
        termo = termo == null ? "" : termo.trim();

        StringBuilder sql = new StringBuilder("SELECT ");
        sql.append(colId != null ? colId : "NULL").append(" AS cid, ")
                .append(colNome).append(" AS cnome, ")
                .append(colDoc != null ? colDoc : "NULL").append(" AS cdoc FROM ").append(tabela);

        List<String> params = new ArrayList<>();
        if (!termo.isEmpty()) {
            sql.append(" WHERE ").append(colNome).append(" LIKE ?");
            params.add("%" + termo + "%");
            if (colId != null && termo.matches("\\d+")) {
                sql.append(" OR ").append(colId).append(" = ?");
                params.add(termo);
            }
            if (colDoc != null) {
                String soNumeros = termo.replaceAll("\\D", "");
                if (soNumeros.length() >= 3) {
                    sql.append(" OR REPLACE(REPLACE(REPLACE(").append(colDoc).append(",'.',''),'-',''),'/','') LIKE ?");
                    params.add("%" + soNumeros + "%");
                }
            }
        }
        sql.append(" ORDER BY ").append(colNome).append(" LIMIT 60");

        try (Connection c = Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setString(i + 1, params.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String nome = rs.getString("cnome");
                    if (nome == null || nome.trim().isEmpty()) continue;
                    lista.add(new Cliente(rs.getString("cid"), nome.trim(), rs.getString("cdoc")));
                }
            }
        } catch (SQLException e) {
            System.err.println("Erro ao buscar clientes: " + e.getMessage());
        }
        return lista;
    }

    /** Nome do cliente pelo código (null se não achar). */
    public static String nomePorId(String id) {
        if (id == null || !disponivel() || colId == null) return null;
        try (Connection c = Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT " + colNome + " FROM " + tabela + " WHERE " + colId + " = ? LIMIT 1")) {
            ps.setString(1, id.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) return rs.getString(1).trim();
            }
        } catch (SQLException e) {
            System.err.println("Erro ao buscar nome do cliente " + id + ": " + e.getMessage());
        }
        return null;
    }

    private static void detectar() {
        if (detectado) return;
        detectado = true;
        try (Connection c = Conexao.getConexao()) {
            DatabaseMetaData md = c.getMetaData();

            // 1) tabela
            Map<String, String> tabelasBanco = new LinkedHashMap<>(); // minúsculo -> nome real
            try (ResultSet rs = md.getTables(c.getCatalog(), null, "%", new String[]{"TABLE", "VIEW"})) {
                while (rs.next()) {
                    String nome = rs.getString("TABLE_NAME");
                    tabelasBanco.put(nome.toLowerCase(), nome);
                }
            }
            if (FORCAR_TABELA != null) {
                tabela = tabelasBanco.get(FORCAR_TABELA.toLowerCase());
            } else {
                for (String t : TABELAS) {
                    if (tabelasBanco.containsKey(t)) { tabela = tabelasBanco.get(t); break; }
                }
            }
            if (tabela == null) return;

            // 2) colunas
            Map<String, String> colunas = new LinkedHashMap<>();
            Map<String, String> numericas = new LinkedHashMap<>(); // só colunas numéricas servem de código
            try (ResultSet rs = md.getColumns(c.getCatalog(), null, tabela, "%")) {
                while (rs.next()) {
                    String nome = rs.getString("COLUMN_NAME");
                    colunas.put(nome.toLowerCase(), nome);
                    int tipo = rs.getInt("DATA_TYPE");
                    if (tipo == java.sql.Types.INTEGER || tipo == java.sql.Types.BIGINT || tipo == java.sql.Types.SMALLINT
                            || tipo == java.sql.Types.TINYINT || tipo == java.sql.Types.NUMERIC
                            || tipo == java.sql.Types.DECIMAL) {
                        numericas.put(nome.toLowerCase(), nome);
                    }
                }
            }
            // código do cliente: a chave primária da tabela (ex.: cadastro.id), se for numérica
            try (ResultSet rs = md.getPrimaryKeys(c.getCatalog(), null, tabela)) {
                if (rs.next()) {
                    String pk = rs.getString("COLUMN_NAME");
                    if (numericas.containsKey(pk.toLowerCase())) colId = pk;
                }
            }
            if (colId == null) colId = escolher(numericas, FORCAR_COL_ID, COLS_ID);
            if (FORCAR_COL_ID != null) colId = colunas.get(FORCAR_COL_ID.toLowerCase());
            colNome = escolher(colunas, FORCAR_COL_NOME, COLS_NOME);
            colDoc = escolher(colunas, FORCAR_COL_DOC, COLS_DOC);
        } catch (SQLException e) {
            System.err.println("Não foi possível detectar a tabela de clientes: " + e.getMessage());
            tabela = null;
        }
    }

    private static String escolher(Map<String, String> colunas, String forcada, String[] candidatas) {
        if (forcada != null) return colunas.get(forcada.toLowerCase());
        for (String cand : candidatas) {
            if (colunas.containsKey(cand)) return colunas.get(cand);
        }
        return null;
    }
}
