package estoque;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.*;

/**
 * 1.10.0 - FICHA (KIT) DO EQUIPAMENTO: o que vai junto com a chopeira (engate/quegue, mangueiras, cilindro de CO2,
 * transformador...). O peso do cilindro de CO2 segue a quantidade de chopp do pedido (tabela equipamento_co2).
 * Tambem guarda os codigos lidos na venda (Controle de Anexos, opcional) - tabela venda_anexo.
 */
public class KitEquipamentoRepository {

    public static final String[] TIPOS = {"ITEM", "CONEXAO", "CILINDRO", "BARRIL", "TRANSFORMADOR", "CHOPEIRA"};

    /** Um item da ficha. */
    public static class Item {
        public String tipo = "ITEM";
        public String descricao = "";
        public BigDecimal quantidade = BigDecimal.ONE;
        /** No Controle de Anexos: pede o codigo de barras deste item na venda. */
        public boolean lerCodigo;
        public String obs = "";

        public Item() { }

        public Item(String tipo, String descricao, double qtd, boolean ler) {
            this.tipo = tipo;
            this.descricao = descricao;
            this.quantidade = BigDecimal.valueOf(qtd);
            this.lerCodigo = ler;
        }

        public boolean cilindro() { return "CILINDRO".equals(tipo); }
    }

    /** Faixa do cilindro de CO2: ate X litros -> Y kg. */
    public static class FaixaCo2 {
        public int ateLitros;
        public BigDecimal pesoKg = BigDecimal.ZERO;
        public String obs = "";

        public FaixaCo2() { }

        public FaixaCo2(int ate, double kg) {
            ateLitros = ate;
            pesoKg = BigDecimal.valueOf(kg);
        }
    }

    /** Ficha sugerida para uma chopeira (o usuario ajusta). */
    public static List<Item> modeloChopeira() {
        List<Item> l = new ArrayList<>();
        l.add(new Item("CONEXAO", "ENGATE (QUEGUE) TIPO S", 1, false));
        l.add(new Item("CONEXAO", "MANGUEIRA DE CHOPP", 1, false));
        l.add(new Item("CONEXAO", "MANGUEIRA DE GAS (CO2) COM REGULADOR", 1, false));
        l.add(new Item("CILINDRO", "CILINDRO DE CO2", 1, true));
        l.add(new Item("TRANSFORMADOR", "TRANSFORMADOR / EXTENSAO", 1, true));
        return l;
    }

    /** Faixas sugeridas de CO2 (o usuario ajusta na tela). */
    public static List<FaixaCo2> faixasPadrao() {
        return new ArrayList<>(Arrays.asList(new FaixaCo2(50, 4), new FaixaCo2(100, 6), new FaixaCo2(200, 10), new FaixaCo2(99999, 25)));
    }

    private static Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        TabelasEstoque.garantir(c);
        return c;
    }

    // ------------------------------------------------------------------ ficha

    public List<Item> itens(int controle) throws SQLException {
        try (Connection c = conexao()) { return itens(c, controle); }
    }

    static List<Item> itens(Connection c, int controle) throws SQLException {
        List<Item> l = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT tipo, descricao, quantidade, ler_codigo, obs FROM equipamento_kit WHERE controle=? ORDER BY ordem, id")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Item i = new Item();
                    i.tipo = nv(rs.getString(1)).isEmpty() ? "ITEM" : rs.getString(1).trim();
                    i.descricao = nv(rs.getString(2));
                    i.quantidade = rs.getBigDecimal(3) == null ? BigDecimal.ONE : rs.getBigDecimal(3);
                    i.lerCodigo = rs.getBoolean(4);
                    i.obs = nv(rs.getString(5));
                    l.add(i);
                }
            }
        }
        return l;
    }

    /** Controles que ja tem ficha. */
    public Set<Integer> comFicha() throws SQLException {
        Set<Integer> s = new HashSet<>();
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DISTINCT controle FROM equipamento_kit")) {
            while (rs.next()) s.add(rs.getInt(1));
        }
        return s;
    }

    public void salvar(int controle, List<Item> itens) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM equipamento_kit WHERE controle=?")) {
                    ps.setInt(1, controle);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO equipamento_kit (controle, ordem, tipo, descricao, quantidade, ler_codigo, obs) VALUES (?,?,?,?,?,?,?)")) {
                    int ordem = 0;
                    for (Item i : itens) {
                        if (nv(i.descricao).isEmpty()) continue;
                        ps.setInt(1, controle);
                        ps.setInt(2, ordem++);
                        ps.setString(3, corta(i.tipo, 15));
                        ps.setString(4, corta(i.descricao.trim().toUpperCase(), 120));
                        ps.setBigDecimal(5, i.quantidade == null ? BigDecimal.ONE : i.quantidade);
                        ps.setBoolean(6, i.lerCodigo);
                        ps.setString(7, corta(nv(i.obs), 120));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // ------------------------------------------------------------------ CO2

    public List<FaixaCo2> faixasCo2() throws SQLException {
        try (Connection c = conexao()) { return faixasCo2(c); }
    }

    static List<FaixaCo2> faixasCo2(Connection c) throws SQLException {
        List<FaixaCo2> l = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT ate_litros, peso_kg, obs FROM equipamento_co2 ORDER BY ate_litros")) {
            while (rs.next()) {
                FaixaCo2 f = new FaixaCo2();
                f.ateLitros = rs.getInt(1);
                f.pesoKg = rs.getBigDecimal(2);
                f.obs = nv(rs.getString(3));
                l.add(f);
            }
        }
        return l.isEmpty() ? faixasPadrao() : l;
    }

    public void salvarFaixas(List<FaixaCo2> faixas) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("DELETE FROM equipamento_co2");
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO equipamento_co2 (ate_litros, peso_kg, obs) VALUES (?,?,?)")) {
                    Set<Integer> vistos = new HashSet<>();
                    for (FaixaCo2 f : faixas) {
                        if (f.ateLitros <= 0 || !vistos.add(f.ateLitros)) continue;
                        ps.setInt(1, f.ateLitros);
                        ps.setBigDecimal(2, f.pesoKg == null ? BigDecimal.ZERO : f.pesoKg);
                        ps.setString(3, corta(nv(f.obs), 60));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Peso do cilindro para os litros: primeira faixa com "ate" >= litros (a ultima se passar de todas). null sem litros. */
    public static BigDecimal pesoCo2(List<FaixaCo2> faixas, BigDecimal litros) {
        if (litros == null || litros.signum() <= 0 || faixas == null || faixas.isEmpty()) return null;
        List<FaixaCo2> l = new ArrayList<>(faixas);
        l.sort(Comparator.comparingInt(f -> f.ateLitros));
        for (FaixaCo2 f : l) if (litros.compareTo(BigDecimal.valueOf(f.ateLitros)) <= 0) return f.pesoKg;
        return l.get(l.size() - 1).pesoKg;
    }

    // ------------------------------------------------------------------ texto "Acompanha"

    /**
     * "ACOMPANHA: 1 ENGATE (QUEGUE) TIPO S; 1 MANGUEIRA DE CHOPP; 1 CILINDRO DE CO2 6 kg (p/ 90 L); 1 TRANSFORMADOR".
     * litros = chopp do pedido (null = sem calculo do CO2).
     */
    public static String textoAcompanha(List<Item> itens, List<FaixaCo2> faixas, BigDecimal litros) {
        if (itens == null || itens.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("ACOMPANHA: ");
        boolean primeiro = true;
        for (Item i : itens) {
            if (!primeiro) sb.append("; ");
            primeiro = false;
            sb.append(qtd(i.quantidade)).append(' ').append(i.descricao.trim());
            if (i.cilindro()) {
                BigDecimal kg = pesoCo2(faixas, litros);
                if (kg != null) sb.append(' ').append(qtd(kg)).append(" kg (p/ ").append(qtd(litros)).append(" L)");
            }
            if (!nv(i.obs).isEmpty()) sb.append(" (").append(i.obs.trim()).append(')');
        }
        return sb.toString();
    }

    /** Texto da ficha de um equipamento para os litros do pedido ("" sem ficha). */
    public static String textoAcompanha(Connection c, int controle, BigDecimal litros) {
        try {
            List<Item> l = itens(c, controle);
            return l.isEmpty() ? "" : textoAcompanha(l, faixasCo2(c), litros);
        } catch (SQLException e) {
            return "";
        }
    }

    /** Litros de chopp de uma venda gravada (pelos Tipos dos produtos: barril 50 L = 50; litro = 1). */
    public static BigDecimal litrosDaVenda(Connection c, long vendaId) {
        BigDecimal total = BigDecimal.ZERO;
        try {
            Map<Integer, relatoriovendas.MapaTiposRepository.TipoProduto> tipos = relatoriovendas.VendasPorTipoRepository.tiposDosProdutos(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT CAST(i.codigo_produto AS UNSIGNED), i.quantidade, p.descricao, p.unidade FROM itens_venda i "
                            + "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) WHERE i.venda_id = ?")) {
                ps.setLong(1, vendaId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal q = rs.getBigDecimal(2);
                        if (q == null) continue;
                        total = total.add(relatoriovendas.VendasPorTipoRepository.litrosChopp(rs.getInt(1), nv(rs.getString(3)),
                                nv(rs.getString(4)), q, tipos));
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[Kit] litros da venda " + vendaId + ": " + e.getMessage());
        }
        return total;
    }

    // ------------------------------------------------------------------ anexos (codigos lidos)

    /** Codigo lido na venda. */
    public static class Anexo {
        public long vendaId;
        public String tipo = "", codigo = "", descricao = "", clienteId = "", clienteNome = "", usuario = "";
        public Integer unidadeId;
        public Timestamp data;
    }

    public static boolean anexosAtivo() {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT valor FROM equipamento_config WHERE chave='anexos_ativo'")) {
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && "1".equals(nv(rs.getString(1))); }
        } catch (SQLException e) {
            return false;
        }
    }

    public static void definirAnexosAtivo(boolean ativo) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "REPLACE INTO equipamento_config (chave, valor) VALUES ('anexos_ativo', ?)")) {
            ps.setString(1, ativo ? "1" : "0");
            ps.executeUpdate();
        }
    }

    public void gravarAnexos(List<Anexo> anexos) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO venda_anexo (venda_id, tipo, codigo, unidade_id, descricao, cliente_id, cliente_nome, data, usuario) "
                        + "VALUES (?,?,?,?,?,?,?,NOW(),?)")) {
            for (Anexo a : anexos) {
                ps.setLong(1, a.vendaId);
                ps.setString(2, corta(a.tipo, 15));
                ps.setString(3, corta(a.codigo.trim().toUpperCase(), 40));
                if (a.unidadeId == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, a.unidadeId);
                ps.setString(5, corta(a.descricao, 150));
                ps.setString(6, corta(a.clienteId, 20));
                ps.setString(7, corta(a.clienteNome, 100));
                ps.setString(8, corta(a.usuario, 30));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Historico: filtro em venda, codigo, cliente ou descricao (vazio = ultimos 500). */
    public List<Anexo> anexos(String filtro) throws SQLException {
        String f = nv(filtro);
        String sql = "SELECT venda_id, tipo, codigo, unidade_id, descricao, cliente_id, cliente_nome, data, usuario FROM venda_anexo "
                + (f.isEmpty() ? "" : "WHERE CAST(venda_id AS CHAR) = ? OR codigo LIKE ? OR cliente_nome LIKE ? OR descricao LIKE ? ")
                + "ORDER BY data DESC, id LIMIT 500";
        List<Anexo> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (!f.isEmpty()) {
                ps.setString(1, f.replaceAll("[^0-9]", ""));
                for (int i = 2; i <= 4; i++) ps.setString(i, "%" + f + "%");
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Anexo a = new Anexo();
                    a.vendaId = rs.getLong(1);
                    a.tipo = nv(rs.getString(2));
                    a.codigo = nv(rs.getString(3));
                    int u = rs.getInt(4);
                    a.unidadeId = rs.wasNull() ? null : u;
                    a.descricao = nv(rs.getString(5));
                    a.clienteId = nv(rs.getString(6));
                    a.clienteNome = nv(rs.getString(7));
                    a.data = util.DataBanco.ler(rs, 8);
                    a.usuario = nv(rs.getString(9));
                    l.add(a);
                }
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ util

    public static String qtd(BigDecimal v) {
        if (v == null) return "";
        BigDecimal s = v.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return (s.scale() < 0 ? s.setScale(0) : s).toPlainString().replace('.', ',');
    }

    static String nv(String s) { return s == null ? "" : s.trim(); }

    static String corta(String s, int n) {
        String t = s == null ? "" : s;
        return t.length() <= n ? t : t.substring(0, n);
    }
}
