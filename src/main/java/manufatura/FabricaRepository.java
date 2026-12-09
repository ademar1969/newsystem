package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 1.34.0 - FÁBRICA: caldeira e tanques (brassagem, resfriamento, fermentação, maturação, envase).
 *
 * Cada equipamento tem uma situação:
 *   LIVRE -> EM_USO (lote alocado) -> LIMPEZA (depois de esvaziar/transferir) -> LIVRE
 *   LIVRE / LIMPEZA <-> MANUTENCAO
 * O lote (fab_lote em PRODUCAO) passa de um equipamento para outro (transferir). Ao ir para a
 * quarentena (ou ser reprovado), os equipamentos que ainda estão com ele vão para LIMPEZA.
 * Toda mudança fica no histórico (fab_equipamento_mov).
 */
public class FabricaRepository {

    public static final String CALDEIRA = "CALDEIRA", BRASSAGEM = "BRASSAGEM", RESFRIAMENTO = "RESFRIAMENTO",
            FERMENTACAO = "FERMENTACAO", MATURACAO = "MATURACAO", ENVASE = "ENVASE";
    public static final String[] TIPOS = {CALDEIRA, BRASSAGEM, RESFRIAMENTO, FERMENTACAO, MATURACAO, ENVASE};

    public static final String LIVRE = "LIVRE", EM_USO = "EM_USO", LIMPEZA = "LIMPEZA", MANUTENCAO = "MANUTENCAO";

    private static volatile boolean estruturaOk = false;

    public static class Equipamento {
        public int id, ordem;
        public String codigo = "", nome = "", tipo = FERMENTACAO, status = LIVRE, obs = "";
        public double capacidade = 500, volume;
        public Integer loteId;
        public String loteNumero = "", produto = "";
        public Date desde;
        public Double temperatura;
        public Date previstoFim;     // fim previsto da etapa (tempo médio do produto)

        /** Tempo da etapa já acabou (pode passar para o próximo tanque). */
        public boolean pronto() { return emUso() && previstoFim != null && System.currentTimeMillis() >= previstoFim.getTime(); }
        public boolean ativo = true;

        public boolean emUso() { return EM_USO.equals(status); }

        @Override public String toString() { return codigo + " - " + nome + " (" + nomeTipo(tipo) + ", " + ManufaturaRepository.fmt(capacidade) + " L)"; }
    }

    public static String nomeTipo(String tipo) {
        switch (tipo == null ? "" : tipo) {
            case CALDEIRA: return "Caldeira";
            case BRASSAGEM: return "Brassagem";
            case RESFRIAMENTO: return "Resfriamento";
            case FERMENTACAO: return "Fermentação";
            case MATURACAO: return "Maturação";
            case ENVASE: return "Envase";
            default: return tipo;
        }
    }

    public static String nomeStatus(String st) {
        switch (st == null ? "" : st) {
            case LIVRE: return "Livre";
            case EM_USO: return "Em uso";
            case LIMPEZA: return "Limpeza";
            case MANUTENCAO: return "Manutenção";
            default: return st;
        }
    }

    // =====================================================================
    // ESTRUTURA (chamada por ManufaturaRepository.garantirEstrutura)
    // =====================================================================
    static synchronized void garantir(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_equipamento ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, codigo VARCHAR(20) NOT NULL, nome VARCHAR(80) NOT NULL,"
                    + " tipo VARCHAR(15) NOT NULL, capacidade DECIMAL(15,3) NOT NULL DEFAULT 0,"
                    + " status VARCHAR(12) NOT NULL DEFAULT 'LIVRE', lote_id INT NULL, volume DECIMAL(15,3) NULL,"
                    + " desde DATETIME NULL, temperatura DECIMAL(6,2) NULL, obs VARCHAR(200) NULL,"
                    + " ordem INT NOT NULL DEFAULT 0, ativo TINYINT(1) NOT NULL DEFAULT 1,"
                    + " KEY idx_fab_eq_lote (lote_id))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_equipamento_mov ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY, equipamento_id INT NOT NULL, lote_id INT NULL,"
                    + " acao VARCHAR(20) NOT NULL, data_hora DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " volume DECIMAL(15,3) NULL, temperatura DECIMAL(6,2) NULL, usuario VARCHAR(60) NULL, obs VARCHAR(200) NULL,"
                    + " KEY idx_fab_eqmov (equipamento_id, data_hora), KEY idx_fab_eqmov_lote (lote_id))");
            try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "fab_equipamento", "previsto_fim")) {
                if (!rs.next()) st.execute("ALTER TABLE fab_equipamento ADD COLUMN previsto_fim DATETIME NULL");
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM fab_equipamento")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    inserirInicial(c, "CAL-01", "CALDEIRA (BATELADA)", CALDEIRA, 500, 10);
                    inserirInicial(c, "BRA-01", "TANQUE DE BRASSAGEM", BRASSAGEM, 600, 20);
                    inserirInicial(c, "RES-01", "TANQUE DE RESFRIAMENTO", RESFRIAMENTO, 600, 30);
                    inserirInicial(c, "FT-01", "FERMENTADOR 1", FERMENTACAO, 600, 40);
                    inserirInicial(c, "FT-02", "FERMENTADOR 2", FERMENTACAO, 600, 41);
                    inserirInicial(c, "FT-03", "FERMENTADOR 3", FERMENTACAO, 600, 42);
                    inserirInicial(c, "MT-01", "MATURADOR 1", MATURACAO, 600, 50);
                    inserirInicial(c, "MT-02", "MATURADOR 2", MATURACAO, 600, 51);
                }
            }
        }
        estruturaOk = true;
    }

    private static void inserirInicial(Connection c, String cod, String nome, String tipo, double cap, int ordem)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO fab_equipamento (codigo, nome, tipo, capacidade, ordem) VALUES (?,?,?,?,?)")) {
            ps.setString(1, cod);
            ps.setString(2, nome);
            ps.setString(3, tipo);
            ps.setDouble(4, cap);
            ps.setInt(5, ordem);
            ps.executeUpdate();
        }
    }

    private Connection conexao() throws SQLException {
        return new ManufaturaRepository().conexao();   // cria as tabelas da Manufatura e da Fábrica
    }

    // =====================================================================
    // CONSULTA
    // =====================================================================
    public List<Equipamento> listar(boolean soAtivos) throws SQLException {
        List<Equipamento> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT e.*, l.numero, p.descricao AS produto"
                + " FROM fab_equipamento e LEFT JOIN fab_lote l ON l.id = e.lote_id LEFT JOIN fab_produto p ON p.id = l.produto_id"
                + (soAtivos ? " WHERE e.ativo = 1" : "") + " ORDER BY FIELD(e.tipo,'CALDEIRA','BRASSAGEM','RESFRIAMENTO',"
                + "'FERMENTACAO','MATURACAO','ENVASE'), e.ordem, e.codigo")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(ler(rs));
            }
        }
        return l;
    }

    private static Equipamento ler(ResultSet rs) throws SQLException {
        Equipamento e = new Equipamento();
        e.id = rs.getInt("id");
        e.codigo = ManufaturaRepository.nv(rs.getString("codigo"));
        e.nome = ManufaturaRepository.nv(rs.getString("nome"));
        e.tipo = ManufaturaRepository.nv(rs.getString("tipo"));
        e.capacidade = rs.getDouble("capacidade");
        e.status = ManufaturaRepository.nv(rs.getString("status"));
        int lote = rs.getInt("lote_id");
        e.loteId = rs.wasNull() ? null : lote;
        e.volume = rs.getDouble("volume");
        e.desde = rs.getTimestamp("desde");
        double t = rs.getDouble("temperatura");
        e.temperatura = rs.wasNull() ? null : t;
        e.previstoFim = rs.getTimestamp("previsto_fim");
        e.obs = ManufaturaRepository.nv(rs.getString("obs"));
        e.ordem = rs.getInt("ordem");
        e.ativo = rs.getInt("ativo") == 1;
        try {
            e.loteNumero = ManufaturaRepository.nv(rs.getString("numero"));
            e.produto = ManufaturaRepository.nv(rs.getString("produto"));
        } catch (SQLException semJoin) { }
        return e;
    }

    private static Equipamento travar(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_equipamento WHERE id = ? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Equipamento não encontrado.");
                return ler(rs);
            }
        }
    }

    /** Histórico do equipamento (ou do lote, se loteId > 0): {data, equipamento, lote, ação, volume, temperatura, usuário, obs}. */
    public List<Object[]> historico(int equipamentoId, int loteId) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        String filtro = equipamentoId > 0 ? " WHERE m.equipamento_id = ?" : " WHERE m.lote_id = ?";
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT m.data_hora, CONCAT(e.codigo,' - ',e.nome),"
                + " l.numero, m.acao, m.volume, m.temperatura, m.usuario, m.obs FROM fab_equipamento_mov m"
                + " JOIN fab_equipamento e ON e.id = m.equipamento_id LEFT JOIN fab_lote l ON l.id = m.lote_id"
                + filtro + " ORDER BY m.id DESC LIMIT 300")) {
            ps.setInt(1, equipamentoId > 0 ? equipamentoId : loteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double v = rs.getDouble(5);
                    boolean semV = rs.wasNull();
                    double t = rs.getDouble(6);
                    boolean semT = rs.wasNull();
                    l.add(new Object[]{rs.getTimestamp(1), rs.getString(2), ManufaturaRepository.nv(rs.getString(3)),
                            rs.getString(4), semV ? null : v, semT ? null : t, ManufaturaRepository.nv(rs.getString(7)),
                            ManufaturaRepository.nv(rs.getString(8))});
                }
            }
        }
        return l;
    }

    // =====================================================================
    // CADASTRO
    // =====================================================================
    public void salvar(Equipamento e) throws SQLException {
        if (e.codigo.trim().isEmpty() || e.nome.trim().isEmpty()) throw new SQLException("Informe o código e o nome.");
        if (e.capacidade <= 0) throw new SQLException("A capacidade deve ser maior que zero.");
        try (Connection c = conexao()) {
            if (e.id == 0) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_equipamento (codigo, nome, tipo, capacidade, ordem,"
                        + " obs, ativo) VALUES (?,?,?,?,?,?,?)")) {
                    preencher(ps, e);
                    ps.executeUpdate();
                }
            } else {
                Equipamento atual = travar(c, e.id);
                if (atual.emUso() && !e.ativo) throw new SQLException("O equipamento está em uso: esvazie antes de desativar.");
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_equipamento SET codigo=?, nome=?, tipo=?, capacidade=?,"
                        + " ordem=?, obs=?, ativo=? WHERE id=?")) {
                    preencher(ps, e);
                    ps.setInt(8, e.id);
                    ps.executeUpdate();
                }
            }
        }
    }

    private static void preencher(PreparedStatement ps, Equipamento e) throws SQLException {
        ps.setString(1, ManufaturaRepository.corta(e.codigo.trim().toUpperCase(), 20));
        ps.setString(2, ManufaturaRepository.corta(e.nome.trim().toUpperCase(), 80));
        ps.setString(3, e.tipo);
        ps.setDouble(4, e.capacidade);
        ps.setInt(5, e.ordem);
        ps.setString(6, ManufaturaRepository.corta(e.obs, 200));
        ps.setInt(7, e.ativo ? 1 : 0);
    }

    // =====================================================================
    // OPERAÇÃO
    // =====================================================================
    /** Coloca um lote em produção no equipamento LIVRE (ex.: caldeira começa a batelada). */
    public void alocar(int equipamentoId, int loteId, double volume, String usuario, String obs) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Equipamento e = travar(c, equipamentoId);
                if (!LIVRE.equals(e.status)) throw new SQLException(e.codigo + " não está livre (" + nomeStatus(e.status) + ").");
                Object[] lote = loteEmProducao(c, loteId);
                checarVolume(e, volume);
                ocupar(c, e, loteId, volume);
                mov(c, e.id, loteId, "ENTRADA", volume, null, usuario, obs == null || obs.isEmpty() ? "Lote " + lote[0] : obs);
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Passa o lote de um equipamento para outro LIVRE (ex.: brassagem -> resfriamento -> fermentador). A origem vai para LIMPEZA. */
    public void transferir(int origemId, int destinoId, double volume, String usuario, String obs) throws SQLException {
        if (origemId == destinoId) throw new SQLException("Escolha outro equipamento de destino.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Equipamento o = travar(c, origemId), d = travar(c, destinoId);
                if (!o.emUso() || o.loteId == null) throw new SQLException(o.codigo + " não está com nenhum lote.");
                if (!LIVRE.equals(d.status)) throw new SQLException(d.codigo + " não está livre (" + nomeStatus(d.status) + ").");
                checarVolume(d, volume);
                esvaziarInterno(c, o, LIMPEZA);
                ocupar(c, d, o.loteId, volume);
                String txt = "De " + o.codigo + " para " + d.codigo + (obs == null || obs.isEmpty() ? "" : " - " + obs);
                mov(c, o.id, o.loteId, "SAIDA", o.volume, null, usuario, txt);
                mov(c, d.id, o.loteId, "ENTRADA", volume, null, usuario, txt);
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Esvazia o equipamento (lote foi para o envase / terminou a etapa): vai para LIMPEZA. */
    public void esvaziar(int equipamentoId, String usuario, String obs) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Equipamento e = travar(c, equipamentoId);
                if (!e.emUso()) throw new SQLException(e.codigo + " não está em uso.");
                esvaziarInterno(c, e, LIMPEZA);
                mov(c, e.id, e.loteId, "SAIDA", e.volume, null, usuario, obs);
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** LIMPEZA -> LIVRE (limpeza / sanitização concluída). */
    public void limpezaConcluida(int equipamentoId, String usuario, String obs) throws SQLException {
        mudarSituacao(equipamentoId, new String[]{LIMPEZA}, LIVRE, "LIMPEZA_OK", usuario, obs);
    }

    /** LIVRE ou LIMPEZA -> MANUTENCAO, ou MANUTENCAO -> LIVRE. */
    public void manutencao(int equipamentoId, boolean entrar, String usuario, String obs) throws SQLException {
        if (entrar) mudarSituacao(equipamentoId, new String[]{LIVRE, LIMPEZA}, MANUTENCAO, "MANUTENCAO", usuario, obs);
        else mudarSituacao(equipamentoId, new String[]{MANUTENCAO}, LIVRE, "MANUTENCAO_OK", usuario, obs);
    }

    /** Registra a temperatura atual (fermentação / maturação). */
    public void temperatura(int equipamentoId, double graus, String usuario) throws SQLException {
        try (Connection c = conexao()) {
            Equipamento e = travar(c, equipamentoId);
            try (PreparedStatement ps = c.prepareStatement("UPDATE fab_equipamento SET temperatura = ? WHERE id = ?")) {
                ps.setDouble(1, graus);
                ps.setInt(2, e.id);
                ps.executeUpdate();
            }
            mov(c, e.id, e.loteId, "TEMPERATURA", null, graus, usuario, null);
        }
    }

    /**
     * Chamado na MESMA transação quando o lote vai para a quarentena ou é reprovado: os equipamentos que ainda estão
     * com ele são esvaziados e vão para LIMPEZA.
     */
    static void liberarDoLote(Connection c, int loteId, String usuario, String motivo) throws SQLException {
        List<Equipamento> lista = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_equipamento WHERE lote_id = ? AND status = 'EM_USO' FOR UPDATE")) {
            ps.setInt(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lista.add(ler(rs));
            }
        }
        for (Equipamento e : lista) {
            esvaziarInterno(c, e, LIMPEZA);
            mov(c, e.id, loteId, "SAIDA", e.volume, null, usuario, motivo);
        }
    }

    // ---------------------------------------------------------------------
    private void mudarSituacao(int id, String[] de, String para, String acao, String usuario, String obs) throws SQLException {
        try (Connection c = conexao()) {
            Equipamento e = travar(c, id);
            boolean ok = false;
            for (String s : de) ok |= s.equals(e.status);
            if (!ok) throw new SQLException(e.codigo + " está " + nomeStatus(e.status) + ": operação não permitida.");
            try (PreparedStatement ps = c.prepareStatement("UPDATE fab_equipamento SET status = ?, desde = ? WHERE id = ?")) {
                ps.setString(1, para);
                ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
                ps.setInt(3, id);
                ps.executeUpdate();
            }
            mov(c, id, null, acao, null, null, usuario, obs);
        }
    }

    private static Object[] loteEmProducao(Connection c, int loteId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT numero, status FROM fab_lote WHERE id = ?")) {
            ps.setInt(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Lote não encontrado.");
                if (!ManufaturaRepository.PRODUCAO.equals(rs.getString(2)))
                    throw new SQLException("O lote " + rs.getString(1) + " não está em produção.");
                return new Object[]{rs.getString(1)};
            }
        }
    }

    private static void checarVolume(Equipamento e, double volume) throws SQLException {
        if (volume <= 0) throw new SQLException("Informe o volume (L).");
        if (volume > e.capacidade) throw new SQLException("Volume " + ManufaturaRepository.fmt(volume) + " L maior que a capacidade de "
                + e.codigo + " (" + ManufaturaRepository.fmt(e.capacidade) + " L).");
    }

    private static void ocupar(Connection c, Equipamento e, int loteId, double volume) throws SQLException {
        long agora = System.currentTimeMillis(), min = duracaoMinutos(c, e.tipo, loteId);
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_equipamento SET status = 'EM_USO', lote_id = ?, volume = ?,"
                + " desde = ?, temperatura = NULL, previsto_fim = ? WHERE id = ?")) {
            ps.setInt(1, loteId);
            ps.setDouble(2, volume);
            ps.setTimestamp(3, new Timestamp(agora));
            if (min > 0) ps.setTimestamp(4, new Timestamp(agora + min * 60000L)); else ps.setNull(4, java.sql.Types.TIMESTAMP);
            ps.setInt(5, e.id);
            ps.executeUpdate();
        }
    }

    /** Tempo médio da etapa conforme a fórmula do lote (0 = sem tempo definido). */
    static long duracaoMinutos(Connection c, String tipo, int loteId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT p.horas_brassagem, p.horas_resfriamento, p.dias_fermentacao,"
                + " p.dias_maturacao FROM fab_lote l JOIN fab_produto p ON p.id = l.produto_id WHERE l.id = ?")) {
            ps.setInt(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return 0;
                switch (tipo == null ? "" : tipo) {
                    case CALDEIRA:
                    case BRASSAGEM: return Math.round(rs.getDouble(1) * 60);
                    case RESFRIAMENTO: return Math.round(rs.getDouble(2) * 60);
                    case FERMENTACAO: return rs.getInt(3) * 1440L;
                    case MATURACAO: return rs.getInt(4) * 1440L;
                    default: return 0;
                }
            }
        }
    }

    /** Próxima etapa da trilha (null = a próxima é o envase / quarentena). */
    public static String proximoTipo(String tipo) {
        switch (tipo == null ? "" : tipo) {
            case CALDEIRA:
            case BRASSAGEM: return RESFRIAMENTO;
            case RESFRIAMENTO: return FERMENTACAO;
            case FERMENTACAO: return MATURACAO;
            default: return null;
        }
    }

    /** Primeiro equipamento ativo e LIVRE do tipo que comporta o volume (null se não houver). */
    public Equipamento primeiroLivre(String tipo, double volume) throws SQLException {
        try (Connection c = conexao()) {
            return primeiroLivre(c, tipo, volume, false);
        }
    }

    private static Equipamento primeiroLivre(Connection c, String tipo, double volume, boolean travar) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_equipamento WHERE ativo = 1 AND status = 'LIVRE'"
                + " AND tipo = ? AND capacidade >= ? ORDER BY ordem, codigo LIMIT 1" + (travar ? " FOR UPDATE" : ""))) {
            ps.setString(1, tipo);
            ps.setDouble(2, volume);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    /** Trilha: passa o lote do equipamento para o primeiro tanque LIVRE da próxima etapa. Devolve o destino. */
    public Equipamento avancar(int origemId, String usuario, String obs) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Equipamento d = avancarInterno(c, travar(c, origemId), usuario, obs);
                c.commit();
                return d;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static Equipamento avancarInterno(Connection c, Equipamento o, String usuario, String obs) throws SQLException {
        if (!o.emUso() || o.loteId == null) throw new SQLException(o.codigo + " não está com nenhum lote.");
        String prox = proximoTipo(o.tipo);
        if (prox == null) throw new SQLException("O lote já está na " + nomeTipo(o.tipo).toLowerCase()
                + ": use \"Fim da produção → Quarentena\" (quadro 6 da trilha).");
        Equipamento d = primeiroLivre(c, prox, o.volume, true);
        if (d == null) throw new SQLException("Nenhum tanque de " + nomeTipo(prox).toLowerCase() + " livre com capacidade para "
                + ManufaturaRepository.fmt(o.volume) + " L.");
        double volume = o.volume;
        esvaziarInterno(c, o, LIMPEZA);
        ocupar(c, d, o.loteId, volume);
        String txt = "De " + o.codigo + " para " + d.codigo + (obs == null || obs.isEmpty() ? "" : " - " + obs);
        mov(c, o.id, o.loteId, "SAIDA", volume, null, usuario, txt);
        mov(c, d.id, o.loteId, "ENTRADA", volume, null, usuario, txt);
        return d;
    }

    /**
     * Avanço automático: todo equipamento com o tempo da etapa vencido passa para o próximo tanque livre.
     * Devolve as mensagens (o que passou e o que ficou esperando tanque).
     */
    public List<String> avancarVencidos(String usuario) throws SQLException {
        List<String> msgs = new ArrayList<>();
        for (Equipamento e : listar(true)) {
            if (!e.pronto() || proximoTipo(e.tipo) == null) continue;
            try (Connection c = conexao()) {
                c.setAutoCommit(false);
                try {
                    Equipamento o = travar(c, e.id);   // outro computador pode ter avançado antes
                    if (!o.pronto()) { c.rollback(); continue; }
                    Equipamento d = avancarInterno(c, o, usuario, "Avanço automático (tempo da etapa concluído)");
                    c.commit();
                    msgs.add("Lote " + e.loteNumero + ": " + e.codigo + " → " + d.codigo + " (" + nomeTipo(d.tipo) + ")");
                } catch (SQLException ex) {
                    c.rollback();
                    msgs.add("Lote " + e.loteNumero + " em " + e.codigo + " esperando: " + ex.getMessage());
                } finally {
                    c.setAutoCommit(true);
                }
            }
        }
        return msgs;
    }

    private static void esvaziarInterno(Connection c, Equipamento e, String novoStatus) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_equipamento SET status = ?, lote_id = NULL, volume = NULL,"
                + " desde = ?, temperatura = NULL, previsto_fim = NULL WHERE id = ?")) {
            ps.setString(1, novoStatus);
            ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
            ps.setInt(3, e.id);
            ps.executeUpdate();
        }
    }

    private static void mov(Connection c, int eq, Integer lote, String acao, Double volume, Double temp, String usuario,
                            String obs) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_equipamento_mov (equipamento_id, lote_id, acao, volume,"
                + " temperatura, usuario, obs) VALUES (?,?,?,?,?,?,?)")) {
            ps.setInt(1, eq);
            if (lote == null) ps.setNull(2, java.sql.Types.INTEGER); else ps.setInt(2, lote);
            ps.setString(3, acao);
            if (volume == null) ps.setNull(4, java.sql.Types.DECIMAL); else ps.setDouble(4, volume);
            if (temp == null) ps.setNull(5, java.sql.Types.DECIMAL); else ps.setDouble(5, temp);
            ps.setString(6, ManufaturaRepository.corta(usuario, 60));
            ps.setString(7, ManufaturaRepository.corta(obs, 200));
            ps.executeUpdate();
        }
    }
}
