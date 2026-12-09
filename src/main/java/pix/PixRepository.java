package pix;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/** Acesso as tabelas pix_conta e pix_cobranca. */
public class PixRepository {

    /** Linha da pix_cobranca (consulta / conciliacao). */
    public static class CobrancaRegistro {
        public long id;
        public String txid;
        public int contaId;
        public BigDecimal valor;
        public String status;
        public String emv;
        public int idCliente;
        public String nomeCliente;
        public String ipTerminal;
        public String usuario;
        public Timestamp criadaEm;
        public Timestamp expiraEm;
        public Timestamp pagaEm;
        public String e2eid;
        public BigDecimal valorPago;
        public String pagador;
        public Long idVenda;
        public String baixaUsuario;
        public String obs;
    }

    public static Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("Sem conexão com o banco de dados.");
        PixTabelas.garantir(c);
        return c;
    }

    // =====================================================================
    // CONTAS
    // =====================================================================

    public List<PixConta> listarContas(boolean somenteAtivas) throws Exception {
        List<PixConta> lista = new ArrayList<>();
        String sql = "SELECT * FROM pix_conta" + (somenteAtivas ? " WHERE ativo = 1" : "")
                + " ORDER BY padrao DESC, descricao";
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql); ResultSet rs = st.executeQuery()) {
            while (rs.next()) lista.add(ler(rs));
        }
        return lista;
    }

    /** Conta padrao ativa (ou a primeira ativa). null se nao houver nenhuma. */
    public PixConta contaPadrao() throws Exception {
        List<PixConta> ativas = listarContas(true);
        return ativas.isEmpty() ? null : ativas.get(0);
    }

    public PixConta buscarConta(int id) throws Exception {
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement("SELECT * FROM pix_conta WHERE id = ?")) {
            st.setInt(1, id);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    public int salvarConta(PixConta p, String usuario) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (p.padrao) {
                    try (PreparedStatement st = c.prepareStatement("UPDATE pix_conta SET padrao = 0 WHERE id <> ?")) {
                        st.setInt(1, p.id);
                        st.executeUpdate();
                    }
                }
                String campos = "descricao=?, banco_codigo=?, banco_nome=?, agencia=?, conta=?, conta_digito=?, tipo_chave=?,"
                        + " chave=?, nome_recebedor=?, cidade_recebedor=?, ambiente=?, modo=?, client_id=?, client_secret=?,"
                        + " certificado_caminho=?, certificado_senha=?, url_api=?, url_token=?, expiracao_seg=?,"
                        + " intervalo_consulta_seg=?, permite_baixa_manual=?, padrao=?, ativo=?, atualizado_em=NOW(), atualizado_por=?";
                String sql = p.id > 0 ? "UPDATE pix_conta SET " + campos + " WHERE id = ?"
                        : "INSERT INTO pix_conta SET " + campos;
                try (PreparedStatement st = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    st.setString(i++, p.descricao);
                    st.setString(i++, p.bancoCodigo);
                    st.setString(i++, p.bancoNome);
                    st.setString(i++, p.agencia);
                    st.setString(i++, p.conta);
                    st.setString(i++, p.contaDigito);
                    st.setString(i++, p.tipoChave);
                    st.setString(i++, p.chaveNormalizada());
                    st.setString(i++, PixBrCode.limpar(p.nomeRecebedor, 25));
                    st.setString(i++, PixBrCode.limpar(p.cidadeRecebedor, 15));
                    st.setString(i++, p.ambiente);
                    st.setString(i++, p.modo);
                    st.setString(i++, p.clientId);
                    st.setString(i++, p.clientSecret);
                    st.setString(i++, p.certificadoCaminho);
                    st.setString(i++, p.certificadoSenha);
                    st.setString(i++, p.urlApi);
                    st.setString(i++, p.urlToken);
                    st.setInt(i++, p.expiracaoSeg);
                    st.setInt(i++, p.intervaloConsultaSeg);
                    st.setBoolean(i++, p.permiteBaixaManual);
                    st.setBoolean(i++, p.padrao);
                    st.setBoolean(i++, p.ativo);
                    st.setString(i++, usuario);
                    if (p.id > 0) st.setInt(i, p.id);
                    st.executeUpdate();
                    if (p.id <= 0) {
                        try (ResultSet k = st.getGeneratedKeys()) {
                            if (k.next()) p.id = k.getInt(1);
                        }
                    }
                }
                // Primeira conta cadastrada vira a padrao
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM pix_conta WHERE padrao = 1 AND ativo = 1")) {
                    if (rs.next() && rs.getInt(1) == 0 && p.ativo) {
                        try (PreparedStatement up = c.prepareStatement("UPDATE pix_conta SET padrao = 1 WHERE id = ?")) {
                            up.setInt(1, p.id);
                            up.executeUpdate();
                            p.padrao = true;
                        }
                    }
                }
                c.commit();
                return p.id;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Exclui a conta; se ja tiver cobrancas, apenas desativa (para manter o historico). */
    public boolean excluirOuDesativar(int id) throws Exception {
        try (Connection c = conexao()) {
            boolean temCobranca;
            try (PreparedStatement st = c.prepareStatement("SELECT 1 FROM pix_cobranca WHERE conta_id = ? LIMIT 1")) {
                st.setInt(1, id);
                try (ResultSet rs = st.executeQuery()) { temCobranca = rs.next(); }
            }
            String sql = temCobranca ? "UPDATE pix_conta SET ativo = 0, padrao = 0 WHERE id = ?" : "DELETE FROM pix_conta WHERE id = ?";
            try (PreparedStatement st = c.prepareStatement(sql)) {
                st.setInt(1, id);
                st.executeUpdate();
            }
            return !temCobranca;
        }
    }

    private static PixConta ler(ResultSet rs) throws Exception {
        PixConta p = new PixConta();
        p.id = rs.getInt("id");
        p.descricao = nz(rs.getString("descricao"));
        p.bancoCodigo = nz(rs.getString("banco_codigo"));
        p.bancoNome = nz(rs.getString("banco_nome"));
        p.agencia = nz(rs.getString("agencia"));
        p.conta = nz(rs.getString("conta"));
        p.contaDigito = nz(rs.getString("conta_digito"));
        p.tipoChave = nz(rs.getString("tipo_chave"));
        p.chave = nz(rs.getString("chave"));
        p.nomeRecebedor = nz(rs.getString("nome_recebedor"));
        p.cidadeRecebedor = nz(rs.getString("cidade_recebedor"));
        p.ambiente = nz(rs.getString("ambiente"));
        p.modo = nz(rs.getString("modo"));
        p.clientId = nz(rs.getString("client_id"));
        p.clientSecret = nz(rs.getString("client_secret"));
        p.certificadoCaminho = nz(rs.getString("certificado_caminho"));
        p.certificadoSenha = nz(rs.getString("certificado_senha"));
        p.urlApi = nz(rs.getString("url_api"));
        p.urlToken = nz(rs.getString("url_token"));
        p.expiracaoSeg = rs.getInt("expiracao_seg");
        p.intervaloConsultaSeg = rs.getInt("intervalo_consulta_seg");
        p.permiteBaixaManual = rs.getBoolean("permite_baixa_manual");
        p.padrao = rs.getBoolean("padrao");
        p.ativo = rs.getBoolean("ativo");
        return p;
    }

    // =====================================================================
    // COBRANCAS
    // =====================================================================

    public long registrarCobranca(PixConta conta, String txid, BigDecimal valor, String emv, String location, String status,
                                  int idCliente, String nomeCliente, String cpfCnpj, String ip, String usuario,
                                  String resposta) throws Exception {
        String sql = "INSERT INTO pix_cobranca (txid, conta_id, valor, status, emv, location, id_cliente, nome_cliente,"
                + " cpf_cnpj, ip_terminal, usuario, criada_em, expira_em, ultima_resposta)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,NOW(), DATE_ADD(NOW(), INTERVAL ? SECOND), ?)";
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            st.setString(1, txid);
            st.setInt(2, conta.id);
            st.setBigDecimal(3, valor);
            st.setString(4, status);
            st.setString(5, emv);
            st.setString(6, location);
            st.setInt(7, idCliente);
            st.setString(8, corta(nomeCliente, 100));
            st.setString(9, corta(cpfCnpj, 20));
            st.setString(10, corta(ip, 40));
            st.setString(11, corta(usuario, 30));
            st.setInt(12, Math.max(60, conta.expiracaoSeg));
            st.setString(13, resposta);
            st.executeUpdate();
            try (ResultSet k = st.getGeneratedKeys()) {
                return k.next() ? k.getLong(1) : 0;
            }
        }
    }

    /** Baixa do PIX recebido (automatica pelo retorno do banco). So baixa se ainda nao estiver paga. */
    public boolean baixarPago(String txid, String e2eid, BigDecimal valorPago, String pagador, String usuario,
                              String resposta) throws Exception {
        String sql = "UPDATE pix_cobranca SET status='PAGA', paga_em=NOW(), e2eid=?, valor_pago=?, pagador=?,"
                + " baixa_usuario=?, ultima_resposta=? WHERE txid=? AND status NOT IN ('PAGA','BAIXA_MANUAL')";
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql)) {
            st.setString(1, corta(e2eid, 40));
            st.setBigDecimal(2, valorPago);
            st.setString(3, corta(pagador, 120));
            st.setString(4, corta(usuario, 30));
            st.setString(5, resposta);
            st.setString(6, txid);
            return st.executeUpdate() > 0;
        }
    }

    /** Baixa manual (operador confirmou no app do banco). */
    public boolean baixarManual(String txid, String usuario, String obs) throws Exception {
        String sql = "UPDATE pix_cobranca SET status='BAIXA_MANUAL', paga_em=NOW(), valor_pago=valor, baixa_usuario=?, obs=?"
                + " WHERE txid=? AND status NOT IN ('PAGA','BAIXA_MANUAL')";
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql)) {
            st.setString(1, corta(usuario, 30));
            st.setString(2, corta(obs, 255));
            st.setString(3, txid);
            return st.executeUpdate() > 0;
        }
    }

    public void atualizarStatus(String txid, String status, String obs, String resposta) throws Exception {
        String sql = "UPDATE pix_cobranca SET status=?, obs=COALESCE(?, obs), ultima_resposta=COALESCE(?, ultima_resposta)"
                + " WHERE txid=? AND status NOT IN ('PAGA','BAIXA_MANUAL')";
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql)) {
            st.setString(1, status);
            st.setString(2, obs == null ? null : corta(obs, 255));
            st.setString(3, resposta);
            st.setString(4, txid);
            st.executeUpdate();
        }
    }

    /** Grava uma observacao na cobranca (sem mudar o status). */
    public void anotar(String txid, String obs) {
        if (txid == null || txid.isEmpty()) return;
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(
                "UPDATE pix_cobranca SET obs = ? WHERE txid = ?")) {
            st.setString(1, corta(obs, 255));
            st.setString(2, txid);
            st.executeUpdate();
        } catch (Exception e) {
            System.err.println("[PIX] Não foi possível anotar o txid " + txid + ": " + e);
        }
    }

    /** Liga a cobranca paga a venda gravada pelo PDV (tabela vendas). */
    public void vincularVenda(String txid, long idVenda) {
        if (txid == null || txid.isEmpty() || idVenda <= 0) return;
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(
                "UPDATE pix_cobranca SET id_venda = ? WHERE txid = ?")) {
            st.setLong(1, idVenda);
            st.setString(2, txid);
            st.executeUpdate();
        } catch (Exception e) {
            System.err.println("[PIX] Não foi possível vincular o txid " + txid + " à venda " + idVenda + ": " + e);
        }
    }

    public void vincularPedido(String txid, int idPedido) {
        if (txid == null || txid.isEmpty() || idPedido <= 0) return;
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(
                "UPDATE pix_cobranca SET id_pedido = ? WHERE txid = ?")) {
            st.setInt(1, idPedido);
            st.setString(2, txid);
            st.executeUpdate();
        } catch (Exception e) {
            System.err.println("[PIX] Não foi possível vincular o txid " + txid + " ao pedido " + idPedido + ": " + e);
        }
    }

    public CobrancaRegistro buscarCobranca(String txid) throws Exception {
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement("SELECT * FROM pix_cobranca WHERE txid = ?")) {
            st.setString(1, txid);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? lerCobranca(rs) : null;
            }
        }
    }

    /** Cobrancas do periodo (para a aba de consulta / conciliacao). status null = todos. */
    public List<CobrancaRegistro> listarCobrancas(java.util.Date de, java.util.Date ate, String status) throws Exception {
        String sql = "SELECT * FROM pix_cobranca WHERE criada_em >= ? AND criada_em < DATE_ADD(?, INTERVAL 1 DAY)"
                + (status == null ? "" : " AND status = ?") + " ORDER BY criada_em DESC";
        List<CobrancaRegistro> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql)) {
            st.setDate(1, new java.sql.Date(de.getTime()));
            st.setDate(2, new java.sql.Date(ate.getTime()));
            if (status != null) st.setString(3, status);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) lista.add(lerCobranca(rs));
            }
        }
        return lista;
    }

    /** Cobrancas ainda nao pagas dos ultimos N dias (conciliacao com o banco). */
    public List<CobrancaRegistro> pendentes(int dias) throws Exception {
        String sql = "SELECT * FROM pix_cobranca WHERE status IN ('GERADA','ATIVA','EXPIRADA','CANCELADA','ERRO')"
                + " AND criada_em >= DATE_SUB(NOW(), INTERVAL ? DAY) ORDER BY criada_em";
        List<CobrancaRegistro> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement st = c.prepareStatement(sql)) {
            st.setInt(1, dias);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) lista.add(lerCobranca(rs));
            }
        }
        return lista;
    }

    private static CobrancaRegistro lerCobranca(ResultSet rs) throws Exception {
        CobrancaRegistro r = new CobrancaRegistro();
        r.id = rs.getLong("id");
        r.txid = rs.getString("txid");
        r.contaId = rs.getInt("conta_id");
        r.valor = rs.getBigDecimal("valor");
        r.status = nz(rs.getString("status"));
        r.emv = nz(rs.getString("emv"));
        r.idCliente = rs.getInt("id_cliente");
        r.nomeCliente = nz(rs.getString("nome_cliente"));
        r.ipTerminal = nz(rs.getString("ip_terminal"));
        r.usuario = nz(rs.getString("usuario"));
        r.criadaEm = rs.getTimestamp("criada_em");
        r.expiraEm = rs.getTimestamp("expira_em");
        r.pagaEm = rs.getTimestamp("paga_em");
        r.e2eid = nz(rs.getString("e2eid"));
        r.valorPago = rs.getBigDecimal("valor_pago");
        r.pagador = nz(rs.getString("pagador"));
        long v = rs.getLong("id_venda");
        r.idVenda = rs.wasNull() ? null : v;
        r.baixaUsuario = nz(rs.getString("baixa_usuario"));
        r.obs = nz(rs.getString("obs"));
        return r;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
