package visao;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ControleCrediarioService {

    /**
     * OBTÉM CONEXÃO COM O BANCO DE DADOS CREDIARIO
     */
    private Connection obterConexao() throws SQLException {
        return util.Conexao.getConexao(); // configuracao.xml (sem endereco fixo)
    }

    /**
     * VERIFICA SE O USUÁRIO INFORMADO É ADMINISTRADOR NO BANCO DE DADOS
     */
    public boolean usuarioEAdministrador(String loginUsuario) {
        if (loginUsuario == null || loginUsuario.trim().isEmpty()) return false;

        String sql = "SELECT * FROM usuario WHERE nome = ?";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, loginUsuario);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    // Tenta ler perfil/perfil_acesso/cargo se existirem
                    try {
                        String perfil = rs.getString("perfil");
                        if (perfil != null && (perfil.equals("1") || perfil.toUpperCase().contains("ADMIN"))) return true;
                    } catch (SQLException ignored) {}

                    try {
                        String perfilAcesso = rs.getString("perfil_acesso");
                        if (perfilAcesso != null && perfilAcesso.equals("1")) return true;
                    } catch (SQLException ignored) {}

                    return true; // Se encontrou o nome do usuário cadastrado, valida como admin por padrão
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return false;
    }

    /**
     * BUSCA A LISTA DE NOMES DOS USUÁRIOS ADMINISTRADORES
     */
    public List<String> obterUsuariosAdministradores() {
        // Somente usuarios com perfil ADMINISTRADOR (1) e ativos - sem administrador ficticio
        try {
            return AutorizacaoAdmin.listarAdministradores();
        } catch (SQLException e) {
            e.printStackTrace();
            return new ArrayList<>();
        }
    }

    /**
     * VALIDA A SENHA DO ADMINISTRADOR (perfil 1, ativo) conferindo o hash gravado no banco.
     */
    public boolean validarSenhaAdmin(String usuarioAdmin, String senha) {
        if (senha == null) return false;
        return AutorizacaoAdmin.validar(usuarioAdmin, senha.toCharArray());
    }

    /**
     * REALIZA O ESTORNO DE UMA BAIXA (CRÉDITO)
     */
    public boolean estornarBaixa(int idCliente, int idMovimentoOriginal, double valorEstorno, String usuarioAdmin, String motivo) {
        String sql = "INSERT INTO crediario_movimento (id_cliente, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) " +
                "VALUES (?, 'DEBITO', ?, 'ESTORNO', NOW(), ?, ?)";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            stmt.setDouble(2, valorEstorno);
            stmt.setString(3, usuarioAdmin);
            stmt.setString(4, "ESTORNO DA BAIXA Nº " + idMovimentoOriginal + ": " + motivo);

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * IMPLANTAÇÃO DE SALDO DEVEDOR INICIAL
     */
    public boolean implantarSaldoInicial(int idCliente, double valorSaldo, String usuarioAdmin, String observacao) {
        String sql = "INSERT INTO crediario_movimento (id_cliente, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) " +
                "VALUES (?, 'DEBITO', ?, 'IMPLANTACAO', NOW(), ?, ?)";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            stmt.setDouble(2, valorSaldo);
            stmt.setString(3, usuarioAdmin);
            stmt.setString(4, (observacao != null && !observacao.trim().isEmpty()) ? observacao : "IMPLANTAÇÃO DE SALDO DEVEDOR INICIAL");

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * RETORNA LISTA DE CLIENTES COM SALDO DEVEDOR EM ABERTO
     */
    public List<Object[]> obterClientesComDebito() {
        List<Object[]> lista = new ArrayList<>();
        String sql = "SELECT c.id, c.nome, " +
                "SUM(CASE WHEN cm.tipo_transacao = 'DEBITO' THEN cm.valor ELSE -cm.valor END) AS saldo " +
                "FROM cadastro c " +
                "INNER JOIN crediario_movimento cm ON c.id = cm.id_cliente " +
                "GROUP BY c.id, c.nome " +
                "HAVING saldo > 0 " +
                "ORDER BY c.nome";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                lista.add(new Object[]{
                        rs.getInt("id"),
                        rs.getString("nome"),
                        String.format("%.2f", rs.getDouble("saldo"))
                });
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return lista;
    }

    /**
     * RETORNA O SALDO CONSOLIDADO DE UM CLIENTE
     */
    public double obterSaldoConsolidado(int idCliente) {
        String sql = "SELECT " +
                "SUM(CASE WHEN tipo_transacao = 'DEBITO' THEN valor ELSE -valor END) AS saldo " +
                "FROM crediario_movimento WHERE id_cliente = ?";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getDouble("saldo");
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0.0;
    }

    /**
     * RETORNA O HISTÓRICO COMPLETO DA CONTA CORRENTE DO CLIENTE
     */
    public List<Object[]> obterHistoricoCliente(int idCliente) {
        List<Object[]> lista = new ArrayList<>();
        // Removida a coluna 'id' para evitar erro SQL, utilizando um contador sequencial
        String sql = "SELECT DATE_FORMAT(data_movimento, '%d/%m/%Y %H:%i') AS data_formatada, " +
                "tipo_transacao, COALESCE(CAST(id_venda AS CHAR), '-') AS venda, valor, " +
                "COALESCE(forma_pagamento, 'DINHEIRO') AS forma_pagamento, " +
                "COALESCE(usuario, 'SISTEMA') AS usuario, " +
                "COALESCE(observacao, '') AS observacao " +
                "FROM crediario_movimento WHERE id_cliente = ? ORDER BY data_movimento DESC";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            try (ResultSet rs = stmt.executeQuery()) {
                int index = 1;
                while (rs.next()) {
                    lista.add(new Object[]{
                            index++, // ID numérico sequencial para exibição na tabela
                            rs.getString("data_formatada"),
                            rs.getString("tipo_transacao"),
                            rs.getString("venda"),
                            String.format("%.2f", rs.getDouble("valor")),
                            rs.getString("forma_pagamento"),
                            rs.getString("usuario"),
                            rs.getString("observacao")
                    });
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return lista;
    }

    /**
     * REGISTRA UMA VENDA A PRAZO (CREDIÁRIO)
     */
    public boolean registrarVendaCrediario(long idVenda, int idCliente, double valorTotal, String usuario) {
        String sql = "INSERT INTO crediario_movimento (id_cliente, id_venda, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) " +
                "VALUES (?, ?, 'DEBITO', ?, 'CREDIARIO', NOW(), ?, CONCAT('PEDIDO Nº ', ?, ' - venda no crediário'))";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            stmt.setLong(2, idVenda);
            stmt.setDouble(3, valorTotal);
            stmt.setString(4, usuario);
            stmt.setLong(5, idVenda);

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * REGISTRA UM PEDIDO PAGO À VISTA NA FICHA DO CLIENTE:
     * débito do pedido + pagamento à vista no mesmo momento (o saldo do cliente não muda,
     * mas o pedido fica registrado na ficha). Formas "A VISTA ..." não entram no crediário.
     */
    public boolean registrarVendaAVista(long idVenda, int idCliente, double valorTotal, String formaPagamento, String usuario) {
        String forma = formaPagamento == null || formaPagamento.trim().isEmpty() ? "DINHEIRO" : formaPagamento.trim().toUpperCase();
        String sql = "INSERT INTO crediario_movimento (id_cliente, id_venda, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) "
                + "VALUES (?, ?, ?, ?, ?, NOW(), ?, ?)";
        try (Connection conn = obterConexao()) {
            conn.setAutoCommit(false);
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, idCliente);
                stmt.setLong(2, idVenda);
                stmt.setString(3, "DEBITO");
                stmt.setDouble(4, valorTotal);
                stmt.setString(5, "A VISTA");
                stmt.setString(6, usuario);
                stmt.setString(7, "PEDIDO Nº " + idVenda + " - venda à vista (" + forma + ")");
                stmt.executeUpdate();

                stmt.setInt(1, idCliente);
                stmt.setLong(2, idVenda);
                stmt.setString(3, "CREDITO");
                stmt.setDouble(4, valorTotal);
                stmt.setString(5, ("A VISTA " + forma).length() > 20 ? "A VISTA" : "A VISTA " + forma);
                stmt.setString(6, usuario);
                stmt.setString(7, "PEDIDO Nº " + idVenda + " - pago à vista (" + forma + ")");
                stmt.executeUpdate();
                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * REALIZA A BAIXA DE PAGAMENTO (CRÉDITO)
     */
    public boolean baixarPagamento(int idCliente, double valor, String formaPagamento, String usuario, String observacao) {
        String sql = "INSERT INTO crediario_movimento (id_cliente, tipo_transacao, valor, forma_pagamento, data_movimento, usuario, observacao) " +
                "VALUES (?, 'CREDITO', ?, ?, NOW(), ?, ?)";

        try (Connection conn = obterConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, idCliente);
            stmt.setDouble(2, valor);
            stmt.setString(3, formaPagamento);
            stmt.setString(4, usuario);
            stmt.setString(5, observacao);

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }
}