package nfse;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tabelas da NFS-e: configuracao (chave/valor), notas emitidas e numeracao da DPS. */
public class NfseRepository {

    /** Usuario gravado nas NFS-e emitidas. */
    public static String usuario = "";

    private static volatile boolean garantida;

    static Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("Sem conexão com o banco de dados.");
        return c;
    }

    /** Cria as colunas / tabelas da NFS-e (uma vez por execucao). */
    public static void garantir() {
        if (garantida) return;
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            garantida = true;
        } catch (Exception e) {
            System.err.println("[NFS-e] Estrutura: " + e.getMessage());
        }
    }

    private static void coluna(Connection c, String tabela, String coluna, String definicao) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, tabela);
            ps.setString(2, coluna);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) return;
            }
        }
        try (Statement st = c.createStatement()) {
            st.execute("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + definicao);
        }
        System.out.println("[NFS-e] coluna criada: " + tabela + "." + coluna);
    }

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        coluna(c, "produtos", "servico", "TINYINT(1) NOT NULL DEFAULT 0");
        coluna(c, "produtos", "ctrib_nac", "VARCHAR(6) NULL");
        coluna(c, "produtos", "ctrib_mun", "VARCHAR(3) NULL");
        coluna(c, "produtos", "cnbs", "VARCHAR(9) NULL");
        coluna(c, "produtos", "aliq_iss", "DECIMAL(5,2) NULL");
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS nfse_config (chave VARCHAR(40) NOT NULL PRIMARY KEY, valor VARCHAR(500) NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS nfse ("
                    + "id INT AUTO_INCREMENT PRIMARY KEY, id_venda BIGINT NULL, cliente_id INT NULL, ambiente CHAR(1) NOT NULL, "
                    + "serie VARCHAR(5) NOT NULL, numero_dps BIGINT NOT NULL, id_dps VARCHAR(45) NOT NULL, chave VARCHAR(50) NULL, "
                    + "numero_nfse VARCHAR(15) NULL, cod_verificacao VARCHAR(20) NULL, data_emissao DATETIME NOT NULL, "
                    + "data_autorizacao DATETIME NULL, valor DECIMAL(15,2) NOT NULL DEFAULT 0, status VARCHAR(12) NOT NULL, "
                    + "mensagem TEXT NULL, municipio VARCHAR(7) NULL, tomador_doc VARCHAR(14) NULL, tomador_nome VARCHAR(150) NULL, "
                    + "descricao TEXT NULL, xml_dps MEDIUMTEXT NULL, xml_nfse MEDIUMTEXT NULL, data_cancelamento DATETIME NULL, "
                    + "motivo_cancelamento VARCHAR(255) NULL, xml_cancelamento MEDIUMTEXT NULL, usuario VARCHAR(40) NULL, "
                    + "UNIQUE KEY uk_nfse_dps (ambiente, serie, numero_dps), KEY ix_nfse_venda (id_venda), KEY ix_nfse_data (data_emissao))");
        }
    }

    // ------------------------------------------------------------------ configuracao

    public ConfigNfse config() throws Exception {
        garantir();
        Map<String, String> m = new HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT chave, valor FROM nfse_config");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) m.put(rs.getString(1), rs.getString(2) == null ? "" : rs.getString(2));
        }
        ConfigNfse cf = new ConfigNfse();
        cf.ambiente = m.getOrDefault("ambiente", cf.ambiente);
        cf.codMunicipio = m.getOrDefault("municipio", cf.codMunicipio);
        cf.im = m.getOrDefault("im", cf.im);
        cf.serie = m.getOrDefault("serie", cf.serie);
        cf.opSimpNac = m.getOrDefault("op_simp_nac", cf.opSimpNac);
        cf.regApTribSN = m.getOrDefault("reg_ap_trib_sn", cf.regApTribSN);
        try {
            if (m.containsKey("p_tot_trib_sn")) cf.pTotTribSN = new BigDecimal(m.get("p_tot_trib_sn"));
        } catch (Exception ignorar) { }
        cf.cTribNacPadrao = m.getOrDefault("ctrib_nac_padrao", cf.cTribNacPadrao);
        cf.infoCompl = m.getOrDefault("info_compl", cf.infoCompl);
        cf.leiaute = m.getOrDefault("leiaute", cf.leiaute);
        return cf;
    }

    public void gravarConfig(ConfigNfse cf) throws Exception {
        Map<String, String> m = new HashMap<>();
        m.put("ambiente", cf.ambiente);
        m.put("municipio", cf.codMunicipio);
        m.put("im", cf.im);
        m.put("serie", cf.serie);
        m.put("op_simp_nac", cf.opSimpNac);
        m.put("reg_ap_trib_sn", cf.regApTribSN);
        m.put("p_tot_trib_sn", cf.pTotTribSN == null ? "0" : cf.pTotTribSN.toPlainString());
        m.put("ctrib_nac_padrao", cf.cTribNacPadrao);
        m.put("info_compl", cf.infoCompl);
        m.put("leiaute", cf.leiaute);
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO nfse_config (chave, valor) VALUES (?, ?) ON DUPLICATE KEY UPDATE valor = VALUES(valor)")) {
            for (Map.Entry<String, String> e : m.entrySet()) {
                ps.setString(1, e.getKey());
                ps.setString(2, e.getValue() == null ? "" : e.getValue());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Proximo numero livre da DPS (sem consumir). */
    public long proximoNumero(String ambiente, String serie) throws Exception {
        try (Connection c = conexao()) {
            long r = reaproveitavel(c, ambiente, serie);
            return r > 0 ? r : proximo(c, ambiente, serie, false);
        }
    }

    /** Ajusta o proximo numero da DPS (ex.: continuar a numeracao de outro emissor). */
    public void definirProximo(String ambiente, String serie, long numero) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO nfse_config (chave, valor) VALUES (?, ?) ON DUPLICATE KEY UPDATE valor = VALUES(valor)")) {
            ps.setString(1, chaveNumero(ambiente, serie));
            ps.setString(2, String.valueOf(numero));
            ps.executeUpdate();
        }
    }

    private static String chaveNumero(String ambiente, String serie) {
        return "prox_" + ambiente + "_" + serie;
    }

    private static long proximo(Connection c, String ambiente, String serie, boolean travar) throws Exception {
        long n = 1;
        try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM nfse_config WHERE chave = ?" + (travar ? " FOR UPDATE" : ""))) {
            ps.setString(1, chaveNumero(ambiente, serie));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) n = Math.max(1, Long.parseLong(rs.getString(1).trim()));
            }
        } catch (NumberFormatException e) {
            n = 1;
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(numero_dps), 0) + 1 FROM nfse WHERE ambiente = ? AND serie = ?")) {
            ps.setString(1, ambiente);
            ps.setString(2, serie);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) n = Math.max(n, rs.getLong(1));
            }
        }
        return n;
    }

    /**
     * Menor numero de DPS REJEITADA que pode voltar a ser usado (0 = nenhum). Nao reaproveita quando a Sefin disse
     * que a DPS ja existe (E0014 / duplicidade): esse numero ja esta registrado.
     */
    private static long reaproveitavel(Connection c, String ambiente, String serie) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT numero_dps, mensagem FROM nfse WHERE ambiente = ? AND serie = ? "
                + "AND status = 'REJEITADA' ORDER BY numero_dps")) {
            ps.setString(1, ambiente);
            ps.setString(2, serie);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (usadoNaSefin(rs.getString(2))) continue;
                    long num = rs.getLong(1);
                    if (!numeroValendo(c, ambiente, serie, num)) return num;
                }
            }
        }
        return 0;
    }

    public static boolean usadoNaSefin(String msg) {
        String m = msg == null ? "" : msg.toUpperCase();
        return m.contains("E0014") || m.contains("JÁ EXISTE") || m.contains("JA EXISTE") || m.contains("DUPLIC");
    }

    private static boolean numeroValendo(Connection c, String ambiente, String serie, long num) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM nfse WHERE ambiente = ? AND serie = ? AND numero_dps = ? "
                + "AND status <> 'REJEITADA'")) {
            ps.setString(1, ambiente);
            ps.setString(2, serie);
            ps.setLong(3, num);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    /** Linha da tela de numeracao (NF04): uma por ambiente / serie da DPS. */
    public static class LinhaNumeracao {
        public String ambiente;
        public String serie;
        public long proximo;
        public long maiorUsado;
        public int notas;
        public int rejeitadas;
    }

    public List<LinhaNumeracao> numeracao() throws Exception {
        ConfigNfse cf = config();
        List<LinhaNumeracao> l = new ArrayList<>();
        java.util.Set<String> vistos = new java.util.LinkedHashSet<>();
        vistos.add(cf.ambiente + "|" + (DpsXml.so(cf.serie).isEmpty() ? "1" : DpsXml.so(cf.serie)));
        try (Connection c = conexao(); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT DISTINCT ambiente, serie FROM nfse ORDER BY ambiente, serie")) {
                while (rs.next()) vistos.add(rs.getString(1) + "|" + rs.getString(2));
            }
            try (ResultSet rs = st.executeQuery("SELECT chave FROM nfse_config WHERE chave LIKE 'prox\\_%'")) {
                while (rs.next()) {
                    String[] p = rs.getString(1).split("_");
                    if (p.length == 3) vistos.add(p[1] + "|" + p[2]);
                }
            }
            for (String k : vistos) {
                String[] p = k.split("\\|");
                LinhaNumeracao x = new LinhaNumeracao();
                x.ambiente = p[0];
                x.serie = p[1];
                long r = reaproveitavel(c, x.ambiente, x.serie);
                x.proximo = r > 0 ? r : proximo(c, x.ambiente, x.serie, false);
                try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(CASE WHEN status <> 'REJEITADA' THEN numero_dps END), 0), "
                        + "SUM(CASE WHEN status <> 'REJEITADA' THEN 1 ELSE 0 END), SUM(CASE WHEN status = 'REJEITADA' THEN 1 ELSE 0 END) "
                        + "FROM nfse WHERE ambiente = ? AND serie = ?")) {
                    ps.setString(1, x.ambiente);
                    ps.setString(2, x.serie);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            x.maiorUsado = rs.getLong(1);
                            x.notas = rs.getInt(2);
                            x.rejeitadas = rs.getInt(3);
                        }
                    }
                }
                l.add(x);
            }
        }
        return l;
    }

    /** NFS-e rejeitadas (numero da DPS ainda livre na Sefin, exceto duplicidade). */
    public List<Nfse> rejeitadas() throws Exception {
        List<Nfse> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM nfse WHERE status = 'REJEITADA' ORDER BY ambiente, serie, numero_dps")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(ler(rs, false));
            }
        }
        return l;
    }

    /** Exclui a NFS-e rejeitada: o numero da DPS fica livre para a proxima emissao. */
    public void excluirRejeitada(int id) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM nfse WHERE id = ? AND status = 'REJEITADA'")) {
            ps.setInt(1, id);
            if (ps.executeUpdate() == 0) throw new Exception("Só é possível excluir NFS-e REJEITADA.");
        }
    }

    /** Reserva o numero e grava a NFS-e como PENDENTE (antes de enviar). Devolve o id. */
    public int reservar(Nfse n) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // trava a sequencia desta serie (dois caixas ao mesmo tempo esperam um pelo outro)
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO nfse_config (chave, valor) VALUES (?, '1') ON DUPLICATE KEY UPDATE valor = valor")) {
                    ps.setString(1, chaveNumero(n.ambiente, n.serie));
                    ps.executeUpdate();
                }
                long reaproveitar = reaproveitavel(c, n.ambiente, n.serie);
                if (reaproveitar > 0) {
                    // DPS rejeitada nunca entrou na Sefin: o numero volta a ser usado (sequencia sem buracos)
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM nfse WHERE ambiente = ? AND serie = ? AND numero_dps = ? AND status = 'REJEITADA'")) {
                        ps.setString(1, n.ambiente);
                        ps.setString(2, n.serie);
                        ps.setLong(3, reaproveitar);
                        ps.executeUpdate();
                    }
                    n.numeroDps = reaproveitar;
                } else {
                    n.numeroDps = proximo(c, n.ambiente, n.serie, true);
                }
                n.idDps = DpsXml.idDps(n.municipio, n.prestadorDoc, n.serie, n.numeroDps);
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO nfse (id_venda, cliente_id, ambiente, serie, numero_dps, "
                        + "id_dps, data_emissao, valor, status, municipio, tomador_doc, tomador_nome, descricao, usuario) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    if (n.idVenda > 0) ps.setLong(i++, n.idVenda); else ps.setNull(i++, java.sql.Types.BIGINT);
                    if (n.clienteId > 0) ps.setInt(i++, n.clienteId); else ps.setNull(i++, java.sql.Types.INTEGER);
                    ps.setString(i++, n.ambiente);
                    ps.setString(i++, n.serie);
                    ps.setLong(i++, n.numeroDps);
                    ps.setString(i++, n.idDps);
                    ps.setTimestamp(i++, new Timestamp((n.dataEmissao == null ? new Date() : n.dataEmissao).getTime()));
                    ps.setBigDecimal(i++, n.valor);
                    ps.setString(i++, Nfse.PENDENTE);
                    ps.setString(i++, n.municipio);
                    ps.setString(i++, n.tomadorDoc);
                    ps.setString(i++, corta(n.tomadorNome, 150));
                    ps.setString(i++, n.descricao);
                    String u = usuario;
                    try {
                        if (u == null || u.isEmpty()) u = visao.SessaoUsuario.getInstancia().getUsuario();
                    } catch (Throwable ignorar) { }
                    ps.setString(i, u == null ? "" : u);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (k.next()) n.id = k.getInt(1);
                    }
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        return n.id;
    }

    public void atualizarRetorno(Nfse n) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE nfse SET status=?, mensagem=?, "
                + "chave=?, numero_nfse=?, cod_verificacao=?, data_autorizacao=?, xml_dps=?, xml_nfse=?, data_emissao=? WHERE id=?")) {
            ps.setString(1, n.status);
            ps.setString(2, n.mensagem);
            ps.setString(3, vazioNull(n.chave));
            ps.setString(4, vazioNull(n.numeroNfse));
            ps.setString(5, vazioNull(n.codVerificacao));
            ps.setTimestamp(6, n.dataAutorizacao == null ? null : new Timestamp(n.dataAutorizacao.getTime()));
            ps.setString(7, n.xmlDps);
            ps.setString(8, vazioNull(n.xmlNfse));
            ps.setTimestamp(9, new Timestamp((n.dataEmissao == null ? new Date() : n.dataEmissao).getTime()));
            ps.setInt(10, n.id);
            ps.executeUpdate();
        }
    }

    public void registrarCancelamento(int id, String motivo, String xmlEvento) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE nfse SET status='CANCELADA', "
                + "data_cancelamento=NOW(), motivo_cancelamento=?, xml_cancelamento=? WHERE id=?")) {
            ps.setString(1, corta(motivo, 255));
            ps.setString(2, xmlEvento);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    /** NFS-e de um pedido que ainda vale (autorizada ou pendente de confirmacao). */
    public Nfse daVenda(long idVenda) throws Exception {
        garantir();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM nfse WHERE id_venda = ? AND status IN ('AUTORIZADA','PENDENTE') ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs, true) : null;
            }
        }
    }

    public Nfse carregar(int id) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM nfse WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs, true) : null;
            }
        }
    }

    public List<Nfse> listar(Date de, Date ate, String termo) throws Exception {
        garantir();
        String sql = "SELECT id, id_venda, cliente_id, ambiente, serie, numero_dps, id_dps, chave, numero_nfse, cod_verificacao, "
                + "data_emissao, data_autorizacao, valor, status, mensagem, municipio, tomador_doc, tomador_nome, descricao, "
                + "data_cancelamento, motivo_cancelamento FROM nfse WHERE data_emissao >= ? AND data_emissao < ? ";
        String t = termo == null ? "" : termo.trim();
        if (!t.isEmpty()) sql += "AND (tomador_nome LIKE ? OR tomador_doc LIKE ? OR numero_nfse = ? OR chave = ? OR id_venda = ?) ";
        sql += "ORDER BY data_emissao DESC, id DESC";
        List<Nfse> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, new Timestamp(de.getTime()));
            ps.setTimestamp(2, new Timestamp(ate.getTime() + 24L * 3600 * 1000));
            if (!t.isEmpty()) {
                ps.setString(3, "%" + t + "%");
                ps.setString(4, t.replaceAll("[^0-9]", "") + "%");
                ps.setString(5, t);
                ps.setString(6, t);
                ps.setLong(7, t.matches("\\d{1,15}") ? Long.parseLong(t) : -1);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(ler(rs, false));
            }
        }
        return l;
    }

    private static Nfse ler(ResultSet rs, boolean xml) throws Exception {
        Nfse n = new Nfse();
        n.id = rs.getInt("id");
        n.idVenda = rs.getLong("id_venda");
        n.clienteId = rs.getInt("cliente_id");
        n.ambiente = rs.getString("ambiente");
        n.serie = rs.getString("serie");
        n.numeroDps = rs.getLong("numero_dps");
        n.idDps = nv(rs.getString("id_dps"));
        n.chave = nv(rs.getString("chave"));
        n.numeroNfse = nv(rs.getString("numero_nfse"));
        n.codVerificacao = nv(rs.getString("cod_verificacao"));
        n.dataEmissao = rs.getTimestamp("data_emissao");
        n.dataAutorizacao = rs.getTimestamp("data_autorizacao");
        n.valor = rs.getBigDecimal("valor");
        n.status = rs.getString("status");
        n.mensagem = nv(rs.getString("mensagem"));
        n.municipio = nv(rs.getString("municipio"));
        n.tomadorDoc = nv(rs.getString("tomador_doc"));
        n.tomadorNome = nv(rs.getString("tomador_nome"));
        n.descricao = nv(rs.getString("descricao"));
        n.dataCancelamento = rs.getTimestamp("data_cancelamento");
        n.motivoCancelamento = nv(rs.getString("motivo_cancelamento"));
        if (xml) {
            n.xmlDps = nv(rs.getString("xml_dps"));
            n.xmlNfse = nv(rs.getString("xml_nfse"));
        }
        return n;
    }

    // ------------------------------------------------------------------ servicos (produtos marcados)

    /** Item de servico de um pedido (itens_venda + cadastro do produto). */
    public static class ItemServico {
        public int controle;
        public String codigo = "";
        public String descricao = "";
        public BigDecimal quantidade = BigDecimal.ONE;
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public String cTribNac = "";
        public String cTribMun = "";
        public String cNbs = "";
    }

    private static final String JOIN_PRODUTO = "LEFT JOIN produtos p ON p.controle = COALESCE("
            + " (SELECT p1.controle FROM produtos p1 WHERE p1.controle = CAST(i.codigo_produto AS UNSIGNED) LIMIT 1),"
            + " (SELECT MIN(p2.controle) FROM produtos p2 WHERE p2.codigo_produto = i.codigo_produto)) ";

    /** Itens de SERVICO do pedido finalizado (vendas / itens_venda). */
    public List<ItemServico> itensServicoDaVenda(long idVenda) throws Exception {
        garantir();
        List<ItemServico> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT p.controle, p.codigo_produto, p.descricao, i.quantidade, i.valor_total, p.ctrib_nac, p.ctrib_mun, p.cnbs "
                        + "FROM itens_venda i " + JOIN_PRODUTO + "WHERE i.venda_id = ? AND p.servico = 1 ORDER BY i.id")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemServico it = new ItemServico();
                    it.controle = rs.getInt(1);
                    it.codigo = nv(rs.getString(2));
                    it.descricao = nv(rs.getString(3));
                    it.quantidade = rs.getBigDecimal(4) == null ? BigDecimal.ONE : rs.getBigDecimal(4);
                    it.valorTotal = rs.getBigDecimal(5) == null ? BigDecimal.ZERO : rs.getBigDecimal(5).setScale(2, java.math.RoundingMode.HALF_UP);
                    it.cTribNac = nv(rs.getString(6));
                    it.cTribMun = nv(rs.getString(7));
                    it.cNbs = nv(rs.getString(8));
                    l.add(it);
                }
            }
        }
        return l;
    }

    /** Soma dos itens de servico do pedido (0 se nao tiver). */
    public static BigDecimal valorServicosDaVenda(long idVenda) {
        try {
            BigDecimal t = BigDecimal.ZERO;
            for (ItemServico it : new NfseRepository().itensServicoDaVenda(idVenda)) t = t.add(it.valorTotal);
            return t;
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    /** Quais destes produtos (controle) sao servico. */
    public static java.util.Set<Integer> servicos(java.util.Collection<Integer> controles) {
        java.util.Set<Integer> r = new java.util.HashSet<>();
        if (controles == null || controles.isEmpty()) return r;
        garantir();
        StringBuilder in = new StringBuilder();
        for (Integer id : controles) {
            if (id == null || id <= 0) continue;
            if (in.length() > 0) in.append(',');
            in.append(id.intValue());
        }
        if (in.length() == 0) return r;
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT controle FROM produtos WHERE servico = 1 AND controle IN (" + in + ")")) {
            while (rs.next()) r.add(rs.getInt(1));
        } catch (Exception e) {
            System.err.println("[NFS-e] servicos: " + e.getMessage());
        }
        return r;
    }

    /** Dados de servico do produto: {servico(0/1), ctrib_nac, ctrib_mun, cnbs, aliq_iss}. */
    public static String[] lerServicoProduto(int controle) throws Exception {
        garantir();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT servico, ctrib_nac, ctrib_mun, cnbs, aliq_iss FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return new String[]{"0", "", "", "", ""};
                BigDecimal a = rs.getBigDecimal(5);
                return new String[]{rs.getInt(1) == 1 ? "1" : "0", nv(rs.getString(2)), nv(rs.getString(3)), nv(rs.getString(4)),
                        a == null ? "" : a.toPlainString()};
            }
        }
    }

    public static void gravarServicoProduto(Connection c, int controle, boolean servico, String cTribNac, String cTribMun,
                                            String cNbs, BigDecimal aliqIss) throws Exception {
        garantirEstrutura(c);
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE produtos SET servico = ?, ctrib_nac = ?, ctrib_mun = ?, cnbs = ?, aliq_iss = ? WHERE controle = ?")) {
            ps.setInt(1, servico ? 1 : 0);
            ps.setString(2, cTribNac);
            ps.setString(3, cTribMun);
            ps.setString(4, cNbs);
            ps.setBigDecimal(5, aliqIss);
            ps.setInt(6, controle);
            ps.executeUpdate();
        }
    }

    public static String nv(String s) { return s == null ? "" : s; }

    private static String vazioNull(String s) { return s == null || s.isEmpty() ? null : s; }

    private static String corta(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n) : s;
    }
}
