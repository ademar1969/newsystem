package relatoriovendas;

import java.math.BigDecimal;
import java.sql.Connection;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * ============================================================================
 *  FICHA DE MOVIMENTACAO POR CLIENTE
 * ============================================================================
 *  Pedidos do periodo (mesma regra do "Produtos Agrupados": cancelados fora, faturado / nao faturado), por cliente.
 *   - Sintetico: uma linha por cliente (pedidos, quantidade, litros de chopp por tipo, faturado e valor).
 *   - Analitico: cada cliente com os pedidos (data, numero, se foi faturado e o documento) e os itens de cada pedido.
 *  No final: RESUMO POR TIPO E EMBALAGEM em litros (igual ao relatorio Vendas por Tipo e Embalagem) dos clientes
 *  do relatorio, e os totais.
 * ============================================================================
 */
public class FichaClientesRepository {

    public enum Ordem { NOME, VALOR, LITROS }

    public static class Filtro {
        public java.time.LocalDate ini, fim;
        public boolean analitico;
        public int idCliente;            // 0 = todos
        public String produto = "";
        public ProdutosAgrupadosRepository.Situacao situacao = ProdutosAgrupadosRepository.Situacao.TODOS;
        public boolean incluirSemTipo;   // no resumo por tipo
        public Ordem ordem = Ordem.NOME;
        /** No fim: equipamentos controlados (comodato) com cada cliente e a movimentacao do crediario. */
        public boolean equipamentosCrediario = true;
    }

    /** Equipamento controlado que esta com o cliente. */
    static class Equipamento {
        String produto = "", identificacao = "", placa = "", pedido = "";
        java.sql.Timestamp saida;
    }

    /** Movimento do crediario (conta do cliente). */
    static class MovCredito {
        java.sql.Timestamp data;
        boolean debito;
        String venda = "", forma = "", obs = "";
        BigDecimal valor = BigDecimal.ZERO;
    }

    /** Equipamentos e crediario de um cliente. */
    static class Extras {
        final List<Equipamento> equipamentos = new ArrayList<>();
        BigDecimal saldoAnterior = BigDecimal.ZERO, compras = BigDecimal.ZERO, pagamentos = BigDecimal.ZERO;
        boolean temCrediario;
        final List<MovCredito> movimentos = new ArrayList<>();

        BigDecimal saldoFinal() { return saldoAnterior.add(compras).subtract(pagamentos); }
    }

    /** Um pedido do cliente. */
    static class Pedido {
        long numero;
        java.sql.Timestamp data;
        ProdutosAgrupadosRepository.Fiscal fiscal;
        final List<ProdutosAgrupadosRepository.Item> itens = new ArrayList<>();
        final List<BigDecimal> litrosItens = new ArrayList<>();
        final VendasPorTipoRepository.Soma soma = new VendasPorTipoRepository.Soma();
    }

    /** Um cliente com os pedidos e as somas. */
    static class Cliente {
        final String nome;
        Extras extras = new Extras();
        final Map<Long, Pedido> pedidos = new TreeMap<>();
        final VendasPorTipoRepository.Soma soma = new VendasPorTipoRepository.Soma();
        BigDecimal faturado = BigDecimal.ZERO;
        int pedidosFaturados;
        final Map<String, BigDecimal> litrosPorTipo = new TreeMap<>();

        Cliente(String nome) { this.nome = nome; }
    }

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public RelatorioTabela gerar(Filtro f) throws Exception {
        ProdutosAgrupadosRepository.Filtro pf = new ProdutosAgrupadosRepository.Filtro();
        pf.ini = f.ini;
        pf.fim = f.fim;
        pf.idCliente = f.idCliente;
        pf.produto = f.produto;
        pf.situacao = f.situacao;
        List<ProdutosAgrupadosRepository.Item> itens = new ProdutosAgrupadosRepository().itensFiltrados(pf);
        Map<Integer, MapaTiposRepository.TipoProduto> tipos;
        try (Connection c = util.Conexao.getConexao()) {
            MapaTiposRepository.criarTabelas(c);
            tipos = MapaTiposRepository.tiposProdutos(c);
            carregador = f.equipamentosCrediario ? lista -> carregarExtras(c, f, lista) : null;
            return gerar(f, itens, tipos);
        } finally {
            carregador = null;
        }
    }

    /** Preenche equipamentos e crediario dos clientes (null nos testes sem banco). */
    /** Devolve os clientes que so aparecem no fim (equipamento/crediario sem pedido no periodo). */
    interface CarregaExtras { List<Cliente> carregar(List<Cliente> clientes) throws Exception; }

    private CarregaExtras carregador;

    /** Para testes: carregador de equipamentos/crediario sem banco. */
    FichaClientesRepository comExtras(CarregaExtras c) { carregador = c; return this; }

    static Integer idDoCliente(String nome) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+) - ").matcher(nome == null ? "" : nome);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /**
     * Equipamentos e crediario. Os clientes do relatorio recebem os dados deles; quem tem equipamento ou saldo
     * no crediario mas NAO teve pedido no periodo volta em "outros" (so aparece nessas duas partes do fim).
     * Com um cliente escolhido, so ele.
     */
    private static List<Cliente> carregarExtras(Connection c, Filtro f, List<Cliente> clientes) {
        Map<Integer, Cliente> porId = new HashMap<>();
        Map<String, Cliente> porNome = new HashMap<>();
        for (Cliente cl : clientes) indexar(cl, porId, porNome);
        Map<String, Cliente> outros = new LinkedHashMap<>();
        boolean todos = f.idCliente <= 0;
        // ---- equipamentos controlados com o cliente ----
        try (java.sql.Statement st = c.createStatement(); java.sql.ResultSet rs = st.executeQuery(
                "SELECT u.identificacao, u.placa_ativo, u.data_saida, u.pedido, u.cliente_id, u.cliente_nome, " + estoque.EquipamentoRepository.SQL_DESCRICAO + " AS descricao "
                        + "FROM equipamento_unidade u LEFT JOIN produtos p ON p.controle = u.controle "
                        + "WHERE u.status = 'EM_CLIENTE' ORDER BY p.descricao, u.identificacao")) {
            while (rs.next()) {
                String cid = RelatorioTabela.nv(rs.getString("cliente_id")).trim();
                String cnome = RelatorioTabela.nv(rs.getString("cliente_nome")).trim();
                Integer id = cid.matches("\\d{1,9}") ? Integer.valueOf(cid) : null;
                Cliente cl = id != null ? porId.get(id) : null;
                if (cl == null) cl = porNome.get(cnome.toUpperCase(Locale.ROOT));
                if (cl == null) {
                    if (!todos && (id == null || id != f.idCliente)) continue;
                    String nome = id != null ? id + " - " + (cnome.isEmpty() ? "CLIENTE " + id : cnome)
                            : (cnome.isEmpty() ? "(cliente não informado)" : cnome);
                    cl = new Cliente(nome);
                    indexar(cl, porId, porNome);
                    outros.put(nome, cl);
                }
                Equipamento e = new Equipamento();
                e.produto = RelatorioTabela.nv(rs.getString("descricao"));
                e.identificacao = RelatorioTabela.nv(rs.getString("identificacao"));
                e.placa = RelatorioTabela.nv(rs.getString("placa_ativo"));
                e.pedido = RelatorioTabela.nv(rs.getString("pedido"));
                e.saida = rs.getTimestamp("data_saida");
                cl.extras.equipamentos.add(e);
            }
        } catch (Exception semTabela) {
            System.err.println("[Ficha] Equipamentos não carregados: " + semTabela.getMessage());
        }
        // ---- crediario: saldo anterior, compras e pagamentos no periodo, movimentos ----
        java.sql.Timestamp ini = java.sql.Timestamp.valueOf(f.ini.atStartOfDay());
        java.sql.Timestamp fim = java.sql.Timestamp.valueOf(f.fim.plusDays(1).atStartOfDay());
        String sql = "SELECT m.id_cliente, m.data_movimento, m.tipo_transacao, m.id_venda, m.valor, m.forma_pagamento, m.observacao, "
                + "c.nome FROM crediario_movimento m LEFT JOIN cadastro c ON c.id = m.id_cliente WHERE m.data_movimento < ? "
                + (todos ? "" : "AND m.id_cliente = ? ") + "ORDER BY m.id_cliente, m.data_movimento";
        Set<Cliente> novosCred = new HashSet<>();
        try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, fim);
            if (!todos) ps.setInt(2, f.idCliente);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("id_cliente");
                    Cliente cl = porId.get(id);
                    if (cl == null) {
                        String nome = id + " - " + (RelatorioTabela.nv(rs.getString("nome")).trim().isEmpty() ? "CLIENTE " + id : rs.getString("nome").trim());
                        cl = new Cliente(nome);
                        indexar(cl, porId, porNome);
                        outros.put(nome, cl);
                        novosCred.add(cl);
                    }
                    Extras x = cl.extras;
                    x.temCrediario = true;
                    boolean deb = "DEBITO".equalsIgnoreCase(RelatorioTabela.nv(rs.getString("tipo_transacao")));
                    BigDecimal v = RelatorioTabela.nz(rs.getBigDecimal("valor"));
                    java.sql.Timestamp data = util.DataBanco.ler(rs, "data_movimento");
                    if (data != null && data.before(ini)) {
                        x.saldoAnterior = deb ? x.saldoAnterior.add(v) : x.saldoAnterior.subtract(v);
                        continue;
                    }
                    if (deb) x.compras = x.compras.add(v); else x.pagamentos = x.pagamentos.add(v);
                    MovCredito m = new MovCredito();
                    m.data = data;
                    m.debito = deb;
                    m.valor = v;
                    m.venda = RelatorioTabela.nv(rs.getString("id_venda"));
                    m.forma = RelatorioTabela.nv(rs.getString("forma_pagamento"));
                    m.obs = RelatorioTabela.nv(rs.getString("observacao"));
                    x.movimentos.add(m);
                }
            }
        } catch (Exception semTabela) {
            System.err.println("[Ficha] Crediário não carregado: " + semTabela.getMessage());
        }
        // cliente que so entrou pelo crediario, quitado e sem movimento no periodo: nao interessa
        List<Cliente> lista = new ArrayList<>();
        for (Cliente cl : outros.values()) {
            Extras x = cl.extras;
            boolean soCredQuitado = novosCred.contains(cl) && x.equipamentos.isEmpty()
                    && x.saldoFinal().signum() == 0 && x.movimentos.isEmpty();
            if (!soCredQuitado || !todos) lista.add(cl);
        }
        lista.sort(Comparator.comparing(x -> x.nome.replaceFirst("^\\d+ - ", "").toUpperCase(Locale.ROOT)));
        return lista;
    }

    private static void indexar(Cliente cl, Map<Integer, Cliente> porId, Map<String, Cliente> porNome) {
        Integer id = idDoCliente(cl.nome);
        if (id != null) porId.put(id, cl);
        porNome.put(cl.nome.replaceFirst("^\\d+ - ", "").trim().toUpperCase(Locale.ROOT), cl);
    }

    /** Nome "id - nome" de um cliente pelo cadastro (cliente sem pedido no periodo). */
    private static String nomeCadastro(Connection c, int id) {
        try (java.sql.PreparedStatement ps = c.prepareStatement("SELECT nome FROM cadastro WHERE id = ?")) {
            ps.setInt(1, id);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return id + " - " + RelatorioTabela.nv(rs.getString(1));
            }
        } catch (Exception ignorado) { }
        return id + " - CLIENTE " + id;
    }

    /** Monta a ficha com os itens ja carregados (separado para poder testar sem banco). */
    RelatorioTabela gerar(Filtro f, List<ProdutosAgrupadosRepository.Item> itens,
                          Map<Integer, MapaTiposRepository.TipoProduto> tipos) {
        Map<String, Cliente> clientes = new HashMap<>();
        VendasPorTipoRepository.Agrupamento resumo = new VendasPorTipoRepository.Agrupamento();
        for (ProdutosAgrupadosRepository.Item it : itens) {
            String nome = it.cliente == null || it.cliente.trim().isEmpty() ? "CONSUMIDOR (sem cliente)" : it.cliente.trim();
            Cliente cl = clientes.computeIfAbsent(nome, Cliente::new);
            Pedido p = cl.pedidos.computeIfAbsent(it.pedido, k -> {
                Pedido n = new Pedido();
                n.numero = it.pedido;
                n.data = it.data;
                n.fiscal = it.fiscal;
                return n;
            });
            VendasPorTipoRepository.Classe c = VendasPorTipoRepository.classificar(it, tipos, false);
            BigDecimal litros = c == null ? BigDecimal.ZERO : c.litros(it.qtd);
            p.itens.add(it);
            p.litrosItens.add(litros);
            boolean granel = c != null && c.granel && c.litrosUnidade.signum() > 0;
            for (VendasPorTipoRepository.Soma s : new VendasPorTipoRepository.Soma[]{p.soma, cl.soma}) {
                s.add(it.qtd, litros, it.total, it.pedido);
                if (granel) s.granel = s.granel.add(it.qtd);
                else s.un = s.un.add(it.qtd);
            }
            if (c != null && litros.signum() != 0) cl.litrosPorTipo.merge(VendasPorTipoRepository.nomeTipo(c.tipo), litros, BigDecimal::add);
            VendasPorTipoRepository.Classe cr = c != null ? c : VendasPorTipoRepository.classificar(it, tipos, f.incluirSemTipo);
            if (cr != null) resumo.add(it, cr);
            else resumo.semTipo++;
        }
        for (Cliente cl : clientes.values()) {
            for (Pedido p : cl.pedidos.values()) {
                if (p.fiscal != null && p.fiscal.faturado) {
                    cl.pedidosFaturados++;
                    cl.faturado = cl.faturado.add(p.soma.valor);
                }
            }
        }
        List<Cliente> ordem = new ArrayList<>(clientes.values());
        Comparator<Cliente> porNome = Comparator.comparing(x -> x.nome.replaceFirst("^\\d+ - ", "").toUpperCase(Locale.ROOT));
        if (f.ordem == Ordem.VALOR) ordem.sort(Comparator.comparing((Cliente x) -> x.soma.valor).reversed().thenComparing(porNome));
        else if (f.ordem == Ordem.LITROS) ordem.sort(Comparator.comparing((Cliente x) -> x.soma.litros).reversed().thenComparing(porNome));
        else ordem.sort(porNome);
        List<Cliente> outros = new ArrayList<>();
        if (carregador != null) {
            try {
                List<Cliente> o = carregador.carregar(ordem);
                if (o != null) outros.addAll(o);
            } catch (Exception e) {
                System.err.println("[Ficha] " + e.getMessage());
            }
            // cliente escolhido sem pedido, sem equipamento e sem crediario: ainda aparece ("nao possui")
            if (f.idCliente > 0 && ordem.isEmpty() && outros.isEmpty()) {
                try (Connection c = util.Conexao.getConexao()) {
                    outros.add(new Cliente(nomeCadastro(c, f.idCliente)));
                } catch (Exception ignorado) { }
            }
        }
        return montar(f, ordem, outros, resumo);
    }

    // =====================================================================
    private RelatorioTabela montar(Filtro f, List<Cliente> clientes, List<Cliente> outros, VendasPorTipoRepository.Agrupamento resumo) {
        SimpleDateFormat dh = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        RelatorioTabela r = new RelatorioTabela();
        r.titulo = "FICHA DE MOVIMENTAÇÃO POR CLIENTE";
        r.subtitulo = (f.analitico ? "Analítico (pedidos e itens)" : "Sintético (um cliente por linha)")
                + " - com resumo por tipo e embalagem (litros)";
        r.nomeArquivo = "Ficha_Movimentacao_Clientes";
        r.paisagem = false;
        r.filtros.add("Período: " + DIA.format(f.ini) + " a " + DIA.format(f.fim));
        r.filtros.add("Pedidos: " + (f.situacao == ProdutosAgrupadosRepository.Situacao.FATURADOS ? "somente faturados"
                : f.situacao == ProdutosAgrupadosRepository.Situacao.NAO_FATURADOS ? "somente NÃO faturados" : "todos"));
        if (f.idCliente > 0) r.filtros.add("Cliente: " + f.idCliente);
        if (!RelatorioTabela.nv(f.produto).isEmpty()) r.filtros.add("Produto: " + f.produto.trim());
        r.coluna("Cliente / pedido / produto", 46, false).coluna("Quantidade", 12, true).coluna("Litros", 12, true)
                .coluna(f.analitico ? "Faturado / %" : "Faturado", 13, true).coluna("Valor (R$)", 14, true);

        VendasPorTipoRepository.Soma geral = new VendasPorTipoRepository.Soma();
        BigDecimal faturado = BigDecimal.ZERO;
        int pedidos = 0, pedidosFat = 0;
        for (Cliente cl : clientes) {
            pedidos += cl.pedidos.size();
            pedidosFat += cl.pedidosFaturados;
            faturado = faturado.add(cl.faturado);
            geral.qtd = geral.qtd.add(cl.soma.qtd);
            geral.litros = geral.litros.add(cl.soma.litros);
            geral.valor = geral.valor.add(cl.soma.valor);
            geral.un = geral.un.add(cl.soma.un);
            geral.granel = geral.granel.add(cl.soma.granel);

            String chopp = litrosPorTipo(cl);
            int de = r.linhas.size();
            if (!f.analitico) {
                r.linha(RelatorioTabela.Tipo.NORMAL, cl.nome + "  (" + cl.pedidos.size() + " pedido" + (cl.pedidos.size() == 1 ? "" : "s") + ")",
                        VendasPorTipoRepository.qtdTotal(cl.soma), litrosOuVazio(cl.soma.litros), RelatorioTabela.moeda(cl.faturado),
                        RelatorioTabela.moeda(cl.soma.valor));
                if (!chopp.isEmpty()) r.linha(RelatorioTabela.Tipo.NORMAL, "      " + chopp, "", "", "", "");
                marcar(r, de, cl);
                continue;
            }
            r.grupo("CLIENTE: " + cl.nome);
            for (Pedido p : cl.pedidos.values()) {
                boolean fat = p.fiscal != null && p.fiscal.faturado;
                String doc = p.fiscal == null ? "" : RelatorioTabela.nv(p.fiscal.documento);
                RelatorioTabela.Linha lp = r.linha(RelatorioTabela.Tipo.NORMAL,
                        "   Pedido " + p.numero + "  -  " + (p.data == null ? "" : dh.format(p.data)) + (doc.isEmpty() ? "" : "  -  " + doc),
                        VendasPorTipoRepository.qtdTotal(p.soma), litrosOuVazio(p.soma.litros), fat ? "SIM" : "NÃO",
                        RelatorioTabela.moeda(p.soma.valor));
                lp.alerta = !fat;
                for (int i = 0; i < p.itens.size(); i++) {
                    ProdutosAgrupadosRepository.Item it = p.itens.get(i);
                    r.linha(RelatorioTabela.Tipo.NORMAL, "         " + it.descricao + " [" + it.codigo + "]",
                            RelatorioTabela.qtd(it.qtd) + (it.unidade == null || it.unidade.isEmpty() ? "" : " " + it.unidade.trim()),
                            litrosOuVazio(p.litrosItens.get(i)), "", RelatorioTabela.moeda(it.total));
                }
            }
            r.linha(RelatorioTabela.Tipo.SUBTOTAL, "Total " + cl.nome.replaceFirst("^\\d+ - ", "") + "  (" + cl.pedidos.size()
                            + " pedido" + (cl.pedidos.size() == 1 ? "" : "s") + (chopp.isEmpty() ? "" : "  -  " + chopp) + ")",
                    VendasPorTipoRepository.qtdTotal(cl.soma), litrosOuVazio(cl.soma.litros), RelatorioTabela.moeda(cl.faturado),
                    RelatorioTabela.moeda(cl.soma.valor));
            marcar(r, de, cl);
        }
        r.linha(RelatorioTabela.Tipo.TOTAL, "TOTAL DOS CLIENTES  (" + clientes.size() + " cliente" + (clientes.size() == 1 ? "" : "s")
                        + ", " + pedidos + " pedido" + (pedidos == 1 ? "" : "s") + ")",
                VendasPorTipoRepository.qtdTotal(geral), litrosOuVazio(geral.litros), RelatorioTabela.moeda(faturado),
                RelatorioTabela.moeda(geral.valor));

        // ---- resumo igual ao do chopp: por tipo e embalagem ----
        if (!resumo.porTipo.isEmpty()) {
            r.grupo("RESUMO POR TIPO E EMBALAGEM (LITROS)");
            VendasPorTipoRepository.escreverResumo(r, resumo.porTipo, f.analitico, "TOTAL DO RESUMO (LITROS)");
        }

        List<Cliente> todosExtras = new ArrayList<>(clientes);
        todosExtras.addAll(outros);
        if (f.equipamentosCrediario) escreverExtras(r, f, todosExtras, dh);

        int comEquip = 0, equips = 0;
        BigDecimal saldoCred = BigDecimal.ZERO;
        for (Cliente cl : todosExtras) {
            if (!cl.extras.equipamentos.isEmpty()) { comEquip++; equips += cl.extras.equipamentos.size(); }
            if (cl.extras.temCrediario) saldoCred = saldoCred.add(cl.extras.saldoFinal());
        }
        r.resumo.add(new String[]{"Clientes com pedido", String.valueOf(clientes.size())});
        r.resumo.add(new String[]{"Pedidos", pedidos + "  (" + pedidosFat + " faturados)"});
        r.resumo.add(new String[]{"Valor total", "R$ " + RelatorioTabela.moeda(geral.valor)});
        r.resumo.add(new String[]{"Faturado", "R$ " + RelatorioTabela.moeda(faturado)});
        r.resumo.add(new String[]{"Não faturado", "R$ " + RelatorioTabela.moeda(geral.valor.subtract(faturado))});
        r.resumo.add(new String[]{"Total de litros (chopp)", VendasPorTipoRepository.litros(geral.litros)});
        for (VendasPorTipoRepository.Tipo t : resumo.porTipo.values()) {
            if (t.soma.litros.signum() != 0) r.resumo.add(new String[]{VendasPorTipoRepository.nomeTipo(t.nome),
                    VendasPorTipoRepository.litros(t.soma.litros)});
        }
        if (f.equipamentosCrediario) {
            r.resumo.add(new String[]{"Clientes com equipamento", comEquip + "  (" + equips + " equipamento" + (equips == 1 ? "" : "s") + ")"});
            r.resumo.add(new String[]{"Saldo do crediário (a receber)", "R$ " + RelatorioTabela.moeda(saldoCred)});
        }
        r.notas.add("Quantidade: \"un\" = unidades/embalagens; \"L\" = chopp vendido em litro (a granel). "
                + "Litros = quantidade x litros de 1 unidade (tela \"Tipos dos produtos\"). Faturado = pedidos com NF-e / NFC-e "
                + "autorizada (regra do Faturamento)." + (f.analitico ? " Pedidos não faturados em vermelho." : ""));
        if (resumo.semTipo > 0 && !f.incluirSemTipo) {
            r.notas.add("O resumo por tipo mostra só chopp/produtos com tipo; " + resumo.semTipo + " item(ns) sem tipo ficaram fora "
                    + "do resumo (mas estão nos clientes).");
        }
        if (clientes.isEmpty()) r.notas.add("Nenhum pedido no período.");
        return r;
    }

    /** Fim do relatorio: equipamentos controlados com cada cliente e movimentacao do crediario. */
    private static void escreverExtras(RelatorioTabela r, Filtro f, List<Cliente> clientes, SimpleDateFormat dh) {
        SimpleDateFormat dia = new SimpleDateFormat("dd/MM/yyyy");
        // ---- equipamentos ----
        r.grupo("EQUIPAMENTOS CONTROLADOS COM O CLIENTE (comodato)");
        int total = 0;
        for (Cliente cl : clientes) {
            List<Equipamento> eq = cl.extras.equipamentos;
            int de = r.linhas.size();
            if (eq.isEmpty()) {
                if (f.idCliente > 0) r.linha(RelatorioTabela.Tipo.NORMAL, "   " + cl.nome + ": não possui equipamento controlado", "", "", "", "");
                marcar(r, de, cl);
                continue;
            }
            total += eq.size();
            r.linha(RelatorioTabela.Tipo.NORMAL, "   " + cl.nome + ": possui " + eq.size() + " equipamento" + (eq.size() == 1 ? "" : "s")
                            + (cl.pedidos.isEmpty() ? "  (sem pedido no período)" : ""),
                    String.valueOf(eq.size()), "", "", "");
            if (f.analitico) {
                for (Equipamento e : eq) {
                    r.linha(RelatorioTabela.Tipo.NORMAL, "         " + e.produto + "  -  " + e.identificacao
                            + (e.placa.isEmpty() ? "" : "  (placa " + e.placa + ")")
                            + (e.saida == null ? "" : "  -  saiu " + dia.format(e.saida) + " (" + java.time.temporal.ChronoUnit.DAYS.between(
                                    e.saida.toLocalDateTime().toLocalDate(), java.time.LocalDate.now()) + " dias fora)")
                            + (e.pedido.isEmpty() ? "" : "  pedido " + e.pedido), "1", "", "", "");
                }
            } else {
                Map<String, List<String>> porProduto = new TreeMap<>();
                for (Equipamento e : eq) porProduto.computeIfAbsent(e.produto, k -> new ArrayList<>()).add(e.identificacao);
                for (Map.Entry<String, List<String>> p : porProduto.entrySet()) {
                    r.linha(RelatorioTabela.Tipo.NORMAL, "         " + p.getKey() + "  (" + String.join(", ", p.getValue()) + ")",
                            String.valueOf(p.getValue().size()), "", "", "");
                }
            }
            marcar(r, de, cl);
        }
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, total == 0 ? "Nenhum equipamento controlado está com cliente"
                : "Total de equipamentos com os clientes", String.valueOf(total), "", "", "");

        // ---- crediario ----
        r.grupo("CREDIÁRIO (conta do cliente)  -  saldo anterior + compras - pagamentos = saldo");
        BigDecimal ant = BigDecimal.ZERO, comp = BigDecimal.ZERO, pag = BigDecimal.ZERO;
        int com = 0;
        for (Cliente cl : clientes) {
            Extras x = cl.extras;
            int de = r.linhas.size();
            if (!x.temCrediario) {
                if (f.idCliente > 0) r.linha(RelatorioTabela.Tipo.NORMAL, "   " + cl.nome + ": sem movimentação no crediário", "", "", "", "");
                marcar(r, de, cl);
                continue;
            }
            com++;
            ant = ant.add(x.saldoAnterior);
            comp = comp.add(x.compras);
            pag = pag.add(x.pagamentos);
            BigDecimal saldo = x.saldoFinal();
            RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, "   " + cl.nome + "   (anterior " + RelatorioTabela.moeda(x.saldoAnterior)
                            + "  + compras " + RelatorioTabela.moeda(x.compras) + "  - pagamentos " + RelatorioTabela.moeda(x.pagamentos) + ")",
                    "", "", saldo.signum() > 0 ? "DEVE" : saldo.signum() < 0 ? "CRÉDITO" : "QUITADO", RelatorioTabela.moeda(saldo));
            l.alerta = saldo.signum() > 0;
            if (f.analitico) {
                for (MovCredito m : x.movimentos) {
                    r.linha(RelatorioTabela.Tipo.NORMAL, "         " + (m.data == null ? "" : dh.format(m.data)) + "  "
                                    + (m.debito ? "COMPRA" : "PAGAMENTO") + (m.venda.isEmpty() ? "" : " pedido " + m.venda)
                                    + (m.forma.isEmpty() || m.debito ? "" : " (" + m.forma + ")") + (m.obs.isEmpty() ? "" : "  " + m.obs),
                            "", "", m.debito ? "+" : "-", RelatorioTabela.moeda(m.valor));
                }
            }
            marcar(r, de, cl);
        }
        BigDecimal saldoTot = ant.add(comp).subtract(pag);
        r.linha(RelatorioTabela.Tipo.SUBTOTAL, com == 0 ? "Nenhum cliente com saldo ou movimentação no crediário"
                        : "Total crediário (" + com + " cliente" + (com == 1 ? "" : "s") + ": anterior " + RelatorioTabela.moeda(ant)
                        + " + compras " + RelatorioTabela.moeda(comp) + " - pagamentos " + RelatorioTabela.moeda(pag) + ")",
                "", "", "", RelatorioTabela.moeda(saldoTot));
    }

    /** Linhas de "de" ate o fim pertencem ao cliente (duplo clique na tela abre a ficha so dele). */
    private static void marcar(RelatorioTabela r, int de, Cliente cl) {
        Integer id = idDoCliente(cl.nome);
        if (id == null) return;
        for (int i = de; i < r.linhas.size(); i++) r.linhas.get(i).chave = String.valueOf(id);
    }

    private static String litrosPorTipo(Cliente cl) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, BigDecimal> e : cl.litrosPorTipo.entrySet()) {
            String n = e.getKey().replace("CHOPP ", "").replace(" (PILSEN)", "");
            n = n.isEmpty() ? n : n.charAt(0) + n.substring(1).toLowerCase(Locale.ROOT);
            sb.append(sb.length() == 0 ? "" : ", ").append(n)
                    .append(' ').append(VendasPorTipoRepository.litros(e.getValue()));
        }
        return sb.toString();
    }

    private static String litrosOuVazio(BigDecimal l) {
        return l == null || l.signum() == 0 ? "" : VendasPorTipoRepository.litros(l);
    }
}
