package relatoriovendas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.text.Normalizer;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * ============================================================================
 *  VENDAS POR TIPO E EMBALAGEM (LITROS)
 * ============================================================================
 *  Tudo que gerou pedido no periodo (mesma regra do "Produtos Agrupados": cancelados fora, filtro de
 *  faturado / nao faturado), agrupado:
 *    TIPO (ex.: CHOPP CLARO / PILSEN, ESCURO, VINHO...)
 *      EMBALAGEM (ex.: barril 50 L, barril 40 L, a granel)  -> quantidade, litros e valor
 *      TOTAL DO TIPO                                         -> ex.: 2 barris = 90 litros
 *  e no fim o TOTAL POR EMBALAGEM de todos os tipos (ex.: 50 L: 1 = Claro 1).
 *
 *  Tipo e litros por unidade: os mesmos do "Fechamento por Tipo" (tela "Tipos dos produtos",
 *  tabela mapa_tipo_produto). Sem cadastro o tipo e sugerido pela descricao; "CHOPP ... CLARO" vira CLARO.
 *  Litros = quantidade x litros por unidade (barril 50 L em UN = 50; chopp vendido em litro = 1).
 * ============================================================================
 */
public class VendasPorTipoRepository {

    public static class Filtro {
        public java.time.LocalDate ini, fim;
        public boolean analitico;
        public String produto = "";
        public ProdutosAgrupadosRepository.Situacao situacao = ProdutosAgrupadosRepository.Situacao.TODOS;
        /** true = produtos sem tipo (copos, garrafas...) entram como "OUTROS". */
        public boolean incluirSemTipo;
    }

    /** Soma de uma embalagem (ou de um produto dentro dela). */
    static class Soma {
        BigDecimal qtd = BigDecimal.ZERO, litros = BigDecimal.ZERO, valor = BigDecimal.ZERO;
        /** Quantidade em embalagens (un) e em litro a granel, para o total nao misturar barris com litros. */
        BigDecimal un = BigDecimal.ZERO, granel = BigDecimal.ZERO;
        final Set<Long> pedidos = new HashSet<>();

        void add(BigDecimal q, BigDecimal l, BigDecimal v, long pedido) {
            qtd = qtd.add(q);
            litros = litros.add(l);
            valor = valor.add(v);
            pedidos.add(pedido);
        }
    }

    static class Embalagem {
        final String nome;
        final BigDecimal litrosUnidade;   // null = a granel (litro)
        final Soma soma = new Soma();
        final Map<String, Soma> produtos = new TreeMap<>();

        Embalagem(String nome, BigDecimal litrosUnidade) {
            this.nome = nome;
            this.litrosUnidade = litrosUnidade;
        }
    }

    static class Tipo {
        final String nome;
        final Soma soma = new Soma();
        final Map<String, Embalagem> embalagens = new TreeMap<>();

        Tipo(String nome) { this.nome = nome; }
    }

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public RelatorioTabela gerar(Filtro f) throws Exception {
        ProdutosAgrupadosRepository.Filtro pf = new ProdutosAgrupadosRepository.Filtro();
        pf.ini = f.ini;
        pf.fim = f.fim;
        pf.produto = f.produto;
        pf.situacao = f.situacao;
        List<ProdutosAgrupadosRepository.Item> itens = new ProdutosAgrupadosRepository().itensFiltrados(pf);

        Map<Integer, MapaTiposRepository.TipoProduto> tipos;
        try (Connection c = util.Conexao.getConexao()) {
            MapaTiposRepository.criarTabelas(c);
            tipos = MapaTiposRepository.tiposProdutos(c);
        }
        return gerar(f, itens, tipos);
    }

    /** Agrupa os itens ja carregados (separado para poder testar sem banco). */
    RelatorioTabela gerar(Filtro f, List<ProdutosAgrupadosRepository.Item> itens,
                          Map<Integer, MapaTiposRepository.TipoProduto> tipos) {
        Agrupamento a = agrupar(itens, tipos, f.incluirSemTipo);
        return montar(f, a.porTipo, a.semTipo);
    }

    // =====================================================================
    // CLASSIFICACAO E AGRUPAMENTO (usados tambem pela Ficha de Movimentacao por Cliente)
    // =====================================================================

    /** Tipo e embalagem de um item vendido. */
    static class Classe {
        String tipo;
        boolean granel;
        /** Litros de 1 unidade (granel em litro = 1; unidade sem litros = 0). */
        BigDecimal litrosUnidade;
        String nomeEmb, chaveEmb;

        BigDecimal litros(BigDecimal qtd) { return qtd.multiply(litrosUnidade); }
    }

    /** Classifica o item; null = produto sem tipo (copo, garrafa...). */
    /** 1.10.0: Tipos dos produtos (cria as tabelas se faltar) - para calculos fora deste pacote. */
    public static Map<Integer, MapaTiposRepository.TipoProduto> tiposDosProdutos(java.sql.Connection c) throws Exception {
        MapaTiposRepository.criarTabelas(c);
        return MapaTiposRepository.tiposProdutos(c);
    }

    /** 1.10.0: litros de chopp de um item (pelos Tipos dos produtos; sem tipo = 0). Usado no CO2 da ficha da chopeira. */
    public static BigDecimal litrosChopp(int controle, String descricao, String unidade, BigDecimal qtd,
                                         Map<Integer, MapaTiposRepository.TipoProduto> tipos) {
        ProdutosAgrupadosRepository.Item it = new ProdutosAgrupadosRepository.Item();
        it.chave = "C" + controle;
        it.descricao = descricao == null ? "" : descricao;
        it.unidade = unidade == null ? "" : unidade;
        it.qtd = qtd == null ? BigDecimal.ZERO : qtd;
        Classe c = classificar(it, tipos, false);
        if (c == null) return BigDecimal.ZERO;
        BigDecimal l = c.litros(it.qtd);
        return l == null ? BigDecimal.ZERO : l;
    }

    static Classe classificar(ProdutosAgrupadosRepository.Item it, Map<Integer, MapaTiposRepository.TipoProduto> tipos,
                              boolean incluirSemTipo) {
        MapaTiposRepository.TipoProduto tp = null;
        if (it.chave.startsWith("C")) {
            try { tp = tipos.get(Integer.parseInt(it.chave.substring(1))); } catch (NumberFormatException ignorado) { }
        }
        String tipo = tp == null ? "" : tp.tipo;
        BigDecimal litrosUn = tp == null ? null : tp.litros;
        if (tipo.isEmpty()) {
            tipo = tipoPelaDescricao(it.descricao);
            if (!tipo.isEmpty()) litrosUn = MapaTiposRepository.litrosPorUnidade(it.descricao, it.unidade);
        }
        if (tipo.isEmpty()) {
            if (!incluirSemTipo) return null;
            tipo = "OUTROS";
            litrosUn = null;
        }
        if ("CLARO".equals(tipo)) tipo = "PILSEN";          // chopp claro = pilsen: um grupo so
        Classe c = new Classe();
        c.tipo = tipo;
        c.granel = isLitro(it.unidade) || litrosUn == null;
        c.litrosUnidade = c.granel ? (isLitro(it.unidade) ? BigDecimal.ONE : BigDecimal.ZERO) : litrosUn;
        c.nomeEmb = c.granel ? (isLitro(it.unidade) ? "A granel (litro)" : "Unidade (" + nvl(it.unidade, "UN") + ")")
                : "Embalagem " + RelatorioTabela.qtd(c.litrosUnidade) + " L";
        c.chaveEmb = c.granel ? "Z" + c.nomeEmb : String.format(Locale.ROOT, "A%012.3f", 999_999 - c.litrosUnidade.doubleValue());
        return c;
    }

    static class Agrupamento {
        final Map<String, Tipo> porTipo = new TreeMap<>(VendasPorTipoRepository::ordemTipo);
        int semTipo;

        void add(ProdutosAgrupadosRepository.Item it, Classe c) {
            Tipo t = porTipo.computeIfAbsent(c.tipo, Tipo::new);
            final BigDecimal luF = c.granel ? null : c.litrosUnidade;
            Embalagem e = t.embalagens.computeIfAbsent(c.chaveEmb, k -> new Embalagem(c.nomeEmb, luF));
            BigDecimal litros = c.litros(it.qtd);
            e.soma.add(it.qtd, litros, it.total, it.pedido);
            t.soma.add(it.qtd, litros, it.total, it.pedido);
            if (c.granel) t.soma.granel = t.soma.granel.add(it.qtd);
            else t.soma.un = t.soma.un.add(it.qtd);
            e.produtos.computeIfAbsent(it.descricao + " [" + it.codigo + "]", k -> new Soma()).add(it.qtd, litros, it.total, it.pedido);
        }
    }

    static Agrupamento agrupar(List<ProdutosAgrupadosRepository.Item> itens, Map<Integer, MapaTiposRepository.TipoProduto> tipos,
                               boolean incluirSemTipo) {
        Agrupamento a = new Agrupamento();
        for (ProdutosAgrupadosRepository.Item it : itens) {
            Classe c = classificar(it, tipos, incluirSemTipo);
            if (c == null) { a.semTipo++; continue; }
            a.add(it, c);
        }
        return a;
    }

    // =====================================================================
    private RelatorioTabela montar(Filtro f, Map<String, Tipo> porTipo, int semTipo) {
        RelatorioTabela r = new RelatorioTabela();
        r.titulo = "VENDAS POR TIPO E EMBALAGEM (LITROS)";
        r.subtitulo = (f.analitico ? "Analítico (com os produtos)" : "Sintético") + " - pedidos do período";
        r.nomeArquivo = "Vendas_por_Tipo_e_Embalagem";
        r.paisagem = false;
        r.filtros.add("Período: " + DIA.format(f.ini) + " a " + DIA.format(f.fim));
        r.filtros.add("Pedidos: " + (f.situacao == ProdutosAgrupadosRepository.Situacao.FATURADOS ? "somente faturados"
                : f.situacao == ProdutosAgrupadosRepository.Situacao.NAO_FATURADOS ? "somente NÃO faturados" : "todos"));
        if (!RelatorioTabela.nv(f.produto).isEmpty()) r.filtros.add("Produto: " + f.produto.trim());
        r.coluna("Tipo / embalagem / produto", 46, false).coluna("Quantidade", 12, true).coluna("Litros", 13, true)
                .coluna("% litros", 9, true).coluna("Valor (R$)", 14, true);
        Soma geral = escreverResumo(r, porTipo, f.analitico, "TOTAL GERAL");
        r.resumo.add(new String[]{"Total de litros", litros(geral.litros)});
        for (Tipo t : porTipo.values()) r.resumo.add(new String[]{nomeTipo(t.nome), litros(t.soma.litros)});
        r.resumo.add(new String[]{"Valor total", "R$ " + RelatorioTabela.moeda(geral.valor)});
        r.notas.add("Litros = quantidade x litros de 1 unidade (barril 50 L vendido em UN = 50 L; chopp vendido em litro = 1 L). "
                + "Tipo e litros por unidade: tela \"Tipos dos produtos\" (Relatórios > Fechamento por Tipo); sem cadastro, "
                + "o tipo é achado pela descrição (CHOPP ... CLARO / PILSEN / ESCURO / VINHO / IPA...).");
        if (semTipo > 0 && !f.incluirSemTipo) {
            r.notas.add(semTipo + " item(ns) de produtos sem tipo (copos, garrafas...) ficaram fora. Marque \"Incluir produtos "
                    + "sem tipo\" para vê-los em OUTROS, ou defina o tipo em \"Tipos dos produtos\".");
        }
        if (porTipo.isEmpty()) r.notas.add("Nenhuma venda de produto com tipo no período.");
        return r;
    }


    /**
     * Escreve o resumo por TIPO e EMBALAGEM numa tabela de 5 colunas (descricao, quantidade, litros, %, valor):
     * cada tipo com as embalagens (e os produtos no analitico) e o total do tipo; o total por embalagem de todos os
     * tipos; e a linha de total. Devolve o total geral.
     */
    static Soma escreverResumo(RelatorioTabela r, Map<String, Tipo> porTipo, boolean analitico, String rotuloTotal) {
        Soma geral = new Soma();
        for (Tipo t : porTipo.values()) {
            geral.qtd = geral.qtd.add(t.soma.qtd);
            geral.litros = geral.litros.add(t.soma.litros);
            geral.valor = geral.valor.add(t.soma.valor);
            geral.un = geral.un.add(t.soma.un);
            geral.granel = geral.granel.add(t.soma.granel);
        }
        for (Tipo t : porTipo.values()) {
            r.grupo(nomeTipo(t.nome));
            for (Embalagem e : t.embalagens.values()) {
                r.linha(RelatorioTabela.Tipo.NORMAL, "   " + e.nome, qtdUn(e), litros(e.soma.litros),
                        perc(e.soma.litros, geral.litros), RelatorioTabela.moeda(e.soma.valor));
                if (analitico) {
                    for (Map.Entry<String, Soma> p : e.produtos.entrySet()) {
                        r.linha(RelatorioTabela.Tipo.NORMAL, "         " + p.getKey(), RelatorioTabela.qtd(p.getValue().qtd),
                                litros(p.getValue().litros), "", RelatorioTabela.moeda(p.getValue().valor));
                    }
                }
            }
            r.linha(RelatorioTabela.Tipo.SUBTOTAL, "Total " + nomeTipo(t.nome) + resumoEmbalagens(t), qtdTotal(t.soma),
                    litros(t.soma.litros), perc(t.soma.litros, geral.litros), RelatorioTabela.moeda(t.soma.valor));
        }
        Map<String, Embalagem> porEmb = new TreeMap<>();
        Map<String, Map<String, BigDecimal>> tiposDaEmb = new HashMap<>();
        for (Tipo t : porTipo.values()) {
            for (Map.Entry<String, Embalagem> en : t.embalagens.entrySet()) {
                Embalagem e = en.getValue();
                Embalagem tot = porEmb.computeIfAbsent(en.getKey(), k -> new Embalagem(e.nome, e.litrosUnidade));
                tot.soma.qtd = tot.soma.qtd.add(e.soma.qtd);
                tot.soma.litros = tot.soma.litros.add(e.soma.litros);
                tot.soma.valor = tot.soma.valor.add(e.soma.valor);
                tiposDaEmb.computeIfAbsent(en.getKey(), k -> new LinkedHashMap<>()).merge(nomeCurto(t.nome), e.soma.qtd, BigDecimal::add);
            }
        }
        if (!porEmb.isEmpty()) {
            r.grupo("TOTAL POR EMBALAGEM (todos os tipos)");
            for (Map.Entry<String, Embalagem> en : porEmb.entrySet()) {
                Embalagem e = en.getValue();
                StringBuilder det = new StringBuilder();
                for (Map.Entry<String, BigDecimal> x : tiposDaEmb.get(en.getKey()).entrySet()) {
                    det.append(det.length() == 0 ? "" : ", ").append(x.getKey()).append(' ').append(RelatorioTabela.qtd(x.getValue()));
                }
                r.linha(RelatorioTabela.Tipo.NORMAL, "   " + e.nome + "  (" + det + ")", qtdUn(e), litros(e.soma.litros),
                        perc(e.soma.litros, geral.litros), RelatorioTabela.moeda(e.soma.valor));
            }
        }
        r.linha(RelatorioTabela.Tipo.TOTAL, rotuloTotal, qtdTotal(geral), litros(geral.litros),
                geral.litros.signum() > 0 ? "100%" : "", RelatorioTabela.moeda(geral.valor));
        return geral;
    }

    // =====================================================================
    /** Tipo pela descricao quando o produto nao tem cadastro nem sugestao: CHOPP ... CLARO = CLARO. */
    static String tipoPelaDescricao(String descricao) {
        String d = Normalizer.normalize(descricao == null ? "" : descricao, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT);
        boolean chopp = d.contains("CHOPP") || d.contains("CHOP ");
        if (!chopp) return "";
        if (d.matches(".*\\bCLARO\\b.*")) return "CLARO";
        MapaTiposRepository.TipoProduto t = MapaTiposRepository.sugerir(descricao, "");
        return t == null ? "CHOPP" : t.tipo;
    }

    /** Nome do tipo no relatorio: PILSEN aparece como "CHOPP CLARO / PILSEN". */
    static String nomeTipo(String tipo) {
        switch (tipo) {
            case "PILSEN": case "CLARO": return "CHOPP CLARO (PILSEN)";
            case "ESCURO": return "CHOPP ESCURO";
            case "VINHO": return "CHOPP DE VINHO";
            case "IPA": return "CHOPP IPA";
            case "GOLDEN": return "CHOPP GOLDEN";
            case "WEISS": return "CHOPP WEISS";
            case "GROW": return "GROWLER";
            case "AGUA": return "ÁGUA";
            case "CHOPP": return "CHOPP (outros)";
            default: return tipo;
        }
    }

    private static String nomeCurto(String tipo) {
        String n = nomeTipo(tipo).replace("CHOPP ", "").replace(" (PILSEN)", "");
        return n.isEmpty() ? tipo : n.substring(0, 1) + n.substring(1).toLowerCase(Locale.ROOT);
    }

    /** Ordem: claro, escuro, vinho, ipa, golden..., depois os outros por nome; OUTROS no fim. */
    private static int ordemTipo(String a, String b) {
        List<String> ordem = Arrays.asList("PILSEN", "CLARO", "ESCURO", "VINHO", "IPA", "GOLDEN", "WEISS", "CHOPP", "GROW", "AGUA");
        int ia = "OUTROS".equals(a) ? 999 : ordem.indexOf(a), ib = "OUTROS".equals(b) ? 999 : ordem.indexOf(b);
        if (ia < 0) ia = 500;
        if (ib < 0) ib = 500;
        return ia != ib ? Integer.compare(ia, ib) : a.compareTo(b);
    }

    /** ", 2 barris: 50 L x1 + 40 L x1" para o total do tipo. */
    private static String resumoEmbalagens(Tipo t) {
        StringBuilder sb = new StringBuilder();
        for (Embalagem e : t.embalagens.values()) {
            if (e.litrosUnidade == null) continue;
            sb.append(sb.length() == 0 ? "" : " + ").append(RelatorioTabela.qtd(e.soma.qtd)).append(" x ")
                    .append(RelatorioTabela.qtd(e.litrosUnidade)).append(" L");
        }
        return sb.length() == 0 ? "" : "  (" + sb + ")";
    }

    /** "5 un", "10 L" ou "5 un + 10 L" (embalagens e litros a granel separados). */
    static String qtdTotal(Soma s) {
        boolean u = s.un.signum() != 0, g = s.granel.signum() != 0;
        if (u && g) return RelatorioTabela.qtd(s.un) + " un + " + RelatorioTabela.qtd(s.granel) + " L";
        if (g) return RelatorioTabela.qtd(s.granel) + " L";
        return RelatorioTabela.qtd(s.un) + " un";
    }

    private static String qtdUn(Embalagem e) {
        return RelatorioTabela.qtd(e.soma.qtd) + (e.litrosUnidade == null ? " L" : " un");
    }

    static String litros(BigDecimal l) {
        return RelatorioTabela.qtd(l) + " L";
    }

    private static String perc(BigDecimal parte, BigDecimal total) {
        if (total == null || total.signum() == 0 || parte == null) return "";
        return parte.multiply(new BigDecimal(100)).divide(total, 1, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + "%";
    }

    private static boolean isLitro(String un) {
        return un != null && un.trim().toUpperCase(Locale.ROOT).matches("L|LT|LTS|LITRO|LITROS");
    }

    private static String nvl(String s, String padrao) {
        return s == null || s.trim().isEmpty() ? padrao : s.trim();
    }
}
