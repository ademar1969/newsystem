package estoque;

import util.Conexao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Controle de equipamentos por unidade (chopeira, barril, freezer...).
 *
 * Regra do estoque: para um produto controlado, o saldo em 'produtos'
 * passa a ser o número de unidades DISPONÍVEIS (as que estão na empresa).
 * Depois de cada operação o saldo é recalculado a partir das unidades,
 * então ele nunca "descola" da realidade.
 *
 * Toda operação roda numa transação: ou grava tudo, ou nada.
 */
public class EquipamentoRepository {

    public static final String DISPONIVEL = "DISPONIVEL";
    public static final String EM_CLIENTE = "EM_CLIENTE";

    /**
     * Descricao do equipamento (alias "u" = equipamento_unidade, "p" = produtos pelo controle). Se o produto nao vier
     * pelo controle, tenta pelo codigo do produto (unidade gravada com o codigo); sem nada, "PRODUTO n (sem descricao...)".
     */
    public static final String SQL_DESCRICAO = "COALESCE(NULLIF(TRIM(p.descricao),''), "
            + "(SELECT NULLIF(TRIM(px.descricao),'') FROM produtos px WHERE px.codigo_produto = u.controle ORDER BY px.controle LIMIT 1), "
            + "CONCAT('PRODUTO ', u.controle, ' (sem descrição no cadastro)'))";
    public static final String SQL_CODIGO = "COALESCE(p.codigo_produto, "
            + "(SELECT px.codigo_produto FROM produtos px WHERE px.codigo_produto = u.controle LIMIT 1))";
    /** 1.9.4: unidade enviada à fábrica / fornecedor (ex.: barril para encher). Sai do estoque até voltar. */
    public static final String NO_FORNECEDOR = "NO_FORNECEDOR";
    /** Tipos de movimento (extrato) do envio e retorno do fornecedor (coluna tipo tem 12 posições). */
    public static final String MOV_ENVIO_FORNECEDOR = "ENVIO_FORN", MOV_RETORNO_FORNECEDOR = "RETORNO_FORN";
    /** 1.9.4: barril da fábrica que chegou emprestado / que foi devolvido e aceito pela fábrica. */
    public static final String MOV_EMPRESTIMO = "EMPRESTIMO", MOV_DEVOLUCAO_ACEITA = "DEVOL_ACEITA";
    /** Barril emprestado devolvido à fábrica e ACEITO por ela: sai do controle (fica só o histórico). */
    public static final String DEVOLVIDO_FABRICA = "DEVOLVIDO";
    /** Linha "virtual" da tela: produto controlado que ainda não tem nenhuma unidade cadastrada. */
    public static final String SEM_UNIDADE = "SEM_UNIDADE";

    public static class Unidade {
        public int id;
        public int controle;
        public String codigoProduto;
        public String descricao;
        public String identificacao;
        public String status;
        public String clienteId;
        public String clienteNome;
        public Timestamp dataSaida;
        public String pedido;
        public String obs;
        /** 1.9.4: placa de ativo fixo (patrimônio) da unidade. */
        public String placaAtivo;
        /** 1.9.4: fornecedor / fábrica onde a unidade está e desde quando. */
        public String fornecedorNome;
        public Timestamp dataFornecedor;
        /** 1.9.4: null = equipamento nosso; preenchido = nome da fábrica dona (barril EMPRESTADO). */
        public String proprietario;
        /** 1.10.0: agenda (opcional): entrega prevista, dia do evento, retirada prevista. */
        public java.sql.Date dataEntrega, dataEvento, dataRetirada;
        /** 1.10.0: o que foi junto (ficha / kit da chopeira + codigos lidos no Controle de Anexos). */
        public String acompanha;

        public boolean temAgenda() { return dataEntrega != null || dataEvento != null || dataRetirada != null; }

        public boolean emprestado() { return proprietario != null && !proprietario.trim().isEmpty(); }
        public boolean disponivel() { return DISPONIVEL.equals(status); }
        public boolean comCliente() { return EM_CLIENTE.equals(status); }
        public boolean noFornecedor() { return NO_FORNECEDOR.equals(status); }
        public boolean semUnidade() { return SEM_UNIDADE.equals(status); }

        /** Texto da situação para telas e relatórios. */
        public String situacaoTexto() {
            String s = semUnidade() ? "SEM UNIDADE" : disponivel() ? "DISPONÍVEL" : noFornecedor() ? "NA FÁBRICA" : "COM CLIENTE";
            return emprestado() ? s + " (da fábrica)" : s;
        }
    }

    public static class Movimento {
        public Timestamp data;
        public String tipo;
        public int controle;
        public String identificacao;
        public String clienteNome;
        public String pedido;
        public String usuario;
        public String obs;
    }

    public static class Produto {
        public final int controle;
        public final String descricao;
        public final String codigoProduto;

        public Produto(int controle, String descricao) {
            this(controle, descricao, null);
        }

        public Produto(int controle, String descricao, String codigoProduto) {
            this.controle = controle;
            this.descricao = descricao;
            this.codigoProduto = codigoProduto;
        }

        @Override public String toString() {
            return descricao + "   [Cód. " + (codigoProduto == null || codigoProduto.isEmpty() ? "-" : codigoProduto)
                    + " | Controle " + controle + "]";
        }
    }

    public static class ClienteComEquipamento {
        public final String clienteId;
        public final String clienteNome;
        public final int quantidade;

        ClienteComEquipamento(String id, String nome, int qtd) {
            clienteId = id;
            clienteNome = nome;
            quantidade = qtd;
        }

        @Override public String toString() { return clienteNome + "  (" + quantidade + " equip.)"; }
    }

    private final String usuario;

    public EquipamentoRepository(String usuario) {
        this.usuario = usuario == null ? "" : usuario;
    }

    // ------------------------------------------------------------------ consultas

    /**
     * Produtos marcados como equipamento controlado ou que já têm unidades cadastradas.
     * Parte do controle (complemento / unidades) e não de 'produtos': se o produto foi excluído ou o cadastro
     * foi reimportado com outros números, o equipamento continua aparecendo ("PRODUTO n (sem descrição...)"),
     * como já acontece na tela de Controle de Equipamentos. Antes a lista ficava vazia sem aviso.
     */
    public List<Produto> produtosControlados() throws SQLException {
        String sql = "SELECT u.controle, " + SQL_DESCRICAO + " AS descricao, " + SQL_CODIGO + " AS codigo_produto FROM ("
                + " SELECT controle FROM produto_complemento WHERE controla_unidades=1"
                + " UNION SELECT controle FROM equipamento_unidade WHERE status <> '" + DEVOLVIDO_FABRICA + "'"
                + ") u LEFT JOIN produtos p ON p.controle = u.controle "
                + "ORDER BY descricao";
        List<Produto> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) lista.add(new Produto(rs.getInt(1), rs.getString(2), rs.getString(3)));
        }
        return lista;
    }

    public Produto buscarProduto(int controle) throws SQLException {
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("SELECT controle, descricao, codigo_produto FROM produtos WHERE controle=?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Produto(rs.getInt(1), rs.getString(2), rs.getString(3)) : null;
            }
        }
    }

    /**
     * @param controle produto (null = todos)
     * @param status   DISPONIVEL, EM_CLIENTE ou null (todos)
     * @param cliente  parte do nome do cliente (null/vazio = todos)
     */
    public List<Unidade> listar(Integer controle, String status, String cliente) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT u.*, " + SQL_DESCRICAO + " AS descricao, " + SQL_CODIGO + " AS codigo_produto FROM equipamento_unidade u " +
                        "LEFT JOIN produtos p ON p.controle = u.controle WHERE 1=1 ");
        List<Object> params = new ArrayList<>();
        if (controle != null) { sql.append("AND u.controle=? "); params.add(controle); }
        if (status != null) { sql.append("AND u.status=? "); params.add(status); }
        else sql.append("AND u.status <> '" + DEVOLVIDO_FABRICA + "' "); // barril emprestado já devolvido não aparece
        if (cliente != null && !cliente.trim().isEmpty()) {
            sql.append("AND u.cliente_nome LIKE ? ");
            params.add("%" + cliente.trim() + "%");
        }
        sql.append("ORDER BY p.descricao, u.identificacao");

        List<Unidade> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lista.add(lerUnidade(rs));
            }
        }
        return lista;
    }

    /** 1.10.0: datas digitadas na venda para este produto {entrega, evento, retirada} (nulls se nao tiver). */
    static java.time.LocalDate[] agendaDaVenda(Connection c, long vendaId, int controle) {
        java.time.LocalDate[] r = new java.time.LocalDate[3];
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT data_entrega, data_evento, data_retirada FROM equipamento_agenda_venda WHERE venda_id=? AND controle=?")) {
            ps.setLong(1, vendaId);
            ps.setInt(2, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) for (int k = 0; k < 3; k++) { java.sql.Date d = rs.getDate(k + 1); r[k] = d == null ? null : d.toLocalDate(); }
            }
        } catch (SQLException semTabela) { /* sem agenda */ }
        return r;
    }

    /** 1.10.0: texto "ACOMPANHA: ..." guardado na venda para este produto ("" se nao tiver). */
    static String acompanhaDaVenda(Connection c, long vendaId, int controle) {
        try (PreparedStatement ps = c.prepareStatement("SELECT obs_kit FROM equipamento_agenda_venda WHERE venda_id=? AND controle=?")) {
            ps.setLong(1, vendaId);
            ps.setInt(2, controle);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? vazioParaNull(rs.getString(1)) : null; }
        } catch (SQLException semColuna) {
            return null;
        }
    }

    /** 1.10.0: grava as datas digitadas na venda e o que acompanha (uma linha por produto controlado). */
    public static void gravarAgendaDaVenda(long vendaId, int controle, java.time.LocalDate entrega, java.time.LocalDate evento,
                                           java.time.LocalDate retirada) throws SQLException {
        gravarAgendaDaVenda(vendaId, controle, entrega, evento, retirada, null);
    }

    public static void gravarAgendaDaVenda(long vendaId, int controle, java.time.LocalDate entrega, java.time.LocalDate evento,
                                           java.time.LocalDate retirada, String acompanha) throws SQLException {
        String acomp = acompanha == null || acompanha.trim().isEmpty() ? null
                : (acompanha.trim().length() > 600 ? acompanha.trim().substring(0, 600) : acompanha.trim());
        if (entrega == null && evento == null && retirada == null && acomp == null) return;
        try (Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "REPLACE INTO equipamento_agenda_venda (venda_id, controle, data_entrega, data_evento, data_retirada, obs_kit) VALUES (?,?,?,?,?,?)")) {
                ps.setLong(1, vendaId);
                ps.setInt(2, controle);
                ps.setDate(3, entrega == null ? null : java.sql.Date.valueOf(entrega));
                ps.setDate(4, evento == null ? null : java.sql.Date.valueOf(evento));
                ps.setDate(5, retirada == null ? null : java.sql.Date.valueOf(retirada));
                ps.setString(6, acomp);
                ps.executeUpdate();
            }
            // unidade ja ligada a esta venda (o Monitor pode ter sincronizado antes): aplica agora
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE equipamento_unidade u JOIN equipamento_venda_item vi ON vi.unidade_id = u.id "
                            + "SET u.data_entrega=?, u.data_evento=?, u.data_retirada=?, u.acompanha=COALESCE(?, u.acompanha) "
                            + "WHERE vi.venda_id=? AND vi.controle=? AND vi.ativo=1 AND u.status='" + EM_CLIENTE + "'")) {
                ps.setDate(1, entrega == null ? null : java.sql.Date.valueOf(entrega));
                ps.setDate(2, evento == null ? null : java.sql.Date.valueOf(evento));
                ps.setDate(3, retirada == null ? null : java.sql.Date.valueOf(retirada));
                ps.setString(4, acomp);
                ps.setLong(5, vendaId);
                ps.setInt(6, controle);
                ps.executeUpdate();
            }
        }
    }

    /**
     * 1.10.0: depois de ligar as chopeiras a venda (por qualquer caminho - unidade nova ou a que ja estava com o
     * cliente), aplica nelas o "Acompanha" (ficha / kit) e as datas guardadas na venda. Datas so se a venda tiver alguma.
     */
    public static int aplicarAgendaDaVenda(Connection c, long vendaId) {
        try {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE equipamento_unidade u JOIN equipamento_venda_item vi ON vi.unidade_id = u.id AND vi.ativo = 1 "
                            + "JOIN equipamento_agenda_venda a ON a.venda_id = vi.venda_id AND a.controle = vi.controle "
                            + "SET u.acompanha = COALESCE(NULLIF(a.obs_kit, ''), u.acompanha), "
                            + "u.data_entrega = IF(a.data_entrega IS NULL AND a.data_evento IS NULL AND a.data_retirada IS NULL, u.data_entrega, a.data_entrega), "
                            + "u.data_evento = IF(a.data_entrega IS NULL AND a.data_evento IS NULL AND a.data_retirada IS NULL, u.data_evento, a.data_evento), "
                            + "u.data_retirada = IF(a.data_entrega IS NULL AND a.data_evento IS NULL AND a.data_retirada IS NULL, u.data_retirada, a.data_retirada) "
                            + "WHERE vi.venda_id = ? AND u.status = '" + EM_CLIENTE + "'")) {
                ps.setLong(1, vendaId);
                return ps.executeUpdate();
            }
        } catch (SQLException e) {
            System.err.println("[Equipamentos] agenda da venda " + vendaId + ": " + e.getMessage());
            return 0;
        }
    }

    public static int aplicarAgendaDaVenda(long vendaId) {
        try (Connection c = util.Conexao.getConexao()) { return aplicarAgendaDaVenda(c, vendaId); } catch (SQLException e) { return 0; }
    }

    /**
     * 1.10.0: por produto controlado {disponiveis, com cliente, outros} - para a lista de produtos da venda
     * (verde = tem disponivel, laranja = todas com cliente).
     */
    public static java.util.Map<Integer, int[]> resumoPorControle() {
        java.util.Map<Integer, int[]> m = new java.util.HashMap<>();
        try (Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT u.controle, SUM(u.status = '" + DISPONIVEL + "'), SUM(u.status = '" + EM_CLIENTE + "'), COUNT(*) "
                            + "FROM equipamento_unidade u JOIN produto_complemento pc ON pc.controle = u.controle AND pc.controla_unidades = 1 "
                            + "GROUP BY u.controle")) {
                while (rs.next()) {
                    int d = rs.getInt(2), cl = rs.getInt(3);
                    m.put(rs.getInt(1), new int[]{d, cl, rs.getInt(4) - d - cl});
                }
            }
            // controlado sem nenhuma unidade cadastrada: aparece como "sem unidade"
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT controle FROM produto_complemento WHERE controla_unidades = 1")) {
                while (rs.next()) m.putIfAbsent(rs.getInt(1), new int[]{0, 0, 0});
            }
        } catch (SQLException e) {
            System.err.println("[Equipamentos] resumo: " + e.getMessage());
        }
        return m;
    }

    /** 1.10.0: troca so o texto "Acompanha" da venda (mantem as datas) e das unidades ja ligadas a ela. */
    public static void atualizarAcompanhaDaVenda(long vendaId, int controle, String acompanha) throws SQLException {
        String acomp = acompanha == null ? null : (acompanha.length() > 600 ? acompanha.substring(0, 600) : acompanha);
        try (Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO equipamento_agenda_venda (venda_id, controle, obs_kit) VALUES (?,?,?) "
                    + "ON DUPLICATE KEY UPDATE obs_kit = VALUES(obs_kit)")) {
                ps.setLong(1, vendaId);
                ps.setInt(2, controle);
                ps.setString(3, acomp);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE equipamento_unidade u JOIN equipamento_venda_item vi ON vi.unidade_id = u.id SET u.acompanha=? "
                            + "WHERE vi.venda_id=? AND vi.controle=? AND vi.ativo=1 AND u.status='" + EM_CLIENTE + "'")) {
                ps.setString(1, acomp);
                ps.setLong(2, vendaId);
                ps.setInt(3, controle);
                ps.executeUpdate();
            }
        }
    }

    /**
     * 1.10.0 - Controle de Anexos: a unidade lida no leitor (chopeira, barril, cilindro...) vai para o cliente da venda
     * (se estiver na empresa) e fica ligada a venda, com o texto do que acompanha. Ja com o cliente: so atualiza o texto.
     * Retorna mensagem de aviso ou null.
     */
    public String enviarUnidadeLida(int unidadeId, long vendaId, String clienteId, String clienteNome, String acompanha) throws SQLException {
        final String nome = clienteNome == null || clienteNome.trim().isEmpty() ? "CLIENTE " + clienteId : clienteNome.trim().toUpperCase();
        return emTransacao(c -> {
            Unidade u = travar(c, unidadeId);
            String acomp = acompanha == null ? null : (acompanha.length() > 600 ? acompanha.substring(0, 600) : acompanha);
            if (u.comCliente()) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE equipamento_unidade SET acompanha=? WHERE id=?")) {
                    ps.setString(1, acomp);
                    ps.setInt(2, unidadeId);
                    ps.executeUpdate();
                }
                String cli = u.clienteNome == null ? "" : u.clienteNome.trim();
                return cli.equalsIgnoreCase(nome) ? null : u.identificacao + " já estava com " + cli + " (não foi trocado de cliente).";
            }
            if (!u.disponivel()) return u.identificacao + " não está disponível (" + u.situacaoTexto() + ").";
            Timestamp agora = new Timestamp(System.currentTimeMillis());
            String obs = "Venda " + vendaId + " (anexo lido)";
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE equipamento_unidade SET status=?, cliente_id=?, cliente_nome=?, data_saida=?, pedido=?, obs=?, acompanha=? WHERE id=?")) {
                ps.setString(1, EM_CLIENTE);
                ps.setString(2, codigoCliente(clienteId));
                ps.setString(3, nome);
                ps.setTimestamp(4, agora);
                ps.setString(5, "VENDA " + vendaId);
                ps.setString(6, obs);
                ps.setString(7, acomp);
                ps.setInt(8, unidadeId);
                ps.executeUpdate();
            }
            java.time.LocalDate[] ag = agendaDaVenda(c, vendaId, u.controle);
            if (ag[0] != null || ag[1] != null || ag[2] != null) gravarAgenda(c, unidadeId, ag[0], ag[1], ag[2]);
            registrarMovimento(c, unidadeId, u.controle, u.identificacao, "SAIDA", clienteId, nome, "VENDA " + vendaId, obs);
            vincularVenda(c, vendaId, u.controle, unidadeId, agora);
            recalcularEstoque(c, u.controle);
            return null;
        });
    }

    /** 1.10.0: grava (ou limpa, com null) a agenda de uma unidade. */
    private static void gravarAgenda(Connection c, int id, java.time.LocalDate entrega, java.time.LocalDate evento,
                                     java.time.LocalDate retirada) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE equipamento_unidade SET data_entrega=?, data_evento=?, data_retirada=? WHERE id=?")) {
            ps.setDate(1, entrega == null ? null : java.sql.Date.valueOf(entrega));
            ps.setDate(2, evento == null ? null : java.sql.Date.valueOf(evento));
            ps.setDate(3, retirada == null ? null : java.sql.Date.valueOf(retirada));
            ps.setInt(4, id);
            ps.executeUpdate();
        }
    }

    /** 1.10.0: muda a agenda das unidades que estao com cliente (datas opcionais; null limpa). Retorna quantas. */
    public int agendar(List<Integer> ids, java.time.LocalDate entrega, java.time.LocalDate evento, java.time.LocalDate retirada)
            throws SQLException {
        return emTransacao(c -> {
            int n = 0;
            for (int id : ids) {
                Unidade u = travar(c, id);
                if (!u.comCliente()) continue;
                gravarAgenda(c, id, entrega, evento, retirada);
                registrarMovimento(c, id, u.controle, u.identificacao, "AGENDA", u.clienteId, u.clienteNome, u.pedido,
                        "entrega " + DatasEquipamento.fmt(entrega) + " / evento " + DatasEquipamento.fmt(evento)
                                + " / retirada " + DatasEquipamento.fmt(retirada));
                n++;
            }
            return n;
        });
    }

    /** Monta a Unidade de uma linha "u.* + p.descricao + p.codigo_produto". */
    static Unidade lerUnidade(ResultSet rs) throws SQLException {
        Unidade u = new Unidade();
        u.id = rs.getInt("id");
        u.controle = rs.getInt("controle");
        u.descricao = rs.getString("descricao");
        u.codigoProduto = rs.getString("codigo_produto");
        u.identificacao = rs.getString("identificacao");
        u.status = rs.getString("status");
        u.clienteId = rs.getString("cliente_id");
        u.clienteNome = rs.getString("cliente_nome");
        u.dataSaida = rs.getTimestamp("data_saida");
        u.pedido = rs.getString("pedido");
        u.obs = rs.getString("obs");
        u.placaAtivo = rs.getString("placa_ativo");
        u.fornecedorNome = rs.getString("fornecedor_nome");
        u.dataFornecedor = rs.getTimestamp("data_fornecedor");
        u.proprietario = rs.getString("proprietario");
        try {
            u.dataEntrega = rs.getDate("data_entrega");
            u.dataEvento = rs.getDate("data_evento");
            u.dataRetirada = rs.getDate("data_retirada");
        } catch (SQLException semColuna) { /* banco antigo: sem agenda */ }
        try { u.acompanha = rs.getString("acompanha"); } catch (SQLException semColuna) { /* banco antigo */ }
        return u;
    }

    /**
     * 1.9.4: acha a unidade pelo código de barras lido (identificação ou placa de ativo, sem diferença de
     * maiúsculas). null = código não cadastrado (ex.: barril da fábrica que ainda não passou por aqui).
     */
    public Unidade buscarPorCodigo(String codigo) throws SQLException {
        String cod = codigo == null ? "" : codigo.trim().toUpperCase();
        if (cod.isEmpty()) return null;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT u.*, " + SQL_DESCRICAO + " AS descricao, " + SQL_CODIGO + " AS codigo_produto FROM equipamento_unidade u LEFT JOIN produtos p ON p.controle = u.controle "
                        + "WHERE (UPPER(u.identificacao) = ? OR UPPER(u.placa_ativo) = ?) AND u.status <> '" + DEVOLVIDO_FABRICA + "' "
                        + "ORDER BY u.id DESC LIMIT 1")) {
            ps.setString(1, cod);
            ps.setString(2, cod);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? lerUnidade(rs) : null; }
        }
    }

    /** Produtos marcados como controlados que ainda não têm nenhuma unidade cadastrada. */
    public List<Unidade> produtosSemUnidade(Integer controle) throws SQLException {
        String sql = "SELECT p.controle, p.descricao, p.codigo_produto FROM produtos p " +
                "JOIN produto_complemento c ON c.controle = p.controle AND c.controla_unidades = 1 " +
                "WHERE NOT EXISTS (SELECT 1 FROM equipamento_unidade u WHERE u.controle = p.controle) " +
                (controle != null ? "AND p.controle = ? " : "") +
                "ORDER BY p.descricao";
        List<Unidade> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(sql)) {
            if (controle != null) ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Unidade u = new Unidade();
                    u.id = 0;
                    u.controle = rs.getInt(1);
                    u.descricao = rs.getString(2);
                    u.codigoProduto = rs.getString(3);
                    u.identificacao = "";
                    u.status = SEM_UNIDADE;
                    u.obs = "Nenhuma unidade cadastrada: duplo clique para cadastrar";
                    lista.add(u);
                }
            }
        }
        return lista;
    }

    public List<ClienteComEquipamento> clientesComEquipamento() throws SQLException {
        String sql = "SELECT MAX(cliente_id), cliente_nome, COUNT(*) FROM equipamento_unidade " +
                "WHERE status='EM_CLIENTE' GROUP BY cliente_nome ORDER BY cliente_nome";
        List<ClienteComEquipamento> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) lista.add(new ClienteComEquipamento(rs.getString(1), rs.getString(2), rs.getInt(3)));
        }
        return lista;
    }

    /** Ids das unidades que estão com o cliente (pelo nome gravado na saída). */
    public List<Integer> idsComCliente(String clienteNome) throws SQLException {
        List<Integer> ids = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id FROM equipamento_unidade WHERE status='EM_CLIENTE' AND cliente_nome=?")) {
            ps.setString(1, clienteNome);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) ids.add(rs.getInt(1));
            }
        }
        return ids;
    }

    /** Histórico. unidadeId e cliente são filtros opcionais. */
    public List<Movimento> historico(Integer unidadeId, String cliente) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT * FROM equipamento_movimento WHERE 1=1 ");
        List<Object> params = new ArrayList<>();
        if (unidadeId != null) { sql.append("AND unidade_id=? "); params.add(unidadeId); }
        if (cliente != null && !cliente.trim().isEmpty()) {
            sql.append("AND cliente_nome LIKE ? ");
            params.add("%" + cliente.trim() + "%");
        }
        sql.append("ORDER BY data DESC, id DESC LIMIT 500");

        List<Movimento> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Movimento m = new Movimento();
                    m.data = rs.getTimestamp("data");
                    m.tipo = rs.getString("tipo");
                    m.controle = rs.getInt("controle");
                    m.identificacao = rs.getString("identificacao");
                    m.clienteNome = rs.getString("cliente_nome");
                    m.pedido = rs.getString("pedido");
                    m.usuario = rs.getString("usuario");
                    m.obs = rs.getString("obs");
                    lista.add(m);
                }
            }
        }
        return lista;
    }

    /** Sugestão de identificação para a próxima unidade: CTRL-001, CTRL-002... */
    public String sugerirIdentificacao(int controle) throws SQLException {
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM equipamento_unidade WHERE controle=?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.next() ? rs.getInt(1) : 0;
                return controle + "-" + String.format("%03d", n + 1);
            }
        }
    }

    // ------------------------------------------------------------------ operações

    /** Cadastra uma unidade nova (entra DISPONÍVEL) e recalcula o estoque do produto. */
    public void cadastrarUnidade(int controle, String identificacao, String obs) throws SQLException {
        cadastrarUnidade(controle, identificacao, null, obs);
    }

    /** 1.9.4: idem, com a placa de ativo fixo (patrimônio). */
    public void cadastrarUnidade(int controle, String identificacao, String placaAtivo, String obs) throws SQLException {
        final String ident = identificacao.trim().toUpperCase();
        final String placa = placaAtivo == null ? null : vazioParaNull(placaAtivo.trim().toUpperCase());
        emTransacao(c -> {
            ProdutoComplementoRepository.marcarControlado(c, controle);
            int id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO equipamento_unidade (controle, identificacao, status, obs, placa_ativo) VALUES (?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, controle);
                ps.setString(2, ident);
                ps.setString(3, DISPONIVEL);
                ps.setString(4, vazioParaNull(obs));
                ps.setString(5, placa);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    id = rs.getInt(1);
                }
            } catch (SQLException e) {
                if (e.getErrorCode() == 1062) {
                    throw new SQLException("Já existe uma unidade \"" + ident + "\" para este produto.", e);
                }
                throw e;
            }
            registrarMovimento(c, id, controle, ident, "CADASTRO", null, null, null, obs);
            recalcularEstoque(c, controle);
            return null;
        });
    }

    /** Exclui uma unidade que nunca saiu (cadastrada por engano). */
    public void excluirUnidade(int unidadeId) throws SQLException {
        emTransacao(c -> {
            Unidade u = travar(c, unidadeId);
            if (!u.disponivel()) {
                throw new SQLException("A unidade " + u.identificacao + (u.noFornecedor() ? " está na fábrica / fornecedor"
                        : " está com o cliente " + u.clienteNome) + ". Faça o retorno antes de excluir.");
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM equipamento_movimento WHERE unidade_id=? AND tipo='SAIDA'")) {
                ps.setInt(1, unidadeId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        throw new SQLException("A unidade " + u.identificacao
                                + " já teve movimentações e o histórico precisa ser mantido. Não é possível excluir.");
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM equipamento_movimento WHERE unidade_id=?")) {
                ps.setInt(1, unidadeId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM equipamento_unidade WHERE id=?")) {
                ps.setInt(1, unidadeId);
                ps.executeUpdate();
            }
            recalcularEstoque(c, u.controle);
            return null;
        });
    }

    /** Envia as unidades para o cliente. Retorna quantas foram enviadas. */
    public int enviar(List<Integer> ids, String clienteId, String clienteNome, String pedido, String obs)
            throws SQLException {
        return enviar(ids, clienteId, clienteNome, pedido, obs, null, null, null);
    }

    /** 1.10.0: envia e grava a agenda (entrega prevista, dia do evento, retirada prevista - todas opcionais). */
    public int enviar(List<Integer> ids, String clienteId, String clienteNome, String pedido, String obs,
                      java.time.LocalDate entrega, java.time.LocalDate evento, java.time.LocalDate retirada)
            throws SQLException {
        if (clienteNome == null || clienteNome.trim().isEmpty()) throw new SQLException("Informe o cliente.");
        final String nome = clienteNome.trim().toUpperCase();
        return emTransacao(c -> {
            Set<Integer> produtos = new LinkedHashSet<>();
            Timestamp agora = new Timestamp(System.currentTimeMillis());
            for (int id : ids) {
                Unidade u = travar(c, id);
                if (!u.disponivel()) {
                    throw new SQLException("A unidade " + u.identificacao + (u.noFornecedor() ? " está na fábrica / fornecedor"
                            : " já está com o cliente " + u.clienteNome) + ". Nada foi gravado.");
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, cliente_id=?, cliente_nome=?, data_saida=?, pedido=?, obs=? WHERE id=?")) {
                    ps.setString(1, EM_CLIENTE);
                    ps.setString(2, codigoCliente(clienteId));
                    ps.setString(3, nome);
                    ps.setTimestamp(4, agora);
                    ps.setString(5, vazioParaNull(pedido));
                    ps.setString(6, vazioParaNull(obs));
                    ps.setInt(7, id);
                    ps.executeUpdate();
                }
                registrarMovimento(c, id, u.controle, u.identificacao, "SAIDA", clienteId, nome, pedido, obs);
                gravarAgenda(c, id, entrega, evento, retirada);
                produtos.add(u.controle);
            }
            for (int controle : produtos) recalcularEstoque(c, controle);
            return ids.size();
        });
    }

    /**
     * 1.9.4: envia unidades DISPONÍVEIS para a fábrica / fornecedor (ex.: barril vazio para encher).
     * Saem do estoque (50 -> 49) até o retorno; fica no extrato da unidade. Retorna quantas foram.
     */
    public int enviarParaFornecedor(List<Integer> ids, String fornecedor, String documento, String obs) throws SQLException {
        if (fornecedor == null || fornecedor.trim().isEmpty()) throw new SQLException("Informe a fábrica / fornecedor.");
        final String nome = fornecedor.trim().toUpperCase();
        return emTransacao(c -> {
            Set<Integer> produtos = new LinkedHashSet<>();
            Timestamp agora = new Timestamp(System.currentTimeMillis());
            for (int id : ids) {
                Unidade u = travar(c, id);
                if (!u.disponivel()) {
                    throw new SQLException("A unidade " + u.identificacao + " não está disponível na empresa ("
                            + (u.noFornecedor() ? "já está na fábrica" : "está com o cliente " + u.clienteNome) + "). Nada foi gravado.");
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, fornecedor_nome=?, data_fornecedor=?, pedido=?, obs=? WHERE id=?")) {
                    ps.setString(1, NO_FORNECEDOR);
                    ps.setString(2, nome);
                    ps.setTimestamp(3, agora);
                    ps.setString(4, vazioParaNull(documento));
                    ps.setString(5, vazioParaNull(obs));
                    ps.setInt(6, id);
                    ps.executeUpdate();
                }
                registrarMovimento(c, id, u.controle, u.identificacao, MOV_ENVIO_FORNECEDOR, null, nome, documento, obs);
                produtos.add(u.controle);
            }
            for (int controle : produtos) recalcularEstoque(c, controle);
            return ids.size();
        });
    }

    /** 1.9.4: retorno da fábrica / fornecedor: as unidades voltam DISPONÍVEIS para o estoque (49 -> 50). */
    public int retornarDoFornecedor(List<Integer> ids, String obs) throws SQLException {
        return emTransacao(c -> {
            Set<Integer> produtos = new LinkedHashSet<>();
            int qtd = 0;
            for (int id : ids) {
                Unidade u = travar(c, id);
                if (!u.noFornecedor()) continue; // não está na fábrica: ignora
                String forn;
                try (PreparedStatement ps = c.prepareStatement("SELECT fornecedor_nome FROM equipamento_unidade WHERE id=?")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) { forn = rs.next() ? rs.getString(1) : null; }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, fornecedor_nome=NULL, data_fornecedor=NULL, pedido=NULL, obs=? WHERE id=?")) {
                    ps.setString(1, DISPONIVEL);
                    ps.setString(2, vazioParaNull(obs));
                    ps.setInt(3, id);
                    ps.executeUpdate();
                }
                registrarMovimento(c, id, u.controle, u.identificacao, MOV_RETORNO_FORNECEDOR, null, forn, u.pedido, obs);
                produtos.add(u.controle);
                qtd++;
            }
            for (int controle : produtos) recalcularEstoque(c, controle);
            return qtd;
        });
    }

    /** Fábricas / fornecedores já usados (para sugerir na tela). */
    public List<String> fornecedoresUsados() throws SQLException {
        List<String> l = new ArrayList<>();
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DISTINCT cliente_nome FROM equipamento_movimento WHERE tipo='" + MOV_ENVIO_FORNECEDOR
                     + "' AND cliente_nome IS NOT NULL ORDER BY cliente_nome")) {
            while (rs.next()) l.add(rs.getString(1));
        }
        // 1.9.4: inclui os fornecedores do Cadastros > Fornecedores (nome fantasia, ou a razão social)
        try {
            for (String[] f : new entrada.FornecedorRepository().listar("")) {
                String nome = f[2] != null && !f[2].trim().isEmpty() ? f[2].trim() : (f[1] == null ? "" : f[1].trim());
                if (!nome.isEmpty() && l.stream().noneMatch(nome::equalsIgnoreCase)) l.add(nome);
            }
        } catch (Exception ignorado) { /* sem tabela de fornecedores: fica só com os já usados */ }
        l.sort(String.CASE_INSENSITIVE_ORDER);
        return l;
    }

    /** Devolve as unidades para o estoque. Retorna quantas foram devolvidas. */
    public int devolver(List<Integer> ids, String obs) throws SQLException {
        return emTransacao(c -> {
            Set<Integer> produtos = new LinkedHashSet<>();
            int qtd = 0;
            for (int id : ids) {
                Unidade u = travar(c, id);
                if (!u.comCliente()) continue; // já está no estoque: ignora
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, cliente_id=NULL, cliente_nome=NULL, " +
                                "data_saida=NULL, pedido=NULL, obs=NULL, data_entrega=NULL, data_evento=NULL, data_retirada=NULL, acompanha=NULL WHERE id=?")) {
                    ps.setString(1, DISPONIVEL);
                    ps.setInt(2, id);
                    ps.executeUpdate();
                }
                registrarMovimento(c, id, u.controle, u.identificacao, "DEVOLUCAO",
                        u.clienteId, u.clienteNome, u.pedido, obs);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_venda_vinculo SET ativo=0 WHERE unidade_id=? AND ativo=1")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_venda_item SET ativo=0 WHERE unidade_id=? AND ativo=1")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                produtos.add(u.controle);
                qtd++;
            }
            for (int controle : produtos) recalcularEstoque(c, controle);
            return qtd;
        });
    }

    /**
     * Envia automaticamente unidades DISPONÍVEIS de um produto para o cliente de uma VENDA finalizada.
     * Pega as unidades em ordem de identificação. Retorna quantas conseguiu enviar
     * (pode ser menos que 'quantidade' se não houver unidades livres).
     */
    public int enviarParaVenda(int controle, long vendaId, int quantidade, String clienteId,
                               String clienteNome, String pedido) throws SQLException {
        final String nome = clienteNome.trim().toUpperCase();
        return emTransacao(c -> {
            List<Integer> livres = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id FROM equipamento_unidade WHERE controle=? AND status='DISPONIVEL' " +
                            "ORDER BY identificacao LIMIT ? FOR UPDATE")) {
                ps.setInt(1, controle);
                ps.setInt(2, quantidade);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) livres.add(rs.getInt(1));
                }
            }
            if (livres.isEmpty()) return 0;

            Timestamp agora = new Timestamp(System.currentTimeMillis());
            String obs = "Venda " + vendaId + " (PDV)";
            for (int id : livres) {
                Unidade u = travar(c, id);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET status=?, cliente_id=?, cliente_nome=?, data_saida=?, pedido=?, obs=? WHERE id=?")) {
                    ps.setString(1, EM_CLIENTE);
                    ps.setString(2, codigoCliente(clienteId));
                    ps.setString(3, nome);
                    ps.setTimestamp(4, agora);
                    ps.setString(5, vazioParaNull(pedido));
                    ps.setString(6, obs);
                    ps.setInt(7, id);
                    ps.executeUpdate();
                }
                java.time.LocalDate[] ag = agendaDaVenda(c, vendaId, controle);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET data_entrega=?, data_evento=?, data_retirada=?, acompanha=? WHERE id=?")) {
                    for (int k = 0; k < 3; k++) ps.setDate(k + 1, ag[k] == null ? null : java.sql.Date.valueOf(ag[k]));
                    ps.setString(4, acompanhaDaVenda(c, vendaId, controle));
                    ps.setInt(5, id);
                    ps.executeUpdate();
                }
                registrarMovimento(c, id, controle, u.identificacao, "SAIDA", clienteId, nome, pedido, obs);
                vincularVenda(c, vendaId, controle, id, agora);
            }
            recalcularEstoque(c, controle);
            return livres.size();
        });
    }

    /**
     * Compatibilidade com a versão anterior (que lia a pre_vendas): se já existe uma unidade
     * com este cliente, enviada pela versão antiga e ainda não ligada a uma venda, liga ela
     * a esta venda em vez de mandar outra. Retorna quantas unidades foram aproveitadas.
     */
    public int aproveitarUnidadesAntigas(int controle, long vendaId, int quantidade, String clienteId)
            throws SQLException {
        if (clienteId == null) return 0;
        return emTransacao(c -> {
            List<Integer> ids = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT DISTINCT u.id FROM equipamento_unidade u " +
                            "JOIN equipamento_venda_vinculo v ON v.unidade_id = u.id AND v.ativo = 1 " +
                            "WHERE u.controle = ? AND u.status = 'EM_CLIENTE' AND u.cliente_id = ? " +
                            "AND u.id NOT IN (SELECT unidade_id FROM equipamento_venda_item WHERE ativo = 1) " +
                            "ORDER BY u.id LIMIT ?")) {
                ps.setInt(1, controle);
                ps.setString(2, clienteId.trim());
                ps.setInt(3, quantidade);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) ids.add(rs.getInt(1));
                }
            }
            Timestamp agora = new Timestamp(System.currentTimeMillis());
            for (int id : ids) {
                vincularVenda(c, vendaId, controle, id, agora);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_venda_vinculo SET ativo = 0 WHERE unidade_id = ?")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE equipamento_unidade SET pedido = ? WHERE id = ?")) {
                    ps.setString(1, "VENDA " + vendaId);
                    ps.setInt(2, id);
                    ps.executeUpdate();
                }
            }
            if (!ids.isEmpty()) aplicarAgendaDaVenda(c, vendaId); // 1.10.0: kit e datas da venda nova
            return ids.size();
        });
    }

    private void vincularVenda(Connection c, long vendaId, int controle, int unidadeId, Timestamp data)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO equipamento_venda_item (venda_id, controle, unidade_id, data, ativo) VALUES (?,?,?,?,1)")) {
            ps.setLong(1, vendaId);
            ps.setInt(2, controle);
            ps.setInt(3, unidadeId);
            ps.setTimestamp(4, data);
            ps.executeUpdate();
        }
    }

    /** Acerta o saldo do produto = unidades disponíveis. */
    public void recalcularEstoque(int controle) throws SQLException {
        emTransacao(c -> {
            recalcularEstoque(c, controle);
            return null;
        });
    }

    // ------------------------------------------------------------------ internos

    void recalcularEstoque(Connection c, int controle) throws SQLException {
        int disponiveis;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM equipamento_unidade WHERE controle=? AND status='DISPONIVEL'")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                disponiveis = rs.getInt(1);
            }
        }
        StringBuilder sql = new StringBuilder("UPDATE produtos SET ");
        boolean primeiro = true;
        for (String col : TabelasEstoque.colunasEstoque(c)) {
            if (!primeiro) sql.append(", ");
            sql.append(col).append("=?");
            primeiro = false;
        }
        sql.append(" WHERE controle=?");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int n = TabelasEstoque.colunasEstoque(c).size();
            for (int i = 1; i <= n; i++) ps.setDouble(i, disponiveis);
            ps.setInt(n + 1, controle);
            ps.executeUpdate();
        }
    }

    /** 1.9.4: grava (ou apaga, se vazia) a placa de ativo fixo de uma unidade já cadastrada. */
    public void alterarPlacaAtivo(int unidadeId, String placaAtivo) throws SQLException {
        String placa = placaAtivo == null ? null : vazioParaNull(placaAtivo.trim().toUpperCase());
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement("UPDATE equipamento_unidade SET placa_ativo = ? WHERE id = ?")) {
            ps.setString(1, placa);
            ps.setInt(2, unidadeId);
            if (ps.executeUpdate() == 0) throw new SQLException("Unidade " + unidadeId + " não encontrada.");
        }
    }

    /** Lê a unidade travando a linha (evita dois usuários enviarem a mesma chopeira ao mesmo tempo). */
    Unidade travar(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM equipamento_unidade WHERE id=? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Unidade " + id + " não encontrada.");
                Unidade u = new Unidade();
                u.id = id;
                u.controle = rs.getInt("controle");
                u.identificacao = rs.getString("identificacao");
                u.status = rs.getString("status");
                u.clienteId = rs.getString("cliente_id");
                u.clienteNome = rs.getString("cliente_nome");
                u.pedido = rs.getString("pedido");
                return u;
            }
        }
    }

    void registrarMovimento(Connection c, int unidadeId, int controle, String identificacao, String tipo,
                                    String clienteId, String clienteNome, String pedido, String obs) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO equipamento_movimento (unidade_id, controle, identificacao, tipo, cliente_id, " +
                        "cliente_nome, pedido, data, usuario, obs) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, unidadeId);
            ps.setInt(2, controle);
            ps.setString(3, identificacao);
            ps.setString(4, tipo);
            ps.setString(5, codigoCliente(clienteId));
            ps.setString(6, vazioParaNull(clienteNome));
            ps.setString(7, vazioParaNull(pedido));
            ps.setTimestamp(8, new Timestamp(System.currentTimeMillis()));
            ps.setString(9, vazioParaNull(usuario));
            ps.setString(10, vazioParaNull(obs));
            ps.executeUpdate();
        }
    }

    interface Tarefa<T> {
        T executar(Connection c) throws SQLException;
    }

    <T> T emTransacao(Tarefa<T> tarefa) throws SQLException {
        try (Connection c = conexao()) {
            boolean autoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T resultado = tarefa.executar(c);
                c.commit();
                return resultado;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(autoCommit);
            }
        }
    }

    Connection conexao() throws SQLException {
        Connection c = Conexao.getConexao();
        try {
            TabelasEstoque.garantir(c);
        } catch (SQLException e) {
            c.close();
            throw e;
        }
        return c;
    }

    static String vazioParaNull(String s) {
        if (s == null) return null;
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    /** Código do cliente: só números (senão grava vazio, e o nome identifica o cliente). */
    private static String codigoCliente(String s) {
        s = vazioParaNull(s);
        return s != null && s.matches("\\d{1,18}") ? s : null;
    }
}
