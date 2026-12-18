package integracao;

import integracao.Modelos.FaturamentoDia;
import integracao.Modelos.ItemTransferencia;
import integracao.Modelos.ProdutoIntegrado;
import integracao.Modelos.ProdutoLocal;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static integracao.Modelos.corta;
import static integracao.Modelos.nv;
import static integracao.Modelos.nz;

/**
 * Acesso ao MySQL DESTA filial (util.Conexao / configuracao.xml).
 * Tabelas novas (so do modulo): int_movimento_local e int_transferencia_aplicada.
 * Na tabela produtos so mexe no estoque (baixa/entrada da transferencia) e, no recebimento,
 * cadastra o produto que a filial ainda nao tem.
 */
public class RepositorioFilial {

    private static boolean estruturaOk = false;
    private Set<String> colsProdutos;

    Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return c;
    }

    // =====================================================================
    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS int_movimento_local ("
                    + " ID BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + " DATA_MOVIMENTO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " COD_FILIAL INT NOT NULL, CHAVE VARCHAR(60) NOT NULL, CONTROLE INT NULL, DESCRICAO VARCHAR(255) NULL,"
                    + " TIPO VARCHAR(20) NOT NULL, QUANTIDADE DECIMAL(14,3) NOT NULL,"
                    + " SALDO_ANTERIOR DECIMAL(14,3) NULL, SALDO_POSTERIOR DECIMAL(14,3) NULL,"
                    + " ID_TRANSFERENCIA INT NULL, USUARIO VARCHAR(60) NULL, OBSERVACAO VARCHAR(255) NULL,"
                    + " PRODUTO_NOVO TINYINT NOT NULL DEFAULT 0,"
                    + " ENVIADO_INTEGRADOR TINYINT NOT NULL DEFAULT 0,"
                    + " INDEX idx_intmov_envio (ENVIADO_INTEGRADOR), INDEX idx_intmov_transf (ID_TRANSFERENCIA),"
                    + " INDEX idx_intmov_chave (CHAVE, DATA_MOVIMENTO))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS int_config ("
                    + " CHAVE VARCHAR(40) NOT NULL PRIMARY KEY, VALOR VARCHAR(200) NULL,"
                    + " DATA_ATUALIZACAO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS int_transferencia_aplicada ("
                    + " ID_TRANSFERENCIA INT NOT NULL, TIPO VARCHAR(10) NOT NULL,"   // SAIDA | ENTRADA
                    + " DATA_APLICACAO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " USUARIO VARCHAR(60) NULL, CONCLUIDA_INTEGRADOR TINYINT NOT NULL DEFAULT 0,"
                    + " PRIMARY KEY (ID_TRANSFERENCIA, TIPO))");
        }
        estruturaOk = true;
    }

    static Set<String> colunas(Connection c, String tabela) throws SQLException {
        Set<String> s = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) s.add(rs.getString(1).toLowerCase());
            }
        }
        return s;
    }

    private Set<String> colsProdutos(Connection c) throws SQLException {
        if (colsProdutos == null) colsProdutos = colunas(c, "produtos");
        return colsProdutos;
    }

    private String col(Connection c, String nome, String alias) throws SQLException {
        return colsProdutos(c).contains(nome) ? nome + " AS " + alias : "NULL AS " + alias;
    }

    private String filtroLoja() { return ConfigIntegracao.LOJA.isEmpty() ? "" : " AND loja = ?"; }

    private int paramLoja(PreparedStatement ps, int i) throws SQLException {
        if (!ConfigIntegracao.LOJA.isEmpty()) ps.setString(i++, ConfigIntegracao.LOJA);
        return i;
    }

    private String selectProdutos(Connection c) throws SQLException {
        String est = ConfigIntegracao.COLUNA_ESTOQUE;
        if (!colsProdutos(c).contains(est.toLowerCase())) throw new SQLException("A coluna de estoque '" + est + "' não existe na tabela produtos.");
        return "SELECT controle, " + col(c, "codigo_produto", "cod") + ", " + col(c, "ean", "ean") + ", descricao, "
                + col(c, "unidade", "un") + ", " + col(c, "ncm", "ncm") + ", " + col(c, "cfop", "cfop") + ", "
                + col(c, "grupo", "grupo") + ", " + col(c, "preco", "preco") + ", " + col(c, "custo", "custo") + ", "
                + col(c, "estoque_minimo", "emin") + ", " + col(c, "preco_margem", "pmargem") + ", " + col(c, "margem", "margem")
                + ", " + util.ProdutoAtivo.coluna(c, "") + " AS ativo"   // 1.9.7
                + ", COALESCE(" + est + ",0) AS saldo FROM produtos WHERE 1=1" + filtroLoja();
    }

    private static ProdutoLocal ler(ResultSet rs) throws SQLException {
        ProdutoLocal p = new ProdutoLocal();
        p.controle = rs.getInt("controle");
        p.codigoProduto = nv(rs.getString("cod"));
        p.ean = nv(rs.getString("ean")).replaceAll("[^0-9]", "");
        p.descricao = nv(rs.getString("descricao"));
        String un = nv(rs.getString("un")).toUpperCase();
        p.unidade = un.matches("[A-Z0-9]{1,6}") && un.matches(".*[A-Z].*") ? un : "UN";
        p.ncm = nv(rs.getString("ncm")).replaceAll("[^0-9]", "");
        p.cfop = nv(rs.getString("cfop")).replaceAll("[^0-9]", "");
        p.grupo = nv(rs.getString("grupo"));
        p.preco = nz(rs.getBigDecimal("preco"));
        p.custo = nz(rs.getBigDecimal("custo"));
        p.estoqueMinimo = nz(rs.getBigDecimal("emin"));
        p.precoMargem = rs.getBigDecimal("pmargem");
        p.margem = rs.getBigDecimal("margem");
        p.saldo = nz(rs.getBigDecimal("saldo"));
        p.ativo = util.ProdutoAtivo.ativo(rs);
        p.chave = chave(p);
        return p;
    }

    /** Chave do produto no integrador, conforme CHAVE_PRODUTO. Vazia = produto nao pode ser integrado. */
    public static String chave(ProdutoLocal p) {
        switch (ConfigIntegracao.CHAVE_PRODUTO) {
            case "EAN": return p.ean.length() >= 8 ? p.ean : (p.codigoProduto.isEmpty() ? "" : "COD:" + p.codigoProduto);
            case "CONTROLE": return String.valueOf(p.controle);
            default: return p.codigoProduto.isEmpty() ? "" : p.codigoProduto;
        }
    }

    public List<ProdutoLocal> listarProdutos() throws Exception {
        List<ProdutoLocal> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(selectProdutos(c) + " ORDER BY descricao")) {
            paramLoja(ps, 1);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ProdutoLocal p = ler(rs);
                    if (!p.chave.isEmpty()) l.add(p);
                }
            }
        }
        return l;
    }

    /** Produto pelo codigo, EAN ou controle digitado/lido no leitor. */
    public ProdutoLocal buscarPorCodigo(String codigo) throws Exception {
        String c0 = codigo == null ? "" : codigo.trim();
        if (c0.isEmpty()) return null;
        try (Connection c = conexao()) {
            Set<String> cols = colsProdutos(c);
            List<String> conds = new ArrayList<>();
            if (cols.contains("codigo_produto")) conds.add("codigo_produto = ?");
            if (cols.contains("ean")) conds.add("ean = ?");
            conds.add("controle = ?");
            String sql = selectProdutos(c) + " AND (" + String.join(" OR ", conds) + ") ORDER BY "
                    + (cols.contains("codigo_produto") ? "(codigo_produto = ?) DESC, " : "") + "controle LIMIT 1";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = paramLoja(ps, 1);
                for (int k = 0; k < conds.size(); k++) ps.setString(i++, c0);
                if (cols.contains("codigo_produto")) ps.setString(i, c0);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? ler(rs) : null;
                }
            }
        }
    }

    private ProdutoLocal buscarPorChave(Connection c, String chave) throws SQLException {
        String cond;
        String valor = chave;
        switch (ConfigIntegracao.CHAVE_PRODUTO) {
            case "EAN":
                if (chave.startsWith("COD:")) { cond = "codigo_produto = ?"; valor = chave.substring(4); }
                else cond = "ean = ?";
                break;
            case "CONTROLE": cond = "controle = ?"; break;
            default: cond = "codigo_produto = ?";
        }
        try (PreparedStatement ps = c.prepareStatement(selectProdutos(c) + " AND " + cond + " ORDER BY controle LIMIT 1")) {
            int i = paramLoja(ps, 1);
            ps.setString(i, valor);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    /**
     * Codigo da filial gravado NESTE banco MySQL (int_config). O banco e da filial, entao qualquer
     * computador ligado a ele sabe qual filial e. Retorna {codigo, nome} ou null se ainda nao gravado.
     */
    public String[] filialDoBanco() throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            String cod = null, nome = "";
            try (PreparedStatement ps = c.prepareStatement("SELECT CHAVE, VALOR FROM int_config WHERE CHAVE IN ('FILIAL','FILIAL_NOME')");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if ("FILIAL".equals(rs.getString(1))) cod = nv(rs.getString(2));
                    else nome = nv(rs.getString(2));
                }
            }
            return cod == null || cod.isEmpty() ? null : new String[]{cod, nome};
        }
    }

    public void gravarFilialNoBanco(int filial, String nome) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO int_config (CHAVE, VALOR) VALUES (?, ?) ON DUPLICATE KEY UPDATE VALOR = VALUES(VALOR), DATA_ATUALIZACAO = NOW()")) {
                ps.setString(1, "FILIAL");
                ps.setString(2, String.valueOf(filial));
                ps.addBatch();
                ps.setString(1, "FILIAL_NOME");
                ps.setString(2, corta(nome == null ? "" : nome, 200));
                ps.addBatch();
                ps.executeBatch();
            }
        }
    }

    // =====================================================================
    // TRANSFERENCIAS - estoque local
    // =====================================================================
    private static boolean jaAplicada(Connection c, int id, String tipo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM int_transferencia_aplicada WHERE ID_TRANSFERENCIA=? AND TIPO=?")) {
            ps.setInt(1, id);
            ps.setString(2, tipo);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getInt(1) > 0; }
        }
    }

    private void atualizarSaldo(Connection c, int controle, BigDecimal delta) throws SQLException {
        String est = ConfigIntegracao.COLUNA_ESTOQUE;
        String est2 = ConfigIntegracao.COLUNA_ESTOQUE_2;
        boolean usa2 = !est2.isEmpty() && !est2.equalsIgnoreCase(est) && colsProdutos(c).contains(est2.toLowerCase());
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + est + " = COALESCE(" + est + ",0) + ?"
                + (usa2 ? ", " + est2 + " = COALESCE(" + est2 + ",0) + ?" : "") + " WHERE controle = ?")) {
            ps.setBigDecimal(1, delta);
            if (usa2) { ps.setBigDecimal(2, delta); ps.setInt(3, controle); } else ps.setInt(2, controle);
            ps.executeUpdate();
        }
    }

    private BigDecimal saldoComTrava(Connection c, int controle) throws SQLException {
        String est = ConfigIntegracao.COLUNA_ESTOQUE;
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(" + est + ",0) FROM produtos WHERE controle = ? FOR UPDATE")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Produto " + controle + " não encontrado.");
                return nz(rs.getBigDecimal(1));
            }
        }
    }

    private static void inserirMovimento(Connection c, String chave, int controle, String descricao, String tipo, BigDecimal qtd,
                                         BigDecimal antes, BigDecimal depois, int idTransf, String usuario, String obs,
                                         boolean novo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO int_movimento_local (COD_FILIAL, CHAVE, CONTROLE, DESCRICAO, TIPO, QUANTIDADE, SALDO_ANTERIOR, "
                        + "SALDO_POSTERIOR, ID_TRANSFERENCIA, USUARIO, OBSERVACAO, PRODUTO_NOVO) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, ConfigIntegracao.FILIAL);
            ps.setString(2, chave);
            ps.setInt(3, controle);
            ps.setString(4, corta(descricao, 255));
            ps.setString(5, tipo);
            ps.setBigDecimal(6, qtd);
            ps.setBigDecimal(7, antes);
            ps.setBigDecimal(8, depois);
            if (idTransf > 0) ps.setInt(9, idTransf); else ps.setNull(9, java.sql.Types.INTEGER);   // 1.33.0: inventario nao tem transferencia
            ps.setString(10, corta(usuario, 60));
            ps.setString(11, corta(obs, 255));
            ps.setInt(12, novo ? 1 : 0);
            ps.executeUpdate();
        }
    }

    private static void registrarAplicada(Connection c, int id, String tipo, String usuario) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO int_transferencia_aplicada (ID_TRANSFERENCIA, TIPO, USUARIO) VALUES (?,?,?)")) {
            ps.setInt(1, id);
            ps.setString(2, tipo);
            ps.setString(3, corta(usuario, 60));
            ps.executeUpdate();
        }
    }

    /** Filial de origem: baixa o estoque dos itens (uma transacao). */
    public void aplicarSaida(int idTransf, List<ItemTransferencia> itens, boolean soCadastro, String usuario) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                if (jaAplicada(c, idTransf, "SAIDA")) throw new Exception("A transferência " + idTransf + " já foi baixada nesta filial.");
                for (ItemTransferencia it : itens) {
                    BigDecimal antes = saldoComTrava(c, it.controleLocal);
                    if (soCadastro) {
                        inserirMovimento(c, it.chave, it.controleLocal, it.descricao, "CADASTRO", BigDecimal.ZERO, antes, antes,
                                idTransf, usuario, "CADASTRO ENVIADO", false);
                        continue;
                    }
                    BigDecimal depois = antes.subtract(it.qtdEnviada);
                    if (depois.signum() < 0 && !ConfigIntegracao.PERMITIR_ESTOQUE_NEGATIVO) {
                        throw new Exception("Estoque insuficiente: " + it.descricao + " (saldo " + antes.stripTrailingZeros().toPlainString()
                                + ", transferir " + it.qtdEnviada.stripTrailingZeros().toPlainString() + ").");
                    }
                    atualizarSaldo(c, it.controleLocal, it.qtdEnviada.negate());
                    inserirMovimento(c, it.chave, it.controleLocal, it.descricao, "TRANSF_SAIDA", it.qtdEnviada.negate(), antes, depois,
                            idTransf, usuario, "TRANSFERENCIA " + idTransf, false);
                    estoque.Kardex.registrar(c, it.controleLocal, -it.qtdEnviada.doubleValue(), estoque.Kardex.TRANSFERENCIA_SAIDA,
                            estoque.Kardex.info().doc("TRANSFERÊNCIA " + idTransf).usuario(usuario).origem("Integração Filiais"));
                }
                registrarAplicada(c, idTransf, "SAIDA", usuario);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /**
     * Filial de destino: entra no estoque as quantidades recebidas e cadastra os produtos que nao existem
     * (com os dados do cadastro integrado). Uma transacao. Marca it.produtoNovoDestino.
     */
    public void aplicarEntrada(int idTransf, List<ItemTransferencia> itens, Map<String, ProdutoIntegrado> cadastro,
                               String usuario) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                if (jaAplicada(c, idTransf, "ENTRADA")) throw new Exception("A transferência " + idTransf + " já foi recebida nesta filial.");
                for (ItemTransferencia it : itens) {
                    ProdutoLocal p = buscarPorChave(c, it.chave);
                    boolean novo = false;
                    if (p == null) {
                        ProdutoIntegrado pi = cadastro.get(it.chave);
                        if (pi == null) throw new Exception("Produto " + it.chave + " (" + it.descricao + ") não está no cadastro integrado.");
                        p = cadastrar(c, pi);
                        novo = true;
                    }
                    it.produtoNovoDestino = novo;
                    it.controleLocal = p.controle;
                    BigDecimal qtd = it.qtdRecebida == null ? BigDecimal.ZERO : it.qtdRecebida;
                    BigDecimal antes = saldoComTrava(c, p.controle);
                    BigDecimal depois = antes.add(qtd);
                    if (qtd.signum() != 0) {
                        atualizarSaldo(c, p.controle, qtd);
                        estoque.Kardex.registrar(c, p.controle, qtd.doubleValue(), estoque.Kardex.TRANSFERENCIA_ENTRADA,
                                estoque.Kardex.info().doc("TRANSFERÊNCIA " + idTransf).usuario(usuario).origem("Integração Filiais"));
                    }
                    inserirMovimento(c, it.chave, p.controle, it.descricao, qtd.signum() == 0 && it.qtdEnviada.signum() == 0 ? "CADASTRO" : "TRANSF_ENTRADA",
                            qtd, antes, depois, idTransf, usuario, "TRANSFERENCIA " + idTransf + (novo ? " (PRODUTO CADASTRADO)" : ""), novo);
                }
                registrarAplicada(c, idTransf, "ENTRADA", usuario);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Cadastra na tabela produtos desta filial um produto do cadastro integrado (estoque zero). */
    /** Marca de "ja aplicado" do inventario do Painel em int_transferencia_aplicada (ID = numero do inventario). */
    public static final String APLICADO_INVENTARIO = "INVENT";

    /**
     * 1.33.0: aplica aqui o INVENTARIO feito no Painel de Gestao (uma transacao): para cada item, estoque =
     * contagem (diferenca lancada no estoque e na ficha Kardex como INVENTARIO), movimento para a ficha do
     * Painel e marca de aplicado. Preenche saldoAnterior / saldoPosterior / resultado de cada item.
     * Produto que nao existe nesta loja, ou controlado por unidade, fica sem ajuste (resultado explica).
     */
    public void aplicarInventario(Modelos.Inventario inv, String usuario) throws Exception {
        estoque.EstoqueMateriaisRepository est = new estoque.EstoqueMateriaisRepository();
        String doc = "INVENTÁRIO PAINEL " + inv.id;
        String autorizado = "PAINEL: " + (inv.usuario == null || inv.usuario.isEmpty() ? "administrador" : inv.usuario);
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            estoque.EstoqueMateriaisRepository.prepararEstrutura(c);   // DDL antes da transacao
            c.setAutoCommit(false);
            try {
                if (jaAplicada(c, inv.id, APLICADO_INVENTARIO)) throw new Exception("O inventário " + inv.id + " já foi aplicado nesta filial.");
                for (Modelos.ItemInventario it : inv.itens) {
                    ProdutoLocal p = buscarPorChave(c, it.chave);
                    if (p == null) { it.resultado = "NÃO ENCONTRADO NA LOJA"; continue; }
                    double[] r = est.inventarioNuvem(c, p.controle, it.contagem.doubleValue(), doc, usuario, autorizado);
                    if (r == null) { it.resultado = "CONTROLADO POR UNIDADE - NÃO AJUSTADO"; continue; }
                    it.saldoAnterior = BigDecimal.valueOf(r[0]).setScale(3, java.math.RoundingMode.HALF_UP);
                    it.saldoPosterior = BigDecimal.valueOf(r[1]).setScale(3, java.math.RoundingMode.HALF_UP);
                    BigDecimal delta = it.saldoPosterior.subtract(it.saldoAnterior);
                    it.resultado = delta.signum() == 0 ? "SEM DIFERENÇA" : "AJUSTADO";
                    inserirMovimento(c, it.chave, p.controle, it.descricao.isEmpty() ? p.descricao : it.descricao, "INVENTARIO", delta,
                            it.saldoAnterior, it.saldoPosterior, 0, usuario, doc, false);
                }
                registrarAplicada(c, inv.id, APLICADO_INVENTARIO, usuario);
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignorado) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignorado) { }
            }
        }
    }

    /**
     * Inventario ja aplicado aqui: refaz o resultado de cada item a partir da ficha de movimento local
     * (para confirmar no Painel o que ficou pela metade).
     */
    public void resultadoInventarioAplicado(Modelos.Inventario inv) throws Exception {
        Map<String, MovimentoLocal> porChave = new HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM int_movimento_local WHERE TIPO = 'INVENTARIO' AND ID_TRANSFERENCIA IS NULL AND OBSERVACAO = ? ORDER BY ID")) {
            ps.setString(1, "INVENTÁRIO PAINEL " + inv.id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) { MovimentoLocal m = lerMov(rs); porChave.put(m.m.chave, m); }
            }
        }
        for (Modelos.ItemInventario it : inv.itens) {
            MovimentoLocal m = porChave.get(it.chave);
            if (m == null) { it.resultado = "NÃO AJUSTADO NA LOJA"; continue; }
            it.saldoAnterior = m.m.saldoAnterior;
            it.saldoPosterior = m.m.saldoPosterior;
            it.resultado = m.m.quantidade.signum() == 0 ? "SEM DIFERENÇA" : "AJUSTADO";
        }
    }

    private ProdutoLocal cadastrar(Connection c, ProdutoIntegrado pi) throws SQLException {
        Set<String> cols = colsProdutos(c);
        Map<String, Object> v = new LinkedHashMap<>();
        if ("CONTROLE".equals(ConfigIntegracao.CHAVE_PRODUTO)) v.put("controle", Integer.parseInt(pi.chave));
        if (!ConfigIntegracao.LOJA.isEmpty() && cols.contains("loja")) v.put("loja", ConfigIntegracao.LOJA);
        if (cols.contains("codigo_produto") && !pi.codigoProduto.isEmpty()) v.put("codigo_produto", pi.codigoProduto);
        if (cols.contains("ean") && !pi.ean.isEmpty()) v.put("ean", pi.ean);
        v.put("descricao", corta(pi.descricao, 255));
        if (cols.contains("unidade")) v.put("unidade", pi.unidade.isEmpty() ? "UN" : pi.unidade);
        if (cols.contains("ncm")) v.put("ncm", pi.ncm);
        if (cols.contains("cfop")) v.put("cfop", pi.cfop); // 1.10.1: sem 5102 fixo (vazio = CFOP da Configuracao do Emitente)
        if (cols.contains("grupo") && !pi.grupo.isEmpty()) v.put("grupo", pi.grupo);
        if (cols.contains("preco")) v.put("preco", pi.preco);
        if (cols.contains("custo")) v.put("custo", pi.custo);
        v.put(ConfigIntegracao.COLUNA_ESTOQUE, BigDecimal.ZERO);
        String est2 = ConfigIntegracao.COLUNA_ESTOQUE_2;
        if (!est2.isEmpty() && cols.contains(est2.toLowerCase()) && !v.containsKey(est2)) v.put(est2, BigDecimal.ZERO);
        if (cols.contains("data_cadastro")) v.put("data_cadastro", new java.sql.Date(System.currentTimeMillis()));
        if (pi.ativo != null && !"1".equals(util.ProdutoAtivo.coluna(c, ""))) v.put("ativo", pi.ativo ? 1 : 0); // 1.9.7
        StringBuilder campos = new StringBuilder(), marcas = new StringBuilder();
        for (String k : v.keySet()) {
            campos.append(campos.length() > 0 ? ", " : "").append(k);
            marcas.append(marcas.length() > 0 ? ", " : "").append("?");
        }
        int controle;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO produtos (" + campos + ") VALUES (" + marcas + ")",
                Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            for (Object o : v.values()) ps.setObject(i++, o);
            ps.executeUpdate();
            if (v.containsKey("controle")) controle = (Integer) v.get("controle");
            else try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); controle = rs.getInt(1); }
        }
        ProdutoLocal p = new ProdutoLocal();
        p.controle = controle;
        p.chave = pi.chave;
        p.descricao = pi.descricao;
        return p;
    }

    // =====================================================================
    // PENDENCIAS COM O INTEGRADOR
    // =====================================================================
    public static class MovimentoLocal {
        public long id;
        public Modelos.Movimento m = new Modelos.Movimento();
        public boolean produtoNovo;
        public int controle;
    }

    public List<MovimentoLocal> movimentosNaoEnviados() throws Exception {
        List<MovimentoLocal> l = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM int_movimento_local WHERE ENVIADO_INTEGRADOR = 0 ORDER BY ID LIMIT 5000");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(lerMov(rs));
            }
        }
        return l;
    }

    public List<MovimentoLocal> movimentosDaTransferencia(int id, String tipo) throws Exception {
        List<MovimentoLocal> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM int_movimento_local WHERE ID_TRANSFERENCIA = ? AND TIPO IN (" + tipo + ") ORDER BY ID")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(lerMov(rs));
            }
        }
        return l;
    }

    private static MovimentoLocal lerMov(ResultSet rs) throws SQLException {
        MovimentoLocal ml = new MovimentoLocal();
        ml.id = rs.getLong("ID");
        ml.controle = rs.getInt("CONTROLE");
        ml.produtoNovo = rs.getInt("PRODUTO_NOVO") == 1;
        Modelos.Movimento m = ml.m;
        m.data = util.DataBanco.ler(rs, "DATA_MOVIMENTO");
        m.filial = rs.getInt("COD_FILIAL");
        m.chave = nv(rs.getString("CHAVE"));
        m.descricao = nv(rs.getString("DESCRICAO"));
        m.tipo = nv(rs.getString("TIPO"));
        m.quantidade = nz(rs.getBigDecimal("QUANTIDADE"));
        m.saldoAnterior = rs.getBigDecimal("SALDO_ANTERIOR");
        m.saldoPosterior = rs.getBigDecimal("SALDO_POSTERIOR");
        int idT = rs.getInt("ID_TRANSFERENCIA");
        m.idTransferencia = rs.wasNull() ? null : idT;
        m.usuario = nv(rs.getString("USUARIO"));
        m.observacao = nv(rs.getString("OBSERVACAO"));
        return ml;
    }

    public void marcarMovimentosEnviados(List<MovimentoLocal> l) throws Exception {
        if (l.isEmpty()) return;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE int_movimento_local SET ENVIADO_INTEGRADOR = 1 WHERE ID = ?")) {
            for (MovimentoLocal m : l) { ps.setLong(1, m.id); ps.addBatch(); }
            ps.executeBatch();
        }
    }

    /** {idTransferencia, tipo} aplicados aqui mas ainda nao concluidos no integrador. */
    public List<Object[]> aplicadasPendentes() throws Exception {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT ID_TRANSFERENCIA, TIPO FROM int_transferencia_aplicada WHERE CONCLUIDA_INTEGRADOR = 0 ORDER BY DATA_APLICACAO");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{rs.getInt(1), rs.getString(2)});
            }
        }
        return l;
    }

    public boolean foiAplicada(int id, String tipo) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            return jaAplicada(c, id, tipo);
        }
    }

    public void marcarConcluida(int id, String tipo) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE int_transferencia_aplicada SET CONCLUIDA_INTEGRADOR = 1 WHERE ID_TRANSFERENCIA = ? AND TIPO = ?")) {
            ps.setInt(1, id);
            ps.setString(2, tipo);
            ps.executeUpdate();
        }
    }

    /** Saldo atual dos produtos (por chave) - para atualizar o INT_ESTOQUE. */
    public Map<String, BigDecimal> saldos(Set<String> chaves) throws Exception {
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        try (Connection c = conexao()) {
            for (String ch : chaves) {
                ProdutoLocal p = buscarPorChave(c, ch);
                if (p != null) m.put(ch, p.saldo);
            }
        }
        return m;
    }

    // =====================================================================
    // 1.8.0: EMPRESA, CONFIGURACAO LOCAL, VENDAS E ATUALIZACOES DE CADASTRO
    // =====================================================================
    /** {cnpj, nome} do cadastro da empresa (tabela empresa). null se nao houver. */
    public String[] dadosEmpresa() throws Exception {
        try (Connection c = conexao()) {
            Set<String> ce = colunas(c, "empresa");
            if (!ce.contains("cnpj")) return null;
            String nome = ce.contains("razao_social") ? "COALESCE(NULLIF(TRIM(razao_social),''), " + (ce.contains("nome_fantasia") ? "nome_fantasia" : "''") + ")"
                    : ce.contains("nome_fantasia") ? "nome_fantasia" : "''";
            try (PreparedStatement ps = c.prepareStatement("SELECT cnpj, " + nome + " FROM empresa ORDER BY " + (ce.contains("id") ? "id" : "cnpj") + " LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new String[]{nv(rs.getString(1)).replaceAll("\\D", ""), nv(rs.getString(2))};
            }
        }
    }

    // =====================================================================
    // 1.9.0: USUARIOS DO SISTEMA (a matriz manda)
    // =====================================================================
    /**
     * Usuarios desta loja para enviar a nuvem: nome, senha, perfil, ativo. A senha vai sempre em hash: uma senha antiga
     * gravada em texto e convertida para hash aqui mesmo (o login aceita os dois jeitos), uma vez so.
     */
    public List<Map<String, Object>> usuariosParaEnviar() throws Exception {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("SELECT id, nome, senha, perfil_acesso, ativo FROM usuario ORDER BY nome");
             PreparedStatement conv = c.prepareStatement("UPDATE usuario SET senha = ? WHERE id = ? AND senha = ?");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String nome = nv(rs.getString(2)).trim();
                String senha = nv(rs.getString(3));
                if (nome.isEmpty() || senha.isEmpty()) continue;
                if (!visao.ManutencaoUsuario.isHash(senha)) {
                    String hash = visao.ManutencaoUsuario.gerarHash(senha.toCharArray());
                    conv.setString(1, hash);
                    conv.setInt(2, rs.getInt(1));
                    conv.setString(3, senha);
                    conv.executeUpdate();
                    senha = hash;
                }
                Map<String, Object> u = new LinkedHashMap<>();
                u.put("nome", nome);
                u.put("senha", senha);
                u.put("perfil", rs.getInt(4));
                u.put("ativo", rs.getBoolean(5));
                l.add(u);
            }
        }
        return l;
    }

    /**
     * Filial: cadastra os usuarios novos da matriz e atualiza senha, perfil e ativo dos que ja existem (pelo nome).
     * Usuarios que so existem nesta loja continuam como estao. Retorna {novos, atualizados}.
     */
    public int[] aplicarUsuarios(List<Map<String, Object>> usuarios, String cnpjEmpresa, int filial) throws Exception {
        int novos = 0, atualizados = 0;
        try (Connection c = conexao()) {
            Set<String> cols = colunas(c, "usuario");
            boolean temCnpj = cols.contains("cnpj_empresa"), temFilial = cols.contains("codigo_filial");
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement sel = c.prepareStatement("SELECT id, senha, perfil_acesso, ativo FROM usuario WHERE nome = ?");
                 PreparedStatement upd = c.prepareStatement("UPDATE usuario SET senha = ?, perfil_acesso = ?, ativo = ? WHERE id = ?");
                 PreparedStatement ins = c.prepareStatement("INSERT INTO usuario (nome, senha, perfil_acesso, ativo"
                         + (temCnpj ? ", cnpj_empresa" : "") + (temFilial ? ", codigo_filial" : "") + ") VALUES (?,?,?,?"
                         + (temCnpj ? ",?" : "") + (temFilial ? ",?" : "") + ")")) {
                for (Map<String, Object> u : usuarios) {
                    String nome = JsonInt.str(u, "nome", "").trim();
                    String senha = JsonInt.str(u, "senha", "");
                    if (nome.isEmpty() || !visao.ManutencaoUsuario.isHash(senha)) continue;
                    int perfil = JsonInt.inteiro(u, "perfil", 2);
                    boolean ativo = !Boolean.FALSE.equals(u.get("ativo"));
                    sel.setString(1, nome);
                    try (ResultSet rs = sel.executeQuery()) {
                        if (rs.next()) {
                            // igual = mesmo hash (a matriz manda o hash do banco dela), mesmo perfil e mesmo ativo
                            if (senha.equals(nv(rs.getString(2))) && rs.getInt(3) == perfil && rs.getBoolean(4) == ativo) continue;
                            upd.setString(1, senha);
                            upd.setInt(2, perfil);
                            upd.setBoolean(3, ativo);
                            upd.setInt(4, rs.getInt(1));
                            upd.executeUpdate();
                            atualizados++;
                            continue;
                        }
                    }
                    int i = 1;
                    ins.setString(i++, corta(nome, 100));
                    ins.setString(i++, senha);
                    ins.setInt(i++, perfil);
                    ins.setBoolean(i++, ativo);
                    if (temCnpj) ins.setString(i++, cnpjEmpresa == null ? "" : cnpjEmpresa);
                    if (temFilial) ins.setString(i, String.valueOf(filial));
                    ins.executeUpdate();
                    novos++;
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
        return new int[]{novos, atualizados};
    }

    /** Valor guardado no int_config deste banco (ou null). */
    public String config(String chave) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT VALOR FROM int_config WHERE CHAVE = ?")) {
                ps.setString(1, chave);
                try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
            }
        }
    }

    public void gravarConfig(String chave, String valor) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO int_config (CHAVE, VALOR) VALUES (?, ?) ON DUPLICATE KEY UPDATE VALOR = VALUES(VALOR), DATA_ATUALIZACAO = NOW()")) {
                ps.setString(1, chave);
                ps.setString(2, corta(valor, 200));
                ps.executeUpdate();
            }
        }
    }

    /**
     * Vendas desta loja desde 'inicio', para a nuvem: cabecalho (cliente, vendedor, pagamento, total, cancelada),
     * nota (tipo, numero, chave) e itens com o preco de TABELA (cadastro do produto) e o preco praticado.
     */
    public List<Map<String, Object>> lerVendas(LocalDate inicio) throws Exception {
        List<Map<String, Object>> l = new ArrayList<>();
        Map<Long, Map<String, Object>> porId = new LinkedHashMap<>();
        try (Connection c = conexao()) {
            Set<String> cv = colunas(c, "vendas");
            if (cv.isEmpty()) throw new Exception("Tabela vendas não encontrada no MySQL desta filial.");
            String quando = cv.contains("data_hora") ? "COALESCE(v.data_hora, v.data_venda)" : "v.data_venda";
            String canc = cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c)
                    ? "CASE WHEN " + cancelamento.CancelamentoRepository.condicaoNaoCancelado("v") + " THEN 0 ELSE 1 END"
                    : (cv.contains("status") ? "CASE WHEN UPPER(COALESCE(v.status,'')) LIKE 'CANCEL%' THEN 1 ELSE 0 END" : "0");
            try (PreparedStatement ps = c.prepareStatement("SELECT v.id, " + quando + " AS quando, "
                    + (cv.contains("nome_cliente") ? "v.nome_cliente" : "NULL") + " AS cliente, "
                    + (cv.contains("usuario") ? "v.usuario" : "NULL") + " AS usuario, v.forma_pagamento, v.valor_total, " + canc + " AS cancelada "
                    + "FROM vendas v WHERE v.data_venda >= ? ORDER BY v.id")) {
                ps.setString(1, inicio.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> v = new LinkedHashMap<>();
                        v.put("id", rs.getLong("id"));
                        java.sql.Timestamp t = util.DataBanco.ler(rs, "quando");
                        v.put("dataHora", t == null ? null : t.toString().replaceFirst("\\.0$", ""));
                        v.put("cliente", corta(nv(rs.getString("cliente")), 120));
                        v.put("usuario", corta(nv(rs.getString("usuario")), 60));
                        v.put("forma", corta(nv(rs.getString("forma_pagamento")), 60));
                        v.put("total", nz(rs.getBigDecimal("valor_total")));
                        v.put("cancelada", rs.getInt("cancelada") == 1);
                        v.put("itens", new ArrayList<Object>());
                        porId.put(rs.getLong("id"), v);
                        l.add(v);
                    }
                }
            }
            if (porId.isEmpty()) return l;
            String sub = "SELECT id FROM vendas WHERE data_venda >= ?";
            // itens com o preco de tabela (produtos.preco) e a chave do produto na integracao
            Set<String> ci = colunas(c, "itens_venda");
            if (ci.contains("venda_id")) {
                Set<String> cp = colsProdutos(c);
                try (PreparedStatement ps = c.prepareStatement("SELECT i.venda_id, i.codigo_produto, i.quantidade, i.valor_unitario, i.valor_total, "
                        + "p.controle, " + (cp.contains("codigo_produto") ? "p.codigo_produto" : "NULL") + " AS cod, "
                        + (cp.contains("ean") ? "p.ean" : "NULL") + " AS ean, p.descricao, " + (cp.contains("preco") ? "p.preco" : "NULL") + " AS preco "
                        + "FROM itens_venda i LEFT JOIN produtos p ON p.controle = i.codigo_produto WHERE i.venda_id IN (" + sub + ") ORDER BY i.venda_id, i.id")) {
                    ps.setString(1, inicio.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Map<String, Object> v = porId.get(rs.getLong("venda_id"));
                            if (v == null) continue;
                            ProdutoLocal p = new ProdutoLocal();
                            p.controle = rs.getInt("controle");
                            p.codigoProduto = nv(rs.getString("cod"));
                            p.ean = nv(rs.getString("ean")).replaceAll("[^0-9]", "");
                            String chave = rs.getObject("controle") == null ? nv(rs.getString("codigo_produto")) : chave(p);
                            Map<String, Object> it = new LinkedHashMap<>();
                            it.put("chave", chave.isEmpty() ? nv(rs.getString("codigo_produto")) : chave);
                            it.put("descricao", corta(nv(rs.getString("descricao")).isEmpty() ? "PRODUTO " + nv(rs.getString("codigo_produto")) : rs.getString("descricao"), 255));
                            it.put("quantidade", nz(rs.getBigDecimal("quantidade")));
                            it.put("precoTabela", rs.getBigDecimal("preco"));
                            it.put("precoPraticado", nz(rs.getBigDecimal("valor_unitario")));
                            it.put("total", nz(rs.getBigDecimal("valor_total")));
                            @SuppressWarnings("unchecked") List<Object> itens = (List<Object>) v.get("itens");
                            itens.add(it);
                        }
                    }
                }
            }
            // nota da venda: a autorizada mais recente (NFC-e ou NF-e) com numero e chave
            Set<String> cn = colunas(c, "notas_fiscais");
            if (cn.contains("venda_id") && cn.contains("chave_acesso")) {
                try (PreparedStatement ps = c.prepareStatement("SELECT venda_id, UPPER(COALESCE(tipo_doc,'')) AS tipo, "
                        + (cn.contains("numero_nfce") ? "numero_nfce" : "NULL") + " AS nfce, " + (cn.contains("numero_nfe") ? "numero_nfe" : "NULL") + " AS nfe, "
                        + "chave_acesso, " + (cn.contains("status") ? "UPPER(COALESCE(status,''))" : "'AUTORIZADA'") + " AS st "
                        + "FROM notas_fiscais WHERE venda_id IN (" + sub + ") ORDER BY id")) {
                    ps.setString(1, inicio.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Map<String, Object> v = porId.get(rs.getLong("venda_id"));
                            if (v == null) continue;
                            String st = nv(rs.getString("st"));
                            if (st.contains("CANCEL") || st.contains("REJEIT") || st.contains("DENEG")) continue;
                            String tipo = nv(rs.getString("tipo"));
                            String num = tipo.contains("NFCE") ? nv(rs.getString("nfce")) : nv(rs.getString("nfe"));
                            v.put("docTipo", tipo.contains("NFCE") ? "NFCE" : "NFE");
                            v.put("docNumero", num);
                            v.put("docChave", nv(rs.getString("chave_acesso")).replaceAll("\\D", ""));
                        }
                    }
                }
            }
            Set<String> cd = colunas(c, "venda_documento_fiscal");
            if (cd.contains("venda_id") && cd.contains("chave")) {
                try (PreparedStatement ps = c.prepareStatement("SELECT venda_id, modelo, numero, chave FROM venda_documento_fiscal WHERE venda_id IN (" + sub + ")")) {
                    ps.setString(1, inicio.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Map<String, Object> v = porId.get(rs.getLong("venda_id"));
                            if (v == null || v.containsKey("docChave")) continue;
                            String modelo = nv(rs.getString("modelo"));
                            v.put("docTipo", modelo.equals("65") ? "NFCE" : "NFE");
                            v.put("docNumero", nv(rs.getString("numero")));
                            v.put("docChave", nv(rs.getString("chave")).replaceAll("\\D", ""));
                        }
                    }
                }
            }
        }
        return l;
    }

    /** Uma diferenca entre o cadastro de outra loja (nuvem) e o desta loja. */
    public static class AtualizacaoProduto {
        public boolean novo;            // a loja ainda nao tem o produto (cadastra com estoque zero)
        public int controle;            // produto desta loja (0 = novo)
        public String chave = "", origem = "";
        public String descricaoAtual = "", descricaoNova = "", unidadeAtual = "", unidadeNova = "";
        public BigDecimal precoAtual, precoNovo;
        // 1.9.7: ativo/inativo (ativoNovo null = a nuvem não informou)
        public boolean ativoAtual = true;
        public Boolean ativoNovo;
        public boolean mudaAtivo() { return ativoNovo != null && ativoNovo != ativoAtual; }
        // 1.10.1: demais campos do cadastro (so quando a nuvem manda valor; o ESTOQUE e o CFOP de cada loja nao mudam)
        public String eanAtual = "", eanNovo = "", ncmAtual = "", ncmNovo = "", grupoAtual = "", grupoNovo = "";
        public BigDecimal custoAtual, custoNovo;
        public boolean mudaEan() { return !eanNovo.isEmpty() && !eanNovo.equals(eanAtual); }
        public boolean mudaNcm() { return !ncmNovo.isEmpty() && !ncmNovo.equals(ncmAtual); }
        public boolean mudaGrupo() { return !grupoNovo.isEmpty() && !grupoNovo.equalsIgnoreCase(grupoAtual); }
        public boolean mudaCusto() { return custoNovo != null && custoNovo.signum() > 0 && (custoAtual == null || custoAtual.compareTo(custoNovo) != 0); }
        public boolean mudaOutros() { return mudaEan() || mudaNcm() || mudaGrupo() || mudaCusto(); }
        public ProdutoIntegrado integrado;
        public boolean marcado = true;
    }

    /** Compara o cadastro vindo da nuvem com o desta loja: so o que mudou (preco, unidade, descricao) ou o que falta. */
    public List<AtualizacaoProduto> compararCadastro(List<ProdutoIntegrado> daNuvem, Map<String, String> origens) throws Exception {
        Map<String, ProdutoLocal> locais = new HashMap<>();
        for (ProdutoLocal p : listarProdutos()) locais.put(p.chave, p);
        List<AtualizacaoProduto> l = new ArrayList<>();
        for (ProdutoIntegrado pi : daNuvem) {
            ProdutoLocal p = locais.get(pi.chave);
            AtualizacaoProduto a = new AtualizacaoProduto();
            a.chave = pi.chave;
            a.integrado = pi;
            a.origem = origens.getOrDefault(pi.chave, "");
            a.descricaoNova = pi.descricao;
            a.unidadeNova = pi.unidade.isEmpty() ? "UN" : pi.unidade;
            a.precoNovo = pi.preco.setScale(2, java.math.RoundingMode.HALF_UP);
            a.ativoNovo = pi.ativo;
            if (p == null) {
                if (Boolean.FALSE.equals(pi.ativo)) continue;   // 1.9.7: produto inativo que esta loja não tem: não cadastra
                a.novo = true;
                l.add(a);
                continue;
            }
            a.controle = p.controle;
            a.descricaoAtual = p.descricao;
            a.unidadeAtual = p.unidade;
            a.precoAtual = p.preco.setScale(2, java.math.RoundingMode.HALF_UP);
            a.ativoAtual = p.ativo;
            a.eanAtual = p.ean;
            a.eanNovo = nv(pi.ean).replaceAll("[^0-9]", "");
            a.ncmAtual = p.ncm;
            a.ncmNovo = nv(pi.ncm).replaceAll("[^0-9]", "");
            a.grupoAtual = p.grupo;
            a.grupoNovo = nv(pi.grupo);
            a.custoAtual = p.custo == null ? null : p.custo.setScale(2, java.math.RoundingMode.HALF_UP);
            a.custoNovo = pi.custo == null ? null : pi.custo.setScale(2, java.math.RoundingMode.HALF_UP);
            boolean mudou = !a.descricaoAtual.equalsIgnoreCase(a.descricaoNova.trim()) || !a.unidadeAtual.equalsIgnoreCase(a.unidadeNova)
                    || a.precoAtual.compareTo(a.precoNovo) != 0 || a.mudaAtivo() || a.mudaOutros();
            if (mudou) l.add(a);
        }
        return l;
    }

    /** 1.10.1: EAN, NCM, grupo e custo vindos da nuvem (so os que mudaram e vieram preenchidos). Estoque e CFOP nao. */
    private static void atualizarOutrosCampos(Connection c, Set<String> cols, AtualizacaoProduto a) throws SQLException {
        Map<String, Object> v = new LinkedHashMap<>();
        if (a.mudaEan() && cols.contains("ean")) v.put("ean", a.eanNovo);
        if (a.mudaNcm() && cols.contains("ncm")) v.put("ncm", a.ncmNovo);
        if (a.mudaGrupo() && cols.contains("grupo")) v.put("grupo", a.grupoNovo);
        if (a.mudaCusto() && cols.contains("custo")) v.put("custo", a.custoNovo);
        if (v.isEmpty()) return;
        StringBuilder set = new StringBuilder();
        for (String k : v.keySet()) set.append(set.length() > 0 ? ", " : "").append(k).append(" = ?");
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
            int i = 1;
            for (Object o : v.values()) ps.setObject(i++, o);
            ps.setInt(i, a.controle);
            ps.executeUpdate();
        }
    }

    /** Aplica as atualizacoes marcadas (uma transacao). O ESTOQUE desta loja nunca e alterado. Retorna {alterados, novos}. */
    public int[] aplicarAtualizacoes(List<AtualizacaoProduto> lista) throws Exception {
        int alterados = 0, novos = 0;
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            Set<String> cols = colsProdutos(c);
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET descricao = ?"
                    + (cols.contains("unidade") ? ", unidade = ?" : "") + (cols.contains("preco") ? ", preco = ?" : "") + " WHERE controle = ?")) {
                for (AtualizacaoProduto a : lista) {
                    if (!a.marcado) continue;
                    if (a.novo) {
                        if (buscarPorChave(c, a.chave) == null) { cadastrar(c, a.integrado); novos++; }
                        continue;
                    }
                    int i = 1;
                    ps.setString(i++, corta(a.descricaoNova.trim(), 255));
                    if (cols.contains("unidade")) ps.setString(i++, a.unidadeNova);
                    if (cols.contains("preco")) ps.setBigDecimal(i++, a.precoNovo);
                    ps.setInt(i, a.controle);
                    alterados += ps.executeUpdate();
                    if (a.mudaAtivo()) util.ProdutoAtivo.definir(c, a.controle, a.ativoNovo);   // 1.9.7: só o status; estoque não muda
                    if (a.mudaOutros()) atualizarOutrosCampos(c, cols, a);                        // 1.10.1: EAN, NCM, grupo, custo
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
        if (alterados + novos > 0) visao.SistemaVendasSAPExtendido.notificarProdutosAlterados(); // tela de vendas aberta
        return new int[]{alterados, novos};
    }

    // =====================================================================
    // FATURAMENTO (somente leitura: vendas, notas_fiscais, crediario_movimento)
    // =====================================================================
    public static class ResultadoFaturamento {
        public final Map<LocalDate, FaturamentoDia> dias = new LinkedHashMap<>();
        /** {data, forma, qtd, valor} */
        public final List<Object[]> formas = new ArrayList<>();
        public final List<String> avisos = new ArrayList<>();
    }

    public ResultadoFaturamento resumoFaturamento(LocalDate inicio) throws Exception {
        ResultadoFaturamento r = new ResultadoFaturamento();
        String ini = inicio.toString();
        for (LocalDate d = inicio; !d.isAfter(LocalDate.now()); d = d.plusDays(1)) {
            FaturamentoDia f = new FaturamentoDia();
            f.filial = ConfigIntegracao.FILIAL;
            f.data = java.sql.Date.valueOf(d);
            r.dias.put(d, f);
        }
        try (Connection c = conexao()) {
            Set<String> cv = colunas(c, "vendas");
            if (cv.isEmpty()) throw new Exception("Tabela vendas não encontrada no MySQL desta filial.");
            String cred = (cv.contains("eh_crediario") ? "v.eh_crediario = 1 OR " : "") + "UPPER(COALESCE(v.forma_pagamento,'')) LIKE '%CREDIA%' OR UPPER(COALESCE(v.forma_pagamento,'')) LIKE '%CREDIÁ%'";   // 1.18.0: CARTAO CREDITO nao e crediario
            // Pedidos cancelados (Modulo Cancelamento de Pedido) nao entram no faturamento
            String naoCancelado = cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c)
                    ? " AND " + cancelamento.CancelamentoRepository.condicaoNaoCancelado("v") : "";
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT DATE_FORMAT(v.data_venda, '%Y-%m-%d') AS dia, COUNT(*) AS qtd, COALESCE(SUM(v.valor_total),0) AS total, "
                            + "COALESCE(SUM(CASE WHEN " + cred + " THEN v.valor_total ELSE 0 END),0) AS cred "
                            + "FROM vendas v WHERE v.data_venda >= ?" + naoCancelado + " GROUP BY dia")) {
                ps.setString(1, ini);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                        if (f == null) continue;
                        f.qtdVendas = rs.getInt("qtd");
                        f.total = nz(rs.getBigDecimal("total"));
                        f.crediario = nz(rs.getBigDecimal("cred"));
                        f.aVista = f.total.subtract(f.crediario);
                        f.ticket = f.qtdVendas > 0 ? f.total.divide(BigDecimal.valueOf(f.qtdVendas), 2, java.math.RoundingMode.HALF_UP) : BigDecimal.ZERO;
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT DATE_FORMAT(v.data_venda, '%Y-%m-%d') AS dia, "
                            + "UPPER(TRIM(COALESCE(NULLIF(TRIM(v.forma_pagamento),''),'NAO INFORMADO'))) AS forma, "
                            + "COUNT(*) AS qtd, COALESCE(SUM(v.valor_total),0) AS total "
                            + "FROM vendas v WHERE v.data_venda >= ?" + naoCancelado + " GROUP BY dia, forma")) {
                ps.setString(1, ini);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        r.formas.add(new Object[]{LocalDate.parse(rs.getString("dia")), corta(rs.getString("forma"), 40),
                                rs.getInt("qtd"), nz(rs.getBigDecimal("total"))});
                    }
                }
            }
            Set<String> cn = colunas(c, "notas_fiscais");
            if (cn.contains("data_emissao") && cn.contains("tipo_doc") && cn.contains("valor_total")) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT DATE_FORMAT(data_emissao, '%Y-%m-%d') AS dia, UPPER(tipo_doc) AS tipo, COUNT(*) AS qtd, "
                                + "COALESCE(SUM(valor_total),0) AS total FROM notas_fiscais WHERE data_emissao >= ? "
                                + (cn.contains("status") ? "AND (status IS NULL OR UPPER(status) NOT IN ('CANCELADA','REJEITADA','DENEGADA')) " : "")
                                + "GROUP BY dia, tipo")) {
                    ps.setString(1, ini);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                            if (f == null) continue;
                            String t = nv(rs.getString("tipo"));
                            if (t.contains("NFCE")) { f.qtdNfce += rs.getInt("qtd"); f.valorNfce = f.valorNfce.add(nz(rs.getBigDecimal("total"))); }
                            else if (t.contains("NFE")) { f.qtdNfe += rs.getInt("qtd"); f.valorNfe = f.valorNfe.add(nz(rs.getBigDecimal("total"))); }
                        }
                    }
                }
            } else {
                r.avisos.add("Tabela notas_fiscais não encontrada: quantidades de NFC-e/NF-e ficam zeradas.");
            }
            caixaDoDia(c, cv, cn, ini, r);
            Set<String> cc = colunas(c, "crediario_movimento");
            if (cc.contains("data_movimento")) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT DATE_FORMAT(data_movimento, '%Y-%m-%d') AS dia, COALESCE(SUM(CASE "
                                + "WHEN UPPER(COALESCE(forma_pagamento,'')) = 'CANCELAMENTO' THEN 0 "
                                + "WHEN UPPER(COALESCE(forma_pagamento,'')) LIKE 'A VISTA%' THEN 0 "
                                + "WHEN UPPER(tipo_transacao) LIKE 'CRED%' THEN valor "
                                + "WHEN UPPER(COALESCE(forma_pagamento,'')) = 'ESTORNO' THEN -valor ELSE 0 END),0) AS recebido "
                                + "FROM crediario_movimento WHERE data_movimento >= ? GROUP BY dia")) {
                    ps.setString(1, ini);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                            if (f != null) f.recebidoCrediario = nz(rs.getBigDecimal("recebido"));
                        }
                    }
                }
            }
        }
        return r;
    }

    /** Caixa do dia: abertura/fechamento (tabela caixa), pedidos cancelados e notas canceladas. */
    private void caixaDoDia(Connection c, Set<String> cv, Set<String> cn, String ini, ResultadoFaturamento r) {
        try {
            Set<String> cx = colunas(c, "caixa");
            if (cx.contains("data_abertura") && cx.contains("valor_abertura")) {
                String usu = cx.contains("usuario") ? "COALESCE(usuario,'')" : "''";
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT DATE_FORMAT(data_abertura, '%Y-%m-%d') AS dia, " + usu + " AS usu, "
                                + "DATE_FORMAT(data_abertura, '%H:%i') AS hora, COALESCE(valor_abertura,0) AS ab "
                                + "FROM caixa WHERE data_abertura >= ? ORDER BY data_abertura")) {
                    ps.setString(1, ini);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                            if (f == null) continue;
                            BigDecimal ab = nz(rs.getBigDecimal("ab"));
                            f.abertura = f.abertura.add(ab);
                            String item = (nv(rs.getString("usu")) + " " + rs.getString("hora") + " ("
                                    + ab.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',') + ")").trim();
                            f.operadores = corta(f.operadores.isEmpty() ? item : f.operadores + "; " + item, 250);
                        }
                    }
                }
                if (cx.contains("data_fechamento") && cx.contains("valor_fechamento")) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT DATE_FORMAT(data_fechamento, '%Y-%m-%d') AS dia, COALESCE(SUM(valor_fechamento),0) AS fe "
                                    + "FROM caixa WHERE data_fechamento >= ? GROUP BY dia")) {
                        ps.setString(1, ini);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                                if (f != null) f.fechamento = nz(rs.getBigDecimal("fe"));
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            r.avisos.add("Caixa do dia: não foi possível ler a abertura do caixa (" + e.getMessage() + ").");
        }
        try {
            if (cv.contains("status")) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT DATE_FORMAT(v.data_venda, '%Y-%m-%d') AS dia, COUNT(*) AS qtd, COALESCE(SUM(v.valor_total),0) AS total "
                                + "FROM vendas v WHERE v.data_venda >= ? AND " + cancelamento.CancelamentoRepository.condicaoCancelado("v")
                                + " GROUP BY dia")) {
                    ps.setString(1, ini);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                            if (f == null) continue;
                            f.qtdCancelados = rs.getInt("qtd");
                            f.valorCancelados = nz(rs.getBigDecimal("total"));
                        }
                    }
                }
            }
        } catch (Exception e) {
            r.avisos.add("Caixa do dia: não foi possível ler os pedidos cancelados (" + e.getMessage() + ").");
        }
        try {
            if (cn.contains("status") && cn.contains("data_emissao") && cn.contains("valor_total")) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT DATE_FORMAT(data_emissao, '%Y-%m-%d') AS dia, COUNT(*) AS qtd, COALESCE(SUM(valor_total),0) AS total "
                                + "FROM notas_fiscais WHERE data_emissao >= ? AND UPPER(status) = 'CANCELADA' GROUP BY dia")) {
                    ps.setString(1, ini);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            FaturamentoDia f = r.dias.get(LocalDate.parse(rs.getString("dia")));
                            if (f == null) continue;
                            f.qtdNotasCanceladas = rs.getInt("qtd");
                            f.valorNotasCanceladas = nz(rs.getBigDecimal("total"));
                        }
                    }
                }
            }
        } catch (Exception e) {
            r.avisos.add("Caixa do dia: não foi possível ler as notas canceladas (" + e.getMessage() + ").");
        }
    }
}
