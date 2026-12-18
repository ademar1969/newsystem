package estoque;

import estoque.EquipamentoRepository.Unidade;

import java.sql.*;
import java.util.*;

/**
 * 1.9.4 - PEDIDO À FÁBRICA (troca de barris).
 *
 *  Envio: pede N cheios de cada equipamento (ex.: 5 x BARRIL 50 L) e lê o código de barras dos VAZIOS que vão.
 *   - vazio NOSSO enviado ............ conta para a troca (sai do estoque, fica NA FÁBRICA)
 *   - pedido > nossos enviados ........ a diferença é EMPRÉSTIMO (a fábrica manda barris dela a mais)
 *   - barril DA FÁBRICA enviado ....... é DEVOLUÇÃO de empréstimo: fica "aguardando aceite" até a fábrica aceitar
 *  Recebimento: lê o código de cada CHEIO que chega. Nosso -> volta ao estoque. Desconhecido -> é barril da fábrica:
 *   é cadastrado com o código dele, como EMPRESTADO (proprietário = fábrica).
 *  Aceite: quando a fábrica aceita a devolução, o barril dela sai do controle (status DEVOLVIDO, histórico fica).
 */
public class PedidoFabricaRepository {

    public static final String ENVIADO = "ENVIADO", RECEBIDO = "RECEBIDO";
    public static final String U_ENVIO = "ENVIO", U_DEVOLUCAO = "DEVOLUCAO", U_RECEBIDO = "RECEBIDO";

    private final EquipamentoRepository repo;
    private final String usuario;

    public PedidoFabricaRepository(String usuario) {
        this.usuario = usuario == null ? "" : usuario;
        this.repo = new EquipamentoRepository(usuario);
    }

    public EquipamentoRepository equipamentos() { return repo; }

    /** Linha do pedido por equipamento. */
    public static class Item {
        public int controle;
        public String descricao = "", codigoProduto = "";
        public int pedida, enviada, devolucao, emprestimo, recebida;
    }

    public static class Pedido {
        public int id;
        public String fornecedor, documento, status, usuario, obs;
        public Timestamp data, dataRecebido;
        public boolean devolucaoAceita;
        public final List<Item> itens = new ArrayList<>();
        public int totalDevolucao() { int n = 0; for (Item i : itens) n += i.devolucao; return n; }
        public int totalEmprestimo() { int n = 0; for (Item i : itens) n += i.emprestimo; return n; }
        public int totalPedido() { int n = 0; for (Item i : itens) n += i.pedida; return n; }
        public int totalRecebido() { int n = 0; for (Item i : itens) n += i.recebida; return n; }
    }

    // ------------------------------------------------------------------ envio

    /**
     * Grava o pedido e manda os vazios lidos para a fábrica.
     * @param pedidos   controle -> quantidade de cheios pedidos
     * @param unidades  ids das unidades lidas no código de barras (todas DISPONÍVEIS)
     * @return número do pedido
     */
    public int criarPedido(String fornecedor, String documento, String obs, Map<Integer, Integer> pedidos, List<Integer> unidades)
            throws SQLException {
        if (fornecedor == null || fornecedor.trim().isEmpty()) throw new SQLException("Informe a fábrica.");
        final String forn = fornecedor.trim().toUpperCase();
        return repo.emTransacao(c -> {
            int id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO equipamento_pedido (fornecedor, documento, data, usuario, status, obs) VALUES (?,?,NOW(),?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, forn);
                ps.setString(2, EquipamentoRepository.vazioParaNull(documento));
                ps.setString(3, usuario);
                ps.setString(4, ENVIADO);
                ps.setString(5, EquipamentoRepository.vazioParaNull(obs));
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); id = rs.getInt(1); }
            }
            String doc = "PEDIDO " + id;
            Map<Integer, int[]> cont = new LinkedHashMap<>(); // controle -> {pedida, enviada, devolucao}
            for (Map.Entry<Integer, Integer> e : pedidos.entrySet())
                if (e.getValue() != null && e.getValue() > 0) cont.computeIfAbsent(e.getKey(), k -> new int[3])[0] = e.getValue();
            Set<Integer> produtos = new LinkedHashSet<>();
            for (int uid : unidades) {
                Unidade u = repo.travar(c, uid);
                String dono;
                try (PreparedStatement ps = c.prepareStatement("SELECT proprietario FROM equipamento_unidade WHERE id=?")) {
                    ps.setInt(1, uid);
                    try (ResultSet rs = ps.executeQuery()) { dono = rs.next() ? rs.getString(1) : null; }
                }
                if (!u.disponivel())
                    throw new SQLException("A unidade " + u.identificacao + " não está na empresa (" + u.status + "). Nada foi gravado.");
                boolean devolucao = dono != null && !dono.trim().isEmpty();
                if (devolucao && !dono.trim().equalsIgnoreCase(forn))
                    throw new SQLException("O barril " + u.identificacao + " é da fábrica " + dono + ", não de " + forn + ". Nada foi gravado.");
                String obsU = devolucao ? "DEVOLUÇÃO DE EMPRÉSTIMO - aguardando aceite da fábrica" : "Troca - " + doc;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, fornecedor_nome=?, data_fornecedor=NOW(), pedido=?, obs=? WHERE id=?")) {
                    ps.setString(1, EquipamentoRepository.NO_FORNECEDOR);
                    ps.setString(2, forn);
                    ps.setString(3, doc);
                    ps.setString(4, obsU);
                    ps.setInt(5, uid);
                    ps.executeUpdate();
                }
                repo.registrarMovimento(c, uid, u.controle, u.identificacao, EquipamentoRepository.MOV_ENVIO_FORNECEDOR, null, forn, doc, obsU);
                vincular(c, id, uid, devolucao ? U_DEVOLUCAO : U_ENVIO);
                cont.computeIfAbsent(u.controle, k -> new int[3])[devolucao ? 2 : 1]++;
                produtos.add(u.controle);
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO equipamento_pedido_item (pedido_id, controle, qtd_pedida, qtd_enviada, qtd_devolucao, qtd_emprestimo) VALUES (?,?,?,?,?,?)")) {
                for (Map.Entry<Integer, int[]> e : cont.entrySet()) {
                    int[] t = e.getValue();
                    ps.setInt(1, id);
                    ps.setInt(2, e.getKey());
                    ps.setInt(3, t[0]);
                    ps.setInt(4, t[1]);
                    ps.setInt(5, t[2]);
                    ps.setInt(6, Math.max(0, t[0] - t[1])); // pedi mais cheios do que mandei vazios: empréstimo
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            for (int ctrl : produtos) repo.recalcularEstoque(c, ctrl);
            return id;
        });
    }

    // ------------------------------------------------------------------ recebimento

    /** Resultado do recebimento de um código lido. */
    public static class Leitura {
        public String codigo;
        public Unidade unidade;      // null = código desconhecido (barril da fábrica que ainda não temos)
        public String problema;      // != null: não pode receber (ex.: já está no estoque)
    }

    /** Confere um código lido no recebimento (não grava nada). */
    public Leitura conferirRecebimento(String codigo) throws SQLException {
        Leitura l = new Leitura();
        l.codigo = codigo == null ? "" : codigo.trim().toUpperCase();
        l.unidade = repo.buscarPorCodigo(l.codigo);
        if (l.unidade != null) {
            if (l.unidade.disponivel()) l.problema = "já está no estoque (verde)";
            else if (l.unidade.comCliente()) l.problema = "está com o cliente " + l.unidade.clienteNome;
        }
        return l;
    }

    /**
     * Recebe os CHEIOS lidos de um pedido.
     * @param ids          unidades conhecidas (NA FÁBRICA) que voltaram
     * @param desconhecidos código -> controle do produto: barris DA FÁBRICA, cadastrados como emprestados
     * @return quantos entraram no estoque
     */
    public int receber(int pedidoId, List<Integer> ids, Map<String, Integer> desconhecidos, String obs) throws SQLException {
        return repo.emTransacao(c -> {
            Pedido p = carregar(c, pedidoId);
            if (p == null) throw new SQLException("Pedido " + pedidoId + " não encontrado.");
            String doc = "PEDIDO " + pedidoId;
            Map<Integer, Integer> porProduto = new HashMap<>();
            Set<Integer> produtos = new LinkedHashSet<>();
            for (int uid : ids) {
                Unidade u = repo.travar(c, uid);
                if (!u.noFornecedor()) continue;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, fornecedor_nome=NULL, data_fornecedor=NULL, pedido=NULL, obs=? WHERE id=?")) {
                    ps.setString(1, EquipamentoRepository.DISPONIVEL);
                    ps.setString(2, EquipamentoRepository.vazioParaNull(obs));
                    ps.setInt(3, uid);
                    ps.executeUpdate();
                }
                repo.registrarMovimento(c, uid, u.controle, u.identificacao, EquipamentoRepository.MOV_RETORNO_FORNECEDOR, null, p.fornecedor, doc, obs);
                vincular(c, pedidoId, uid, U_RECEBIDO);
                porProduto.merge(u.controle, 1, Integer::sum);
                produtos.add(u.controle);
            }
            for (Map.Entry<String, Integer> e : desconhecidos.entrySet()) {
                String cod = e.getKey().trim().toUpperCase();
                int ctrl = e.getValue();
                ProdutoComplementoRepository.marcarControlado(c, ctrl);
                int uid;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO equipamento_unidade (controle, identificacao, status, obs, proprietario) VALUES (?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, ctrl);
                    ps.setString(2, cod);
                    ps.setString(3, EquipamentoRepository.DISPONIVEL);
                    ps.setString(4, "EMPRESTADO pela fábrica - " + doc);
                    ps.setString(5, p.fornecedor);
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); uid = rs.getInt(1); }
                } catch (SQLException ex) {
                    if (ex.getErrorCode() == 1062) throw new SQLException("O código " + cod + " já existe neste produto.", ex);
                    throw ex;
                }
                repo.registrarMovimento(c, uid, ctrl, cod, EquipamentoRepository.MOV_EMPRESTIMO, null, p.fornecedor, doc,
                        "Barril da fábrica recebido (emprestado)");
                vincular(c, pedidoId, uid, U_RECEBIDO);
                porProduto.merge(ctrl, 1, Integer::sum);
                produtos.add(ctrl);
            }
            for (Map.Entry<Integer, Integer> e : porProduto.entrySet()) {
                int n;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_pedido_item SET qtd_recebida = qtd_recebida + ? WHERE pedido_id=? AND controle=?")) {
                    ps.setInt(1, e.getValue());
                    ps.setInt(2, pedidoId);
                    ps.setInt(3, e.getKey());
                    n = ps.executeUpdate();
                }
                if (n == 0) try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO equipamento_pedido_item (pedido_id, controle, qtd_recebida) VALUES (?,?,?)")) {
                    ps.setInt(1, pedidoId);
                    ps.setInt(2, e.getKey());
                    ps.setInt(3, e.getValue());
                    ps.executeUpdate();
                }
            }
            Pedido depois = carregar(c, pedidoId);
            if (depois != null && depois.totalRecebido() >= depois.totalPedido()) {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_pedido SET status=?, data_recebido=NOW() WHERE id=?")) {
                    ps.setString(1, RECEBIDO);
                    ps.setInt(2, pedidoId);
                    ps.executeUpdate();
                }
            }
            for (int ctrl : produtos) repo.recalcularEstoque(c, ctrl);
            return porProduto.values().stream().mapToInt(Integer::intValue).sum();
        });
    }

    // ------------------------------------------------------------------ aceite da devolução

    /** A fábrica aceitou a devolução dos barris dela: saem do controle (fica o histórico). Retorna quantos. */
    public int aceitarDevolucao(int pedidoId) throws SQLException {
        return repo.emTransacao(c -> {
            Pedido p = carregar(c, pedidoId);
            if (p == null) throw new SQLException("Pedido " + pedidoId + " não encontrado.");
            List<Integer> ids = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT unidade_id FROM equipamento_pedido_unidade WHERE pedido_id=? AND tipo=?")) {
                ps.setInt(1, pedidoId);
                ps.setString(2, U_DEVOLUCAO);
                try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getInt(1)); }
            }
            int n = 0;
            for (int uid : ids) {
                Unidade u = repo.travar(c, uid);
                if (!u.noFornecedor()) continue;
                try (PreparedStatement ps = c.prepareStatement("UPDATE equipamento_unidade SET status=?, obs=? WHERE id=?")) {
                    ps.setString(1, EquipamentoRepository.DEVOLVIDO_FABRICA);
                    ps.setString(2, "Devolução aceita pela fábrica - PEDIDO " + pedidoId);
                    ps.setInt(3, uid);
                    ps.executeUpdate();
                }
                repo.registrarMovimento(c, uid, u.controle, u.identificacao, EquipamentoRepository.MOV_DEVOLUCAO_ACEITA, null,
                        p.fornecedor, "PEDIDO " + pedidoId, "Devolução de empréstimo aceita pela fábrica");
                n++;
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE equipamento_pedido SET devolucao_aceita=1 WHERE id=?")) {
                ps.setInt(1, pedidoId);
                ps.executeUpdate();
            }
            return n;
        });
    }

    // ------------------------------------------------------------------ consultas

    public List<Pedido> listar(int limite) throws SQLException {
        List<Integer> ids = new ArrayList<>();
        try (Connection c = repo.conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT id FROM equipamento_pedido ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, limite);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getInt(1)); }
            List<Pedido> l = new ArrayList<>();
            for (int id : ids) { Pedido p = carregar(c, id); if (p != null) l.add(p); }
            return l;
        }
    }

    public Pedido carregar(int id) throws SQLException {
        try (Connection c = repo.conexao()) { return carregar(c, id); }
    }

    /** Unidades ligadas ao pedido (tipo ENVIO, DEVOLUCAO ou RECEBIDO), com a identificação. */
    public List<String[]> unidadesDoPedido(int id) throws SQLException {
        List<String[]> l = new ArrayList<>();
        try (Connection c = repo.conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT pu.tipo, u.identificacao, u.placa_ativo, p.descricao, u.proprietario FROM equipamento_pedido_unidade pu "
                        + "JOIN equipamento_unidade u ON u.id = pu.unidade_id LEFT JOIN produtos p ON p.controle = u.controle "
                        + "WHERE pu.pedido_id=? ORDER BY pu.tipo, p.descricao, u.identificacao")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new String[]{rs.getString(1), nv(rs.getString(2)), nv(rs.getString(3)), nv(rs.getString(4)), nv(rs.getString(5))});
            }
        }
        return l;
    }

    /**
     * Saldo com cada fábrica, por equipamento: {fábrica, descrição, emprestados com a gente (barris dela aqui ou com
     * clientes), devoluções aguardando aceite, nossos que estão lá}.
     */
    public List<String[]> saldos() throws SQLException {
        List<String[]> l = new ArrayList<>();
        String sql = "SELECT forn, descricao, SUM(emp) emp, SUM(aguard) aguard, SUM(nossos) nossos FROM ("
                + " SELECT u.proprietario forn, p.descricao, "
                + "  SUM(CASE WHEN u.status <> 'NO_FORNECEDOR' THEN 1 ELSE 0 END) emp, "
                + "  SUM(CASE WHEN u.status = 'NO_FORNECEDOR' THEN 1 ELSE 0 END) aguard, 0 nossos "
                + " FROM equipamento_unidade u LEFT JOIN produtos p ON p.controle=u.controle "
                + " WHERE u.proprietario IS NOT NULL AND u.proprietario <> '' AND u.status <> 'DEVOLVIDO' GROUP BY u.proprietario, p.descricao "
                + " UNION ALL "
                + " SELECT u.fornecedor_nome, p.descricao, 0, 0, COUNT(*) FROM equipamento_unidade u LEFT JOIN produtos p ON p.controle=u.controle "
                + " WHERE (u.proprietario IS NULL OR u.proprietario = '') AND u.status = 'NO_FORNECEDOR' GROUP BY u.fornecedor_nome, p.descricao "
                + ") x GROUP BY forn, descricao ORDER BY forn, descricao";
        try (Connection c = repo.conexao(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) l.add(new String[]{nv(rs.getString(1)), nv(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getString(5)});
        }
        return l;
    }

    private Pedido carregar(Connection c, int id) throws SQLException {
        Pedido p = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM equipamento_pedido WHERE id=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    p = new Pedido();
                    p.id = id;
                    p.fornecedor = rs.getString("fornecedor");
                    p.documento = rs.getString("documento");
                    p.status = rs.getString("status");
                    p.usuario = rs.getString("usuario");
                    p.obs = rs.getString("obs");
                    p.data = util.DataBanco.ler(rs, "data");
                    p.dataRecebido = util.DataBanco.ler(rs, "data_recebido");
                    p.devolucaoAceita = rs.getBoolean("devolucao_aceita");
                }
            }
        }
        if (p == null) return null;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT i.*, p.descricao, p.codigo_produto FROM equipamento_pedido_item i LEFT JOIN produtos p ON p.controle = i.controle "
                        + "WHERE i.pedido_id=? ORDER BY p.descricao")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Item i = new Item();
                    i.controle = rs.getInt("controle");
                    i.descricao = nv(rs.getString("descricao"));
                    if (i.descricao.isEmpty()) i.descricao = "Produto controle " + i.controle;
                    i.codigoProduto = nv(rs.getString("codigo_produto"));
                    i.pedida = rs.getInt("qtd_pedida");
                    i.enviada = rs.getInt("qtd_enviada");
                    i.devolucao = rs.getInt("qtd_devolucao");
                    i.emprestimo = rs.getInt("qtd_emprestimo");
                    i.recebida = rs.getInt("qtd_recebida");
                    p.itens.add(i);
                }
            }
        }
        return p;
    }

    private static void vincular(Connection c, int pedidoId, int unidadeId, String tipo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO equipamento_pedido_unidade (pedido_id, unidade_id, tipo, data) VALUES (?,?,?,NOW())")) {
            ps.setInt(1, pedidoId);
            ps.setInt(2, unidadeId);
            ps.setString(3, tipo);
            ps.executeUpdate();
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
