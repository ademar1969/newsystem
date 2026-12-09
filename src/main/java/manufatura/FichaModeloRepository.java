package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.34.0 - MODELOS DE FICHA DE CUSTO: cada fórmula pode usar a sua ficha (ex.: "FICHA PILSEN SAAZ", "FICHA LAGER"),
 * com os próprios valores de hora homem, kWh, aluguel, despesas fixas, produção mensal para o rateio, margem e base
 * do preço dos insumos. Fórmula sem ficha usa os Custos Indiretos (padrão). Ficha inativa: a fórmula volta ao padrão.
 */
public class FichaModeloRepository {

    public static class Modelo {
        public int id;
        public String nome = "", obs = "";
        public int base = -1;   // -1 = a base padrão dos Custos Indiretos; senão ManufaturaRepository.BASE_*
        public double horaHomem, kwh, aluguel, fixos, producaoMensal, margem;
        public boolean ativo = true;

        @Override public String toString() { return nome + (ativo ? "" : " (inativa)"); }
    }

    static void garantir(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_ficha_modelo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, nome VARCHAR(80) NOT NULL, base INT NOT NULL DEFAULT -1,"
                    + " hora_homem DECIMAL(15,4) NOT NULL DEFAULT 0, kwh DECIMAL(15,4) NOT NULL DEFAULT 0,"
                    + " aluguel DECIMAL(15,2) NOT NULL DEFAULT 0, fixos DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " producao_mensal DECIMAL(15,3) NOT NULL DEFAULT 0, margem DECIMAL(9,2) NOT NULL DEFAULT 0,"
                    + " obs VARCHAR(300) NULL, ativo TINYINT(1) NOT NULL DEFAULT 1)");
        }
    }

    private Connection conexao() throws SQLException { return new ManufaturaRepository().conexao(); }

    public List<Modelo> listar(boolean soAtivos) throws SQLException {
        List<Modelo> l = new ArrayList<>();
        try (Connection c = conexao(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT * FROM fab_ficha_modelo" + (soAtivos ? " WHERE ativo = 1" : "") + " ORDER BY ativo DESC, nome")) {
            while (rs.next()) l.add(ler(rs));
        }
        return l;
    }

    /** Modelo ativo pelo id (null se não existe ou está inativo). */
    static Modelo ativo(Connection c, Integer id) throws SQLException {
        if (id == null || id <= 0) return null;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_ficha_modelo WHERE id = ? AND ativo = 1")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? ler(rs) : null; }
        }
    }

    private static Modelo ler(ResultSet rs) throws SQLException {
        Modelo m = new Modelo();
        m.id = rs.getInt("id");
        m.nome = rs.getString("nome");
        m.base = rs.getInt("base");
        m.horaHomem = rs.getDouble("hora_homem");
        m.kwh = rs.getDouble("kwh");
        m.aluguel = rs.getDouble("aluguel");
        m.fixos = rs.getDouble("fixos");
        m.producaoMensal = rs.getDouble("producao_mensal");
        m.margem = rs.getDouble("margem");
        m.obs = ManufaturaRepository.nv(rs.getString("obs"));
        m.ativo = rs.getInt("ativo") == 1;
        return m;
    }

    /** Novo modelo já preenchido com os valores atuais dos Custos Indiretos. */
    public Modelo novoComPadrao() throws SQLException {
        Modelo m = new Modelo();
        java.util.Map<String, Object[]> p = new ManufaturaRepository().parametros();
        m.horaHomem = v(p, ManufaturaRepository.P_HORA_HOMEM);
        m.kwh = v(p, ManufaturaRepository.P_KWH);
        m.aluguel = v(p, ManufaturaRepository.P_ALUGUEL);
        m.fixos = v(p, ManufaturaRepository.P_FIXOS);
        m.producaoMensal = v(p, ManufaturaRepository.P_PRODUCAO_MENSAL);
        m.margem = v(p, ManufaturaRepository.P_MARGEM);
        return m;
    }

    private static double v(java.util.Map<String, Object[]> p, String k) { return p.containsKey(k) ? (Double) p.get(k)[0] : 0; }

    public int salvar(Modelo m) throws SQLException {
        if (m.nome == null || m.nome.trim().isEmpty()) throw new SQLException("Informe o nome da ficha.");
        if (m.producaoMensal <= 0) throw new SQLException("Informe a produção mensal (litros) para o rateio.");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(m.id == 0
                ? "INSERT INTO fab_ficha_modelo (nome, base, hora_homem, kwh, aluguel, fixos, producao_mensal, margem, obs, ativo)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?)"
                : "UPDATE fab_ficha_modelo SET nome=?, base=?, hora_homem=?, kwh=?, aluguel=?, fixos=?, producao_mensal=?, margem=?,"
                + " obs=?, ativo=? WHERE id=?", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, ManufaturaRepository.corta(m.nome.trim().toUpperCase(), 80));
            ps.setInt(2, m.base);
            ps.setDouble(3, m.horaHomem);
            ps.setDouble(4, m.kwh);
            ps.setDouble(5, m.aluguel);
            ps.setDouble(6, m.fixos);
            ps.setDouble(7, m.producaoMensal);
            ps.setDouble(8, m.margem);
            ps.setString(9, ManufaturaRepository.corta(m.obs, 300));
            ps.setInt(10, m.ativo ? 1 : 0);
            if (m.id != 0) ps.setInt(11, m.id);
            ps.executeUpdate();
            if (m.id == 0) try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); m.id = rs.getInt(1); }
        }
        return m.id;
    }

    /** Exclui só se nenhuma fórmula usa (senão, inative). */
    public void excluir(int id) throws SQLException {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM fab_produto WHERE ficha_modelo_id = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    if (rs.getInt(1) > 0) throw new SQLException("Há " + rs.getInt(1) + " fórmula(s) usando esta ficha: inative em vez de excluir.");
                }
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM fab_ficha_modelo WHERE id = ?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }
        }
    }

    /** Fórmulas que usam o modelo. */
    public List<String> formulas(int id) throws SQLException {
        List<String> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT descricao FROM fab_produto WHERE ficha_modelo_id = ? ORDER BY descricao")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) l.add(rs.getString(1)); }
        }
        return l;
    }
}
