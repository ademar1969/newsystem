package orcamento;

import util.Conexao;

import java.net.InetAddress;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Banco de dados do módulo de Orçamentos.
 *
 * Tabelas próprias (criadas sozinhas): orcamento e orcamento_item.
 * O orçamento NÃO mexe no estoque. Só ao converter em venda os itens vão para a
 * pré-venda do PDV (pre_vendas, EM_DIGITACAO) e o estoque é baixado, do mesmo
 * jeito que o PDV faz ao lançar um item.
 */
public class OrcamentoRepository {

    private static boolean tabelasOk = false;

    // =========================================================================
    // ESTRUTURA
    // =========================================================================
    public static synchronized void garantirTabelas(Connection c) throws SQLException {
        if (tabelasOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS orcamento (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY," +
                    " data DATETIME NOT NULL," +
                    " validade DATE NULL," +
                    " status VARCHAR(15) NOT NULL DEFAULT 'ABERTO'," +
                    " cliente_id VARCHAR(20) NULL," +
                    " cliente_nome VARCHAR(120) NULL," +
                    " cliente_telefone VARCHAR(40) NULL," +
                    " cliente_doc VARCHAR(20) NULL," +
                    " usuario VARCHAR(40) NULL," +
                    " observacoes TEXT NULL," +
                    " autorizado_por VARCHAR(100) NULL," +
                    " total DECIMAL(12,2) NOT NULL DEFAULT 0," +
                    " data_conversao DATETIME NULL," +
                    " ip_conversao VARCHAR(40) NULL," +
                    " KEY idx_orc_status (status), KEY idx_orc_cliente (cliente_nome), KEY idx_orc_data (data))");
            st.execute("CREATE TABLE IF NOT EXISTS orcamento_item (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY," +
                    " orcamento_id INT NOT NULL," +
                    " seq INT NOT NULL," +
                    " controle INT NOT NULL," +
                    " codigo_produto VARCHAR(30) NULL," +
                    " descricao VARCHAR(200) NULL," +
                    " unidade VARCHAR(10) NULL," +
                    " quantidade DECIMAL(12,3) NOT NULL," +
                    " preco_tabela DECIMAL(12,2) NOT NULL DEFAULT 0," +
                    " preco_unitario DECIMAL(12,2) NOT NULL DEFAULT 0," +
                    " custo DECIMAL(12,4) NOT NULL DEFAULT 0," +
                    " total DECIMAL(12,2) NOT NULL DEFAULT 0," +
                    " KEY idx_orcitem_orc (orcamento_id))");
            // Pré-cadastro: guarda nome/telefone/e-mail do cliente do orçamento até ele
            // informar CPF/CNPJ e ir para o cadastro de clientes
            st.execute("CREATE TABLE IF NOT EXISTS orcamento_cliente (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY," +
                    " nome VARCHAR(120) NULL," +
                    " telefone VARCHAR(40) NULL," +
                    " email VARCHAR(120) NULL," +
                    " doc VARCHAR(20) NULL," +
                    " cadastro_id VARCHAR(20) NULL," +
                    " criado DATETIME NOT NULL," +
                    " atualizado DATETIME NOT NULL," +
                    " KEY idx_orccli_nome (nome), KEY idx_orccli_tel (telefone))");
            // coluna nova em tabelas já existentes
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'orcamento' AND COLUMN_NAME = 'cliente_email'")) {
                rs.next();
                if (rs.getInt(1) == 0) {
                    try (Statement st2 = c.createStatement()) {
                        st2.execute("ALTER TABLE orcamento ADD COLUMN cliente_email VARCHAR(120) NULL AFTER cliente_doc");
                    }
                }
            }
            // autorizado_por guarda "ADM1 / ADM2" (venda abaixo do custo = 2 administradores): aumenta a coluna
            try (ResultSet rs = st.executeQuery("SELECT CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS " +
                    "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orcamento' AND COLUMN_NAME = 'autorizado_por'")) {
                if (rs.next() && rs.getLong(1) < 100) {
                    try (Statement st2 = c.createStatement()) {
                        st2.execute("ALTER TABLE orcamento MODIFY COLUMN autorizado_por VARCHAR(100) NULL");
                    }
                }
            }
            // Conversão parcial: orçamento de origem, identificador fixo do item e ligação com a pre_vendas
            adicionarColuna(c, "orcamento", "origem_id", "INT NULL, ADD KEY idx_orc_origem (origem_id)");
            adicionarColuna(c, "orcamento_item", "uid", "VARCHAR(36) NULL");
            adicionarColuna(c, "orcamento_item", "origem_uid", "VARCHAR(36) NULL, ADD KEY idx_orcitem_origem (origem_uid)");
            adicionarColuna(c, "orcamento_item", "id_pre_venda", "INT NULL");
        }
        tabelasOk = true;
    }

    private static void adicionarColuna(Connection c, String tabela, String coluna, String definicao) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, tabela);
            ps.setString(2, coluna);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (rs.getInt(1) > 0) return;
            }
        }
        try (Statement st = c.createStatement()) {
            st.execute("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + definicao);
        }
    }

    private Connection conexao() throws SQLException {
        Connection c = Conexao.getConexao();
        try {
            garantirTabelas(c);
        } catch (SQLException e) {
            c.close();
            throw e;
        }
        return c;
    }

    // =========================================================================
    // PRODUTOS (mesmas colunas e regras do PDV)
    // =========================================================================
    public List<Orcamento.Produto> carregarProdutos() throws SQLException {
        List<Orcamento.Produto> lista = new ArrayList<>();
        try (Connection c = conexao();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM produtos")) {
            Set<String> cols = colunas(rs);
            while (rs.next()) {
                if (cols.contains("ativo") && !util.ProdutoAtivo.ativo(rs)) continue;   // 1.9.5: inativo não entra no orçamento
                Orcamento.Produto p = new Orcamento.Produto();
                String ctrl = texto(rs, cols, "controle", "id");
                try { p.controle = Integer.parseInt(ctrl.trim()); } catch (Exception e) { continue; }
                p.codigoProduto = texto(rs, cols, "codigo_produto");
                p.ean = texto(rs, cols, "ean", "codigo_barras", "ean13");
                p.descricao = texto(rs, cols, "descricao", "nome", "produto").toUpperCase();
                String un = texto(rs, cols, "unidade");
                p.unidade = un.isEmpty() ? "UN" : un.toUpperCase();
                p.precoTabela = numero(rs, cols, "preco_venda", "preco", "valor");
                p.precoMargem = numero(rs, cols, "preco_margem", "preco_minimo");
                if (p.precoMargem == 0) p.precoMargem = visao.ControlePreco.precoMargemPadrao(p.precoTabela); // mesma regra do PDV (+5%)
                p.custo = numero(rs, cols, "custo", "preco_custo");
                p.estoque = numero(rs, cols, "saldo_estoque", "saldoestoque", "estoque", "quantidade", "qtd");
                p.descricaoBusca = normalizarBusca(p.descricao);
                p.textoBusca = normalizarBusca(p.controle + " " + p.codigoProduto + " " + p.ean + " " + p.descricao);
                lista.add(p);
            }
        }
        lista.sort((a, b) -> a.descricao.compareTo(b.descricao));
        return lista;
    }

    // =========================================================================
    // GRAVAR / LER
    // =========================================================================
    public long salvar(Orcamento o) throws SQLException {
        final long idOriginal = o.id;
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                gravar(c, o);
                c.commit();
                try {
                    guardarPreCadastro(c, o);
                    c.commit();
                } catch (SQLException e) {
                    c.rollback();
                    System.err.println("[Orçamento] Pré-cadastro não gravado: " + e.getMessage());
                }
                return o.id;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                o.id = idOriginal; // inclusão desfeita: continua sem número
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Grava cabeçalho e itens na conexão informada (a transação é de quem chama). */
    private void gravar(Connection c, Orcamento o) throws SQLException {
        if (o.id == 0) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO orcamento (data, validade, status, cliente_id, cliente_nome, cliente_telefone, " +
                            "cliente_doc, usuario, observacoes, autorizado_por, total, cliente_email, origem_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                preencherCabecalho(ps, o);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    o.id = rs.getLong(1);
                }
            }
        } else {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE orcamento SET data=?, validade=?, status=?, cliente_id=?, cliente_nome=?, " +
                            "cliente_telefone=?, cliente_doc=?, usuario=?, observacoes=?, autorizado_por=?, total=?, " +
                            "cliente_email=?, origem_id=? WHERE id=? AND status='ABERTO'")) {
                preencherCabecalho(ps, o);
                ps.setLong(14, o.id);
                if (ps.executeUpdate() == 0) {
                    throw new SQLException("O orçamento " + o.id + " não está mais ABERTO (convertido ou cancelado).");
                }
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM orcamento_item WHERE orcamento_id=?")) {
                ps.setLong(1, o.id);
                ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO orcamento_item (orcamento_id, seq, controle, codigo_produto, descricao, unidade, " +
                        "quantidade, preco_tabela, preco_unitario, custo, total, uid, origem_uid, id_pre_venda) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            int seq = 1;
            for (Orcamento.Item it : o.itens) {
                if (it.uid == null || it.uid.isEmpty()) it.uid = java.util.UUID.randomUUID().toString();
                ps.setLong(1, o.id);
                ps.setInt(2, seq++);
                ps.setInt(3, it.controle);
                ps.setString(4, it.codigoProduto);
                ps.setString(5, it.descricao);
                ps.setString(6, it.unidade);
                ps.setDouble(7, it.quantidade);
                ps.setDouble(8, it.precoTabela);
                ps.setDouble(9, it.precoUnitario);
                ps.setDouble(10, it.custo);
                ps.setDouble(11, it.total());
                ps.setString(12, it.uid);
                ps.setString(13, vazio(it.origemUid));
                if (it.idPreVenda > 0) ps.setInt(14, it.idPreVenda); else ps.setNull(14, java.sql.Types.INTEGER);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void preencherCabecalho(PreparedStatement ps, Orcamento o) throws SQLException {
        ps.setTimestamp(1, o.data != null ? o.data : new Timestamp(System.currentTimeMillis()));
        ps.setDate(2, o.validade != null ? new java.sql.Date(o.validade.getTime()) : null);
        ps.setString(3, o.status);
        ps.setString(4, vazio(o.clienteId));
        ps.setString(5, vazio(o.clienteNome == null ? null : o.clienteNome.toUpperCase()));
        ps.setString(6, vazio(o.clienteTelefone));
        ps.setString(7, vazio(o.clienteDoc));
        ps.setString(8, vazio(o.usuario));
        ps.setString(9, vazio(o.observacoes));
        ps.setString(10, vazio(o.autorizadoPor));
        ps.setDouble(11, o.total());
        ps.setString(12, vazio(o.clienteEmail == null ? null : o.clienteEmail.toLowerCase()));
        if (o.origemId != 0) ps.setLong(13, o.origemId); else ps.setNull(13, java.sql.Types.INTEGER);
    }

    // =========================================================================
    // PRÉ-CADASTRO DO CLIENTE (até ter CPF/CNPJ)
    // =========================================================================
    public static class PreCadastro {
        public int id;
        public String nome = "", telefone = "", email = "", doc = "", cadastroId = "";

        @Override public String toString() {
            StringBuilder sb = new StringBuilder("[PRÉ-CADASTRO] ").append(nome);
            if (!telefone.isEmpty()) sb.append("  -  ").append(telefone);
            if (!email.isEmpty()) sb.append("  -  ").append(email);
            if (!cadastroId.isEmpty()) sb.append("  (cód. ").append(cadastroId).append(")");
            return sb.toString();
        }
    }

    private static String soNumeros(String s) { return s == null ? "" : s.replaceAll("\\D", ""); }

    /** Grava/atualiza os dados do cliente do orçamento (procura pelo telefone; sem telefone, pelo nome). */
    private void guardarPreCadastro(Connection c, Orcamento o) throws SQLException {
        String tel = soNumeros(o.clienteTelefone);
        String nome = o.clienteNome == null ? "" : o.clienteNome.trim().toUpperCase();
        if (tel.isEmpty() && nome.isEmpty()) return;
        Integer id = null;
        String sql = !tel.isEmpty()
                ? "SELECT id FROM orcamento_cliente WHERE REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(telefone,'(',''),')',''),'-',''),' ',''),'.','') = ? ORDER BY id DESC LIMIT 1"
                : "SELECT id FROM orcamento_cliente WHERE nome = ? AND (telefone IS NULL OR telefone = '') ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, !tel.isEmpty() ? tel : nome);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) id = rs.getInt(1);
            }
        }
        Timestamp agora = new Timestamp(System.currentTimeMillis());
        if (id == null) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO orcamento_cliente (nome, telefone, email, doc, cadastro_id, criado, atualizado) VALUES (?,?,?,?,?,?,?)")) {
                ps.setString(1, vazio(nome));
                ps.setString(2, vazio(o.clienteTelefone));
                ps.setString(3, vazio(o.clienteEmail == null ? null : o.clienteEmail.toLowerCase()));
                ps.setString(4, vazio(o.clienteDoc));
                ps.setString(5, vazio(o.clienteId));
                ps.setTimestamp(6, agora);
                ps.setTimestamp(7, agora);
                ps.executeUpdate();
            }
        } else {
            // só sobrescreve o que foi informado (não apaga dado guardado antes)
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE orcamento_cliente SET nome=COALESCE(?,nome), telefone=COALESCE(?,telefone), " +
                            "email=COALESCE(?,email), doc=COALESCE(?,doc), cadastro_id=COALESCE(?,cadastro_id), atualizado=? WHERE id=?")) {
                ps.setString(1, vazio(nome));
                ps.setString(2, vazio(o.clienteTelefone));
                ps.setString(3, vazio(o.clienteEmail == null ? null : o.clienteEmail.toLowerCase()));
                ps.setString(4, vazio(o.clienteDoc));
                ps.setString(5, vazio(o.clienteId));
                ps.setTimestamp(6, agora);
                ps.setInt(7, id);
                ps.executeUpdate();
            }
        }
    }

    /** Pré-cadastros por nome, telefone ou e-mail. */
    public List<PreCadastro> buscarPreCadastros(String termo) throws SQLException {
        List<PreCadastro> lista = new ArrayList<>();
        String t = termo == null ? "" : termo.trim();
        String num = soNumeros(t);
        StringBuilder sql = new StringBuilder("SELECT * FROM orcamento_cliente WHERE 1=1 ");
        List<String> p = new ArrayList<>();
        if (!t.isEmpty()) {
            sql.append("AND (nome LIKE ? OR email LIKE ?");
            p.add("%" + t + "%");
            p.add("%" + t + "%");
            if (num.length() >= 3) {
                sql.append(" OR REPLACE(REPLACE(REPLACE(REPLACE(telefone,'(',''),')',''),'-',''),' ','') LIKE ?");
                p.add("%" + num + "%");
            }
            sql.append(") ");
        }
        sql.append("ORDER BY atualizado DESC LIMIT 40");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < p.size(); i++) ps.setString(i + 1, p.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PreCadastro x = new PreCadastro();
                    x.id = rs.getInt("id");
                    x.nome = nvl(rs.getString("nome"));
                    x.telefone = nvl(rs.getString("telefone"));
                    x.email = nvl(rs.getString("email"));
                    x.doc = nvl(rs.getString("doc"));
                    x.cadastroId = nvl(rs.getString("cadastro_id"));
                    lista.add(x);
                }
            }
        }
        return lista;
    }

    /**
     * Cliente com CPF/CNPJ: coloca no CADASTRO DE CLIENTES (tabela cadastro) e devolve o código.
     * Se já existir alguém com o mesmo CPF/CNPJ, só devolve o código dele.
     */
    public String cadastrarCliente(String nome, String doc, String telefone, String email) throws SQLException {
        String docNum = soNumeros(doc);
        if (docNum.length() != 11 && docNum.length() != 14) throw new SQLException("Informe um CPF (11) ou CNPJ (14 dígitos).");
        try (Connection c = conexao()) {
            java.sql.DatabaseMetaData md = c.getMetaData();
            // colunas da tabela cadastro
            java.util.Map<String, String> nomes = new java.util.LinkedHashMap<>();   // minúsculo -> real
            java.util.Map<String, Integer> tipos = new java.util.HashMap<>();
            java.util.Set<String> obrigatorias = new java.util.LinkedHashSet<>();
            String pk = null;
            try (ResultSet rs = md.getPrimaryKeys(c.getCatalog(), null, "cadastro")) {
                if (rs.next()) pk = rs.getString("COLUMN_NAME");
            }
            try (ResultSet rs = md.getColumns(c.getCatalog(), null, "cadastro", "%")) {
                while (rs.next()) {
                    String n = rs.getString("COLUMN_NAME");
                    nomes.put(n.toLowerCase(), n);
                    tipos.put(n.toLowerCase(), rs.getInt("DATA_TYPE"));
                    boolean nulo = "YES".equalsIgnoreCase(rs.getString("IS_NULLABLE"));
                    boolean auto = "YES".equalsIgnoreCase(rs.getString("IS_AUTOINCREMENT"));
                    if (!nulo && !auto && rs.getString("COLUMN_DEF") == null) obrigatorias.add(n.toLowerCase());
                }
            }
            if (nomes.isEmpty()) throw new SQLException("Tabela 'cadastro' não encontrada.");
            if (pk == null) pk = nomes.containsKey("id") ? nomes.get("id") : null;
            String colDoc = primeira(nomes, "cpf_cnpj", "cnpj_cpf", "cpf", "cnpj", "documento");
            String colNome = primeira(nomes, "nome", "razao_social", "nome_cliente");
            if (colDoc == null || colNome == null) throw new SQLException("A tabela 'cadastro' não tem coluna de nome ou de CPF/CNPJ.");

            // já cadastrado?
            if (pk != null) {
                try (PreparedStatement ps = c.prepareStatement("SELECT " + pk + " FROM cadastro WHERE REPLACE(REPLACE(REPLACE(" + colDoc
                        + ",'.',''),'-',''),'/','') = ? LIMIT 1")) {
                    ps.setString(1, docNum);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) return rs.getString(1);
                    }
                }
            }

            java.util.Map<String, Object> valores = new java.util.LinkedHashMap<>();
            valores.put(colNome, nome == null ? "" : nome.trim().toUpperCase());
            valores.put(colDoc, doc.trim());
            String colTel = primeira(nomes, "telefone", "fone", "celular");
            if (colTel != null && telefone != null && !telefone.trim().isEmpty()) valores.put(colTel, telefone.trim());
            String colEmail = primeira(nomes, "email", "e_mail");
            if (colEmail != null && email != null && !email.trim().isEmpty()) valores.put(colEmail, email.trim().toLowerCase());
            String colTipo = primeira(nomes, "tipo_pessoa", "tipo");
            if (colTipo != null && !valores.containsKey(colTipo) && ehTexto(tipos.get(colTipo.toLowerCase())))
                valores.put(colTipo, docNum.length() == 11 ? "Física" : "Jurídica");
            // colunas obrigatórias sem valor padrão: preenche com vazio / zero / agora
            for (String o : obrigatorias) {
                String real = nomes.get(o);
                if (valores.containsKey(real) || real.equals(pk)) continue;
                int t = tipos.get(o);
                if (ehTexto(t)) valores.put(real, "");
                else if (t == java.sql.Types.DATE || t == java.sql.Types.TIMESTAMP || t == java.sql.Types.TIME)
                    valores.put(real, new Timestamp(System.currentTimeMillis()));
                else valores.put(real, 0);
            }

            StringBuilder cols = new StringBuilder(), marc = new StringBuilder();
            for (String k : valores.keySet()) {
                if (cols.length() > 0) { cols.append(", "); marc.append(", "); }
                cols.append(k);
                marc.append("?");
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO cadastro (" + cols + ") VALUES (" + marc + ")",
                    Statement.RETURN_GENERATED_KEYS)) {
                int i = 1;
                for (Object v : valores.values()) ps.setObject(i++, v);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) return rs.getString(1);
                }
            }
            if (pk != null) {
                try (PreparedStatement ps = c.prepareStatement("SELECT MAX(" + pk + ") FROM cadastro")) {
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return rs.getString(1); }
                }
            }
            throw new SQLException("Cliente gravado, mas não foi possível obter o código.");
        }
    }

    private static String primeira(java.util.Map<String, String> nomes, String... cand) {
        for (String c : cand) if (nomes.containsKey(c)) return nomes.get(c);
        return null;
    }

    private static boolean ehTexto(Integer t) {
        return t != null && (t == java.sql.Types.VARCHAR || t == java.sql.Types.CHAR || t == java.sql.Types.LONGVARCHAR
                || t == java.sql.Types.NVARCHAR || t == java.sql.Types.NCHAR);
    }

    public Orcamento carregar(long id) throws SQLException {
        try (Connection c = conexao()) {
            return carregar(c, id);
        }
    }

    private Orcamento carregar(Connection c, long id) throws SQLException {
        {
            Orcamento o = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM orcamento WHERE id=?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    o = new Orcamento();
                    o.id = rs.getLong("id");
                    o.data = rs.getTimestamp("data");
                    o.validade = rs.getDate("validade");
                    o.status = rs.getString("status");
                    o.clienteId = nvl(rs.getString("cliente_id"));
                    o.clienteNome = nvl(rs.getString("cliente_nome"));
                    o.clienteTelefone = nvl(rs.getString("cliente_telefone"));
                    o.clienteDoc = nvl(rs.getString("cliente_doc"));
                    o.clienteEmail = nvl(rs.getString("cliente_email"));
                    o.usuario = nvl(rs.getString("usuario"));
                    o.observacoes = nvl(rs.getString("observacoes"));
                    o.autorizadoPor = nvl(rs.getString("autorizado_por"));
                    o.dataConversao = rs.getTimestamp("data_conversao");
                    o.origemId = rs.getLong("origem_id");
                }
            }
            List<Integer> semUid = new ArrayList<>();               // id da linha sem uid
            List<Orcamento.Item> semUidItem = new ArrayList<>();    // item correspondente (uid já gerado)
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM orcamento_item WHERE orcamento_id=? ORDER BY seq")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Orcamento.Item it = new Orcamento.Item();
                        String uid = rs.getString("uid");
                        if (uid == null || uid.trim().isEmpty()) {
                            semUid.add(rs.getInt("id"));
                            semUidItem.add(it);
                        } else {
                            it.uid = uid;
                        }
                        it.origemUid = rs.getString("origem_uid");
                        it.idPreVenda = rs.getInt("id_pre_venda");
                        it.controle = rs.getInt("controle");
                        it.codigoProduto = nvl(rs.getString("codigo_produto"));
                        it.descricao = nvl(rs.getString("descricao"));
                        it.unidade = nvl(rs.getString("unidade"));
                        it.quantidade = rs.getDouble("quantidade");
                        it.precoTabela = rs.getDouble("preco_tabela");
                        it.precoUnitario = rs.getDouble("preco_unitario");
                        it.custo = rs.getDouble("custo");
                        o.itens.add(it);
                    }
                }
            }
            // itens gravados antes da conversão parcial: grava o uid já gerado para o vínculo não mudar
            if (!semUid.isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE orcamento_item SET uid=? WHERE id=? AND uid IS NULL")) {
                    for (int k = 0; k < semUid.size(); k++) {
                        ps.setString(1, semUidItem.get(k).uid);
                        ps.setInt(2, semUid.get(k));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                } catch (SQLException e) {
                    System.err.println("[Orçamento] uid dos itens: " + e.getMessage());
                }
            }
            carregarSituacaoItens(c, o);
            return o;
        }
    }

    // =========================================================================
    // CONVERSÃO PARCIAL (itens selecionados -> novo orçamento -> venda)
    // =========================================================================
    /**
     * Calcula a situação de cada item:
     *  - item com linha na pre_vendas (convertido em venda)                -> FATURADO
     *  - item do orçamento de origem que está num orçamento de conversão:
     *      conversão ABERTA      -> EM_CONVERSAO (volta a LIBERADO se for excluído de lá ou a conversão cancelada)
     *      conversão CONVERTIDA  -> FATURADO
     *  - demais                                                             -> LIBERADO
     * Nada disso é gravado no item de origem: é sempre lido dos orçamentos de conversão.
     */
    private void carregarSituacaoItens(Connection c, Orcamento o) throws SQLException {
        java.util.Map<Integer, String> cacheNota = new java.util.HashMap<>();
        java.util.Map<String, Object[]> conv = new java.util.HashMap<>();   // origem_uid -> {orcId, status, idPreVenda, dataConv}
        if (!o.ehConversaoParcial() && o.id != 0) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT ci.origem_uid, co.id, co.status, ci.id_pre_venda, co.data_conversao FROM orcamento_item ci " +
                            "JOIN orcamento co ON co.id = ci.orcamento_id " +
                            "WHERE co.origem_id = ? AND co.status <> 'CANCELADO' AND ci.origem_uid IS NOT NULL")) {
                ps.setLong(1, o.id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        conv.put(rs.getString(1), new Object[]{rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getTimestamp(5)});
                    }
                }
            }
        }
        for (Orcamento.Item it : o.itens) {
            it.situacao = Orcamento.Item.LIBERADO;
            it.convOrcamentoId = 0;
            it.convInfo = "";
            it.selecionado = false;
            if (it.idPreVenda > 0) {
                it.situacao = Orcamento.Item.FATURADO;
                it.convOrcamentoId = o.id;
                it.convInfo = notaDaPreVenda(c, it.idPreVenda, o.dataConversao, cacheNota);
                continue;
            }
            Object[] x = conv.get(it.uid);
            if (x == null) continue;
            it.convOrcamentoId = (Long) x[0];
            if (Orcamento.CONVERTIDO.equals(x[1])) {
                it.situacao = Orcamento.Item.FATURADO;
                int idPv = (Integer) x[2];
                it.convInfo = (idPv > 0 ? notaDaPreVenda(c, idPv, (Timestamp) x[3], cacheNota)
                        : "VENDA" + (x[3] != null ? " - " + new java.text.SimpleDateFormat("dd/MM/yyyy").format(x[3]) : ""))
                        + " (Orç. " + x[0] + ")";
            } else {
                it.situacao = Orcamento.Item.EM_CONVERSAO;
                it.convInfo = "EM CONVERSÃO - Orç. Nº " + x[0];
            }
        }
    }

    /**
     * Texto do documento da venda de uma linha da pre_vendas: "NFC-e 123 - 07/11/2026", "NF-e 45 - ...",
     * "PEDIDO 98 - ..." ou, se o PDV ainda não fechou a venda, "NO PDV - convertido em ...".
     */
    private String notaDaPreVenda(Connection c, int idPreVenda, Timestamp dataConversao, java.util.Map<Integer, String> cache) {
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("dd/MM/yyyy");
        int idPedido = 0;
        String status = "";
        boolean achou = true;
        try (PreparedStatement ps = c.prepareStatement("SELECT ID_PEDIDO, STATUS FROM pre_vendas WHERE ID_PRE_VENDA = ?")) {
            ps.setInt(1, idPreVenda);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    idPedido = rs.getInt(1);
                    status = nvl(rs.getString(2)).trim().toUpperCase();
                } else {
                    achou = false;
                }
            }
        } catch (SQLException e) {
            System.err.println("[Orçamento] pre_vendas: " + e.getMessage());
        }
        String dataConv = dataConversao != null ? " - " + df.format(dataConversao) : "";
        // a linha saiu do PDV (Nova Venda F1 / item removido): use "Voltar para Orçamento"
        if (!achou) return "SAIU DO PDV (use Voltar p/ Orçamento)" + dataConv;
        if (idPedido <= 0) {
            if ("CANCELADO".equals(status)) return "VENDA CANCELADA NO PDV" + dataConv;
            return "NO PDV (aguardando fechamento)" + dataConv;
        }
        if (cache.containsKey(idPedido)) return cache.get(idPedido);
        String r = null;
        // NFC-e / NF-e emitida pelo caixa
        try (PreparedStatement ps = c.prepareStatement("SELECT MODELO, NUMERO, DATA_EMISSAO FROM nfce_notas " +
                "WHERE ID_PEDIDO = ? AND STATUS = 'AUTORIZADA' ORDER BY ID_NOTA DESC LIMIT 1")) {
            ps.setInt(1, idPedido);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    r = ("55".equals(nvl(rs.getString(1)).trim()) ? "NF-e " : "NFC-e ") + rs.getInt(2)
                            + (util.DataBanco.ler(rs, 3) != null ? " - " + df.format(util.DataBanco.ler(rs, 3)) : "");
                }
            }
        } catch (SQLException e) {
            // tabela pode não existir nesta base
        }
        // NF-e registrada na notas_fiscais
        if (r == null) {
            try (PreparedStatement ps = c.prepareStatement("SELECT tipo_doc, numero_nfe, numero_nfce, data_emissao FROM notas_fiscais " +
                    "WHERE venda_id = ? AND status = 'AUTORIZADA' ORDER BY id DESC LIMIT 1")) {
                ps.setInt(1, idPedido);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        boolean nfe = "NFE".equalsIgnoreCase(nvl(rs.getString(1)).trim());
                        String num = nvl(nfe ? rs.getString(2) : rs.getString(3)).trim();
                        r = (nfe ? "NF-e " : "NFC-e ") + num
                                + (util.DataBanco.ler(rs, 4) != null ? " - " + df.format(util.DataBanco.ler(rs, 4)) : "");
                    }
                }
            } catch (SQLException e) {
                // tabela pode não existir nesta base
            }
        }
        // sem nota: mostra o pedido
        if (r == null) {
            r = "PEDIDO " + idPedido;
            try (PreparedStatement ps = c.prepareStatement("SELECT DATA_HORA_FINALIZACAO FROM pedidos_finalizados WHERE ID_PEDIDO = ?")) {
                ps.setInt(1, idPedido);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && util.DataBanco.ler(rs, 1) != null) r += " - " + df.format(util.DataBanco.ler(rs, 1));
                }
            } catch (SQLException e) {
                r += dataConv;
            }
        }
        cache.put(idPedido, r);
        return r;
    }

    /**
     * Cria um NOVO orçamento só com os itens selecionados do orçamento de origem (que continua com todos os
     * itens, para não perder a referência). Na origem esses itens ficam EM CONVERSÃO até o novo orçamento
     * ser convertido em venda (FATURADO) ou cancelado / ter o item excluído (volta a LIBERADO).
     */
    public Orcamento criarConversaoParcial(long origemId, List<String> uids, String usuario) throws SQLException {
        if (uids == null || uids.isEmpty()) throw new SQLException("Selecione pelo menos um item.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // trava a origem: duas pessoas não convertem o mesmo item ao mesmo tempo
                try (PreparedStatement ps = c.prepareStatement("SELECT status, origem_id FROM orcamento WHERE id=? FOR UPDATE")) {
                    ps.setLong(1, origemId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next() || !Orcamento.ABERTO.equals(rs.getString(1)))
                            throw new SQLException("O orçamento " + origemId + " não está ABERTO.");
                        if (rs.getLong(2) != 0)
                            throw new SQLException("O orçamento " + origemId + " já é uma conversão parcial. Use o orçamento de origem Nº " + rs.getLong(2) + ".");
                    }
                }
                Orcamento origem = carregar(c, origemId);
                Orcamento novo = new Orcamento();
                novo.data = new Timestamp(System.currentTimeMillis());
                novo.validade = origem.validade;
                novo.clienteId = origem.clienteId;
                novo.clienteNome = origem.clienteNome;
                novo.clienteTelefone = origem.clienteTelefone;
                novo.clienteDoc = origem.clienteDoc;
                novo.clienteEmail = origem.clienteEmail;
                novo.usuario = usuario == null || usuario.isEmpty() ? origem.usuario : usuario;
                novo.observacoes = origem.observacoes;
                novo.autorizadoPor = origem.autorizadoPor;   // preços já autorizados na origem
                novo.origemId = origemId;
                for (String uid : uids) {
                    Orcamento.Item it = null;
                    for (Orcamento.Item x : origem.itens) if (x.uid.equals(uid)) { it = x; break; }
                    if (it == null) throw new SQLException("Item não encontrado no orçamento " + origemId + ". Abra o orçamento de novo.");
                    if (!it.liberado()) throw new SQLException("O item \"" + it.descricao + "\" não está mais liberado ("
                            + it.convInfo + "). Abra o orçamento de novo.");
                    Orcamento.Item n = new Orcamento.Item();
                    n.origemUid = it.uid;
                    n.controle = it.controle;
                    n.codigoProduto = it.codigoProduto;
                    n.descricao = it.descricao;
                    n.unidade = it.unidade;
                    n.quantidade = it.quantidade;
                    n.precoTabela = it.precoTabela;
                    n.precoUnitario = it.precoUnitario;
                    n.custo = it.custo;
                    novo.itens.add(n);
                }
                gravar(c, novo);
                c.commit();
                return novo;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // =========================================================================
    // CLONAR PEDIDO DE VENDA -> NOVO ORÇAMENTO
    // =========================================================================
    /** Resultado de clonarPedido(): o orçamento criado e os itens que ficaram de fora. */
    public static class Clonagem {
        public Orcamento orcamento;
        public long pedidoId;
        public String statusPedido = "";
        public final List<String> itensFora = new ArrayList<>();   // produto não encontrado no cadastro
    }

    /**
     * Cria um orçamento NOVO (ABERTO) com o cliente e os itens do pedido de venda (tabela vendas / itens_venda),
     * em qualquer situação do pedido, inclusive CANCELADO.
     * Não mexe no estoque, na ficha do cliente, nas notas nem no pedido: só grava o orçamento.
     * O preço de cada item é o que foi cobrado no pedido (valor total do item / quantidade, já com desconto).
     */
    public Clonagem clonarPedido(long idVenda, java.util.Date validade, String usuario) throws SQLException {
        try (Connection c = conexao()) {
            String pk = "id";
            try (ResultSet rs = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, "vendas")) {
                if (rs.next()) pk = rs.getString("COLUMN_NAME");
            }
            Clonagem r = new Clonagem();
            r.pedidoId = idVenda;
            Orcamento o = new Orcamento();
            o.data = new Timestamp(System.currentTimeMillis());
            o.validade = validade;
            o.usuario = nvl(usuario);
            String idCliente = "";
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM vendas WHERE " + pk + " = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new SQLException("Pedido " + idVenda + " não encontrado.");
                    Set<String> cols = colunas(rs);
                    idCliente = texto(rs, cols, "id_cliente", "cliente_id");
                    if ("0".equals(idCliente)) idCliente = "";
                    o.clienteNome = texto(rs, cols, "nome_cliente").toUpperCase();
                    String st = texto(rs, cols, "status");
                    r.statusPedido = st.isEmpty() ? "FINALIZADO" : st.toUpperCase();
                }
            }
            o.clienteId = idCliente;
            if (!idCliente.isEmpty()) lerCliente(c, idCliente, o);

            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM itens_venda WHERE venda_id = ? ORDER BY id")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    Set<String> cols = colunas(rs);
                    while (rs.next()) {
                        String cod = texto(rs, cols, "codigo_produto");
                        double qtd = numero(rs, cols, "quantidade");
                        double unit = numero(rs, cols, "valor_unitario");
                        double tot = numero(rs, cols, "valor_total");
                        if (qtd <= 0) continue;
                        Orcamento.Item it = new Orcamento.Item();
                        if (!lerProduto(c, cod, it)) {
                            r.itensFora.add(cod + " (qtd " + java.math.BigDecimal.valueOf(qtd).stripTrailingZeros().toPlainString() + ")");
                            continue;
                        }
                        it.quantidade = qtd;
                        // preço cobrado (com o desconto do item, se houve)
                        it.precoUnitario = tot > 0 ? Math.round(tot / qtd * 100.0) / 100.0 : unit;
                        o.itens.add(it);
                    }
                }
            }
            if (o.itens.isEmpty()) {
                throw new SQLException("O pedido " + idVenda + " não tem itens que possam ir para o orçamento"
                        + (r.itensFora.isEmpty() ? "." : " (produtos não encontrados: " + String.join(", ", r.itensFora) + ")."));
            }
            StringBuilder obs = new StringBuilder("Clonado do pedido Nº " + idVenda + " (" + r.statusPedido + ")");
            if (!r.itensFora.isEmpty()) obs.append(". Itens não encontrados no cadastro: ").append(String.join(", ", r.itensFora));
            o.observacoes = obs.toString();
            if (o.clienteNome.isEmpty() && o.clienteTelefone.isEmpty()) o.clienteNome = "CLIENTE DO PEDIDO " + idVenda;

            c.setAutoCommit(false);
            try {
                gravar(c, o);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                o.id = 0;
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
            r.orcamento = o;
            return r;
        }
    }

    /** Nome, telefone, CPF/CNPJ e e-mail do cliente (tabela cadastro), se houver. */
    private static void lerCliente(Connection c, String idCliente, Orcamento o) {
        try {
            String pk = "id";
            try (ResultSet rs = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, "cadastro")) {
                if (rs.next()) pk = rs.getString("COLUMN_NAME");
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM cadastro WHERE " + pk + " = ?")) {
                ps.setString(1, idCliente);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return;
                    Set<String> cols = colunas(rs);
                    String nome = texto(rs, cols, "nome", "razao_social", "nome_cliente");
                    if (!nome.isEmpty()) o.clienteNome = nome.toUpperCase();
                    o.clienteTelefone = texto(rs, cols, "telefone", "celular", "fone");
                    o.clienteDoc = texto(rs, cols, "cpf_cnpj", "cnpj_cpf", "cpf", "cnpj", "documento");
                    o.clienteEmail = texto(rs, cols, "email", "e_mail");
                }
            }
        } catch (SQLException e) {
            System.err.println("[Orçamento] Cliente " + idCliente + " do pedido: " + e.getMessage());
        }
    }

    /** Preenche o item com o produto (controle ou código do produto, como no pedido). false se não achar. */
    private static boolean lerProduto(Connection c, String cod, Orcamento.Item it) throws SQLException {
        if (cod == null || cod.trim().isEmpty()) return false;
        cod = cod.trim();
        Integer ctrl = null;
        try { ctrl = Integer.parseInt(cod); } catch (NumberFormatException ignore) { }
        String sql = ctrl != null
                ? "SELECT * FROM produtos WHERE controle = ? OR codigo_produto = ? ORDER BY (controle = ?) DESC LIMIT 1"
                : "SELECT * FROM produtos WHERE codigo_produto = ? LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (ctrl != null) { ps.setInt(1, ctrl); ps.setString(2, cod); ps.setInt(3, ctrl); }
            else ps.setString(1, cod);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return false;
                Set<String> cols = colunas(rs);
                try { it.controle = Integer.parseInt(texto(rs, cols, "controle", "id").trim()); } catch (Exception e) { return false; }
                it.codigoProduto = texto(rs, cols, "codigo_produto");
                it.descricao = texto(rs, cols, "descricao", "nome", "produto").toUpperCase();
                String un = texto(rs, cols, "unidade");
                it.unidade = un.isEmpty() ? "UN" : un.toUpperCase();
                it.precoTabela = numero(rs, cols, "preco_venda", "preco", "valor");
                it.custo = numero(rs, cols, "custo", "preco_custo");
                return true;
            }
        }
    }

    /** Há orçamento de conversão ABERTO com itens deste orçamento? */
    public boolean temConversaoAberta(long origemId) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM orcamento WHERE origem_id = ? AND status = 'ABERTO'")) {
            ps.setLong(1, origemId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    /** Resumo para a consulta de orçamentos. */
    public static class Resumo {
        public long id;
        public Timestamp data;
        public java.sql.Date validade;
        public String status, cliente, telefone, usuario;
        public double total;
        public int itens;
        public long origemId;   // conversão parcial: orçamento de origem
    }

    public List<Resumo> listar(String status, String cliente, java.util.Date de, java.util.Date ate) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT o.*, (SELECT COUNT(*) FROM orcamento_item i WHERE i.orcamento_id = o.id) AS qtd_itens " +
                        "FROM orcamento o WHERE 1=1 ");
        List<Object> params = new ArrayList<>();
        if (status != null) { sql.append("AND o.status=? "); params.add(status); }
        if (cliente != null && !cliente.trim().isEmpty()) {
            sql.append("AND (o.cliente_nome LIKE ? OR o.cliente_telefone LIKE ? OR CAST(o.id AS CHAR) = ?) ");
            params.add("%" + cliente.trim() + "%");
            params.add("%" + cliente.trim() + "%");
            params.add(cliente.trim());
        }
        if (de != null) { sql.append("AND o.data >= ? "); params.add(new Timestamp(inicioDia(de))); }
        if (ate != null) { sql.append("AND o.data < ? "); params.add(new Timestamp(inicioDia(ate) + 86400000L)); }
        sql.append("ORDER BY o.id DESC LIMIT 500");

        List<Resumo> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Resumo r = new Resumo();
                    r.id = rs.getLong("id");
                    r.data = rs.getTimestamp("data");
                    r.validade = rs.getDate("validade");
                    r.status = rs.getString("status");
                    r.cliente = nvl(rs.getString("cliente_nome"));
                    r.telefone = nvl(rs.getString("cliente_telefone"));
                    r.usuario = nvl(rs.getString("usuario"));
                    r.total = rs.getDouble("total");
                    r.itens = rs.getInt("qtd_itens");
                    r.origemId = rs.getLong("origem_id");
                    lista.add(r);
                }
            }
        }
        return lista;
    }

    /**
     * Cancela o orçamento. Se for uma conversão parcial, os itens voltam LIBERADOS para o orçamento de origem.
     * A origem não pode ser cancelada enquanto houver conversão aberta com itens dela.
     */
    public void cancelar(long id) throws SQLException {
        if (temConversaoAberta(id)) {
            throw new SQLException("Há orçamento de conversão ABERTO com itens deste orçamento.\n"
                    + "Converta ou cancele a conversão antes.");
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE orcamento SET status='CANCELADO' WHERE id=? AND status='ABERTO'")) {
            ps.setLong(1, id);
            if (ps.executeUpdate() == 0) throw new SQLException("Só orçamento ABERTO pode ser cancelado.");
        }
    }

    // =========================================================================
    // CONVERTER EM VENDA
    // =========================================================================
    /** IP deste computador (o mesmo que o PDV usa para achar a pré-venda). */
    public static String ipLocal() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    /** Já existe venda sendo digitada no PDV deste computador? */
    public boolean existePreVendaAberta(String ip) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    /**
     * Transfere o orçamento para o PDV deste computador: grava os itens como
     * pré-venda (EM_DIGITACAO), BAIXA o estoque de cada produto e marca o
     * orçamento como CONVERTIDO. Tudo numa transação.
     *
     * @param codCliente código do cliente no cadastro (1 = consumidor padrão)
     */
    /** Dados da pré-venda criada (para a Tela de Vendas carregar). */
    public static class Conversao {
        public long orcamentoId;
        public String ip;
        public int codCliente;
        public Timestamp dataHora;
    }

    public Conversao converterEmVenda(Orcamento o, int codCliente, String operador) throws SQLException {
        String ip = ipLocal();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // o orçamento precisa continuar ABERTO (trava a linha)
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT status FROM orcamento WHERE id=? FOR UPDATE")) {
                    ps.setLong(1, o.id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next() || !Orcamento.ABERTO.equals(rs.getString(1))) {
                            throw new SQLException("O orçamento " + o.id + " não está ABERTO.");
                        }
                    }
                }
                Timestamp agora = new Timestamp((System.currentTimeMillis() / 1000) * 1000);
                try (PreparedStatement ins = c.prepareStatement(
                        "INSERT INTO pre_vendas (IP_TERMINAL, COD_CLIENTE, COD_PRODUTO, QUANTIDADE, UNIDADE, " +
                                "PRECO_UNITARIO, VALOR_TOTAL, STATUS, OPERADOR, DESCRICAO, PRODUTO, DATA_HORA) " +
                                "VALUES (?,?,?,?,?,?,?,'EM_DIGITACAO',?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
                     PreparedStatement est = c.prepareStatement(
                             "UPDATE produtos SET estoque = COALESCE(estoque,0) - ?, " +
                                     "saldo_estoque = COALESCE(saldo_estoque,0) - ? WHERE controle = ?");
                     PreparedStatement liga = c.prepareStatement(
                             "UPDATE orcamento_item SET id_pre_venda=? WHERE orcamento_id=? AND uid=?")) {
                    for (Orcamento.Item it : o.itens) {
                        ins.setString(1, ip);
                        ins.setInt(2, codCliente);
                        ins.setInt(3, it.controle);
                        ins.setDouble(4, it.quantidade);
                        ins.setString(5, it.unidade == null || it.unidade.isEmpty() ? "UN" : it.unidade);
                        ins.setDouble(6, it.precoUnitario);
                        ins.setDouble(7, it.total());
                        ins.setString(8, operador == null ? "ORCAMENTO" : operador);
                        ins.setString(9, it.descricao);
                        ins.setString(10, it.descricao);
                        ins.setTimestamp(11, agora);
                        ins.executeUpdate();
                        // guarda a linha da pre_vendas no item: é por ela que o orçamento acha o pedido e a nota
                        try (ResultSet rs = ins.getGeneratedKeys()) {
                            if (rs.next()) {
                                it.idPreVenda = rs.getInt(1);
                                liga.setInt(1, it.idPreVenda);
                                liga.setLong(2, o.id);
                                liga.setString(3, it.uid);
                                liga.addBatch();
                            }
                        }

                        est.setDouble(1, it.quantidade);
                        est.setDouble(2, it.quantidade);
                        est.setInt(3, it.controle);
                        // 1.27.0: produto com origem: transfere da origem o que falta, antes da baixa
                        estoque.ProdutoOrigem.abastecer(c, it.controle, it.quantidade, estoque.Kardex.info()
                                .doc("ORÇAMENTO " + o.id).usuario(operador).origem("Orçamentos"));
                        est.executeUpdate();
                    }
                    liga.executeBatch();
                }
                // Ficha Kardex: saída dos itens do orçamento convertido em venda
                for (Orcamento.Item it : o.itens) {
                    estoque.Kardex.registrar(c, it.controle, -it.quantidade, estoque.Kardex.VENDA_ORCAMENTO,
                            estoque.Kardex.info().doc("ORÇAMENTO " + o.id).usuario(operador).origem("Orçamentos"));
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE orcamento SET status='CONVERTIDO', data_conversao=?, ip_conversao=? WHERE id=?")) {
                    ps.setTimestamp(1, agora);
                    ps.setString(2, ip);
                    ps.setLong(3, o.id);
                    ps.executeUpdate();
                }
                // Conversão parcial: se todos os itens da origem já foram faturados, a origem fica CONVERTIDA
                if (o.origemId != 0) {
                    int pendentes;
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT COUNT(*) FROM orcamento_item oi WHERE oi.orcamento_id = ? AND NOT EXISTS (" +
                                    " SELECT 1 FROM orcamento_item ci JOIN orcamento co ON co.id = ci.orcamento_id" +
                                    " WHERE co.origem_id = oi.orcamento_id AND ci.origem_uid = oi.uid AND co.status = 'CONVERTIDO')")) {
                        ps.setLong(1, o.origemId);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            pendentes = rs.getInt(1);
                        }
                    }
                    if (pendentes == 0) {
                        try (PreparedStatement ps = c.prepareStatement(
                                "UPDATE orcamento SET status='CONVERTIDO', data_conversao=? WHERE id=? AND status='ABERTO'")) {
                            ps.setTimestamp(1, agora);
                            ps.setLong(2, o.origemId);
                            ps.executeUpdate();
                        }
                    }
                }
                c.commit();
                for (Orcamento.Item it : o.itens) {
                    if (it.idPreVenda > 0) {
                        it.situacao = Orcamento.Item.FATURADO;
                        it.convOrcamentoId = o.id;
                        it.convInfo = "NO PDV (aguardando fechamento)";
                    }
                }
                o.status = Orcamento.CONVERTIDO;
                o.dataConversao = agora;
                Conversao cv = new Conversao();
                cv.orcamentoId = o.id;
                cv.ip = ip;
                cv.codCliente = codCliente;
                cv.dataHora = agora;
                return cv;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // =========================================================================
    // VOLTAR PARA O ORÇAMENTO (desfazer a conversão em venda)
    // =========================================================================
    /** Resultado de desfazerConversao(). */
    public static class Desfeita {
        public long orcamentoId;
        public int linhasDevolvidas;   // itens que estavam no PDV: estoque devolvido e linha apagada
        public int linhasJaFora;       // itens que já tinham saído do PDV (F1, Delete, cancelados): só desliga
        public String ip = "";         // terminal onde a pré-venda estava
        public boolean origemReaberta; // conversão parcial: o orçamento de origem voltou a ABERTO
        public long origemId;          // conversão parcial: orçamento de origem (0 = orçamento normal)
    }

    /**
     * Desfaz a conversão do orçamento em venda, enquanto a venda NÃO foi finalizada no PDV:
     *  - itens ainda no PDV (pre_vendas EM_DIGITACAO): devolve ao estoque a quantidade da linha
     *    (é a que está baixada, mesmo que o caixa tenha alterado), registra no Kardex e apaga a linha;
     *  - itens que já saíram do PDV (F1 / Delete / cancelados): o estoque já voltou, só desliga;
     *  - orçamento volta a ABERTO e os itens a LIBERADO; numa conversão parcial, a origem que tinha
     *    ficado CONVERTIDA volta a ABERTO.
     * Se algum item já virou pedido / nota, nada é alterado (é preciso cancelar a venda).
     */
    public Desfeita desfazerConversao(long orcamentoId, String usuario) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                long origemId;
                String ipConv;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT status, origem_id, ip_conversao FROM orcamento WHERE id=? FOR UPDATE")) {
                    ps.setLong(1, orcamentoId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("Orçamento " + orcamentoId + " não encontrado.");
                        if (!Orcamento.CONVERTIDO.equals(rs.getString(1))) {
                            throw new SQLException("O orçamento " + orcamentoId + " não está CONVERTIDO em venda (está "
                                    + rs.getString(1) + ").");
                        }
                        origemId = rs.getLong(2);
                        ipConv = nvl(rs.getString(3));
                    }
                }

                // linhas da pre_vendas ligadas aos itens
                java.util.List<int[]> ligadas = new java.util.ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id_pre_venda FROM orcamento_item WHERE orcamento_id=? AND id_pre_venda > 0")) {
                    ps.setLong(1, orcamentoId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) ligadas.add(new int[]{rs.getInt(1)});
                    }
                }
                if (ligadas.isEmpty()) {
                    throw new SQLException("Este orçamento não tem itens ligados a uma venda do PDV.\n"
                            + "(Orçamento convertido por uma versão antiga ou só com conversão parcial.)");
                }

                Desfeita d = new Desfeita();
                d.orcamentoId = orcamentoId;
                d.origemId = origemId;
                d.ip = ipConv;
                java.util.List<Object[]> devolver = new java.util.ArrayList<>(); // {idPreVenda, codProduto, qtd}
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT STATUS, ID_PEDIDO, COD_PRODUTO, QUANTIDADE, IP_TERMINAL FROM pre_vendas WHERE ID_PRE_VENDA=? FOR UPDATE")) {
                    for (int[] l : ligadas) {
                        ps.setInt(1, l[0]);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) { d.linhasJaFora++; continue; }            // saiu do PDV (F1/Delete)
                            String st = nvl(rs.getString(1)).trim().toUpperCase();
                            int idPedido = rs.getInt(2);
                            if (idPedido > 0 || !( "EM_DIGITACAO".equals(st) || "CANCELADO".equals(st))) {
                                throw new SQLException("A venda deste orçamento JÁ FOI FINALIZADA no PDV"
                                        + (idPedido > 0 ? " (pedido " + idPedido + ")" : " (" + st + ")") + ".\n"
                                        + "Para desfazer, cancele a venda / nota pelo cancelamento de vendas.");
                            }
                            if ("CANCELADO".equals(st)) { d.linhasJaFora++; continue; }
                            devolver.add(new Object[]{l[0], rs.getLong(3), rs.getDouble(4)});
                            if (!nvl(rs.getString(5)).isEmpty()) d.ip = rs.getString(5).trim();
                        }
                    }
                }

                try (PreparedStatement est = c.prepareStatement(
                        "UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, saldo_estoque = COALESCE(saldo_estoque,0) + ? "
                                + "WHERE controle = ?");
                     PreparedStatement del = c.prepareStatement("DELETE FROM pre_vendas WHERE ID_PRE_VENDA = ?")) {
                    for (Object[] x : devolver) {
                        long cod = (Long) x[1];
                        double qtd = (Double) x[2];
                        if (qtd > 0) {
                            est.setDouble(1, qtd);
                            est.setDouble(2, qtd);
                            est.setLong(3, cod);
                            est.executeUpdate();
                            estoque.Kardex.registrar(c, (int) cod, qtd, estoque.Kardex.ESTORNO_ORCAMENTO,
                                    estoque.Kardex.info().doc("ORÇAMENTO " + orcamentoId).usuario(usuario).origem("Orçamentos"));
                        }
                        del.setInt(1, (Integer) x[0]);
                        del.executeUpdate();
                        d.linhasDevolvidas++;
                    }
                }

                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE orcamento_item SET id_pre_venda = NULL WHERE orcamento_id = ?")) {
                    ps.setLong(1, orcamentoId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE orcamento SET status='ABERTO', data_conversao=NULL, ip_conversao=NULL WHERE id=?")) {
                    ps.setLong(1, orcamentoId);
                    ps.executeUpdate();
                }
                // conversão parcial: a origem que ficou CONVERTIDA (todos os itens faturados) volta a ABERTO
                if (origemId != 0) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE orcamento SET status='ABERTO', data_conversao=NULL WHERE id=? AND status='CONVERTIDO'")) {
                        ps.setLong(1, origemId);
                        d.origemReaberta = ps.executeUpdate() > 0;
                    }
                }
                c.commit();
                return d;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // =========================================================================
    // 1.36.0: CONVERTER A VENDA EM DIGITAÇÃO (PDV) EM ORÇAMENTO
    // =========================================================================
    /** Resultado de converterPreVendaEmOrcamento(). */
    public static class PreVendaConvertida {
        public long orcamentoId;
        public boolean reaberto;        // a venda tinha vindo deste orçamento: ele voltou a ABERTO
        public int itens;               // linhas da venda que foram para o orçamento
        public double totalDevolvido;   // soma das quantidades devolvidas ao estoque
        public long origemId;           // conversão parcial: orçamento de origem (0 = normal)
        public boolean origemReaberta;
    }

    /**
     * Cliente desistiu da venda que está sendo digitada no PDV: a venda vira orçamento.
     * Tudo numa transação só:
     *  - os itens EM_DIGITACAO do terminal (pre_vendas, sincronizada com a tela) vão para o orçamento,
     *    com a quantidade e o preço da tela;
     *  - se a venda veio de um orçamento (orcamento_item.id_pre_venda), esse mesmo orçamento volta a
     *    ABERTO com os itens atualizados (itens incluídos no caixa entram nele); senão, cria um orçamento novo;
     *  - o estoque de cada linha volta pelo mesmo UPDATE e Kardex (RETORNO_PDV) do F1 / Delete do PDV;
     *  - a pré-venda do terminal é apagada.
     * Venda já finalizada não passa por aqui (não há pedido nem nota).
     */
    public PreVendaConvertida converterPreVendaEmOrcamento(String ip, String clienteId, String clienteNome,
                                                           String usuario) throws SQLException {
        try (Connection c = conexao()) {
            fiscal.ItemEspecial.garantirColunas(c);
            c.setAutoCommit(false);
            try {
                // 1. linhas da venda em digitação deste terminal (trava)
                List<Object[]> linhas = new ArrayList<>(); // {idPreVenda, codProduto, qtd, unidade, preco, descricao}
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT ID_PRE_VENDA, COD_PRODUTO, QUANTIDADE, UNIDADE, PRECO_UNITARIO, DESCRICAO FROM pre_vendas "
                                + "WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO' ORDER BY ID_PRE_VENDA FOR UPDATE")) {
                    ps.setString(1, ip);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            linhas.add(new Object[]{rs.getInt(1), rs.getLong(2), rs.getDouble(3),
                                    nvl(rs.getString(4)).trim(), rs.getDouble(5), nvl(rs.getString(6)).trim()});
                        }
                    }
                }
                if (linhas.isEmpty()) throw new SQLException("Não há itens na venda deste terminal.");

                // 2. a venda veio de um orçamento convertido?
                StringBuilder in = new StringBuilder();
                for (Object[] l : linhas) in.append(in.length() == 0 ? "" : ",").append((Integer) l[0]);
                List<Long> ligados = new ArrayList<>();
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT DISTINCT oi.orcamento_id FROM orcamento_item oi "
                             + "JOIN orcamento o ON o.id = oi.orcamento_id "
                             + "WHERE o.status = 'CONVERTIDO' AND oi.id_pre_venda IN (" + in + ")")) {
                    while (rs.next()) ligados.add(rs.getLong(1));
                }
                if (ligados.size() > 1) {
                    throw new SQLException("Esta venda está ligada a mais de um orçamento (" + ligados + ").\n"
                            + "Use \"Voltar para o orçamento\" no módulo de Orçamentos.");
                }

                PreVendaConvertida r = new PreVendaConvertida();
                r.itens = linhas.size();
                Timestamp agora = new Timestamp((System.currentTimeMillis() / 1000) * 1000);

                if (ligados.size() == 1) {
                    // 3a. reabre o orçamento de onde a venda veio, com o que estava na tela
                    long id = ligados.get(0);
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT status, origem_id FROM orcamento WHERE id=? FOR UPDATE")) {
                        ps.setLong(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            r.origemId = rs.getLong(2);
                        }
                    }
                    int seq;
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT COALESCE(MAX(seq),0) FROM orcamento_item WHERE orcamento_id=?")) {
                        ps.setLong(1, id);
                        try (ResultSet rs = ps.executeQuery()) { rs.next(); seq = rs.getInt(1); }
                    }
                    try (PreparedStatement upd = c.prepareStatement(
                            "UPDATE orcamento_item SET quantidade=?, preco_unitario=?, total=? "
                                    + "WHERE orcamento_id=? AND id_pre_venda=?")) {
                        for (Object[] l : linhas) {
                            Orcamento.Item it = itemDaLinha(c, l);
                            upd.setDouble(1, it.quantidade);
                            upd.setDouble(2, it.precoUnitario);
                            upd.setDouble(3, it.total());
                            upd.setLong(4, id);
                            upd.setInt(5, (Integer) l[0]);
                            if (upd.executeUpdate() == 0) inserirItem(c, id, ++seq, it);   // incluído no caixa
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE orcamento_item SET id_pre_venda = NULL WHERE orcamento_id = ?")) {
                        ps.setLong(1, id);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE orcamento SET status='ABERTO', data_conversao=NULL, ip_conversao=NULL, "
                                    + "total=(SELECT COALESCE(SUM(total),0) FROM orcamento_item WHERE orcamento_id=?) WHERE id=?")) {
                        ps.setLong(1, id);
                        ps.setLong(2, id);
                        ps.executeUpdate();
                    }
                    if (r.origemId != 0) {
                        try (PreparedStatement ps = c.prepareStatement(
                                "UPDATE orcamento SET status='ABERTO', data_conversao=NULL WHERE id=? AND status='CONVERTIDO'")) {
                            ps.setLong(1, r.origemId);
                            r.origemReaberta = ps.executeUpdate() > 0;
                        }
                    }
                    r.orcamentoId = id;
                    r.reaberto = true;
                } else {
                    // 3b. orçamento novo com os itens da venda
                    Orcamento o = new Orcamento();
                    o.data = agora;
                    java.util.Calendar cal = java.util.Calendar.getInstance();
                    cal.add(java.util.Calendar.DAY_OF_MONTH, ModuloOrcamento.DIAS_VALIDADE);
                    o.validade = cal.getTime();
                    String cid = nvl(clienteId).trim();
                    o.clienteId = cid.equals("1") ? "" : cid;   // 1 = consumidor padrão
                    o.clienteNome = nvl(clienteNome).trim();
                    o.usuario = nvl(usuario);
                    o.observacoes = "Convertido da venda do PDV (terminal " + ip + ") em "
                            + new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").format(agora) + ": o cliente desistiu da compra.";
                    for (Object[] l : linhas) o.itens.add(itemDaLinha(c, l));
                    gravar(c, o);
                    r.orcamentoId = o.id;
                }

                // 4. devolve o estoque (mesmo UPDATE e Kardex do PDV) e apaga a pré-venda
                try (PreparedStatement est = c.prepareStatement(
                        "UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, saldo_estoque = COALESCE(saldo_estoque,0) + ? "
                                + "WHERE codigo_produto = ? OR controle = ?")) {
                    for (Object[] l : linhas) {
                        long cod = (Long) l[1];
                        double qtd = (Double) l[2];
                        if (qtd <= 0) continue;
                        est.setDouble(1, qtd);
                        est.setDouble(2, qtd);
                        est.setLong(3, cod);
                        est.setLong(4, cod);
                        if (est.executeUpdate() > 0) {
                            estoque.Kardex.registrarPorCodigo(c, cod, qtd, estoque.Kardex.RETORNO_PDV, estoque.Kardex.info()
                                    .doc("ORÇAMENTO " + r.orcamentoId).pessoa(clienteNome).usuario(usuario).origem("PDV"));
                            r.totalDevolvido += qtd;
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM pre_vendas WHERE IP_TERMINAL = ? AND STATUS = 'EM_DIGITACAO'")) {
                    ps.setString(1, ip);
                    ps.executeUpdate();
                }
                c.commit();
                return r;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Item do orçamento a partir de uma linha da pre_vendas (dados do cadastro do produto). */
    private Orcamento.Item itemDaLinha(Connection c, Object[] l) throws SQLException {
        long cod = (Long) l[1];
        Orcamento.Item it = new Orcamento.Item();
        it.controle = (int) cod;
        it.quantidade = (Double) l[2];
        it.unidade = ((String) l[3]).isEmpty() ? "UN" : ((String) l[3]).toUpperCase();
        it.precoUnitario = Math.round((Double) l[4] * 100.0) / 100.0;
        it.descricao = (String) l[5];
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM produtos WHERE controle = ? OR codigo_produto = ? ORDER BY (controle = ?) DESC LIMIT 1")) {
            ps.setLong(1, cod);
            ps.setString(2, String.valueOf(cod));
            ps.setLong(3, cod);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Set<String> cols = colunas(rs);
                    try { it.controle = Integer.parseInt(texto(rs, cols, "controle", "id").trim()); } catch (Exception ignored) { }
                    it.codigoProduto = texto(rs, cols, "codigo_produto");
                    if (it.descricao.isEmpty()) it.descricao = texto(rs, cols, "descricao", "nome", "produto").toUpperCase();
                    it.precoTabela = numero(rs, cols, "preco_venda", "preco", "valor");
                    it.custo = numero(rs, cols, "custo", "preco_custo");
                }
            }
        }
        return it;
    }

    private void inserirItem(Connection c, long orcamentoId, int seq, Orcamento.Item it) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO orcamento_item (orcamento_id, seq, controle, codigo_produto, descricao, unidade, "
                        + "quantidade, preco_tabela, preco_unitario, custo, total, uid) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, orcamentoId);
            ps.setInt(2, seq);
            ps.setInt(3, it.controle);
            ps.setString(4, it.codigoProduto);
            ps.setString(5, it.descricao);
            ps.setString(6, it.unidade);
            ps.setDouble(7, it.quantidade);
            ps.setDouble(8, it.precoTabela);
            ps.setDouble(9, it.precoUnitario);
            ps.setDouble(10, it.custo);
            ps.setDouble(11, it.total());
            ps.setString(12, it.uid);
            ps.executeUpdate();
        }
    }

    // =========================================================================
    // AUTORIZAÇÃO (administradores)
    // =========================================================================
    public List<String> administradores() {
        List<String> lista = new ArrayList<>();
        try (Connection c = Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT nome FROM usuario WHERE perfil_acesso = 1 AND ativo = 1 ORDER BY nome");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) lista.add(rs.getString(1));
        } catch (Exception e) {
            System.err.println("[Orçamento] Administradores não carregados: " + e.getMessage());
        }
        return lista;
    }

    // =========================================================================
    // AUXILIARES
    // =========================================================================
    private static long inicioDia(java.util.Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static Set<String> colunas(ResultSet rs) throws SQLException {
        Set<String> s = new HashSet<>();
        ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase());
        return s;
    }

    static String texto(ResultSet rs, Set<String> cols, String... nomes) throws SQLException {
        for (String n : nomes) {
            if (cols.contains(n)) {
                String v = rs.getString(n);
                if (v != null && !v.trim().isEmpty()) return v.trim();
            }
        }
        return "";
    }

    static double numero(ResultSet rs, Set<String> cols, String... nomes) throws SQLException {
        for (String n : nomes) {
            if (cols.contains(n)) {
                double v = rs.getDouble(n);
                if (v != 0) return v;
            }
        }
        return 0;
    }

    private static String vazio(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    static String nvl(String s) { return s == null ? "" : s; }

    /** Texto para pesquisa: minúsculo e sem acentos ("Elétrica" -> "eletrica"). */
    public static String normalizarBusca(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(java.util.Locale.ROOT);
    }
}
