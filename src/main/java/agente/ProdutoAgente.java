package agente;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1.26.0: cadastro de produto pelo App de Vendas (só administrador; Wi-Fi, internet e Painel).
 *  - ativar / inativar (mesma marca do Cadastro de Produtos: inativo some do PDV, orçamento e celular);
 *  - alterar descrição, preço e EAN;
 *  - incluir produto novo copiando a tributação (loja, NCM, CFOP, grupo, alíquotas e complemento) de um produto MODELO,
 *    para a nota fiscal não ser rejeitada. O estoque do produto novo entra pela Contagem (Kardex).
 */
final class ProdutoAgente {

    private ProdutoAgente() { }

    private static final long LIMITE_CODIGO_INTERNO = 10_000_000L;   // mesmo do Cadastro de Produtos
    private static final String[] UNIDADES = {"UN", "L", "KG", "CX", "PCT", "SC", "FD", "M", "PC", "G", "ML", "BARRIL", "DZ", "LT"};

    static Map<String, Object> detalhe(int controle) throws Exception {
        try (Connection c = ClienteAgente.conexao()) {
            util.ProdutoAtivo.garantir(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT p.controle, p.codigo_produto, p.ean, p.descricao, p.preco, p.unidade, p.ncm, "
                    + "p.cfop, " + util.ProdutoAtivo.coluna(c, "p.") + " AS ativo "
                    + "FROM produtos p WHERE p.controle = ?")) {
                ps.setInt(1, controle);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Produto " + controle + " nao encontrado.");
                    Map<String, Object> p = Json.obj("controle", rs.getInt("controle"), "codigo", nvl(rs.getString("codigo_produto")),
                            "ean", nvl(rs.getString("ean")), "descricao", nvl(rs.getString("descricao")),
                            "preco", rs.getBigDecimal("preco") == null ? BigDecimal.ZERO : rs.getBigDecimal("preco"),
                            "unidade", nvl(rs.getString("unidade")), "ncm", nvl(rs.getString("ncm")), "cfop", nvl(rs.getString("cfop")),
                            "ativo", util.ProdutoAtivo.ativo(rs));
                    p.put("regraOrigem", regraOrigem(controle));
                    return Json.obj("ok", true, "produto", p, "unidades", UNIDADES);
                }
            }
        }
    }

    // ---- 1.27.1: produto origem (ex.: barril de chopp tira os litros do chopp a granel) pelo app
    private static Map<String, Object> regraOrigem(int controle) {
        try {
            estoque.ProdutoOrigem.Regra r = estoque.ProdutoOrigem.carregar(controle);
            if (r == null) return null;
            return Json.obj("origem", r.origem, "origemCodigo", r.origemCodigo, "origemDescricao", r.origemDescricao,
                    "origemUnidade", r.origemUnidade.trim(), "origemSaldo", estoque.ProdutoOrigem.fmt(r.origemSaldo),
                    "fator", estoque.ProdutoOrigem.fmt(r.fator), "saldo", estoque.ProdutoOrigem.fmt(r.saldo),
                    "atualizado", r.atualizado, "usuario", r.usuario);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 1.27.1: visão pela ORIGEM (ex.: 100294 CHOPP KREMER PILSEN): os produtos que já baixam dela e, com q,
     * os produtos encontrados na busca (ex.: PILSEN) para informar a capacidade de cada um (barril 10 = 10, growler = 1).
     */
    static Map<String, Object> derivados(int origem, String q) throws Exception {
        if (origem <= 0) throw new IllegalArgumentException("Produto invalido.");
        Map<Integer, estoque.ProdutoOrigem.Regra> regras = new java.util.HashMap<>();
        for (estoque.ProdutoOrigem.Regra r : estoque.ProdutoOrigem.listar(0)) regras.put(r.controle, r);
        estoque.ProdutoOrigem.Regra daOrigem = regras.get(origem);
        List<Map<String, Object>> l = new ArrayList<>();
        java.util.Set<Integer> ja = new java.util.HashSet<>();
        for (estoque.ProdutoOrigem.Regra r : regras.values()) {
            if (r.origem != origem) continue;
            ja.add(r.controle);
            l.add(Json.obj("controle", r.controle, "codigo", r.codigo, "descricao", r.descricao, "unidade", r.unidade.trim(),
                    "saldo", estoque.ProdutoOrigem.fmt(r.saldo), "fator", estoque.ProdutoOrigem.fmt(r.fator), "ligado", true));
        }
        l.sort((a, b) -> Json.str(a, "descricao").compareTo(Json.str(b, "descricao")));
        String t = q == null ? "" : q.trim();
        if (!t.isEmpty()) {
            int n = 0;
            for (estoque.EstoqueMateriaisRepository.Produto p : new estoque.EstoqueMateriaisRepository().pesquisar(t)) {
                if (p.controle == origem || ja.contains(p.controle)) continue;
                if (++n > 60) break;
                estoque.ProdutoOrigem.Regra outra = regras.get(p.controle);
                String aviso = p.controlaUnidades ? "Controlado por unidade (equipamento): nao usa origem"
                        : outra != null ? "Ja baixa de " + outra.origemCodigo + " " + outra.origemDescricao + " (" + estoque.ProdutoOrigem.fmt(outra.fator) + ")"
                        : regrasComoOrigem(regras, p.controle) ? "E origem de outros produtos" : "";
                l.add(Json.obj("controle", p.controle, "codigo", p.codigoProduto, "descricao", p.descricao, "unidade", p.unidade,
                        "saldo", estoque.ProdutoOrigem.fmt(p.saldo), "fator", "", "ligado", false, "ativo", p.ativo,
                        "bloqueado", p.controlaUnidades || regrasComoOrigem(regras, p.controle), "aviso", aviso));
            }
        }
        return Json.obj("ok", true, "origemTemRegra", daOrigem != null,
                "avisoOrigem", daOrigem == null ? "" : "Este produto ja baixa de " + daOrigem.origemCodigo + " " + daOrigem.origemDescricao
                        + ": ele nao pode ser origem de outros.", "produtos", l);
    }

    private static boolean regrasComoOrigem(Map<Integer, estoque.ProdutoOrigem.Regra> regras, int controle) {
        for (estoque.ProdutoOrigem.Regra r : regras.values()) if (r.origem == controle) return true;
        return false;
    }

    /** corpo: origem, itens [{controle, fator}] - fator > 0 grava; fator vazio/0 remove a regra (se for desta origem). */
    static Map<String, Object> gravarDerivados(Map<String, Object> corpo, String usuario) throws Exception {
        int origem = Json.inteiro(corpo, "origem", 0);
        if (origem <= 0) throw new IllegalArgumentException("Produto origem invalido.");
        String quem = "APP:" + (usuario == null ? "" : usuario.replaceFirst("^PAINEL:", ""));
        List<String> feitos = new ArrayList<>(), erros = new ArrayList<>();
        for (Object o : Json.lista(corpo, "itens")) {
            if (!(o instanceof Map)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> it = (Map<String, Object>) o;
            int ctrl = Json.inteiro(it, "controle", 0);
            BigDecimal f = Json.num(it, "fator");
            try {
                if (f == null || f.signum() <= 0) {
                    estoque.ProdutoOrigem.Regra r = estoque.ProdutoOrigem.carregar(ctrl);
                    if (r != null && r.origem == origem) { estoque.ProdutoOrigem.remover(ctrl); feitos.add(ctrl + " removido"); }
                } else {
                    estoque.ProdutoOrigem.salvar(ctrl, origem, f.doubleValue(), quem);
                    feitos.add(ctrl + " = " + estoque.ProdutoOrigem.fmt(f.doubleValue()));
                }
            } catch (IllegalArgumentException e) {
                erros.add("Produto " + ctrl + ": " + e.getMessage());
            }
        }
        if (!feitos.isEmpty()) AgenteVendas.log("Produtos da origem " + origem + " pelo app (" + usuario + "): " + String.join("; ", feitos));
        Map<String, Object> r = derivados(origem, "");
        r.put("mensagem", (feitos.isEmpty() ? "Nada mudou." : feitos.size() + " produto(s) alterado(s).")
                + (erros.isEmpty() ? "" : "\n" + String.join("\n", erros)));
        r.put("erros", erros);
        return r;
    }

    /** corpo: controle + (origem, fator) para gravar | remover:true | transferir:quantidade. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> origem(Map<String, Object> corpo, String usuario) throws Exception {
        int controle = Json.inteiro(corpo, "controle", 0);
        if (controle <= 0) throw new IllegalArgumentException("Produto invalido.");
        String quem = usuario == null ? "" : usuario.replaceFirst("^PAINEL:", "");
        String msg;
        if (Json.bool(corpo, "remover")) {
            estoque.ProdutoOrigem.remover(controle);
            msg = "Regra removida: a venda baixa so o proprio produto.";
        } else if (corpo.containsKey("transferir")) {
            BigDecimal q = Json.num(corpo, "transferir");
            if (q == null || q.signum() <= 0) throw new IllegalArgumentException("Informe a quantidade a transferir.");
            estoque.ProdutoOrigem.transferirManual(controle, q.doubleValue(), "APP:" + quem, "Transferencia pelo App de Vendas");
            msg = "Transferido: " + estoque.ProdutoOrigem.fmt(q.doubleValue()) + " da origem para o produto.";
        } else {
            int origem = Json.inteiro(corpo, "origem", 0);
            BigDecimal fator = Json.num(corpo, "fator");
            estoque.ProdutoOrigem.salvar(controle, origem, fator == null ? 0 : fator.doubleValue(), "APP:" + quem);
            msg = "Regra gravada: cada unidade vendida tira " + estoque.ProdutoOrigem.fmt(fator.doubleValue()) + " do produto origem.";
        }
        AgenteVendas.log("Produto origem pelo app (" + usuario + "): produto " + controle + " - " + msg);
        return Json.obj("ok", true, "mensagem", msg, "produto", detalhe(controle).get("produto"));
    }

    /** corpo: controle, descricao, preco, ean, ativo (true/false). Só muda o que veio. */
    static Map<String, Object> alterar(Map<String, Object> corpo, String usuario) throws Exception {
        int controle = Json.inteiro(corpo, "controle", 0);
        if (controle <= 0) throw new IllegalArgumentException("Produto invalido.");
        @SuppressWarnings("unchecked") Map<String, Object> antes = (Map<String, Object>) detalhe(controle).get("produto");
        String desc = corpo.containsKey("descricao") ? limpar(Json.str(corpo, "descricao")).toUpperCase() : null;
        BigDecimal preco = corpo.containsKey("preco") ? valor(Json.str(corpo, "preco")) : null;
        String ean = corpo.containsKey("ean") ? Json.str(corpo, "ean").replaceAll("\\D", "") : null;
        Boolean ativo = corpo.containsKey("ativo") ? Json.bool(corpo, "ativo") : null;

        if (desc != null && desc.length() < 3) throw new IllegalArgumentException("Descricao muito curta.");
        if (desc != null && desc.length() > 120) desc = desc.substring(0, 120);
        if (preco != null && preco.signum() < 0) throw new IllegalArgumentException("Preco invalido.");
        if (ean != null && !ean.isEmpty() && (ean.length() < 8 || ean.length() > 14)) throw new IllegalArgumentException("EAN invalido (8 a 14 numeros).");

        List<String> mudou = new ArrayList<>();
        try (Connection c = ClienteAgente.conexao()) {
            if (ean != null && !ean.isEmpty()) eanLivre(c, ean, controle);
            StringBuilder set = new StringBuilder();
            List<Object> par = new ArrayList<>();
            if (desc != null && !desc.equals(Json.str(antes, "descricao"))) { set.append("descricao = ?"); par.add(desc); mudou.add("descricao: " + desc); }
            if (preco != null && preco.compareTo(Json.num(antes, "preco")) != 0) {
                set.append(set.length() > 0 ? ", " : "").append("preco = ?"); par.add(preco); mudou.add("preco: " + preco.toPlainString());
            }
            if (ean != null && !ean.equals(Json.str(antes, "ean"))) {
                set.append(set.length() > 0 ? ", " : "").append("ean = ?"); par.add(ean.isEmpty() ? null : ean); mudou.add("EAN: " + (ean.isEmpty() ? "(sem)" : ean));
            }
            if (set.length() > 0) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET " + set + " WHERE controle = ?")) {
                    int i = 1;
                    for (Object o : par) ps.setObject(i++, o);
                    ps.setInt(i, controle);
                    ps.executeUpdate();
                }
            }
            if (ativo != null && ativo != Json.bool(antes, "ativo")) {
                util.ProdutoAtivo.definir(c, controle, ativo);
                mudou.add(ativo ? "REATIVADO" : "INATIVADO");
            }
        }
        if (mudou.isEmpty()) return Json.obj("ok", true, "mensagem", "Nada mudou.", "produto", antes);
        avisarTelas();
        AgenteVendas.log("Produto pelo app (" + usuario + "): " + controle + " " + Json.str(antes, "descricao") + " - " + String.join("; ", mudou));
        return Json.obj("ok", true, "mensagem", "Produto atualizado: " + String.join("; ", mudou), "produto", detalhe(controle).get("produto"));
    }

    /** corpo: modelo (controle do produto que empresta a tributação), descricao, unidade, preco, ean, ncm (opcional). */
    static Map<String, Object> incluir(Map<String, Object> corpo, String usuario) throws Exception {
        int modelo = Json.inteiro(corpo, "modelo", 0);
        String desc = limpar(Json.str(corpo, "descricao")).toUpperCase();
        String unidade = Json.str(corpo, "unidade").trim().toUpperCase();
        BigDecimal preco = valor(Json.str(corpo, "preco"));
        String ean = Json.str(corpo, "ean").replaceAll("\\D", "");
        String ncm = Json.str(corpo, "ncm").replaceAll("\\D", "");
        if (modelo <= 0) throw new IllegalArgumentException("Escolha o produto modelo (de onde vem a tributacao da nota).");
        if (desc.length() < 3) throw new IllegalArgumentException("Informe a descricao.");
        if (desc.length() > 120) desc = desc.substring(0, 120);
        if (preco == null || preco.signum() <= 0) throw new IllegalArgumentException("Informe o preco de venda.");
        if (!ean.isEmpty() && (ean.length() < 8 || ean.length() > 14)) throw new IllegalArgumentException("EAN invalido (8 a 14 numeros).");
        if (!ncm.isEmpty() && ncm.length() != 8) throw new IllegalArgumentException("NCM tem 8 numeros.");

        int novo;
        String codigo;
        try (Connection c = ClienteAgente.conexao()) {
            util.ProdutoAtivo.garantir(c);
            if (!ean.isEmpty()) eanLivre(c, ean, 0);
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM produtos WHERE UPPER(TRIM(descricao)) = ? LIMIT 1")) {
                ps.setString(1, desc);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) throw new IllegalArgumentException("Ja existe um produto com a descricao " + desc + ".");
                }
            }
            // tributação do modelo
            String loja, ncmM, cfop, grupo, uniM;
            double icms, ipi, pis, cofins;
            try (PreparedStatement ps = c.prepareStatement("SELECT loja, ncm, cfop, grupo, unidade, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins "
                    + "FROM produtos WHERE controle = ?")) {
                ps.setInt(1, modelo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Produto modelo " + modelo + " nao encontrado.");
                    loja = rs.getString("loja"); ncmM = nvl(rs.getString("ncm")).trim(); cfop = nvl(rs.getString("cfop")).trim();
                    grupo = nvl(rs.getString("grupo")).trim(); uniM = nvl(rs.getString("unidade")).trim();
                    icms = rs.getDouble("aliq_icms"); ipi = rs.getDouble("aliq_ipi"); pis = rs.getDouble("aliq_pis"); cofins = rs.getDouble("aliq_cofins");
                }
            }
            if (unidade.isEmpty()) unidade = uniM.isEmpty() ? "UN" : uniM;
            if (unidade.length() > 6) unidade = unidade.substring(0, 6);
            if (ncm.isEmpty()) ncm = ncmM;
            if (!fiscal.EmissorNfceService.ncmValido(ncm))
                throw new IllegalArgumentException("NCM invalido (" + (ncm.isEmpty() ? "vazio" : ncm) + "). Informe o NCM do produto ou escolha outro modelo.");

            c.setAutoCommit(false);
            try {
                codigo = proximoCodigo(c);
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO produtos (loja, codigo_produto, ean, descricao, preco, preco_margem, custo, margem, "
                        + "unidade, ncm, cfop, grupo, fornecedor, estoque_minimo, estoque_maximo, saldo_estoque, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, "
                        + "data_cadastro, estoque) VALUES (?, ?, ?, ?, ?, 0, 0, 0, ?, ?, ?, ?, NULL, 0, 0, 0, ?, ?, ?, ?, CURRENT_DATE, 0)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setObject(1, loja == null || loja.trim().isEmpty() ? null : (Object) loja.trim());
                    ps.setLong(2, Long.parseLong(codigo));
                    ps.setString(3, ean.isEmpty() ? null : ean);
                    ps.setString(4, desc);
                    ps.setBigDecimal(5, preco);
                    ps.setString(6, unidade);
                    ps.setString(7, ncm);
                    ps.setString(8, cfop);
                    ps.setString(9, grupo);
                    ps.setDouble(10, icms);
                    ps.setDouble(11, ipi);
                    ps.setDouble(12, pis);
                    ps.setDouble(13, cofins);
                    ps.executeUpdate();
                    novo = 0;
                    try (ResultSet rk = ps.getGeneratedKeys()) { if (rk.next()) novo = rk.getInt(1); }
                }
                if (novo <= 0) {
                    try (PreparedStatement ps = c.prepareStatement("SELECT MAX(controle) FROM produtos WHERE codigo_produto = ?")) {
                        ps.setString(1, codigo);
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) novo = rs.getInt(1); }
                    }
                }
                copiarComplemento(c, modelo, novo);
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
        avisarTelas();
        AgenteVendas.log("Produto incluido pelo app (" + usuario + "): " + novo + " cod " + codigo + " " + desc + " (modelo " + modelo + ")");
        return Json.obj("ok", true, "mensagem", "Produto incluido: " + desc + " (cod " + codigo + "). Lance o estoque em Contagem.",
                "produto", detalhe(novo).get("produto"));
    }

    /** Copia a linha do produto_complemento do modelo (CST, origem, etc.), sem o controle por unidade nem a localização. */
    private static void copiarComplemento(Connection c, int modelo, int novo) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM produto_complemento WHERE controle = ?")) {
            ps.setInt(1, modelo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return;
                ResultSetMetaData md = rs.getMetaData();
                StringBuilder cols = new StringBuilder(), vals = new StringBuilder();
                List<Object> par = new ArrayList<>();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    String col = md.getColumnLabel(i);
                    String l = col.toLowerCase();
                    if (md.isAutoIncrement(i) || l.equals("id")) continue;
                    if (l.equals("armazem") || l.equals("corredor") || l.equals("prateleira") || l.equals("posicao")) continue;
                    if (!col.matches("[A-Za-z0-9_]+")) continue;
                    Object v = l.equals("controle") ? novo : l.equals("controla_unidades") ? 0 : rs.getObject(i);
                    cols.append(cols.length() > 0 ? ", " : "").append(col);
                    vals.append(vals.length() > 0 ? ", ?" : "?");
                    par.add(v);
                }
                if (par.isEmpty()) return;
                try (PreparedStatement ins = c.prepareStatement("INSERT INTO produto_complemento (" + cols + ") VALUES (" + vals + ")")) {
                    for (int i = 0; i < par.size(); i++) ins.setObject(i + 1, par.get(i));
                    ins.executeUpdate();
                }
            }
        } catch (java.sql.SQLSyntaxErrorException semTabela) {
            // instalação sem produto_complemento: segue só com a tributação da tabela produtos
        }
    }

    private static String proximoCodigo(Connection c) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT MAX(CAST(codigo_produto AS UNSIGNED)) FROM produtos "
                + "WHERE codigo_produto REGEXP '^[0-9]+$' AND CAST(codigo_produto AS UNSIGNED) < ?")) {
            ps.setLong(1, LIMITE_CODIGO_INTERNO);
            try (ResultSet rs = ps.executeQuery()) { return String.valueOf((rs.next() ? rs.getLong(1) : 0) + 1); }
        }
    }

    private static void eanLivre(Connection c, String ean, int controle) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT controle, descricao FROM produtos WHERE ean = ? AND controle <> ? LIMIT 1")) {
            ps.setString(1, ean);
            ps.setInt(2, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) throw new IllegalArgumentException("Este EAN ja esta no produto " + rs.getInt(1) + " - " + nvl(rs.getString(2)).trim() + ".");
            }
        }
    }

    /** Tela de vendas do desktop aberta neste computador recarrega os produtos. */
    private static void avisarTelas() {
        try { visao.SistemaVendasSAPExtendido.notificarProdutosAlterados(); } catch (Throwable ignored) { }
    }

    private static BigDecimal valor(String s) {
        String t = s == null ? "" : s.trim().replace("R$", "").replace(" ", "");
        if (t.isEmpty()) return null;
        if (t.indexOf(',') >= 0) t = t.replace(".", "").replace(',', '.');
        try { return new BigDecimal(t).setScale(2, java.math.RoundingMode.HALF_UP); } catch (Exception e) { throw new IllegalArgumentException("Preco invalido: " + s); }
    }

    private static String limpar(String s) { return s == null ? "" : s.replaceAll("[\\r\\n\\t]", " ").replaceAll("\\s+", " ").trim(); }

    private static String nvl(String s) { return s == null ? "" : s; }
}
