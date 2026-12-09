package relatoriovendas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Relatorio em forma de tabela, usado igual pela TELA, pelo PDF e pelo E-MAIL:
 * titulo, filtros, colunas, linhas (normal / grupo / subtotal / total) e um resumo final.
 */
public class RelatorioTabela {

    public enum Tipo { NORMAL, GRUPO, SUBTOTAL, TOTAL }

    public static class Coluna {
        public final String titulo;
        public final float largura;
        /** true = alinhado a direita (numeros). */
        public final boolean direita;

        public Coluna(String titulo, float largura, boolean direita) {
            this.titulo = titulo;
            this.largura = largura;
            this.direita = direita;
        }
    }

    public static class Linha {
        public final Tipo tipo;
        public final String[] celulas;
        /** Destaque (ex.: pedido NAO faturado) - sai em vermelho. */
        public boolean alerta;
        /** Codigo do registro da linha (ex.: id do cliente) - duplo clique na tela filtra por ele. */
        public String chave;

        Linha(Tipo tipo, String[] celulas) {
            this.tipo = tipo;
            this.celulas = celulas;
        }
    }

    public String titulo = "";
    public String subtitulo = "";
    /** Filtros usados, ex.: "Periodo: 01/10/2026 a 31/10/2026". */
    public final List<String> filtros = new ArrayList<>();
    public final List<Coluna> colunas = new ArrayList<>();
    public final List<Linha> linhas = new ArrayList<>();
    /** Quadro final: {rotulo, valor}. */
    public final List<String[]> resumo = new ArrayList<>();
    /** Observacoes no fim do relatorio (como os numeros foram calculados). */
    public final List<String> notas = new ArrayList<>();
    /** true = A4 deitado (muitas colunas). */
    public boolean paisagem = true;
    /** Nome base do PDF, sem extensao. */
    public String nomeArquivo = "Relatorio";

    public RelatorioTabela coluna(String titulo, float largura, boolean direita) {
        colunas.add(new Coluna(titulo, largura, direita));
        return this;
    }

    public Linha linha(Tipo tipo, String... celulas) {
        String[] c = new String[colunas.size()];
        for (int i = 0; i < c.length; i++) c[i] = i < celulas.length && celulas[i] != null ? celulas[i] : "";
        Linha l = new Linha(tipo, c);
        linhas.add(l);
        return l;
    }

    /** Linha de grupo: o texto ocupa a largura toda. */
    public Linha grupo(String texto) {
        String[] c = new String[colunas.size()];
        java.util.Arrays.fill(c, "");
        if (c.length > 0) c[0] = texto;
        Linha l = new Linha(Tipo.GRUPO, c);
        linhas.add(l);
        return l;
    }

    // =====================================================================
    // FORMATOS
    // =====================================================================
    private static final DecimalFormatSymbols BR = new DecimalFormatSymbols(new Locale("pt", "BR"));

    public static String moeda(BigDecimal v) {
        return new DecimalFormat("#,##0.00", BR).format(v == null ? BigDecimal.ZERO : v.setScale(2, RoundingMode.HALF_UP));
    }

    /** Quantidade com ate 3 casas (sem zeros inuteis). */
    public static String qtd(BigDecimal v) {
        return new DecimalFormat("#,##0.###", BR).format(v == null ? BigDecimal.ZERO : v.setScale(3, RoundingMode.HALF_UP));
    }

    public static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    public static String nv(String s) { return s == null ? "" : s.trim(); }
}
