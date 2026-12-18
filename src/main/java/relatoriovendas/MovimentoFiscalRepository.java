package relatoriovendas;

import java.io.File;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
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
 *  MOVIMENTO DE ESTOQUE POR NOTAS FISCAIS
 * ============================================================================
 *   ESTOQUE INICIAL (saldo do produto no 1o dia do periodo, pelo Kardex)
 *   + ENTRADAS: notas de entrada lancadas no periodo (notas_entrada / itens, qtd. em estoque)
 *   - SAIDAS NF-e  (modelo 55 AUTORIZADA, emitidas no periodo)
 *   - SAIDAS NFC-e (cupom, modelo 65 AUTORIZADA, emitidas no periodo)
 *   = ESTOQUE FINAL CALCULADO pelas notas
 *  Ao lado: o estoque do sistema no fim do periodo e a DIFERENCA (movimentos sem nota:
 *  venda sem cupom, ajustes, perdas, transferencias...). Canceladas / inutilizadas nao entram.
 *
 *  Itens de cada nota emitida (na ordem): pre-venda do caixa (pre_vendas.ID_PEDIDO),
 *  pedido ligado a nota (venda_documento_fiscal -> itens_venda), NF-e do Faturamento
 *  (fat_nota -> fat_nota_pedido -> itens_venda) e, por ultimo, o XML salvo da nota.
 * ============================================================================
 */
public class MovimentoFiscalRepository {

    public static class Filtro {
        public LocalDate ini, fim;
        public boolean analitico;
        public String produto = "", grupo = "";
        public boolean incluirSemMovimento;
    }

    static class Mov {
        Timestamp data;
        String tipo = "";          // ENTRADA | NFE | NFCE
        String numero = "", participante = "";
        BigDecimal qtd = BigDecimal.ZERO, valor = BigDecimal.ZERO;
    }

    static class Prod {
        int controle;
        String codigo = "", descricao = "", unidade = "", grupo = "";
        BigDecimal inicial = BigDecimal.ZERO, sistemaFim = BigDecimal.ZERO;
        BigDecimal ent = BigDecimal.ZERO, entV = BigDecimal.ZERO;
        BigDecimal nfe = BigDecimal.ZERO, nfeV = BigDecimal.ZERO;
        BigDecimal nfce = BigDecimal.ZERO, nfceV = BigDecimal.ZERO;
        final List<Mov> movs = new ArrayList<>();

        BigDecimal calculado() { return inicial.add(ent).subtract(nfe).subtract(nfce); }
        BigDecimal diferenca() { return sistemaFim.subtract(calculado()); }
        boolean temMovimento() { return !movs.isEmpty(); }
    }

    private int notasEntrada, notasNfe, notasNfce;
    private final List<String> semItens = new ArrayList<>();
    private int itensSemProduto;
    private boolean semKardex;

    // =====================================================================
    public RelatorioTabela gerar(Filtro f) throws Exception {
        Timestamp ini = Timestamp.valueOf(f.ini.atStartOfDay());
        Timestamp fimExcl = Timestamp.valueOf(f.fim.plusDays(1).atStartOfDay());
        Map<Integer, Prod> prods = new HashMap<>();
        try (Connection c = util.Conexao.getConexao()) {
            if (c == null) throw new Exception("Sem conexão com o banco de dados.");
            Map<Integer, Prod> cadastro = cadastro(c);
            entradas(c, ini, fimExcl, cadastro, prods);
            saidas(c, ini, fimExcl, cadastro, prods);
            if (f.incluirSemMovimento) {
                for (Prod p : cadastro.values()) prods.putIfAbsent(p.controle, p);
            }
            saldos(c, ini, fimExcl, prods);
        }
        // filtros de produto / grupo / sem movimento
        String prod = nv(f.produto).toUpperCase(Locale.ROOT), grp = nv(f.grupo).toUpperCase(Locale.ROOT);
        Map<String, Prod> ordem = new TreeMap<>();
        for (Prod p : prods.values()) {
            if (!prod.isEmpty() && !p.codigo.equalsIgnoreCase(prod) && !String.valueOf(p.controle).equals(prod)
                    && !p.descricao.toUpperCase(Locale.ROOT).contains(prod)) continue;
            if (!grp.isEmpty() && !p.grupo.toUpperCase(Locale.ROOT).contains(grp)) continue;
            if (!p.temMovimento() && (!f.incluirSemMovimento
                    || (p.inicial.signum() == 0 && p.sistemaFim.signum() == 0))) continue;
            ordem.put(p.descricao.toUpperCase(Locale.ROOT) + "|" + p.controle, p);
        }
        return montar(f, ordem);
    }

    // =====================================================================
    private RelatorioTabela montar(Filtro f, Map<String, Prod> prods) {
        RelatorioTabela r = new RelatorioTabela();
        String per = f.ini.format(RelatorioTabelaPdf.DIA) + " a " + f.fim.format(RelatorioTabelaPdf.DIA);
        r.titulo = "MOVIMENTO DE ESTOQUE POR NOTAS FISCAIS";
        r.subtitulo = (f.analitico ? "Analítico" : "Sintético") + "  -  Período: " + per;
        r.nomeArquivo = "MovimentoNotasFiscais_" + (f.analitico ? "Analitico" : "Sintetico");
        r.filtros.add("Período: " + per);
        r.filtros.add("Estoque inicial em " + f.ini.format(RelatorioTabelaPdf.DIA));
        if (!nv(f.produto).isEmpty()) r.filtros.add("Produto: " + f.produto.trim());
        if (!nv(f.grupo).isEmpty()) r.filtros.add("Grupo: " + f.grupo.trim());
        if (f.incluirSemMovimento) r.filtros.add("Inclui produtos sem nota no período");

        BigDecimal tIni = BigDecimal.ZERO, tEnt = BigDecimal.ZERO, tEntV = BigDecimal.ZERO, tNfe = BigDecimal.ZERO,
                tNfeV = BigDecimal.ZERO, tNfce = BigDecimal.ZERO, tNfceV = BigDecimal.ZERO, tSis = BigDecimal.ZERO;
        int comDiferenca = 0;
        for (Prod p : prods.values()) {
            tIni = tIni.add(p.inicial);
            tEnt = tEnt.add(p.ent);
            tEntV = tEntV.add(p.entV);
            tNfe = tNfe.add(p.nfe);
            tNfeV = tNfeV.add(p.nfeV);
            tNfce = tNfce.add(p.nfce);
            tNfceV = tNfceV.add(p.nfceV);
            tSis = tSis.add(p.sistemaFim);
            if (p.diferenca().abs().compareTo(new BigDecimal("0.0005")) > 0) comDiferenca++;
        }
        BigDecimal tCalc = tIni.add(tEnt).subtract(tNfe).subtract(tNfce);

        if (!f.analitico) {
            r.coluna("Código", 40, false).coluna("Produto", 165, false).coluna("Un", 22, false)
                    .coluna("Est. inicial", 50, true)
                    .coluna("(+) Entradas", 50, true).coluna("Vl. entradas", 56, true)
                    .coluna("(-) NF-e", 46, true).coluna("Vl. NF-e", 56, true)
                    .coluna("(-) NFC-e", 46, true).coluna("Vl. NFC-e", 56, true)
                    .coluna("(=) Est. final", 54, true).coluna("Est. sistema", 52, true).coluna("Diferença", 48, true);
            for (Prod p : prods.values()) {
                RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, p.codigo, p.descricao, p.unidade,
                        qtd(p.inicial), qtd(p.ent), moeda(p.entV), qtd(p.nfe), moeda(p.nfeV), qtd(p.nfce), moeda(p.nfceV),
                        qtd(p.calculado()), qtd(p.sistemaFim), qtd(p.diferenca()));
                l.alerta = p.diferenca().abs().compareTo(new BigDecimal("0.0005")) > 0;
            }
            if (!prods.isEmpty()) {
                r.linha(RelatorioTabela.Tipo.TOTAL, "", "TOTAL GERAL (" + prods.size() + " produtos)", "",
                        qtd(tIni), qtd(tEnt), moeda(tEntV), qtd(tNfe), moeda(tNfeV), qtd(tNfce), moeda(tNfceV),
                        qtd(tCalc), qtd(tSis), qtd(tSis.subtract(tCalc)));
            }
        } else {
            r.coluna("Data", 62, false).coluna("Documento", 78, false).coluna("Número", 52, true)
                    .coluna("Fornecedor / cliente", 210, false).coluna("(+) Entrada", 56, true)
                    .coluna("(-) Saída", 56, true).coluna("Valor (R$)", 62, true).coluna("Saldo", 60, true);
            SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm");
            for (Prod p : prods.values()) {
                r.grupo(p.codigo + " - " + p.descricao + (p.unidade.isEmpty() ? "" : "  (" + p.unidade + ")"));
                r.linha(RelatorioTabela.Tipo.SUBTOTAL, f.ini.format(RelatorioTabelaPdf.DIA), "ESTOQUE INICIAL", "", "", "", "", "",
                        qtd(p.inicial));
                p.movs.sort((a, b) -> a.data == null || b.data == null ? 0 : a.data.compareTo(b.data));
                BigDecimal saldo = p.inicial;
                for (Mov m : p.movs) {
                    boolean entrada = "ENTRADA".equals(m.tipo);
                    saldo = entrada ? saldo.add(m.qtd) : saldo.subtract(m.qtd);
                    r.linha(RelatorioTabela.Tipo.NORMAL, m.data == null ? "" : df.format(m.data),
                            entrada ? "NF entrada" : "NFE".equals(m.tipo) ? "NF-e saída" : "NFC-e (cupom)",
                            m.numero, m.participante, entrada ? qtd(m.qtd) : "", entrada ? "" : qtd(m.qtd), moeda(m.valor), qtd(saldo));
                }
                RelatorioTabela.Linha fim = r.linha(RelatorioTabela.Tipo.SUBTOTAL, f.fim.format(RelatorioTabelaPdf.DIA), "ESTOQUE FINAL", "",
                        "Sistema: " + qtd(p.sistemaFim) + "   |   Diferença: " + qtd(p.diferenca()),
                        qtd(p.ent), qtd(p.nfe.add(p.nfce)), "", qtd(p.calculado()));
                fim.alerta = p.diferenca().abs().compareTo(new BigDecimal("0.0005")) > 0;
            }
            if (!prods.isEmpty()) {
                r.linha(RelatorioTabela.Tipo.TOTAL, "", "TOTAL GERAL", "", prods.size() + " produtos   |   Inicial " + qtd(tIni),
                        qtd(tEnt), qtd(tNfe.add(tNfce)), "", qtd(tCalc));
            }
        }

        r.resumo.add(new String[]{"Estoque inicial (quantidade)", qtd(tIni)});
        r.resumo.add(new String[]{"(+) Entradas - " + notasEntrada + " nota(s)", qtd(tEnt) + "   R$ " + moeda(tEntV)});
        r.resumo.add(new String[]{"(-) Saídas NF-e - " + notasNfe + " nota(s)", qtd(tNfe) + "   R$ " + moeda(tNfeV)});
        r.resumo.add(new String[]{"(-) Saídas NFC-e (cupom) - " + notasNfce + " cupom(ns)", qtd(tNfce) + "   R$ " + moeda(tNfceV)});
        r.resumo.add(new String[]{"=TOTAL: ESTOQUE FINAL PELAS NOTAS", qtd(tCalc)});
        r.resumo.add(new String[]{"Estoque no sistema em " + f.fim.format(RelatorioTabelaPdf.DIA), qtd(tSis)});
        r.resumo.add(new String[]{"Diferença (movimentos sem nota) - " + comDiferenca + " produto(s)", qtd(tSis.subtract(tCalc))});
        r.resumo.add(new String[]{"=TOTAL DAS SAÍDAS (NF-e + NFC-e) R$", moeda(tNfeV.add(tNfceV))});

        r.notas.add("Estoque inicial e estoque do sistema: saldo do produto na data, pela ficha de estoque (Kardex). "
                + "Entradas: notas lançadas na Entrada de NF-e (data de entrada, quantidade já convertida para a unidade de estoque). "
                + "Saídas: NF-e e NFC-e AUTORIZADAS emitidas no período (canceladas, inutilizadas e rejeitadas não entram). "
                + "Diferença = estoque do sistema - estoque pelas notas (vendas sem cupom, ajustes, perdas, transferências).");
        if (semKardex) r.notas.add("ATENÇÃO: a ficha de estoque (Kardex) não existe neste banco; estoque inicial = saldo atual do cadastro.");
        if (itensSemProduto > 0) r.notas.add("ATENÇÃO: " + itensSemProduto + " item(ns) de nota sem produto cadastrado ligado não entraram.");
        if (!semItens.isEmpty()) {
            r.notas.add("ATENÇÃO: nota(s) autorizada(s) sem itens encontrados (não entraram nas saídas): "
                    + String.join(", ", semItens.size() > 30 ? semItens.subList(0, 30) : semItens)
                    + (semItens.size() > 30 ? " e mais " + (semItens.size() - 30) : "") + ".");
        }
        return r;
    }

    // =====================================================================
    // CADASTRO / SALDOS
    // =====================================================================
    /**
     * Produto citado numa nota mas fora do filtro de loja (campo produtos.loja diferente do LOJA do emitente.properties).
     * O controle e unico: busca direto e guarda no mapa, para o item nao sumir do relatorio.
     */
    private static Prod produtoDaNota(Connection c, Map<Integer, Prod> cad, Integer controle) {
        if (controle == null) return null;
        Prod p = cad.get(controle);
        if (p != null || cad.containsKey(controle)) return p;
        try {
            String col = estoque.Kardex.colunaSaldo(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT controle, codigo_produto, descricao, unidade, grupo, COALESCE("
                    + col + ",0) FROM produtos WHERE controle = ?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        p = new Prod();
                        p.controle = rs.getInt(1);
                        p.codigo = nv(rs.getString(2));
                        if (p.codigo.isEmpty() || "0".equals(p.codigo)) p.codigo = String.valueOf(p.controle);
                        p.descricao = nv(rs.getString(3));
                        if (p.descricao.isEmpty()) p.descricao = "PRODUTO " + p.controle;
                        p.unidade = nv(rs.getString(4));
                        p.grupo = nv(rs.getString(5));
                        p.sistemaFim = rs.getBigDecimal(6) == null ? BigDecimal.ZERO : rs.getBigDecimal(6);
                        p.inicial = p.sistemaFim;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Produto " + controle + ": " + e.getMessage());
        }
        cad.put(controle, p);
        return p;
    }

    private static Map<Integer, Prod> cadastro(Connection c) throws Exception {
        Map<Integer, Prod> m = new HashMap<>();
        String col = estoque.Kardex.colunaSaldo(c);
        String loja = "";
        try { fiscal.ConfigFiscal.carregar(); loja = nv(fiscal.ConfigFiscal.LOJA); } catch (Throwable ignorado) { }
        String sql = "SELECT controle, codigo_produto, descricao, unidade, grupo, COALESCE(" + col + ",0) FROM produtos"
                + (loja.matches("\\d+") ? " WHERE loja = " + loja + " OR loja IS NULL" : "");
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Prod p = new Prod();
                p.controle = rs.getInt(1);
                p.codigo = nv(rs.getString(2));
                if (p.codigo.isEmpty() || "0".equals(p.codigo)) p.codigo = String.valueOf(p.controle);
                p.descricao = nv(rs.getString(3));
                if (p.descricao.isEmpty()) p.descricao = "PRODUTO " + p.controle;
                p.unidade = nv(rs.getString(4));
                p.grupo = nv(rs.getString(5));
                p.sistemaFim = rs.getBigDecimal(6) == null ? BigDecimal.ZERO : rs.getBigDecimal(6);
                p.inicial = p.sistemaFim;     // sem Kardex: fica o saldo atual
                m.put(p.controle, p);
            }
        }
        return m;
    }

    /** Saldo em cada data pelo Kardex: ultimo movimento antes; ou o saldo anterior do 1o movimento depois. */
    private void saldos(Connection c, Timestamp ini, Timestamp fimExcl, Map<Integer, Prod> prods) {
        if (!ProdutosAgrupadosRepository.tabela(c, "estoque_movimento")) { semKardex = true; return; }
        Map<Integer, BigDecimal> naIni = saldoNaData(c, ini), noFim = saldoNaData(c, fimExcl);
        for (Prod p : prods.values()) {
            if (naIni.containsKey(p.controle)) p.inicial = naIni.get(p.controle);
            if (noFim.containsKey(p.controle)) p.sistemaFim = noFim.get(p.controle);
        }
    }

    private static Map<Integer, BigDecimal> saldoNaData(Connection c, Timestamp t) {
        Map<Integer, BigDecimal> m = new HashMap<>();
        // primeiro movimento DEPOIS da data -> saldo anterior dele
        ler(c, "SELECT m.controle, m.saldo_anterior FROM estoque_movimento m JOIN (SELECT controle, MIN(id) AS mid "
                + "FROM estoque_movimento WHERE data_hora >= ? GROUP BY controle) x ON x.mid = m.id", t, m);
        // ultimo movimento ANTES da data -> saldo posterior (tem prioridade)
        ler(c, "SELECT m.controle, m.saldo_posterior FROM estoque_movimento m JOIN (SELECT controle, MAX(id) AS mid "
                + "FROM estoque_movimento WHERE data_hora < ? GROUP BY controle) x ON x.mid = m.id", t, m);
        return m;
    }

    private static void ler(Connection c, String sql, Timestamp t, Map<Integer, BigDecimal> m) {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, t);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) if (rs.getBigDecimal(2) != null) m.put(rs.getInt(1), rs.getBigDecimal(2));
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Kardex: " + e.getMessage());
        }
    }

    // =====================================================================
    // ENTRADAS
    // =====================================================================
    private void entradas(Connection c, Timestamp ini, Timestamp fimExcl, Map<Integer, Prod> cad, Map<Integer, Prod> prods) {
        if (!ProdutosAgrupadosRepository.tabela(c, "notas_entrada")) return;
        String sql = "SELECT n.ID_NOTA_ENTRADA, n.NUMERO, n.SERIE, n.NOME_FORNECEDOR, n.CNPJ_FORNECEDOR, n.DATA_ENTRADA, "
                + "i.ID_PRODUTO, i.QTD_ESTOQUE, i.VALOR_TOTAL, i.ACAO "
                + "FROM notas_entrada n JOIN notas_entrada_itens i ON i.ID_NOTA_ENTRADA = n.ID_NOTA_ENTRADA "
                + "WHERE n.DATA_ENTRADA >= ? AND n.DATA_ENTRADA < ? ORDER BY n.DATA_ENTRADA, n.ID_NOTA_ENTRADA, i.N_ITEM";
        java.util.Set<Integer> notas = new java.util.HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, ini);
            util.DataBanco.definir(ps, 2, fimExcl);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    notas.add(rs.getInt(1));
                    if ("IGNORAR".equalsIgnoreCase(nv(rs.getString(10)))) continue;   // item nao entrou no estoque
                    Prod p = rs.getObject(7) == null ? null : produtoDaNota(c, cad, rs.getInt(7));
                    if (p == null) { itensSemProduto++; continue; }
                    Mov m = new Mov();
                    m.tipo = "ENTRADA";
                    m.data = util.DataBanco.ler(rs, 6);
                    m.numero = rs.getInt(2) + (rs.getInt(3) > 0 ? "/" + rs.getInt(3) : "");
                    String forn = nv(rs.getString(4));
                    m.participante = forn.isEmpty() ? nv(rs.getString(5)) : forn;
                    m.qtd = nz(rs.getBigDecimal(8));
                    m.valor = nz(rs.getBigDecimal(9));
                    p.movs.add(m);
                    p.ent = p.ent.add(m.qtd);
                    p.entV = p.entV.add(m.valor);
                    prods.put(p.controle, p);
                }
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Notas de entrada: " + e.getMessage());
        }
        notasEntrada = notas.size();
    }

    // =====================================================================
    // SAIDAS (NF-e / NFC-e emitidas)
    // =====================================================================
    /** Nota emitida (tambem usada pelo Mapa por Tipo de Produto). */
    static class Nota {
        int idNota, idPedido, numero, serie;
        String modelo = "", chave = "", participante = "";
        Timestamp data;
    }

    private void saidas(Connection c, Timestamp ini, Timestamp fimExcl, Map<Integer, Prod> cad, Map<Integer, Prod> prods) {
        if (!ProdutosAgrupadosRepository.tabela(c, "nfce_notas")) return;
        boolean temPed = ProdutosAgrupadosRepository.tabela(c, "pedidos_finalizados");
        boolean temFat = ProdutosAgrupadosRepository.tabela(c, "fat_nota");
        String sql = "SELECT n.ID_NOTA, n.ID_PEDIDO, n.MODELO, n.SERIE, n.NUMERO, n.CHAVE, n.DATA_EMISSAO, n.CPF_CNPJ_DEST, "
                + (temFat ? "(SELECT f.NOME_CLIENTE FROM fat_nota f WHERE f.ID_NOTA_CONTROLE = n.ID_NOTA AND f.NUMERO = n.NUMERO AND f.MODELO = n.MODELO ORDER BY f.ID_FAT DESC LIMIT 1)" : "NULL")
                + " AS NOME_FAT, "
                + (temPed ? "(SELECT cd.nome FROM pedidos_finalizados p JOIN cadastro cd ON cd.id = p.COD_CLIENTE "
                        + "WHERE p.ID_PEDIDO = n.ID_PEDIDO LIMIT 1)" : "NULL") + " AS NOME_CAD "
                + "FROM nfce_notas n WHERE n.STATUS = 'AUTORIZADA' AND n.MODELO IN ('55','65') "
                + "AND n.DATA_EMISSAO >= ? AND n.DATA_EMISSAO < ? ORDER BY n.DATA_EMISSAO, n.NUMERO";
        List<Nota> notas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, ini);
            util.DataBanco.definir(ps, 2, fimExcl);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Nota n = new Nota();
                    n.idNota = rs.getInt(1);
                    n.idPedido = rs.getInt(2);
                    n.modelo = nv(rs.getString(3));
                    n.serie = rs.getInt(4);
                    n.numero = rs.getInt(5);
                    n.chave = nv(rs.getString(6));
                    n.data = util.DataBanco.ler(rs, 7);
                    String nome = nv(rs.getString("NOME_FAT"));
                    if (nome.isEmpty()) nome = nv(rs.getString("NOME_CAD"));
                    if (nome.isEmpty()) nome = nv(rs.getString(8));
                    n.participante = nome.isEmpty() ? "CONSUMIDOR" : nome;
                    notas.add(n);
                }
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Notas emitidas: " + e.getMessage());
            return;
        }
        for (Nota n : notas) {
            boolean nfe = "55".equals(n.modelo);
            if (nfe) notasNfe++; else notasNfce++;
            List<Object[]> itens = itensDaNota(c, n);   // {controle (Integer ou null), qtd, valor}
            if (itens.isEmpty()) {
                semItens.add((nfe ? "NF-e " : "NFC-e ") + n.numero);
                continue;
            }
            for (Object[] it : itens) {
                Prod p = produtoDaNota(c, cad, (Integer) it[0]);
                if (p == null) { itensSemProduto++; continue; }
                Mov m = new Mov();
                m.tipo = nfe ? "NFE" : "NFCE";
                m.data = n.data;
                m.numero = n.numero + "/" + n.serie;
                m.participante = n.participante;
                m.qtd = (BigDecimal) it[1];
                m.valor = (BigDecimal) it[2];
                p.movs.add(m);
                if (nfe) { p.nfe = p.nfe.add(m.qtd); p.nfeV = p.nfeV.add(m.valor); }
                else { p.nfce = p.nfce.add(m.qtd); p.nfceV = p.nfceV.add(m.valor); }
                prods.put(p.controle, p);
            }
        }
    }

    /** Itens da nota emitida: {produtos.controle (ou null), quantidade, valor}. */
    List<Object[]> itensDaNota(Connection c, Nota n) {
        List<Object[]> l = new ArrayList<>();
        // 1) caixa: itens da pre-venda ligados ao pedido da nota
        if (n.idPedido > 0) {
            consultar(c, "SELECT COD_PRODUTO, QUANTIDADE, VALOR_TOTAL FROM pre_vendas WHERE ID_PEDIDO = ?", n.idPedido, l);
            if (!l.isEmpty()) return l;
        }
        // 2) nota emitida pelo pedido (painel de Pedidos Finalizados)
        if (!n.chave.isEmpty() && ProdutosAgrupadosRepository.tabela(c, "venda_documento_fiscal")) {
            consultar(c, "SELECT i.codigo_produto, i.quantidade, i.valor_total FROM venda_documento_fiscal v "
                    + "JOIN itens_venda i ON i.venda_id = v.venda_id WHERE v.chave = ?", n.chave, l);
            if (!l.isEmpty()) return l;
        }
        // 3) NF-e do Modulo de Faturamento (um ou mais pedidos)
        if (ProdutosAgrupadosRepository.tabela(c, "fat_nota")) {
            consultar(c, "SELECT i.codigo_produto, i.quantidade, i.valor_total FROM fat_nota f "
                    + "JOIN fat_nota_pedido fp ON fp.ID_FAT = f.ID_FAT JOIN itens_venda i ON i.venda_id = fp.ID_VENDA "
                    + "WHERE f.ID_NOTA_CONTROLE = ? AND f.NUMERO = " + n.numero + " AND f.STATUS = 'AUTORIZADA'", n.idNota, l);
            if (!l.isEmpty()) return l;
        }
        // 4) XML salvo da nota
        l.addAll(itensDoXml(c, n));
        return l;
    }

    /**
     * Itens do XML salvo da nota: {produtos.controle (ou null), quantidade, valor, descricao (xProd), unidade (uCom)}.
     * E o que saiu no DANFE: o Mapa por Tipo usa como conferencia quando o item da venda nao acha o produto.
     */
    List<Object[]> itensDoXml(Connection c, Nota n) {
        List<Object[]> l = new ArrayList<>();
        if (n.chave.isEmpty()) return l;
        File xml = email.EnvioEmail.xmlFiscal(n.chave, "55".equals(n.modelo) ? "nfe" : "nfce");
        if (xml == null) return l;
        try {
            org.w3c.dom.Document d = servico.XmlUtil.parse(xml);
            org.w3c.dom.NodeList dets = d.getElementsByTagNameNS("*", "det");
            if (dets.getLength() == 0) dets = d.getElementsByTagName("det");
            for (int i = 0; i < dets.getLength(); i++) {
                org.w3c.dom.Element prod = servico.XmlUtil.primeiro(dets.item(i), "prod");
                if (prod == null) continue;
                String cod = servico.XmlUtil.texto(prod, "cProd");
                l.add(new Object[]{controle(c, cod), new BigDecimal(servico.XmlUtil.texto(prod, "qCom")),
                        new BigDecimal(servico.XmlUtil.texto(prod, "vProd")), nv(servico.XmlUtil.texto(prod, "xProd")),
                        nv(servico.XmlUtil.texto(prod, "uCom"))});
            }
        } catch (Exception e) {
            System.err.println("[Relatório] XML " + xml.getName() + ": " + e.getMessage());
            l.clear();
        }
        return l;
    }

    private void consultar(Connection c, String sql, Object chave, List<Object[]> l) {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    l.add(new Object[]{controle(c, nv(rs.getString(1))), nz(rs.getBigDecimal(2)), nz(rs.getBigDecimal(3))});
                }
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Itens da nota: " + e.getMessage());
        }
    }

    private final Map<String, Integer> cacheControle = new HashMap<>();

    /** Codigo gravado na venda/nota -> produtos.controle (o PDV grava o controle; senao, codigo_produto). */
    private Integer controle(Connection c, String cod) {
        String k = nv(cod).replaceAll("[^0-9]", "");
        if (k.isEmpty()) return null;
        if (cacheControle.containsKey(k)) return cacheControle.get(k);
        Integer r = null;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE((SELECT controle FROM produtos WHERE controle = ?), "
                        + "(SELECT MIN(controle) FROM produtos WHERE codigo_produto = ?))")) {
            ps.setLong(1, Long.parseLong(k));
            ps.setLong(2, Long.parseLong(k));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getObject(1) != null) r = rs.getInt(1);
            }
        } catch (Exception e) {
            System.err.println("[Relatório] Código " + cod + ": " + e.getMessage());
        }
        cacheControle.put(k, r);
        return r;
    }
}
