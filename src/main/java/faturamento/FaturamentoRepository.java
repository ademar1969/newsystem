package faturamento;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Todo o acesso ao MySQL do Modulo Faturamento.
 *
 * O modulo e INDEPENDENTE: so LE as tabelas do sistema (vendas, itens_venda, cadastro, produtos,
 * crediario_movimento, pedidos_finalizados, notas_fiscais) e grava nas suas proprias tabelas
 * (fat_nota e fat_nota_pedido). As unicas escritas em tabelas existentes sao:
 *   - correcao de cadastro de cliente/produto feita pelo usuario na tela de erros;
 *   - a numeracao da NF-e (controle_numeracao / nfce_notas, modelo 55), compartilhada com a NF-e do caixa
 *     para nunca repetir numero;
 *   - o registro da nota autorizada em notas_fiscais (para aparecer nos relatorios VF05).
 */
public class FaturamentoRepository {

    /** Situacoes de fat_nota que impedem faturar o pedido de novo. */
    static final String STATUS_BLOQUEIAM = "'AUTORIZADA','PENDENTE','SEM_RESPOSTA','VERIFICAR','MANUAL'";

    private static boolean estruturaConferida = false;
    private static String colunaIdVendas = null;

    Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return c;
    }

    // =====================================================================
    // ESTRUTURA (so cria tabelas novas, nunca altera as existentes)
    // =====================================================================
    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaConferida) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS fat_nota ("
                    + " ID_FAT INT AUTO_INCREMENT PRIMARY KEY,"
                    + " TIPO VARCHAR(10) NOT NULL DEFAULT 'NFE',"          // NFE = emitida aqui | MANUAL = marcada pelo usuario
                    + " ID_NOTA_CONTROLE INT NULL,"                         // nfce_notas.ID_NOTA (numeracao)
                    + " MODELO CHAR(2) NOT NULL DEFAULT '55', SERIE INT NULL, NUMERO INT NULL,"
                    + " STATUS VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',"
                    + " CHAVE CHAR(44) NULL, PROTOCOLO VARCHAR(20) NULL, MOTIVO VARCHAR(500) NULL,"
                    + " ID_CLIENTE INT NULL, NOME_CLIENTE VARCHAR(120) NULL, CPF_CNPJ VARCHAR(14) NULL,"
                    + " CFOP VARCHAR(4) NULL, NATUREZA VARCHAR(60) NULL, CONDICAO VARCHAR(60) NULL,"
                    + " VALOR_TOTAL DECIMAL(12,2) NULL, CAMINHO_PDF VARCHAR(300) NULL, USUARIO VARCHAR(60) NULL,"
                    + " OBSERVACAO VARCHAR(1000) NULL, TENTATIVA INT NOT NULL DEFAULT 1,"
                    + " DATA_CRIACAO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, DATA_AUTORIZACAO DATETIME NULL,"
                    + " INDEX idx_fat_status (STATUS), INDEX idx_fat_cliente (ID_CLIENTE), INDEX idx_fat_chave (CHAVE))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS fat_nota_pedido ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, ID_FAT INT NOT NULL, ID_VENDA BIGINT NOT NULL,"
                    + " VALOR DECIMAL(12,2) NULL,"
                    + " INDEX idx_fatped_venda (ID_VENDA), INDEX idx_fatped_fat (ID_FAT))");
            // observacao da nota guardada por cliente (volta preenchida no proximo faturamento)
            st.executeUpdate("CREATE TABLE IF NOT EXISTS fat_obs_cliente ("
                    + " ID_CLIENTE INT NOT NULL PRIMARY KEY, OBSERVACAO VARCHAR(2000) NULL,"
                    + " USUARIO VARCHAR(60) NULL, ATUALIZADO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }
        estruturaConferida = true;
    }

    /** Ultima observacao usada na NF-e deste cliente ("" se nunca teve). */
    public String obsDoCliente(int idCliente) {
        if (idCliente <= 0) return "";
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT OBSERVACAO FROM fat_obs_cliente WHERE ID_CLIENTE = ?")) {
                ps.setInt(1, idCliente);
                try (ResultSet rs = ps.executeQuery()) { return rs.next() ? nv(rs.getString(1)) : ""; }
            }
        } catch (Exception e) {
            System.err.println("[Faturamento] obsDoCliente: " + e.getMessage());
            return "";
        }
    }

    /** Guarda a observacao da nota no cliente (texto vazio apaga). */
    public void salvarObsCliente(int idCliente, String observacao, String usuario) {
        if (idCliente <= 0) return;
        String obs = observacao == null ? "" : observacao.trim();
        if (obs.length() > 2000) obs = obs.substring(0, 2000);
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            if (obs.isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM fat_obs_cliente WHERE ID_CLIENTE = ?")) {
                    ps.setInt(1, idCliente);
                    ps.executeUpdate();
                }
                return;
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO fat_obs_cliente (ID_CLIENTE, OBSERVACAO, USUARIO, ATUALIZADO) VALUES (?, ?, ?, NOW()) "
                            + "ON DUPLICATE KEY UPDATE OBSERVACAO = VALUES(OBSERVACAO), USUARIO = VALUES(USUARIO), ATUALIZADO = NOW()")) {
                ps.setInt(1, idCliente);
                ps.setString(2, obs);
                ps.setString(3, usuario);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            System.err.println("[Faturamento] salvarObsCliente: " + e.getMessage());
        }
    }

    private static boolean tabelaExiste(Connection c, String tabela) {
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

    private static Set<String> colunas(Connection c, String tabela) {
        Set<String> s = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) s.add(rs.getString(1).toLowerCase());
            }
        } catch (Exception ignored) { }
        return s;
    }

    /** Nome da chave primaria da tabela vendas (id, id_venda...). */
    static synchronized String colunaIdVendas(Connection c) {
        if (colunaIdVendas != null) return colunaIdVendas;
        try {
            DatabaseMetaData md = c.getMetaData();
            try (ResultSet rs = md.getPrimaryKeys(c.getCatalog(), null, "vendas")) {
                if (rs.next()) colunaIdVendas = rs.getString("COLUMN_NAME");
            }
        } catch (Exception ignored) { }
        if (colunaIdVendas == null) {
            Set<String> cols = colunas(c, "vendas");
            colunaIdVendas = cols.contains("id") ? "id" : cols.contains("id_venda") ? "id_venda" : "id";
        }
        return colunaIdVendas;
    }

    // =====================================================================
    // CLIENTES
    // =====================================================================
    public static class ClienteResumo {
        public int id;
        public String nome = "", documento = "", cidade = "";
        @Override public String toString() { return id + " - " + nome; }
    }

    public List<ClienteResumo> buscarClientes(String filtro) throws Exception {
        String f = filtro == null ? "" : filtro.trim();
        String numeros = f.replaceAll("[^0-9]", "");
        List<ClienteResumo> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            Set<String> cols = colunas(c, "cadastro");
            String colCidade = cols.contains("cidade") ? "cidade" : cols.contains("municipio") ? "municipio" : null;
            String colDoc = cols.contains("cpf_cnpj") ? "cpf_cnpj" : cols.contains("cnpj") ? "cnpj" : null;
            StringBuilder sql = new StringBuilder("SELECT id, nome")
                    .append(colDoc != null ? ", " + colDoc + " AS doc" : ", '' AS doc")
                    .append(colCidade != null ? ", " + colCidade + " AS cid" : ", '' AS cid")
                    .append(" FROM cadastro WHERE 1=1");
            List<Object> par = new ArrayList<>();
            if (!f.isEmpty()) {
                sql.append(" AND (nome LIKE ?");
                par.add("%" + f + "%");
                if (colDoc != null && numeros.length() >= 3) {
                    sql.append(" OR REPLACE(REPLACE(REPLACE(").append(colDoc).append(",'.',''),'-',''),'/','') LIKE ?");
                    par.add("%" + numeros + "%");
                }
                if (!numeros.isEmpty() && numeros.equals(f) && numeros.length() <= 9) {
                    sql.append(" OR id = ?");
                    par.add(Long.parseLong(numeros));
                }
                sql.append(")");
            }
            sql.append(" ORDER BY nome LIMIT 300");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ClienteResumo r = new ClienteResumo();
                        r.id = rs.getInt("id");
                        r.nome = nv(rs.getString("nome"));
                        r.documento = nv(rs.getString("doc"));
                        r.cidade = nv(rs.getString("cid"));
                        lista.add(r);
                    }
                }
            }
        }
        return lista;
    }

    public fiscal.DestinatarioNfe carregarDestinatario(int idCliente) throws Exception {
        return new fiscal.NfceRepository().carregarDestinatario(idCliente);
    }

    /** Todas as colunas do cliente (para a tela de correcao). */
    public Map<String, String> lerCadastroCliente(int idCliente) throws Exception {
        try (Connection c = conexao()) {
            fiscal.CodigoMunicipio.garantirColuna(c);
        }
        return lerLinha("SELECT * FROM cadastro WHERE id = ? LIMIT 1", idCliente);
    }

    /** Colunas do cadastro de clientes que a tela de correcao pode alterar. */
    static final String[] COLUNAS_CLIENTE_EDITAVEIS = {
            "nome", "cpf_cnpj", "rg_ie", "ie", "inscricao_estadual", "endereco", "numero", "complemento",
            "bairro", "cidade", "estado", "cep", "cod_municipio", "email", "telefone"};

    public void atualizarCadastroCliente(int idCliente, Map<String, String> valores) throws Exception {
        atualizarLinha("cadastro", "id", idCliente, valores, COLUNAS_CLIENTE_EDITAVEIS);
    }

    // =====================================================================
    // PRODUTOS
    // =====================================================================
    public Map<String, String> lerProduto(int controle) throws Exception {
        return lerLinha("SELECT * FROM produtos WHERE controle = ? LIMIT 1", controle);
    }

    static final String[] COLUNAS_PRODUTO_EDITAVEIS = {"descricao", "unidade", "ncm", "cfop", "preco", "cest"};

    public void atualizarProduto(int controle, Map<String, String> valores) throws Exception {
        atualizarLinha("produtos", "controle", controle, valores, COLUNAS_PRODUTO_EDITAVEIS);
    }

    private Map<String, String> lerLinha(String sql, int id) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return m;
                ResultSetMetaData md = rs.getMetaData();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    Object v = rs.getObject(i);
                    m.put(md.getColumnLabel(i).toLowerCase(), v == null ? "" : String.valueOf(v).trim());
                }
            }
        }
        return m;
    }

    private void atualizarLinha(String tabela, String colId, int id, Map<String, String> valores,
                                String[] permitidas) throws Exception {
        try (Connection c = conexao()) {
            Set<String> existentes = colunas(c, tabela);
            List<String> cols = new ArrayList<>();
            List<String> vals = new ArrayList<>();
            for (String col : permitidas) {
                if (valores.containsKey(col) && existentes.contains(col)) {
                    cols.add(col);
                    vals.add(valores.get(col));
                }
            }
            if (cols.isEmpty()) return;
            StringBuilder sql = new StringBuilder("UPDATE ").append(tabela).append(" SET ");
            for (int i = 0; i < cols.size(); i++) sql.append(i > 0 ? ", " : "").append(cols.get(i)).append(" = ?");
            sql.append(" WHERE ").append(colId).append(" = ?");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < vals.size(); i++) {
                    String v = vals.get(i);
                    if ("preco".equals(cols.get(i))) {
                        ps.setBigDecimal(i + 1, new BigDecimal(v.trim().isEmpty() ? "0" : v.trim().replace(",", ".")));
                    } else {
                        ps.setString(i + 1, v == null ? "" : v.trim());
                    }
                }
                ps.setInt(vals.size() + 1, id);
                ps.executeUpdate();
            }
        }
    }

    public Set<String> colunasDaTabela(String tabela) throws Exception {
        try (Connection c = conexao()) {
            return colunas(c, tabela);
        }
    }

    // =====================================================================
    // PEDIDOS
    // =====================================================================
    public static class Filtro {
        public int idCliente;               // 0 = todos
        public long numeroPedido;           // 0 = todos
        public int limite = 3000;           // maximo de pedidos lidos (relatorios usam mais)
        public LocalDate dataInicial, dataFinal;
        public boolean somenteCrediario = true;
        public boolean semDocumento = true;  // em aberto: sem nota e sem cupom
        public boolean comDocumento = false; // ja emitidos (NF-e / NFC-e)
        public boolean aReceber = true;      // situacao financeira: a receber / parcial
        public boolean pagos = true;         // quitados / a vista
    }

    public List<PedidoFat> listarPedidos(Filtro f) throws Exception {
        List<PedidoFat> todos = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            String pk = colunaIdVendas(c);
            Set<String> colsVendas = colunas(c, "vendas");
            boolean temEhCred = colsVendas.contains("eh_crediario");
            StringBuilder sql = new StringBuilder("SELECT v.").append(pk).append(" AS id_venda, v.data_venda, v.id_cliente, ")
                    .append("v.nome_cliente, v.valor_total, v.forma_pagamento, ")
                    .append(temEhCred ? "v.eh_crediario" : "0").append(" AS eh_cred, ")
                    .append(colsVendas.contains("usuario") ? "v.usuario" : "''").append(" AS usu ")
                    .append("FROM vendas v WHERE 1=1");
            List<Object> par = new ArrayList<>();
            // Pedido cancelado (Modulo Cancelamento de Pedido) nunca e faturado
            if (cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c)) {
                sql.append(" AND ").append(cancelamento.CancelamentoRepository.condicaoNaoCancelado("v"));
            }
            if (f.idCliente > 0) { sql.append(" AND v.id_cliente = ?"); par.add(f.idCliente); }
            if (f.numeroPedido > 0) { sql.append(" AND v.").append(pk).append(" = ?"); par.add(f.numeroPedido); }
            if (f.dataInicial != null) { sql.append(" AND v.data_venda >= ?"); par.add(java.sql.Date.valueOf(f.dataInicial)); }
            if (f.dataFinal != null) { sql.append(" AND v.data_venda < ?"); par.add(java.sql.Date.valueOf(f.dataFinal.plusDays(1))); }
            if (f.somenteCrediario) {
                sql.append(" AND (").append(temEhCred ? "v.eh_crediario = 1 OR " : "")
                        .append("UPPER(v.forma_pagamento) LIKE '%CREDIA%' OR UPPER(v.forma_pagamento) LIKE '%CREDIÁ%')");   // 1.18.0: CARTAO CREDITO nao e crediario
            }
            sql.append(" ORDER BY v.data_venda, v.").append(pk).append(" LIMIT ").append(Math.max(1, f.limite));
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        PedidoFat p = new PedidoFat();
                        p.idVenda = rs.getLong("id_venda");
                        p.data = util.DataBanco.ler(rs, "data_venda");
                        p.idCliente = rs.getInt("id_cliente");
                        p.nomeCliente = nv(rs.getString("nome_cliente"));
                        p.valorTotal = nz(rs.getBigDecimal("valor_total")).setScale(2, RoundingMode.HALF_UP);
                        p.formaPagamento = nv(rs.getString("forma_pagamento"));
                        p.crediario = rs.getBoolean("eh_cred") || p.formaPagamento.toUpperCase().contains("CREDI");
                        p.usuario = nv(rs.getString("usu"));
                        todos.add(p);
                    }
                }
            }
            if (todos.isEmpty()) return todos;
            identificarDocumentos(c, todos);
            calcularSituacaoFinanceira(c, todos);
        }

        List<PedidoFat> lista = new ArrayList<>();
        for (PedidoFat p : todos) {
            boolean passaDoc = p.temDocumento() ? f.comDocumento : f.semDocumento;
            boolean pago = p.situacao == PedidoFat.SituacaoFinanceira.QUITADO || p.situacao == PedidoFat.SituacaoFinanceira.A_VISTA;
            boolean passaFin = pago ? f.pagos : f.aReceber;
            if (passaDoc && passaFin) lista.add(p);
        }
        return lista;
    }

    /**
     * Procura documento fiscal ja ligado a cada pedido:
     *  1) notas deste modulo (fat_nota / fat_nota_pedido), inclusive marcacoes manuais;
     *  2) NFC-e / NF-e emitida no caixa (pedidos_finalizados: mesmo cliente, mesmo total, ate 15 min da venda);
     *  3) notas_fiscais com venda_id = numero do pedido e mesmo valor (emissor externo).
     */
    private void identificarDocumentos(Connection c, List<PedidoFat> pedidos) {
        Map<Long, PedidoFat> porId = new HashMap<>();
        for (PedidoFat p : pedidos) porId.put(p.idVenda, p);

        // 0) Pedido de PRODUTO EM TROCA (crédito de devolução): sem efeito fiscal, nunca fatura
        for (PedidoFat p : pedidos) {
            if (devolucao.TrocaCheckout.ehTroca(p.formaPagamento)) {
                p.documento = "Troca - sem efeito fiscal";
                p.bloqueado = true;
            }
        }

        // 1) Faturamento
        List<Long> ids = new ArrayList<>(porId.keySet());
        for (int ini = 0; ini < ids.size(); ini += 500) {
            List<Long> bloco = ids.subList(ini, Math.min(ids.size(), ini + 500));
            StringBuilder in = new StringBuilder();
            for (int i = 0; i < bloco.size(); i++) in.append(i > 0 ? "," : "").append("?");
            String sql = "SELECT fp.ID_VENDA, fn.TIPO, fn.NUMERO, fn.STATUS FROM fat_nota_pedido fp "
                    + "JOIN fat_nota fn ON fn.ID_FAT = fp.ID_FAT WHERE fn.STATUS IN (" + STATUS_BLOQUEIAM + ") "
                    + "AND fp.ID_VENDA IN (" + in + ") ORDER BY fn.ID_FAT";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (int i = 0; i < bloco.size(); i++) ps.setLong(i + 1, bloco.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        PedidoFat p = porId.get(rs.getLong(1));
                        if (p == null) continue;
                        String tipo = nv(rs.getString(2));
                        String status = nv(rs.getString(4));
                        if ("MANUAL".equals(tipo)) p.documento = "Marcado como faturado";
                        else if ("AUTORIZADA".equals(status)) p.documento = "NF-e " + rs.getInt(3) + " (Faturamento)";
                        else p.documento = "NF-e " + rs.getInt(3) + " - " + status.replace('_', ' ') + " (conferir)";
                        p.bloqueado = true;
                    }
                }
            } catch (Exception e) {
                System.err.println("[Faturamento] fat_nota: " + e.getMessage());
            }
        }

        // 1b) NFC-e / NF-e emitida pelo painel de Pedidos Finalizados (ligada direto ao pedido)
        if (tabelaExiste(c, "venda_documento_fiscal")) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT modelo, numero FROM venda_documento_fiscal WHERE venda_id = ? ORDER BY id LIMIT 1")) {
                for (PedidoFat p : pedidos) {
                    if (p.temDocumento()) continue;
                    ps.setLong(1, p.idVenda);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            p.documento = ("55".equals(nv(rs.getString(1)).trim()) ? "NF-e " : "NFC-e ") + rs.getInt(2) + " (pedido)";
                            p.bloqueado = true;
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("[Faturamento] venda_documento_fiscal: " + e.getMessage());
            }
        }

        // 2) Documento emitido no caixa (NFC-e / NF-e do PDV)
        if (tabelaExiste(c, "pedidos_finalizados")) {
            boolean temNfceNotas = tabelaExiste(c, "nfce_notas");
            String sql = "SELECT p.ID_PEDIDO, UPPER(TRIM(p.TIPO_DOCUMENTO)) AS TIPO, "
                    + (temNfceNotas ? "(SELECT MAX(n.NUMERO) FROM nfce_notas n WHERE n.ID_PEDIDO = p.ID_PEDIDO AND n.STATUS = 'AUTORIZADA')" : "NULL")
                    + " AS NUM FROM pedidos_finalizados p "
                    + "WHERE p.COD_CLIENTE = ? AND UPPER(TRIM(p.TIPO_DOCUMENTO)) IN ('NFCE','NFE') "
                    + "AND ABS(p.VALOR_TOTAL_PEDIDO - ?) < 0.01 "
                    + "AND p.DATA_HORA_FINALIZACAO BETWEEN ? AND ? "
                    + "ORDER BY ABS(TIMESTAMPDIFF(SECOND, p.DATA_HORA_FINALIZACAO, ?)) LIMIT 5";
            Set<Integer> usados = new HashSet<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (PedidoFat p : pedidos) {
                    if (p.temDocumento() || p.data == null) continue;
                    ps.setInt(1, p.idCliente);
                    ps.setBigDecimal(2, p.valorTotal);
                    util.DataBanco.definir(ps, 3, new Timestamp(p.data.getTime() - 15L * 60_000));
                    util.DataBanco.definir(ps, 4, new Timestamp(p.data.getTime() + 15L * 60_000));
                    util.DataBanco.definir(ps, 5, p.data);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            int idPed = rs.getInt(1);
                            if (!usados.add(idPed)) continue; // cada documento vale para um unico pedido
                            String tipo = "NFE".equals(rs.getString(2)) ? "NF-e" : "NFC-e";
                            int num = rs.getInt(3);
                            p.documento = tipo + (num > 0 ? " " + num : "") + " (caixa)";
                            p.bloqueado = true;
                            break;
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("[Faturamento] pedidos_finalizados: " + e.getMessage());
            }
        }

        // 3) notas_fiscais (emissor externo pelo numero do pedido)
        if (tabelaExiste(c, "notas_fiscais")) {
            Set<String> cols = colunas(c, "notas_fiscais");
            if (cols.contains("venda_id") && cols.contains("valor_total")) {
                String num = cols.contains("numero_nfe") && cols.contains("numero_nfce")
                        ? "COALESCE(NULLIF(numero_nfe,''), numero_nfce)" : cols.contains("numero_nfe") ? "numero_nfe" : "''";
                String sql = "SELECT " + (cols.contains("tipo_doc") ? "tipo_doc" : "''") + ", " + num
                        + " FROM notas_fiscais WHERE venda_id = ? AND ABS(valor_total - ?) < 0.01"
                        + (cols.contains("status") ? " AND (status IS NULL OR UPPER(status) NOT IN ('CANCELADA','REJEITADA','DENEGADA'))" : "")
                        + " LIMIT 1";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    for (PedidoFat p : pedidos) {
                        if (p.temDocumento()) continue;
                        ps.setLong(1, p.idVenda);
                        ps.setBigDecimal(2, p.valorTotal);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                String tipo = nv(rs.getString(1)).toUpperCase().contains("NFCE") ? "NFC-e" : "NF-e";
                                String n = nv(rs.getString(2));
                                p.documento = tipo + (n.isEmpty() ? "" : " " + n);
                                p.bloqueado = true;
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[Faturamento] notas_fiscais: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Pago / a receber: os pagamentos (CREDITO) do cliente abatem as dividas (DEBITO) da mais antiga
     * para a mais nova. Estornos reduzem o que foi pago. Venda que nao e crediario = paga a vista.
     */
    private void calcularSituacaoFinanceira(Connection c, List<PedidoFat> pedidos) {
        Map<Integer, List<PedidoFat>> porCliente = new HashMap<>();
        for (PedidoFat p : pedidos) {
            if (!p.crediario) {
                p.situacao = PedidoFat.SituacaoFinanceira.A_VISTA;
                p.valorPago = p.valorTotal;
                continue;
            }
            porCliente.computeIfAbsent(p.idCliente, k -> new ArrayList<>()).add(p);
        }
        if (porCliente.isEmpty() || !tabelaExiste(c, "crediario_movimento")) return;

        String sql = "SELECT UPPER(tipo_transacao) AS tipo, valor, id_venda, UPPER(COALESCE(forma_pagamento,'')) AS forma "
                + "FROM crediario_movimento WHERE id_cliente = ? ORDER BY data_movimento";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (Map.Entry<Integer, List<PedidoFat>> e : porCliente.entrySet()) {
                ps.setInt(1, e.getKey());
                BigDecimal pagamentos = BigDecimal.ZERO;
                List<Object[]> dividas = new ArrayList<>(); // {idVenda (Long ou null), valor}
                List<Object[]> linhas = new ArrayList<>();   // {tipo, valor, forma, idVenda}
                Set<Long> cancelados = new HashSet<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        long idV = rs.getLong("id_venda");
                        Long idVenda = rs.wasNull() ? null : idV;
                        String forma = nv(rs.getString("forma"));
                        if ("CANCELAMENTO".equals(forma) && idVenda != null) cancelados.add(idVenda);
                        linhas.add(new Object[]{nv(rs.getString("tipo")), nz(rs.getBigDecimal("valor")), forma, idVenda});
                    }
                }
                {
                    for (Object[] l : linhas) {
                        String tipo = (String) l[0];
                        BigDecimal valor = (BigDecimal) l[1];
                        String forma = (String) l[2];
                        Long idVenda = (Long) l[3];
                        // pedido cancelado: o debito e o estorno do cancelamento se anulam, nao entram na conta
                        if (idVenda != null && cancelados.contains(idVenda)) continue;
                        if ("CANCELAMENTO".equals(forma)) continue;
                        if (forma.startsWith("A VISTA")) continue; // pedido pago à vista: débito e pagamento se anulam
                        if (tipo.startsWith("CRED")) {
                            pagamentos = pagamentos.add(valor);
                        } else if ("ESTORNO".equals(forma)) {
                            pagamentos = pagamentos.subtract(valor);
                        } else {
                            dividas.add(new Object[]{idVenda, valor});
                        }
                    }
                }
                Map<Long, BigDecimal> pagoPorVenda = new HashMap<>();
                BigDecimal saldo = pagamentos.max(BigDecimal.ZERO);
                for (Object[] d : dividas) {
                    BigDecimal valor = (BigDecimal) d[1];
                    BigDecimal abate = saldo.min(valor).max(BigDecimal.ZERO);
                    saldo = saldo.subtract(abate);
                    if (d[0] != null) pagoPorVenda.merge((Long) d[0], abate, BigDecimal::add);
                }
                for (PedidoFat p : e.getValue()) {
                    BigDecimal pago = pagoPorVenda.getOrDefault(p.idVenda, BigDecimal.ZERO).min(p.valorTotal);
                    p.valorPago = pago;
                    if (pago.compareTo(p.valorTotal) >= 0 && p.valorTotal.signum() > 0) p.situacao = PedidoFat.SituacaoFinanceira.QUITADO;
                    else if (pago.signum() > 0) p.situacao = PedidoFat.SituacaoFinanceira.PARCIAL;
                    else p.situacao = PedidoFat.SituacaoFinanceira.A_RECEBER;
                }
            }
        } catch (Exception ex) {
            System.err.println("[Faturamento] crediario_movimento: " + ex.getMessage());
        }
    }

    /** Itens do pedido com NCM / unidade / CFOP do cadastro de produtos. */
    public List<ItemFat> carregarItens(long idVenda) throws Exception {
        List<ItemFat> itens = new ArrayList<>();
        try (Connection c = conexao()) {
            String sql = "SELECT i.codigo_produto, i.quantidade, i.valor_unitario, i.valor_total, "
                    + "p.controle AS prod_id, p.descricao, p.unidade, p.ncm, p.cfop, p.codigo_produto AS cod_cadastro "
                    + "FROM itens_venda i LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                    + "WHERE i.venda_id = ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ItemFat it = new ItemFat();
                        it.idVenda = idVenda;
                        it.codigoProduto = nv(rs.getString("codigo_produto"));
                        it.quantidade = nz(rs.getBigDecimal("quantidade"));
                        it.valorUnitario = nz(rs.getBigDecimal("valor_unitario"));
                        it.valorTotal = nz(rs.getBigDecimal("valor_total")).setScale(2, RoundingMode.HALF_UP);
                        if (rs.getObject("prod_id") != null) {
                            preencherProduto(it, rs.getInt("prod_id"), rs.getString("descricao"), rs.getString("unidade"),
                                    rs.getString("ncm"), rs.getString("cfop"));
                            it.codigoProdutoCadastro = nv(rs.getString("cod_cadastro"));
                        }
                        itens.add(it);
                    }
                }
            }
            // Produto nao achado pelo controle: tenta pelo codigo_produto
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT controle, descricao, unidade, ncm, cfop, codigo_produto FROM produtos WHERE codigo_produto = ? ORDER BY controle LIMIT 1")) {
                for (ItemFat it : itens) {
                    if (it.produtoCadastrado || it.codigoProduto.isEmpty()) continue;
                    ps.setString(1, it.codigoProduto);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            preencherProduto(it, rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));
                            it.codigoProdutoCadastro = nv(rs.getString(6));
                        }
                    }
                }
            }
        }
        for (ItemFat it : itens) {
            if (it.descricao.isEmpty()) it.descricao = "PRODUTO " + it.codigoProduto;
        }
        // 1.13.0: itens de SERVICO saem na NFS-e, nao na NF-e
        java.util.List<Integer> ids = new java.util.ArrayList<>();
        for (ItemFat it : itens) if (it.produtoCadastrado) ids.add(it.idProduto);
        java.util.Set<Integer> serv = nfse.NfseRepository.servicos(ids);
        if (!serv.isEmpty()) itens.removeIf(it -> it.produtoCadastrado && serv.contains(it.idProduto));
        return itens;
    }

    private static void preencherProduto(ItemFat it, int controle, String descricao, String unidade, String ncm, String cfop) {
        it.produtoCadastrado = true;
        it.idProduto = controle;
        it.descricao = nv(descricao);
        it.unidade = unidadeValida(unidade);
        it.ncm = somenteNumeros(ncm);
        it.cfopProduto = somenteNumeros(cfop);
    }

    // =====================================================================
    // NOTAS DO FATURAMENTO
    // =====================================================================
    /** Cria o registro da nota (PENDENTE) e liga os pedidos. Retorna ID_FAT. */
    public int criarNota(int idNotaControle, int numero, int serie, int idCliente, String nomeCliente, String cpfCnpj,
                         DadosNotaFat dados, BigDecimal total, List<PedidoFat> pedidos, String usuario) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                int idFat;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO fat_nota (TIPO, ID_NOTA_CONTROLE, MODELO, SERIE, NUMERO, STATUS, ID_CLIENTE, NOME_CLIENTE, "
                                + "CPF_CNPJ, CFOP, NATUREZA, CONDICAO, VALOR_TOTAL, USUARIO, OBSERVACAO) "
                                + "VALUES ('NFE', ?, '55', ?, ?, 'PENDENTE', ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, idNotaControle);
                    ps.setInt(2, serie);
                    ps.setInt(3, numero);
                    ps.setInt(4, idCliente);
                    ps.setString(5, corta(nomeCliente, 120));
                    ps.setString(6, cpfCnpj);
                    ps.setString(7, dados.cfop);
                    ps.setString(8, corta(dados.naturezaOperacao, 60));
                    ps.setString(9, corta(dados.descricaoCondicao, 60));
                    ps.setBigDecimal(10, total);
                    ps.setString(11, corta(usuario, 60));
                    ps.setString(12, corta(dados.observacao, 1000));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); idFat = rs.getInt(1); }
                }
                vincular(c, idFat, pedidos);
                c.commit();
                return idFat;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static void vincular(Connection c, int idFat, List<PedidoFat> pedidos) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fat_nota_pedido (ID_FAT, ID_VENDA, VALOR) VALUES (?, ?, ?)")) {
            for (PedidoFat p : pedidos) {
                ps.setInt(1, idFat);
                ps.setLong(2, p.idVenda);
                ps.setBigDecimal(3, p.valorTotal);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public void atualizarSituacao(int idFat, int idNotaControle, String status, String motivo, int tentativa) throws Exception {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE fat_nota SET STATUS=?, MOTIVO=?, TENTATIVA=? WHERE ID_FAT=?")) {
                ps.setString(1, status);
                ps.setString(2, corta(motivo, 500));
                ps.setInt(3, tentativa);
                ps.setInt(4, idFat);
                ps.executeUpdate();
            }
            if (idNotaControle > 0) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE nfce_notas SET STATUS=?, MOTIVO=? WHERE ID_NOTA=?")) {
                    ps.setString(1, status);
                    ps.setString(2, corta(motivo, 500));
                    ps.setInt(3, idNotaControle);
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Nota autorizada: grava chave/protocolo na fat_nota e na numeracao (nfce_notas), numa transacao. */
    public void confirmarAutorizacao(int idFat, int idNotaControle, String chave, String protocolo, String motivo,
                                     String caminhoPdf, BigDecimal total, String formaPagamento) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE fat_nota SET STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, MOTIVO=?, CAMINHO_PDF=?, "
                                + "DATA_AUTORIZACAO=NOW() WHERE ID_FAT=?")) {
                    ps.setString(1, chave);
                    ps.setString(2, protocolo);
                    ps.setString(3, corta(motivo, 500));
                    ps.setString(4, caminhoPdf);
                    ps.setInt(5, idFat);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE nfce_notas SET STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, MOTIVO=?, CAMINHO_PDF=?, "
                                + "VALOR_TOTAL=?, FORMA_PAGAMENTO=? WHERE ID_NOTA=?")) {
                    ps.setString(1, chave);
                    ps.setString(2, protocolo);
                    ps.setString(3, corta(motivo, 500));
                    ps.setString(4, caminhoPdf);
                    ps.setBigDecimal(5, total);
                    ps.setString(6, corta(formaPagamento, 30));
                    ps.setInt(7, idNotaControle);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Registra tambem na notas_fiscais (relatorio VF05). Falha aqui nao desfaz a nota. */
    public void registrarEmNotasFiscais(long idVenda, int numero, int serie, int numCaixa, String cliente, String chave,
                                        BigDecimal total) {
        try (Connection c = conexao()) {
            if (!tabelaExiste(c, "notas_fiscais")) return;
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM notas_fiscais WHERE chave_acesso = ?")) {
                ps.setString(1, chave);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) return;
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO notas_fiscais (venda_id, tipo_doc, numero_nfe, serie, num_caixa, cliente_nome, "
                            + "chave_acesso, valor_total, status) VALUES (?, 'NFE', ?, ?, ?, ?, ?, ?, 'AUTORIZADA')")) {
                ps.setLong(1, idVenda);
                ps.setString(2, String.valueOf(numero));
                ps.setString(3, String.valueOf(serie));
                ps.setInt(4, numCaixa);
                ps.setString(5, corta(cliente == null ? "" : cliente.trim(), 100));
                ps.setString(6, chave);
                ps.setBigDecimal(7, total);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            System.err.println("[Faturamento] Nao foi possivel registrar em notas_fiscais: " + e.getMessage());
        }
    }

    /** "Marcar como ja faturado": o pedido sai da lista de em aberto sem emitir nota por aqui. */
    public void marcarComoFaturado(List<PedidoFat> pedidos, String motivo, String usuario) throws Exception {
        if (pedidos.isEmpty()) return;
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                BigDecimal total = BigDecimal.ZERO;
                for (PedidoFat p : pedidos) total = total.add(p.valorTotal);
                int idFat;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO fat_nota (TIPO, STATUS, ID_CLIENTE, NOME_CLIENTE, VALOR_TOTAL, USUARIO, MOTIVO) "
                                + "VALUES ('MANUAL', 'MANUAL', ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, pedidos.get(0).idCliente);
                    ps.setString(2, corta(pedidos.get(0).nomeCliente, 120));
                    ps.setBigDecimal(3, total);
                    ps.setString(4, corta(usuario, 60));
                    ps.setString(5, corta(motivo, 500));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); idFat = rs.getInt(1); }
                }
                vincular(c, idFat, pedidos);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Desfaz a marcacao manual do pedido (nao mexe em notas emitidas). Retorna quantas marcacoes foram removidas. */
    public int desfazerMarcacao(long idVenda) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE fp FROM fat_nota_pedido fp JOIN fat_nota fn ON fn.ID_FAT = fp.ID_FAT "
                            + "WHERE fp.ID_VENDA = ? AND fn.TIPO = 'MANUAL'")) {
                ps.setLong(1, idVenda);
                return ps.executeUpdate();
            }
        }
    }

    /** Desfaz uma marcacao manual inteira (fica no historico como DESFEITA). */
    public void desfazerMarcacaoManual(int idFat, String usuario) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE fat_nota SET STATUS='DESFEITA', MOTIVO=LEFT(CONCAT(COALESCE(MOTIVO,''), ' | DESFEITA POR ', ?), 500) "
                        + "WHERE ID_FAT=? AND TIPO='MANUAL'")) {
            ps.setString(1, corta(usuario, 60));
            ps.setInt(2, idFat);
            if (ps.executeUpdate() == 0) throw new Exception("Somente marcações manuais podem ser desfeitas.");
        }
    }

    /** Nota "em verificacao" (sem resposta) conferida pelo usuario no portal da NF-e como NAO autorizada. */
    public void liberarNotaNaoAutorizada(int idFat, String usuario) throws Exception {
        try (Connection c = conexao()) {
            int idControle = 0;
            try (PreparedStatement ps = c.prepareStatement("SELECT ID_NOTA_CONTROLE FROM fat_nota WHERE ID_FAT=? AND STATUS IN ('PENDENTE','SEM_RESPOSTA','VERIFICAR')")) {
                ps.setInt(1, idFat);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("A nota nao esta em verificacao.");
                    idControle = rs.getInt(1);
                }
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE fat_nota SET STATUS='REJEITADA', MOTIVO=? WHERE ID_FAT=?")) {
                ps.setString(1, "CONFERIDO NO PAINEL: NAO AUTORIZADA (" + usuario + ")");
                ps.setInt(2, idFat);
                ps.executeUpdate();
            }
            if (idControle > 0) {
                // numero volta a ficar disponivel para reaproveitamento (mesma regra da NF-e do caixa)
                try (PreparedStatement ps = c.prepareStatement("UPDATE nfce_notas SET STATUS='REJEITADA' WHERE ID_NOTA=? AND STATUS <> 'AUTORIZADA'")) {
                    ps.setInt(1, idControle);
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Linha da consulta de notas emitidas pelo modulo. */
    public static class NotaEmitida {
        public int idFat, numero, serie;
        public String modelo = "", tipo = "", status = "", chave = "", cliente = "", pedidos = "", motivo = "", caminhoPdf = "", usuario = "";
        public int idCliente;
        public BigDecimal total = BigDecimal.ZERO;
        public Timestamp data;
    }

    public List<NotaEmitida> listarNotas(int idCliente, int limite) throws Exception {
        List<NotaEmitida> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            String sql = "SELECT fn.*, (SELECT GROUP_CONCAT(fp.ID_VENDA ORDER BY fp.ID_VENDA SEPARATOR ', ') "
                    + "FROM fat_nota_pedido fp WHERE fp.ID_FAT = fn.ID_FAT) AS PEDIDOS FROM fat_nota fn "
                    + (idCliente > 0 ? "WHERE fn.ID_CLIENTE = ? " : "")
                    + "ORDER BY fn.ID_FAT DESC LIMIT " + Math.max(1, limite);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (idCliente > 0) ps.setInt(1, idCliente);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        NotaEmitida n = new NotaEmitida();
                        n.idFat = rs.getInt("ID_FAT");
                        n.tipo = nv(rs.getString("TIPO"));
                        n.numero = rs.getInt("NUMERO");
                        n.serie = rs.getInt("SERIE");
                        n.status = nv(rs.getString("STATUS"));
                        n.chave = nv(rs.getString("CHAVE"));
                        n.cliente = nv(rs.getString("NOME_CLIENTE"));
                        n.idCliente = rs.getInt("ID_CLIENTE");
                        n.pedidos = nv(rs.getString("PEDIDOS"));
                        n.motivo = semMojibake(nv(rs.getString("MOTIVO")));
                        n.caminhoPdf = nv(rs.getString("CAMINHO_PDF"));
                        n.usuario = nv(rs.getString("USUARIO"));
                        n.total = nz(rs.getBigDecimal("VALOR_TOTAL"));
                        n.data = util.DataBanco.ler(rs, "DATA_AUTORIZACAO") != null ? util.DataBanco.ler(rs, "DATA_AUTORIZACAO") : util.DataBanco.ler(rs, "DATA_CRIACAO");
                        lista.add(n);
                    }
                }
            }
            // Notas emitidas pelo SISTEMA (caixa: NFC-e / NF-e) que nao passaram pelo modulo Faturamento.
            // Sem isso a tela fica vazia quando so existem notas do caixa (nfce_notas), como no relatorio fiscal.
            if (idCliente <= 0) {
                try {
                    lista.addAll(listarNotasDoCaixa(c, limite));
                } catch (Exception e) {
                    System.err.println("[Faturamento] Nao foi possivel listar notas do caixa (nfce_notas): " + e.getMessage());
                }
                lista.sort((a, b) -> {
                    if (a.data == null && b.data == null) return 0;
                    if (a.data == null) return 1;
                    if (b.data == null) return -1;
                    return b.data.compareTo(a.data);
                });
                while (lista.size() > Math.max(1, limite)) lista.remove(lista.size() - 1);
            }
        }
        return lista;
    }

    /** Notas da nfce_notas (modelos 55/65) que NAO tem registro em fat_nota (emitidas no caixa). */
    private List<NotaEmitida> listarNotasDoCaixa(Connection c, int limite) throws Exception {
        List<NotaEmitida> lista = new ArrayList<>();
        if (!tabelaExiste(c, "nfce_notas")) return lista;
        Set<String> colN = colunas(c, "nfce_notas");
        boolean temValor = colN.contains("valor_total");
        boolean temPdf = colN.contains("caminho_pdf");
        boolean temPedidos = tabelaExiste(c, "pedidos_finalizados");
        boolean temCadastro = temPedidos && tabelaExiste(c, "cadastro");
        String sql = "SELECT n.ID_NOTA, n.ID_PEDIDO, n.MODELO, n.SERIE, n.NUMERO, n.STATUS, n.CHAVE, n.MOTIVO, n.DATA_EMISSAO, n.CPF_CNPJ_DEST, "
                + (temPdf ? "n.CAMINHO_PDF" : "NULL") + " AS CAMINHO_PDF, "
                + (temValor ? "n.VALOR_TOTAL" : "NULL") + " AS VALOR_NOTA, "
                + (temPedidos ? "p.VALOR_TOTAL_PEDIDO" : "NULL") + " AS VALOR_PEDIDO, "
                + (temPedidos ? "p.COD_CLIENTE" : "NULL") + " AS COD_CLIENTE, "
                + (temCadastro ? "(SELECT cd.nome FROM cadastro cd WHERE cd.id = p.COD_CLIENTE LIMIT 1)" : "NULL") + " AS NOME_CAD "
                + "FROM nfce_notas n "
                + (temPedidos ? "LEFT JOIN pedidos_finalizados p ON p.ID_PEDIDO = n.ID_PEDIDO " : "")
                + "WHERE n.MODELO IN ('55','65') "
                + "AND NOT EXISTS (SELECT 1 FROM fat_nota f WHERE f.ID_NOTA_CONTROLE = n.ID_NOTA AND f.NUMERO = n.NUMERO AND f.MODELO = n.MODELO) "
                + "ORDER BY n.DATA_EMISSAO DESC, n.ID_NOTA DESC LIMIT " + Math.max(1, limite);
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                NotaEmitida n = new NotaEmitida();
                String modelo = nv(rs.getString("MODELO"));
                n.idFat = 0;
                n.tipo = "55".equals(modelo) ? "NFE_CAIXA" : "NFCE";
                n.numero = rs.getInt("NUMERO");
                n.serie = rs.getInt("SERIE");
                n.status = nv(rs.getString("STATUS")).toUpperCase(java.util.Locale.ROOT);
                n.chave = nv(rs.getString("CHAVE"));
                n.motivo = semMojibake(nv(rs.getString("MOTIVO")));
                n.caminhoPdf = nv(rs.getString("CAMINHO_PDF"));
                String nome = nv(rs.getString("NOME_CAD"));
                n.cliente = nome.isEmpty() ? (nv(rs.getString("CPF_CNPJ_DEST")).isEmpty() ? "CONSUMIDOR" : nv(rs.getString("CPF_CNPJ_DEST"))) : nome;
                n.idCliente = rs.getInt("COD_CLIENTE");
                n.pedidos = rs.getObject("ID_PEDIDO") == null ? "" : String.valueOf(rs.getInt("ID_PEDIDO"));
                n.usuario = "Caixa";
                BigDecimal v = rs.getBigDecimal("VALOR_NOTA");
                if (v == null) v = rs.getBigDecimal("VALOR_PEDIDO");
                n.total = nz(v);
                n.data = util.DataBanco.ler(rs, "DATA_EMISSAO");
                n.modelo = modelo;
                lista.add(n);
            }
        }
        return lista;
    }

    /** Pedidos ja ligados a notas bloqueantes (checagem final antes de emitir, contra outro terminal). */
    public List<Long> pedidosJaFaturados(List<PedidoFat> pedidos) throws Exception {
        List<Long> ja = new ArrayList<>();
        if (pedidos.isEmpty()) return ja;
        List<PedidoFat> copia = new ArrayList<>();
        for (PedidoFat p : pedidos) {
            PedidoFat n = new PedidoFat();
            n.idVenda = p.idVenda; n.idCliente = p.idCliente; n.valorTotal = p.valorTotal; n.data = p.data;
            copia.add(n);
        }
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            identificarDocumentos(c, copia);
        }
        for (PedidoFat p : copia) if (p.bloqueado) ja.add(p.idVenda);
        return ja;
    }

    // =====================================================================
    static String unidadeValida(String u) {
        if (u == null) return "UN";
        String t = u.trim().toUpperCase();
        return t.matches("[A-Z0-9]{1,6}") && t.matches(".*[A-Z].*") ? t : "UN";
    }

    static String somenteNumeros(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    static String nv(String s) { return s == null ? "" : s.trim(); }

    /** Corrige texto gravado com acentuacao quebrada (ex.: "RejeiÃ§Ã£o" -> "Rejeição"). */
    static String semMojibake(String s) {
        if (s == null || (s.indexOf('Ã') < 0 && s.indexOf('Â') < 0)) return s;
        try {
            String t = new String(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), java.nio.charset.StandardCharsets.UTF_8);
            return t.indexOf('\uFFFD') >= 0 ? s : t;
        } catch (Exception e) { return s; }
    }

    static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
