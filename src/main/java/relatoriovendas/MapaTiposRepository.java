package relatoriovendas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static relatoriovendas.RelatorioTabela.moeda;
import static relatoriovendas.RelatorioTabela.nv;
import static relatoriovendas.RelatorioTabela.nz;
import static relatoriovendas.RelatorioTabela.qtd;

/**
 * ============================================================================
 *  MAPA POR TIPO DE PRODUTO (LITROS)  -  fechamento fiscal do mes
 * ============================================================================
 *   SALDO DO MES ANTERIOR (por tipo)
 *   + NF-E FABRICA : notas de entrada do periodo (cada nota uma linha, litros por tipo)
 *   - NF-E LOJA    : NF-e (modelo 55) emitidas - autorizadas e CANCELADAS (canceladas com zero)
 *   - SAIDA CUPOM  : NFC-e (modelo 65) autorizadas (por dia, ou cupom a cupom no analitico)
 *   = SALDO DO MES (por tipo)
 *
 *  Tipo de cada produto: tabela mapa_tipo_produto (tela "Tipos dos produtos"). Sem cadastro,
 *  o tipo e sugerido pela descricao (CHOPP ... PILSEN / ESCURO / VINHO / IPA / GOLDEN,
 *  GROWLER, AGUA). Produto sem tipo nao entra no mapa (garrafas, copos...).
 *  Litros = quantidade x litros por unidade (unidade L/LT = 1; "BARRIL 50L" em UN = 50).
 *
 *  Saldo inicial: tabela mapa_tipo_saldo (mes, tipo, litros). Mes sem saldo gravado = saldo
 *  gravado mais recente + movimento dos meses seguintes (calculado), ate o mes do relatorio.
 * ============================================================================
 */
public class MapaTiposRepository {

    /** Tipos padrao, na ordem das colunas (os criados pelo usuario vem depois). */
    public static final String[] TIPOS_PADRAO = {"PILSEN", "ESCURO", "VINHO", "IPA", "GROW", "AGUA", "GOLDEN"};

    public static class Filtro {
        public LocalDate ini, fim;
        public boolean analitico;
        /** Percentual de impostos sobre o valor das NF-e da loja (0 = nao mostra). */
        public BigDecimal percImpostos = new BigDecimal("4.50");
    }

    /** Tipo de um produto (gravado ou sugerido). */
    public static class TipoProduto {
        public int controle;
        public String codigo = "", descricao = "", unidade = "";
        public String tipo = "";
        public BigDecimal litros = BigDecimal.ONE;
        /** true = veio da tabela mapa_tipo_produto; false = sugestao automatica. */
        public boolean gravado;
    }

    /** Uma linha do mapa (nota de entrada, NF-e, dia ou cupom). */
    static class Doc {
        String numero = "", nome = "";
        Timestamp data;
        boolean cancelada;
        BigDecimal valor = BigDecimal.ZERO;
        final Map<String, BigDecimal> litros = new HashMap<>();

        void soma(String tipo, BigDecimal l) { litros.merge(tipo, l, BigDecimal::add); }
        BigDecimal total() { BigDecimal t = BigDecimal.ZERO; for (BigDecimal v : litros.values()) t = t.add(v); return t; }
    }

    /** Movimento de um periodo, ja em litros por tipo. */
    static class Movimento {
        final List<Doc> fabrica = new ArrayList<>(), loja = new ArrayList<>(), cupom = new ArrayList<>();
        int itensSemTipo, notasSemItens;
        final Set<String> produtosSemTipo = new LinkedHashSet<>();
        final List<String> semItens = new ArrayList<>();
        /** Itens de NF-e / NFC-e que nao acharam produto nem pela descricao (nao entraram). */
        final Set<String> naoReconhecidos = new LinkedHashSet<>();
        /** Notas cujos itens vieram do XML (o item da venda nao achou o produto). */
        final List<String> peloXml = new ArrayList<>();
        /** Itens de NOTA DE ENTRADA que ficaram fora (sem tipo / nao reconhecidos): "NF numero - descricao". */
        final Set<String> entradaForaDoMapa = new LinkedHashSet<>();

        Map<String, BigDecimal> saldoFinal(Map<String, BigDecimal> inicial) {
            Map<String, BigDecimal> s = new HashMap<>(inicial);
            for (Doc d : fabrica) d.litros.forEach((t, v) -> s.merge(t, v, BigDecimal::add));
            for (Doc d : loja) d.litros.forEach((t, v) -> s.merge(t, v.negate(), BigDecimal::add));
            for (Doc d : cupom) d.litros.forEach((t, v) -> s.merge(t, v.negate(), BigDecimal::add));
            return s;
        }
    }

    private Map<Integer, TipoProduto> tipos;
    private final MovimentoFiscalRepository notas = new MovimentoFiscalRepository();
    private String origemSaldo = "";

    // =====================================================================
    //  RELATORIO
    // =====================================================================
    public RelatorioTabela gerar(Filtro f) throws Exception {
        Timestamp ini = Timestamp.valueOf(f.ini.atStartOfDay());
        Timestamp fimExcl = Timestamp.valueOf(f.fim.plusDays(1).atStartOfDay());
        Movimento mov;
        Map<String, BigDecimal> inicial;
        try (Connection c = util.Conexao.getConexao()) {
            if (c == null) throw new Exception("Sem conexão com o banco de dados.");
            criarTabelas(c);
            tipos = tiposProdutos(c);
            origemSaldo = "";
            inicial = saldoNaData(c, f.ini);
            difSaldoInformado = diferencaSaldoInformado(c, YearMonth.from(f.ini));
            mov = movimento(c, ini, fimExcl, f.analitico);
        }
        return montar(f, inicial, mov);
    }

    private List<String> difSaldoInformado = new ArrayList<>();

    private RelatorioTabela montar(Filtro f, Map<String, BigDecimal> inicial, Movimento mov) {
        List<String> cols = colunas(inicial, mov);
        RelatorioTabela r = new RelatorioTabela();
        String per = f.ini.format(RelatorioTabelaPdf.DIA) + " a " + f.fim.format(RelatorioTabelaPdf.DIA);
        YearMonth mes = YearMonth.from(f.ini);
        String nomeMes = nomeMes(mes), nomeAnt = nomeMes(mes.minusMonths(1));
        boolean mesInteiro = f.ini.getDayOfMonth() == 1 && f.fim.equals(mes.atEndOfMonth());
        r.titulo = "FECHAMENTO FISCAL POR TIPO DE PRODUTO (LITROS)";
        r.subtitulo = (mesInteiro ? nomeMes + " " + mes.getYear() : "Período: " + per)
                + (f.analitico ? "  -  cupons detalhados" : "");
        r.nomeArquivo = "Fechamento_Tipos_" + mes;
        r.filtros.add("Período: " + per);
        r.filtros.add("Saldo inicial: " + origemSaldo);

        r.coluna("Nº", 18, true).coluna("NF-e", 38, true).coluna("Fornecedor / cliente", 150, false);
        for (String t : cols) r.coluna(t, 42, true);
        r.coluna("TOTAL (L)", 50, true).coluna("Valor R$", 58, true);

        String saldoIniRot = f.ini.getDayOfMonth() == 1 ? "SALDO " + nomeAnt : "SALDO EM " + f.ini.format(RelatorioTabelaPdf.DIA);

        // ---------------- NF-E FABRICA ----------------
        r.grupo("NF-E FÁBRICA (entradas)");
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, linha(cols, "", "", saldoIniRot, inicial, null));
        int n = 0;
        Map<String, BigDecimal> tFab = new HashMap<>(inicial);
        BigDecimal vFab = BigDecimal.ZERO;
        for (Doc d : mov.fabrica) {
            r.linha(RelatorioTabela.Tipo.NORMAL, linha(cols, String.valueOf(++n), d.numero, d.nome, d.litros, d.valor));
            d.litros.forEach((t, v) -> tFab.merge(t, v, BigDecimal::add));
            vFab = vFab.add(d.valor);
        }
        if (mov.fabrica.isEmpty()) r.linha(RelatorioTabela.Tipo.NORMAL, "", "", "Nenhuma nota de entrada com estes produtos");
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, linha(cols, "", "", "SALDO + ENTRADAS", tFab, vFab));

        // ---------------- NF-E LOJA ----------------
        r.grupo("NF-E LOJA (saídas)");
        n = 0;
        Map<String, BigDecimal> tLoja = new HashMap<>();
        BigDecimal vLoja = BigDecimal.ZERO;
        int canceladas = 0;
        for (Doc d : mov.loja) {
            RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL,
                    linha(cols, String.valueOf(++n), d.numero, d.cancelada ? "CANCELADA" : d.nome, d.litros, d.cancelada ? null : d.valor));
            if (d.cancelada) { l.alerta = true; canceladas++; continue; }
            d.litros.forEach((t, v) -> tLoja.merge(t, v, BigDecimal::add));
            vLoja = vLoja.add(d.valor);
        }
        if (mov.loja.isEmpty()) r.linha(RelatorioTabela.Tipo.NORMAL, "", "", "Nenhuma NF-e emitida no período");
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, linha(cols, "", "", "TOTAL NF-E LOJA", tLoja, vLoja));
        BigDecimal imp = BigDecimal.ZERO;
        if (f.percImpostos != null && f.percImpostos.signum() > 0) {
            imp = vLoja.multiply(f.percImpostos).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            String[] li = new String[r.colunas.size()];
            li[2] = "IMPOSTOS " + qtd(f.percImpostos) + "% sobre R$ " + moeda(vLoja);
            li[li.length - 1] = moeda(imp);
            r.linha(RelatorioTabela.Tipo.SUBTOTAL, li);
        }

        // ---------------- SAIDA CUPOM ----------------
        r.grupo("SAÍDA CUPOM (NFC-e)" + (f.analitico ? "" : " - por dia"));
        n = 0;
        Map<String, BigDecimal> tCup = new HashMap<>();
        BigDecimal vCup = BigDecimal.ZERO;
        for (Doc d : mov.cupom) {
            r.linha(RelatorioTabela.Tipo.NORMAL, linha(cols, String.valueOf(++n), d.numero, d.nome, d.litros, d.valor));
            d.litros.forEach((t, v) -> tCup.merge(t, v, BigDecimal::add));
            vCup = vCup.add(d.valor);
        }
        if (mov.cupom.isEmpty()) r.linha(RelatorioTabela.Tipo.NORMAL, "", "", "Nenhum cupom com estes produtos");
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, linha(cols, "", "", "TOTAL CUPOM", tCup, vCup));

        // ---------------- SALDO ----------------
        Map<String, BigDecimal> fim = mov.saldoFinal(inicial);
        String saldoFimRot = mesInteiro ? "SALDO " + nomeMes : "SALDO EM " + f.fim.format(RelatorioTabelaPdf.DIA);
        r.linha(RelatorioTabela.Tipo.TOTAL, linha(cols, "", "", saldoFimRot, fim, null));

        // ---------------- RESUMO ----------------
        for (String t : cols) {
            r.resumo.add(new String[]{t, qtd(nz(inicial.get(t))) + " + " + qtd(nz(tFab.get(t)).subtract(nz(inicial.get(t))))
                    + " - " + qtd(nz(tLoja.get(t))) + " - " + qtd(nz(tCup.get(t))) + " = " + qtd(nz(fim.get(t)))});
        }
        r.resumo.add(new String[]{"=" + saldoFimRot + " (TOTAL LITROS)", qtd(soma(fim, cols))});
        r.resumo.add(new String[]{"Notas de entrada", String.valueOf(mov.fabrica.size())});
        r.resumo.add(new String[]{"NF-e loja (canceladas)", (mov.loja.size() - canceladas) + " (" + canceladas + ")"});
        r.resumo.add(new String[]{"Valor NF-e loja R$", moeda(vLoja)});
        if (imp.signum() > 0) r.resumo.add(new String[]{"=IMPOSTOS " + qtd(f.percImpostos) + "% R$", moeda(imp)});

        r.notas.add("Saldo = saldo do mês anterior + NF-e fábrica (entradas) - NF-e loja - cupons (NFC-e). "
                + "Só notas autorizadas entram nos litros; NF-e cancelada aparece na lista com zero. "
                + "Litros = quantidade x litros por unidade do produto (tela \"Tipos dos produtos\").");
        r.notas.add("Saldo inicial: " + origemSaldo + ".");
        if (!difSaldoInformado.isEmpty()) {
            r.notas.add("ATENÇÃO: o saldo inicial de " + nomeMes + "/" + mes.getYear()
                    + " foi INFORMADO À MÃO e é diferente do saldo final de " + nomeAnt + " (" + String.join("; ", difSaldoInformado)
                    + "). Para o inicial ser o final do mês anterior, abra \"Saldo inicial do mês...\" em " + mes.format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy"))
                    + " e clique em \"Apagar (voltar a calcular)\".");
        }
        if (!mov.produtosSemTipo.isEmpty()) {
            List<String> l = new ArrayList<>(mov.produtosSemTipo);
            r.notas.add("Produtos com nota no período e SEM TIPO (não entraram): "
                    + String.join(", ", l.size() > 15 ? l.subList(0, 15) : l) + (l.size() > 15 ? " e mais " + (l.size() - 15) : "")
                    + ". Defina o tipo em \"Tipos dos produtos\" se for chopp.");
        }
        if (!mov.entradaForaDoMapa.isEmpty()) {
            List<String> l = new ArrayList<>(mov.entradaForaDoMapa);
            r.notas.add("ATENÇÃO: itens de NOTAS DE ENTRADA fora do relatório (produto sem tipo ou descrição não reconhecida): "
                    + String.join("; ", l.size() > 15 ? l.subList(0, 15) : l) + (l.size() > 15 ? " e mais " + (l.size() - 15) : "")
                    + ". Se for chopp, defina o tipo em \"Tipos dos produtos\" (ex.: WEISS, RED ALE) e gere de novo. Garrafas e copos podem ser ignorados.");
        }
        if (!mov.semItens.isEmpty()) {
            r.notas.add("ATENÇÃO: nota(s) sem itens encontrados: " + String.join(", ", mov.semItens) + ".");
        }
        if (!mov.naoReconhecidos.isEmpty()) {
            List<String> l = new ArrayList<>(mov.naoReconhecidos);
            r.notas.add("ATENÇÃO: itens de nota sem produto no cadastro (não entraram nos litros): "
                    + String.join(", ", l.size() > 15 ? l.subList(0, 15) : l) + (l.size() > 15 ? " e mais " + (l.size() - 15) : "") + ".");
        }
        if (!mov.peloXml.isEmpty()) {
            r.notas.add("Itens conferidos pelo XML da nota (o item da venda não achou o produto): "
                    + String.join(", ", mov.peloXml.size() > 20 ? mov.peloXml.subList(0, 20) : mov.peloXml) + ".");
        }
        return r;
    }

    private static String[] linha(List<String> cols, String n, String doc, String nome, Map<String, BigDecimal> litros, BigDecimal valor) {
        String[] c = new String[3 + cols.size() + 2];
        c[0] = n;
        c[1] = doc;
        c[2] = nome;
        BigDecimal t = BigDecimal.ZERO;
        for (int i = 0; i < cols.size(); i++) {
            BigDecimal v = litros.get(cols.get(i));
            c[3 + i] = v == null || v.signum() == 0 ? "" : qtd(v);
            if (v != null) t = t.add(v);
        }
        c[3 + cols.size()] = qtd(t);
        c[4 + cols.size()] = valor == null ? "" : moeda(valor);
        return c;
    }

    private static BigDecimal soma(Map<String, BigDecimal> m, List<String> cols) {
        BigDecimal t = BigDecimal.ZERO;
        for (String c : cols) t = t.add(nz(m.get(c)));
        return t;
    }

    /** Colunas: tipos padrao + tipos cadastrados + tipos com movimento/saldo. */
    private List<String> colunas(Map<String, BigDecimal> inicial, Movimento mov) {
        Set<String> s = new LinkedHashSet<>();
        for (String t : TIPOS_PADRAO) s.add(t);
        Set<String> extra = new java.util.TreeSet<>();
        for (TipoProduto t : tipos.values()) if (!t.tipo.isEmpty()) extra.add(t.tipo);
        for (String t : inicial.keySet()) if (inicial.get(t).signum() != 0) extra.add(t);
        for (List<Doc> l : java.util.Arrays.asList(mov.fabrica, mov.loja, mov.cupom))
            for (Doc d : l) extra.addAll(d.litros.keySet());
        s.addAll(extra);
        return new ArrayList<>(s);
    }

    static String nomeMes(YearMonth m) {
        return m.getMonth().getDisplayName(TextStyle.FULL, new Locale("pt", "BR")).toUpperCase(new Locale("pt", "BR"));
    }

    // =====================================================================
    //  MOVIMENTO
    // =====================================================================
    Movimento movimento(Connection c, Timestamp ini, Timestamp fimExcl, boolean cupomDetalhado) {
        Movimento m = new Movimento();
        entradas(c, ini, fimExcl, m);
        saidas(c, ini, fimExcl, cupomDetalhado, m);
        return m;
    }

    private void entradas(Connection c, Timestamp ini, Timestamp fimExcl, Movimento m) {
        if (!ProdutosAgrupadosRepository.tabela(c, "notas_entrada")) return;
        String sql = "SELECT n.ID_NOTA_ENTRADA, n.NUMERO, n.NOME_FORNECEDOR, n.CNPJ_FORNECEDOR, n.DATA_ENTRADA, n.VALOR_TOTAL, "
                + "i.ID_PRODUTO, i.QTD_ESTOQUE, i.ACAO, i.DESCRICAO, i.UNIDADE "
                + "FROM notas_entrada n JOIN notas_entrada_itens i ON i.ID_NOTA_ENTRADA = n.ID_NOTA_ENTRADA "
                + "WHERE n.DATA_ENTRADA >= ? AND n.DATA_ENTRADA < ? ORDER BY n.DATA_ENTRADA, n.NUMERO, i.N_ITEM";
        Map<Integer, Doc> docs = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, ini);
            util.DataBanco.definir(ps, 2, fimExcl);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    // Item "IGNORAR" (nao entrou no estoque, ex.: agua que nao e cadastrada como produto) ENTRA aqui:
                    // o fechamento e FISCAL - a nota existe e os litros dela contam. Antes ele era pulado sem aviso
                    // e a nota inteira sumia do relatorio (caso da NF de agua).
                    TipoProduto t = rs.getObject(7) == null ? null : tipos.get(rs.getInt(7));
                    if (t == null || (t.tipo.isEmpty() && !t.gravado)) {
                        // sem produto ligado, ou produto sem tipo definido: tenta pela descricao da nota
                        TipoProduto sug = sugerir(nv(rs.getString(10)), nv(rs.getString(11)));
                        if (sug != null) t = sug;
                    }
                    if (t == null || t.tipo.isEmpty()) {   // copos, garrafas...: fora do mapa
                        m.itensSemTipo++;
                        m.entradaForaDoMapa.add("NF " + rs.getInt(2) + " - " + nv(rs.getString(10)));
                        continue;
                    }
                    Doc d = docs.get(rs.getInt(1));
                    if (d == null) {
                        d = new Doc();
                        d.numero = String.valueOf(rs.getInt(2));
                        String forn = nv(rs.getString(3));
                        d.nome = forn.isEmpty() ? nv(rs.getString(4)) : forn;
                        d.data = util.DataBanco.ler(rs, 5);
                        d.valor = nz(rs.getBigDecimal(6));
                        docs.put(rs.getInt(1), d);
                    }
                    d.soma(t.tipo, nz(rs.getBigDecimal(8)).multiply(t.litros));
                }
            }
        } catch (Exception e) {
            System.err.println("[Mapa] Notas de entrada: " + e.getMessage());
        }
        m.fabrica.addAll(docs.values());
    }

    private void saidas(Connection c, Timestamp ini, Timestamp fimExcl, boolean cupomDetalhado, Movimento m) {
        if (!ProdutosAgrupadosRepository.tabela(c, "nfce_notas")) return;
        boolean temPed = ProdutosAgrupadosRepository.tabela(c, "pedidos_finalizados");
        boolean temFat = ProdutosAgrupadosRepository.tabela(c, "fat_nota");
        String sql = "SELECT n.ID_NOTA, n.ID_PEDIDO, n.MODELO, n.SERIE, n.NUMERO, n.CHAVE, n.DATA_EMISSAO, n.CPF_CNPJ_DEST, n.STATUS, "
                + (temFat ? "(SELECT f.NOME_CLIENTE FROM fat_nota f WHERE f.ID_NOTA_CONTROLE = n.ID_NOTA AND f.NUMERO = n.NUMERO AND f.MODELO = n.MODELO ORDER BY f.ID_FAT DESC LIMIT 1)" : "NULL")
                + " AS NOME_FAT, "
                + (temPed ? "(SELECT cd.nome FROM pedidos_finalizados p JOIN cadastro cd ON cd.id = p.COD_CLIENTE "
                        + "WHERE p.ID_PEDIDO = n.ID_PEDIDO LIMIT 1)" : "NULL") + " AS NOME_CAD "
                + "FROM nfce_notas n WHERE n.MODELO IN ('55','65') "
                + "AND (n.STATUS = 'AUTORIZADA' OR (n.STATUS = 'CANCELADA' AND n.MODELO = '55')) "
                + "AND n.DATA_EMISSAO >= ? AND n.DATA_EMISSAO < ? ORDER BY n.MODELO, n.NUMERO";
        List<Object[]> lista = new ArrayList<>();   // {Nota, status}
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, ini);
            util.DataBanco.definir(ps, 2, fimExcl);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MovimentoFiscalRepository.Nota n = new MovimentoFiscalRepository.Nota();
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
                    lista.add(new Object[]{n, nv(rs.getString(9))});
                }
            }
        } catch (Exception e) {
            System.err.println("[Mapa] Notas emitidas: " + e.getMessage());
            return;
        }
        Map<String, Doc> dias = new TreeMap<>();
        java.text.SimpleDateFormat fd = new java.text.SimpleDateFormat("dd/MM/yyyy");
        for (Object[] o : lista) {
            MovimentoFiscalRepository.Nota n = (MovimentoFiscalRepository.Nota) o[0];
            boolean nfe = "55".equals(n.modelo);
            if (nfe && "CANCELADA".equals(o[1])) {
                Doc d = new Doc();
                d.numero = String.valueOf(n.numero);
                d.nome = n.participante;
                d.data = n.data;
                d.cancelada = true;
                m.loja.add(d);
                continue;
            }
            List<Object[]> itens = notas.itensDaNota(c, n);
            if (itens.isEmpty()) {
                m.semItens.add((nfe ? "NF-e " : "NFC-e ") + n.numero);
                if (nfe) {   // aparece na lista mesmo sem itens, para o numero nao "sumir"
                    Doc d = new Doc();
                    d.numero = String.valueOf(n.numero);
                    d.nome = n.participante + " (SEM ITENS)";
                    d.data = n.data;
                    m.loja.add(d);
                }
                continue;
            }
            Doc d = new Doc();
            d.data = n.data;
            List<Object[]> usados = itens;
            int falta = somarItens(c, d, itens, nfe, new Movimento());
            if (falta > 0) {
                // item da venda sem produto reconhecido: confere pelo XML da nota (o que saiu no DANFE)
                List<Object[]> xml = notas.itensDoXml(c, n);
                if (!xml.isEmpty()) {
                    Doc dx = new Doc();
                    dx.data = n.data;
                    if (somarItens(c, dx, xml, nfe, new Movimento()) < falta) {
                        d = dx;
                        usados = xml;
                        m.peloXml.add((nfe ? "NF-e " : "NFC-e ") + n.numero);
                    }
                }
            }
            somarItens(c, new Doc(), usados, nfe, m);   // so registra os avisos (sem tipo / nao reconhecidos)
            boolean temLitros = !d.litros.isEmpty();
            if (nfe) {
                d.numero = String.valueOf(n.numero);
                d.nome = n.participante;
                m.loja.add(d);   // NF-e sempre aparece (como na planilha), mesmo sem chopp
            } else if (temLitros) {
                if (cupomDetalhado) {
                    d.numero = String.valueOf(n.numero);
                    d.nome = (n.data == null ? "" : fd.format(n.data) + "  ") + n.participante;
                    m.cupom.add(d);
                } else {
                    String dia = n.data == null ? "SEM DATA" : new java.text.SimpleDateFormat("yyyy-MM-dd").format(n.data);
                    Doc dd = dias.get(dia);
                    if (dd == null) {
                        dd = new Doc();
                        dd.data = n.data;
                        dd.numero = "";
                        dias.put(dia, dd);
                        dd.nome = n.data == null ? "SEM DATA" : fd.format(n.data);
                    }
                    final Doc alvo = dd;
                    d.litros.forEach(alvo::soma);
                    alvo.valor = alvo.valor.add(d.valor);
                    alvo.numero = String.valueOf(Integer.parseInt(alvo.numero.isEmpty() ? "0" : alvo.numero) + 1);
                }
            }
        }
        for (Doc dd : dias.values()) {
            dd.nome = dd.nome + "  (" + dd.numero + " cupom" + ("1".equals(dd.numero) ? "" : "s") + ")";
            dd.numero = "";
            m.cupom.add(dd);
        }
    }

    /**
     * Soma litros e valor dos itens no Doc. Devolve quantos itens ficaram sem produto reconhecido.
     * Produto fora do mapa (ex.: campo loja diferente) e buscado direto pelo controle; item sem produto
     * no cadastro usa a descricao (XML) para sugerir o tipo, como nas notas de entrada.
     */
    private int somarItens(Connection c, Doc d, List<Object[]> itens, boolean nfe, Movimento m) {
        int falta = 0;
        for (Object[] it : itens) {
            Integer ctl = (Integer) it[0];
            TipoProduto t = ctl == null ? null : tipoPorControle(c, ctl);
            if ((t == null || (t.tipo.isEmpty() && !t.gravado)) && it.length > 3) {
                TipoProduto sug = sugerir(nv((String) it[3]), it.length > 4 ? nv((String) it[4]) : "");
                if (sug != null || t == null) t = sug;
            }
            if (t == null) {
                falta++;
                m.naoReconhecidos.add((ctl == null ? "cód. ?" : "cód. " + ctl) + (it.length > 3 ? " " + it[3] : ""));
                continue;
            }
            if (t.tipo.isEmpty()) {
                m.itensSemTipo++;
                if (nfe) m.produtosSemTipo.add(t.codigo + " " + t.descricao);
                continue;
            }
            d.soma(t.tipo, nz((BigDecimal) it[1]).multiply(t.litros));
            d.valor = d.valor.add(nz((BigDecimal) it[2]));
        }
        return falta;
    }

    /** Tipo do produto pelo controle; o que nao estiver no mapa e lido direto do cadastro (e guardado). */
    private TipoProduto tipoPorControle(Connection c, int controle) {
        if (tipos.containsKey(controle)) return tipos.get(controle);
        TipoProduto t = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT p.controle, p.codigo_produto, p.descricao, p.unidade, m.tipo, m.litros "
                + "FROM produtos p LEFT JOIN mapa_tipo_produto m ON m.controle = p.controle WHERE p.controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String desc = nv(rs.getString(3)), un = nv(rs.getString(4));
                    if (rs.getString(5) != null) {
                        t = new TipoProduto();
                        t.tipo = nv(rs.getString(5)).toUpperCase(Locale.ROOT);
                        t.litros = rs.getBigDecimal(6) == null || rs.getBigDecimal(6).signum() <= 0 ? BigDecimal.ONE : rs.getBigDecimal(6);
                        t.gravado = true;
                    } else {
                        t = sugerir(desc, un);
                        if (t == null) t = new TipoProduto();
                    }
                    t.controle = controle;
                    t.codigo = nv(rs.getString(2));
                    if (t.codigo.isEmpty() || "0".equals(t.codigo)) t.codigo = String.valueOf(controle);
                    t.descricao = desc;
                    t.unidade = un;
                }
            }
        } catch (Exception e) {
            System.err.println("[Mapa] Produto " + controle + ": " + e.getMessage());
        }
        tipos.put(controle, t);
        return t;
    }

    // =====================================================================
    //  SALDO INICIAL
    // =====================================================================
    /** Saldo por tipo no inicio do dia 'data' (00:00). */
    Map<String, BigDecimal> saldoNaData(Connection c, LocalDate data) throws Exception {
        YearMonth mes = YearMonth.from(data);
        Map<String, BigDecimal> s = saldoInicioMes(c, mes);
        if (data.getDayOfMonth() > 1) {
            Movimento mv = movimento(c, Timestamp.valueOf(mes.atDay(1).atStartOfDay()), Timestamp.valueOf(data.atStartOfDay()), false);
            s = mv.saldoFinal(s);
            origemSaldo += " + movimento de 01/" + String.format("%02d", mes.getMonthValue()) + " até a véspera";
        }
        return s;
    }

    /** Saldo no 1o dia do mes: gravado; senao = SALDO FINAL do mes anterior (calculado). */
    private Map<String, BigDecimal> saldoInicioMes(Connection c, YearMonth mes) throws Exception {
        Map<String, BigDecimal> gravado = lerSaldo(c, mes);
        if (gravado != null) {
            origemSaldo = "informado para " + nomeMes(mes) + "/" + mes.getYear();
            return gravado;
        }
        return saldoCalculado(c, mes);
    }

    /**
     * Saldo do 1o dia do mes SEM olhar o saldo gravado do proprio mes = saldo final do mes anterior:
     * ultimo saldo informado antes dele + movimento dos meses seguintes. Sem nenhum saldo informado antes,
     * parte de ZERO no primeiro mes com notas e soma o movimento mes a mes.
     * (Antes, sem saldo informado, todo mes comecava em zero: o final de um mes nao virava o inicial do seguinte.)
     */
    private Map<String, BigDecimal> saldoCalculado(Connection c, YearMonth mes) throws Exception {
        YearMonth base = ultimoMesInformadoAntes(c, mes);
        Map<String, BigDecimal> s;
        if (base != null && !base.isBefore(mes.minusMonths(36))) {
            s = lerSaldo(c, base);
            origemSaldo = "saldo final de " + nomeMes(mes.minusMonths(1)) + "/" + mes.minusMonths(1).getYear()
                    + " (calculado: saldo informado de " + nomeMes(base) + "/" + base.getYear() + " + movimento dos meses seguintes)";
        } else {
            base = primeiroMesComMovimento(c);
            if (base == null || !base.isBefore(mes)) {
                origemSaldo = "NÃO INFORMADO (zero) - use o botão \"Saldo inicial do mês\"";
                return new HashMap<>();
            }
            if (base.isBefore(mes.minusMonths(36))) base = mes.minusMonths(36);
            s = new HashMap<>();
            origemSaldo = "saldo final de " + nomeMes(mes.minusMonths(1)) + "/" + mes.minusMonths(1).getYear()
                    + " (calculado a partir de ZERO em " + nomeMes(base) + "/" + base.getYear()
                    + " - nenhum saldo informado; se não começou zerado, informe em \"Saldo inicial do mês\")";
        }
        Movimento mv = movimento(c, Timestamp.valueOf(base.atDay(1).atStartOfDay()), Timestamp.valueOf(mes.atDay(1).atStartOfDay()), false);
        return mv.saldoFinal(s);
    }

    private static YearMonth ultimoMesInformadoAntes(Connection c, YearMonth mes) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT MAX(mes) FROM mapa_tipo_saldo WHERE mes < ?")) {
            ps.setString(1, mes.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) return YearMonth.parse(rs.getString(1));
            }
        }
        return null;
    }

    /** Mes da primeira nota (entrada ou emitida) do banco; null se nao houver. */
    private static YearMonth primeiroMesComMovimento(Connection c) {
        java.sql.Date menor = null;
        String[] sqls = {
                ProdutosAgrupadosRepository.tabela(c, "notas_entrada") ? "SELECT DATE(MIN(DATA_ENTRADA)) FROM notas_entrada" : null,
                ProdutosAgrupadosRepository.tabela(c, "nfce_notas")
                        ? "SELECT DATE(MIN(DATA_EMISSAO)) FROM nfce_notas WHERE MODELO IN ('55','65') AND STATUS = 'AUTORIZADA'" : null};
        for (String sql : sqls) {
            if (sql == null) continue;
            try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getDate(1) != null && (menor == null || rs.getDate(1).before(menor))) menor = rs.getDate(1);
            } catch (Exception e) {
                System.err.println("[Mapa] Primeira nota: " + e.getMessage());
            }
        }
        return menor == null ? null : YearMonth.from(menor.toLocalDate());
    }

    /**
     * Saldo informado a mao para o mes e diferente do saldo final calculado do mes anterior: devolve o aviso
     * (tipo: informado x calculado). Vazio se nao houver saldo informado no mes, nem saldo informado antes dele.
     */
    private List<String> diferencaSaldoInformado(Connection c, YearMonth mes) throws Exception {
        List<String> dif = new ArrayList<>();
        Map<String, BigDecimal> informado = lerSaldo(c, mes);
        if (informado == null || ultimoMesInformadoAntes(c, mes) == null) return dif;
        String origem = origemSaldo;
        Map<String, BigDecimal> calc = saldoCalculado(c, mes);
        origemSaldo = origem;
        Set<String> ts = new java.util.TreeSet<>(informado.keySet());
        ts.addAll(calc.keySet());
        for (String t : ts) {
            BigDecimal a = nz(informado.get(t)), b = nz(calc.get(t));
            if (a.setScale(3, RoundingMode.HALF_UP).compareTo(b.setScale(3, RoundingMode.HALF_UP)) != 0)
                dif.add(t + ": informado " + qtd(a) + " x final anterior " + qtd(b));
        }
        return dif;
    }

    /** Saldo calculado para o 1o dia do mes (para sugerir na tela de saldo inicial). */
    public Map<String, BigDecimal> saldoSugerido(YearMonth mes) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            criarTabelas(c);
            tipos = tiposProdutos(c);
            origemSaldo = "";
            Map<String, BigDecimal> s = saldoInicioMes(c, mes);
            return s;
        }
    }

    public String getOrigemSaldo() { return origemSaldo; }

    private static Map<String, BigDecimal> lerSaldo(Connection c, YearMonth mes) throws Exception {
        Map<String, BigDecimal> m = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT tipo, litros FROM mapa_tipo_saldo WHERE mes = ?")) {
            ps.setString(1, mes.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (m == null) m = new HashMap<>();
                    m.put(rs.getString(1), nz(rs.getBigDecimal(2)));
                }
            }
        }
        return m;
    }

    /** Grava (substitui) o saldo inicial do mes. */
    public static void gravarSaldo(YearMonth mes, Map<String, BigDecimal> saldo, String usuario) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            criarTabelas(c);
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM mapa_tipo_saldo WHERE mes = ?")) {
                    ps.setString(1, mes.toString());
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO mapa_tipo_saldo (mes, tipo, litros, usuario, atualizado_em) VALUES (?,?,?,?,NOW())")) {
                    for (Map.Entry<String, BigDecimal> e : saldo.entrySet()) {
                        ps.setString(1, mes.toString());
                        ps.setString(2, e.getKey());
                        ps.setBigDecimal(3, nz(e.getValue()));
                        ps.setString(4, usuario);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    public static void apagarSaldo(YearMonth mes) throws Exception {
        try (Connection c = util.Conexao.getConexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM mapa_tipo_saldo WHERE mes = ?")) {
            ps.setString(1, mes.toString());
            ps.executeUpdate();
        }
    }

    public static boolean temSaldoGravado(YearMonth mes) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            criarTabelas(c);
            return lerSaldo(c, mes) != null;
        }
    }

    // =====================================================================
    //  TIPOS DOS PRODUTOS
    // =====================================================================
    static void criarTabelas(Connection c) throws Exception {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS mapa_tipo_produto ("
                    + " controle INT NOT NULL PRIMARY KEY,"
                    + " tipo VARCHAR(20) NOT NULL DEFAULT '',"
                    + " litros DECIMAL(10,4) NOT NULL DEFAULT 1,"
                    + " atualizado_em DATETIME NULL) ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS mapa_tipo_saldo ("
                    + " mes CHAR(7) NOT NULL,"
                    + " tipo VARCHAR(20) NOT NULL,"
                    + " litros DECIMAL(15,3) NOT NULL DEFAULT 0,"
                    + " usuario VARCHAR(40) NULL, atualizado_em DATETIME NULL,"
                    + " PRIMARY KEY (mes, tipo)) ENGINE=InnoDB");
        }
    }

    /** Todos os produtos do cadastro com o tipo gravado ou sugerido. */
    static Map<Integer, TipoProduto> tiposProdutos(Connection c) throws Exception {
        Map<Integer, TipoProduto> gravados = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT controle, tipo, litros FROM mapa_tipo_produto");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                TipoProduto t = new TipoProduto();
                t.controle = rs.getInt(1);
                t.tipo = nv(rs.getString(2)).toUpperCase(Locale.ROOT);
                t.litros = rs.getBigDecimal(3) == null || rs.getBigDecimal(3).signum() <= 0 ? BigDecimal.ONE : rs.getBigDecimal(3);
                t.gravado = true;
                gravados.put(t.controle, t);
            }
        }
        Map<Integer, TipoProduto> m = new HashMap<>();
        // TODOS os produtos: o controle e unico e as notas apontam para ele. Filtrar pelo LOJA do emitente.properties
        // deixava de fora os produtos gravados com outra loja (ex.: importados do MSSQL com loja 1) e zerava as NF-e.
        String sql = "SELECT controle, codigo_produto, descricao, unidade FROM produtos";
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int ctl = rs.getInt(1);
                String desc = nv(rs.getString(3)), un = nv(rs.getString(4));
                TipoProduto t = gravados.get(ctl);
                if (t == null) {
                    t = sugerir(desc, un);
                    if (t == null) t = new TipoProduto();
                }
                t.controle = ctl;
                t.codigo = nv(rs.getString(2));
                if (t.codigo.isEmpty() || "0".equals(t.codigo)) t.codigo = String.valueOf(ctl);
                t.descricao = desc;
                t.unidade = un;
                m.put(ctl, t);
            }
        }
        return m;
    }

    /** Lista para a tela "Tipos dos produtos". */
    public static List<TipoProduto> listarProdutos() throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            criarTabelas(c);
            List<TipoProduto> l = new ArrayList<>(tiposProdutos(c).values());
            // primeiro os que tem tipo, depois os demais; cada grupo por descricao
            l.sort((a, b) -> {
                int x = Boolean.compare(!b.tipo.isEmpty(), !a.tipo.isEmpty());
                return x != 0 ? x : a.descricao.compareToIgnoreCase(b.descricao);
            });
            return l;
        }
    }

    /** Grava o tipo dos produtos informados (tipo vazio = fora do relatorio). */
    public static void gravarTipos(List<TipoProduto> lista) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            criarTabelas(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO mapa_tipo_produto (controle, tipo, litros, atualizado_em) "
                    + "VALUES (?,?,?,NOW()) ON DUPLICATE KEY UPDATE tipo = VALUES(tipo), litros = VALUES(litros), atualizado_em = NOW()")) {
                for (TipoProduto t : lista) {
                    ps.setInt(1, t.controle);
                    ps.setString(2, nv(t.tipo).toUpperCase(Locale.ROOT));
                    ps.setBigDecimal(3, t.litros == null || t.litros.signum() <= 0 ? BigDecimal.ONE : t.litros);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }

    private static final Pattern LITROS = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(L|LT|LTS|LITROS?)\\b");

    /**
     * Sugestao pela descricao. So chopp (e growler / agua) - garrafas e copos ficam sem tipo.
     *   CHOPP ... PILSEN | ESCURO | VINHO | IPA | GOLDEN  -> esse tipo
     *   GROWLER / GROW  -> GROW      AGUA (galao/litros) -> AGUA
     * Litros por unidade: unidade L/LT = 1; senao "50L" / "30 LITROS" da descricao; senao 1.
     */
    public static TipoProduto sugerir(String descricao, String unidade) {
        String d = semAcento(nv(descricao)).toUpperCase(Locale.ROOT);
        String tipo = "";
        boolean chopp = d.contains("CHOPP") || d.contains("CHOP ");
        if (d.matches(".*\\bGROW(LER)?S?\\b.*")) tipo = "GROW";
        else if (chopp) {
            for (String t : new String[]{"PILSEN", "ESCURO", "VINHO", "IPA", "GOLDEN", "WEISS", "RED ALE"}) {
                if (d.matches(".*\\b" + t + "\\b.*")) { tipo = t; break; }
            }
            if (tipo.isEmpty() && d.matches(".*\\b(PILSN|PILS|PILSNER)\\b.*")) tipo = "PILSEN";
            if (tipo.isEmpty() && d.matches(".*\\b(DARK|DUNKEL|PRETO|NEGRO)\\b.*")) tipo = "ESCURO";
        } else if (ehAgua(d, unidade)) tipo = "AGUA";
        if (tipo.isEmpty()) return null;
        TipoProduto t = new TipoProduto();
        t.tipo = tipo;
        t.litros = litrosPorUnidade(d, unidade);
        return t;
    }

    private static final Pattern MILILITROS = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*ML\\b");

    /**
     * Agua para consumo: AGUA + (quantidade em L/ML, ou MINERAL/GALAO/POTAVEL/GAS..., ou unidade em litros).
     * Antes so valia com "20L" na descricao: "AGUA MINERAL S/GAS 500ML" ou "AGUA MINERAL GALAO" ficavam fora.
     * Fica de fora: agua raz, sanitaria, oxigenada, tonica, de coco, lixa d'agua, bomba/caixa/boia d'agua...
     */
    static boolean ehAgua(String d, String unidade) {
        if (!d.matches(".*\\bAGUA\\b.*")) return false;
        if (d.matches(".*\\b(RAZ|SANITARIA|OXIGENADA|TONICA|COCO|LIXA|BOMBA|MANGUEIRA|BOIA|DE CHEIRO|PERFUMADA)\\b.*")
                || d.matches(".*\\bD\\W*AGUA\\b.*"))   // "CX D'AGUA", "D` AGUA"
            return false;
        return LITROS.matcher(d).find() || MILILITROS.matcher(d).find()
                || d.matches(".*\\b(MINERAL|GALAO|GARRAFAO|POTAVEL|PURIFICADA|GAS|GASEIFICADA)\\b.*")
                || nv(unidade).toUpperCase(Locale.ROOT).matches("L|LT|LTS|LITRO|LITROS|GL|GAL|GALAO");
    }

    static BigDecimal litrosPorUnidade(String descricao, String unidade) {
        String u = nv(unidade).toUpperCase(Locale.ROOT);
        if (u.matches("L|LT|LTS|LITRO|LITROS")) return BigDecimal.ONE;
        String d = semAcento(nv(descricao)).toUpperCase(Locale.ROOT);
        Matcher mt = LITROS.matcher(d);
        if (mt.find()) {
            try {
                BigDecimal v = new BigDecimal(mt.group(1).replace(',', '.'));
                if (v.signum() > 0) return v;
            } catch (Exception ignorado) { }
        }
        mt = MILILITROS.matcher(d);   // "500ML" = 0,5 L por unidade
        if (mt.find()) {
            try {
                BigDecimal v = new BigDecimal(mt.group(1).replace(',', '.'));
                if (v.signum() > 0) return v.divide(new BigDecimal("1000"), 4, RoundingMode.HALF_UP).stripTrailingZeros();
            } catch (Exception ignorado) { }
        }
        return BigDecimal.ONE;
    }

    private static String semAcento(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }
}
