package agente;

import cliente.ConsultaCadastroSefaz;
import consulta.ConsultaCnpjService;
import consulta.DadosCnpj;
import fiscal.CodigoMunicipio;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cadastro de clientes pelo agente (sem tela): recebe o CNPJ do celular, consulta
 * Receita Federal + IBGE + SEFAZ e grava na tabela cadastro (a mesma do PDV).
 */
public final class ClienteAgente {

    private static final String FILIAL_PADRAO = "000701";
    public static final String SINTEGRA_URL = "http://www.sintegra.gov.br/";

    private ClienteAgente() { }

    static Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("Sem conexao com o banco.");
        return c;
    }

    // ==================================================================
    // CADASTRO AUTOMATICO PELO CNPJ
    // ==================================================================

    /**
     * Fluxo completo: ja existe? -> Receita -> IBGE -> SEFAZ -> grava.
     * @param documento CNPJ (14) ou CPF (11). CPF nao tem consulta: devolve pedido de cadastro manual.
     */
    public static Map<String, Object> cadastrarPorDocumento(String documento, String usuario) throws Exception {
        String d = dig(documento);
        Map<String, Object> consultas = new LinkedHashMap<>();
        Map<String, Object> resp = Json.obj("ok", false, "consultas", consultas);

        if (d.length() == 11) {
            if (!util.ClienteDocumento.valido(d)) return erro(resp, "CPF invalido. Confira os numeros.");
        } else if (d.length() == 14) {
            if (!ConsultaCnpjService.cnpjValido(d)) return erro(resp, "CNPJ invalido. Confira os numeros.");
        } else {
            return erro(resp, "Digite o CPF (11 numeros) ou o CNPJ (14 numeros).");
        }

        // 1) ja cadastrado?
        try (Connection c = conexao()) {
            util.ClienteDocumento.Existente ja = util.ClienteDocumento.buscar(c, d, 0);
            if (ja != null) {
                consultas.put("banco", etapa(true, "Cliente ja cadastrado (codigo " + ja.id + ")"));
                completarIbgeSeFaltar(ja.id);
                vincular(ja.id, usuario);
                resp.put("ok", true);
                resp.put("jaCadastrado", true);
                resp.put("mensagem", "Cliente ja estava cadastrado: " + ja.nome);
                resp.put("cliente", cliente(ja.id));
                return resp;
            }
        }
        consultas.put("banco", etapa(true, "Novo cliente"));

        if (d.length() == 11) {
            resp.put("precisaCadastroManual", true);
            return erro(resp, "CPF nao tem consulta publica na Receita. Preencha os dados do cliente no celular.");
        }

        // 2) Receita Federal
        DadosCnpj r;
        try {
            r = ConsultaCnpjService.consultar(d);
            consultas.put("receita", etapa(r.ativa(), r.ativa() ? "Situacao " + nvl(r.situacao, "ATIVA") + " (" + nvl(r.fonte, "") + ")"
                    : "ATENCAO: situacao " + r.situacao + (nvl(r.motivoSituacao, "").isEmpty() ? "" : " - " + r.motivoSituacao)));
        } catch (Exception e) {
            consultas.put("receita", etapa(false, msg(e)));
            return erro(resp, "Nao foi possivel consultar a Receita Federal: " + msg(e)
                    + "\nTente de novo ou cadastre manualmente.");
        }

        Map<String, String> f = new LinkedHashMap<>();
        f.put("nome", r.razaoSocial);
        f.put("ie", r.inscricaoEstadual);
        f.put("telefone", r.telefone);
        f.put("email", nvl(r.email, "").toLowerCase());
        f.put("endereco", r.enderecoComNumero());
        f.put("complemento", r.complemento);
        f.put("bairro", r.bairro);
        f.put("cidade", r.cidade);
        f.put("uf", nvl(r.uf, "").toUpperCase());
        f.put("cep", r.cepFormatado());

        // 3) IBGE
        String ibge = CodigoMunicipio.valido(r.codigoIbge) ? r.codigoIbge : CodigoMunicipio.resolver(r.cep, r.cidade, r.uf);
        consultas.put("ibge", etapa(CodigoMunicipio.valido(ibge), CodigoMunicipio.valido(ibge)
                ? "Municipio " + ibge + " - " + r.cidade + "/" + r.uf : "Codigo IBGE nao encontrado"));

        // 4) SEFAZ (cadastro do ICMS)
        boolean sefazHabilitado = false;
        if (ConsultaCadastroSefaz.ufAtendida(r.uf)) {
            try {
                ConsultaCadastroSefaz.Resultado s = ConsultaCadastroSefaz.consultar(r.uf, d, certificado());
                if (s.encontrou()) {
                    ConsultaCadastroSefaz.Contribuinte cc = s.principal();
                    sefazHabilitado = cc.habilitado();
                    if (!cc.ie.isEmpty()) f.put("ie", cc.ie);
                    if (!CodigoMunicipio.valido(ibge) && CodigoMunicipio.valido(cc.codMunicipio)) ibge = cc.codMunicipio;
                    consultas.put("sefaz", etapa(cc.habilitado(), "IE " + cc.ie + " - " + cc.situacaoTexto()
                            + (cc.regime.isEmpty() ? "" : " - " + cc.regime)));
                } else {
                    f.put("ie", nvl(f.get("ie"), ""));
                    consultas.put("sefaz", etapa(true, s.cStat + " - " + s.xMotivo + " (sem IE nesta UF: nao contribuinte)"));
                }
            } catch (Exception e) {
                consultas.put("sefaz", etapa(false, "Nao consultado: " + msg(e)));
            }
        } else {
            consultas.put("sefaz", etapa(false, "UF " + nvl(r.uf, "?") + " sem web service de consulta: confira a IE no Sintegra"));
        }
        consultas.put("sintegra", Json.obj("ok", sefazHabilitado, "mensagem",
                sefazHabilitado ? "IE ja confirmada pela SEFAZ" : "Confira a IE no Sintegra", "url", SINTEGRA_URL));
        f.put("ibge", CodigoMunicipio.valido(ibge) ? ibge : "");
        f.put("status", r.ativa() ? "Ativo" : "Inativo");
        f.put("documento", r.cnpjFormatado());

        // 5) grava
        int id = gravar(0, f);
        vincular(id, usuario);
        AgenteVendas.log("Cliente " + id + " cadastrado pelo app (" + usuario + "): " + r.razaoSocial);
        resp.put("ok", true);
        resp.put("jaCadastrado", false);
        resp.put("mensagem", "Cliente cadastrado com sucesso (codigo " + id + ").");
        resp.put("cliente", cliente(id));
        return resp;
    }

    /** Cadastro / alteracao manual (CPF, ou correcoes feitas no celular). id = 0 inclui. */
    public static Map<String, Object> salvarManual(int id, Map<String, Object> dados, String usuario) throws Exception {
        Map<String, String> f = new LinkedHashMap<>();
        String[] campos = {"nome", "documento", "ie", "telefone", "email", "endereco", "complemento", "bairro", "cidade", "uf", "cep", "ibge"};
        Map<String, Object> atual = id > 0 ? cliente(id) : null;
        if (id > 0 && atual == null) throw new IllegalArgumentException("Cliente " + id + " nao encontrado.");
        for (String k : campos) {
            if (dados.containsKey(k)) f.put(k, Json.str(dados, k));
            else if (atual != null) f.put(k, String.valueOf(atual.get(k) == null ? "" : atual.get(k)));
        }
        if (nvl(f.get("nome"), "").trim().isEmpty()) throw new IllegalArgumentException("Informe o nome do cliente.");
        String d = dig(f.get("documento"));
        if (!d.isEmpty() && !util.ClienteDocumento.valido(d)) throw new IllegalArgumentException("CPF/CNPJ invalido.");
        f.put("documento", d.length() == 14 ? DadosCnpj.formatarCnpj(d) : d.length() == 11 ? cpf(d) : "");
        String email = nvl(f.get("email"), "").trim();
        if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new IllegalArgumentException("E-mail invalido.");
        if (!CodigoMunicipio.valido(f.get("ibge"))) {
            String cod = CodigoMunicipio.resolver(f.get("cep"), f.get("cidade"), f.get("uf"));
            f.put("ibge", CodigoMunicipio.valido(cod) ? cod : "");
        }
        f.put("status", atual == null ? "Ativo" : String.valueOf(atual.get("status")));
        try (Connection c = conexao()) {
            if (!d.isEmpty()) {
                util.ClienteDocumento.Existente ja = util.ClienteDocumento.buscar(c, d, id);
                if (ja != null) throw new IllegalArgumentException("Ja existe outro cliente com este CPF/CNPJ: " + ja);
            }
        }
        int novo = gravar(id, f);
        if (id == 0) vincular(novo, usuario);
        AgenteVendas.log("Cliente " + novo + (id == 0 ? " incluido" : " alterado") + " pelo app (" + usuario + ")");
        return Json.obj("ok", true, "mensagem", id == 0 ? "Cliente cadastrado com sucesso (codigo " + novo + ")." : "Cliente alterado.",
                "cliente", cliente(novo));
    }

    private static int gravar(int id, Map<String, String> f) throws Exception {
        try (Connection c = conexao()) {
            CodigoMunicipio.garantirColuna(c);
            String pk = util.ClienteDocumento.chavePrimaria(c);
            boolean temStatus = colunaExiste(c, "status");
            String status = nvl(f.get("status"), "Ativo");
            String ibge = CodigoMunicipio.valido(f.get("ibge")) ? f.get("ibge").trim() : null;
            String[] v = {
                    corta(up(f.get("nome")), 100), nvl(f.get("documento"), ""), corta(up(f.get("ie")), 20),
                    corta(nvl(f.get("telefone"), ""), 20), corta(nvl(f.get("email"), "").toLowerCase(), 150),
                    corta(up(f.get("endereco")), 150), corta(up(f.get("bairro")), 50), corta(up(f.get("cidade")), 50),
                    corta(up(f.get("uf")), 2), corta(nvl(f.get("cep"), ""), 20), corta(up(f.get("complemento")), 50), status};
            String base = "nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle";
            if (id == 0) {
                String sql = "INSERT INTO cadastro (" + base + ", filial, " + CodigoMunicipio.COLUNA + (temStatus ? ", status" : "")
                        + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?" + (temStatus ? ",?" : "") + ")";
                try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    for (String s : v) ps.setString(i++, s);
                    ps.setString(i++, FILIAL_PADRAO);
                    ps.setString(i++, ibge);
                    if (temStatus) ps.setString(i, status);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (k.next()) return k.getInt(1);
                    }
                }
                throw new SQLException("O banco nao devolveu o codigo do cliente incluido.");
            }
            String sql = "UPDATE cadastro SET nome=?, cpf_cnpj=?, rg_ie=?, telefone=?, email=?, endereco=?, bairro=?, cidade=?, "
                    + "estado=?, cep=?, complemento=?, controle=?, " + CodigoMunicipio.COLUNA + "=?" + (temStatus ? ", status=?" : "")
                    + " WHERE " + pk + " = ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                for (String s : v) ps.setString(i++, s);
                ps.setString(i++, ibge);
                if (temStatus) ps.setString(i++, status);
                ps.setInt(i, id);
                ps.executeUpdate();
            }
            return id;
        }
    }

    // ==================================================================
    // LEITURA
    // ==================================================================

    // ==================================================================
    // CLIENTES DE CADA VENDEDOR (operador ve so os dele; administrador ve todos)
    // ==================================================================

    private static volatile boolean tabelaVendedor;

    private static void garantirTabelaVendedor(Connection c) throws SQLException {
        if (tabelaVendedor) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS app_cliente_vendedor (COD_CLIENTE INT NOT NULL, USUARIO VARCHAR(50) NOT NULL, "
                    + "CRIADO DATETIME DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY (COD_CLIENTE, USUARIO), KEY idx_acv_usuario (USUARIO))");
        }
        tabelaVendedor = true;
    }

    /** Liga o cliente ao vendedor que cadastrou (ou que digitou o CNPJ de um cliente que ja existia). */
    static void vincular(int id, String usuario) {
        if (id <= 0 || usuario == null || usuario.trim().isEmpty()) return;
        try (Connection c = conexao()) {
            garantirTabelaVendedor(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO app_cliente_vendedor (COD_CLIENTE, USUARIO) VALUES (?,?)")) {
                ps.setInt(1, id);
                ps.setString(2, corta(usuario.trim(), 50));
                ps.executeUpdate();
            }
        } catch (Exception e) {
            AgenteVendas.log("Nao foi possivel ligar o cliente " + id + " ao vendedor " + usuario + ": " + msg(e));
        }
    }

    /** Filtro SQL "clientes deste vendedor": cadastrados por ele ou com venda dele pelo app. Usa 2 parametros (usuario, APP:usuario). */
    private static String filtroVendedor(Connection c, String pk) throws SQLException {
        garantirTabelaVendedor(c);
        boolean temVendas;
        try (ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, "app_venda", null)) { temVendas = rs.next(); }
        return "(" + pk + " IN (SELECT COD_CLIENTE FROM app_cliente_vendedor WHERE USUARIO = ?)"
                + (temVendas ? " OR " + pk + " IN (SELECT COD_CLIENTE FROM app_venda WHERE OPERADOR = ?)" : " OR ? IS NULL") + ")";
    }

    /** true se o cliente e deste vendedor. */
    public static boolean doVendedor(int id, String usuario) throws Exception {
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM cadastro WHERE " + pk + " = ? AND " + filtroVendedor(c, pk))) {
                ps.setInt(1, id);
                ps.setString(2, usuario);
                ps.setString(3, "APP:" + usuario);
                try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
            }
        }
    }

    public static List<Map<String, Object>> pesquisar(String termo) throws Exception { return pesquisar(termo, null); }

    /** @param vendedor null = todos os clientes (administrador); preenchido = so os clientes desse vendedor. */
    public static List<Map<String, Object>> pesquisar(String termo, String vendedor) throws Exception {
        List<Map<String, Object>> l = new ArrayList<>();
        String t = termo == null ? "" : termo.trim();
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            String limpo = "REPLACE(REPLACE(REPLACE(REPLACE(COALESCE(cpf_cnpj,''),'.',''),'-',''),'/',''),' ','')";
            List<String> cond = new ArrayList<>();
            if (!t.isEmpty()) cond.add("(nome LIKE ? OR " + limpo + " LIKE ? OR " + pk + " = ?)");
            if (vendedor != null) cond.add(filtroVendedor(c, pk));
            String sql = "SELECT " + pk + " AS cod, nome, cpf_cnpj, cidade, estado, email FROM cadastro"
                    + (cond.isEmpty() ? "" : " WHERE " + String.join(" AND ", cond))
                    + " ORDER BY nome LIMIT 40";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                if (!t.isEmpty()) {
                    ps.setString(i++, "%" + t + "%");
                    String dg = dig(t);
                    ps.setString(i++, dg.isEmpty() ? "\u0000" : "%" + dg + "%");
                    int id = 0;
                    try { id = Integer.parseInt(t); } catch (NumberFormatException ignored) { }
                    ps.setInt(i++, id);
                }
                if (vendedor != null) {
                    ps.setString(i++, vendedor);
                    ps.setString(i, "APP:" + vendedor);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        l.add(Json.obj("id", rs.getInt("cod"), "nome", nvl(rs.getString("nome"), ""),
                                "documento", nvl(rs.getString("cpf_cnpj"), ""),
                                "cidade", nvl(rs.getString("cidade"), "") + "/" + nvl(rs.getString("estado"), ""),
                                "email", nvl(rs.getString("email"), "")));
                    }
                }
            }
        }
        return l;
    }

    /** Ficha do cliente + o que falta para emitir NF-e. null se nao existir. */
    public static Map<String, Object> cliente(int id) throws Exception {
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM cadastro WHERE " + pk + " = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    Set<String> cols = colunas(rs);
                    String st = col(rs, cols, "controle");
                    if (!"ATIVO".equalsIgnoreCase(st) && !"INATIVO".equalsIgnoreCase(st)) st = col(rs, cols, "status");
                    Map<String, Object> m = Json.obj(
                            "id", id,
                            "nome", col(rs, cols, "nome"),
                            "documento", col(rs, cols, "cpf_cnpj"),
                            "ie", col(rs, cols, "rg_ie"),
                            "telefone", col(rs, cols, "telefone"),
                            "email", col(rs, cols, "email"),
                            "endereco", col(rs, cols, "endereco"),
                            "complemento", col(rs, cols, "complemento"),
                            "bairro", col(rs, cols, "bairro"),
                            "cidade", col(rs, cols, "cidade"),
                            "uf", col(rs, cols, "estado").toUpperCase(),
                            "cep", col(rs, cols, "cep"),
                            "ibge", col(rs, cols, CodigoMunicipio.COLUNA),
                            "status", "INATIVO".equalsIgnoreCase(st) ? "Inativo" : "Ativo");
                    m.put("pendencias", pendencias(m));
                    return m;
                }
            }
        }
    }

    /** O que falta na ficha para a NF-e (vazio = ok). */
    static List<String> pendencias(Map<String, Object> m) {
        List<String> p = new ArrayList<>();
        String d = dig(String.valueOf(m.get("documento")));
        if (d.length() != 11 && d.length() != 14) p.add("CPF/CNPJ");
        if (String.valueOf(m.get("nome")).trim().length() < 2) p.add("Nome");
        if (String.valueOf(m.get("endereco")).trim().isEmpty()) p.add("Endereco");
        if (String.valueOf(m.get("bairro")).trim().isEmpty()) p.add("Bairro");
        if (String.valueOf(m.get("cidade")).trim().isEmpty()) p.add("Cidade");
        if (!String.valueOf(m.get("uf")).trim().matches("[A-Za-z]{2}")) p.add("UF");
        if (dig(String.valueOf(m.get("cep"))).length() != 8) p.add("CEP");
        if (!CodigoMunicipio.valido(String.valueOf(m.get("ibge")))) p.add("Codigo IBGE do municipio");
        if ("Inativo".equals(m.get("status"))) p.add("Cliente INATIVO");
        return p;
    }

    private static void completarIbgeSeFaltar(int id) {
        try {
            Map<String, Object> m = cliente(id);
            if (m == null || CodigoMunicipio.valido(String.valueOf(m.get("ibge")))) return;
            String cod = CodigoMunicipio.resolver(String.valueOf(m.get("cep")), String.valueOf(m.get("cidade")), String.valueOf(m.get("uf")));
            if (CodigoMunicipio.valido(cod)) {
                try (Connection c = conexao()) {
                    CodigoMunicipio.gravar(c, id, cod);
                }
            }
        } catch (Exception e) {
            AgenteVendas.log("IBGE do cliente " + id + " nao completado: " + e.getMessage());
        }
    }

    // ==================================================================
    // AUXILIARES
    // ==================================================================

    /** Certificado A1 do emitente (mesmo da NF-e). */
    static servico.CertificadoA1Service certificado() throws Exception {
        fiscal.ConfigFiscal.carregar();
        return fiscal.sefaz.SefazNfeClient.certificado();
    }

    private static Map<String, Object> etapa(boolean ok, String mensagem) { return Json.obj("ok", ok, "mensagem", mensagem); }

    private static Map<String, Object> erro(Map<String, Object> resp, String mensagem) {
        resp.put("ok", false);
        resp.put("mensagem", mensagem);
        return resp;
    }

    private static Boolean statusCache;
    private static synchronized boolean colunaExiste(Connection c, String coluna) {
        if (statusCache != null) return statusCache;
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "cadastro", coluna)) {
            statusCache = rs.next();
        } catch (Exception e) {
            statusCache = false;
        }
        return statusCache;
    }

    private static Set<String> colunas(ResultSet rs) throws SQLException {
        Set<String> s = new HashSet<>();
        ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase());
        return s;
    }

    private static String col(ResultSet rs, Set<String> cols, String nome) throws SQLException {
        return cols.contains(nome.toLowerCase()) ? nvl(rs.getString(nome), "").trim() : "";
    }

    static String dig(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    static String nvl(String s, String padrao) { return s == null || s.trim().isEmpty() ? padrao : s; }

    private static String up(String s) { return s == null ? "" : s.trim().toUpperCase(); }

    private static String corta(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }

    static String cpf(String d) {
        return d.length() != 11 ? d : d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
    }

    static String msg(Throwable e) {
        Throwable c = e;
        while (c.getCause() != null && (c.getMessage() == null || c instanceof java.util.concurrent.ExecutionException)) c = c.getCause();
        return c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
    }
}
