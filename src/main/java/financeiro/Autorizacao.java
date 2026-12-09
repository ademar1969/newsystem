package financeiro;

import java.awt.Component;

/** 1.34.0 - Autorização de administrador do NewSystem (vale 5 minutos, como no VendasNFe). */
final class Autorizacao {
    private static long validoAte;
    private static String ultimoAdmin = "";

    private Autorizacao() { }

    static boolean pedir(Component pai, String descricao) {
        if (Sessao.admin()) return true;
        if (System.currentTimeMillis() < validoAte) return true;
        String admin = visao.AutorizacaoAdmin.solicitar(pai, descricao, "Acesso restrito: " + descricao);
        if (admin == null) return false;
        ultimoAdmin = admin;
        validoAte = System.currentTimeMillis() + 5 * 60_000L;
        return true;
    }

    static String ultimoAdmin() { return ultimoAdmin; }
}
