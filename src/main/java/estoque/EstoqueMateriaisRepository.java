package estoque;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Acesso ao banco do modulo EST - Estoque de Materiais:
 * ficha Kardex, consulta de movimentos e lancamentos de ajuste / inventario.
 */
public class EstoqueMateriaisRepository {

    /** Operacoes manuais do modulo. SAIDA_* = saida de estoque (exige 2 administradores). */
    public enum Operacao {
        ENTRADA("ENTRADA - ajuste de entrada (ex.: achei mais unidades)", Kardex.AJUSTE_ENTRADA),
        ENTRADA_NOTA("ENTRADA - por nota fiscal (manual)", Kardex.ENTRADA_NF_MANUAL),
        SAIDA_AVARIA("SAÍDA - quebra / avaria", Kardex.SAIDA_AVARIA),
        SAIDA_PERDA("SAÍDA - perda / extravio / furto", Kardex.SAIDA_PERDA),
        SAIDA_VENCIDO("SAÍDA - produto vencido / estragado", Kardex.SAIDA_VENCIDO),
        SAIDA_USO_INTERNO("SAÍDA - uso interno / consumo da loja", Kardex.SAIDA_USO_INTERNO),
        SAIDA_DEVOLUCAO("SAÍDA - devolução ao fornecedor", Kardex.SAIDA_DEVOLUCAO_FORNECEDOR),
        SAIDA_OUTROS("SAÍDA - outros motivos", Kardex.SAIDA_OUTROS),
        INVENTARIO("INVENTÁRIO - informar a contagem física", Kardex.INVENTARIO);

        public boolean saida() { return name().startsWith("SAIDA"); }

        public boolean entrada() { return this == ENTRADA || this == ENTRADA_NOTA; }

        public final String descricao;
        public final String tipoKardex;

        Operacao(String descricao, String tipoKardex) {
            this.descricao = descricao;
            this.tipoKardex = tipoKardex;
        }

        @Override public String toString() { return descricao; }
    }

    public static class Produto {
        public int controle;
        public String codigoProduto = "", ean = "", descricao = "", unidade = "";
        public double saldo;
        public boolean controlaUnidades;
        public boolean ativo = true;

        @Override public String toString() {
            return controle + " - " + descricao + (ean.isEmpty() ? "" : "  [" + ean + "]");
        }
    }

    public static class Movimento {
        public long id;
        public Timestamp data;
        public int controle;
        public String descricao = "", tipo = "", documento = "", pessoa = "", usuario = "", autorizado = "", motivo = "", origem = "";
        public double quantidade, saldoAnterior, saldoPosterior;
        /** Saldo de HOJE no cadastro do produto (null = nao consultado). */
        public Double saldoAtualProduto;
        /** Linha informativa (saldo inicial do periodo / divergencia). */
        public boolean informativa;
    }

    public static class Ficha {
        public Produto produto;
        /** Saldo antes do primeiro movimento do periodo. */
        public double saldoInicialPeriodo;
        public final List<Movimento> movimentos = new ArrayList<>();
        public double totalEntradas, totalSaidas;
        /** Saldo do cadastro diferente do ultimo saldo da ficha (alteracao fora do Kardex). */
        public Double divergencia;
    }

    Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        Kardex.garantirEstrutura();
        TabelasEstoque.garantir(c);
        return c;
    }

    // =====================================================================
    // PRODUTOS
    // =====================================================================
    /** Pesquisa por EAN, controle, codigo do produto ou descricao (todas as palavras). */
    public List<Produto> pesquisar(String termo) throws SQLException {
        List<Produto> lista = new ArrayList<>();
        String t = termo == null ? "" : termo.trim();
        try (Connection c = conexao()) {
            String col = Kardex.colunaSaldo(c);
            StringBuilder sql = new StringBuilder("SELECT p.controle, p.codigo_produto, p.ean, p.descricao, p.unidade, COALESCE(p.")
                    .append(col).append(",0) AS saldo, COALESCE(pc.controla_unidades,0) AS cu, ")
                    .append(util.ProdutoAtivo.coluna(c, "p.")).append(" AS ativo FROM produtos p ")
                    .append("LEFT JOIN produto_complemento pc ON pc.controle = p.controle WHERE 1=1");
            List<Object> par = new ArrayList<>();
            if (!t.isEmpty()) {
                if (t.matches("\\d+")) {
                    sql.append(" AND (p.ean = ? OR p.controle = ? OR p.codigo_produto = ? OR p.descricao LIKE ?)");
                    par.add(t);
                    par.add(Long.parseLong(t.length() > 18 ? t.substring(0, 18) : t));
                    par.add(t);
                    par.add("%" + t + "%");
                } else {
                    sql.append(" AND (p.codigo_produto = ?");
                    par.add(t);
                    sql.append(" OR (1=1");
                    for (String palavra : t.split("\\s+")) {
                        sql.append(" AND p.descricao LIKE ?");
                        par.add("%" + palavra + "%");
                    }
                    sql.append("))");
                }
            }
            sql.append(" ORDER BY p.descricao LIMIT 300");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) lista.add(lerProduto(rs));
                }
            }
        }
        return lista;
    }

    public Produto buscar(int controle) throws SQLException {
        try (Connection c = conexao()) {
            return buscar(c, controle, false);
        }
    }

    private Produto buscar(Connection c, int controle, boolean travar) throws SQLException {
        String col = Kardex.colunaSaldo(c);
        try (PreparedStatement ps = c.prepareStatement("SELECT p.controle, p.codigo_produto, p.ean, p.descricao, p.unidade, "
                + "COALESCE(p." + col + ",0) AS saldo, COALESCE(pc.controla_unidades,0) AS cu FROM produtos p "
                + "LEFT JOIN produto_complemento pc ON pc.controle = p.controle WHERE p.controle = ?"
                + (travar ? " FOR UPDATE" : ""))) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? lerProduto(rs) : null;
            }
        }
    }

    private static Produto lerProduto(ResultSet rs) throws SQLException {
        Produto p = new Produto();
        p.controle = rs.getInt("controle");
        p.codigoProduto = nv(rs.getString("codigo_produto"));
        p.ean = nv(rs.getString("ean"));
        p.descricao = nv(rs.getString("descricao"));
        p.unidade = nv(rs.getString("unidade"));
        p.saldo = rs.getDouble("saldo");
        p.controlaUnidades = rs.getInt("cu") == 1;
        p.ativo = util.ProdutoAtivo.ativo(rs);   // 1.27.0 (true quando a consulta nao traz a coluna)
        return p;
    }

    // =====================================================================
    // FICHA KARDEX
    // =====================================================================
    public Ficha ficha(int controle, java.util.Date inicio, java.util.Date fim) throws SQLException {
        Ficha f = new Ficha();
        try (Connection c = conexao()) {
            f.produto = buscar(c, controle, false);
            if (f.produto == null) throw new SQLException("Produto " + controle + " não encontrado.");

            // Saldo antes do periodo: saldo posterior do ultimo movimento anterior ao inicio
            Double antes = null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT saldo_posterior FROM estoque_movimento WHERE controle = ? AND data_hora < ? "
                            + "ORDER BY data_hora DESC, id DESC LIMIT 1")) {
                ps.setInt(1, controle);
                util.DataBanco.definir(ps, 2, new Timestamp(inicio.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) antes = rs.getDouble(1);
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM estoque_movimento WHERE controle = ? AND data_hora >= ? AND data_hora < DATE_ADD(?, INTERVAL 1 DAY) "
                            + "ORDER BY data_hora, id")) {
                ps.setInt(1, controle);
                util.DataBanco.definir(ps, 2, new Timestamp(inicio.getTime()));
                ps.setDate(3, new java.sql.Date(fim.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) f.movimentos.add(lerMovimento(rs));
                }
            }
            if (antes == null) antes = f.movimentos.isEmpty() ? f.produto.saldo : f.movimentos.get(0).saldoAnterior;
            f.saldoInicialPeriodo = antes;
            for (Movimento m : f.movimentos) {
                if (m.quantidade >= 0) f.totalEntradas += m.quantidade; else f.totalSaidas += -m.quantidade;
            }
            // Divergencia: ultimo saldo registrado x saldo do cadastro (so faz sentido se o periodo vai ate hoje)
            Double ultimo = null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT saldo_posterior FROM estoque_movimento WHERE controle = ? ORDER BY data_hora DESC, id DESC LIMIT 1")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) ultimo = rs.getDouble(1);
                }
            }
            if (ultimo != null && Math.abs(ultimo - f.produto.saldo) > 0.0005) {
                f.divergencia = Kardex.arred(f.produto.saldo - ultimo);
            }
        }
        return f;
    }

    /** Movimentos gerais (auditoria): periodo, tipo (vazio = todos) e usuario (vazio = todos). */
    public List<Movimento> movimentos(java.util.Date inicio, java.util.Date fim, String tipo, String usuario,
                                      String produto) throws SQLException {
        List<Movimento> lista = new ArrayList<>();
        try (Connection c = conexao()) {
            String col = Kardex.colunaSaldo(c);
            StringBuilder sql = new StringBuilder("SELECT m.*, (SELECT COALESCE(p." + col + ",0) FROM produtos p "
                    + "WHERE p.controle = m.controle) AS saldo_hoje FROM estoque_movimento m WHERE m.data_hora >= ? "
                    + "AND m.data_hora < DATE_ADD(?, INTERVAL 1 DAY)");
            List<Object> par = new ArrayList<>();
            par.add(new Timestamp(inicio.getTime()).toLocalDateTime());
            par.add(new java.sql.Date(fim.getTime()));
            if (tipo != null && !tipo.isEmpty()) { sql.append(" AND m.tipo = ?"); par.add(tipo); }
            if (usuario != null && !usuario.trim().isEmpty()) {
                sql.append(" AND (m.usuario LIKE ? OR m.autorizado_por LIKE ?)");
                par.add("%" + usuario.trim() + "%");
                par.add("%" + usuario.trim() + "%");
            }
            if (produto != null && !produto.trim().isEmpty()) {
                String p = produto.trim();
                sql.append(" AND (m.ean = ? OR m.codigo_produto = ? OR CAST(m.controle AS CHAR) = ? OR m.descricao LIKE ?)");
                par.add(p); par.add(p); par.add(p); par.add("%" + p + "%");
            }
            sql.append(" ORDER BY m.data_hora DESC, m.id DESC LIMIT 5000");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Movimento m = lerMovimento(rs);
                        double hoje = rs.getDouble("saldo_hoje");
                        m.saldoAtualProduto = rs.wasNull() ? null : hoje;
                        lista.add(m);
                    }
                }
            }
        }
        return lista;
    }

    private static Movimento lerMovimento(ResultSet rs) throws SQLException {
        Movimento m = new Movimento();
        m.id = rs.getLong("id");
        m.data = util.DataBanco.ler(rs, "data_hora");
        m.controle = rs.getInt("controle");
        m.descricao = nv(rs.getString("descricao"));
        m.tipo = nv(rs.getString("tipo"));
        m.quantidade = rs.getDouble("quantidade");
        m.saldoAnterior = rs.getDouble("saldo_anterior");
        m.saldoPosterior = rs.getDouble("saldo_posterior");
        m.documento = nv(rs.getString("documento"));
        m.pessoa = nv(rs.getString("fornecedor_cliente"));
        m.usuario = nv(rs.getString("usuario"));
        m.autorizado = nv(rs.getString("autorizado_por"));
        m.motivo = nv(rs.getString("motivo"));
        m.origem = nv(rs.getString("origem"));
        return m;
    }

    // =====================================================================
    // LANCAMENTO MANUAL (ajuste / inventario)
    // =====================================================================
    /**
     * Lanca o movimento numa unica transacao: trava o produto, calcula a diferenca, atualiza
     * as colunas de estoque e grava o Kardex. Se o Kardex falhar, nada e gravado.
     *
     * @param valor quantidade da entrada/baixa, ou a CONTAGEM FISICA no inventario
     * @return o movimento gravado (quantidade com sinal; 0 = inventario sem diferenca)
     */
    public double lancar(int controle, Operacao op, double valor, String motivo, String documento, String fornecedor,
                         String usuario, String autorizadoPor, double saldoEsperado) throws Exception {
        return lancar(controle, op, valor, motivo, documento, fornecedor, usuario, autorizadoPor, saldoEsperado, "EST - Estoque de Materiais");
    }

    /** 1.25.0: mesmo lancamento, com a origem gravada no Kardex (ex.: "App de Vendas"). */
    public double lancar(int controle, Operacao op, double valor, String motivo, String documento, String fornecedor,
                         String usuario, String autorizadoPor, double saldoEsperado, String origem) throws Exception {
        if (motivo == null || motivo.trim().length() < 5) throw new Exception("Informe o motivo (mínimo 5 caracteres).");
        if (valor < 0) throw new Exception("A quantidade não pode ser negativa.");
        if (op != Operacao.INVENTARIO && valor <= 0) throw new Exception("Informe a quantidade.");
        if ((op == Operacao.ENTRADA_NOTA || op == Operacao.SAIDA_DEVOLUCAO) && (fornecedor == null || fornecedor.trim().isEmpty()))
            throw new Exception("Informe o fornecedor.");
        if (op == Operacao.ENTRADA_NOTA && (documento == null || documento.trim().isEmpty()))
            throw new Exception("Informe o número da nota fiscal.");

        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Produto p = buscar(c, controle, true); // trava a linha do produto
                if (p == null) throw new Exception("Produto " + controle + " não encontrado.");
                if (p.controlaUnidades) {
                    throw new Exception("Este produto é controlado por unidade (chopeira / equipamento).\n"
                            + "O saldo dele vem das unidades: ajuste em Estoque > Produtos Controlados.");
                }
                if (Math.abs(p.saldo - saldoEsperado) > 0.0005) {
                    throw new Exception("O saldo do produto mudou enquanto a tela estava aberta (era "
                            + fmt(saldoEsperado) + ", agora " + fmt(p.saldo) + ": houve venda ou entrada).\n"
                            + "Nada foi gravado. Confira e lance de novo.");
                }
                double delta = calcularDelta(op, valor, p.saldo);
                // Saida (ou inventario que baixa estoque) exige DOIS administradores diferentes
                if (delta < 0) {
                    String[] adm = autorizadoPor == null ? new String[0] : autorizadoPor.split("\\s*/\\s*");
                    if (adm.length < 2 || adm[0].trim().isEmpty() || adm[1].trim().isEmpty()
                            || adm[0].trim().equalsIgnoreCase(adm[1].trim())) {
                        throw new Exception("Saída de estoque exige a senha de DOIS administradores diferentes.");
                    }
                }
                if (delta != 0) {
                    Set<String> cols = TabelasEstoque.colunasEstoque(c);
                    StringBuilder set = new StringBuilder();
                    for (String col : cols) {
                        if (set.length() > 0) set.append(", ");
                        set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
                    }
                    try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
                        int i = 1;
                        for (int k = 0; k < cols.size(); k++) ps.setDouble(i++, delta);
                        ps.setInt(i, controle);
                        ps.executeUpdate();
                    }
                }
                String doc = documento == null || documento.trim().isEmpty()
                        ? (op == Operacao.INVENTARIO ? "INVENTÁRIO - contagem " + fmt(valor) + " (sistema " + fmt(p.saldo) + ")" : null)
                        : documento.trim() + (op == Operacao.INVENTARIO ? " - contagem " + fmt(valor) : "");
                Kardex.registrarOuFalhar(c, controle, delta, op.tipoKardex, Kardex.info()
                        .doc(doc).pessoa(fornecedor).usuario(usuario).autorizado(autorizadoPor)
                        .motivo(motivo.trim()).origem(origem));
                c.commit();
                return delta;
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
    }

    /**
     * 1.33.0: cria o que o lancamento precisa (Kardex e colunas de estoque). Chamar ANTES de abrir a
     * transacao: CREATE/ALTER TABLE no MySQL fazem commit implicito.
     */
    public static void prepararEstrutura(Connection c) throws SQLException {
        Kardex.garantirEstrutura();
        TabelasEstoque.garantir(c);
    }

    /**
     * 1.33.0: INVENTARIO feito no Painel de Gestao (nuvem) e aplicado pelo Agente de Integracao, DENTRO da
     * transacao de quem chama (que faz commit/rollback). Mesma regra do lancamento manual de inventario:
     * delta = contagem - saldo, em todas as colunas de estoque, com ficha Kardex tipo INVENTARIO.
     * A autorizacao e a do administrador do Painel que finalizou (gravada em "autorizado por"),
     * por isso nao pede a senha de dois administradores daqui.
     *
     * @return {saldo antes, saldo depois}, ou null se o produto e controlado por unidade (chopeira /
     *         equipamento: o saldo vem das unidades e nao e ajustado por inventario).
     */
    public double[] inventarioNuvem(Connection c, int controle, double contagem, String documento, String usuario,
                                    String autorizadoPor) throws Exception {
        if (contagem < 0) throw new Exception("Contagem negativa.");
        Produto p = buscar(c, controle, true); // trava a linha do produto
        if (p == null) throw new Exception("Produto " + controle + " não encontrado.");
        if (p.controlaUnidades) return null;
        double delta = calcularDelta(Operacao.INVENTARIO, contagem, p.saldo);
        if (delta != 0) {
            Set<String> cols = TabelasEstoque.colunasEstoque(c);
            StringBuilder set = new StringBuilder();
            for (String col : cols) {
                if (set.length() > 0) set.append(", ");
                set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
                int i = 1;
                for (int k = 0; k < cols.size(); k++) ps.setDouble(i++, delta);
                ps.setInt(i, controle);
                ps.executeUpdate();
            }
        }
        Kardex.registrarOuFalhar(c, controle, delta, Kardex.INVENTARIO, Kardex.info()
                .doc(documento + " - contagem " + fmt(contagem) + " (sistema " + fmt(p.saldo) + ")")
                .usuario(usuario).autorizado(autorizadoPor).motivo("Inventário feito no Painel de Gestão")
                .origem("Painel de Gestão (nuvem)"));
        return new double[]{p.saldo, Kardex.arred(p.saldo + delta)};
    }

    /**
     * 1.34.0: entrada do produto acabado de um lote da Manufatura (liberado da quarentena), DENTRO da
     * transacao de quem chama. Soma a quantidade em todas as colunas de estoque e grava a ficha Kardex
     * ENTRADA_PRODUCAO. Recusa produto controlado por unidade (chopeira / equipamento).
     *
     * @return {saldo antes, saldo depois}
     */
    public double[] entradaProducao(Connection c, int controle, double quantidade, String documento, String usuario,
                                    String autorizadoPor, String motivo) throws Exception {
        if (quantidade <= 0) throw new Exception("Quantidade da produção deve ser maior que zero.");
        Produto p = buscar(c, controle, true); // trava a linha do produto
        if (p == null) throw new Exception("Produto " + controle + " não encontrado no cadastro.");
        if (p.controlaUnidades) throw new Exception("O produto " + p.descricao
                + " é controlado por unidade (equipamento) e não recebe entrada de produção.");
        double delta = Kardex.arred(quantidade);
        Set<String> cols = TabelasEstoque.colunasEstoque(c);
        StringBuilder set = new StringBuilder();
        for (String col : cols) {
            if (set.length() > 0) set.append(", ");
            set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
            int i = 1;
            for (int k = 0; k < cols.size(); k++) ps.setDouble(i++, delta);
            ps.setInt(i, controle);
            ps.executeUpdate();
        }
        Kardex.registrarOuFalhar(c, controle, delta, Kardex.ENTRADA_PRODUCAO, Kardex.info()
                .doc(documento).usuario(usuario).autorizado(autorizadoPor).motivo(motivo).origem("Manufatura"));
        return new double[]{p.saldo, Kardex.arred(p.saldo + delta)};
    }

    /**
     * 1.34.0: baixa do produto de venda cujo item de nota de entrada foi passado para o estoque de insumos da
     * Manufatura (evita contar o mesmo malte duas vezes), DENTRO da transacao de quem chama.
     * Produto controlado por unidade nao e baixado (retorna null).
     *
     * @return {saldo antes, saldo depois}
     */
    public double[] saidaParaManufatura(Connection c, int controle, double quantidade, String documento, String usuario,
                                        String autorizadoPor, String motivo) throws Exception {
        if (quantidade <= 0) return null;
        Produto p = buscar(c, controle, true);
        if (p == null || p.controlaUnidades) return null;
        double delta = -Kardex.arred(quantidade);
        Set<String> cols = TabelasEstoque.colunasEstoque(c);
        StringBuilder set = new StringBuilder();
        for (String col : cols) {
            if (set.length() > 0) set.append(", ");
            set.append(col).append(" = COALESCE(").append(col).append(",0) + ?");
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
            int i = 1;
            for (int k = 0; k < cols.size(); k++) ps.setDouble(i++, delta);
            ps.setInt(i, controle);
            ps.executeUpdate();
        }
        Kardex.registrarOuFalhar(c, controle, delta, Kardex.TRANSF_MANUFATURA, Kardex.info()
                .doc(documento).usuario(usuario).autorizado(autorizadoPor).motivo(motivo).origem("Manufatura"));
        return new double[]{p.saldo, Kardex.arred(p.saldo + delta)};
    }

    /** Quantidade com sinal: + entrada, - saida; inventario = contagem - saldo. */
    public static double calcularDelta(Operacao op, double valor, double saldo) {
        if (op == Operacao.INVENTARIO) return Kardex.arred(valor - saldo);
        return op.saida() ? -valor : valor;
    }

    static String fmt(double v) {
        double r = Kardex.arred(v);
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r).replace('.', ',');
    }

    static String nv(String s) { return s == null ? "" : s; }
}
