package visao;

import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.*;

/**
 * ============================================================================
 *  AUTORIZACAO DE ADMINISTRADOR - tela unica usada em todo o sistema
 * ============================================================================
 *  Sempre que uma operacao precisar da senha de um administrador:
 *   1. lista os usuarios da tabela "usuario" com perfil ADMINISTRADOR (1) e ativos;
 *   2. o operador seleciona o administrador na lista;
 *   3. o administrador digita a PROPRIA senha (conferida no banco, hash PBKDF2).
 *
 *  Nenhuma senha fica fixa no codigo. Para trocar a senha, use
 *  Cadastros > Usuarios.
 *
 *  Uso:
 *      String admin = AutorizacaoAdmin.solicitar(this, "Desconto abaixo da tabela",
 *              "Existem itens abaixo do Preco Tabela.");
 *      if (admin == null) return;   // cancelou ou senha incorreta
 * ============================================================================
 */
public final class AutorizacaoAdmin {

    public static final int PERFIL_ADMINISTRADOR = 1;
    private static final int TENTATIVAS = 3;

    private AutorizacaoAdmin() { }

    /** Nomes dos administradores ativos (perfil_acesso = 1), em ordem alfabetica. */
    public static List<String> listarAdministradores() throws SQLException {
        List<String> nomes = new ArrayList<>();
        String sql = "SELECT nome FROM usuario WHERE perfil_acesso = ? AND ativo = 1 ORDER BY nome";
        try (Connection con = util.Conexao.getConexao();
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, PERFIL_ADMINISTRADOR);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String n = rs.getString(1);
                    if (n != null && !n.trim().isEmpty() && !nomes.contains(n.trim())) nomes.add(n.trim());
                }
            }
        }
        return nomes;
    }

    /** Nomes de todos os usuarios ativos da tabela usuario (para a tela de login). */
    public static List<String> listarUsuariosAtivos() throws SQLException {
        List<String> nomes = new ArrayList<>();
        try (Connection con = util.Conexao.getConexao();
             PreparedStatement ps = con.prepareStatement("SELECT nome FROM usuario WHERE ativo = 1 ORDER BY nome");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String n = rs.getString(1);
                if (n != null && !n.trim().isEmpty() && !nomes.contains(n.trim())) nomes.add(n.trim());
            }
        }
        return nomes;
    }

    /** Confere a senha do administrador no banco (aceita hash e senha antiga em texto puro). */
    public static boolean validar(String nomeAdmin, char[] senha) {
        try {
            return ManutencaoUsuario.validarSenhaAdministrador(nomeAdmin, senha);
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Mostra a lista de administradores e pede a senha do selecionado.
     *
     * @param pai      janela dona do dialogo (pode ser null)
     * @param titulo   titulo da janela / nome do recurso protegido
     * @param mensagem texto explicando por que a autorizacao e necessaria (pode ser null)
     * @return o nome do administrador que autorizou, ou null se cancelou / errou a senha
     */
    public static String solicitar(Component pai, String titulo, String mensagem) {
        return solicitar(pai, titulo, mensagem, null, "Autorização de um administrador");
    }

    /**
     * Igual a solicitar(), mas sem mostrar o administrador "excluir" na lista
     * (usado quando a operacao exige dois administradores diferentes).
     */
    public static String solicitar(Component pai, String titulo, String mensagem, String excluir, String cabecalho) {
        List<String> admins;
        try {
            admins = new ArrayList<>(listarAdministradores());
            if (excluir != null) {
                for (java.util.Iterator<String> it = admins.iterator(); it.hasNext(); ) {
                    if (it.next().equalsIgnoreCase(excluir.trim())) it.remove();
                }
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai,
                    "Erro ao carregar os administradores da tabela usuario:\n" + e.getMessage(),
                    "Autorização", JOptionPane.ERROR_MESSAGE);
            return null;
        }
        if (admins.isEmpty() && excluir != null) {
            JOptionPane.showMessageDialog(pai,
                    "Esta operação exige a senha de DOIS administradores diferentes,\n"
                            + "mas só existe um administrador ativo cadastrado (" + excluir + ").\n"
                            + "Cadastre outro usuário com perfil Administrador em Cadastros > Usuários.",
                    "Autorização", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        if (admins.isEmpty()) {
            JOptionPane.showMessageDialog(pai,
                    "Nenhum administrador ativo cadastrado na tabela usuario.\n"
                            + "Cadastre um usuário com perfil Administrador em Cadastros > Usuários.",
                    "Autorização", JOptionPane.WARNING_MESSAGE);
            return null;
        }

        JComboBox<String> cbAdmins = new JComboBox<>(admins.toArray(new String[0]));
        cbAdmins.setEditable(false);
        // Se quem esta logado e administrador, ja vem selecionado
        String logado = usuarioLogado();
        if (logado != null && admins.contains(logado)) cbAdmins.setSelectedItem(logado);

        JPasswordField pf = new JPasswordField(16);
        JPanel painel = new JPanel(new GridLayout(0, 1, 4, 4));
        if (mensagem != null && !mensagem.trim().isEmpty()) {
            for (String linha : mensagem.split("\n")) {
                JLabel l = new JLabel(linha);
                painel.add(l);
            }
        }
        JLabel lblTitulo = new JLabel(cabecalho == null ? "Autorização de um administrador" : cabecalho);
        lblTitulo.setFont(lblTitulo.getFont().deriveFont(Font.BOLD));
        painel.add(lblTitulo);
        painel.add(new JLabel("Selecione o administrador:"));
        painel.add(cbAdmins);
        painel.add(new JLabel("Senha do administrador:"));
        painel.add(pf);

        // foco no campo de senha ao abrir
        pf.addAncestorListener(new javax.swing.event.AncestorListener() {
            public void ancestorAdded(javax.swing.event.AncestorEvent e) {
                SwingUtilities.invokeLater(pf::requestFocusInWindow);
            }
            public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });

        String tituloJanela = "Autorização Requerida" + (titulo == null || titulo.isEmpty() ? "" : " - " + titulo);
        for (int tentativa = 1; tentativa <= TENTATIVAS; tentativa++) {
            int r = JOptionPane.showConfirmDialog(pai, painel, tituloJanela,
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;

            String admin = (String) cbAdmins.getSelectedItem();
            char[] senha = pf.getPassword();
            try {
                if (admin != null && senha.length > 0 && validar(admin, senha)) {
                    return admin;
                }
            } finally {
                Arrays.fill(senha, '\0');
                pf.setText("");
            }
            int restantes = TENTATIVAS - tentativa;
            JOptionPane.showMessageDialog(pai,
                    "Senha incorreta para o administrador '" + admin + "'."
                            + (restantes > 0 ? "\nTentativas restantes: " + restantes : "\nAcesso negado."),
                    "Acesso Negado", JOptionPane.ERROR_MESSAGE);
        }
        return null;
    }

    /**
     * Dupla autorizacao: pede a senha de um administrador e depois a de OUTRO
     * administrador (o primeiro nao aparece na segunda lista).
     *
     * @return {primeiro, segundo} ou null se cancelou / errou a senha
     */
    public static String[] solicitarDoisAdministradores(Component pai, String titulo, String mensagem) {
        String primeiro = solicitar(pai, titulo + " (1ª senha)", mensagem, null,
                "1º administrador - autorização 1 de 2");
        if (primeiro == null) return null;
        String segundo = solicitar(pai, titulo + " (2ª senha)",
                (mensagem == null ? "" : mensagem + "\n") + "Autorizado por " + primeiro + ". Falta a senha de outro administrador.",
                primeiro, "2º administrador (diferente de " + primeiro + ") - autorização 2 de 2");
        if (segundo == null) return null;
        if (segundo.equalsIgnoreCase(primeiro)) return null; // nunca deve acontecer: a lista exclui o primeiro
        return new String[]{primeiro, segundo};
    }

    /**
     * Se o usuario logado ja for administrador, devolve o nome dele sem pedir senha.
     * Caso contrario, pede a autorizacao de um administrador (lista + senha).
     */
    public static String autorizarSeNecessario(Component pai, String titulo, String mensagem) {
        if (usuarioLogadoEhAdmin()) return usuarioLogado();
        return solicitar(pai, titulo, mensagem);
    }

    public static boolean usuarioLogadoEhAdmin() {
        try {
            return SessaoUsuario.getInstancia().getPerfilAcesso() == PERFIL_ADMINISTRADOR;
        } catch (Exception e) {
            return false;
        }
    }

    public static String usuarioLogado() {
        try {
            String u = SessaoUsuario.getInstancia().getUsuario();
            return (u == null || u.trim().isEmpty()) ? null : u.trim();
        } catch (Exception e) {
            return null;
        }
    }
}
