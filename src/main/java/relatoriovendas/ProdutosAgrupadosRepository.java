package relatoriovendas;

import faturamento.FaturamentoRepository;
import faturamento.PedidoFat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static relatoriovendas.RelatorioTabela.moeda;
import static relatoriovendas.RelatorioTabela.nv;
import static relatoriovendas.RelatorioTabela.nz;
import static relatoriovendas.RelatorioTabela.qtd;

/**
 * ============================================================================
 *  PRODUTOS AGRUPADOS - VENDAS (tudo que gerou pedido)
 * ============================================================================
 *  Fonte: vendas + itens_venda (todos os pedidos, a vista e crediario; cancelados ficam fora).
 *  Faturado ou nao: a mesma regra do Modulo de Faturamento (NF-e do Faturamento, NF-e/NFC-e
 *  emitida pelo pedido ou no caixa, notas_fiscais, marcacao manual). Documento CANCELADO
 *  na SEFAZ conta como NAO faturado.
 *   - Sintetico: um produto por linha (quantidade/valor total, faturado e nao faturado).
 *   - Analitico: cada produto com os pedidos e, na frente, se o pedido foi faturado.
 * ============================================================================
 */
public class ProdutosAgrupadosRepository {

    public enum Situacao { TODOS, FATURADOS, NAO_FATURADOS }

    public static class Filtro {
        public LocalDate ini, fim;
        public boolean analitico;
        public int idCliente;            // 0 = todos
        public String produto = "";      // codigo ou parte da descricao
        public String grupo = "";        // parte do grupo
        public Situacao situacao = Situacao.TODOS;
    }

    /** Situacao fiscal de um pedido. */
    static class Fiscal {
        boolean faturado;
        String texto = "NÃO";
        String documento = "";
    }

    static class Item {
        long pedido;
        java.sql.Timestamp data;
        String cliente = "";
        String chave = "", codigo = "", descricao = "", unidade = "";
        BigDecimal qtd = BigDecimal.ZERO, unit = BigDecimal.ZERO, total = BigDecimal.ZERO;
        Fiscal fiscal;
    }

    static class Grupo {
        String codigo = "", descricao = "", unidade = "";
        final List<Item> itens = new ArrayList<>();
        BigDecimal qtd = BigDecimal.ZERO, total = BigDecimal.ZERO, qtdFat = BigDecimal.ZERO, valFat = BigDecimal.ZERO;
        final java.util.Set<Long> pedidos = new java.util.HashSet<>();
    }

    // =====================================================================
    public RelatorioTabela gerar(Filtro f) throws Exception {
        Map<String, Grupo> grupos = new TreeMap<>();
        for (Item it : itensFiltrados(f)) {
            Grupo g = grupos.computeIfAbsent(it.descricao.toUpperCase(Locale.ROOT) + "|" + it.chave, k -> {
                Grupo n = new Grupo();
                n.codigo = it.codigo;
                n.descricao = it.descricao;
                n.unidade = it.unidade;
                return n;
            });
            g.itens.add(it);
            g.pedidos.add(it.pedido);
            g.qtd = g.qtd.add(it.qtd);
            g.total = g.total.add(it.total);
            if (it.fiscal.faturado) {
                g.qtdFat = g.qtdFat.add(it.qtd);
                g.valFat = g.valFat.add(it.total);
            }
        }
        return montar(f, grupos);
    }

    /**
     * Itens de todos os pedidos do periodo (cancelados fora), com a situacao fiscal de cada pedido e ja filtrados
     * por situacao / produto / grupo. Usado aqui e no relatorio de Vendas por Tipo e Embalagem.
     */
    List<Item> itensFiltrados(Filtro f) throws Exception {
        // 1) pedidos do periodo com a situacao fiscal (regra do Faturamento)
        FaturamentoRepository.Filtro ff = new FaturamentoRepository.Filtro();
        ff.idCliente = f.idCliente;
        ff.dataInicial = f.ini;
        ff.dataFinal = f.fim;
        ff.somenteCrediario = false;
        ff.semDocumento = true;
        ff.comDocumento = true;
        ff.aReceber = true;
        ff.pagos = true;
        ff.limite = 200_000;
        List<PedidoFat> pedidos = new FaturamentoRepository().listarPedidos(ff);

        Map<Long, PedidoFat> porId = new LinkedHashMap<>();
        for (PedidoFat p : pedidos) porId.put(p.idVenda, p);
        Map<Long, Fiscal> fiscal = new HashMap<>();
        try (Connection c = util.Conexao.getConexao()) {
            Map<Long, String> canceladas = documentosCancelados(c, porId.keySet());
            for (PedidoFat p : pedidos) fiscal.put(p.idVenda, situacao(p, canceladas.get(p.idVenda)));

            // 2) itens dos pedidos
            List<Item> itens = itens(c, porId, fiscal);

            // 3) filtros de produto / grupo / situacao
            String prod = nv(f.produto).toUpperCase(Locale.ROOT), grp = nv(f.grupo).toUpperCase(Locale.ROOT);
            Map<String, String> grupoDoProduto = grupoDosProdutos(c, grp.isEmpty() ? null : grp);
            List<Item> l = new ArrayList<>();
            for (Item it : itens) {
                if (f.situacao == Situacao.FATURADOS && !it.fiscal.faturado) continue;
                if (f.situacao == Situacao.NAO_FATURADOS && it.fiscal.faturado) continue;
                if (!prod.isEmpty() && !it.codigo.toUpperCase(Locale.ROOT).equals(prod)
                        && !it.descricao.toUpperCase(Locale.ROOT).contains(prod)) continue;
                if (!grp.isEmpty() && !grupoDoProduto.containsKey(it.chave)) continue;
                l.add(it);
            }
            return l;
        }
    }

    // =====================================================================
    private RelatorioTabela montar(Filtro f, Map<String, Grupo> grupos) {
        RelatorioTabela r = new RelatorioTabela();
        r.titulo = "PRODUTOS AGRUPADOS - VENDAS";
        r.subtitulo = (f.analitico ? "Analítico" : "Sintético") + "  -  Período: "
                + f.ini.format(RelatorioTabelaPdf.DIA) + " a " + f.fim.format(RelatorioTabelaPdf.DIA);
        r.nomeArquivo = "ProdutosAgrupados_" + (f.analitico ? "Analitico" : "Sintetico");
        r.filtros.add("Período: " + f.ini.format(RelatorioTabelaPdf.DIA) + " a " + f.fim.format(RelatorioTabelaPdf.DIA));
        r.filtros.add("Pedidos: " + (f.situacao == Situacao.FATURADOS ? "somente faturados"
                : f.situacao == Situacao.NAO_FATURADOS ? "somente NÃO faturados" : "todos"));
        if (f.idCliente > 0) r.filtros.add("Cliente: " + f.idCliente);
        if (!nv(f.produto).isEmpty()) r.filtros.add("Produto: " + f.produto.trim());
        if (!nv(f.grupo).isEmpty()) r.filtros.add("Grupo: " + f.grupo.trim());

        BigDecimal tQtd = BigDecimal.ZERO, tVal = BigDecimal.ZERO, tQtdFat = BigDecimal.ZERO, tValFat = BigDecimal.ZERO;
        java.util.Set<Long> todosPedidos = new java.util.HashSet<>(), pedidosFat = new java.util.HashSet<>();
        for (Grupo g : grupos.values()) {
            tQtd = tQtd.add(g.qtd);
            tVal = tVal.add(g.total);
            tQtdFat = tQtdFat.add(g.qtdFat);
            tValFat = tValFat.add(g.valFat);
            for (Item it : g.itens) {
                todosPedidos.add(it.pedido);
                if (it.fiscal.faturado) pedidosFat.add(it.pedido);
            }
        }

        if (!f.analitico) {
            r.coluna("Código", 48, false).coluna("Produto", 190, false).coluna("Un", 24, false)
                    .coluna("Pedidos", 40, true).coluna("Qtde total", 52, true).coluna("Valor total", 62, true)
                    .coluna("Qtde faturada", 54, true).coluna("Valor faturado", 62, true)
                    .coluna("Qtde não fat.", 54, true).coluna("Valor não fat.", 62, true);
            for (Grupo g : grupos.values()) {
                RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, g.codigo, g.descricao, g.unidade,
                        String.valueOf(g.pedidos.size()), qtd(g.qtd), moeda(g.total), qtd(g.qtdFat), moeda(g.valFat),
                        qtd(g.qtd.subtract(g.qtdFat)), moeda(g.total.subtract(g.valFat)));
                l.alerta = g.valFat.compareTo(g.total) < 0 && g.valFat.signum() == 0;
            }
            if (!grupos.isEmpty()) {
                r.linha(RelatorioTabela.Tipo.TOTAL, "", "TOTAL GERAL (" + grupos.size() + " produtos)", "",
                        String.valueOf(todosPedidos.size()), qtd(tQtd), moeda(tVal), qtd(tQtdFat), moeda(tValFat),
                        qtd(tQtd.subtract(tQtdFat)), moeda(tVal.subtract(tValFat)));
            }
        } else {
            r.coluna("Pedido", 46, true).coluna("Data", 62, false).coluna("Cliente", 190, false)
                    .coluna("Qtde", 46, true).coluna("Vl. unit.", 52, true).coluna("Total", 58, true)
                    .coluna("Faturado", 52, false).coluna("Documento fiscal", 150, false);
            SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm");
            for (Grupo g : grupos.values()) {
                r.grupo((g.codigo.isEmpty() ? "" : g.codigo + " - ") + g.descricao + (g.unidade.isEmpty() ? "" : "  (" + g.unidade + ")"));
                g.itens.sort((a, b) -> a.data == null || b.data == null ? Long.compare(a.pedido, b.pedido)
                        : a.data.compareTo(b.data) != 0 ? a.data.compareTo(b.data) : Long.compare(a.pedido, b.pedido));
                for (Item it : g.itens) {
                    RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, String.valueOf(it.pedido),
                            it.data == null ? "" : df.format(it.data), it.cliente, qtd(it.qtd), moeda(it.unit), moeda(it.total),
                            it.fiscal.texto, it.fiscal.documento);
                    l.alerta = !it.fiscal.faturado;
                }
                r.linha(RelatorioTabela.Tipo.SUBTOTAL, "", "", "Subtotal: " + g.pedidos.size() + " pedido(s)",
                        qtd(g.qtd), "", moeda(g.total), "", "Faturado R$ " + moeda(g.valFat)
                                + "  |  Não fat. R$ " + moeda(g.total.subtract(g.valFat)));
            }
            if (!grupos.isEmpty()) {
                r.linha(RelatorioTabela.Tipo.TOTAL, "", "", "TOTAL GERAL (" + grupos.size() + " produtos)", qtd(tQtd), "",
                        moeda(tVal), "", "Faturado R$ " + moeda(tValFat) + "  |  Não fat. R$ " + moeda(tVal.subtract(tValFat)));
            }
        }

        r.resumo.add(new String[]{"Pedidos no relatório", String.valueOf(todosPedidos.size())});
        r.resumo.add(new String[]{"   Faturados", String.valueOf(pedidosFat.size())});
        r.resumo.add(new String[]{"   Não faturados", String.valueOf(todosPedidos.size() - pedidosFat.size())});
        r.resumo.add(new String[]{"Produtos diferentes", String.valueOf(grupos.size())});
        r.resumo.add(new String[]{"Valor faturado (R$)", moeda(tValFat)});
        r.resumo.add(new String[]{"Valor NÃO faturado (R$)", moeda(tVal.subtract(tValFat))});
        r.resumo.add(new String[]{"=TOTAL VENDIDO (R$)", moeda(tVal)});
        r.notas.add("Valores pelos itens dos pedidos (itens_venda). Pedidos cancelados não entram. "
                + "Faturado = pedido com NF-e / NFC-e autorizada (Faturamento, emitida pelo pedido ou no caixa) ou marcado como faturado; "
                + "documento cancelado na SEFAZ conta como NÃO faturado.");
        return r;
    }

    // =====================================================================
    private static Fiscal situacao(PedidoFat p, String cancelada) {
        Fiscal s = new Fiscal();
        String d = nv(p.documento);
        if (cancelada != null) {
            s.texto = "NÃO";
            s.documento = cancelada + " CANCELADA";
        } else if (d.isEmpty()) {
            s.texto = "NÃO";
        } else if (d.toLowerCase(Locale.ROOT).contains("troca")) {
            s.texto = "TROCA";
            s.documento = "Troca - sem efeito fiscal";
        } else if (d.contains("(conferir)")) {
            s.texto = "CONFERIR";
            s.documento = d.replace(" (conferir)", "");
        } else {
            s.faturado = true;
            s.texto = "SIM";
            s.documento = d;
        }
        return s;
    }

    /**
     * Documento ligado ao pedido (venda_documento_fiscal) que foi CANCELADO depois:
     * o Faturamento ainda considera o vinculo, mas para o relatorio o pedido nao esta faturado.
     */
    private static Map<Long, String> documentosCancelados(Connection c, java.util.Collection<Long> ids) {
        Map<Long, String> m = new HashMap<>();
        if (ids.isEmpty() || !tabela(c, "venda_documento_fiscal") || !tabela(c, "nfce_notas")) return m;
        List<Long> todos = new ArrayList<>(ids);
        for (int ini = 0; ini < todos.size(); ini += 500) {
            List<Long> bloco = todos.subList(ini, Math.min(todos.size(), ini + 500));
            String sql = "SELECT v.venda_id, v.modelo, v.numero, "
                    + " (SELECT COUNT(*) FROM venda_documento_fiscal v2 JOIN nfce_notas n2 ON n2.CHAVE = v2.chave "
                    + "   WHERE v2.venda_id = v.venda_id AND n2.STATUS = 'AUTORIZADA') AS ativos "
                    + "FROM venda_documento_fiscal v JOIN nfce_notas n ON n.CHAVE = v.chave "
                    + "WHERE n.STATUS = 'CANCELADA' AND v.venda_id IN (" + marcadores(bloco.size()) + ")";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                for (Long id : bloco) ps.setLong(i++, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (rs.getInt("ativos") > 0) continue;   // cancelou um, mas tem outro autorizado
                        m.put(rs.getLong(1), ("55".equals(nv(rs.getString(2))) ? "NF-e " : "NFC-e ") + rs.getInt(3));
                    }
                }
            } catch (Exception e) {
                System.err.println("[Relatório] Documentos cancelados: " + e.getMessage());
            }
        }
        return m;
    }

    private static List<Item> itens(Connection c, Map<Long, PedidoFat> pedidos, Map<Long, Fiscal> fiscal) throws Exception {
        List<Item> l = new ArrayList<>();
        if (pedidos.isEmpty()) return l;
        List<Long> ids = new ArrayList<>(pedidos.keySet());
        Map<String, String[]> porCodigo = new HashMap<>();
        for (int ini = 0; ini < ids.size(); ini += 500) {
            List<Long> bloco = ids.subList(ini, Math.min(ids.size(), ini + 500));
            String sql = "SELECT i.venda_id, i.codigo_produto, i.quantidade, i.valor_unitario, i.valor_total, "
                    + "p.controle, p.codigo_produto AS cod_cad, p.descricao, p.unidade "
                    + "FROM itens_venda i LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) "
                    + "WHERE i.venda_id IN (" + marcadores(bloco.size()) + ") ORDER BY i.venda_id, i.id";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (int i = 0; i < bloco.size(); i++) ps.setLong(i + 1, bloco.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Item it = new Item();
                        it.pedido = rs.getLong(1);
                        PedidoFat p = pedidos.get(it.pedido);
                        it.data = p.data;
                        it.cliente = (p.idCliente > 0 ? p.idCliente + " - " : "") + nv(p.nomeCliente);
                        it.fiscal = fiscal.get(it.pedido);
                        String cod = nv(rs.getString(2));
                        it.qtd = nz(rs.getBigDecimal(3));
                        it.unit = nz(rs.getBigDecimal(4));
                        it.total = nz(rs.getBigDecimal(5));
                        if (rs.getObject(6) != null) {
                            it.chave = "C" + rs.getInt(6);
                            it.codigo = String.valueOf(rs.getInt(6));
                            it.descricao = nv(rs.getString(8));
                            it.unidade = nv(rs.getString(9));
                        } else {
                            String[] cad = porCodigo.computeIfAbsent(cod, k -> produtoPorCodigo(c, k));
                            if (cad != null) {
                                it.chave = "C" + cad[0];
                                it.codigo = cad[0];
                                it.descricao = cad[1];
                                it.unidade = cad[2];
                            } else {
                                it.chave = "X" + cod;
                                it.codigo = cod;
                                it.descricao = "PRODUTO " + cod + " (não cadastrado)";
                            }
                        }
                        if (it.descricao.isEmpty()) it.descricao = "PRODUTO " + it.codigo;
                        l.add(it);
                    }
                }
            }
        }
        return l;
    }

    private static String[] produtoPorCodigo(Connection c, String codigo) {
        if (codigo.isEmpty()) return null;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT controle, descricao, unidade FROM produtos WHERE codigo_produto = ? ORDER BY controle LIMIT 1")) {
            ps.setString(1, codigo);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new String[]{String.valueOf(rs.getInt(1)), nv(rs.getString(2)), nv(rs.getString(3))};
            }
        } catch (Exception ignorado) { }
        return null;
    }

    /** Produtos (chave "C"+controle) cujo grupo contem o texto. null = sem filtro. */
    private static Map<String, String> grupoDosProdutos(Connection c, String grupo) {
        Map<String, String> m = new HashMap<>();
        if (grupo == null) return m;
        try (PreparedStatement ps = c.prepareStatement("SELECT controle, grupo FROM produtos WHERE UPPER(grupo) LIKE ?")) {
            ps.setString(1, "%" + grupo + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put("C" + rs.getInt(1), nv(rs.getString(2)));
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Grupo: " + e.getMessage());
        }
        return m;
    }

    static String marcadores(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(i > 0 ? "," : "").append('?');
        return sb.toString();
    }

    static boolean tabela(Connection c, String nome) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, nome);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        } catch (Exception e) {
            return false;
        }
    }
}
