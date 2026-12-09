package visao;

public class SessaoUsuario {
    private static SessaoUsuario instancia;
    private int perfilAcesso;
    private String usuario;

    private SessaoUsuario() {}

    public static SessaoUsuario getInstancia() {
        if (instancia == null) {
            instancia = new SessaoUsuario();
        }
        return instancia;
    }

    public void iniciarSessao(int perfilAcesso, String usuario) {
        this.perfilAcesso = perfilAcesso;
        this.usuario = usuario;
    }

    public int getPerfilAcesso() {
        return perfilAcesso;
    }

    public String getUsuario() {
        return usuario;
    }
}