package estoque;

import util.Conexao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Localização do produto no armazém e a marcação "equipamento controlado por unidade".
 * Fica na tabela produto_complemento, ligada a produtos pelo 'controle'.
 */
public final class ProdutoComplementoRepository {

    private ProdutoComplementoRepository() {}

    public static class Complemento {
        public String armazem = "";
        public String corredor = "";
        public String prateleira = "";
        public String posicao = "";
        public String obs = "";
        public boolean controlaUnidades = false;

        /** Texto curto: "ARM 1 / C 03 / P 2 / 05" */
        public String resumo() {
            StringBuilder sb = new StringBuilder();
            juntar(sb, "Arm", armazem);
            juntar(sb, "Corr", corredor);
            juntar(sb, "Prat", prateleira);
            juntar(sb, "Pos", posicao);
            return sb.toString();
        }

        private static void juntar(StringBuilder sb, String rotulo, String valor) {
            if (valor == null || valor.trim().isEmpty()) return;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(rotulo).append(' ').append(valor.trim());
        }
    }

    /** Resumo das unidades de um equipamento: [total, disponíveis, com cliente]. */
    public static int[] resumoUnidades(int controle) throws SQLException {
        String sql = "SELECT COUNT(*), " +
                "SUM(CASE WHEN status='DISPONIVEL' THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN status='EM_CLIENTE' THEN 1 ELSE 0 END) " +
                "FROM equipamento_unidade WHERE controle=?";
        try (Connection c = Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return new int[]{rs.getInt(1), rs.getInt(2), rs.getInt(3)};
                }
            }
        }
        return new int[]{0, 0, 0};
    }

    public static Complemento carregar(int controle) throws SQLException {
        Complemento comp = new Complemento();
        try (Connection c = Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM produto_complemento WHERE controle=?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        comp.armazem = nvl(rs.getString("armazem"));
                        comp.corredor = nvl(rs.getString("corredor"));
                        comp.prateleira = nvl(rs.getString("prateleira"));
                        comp.posicao = nvl(rs.getString("posicao"));
                        comp.obs = nvl(rs.getString("obs_local"));
                        comp.controlaUnidades = rs.getInt("controla_unidades") == 1;
                    }
                }
            }
        }
        return comp;
    }

    public static void salvar(int controle, Complemento comp) throws SQLException {
        try (Connection c = Conexao.getConexao()) {
            salvar(c, controle, comp);
        }
    }

    public static void salvar(Connection c, int controle, Complemento comp) throws SQLException {
        TabelasEstoque.garantir(c);
        String sql = "INSERT INTO produto_complemento " +
                "(controle, armazem, corredor, prateleira, posicao, obs_local, controla_unidades) " +
                "VALUES (?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE " +
                "armazem=VALUES(armazem), corredor=VALUES(corredor), prateleira=VALUES(prateleira), " +
                "posicao=VALUES(posicao), obs_local=VALUES(obs_local), controla_unidades=VALUES(controla_unidades)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, controle);
            ps.setString(2, vazioParaNull(comp.armazem));
            ps.setString(3, vazioParaNull(comp.corredor));
            ps.setString(4, vazioParaNull(comp.prateleira));
            ps.setString(5, vazioParaNull(comp.posicao));
            ps.setString(6, vazioParaNull(comp.obs));
            ps.setInt(7, comp.controlaUnidades ? 1 : 0);
            ps.executeUpdate();
        }
    }

    /** Marca o produto como equipamento controlado, sem mexer na localização. */
    public static void marcarControlado(Connection c, int controle) throws SQLException {
        TabelasEstoque.garantir(c);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO produto_complemento (controle, controla_unidades) VALUES (?,1) " +
                        "ON DUPLICATE KEY UPDATE controla_unidades=1")) {
            ps.setInt(1, controle);
            ps.executeUpdate();
        }
    }

    private static String nvl(String s) { return s == null ? "" : s; }

    private static String vazioParaNull(String s) {
        if (s == null) return null;
        s = s.trim().toUpperCase();
        return s.isEmpty() ? null : s;
    }
}
