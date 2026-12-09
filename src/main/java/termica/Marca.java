package termica;

/**
 * Perfis de impressora. Todas falam ESC/POS; muda principalmente a tabela de caracteres.
 * Se os acentos sairem errados, use o menu "Teste de acentuação" e ajuste a code page.
 */
public enum Marca {
    EPSON("Epson", 3),
    ELGIN("Elgin", 3),
    BEMATECH("Bematech", 3),
    TANCA("Tanca", 3),
    GENERICA("Genérica ESC/POS", 3);

    public final String nome;
    /** Número da tabela enviada em ESC t n (3 = PC860 Português na maioria) */
    public final int codePagePadrao;

    Marca(String nome, int codePagePadrao) {
        this.nome = nome;
        this.codePagePadrao = codePagePadrao;
    }

    public static Marca de(String s) {
        for (Marca m : values()) {
            if (m.name().equalsIgnoreCase(s)) return m;
        }
        return GENERICA;
    }
}
