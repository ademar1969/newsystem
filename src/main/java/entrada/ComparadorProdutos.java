package entrada;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Liga os itens da nota aos produtos da base:
 * 1) vinculo ja salvo (mesmo fornecedor + mesmo codigo do fornecedor)
 * 2) EAN igual
 * 3) descricao mais parecida
 *
 * A comparacao de descricao da peso extra aos NUMEROS (bitola, amperagem, medida):
 * "CABO FLEX 2,5MM" nunca e considerado igual a "CABO FLEX 4MM".
 */
public class ComparadorProdutos {

    private final List<ProdutoBase> produtos;
    private final Map<String, ProdutoBase> porEan = new HashMap<>();
    private final Map<Integer, ProdutoBase> porControle = new HashMap<>();

    public ComparadorProdutos(List<ProdutoBase> produtos) {
        this.produtos = produtos;
        for (ProdutoBase p : produtos) {
            p.normalizada = normalizar(p.descricao);
            if (p.ean != null && p.ean.length() >= 8) porEan.putIfAbsent(p.ean, p);
            porControle.put(p.controle, p);
        }
    }

    public ProdutoBase porControle(int controle) {
        return porControle.get(controle);
    }

    /** Faz o vinculo automatico de todos os itens da nota. */
    public void vincular(NotaEntrada nota, Map<String, EntradaRepository.Vinculo> vinculosSalvos) {
        for (ItemEntrada it : nota.itens) {
            it.produto = null;
            it.similaridade = 0;
            it.origemVinculo = "";
            it.acao = ItemEntrada.Acao.VINCULAR;

            EntradaRepository.Vinculo v = vinculosSalvos.get(chaveVinculo(nota.cnpjFornecedor, it.codigoFornecedor));
            if (v != null && porControle.containsKey(v.idProduto)) {
                it.produto = porControle.get(v.idProduto);
                it.fator = v.fator;
                it.similaridade = 1;
                it.origemVinculo = "VINCULO SALVO";
                continue;
            }
            if (!it.ean.isEmpty() && porEan.containsKey(it.ean)) {
                it.produto = porEan.get(it.ean);
                it.similaridade = 1;
                it.origemVinculo = "EAN";
                continue;
            }
            List<Candidato> c = buscar(it.descricao, 1);
            if (!c.isEmpty() && c.get(0).similaridade >= ConfigEntrada.SIMILARIDADE_MINIMA) {
                it.produto = c.get(0).produto;
                it.similaridade = c.get(0).similaridade;
                it.origemVinculo = it.similaridade >= ConfigEntrada.SIMILARIDADE_AUTOMATICA ? "DESCRICAO" : "SUGESTAO";
            } else {
                it.acao = ItemEntrada.Acao.CADASTRAR;
            }
        }
    }

    public static String chaveVinculo(String cnpj, String codigo) {
        return (cnpj == null ? "" : cnpj.trim()) + "|" + (codigo == null ? "" : codigo.trim().toUpperCase());
    }

    public static class Candidato {
        public final ProdutoBase produto;
        public final double similaridade;
        Candidato(ProdutoBase p, double s) { produto = p; similaridade = s; }
    }

    /** Os produtos mais parecidos com o texto, do mais para o menos parecido. */
    public List<Candidato> buscar(String texto, int limite) {
        String alvo = normalizar(texto);
        List<Candidato> lista = new ArrayList<>();
        if (alvo.isEmpty()) return lista;
        String codigo = texto.trim();
        for (ProdutoBase p : produtos) {
            double s = similaridade(alvo, p.normalizada);
            // na busca manual, digitar o codigo ou o EAN tambem encontra
            if (codigo.equals(String.valueOf(p.codigoProduto)) || codigo.equals(p.ean)) s = 1;
            if (s > 0.2) lista.add(new Candidato(p, s));
        }
        lista.sort(Comparator.comparingDouble((Candidato c) -> c.similaridade).reversed());
        return lista.size() > limite ? new ArrayList<>(lista.subList(0, limite)) : lista;
    }

    // ------------------------------------------------------------------ similaridade

    static double similaridade(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 1;
        String[] ta = a.split(" ");
        String[] tb = b.split(" ");

        double tokens = similaridadeTokens(ta, tb);
        double bigramas = dice(a.replace(" ", ""), b.replace(" ", ""));
        double s = 0.6 * tokens + 0.4 * bigramas;

        // Numeros diferentes (2,5 x 4 / 10A x 20A) -> produtos diferentes
        Set<String> na = numeros(ta), nb = numeros(tb);
        if (!na.isEmpty() && !nb.isEmpty() && !na.equals(nb)) {
            Set<String> inter = new HashSet<>(na);
            inter.retainAll(nb);
            s *= inter.isEmpty() ? 0.55 : 0.8;
        }
        return Math.min(1, s);
    }

    /** Palavras em comum; aceita abreviacao (ABRAC = ABRACADEIRA) com peso menor. */
    private static double similaridadeTokens(String[] a, String[] b) {
        double soma = 0;
        boolean[] usado = new boolean[b.length];
        for (String x : a) {
            double melhor = 0;
            int idx = -1;
            for (int j = 0; j < b.length; j++) {
                if (usado[j]) continue;
                String y = b[j];
                double v = 0;
                if (x.equals(y)) v = 1;
                else if (x.length() >= 3 && y.length() >= 3 && (x.startsWith(y) || y.startsWith(x))) v = 0.8;
                if (v > melhor) { melhor = v; idx = j; }
            }
            if (idx >= 0) usado[idx] = true;
            soma += melhor;
        }
        return (2 * soma) / (a.length + b.length);
    }

    private static double dice(String a, String b) {
        if (a.length() < 2 || b.length() < 2) return a.equals(b) ? 1 : 0;
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < a.length() - 1; i++) m.merge(a.substring(i, i + 2), 1, Integer::sum);
        int inter = 0;
        for (int i = 0; i < b.length() - 1; i++) {
            String bg = b.substring(i, i + 2);
            Integer c = m.get(bg);
            if (c != null && c > 0) { inter++; m.put(bg, c - 1); }
        }
        return (2.0 * inter) / ((a.length() - 1) + (b.length() - 1));
    }

    private static Set<String> numeros(String[] tokens) {
        Set<String> s = new HashSet<>();
        for (String t : tokens) {
            String n = t.replaceAll("[^0-9.]", "");
            if (!n.isEmpty() && !n.equals(".")) s.add(n.replaceAll("\\.0+$", ""));
        }
        return s;
    }

    /** Maiusculas, sem acento, sem pontuacao; "2,5MM" -> "2.5 MM", "10A" -> "10 A". */
    static String normalizar(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.toUpperCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = t.replaceAll("(\\d),(\\d)", "$1.$2");            // 2,5 -> 2.5
        t = t.replaceAll("[^A-Z0-9.]", " ");
        t = t.replaceAll("(\\d)([A-Z])", "$1 $2");           // 10A -> 10 A
        t = t.replaceAll("([A-Z])(\\d)", "$1 $2");           // X10 -> X 10
        t = t.replaceAll("(?<!\\d)\\.|\\.(?!\\d)", " ");      // pontos que nao sao decimais
        return t.replaceAll("\\s+", " ").trim();
    }
}
