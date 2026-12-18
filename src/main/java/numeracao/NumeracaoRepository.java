package numeracao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ============================================================================
 *  MODULO SEQUENCIA DE NOTAS (NF-e modelo 55 / NFC-e modelo 65) - banco
 * ============================================================================
 *  Tabela controlada: controle_numeracao (MODELO, SERIE, ULTIMO_NUMERO).
 *  E dela que a NFC-e do caixa, a NF-e do caixa e o Modulo Faturamento tiram o
 *  proximo numero (ULTIMO_NUMERO + 1), com trava para varios caixas.
 *
 *  Regras de seguranca ao alterar:
 *   - so modelos 55 (NF-e) e 65 (NFC-e);
 *   - o ULTIMO_NUMERO pode VOLTAR (ex.: reaproveitar numeros livres 694-697
 *     depois de 698/699 ja gravados): na emissao os numeros ja gravados na
 *     nfce_notas sao PULADOS automaticamente, nunca ha numero repetido;
 *   - pular numeros e permitido, mas a tela avisa: os numeros pulados precisam
 *     ser INUTILIZADOS na SEFAZ;
 *   - a gravacao confere que ninguem alterou/emitiu no meio tempo (valor esperado);
 *   - toda alteracao grava auditoria em numeracao_alteracao com os 2 administradores.
 * ============================================================================
 */
public class NumeracaoRepository {

    public static final int MAXIMO = 999_999_999;

    private static volatile boolean estruturaOk = false;

    // =====================================================================
    // MODELO
    // =====================================================================
    public static class Sequencia {
        public String modelo;
        public int serie;
        public int ultimoNumero;
        /** Maior numero ja reservado/usado na nfce_notas (qualquer situacao). */
        public int maiorUsado;
        /** Maior numero AUTORIZADO pela SEFAZ. */
        public int maiorAutorizado;
        /** Notas PENDENTE / SEM_RESPOSTA / VERIFICAR (em transmissao ou a conferir). */
        public int emAberto;
        /** Numeros REJEITADOS que serao reaproveitados antes de usar o proximo. */
        public int rejeitadosParaReaproveitar;
        public int menorRejeitado;
        /** Serie configurada no emitente.properties deste caixa (em uso). */
        public boolean emUso;
        /** Numeros ja gravados na nfce_notas desta serie (numero -> STATUS). */
        public final java.util.TreeMap<Integer, String> notas = new java.util.TreeMap<>();

        public String documento() { return nomeDocumento(modelo); }

        public int proximoNumero() { return proximoApos(ultimoNumero); }

        /**
         * Proxima nota que o sistema vai usar se o ULTIMO_NUMERO for 'ultimo'
         * (mesma regra do fiscal.NfceRepository.reservarNumero):
         *  1) o menor numero REJEITADO ate 'ultimo' (reaproveitado);
         *  2) senao ultimo + 1, PULANDO os numeros ja gravados na nfce_notas
         *     (um REJEITADO encontrado no caminho e reaproveitado).
         */
        public int proximoApos(int ultimo) {
            for (java.util.Map.Entry<Integer, String> e : notas.headMap(ultimo, true).entrySet()) {
                if (rejeitada(e.getValue())) return e.getKey();
            }
            int n = ultimo + 1;
            while (notas.containsKey(n) && !rejeitada(notas.get(n))) n++;
            return n;
        }

        /** Numeros ja usados (nao rejeitados) acima de 'ultimo' e ate 'ate': serao pulados automaticamente. */
        public List<Integer> usadosEntre(int ultimo, int ate) {
            List<Integer> l = new ArrayList<>();
            if (ate <= ultimo) return l;
            for (java.util.Map.Entry<Integer, String> e : notas.subMap(ultimo, false, ate, true).entrySet()) {
                if (!rejeitada(e.getValue())) l.add(e.getKey());
            }
            return l;
        }

        /** Numeros LIVRES (nunca gravados) acima de 'ultimo' e ate 'ate'. */
        public List<Integer> livresEntre(int ultimo, int ate) {
            List<Integer> l = new ArrayList<>();
            for (int n = ultimo + 1; n <= ate; n++) if (!notas.containsKey(n)) l.add(n);
            return l;
        }

        /** Menor valor aceito para o ULTIMO_NUMERO. */
        public int minimoPermitido() { return 0; }
    }

    static boolean rejeitada(String status) {
        return "REJEITADA".equalsIgnoreCase(nv(status).trim());
    }

    /** "694 a 697" / "698, 699" / "698, 699, 701 ..." (lista curta para mensagens). */
    static String faixa(List<Integer> nums) {
        if (nums.isEmpty()) return "";
        boolean continua = nums.get(nums.size() - 1) - nums.get(0) == nums.size() - 1;
        if (continua) return nums.size() == 1 ? String.valueOf(nums.get(0)) : nums.get(0) + " a " + nums.get(nums.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nums.size() && i < 15; i++) sb.append(i == 0 ? "" : ", ").append(nums.get(i));
        if (nums.size() > 15) sb.append(" ... (").append(nums.size()).append(" números)");
        return sb.toString();
    }

    public static class Alteracao {
        public long id;
        public Timestamp data;
        public String tipo = "";
        public String modelo = "";
        public int serie;
        public Integer numeroAnterior;
        public int numeroNovo;
        public String motivo = "";
        public String admin1 = "";
        public String admin2 = "";
        public String usuario = "";
        public String ip = "";

        public String documento() { return nomeDocumento(modelo); }
    }

    public static String nomeDocumento(String modelo) {
        return "55".equals(modelo) ? "NF-e" : "65".equals(modelo) ? "NFC-e" : "Modelo " + modelo;
    }

    // =====================================================================
    // CONEXAO / ESTRUTURA
    // =====================================================================
    Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        garantirEstrutura(c);
        return c;
    }

    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            // mesma estrutura criada pela NFC-e (fiscal.NfceRepository)
            st.executeUpdate("CREATE TABLE IF NOT EXISTS controle_numeracao ("
                    + " MODELO CHAR(2) NOT NULL, SERIE INT NOT NULL, ULTIMO_NUMERO INT NOT NULL,"
                    + " PRIMARY KEY (MODELO, SERIE))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS numeracao_alteracao ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " data_alteracao DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " tipo VARCHAR(12) NOT NULL,"                 // ALTERACAO | INCLUSAO
                    + " modelo CHAR(2) NOT NULL, serie INT NOT NULL,"
                    + " numero_anterior INT NULL, numero_novo INT NOT NULL,"
                    + " motivo VARCHAR(500) NOT NULL,"
                    + " admin_autorizador_1 VARCHAR(60) NOT NULL, admin_autorizador_2 VARCHAR(60) NOT NULL,"
                    + " usuario VARCHAR(60) NULL, ip_terminal VARCHAR(45) NULL,"
                    + " KEY idx_num_alt_data (data_alteracao), KEY idx_num_alt_serie (modelo, serie))");
        }
        estruturaOk = true;
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================
    public List<Sequencia> listar() throws Exception {
        List<Sequencia> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT MODELO, SERIE, ULTIMO_NUMERO FROM controle_numeracao ORDER BY MODELO DESC, SERIE");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Sequencia s = new Sequencia();
                    s.modelo = nv(rs.getString(1)).trim();
                    s.serie = rs.getInt(2);
                    s.ultimoNumero = rs.getInt(3);
                    lista.add(s);
                }
            }
            for (Sequencia s : lista) completar(c, s);
        }
        return lista;
    }

    public Sequencia buscar(String modelo, int serie) throws Exception {
        try (Connection c = conexao()) {
            return buscar(c, modelo, serie, false);
        }
    }

    private Sequencia buscar(Connection c, String modelo, int serie, boolean travar) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT ULTIMO_NUMERO FROM controle_numeracao WHERE MODELO=? AND SERIE=?" + (travar ? " FOR UPDATE" : ""))) {
            ps.setString(1, modelo);
            ps.setInt(2, serie);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Sequencia s = new Sequencia();
                s.modelo = modelo;
                s.serie = serie;
                s.ultimoNumero = rs.getInt(1);
                completar(c, s);
                return s;
            }
        }
    }

    /** Dados da nfce_notas (usados na validacao e mostrados na tela). */
    private void completar(Connection c, Sequencia s) {
        s.notas.clear();
        s.maiorUsado = s.maiorAutorizado = s.emAberto = s.rejeitadosParaReaproveitar = s.menorRejeitado = 0;
        if (tabelaExiste(c, "nfce_notas")) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT NUMERO, STATUS FROM nfce_notas WHERE MODELO=? AND SERIE=?")) {
                ps.setString(1, s.modelo);
                ps.setInt(2, s.serie);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int num = rs.getInt(1);
                        String st = upper(rs.getString(2)).trim();
                        s.notas.put(num, st);
                        s.maiorUsado = Math.max(s.maiorUsado, num);
                        if ("AUTORIZADA".equals(st)) s.maiorAutorizado = Math.max(s.maiorAutorizado, num);
                        if ("PENDENTE".equals(st) || "SEM_RESPOSTA".equals(st) || "VERIFICAR".equals(st)) s.emAberto++;
                        if ("REJEITADA".equals(st)) s.rejeitadosParaReaproveitar++;
                    }
                }
            } catch (Exception e) {
                System.err.println("[Numeracao] nfce_notas: " + e.getMessage());
            }
            for (java.util.Map.Entry<Integer, String> e : s.notas.headMap(s.ultimoNumero, true).entrySet()) {
                if (rejeitada(e.getValue())) { s.menorRejeitado = e.getKey(); break; }
            }
        }
        try {
            fiscal.ConfigFiscal.carregar();
            s.emUso = ("65".equals(s.modelo) && s.serie == fiscal.ConfigFiscal.SERIE)
                    || ("55".equals(s.modelo) && s.serie == fiscal.ConfigFiscal.SERIE_NFE);
        } catch (Throwable ignored) {
            s.emUso = false;
        }
    }

    public List<Alteracao> historico(int limite) throws Exception {
        List<Alteracao> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT * FROM numeracao_alteracao ORDER BY data_alteracao DESC, id DESC LIMIT ?")) {
            ps.setInt(1, limite);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Alteracao a = new Alteracao();
                    a.id = rs.getLong("id");
                    a.data = util.DataBanco.ler(rs, "data_alteracao");
                    a.tipo = nv(rs.getString("tipo"));
                    a.modelo = nv(rs.getString("modelo")).trim();
                    a.serie = rs.getInt("serie");
                    int ant = rs.getInt("numero_anterior");
                    a.numeroAnterior = rs.wasNull() ? null : ant;
                    a.numeroNovo = rs.getInt("numero_novo");
                    a.motivo = nv(rs.getString("motivo"));
                    a.admin1 = nv(rs.getString("admin_autorizador_1"));
                    a.admin2 = nv(rs.getString("admin_autorizador_2"));
                    a.usuario = nv(rs.getString("usuario"));
                    a.ip = nv(rs.getString("ip_terminal"));
                    lista.add(a);
                }
            }
        }
        return lista;
    }

    // =====================================================================
    // VALIDACAO (a mesma regra e usada pela tela e na gravacao)
    // =====================================================================
    /** Erro que impede a alteracao, ou null se o novo numero e aceito. */
    public static String validar(Sequencia s, int novoUltimo) {
        if (novoUltimo < 0) return "O número não pode ser negativo.";
        if (novoUltimo > MAXIMO) return "O número máximo permitido é " + MAXIMO + ".";
        // Voltar a sequencia e permitido: os numeros ja usados acima dele sao PULADOS
        // automaticamente na emissao (fiscal.NfceRepository.reservarNumero), entao nunca
        // ha nota com numero repetido.
        return null;
    }

    /** Avisos (nao impedem): numeros pulados, volta da sequencia, notas em aberto, rejeitadas. */
    public static List<String> avisos(Sequencia s, int novoUltimo) {
        List<String> av = new ArrayList<>();
        int base = Math.max(s.maiorUsado, s.ultimoNumero);
        if (novoUltimo > base) {
            int pulo = novoUltimo - base;
            av.add("Serão PULADOS " + pulo + " número(s) (" + (base + 1)
                    + (pulo > 1 ? " a " + novoUltimo : "") + "). Eles precisam ser INUTILIZADOS na SEFAZ.");
        }
        if (novoUltimo < base) {
            List<Integer> livres = s.livresEntre(novoUltimo, base);
            List<Integer> usados = s.usadosEntre(novoUltimo, base);
            StringBuilder sb = new StringBuilder("A sequência vai VOLTAR para " + novoUltimo + ".");
            if (!livres.isEmpty()) sb.append(" Números livres que serão usados: ").append(faixa(livres)).append(".");
            if (!usados.isEmpty()) sb.append(" Já usados que serão PULADOS automaticamente: ").append(faixa(usados))
                    .append(" (depois deles segue em ").append(s.proximoApos(base)).append(").");
            av.add(sb.toString());
            if (!livres.isEmpty()) {
                av.add("Confirme que os números " + faixa(livres) + " NÃO foram inutilizados nem emitidos na SEFAZ "
                        + "(nem por outro sistema). Número inutilizado não pode mais ser usado: a SEFAZ rejeita a nota.");
            }
        }
        if (s.emAberto > 0) {
            av.add("Existem " + s.emAberto + " nota(s) PENDENTE / SEM RESPOSTA / VERIFICAR nesta série. "
                    + "Confira no portal da SEFAZ (consulta pela chave) antes de mudar a sequência.");
        }
        int rejAte = 0;
        for (java.util.Map.Entry<Integer, String> e : s.notas.headMap(novoUltimo, true).entrySet()) {
            if (rejeitada(e.getValue())) { rejAte = e.getKey(); break; }
        }
        if (rejAte > 0) {
            av.add("Existe número REJEITADO (menor: " + rejAte + "). O sistema usa primeiro esse número antes de seguir a sequência.");
        }
        return av;
    }

    // =====================================================================
    // GRAVACAO
    // =====================================================================
    /**
     * Altera o ULTIMO_NUMERO. 'esperado' e o valor que a tela mostrou: se mudou (outro caixa
     * emitiu nota no meio tempo), nada e gravado e o usuario confere de novo.
     */
    public void alterar(String modelo, int serie, int esperado, int novoUltimo, String motivo,
                        String admin1, String admin2, String usuario, String ip) throws Exception {
        conferirAutorizacao(motivo, admin1, admin2);
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Sequencia s = buscar(c, modelo, serie, true);
                if (s == null) throw new Exception(nomeDocumento(modelo) + " série " + serie + " não está cadastrada.");
                if (s.ultimoNumero != esperado) {
                    throw new Exception("A sequência mudou enquanto a tela estava aberta (de " + esperado + " para "
                            + s.ultimoNumero + ": uma nota foi emitida). Nada foi alterado. Confira e tente de novo.");
                }
                String erro = validar(s, novoUltimo);
                if (erro != null) throw new Exception(erro);
                if (novoUltimo == s.ultimoNumero) throw new Exception("O número informado é igual ao atual.");
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE controle_numeracao SET ULTIMO_NUMERO=? WHERE MODELO=? AND SERIE=? AND ULTIMO_NUMERO=?")) {
                    ps.setInt(1, novoUltimo);
                    ps.setString(2, modelo);
                    ps.setInt(3, serie);
                    ps.setInt(4, esperado);
                    if (ps.executeUpdate() != 1) throw new Exception("A sequência foi alterada por outro usuário. Tente de novo.");
                }
                auditar(c, "ALTERACAO", modelo, serie, s.ultimoNumero, novoUltimo, motivo, admin1, admin2, usuario, ip);
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
    }

    /** Cadastra uma nova serie (modelo 55 ou 65) com o ultimo numero ja emitido. */
    public void incluir(String modelo, int serie, int ultimo, String motivo,
                        String admin1, String admin2, String usuario, String ip) throws Exception {
        if (!"55".equals(modelo) && !"65".equals(modelo)) throw new Exception("Modelo inválido. Use 55 (NF-e) ou 65 (NFC-e).");
        if (serie < 0 || serie > 999) throw new Exception("Série inválida (0 a 999).");
        conferirAutorizacao(motivo, admin1, admin2);
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (buscar(c, modelo, serie, true) != null) {
                    throw new Exception(nomeDocumento(modelo) + " série " + serie + " já está cadastrada. Use \"Alterar sequência\".");
                }
                Sequencia s = new Sequencia();
                s.modelo = modelo;
                s.serie = serie;
                completar(c, s);
                String erro = validar(s, ultimo);
                if (erro != null) throw new Exception(erro);
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO controle_numeracao (MODELO, SERIE, ULTIMO_NUMERO) VALUES (?, ?, ?)")) {
                    ps.setString(1, modelo);
                    ps.setInt(2, serie);
                    ps.setInt(3, ultimo);
                    ps.executeUpdate();
                }
                auditar(c, "INCLUSAO", modelo, serie, null, ultimo, motivo, admin1, admin2, usuario, ip);
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
    }

    private void auditar(Connection c, String tipo, String modelo, int serie, Integer anterior, int novo, String motivo,
                         String admin1, String admin2, String usuario, String ip) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO numeracao_alteracao (data_alteracao, tipo, modelo, serie, numero_anterior, numero_novo, motivo, "
                        + "admin_autorizador_1, admin_autorizador_2, usuario, ip_terminal) VALUES (NOW(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, tipo);
            ps.setString(2, modelo);
            ps.setInt(3, serie);
            if (anterior == null) ps.setNull(4, java.sql.Types.INTEGER); else ps.setInt(4, anterior);
            ps.setInt(5, novo);
            ps.setString(6, corta(motivo.trim(), 500));
            ps.setString(7, corta(admin1, 60));
            ps.setString(8, corta(admin2, 60));
            ps.setString(9, corta(usuario, 60));
            ps.setString(10, corta(ip, 45));
            ps.executeUpdate();
        }
    }

    private static void conferirAutorizacao(String motivo, String admin1, String admin2) throws Exception {
        if (motivo == null || motivo.trim().length() < 10) throw new Exception("Informe o motivo (mínimo 10 caracteres).");
        if (admin1 == null || admin2 == null || admin1.trim().isEmpty() || admin2.trim().isEmpty())
            throw new Exception("A alteração exige a senha de dois administradores.");
        if (admin1.trim().equalsIgnoreCase(admin2.trim()))
            throw new Exception("Os dois administradores precisam ser DIFERENTES.");
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private static boolean tabelaExiste(Connection c, String tabela) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static String upper(String s) { return nv(s).toUpperCase(Locale.ROOT); }
}
