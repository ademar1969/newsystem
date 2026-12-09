package relatoriofiscal;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * ============================================================================
 *  INUTILIZACOES DE NUMERACAO (NF-e 55 / NFC-e 65)
 * ============================================================================
 *  Tabela numeracao_inutilizada: cada faixa inutilizada na SEFAZ (ou registrada
 *  manualmente quando foi feita fora do sistema), com protocolo e justificativa.
 *
 *  Ao registrar, os numeros da faixa tambem ficam marcados na nfce_notas com
 *  STATUS = 'INUTILIZADA' (linha nova para numero livre, ou troca do status de
 *  notas que nunca foram autorizadas). Assim:
 *   - a emissao nunca usa um numero inutilizado (a reserva pula numeros ja gravados);
 *   - o Relatorio Fiscal mostra a faixa como inutilizada.
 *  Notas AUTORIZADAS / CANCELADAS / DENEGADAS nunca sao alteradas.
 * ============================================================================
 */
public class InutilizacaoRepository {

    /** Maior faixa que e marcada numero a numero na nfce_notas. */
    public static final int MAX_MARCAR = 10_000;

    private static volatile boolean estruturaOk = false;

    public static class Inutilizacao {
        public long id;
        public String modelo = "";
        public int serie;
        public int numeroInicial, numeroFinal;
        public Timestamp data;
        public String protocolo = "";
        public String justificativa = "";
        public String origem = "";      // SEFAZ (feita pelo sistema) | MANUAL (registrada pelo usuario)
        public String usuario = "";

        public int quantidade() { return numeroFinal - numeroInicial + 1; }
    }

    // =====================================================================
    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS numeracao_inutilizada ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " modelo CHAR(2) NOT NULL, serie INT NOT NULL,"
                    + " numero_inicial INT NOT NULL, numero_final INT NOT NULL,"
                    + " data_inutilizacao DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " protocolo VARCHAR(20) NULL, justificativa VARCHAR(255) NULL,"
                    + " origem VARCHAR(10) NOT NULL DEFAULT 'SEFAZ',"
                    + " usuario VARCHAR(60) NULL, ip_terminal VARCHAR(45) NULL,"
                    + " KEY idx_inut_serie (modelo, serie, numero_inicial), KEY idx_inut_data (data_inutilizacao))");
        }
        estruturaOk = true;
    }

    private static Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        garantirEstrutura(c);
        return c;
    }

    /**
     * Registra uma faixa inutilizada. Retorna um texto com o que foi feito (para log / mensagem).
     * 'data' null = agora.
     */
    public String registrar(String modelo, int serie, int ini, int fim, Timestamp data, String protocolo,
                            String justificativa, String origem, String usuario) throws Exception {
        if (!"55".equals(modelo) && !"65".equals(modelo)) throw new Exception("Modelo inválido (55 ou 65).");
        if (ini <= 0 || fim < ini) throw new Exception("Faixa de números inválida.");
        if (data == null) data = new Timestamp(System.currentTimeMillis());
        StringBuilder log = new StringBuilder();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // ja registrada (mesma faixa)? nao duplica
                boolean jaExiste;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT COUNT(*) FROM numeracao_inutilizada WHERE modelo=? AND serie=? AND numero_inicial=? AND numero_final=?")) {
                    ps.setString(1, modelo); ps.setInt(2, serie); ps.setInt(3, ini); ps.setInt(4, fim);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); jaExiste = rs.getInt(1) > 0; }
                }
                if (!jaExiste) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO numeracao_inutilizada (modelo, serie, numero_inicial, numero_final, data_inutilizacao, "
                                    + "protocolo, justificativa, origem, usuario, ip_terminal) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                        ps.setString(1, modelo); ps.setInt(2, serie); ps.setInt(3, ini); ps.setInt(4, fim);
                        ps.setTimestamp(5, data);
                        ps.setString(6, corta(protocolo, 20));
                        ps.setString(7, corta(justificativa, 255));
                        ps.setString(8, corta(origem == null ? "SEFAZ" : origem, 10));
                        ps.setString(9, corta(usuario, 60));
                        ps.setString(10, corta(ipLocal(), 45));
                        ps.executeUpdate();
                    }
                    log.append("Faixa ").append(ini).append(fim > ini ? " a " + fim : "").append(" registrada como inutilizada.");
                } else {
                    log.append("Faixa ").append(ini).append(fim > ini ? " a " + fim : "").append(" já estava registrada.");
                }

                if (tabelaExiste(c, "nfce_notas")) {
                    int marcadas = 0, novas = 0, mantidas = 0;
                    String motivo = corta("INUTILIZADA" + (vazio(protocolo) ? "" : " - protocolo " + protocolo.trim())
                            + (vazio(justificativa) ? "" : " - " + justificativa.trim()), 500);
                    // notas existentes na faixa que nunca foram autorizadas -> INUTILIZADA
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE nfce_notas SET STATUS='INUTILIZADA', MOTIVO=? WHERE MODELO=? AND SERIE=? AND NUMERO BETWEEN ? AND ? "
                                    + "AND STATUS NOT IN ('AUTORIZADA','CANCELADA','DENEGADA','INUTILIZADA')")) {
                        ps.setString(1, motivo); ps.setString(2, modelo); ps.setInt(3, serie); ps.setInt(4, ini); ps.setInt(5, fim);
                        marcadas = ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT COUNT(*) FROM nfce_notas WHERE MODELO=? AND SERIE=? AND NUMERO BETWEEN ? AND ? "
                                    + "AND STATUS IN ('AUTORIZADA','CANCELADA','DENEGADA')")) {
                        ps.setString(1, modelo); ps.setInt(2, serie); ps.setInt(3, ini); ps.setInt(4, fim);
                        try (ResultSet rs = ps.executeQuery()) { rs.next(); mantidas = rs.getInt(1); }
                    }
                    // numeros livres -> linha INUTILIZADA (a emissao passa a pular esses numeros)
                    if (fim - ini + 1 <= MAX_MARCAR) {
                        java.util.Set<Integer> existentes = new java.util.HashSet<>();
                        try (PreparedStatement ps = c.prepareStatement(
                                "SELECT NUMERO FROM nfce_notas WHERE MODELO=? AND SERIE=? AND NUMERO BETWEEN ? AND ?")) {
                            ps.setString(1, modelo); ps.setInt(2, serie); ps.setInt(3, ini); ps.setInt(4, fim);
                            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) existentes.add(rs.getInt(1)); }
                        }
                        try (PreparedStatement ps = c.prepareStatement(
                                "INSERT INTO nfce_notas (MODELO, SERIE, NUMERO, STATUS, MOTIVO, DATA_EMISSAO) VALUES (?,?,?, 'INUTILIZADA', ?, ?)")) {
                            for (int n = ini; n <= fim; n++) {
                                if (existentes.contains(n)) continue;
                                ps.setString(1, modelo); ps.setInt(2, serie); ps.setInt(3, n);
                                ps.setString(4, motivo); ps.setTimestamp(5, data);
                                ps.addBatch();
                                novas++;
                            }
                            if (novas > 0) ps.executeBatch();
                        }
                    } else {
                        log.append(" Faixa muito grande (mais de ").append(MAX_MARCAR)
                                .append(" números): não foi marcada número a número na nfce_notas.");
                    }
                    if (marcadas + novas > 0) log.append(" ").append(marcadas + novas).append(" número(s) marcados como INUTILIZADA.");
                    if (mantidas > 0) log.append(" ATENÇÃO: ").append(mantidas)
                            .append(" nota(s) AUTORIZADA/CANCELADA/DENEGADA nesta faixa não foram alteradas - confira a faixa.");
                }
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
        return log.toString();
    }

    /** Faixas registradas (todas as datas) do modelo/serie. modelo null = todos; serie < 0 = todas. */
    public List<Inutilizacao> listar(Connection c, String modelo, int serie) throws SQLException {
        garantirEstrutura(c);
        List<Inutilizacao> l = new ArrayList<>();
        String sql = "SELECT * FROM numeracao_inutilizada WHERE 1=1"
                + (modelo != null ? " AND modelo=?" : "") + (serie >= 0 ? " AND serie=?" : "")
                + " ORDER BY modelo DESC, serie, numero_inicial";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (modelo != null) ps.setString(i++, modelo);
            if (serie >= 0) ps.setInt(i, serie);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Inutilizacao u = new Inutilizacao();
                    u.id = rs.getLong("id");
                    u.modelo = nv(rs.getString("modelo")).trim();
                    u.serie = rs.getInt("serie");
                    u.numeroInicial = rs.getInt("numero_inicial");
                    u.numeroFinal = rs.getInt("numero_final");
                    u.data = rs.getTimestamp("data_inutilizacao");
                    u.protocolo = nv(rs.getString("protocolo"));
                    u.justificativa = nv(rs.getString("justificativa"));
                    u.origem = nv(rs.getString("origem"));
                    u.usuario = nv(rs.getString("usuario"));
                    l.add(u);
                }
            }
        }
        return l;
    }

    // =====================================================================
    static boolean tabelaExiste(Connection c, String tabela) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        } catch (Exception e) {
            return false;
        }
    }

    static String nv(String s) { return s == null ? "" : s; }

    static boolean vazio(String s) { return s == null || s.trim().isEmpty(); }

    static String corta(String s, int max) {
        if (s == null) return null;
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    static String ipLocal() {
        try { return java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception e) { return ""; }
    }
}
