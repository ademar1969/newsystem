package financeiro;


import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Bancos e caixa (FI05): cada conta (caixa da loja, conta corrente, poupanca, cartao...) tem saldo inicial numa data.
 * O saldo anda com:
 *   - as BAIXAS do financeiro em que a conta foi escolhida (fin_baixa.conta_id): recebimento soma, pagamento tira;
 *   - os LANCAMENTOS manuais da conta (fin_conta_mov): deposito, tarifa, retirada, transferencia entre contas.
 * O extrato junta os dois, em ordem de data, com saldo linha a linha.
 */
public class BancoDAO {

    private static boolean estrutura;

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estrutura) return;
        boolean nova;
        try (Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fin_conta'")) {
                rs.next();
                nova = rs.getInt(1) == 0;
            }
            st.execute("CREATE TABLE IF NOT EXISTS fin_conta ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, nome VARCHAR(60) NOT NULL, tipo VARCHAR(10) NOT NULL DEFAULT 'BANCO',"
                    + " banco VARCHAR(60) NOT NULL DEFAULT '', agencia VARCHAR(10) NOT NULL DEFAULT '', numero VARCHAR(20) NOT NULL DEFAULT '',"
                    + " saldo_inicial DECIMAL(15,2) NOT NULL DEFAULT 0, data_saldo DATE NOT NULL,"
                    + " padrao TINYINT(1) NOT NULL DEFAULT 0, ativo TINYINT(1) NOT NULL DEFAULT 1, observacao VARCHAR(255) NOT NULL DEFAULT '') ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS fin_conta_mov ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, conta_id INT NOT NULL, data DATE NOT NULL, tipo CHAR(1) NOT NULL,"
                    + " valor DECIMAL(15,2) NOT NULL, historico VARCHAR(120) NOT NULL DEFAULT '', documento VARCHAR(30) NOT NULL DEFAULT '',"
                    + " transferencia VARCHAR(20) NULL, usuario VARCHAR(40) NULL, criado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " estornado TINYINT(1) NOT NULL DEFAULT 0, KEY idx_conta_mov (conta_id, data)) ENGINE=InnoDB");
            if (nova) st.execute("INSERT INTO fin_conta (nome, tipo, saldo_inicial, data_saldo, padrao) VALUES ('CAIXA DA LOJA', 'CAIXA', 0, CURDATE(), 1)");
        }
        Migracao.coluna(c, "fin_baixa", "conta_id", "INT NULL");
        estrutura = true;
    }

    private static Connection conexao() throws Exception {
        Connection c = Conexao.getConexao();
        garantirEstrutura(c);
        return c;
    }

    public static class ContaBanco {
        public int id;
        public String nome = "", tipo = "BANCO", banco = "", agencia = "", numero = "", observacao = "";
        public BigDecimal saldoInicial = BigDecimal.ZERO, saldoAtual = BigDecimal.ZERO;
        public Date dataSaldo = new Date();
        public boolean padrao, ativo = true;

        @Override public String toString() { return nome + (banco.isEmpty() ? "" : " - " + banco) + (numero.isEmpty() ? "" : " " + numero); }
    }

    /** Contas com o saldo de hoje. */
    public List<ContaBanco> contas(boolean somenteAtivas) throws Exception {
        List<ContaBanco> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT c.*, c.saldo_inicial "
                + "+ COALESCE((SELECT SUM(IF(t.tipo = 'R', b.valor_total, -b.valor_total)) FROM fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id "
                + "   WHERE b.conta_id = c.id AND b.estornada = 0 AND b.data_pagamento >= c.data_saldo), 0) "
                + "+ COALESCE((SELECT SUM(IF(m.tipo = 'C', m.valor, -m.valor)) FROM fin_conta_mov m WHERE m.conta_id = c.id AND m.estornado = 0 AND m.data >= c.data_saldo), 0) atual "
                + "FROM fin_conta c" + (somenteAtivas ? " WHERE c.ativo = 1" : "") + " ORDER BY c.padrao DESC, c.nome");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ContaBanco x = new ContaBanco();
                x.id = rs.getInt("id");
                x.nome = rs.getString("nome");
                x.tipo = rs.getString("tipo");
                x.banco = rs.getString("banco");
                x.agencia = rs.getString("agencia");
                x.numero = rs.getString("numero");
                x.saldoInicial = rs.getBigDecimal("saldo_inicial");
                x.dataSaldo = rs.getDate("data_saldo");
                x.padrao = rs.getBoolean("padrao");
                x.ativo = rs.getBoolean("ativo");
                x.observacao = rs.getString("observacao");
                x.saldoAtual = GerencialDAO.z(rs.getBigDecimal("atual"));
                l.add(x);
            }
        }
        return l;
    }

    public void salvar(ContaBanco x) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (x.padrao) try (Statement st = c.createStatement()) { st.executeUpdate("UPDATE fin_conta SET padrao = 0"); }
                String campos = "nome=?, tipo=?, banco=?, agencia=?, numero=?, saldo_inicial=?, data_saldo=?, padrao=?, ativo=?, observacao=?";
                try (PreparedStatement ps = c.prepareStatement(x.id == 0 ? "INSERT INTO fin_conta SET " + campos : "UPDATE fin_conta SET " + campos + " WHERE id = ?",
                        Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    ps.setString(i++, corta(x.nome, 60).toUpperCase());
                    ps.setString(i++, x.tipo);
                    ps.setString(i++, corta(x.banco, 60));
                    ps.setString(i++, corta(x.agencia, 10));
                    ps.setString(i++, corta(x.numero, 20));
                    ps.setBigDecimal(i++, x.saldoInicial);
                    ps.setDate(i++, GerencialDAO.d(x.dataSaldo));
                    ps.setBoolean(i++, x.padrao);
                    ps.setBoolean(i++, x.ativo);
                    ps.setString(i++, corta(x.observacao, 255));
                    if (x.id != 0) ps.setInt(i, x.id);
                    ps.executeUpdate();
                    if (x.id == 0) try (ResultSet k = ps.getGeneratedKeys()) { if (k.next()) x.id = k.getInt(1); }
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Lancamento manual: tipo 'C' credito (entra) ou 'D' debito (sai). */
    public void lancar(int contaId, Date data, String tipo, BigDecimal valor, String historico, String documento, String usuario) throws Exception {
        if (valor == null || valor.signum() <= 0) throw new Exception("Informe o valor.");
        try (Connection c = conexao()) {
            mov(c, contaId, data, tipo, valor, historico, documento, null, usuario);
        }
    }

    /** Transferencia entre contas (sai de uma, entra na outra), numa transacao. */
    public void transferir(int de, int para, Date data, BigDecimal valor, String historico, String usuario) throws Exception {
        if (de == para) throw new Exception("Escolha contas diferentes.");
        if (valor == null || valor.signum() <= 0) throw new Exception("Informe o valor.");
        String chave = "T" + System.currentTimeMillis();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                mov(c, de, data, "D", valor, "Transferência enviada" + (historico.isEmpty() ? "" : " - " + historico), "", chave, usuario);
                mov(c, para, data, "C", valor, "Transferência recebida" + (historico.isEmpty() ? "" : " - " + historico), "", chave, usuario);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Estorna um lancamento manual (e o par, se for transferencia). */
    public void estornarLancamento(int movId) throws Exception {
        try (Connection c = conexao()) {
            String tr = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT transferencia FROM fin_conta_mov WHERE id = ?")) {
                ps.setInt(1, movId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("Lançamento não encontrado.");
                    tr = rs.getString(1);
                }
            }
            try (PreparedStatement ps = c.prepareStatement(tr == null ? "UPDATE fin_conta_mov SET estornado = 1 WHERE id = ?"
                    : "UPDATE fin_conta_mov SET estornado = 1 WHERE transferencia = ?")) {
                if (tr == null) ps.setInt(1, movId); else ps.setString(1, tr);
                ps.executeUpdate();
            }
        }
    }

    private static void mov(Connection c, int conta, Date data, String tipo, BigDecimal valor, String hist, String doc, String transf, String usuario) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fin_conta_mov (conta_id, data, tipo, valor, historico, documento, transferencia, usuario) "
                + "VALUES (?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, conta);
            ps.setDate(2, GerencialDAO.d(data));
            ps.setString(3, tipo);
            ps.setBigDecimal(4, valor);
            ps.setString(5, corta(hist, 120));
            ps.setString(6, corta(doc, 30));
            ps.setString(7, transf);
            ps.setString(8, corta(usuario, 40));
            ps.executeUpdate();
        }
    }

    /** Linha do extrato. */
    public static class LinhaExtrato {
        public Date data;
        public String historico = "", documento = "", origem = "";
        public BigDecimal entrada = BigDecimal.ZERO, saida = BigDecimal.ZERO, saldo = BigDecimal.ZERO;
        public int movId;        // > 0 = lancamento manual (pode estornar)
    }

    /** Extrato do periodo: {saldo anterior, linhas}. */
    public Object[] extrato(int contaId, Date de, Date ate) throws Exception {
        List<LinhaExtrato> l = new ArrayList<>();
        BigDecimal anterior;
        try (Connection c = conexao()) {
            Date dataSaldo;
            BigDecimal si;
            try (PreparedStatement ps = c.prepareStatement("SELECT saldo_inicial, data_saldo FROM fin_conta WHERE id = ?")) {
                ps.setInt(1, contaId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("Conta não encontrada.");
                    si = rs.getBigDecimal(1);
                    dataSaldo = rs.getDate(2);
                }
            }
            // saldo antes do periodo
            try (PreparedStatement ps = c.prepareStatement("SELECT ? "
                    + "+ COALESCE((SELECT SUM(IF(t.tipo = 'R', b.valor_total, -b.valor_total)) FROM fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id "
                    + "   WHERE b.conta_id = ? AND b.estornada = 0 AND b.data_pagamento >= ? AND b.data_pagamento < ?), 0) "
                    + "+ COALESCE((SELECT SUM(IF(m.tipo = 'C', m.valor, -m.valor)) FROM fin_conta_mov m WHERE m.conta_id = ? AND m.estornado = 0 AND m.data >= ? AND m.data < ?), 0)")) {
                ps.setBigDecimal(1, si);
                ps.setInt(2, contaId);
                ps.setDate(3, GerencialDAO.d(dataSaldo));
                ps.setDate(4, GerencialDAO.d(de));
                ps.setInt(5, contaId);
                ps.setDate(6, GerencialDAO.d(dataSaldo));
                ps.setDate(7, GerencialDAO.d(de));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    anterior = GerencialDAO.z(rs.getBigDecimal(1));
                }
            }
            if (de.before(dataSaldo)) anterior = BigDecimal.ZERO;
            Date ini = de.before(dataSaldo) ? dataSaldo : de;
            try (PreparedStatement ps = c.prepareStatement("SELECT b.data_pagamento, t.tipo, b.valor_total, t.pessoa, t.documento, t.parcela, t.total_parcelas, "
                    + "COALESCE(b.forma, ''), 0, b.id FROM fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id "
                    + "WHERE b.conta_id = ? AND b.estornada = 0 AND b.data_pagamento BETWEEN ? AND ? "
                    + "UNION ALL SELECT m.data, m.tipo, m.valor, m.historico, m.documento, 0, 0, 'MANUAL', m.id, m.id + 100000000 FROM fin_conta_mov m "
                    + "WHERE m.conta_id = ? AND m.estornado = 0 AND m.data BETWEEN ? AND ? ORDER BY 1, 10")) {
                ps.setInt(1, contaId);
                ps.setDate(2, GerencialDAO.d(ini));
                ps.setDate(3, GerencialDAO.d(ate));
                ps.setInt(4, contaId);
                ps.setDate(5, GerencialDAO.d(ini));
                ps.setDate(6, GerencialDAO.d(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    BigDecimal s = anterior;
                    while (rs.next()) {
                        LinhaExtrato x = new LinhaExtrato();
                        x.data = rs.getDate(1);
                        String tp = rs.getString(2);
                        BigDecimal v = GerencialDAO.z(rs.getBigDecimal(3));
                        x.movId = rs.getInt(9);
                        boolean entra = x.movId > 0 ? "C".equals(tp) : "R".equals(tp);
                        if (entra) x.entrada = v; else x.saida = v;
                        if (x.movId > 0) {
                            x.historico = rs.getString(4);
                            x.documento = rs.getString(5);
                            x.origem = "Lançamento";
                        } else {
                            int p = rs.getInt(6), tp2 = rs.getInt(7);
                            x.historico = (entra ? "Recebimento - " : "Pagamento - ") + rs.getString(4);
                            x.documento = rs.getString(5) + (tp2 > 1 ? " " + p + "/" + tp2 : "");
                            x.origem = rs.getString(8);
                        }
                        s = s.add(x.entrada).subtract(x.saida);
                        x.saldo = s;
                        l.add(x);
                    }
                }
            }
        }
        return new Object[]{anterior, l};
    }

    static String corta(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
