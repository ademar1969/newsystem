package cancelamento;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ============================================================================
 *  MODULO CANCELAMENTO DE PEDIDO DE VENDA - acesso ao banco
 * ============================================================================
 *  Um cancelamento, numa UNICA transacao:
 *   1. confere que o pedido (tabela vendas) existe e ainda nao foi cancelado;
 *   2. confere que NAO ha NF-e, NFC-e ou CF-e (SAT) vinculado ao pedido;
 *   3. devolve a quantidade de cada item (itens_venda) ao estoque (produtos);
 *   4. lanca o ESTORNO na ficha do cliente (crediario_movimento):
 *        - venda no crediario: CREDITO com o valor da venda (zera a divida do pedido);
 *        - venda a vista: registro informativo de valor 0 (so para constar na ficha);
 *   5. marca o pedido como CANCELADO (vendas.status) - os relatorios usam essa marca;
 *   6. grava a auditoria em pedido_cancelamento (motivo, 2 administradores, usuario, itens).
 *  Depois do commit, os equipamentos em comodato ligados ao pedido voltam ao estoque
 *  (estoque.VendaEquipamentoSync ja trata vendas com status CANCELADO).
 *
 *  Estrutura: so cria a tabela pedido_cancelamento e a coluna vendas.status (se faltar).
 * ============================================================================
 */
public class CancelamentoRepository {

    public static final String STATUS_CANCELADO = "CANCELADO";
    public static final String FORMA_CANCELAMENTO = "CANCELAMENTO";

    /** Situacoes de nota que NAO impedem o cancelamento (nota que nao vale mais). */
    private static final String NOTA_SEM_EFEITO = "'CANCELADA','REJEITADA','DENEGADA','DESCARTADA','INUTILIZADA'";

    /** Tabelas de CF-e/SAT procuradas (se existirem no banco do cliente). */
    private static final String[] TABELAS_CFE = {"cfe", "cfe_sat", "cfe_notas", "cupom_cfe", "cupons_cfe", "sat_cfe", "notas_cfe", "cfe_emitidos"};
    private static final String[] COLUNAS_VENDA = {"venda_id", "id_venda", "id_pedido", "pedido_id", "numero_pedido"};

    private static volatile boolean estruturaOk = false;
    private static String pkVendas = null;

    // =====================================================================
    // MODELO
    // =====================================================================
    public static class Item {
        public String codigoProduto = "";
        public String descricao = "";
        public BigDecimal quantidade = BigDecimal.ZERO;
        public BigDecimal valorUnitario = BigDecimal.ZERO;
        public BigDecimal valorTotal = BigDecimal.ZERO;
    }

    public static class Pedido {
        public long id;
        public Timestamp data;
        public int idCliente;
        public String nomeCliente = "";
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public String formaPagamento = "";
        public boolean crediario;
        public String usuario = "";
        public String status = "";
        public final List<Item> itens = new ArrayList<>();
        /** NF-e / NFC-e / CF-e ligados ao pedido (se nao estiver vazio, NAO pode cancelar). */
        public final List<String> documentos = new ArrayList<>();
        /** Dados do cancelamento (se ja foi cancelado). */
        public Cancelamento cancelamento;

        public boolean cancelado() {
            return status != null && status.toUpperCase(Locale.ROOT).contains("CANCEL");
        }

        public boolean podeCancelar() {
            return !cancelado() && documentos.isEmpty();
        }

        public String situacaoTexto() {
            if (cancelado()) return "CANCELADO";
            if (!documentos.isEmpty()) return "COM DOCUMENTO FISCAL";
            return "FINALIZADO";
        }
    }

    public static class Cancelamento {
        public long id;
        public long vendaId;
        public Timestamp data;
        public int idCliente;
        public String nomeCliente = "";
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public BigDecimal valorEstorno = BigDecimal.ZERO;
        public String formaPagamento = "";
        public boolean crediario;
        public String motivo = "";
        public String admin1 = "";
        public String admin2 = "";
        public String usuario = "";
        public String itens = "";
    }

    public static class Resultado {
        public long idCancelamento;
        public int itensDevolvidos;
        public BigDecimal valorEstorno = BigDecimal.ZERO;
        public BigDecimal saldoClienteDepois;
        public int equipamentosDevolvidos;
        public final List<String> avisos = new ArrayList<>();
    }

    // =====================================================================
    // CONEXAO / ESTRUTURA
    // =====================================================================
    Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        garantirEstrutura(c);
        return c;
    }

    /**
     * Cria a tabela de auditoria e a coluna vendas.status (se faltar).
     * Chamado tambem pelos relatorios antes de filtrar pedidos cancelados.
     */
    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS pedido_cancelamento ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " venda_id BIGINT NOT NULL,"
                    + " data_cancelamento DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " data_venda DATETIME NULL,"
                    + " id_cliente INT NULL, nome_cliente VARCHAR(120) NULL,"
                    + " valor_total DECIMAL(12,2) NULL, valor_estorno DECIMAL(12,2) NULL,"
                    + " forma_pagamento VARCHAR(60) NULL, eh_crediario TINYINT(1) NOT NULL DEFAULT 0,"
                    + " motivo VARCHAR(500) NOT NULL,"
                    + " admin_autorizador_1 VARCHAR(60) NOT NULL, admin_autorizador_2 VARCHAR(60) NOT NULL,"
                    + " usuario VARCHAR(60) NULL, ip_terminal VARCHAR(45) NULL,"
                    + " itens TEXT NULL,"
                    + " UNIQUE KEY uk_cancel_venda (venda_id), KEY idx_cancel_data (data_cancelamento),"
                    + " KEY idx_cancel_cliente (id_cliente))");
        }
        if (!colunaExiste(c, "vendas", "status")) {
            try (Statement st = c.createStatement()) {
                st.executeUpdate("ALTER TABLE vendas ADD COLUMN status VARCHAR(20) NULL");
            }
        }
        estruturaOk = true;
    }

    /** Versao "silenciosa" para os relatorios: true se a estrutura esta pronta. */
    public static boolean garantirEstruturaSilencioso(Connection c) {
        try {
            garantirEstrutura(c);
            return true;
        } catch (Exception e) {
            System.err.println("[Cancelamento] Estrutura nao criada: " + e.getMessage());
            return false;
        }
    }

    /** Condicao SQL "pedido NAO cancelado" para usar nos relatorios (alias da tabela vendas). */
    public static String condicaoNaoCancelado(String alias) {
        String col = (alias == null || alias.isEmpty()) ? "status" : alias + ".status";
        return "UPPER(COALESCE(" + col + ",'')) NOT LIKE '%CANCEL%'";
    }

    /** Condicao SQL "pedido cancelado" (alias da tabela vendas). */
    public static String condicaoCancelado(String alias) {
        String col = (alias == null || alias.isEmpty()) ? "status" : alias + ".status";
        return "UPPER(COALESCE(" + col + ",'')) LIKE '%CANCEL%'";
    }

    /** true se o pedido foi cancelado por este modulo (usado para bloquear emissao de nota). */
    public static boolean estaCancelado(long idVenda) {
        try (Connection c = util.Conexao.getConexao()) {
            if (!garantirEstruturaSilencioso(c)) return false;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT status FROM vendas WHERE " + pk(c) + " = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() && rs.getString(1) != null && rs.getString(1).toUpperCase(Locale.ROOT).contains("CANCEL");
                }
            }
        } catch (Exception e) {
            return false;
        }
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================
    /** Pedidos do periodo (mais novos primeiro). numero > 0 filtra um pedido; cliente filtra por nome/codigo. */
    public List<Pedido> listar(long numero, String cliente, java.util.Date inicio, java.util.Date fim,
                               boolean incluirCancelados) throws Exception {
        List<Pedido> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            String pk = pk(c);
            Set<String> cv = colunas(c, "vendas");
            StringBuilder sql = new StringBuilder("SELECT v.").append(pk).append(" AS id_venda, v.data_venda, v.id_cliente, ")
                    .append("v.nome_cliente, v.valor_total, v.forma_pagamento, ")
                    .append(cv.contains("eh_crediario") ? "v.eh_crediario" : "0").append(" AS eh_cred, ")
                    .append(cv.contains("usuario") ? "v.usuario" : "''").append(" AS usu, v.status ")
                    .append("FROM vendas v WHERE 1=1");
            List<Object> par = new ArrayList<>();
            if (numero > 0) {
                sql.append(" AND v.").append(pk).append(" = ?");
                par.add(numero);
            } else {
                if (inicio != null) { sql.append(" AND v.data_venda >= ?"); par.add(new java.sql.Date(inicio.getTime())); }
                if (fim != null) { sql.append(" AND v.data_venda < DATE_ADD(?, INTERVAL 1 DAY)"); par.add(new java.sql.Date(fim.getTime())); }
                if (cliente != null && !cliente.trim().isEmpty()) {
                    String t = cliente.trim();
                    if (t.matches("\\d+")) {
                        sql.append(" AND (v.id_cliente = ? OR v.nome_cliente LIKE ?)");
                        par.add(Integer.parseInt(t));
                        par.add("%" + t + "%");
                    } else {
                        sql.append(" AND v.nome_cliente LIKE ?");
                        par.add("%" + t + "%");
                    }
                }
                if (!incluirCancelados) sql.append(" AND ").append(condicaoNaoCancelado("v"));
            }
            sql.append(" ORDER BY v.data_venda DESC, v.").append(pk).append(" DESC LIMIT 1000");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) lista.add(lerCabecalho(rs));
                }
            }
            for (Pedido p : lista) {
                if (!p.cancelado()) p.documentos.addAll(documentosVinculados(c, p));
            }
        }
        return lista;
    }

    /** Pedido completo (itens, documentos vinculados e dados do cancelamento). Null se nao existir. */
    public Pedido carregar(long idVenda) throws Exception {
        try (Connection c = conexao()) {
            return carregar(c, idVenda, false);
        }
    }

    private Pedido carregar(Connection c, long idVenda, boolean travar) throws SQLException {
        String pk = pk(c);
        Set<String> cv = colunas(c, "vendas");
        String sql = "SELECT v." + pk + " AS id_venda, v.data_venda, v.id_cliente, v.nome_cliente, v.valor_total, "
                + "v.forma_pagamento, " + (cv.contains("eh_crediario") ? "v.eh_crediario" : "0") + " AS eh_cred, "
                + (cv.contains("usuario") ? "v.usuario" : "''") + " AS usu, v.status FROM vendas v WHERE v." + pk + " = ?"
                + (travar ? " FOR UPDATE" : "");
        Pedido p;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                p = lerCabecalho(rs);
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT i.codigo_produto, i.quantidade, i.valor_unitario, i.valor_total, "
                        + "(SELECT p.descricao FROM produtos p WHERE p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                        + "   OR p.codigo_produto = i.codigo_produto ORDER BY (p.controle = CAST(i.codigo_produto AS UNSIGNED)) DESC LIMIT 1) AS descricao "
                        + "FROM itens_venda i WHERE i.venda_id = ?")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Item it = new Item();
                    it.codigoProduto = nv(rs.getString("codigo_produto")).trim();
                    it.quantidade = nz(rs.getBigDecimal("quantidade"));
                    it.valorUnitario = nz(rs.getBigDecimal("valor_unitario"));
                    it.valorTotal = nz(rs.getBigDecimal("valor_total")).setScale(2, RoundingMode.HALF_UP);
                    it.descricao = nv(rs.getString("descricao"));
                    p.itens.add(it);
                }
            }
        }
        if (p.cancelado()) {
            p.cancelamento = buscarCancelamento(c, idVenda);
        } else {
            p.documentos.addAll(documentosVinculados(c, p));
        }
        return p;
    }

    /** Historico de cancelamentos do periodo. */
    public List<Cancelamento> listarCancelamentos(java.util.Date inicio, java.util.Date fim) throws Exception {
        List<Cancelamento> lista = new ArrayList<>();
        try (Connection c = conexao();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT * FROM pedido_cancelamento WHERE data_cancelamento >= ? "
                             + "AND data_cancelamento < DATE_ADD(?, INTERVAL 1 DAY) ORDER BY data_cancelamento DESC")) {
            ps.setDate(1, new java.sql.Date(inicio.getTime()));
            ps.setDate(2, new java.sql.Date(fim.getTime()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lista.add(lerCancelamento(rs));
            }
        }
        return lista;
    }

    private Cancelamento buscarCancelamento(Connection c, long idVenda) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM pedido_cancelamento WHERE venda_id = ?")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? lerCancelamento(rs) : null;
            }
        }
    }

    /**
     * NF-e, NFC-e ou CF-e (SAT) ligados ao pedido. Mesmas regras do Modulo Faturamento:
     *  1) notas do Faturamento (fat_nota_pedido / fat_nota), inclusive "marcado como faturado";
     *  2) notas_fiscais com venda_id = numero do pedido e mesmo valor (NF-e, NFC-e, CF-e, SAT);
     *  3) NFC-e / NF-e / CF-e emitido no caixa (pedidos_finalizados: mesmo cliente e total, ate 15 min);
     *  4) tabelas de CF-e/SAT do cliente, se existirem (coluna venda_id / id_venda / id_pedido).
     */
    public List<String> documentosVinculados(Connection c, Pedido p) {
        List<String> docs = new ArrayList<>();
        // 0) Devolução / troca já feita sobre este pedido (os itens já voltaram ao estoque e viraram crédito)
        if (devolucao.DevolucaoRepository.temDevolucao(c, p.id)) {
            docs.add("DEVOLUÇÃO / TROCA registrada para este pedido (itens já devolvidos e convertidos em crédito)");
        }
        // 1) Faturamento
        if (tabelaExiste(c, "fat_nota_pedido") && tabelaExiste(c, "fat_nota")) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT fn.TIPO, fn.NUMERO, fn.STATUS FROM fat_nota_pedido fp JOIN fat_nota fn ON fn.ID_FAT = fp.ID_FAT "
                            + "WHERE fp.ID_VENDA = ? AND fn.STATUS IN ('AUTORIZADA','PENDENTE','SEM_RESPOSTA','VERIFICAR','MANUAL')")) {
                ps.setLong(1, p.id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String tipo = nv(rs.getString(1));
                        String status = nv(rs.getString(3));
                        if ("MANUAL".equalsIgnoreCase(tipo)) docs.add("Marcado como faturado no Módulo Faturamento");
                        else docs.add("NF-e " + rs.getInt(2) + " (Faturamento) - " + status.replace('_', ' '));
                    }
                }
            } catch (Exception e) {
                System.err.println("[Cancelamento] fat_nota: " + e.getMessage());
            }
        }
        // 2) notas_fiscais pelo numero do pedido
        if (tabelaExiste(c, "notas_fiscais")) {
            Set<String> cn = colunas(c, "notas_fiscais");
            if (cn.contains("venda_id")) {
                String num = cn.contains("numero_nfe") && cn.contains("numero_nfce")
                        ? "COALESCE(NULLIF(numero_nfe,''), numero_nfce)"
                        : cn.contains("numero_nfe") ? "numero_nfe" : cn.contains("numero_nfce") ? "numero_nfce" : "''";
                String sql = "SELECT " + (cn.contains("tipo_doc") ? "tipo_doc" : "''") + ", " + num
                        + (cn.contains("chave_acesso") ? ", chave_acesso" : ", ''")
                        + " FROM notas_fiscais WHERE venda_id = ?"
                        + (cn.contains("valor_total") ? " AND ABS(valor_total - ?) < 0.01" : "")
                        + (cn.contains("status") ? " AND (status IS NULL OR UPPER(status) NOT IN (" + NOTA_SEM_EFEITO + "))" : "");
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setLong(1, p.id);
                    if (cn.contains("valor_total")) ps.setBigDecimal(2, p.valorTotal);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String t = nv(rs.getString(1)).toUpperCase(Locale.ROOT);
                            String nome = t.contains("NFCE") ? "NFC-e" : (t.contains("CFE") || t.contains("SAT")) ? "CF-e SAT"
                                    : t.contains("NFE") ? "NF-e" : (t.isEmpty() ? "Nota fiscal" : t);
                            String n = nv(rs.getString(2));
                            docs.add(nome + (n.isEmpty() ? "" : " " + n) + chaveCurta(rs.getString(3)));
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[Cancelamento] notas_fiscais: " + e.getMessage());
                }
            }
        }
        // 3) Documento emitido no caixa
        if (docs.isEmpty() && p.data != null && tabelaExiste(c, "pedidos_finalizados")) {
            boolean temNfce = tabelaExiste(c, "nfce_notas");
            String sql = "SELECT p.ID_PEDIDO, UPPER(TRIM(p.TIPO_DOCUMENTO)) AS TIPO, "
                    + (temNfce ? "(SELECT MAX(n.NUMERO) FROM nfce_notas n WHERE n.ID_PEDIDO = p.ID_PEDIDO AND n.STATUS = 'AUTORIZADA')" : "NULL")
                    + " AS NUM, "
                    + (temNfce ? "(SELECT COUNT(*) FROM nfce_notas n WHERE n.ID_PEDIDO = p.ID_PEDIDO AND n.STATUS = 'CANCELADA')" : "0")
                    + " AS CANC FROM pedidos_finalizados p "
                    + "WHERE p.COD_CLIENTE = ? AND UPPER(TRIM(p.TIPO_DOCUMENTO)) IN ('NFCE','NFE','CFE','SAT','CFE-SAT','CFE_SAT') "
                    + "AND ABS(p.VALOR_TOTAL_PEDIDO - ?) < 0.01 AND p.DATA_HORA_FINALIZACAO BETWEEN ? AND ? "
                    + "ORDER BY ABS(TIMESTAMPDIFF(SECOND, p.DATA_HORA_FINALIZACAO, ?)) LIMIT 1";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, p.idCliente);
                ps.setBigDecimal(2, p.valorTotal);
                util.DataBanco.definir(ps, 3, new Timestamp(p.data.getTime() - 15L * 60_000));
                util.DataBanco.definir(ps, 4, new Timestamp(p.data.getTime() + 15L * 60_000));
                util.DataBanco.definir(ps, 5, p.data);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String t = nv(rs.getString(2));
                        String nome = "NFE".equals(t) ? "NF-e" : "NFCE".equals(t) ? "NFC-e" : "CF-e SAT";
                        int num = rs.getInt(3);
                        // NF-e / NFC-e desse pedido fiscal ja cancelada na SEFAZ (e nenhuma autorizada): nao bloqueia
                        boolean soCancelada = ("NFE".equals(t) || "NFCE".equals(t)) && num <= 0 && rs.getInt(4) > 0;
                        if (!soCancelada) docs.add(nome + (num > 0 ? " " + num : "") + " emitida no caixa (pedido fiscal " + rs.getInt(1) + ")");
                    }
                }
            } catch (Exception e) {
                System.err.println("[Cancelamento] pedidos_finalizados: " + e.getMessage());
            }
        }
        // 0) Nota emitida pelo painel de Pedidos Finalizados (ligacao direta com o pedido)
        if (tabelaExiste(c, "venda_documento_fiscal")) {
            String semCanceladas = tabelaExiste(c, "nfce_notas")
                    ? " AND NOT EXISTS (SELECT 1 FROM nfce_notas n WHERE BINARY n.CHAVE = BINARY v.chave AND n.STATUS IN (" + NOTA_SEM_EFEITO + "))" : "";
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT v.modelo, v.numero FROM venda_documento_fiscal v WHERE v.venda_id = ?" + semCanceladas)) {
                ps.setLong(1, p.id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String d = ("55".equals(nv(rs.getString(1)).trim()) ? "NF-e " : "NFC-e ") + rs.getInt(2) + " (Pedidos Finalizados)";
                        if (!docs.contains(d)) docs.add(0, d);
                    }
                }
            } catch (Exception e) {
                System.err.println("[Cancelamento] venda_documento_fiscal: " + e.getMessage());
            }
        }
        // 4) Tabelas de CF-e / SAT
        for (String tabela : TABELAS_CFE) {
            if (!tabelaExiste(c, tabela)) continue;
            Set<String> ct = colunas(c, tabela);
            String colVenda = null;
            for (String cand : COLUNAS_VENDA) if (ct.contains(cand)) { colVenda = cand; break; }
            if (colVenda == null) continue;
            String sql = "SELECT COUNT(*) FROM " + tabela + " WHERE " + colVenda + " = ?"
                    + (ct.contains("status") ? " AND (status IS NULL OR UPPER(status) NOT IN (" + NOTA_SEM_EFEITO + "))" : "");
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setLong(1, p.id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) docs.add("CF-e SAT vinculado (tabela " + tabela + ")");
                }
            } catch (Exception e) {
                System.err.println("[Cancelamento] " + tabela + ": " + e.getMessage());
            }
        }
        return docs;
    }

    // =====================================================================
    // CANCELAMENTO
    // =====================================================================
    /**
     * Cancela o pedido. admin1 e admin2 ja devem ter sido autenticados (senhas conferidas)
     * e precisam ser diferentes.
     */
    public Resultado cancelar(long idVenda, String motivo, String admin1, String admin2,
                              String usuario, String ipTerminal) throws Exception {
        if (motivo == null || motivo.trim().length() < 10) throw new Exception("Informe o motivo do cancelamento (mínimo 10 caracteres).");
        if (admin1 == null || admin2 == null || admin1.trim().isEmpty() || admin2.trim().isEmpty())
            throw new Exception("O cancelamento exige a senha de dois administradores.");
        if (admin1.trim().equalsIgnoreCase(admin2.trim()))
            throw new Exception("Os dois administradores precisam ser DIFERENTES.");

        Resultado r = new Resultado();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Pedido p = carregar(c, idVenda, true); // trava a linha do pedido
                if (p == null) throw new Exception("Pedido " + idVenda + " não encontrado.");
                if (p.cancelado()) throw new Exception("O pedido " + idVenda + " já está cancelado.");
                if (!p.documentos.isEmpty()) {
                    throw new Exception("O pedido " + idVenda + " tem documento fiscal vinculado e NÃO pode ser cancelado:\n - "
                            + String.join("\n - ", p.documentos));
                }

                // 3) Estoque: devolve cada item (mesma regra do PDV: codigo_produto ou controle)
                Set<String> colsEst = estoque.TabelasEstoque.colunasEstoque(c);
                StringBuilder set = new StringBuilder();
                for (String col : colsEst) {
                    if (set.length() > 0) set.append(", ");
                    set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
                }
                String sqlEstoque = "UPDATE produtos SET " + set + " WHERE codigo_produto = ? OR controle = ?";
                StringBuilder resumoItens = new StringBuilder();
                try (PreparedStatement ps = c.prepareStatement(sqlEstoque)) {
                    for (Item it : p.itens) {
                        if (it.quantidade.signum() <= 0) continue;
                        int i = 1;
                        for (int k = 0; k < colsEst.size(); k++) ps.setBigDecimal(i++, it.quantidade);
                        ps.setString(i++, it.codigoProduto);
                        long ctrl;
                        try { ctrl = Long.parseLong(it.codigoProduto); } catch (NumberFormatException e) { ctrl = -1; }
                        ps.setLong(i, ctrl);
                        int n = ps.executeUpdate();
                        if (n == 0) {
                            r.avisos.add("Produto " + it.codigoProduto + " não encontrado no cadastro: estoque não devolvido.");
                        } else {
                            r.itensDevolvidos++;
                            // Ficha Kardex: retorno ao estoque pelo cancelamento
                            estoque.Kardex.registrarPorCodigo(c, ctrl >= 0 ? ctrl : -1, it.quantidade.doubleValue(),
                                    estoque.Kardex.CANCELAMENTO_PEDIDO, estoque.Kardex.info()
                                            .doc("PEDIDO " + p.id + " CANCELADO")
                                            .pessoa(p.nomeCliente)
                                            .usuario(usuario)
                                            .autorizado(admin1 + " / " + admin2)
                                            .motivo(motivo)
                                            .origem("Cancelamento de Pedido"));
                        }
                        resumoItens.append(it.codigoProduto).append(" - ")
                                .append(it.descricao.isEmpty() ? "?" : it.descricao)
                                .append(" | qtd ").append(it.quantidade.stripTrailingZeros().toPlainString())
                                .append(" | R$ ").append(it.valorTotal.toPlainString()).append('\n');
                    }
                }

                // 4) Estorno na ficha do cliente
                BigDecimal valorEstorno = BigDecimal.ZERO;
                if (tabelaExiste(c, "crediario_movimento")) {
                    if (p.crediario) {
                        valorEstorno = debitoDoPedido(c, p.id);
                        if (valorEstorno.signum() <= 0) {
                            r.avisos.add("Venda no crediário sem lançamento de débito na ficha: estorno registrado com valor 0.");
                        }
                    }
                    String obs = "PEDIDO Nº " + p.id + " CANCELADO"
                            + (p.crediario ? " - ESTORNO DO CREDIÁRIO R$ " + valorEstorno.setScale(2, RoundingMode.HALF_UP).toPlainString()
                                           : " - VENDA À VISTA R$ " + p.valorTotal.setScale(2, RoundingMode.HALF_UP).toPlainString()
                                             + " (" + p.formaPagamento + ") - sem valor na ficha")
                            + " - MOTIVO: " + motivo.trim()
                            + " - AUTORIZADO POR " + admin1 + " E " + admin2;
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO crediario_movimento (id_cliente, id_venda, tipo_transacao, valor, forma_pagamento, "
                                    + "data_movimento, usuario, observacao) VALUES (?, ?, 'CREDITO', ?, ?, NOW(), ?, ?)")) {
                        ps.setInt(1, p.idCliente);
                        ps.setLong(2, p.id);
                        ps.setBigDecimal(3, valorEstorno);
                        ps.setString(4, corta(FORMA_CANCELAMENTO, tamanho(c, "crediario_movimento", "forma_pagamento", 20)));
                        ps.setString(5, corta(usuario, tamanho(c, "crediario_movimento", "usuario", 60)));
                        ps.setString(6, corta(obs, tamanho(c, "crediario_movimento", "observacao", 255)));
                        ps.executeUpdate();
                    }
                } else {
                    r.avisos.add("Tabela crediario_movimento não existe: estorno na ficha não lançado.");
                }
                r.valorEstorno = valorEstorno;

                // 5) Marca o pedido
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE vendas SET status = ? WHERE " + pk(c) + " = ?")) {
                    ps.setString(1, STATUS_CANCELADO);
                    ps.setLong(2, p.id);
                    ps.executeUpdate();
                }

                // 6) Auditoria
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO pedido_cancelamento (venda_id, data_cancelamento, data_venda, id_cliente, nome_cliente, "
                                + "valor_total, valor_estorno, forma_pagamento, eh_crediario, motivo, admin_autorizador_1, "
                                + "admin_autorizador_2, usuario, ip_terminal, itens) VALUES (?, NOW(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, p.id);
                    util.DataBanco.definir(ps, 2, p.data);
                    ps.setInt(3, p.idCliente);
                    ps.setString(4, corta(p.nomeCliente, 120));
                    ps.setBigDecimal(5, p.valorTotal);
                    ps.setBigDecimal(6, valorEstorno);
                    ps.setString(7, corta(p.formaPagamento, 60));
                    ps.setBoolean(8, p.crediario);
                    ps.setString(9, corta(motivo.trim(), 500));
                    ps.setString(10, corta(admin1, 60));
                    ps.setString(11, corta(admin2, 60));
                    ps.setString(12, corta(usuario, 60));
                    ps.setString(13, corta(ipTerminal, 45));
                    ps.setString(14, resumoItens.toString());
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) r.idCancelamento = rs.getLong(1);
                    }
                }

                // pedido de troca: o crédito de devolução usado volta para o cliente
                java.math.BigDecimal creditoDevolvido = devolucao.DevolucaoRepository.estornarUsoNoCancelamento(c, idVenda, usuario);
                if (creditoDevolvido.signum() > 0) {
                    r.avisos.add("Crédito de troca de R$ " + creditoDevolvido.setScale(2, RoundingMode.HALF_UP)
                            + " devolvido ao cliente (pode ser usado em outro pedido).");
                }

                c.commit();

                // saldo atualizado do cliente (informativo)
                if (tabelaExiste(c, "crediario_movimento")) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT COALESCE(SUM(CASE WHEN tipo_transacao = 'DEBITO' THEN valor ELSE -valor END),0) "
                                    + "FROM crediario_movimento WHERE id_cliente = ?")) {
                        ps.setInt(1, p.idCliente);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) r.saldoClienteDepois = nz(rs.getBigDecimal(1));
                        }
                    } catch (Exception ignored) { }
                }
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }

        // Equipamentos em comodato ligados ao pedido voltam ao estoque (fora da transacao)
        try {
            estoque.VendaEquipamentoSync.Resultado eq = new estoque.VendaEquipamentoSync(usuario).sincronizar();
            r.equipamentosDevolvidos = eq.devolvidasPorCancelamento;
            if (eq.erro != null) r.avisos.add("Equipamentos: " + eq.erro);
        } catch (Throwable t) {
            r.avisos.add("Equipamentos em comodato não conferidos: " + t.getMessage());
        }
        return r;
    }

    /** Valor em aberto do pedido na ficha: debitos do pedido menos estornos ja feitos para ele. */
    private BigDecimal debitoDoPedido(Connection c, long idVenda) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(SUM(CASE WHEN UPPER(tipo_transacao) = 'DEBITO' THEN valor ELSE 0 END),0) "
                        + "- COALESCE(SUM(CASE WHEN UPPER(COALESCE(forma_pagamento,'')) = ? THEN valor ELSE 0 END),0) "
                        + "FROM crediario_movimento WHERE id_venda = ?")) {
            ps.setString(1, FORMA_CANCELAMENTO);
            ps.setLong(2, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? nz(rs.getBigDecimal(1)).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            }
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private Pedido lerCabecalho(ResultSet rs) throws SQLException {
        Pedido p = new Pedido();
        p.id = rs.getLong("id_venda");
        p.data = util.DataBanco.ler(rs, "data_venda");
        p.idCliente = rs.getInt("id_cliente");
        p.nomeCliente = nv(rs.getString("nome_cliente"));
        p.valorTotal = nz(rs.getBigDecimal("valor_total")).setScale(2, RoundingMode.HALF_UP);
        p.formaPagamento = nv(rs.getString("forma_pagamento"));
        p.crediario = rs.getBoolean("eh_cred") || p.formaPagamento.toUpperCase(Locale.ROOT).contains("CREDI");
        p.usuario = nv(rs.getString("usu"));
        p.status = nv(rs.getString("status"));
        return p;
    }

    private Cancelamento lerCancelamento(ResultSet rs) throws SQLException {
        Cancelamento x = new Cancelamento();
        x.id = rs.getLong("id");
        x.vendaId = rs.getLong("venda_id");
        x.data = util.DataBanco.ler(rs, "data_cancelamento");
        x.idCliente = rs.getInt("id_cliente");
        x.nomeCliente = nv(rs.getString("nome_cliente"));
        x.valorTotal = nz(rs.getBigDecimal("valor_total"));
        x.valorEstorno = nz(rs.getBigDecimal("valor_estorno"));
        x.formaPagamento = nv(rs.getString("forma_pagamento"));
        x.crediario = rs.getBoolean("eh_crediario");
        x.motivo = nv(rs.getString("motivo"));
        x.admin1 = nv(rs.getString("admin_autorizador_1"));
        x.admin2 = nv(rs.getString("admin_autorizador_2"));
        x.usuario = nv(rs.getString("usuario"));
        x.itens = nv(rs.getString("itens"));
        return x;
    }

    static synchronized String pk(Connection c) {
        if (pkVendas != null) return pkVendas;
        try (ResultSet rs = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, "vendas")) {
            if (rs.next()) pkVendas = rs.getString("COLUMN_NAME");
        } catch (Exception ignored) { }
        if (pkVendas == null) {
            Set<String> cols = colunas(c, "vendas");
            pkVendas = cols.contains("id") ? "id" : cols.contains("id_venda") ? "id_venda" : "id";
        }
        return pkVendas;
    }

    static boolean tabelaExiste(Connection c, String tabela) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (Exception e) {
            return false;
        }
    }

    static Set<String> colunas(Connection c, String tabela) {
        Set<String> cols = new HashSet<>();
        try {
            DatabaseMetaData md = c.getMetaData();
            try (ResultSet rs = md.getColumns(c.getCatalog(), null, tabela, null)) {
                while (rs.next()) cols.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
            }
        } catch (Exception ignored) { }
        return cols;
    }

    /** Tamanho maximo de uma coluna texto (para nunca estourar e desfazer o cancelamento). */
    private static int tamanho(Connection c, String tabela, String coluna, int padrao) {
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, tabela, coluna)) {
            if (rs.next()) {
                int n = rs.getInt("COLUMN_SIZE");
                if (n > 0) return Math.min(n, 2000);
            }
        } catch (Exception ignored) { }
        return padrao;
    }

    private static boolean colunaExiste(Connection c, String tabela, String coluna) {
        return colunas(c, tabela).contains(coluna.toLowerCase(Locale.ROOT));
    }

    private static String chaveCurta(String chave) {
        if (chave == null || chave.trim().length() < 10) return "";
        String k = chave.trim();
        return " (chave ..." + k.substring(k.length() - 8) + ")";
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }
}
