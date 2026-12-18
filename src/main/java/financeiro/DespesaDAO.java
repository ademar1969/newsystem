package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * FI04 - Despesas / compras de uso e consumo lidas de cupom NFC-e, DANFE (PDF) ou XML, inclusive de notas
 * que NAO foram emitidas para o CNPJ da empresa (compra no CPF, no cartao do socio...):
 *   despesa       - o documento (chave, fornecedor, valor, status)
 *   despesa_item  - os itens, ligados ao BEM DE CONSUMO (cadastro BC01, separado dos produtos de venda)
 * Ao lancar: cadastra o fornecedor, cadastra os itens novos como bens de consumo, soma no saldo do bem
 * estoque (opcional) e gera o titulo no Contas a pagar - ja PAGO (baixa no caixa) ou A PAGAR (parcelas).
 */
public class DespesaDAO {

    public static final String COMPRA_CONSUMO = "COMPRA_CONSUMO";
    public static final String ESTORNO_CONSUMO = "ESTORNO_CONSUMO";

    private static boolean estrutura;

    public static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estrutura) return;
        FornecedorDAO.garantirEstrutura(c);
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS despesa ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " origem VARCHAR(8) NOT NULL DEFAULT 'MANUAL', arquivo VARCHAR(150) NULL,"
                    + " modelo VARCHAR(2) NOT NULL DEFAULT '', chave VARCHAR(44) NULL, numero INT NOT NULL DEFAULT 0, serie INT NOT NULL DEFAULT 0,"
                    + " emissao DATETIME NULL,"
                    + " fornecedor_id INT NULL, cpf_cnpj_emitente VARCHAR(14) NULL, nome_emitente VARCHAR(120) NOT NULL DEFAULT '',"
                    + " destinatario_doc VARCHAR(14) NULL, destinatario_nome VARCHAR(120) NULL,"
                    + " valor_total DECIMAL(15,2) NOT NULL DEFAULT 0, desconto DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " forma VARCHAR(30) NULL, categoria VARCHAR(60) NULL, pago TINYINT(1) NOT NULL DEFAULT 0, estoque TINYINT(1) NOT NULL DEFAULT 0,"
                    + " status VARCHAR(10) NOT NULL DEFAULT 'LANCADA',"
                    + " observacao VARCHAR(255) NULL, usuario VARCHAR(40) NULL,"
                    + " criado_em DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " cancelado_em DATETIME NULL, cancelado_por VARCHAR(40) NULL, motivo_cancelamento VARCHAR(255) NULL,"
                    + " KEY idx_despesa_chave (chave), KEY idx_despesa_emissao (emissao)) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS despesa_item ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, despesa_id INT NOT NULL,"
                    + " produto_id INT NULL, codigo VARCHAR(60) NOT NULL DEFAULT '', ean VARCHAR(14) NULL,"
                    + " descricao VARCHAR(150) NOT NULL DEFAULT '', ncm VARCHAR(8) NULL, unidade VARCHAR(6) NOT NULL DEFAULT 'UN',"
                    + " quantidade DECIMAL(15,4) NOT NULL DEFAULT 0, valor_unitario DECIMAL(15,4) NOT NULL DEFAULT 0, valor_total DECIMAL(15,2) NOT NULL DEFAULT 0,"
                    + " qtd_estoque DECIMAL(15,4) NOT NULL DEFAULT 0,"
                    + " KEY idx_despesa_item (despesa_id)) ENGINE=InnoDB");
        }
        // 1.8: itens viram BENS DE CONSUMO (cadastro proprio, fora dos produtos de venda)
        BemConsumoDAO.garantirEstrutura(c);
        Migracao.coluna(c, "despesa_item", "bem_id", "INT NULL");
        Migracao.coluna(c, "despesa", "tipo_texto", "VARCHAR(30) NULL");
        estrutura = true;
    }

    private static Connection conexao() throws Exception {
        Connection c = Conexao.getConexao();
        garantirEstrutura(c);
        return c;
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================

    /** Ja lancado? Devolve a descricao de onde (null = nao). */
    public String jaLancado(String chave) throws Exception {
        if (chave == null || chave.isEmpty()) return null;
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, criado_em, usuario FROM despesa WHERE chave = ? AND status = 'LANCADA'")) {
                ps.setString(1, chave);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return "já foi lançada como despesa nº " + rs.getInt(1) + " em " + Fmt.dataHora(util.DataBanco.ler(rs, 2))
                            + " por " + nv(rs.getString(3));
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT status FROM nfe_entrada WHERE chave = ?")) {
                ps.setString(1, chave);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && "ESTOQUE".equals(rs.getString(1))) return "já teve entrada no estoque pelas Notas de entrada (NE01)";
                }
            } catch (Exception ignorado) { }
        }
        return null;
    }

    /** Procura o bem de consumo de cada item: codigo do fornecedor, codigo de barras ou mesma descricao. */
    public void sugerirBens(DocumentoCompra d) throws Exception {
        try (Connection c = conexao()) {
            BemConsumoDAO.sugerir(c, d);
        }
    }

    public List<DocumentoCompra> listar(Date de, Date ate, String termo, boolean canceladas) throws Exception {
        String t = termo == null ? "" : termo.trim();
        String sql = "SELECT d.*, (SELECT COALESCE(SUM(t.valor - t.valor_pago), 0) FROM fin_titulo t WHERE t.origem = 'DESPESA' AND t.origem_id = d.id "
                + "AND t.status IN ('ABERTO','PARCIAL')) AS em_aberto, (SELECT COUNT(*) FROM despesa_item i WHERE i.despesa_id = d.id) AS itens "
                + "FROM despesa d WHERE COALESCE(d.emissao, d.criado_em) >= ? AND COALESCE(d.emissao, d.criado_em) < DATE_ADD(?, INTERVAL 1 DAY)"
                + (canceladas ? "" : " AND d.status = 'LANCADA'")
                + (t.isEmpty() ? "" : " AND (d.nome_emitente LIKE ? OR d.cpf_cnpj_emitente LIKE ? OR d.chave LIKE ? OR d.numero = ?)")
                + " ORDER BY COALESCE(d.emissao, d.criado_em) DESC, d.id DESC LIMIT 3000";
        List<DocumentoCompra> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setDate(1, new java.sql.Date(de.getTime()));
            ps.setDate(2, new java.sql.Date(ate.getTime()));
            if (!t.isEmpty()) {
                String dig = t.replaceAll("\\D", "");
                ps.setString(3, "%" + t + "%");
                ps.setString(4, (dig.isEmpty() ? t : dig) + "%");
                ps.setString(5, "%" + (dig.isEmpty() ? t : dig) + "%");
                ps.setInt(6, dig.isEmpty() || dig.length() > 9 ? -1 : Integer.parseInt(dig));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    DocumentoCompra d = ler(rs);
                    d.observacao = nv(rs.getString("observacao"));
                    BigDecimal ab = rs.getBigDecimal("em_aberto");
                    d.emAberto = ab == null ? BigDecimal.ZERO : ab;
                    d.qtdItens = rs.getInt("itens");
                    l.add(d);
                }
            }
        }
        return l;
    }

    public DocumentoCompra buscar(int id) throws Exception {
        try (Connection c = conexao()) {
            DocumentoCompra d;
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM despesa WHERE id = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    d = ler(rs);
                    d.observacao = nv(rs.getString("observacao"));
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT i.*, b.codigo pc, b.descricao pd FROM despesa_item i "
                    + "LEFT JOIN bem_consumo b ON b.id = i.bem_id "
                    + "WHERE i.despesa_id = ? ORDER BY i.id")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        DocumentoCompra.Item it = new DocumentoCompra.Item();
                        it.id = rs.getInt("id");
                        it.bemId = rs.getInt("bem_id");
                        it.codigo = nv(rs.getString("codigo"));
                        it.ean = nv(rs.getString("ean"));
                        it.descricao = nv(rs.getString("descricao"));
                        it.ncm = nv(rs.getString("ncm"));
                        it.unidade = nv(rs.getString("unidade"));
                        it.quantidade = rs.getBigDecimal("quantidade");
                        it.valorUnitario = rs.getBigDecimal("valor_unitario");
                        it.valorTotal = rs.getBigDecimal("valor_total");
                        it.bemTexto = rs.getString("pc") == null ? "" : rs.getString("pc") + " - " + rs.getString("pd");
                        it.vinculo = rs.getBigDecimal("qtd_estoque").signum() > 0 ? "ESTOQUE" : "";
                        d.itens.add(it);
                    }
                }
            }
            return d;
        }
    }

    private static DocumentoCompra ler(ResultSet rs) throws Exception {
        DocumentoCompra d = new DocumentoCompra();
        d.id = rs.getInt("id");
        d.origem = nv(rs.getString("origem"));
        d.arquivo = nv(rs.getString("arquivo"));
        d.modelo = nv(rs.getString("modelo"));
        d.chave = nv(rs.getString("chave"));
        d.numero = rs.getInt("numero");
        d.serie = rs.getInt("serie");
        d.emissao = rs.getTimestamp("emissao");
        d.fornecedorId = rs.getInt("fornecedor_id");
        d.emitente.cpfCnpj = nv(rs.getString("cpf_cnpj_emitente"));
        d.emitente.nome = nv(rs.getString("nome_emitente"));
        d.destinatarioDoc = nv(rs.getString("destinatario_doc"));
        d.destinatarioNome = nv(rs.getString("destinatario_nome"));
        d.valorTotal = rs.getBigDecimal("valor_total");
        d.desconto = rs.getBigDecimal("desconto");
        d.formaPagamento = nv(rs.getString("forma"));
        d.categoria = nv(rs.getString("categoria"));
        d.status = nv(rs.getString("status"));
        d.usuario = nv(rs.getString("usuario"));
        try { d.tipoTexto = nv(rs.getString("tipo_texto")); } catch (Exception ignorado) { }
        d.criadoEm = util.DataBanco.ler(rs, "criado_em");
        return d;
    }

    // =====================================================================
    // LANCAMENTO
    // =====================================================================

    /** Como lancar o documento. */
    public static class Opcoes {
        /** Itens sem bem: cadastrar no BC01 como bem de consumo. */
        public boolean cadastrarBens = true;
        /** Somar a quantidade no saldo do bem de consumo. */
        public boolean controlarSaldo = true;
        public boolean pago = true;
        public Date dataPagamento = new Date();
        public String forma = "DINHEIRO";
        /** Banco / caixa de onde saiu o dinheiro (0 = nenhum). */
        public int contaId;
        /** A pagar: parcelas (vencimento e valor). */
        public final List<Parcelamento.Parcela> parcelas = new ArrayList<>();
        public String categoria = "Material de uso e consumo";
        public String observacao = "";
    }

    /** Grava tudo numa transacao. Devolve o id da despesa. */
    public int lancar(DocumentoCompra d, Opcoes o, String usuario) throws Exception {
        BigDecimal total = d.valorTotal == null ? BigDecimal.ZERO : d.valorTotal.setScale(2, RoundingMode.HALF_UP);
        if (total.signum() <= 0) throw new Exception("Informe o valor total do documento.");
        if (d.emitente.nome == null || d.emitente.nome.trim().isEmpty()) throw new Exception("Informe o fornecedor.");
        if (!o.pago) {
            BigDecimal s = BigDecimal.ZERO;
            for (Parcelamento.Parcela p : o.parcelas) s = s.add(p.valor);
            if (o.parcelas.isEmpty() || s.compareTo(total) != 0) throw new Exception("As parcelas a pagar (" + s + ") não fecham com o valor total (" + total + ").");
        }
        String docTxt = d.documentoTexto();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (!d.chave.isEmpty()) {
                    try (PreparedStatement ps = c.prepareStatement("SELECT id FROM despesa WHERE chave = ? AND status = 'LANCADA' FOR UPDATE")) {
                        ps.setString(1, d.chave);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) throw new Exception("Este documento já foi lançado (despesa nº " + rs.getInt(1) + ").");
                        }
                    }
                }
                int fornecedorId = FornecedorDAO.gravarNaConexao(c, d.emitente);
                String cnpj = d.emitente.cpfCnpj == null ? "" : d.emitente.cpfCnpj.replaceAll("\\D", "");
                int id;
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO despesa (origem, arquivo, modelo, chave, numero, serie, emissao, fornecedor_id, "
                        + "cpf_cnpj_emitente, nome_emitente, destinatario_doc, destinatario_nome, valor_total, desconto, forma, categoria, pago, estoque, "
                        + "observacao, usuario, tipo_texto) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    ps.setString(i++, d.origem);
                    ps.setString(i++, corta(d.arquivo, 150));
                    ps.setString(i++, corta(d.modelo, 2));
                    ps.setString(i++, d.chave.isEmpty() ? null : d.chave);
                    ps.setInt(i++, d.numero);
                    ps.setInt(i++, d.serie);
                    ps.setTimestamp(i++, d.emissao == null ? null : new java.sql.Timestamp(d.emissao.getTime()));
                    ps.setInt(i++, fornecedorId);
                    ps.setString(i++, cnpj.isEmpty() ? null : cnpj);
                    ps.setString(i++, corta(d.emitente.nome, 120).toUpperCase());
                    ps.setString(i++, d.destinatarioDoc.isEmpty() ? null : corta(d.destinatarioDoc.replaceAll("\\D", ""), 14));
                    ps.setString(i++, corta(d.destinatarioNome, 120));
                    ps.setBigDecimal(i++, total);
                    ps.setBigDecimal(i++, d.desconto == null ? BigDecimal.ZERO : d.desconto.setScale(2, RoundingMode.HALF_UP));
                    ps.setString(i++, o.pago ? o.forma : (d.formaPagamento.isEmpty() ? "BOLETO" : d.formaPagamento));
                    ps.setString(i++, corta(o.categoria, 60));
                    ps.setBoolean(i++, o.pago);
                    ps.setBoolean(i++, o.controlarSaldo);
                    ps.setString(i++, corta(o.observacao, 255));
                    ps.setString(i++, corta(usuario, 40));
                    ps.setString(i, corta(d.tipoTexto, 30));
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        k.next();
                        id = k.getInt(1);
                    }
                }
                String docMov = corta(docTxt + " " + d.emitente.nome, 80);
                java.util.Map<String, Integer> criadosNoDoc = new java.util.HashMap<>();
                for (DocumentoCompra.Item it : d.itens) {
                    if (!it.lancar) continue;
                    BigDecimal q = it.quantidade == null || it.quantidade.signum() <= 0 ? BigDecimal.ONE : it.quantidade;
                    BigDecimal custoUnit = it.valorTotal.divide(q, 4, RoundingMode.HALF_UP);
                    if (it.bemId == 0 && o.cadastrarBens) {
                        // o mesmo item duas vezes no documento: cadastra uma vez so
                        String k = it.codigo + "|" + it.descricao.toUpperCase();
                        Integer ja = criadosNoDoc.get(k);
                        it.bemId = ja != null ? ja : BemConsumoDAO.criar(c, it, o.categoria);
                        criadosNoDoc.put(k, it.bemId);
                        it.vinculo = "NOVO";
                    }
                    if (it.bemId > 0) BemConsumoDAO.vincular(c, cnpj, it.codigo, it.bemId);
                    BigDecimal qtdEstoque = BigDecimal.ZERO;
                    if (it.bemId > 0) {
                        // sempre grava ultimo custo / fornecedor; o saldo so se "controlar saldo"
                        BemConsumoDAO.atualizarSaldo(c, it.bemId, o.controlarSaldo ? q : BigDecimal.ZERO, custoUnit, d.emitente.nome, d.emissao);
                        if (o.controlarSaldo) {
                            BemConsumoDAO.mov(c, it.bemId, BemConsumoDAO.COMPRA, q, custoUnit, docMov, id, "despesa " + id, usuario);
                            qtdEstoque = q;
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO despesa_item (despesa_id, bem_id, codigo, ean, descricao, ncm, unidade, "
                            + "quantidade, valor_unitario, valor_total, qtd_estoque) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
                        int i = 1;
                        ps.setInt(i++, id);
                        if (it.bemId > 0) ps.setInt(i++, it.bemId); else ps.setNull(i++, java.sql.Types.INTEGER);
                        ps.setString(i++, corta(it.codigo, 60));
                        ps.setString(i++, it.temEan() ? it.ean : null);
                        ps.setString(i++, corta(it.descricao, 150));
                        ps.setString(i++, it.ncm.matches("\\d{8}") ? it.ncm : null);
                        ps.setString(i++, corta(it.unidade.isEmpty() ? "UN" : it.unidade, 6));
                        ps.setBigDecimal(i++, q);
                        ps.setBigDecimal(i++, it.valorUnitario == null ? custoUnit : it.valorUnitario);
                        ps.setBigDecimal(i++, it.valorTotal.setScale(2, RoundingMode.HALF_UP));
                        ps.setBigDecimal(i, qtdEstoque);
                        ps.executeUpdate();
                    }
                }
                // ---------- financeiro
                Titulo m = new Titulo();
                m.tipo = Titulo.PAGAR;
                m.pessoa = corta(d.emitente.nome, 120).toUpperCase();
                m.cpfCnpj = cnpj;
                m.documento = corta(docTxt, 30);
                m.descricao = corta("Compra uso e consumo - " + docTxt, 200);
                m.categoria = o.categoria;
                m.emissao = d.emissao;
                m.forma = o.pago ? o.forma : (d.formaPagamento.isEmpty() ? "BOLETO" : d.formaPagamento);
                m.origem = Titulo.DESPESA;
                m.origemId = id;
                m.observacao = d.chave.isEmpty() ? (o.observacao == null ? "" : o.observacao) : "Chave " + d.chave;
                if (o.pago) {
                    List<Parcelamento.Parcela> p = new ArrayList<>();
                    p.add(new Parcelamento.Parcela(1, Titulo.zerar(o.dataPagamento), total));
                    List<Integer> ids = FinanceiroDAO.inserirTitulos(c, m, p, usuario);
                    FinanceiroDAO.baixarNaConexao(c, ids.get(0), o.dataPagamento, total, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, total,
                            o.forma, "pago na compra (" + docTxt + ")", usuario, o.contaId);
                } else {
                    FinanceiroDAO.inserirTitulos(c, m, o.parcelas, usuario);
                }
                c.commit();
                return id;
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Cancela: tira do saldo dos bens o que entrou, estorna o pagamento e cancela as contas. Os bens cadastrados ficam. */
    public void cancelar(int id, String motivo, String usuario) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                String doc;
                try (PreparedStatement ps = c.prepareStatement("SELECT status, modelo, numero, nome_emitente FROM despesa WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new Exception("Despesa não encontrada.");
                        if (!"LANCADA".equals(rs.getString(1))) throw new Exception("A despesa já está " + rs.getString(1) + ".");
                        doc = corta("Cancel. despesa " + id + " " + nv(rs.getString(4)), 80);
                    }
                }
                List<Object[]> bens = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT bem_id, qtd_estoque FROM despesa_item WHERE despesa_id = ? AND qtd_estoque > 0 AND bem_id IS NOT NULL")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) bens.add(new Object[]{rs.getInt(1), rs.getBigDecimal(2)});
                    }
                }
                for (Object[] o : bens) {
                    BigDecimal q = ((BigDecimal) o[1]).negate();
                    BemConsumoDAO.atualizarSaldo(c, (Integer) o[0], q, null, null, null);
                    BemConsumoDAO.mov(c, (Integer) o[0], BemConsumoDAO.ESTORNO, q, null, doc, id, motivo, usuario);
                }
                FinanceiroDAO.cancelarOrigem(c, Titulo.DESPESA, id, "despesa cancelada: " + motivo, usuario);
                try (PreparedStatement ps = c.prepareStatement("UPDATE despesa SET status = 'CANCELADA', cancelado_em = NOW(), cancelado_por = ?, "
                        + "motivo_cancelamento = ? WHERE id = ?")) {
                    ps.setString(1, corta(usuario, 40));
                    ps.setString(2, corta(motivo, 255));
                    ps.setInt(3, id);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Exclui a despesa DE VEZ: se ainda estiver lancada, primeiro desfaz tudo (devolve o saldo dos bens/estoque e
     * estorna os pagamentos, pelo mesmo caminho do cancelamento); depois apaga titulos, pagamentos, historico dos
     * bens ligado a ela, itens e a propria despesa.
     */
    public void excluir(int id, String usuario) throws Exception {
        String status = null;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT status FROM despesa WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) status = rs.getString(1);
            }
        }
        if (status == null) return;                       // ja nao existe
        if ("LANCADA".equals(status)) cancelar(id, "excluída", usuario);
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                String[] sqls = {
                        "DELETE b FROM fin_baixa b JOIN fin_titulo t ON t.id = b.titulo_id WHERE t.origem = ? AND t.origem_id = ?",
                        "DELETE FROM fin_titulo WHERE origem = ? AND origem_id = ?"};
                for (String sql : sqls) {
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setString(1, Titulo.DESPESA);
                        ps.setInt(2, id);
                        ps.executeUpdate();
                    }
                }
                for (String sql : new String[]{"DELETE FROM bem_consumo_mov WHERE despesa_id = ?",
                        "DELETE FROM despesa_item WHERE despesa_id = ?", "DELETE FROM despesa WHERE id = ?"}) {
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setInt(1, id);
                        ps.executeUpdate();
                    } catch (java.sql.SQLException tabelaAusente) {
                        if (sql.startsWith("DELETE FROM despesa WHERE")) throw tabelaAusente;
                    }
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // =====================================================================
    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
