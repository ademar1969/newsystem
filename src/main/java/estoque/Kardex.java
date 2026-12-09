package estoque;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

/**
 * ============================================================================
 *  KARDEX - FICHA DE MOVIMENTACAO DE ESTOQUE (EST)
 * ============================================================================
 *  Toda entrada e saida de estoque fica registrada na tabela estoque_movimento:
 *  data/hora, produto, tipo, quantidade, saldo anterior, saldo posterior,
 *  documento (pedido / nota), fornecedor ou cliente, usuario, administrador que
 *  autorizou e motivo.
 *
 *  OS MOVIMENTOS NAO PODEM SER EXCLUIDOS NEM ALTERADOS:
 *   - o sistema so faz INSERT nesta tabela (nao existe tela de exclusao);
 *   - no MySQL sao criados gatilhos (triggers) que recusam DELETE e UPDATE.
 *  Um lancamento errado se corrige com OUTRO movimento (estorno / ajuste).
 *
 *  Quem grava:
 *   - PDV: item lancado na venda (saida) e item retirado / pre-venda cancelada (retorno);
 *   - Cancelamento de Pedido (retorno);
 *   - Entrada de NF-e (entrada, com fornecedor e numero da nota);
 *   - Orcamento convertido em venda (saida);
 *   - Integracao entre filiais (transferencia enviada / recebida);
 *   - Cadastro de produtos (saldo alterado direto no cadastro);
 *   - Modulo EST: ajuste de entrada, baixa e inventario (exige administrador).
 * ============================================================================
 */
public final class Kardex {

    // Tipos de movimento
    public static final String SALDO_INICIAL = "SALDO_INICIAL";
    public static final String ENTRADA_NF = "ENTRADA_NF";
    public static final String ENTRADA_NF_MANUAL = "ENTRADA_NF_MANUAL";
    public static final String AJUSTE_ENTRADA = "AJUSTE_ENTRADA";
    public static final String AJUSTE_SAIDA = "AJUSTE_SAIDA";
    // Saidas manuais (modulo EST, exigem 2 administradores)
    public static final String SAIDA_AVARIA = "SAIDA_AVARIA";
    public static final String SAIDA_PERDA = "SAIDA_PERDA";
    public static final String SAIDA_VENCIDO = "SAIDA_VENCIDO";
    public static final String SAIDA_USO_INTERNO = "SAIDA_USO_INTERNO";
    public static final String SAIDA_DEVOLUCAO_FORNECEDOR = "SAIDA_DEVOL_FORNEC";
    public static final String SAIDA_OUTROS = "SAIDA_OUTROS";
    public static final String INVENTARIO = "INVENTARIO";
    public static final String VENDA_PDV = "VENDA_PDV";
    public static final String RETORNO_PDV = "RETORNO_PDV";
    public static final String CANCELAMENTO_PEDIDO = "CANCELAMENTO_PEDIDO";
    public static final String VENDA_ORCAMENTO = "VENDA_ORCAMENTO";
    public static final String ESTORNO_ORCAMENTO = "ESTORNO_ORCAMENTO";
    public static final String TRANSFERENCIA_SAIDA = "TRANSF_SAIDA";
    public static final String TRANSFERENCIA_ENTRADA = "TRANSF_ENTRADA";
    public static final String ALTERACAO_CADASTRO = "ALTERACAO_CADASTRO";
    public static final String DEVOLUCAO_CLIENTE = "DEVOLUCAO_CLIENTE";
    // 1.27.0: produto origem (ex.: barril de chopp tira os litros do chopp a granel)
    public static final String FRACIONAMENTO_SAIDA = "FRACION_SAIDA";
    public static final String FRACIONAMENTO_ENTRADA = "FRACION_ENTRADA";
    // 1.34.0: lote da Manufatura liberado da quarentena entra no estoque do produto acabado
    public static final String ENTRADA_PRODUCAO = "ENTRADA_PRODUCAO";
    // 1.34.0: item de nota de entrada (malte, lúpulo...) passado para o estoque de insumos da Manufatura
    public static final String TRANSF_MANUFATURA = "TRANSF_MANUFATURA";

    private static volatile boolean estruturaOk = false;

    private Kardex() { }

    /** Descricao do tipo para as telas / relatorios. */
    public static String descricaoTipo(String tipo) {
        if (tipo == null) return "";
        switch (tipo) {
            case SALDO_INICIAL: return "Saldo inicial";
            case ENTRADA_NF: return "Entrada por nota fiscal";
            case ENTRADA_NF_MANUAL: return "Entrada por nota (manual)";
            case AJUSTE_ENTRADA: return "Ajuste - entrada";
            case AJUSTE_SAIDA: return "Ajuste - baixa";
            case SAIDA_AVARIA: return "Saída - quebra / avaria";
            case SAIDA_PERDA: return "Saída - perda / extravio";
            case SAIDA_VENCIDO: return "Saída - produto vencido";
            case SAIDA_USO_INTERNO: return "Saída - uso interno / consumo";
            case SAIDA_DEVOLUCAO_FORNECEDOR: return "Saída - devolução ao fornecedor";
            case SAIDA_OUTROS: return "Saída - outros";
            case INVENTARIO: return "Ajuste de inventário";
            case VENDA_PDV: return "Venda (PDV)";
            case RETORNO_PDV: return "Retorno (item retirado da venda)";
            case CANCELAMENTO_PEDIDO: return "Cancelamento de pedido";
            case VENDA_ORCAMENTO: return "Venda (orçamento)";
            case ESTORNO_ORCAMENTO: return "Estorno (venda voltou para o orçamento)";
            case TRANSFERENCIA_SAIDA: return "Transferência enviada";
            case TRANSFERENCIA_ENTRADA: return "Transferência recebida";
            case ALTERACAO_CADASTRO: return "Alteração no cadastro";
            case DEVOLUCAO_CLIENTE: return "Devolução de cliente (troca)";
            case FRACIONAMENTO_SAIDA: return "Fracionamento - saída da origem";
            case FRACIONAMENTO_ENTRADA: return "Fracionamento - entrada do produto origem";
            case ENTRADA_PRODUCAO: return "Entrada de produção (lote da Manufatura)";
            case TRANSF_MANUFATURA: return "Transferido para a Manufatura (insumo)";
            default: return tipo;
        }
    }

    // =====================================================================
    // ESTRUTURA
    // =====================================================================
    /**
     * Cria a tabela e os gatilhos que impedem excluir/alterar movimentos.
     * Usa uma conexao PROPRIA (CREATE TABLE faz commit automatico no MySQL e nao pode
     * acontecer no meio da transacao de quem esta gravando o movimento).
     */
    public static synchronized void garantirEstrutura() {
        if (estruturaOk) return;
        try (Connection c = util.Conexao.getConexao(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS estoque_movimento ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + " data_hora DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " controle INT NOT NULL,"
                    + " codigo_produto VARCHAR(30) NULL, ean VARCHAR(20) NULL, descricao VARCHAR(255) NULL,"
                    + " tipo VARCHAR(25) NOT NULL,"
                    + " quantidade DECIMAL(15,3) NOT NULL,"          // + entrada / - saida
                    + " saldo_anterior DECIMAL(15,3) NULL, saldo_posterior DECIMAL(15,3) NULL,"
                    + " documento VARCHAR(80) NULL,"                  // pedido, nota, inventario...
                    + " fornecedor_cliente VARCHAR(150) NULL,"
                    + " usuario VARCHAR(60) NULL, autorizado_por VARCHAR(60) NULL,"
                    + " motivo VARCHAR(500) NULL, origem VARCHAR(40) NULL, ip_terminal VARCHAR(45) NULL,"
                    + " KEY idx_mov_produto (controle, data_hora), KEY idx_mov_data (data_hora),"
                    + " KEY idx_mov_tipo (tipo))");
            criarGatilho(st, "trg_estoque_mov_sem_delete", "BEFORE DELETE",
                    "Movimentos de estoque nao podem ser excluidos (Kardex). Lance um ajuste.");
            criarGatilho(st, "trg_estoque_mov_sem_update", "BEFORE UPDATE",
                    "Movimentos de estoque nao podem ser alterados (Kardex). Lance um ajuste.");
            estruturaOk = true;
        } catch (Exception e) {
            System.err.println("[Kardex] Estrutura nao criada: " + e.getMessage());
        }
    }

    private static void criarGatilho(Statement st, String nome, String quando, String msg) {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TRIGGERS "
                + "WHERE TRIGGER_SCHEMA = DATABASE() AND TRIGGER_NAME = '" + nome + "'")) {
            if (rs.next() && rs.getInt(1) > 0) return;
        } catch (Exception e) {
            return;
        }
        try {
            st.execute("CREATE TRIGGER " + nome + " " + quando + " ON estoque_movimento FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '" + msg + "'");
        } catch (Exception e) {
            // sem permissao para criar trigger: o sistema continua sem tela de exclusao
            System.err.println("[Kardex] Gatilho " + nome + " nao criado (permissao do MySQL?): " + e.getMessage());
        }
    }

    // =====================================================================
    // REGISTRO (chamar DEPOIS do UPDATE do estoque, na MESMA conexao)
    // =====================================================================
    /** Dados opcionais do movimento. */
    public static class Info {
        public String documento, fornecedorCliente, usuario, autorizadoPor, motivo, origem, ip;

        public Info doc(String v) { documento = v; return this; }
        public Info pessoa(String v) { fornecedorCliente = v; return this; }
        public Info usuario(String v) { usuario = v; return this; }
        public Info autorizado(String v) { autorizadoPor = v; return this; }
        public Info motivo(String v) { motivo = v; return this; }
        public Info origem(String v) { origem = v; return this; }
    }

    public static Info info() { return new Info(); }

    /**
     * Registra o movimento de um produto (pelo controle) que JA teve o estoque atualizado
     * nesta conexao. O saldo posterior e lido do cadastro; o anterior = posterior - quantidade.
     * Nunca lanca erro (o movimento de estoque da venda nao pode parar por causa do Kardex).
     */
    public static void registrar(Connection c, int controle, double quantidade, String tipo, Info info) {
        if (quantidade == 0 && !INVENTARIO.equals(tipo)) return;
        try {
            garantirEstrutura();
            String col = colunaSaldo(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT controle, codigo_produto, ean, descricao, COALESCE(" + col + ",0) FROM produtos WHERE controle = ?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) inserir(c, rs, quantidade, tipo, info);
                }
            }
        } catch (Throwable t) {
            System.err.println("[Kardex] Movimento nao registrado (produto " + controle + ", " + tipo + "): " + t.getMessage());
        }
    }

    /**
     * Igual a registrar(), mas LANCA o erro: usado nos ajustes do modulo EST, onde o
     * ajuste so pode valer se o movimento for gravado (tudo na mesma transacao).
     */
    public static void registrarOuFalhar(Connection c, int controle, double quantidade, String tipo, Info info)
            throws SQLException {
        if (!estruturaOk) garantirEstrutura();
        if (!estruturaOk) throw new SQLException("Tabela estoque_movimento indisponivel.");
        String col = colunaSaldo(c);
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT controle, codigo_produto, ean, descricao, COALESCE(" + col + ",0) FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Produto " + controle + " nao encontrado.");
                inserir(c, rs, quantidade, tipo, info);
            }
        }
    }

    /**
     * Mesmo registro, para quem atualiza o estoque por "codigo_produto = ? OR controle = ?" (PDV).
     * Registra para cada produto que o UPDATE alcancou.
     */
    public static void registrarPorCodigo(Connection c, long codigo, double quantidade, String tipo, Info info) {
        if (quantidade == 0) return;
        try {
            garantirEstrutura();
            String col = colunaSaldo(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT controle, codigo_produto, ean, descricao, COALESCE(" + col + ",0) FROM produtos "
                            + "WHERE codigo_produto = ? OR controle = ?")) {
                ps.setLong(1, codigo);
                ps.setLong(2, codigo);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) inserir(c, rs, quantidade, tipo, info);
                }
            }
        } catch (Throwable t) {
            System.err.println("[Kardex] Movimento nao registrado (codigo " + codigo + ", " + tipo + "): " + t.getMessage());
        }
    }

    /** Versao que abre a propria conexao (para quem atualizou o estoque com autocommit). */
    public static void registrarPorCodigo(long codigo, double quantidade, String tipo, Info info) {
        try (Connection c = util.Conexao.getConexao()) {
            registrarPorCodigo(c, codigo, quantidade, tipo, info);
        } catch (Throwable t) {
            System.err.println("[Kardex] Movimento nao registrado: " + t.getMessage());
        }
    }

    /** Saldo atual (coluna principal de estoque) do produto. */
    public static double saldoAtual(Connection c, int controle) throws SQLException {
        String col = colunaSaldo(c);
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(" + col + ",0) FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getDouble(1) : 0;
            }
        }
    }

    private static void inserir(Connection c, ResultSet prod, double quantidade, String tipo, Info info) throws SQLException {
        double posterior = prod.getDouble(5);
        double anterior = arred(posterior - quantidade);
        Info i = info == null ? new Info() : info;
        String usuario = i.usuario != null && !i.usuario.trim().isEmpty() ? i.usuario : usuarioDaSessao();
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO estoque_movimento (data_hora, controle, codigo_produto, ean, descricao, tipo, quantidade, "
                        + "saldo_anterior, saldo_posterior, documento, fornecedor_cliente, usuario, autorizado_por, motivo, "
                        + "origem, ip_terminal) VALUES (NOW(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, prod.getInt(1));
            ps.setString(2, corta(prod.getString(2), 30));
            ps.setString(3, corta(prod.getString(3), 20));
            ps.setString(4, corta(prod.getString(4), 255));
            ps.setString(5, tipo);
            ps.setDouble(6, arred(quantidade));
            ps.setDouble(7, anterior);
            ps.setDouble(8, arred(posterior));
            ps.setString(9, corta(i.documento, 80));
            ps.setString(10, corta(i.fornecedorCliente, 150));
            ps.setString(11, corta(usuario, 60));
            ps.setString(12, corta(i.autorizadoPor, 60));
            ps.setString(13, corta(i.motivo, 500));
            ps.setString(14, corta(i.origem, 40));
            ps.setString(15, corta(i.ip != null ? i.ip : ipLocal(), 45));
            ps.executeUpdate();
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    /** Coluna principal do saldo: saldo_estoque (ou estoque, se for a unica). */
    public static String colunaSaldo(Connection c) throws SQLException {
        java.util.Set<String> cols = TabelasEstoque.colunasEstoque(c);
        return cols.contains("saldo_estoque") ? "saldo_estoque" : cols.iterator().next();
    }

    static String usuarioDaSessao() {
        try {
            String u = visao.SessaoUsuario.getInstancia().getUsuario();
            return u == null || u.trim().isEmpty() ? "SISTEMA" : u.trim();
        } catch (Throwable t) {
            return "SISTEMA";
        }
    }

    private static volatile String ip = null;

    static String ipLocal() {
        if (ip == null) {
            try { ip = java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception e) { ip = ""; }
        }
        return ip;
    }

    static double arred(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    static String upper(String s) { return s == null ? "" : s.toUpperCase(Locale.ROOT); }
}
