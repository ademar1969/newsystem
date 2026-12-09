package entrada;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cadastro de fornecedores.
 *
 * Como cada sistema tem a sua tabela de fornecedores, esta classe DESCOBRE as colunas existentes
 * (pelos nomes mais comuns) e grava somente nelas. Procura as tabelas "fornecedores" e "fornecedor";
 * se nenhuma existir, cria "fornecedores".
 *
 * Se o seu sistema usa outro nome de tabela, altere TABELAS abaixo.
 */
public class FornecedorRepository {

    public static final String[] TABELAS = {"fornecedores", "fornecedor"};

    /** Campo logico -> nomes de coluna aceitos (o primeiro que existir na tabela e usado). */
    private static final Map<String, String[]> SINONIMOS = new LinkedHashMap<>();
    static {
        SINONIMOS.put("CNPJ", new String[]{"cnpj", "cnpj_cpf", "cpf_cnpj", "cgc", "cgc_cpf", "documento", "cnpjcpf"});
        SINONIMOS.put("RAZAO", new String[]{"razao_social", "razao", "razaosocial", "nome", "nome_fornecedor", "fornecedor", "descricao"});
        SINONIMOS.put("FANTASIA", new String[]{"fantasia", "nome_fantasia", "nomefantasia", "apelido"});
        SINONIMOS.put("IE", new String[]{"ie", "inscricao_estadual", "insc_estadual", "inscricao", "rg_ie", "ie_rg"});
        SINONIMOS.put("ENDERECO", new String[]{"endereco", "logradouro", "rua"});
        SINONIMOS.put("NUMERO", new String[]{"numero", "num", "nro", "numero_endereco"});
        SINONIMOS.put("COMPLEMENTO", new String[]{"complemento"});
        SINONIMOS.put("BAIRRO", new String[]{"bairro"});
        SINONIMOS.put("COD_MUNICIPIO", new String[]{"cod_municipio", "codigo_municipio", "cmun", "ibge", "cod_ibge", "codigo_ibge"});
        SINONIMOS.put("CIDADE", new String[]{"cidade", "municipio"});
        SINONIMOS.put("UF", new String[]{"uf", "estado"});
        SINONIMOS.put("CEP", new String[]{"cep"});
        SINONIMOS.put("TELEFONE", new String[]{"telefone", "fone", "tel", "telefone1", "fone1"});
        SINONIMOS.put("EMAIL", new String[]{"email", "e_mail"});
        SINONIMOS.put("LOJA", new String[]{"loja"});
        SINONIMOS.put("DATA_CADASTRO", new String[]{"data_cadastro", "dt_cadastro", "datacadastro", "cadastro"});
    }

    private static class Coluna {
        String nome;
        int tipo;
        int tamanho;
    }

    private String tabela;
    private final Map<String, Coluna> mapa = new LinkedHashMap<>();
    private final List<String> obrigatoriasNaoMapeadas = new ArrayList<>();
    private boolean cnpjFormatado;

    private Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return c;
    }

    // ------------------------------------------------------------------ deteccao da estrutura

    private synchronized void detectar(Connection c) throws Exception {
        if (tabela != null) return;

        String encontrada = null;
        for (String t : TABELAS) {
            if (!colunas(c, t).isEmpty()) { encontrada = t; break; }
        }
        if (encontrada == null) {
            criarTabelaPadrao(c);
            encontrada = TABELAS[0];
        }

        Map<String, Coluna> cols = colunas(c, encontrada);
        for (Map.Entry<String, String[]> e : SINONIMOS.entrySet()) {
            for (String nome : e.getValue()) {
                Coluna col = cols.get(nome);
                if (col != null && !mapa.containsValue(col)) { mapa.put(e.getKey(), col); break; }
            }
        }
        if (!mapa.containsKey("CNPJ")) {
            throw new Exception("A tabela '" + encontrada + "' não tem uma coluna de CNPJ reconhecível.\n"
                    + "Colunas encontradas: " + cols.keySet());
        }
        if (!mapa.containsKey("RAZAO")) {
            throw new Exception("A tabela '" + encontrada + "' não tem coluna de nome/razão social reconhecível.\n"
                    + "Colunas encontradas: " + cols.keySet());
        }

        // Colunas NOT NULL sem valor padrao que nao sabemos preencher -> o INSERT falharia
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getColumns(c.getCatalog(), null, encontrada, null)) {
            while (rs.next()) {
                String nome = rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT);
                boolean notNull = "NO".equalsIgnoreCase(rs.getString("IS_NULLABLE"));
                boolean temPadrao = rs.getString("COLUMN_DEF") != null;
                boolean auto = "YES".equalsIgnoreCase(rs.getString("IS_AUTOINCREMENT"));
                boolean mapeada = false;
                for (Coluna col : mapa.values()) if (col.nome.equals(nome)) mapeada = true;
                if (notNull && !temPadrao && !auto && !mapeada) obrigatoriasNaoMapeadas.add(nome);
            }
        }

        // Os CNPJs ja gravados estao com pontuacao? Se estiverem, grava no mesmo padrao.
        String colCnpj = mapa.get("CNPJ").nome;
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT " + colCnpj + " FROM " + encontrada
                     + " WHERE " + colCnpj + " IS NOT NULL AND " + colCnpj + " <> '' LIMIT 1")) {
            if (rs.next()) cnpjFormatado = rs.getString(1).matches(".*[./-].*");
        }

        tabela = encontrada;
    }

    private static Map<String, Coluna> colunas(Connection c, String tabela) throws Exception {
        Map<String, Coluna> m = new LinkedHashMap<>();
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getColumns(c.getCatalog(), null, tabela, null)) {
            while (rs.next()) {
                Coluna col = new Coluna();
                col.nome = rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT);
                col.tipo = rs.getInt("DATA_TYPE");
                col.tamanho = rs.getInt("COLUMN_SIZE");
                m.put(col.nome, col);
            }
        }
        return m;
    }

    private void criarTabelaPadrao(Connection c) throws Exception {
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + TABELAS[0] + " ("
                    + "id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "cnpj VARCHAR(14) NOT NULL UNIQUE, "
                    + "razao_social VARCHAR(150) NOT NULL, "
                    + "fantasia VARCHAR(150), "
                    + "ie VARCHAR(20), "
                    + "endereco VARCHAR(150), "
                    + "numero VARCHAR(20), "
                    + "complemento VARCHAR(80), "
                    + "bairro VARCHAR(80), "
                    + "cod_municipio VARCHAR(7), "
                    + "cidade VARCHAR(80), "
                    + "uf CHAR(2), "
                    + "cep VARCHAR(8), "
                    + "telefone VARCHAR(20), "
                    + "email VARCHAR(120), "
                    + "data_cadastro DATETIME DEFAULT CURRENT_TIMESTAMP)");
        }
    }

    // ------------------------------------------------------------------ consultas

    /** Nome do fornecedor cadastrado com este CNPJ, ou null se nao existir. */
    public String buscarNome(String cnpj) throws Exception {
        String digitos = cnpj.replaceAll("[^0-9]", "");
        if (digitos.isEmpty()) return null;
        try (Connection c = conexao()) {
            detectar(c);
            String col = mapa.get("CNPJ").nome;
            String sql = "SELECT " + mapa.get("RAZAO").nome + " FROM " + tabela
                    + " WHERE REPLACE(REPLACE(REPLACE(REPLACE(" + col + ",'.',''),'/',''),'-',''),' ','') = ? LIMIT 1";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, digitos);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    String nome = rs.getString(1);
                    return nome == null ? "" : nome;
                }
            }
        }
    }

    /** Campos logicos que a tabela NAO tem (serao ignorados no cadastro). */
    public List<String> camposIgnorados() throws Exception {
        try (Connection c = conexao()) {
            detectar(c);
        }
        List<String> l = new ArrayList<>();
        for (String k : SINONIMOS.keySet()) {
            if (!mapa.containsKey(k) && !k.equals("LOJA") && !k.equals("DATA_CADASTRO")) l.add(k);
        }
        return l;
    }

    public String nomeTabela() { return tabela; }

    // ------------------------------------------------------------------ cadastro

    public void cadastrar(DadosFornecedor d) throws Exception {
        String digitos = d.cnpj.replaceAll("[^0-9]", "");
        if (digitos.length() != 14 && digitos.length() != 11) throw new Exception("CNPJ/CPF inválido.");
        if (d.razaoSocial.trim().isEmpty()) throw new Exception("Informe a razão social.");

        try (Connection c = conexao()) {
            detectar(c);
            if (!obrigatoriasNaoMapeadas.isEmpty()) {
                throw new Exception("A tabela '" + tabela + "' exige preencher " + obrigatoriasNaoMapeadas
                        + ", que o cadastro automático não conhece.\nEnvie a estrutura da tabela (SHOW CREATE TABLE "
                        + tabela + ") para ajustar.");
            }
            if (buscarNome(digitos) != null) throw new Exception("Este fornecedor já está cadastrado.");

            Map<String, Object> valores = new LinkedHashMap<>();
            valores.put("CNPJ", cnpjFormatado ? formatarDocumento(digitos) : digitos);
            valores.put("RAZAO", d.razaoSocial.trim().toUpperCase());
            valores.put("FANTASIA", d.fantasia.trim().toUpperCase());
            valores.put("IE", d.ie.trim());
            valores.put("ENDERECO", d.endereco.trim().toUpperCase());
            valores.put("NUMERO", d.numero.trim());
            valores.put("COMPLEMENTO", d.complemento.trim().toUpperCase());
            valores.put("BAIRRO", d.bairro.trim().toUpperCase());
            valores.put("COD_MUNICIPIO", d.codMunicipio.trim());
            valores.put("CIDADE", d.cidade.trim().toUpperCase());
            valores.put("UF", d.uf.trim().toUpperCase());
            valores.put("CEP", d.cep.replaceAll("[^0-9]", ""));
            valores.put("TELEFONE", d.telefone.trim());
            valores.put("EMAIL", d.email.trim().toLowerCase());
            if (!ConfigEntrada.LOJA.isEmpty()) valores.put("LOJA", ConfigEntrada.LOJA);
            valores.put("DATA_CADASTRO", new Timestamp(System.currentTimeMillis()));

            List<String> cols = new ArrayList<>();
            List<Object> vals = new ArrayList<>();
            List<Coluna> tipos = new ArrayList<>();
            for (Map.Entry<String, Object> e : valores.entrySet()) {
                Coluna col = mapa.get(e.getKey());
                if (col == null) continue;
                Object v = e.getValue();
                if (v instanceof String && ((String) v).isEmpty()) continue; // deixa o padrao da tabela
                cols.add(col.nome);
                vals.add(v);
                tipos.add(col);
            }

            StringBuilder sql = new StringBuilder("INSERT INTO ").append(tabela).append(" (")
                    .append(String.join(", ", cols)).append(") VALUES (");
            for (int i = 0; i < cols.size(); i++) sql.append(i == 0 ? "?" : ", ?");
            sql.append(")");

            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < vals.size(); i++) definir(ps, i + 1, vals.get(i), tipos.get(i));
                ps.executeUpdate();
            }
        }
    }

    // ------------------------------------------------------------------ 1.9.4: tela Cadastro de Fornecedores

    /** Fornecedores para a lista: {documento, razão, fantasia, cidade, uf}. termo vazio = todos (até 500). */
    public List<String[]> listar(String termo) throws Exception {
        List<String[]> l = new ArrayList<>();
        try (Connection c = conexao()) {
            detectar(c);
            String doc = mapa.get("CNPJ").nome, razao = mapa.get("RAZAO").nome;
            String fant = col("FANTASIA"), cid = col("CIDADE"), uf = col("UF");
            String t = termo == null ? "" : termo.trim();
            String dig = t.replaceAll("[^0-9]", "");
            StringBuilder sql = new StringBuilder("SELECT ").append(doc).append(", ").append(razao).append(", ")
                    .append(fant == null ? "''" : fant).append(", ").append(cid == null ? "''" : cid).append(", ")
                    .append(uf == null ? "''" : uf).append(" FROM ").append(tabela);
            List<String> p = new ArrayList<>();
            if (!t.isEmpty()) {
                sql.append(" WHERE ").append(razao).append(" LIKE ?");
                p.add("%" + t + "%");
                if (fant != null) { sql.append(" OR ").append(fant).append(" LIKE ?"); p.add("%" + t + "%"); }
                if (!dig.isEmpty()) {
                    sql.append(" OR REPLACE(REPLACE(REPLACE(").append(doc).append(",'.',''),'/',''),'-','') LIKE ?");
                    p.add("%" + dig + "%");
                }
            }
            sql.append(" ORDER BY ").append(razao).append(" LIMIT 500");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < p.size(); i++) ps.setString(i + 1, p.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) l.add(new String[]{nv(rs.getString(1)), nv(rs.getString(2)), nv(rs.getString(3)), nv(rs.getString(4)), nv(rs.getString(5))});
                }
            }
        }
        return l;
    }

    /** Dados completos do fornecedor pelo CNPJ/CPF (null se não existir). */
    public DadosFornecedor carregar(String documento) throws Exception {
        String digitos = documento.replaceAll("[^0-9]", "");
        try (Connection c = conexao()) {
            detectar(c);
            String col = mapa.get("CNPJ").nome;
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + tabela
                    + " WHERE REPLACE(REPLACE(REPLACE(REPLACE(" + col + ",'.',''),'/',''),'-',''),' ','') = ? LIMIT 1")) {
                ps.setString(1, digitos);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    DadosFornecedor d = new DadosFornecedor();
                    d.cnpj = digitos;
                    d.razaoSocial = ler(rs, "RAZAO");
                    d.fantasia = ler(rs, "FANTASIA");
                    d.ie = ler(rs, "IE");
                    d.endereco = ler(rs, "ENDERECO");
                    d.numero = ler(rs, "NUMERO");
                    d.complemento = ler(rs, "COMPLEMENTO");
                    d.bairro = ler(rs, "BAIRRO");
                    d.codMunicipio = ler(rs, "COD_MUNICIPIO");
                    d.cidade = ler(rs, "CIDADE");
                    d.uf = ler(rs, "UF");
                    d.cep = ler(rs, "CEP");
                    d.telefone = ler(rs, "TELEFONE");
                    d.email = ler(rs, "EMAIL");
                    return d;
                }
            }
        }
    }

    /** Altera os dados de um fornecedor já cadastrado (pelo CNPJ/CPF). */
    public void atualizar(DadosFornecedor d) throws Exception {
        String digitos = d.cnpj.replaceAll("[^0-9]", "");
        if (d.razaoSocial.trim().isEmpty()) throw new Exception("Informe a razão social.");
        try (Connection c = conexao()) {
            detectar(c);
            Map<String, Object> valores = new LinkedHashMap<>();
            valores.put("RAZAO", d.razaoSocial.trim().toUpperCase());
            valores.put("FANTASIA", d.fantasia.trim().toUpperCase());
            valores.put("IE", d.ie.trim());
            valores.put("ENDERECO", d.endereco.trim().toUpperCase());
            valores.put("NUMERO", d.numero.trim());
            valores.put("COMPLEMENTO", d.complemento.trim().toUpperCase());
            valores.put("BAIRRO", d.bairro.trim().toUpperCase());
            valores.put("COD_MUNICIPIO", d.codMunicipio.trim());
            valores.put("CIDADE", d.cidade.trim().toUpperCase());
            valores.put("UF", d.uf.trim().toUpperCase());
            valores.put("CEP", d.cep.replaceAll("[^0-9]", ""));
            valores.put("TELEFONE", d.telefone.trim());
            valores.put("EMAIL", d.email.trim().toLowerCase());
            List<String> sets = new ArrayList<>();
            List<Object> vals = new ArrayList<>();
            List<Coluna> tipos = new ArrayList<>();
            for (Map.Entry<String, Object> e : valores.entrySet()) {
                Coluna col = mapa.get(e.getKey());
                if (col == null) continue;
                sets.add(col.nome + " = ?");
                vals.add(e.getValue());
                tipos.add(col);
            }
            String colDoc = mapa.get("CNPJ").nome;
            String sql = "UPDATE " + tabela + " SET " + String.join(", ", sets)
                    + " WHERE REPLACE(REPLACE(REPLACE(REPLACE(" + colDoc + ",'.',''),'/',''),'-',''),' ','') = ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 0;
                for (; i < vals.size(); i++) definir(ps, i + 1, vals.get(i), tipos.get(i));
                ps.setString(i + 1, digitos);
                if (ps.executeUpdate() == 0) throw new Exception("Fornecedor não encontrado para alterar.");
            }
        }
    }

    private String col(String logico) { Coluna c = mapa.get(logico); return c == null ? null : c.nome; }

    /** 1.9.8: {tabela, coluna do CNPJ, coluna da razão, coluna da fantasia (ou null)} - usado na exclusão. */
    public String[] estrutura() throws Exception {
        try (Connection c = conexao()) {
            detectar(c);
            return new String[]{tabela, col("CNPJ"), col("RAZAO"), col("FANTASIA")};
        }
    }

    private String ler(ResultSet rs, String logico) throws Exception {
        String n = col(logico);
        if (n == null) return "";
        String v = rs.getString(n);
        return v == null ? "" : v.trim();
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private static void definir(PreparedStatement ps, int idx, Object v, Coluna col) throws Exception {
        if (v instanceof Timestamp) {
            if (col.tipo == Types.DATE) ps.setDate(idx, new java.sql.Date(((Timestamp) v).getTime()));
            else ps.setTimestamp(idx, (Timestamp) v);
            return;
        }
        String s = String.valueOf(v);
        switch (col.tipo) {
            case Types.INTEGER: case Types.SMALLINT: case Types.TINYINT: case Types.BIGINT:
                String d = s.replaceAll("[^0-9]", "");
                if (d.isEmpty()) ps.setNull(idx, col.tipo); else ps.setLong(idx, Long.parseLong(d));
                return;
            default:
                if (col.tamanho > 0 && s.length() > col.tamanho) s = s.substring(0, col.tamanho);
                ps.setString(idx, s);
        }
    }

    public static String formatarDocumento(String d) {
        if (d.length() == 14) {
            return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/"
                    + d.substring(8, 12) + "-" + d.substring(12);
        }
        if (d.length() == 11) {
            return d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
        }
        return d;
    }
}
