package visao;

import javax.swing.JOptionPane;
import java.sql.*;

public class UsuarioDAO {

    // Conexao pelo configuracao.xml (util.Conexao): sem usuario/senha fixos no codigo.
    private Connection conectar() throws SQLException {
        return util.Conexao.getConexao();
    }

    /** Grava sempre como hash PBKDF2 (nunca texto puro). Se ja for hash, mantem. */
    private static String hashSeNecessario(String senha) {
        if (senha == null || senha.isEmpty() || ManutencaoUsuario.isHash(senha)) return senha;
        return ManutencaoUsuario.gerarHash(senha.toCharArray());
    }

    // INCLUIR USUÁRIO
    public boolean incluir(Usuario usr) {
        String sql = "INSERT INTO usuario (nome, senha, cnpj_empresa, codigo_filial, perfil_acesso, ativo) VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection conn = conectar(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, usr.getNome());
            stmt.setString(2, hashSeNecessario(usr.getSenha()));
            stmt.setString(3, usr.getCnpjEmpresa());
            stmt.setString(4, usr.getCodigoFilial());
            stmt.setInt(5, usr.getPerfilAcesso());
            stmt.setBoolean(6, usr.isAtivo());

            stmt.executeUpdate();
            return true;
        } catch (SQLException e) {
            e.printStackTrace();
            // POP-UP DETALHADO DO MOTIVO DA FALHA
            JOptionPane.showMessageDialog(null, "Erro MySQL ao Inserir Usuário:\n" + e.getMessage(), "Erro no Banco", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    // BUSCAR POR ID
    public Usuario buscarPorId(int id) {
        String sql = "SELECT * FROM usuario WHERE id = ?";
        Usuario usr = null;

        try (Connection conn = conectar(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    usr = new Usuario();
                    usr.setId(rs.getInt("id"));
                    usr.setNome(rs.getString("nome"));
                    usr.setSenha(rs.getString("senha"));
                    usr.setCnpjEmpresa(rs.getString("cnpj_empresa"));
                    usr.setCodigoFilial(rs.getString("codigo_filial"));
                    usr.setPerfilAcesso(rs.getInt("perfil_acesso"));
                    usr.setAtivo(rs.getBoolean("ativo"));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "Erro ao buscar Usuário:\n" + e.getMessage(), "Erro no Banco", JOptionPane.ERROR_MESSAGE);
        }
        return usr;
    }

    // ALTERAR USUÁRIO
    public boolean alterar(Usuario usr) {
        String sql = "UPDATE usuario SET nome = ?, senha = ?, cnpj_empresa = ?, codigo_filial = ?, perfil_acesso = ?, ativo = ? WHERE id = ?";

        try (Connection conn = conectar(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, usr.getNome());
            stmt.setString(2, hashSeNecessario(usr.getSenha()));
            stmt.setString(3, usr.getCnpjEmpresa());
            stmt.setString(4, usr.getCodigoFilial());
            stmt.setInt(5, usr.getPerfilAcesso());
            stmt.setBoolean(6, usr.isAtivo());
            stmt.setInt(7, usr.getId());

            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "Erro MySQL ao Alterar Usuário:\n" + e.getMessage(), "Erro no Banco", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    // ALTERAR STATUS (INATIVAR/ATIVAR)
    public boolean alterarStatus(int id, boolean novoStatus) {
        String sql = "UPDATE usuario SET ativo = ? WHERE id = ?";

        try (Connection conn = conectar(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setBoolean(1, novoStatus);
            stmt.setInt(2, id);

            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "Erro MySQL ao alterar status:\n" + e.getMessage(), "Erro no Banco", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    // EXCLUIR USUÁRIO
    public boolean excluir(int id) {
        String sql = "DELETE FROM usuario WHERE id = ?";

        try (Connection conn = conectar(); PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, id);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "Erro MySQL ao Excluir Usuário:\n" + e.getMessage(), "Erro no Banco", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }
}