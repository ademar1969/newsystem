package estoque;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * ============================================================================
 *  PRODUTO ORIGEM (fracionamento) - 1.27.0
 * ----------------------------------------------------------------------------
 *  Regra: o produto VENDIDO (ex.: CHOPP KREMER BARRIL 50L) tira o estoque de um
 *  produto ORIGEM (ex.: 100294 CHOPP KREMER PILSEN, controlado em litros).
 *  Fator = quanto da origem vai em 1 unidade vendida (barril 50L -> 50).
 *
 *  Na venda (PDV, App de Vendas, orcamento convertido), ANTES da baixa normal, o
 *  sistema TRANSFERE da origem para o produto vendido o que falta para ele nao
 *  ficar negativo:
 *     origem  - (falta x fator)   Kardex FRACION_SAIDA
 *     vendido + falta             Kardex FRACION_ENTRADA
 *  e depois a venda baixa o vendido normalmente (VENDA_PDV / VENDA_ORCAMENTO).
 *  Ex.: origem 1645 L, vende 2 barris de 10 L (fator 10) com o barril em 0:
 *       origem 1645 -> 1625, barril 0 -> 2 -> 0.
 *  Item devolvido / venda cancelada volta para o produto vendido; a proxima venda
 *  usa esse saldo antes de tirar da origem de novo.
 *
 *  Tabela de regras: produto_origem (controle do vendido, controle da origem, fator).
 * ============================================================================
 */
public final class ProdutoOrigem {

    public static final class Regra {
        public int controle, origem;
        public double fator;
        public String descricao = "", codigo = "", unidade = "";
        public String origemDescricao = "", origemCodigo = "", origemUnidade = "";
        public double saldo, origemSaldo;
        public String usuario = "", atualizado = "";
    }

    private static volatile boolean estruturaOk = false;
    private static volatile long falhouEm = 0;

    private ProdutoOrigem() { }

    /** Cria a tabela (conexao propria: CREATE TABLE faz commit no MySQL). */
    public static synchronized boolean garantir() {
        if (estruturaOk) return true;
        if (falhouEm > 0 && System.currentTimeMillis() - falhouEm < 60_000) return false;
        try (Connection c = util.Conexao.getConexao(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS produto_origem ("
                    + " controle INT NOT NULL PRIMARY KEY,"          // produto vendido
                    + " origem_controle INT NOT NULL,"               // produto que tem o estoque
                    + " fator DECIMAL(15,4) NOT NULL,"               // quantidade da origem por unidade vendida
                    + " usuario VARCHAR(60) NULL,"
                    + " atualizado DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " KEY idx_po_origem (origem_controle))");
            estruturaOk = true;
            return true;
        } catch (Exception e) {
            falhouEm = System.currentTimeMillis();
            System.err.println("[ProdutoOrigem] Tabela produto_origem nao criada: " + e.getMessage());
            return false;
        }
    }

    // =====================================================================
    // VENDA: chamar ANTES de baixar o estoque do produto vendido (mesma conexao)
    // =====================================================================
    /**
     * Se o produto tem regra de origem, transfere da origem o que falta para a venda.
     * Nunca lanca erro (a venda nao para por causa da regra).
     */
    public static void abastecer(Connection c, int controle, double qtdVendida, Kardex.Info info) {
        if (qtdVendida <= 0 || controle <= 0) return;
        try {
            if (!garantir()) return;
            double[] r = regra(c, controle);
            if (r == null) return;
            double saldo = Kardex.saldoAtual(c, controle);
            double falta = arred(qtdVendida - Math.max(0, saldo));
            if (falta <= 0) return;
            // tudo ou nada: se falhar no meio, desfaz so a transferencia (a venda segue)
            boolean auto = c.getAutoCommit();
            java.sql.Savepoint sp = null;
            if (auto) c.setAutoCommit(false); else sp = c.setSavepoint();
            try {
                transferir(c, controle, (int) r[0], falta, r[1], info);
                if (auto) c.commit();
            } catch (Throwable t) {
                try { if (auto) c.rollback(); else c.rollback(sp); } catch (Exception ignored) { }
                throw t;
            } finally {
                if (auto) try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        } catch (Throwable t) {
            System.err.println("[ProdutoOrigem] Fracionamento nao feito (produto " + controle + "): " + t.getMessage());
        }
    }

    /** PDV: o estoque e baixado por "codigo_produto = ? OR controle = ?". */
    public static void abastecerPorCodigo(Connection c, long codigo, double qtdVendida, Kardex.Info info) {
        if (qtdVendida <= 0) return;
        try {
            if (!garantir()) return;
            List<Integer> ids = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT p.controle FROM produtos p JOIN produto_origem o ON o.controle = p.controle "
                    + "WHERE p.codigo_produto = ? OR p.controle = ?")) {
                ps.setLong(1, codigo);
                ps.setLong(2, codigo);
                try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getInt(1)); }
            }
            for (int id : ids) abastecer(c, id, qtdVendida, info);
        } catch (Throwable t) {
            System.err.println("[ProdutoOrigem] Fracionamento nao feito (codigo " + codigo + "): " + t.getMessage());
        }
    }

    /**
     * Transferencia (automatica ou pela tela): origem - qtd x fator, vendido + qtd, com Kardex dos dois lados.
     * Lanca erro (quem chama decide).
     */
    public static void transferir(Connection c, int controle, int origem, double qtd, double fator, Kardex.Info info) throws SQLException {
        double qtdOrigem = arred(qtd * fator);
        somar(c, origem, -qtdOrigem);
        somar(c, controle, qtd);
        String[] vend = codDesc(c, controle), orig = codDesc(c, origem);
        String motivo = "Fracionamento: " + fmt(qtd) + " x " + fmt(fator) + " = " + fmt(qtdOrigem) + " " + orig[2]
                + " de " + orig[0] + " " + orig[1] + " para " + vend[0] + " " + vend[1];
        Kardex.Info base = info == null ? Kardex.info() : info;
        if (base.motivo != null && !base.motivo.trim().isEmpty()) motivo = base.motivo.trim() + " - " + motivo;
        Kardex.registrar(c, origem, -qtdOrigem, Kardex.FRACIONAMENTO_SAIDA, copia(base).motivo(motivo));
        Kardex.registrar(c, controle, qtd, Kardex.FRACIONAMENTO_ENTRADA, copia(base).motivo(motivo));
    }

    // =====================================================================
    // CADASTRO DA REGRA
    // =====================================================================
    /** [origem_controle, fator] ou null. */
    public static double[] regra(Connection c, int controle) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT origem_controle, fator FROM produto_origem WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) <= 0 || rs.getDouble(2) <= 0) return null;
                return new double[]{rs.getInt(1), rs.getDouble(2)};
            }
        }
    }

    public static Regra carregar(int controle) throws SQLException {
        for (Regra r : listar(controle)) return r;
        return null;
    }

    /** Todas as regras (controle = 0) ou a de um produto. */
    public static List<Regra> listar(int controle) throws SQLException {
        List<Regra> l = new ArrayList<>();
        if (!garantir()) return l;
        try (Connection c = util.Conexao.getConexao()) {
            String col = Kardex.colunaSaldo(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT r.controle, r.origem_controle, r.fator, r.usuario, "
                    + "DATE_FORMAT(r.atualizado,'%d/%m/%Y %H:%i'), p.codigo_produto, p.descricao, p.unidade, COALESCE(p." + col + ",0), "
                    + "o.codigo_produto, o.descricao, o.unidade, COALESCE(o." + col + ",0) "
                    + "FROM produto_origem r LEFT JOIN produtos p ON p.controle = r.controle LEFT JOIN produtos o ON o.controle = r.origem_controle "
                    + (controle > 0 ? "WHERE r.controle = ? " : "") + "ORDER BY o.descricao, p.descricao")) {
                if (controle > 0) ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Regra r = new Regra();
                        r.controle = rs.getInt(1); r.origem = rs.getInt(2); r.fator = rs.getDouble(3);
                        r.usuario = nvl(rs.getString(4)); r.atualizado = nvl(rs.getString(5));
                        r.codigo = nvl(rs.getString(6)); r.descricao = nvl(rs.getString(7)).trim(); r.unidade = nvl(rs.getString(8));
                        r.saldo = rs.getDouble(9);
                        r.origemCodigo = nvl(rs.getString(10)); r.origemDescricao = nvl(rs.getString(11)).trim();
                        r.origemUnidade = nvl(rs.getString(12)); r.origemSaldo = rs.getDouble(13);
                        l.add(r);
                    }
                }
            }
        }
        return l;
    }

    public static void salvar(int controle, int origem, double fator, String usuario) throws SQLException {
        if (controle <= 0 || origem <= 0) throw new IllegalArgumentException("Informe o produto e a origem.");
        if (controle == origem) throw new IllegalArgumentException("A origem tem que ser outro produto.");
        if (!(fator > 0) || fator > 1_000_000) throw new IllegalArgumentException("Informe quanto da origem vai em 1 unidade (ex.: 50).");
        if (!garantir()) throw new SQLException("Tabela produto_origem indisponivel.");
        try (Connection c = util.Conexao.getConexao()) {
            if (regra(c, origem) != null)
                throw new IllegalArgumentException("O produto origem tambem tira estoque de outro produto. Escolha o produto que tem o estoque de verdade.");
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM produto_origem WHERE origem_controle = ?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0)
                        throw new IllegalArgumentException("Este produto ja e origem de outros produtos: ele nao pode tirar estoque de outro.");
                }
            }
            try {
                if (ProdutoComplementoRepository.carregar(controle).controlaUnidades)
                    throw new IllegalArgumentException("Produto controlado por unidade (equipamento) nao usa produto origem.");
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception ignored) { }
            existe(c, controle);
            existe(c, origem);
            try (PreparedStatement ps = c.prepareStatement("REPLACE INTO produto_origem (controle, origem_controle, fator, usuario, atualizado) "
                    + "VALUES (?, ?, ?, ?, NOW())")) {
                ps.setInt(1, controle);
                ps.setInt(2, origem);
                ps.setDouble(3, fator);
                ps.setString(4, usuario == null ? null : usuario.length() > 60 ? usuario.substring(0, 60) : usuario);
                ps.executeUpdate();
            }
        }
    }

    public static void remover(int controle) throws SQLException {
        if (!garantir()) return;
        try (Connection c = util.Conexao.getConexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM produto_origem WHERE controle = ?")) {
            ps.setInt(1, controle);
            ps.executeUpdate();
        }
    }

    /** Transferencia pela tela (ex.: barris enchidos antes, ou acertar um saldo negativo). */
    public static void transferirManual(int controle, double qtd, String usuario, String motivo) throws SQLException {
        if (!(qtd > 0)) throw new IllegalArgumentException("Informe a quantidade a transferir.");
        try (Connection c = util.Conexao.getConexao()) {
            double[] r = regra(c, controle);
            if (r == null) throw new IllegalArgumentException("Este produto nao tem produto origem.");
            c.setAutoCommit(false);
            try {
                transferir(c, controle, (int) r[0], qtd, r[1], Kardex.info().doc("TRANSFERENCIA MANUAL").usuario(usuario)
                        .origem("EST - Produto origem").motivo(motivo));
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private static void somar(Connection c, int controle, double delta) throws SQLException {
        Set<String> cols = TabelasEstoque.colunasEstoque(c);
        StringBuilder set = new StringBuilder();
        for (String col : cols) {
            if (set.length() > 0) set.append(", ");
            set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
            int i = 1;
            for (int k = 0; k < cols.size(); k++) ps.setDouble(i++, delta);
            ps.setInt(i, controle);
            if (ps.executeUpdate() == 0) throw new SQLException("Produto " + controle + " nao encontrado.");
        }
    }

    private static void existe(Connection c, int controle) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Produto " + controle + " nao encontrado.");
            }
        }
    }

    /** {codigo, descricao, unidade} */
    private static String[] codDesc(Connection c, int controle) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT codigo_produto, descricao, unidade FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new String[]{nvl(rs.getString(1)), nvl(rs.getString(2)).trim(), nvl(rs.getString(3)).trim()};
            }
        }
        return new String[]{String.valueOf(controle), "", ""};
    }

    private static Kardex.Info copia(Kardex.Info i) {
        Kardex.Info n = Kardex.info().doc(i.documento).pessoa(i.fornecedorCliente).usuario(i.usuario).autorizado(i.autorizadoPor)
                .origem(i.origem);
        n.ip = i.ip;
        return n;
    }

    public static String fmt(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(arred(v)).replace('.', ',');
    }

    private static double arred(double v) { return Math.round(v * 1000.0) / 1000.0; }

    private static String nvl(String s) { return s == null ? "" : s; }
}
