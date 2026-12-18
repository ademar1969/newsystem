package visao;

import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Acesso ao banco das vendas finalizadas (tabelas "vendas" e "itens_venda").
 * Usado pelo painel de pedidos, pela impressão do pedido e pela integração fiscal.
 */
public class VendaFinalizadaDAO {

    private static String colunaIdVendas = null; // descoberta automaticamente

    public static Connection obterConexao() throws SQLException {
        return util.Conexao.getConexao(); // configuracao.xml (sem endereco fixo)
    }

    /** Descobre o nome da chave primária da tabela vendas (id, id_venda...). */
    private static String getColunaId(Connection conn) {
        if (colunaIdVendas != null) return colunaIdVendas;
        try (ResultSet rs = conn.getMetaData().getPrimaryKeys(conn.getCatalog(), null, "vendas")) {
            if (rs.next()) colunaIdVendas = rs.getString("COLUMN_NAME");
        } catch (Exception ignored) { }
        if (colunaIdVendas == null) colunaIdVendas = "id";
        return colunaIdVendas;
    }

    /**
     * Lista as vendas dos últimos "dias" (1 = somente hoje).
     * Cada linha: {id, dataHora, cliente, valorTotal, formaPagamento, situacao (FINALIZADO / CANCELADO)}
     */
    public static List<Object[]> listarVendas(int dias) {
        List<Object[]> lista = new ArrayList<>();
        try (Connection conn = obterConexao()) {
            String colId = getColunaId(conn);
            String situacao = cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)
                    ? "CASE WHEN " + cancelamento.CancelamentoRepository.condicaoCancelado("") + " THEN 'CANCELADO' ELSE 'FINALIZADO' END"
                    : "'FINALIZADO'";
            String sql = "SELECT " + colId + " AS id_pedido, data_venda, nome_cliente, valor_total, forma_pagamento, " +
                    situacao + " AS situacao " +
                    "FROM vendas WHERE data_venda >= DATE_SUB(CURDATE(), INTERVAL ? DAY) " +
                    "ORDER BY data_venda DESC, " + colId + " DESC";
            try (PreparedStatement st = conn.prepareStatement(sql)) {
                st.setInt(1, Math.max(0, dias - 1));
                try (ResultSet rs = st.executeQuery()) {
                    while (rs.next()) {
                        lista.add(new Object[]{
                                rs.getLong("id_pedido"),
                                util.DataBanco.ler(rs, "data_venda"),
                                rs.getString("nome_cliente"),
                                rs.getDouble("valor_total"),
                                rs.getString("forma_pagamento"),
                                rs.getString("situacao")
                        });
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Erro ao listar vendas finalizadas: " + e.getMessage());
        }
        return lista;
    }

    /**
     * 1.36.0: um pedido pelo número, de qualquer data (mesmo formato de linha de listarVendas).
     * Devolve null se o pedido não existir.
     */
    public static Object[] buscarVenda(long idVenda) {
        try (Connection conn = obterConexao()) {
            String colId = getColunaId(conn);
            String situacao = cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(conn)
                    ? "CASE WHEN " + cancelamento.CancelamentoRepository.condicaoCancelado("") + " THEN 'CANCELADO' ELSE 'FINALIZADO' END"
                    : "'FINALIZADO'";
            String sql = "SELECT " + colId + " AS id_pedido, data_venda, nome_cliente, valor_total, forma_pagamento, " +
                    situacao + " AS situacao FROM vendas WHERE " + colId + " = ?";
            try (PreparedStatement st = conn.prepareStatement(sql)) {
                st.setLong(1, idVenda);
                try (ResultSet rs = st.executeQuery()) {
                    if (rs.next()) {
                        return new Object[]{
                                rs.getLong("id_pedido"),
                                util.DataBanco.ler(rs, "data_venda"),
                                rs.getString("nome_cliente"),
                                rs.getDouble("valor_total"),
                                rs.getString("forma_pagamento"),
                                rs.getString("situacao")
                        };
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Erro ao buscar o pedido " + idVenda + ": " + e.getMessage());
        }
        return null;
    }

    /** Dados do cabeçalho da venda (todas as colunas da tabela vendas). */
    public static Map<String, Object> buscarCabecalho(long idVenda) {
        Map<String, Object> dados = new LinkedHashMap<>();
        try (Connection conn = obterConexao()) {
            String sql = "SELECT * FROM vendas WHERE " + getColunaId(conn) + " = ?";
            try (PreparedStatement st = conn.prepareStatement(sql)) {
                st.setLong(1, idVenda);
                try (ResultSet rs = st.executeQuery()) {
                    if (rs.next()) {
                        ResultSetMetaData md = rs.getMetaData();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            dados.put(md.getColumnLabel(i).toLowerCase(), rs.getObject(i));
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Erro ao buscar venda " + idVenda + ": " + e.getMessage());
        }
        return dados;
    }

    /**
     * Dados da empresa (tabela "empresa") para o cabeçalho dos documentos.
     * Usa o id definido em fiscal.properties (empresa.id); se vazio, a primeira empresa cadastrada.
     */
    public static Map<String, Object> buscarEmpresa() {
        Map<String, Object> dados = new LinkedHashMap<>();
        String idCfg = ConfiguracaoFiscal.get("empresa.id", "");
        String sql = idCfg.isEmpty()
                ? "SELECT * FROM empresa ORDER BY id LIMIT 1"
                : "SELECT * FROM empresa WHERE id = ?";
        try (Connection conn = obterConexao();
             PreparedStatement st = conn.prepareStatement(sql)) {
            if (!idCfg.isEmpty()) st.setInt(1, Integer.parseInt(idCfg));
            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    ResultSetMetaData md = rs.getMetaData();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        dados.put(md.getColumnLabel(i).toLowerCase(), rs.getObject(i));
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Erro ao buscar dados da empresa: " + e.getMessage());
        }
        return dados;
    }

    /**
     * Itens da venda. Cada linha: {codigo, descricao, quantidade, valorUnitario, valorTotal}
     * codigo = produtos.codigo_produto (o "codigo" do cadastro); sem ele, o que foi gravado na venda (controle).
     */
    private static PreparedStatement prepararItens(Connection conn, String sql) throws SQLException {
        fiscal.ItemEspecial.garantirColunas(conn);
        return conn.prepareStatement(sql);
    }

    /** "*** CONSIGNADO (SEM VALOR) ***" para imprimir abaixo do item ("" se for item normal). */
    private static String linhaTipo(ResultSet rs) throws SQLException {
        String t = fiscal.ItemEspecial.normalizar(rs.getString("tipo_item"));
        if (t.isEmpty()) return "";
        String fat = rs.getString("faturado_pedidos");
        double dev = rs.getDouble("devolvido_qtd");
        return "*** " + t + " (SEM VALOR)" + (fat == null || fat.trim().isEmpty() ? "" : " - FATURADO NO PEDIDO " + fat.trim())
                + (dev > 0 ? " - DEVOLVIDO " + FaturarItensSemValor.fmtQtd(dev) : "") + " ***";
    }

    /**
     * Itens do pedido: {codigo, descricao, quantidade, valor unitario, valor total, linha do tipo (1.31.4)}.
     */
    public static List<Object[]> buscarItens(long idVenda) {
        List<Object[]> itens = new ArrayList<>();
        // 1.31.4: tipo_item (brinde / bonificado / troca / consignado) vai na 6a posicao: linha abaixo do item
        String sql = "SELECT i.codigo_produto, p.codigo_produto AS cod_cadastro, p.descricao, i.quantidade, i.valor_unitario, i.valor_total, " +
                "i.tipo_item, i.faturado_pedidos, i.devolvido_qtd " +
                "FROM itens_venda i LEFT JOIN produtos p ON p.controle = i.codigo_produto " +
                "WHERE i.venda_id = ? ORDER BY i.id";
        try (Connection conn = obterConexao();
             PreparedStatement st = prepararItens(conn, sql)) {
            st.setLong(1, idVenda);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    String desc = rs.getString("descricao");
                    String codCad = rs.getString("cod_cadastro");
                    codCad = codCad == null ? "" : codCad.trim();
                    itens.add(new Object[]{
                            !codCad.isEmpty() && !"0".equals(codCad) ? codCad : rs.getString("codigo_produto"),
                            desc != null ? desc : "PRODUTO " + rs.getString("codigo_produto"),
                            rs.getDouble("quantidade"),
                            rs.getDouble("valor_unitario"),
                            rs.getDouble("valor_total"),
                            linhaTipo(rs)
                    });
                }
            }
        } catch (Exception e) {
            System.err.println("Erro ao buscar itens da venda " + idVenda + ": " + e.getMessage());
        }
        return itens;
    }
}
