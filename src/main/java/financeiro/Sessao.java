package financeiro;

/** 1.34.0 - Usuário logado no NewSystem (visao.SessaoUsuario). Perfil 1 = administrador. */
public final class Sessao {
    private Sessao() { }

    public static String login() {
        String u = visao.SessaoUsuario.getInstancia().getUsuario();
        return u == null || u.trim().isEmpty() ? "DESCONHECIDO" : u.trim();
    }

    public static String nome() { return login(); }

    public static boolean admin() { return visao.SessaoUsuario.getInstancia().getPerfilAcesso() == 1; }
}
