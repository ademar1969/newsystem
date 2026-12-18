package agente;

import estoque.EstoqueMateriaisRepository;
import estoque.EstoqueMateriaisRepository.Operacao;
import estoque.EstoqueMateriaisRepository.Produto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1.25.0: aba Estoque do App de Vendas (só administrador; Wi-Fi, internet e Painel).
 * Lança a CONTAGEM (inventário: o estoque passa a ser o número contado) ou uma ENTRADA (soma) pelo mesmo caminho
 * da tela EST - Estoque de Materiais do desktop (EstoqueMateriaisRepository.lancar): trava o produto, confere se o
 * saldo não mudou, atualiza as colunas de estoque e grava o Kardex, tudo numa transação.
 * Mesmas regras do desktop: produto controlado por unidade (chopeira) não é ajustado aqui; contagem que BAIXA o
 * estoque exige um segundo administrador (usuário e senha), diferente de quem está no app.
 */
final class EstoqueAgente {

    private EstoqueAgente() { }

    static final String ORIGEM = "App de Vendas";
    private static final Map<String, long[]> TENTATIVAS = new java.util.concurrent.ConcurrentHashMap<>();   // usuario -> {falhas, bloqueadoAte}

    static Map<String, Object> pesquisar(String termo) throws Exception {
        String t = termo == null ? "" : termo.trim();
        if (t.isEmpty()) throw new IllegalArgumentException("Informe o produto (descricao, codigo ou EAN).");
        List<Map<String, Object>> l = new ArrayList<>();
        for (Produto p : new EstoqueMateriaisRepository().pesquisar(t)) {
            l.add(produto(p));
            if (l.size() >= 60) break;
        }
        return Json.obj("ok", true, "produtos", l);
    }

    private static Map<String, Object> produto(Produto p) {
        return Json.obj("controle", p.controle, "codigo", p.codigoProduto, "ean", p.ean, "descricao", p.descricao,
                "unidade", p.unidade, "saldo", BigDecimal.valueOf(p.saldo).stripTrailingZeros().toPlainString(),
                "controlaUnidades", p.controlaUnidades, "ativo", p.ativo);
    }

    /**
     * corpo: controle, quantidade, modo ("contagem" = substituir | "entrada" = somar), saldoEsperado (o que o app mostrou),
     * motivo (opcional), segundoUsuario / segundaSenha (só quando a contagem baixa o estoque).
     */
    static Map<String, Object> gravar(Map<String, Object> corpo, String usuario) throws Exception {
        int controle = Json.inteiro(corpo, "controle", 0);
        if (controle <= 0) throw new IllegalArgumentException("Produto invalido.");
        double qtd = numero(Json.str(corpo, "quantidade"));
        double esperado = numero(Json.str(corpo, "saldoEsperado"));
        boolean entrada = "entrada".equalsIgnoreCase(Json.str(corpo, "modo"));
        if (Double.isNaN(qtd) || qtd < 0) throw new IllegalArgumentException("Quantidade invalida.");
        if (entrada && qtd <= 0) throw new IllegalArgumentException("Informe a quantidade da entrada.");
        if (qtd > 10_000_000) throw new IllegalArgumentException("Quantidade grande demais. Confira o numero.");
        if (Double.isNaN(esperado)) throw new IllegalArgumentException("Abra o produto de novo e lance outra vez.");

        EstoqueMateriaisRepository repo = new EstoqueMateriaisRepository();
        Produto p = repo.buscar(controle);
        if (p == null) throw new IllegalArgumentException("Produto " + controle + " nao encontrado.");
        if (p.controlaUnidades)
            throw new IllegalArgumentException("Este produto e controlado por unidade (chopeira / equipamento). O saldo dele vem das "
                    + "unidades: ajuste no sistema, em Estoque > Produtos Controlados.");
        Operacao op = entrada ? Operacao.ENTRADA : Operacao.INVENTARIO;
        double delta = EstoqueMateriaisRepository.calcularDelta(op, qtd, esperado);

        String autorizado = usuario;
        if (delta < 0) {
            // regra do desktop: baixar estoque exige DOIS administradores diferentes
            String u2 = Json.str(corpo, "segundoUsuario").trim(), s2 = Json.str(corpo, "segundaSenha");
            if (u2.isEmpty() || s2.isEmpty())
                return Json.obj("ok", false, "precisaSegundoAdmin", true, "mensagem", "A contagem BAIXA o estoque em "
                        + fmt(-delta) + " " + p.unidade + ". Pela regra do sistema, outro administrador precisa confirmar com a senha dele.");
            if (u2.equalsIgnoreCase(limpo(usuario)))
                throw new IllegalArgumentException("O segundo administrador tem que ser outra pessoa (nao " + limpo(usuario) + ").");
            long[] t = TENTATIVAS.computeIfAbsent(limpo(usuario).toLowerCase(), k -> new long[2]);
            if (t[1] > System.currentTimeMillis()) throw new IllegalArgumentException("Muitas tentativas de senha. Aguarde 1 minuto.");
            int perfil = new visao.AutenticadorBanco().autenticarEObterPerfil(u2, s2);
            if (perfil == 1) TENTATIVAS.remove(limpo(usuario).toLowerCase());
            else if (++t[0] >= 5) { t[0] = 0; t[1] = System.currentTimeMillis() + 60_000; }
            if (perfil != 1) {
                AgenteVendas.log("Estoque pelo app: segundo administrador recusado (" + u2 + ")");
                throw new IllegalArgumentException(perfil < 0 ? "Usuario ou senha do segundo administrador invalidos."
                        : u2 + " nao e administrador.");
            }
            autorizado = limpo(usuario) + " / " + u2;
        }
        String motivo = Json.str(corpo, "motivo").trim();
        if (motivo.length() < 5) motivo = entrada ? "Entrada lancada pelo App de Vendas" : "Contagem pelo App de Vendas";
        long antesId = ultimoMovimento(controle, 0);
        double gravado = repo.lancar(controle, op, qtd, motivo, null, null, limpo(usuario), autorizado, esperado, ORIGEM);
        long movimento = ultimoMovimento(controle, antesId);   // 1.25.1: para imprimir o comprovante pelo Kardex
        Produto depois = repo.buscar(controle);
        String impressao = "";
        if (movimento > 0 && Json.bool(corpo, "imprimir")) {
            try {
                imprimir(java.util.Collections.singletonList(movimento), usuario);
                impressao = "Comprovante enviado para a termica da loja.";
            } catch (Exception e) {
                impressao = "Gravado, mas nao imprimiu: " + ClienteAgente.msg(e);
            }
        }
        AgenteVendas.log("Estoque pelo app: " + p.descricao + " (" + controle + ") " + fmt(esperado) + " -> "
                + fmt(depois == null ? esperado + gravado : depois.saldo) + " por " + autorizado);
        return Json.obj("ok", true, "mensagem", gravado == 0 ? "Contagem confere: estoque continua " + fmt(esperado) + " " + p.unidade + "."
                        : "Estoque de " + p.descricao + ": " + fmt(esperado) + " -> " + fmt(depois == null ? esperado + gravado : depois.saldo) + " " + p.unidade,
                "antes", fmt(esperado), "diferenca", fmt(gravado), "produto", depois == null ? produto(p) : produto(depois),
                "movimento", movimento, "tipo", entrada ? "Entrada" : "Contagem", "impressao", impressao);
    }

    /** Maior id do Kardex (estoque_movimento) do produto, lançado pelo app depois de "depoisDe". 0 = nenhum. */
    private static long ultimoMovimento(int controle, long depoisDe) {
        try (java.sql.Connection c = ClienteAgente.conexao(); java.sql.PreparedStatement ps = c.prepareStatement(
                "SELECT MAX(id) FROM estoque_movimento WHERE controle = ? AND id > ?" + (depoisDe > 0 ? " AND origem = ?" : ""))) {
            ps.setInt(1, controle);
            ps.setLong(2, depoisDe);
            if (depoisDe > 0) ps.setString(3, ORIGEM);
            try (java.sql.ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0; }
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 1.25.1: comprovante dos ajustes na impressora TERMICA configurada no NewSystem desta loja.
     * Os dados vêm do Kardex (o que foi gravado de verdade), só de movimentos lançados pelo app.
     */
    static Map<String, Object> imprimir(List<?> ids, String usuario) throws Exception {
        List<Long> lista = new ArrayList<>();
        for (Object o : ids) {
            try { long v = Long.parseLong(String.valueOf(o).trim().replaceAll("\\.0+$", "")); if (v > 0 && lista.size() < 300) lista.add(v); }
            catch (Exception ignored) { }
        }
        if (lista.isEmpty()) throw new IllegalArgumentException("Nenhum ajuste para imprimir.");
        if (!termica.ImpressoraTermica.configurada())
            throw new IllegalStateException("A impressora termica nao esta configurada (ou esta desligada) no NewSystem desta loja. "
                    + "Configure em Configuracoes > Impressora termica.");
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < lista.size(); i++) in.append(i == 0 ? "?" : ",?");
        List<String[]> linhas = new ArrayList<>();   // descricao, controle, tipo, antes, depois, qtd, unidade, autorizado, hora
        String autorizados = "";
        try (java.sql.Connection c = ClienteAgente.conexao(); java.sql.PreparedStatement ps = c.prepareStatement(
                "SELECT m.id, m.controle, m.descricao, m.tipo, m.quantidade, m.saldo_anterior, m.saldo_posterior, m.autorizado_por, "
                        + "m.data_hora, p.unidade FROM estoque_movimento m LEFT JOIN produtos p ON p.controle = m.controle "
                        + "WHERE m.origem = ? AND m.id IN (" + in + ") ORDER BY m.id")) {
            ps.setString(1, ORIGEM);
            for (int i = 0; i < lista.size(); i++) ps.setLong(i + 2, lista.get(i));
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("dd/MM HH:mm");
                while (rs.next()) {
                    String aut = rs.getString("autorizado_por") == null ? "" : rs.getString("autorizado_por").trim();
                    if (!aut.isEmpty() && !autorizados.contains(aut)) autorizados += (autorizados.isEmpty() ? "" : "; ") + aut;
                    String tp = String.valueOf(rs.getString("tipo"));
                    linhas.add(new String[]{rs.getString("descricao") == null ? "" : rs.getString("descricao").trim(),
                            String.valueOf(rs.getInt("controle")),
                            tp.contains("INVENT") ? "Contagem" : tp.contains("ENTRADA") ? "Entrada" : tp,
                            fmt(rs.getDouble("saldo_anterior")), fmt(rs.getDouble("saldo_posterior")), fmt(rs.getDouble("quantidade")),
                            rs.getString("unidade") == null ? "" : rs.getString("unidade").trim(),
                            aut, util.DataBanco.ler(rs, "data_hora") == null ? "" : hm.format(util.DataBanco.ler(rs, "data_hora"))});
                }
            }
        }
        if (linhas.isEmpty()) throw new IllegalArgumentException("Ajustes nao encontrados no Kardex.");

        termica.ConfigTermica cfg = termica.ImpressoraTermica.config();
        int col = Math.max(24, cfg.colunas);
        List<String> l = new ArrayList<>();
        l.add(centro("AJUSTE DE ESTOQUE", col));
        String emp = AgenteVendas.empresa();
        if (emp != null && !emp.trim().isEmpty()) l.add(centro(emp.trim(), col));
        l.add(centro(new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").format(new java.util.Date()) + " - " + limpo(usuario), col));
        l.add(repetir('=', col));
        for (String[] x : linhas) {
            l.add(x[0] + " (" + x[1] + ")");
            String q = (x[5].startsWith("-") ? "" : "+") + x[5];
            String meio = "  " + x[2] + " " + x[3] + " -> " + x[4] + " " + x[6];
            if (meio.length() + q.length() + 1 <= col) l.add(meio + repetir(' ', col - meio.length() - q.length()) + q);
            else { l.add(meio); l.add(repetir(' ', Math.max(0, col - q.length())) + q); }
            l.add("  " + x[8]);
        }
        l.add(repetir('=', col));
        l.add("Itens ajustados: " + linhas.size());
        if (!autorizados.isEmpty()) l.add("Autorizado: " + autorizados);
        l.add("Origem: App de Vendas (Kardex)");
        l.add("");
        l.add("");
        l.add("Conferido por: " + repetir('_', Math.max(8, col - 15)));
        termica.ImpressoraTermica.enviar(cfg, termica.ImpressoraTermica.montar(cfg, l));
        AgenteVendas.log("Estoque pelo app: comprovante de " + linhas.size() + " ajuste(s) impresso na termica (" + limpo(usuario) + ")");
        return Json.obj("ok", true, "mensagem", "Comprovante de " + linhas.size() + " ajuste(s) enviado para a termica da loja.");
    }

    private static String repetir(char ch, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(ch);
        return sb.toString();
    }

    private static String centro(String s, int col) {
        if (s.length() >= col) return s;
        return repetir(' ', (col - s.length()) / 2) + s;
    }

    private static String limpo(String usuario) { return usuario == null ? "" : usuario.replaceFirst("^PAINEL:", "").trim(); }

    private static double numero(String s) {
        String t = s == null ? "" : s.trim().replace(" ", "");
        if (t.isEmpty()) return Double.NaN;
        if (t.indexOf(',') >= 0) t = t.replace(".", "").replace(',', '.');
        try { return Double.parseDouble(t); } catch (Exception e) { return Double.NaN; }
    }

    private static String fmt(double v) {
        return BigDecimal.valueOf(Math.round(v * 1000) / 1000.0).stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
