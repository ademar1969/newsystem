package entrada;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Consultas (somente leitura) das notas ja lancadas na Entrada de NF-e:
 * notas, itens de uma nota e relacao dos produtos novos cadastrados pelas notas,
 * sempre com o codigo, o estoque atual e a localizacao (produto_complemento).
 */
public class ConsultaEntradaRepository {

    /** Uma nota de entrada (tabela notas_entrada). */
    public static class NotaLancada {
        public int id;
        public Timestamp dataEntrada;
        public java.sql.Date dataEmissao;
        public int numero;
        public int serie;
        public String modelo = "";
        public String cnpj = "";
        public String fornecedor = "";
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public String origem = "";
        public String chave = "";
        public int qtdItens;
        public int qtdNovos;
    }

    /** Item lancado, com os dados atuais do produto. */
    public static class ItemLancado {
        public int idNota;
        public int numeroNota;
        public String fornecedor = "";
        public Timestamp dataEntrada;
        public int nItem;
        public String descricaoNota = "";
        public String acao = "";
        public BigDecimal qtdEstoque = BigDecimal.ZERO;
        public BigDecimal custoUnitario = BigDecimal.ZERO;
        public Integer controle;          // null = item ignorado
        public long codigoProduto;
        public String descricaoProduto = "";
        public String unidade = "";
        public BigDecimal estoqueAtual = BigDecimal.ZERO;
        public BigDecimal preco = BigDecimal.ZERO;
        public String localizacao = "";

        public boolean temProduto() { return controle != null && controle > 0; }
        public boolean novo() { return "CADASTRAR".equalsIgnoreCase(acao); }
    }

    private Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        try {
            estoque.TabelasEstoque.garantir(c); // cria produto_complemento (localizacao) se ainda nao existir
        } catch (Exception e) {
            System.err.println("[Entrada] produto_complemento indisponível: " + e.getMessage());
        }
        return c;
    }

    private static String colEstoque() {
        return ConfigEntrada.COLUNA_ESTOQUE; // validado em ConfigEntrada (somente letras e _)
    }

    /** Notas lancadas entre as datas (pela data de entrada). filtro = fornecedor, CNPJ, numero ou chave. */
    public List<NotaLancada> listarNotas(Date de, Date ate, String filtro) throws Exception {
        String f = filtro == null ? "" : filtro.trim();
        StringBuilder sql = new StringBuilder(
                "SELECT n.ID_NOTA_ENTRADA, n.DATA_ENTRADA, n.DATA_EMISSAO, n.NUMERO, n.SERIE, n.MODELO, n.CNPJ_FORNECEDOR, "
                        + "n.NOME_FORNECEDOR, n.VALOR_TOTAL, n.ORIGEM, n.CHAVE, "
                        + "(SELECT COUNT(*) FROM notas_entrada_itens i WHERE i.ID_NOTA_ENTRADA = n.ID_NOTA_ENTRADA) AS ITENS, "
                        + "(SELECT COUNT(*) FROM notas_entrada_itens i WHERE i.ID_NOTA_ENTRADA = n.ID_NOTA_ENTRADA "
                        + "   AND i.ACAO = 'CADASTRAR') AS NOVOS "
                        + "FROM notas_entrada n WHERE n.DATA_ENTRADA >= ? AND n.DATA_ENTRADA < DATE_ADD(?, INTERVAL 1 DAY)");
        if (!f.isEmpty()) {
            sql.append(" AND (n.NOME_FORNECEDOR LIKE ? OR n.CNPJ_FORNECEDOR LIKE ? OR CAST(n.NUMERO AS CHAR) = ? OR n.CHAVE = ?)");
        }
        sql.append(" ORDER BY n.DATA_ENTRADA DESC");
        List<NotaLancada> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            ps.setDate(1, new java.sql.Date(de.getTime()));
            ps.setDate(2, new java.sql.Date(ate.getTime()));
            if (!f.isEmpty()) {
                String so = f.replaceAll("[^0-9]", "");
                ps.setString(3, "%" + f + "%");
                ps.setString(4, so.isEmpty() ? "-" : "%" + so + "%");
                ps.setString(5, so.isEmpty() ? "-" : so.replaceFirst("^0+(?=.)", ""));
                ps.setString(6, so);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NotaLancada n = new NotaLancada();
                    n.id = rs.getInt("ID_NOTA_ENTRADA");
                    n.dataEntrada = util.DataBanco.ler(rs, "DATA_ENTRADA");
                    n.dataEmissao = rs.getDate("DATA_EMISSAO");
                    n.numero = rs.getInt("NUMERO");
                    n.serie = rs.getInt("SERIE");
                    n.modelo = nv(rs.getString("MODELO"));
                    n.cnpj = nv(rs.getString("CNPJ_FORNECEDOR"));
                    n.fornecedor = nv(rs.getString("NOME_FORNECEDOR"));
                    n.valorTotal = zero(rs.getBigDecimal("VALOR_TOTAL"));
                    n.origem = nv(rs.getString("ORIGEM"));
                    n.chave = nv(rs.getString("CHAVE"));
                    n.qtdItens = rs.getInt("ITENS");
                    n.qtdNovos = rs.getInt("NOVOS");
                    lista.add(n);
                }
            }
        }
        return lista;
    }

    /** Itens de uma nota, com codigo, estoque atual e localizacao do produto. */
    public List<ItemLancado> itensDaNota(int idNota) throws Exception {
        return itens("i.ID_NOTA_ENTRADA = ?", ps -> ps.setInt(1, idNota), " ORDER BY i.N_ITEM");
    }

    /** Produtos novos (ACAO = CADASTRAR) cadastrados pelas notas lancadas no periodo. */
    public List<ItemLancado> produtosNovos(Date de, Date ate, String filtro) throws Exception {
        String f = filtro == null ? "" : filtro.trim();
        String where = "i.ACAO = 'CADASTRAR' AND n.DATA_ENTRADA >= ? AND n.DATA_ENTRADA < DATE_ADD(?, INTERVAL 1 DAY)"
                + (f.isEmpty() ? "" : " AND (p.descricao LIKE ? OR CAST(p.codigo_produto AS CHAR) = ? OR n.NOME_FORNECEDOR LIKE ?)");
        return itens(where, ps -> {
            ps.setDate(1, new java.sql.Date(de.getTime()));
            ps.setDate(2, new java.sql.Date(ate.getTime()));
            if (!f.isEmpty()) {
                ps.setString(3, "%" + f + "%");
                ps.setString(4, f.replaceAll("[^0-9]", "").isEmpty() ? "-" : f.replaceAll("[^0-9]", ""));
                ps.setString(5, "%" + f + "%");
            }
        }, " ORDER BY n.DATA_ENTRADA DESC, i.N_ITEM");
    }

    private interface Parametros { void aplicar(PreparedStatement ps) throws Exception; }

    private List<ItemLancado> itens(String where, Parametros par, String ordem) throws Exception {
        String sql = "SELECT i.ID_NOTA_ENTRADA, n.NUMERO, n.NOME_FORNECEDOR, n.DATA_ENTRADA, i.N_ITEM, i.DESCRICAO, i.ACAO, "
                + "i.QTD_ESTOQUE, i.CUSTO_UNITARIO, i.ID_PRODUTO, p.codigo_produto, p.descricao AS DESC_PRODUTO, p.unidade, "
                + "p." + colEstoque() + " AS ESTOQUE, p.preco, "
                + "c.armazem, c.corredor, c.prateleira, c.posicao "
                + "FROM notas_entrada_itens i "
                + "JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA "
                + "LEFT JOIN produtos p ON p.controle = i.ID_PRODUTO "
                + "LEFT JOIN produto_complemento c ON c.controle = i.ID_PRODUTO "
                + "WHERE " + where + ordem;
        List<ItemLancado> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                par.aplicar(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) lista.add(lerItem(rs, true));
                }
            } catch (java.sql.SQLException e) {
                // Sem a tabela produto_complemento: consulta sem a localizacao
                if (!String.valueOf(e.getMessage()).toLowerCase().contains("produto_complemento")) throw e;
                String sem = sql.replace(", c.armazem, c.corredor, c.prateleira, c.posicao ", " ")
                        .replace("LEFT JOIN produto_complemento c ON c.controle = i.ID_PRODUTO ", "");
                try (PreparedStatement ps = c.prepareStatement(sem)) {
                    par.aplicar(ps);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) lista.add(lerItem(rs, false));
                    }
                }
            }
        }
        return lista;
    }

    private static ItemLancado lerItem(ResultSet rs, boolean comLocal) throws Exception {
        ItemLancado it = new ItemLancado();
        it.idNota = rs.getInt("ID_NOTA_ENTRADA");
        it.numeroNota = rs.getInt("NUMERO");
        it.fornecedor = nv(rs.getString("NOME_FORNECEDOR"));
        it.dataEntrada = util.DataBanco.ler(rs, "DATA_ENTRADA");
        it.nItem = rs.getInt("N_ITEM");
        it.descricaoNota = nv(rs.getString("DESCRICAO"));
        it.acao = nv(rs.getString("ACAO"));
        it.qtdEstoque = zero(rs.getBigDecimal("QTD_ESTOQUE"));
        it.custoUnitario = zero(rs.getBigDecimal("CUSTO_UNITARIO"));
        int ctrl = rs.getInt("ID_PRODUTO");
        it.controle = rs.wasNull() ? null : ctrl;
        it.codigoProduto = rs.getLong("codigo_produto");
        it.descricaoProduto = nv(rs.getString("DESC_PRODUTO")).trim();
        if (it.descricaoProduto.isEmpty()) it.descricaoProduto = it.descricaoNota;
        it.unidade = nv(rs.getString("unidade")).trim();
        it.estoqueAtual = zero(rs.getBigDecimal("ESTOQUE"));
        it.preco = zero(rs.getBigDecimal("preco"));
        if (comLocal) {
            it.localizacao = localizacao(rs.getString("armazem"), rs.getString("corredor"),
                    rs.getString("prateleira"), rs.getString("posicao"));
        }
        return it;
    }

    /** Localizacao atual de varios produtos (para as etiquetas). */
    public java.util.Map<Integer, String> localizacoes(java.util.Collection<Integer> controles) {
        java.util.Map<Integer, String> m = new java.util.HashMap<>();
        if (controles.isEmpty()) return m;
        StringBuilder in = new StringBuilder();
        for (int k = 0; k < controles.size(); k++) in.append(k == 0 ? "?" : ",?");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT controle, armazem, corredor, prateleira, posicao FROM produto_complemento WHERE controle IN (" + in + ")")) {
            int k = 1;
            for (Integer ctrl : controles) ps.setInt(k++, ctrl);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    m.put(rs.getInt(1), localizacao(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
                }
            }
        } catch (Exception e) {
            System.err.println("[Etiquetas] Localização não carregada: " + e.getMessage());
        }
        return m;
    }

    /** Mesmo formato da tela de produtos: "Arm 1 / Corr 03 / Prat 2 / Pos 05". */
    static String localizacao(String armazem, String corredor, String prateleira, String posicao) {
        estoque.ProdutoComplementoRepository.Complemento c = new estoque.ProdutoComplementoRepository.Complemento();
        c.armazem = nv(armazem);
        c.corredor = nv(corredor);
        c.prateleira = nv(prateleira);
        c.posicao = nv(posicao);
        return c.resumo();
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static BigDecimal zero(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }
}
