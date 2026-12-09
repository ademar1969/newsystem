package financeiro;

/** 1.34.0 - Versão em texto do relatório (no VendasNFe ia para a impressora térmica). Aqui só guarda as linhas. */
final class Cupom {
    enum Tamanho { PEQUENO, NORMAL }
    enum Alinha { ESQUERDA, CENTRO, DIREITA }

    private final StringBuilder sb = new StringBuilder();

    void logo() { }
    void separador() { sb.append("----------------------------------------\n"); }
    void centro(String s, Tamanho t, boolean negrito) { sb.append(s).append('\n'); }
    void texto(String s, Alinha a, Tamanho t, boolean negrito) { sb.append(s).append('\n'); }
    void par(String esq, String dir, Tamanho t, boolean negrito) { sb.append(esq).append("  ").append(dir).append('\n'); }

    @Override public String toString() { return sb.toString(); }
}
