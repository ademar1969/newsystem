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
 * 1.34.0 - Base dos CUSTOS INDIRETOS:
 *  - Contas de consumo (energia, água, gás, aluguel, internet, outras) lidas do PDF/XML ou digitadas, por mês de
 *    referência. A média dos últimos meses atualiza os parâmetros: valor do kWh (energia ÷ kWh), aluguel mensal e
 *    despesas fixas mensais.
 *  - Planilha da hora homem: cada pessoa com salário, encargos (%), benefícios e horas por mês. O custo médio da hora
 *    (ponderado pelas horas) atualiza o parâmetro valor_hora_homem.
 */
public class CustosRepository {

    public static final String[] TIPOS_CONTA = {"ENERGIA", "AGUA", "GAS", "ALUGUEL", "INTERNET_TELEFONE", "CONTADOR", "OUTRAS"};

    public static class Conta {
        public int id;
        public String tipo = "ENERGIA", fornecedor = "", documento = "", obs = "", arquivo = "";
        public Date referencia, vencimento;   // referência = 1º dia do mês
        public double valor, consumo;         // consumo: kWh (energia), m3 (água/gás)
    }

    public static class Pessoa {
        public int id;
        public String nome = "", funcao = "";
        public double salario, encargosPct = 68, beneficios, horasMes = 176;
        public boolean ativo = true;

        public double custoMensal() { return salario * (1 + encargosPct / 100.0) + beneficios; }

        public double custoHora() { return horasMes > 0 ? custoMensal() / horasMes : 0; }
    }

    static void garantir(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_conta_consumo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, tipo VARCHAR(20) NOT NULL, referencia DATE NOT NULL,"
                    + " fornecedor VARCHAR(120) NULL, documento VARCHAR(80) NULL, valor DECIMAL(15,2) NOT NULL,"
                    + " consumo DECIMAL(15,3) NULL, vencimento DATE NULL, arquivo VARCHAR(200) NULL, obs VARCHAR(200) NULL,"
                    + " usuario VARCHAR(60) NULL, data_hora DATETIME NOT NULL, KEY idx_fab_conta (referencia, tipo))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_mao_obra ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, nome VARCHAR(80) NOT NULL, funcao VARCHAR(60) NULL,"
                    + " salario DECIMAL(15,2) NOT NULL DEFAULT 0, encargos_pct DECIMAL(7,2) NOT NULL DEFAULT 68,"
                    + " beneficios DECIMAL(15,2) NOT NULL DEFAULT 0, horas_mes DECIMAL(7,2) NOT NULL DEFAULT 176,"
                    + " ativo TINYINT(1) NOT NULL DEFAULT 1)");
        }
    }

    private Connection conexao() throws SQLException { return new ManufaturaRepository().conexao(); }

    // ------------------------------------------------------------------ contas
    public List<Conta> contas(int meses) throws SQLException {
        List<Conta> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_conta_consumo"
                + " WHERE referencia >= DATE_SUB(DATE_FORMAT(CURDATE(), '%Y-%m-01'), INTERVAL ? MONTH) ORDER BY referencia DESC, tipo")) {
            ps.setInt(1, meses);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Conta x = new Conta();
                    x.id = rs.getInt("id");
                    x.tipo = rs.getString("tipo");
                    x.referencia = rs.getDate("referencia");
                    x.fornecedor = ManufaturaRepository.nv(rs.getString("fornecedor"));
                    x.documento = ManufaturaRepository.nv(rs.getString("documento"));
                    x.valor = rs.getDouble("valor");
                    x.consumo = rs.getDouble("consumo");
                    x.vencimento = rs.getDate("vencimento");
                    x.arquivo = ManufaturaRepository.nv(rs.getString("arquivo"));
                    x.obs = ManufaturaRepository.nv(rs.getString("obs"));
                    l.add(x);
                }
            }
        }
        return l;
    }

    public void salvarConta(Conta x, String usuario) throws SQLException {
        if (x.valor <= 0) throw new SQLException("Informe o valor da conta.");
        if (x.referencia == null) throw new SQLException("Informe o mês de referência.");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(x.id == 0
                ? "INSERT INTO fab_conta_consumo (tipo, referencia, fornecedor, documento, valor, consumo, vencimento, arquivo, obs,"
                + " usuario, data_hora) VALUES (?,?,?,?,?,?,?,?,?,?,?)"
                : "UPDATE fab_conta_consumo SET tipo=?, referencia=?, fornecedor=?, documento=?, valor=?, consumo=?, vencimento=?,"
                + " arquivo=?, obs=?, usuario=?, data_hora=? WHERE id=?")) {
            ps.setString(1, x.tipo);
            ps.setDate(2, new java.sql.Date(x.referencia.getTime()));
            ps.setString(3, ManufaturaRepository.corta(x.fornecedor, 120));
            ps.setString(4, ManufaturaRepository.corta(x.documento, 80));
            ps.setDouble(5, x.valor);
            ps.setDouble(6, x.consumo);
            if (x.vencimento == null) ps.setNull(7, java.sql.Types.DATE); else ps.setDate(7, new java.sql.Date(x.vencimento.getTime()));
            ps.setString(8, ManufaturaRepository.corta(x.arquivo, 200));
            ps.setString(9, ManufaturaRepository.corta(x.obs, 200));
            ps.setString(10, ManufaturaRepository.corta(usuario, 60));
            ps.setTimestamp(11, new Timestamp(System.currentTimeMillis()));
            if (x.id != 0) ps.setInt(12, x.id);
            ps.executeUpdate();
        }
    }

    public void excluirConta(int id) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM fab_conta_consumo WHERE id = ?")) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
    }

    /**
     * Médias mensais dos últimos N meses fechados (sem o mês atual): {kWh: R$ por kWh (0 = sem consumo informado),
     * aluguel mensal, despesas fixas mensais (tudo que não é energia nem aluguel), energia mensal, meses com conta}.
     */
    public double[] medias(int meses) throws SQLException {
        double energia = 0, kwh = 0, aluguel = 0, fixos = 0;
        int mesesComConta = 0;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT tipo, SUM(valor), SUM(COALESCE(consumo,0)),"
                + " COUNT(DISTINCT referencia) FROM fab_conta_consumo WHERE referencia >= DATE_SUB(DATE_FORMAT(CURDATE(), '%Y-%m-01'),"
                + " INTERVAL ? MONTH) AND referencia < DATE_FORMAT(CURDATE(), '%Y-%m-01') GROUP BY tipo")) {
            ps.setInt(1, meses);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String t = rs.getString(1);
                    mesesComConta = Math.max(mesesComConta, rs.getInt(4));
                    if ("ENERGIA".equals(t)) {
                        energia += rs.getDouble(2);
                        kwh += rs.getDouble(3);
                    } else if ("ALUGUEL".equals(t)) aluguel += rs.getDouble(2);
                    else fixos += rs.getDouble(2);
                }
            }
        }
        int m = Math.max(1, mesesComConta);
        return new double[]{kwh > 0 ? ManufaturaRepository.round(energia / kwh, 4) : 0, ManufaturaRepository.arred2(aluguel / m),
                ManufaturaRepository.arred2(fixos / m), ManufaturaRepository.arred2(energia / m), mesesComConta};
    }

    // ------------------------------------------------------------------ hora homem
    public List<Pessoa> pessoas() throws SQLException {
        List<Pessoa> l = new ArrayList<>();
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM fab_mao_obra ORDER BY ativo DESC, nome")) {
            while (rs.next()) {
                Pessoa p = new Pessoa();
                p.id = rs.getInt("id");
                p.nome = rs.getString("nome");
                p.funcao = ManufaturaRepository.nv(rs.getString("funcao"));
                p.salario = rs.getDouble("salario");
                p.encargosPct = rs.getDouble("encargos_pct");
                p.beneficios = rs.getDouble("beneficios");
                p.horasMes = rs.getDouble("horas_mes");
                p.ativo = rs.getInt("ativo") == 1;
                l.add(p);
            }
        }
        return l;
    }

    public void salvarPessoa(Pessoa p) throws SQLException {
        if (p.nome.trim().isEmpty()) throw new SQLException("Informe o nome.");
        if (p.horasMes <= 0) throw new SQLException("Informe as horas trabalhadas por mês.");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(p.id == 0
                ? "INSERT INTO fab_mao_obra (nome, funcao, salario, encargos_pct, beneficios, horas_mes, ativo) VALUES (?,?,?,?,?,?,?)"
                : "UPDATE fab_mao_obra SET nome=?, funcao=?, salario=?, encargos_pct=?, beneficios=?, horas_mes=?, ativo=? WHERE id=?")) {
            ps.setString(1, ManufaturaRepository.corta(p.nome.trim().toUpperCase(), 80));
            ps.setString(2, ManufaturaRepository.corta(p.funcao.trim(), 60));
            ps.setDouble(3, p.salario);
            ps.setDouble(4, p.encargosPct);
            ps.setDouble(5, p.beneficios);
            ps.setDouble(6, p.horasMes);
            ps.setInt(7, p.ativo ? 1 : 0);
            if (p.id != 0) ps.setInt(8, p.id);
            ps.executeUpdate();
        }
    }

    public void excluirPessoa(int id) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM fab_mao_obra WHERE id = ?")) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
    }

    /** {custo médio da hora (ponderado pelas horas), custo mensal total, horas por mês} das pessoas ativas. */
    public double[] horaHomem() throws SQLException {
        double custo = 0, horas = 0;
        for (Pessoa p : pessoas()) {
            if (!p.ativo) continue;
            custo += p.custoMensal();
            horas += p.horasMes;
        }
        return new double[]{horas > 0 ? ManufaturaRepository.round(custo / horas, 4) : 0, ManufaturaRepository.arred2(custo), horas};
    }
}
