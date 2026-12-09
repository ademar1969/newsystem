package integracao;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1.17.0: cadastro de clientes entre as lojas (precisa do IntegraNuvem 1.7.0).
 * <ul>
 * <li>O mesmo cliente nas lojas = mesmo CPF/CNPJ. Cliente sem CPF/CNPJ fica só na loja dele.</li>
 * <li>Cada loja manda os clientes incluídos ou alterados (de qualquer tela: cadastro, PDV, celular, orçamento),
 *     comparando com a "impressão digital" do que já foi enviado; depois recebe o que as outras lojas mandaram.</li>
 * <li>Vale a alteração mais recente: na nuvem fica a última versão que chegou.</li>
 * <li>Crediário (limite e saldo) não vai: fica em cada loja.</li>
 * <li>Filial na primeira vez: recebe antes de enviar, para o cadastro da matriz prevalecer no começo.</li>
 * </ul>
 */
final class ClientesIntegracao {

    static final String CURSOR = "ULTIMA_ATUALIZACAO_CLIENTES";
    private static final int LOTE = 500;

    private ClientesIntegracao() { }

    static final class Cli {
        String doc = "", nome = "", rgIe = "", telefone = "", email = "", endereco = "", bairro = "", cidade = "", estado = "",
                cep = "", complemento = "", codMunicipio = "";
        boolean ativo = true;
        int id;

        String hash() {
            String base = String.join("|", doc, nome, rgIe, telefone, email, endereco, bairro, cidade, estado, cep, complemento, codMunicipio)
                    + (ativo ? "" : "|INATIVO");
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-1");
                StringBuilder sb = new StringBuilder();
                for (byte b : md.digest(base.getBytes(StandardCharsets.UTF_8))) sb.append(String.format("%02x", b));
                return sb.toString();
            } catch (Exception e) {
                return Integer.toHexString(base.hashCode());
            }
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("doc", doc); m.put("nome", nome); m.put("rgIe", rgIe); m.put("telefone", telefone); m.put("email", email);
            m.put("endereco", endereco); m.put("bairro", bairro); m.put("cidade", cidade); m.put("estado", estado); m.put("cep", cep);
            m.put("complemento", complemento); m.put("codMunicipio", codMunicipio); m.put("ativo", ativo);
            return m;
        }

        static Cli de(Map<String, Object> m) {
            Cli c = new Cli();
            c.doc = util.ClienteDocumento.normalizar(JsonInt.str(m, "doc", ""));
            c.nome = t(JsonInt.str(m, "nome", "")); c.rgIe = t(JsonInt.str(m, "rgIe", "")); c.telefone = t(JsonInt.str(m, "telefone", ""));
            c.email = t(JsonInt.str(m, "email", "")); c.endereco = t(JsonInt.str(m, "endereco", "")); c.bairro = t(JsonInt.str(m, "bairro", ""));
            c.cidade = t(JsonInt.str(m, "cidade", "")); c.estado = t(JsonInt.str(m, "estado", "")); c.cep = t(JsonInt.str(m, "cep", ""));
            c.complemento = t(JsonInt.str(m, "complemento", "")); c.codMunicipio = t(JsonInt.str(m, "codMunicipio", ""));
            c.ativo = JsonInt.bool(m, "ativo", true);
            return c;
        }
    }

    /** Um ciclo: envia o que mudou nesta loja e recebe o que as outras mandaram. Linhas para o registro do agente. */
    static List<String> sincronizar(IntegracaoService svc) throws Exception {
        List<String> out = new ArrayList<>();
        boolean filial = ConfigIntegracao.FILIAL != 1;
        try (Connection c = svc.local().conexao()) {
            garantirEstrutura(c);
            Map<String, String> enviados = lerEnviados(c);
            boolean primeira = enviados.isEmpty();
            if (primeira && filial) receber(c, svc, enviados, true, out);
            enviar(c, svc, enviados, out);
            if (!(primeira && filial)) receber(c, svc, enviados, false, out);
        }
        return out;
    }

    // ------------------------------------------------------------------ envio

    private static void enviar(Connection c, IntegracaoService svc, Map<String, String> enviados, List<String> out) throws Exception {
        List<Cli> mudaram = new ArrayList<>();
        int novos = 0, alterados = 0;
        for (Cli l : lerLocais(c).values()) {
            String antes = enviados.get(l.doc);
            String h = l.hash();
            if (h.equals(antes)) continue;
            mudaram.add(l);
            if (antes == null) novos++; else alterados++;
        }
        if (mudaram.isEmpty()) return;
        for (int i = 0; i < mudaram.size(); i += LOTE) {
            List<Cli> lote = mudaram.subList(i, Math.min(mudaram.size(), i + LOTE));
            List<Map<String, Object>> js = new ArrayList<>();
            for (Cli l : lote) js.add(l.json());
            svc.integrador().enviarClientes(js);
            Map<String, String> ok = new HashMap<>();
            for (Cli l : lote) ok.put(l.doc, l.hash());
            gravarEnviados(c, ok);
            enviados.putAll(ok);
        }
        out.add("Clientes enviados: " + mudaram.size() + " (" + novos + " novo(s), " + alterados + " alterado(s)).");
    }

    // ------------------------------------------------------------------ recebimento

    /**
     * Aplica aqui os clientes das outras lojas. forcar=false: cliente alterado aqui e ainda não enviado fica como está
     * (ele vai no próximo envio e passa a ser o mais recente).
     */
    private static void receber(Connection c, IntegracaoService svc, Map<String, String> enviados, boolean forcar, List<String> out)
            throws Exception {
        String desde = svc.local().config(CURSOR);
        Map<String, Object> r = svc.integrador().atualizacoesClientes(desde);
        List<Map<String, Object>> lista = JsonInt.objetos(r.get("clientes"));
        String agora = JsonInt.str(r, "agora", null);
        int novos = 0, atualizados = 0, mantidos = 0;
        if (!lista.isEmpty()) {
            Map<String, Cli> locais = lerLocais(c);
            String pk = util.ClienteDocumento.chavePrimaria(c);
            Set<String> cols = colunas(c);
            boolean temStatus = cols.contains("status"), temIbge = cols.contains(fiscal.CodigoMunicipio.COLUNA);
            Set<String> aplicados = new HashSet<>();
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                for (Map<String, Object> m : lista) {
                    Cli n = Cli.de(m);
                    if ((n.doc.length() != 11 && n.doc.length() != 14) || n.nome.isEmpty()) continue;
                    Cli l = locais.get(n.doc);
                    if (l != null) {
                        if (l.hash().equals(n.hash())) { aplicados.add(n.doc); continue; }
                        if (!forcar && !l.hash().equals(enviados.get(n.doc))) { mantidos++; continue; }
                        atualizar(c, pk, l.id, n, temStatus, temIbge);
                        atualizados++;
                    } else {
                        inserir(c, n, temStatus, temIbge);
                        novos++;
                    }
                    aplicados.add(n.doc);
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            // guarda a impressão digital do que ficou gravado aqui (relida do banco), para não devolver à nuvem
            if (!aplicados.isEmpty()) {
                Map<String, Cli> depois = lerLocais(c);
                Map<String, String> ok = new HashMap<>();
                for (String d : aplicados) { Cli x = depois.get(d); if (x != null) ok.put(d, x.hash()); }
                gravarEnviados(c, ok);
                enviados.putAll(ok);
            }
        }
        if (agora != null) svc.local().gravarConfig(CURSOR, agora);
        if (novos + atualizados + mantidos > 0)
            out.add("Clientes recebidos das outras lojas: " + novos + " novo(s), " + atualizados + " atualizado(s)"
                    + (mantidos > 0 ? ", " + mantidos + " mantido(s) (alterados aqui, vão no próximo envio)" : "") + ".");
    }

    private static void atualizar(Connection c, String pk, int id, Cli n, boolean temStatus, boolean temIbge) throws SQLException {
        String sql = "UPDATE cadastro SET nome=?, rg_ie=?, telefone=?, email=?, endereco=?, bairro=?, cidade=?, estado=?, cep=?, "
                + "complemento=?, controle=?" + (temStatus ? ", status=?" : "") + (temIbge ? ", " + fiscal.CodigoMunicipio.COLUNA + "=?" : "")
                + " WHERE " + pk + " = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = campos(ps, n, false);
            if (temStatus) ps.setString(i++, n.ativo ? "Ativo" : "Inativo");
            if (temIbge) ps.setString(i++, vazioNulo(n.codMunicipio));
            ps.setInt(i, id);
            ps.executeUpdate();
        }
    }

    private static void inserir(Connection c, Cli n, boolean temStatus, boolean temIbge) throws SQLException {
        String sql = "INSERT INTO cadastro (cpf_cnpj, nome, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle"
                + (temStatus ? ", status" : "") + (temIbge ? ", " + fiscal.CodigoMunicipio.COLUNA : "") + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?"
                + (temStatus ? ",?" : "") + (temIbge ? ",?" : "") + ")";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = campos(ps, n, true);
            if (temStatus) ps.setString(i++, n.ativo ? "Ativo" : "Inativo");
            if (temIbge) ps.setString(i, vazioNulo(n.codMunicipio));
            ps.executeUpdate();
        }
    }

    /** Campos comuns ao UPDATE e ao INSERT (nome, endereço, bairro e cidade não aceitam nulo na tabela cadastro). */
    private static int campos(PreparedStatement ps, Cli n, boolean comDoc) throws SQLException {
        int i = 1;
        if (comDoc) ps.setString(i++, n.doc);
        ps.setString(i++, corta(n.nome, 100));
        ps.setString(i++, vazioNulo(corta(n.rgIe, 20)));
        ps.setString(i++, vazioNulo(corta(n.telefone, 20)));
        ps.setString(i++, corta(n.email, 150));
        ps.setString(i++, corta(n.endereco, 150));
        ps.setString(i++, corta(n.bairro, 50));
        ps.setString(i++, corta(n.cidade, 50));
        ps.setString(i++, vazioNulo(corta(n.estado, 100)));
        ps.setString(i++, vazioNulo(corta(n.cep, 20)));
        ps.setString(i++, vazioNulo(corta(n.complemento, 50)));
        ps.setString(i++, n.ativo ? "Ativo" : "Inativo");
        return i;
    }

    // ------------------------------------------------------------------ banco local

    /** Clientes desta loja com CPF/CNPJ (11 ou 14 números). Documento repetido: vale o cadastro mais antigo. */
    private static Map<String, Cli> lerLocais(Connection c) throws Exception {
        String pk = util.ClienteDocumento.chavePrimaria(c);
        Set<String> cols = colunas(c);
        boolean temStatus = cols.contains("status"), temIbge = cols.contains(fiscal.CodigoMunicipio.COLUNA);
        Map<String, Cli> m = new LinkedHashMap<>();
        String sql = "SELECT " + pk + ", cpf_cnpj, nome, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle"
                + (temStatus ? ", status" : "") + (temIbge ? ", " + fiscal.CodigoMunicipio.COLUNA : "")
                + " FROM cadastro WHERE cpf_cnpj IS NOT NULL AND cpf_cnpj <> '' ORDER BY " + pk;
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                Cli l = new Cli();
                l.id = rs.getInt(1);
                l.doc = util.ClienteDocumento.normalizar(rs.getString(2));
                if ((l.doc.length() != 11 && l.doc.length() != 14) || m.containsKey(l.doc)) continue;
                l.nome = t(rs.getString(3)); l.rgIe = t(rs.getString(4)); l.telefone = t(rs.getString(5)); l.email = t(rs.getString(6));
                l.endereco = t(rs.getString(7)); l.bairro = t(rs.getString(8)); l.cidade = t(rs.getString(9)); l.estado = t(rs.getString(10));
                l.cep = t(rs.getString(11)); l.complemento = t(rs.getString(12));
                String controle = t(rs.getString(13)), status = temStatus ? t(rs.getString("status")) : "";
                l.ativo = !"inativo".equalsIgnoreCase(controle) && !"inativo".equalsIgnoreCase(status);
                l.codMunicipio = temIbge ? t(rs.getString(fiscal.CodigoMunicipio.COLUNA)) : "";
                if (l.nome.isEmpty()) continue;
                m.put(l.doc, l);
            }
        }
        return m;
    }

    private static Map<String, String> lerEnviados(Connection c) throws SQLException {
        Map<String, String> m = new HashMap<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT DOC, HASH_CADASTRO FROM int_cliente_enviado")) {
            while (rs.next()) m.put(rs.getString(1), rs.getString(2));
        }
        return m;
    }

    private static void gravarEnviados(Connection c, Map<String, String> docHash) throws SQLException {
        if (docHash.isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO int_cliente_enviado (DOC, HASH_CADASTRO, DATA_ENVIO) VALUES (?,?,NOW()) "
                + "ON DUPLICATE KEY UPDATE HASH_CADASTRO = VALUES(HASH_CADASTRO), DATA_ENVIO = NOW()")) {
            int n = 0;
            for (Map.Entry<String, String> e : docHash.entrySet()) {
                ps.setString(1, e.getKey());
                ps.setString(2, e.getValue());
                ps.addBatch();
                if (++n % LOTE == 0) ps.executeBatch();
            }
            ps.executeBatch();
        }
    }

    private static volatile boolean estruturaOk;

    private static void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS int_cliente_enviado ("
                    + " DOC VARCHAR(14) NOT NULL PRIMARY KEY,"
                    + " HASH_CADASTRO CHAR(40) NOT NULL,"
                    + " DATA_ENVIO DATETIME NOT NULL"
                    + ") ENGINE=InnoDB");
        }
        fiscal.CodigoMunicipio.garantirColuna(c);
        estruturaOk = true;
    }

    private static Set<String> colunas(Connection c) throws SQLException {
        Set<String> s = new HashSet<>();
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "cadastro", null)) {
            while (rs.next()) s.add(rs.getString("COLUMN_NAME").toLowerCase());
        }
        return s;
    }

    private static String t(String s) { return s == null ? "" : s.trim(); }

    private static String vazioNulo(String s) { return s == null || s.isEmpty() ? null : s; }

    private static String corta(String s, int max) { return s == null ? "" : (s.length() <= max ? s : s.substring(0, max)); }
}
