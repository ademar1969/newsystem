package estoque;

import util.Conexao;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Liga as VENDAS FINALIZADAS do PDV (tabelas vendas / itens_venda) ao controle de equipamentos.
 *
 * Quando um produto marcado como "controlar por unidade" (ex.: chopeira) é vendido,
 * a unidade disponível vai automaticamente para o cliente da venda (linha vermelha
 * no Controle de Equipamentos).
 *
 *  - Cada venda é processada uma única vez (tabela equipamento_venda_item).
 *  - Se não houver unidade cadastrada/disponível, o sistema cria a unidade
 *    (CRIAR_UNIDADE_AUTOMATICA) ou deixa a venda como pendente.
 *  - Se a venda for cancelada (status com "CANCEL") ou apagada, a unidade volta para o estoque.
 *
 * Roda ao fechar a venda no PDV (F12), ao abrir o Controle/Consulta de Equipamentos
 * e no botão Atualizar.
 */
public class VendaEquipamentoSync {

    /**
     * true = se a venda não encontrar unidade disponível, o sistema CRIA a unidade
     * automaticamente e já a coloca com o cliente (a chopeira saiu fisicamente, então ela existe).
     * false = a venda fica como pendente até alguém cadastrar a unidade.
     */
    public static boolean CRIAR_UNIDADE_AUTOMATICA = true;

    /** Na primeira execução, lê as vendas destes últimos dias (as mais antigas são ignoradas). */
    private static final int DIAS_INICIAIS = 2;

    private static final SimpleDateFormat FMT = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    public static class Resultado {
        public int enviadas;
        public int unidadesCriadas;
        public int devolvidasPorCancelamento;
        /** Vendas que não puderam ser atendidas por falta de unidade disponível. */
        public final List<String> pendencias = new ArrayList<>();
        /** Texto das unidades enviadas nesta execução (para mostrar ao operador). */
        public final List<String> detalhes = new ArrayList<>();
        public String erro;

        public boolean houveMudanca() { return enviadas > 0 || devolvidasPorCancelamento > 0 || unidadesCriadas > 0; }
    }

    private final EquipamentoRepository repo;

    public VendaEquipamentoSync(String usuario) {
        this.repo = new EquipamentoRepository(usuario);
    }

    public synchronized Resultado sincronizar() {
        Resultado r = new Resultado();
        try (Connection c = Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            if (!tabelaExiste(c, "vendas") || !tabelaExiste(c, "itens_venda")) return r;

            String pk = chaveVendas(c);
            boolean temStatus = colunaExiste(c, "vendas", "status");

            devolverCancelados(c, pk, temStatus, r);

            Set<Integer> controlados = produtosControlados(c);
            if (controlados.isEmpty()) return r;

            enviarVendidos(c, pk, temStatus, controlados, dataInicio(c), r);
        } catch (Exception e) {
            r.erro = e.getMessage();
            System.err.println("[Equipamentos] Erro ao ler vendas: " + e.getMessage());
        }
        return r;
    }

    // ------------------------------------------------------------------

    private void enviarVendidos(Connection c, String pk, boolean temStatus, Set<Integer> controlados,
                                Timestamp inicio, Resultado r) throws SQLException {
        StringBuilder in = new StringBuilder();
        for (int ctrl : controlados) in.append(in.length() == 0 ? "" : ",").append(ctrl);

        String sql = "SELECT i.venda_id, CAST(i.codigo_produto AS UNSIGNED) AS controle, SUM(i.quantidade) AS qtd, " +
                "MAX(v.id_cliente) AS id_cliente, MAX(v.nome_cliente) AS nome_cliente, MAX(v.data_venda) AS data_venda, " +
                "MAX(p.descricao) AS descricao " +
                "FROM itens_venda i " +
                "JOIN vendas v ON v." + pk + " = i.venda_id " +
                "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) " +
                "WHERE CAST(i.codigo_produto AS UNSIGNED) IN (" + in + ") " +
                "AND v.data_venda >= ? " +
                (temStatus ? "AND UPPER(COALESCE(v.status,'')) NOT LIKE '%CANCEL%' " : "") +
                "GROUP BY i.venda_id, CAST(i.codigo_produto AS UNSIGNED) " +
                "ORDER BY i.venda_id";

        List<Object[]> linhas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, inicio);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    linhas.add(new Object[]{
                            rs.getLong("venda_id"), rs.getInt("controle"), rs.getDouble("qtd"),
                            rs.getString("id_cliente"), rs.getString("nome_cliente"),
                            rs.getTimestamp("data_venda"), rs.getString("descricao")});
                }
            }
        }

        for (Object[] l : linhas) {
            long vendaId = (Long) l[0];
            int controle = (Integer) l[1];
            int quantidade = (int) Math.ceil((Double) l[2] - 0.0001);
            if (quantidade <= 0) continue;

            int falta = quantidade - contarVinculos(c, vendaId, controle);
            if (falta <= 0) continue;

            String clienteId = l[3] == null ? null : ((String) l[3]).trim();
            String nome = (String) l[4];
            if (nome == null || nome.trim().isEmpty()) nome = ClienteBusca.nomePorId(clienteId);
            if (nome == null || nome.trim().isEmpty()) nome = "CLIENTE " + clienteId;
            String pedido = "VENDA " + vendaId;
            String descr = l[6] != null ? ((String) l[6]).trim() : "produto " + controle;

            // unidade já enviada pela versão anterior para este cliente? aproveita
            falta -= repo.aproveitarUnidadesAntigas(controle, vendaId, falta, clienteId);
            if (falta <= 0) continue;

            int enviadas = repo.enviarParaVenda(controle, vendaId, falta, clienteId, nome, pedido);

            if (enviadas < falta && CRIAR_UNIDADE_AUTOMATICA) {
                for (int i = enviadas; i < falta; i++) {
                    criarUnidadeAutomatica(controle, vendaId);
                    r.unidadesCriadas++;
                }
                enviadas += repo.enviarParaVenda(controle, vendaId, falta - enviadas, clienteId, nome, pedido);
            }
            r.enviadas += enviadas;
            if (enviadas > 0) {
                r.detalhes.add(enviadas + " x " + descr + "  →  " + nome.trim().toUpperCase() + " (" + pedido + ")");
            }

            if (enviadas < falta) {
                Timestamp data = (Timestamp) l[5];
                r.pendencias.add((data != null ? FMT.format(data) + " - " : "") + nome.trim().toUpperCase()
                        + ": falta " + (falta - enviadas) + " x " + descr + " (" + pedido + ")");
            }
        }
    }

    private void criarUnidadeAutomatica(int controle, long vendaId) throws SQLException {
        SQLException ultimo = null;
        for (int tentativa = 0; tentativa < 20; tentativa++) {
            String ident = repo.sugerirIdentificacao(controle);
            if (tentativa > 0) ident = ident + "-" + tentativa;
            try {
                repo.cadastrarUnidade(controle, ident, "Criada automaticamente pela venda " + vendaId);
                return;
            } catch (SQLException e) {
                ultimo = e; // identificação já existe: tenta a próxima
            }
        }
        throw ultimo;
    }

    /** Venda cancelada (status com CANCEL) ou apagada: a unidade ligada a ela volta para o estoque. */
    private void devolverCancelados(Connection c, String pk, boolean temStatus, Resultado r) throws SQLException {
        String sql = "SELECT DISTINCT vi.unidade_id FROM equipamento_venda_item vi " +
                "JOIN equipamento_unidade u ON u.id = vi.unidade_id " +
                "LEFT JOIN vendas v ON v." + pk + " = vi.venda_id " +
                "WHERE vi.ativo = 1 AND u.status = 'EM_CLIENTE' AND (v." + pk + " IS NULL" +
                (temStatus ? " OR UPPER(COALESCE(v.status,'')) LIKE '%CANCEL%'" : "") + ")";
        List<Integer> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) ids.add(rs.getInt(1));
        }
        if (!ids.isEmpty()) {
            r.devolvidasPorCancelamento += repo.devolver(ids, "Devolvida automaticamente: venda cancelada");
        }
    }

    private int contarVinculos(Connection c, long vendaId, int controle) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM equipamento_venda_item WHERE venda_id=? AND controle=?")) {
            ps.setLong(1, vendaId);
            ps.setInt(2, controle);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private Set<Integer> produtosControlados(Connection c) throws SQLException {
        Set<Integer> set = new HashSet<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT controle FROM produto_complemento WHERE controla_unidades=1")) {
            while (rs.next()) set.add(rs.getInt(1));
        }
        return set;
    }

    /** Data a partir da qual as vendas são lidas (gravada na primeira execução). */
    private Timestamp dataInicio(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT valor FROM equipamento_config WHERE chave='inicio_vendas'")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) return Timestamp.valueOf(rs.getString(1));
            }
        }
        Timestamp inicio = new Timestamp(System.currentTimeMillis() - DIAS_INICIAIS * 24L * 60 * 60 * 1000);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO equipamento_config (chave, valor) VALUES ('inicio_vendas', ?)")) {
            ps.setString(1, inicio.toString());
            ps.executeUpdate();
        }
        return inicio;
    }

    /** Nome da chave primária da tabela vendas (id, id_venda...). */
    private static String chaveVendas(Connection c) throws SQLException {
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getPrimaryKeys(c.getCatalog(), null, "vendas")) {
            if (rs.next()) return rs.getString("COLUMN_NAME");
        }
        for (String cand : new String[]{"id", "id_venda", "venda_id", "codigo"}) {
            if (colunaExiste(c, "vendas", cand)) return cand;
        }
        return "id";
    }

    private static boolean colunaExiste(Connection c, String tabela, String coluna) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                        "AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, tabela);
            ps.setString(2, coluna);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static boolean tabelaExiste(Connection c, String nome) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, nome);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }
}
