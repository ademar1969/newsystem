package util;

/**
 * Versão do NewSystem. Aparece no título do login, no rodapé do login e no Menu Principal.
 *
 * A CADA ENTREGA, atualize aqui e anote o que mudou em HISTORICO-VERSOES.md (na raiz do projeto):
 *   - correção pequena ........ 1.0.0 -> 1.0.1
 *   - função nova ............. 1.0.1 -> 1.1.0
 *   - mudança grande / banco .. 1.1.0 -> 2.0.0
 * Mantenha também a tag <version> do pom.xml igual a esta.
 */
public final class Versao {

    public static final String VERSAO = "1.36.0";
    public static final String DATA = "16/12/2026";

    private Versao() { }

    /** Ex.: "v1.0.0 (09/11/2026)". */
    public static String texto() {
        return "v" + VERSAO + " (" + DATA + ")";
    }
}
