package financeiro;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gerencial (1.9): graficos e relatorios de vendas, vendas por operador, metas, sugestao de compras
 * (abaixo do minimo), plano de contas + centro de custo e DRE gerencial.
 *
 *   plano_conta    - plano de contas gerencial (codigo hierarquico 1, 1.1, 3.2.1...; R receita / D despesa)
 *   centro_custo   - centros de custo
 *   fin_categoria.plano_conta_id - cada categoria do financeiro aponta para uma conta do plano
 *   fin_titulo.plano_conta_id / centro_custo_id
 *   meta           - meta de vendas do mes (usuario '' = meta geral da loja)
 */
public class GerencialDAO {

    private static boolean estrutura;

    /** 1.34.0: vendas do NewSystem (tabela vendas) que valem no DRE: todas menos as canceladas. */
    static final String VENDA_OK = "COALESCE(p.status, '') <> 'CANCELADA'";
    static final String DATA_VENDA = "p.data_venda";
    /** Custo da venda: quantidade x custo atual do produto (produtos.custo). */
    static final String CUSTO_ITENS = "SELECT SUM(i.quantidade * COALESCE(pr.custo, 0)) FROM itens_venda i"
            + " JOIN produtos pr ON pr.controle = CAST(i.codigo_produto AS UNSIGNED) WHERE i.venda_id = p.id";

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estrutura) return;
        boolean sementes;
        try (Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'plano_conta'")) {
                rs.next();
                sementes = rs.getInt(1) == 0;
            }
            st.execute("CREATE TABLE IF NOT EXISTS plano_conta ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, codigo VARCHAR(20) NOT NULL, nome VARCHAR(80) NOT NULL,"
                    + " tipo CHAR(1) NOT NULL, analitica TINYINT(1) NOT NULL DEFAULT 1, ativo TINYINT(1) NOT NULL DEFAULT 1,"
                    + " UNIQUE KEY uk_plano_codigo (codigo)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS centro_custo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, codigo VARCHAR(10) NOT NULL, nome VARCHAR(60) NOT NULL, ativo TINYINT(1) NOT NULL DEFAULT 1,"
                    + " UNIQUE KEY uk_cc_codigo (codigo)) ENGINE=InnoDB");
        }
        Migracao.coluna(c, "fin_categoria", "plano_conta_id", "INT NULL");
        Migracao.coluna(c, "fin_titulo", "plano_conta_id", "INT NULL");
        Migracao.coluna(c, "fin_titulo", "centro_custo_id", "INT NULL");
        try {
            cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c);   // vendas.status (CANCELADA)
        } catch (Exception semCancelamento) { }
        if (sementes) semear(c);
        estrutura = true;
    }

    /** Plano de contas padrao (o usuario pode alterar em CT01) e o vinculo com as categorias que ja existem. */
    private static void semear(Connection c) throws Exception {
        String[][] p = {
                {"1", "RECEITAS", "R", "0"},
                {"1.1", "Receita de vendas de mercadorias", "R", "1"},
                {"1.2", "Receita de serviços", "R", "1"},
                {"1.9", "Outras receitas", "R", "1"},
                {"2", "CUSTOS", "D", "0"},
                {"2.1", "Custo das mercadorias vendidas / compras", "D", "1"},
                {"3", "DESPESAS OPERACIONAIS", "D", "0"},
                {"3.1", "Pessoal (salários e encargos)", "D", "1"},
                {"3.2", "Ocupação", "D", "0"},
                {"3.2.1", "Aluguel", "D", "1"},
                {"3.2.2", "Energia, água e telefone", "D", "1"},
                {"3.3", "Serviços de terceiros", "D", "1"},
                {"3.4", "Manutenção", "D", "1"},
                {"3.5", "Material de uso e consumo", "D", "1"},
                {"3.9", "Outras despesas", "D", "1"},
                {"4", "DESPESAS FINANCEIRAS E IMPOSTOS", "D", "0"},
                {"4.1", "Impostos e taxas", "D", "1"},
                {"4.2", "Despesas bancárias", "D", "1"},
                {"9", "NÃO CLASSIFICADO", "D", "0"},
                {"9.1", "Receitas sem conta", "R", "1"},
                {"9.2", "Despesas sem conta", "D", "1"}};
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO plano_conta (codigo, nome, tipo, analitica) VALUES (?,?,?,?)")) {
            for (String[] x : p) {
                ps.setString(1, x[0]);
                ps.setString(2, x[1]);
                ps.setString(3, x[2]);
                ps.setBoolean(4, "1".equals(x[3]));
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (Statement st = c.createStatement()) {
            st.execute("INSERT IGNORE INTO centro_custo (codigo, nome) VALUES ('01', 'LOJA / VENDAS'), ('02', 'ADMINISTRATIVO')");
        }
        String[][] mapa = {{"Vendas", "1.1"}, {"Serviços prestados", "1.2"}, {"Outras receitas", "1.9"}, {"Fornecedores (mercadorias)", "2.1"},
                {"Salários e encargos", "3.1"}, {"Aluguel", "3.2.1"}, {"Energia / água / telefone", "3.2.2"}, {"Serviços de terceiros", "3.3"},
                {"Manutenção", "3.4"}, {"Material de uso e consumo", "3.5"}, {"Outras despesas", "3.9"}, {"Impostos e taxas", "4.1"},
                {"Despesas bancárias", "4.2"}};
        try (PreparedStatement ps = c.prepareStatement("UPDATE fin_categoria SET plano_conta_id = (SELECT id FROM plano_conta WHERE codigo = ?) "
                + "WHERE nome = ? AND plano_conta_id IS NULL")) {
            for (String[] m : mapa) {
                ps.setString(1, m[1]);
                ps.setString(2, m[0]);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static Connection conexao() throws Exception {
        Connection c = Conexao.getConexao();
        garantirEstrutura(c);
        return c;
    }

    static java.sql.Date d(Date x) { return new java.sql.Date(x.getTime()); }

    static BigDecimal z(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    // =====================================================================
    // PLANO DE CONTAS E CENTRO DE CUSTO
    // =====================================================================

    public static class Conta {
        public int id;
        public String codigo = "", nome = "", tipo = "D";
        public boolean analitica = true, ativo = true;

        public int nivel() { return codigo.split("\\.").length; }

        @Override public String toString() { return codigo + " - " + nome; }
    }

    public static class Centro {
        public int id;
        public String codigo = "", nome = "";
        public boolean ativo = true;

        @Override public String toString() { return codigo + " - " + nome; }
    }

    public List<Conta> planoContas(boolean somenteAtivas) throws Exception {
        List<Conta> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT id, codigo, nome, tipo, analitica, ativo FROM plano_conta"
                + (somenteAtivas ? " WHERE ativo = 1" : ""));
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Conta x = new Conta();
                x.id = rs.getInt(1);
                x.codigo = rs.getString(2);
                x.nome = rs.getString(3);
                x.tipo = rs.getString(4);
                x.analitica = rs.getBoolean(5);
                x.ativo = rs.getBoolean(6);
                l.add(x);
            }
        }
        l.sort((a, b) -> compararCodigo(a.codigo, b.codigo));
        return l;
    }

    /** Ordena 1, 1.1, 1.2, 1.10, 2 ... numericamente por nivel. */
    public static int compararCodigo(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            int c;
            try {
                c = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            } catch (NumberFormatException e) {
                c = x[i].compareTo(y[i]);
            }
            if (c != 0) return c;
        }
        return Integer.compare(x.length, y.length);
    }

    public void salvarConta(Conta x) throws Exception {
        if (!x.codigo.matches("\\d+(\\.\\d+)*")) throw new Exception("Código inválido: use números separados por ponto (ex.: 3.2.1).");
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM plano_conta WHERE codigo = ? AND id <> ?")) {
                ps.setString(1, x.codigo);
                ps.setInt(2, x.id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) throw new Exception("Já existe conta com o código " + x.codigo + ".");
                }
            }
            String campos = "codigo=?, nome=?, tipo=?, analitica=?, ativo=?";
            try (PreparedStatement ps = c.prepareStatement(x.id == 0 ? "INSERT INTO plano_conta SET " + campos : "UPDATE plano_conta SET " + campos + " WHERE id = ?")) {
                ps.setString(1, x.codigo);
                ps.setString(2, x.nome.length() > 80 ? x.nome.substring(0, 80) : x.nome);
                ps.setString(3, x.tipo);
                ps.setBoolean(4, x.analitica);
                ps.setBoolean(5, x.ativo);
                if (x.id != 0) ps.setInt(6, x.id);
                ps.executeUpdate();
            }
        }
    }

    public List<Centro> centros(boolean somenteAtivos) throws Exception {
        List<Centro> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT id, codigo, nome, ativo FROM centro_custo"
                + (somenteAtivos ? " WHERE ativo = 1" : "") + " ORDER BY codigo");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Centro x = new Centro();
                x.id = rs.getInt(1);
                x.codigo = rs.getString(2);
                x.nome = rs.getString(3);
                x.ativo = rs.getBoolean(4);
                l.add(x);
            }
        }
        return l;
    }

    public void salvarCentro(Centro x) throws Exception {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM centro_custo WHERE codigo = ? AND id <> ?")) {
                ps.setString(1, x.codigo);
                ps.setInt(2, x.id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) throw new Exception("Já existe centro de custo com o código " + x.codigo + ".");
                }
            }
            String campos = "codigo=?, nome=?, ativo=?";
            try (PreparedStatement ps = c.prepareStatement(x.id == 0 ? "INSERT INTO centro_custo SET " + campos : "UPDATE centro_custo SET " + campos + " WHERE id = ?")) {
                ps.setString(1, x.codigo);
                ps.setString(2, x.nome.toUpperCase());
                ps.setBoolean(3, x.ativo);
                if (x.id != 0) ps.setInt(4, x.id);
                ps.executeUpdate();
            }
        }
    }

    /** Categorias do financeiro e a conta do plano de cada uma: {tipo, categoria, plano_conta_id (0 = sem)}. */
    public List<Object[]> categoriasPlano() throws Exception {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT tipo, nome, COALESCE(plano_conta_id, 0) FROM fin_categoria ORDER BY tipo DESC, nome");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) l.add(new Object[]{rs.getString(1), rs.getString(2), rs.getInt(3)});
        }
        return l;
    }

    public void vincularCategoria(String tipo, String categoria, int planoContaId) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE fin_categoria SET plano_conta_id = ? WHERE tipo = ? AND nome = ?")) {
            if (planoContaId > 0) ps.setInt(1, planoContaId); else ps.setNull(1, java.sql.Types.INTEGER);
            ps.setString(2, tipo);
            ps.setString(3, categoria);
            ps.executeUpdate();
        }
    }

    // =====================================================================
    // DRE GERENCIAL
    // =====================================================================

    /** Linha do DRE: conta + valor por coluna (coluna 0 = total; depois um por centro de custo e "sem centro"). */
    public static class LinhaDre {
        public String codigo, nome, tipo;
        public boolean analitica;
        public BigDecimal[] valores;
        public String nota = "";

        public int nivel() { return codigo.split("\\.").length; }
    }

    public static class Dre {
        public final List<LinhaDre> linhas = new ArrayList<>();
        public final List<String> colunas = new ArrayList<>();
        /** Id do centro de custo de cada coluna a partir da 1 (0 = "Sem centro"). Vazio quando nao ha colunas por centro. */
        public final List<Integer> centroIds = new ArrayList<>();
        public BigDecimal[] receitas, custos, despesas, lucroBruto, resultado;
        public BigDecimal vendasPdv = BigDecimal.ZERO, cmv = BigDecimal.ZERO, comprasMercadorias = BigDecimal.ZERO;
        public String regime = "", custo = "";
        public int vendasQtd;
    }

    /**
     * DRE gerencial do periodo.
     * @param caixa true = regime de caixa (pagamentos/recebimentos pela data da baixa); false = competencia (pelo vencimento)
     * @param usarCmv true = custo pelo CMV (custo atual x quantidade vendida) e as compras de mercadoria (2.1) ficam so como informacao;
     *                false = custo pelas compras lancadas no 2.1
     * @param porCentro colunas por centro de custo
     * Vendas do PDV (pre-vendas finalizadas) entram como receita 1.1 pela data da venda; contas a receber geradas
     * de pre-venda NAO entram de novo (ja estao na venda).
     */
    public Dre dre(Date de, Date ate, boolean caixa, boolean usarCmv, boolean porCentro) throws Exception {
        Dre r = new Dre();
        r.regime = caixa ? "Regime de caixa (pelo pagamento / recebimento)" : "Regime de competência (pelo vencimento)";
        r.custo = usarCmv ? "Custo = CMV (quantidade vendida x custo atual do produto)" : "Custo = compras de mercadorias lançadas";
        List<Conta> plano = planoContas(false);
        List<Centro> centros = porCentro ? centros(false) : new ArrayList<>();
        r.colunas.add("Total");
        for (Centro cc : centros) { r.colunas.add(cc.codigo + " " + cc.nome); r.centroIds.add(cc.id); }
        if (porCentro) { r.colunas.add("Sem centro"); r.centroIds.add(0); }
        int nc = r.colunas.size();
        Map<String, LinhaDre> porCodigo = new LinkedHashMap<>();
        for (Conta x : plano) {
            LinhaDre l = new LinhaDre();
            l.codigo = x.codigo;
            l.nome = x.nome;
            l.tipo = x.tipo;
            l.analitica = x.analitica;
            l.valores = zeros(nc);
            porCodigo.put(x.codigo, l);
        }
        Map<Integer, String> idParaCodigo = new LinkedHashMap<>();
        for (Conta x : plano) idParaCodigo.put(x.id, x.codigo);
        Map<Integer, Integer> colCentro = new LinkedHashMap<>();
        for (int i = 0; i < centros.size(); i++) colCentro.put(centros.get(i).id, i + 1);

        try (Connection c = conexao()) {
            // ---------- vendas do PDV (sempre pela data da venda) -> 1.1; CMV -> 2.1
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(p.valor_total), 0), COUNT(*) FROM vendas p WHERE " + VENDA_OK
                    + " AND " + DATA_VENDA + " >= ? AND " + DATA_VENDA + " < DATE_ADD(?, INTERVAL 1 DAY)")) {
                ps.setDate(1, d(de));
                ps.setDate(2, d(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    r.vendasPdv = z(rs.getBigDecimal(1));
                    r.vendasQtd = rs.getInt(2);
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(i.quantidade * COALESCE(pr.custo, 0)), 0) FROM itens_venda i JOIN vendas p ON p.id = i.venda_id "
                    + "JOIN produtos pr ON pr.controle = CAST(i.codigo_produto AS UNSIGNED) WHERE " + VENDA_OK + " AND " + DATA_VENDA + " >= ? AND " + DATA_VENDA + " < DATE_ADD(?, INTERVAL 1 DAY)")) {
                ps.setDate(1, d(de));
                ps.setDate(2, d(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    r.cmv = z(rs.getBigDecimal(1)).setScale(2, RoundingMode.HALF_UP);
                }
            }
            int semCentro = porCentro ? nc - 1 : 0;
            somar(porCodigo, "1.1", r.vendasPdv, 0, semCentro);
            if (usarCmv) {
                somar(porCodigo, "2.1", r.cmv, 0, semCentro);
                LinhaDre l = porCodigo.get("2.1");
                if (l != null) l.nota = "CMV estimado";
            }
            // ---------- titulos (exceto receber gerado de pre-venda)
            String sql = caixa
                    ? "SELECT t.tipo, COALESCE(t.plano_conta_id, cat.plano_conta_id) pc, t.centro_custo_id, SUM(b.valor_total) v, (t.origem = 'DEVOLUCAO') dev FROM fin_baixa b "
                    + "JOIN fin_titulo t ON t.id = b.titulo_id LEFT JOIN fin_categoria cat ON cat.tipo = t.tipo AND cat.nome = t.categoria "
                    + "WHERE b.estornada = 0 AND b.data_pagamento BETWEEN ? AND ? AND NOT (t.tipo = 'R' AND t.origem = 'PRE_VENDA') GROUP BY t.tipo, pc, t.centro_custo_id, dev"
                    : "SELECT t.tipo, COALESCE(t.plano_conta_id, cat.plano_conta_id) pc, t.centro_custo_id, SUM(t.valor) v, (t.origem = 'DEVOLUCAO') dev FROM fin_titulo t "
                    + "LEFT JOIN fin_categoria cat ON cat.tipo = t.tipo AND cat.nome = t.categoria "
                    + "WHERE t.status <> 'CANCELADO' AND t.vencimento BETWEEN ? AND ? AND NOT (t.tipo = 'R' AND t.origem = 'PRE_VENDA') GROUP BY t.tipo, pc, t.centro_custo_id, dev";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDate(1, d(de));
                ps.setDate(2, d(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String tipo = rs.getString(1);
                        int pc = rs.getInt(2);
                        int cc = rs.getInt(3);
                        BigDecimal v = z(rs.getBigDecimal(4));
                        String cod = idParaCodigo.get(pc);
                        LinhaDre alvo = cod == null ? null : porCodigo.get(cod);
                        if (alvo == null || !alvo.analitica) cod = "R".equals(tipo) ? "9.1" : "9.2";
                        if ("R".equals(tipo) && rs.getBoolean(5)) {
                            // credito de devolucao de compra: diminui as compras / custo (2.1), nao e receita
                            tipo = "P";
                            cod = "2.1";
                            v = v.negate();
                        }
                        int col = !porCentro ? 0 : colCentro.getOrDefault(cc, semCentro);
                        if (usarCmv && "2.1".equals(cod) && "P".equals(tipo)) {     // compras de mercadoria viram estoque
                            r.comprasMercadorias = r.comprasMercadorias.add(v);
                            continue;
                        }
                        somar(porCodigo, cod, v, col, semCentro);
                    }
                }
            }
        }
        // ---------- sobe os valores para as contas sinteticas (pais)
        List<LinhaDre> todas = new ArrayList<>(porCodigo.values());
        for (LinhaDre l : todas) {
            if (!l.analitica) l.valores = zeros(nc);
        }
        for (LinhaDre l : todas) {
            if (!l.analitica) continue;
            String cod = l.codigo;
            while (cod.contains(".")) {
                cod = cod.substring(0, cod.lastIndexOf('.'));
                LinhaDre pai = porCodigo.get(cod);
                if (pai != null && !pai.analitica) for (int i = 0; i < nc; i++) pai.valores[i] = pai.valores[i].add(l.valores[i]);
            }
        }
        r.receitas = zeros(nc);
        r.custos = zeros(nc);
        r.despesas = zeros(nc);
        for (LinhaDre l : todas) {
            if (!l.analitica) continue;
            BigDecimal[] destino = "R".equals(l.tipo) ? r.receitas : l.codigo.startsWith("2") || l.codigo.equals("2") ? r.custos : r.despesas;
            for (int i = 0; i < nc; i++) destino[i] = destino[i].add(l.valores[i]);
        }
        r.lucroBruto = zeros(nc);
        r.resultado = zeros(nc);
        for (int i = 0; i < nc; i++) {
            r.lucroBruto[i] = r.receitas[i].subtract(r.custos[i]);
            r.resultado[i] = r.lucroBruto[i].subtract(r.despesas[i]);
        }
        // so as linhas com valor (e os seus pais)
        for (LinhaDre l : todas) {
            boolean temValor = false;
            for (BigDecimal v : l.valores) temValor |= v.signum() != 0;
            if (temValor || l.nivel() == 1 && !l.codigo.equals("9")) r.linhas.add(l);
        }
        return r;
    }

    // =====================================================================
    // DRE - DETALHAMENTO DA CONTA (clique na linha do DRE)
    // =====================================================================

    /** Um registro que compoe o valor de uma linha do DRE: baixa/titulo (pagar ou receber) ou venda do PDV. */
    public static class RegistroDre {
        /** P = contas a pagar, R = contas a receber, V = venda do PDV (pre-venda), C = CMV de uma venda do PDV. */
        public String tipo = "P";
        public int tituloId, baixaId, preVendaId;
        public Date data, vencimento;
        public String pessoa = "", documento = "", descricao = "", categoria = "", origem = "", conta = "", parcela = "";
        /** Valor com o mesmo sinal usado no DRE (soma dos registros = valor da linha). */
        public BigDecimal valor = BigDecimal.ZERO;

        public boolean titulo() { return tituloId > 0; }
    }

    /**
     * Registros que formam o valor de uma linha do DRE, com a MESMA regra de classificacao de {@link #dre}.
     * Conta sintetica (pai) traz os registros de todas as contas filhas.
     * @param centroFiltro -1 = todos; 0 = "sem centro"; >0 = id do centro de custo (coluna escolhida no DRE por centro)
     */
    public List<RegistroDre> detalheConta(String codigo, Date de, Date ate, boolean caixa, boolean usarCmv, int centroFiltro) throws Exception {
        List<RegistroDre> out = new ArrayList<>();
        List<Conta> plano = planoContas(false);
        Map<Integer, Conta> porId = new LinkedHashMap<>();
        Map<String, Conta> porCod = new LinkedHashMap<>();
        for (Conta x : plano) { porId.put(x.id, x); porCod.put(x.codigo, x); }
        java.util.Set<Integer> centrosConhecidos = new java.util.HashSet<>();
        for (Centro cc : centros(false)) centrosConhecidos.add(cc.id);
        String prefixo = codigo + ".";

        try (Connection c = conexao()) {
            // ---------- vendas do PDV (1.1) e CMV (2.1): so entram no "sem centro" quando ha filtro por centro
            boolean pdvEntra = centroFiltro <= 0;
            boolean venda = pdvEntra && ("1.1".equals(codigo) || "1".equals(codigo));
            boolean cmv = pdvEntra && usarCmv && ("2.1".equals(codigo) || "2".equals(codigo));
            if (venda || cmv) {
                String sql = "SELECT p.id, " + DATA_VENDA + " dt, COALESCE(p.nome_cliente, ''), p.forma_pagamento, p.valor_total, "
                        + "COALESCE((" + CUSTO_ITENS + "), 0) "
                        + "FROM vendas p WHERE " + VENDA_OK
                        + " AND " + DATA_VENDA + " >= ? AND " + DATA_VENDA + " < DATE_ADD(?, INTERVAL 1 DAY) ORDER BY dt, p.id";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setDate(1, d(de));
                    ps.setDate(2, d(ate));
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            if (venda) {
                                RegistroDre x = new RegistroDre();
                                x.tipo = "V";
                                x.preVendaId = rs.getInt(1);
                                x.data = util.DataBanco.ler(rs, 2);
                                x.vencimento = x.data;
                                x.pessoa = rs.getString(3);
                                x.documento = "Pedido " + x.preVendaId;
                                x.descricao = "Venda - " + rs.getString(4);
                                x.origem = "PDV";
                                x.conta = "1.1";
                                x.valor = z(rs.getBigDecimal(5));
                                out.add(x);
                            }
                            if (cmv) {
                                RegistroDre x = new RegistroDre();
                                x.tipo = "C";
                                x.preVendaId = rs.getInt(1);
                                x.data = util.DataBanco.ler(rs, 2);
                                x.vencimento = x.data;
                                x.pessoa = rs.getString(3);
                                x.documento = "Pedido " + x.preVendaId;
                                x.descricao = "CMV estimado (qtd x custo atual)";
                                x.origem = "PDV";
                                x.conta = "2.1";
                                x.valor = z(rs.getBigDecimal(6)).setScale(2, RoundingMode.HALF_UP);
                                out.add(x);
                            }
                        }
                    }
                }
            }
            // ---------- titulos / baixas: mesmo filtro do DRE, uma linha por baixa (caixa) ou por titulo (competencia)
            String sql = caixa
                    ? "SELECT t.id, t.tipo, COALESCE(t.plano_conta_id, cat.plano_conta_id) pc, t.centro_custo_id, b.valor_total v, (t.origem = 'DEVOLUCAO') dev, "
                    + "b.data_pagamento dt, b.id baixa, t.vencimento, t.pessoa, t.documento, t.descricao, t.categoria, t.origem, t.origem_id, t.parcela, t.total_parcelas FROM fin_baixa b "
                    + "JOIN fin_titulo t ON t.id = b.titulo_id LEFT JOIN fin_categoria cat ON cat.tipo = t.tipo AND cat.nome = t.categoria "
                    + "WHERE b.estornada = 0 AND b.data_pagamento BETWEEN ? AND ? AND NOT (t.tipo = 'R' AND t.origem = 'PRE_VENDA') ORDER BY b.data_pagamento, t.id, b.id"
                    : "SELECT t.id, t.tipo, COALESCE(t.plano_conta_id, cat.plano_conta_id) pc, t.centro_custo_id, t.valor v, (t.origem = 'DEVOLUCAO') dev, "
                    + "t.vencimento dt, 0 baixa, t.vencimento, t.pessoa, t.documento, t.descricao, t.categoria, t.origem, t.origem_id, t.parcela, t.total_parcelas FROM fin_titulo t "
                    + "LEFT JOIN fin_categoria cat ON cat.tipo = t.tipo AND cat.nome = t.categoria "
                    + "WHERE t.status <> 'CANCELADO' AND t.vencimento BETWEEN ? AND ? AND NOT (t.tipo = 'R' AND t.origem = 'PRE_VENDA') ORDER BY t.vencimento, t.id";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDate(1, d(de));
                ps.setDate(2, d(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String tipo = rs.getString("tipo");
                        Conta alvo = porId.get(rs.getInt("pc"));
                        String cod = alvo == null ? null : alvo.codigo;
                        if (alvo == null || !alvo.analitica) cod = "R".equals(tipo) ? "9.1" : "9.2";
                        BigDecimal v = z(rs.getBigDecimal("v"));
                        if ("R".equals(tipo) && rs.getBoolean("dev")) {          // credito de devolucao: reduz o custo 2.1
                            tipo = "P";
                            cod = "2.1";
                            v = v.negate();
                        }
                        if (usarCmv && "2.1".equals(cod) && "P".equals(tipo)) continue;   // compras viram estoque
                        if (!cod.equals(codigo) && !cod.startsWith(prefixo)) continue;
                        if (centroFiltro >= 0) {
                            int cc = rs.getInt("centro_custo_id");
                            boolean doCentro = centroFiltro == 0 ? !centrosConhecidos.contains(cc) : cc == centroFiltro;
                            if (!doCentro) continue;
                        }
                        RegistroDre x = new RegistroDre();
                        x.tipo = rs.getString("tipo");                // abre no pagar/receber ORIGINAL do titulo
                        x.tituloId = rs.getInt("id");
                        x.baixaId = rs.getInt("baixa");
                        x.data = rs.getDate("dt");
                        x.vencimento = rs.getDate("vencimento");
                        x.pessoa = rs.getString("pessoa");
                        x.documento = rs.getString("documento");
                        x.descricao = rs.getString("descricao");
                        x.categoria = rs.getString("categoria");
                        x.origem = rs.getString("origem");
                        x.conta = cod;
                        int tp = rs.getInt("total_parcelas");
                        x.parcela = tp > 1 ? rs.getInt("parcela") + "/" + tp : "única";
                        x.valor = v;
                        out.add(x);
                    }
                }
            }
        }
        return out;
    }

    private static void somar(Map<String, LinhaDre> m, String cod, BigDecimal v, int col, int colTotalSem) {
        LinhaDre l = m.get(cod);
        if (l == null) return;
        l.valores[0] = l.valores[0].add(v);
        if (col != 0) l.valores[col] = l.valores[col].add(v);
        else if (colTotalSem != 0) l.valores[colTotalSem] = l.valores[colTotalSem].add(v);
    }

    private static BigDecimal[] zeros(int n) {
        BigDecimal[] z = new BigDecimal[n];
        for (int i = 0; i < n; i++) z[i] = BigDecimal.ZERO;
        return z;
    }
}
