package financeiro;


import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Banco do financeiro (contas a pagar e a receber).
 *
 *   fin_titulo     - cada parcela (tipo P = pagar, R = receber), com valor, valor pago e status
 *   fin_baixa      - cada pagamento / recebimento (parcial ou total), com juros, multa, desconto e forma;
 *                    estorno marca a baixa como estornada e devolve o saldo ao titulo
 *   fin_categoria  - categorias (plano de contas simples)
 */
public class FinanceiroDAO {

    private static boolean estrutura;

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estrutura) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fin_titulo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " tipo CHAR(1) NOT NULL,"
                    + " documento VARCHAR(30) NOT NULL DEFAULT '',"
                    + " parcela INT NOT NULL DEFAULT 1, total_parcelas INT NOT NULL DEFAULT 1,"
                    + " cliente_id INT NULL, cpf_cnpj VARCHAR(14) NULL,"
                    + " pessoa VARCHAR(120) NOT NULL DEFAULT '',"
                    + " descricao VARCHAR(200) NOT NULL DEFAULT '',"
                    + " categoria VARCHAR(60) NOT NULL DEFAULT '',"
                    + " emissao DATE NULL, vencimento DATE NOT NULL,"
                    + " valor DECIMAL(15,2) NOT NULL, valor_pago DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " status VARCHAR(10) NOT NULL DEFAULT 'ABERTO',"
                    + " forma VARCHAR(30) NULL,"
                    + " origem VARCHAR(12) NOT NULL DEFAULT 'MANUAL', origem_id INT NULL,"
                    + " observacao VARCHAR(255) NULL,"
                    + " usuario VARCHAR(40) NULL,"
                    + " criado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " KEY idx_fin_venc (tipo, vencimento), KEY idx_fin_status (tipo, status), KEY idx_fin_origem (origem, origem_id)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS fin_baixa ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " titulo_id INT NOT NULL,"
                    + " data_pagamento DATE NOT NULL,"
                    + " valor DECIMAL(15,2) NOT NULL,"                 // principal abatido do titulo
                    + " juros DECIMAL(15,2) NOT NULL DEFAULT 0, multa DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " desconto DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " valor_total DECIMAL(15,2) NOT NULL,"           // o que entrou / saiu do caixa
                    + " forma VARCHAR(30) NULL, observacao VARCHAR(255) NULL, usuario VARCHAR(40) NULL,"
                    + " estornada TINYINT(1) NOT NULL DEFAULT 0, estorno_motivo VARCHAR(255) NULL, estorno_usuario VARCHAR(40) NULL,"
                    + " criado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " KEY idx_baixa_titulo (titulo_id), KEY idx_baixa_data (data_pagamento)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS fin_categoria ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, tipo CHAR(1) NOT NULL, nome VARCHAR(60) NOT NULL,"
                    + " UNIQUE KEY uk_fin_categoria (tipo, nome)) ENGINE=InnoDB");
            String[][] padrao = {
                    {"P", "Fornecedores (mercadorias)"}, {"P", "Aluguel"}, {"P", "Energia / água / telefone"}, {"P", "Salários e encargos"},
                    {"P", "Impostos e taxas"}, {"P", "Serviços de terceiros"}, {"P", "Manutenção"}, {"P", "Despesas bancárias"}, {"P", "Material de uso e consumo"}, {"P", "Outras despesas"},
                    {"R", "Vendas"}, {"R", "Serviços prestados"}, {"R", "Outras receitas"}};
            try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fin_categoria (tipo, nome) VALUES (?, ?)")) {
                for (String[] p : padrao) {
                    ps.setString(1, p[0]);
                    ps.setString(2, p[1]);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
        estrutura = true;
        // 1.9: bancos/caixa (conta da baixa), plano de contas e centro de custo
        BancoDAO.garantirEstrutura(c);
        GerencialDAO.garantirEstrutura(c);
    }

    private static Connection conexao() throws Exception {
        Connection c = Conexao.getConexao();
        garantirEstrutura(c);
        return c;
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================

    /** situacao: ABERTOS, VENCIDOS, A_VENCER_7, PAGOS, CANCELADOS, TODOS. Periodo pelo vencimento (PAGOS: pela data do pagamento). */
    public List<Titulo> listar(String tipo, Date de, Date ate, String situacao, String termo) throws Exception {
        StringBuilder sql = new StringBuilder("SELECT t.*, (SELECT MAX(b.data_pagamento) FROM fin_baixa b WHERE b.titulo_id = t.id AND b.estornada = 0) AS ult_pag, "
                + "(SELECT COALESCE(SUM(b.juros + b.multa - b.desconto), 0) FROM fin_baixa b WHERE b.titulo_id = t.id AND b.estornada = 0) AS acresc "
                + "FROM fin_titulo t WHERE t.tipo = ?");
        boolean porPagamento = "PAGOS".equals(situacao);
        if ("VENCIDOS".equals(situacao)) {
            sql.append(" AND t.status IN ('ABERTO','PARCIAL') AND t.vencimento < CURDATE()");
        } else {
            if (porPagamento) sql.append(" AND t.status = 'PAGO' AND (SELECT MAX(b.data_pagamento) FROM fin_baixa b WHERE b.titulo_id = t.id AND b.estornada = 0) BETWEEN ? AND ?");
            else sql.append(" AND t.vencimento BETWEEN ? AND ?");
            if ("ABERTOS".equals(situacao) || "A_VENCER_7".equals(situacao)) sql.append(" AND t.status IN ('ABERTO','PARCIAL')");
            if ("CANCELADOS".equals(situacao)) sql.append(" AND t.status = 'CANCELADO'");
            if ("TODOS".equals(situacao)) sql.append(" AND t.status <> 'CANCELADO'");
        }
        String t = termo == null ? "" : termo.trim();
        if (!t.isEmpty()) sql.append(" AND (t.pessoa LIKE ? OR t.documento LIKE ? OR t.descricao LIKE ? OR t.categoria LIKE ?)");
        sql.append(" ORDER BY t.vencimento, t.pessoa, t.parcela LIMIT 5000");
        List<Titulo> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            ps.setString(i++, tipo);
            if (!"VENCIDOS".equals(situacao)) {
                Date ini = de, fim = ate;
                if ("A_VENCER_7".equals(situacao)) {
                    ini = Titulo.hoje();
                    fim = new Date(ini.getTime() + 7L * 86_400_000L);
                }
                ps.setDate(i++, new java.sql.Date(ini.getTime()));
                ps.setDate(i++, new java.sql.Date(fim.getTime()));
            }
            if (!t.isEmpty()) for (int k = 0; k < 4; k++) ps.setString(i++, "%" + t + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Titulo x = ler(rs);
                    x.ultimoPagamento = rs.getDate("ult_pag");
                    x.acrescimos = z(rs.getBigDecimal("acresc"));
                    l.add(x);
                }
            }
        }
        return l;
    }

    public Titulo buscar(int id) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM fin_titulo WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    /** Ja existe titulo (nao cancelado) gerado por esta origem? */
    public boolean existeOrigem(String origem, int origemId) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM fin_titulo WHERE origem = ? AND origem_id = ? AND status <> 'CANCELADO'")) {
            ps.setString(1, origem);
            ps.setInt(2, origemId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public List<String> categorias(String tipo) throws Exception {
        List<String> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT nome FROM fin_categoria WHERE tipo = ? ORDER BY nome")) {
            ps.setString(1, tipo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(rs.getString(1));
            }
        }
        return l;
    }

    /** Pessoas ja usadas (fornecedores / devedores) para sugerir na digitacao: {nome, cpf_cnpj}. */
    public List<String[]> pessoas(String tipo) throws Exception {
        List<String[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT pessoa, MAX(cpf_cnpj) FROM fin_titulo WHERE tipo = ? AND pessoa <> '' GROUP BY pessoa ORDER BY pessoa LIMIT 2000")) {
            ps.setString(1, tipo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new String[]{rs.getString(1), nv(rs.getString(2))});
            }
            if (Titulo.PAGAR.equals(tipo)) {
                // + cadastro de fornecedores do NewSystem (o mesmo da Entrada de NF-e)
                try {
                    List<String[]> forn = new entrada.FornecedorRepository().listar("");
                    java.util.Set<String> ja = new java.util.HashSet<>();
                    for (String[] x : l) ja.add(x[0].toUpperCase());
                    for (String[] f : forn) if (ja.add(nv(f[1]).toUpperCase())) l.add(new String[]{f[1], nv(f[0]).replaceAll("[^0-9]", "")});
                } catch (Exception ignorado) { }
                l.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
            }
        }
        return l;
    }

    // =====================================================================
    // GRAVACAO
    // =====================================================================

    /**
     * Grava as parcelas de um lancamento (modelo = dados comuns). Tudo numa transacao.
     * Cadastra a categoria nova, se for o caso. Devolve os ids.
     */
    public List<Integer> incluir(Titulo modelo, List<Parcelamento.Parcela> parcelas, String usuario) throws Exception {
        List<Integer> ids = new ArrayList<>();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (modelo.origemId != 0 && !Titulo.MANUAL.equals(modelo.origem)) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT COUNT(*) FROM fin_titulo WHERE origem = ? AND origem_id = ? AND tipo = ? AND status <> 'CANCELADO' FOR UPDATE")) {
                        ps.setString(1, modelo.origem);
                        ps.setInt(2, modelo.origemId);
                        ps.setString(3, modelo.tipo);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (rs.getInt(1) > 0) throw new Exception("Já existem contas lançadas para este documento.");
                        }
                    }
                }
                ids.addAll(inserirTitulos(c, modelo, parcelas, usuario));
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        return ids;
    }

    /** Insere as parcelas na conexao/transacao de quem chama (sem commit). Usado tambem pelo lancamento de despesas. */
    public static List<Integer> inserirTitulos(Connection c, Titulo modelo, List<Parcelamento.Parcela> parcelas, String usuario) throws Exception {
        garantirEstrutura(c);
        List<Integer> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fin_titulo (tipo, documento, parcela, total_parcelas, cliente_id, cpf_cnpj, "
                + "pessoa, descricao, categoria, emissao, vencimento, valor, forma, origem, origem_id, observacao, usuario, plano_conta_id, centro_custo_id) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            int plano = modelo.planoContaId > 0 ? modelo.planoContaId : planoDaCategoria(c, modelo.tipo, modelo.categoria);
            for (Parcelamento.Parcela p : parcelas) {
                int i = 1;
                ps.setString(i++, modelo.tipo);
                ps.setString(i++, corta(modelo.documento, 30));
                ps.setInt(i++, p.numero);
                ps.setInt(i++, parcelas.size());
                if (modelo.clienteId > 0) ps.setInt(i++, modelo.clienteId); else ps.setNull(i++, java.sql.Types.INTEGER);
                ps.setString(i++, vazioNulo(modelo.cpfCnpj));
                ps.setString(i++, corta(modelo.pessoa, 120));
                ps.setString(i++, corta(modelo.descricao, 200));
                ps.setString(i++, corta(modelo.categoria, 60));
                ps.setDate(i++, modelo.emissao == null ? null : new java.sql.Date(modelo.emissao.getTime()));
                ps.setDate(i++, new java.sql.Date(p.vencimento.getTime()));
                ps.setBigDecimal(i++, p.valor);
                ps.setString(i++, vazioNulo(modelo.forma));
                ps.setString(i++, modelo.origem);
                if (modelo.origemId > 0) ps.setInt(i++, modelo.origemId); else ps.setNull(i++, java.sql.Types.INTEGER);
                ps.setString(i++, corta(modelo.observacao, 255));
                ps.setString(i++, corta(usuario, 40));
                if (plano > 0) ps.setInt(i++, plano); else ps.setNull(i++, java.sql.Types.INTEGER);
                if (modelo.centroCustoId > 0) ps.setInt(i, modelo.centroCustoId); else ps.setNull(i, java.sql.Types.INTEGER);
                ps.executeUpdate();
                try (ResultSet k = ps.getGeneratedKeys()) {
                    if (k.next()) ids.add(k.getInt(1));
                }
            }
        }
        gravarCategoria(c, modelo.tipo, modelo.categoria);
        return ids;
    }

    /** Conta do plano ligada a categoria (0 = nenhuma). */
    public static int planoDaCategoria(Connection c, String tipo, String categoria) {
        if (categoria == null || categoria.trim().isEmpty()) return 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(plano_conta_id, 0) FROM fin_categoria WHERE tipo = ? AND nome = ?")) {
            ps.setString(1, tipo);
            ps.setString(2, categoria.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    /** Altera um titulo ainda sem pagamento. */
    public void alterar(Titulo t) throws Exception {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE fin_titulo SET documento=?, cliente_id=?, cpf_cnpj=?, pessoa=?, descricao=?, "
                    + "categoria=?, emissao=?, vencimento=?, valor=?, forma=?, observacao=?, plano_conta_id=?, centro_custo_id=? WHERE id = ? AND valor_pago = 0 AND status = 'ABERTO'")) {
                int i = 1;
                ps.setString(i++, corta(t.documento, 30));
                if (t.clienteId > 0) ps.setInt(i++, t.clienteId); else ps.setNull(i++, java.sql.Types.INTEGER);
                ps.setString(i++, vazioNulo(t.cpfCnpj));
                ps.setString(i++, corta(t.pessoa, 120));
                ps.setString(i++, corta(t.descricao, 200));
                ps.setString(i++, corta(t.categoria, 60));
                ps.setDate(i++, t.emissao == null ? null : new java.sql.Date(t.emissao.getTime()));
                ps.setDate(i++, new java.sql.Date(t.vencimento.getTime()));
                ps.setBigDecimal(i++, t.valor);
                ps.setString(i++, vazioNulo(t.forma));
                ps.setString(i++, corta(t.observacao, 255));
                int plano = t.planoContaId > 0 ? t.planoContaId : planoDaCategoria(c, t.tipo, t.categoria);
                if (plano > 0) ps.setInt(i++, plano); else ps.setNull(i++, java.sql.Types.INTEGER);
                if (t.centroCustoId > 0) ps.setInt(i++, t.centroCustoId); else ps.setNull(i++, java.sql.Types.INTEGER);
                ps.setInt(i, t.id);
                if (ps.executeUpdate() == 0) throw new Exception("Só dá para alterar título EM ABERTO e sem nenhum pagamento.");
            }
            gravarCategoria(c, t.tipo, t.categoria);
        }
    }

    private static void gravarCategoria(Connection c, String tipo, String nome) throws Exception {
        if (nome == null || nome.trim().isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fin_categoria (tipo, nome) VALUES (?, ?)")) {
            ps.setString(1, tipo);
            ps.setString(2, corta(nome, 60));
            ps.executeUpdate();
        }
    }

    /** Cancela o titulo (so sem pagamento). */
    public void cancelar(int id, String motivo, String usuario) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE fin_titulo SET status = 'CANCELADO', "
                + "observacao = LEFT(CONCAT('CANCELADO por ', ?, ': ', ?, IF(observacao IS NULL OR observacao = '', '', CONCAT(' | ', observacao))), 255) "
                + "WHERE id = ? AND valor_pago = 0 AND status = 'ABERTO'")) {
            ps.setString(1, corta(usuario, 40));
            ps.setString(2, motivo == null ? "" : motivo);
            ps.setInt(3, id);
            if (ps.executeUpdate() == 0) throw new Exception("Só dá para cancelar título EM ABERTO e sem pagamento (estorne os pagamentos antes).");
        }
    }

    /**
     * Exclui o titulo de vez (some do banco), junto com as baixas ja ESTORNADAS dele.
     * So exclui se nao houver pagamento ativo (estorne antes). Usado para limpar lancamentos de teste.
     */
    public void excluir(int id) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM fin_baixa WHERE titulo_id = ? AND estornada = 0")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getInt(1) > 0)
                            throw new Exception("O título tem pagamento/recebimento ativo: estorne antes de excluir (botão Pagamentos / estorno).");
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM fin_baixa WHERE titulo_id = ? AND estornada = 1")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM fin_titulo WHERE id = ?")) {
                    ps.setInt(1, id);
                    if (ps.executeUpdate() == 0) throw new Exception("Título não encontrado (já foi excluído?).");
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

    // =====================================================================
    // BAIXAS (pagamento / recebimento)
    // =====================================================================

    /**
     * Baixa (total ou parcial). principal = quanto abate do saldo do titulo; total pago = principal + juros + multa - desconto.
     */
    public void baixar(int tituloId, Date data, BigDecimal principal, BigDecimal juros, BigDecimal multa, BigDecimal desconto,
                       String forma, String observacao, String usuario) throws Exception {
        baixar(tituloId, data, principal, juros, multa, desconto, forma, observacao, usuario, 0);
    }

    /** contaId = banco / caixa onde o dinheiro entrou ou saiu (0 = nenhum: nao entra no extrato). */
    public void baixar(int tituloId, Date data, BigDecimal principal, BigDecimal juros, BigDecimal multa, BigDecimal desconto,
                       String forma, String observacao, String usuario, int contaId) throws Exception {
        BigDecimal j = z(juros), m = z(multa), d = z(desconto);
        if (principal == null || principal.signum() <= 0) throw new Exception("Informe o valor a baixar.");
        if (j.signum() < 0 || m.signum() < 0 || d.signum() < 0) throw new Exception("Juros, multa e desconto não podem ser negativos.");
        BigDecimal total = principal.add(j).add(m).subtract(d);
        if (total.signum() < 0) throw new Exception("O desconto é maior que o valor pago.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                baixarNaConexao(c, tituloId, data, principal, j, m, d, total, forma, observacao, usuario, contaId);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Registra a baixa na conexao/transacao de quem chama (sem commit). */
    public static void baixarNaConexao(Connection c, int tituloId, Date data, BigDecimal principal, BigDecimal j, BigDecimal m, BigDecimal d,
                                       BigDecimal total, String forma, String observacao, String usuario) throws Exception {
        baixarNaConexao(c, tituloId, data, principal, j, m, d, total, forma, observacao, usuario, 0);
    }

    public static void baixarNaConexao(Connection c, int tituloId, Date data, BigDecimal principal, BigDecimal j, BigDecimal m, BigDecimal d,
                                       BigDecimal total, String forma, String observacao, String usuario, int contaId) throws Exception {
        BigDecimal valor, pago;
        try (PreparedStatement ps = c.prepareStatement("SELECT valor, valor_pago, status FROM fin_titulo WHERE id = ? FOR UPDATE")) {
            ps.setInt(1, tituloId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new Exception("Título não encontrado.");
                valor = rs.getBigDecimal(1);
                pago = rs.getBigDecimal(2);
                String st = rs.getString(3);
                if (Titulo.CANCELADO.equals(st)) throw new Exception("O título está CANCELADO.");
                if (Titulo.PAGO.equals(st)) throw new Exception("O título já está quitado.");
            }
        }
        BigDecimal saldo = valor.subtract(pago);
        if (principal.compareTo(saldo) > 0) throw new Exception("O valor a baixar (" + principal + ") é maior que o saldo (" + saldo + ").");
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fin_baixa (titulo_id, data_pagamento, valor, juros, multa, desconto, "
                + "valor_total, forma, observacao, usuario, conta_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, tituloId);
            ps.setDate(2, new java.sql.Date(data.getTime()));
            ps.setBigDecimal(3, principal);
            ps.setBigDecimal(4, j);
            ps.setBigDecimal(5, m);
            ps.setBigDecimal(6, d);
            ps.setBigDecimal(7, total);
            ps.setString(8, vazioNulo(forma));
            ps.setString(9, corta(observacao, 255));
            ps.setString(10, corta(usuario, 40));
            if (contaId > 0) ps.setInt(11, contaId); else ps.setNull(11, java.sql.Types.INTEGER);
            ps.executeUpdate();
        }
        BigDecimal novoPago = pago.add(principal);
        try (PreparedStatement ps = c.prepareStatement("UPDATE fin_titulo SET valor_pago = ?, status = ? WHERE id = ?")) {
            ps.setBigDecimal(1, novoPago);
            ps.setString(2, novoPago.compareTo(valor) >= 0 ? Titulo.PAGO : Titulo.PARCIAL);
            ps.setInt(3, tituloId);
            ps.executeUpdate();
        }
    }

    /** Baixas do titulo: {id, data, principal, juros, multa, desconto, total, forma, usuario, estornada, observacao}. */
    public List<Object[]> baixas(int tituloId) throws Exception {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT id, data_pagamento, valor, juros, multa, desconto, valor_total, forma, usuario, estornada, "
                        + "COALESCE(IF(estornada = 1, CONCAT('ESTORNADA por ', COALESCE(estorno_usuario, ''), ': ', COALESCE(estorno_motivo, '')), observacao), '') "
                        + "FROM fin_baixa WHERE titulo_id = ? ORDER BY data_pagamento, id")) {
            ps.setInt(1, tituloId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    l.add(new Object[]{rs.getInt(1), rs.getDate(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5),
                            rs.getBigDecimal(6), rs.getBigDecimal(7), nv(rs.getString(8)), nv(rs.getString(9)), rs.getBoolean(10), rs.getString(11)});
                }
            }
        }
        return l;
    }

    /** Estorna uma baixa: o valor volta para o saldo do titulo. */
    public void estornarBaixa(int baixaId, String motivo, String usuario) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int tituloId;
                BigDecimal principal;
                try (PreparedStatement ps = c.prepareStatement("SELECT titulo_id, valor, estornada FROM fin_baixa WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, baixaId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new Exception("Pagamento não encontrado.");
                        if (rs.getBoolean(3)) throw new Exception("Este pagamento já foi estornado.");
                        tituloId = rs.getInt(1);
                        principal = rs.getBigDecimal(2);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("SELECT valor_pago FROM fin_titulo WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, tituloId);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE fin_baixa SET estornada = 1, estorno_motivo = ?, estorno_usuario = ? WHERE id = ?")) {
                    ps.setString(1, corta(motivo, 255));
                    ps.setString(2, corta(usuario, 40));
                    ps.setInt(3, baixaId);
                    ps.executeUpdate();
                }
                // o MySQL avalia o SET da esquerda para a direita: o status vem ANTES para ainda ler o valor_pago antigo
                try (PreparedStatement ps = c.prepareStatement("UPDATE fin_titulo SET status = IF(GREATEST(valor_pago - ?, 0) = 0, 'ABERTO', 'PARCIAL'), "
                        + "valor_pago = GREATEST(valor_pago - ?, 0) WHERE id = ?")) {
                    ps.setBigDecimal(1, principal);
                    ps.setBigDecimal(2, principal);
                    ps.setInt(3, tituloId);
                    ps.executeUpdate();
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

    /**
     * Cancela os titulos gerados por um documento (origem + id) na conexao de quem chama: estorna as baixas
     * ainda validas e marca os titulos como CANCELADO. Devolve quantos titulos foram cancelados.
     */
    public static int cancelarOrigem(Connection c, String origem, int origemId, String motivo, String usuario) throws Exception {
        garantirEstrutura(c);
        try (PreparedStatement ps = c.prepareStatement("UPDATE fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id SET b.estornada = 1, "
                + "b.estorno_motivo = ?, b.estorno_usuario = ? WHERE t.origem = ? AND t.origem_id = ? AND b.estornada = 0")) {
            ps.setString(1, corta(motivo, 255));
            ps.setString(2, corta(usuario, 40));
            ps.setString(3, origem);
            ps.setInt(4, origemId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE fin_titulo SET status = 'CANCELADO', valor_pago = 0, "
                + "observacao = LEFT(CONCAT('CANCELADO por ', ?, ': ', ?, IF(observacao IS NULL OR observacao = '', '', CONCAT(' | ', observacao))), 255) "
                + "WHERE origem = ? AND origem_id = ? AND status <> 'CANCELADO'")) {
            ps.setString(1, corta(usuario, 40));
            ps.setString(2, motivo == null ? "" : motivo);
            ps.setString(3, origem);
            ps.setInt(4, origemId);
            return ps.executeUpdate();
        }
    }

    // =====================================================================
    // FLUXO DE CAIXA
    // =====================================================================

    /** Uma linha do fluxo: o dia e os valores previstos (saldo dos titulos em aberto) e realizados (baixas). */
    public static class DiaFluxo {
        public Date data;
        public BigDecimal aReceber = BigDecimal.ZERO, aPagar = BigDecimal.ZERO, recebido = BigDecimal.ZERO, pago = BigDecimal.ZERO;
        public BigDecimal saldoDia() { return aReceber.add(recebido).subtract(aPagar).subtract(pago); }
    }

    /** Resultado do fluxo: atrasados (vencidos antes do periodo) e os dias do periodo. */
    public static class Fluxo {
        public BigDecimal atrasadoReceber = BigDecimal.ZERO, atrasadoPagar = BigDecimal.ZERO;
        public final List<DiaFluxo> dias = new ArrayList<>();
    }

    public Fluxo fluxo(Date de, Date ate) throws Exception {
        Fluxo f = new Fluxo();
        Map<Long, DiaFluxo> mapa = new TreeMap<>();
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT tipo, COALESCE(SUM(valor - valor_pago), 0) FROM fin_titulo "
                    + "WHERE status IN ('ABERTO','PARCIAL') AND vencimento < ? GROUP BY tipo")) {
                ps.setDate(1, new java.sql.Date(de.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (Titulo.RECEBER.equals(rs.getString(1))) f.atrasadoReceber = z(rs.getBigDecimal(2));
                        else f.atrasadoPagar = z(rs.getBigDecimal(2));
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT vencimento, tipo, SUM(valor - valor_pago) FROM fin_titulo "
                    + "WHERE status IN ('ABERTO','PARCIAL') AND vencimento BETWEEN ? AND ? GROUP BY vencimento, tipo")) {
                ps.setDate(1, new java.sql.Date(de.getTime()));
                ps.setDate(2, new java.sql.Date(ate.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        DiaFluxo d = dia(mapa, rs.getDate(1));
                        if (Titulo.RECEBER.equals(rs.getString(2))) d.aReceber = z(rs.getBigDecimal(3)); else d.aPagar = z(rs.getBigDecimal(3));
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT b.data_pagamento, t.tipo, SUM(b.valor_total) FROM fin_baixa b "
                    + "JOIN fin_titulo t ON t.id = b.titulo_id WHERE b.estornada = 0 AND b.data_pagamento BETWEEN ? AND ? "
                    + "GROUP BY b.data_pagamento, t.tipo")) {
                ps.setDate(1, new java.sql.Date(de.getTime()));
                ps.setDate(2, new java.sql.Date(ate.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        DiaFluxo d = dia(mapa, rs.getDate(1));
                        if (Titulo.RECEBER.equals(rs.getString(2))) d.recebido = z(rs.getBigDecimal(3)); else d.pago = z(rs.getBigDecimal(3));
                    }
                }
            }
        }
        f.dias.addAll(mapa.values());
        return f;
    }

    private static DiaFluxo dia(Map<Long, DiaFluxo> m, Date d) {
        return m.computeIfAbsent(d.getTime(), k -> {
            DiaFluxo x = new DiaFluxo();
            x.data = d;
            return x;
        });
    }

    /**
     * Valor por categoria no periodo (para o grafico): previsto (saldo em aberto com vencimento no periodo)
     * + realizado (pagamentos/recebimentos no periodo). Maior primeiro.
     */
    public Map<String, BigDecimal> porCategoria(String tipo, Date de, Date ate) throws Exception {
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT cat, SUM(v) tot FROM ("
                + "SELECT COALESCE(NULLIF(categoria, ''), '(sem categoria)') cat, valor - valor_pago v FROM fin_titulo "
                + "WHERE tipo = ? AND status IN ('ABERTO','PARCIAL') AND vencimento BETWEEN ? AND ? "
                + "UNION ALL SELECT COALESCE(NULLIF(t.categoria, ''), '(sem categoria)'), b.valor_total FROM fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id "
                + "WHERE t.tipo = ? AND b.estornada = 0 AND b.data_pagamento BETWEEN ? AND ?) x GROUP BY cat HAVING SUM(v) > 0 ORDER BY tot DESC")) {
            ps.setString(1, tipo);
            ps.setDate(2, new java.sql.Date(de.getTime()));
            ps.setDate(3, new java.sql.Date(ate.getTime()));
            ps.setString(4, tipo);
            ps.setDate(5, new java.sql.Date(de.getTime()));
            ps.setDate(6, new java.sql.Date(ate.getTime()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put(rs.getString(1), z(rs.getBigDecimal(2)));
            }
        }
        return m;
    }

    /** Aviso do rodape (contas a pagar): quantidade e valor vencidos, que vencem hoje e nos proximos dias. */
    public static class Alerta {
        public int vencidos, hoje, proximos;
        public BigDecimal valorVencidos = BigDecimal.ZERO, valorHoje = BigDecimal.ZERO, valorProximos = BigDecimal.ZERO;
        public int dias;

        public boolean tem() { return vencidos + hoje + proximos > 0; }
    }

    /** Titulos em aberto do tipo vencidos, vencendo hoje e nos proximos 'dias' dias (sem contar hoje). */
    public Alerta alerta(String tipo, int dias) throws Exception {
        Alerta a = new Alerta();
        a.dias = dias;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT "
                + "SUM(vencimento < CURDATE()), COALESCE(SUM(IF(vencimento < CURDATE(), valor - valor_pago, 0)), 0), "
                + "SUM(vencimento = CURDATE()), COALESCE(SUM(IF(vencimento = CURDATE(), valor - valor_pago, 0)), 0), "
                + "SUM(vencimento > CURDATE() AND vencimento <= DATE_ADD(CURDATE(), INTERVAL ? DAY)), "
                + "COALESCE(SUM(IF(vencimento > CURDATE() AND vencimento <= DATE_ADD(CURDATE(), INTERVAL ? DAY), valor - valor_pago, 0)), 0) "
                + "FROM fin_titulo WHERE tipo = ? AND status IN ('ABERTO','PARCIAL') AND vencimento <= DATE_ADD(CURDATE(), INTERVAL ? DAY)")) {
            ps.setInt(1, dias);
            ps.setInt(2, dias);
            ps.setString(3, tipo);
            ps.setInt(4, dias);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    a.vencidos = rs.getInt(1);
                    a.valorVencidos = z(rs.getBigDecimal(2));
                    a.hoje = rs.getInt(3);
                    a.valorHoje = z(rs.getBigDecimal(4));
                    a.proximos = rs.getInt(5);
                    a.valorProximos = z(rs.getBigDecimal(6));
                }
            }
        }
        return a;
    }

    /** Totais para o rodape: {em aberto, vencido, vence em 7 dias} do tipo. */
    public BigDecimal[] resumo(String tipo) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT "
                + "COALESCE(SUM(valor - valor_pago), 0), "
                + "COALESCE(SUM(IF(vencimento < CURDATE(), valor - valor_pago, 0)), 0), "
                + "COALESCE(SUM(IF(vencimento BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL 7 DAY), valor - valor_pago, 0)), 0) "
                + "FROM fin_titulo WHERE tipo = ? AND status IN ('ABERTO','PARCIAL')")) {
            ps.setString(1, tipo);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new BigDecimal[]{z(rs.getBigDecimal(1)), z(rs.getBigDecimal(2)), z(rs.getBigDecimal(3))};
            }
        }
    }

    // =====================================================================
    private static Titulo ler(ResultSet rs) throws Exception {
        Titulo t = new Titulo();
        t.id = rs.getInt("id");
        t.tipo = rs.getString("tipo");
        t.documento = nv(rs.getString("documento"));
        t.parcela = rs.getInt("parcela");
        t.totalParcelas = rs.getInt("total_parcelas");
        t.clienteId = rs.getInt("cliente_id");
        t.cpfCnpj = nv(rs.getString("cpf_cnpj"));
        t.pessoa = nv(rs.getString("pessoa"));
        t.descricao = nv(rs.getString("descricao"));
        t.categoria = nv(rs.getString("categoria"));
        t.emissao = rs.getDate("emissao");
        t.vencimento = rs.getDate("vencimento");
        t.valor = z(rs.getBigDecimal("valor"));
        t.valorPago = z(rs.getBigDecimal("valor_pago"));
        t.status = nv(rs.getString("status"));
        t.forma = nv(rs.getString("forma"));
        t.origem = nv(rs.getString("origem"));
        t.origemId = rs.getInt("origem_id");
        t.observacao = nv(rs.getString("observacao"));
        t.usuario = nv(rs.getString("usuario"));
        Timestamp cr = util.DataBanco.ler(rs, "criado_em");
        t.criadoEm = cr;
        try {
            t.planoContaId = rs.getInt("plano_conta_id");
            t.centroCustoId = rs.getInt("centro_custo_id");
        } catch (Exception ignorado) { }
        return t;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static BigDecimal z(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    static String vazioNulo(String s) { return s == null || s.trim().isEmpty() ? null : s.trim(); }

    static String corta(String s, int max) {
        if (s == null) return null;
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Usado so para manter a ordem de insercao em mapas auxiliares. */
    static <K, V> Map<K, V> mapa() { return new LinkedHashMap<>(); }
}
