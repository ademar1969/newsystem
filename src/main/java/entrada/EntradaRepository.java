package entrada;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Acesso ao MySQL do modulo de entrada. */
public class EntradaRepository {

    /** Vinculo lembrado: produto do fornecedor -> produto da base (com o fator de conversao). */
    public static class Vinculo {
        public int idProduto;
        public BigDecimal fator = BigDecimal.ONE;
    }

    /** Precos de venda de um produto: preco, preco_margem (cartao) e margem (% sobre o custo). */
    public static class Precos {
        public BigDecimal preco = BigDecimal.ZERO;
        public BigDecimal precoMargem = BigDecimal.ZERO;
        public BigDecimal margem = BigDecimal.ZERO;
    }

    private Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return c;
    }

    private static String colEstoque() {
        return ConfigEntrada.COLUNA_ESTOQUE; // validado em ConfigEntrada (somente letras e _)
    }

    public List<ProdutoBase> carregarProdutos() throws Exception {
        boolean loja = !ConfigEntrada.LOJA.isEmpty();
        String sql = "SELECT controle, codigo_produto, ean, descricao, unidade, ncm, custo, "
                + colEstoque() + " AS saldo FROM produtos" + (loja ? " WHERE loja = ?" : "");
        List<ProdutoBase> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (loja) ps.setInt(1, Integer.parseInt(ConfigEntrada.LOJA));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ProdutoBase p = new ProdutoBase();
                    p.controle = rs.getInt("controle");
                    p.codigoProduto = rs.getLong("codigo_produto");
                    p.ean = nv(rs.getString("ean")).replaceAll("[^0-9]", "");
                    p.descricao = nv(rs.getString("descricao")).trim();
                    p.unidade = nv(rs.getString("unidade")).trim();
                    p.ncm = nv(rs.getString("ncm")).replaceAll("[^0-9]", "");
                    p.custo = rs.getBigDecimal("custo") == null ? BigDecimal.ZERO : rs.getBigDecimal("custo");
                    p.saldo = rs.getBigDecimal("saldo") == null ? BigDecimal.ZERO : rs.getBigDecimal("saldo");
                    lista.add(p);
                }
            }
        }
        return lista;
    }

    /** Precos atuais de todos os produtos, por controle. */
    public Map<Integer, Precos> carregarPrecos() throws Exception {
        boolean loja = !ConfigEntrada.LOJA.isEmpty();
        String sql = "SELECT controle, preco, preco_margem, margem FROM produtos" + (loja ? " WHERE loja = ?" : "");
        Map<Integer, Precos> m = new HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (loja) ps.setInt(1, Integer.parseInt(ConfigEntrada.LOJA));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Precos p = new Precos();
                    p.preco = zero(rs.getBigDecimal("preco"));
                    p.precoMargem = zero(rs.getBigDecimal("preco_margem"));
                    p.margem = zero(rs.getBigDecimal("margem"));
                    m.put(rs.getInt("controle"), p);
                }
            }
        }
        return m;
    }

    private static BigDecimal zero(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    public Map<String, Vinculo> carregarVinculos(String cnpjFornecedor) throws Exception {
        Map<String, Vinculo> m = new HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT CODIGO_FORNECEDOR, ID_PRODUTO, FATOR FROM produto_fornecedor WHERE CNPJ_FORNECEDOR = ?")) {
            ps.setString(1, cnpjFornecedor);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Vinculo v = new Vinculo();
                    v.idProduto = rs.getInt("ID_PRODUTO");
                    BigDecimal f = rs.getBigDecimal("FATOR");
                    v.fator = f == null || f.signum() <= 0 ? BigDecimal.ONE : f;
                    m.put(ComparadorProdutos.chaveVinculo(cnpjFornecedor, rs.getString("CODIGO_FORNECEDOR")), v);
                }
            }
        }
        return m;
    }

    /** Retorna a data de entrada se a nota ja foi importada, ou null. */
    public String notaJaImportada(NotaEntrada n) throws Exception {
        String sql = "SELECT DATA_ENTRADA FROM notas_entrada WHERE (CHAVE = ? AND CHAVE <> '') "
                + "OR (CNPJ_FORNECEDOR = ? AND MODELO = ? AND SERIE = ? AND NUMERO = ?) LIMIT 1";
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, n.chave);
            ps.setString(2, n.cnpjFornecedor);
            ps.setString(3, n.modelo);
            ps.setInt(4, inteiro(n.serie));
            ps.setInt(5, inteiro(n.numero));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? String.valueOf(util.DataBanco.ler(rs, 1)) : null;
            }
        }
    }

    /** Verificacao rapida so pela chave (usada antes de baixar da SEFAZ). */
    public String notaJaImportadaPorChave(String chave) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT DATA_ENTRADA FROM notas_entrada WHERE CHAVE = ? LIMIT 1")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? String.valueOf(util.DataBanco.ler(rs, 1)) : null;
            }
        }
    }

    /**
     * Grava tudo numa unica transacao: nota, itens, produtos novos, estoque, custo e vinculos.
     * Se qualquer passo falhar, nada e gravado.
     */
    public int gravar(NotaEntrada n) throws Exception {
        return gravar(n, null);
    }

    /**
     * @param precos novos precos de venda por item (itens fora do mapa nao tem o preco alterado).
     */
    public int gravar(NotaEntrada n, Map<ItemEntrada, Precos> precos) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int idNota;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO notas_entrada (CHAVE, MODELO, SERIE, NUMERO, CNPJ_FORNECEDOR, NOME_FORNECEDOR, "
                                + "DATA_EMISSAO, VALOR_PRODUTOS, VALOR_TOTAL, ORIGEM) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, n.chave.isEmpty() ? null : n.chave);
                    ps.setString(2, n.modelo);
                    ps.setInt(3, inteiro(n.serie));
                    ps.setInt(4, inteiro(n.numero));
                    ps.setString(5, n.cnpjFornecedor);
                    ps.setString(6, corta(n.nomeFornecedor, 150));
                    ps.setString(7, n.dataEmissao.matches("\\d{4}-\\d{2}-\\d{2}") ? n.dataEmissao : null);
                    ps.setBigDecimal(8, n.valorProdutos);
                    ps.setBigDecimal(9, n.valorTotal);
                    ps.setString(10, n.origem);
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); idNota = rs.getInt(1); }
                }

                for (ItemEntrada it : n.itens) {
                    if (it.acao == ItemEntrada.Acao.IGNORAR) {
                        inserirItem(c, idNota, it, null);
                        continue;
                    }
                    if (it.acao == ItemEntrada.Acao.CADASTRAR || it.produto == null) {
                        it.produto = cadastrarProduto(c, it, n.nomeFornecedor);
                    } else {
                        atualizarProduto(c, it);
                    }
                    // Ficha Kardex: entrada por nota (fornecedor, numero, data/hora e operador)
                    estoque.Kardex.registrar(c, it.produto.controle, it.quantidadeEstoque().doubleValue(),
                            estoque.Kardex.ENTRADA_NF, estoque.Kardex.info()
                                    .doc("NF " + n.numero + (n.serie == null || n.serie.isEmpty() ? "" : "/" + n.serie))
                                    .pessoa(n.nomeFornecedor + (n.cnpjFornecedor == null || n.cnpjFornecedor.isEmpty()
                                            ? "" : " - CNPJ " + n.cnpjFornecedor))
                                    .origem("Entrada de NF-e (" + n.origem + ")"));
                    inserirItem(c, idNota, it, it.produto.controle);
                    salvarVinculo(c, n.cnpjFornecedor, it);
                    Precos pv = precos == null ? null : precos.get(it);
                    if (pv != null) atualizarPreco(c, it.produto.controle, pv);
                }
                c.commit();
                return idNota;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    private void atualizarProduto(Connection c, ItemEntrada it) throws Exception {
        // Soma o estoque, grava o ultimo custo e completa EAN/NCM se estiverem vazios no cadastro
        String sql = "UPDATE produtos SET " + colEstoque() + " = COALESCE(" + colEstoque() + ",0) + ?, custo = ?, "
                + "ean = CASE WHEN (ean IS NULL OR ean = '') AND ? <> '' THEN ? ELSE ean END, "
                + "ncm = CASE WHEN (ncm IS NULL OR ncm = '') AND ? <> '' THEN ? ELSE ncm END "
                + "WHERE controle = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBigDecimal(1, it.quantidadeEstoque());
            ps.setBigDecimal(2, it.custoUnitarioEstoque().setScale(2, RoundingMode.HALF_UP));
            ps.setString(3, it.ean);
            ps.setString(4, it.ean);
            ps.setString(5, it.ncm);
            ps.setString(6, it.ncm);
            ps.setInt(7, it.produto.controle);
            ps.executeUpdate();
        }
    }

    private void atualizarPreco(Connection c, int controle, Precos p) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE produtos SET preco = ?, preco_margem = ?, margem = ? WHERE controle = ?")) {
            ps.setBigDecimal(1, p.preco.setScale(2, RoundingMode.HALF_UP));
            ps.setBigDecimal(2, p.precoMargem.setScale(2, RoundingMode.HALF_UP));
            ps.setBigDecimal(3, p.margem.setScale(2, RoundingMode.HALF_UP));
            ps.setInt(4, controle);
            ps.executeUpdate();
        }
    }

    private ProdutoBase cadastrarProduto(Connection c, ItemEntrada it, String fornecedor) throws Exception {
        long codigo;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(MAX(codigo_produto),0) + 1 FROM produtos FOR UPDATE");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            codigo = rs.getLong(1);
        }
        BigDecimal custo = it.custoUnitarioEstoque().setScale(2, RoundingMode.HALF_UP);
        BigDecimal margem = BigDecimal.valueOf(ConfigEntrada.MARGEM_PADRAO_NOVOS);
        BigDecimal preco = custo.multiply(BigDecimal.ONE.add(margem.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
        // Entrada com ST (1403/2403) -> venda 5405; demais -> 5102
        String cfopVenda = it.cfop.endsWith("403") || it.cfop.endsWith("401") ? "5405" : "5102";

        String sql = "INSERT INTO produtos (loja, codigo_produto, ean, descricao, preco, custo, margem, unidade, ncm, cfop, "
                + "fornecedor, " + colEstoque() + ", data_cadastro) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,CURDATE())";
        int controle;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (ConfigEntrada.LOJA.isEmpty()) ps.setNull(1, java.sql.Types.INTEGER);
            else ps.setInt(1, Integer.parseInt(ConfigEntrada.LOJA));
            ps.setLong(2, codigo);
            ps.setString(3, it.ean.isEmpty() ? null : it.ean);
            ps.setString(4, corta(it.descricao.toUpperCase(), 255));
            ps.setBigDecimal(5, preco);
            ps.setBigDecimal(6, custo);
            ps.setBigDecimal(7, margem);
            ps.setString(8, it.unidadeEstoque());
            ps.setString(9, it.ncm);
            ps.setString(10, cfopVenda);
            ps.setString(11, corta(fornecedor, 150));
            ps.setBigDecimal(12, it.quantidadeEstoque());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); controle = rs.getInt(1); }
        }
        ProdutoBase p = new ProdutoBase();
        p.controle = controle;
        p.codigoProduto = codigo;
        p.descricao = it.descricao.toUpperCase();
        p.ean = it.ean;
        return p;
    }

    private void inserirItem(Connection c, int idNota, ItemEntrada it, Integer idProduto) throws Exception {
        String sql = "INSERT INTO notas_entrada_itens (ID_NOTA_ENTRADA, N_ITEM, CODIGO_FORNECEDOR, DESCRICAO, EAN, NCM, CFOP, "
                + "UNIDADE, QUANTIDADE, VALOR_UNITARIO, VALOR_TOTAL, FATOR, QTD_ESTOQUE, CUSTO_UNITARIO, ID_PRODUTO, ACAO) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idNota);
            ps.setInt(2, it.numeroItem);
            ps.setString(3, corta(it.codigoFornecedor, 60));
            ps.setString(4, corta(it.descricao, 255));
            ps.setString(5, it.ean);
            ps.setString(6, it.ncm);
            ps.setString(7, it.cfop);
            ps.setString(8, it.unidade);
            ps.setBigDecimal(9, it.quantidade);
            ps.setBigDecimal(10, it.valorUnitario);
            ps.setBigDecimal(11, it.valorTotal);
            ps.setBigDecimal(12, it.fator);
            ps.setBigDecimal(13, it.quantidadeEstoque());
            ps.setBigDecimal(14, it.custoUnitarioEstoque());
            if (idProduto == null) ps.setNull(15, java.sql.Types.INTEGER); else ps.setInt(15, idProduto);
            ps.setString(16, it.acao.name());
            ps.executeUpdate();
        }
    }

    private void salvarVinculo(Connection c, String cnpj, ItemEntrada it) throws Exception {
        if (it.codigoFornecedor == null || it.codigoFornecedor.isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO produto_fornecedor (CNPJ_FORNECEDOR, CODIGO_FORNECEDOR, ID_PRODUTO, FATOR) VALUES (?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE ID_PRODUTO = VALUES(ID_PRODUTO), FATOR = VALUES(FATOR)")) {
            ps.setString(1, cnpj);
            ps.setString(2, it.codigoFornecedor.trim().toUpperCase());
            ps.setInt(3, it.produto.controle);
            ps.setBigDecimal(4, it.fator);
            ps.executeUpdate();
        }
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static int inteiro(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
