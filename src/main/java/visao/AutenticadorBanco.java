package visao;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class AutenticadorBanco {

    private String dbUrl;
    private String dbUser;
    private String dbPass;

    public AutenticadorBanco() {
        carregarConfiguracoesXML();
    }

    private void carregarConfiguracoesXML() {
        // Antes lia so a tag <host> (com <servidor> conectava em localhost) e caia em localhost/root sem senha.
        this.dbUrl = util.Conexao.getUrl();
        this.dbUser = util.Conexao.getUsuario();
        this.dbPass = util.Conexao.getSenha();
    }



    private String getTagValue(String tag, Element element) {
        try {
            NodeList nodeList = element.getElementsByTagName(tag);
            if (nodeList != null && nodeList.getLength() > 0) {
                return nodeList.item(0).getTextContent().trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

    public int autenticarEObterPerfil(String usuarioDigitado, String senhaDigitada) {
        // SQL ajustada para a estrutura real da sua tabela: colunas 'nome', 'senha' e 'ativo'
        String sql = "SELECT senha, perfil_acesso FROM usuario WHERE nome = ? AND ativo = 1";

        try (Connection conn = util.Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, usuarioDigitado);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String senhaBanco = rs.getString("senha");

                    // Valida a senha gravada no banco (hash PBKDF2 ou senha antiga em texto puro)
                    boolean ok = ManutencaoUsuario.isHash(senhaBanco)
                            ? ManutencaoUsuario.verificarSenha(senhaDigitada.toCharArray(), senhaBanco)
                            : senhaDigitada.equals(senhaBanco);
                    if (ok) {
                        return rs.getInt("perfil_acesso"); // Retorna 1
                    }
                }
            }

        } catch (Exception e) {
            System.err.println("Erro na consulta do banco: " + e.getMessage());
        }

        return -1; // Login ou senha inválidos
    }
}