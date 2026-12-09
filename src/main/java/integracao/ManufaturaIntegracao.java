package integracao;

import manufatura.ManufaturaRepository;
import manufatura.ManufaturaRepository.FichaCusto;
import manufatura.ManufaturaRepository.Insumo;
import manufatura.ManufaturaRepository.LinhaCusto;
import manufatura.ManufaturaRepository.Lote;
import manufatura.ManufaturaRepository.Produto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.34.0: Manufatura (fábrica de cerveja) para o Painel de Gestão - SÓ CONSULTA.
 * Manda a foto completa (insumos com estoque e custo, produtos com a ficha de custo e os últimos lotes) só quando
 * algo mudou (hash no int_config). Loja que nunca abriu a Manufatura (sem a tabela fab_produto) não manda nada
 * e as tabelas NÃO são criadas aqui. Nada é alterado na Manufatura.
 */
final class ManufaturaIntegracao {

    static final String HASH = "HASH_MANUFATURA_NUVEM";

    private ManufaturaIntegracao() { }

    /** Uma linha para o relatório do agente, ou null quando nada mudou / loja sem Manufatura. Nunca lança erro. */
    static String sincronizar(IntegracaoService svc) {
        try {
            if (!temManufatura(svc.local())) return null;
            ManufaturaRepository repo = new ManufaturaRepository();
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm");

            List<Object> insumos = new ArrayList<>();
            for (Insumo i : repo.insumos(null, false)) {
                insumos.add(obj("codigo", i.codigo, "descricao", i.descricao, "categoria", i.categoria, "unidade", i.unidade,
                        "custo", i.custoUnitario, "ultimoCusto", i.ultimoCusto, "estoque", i.estoque, "minimo", i.estoqueMinimo, "fornecedor", i.fornecedor, "grupo", i.grupo, "origem", i.origem,
                        "validade", i.validade == null ? "" : i.validade.toString(),
                        "produtoSistema", i.controleProduto == null ? "" : i.controleProduto + " - " + i.descricaoProdutoSistema,
                        "ativo", i.ativo));
            }

            List<Object> produtos = new ArrayList<>();
            for (Produto p : repo.produtos(false)) {
                Map<String, Object> m = obj("id", p.id, "codigo", p.codigo, "descricao", p.descricao, "estilo", p.estilo,
                        "volumeLote", p.volumeLote, "litrosPorUnidade", p.litrosPorUnidade, "rendimento", p.rendimentoPct,
                        "diasQuarentena", p.diasQuarentena, "ativo", p.ativo,
                        "produtoVenda", p.controleProduto == null ? "" : p.controleProduto + " - " + p.descricaoProdutoVenda);
                try {
                    FichaCusto fc = repo.fichaCusto(p.id, 0);
                    List<Object> linhas = new ArrayList<>();
                    for (LinhaCusto l : fc.linhas) {
                        linhas.add(obj("grupo", l.grupo, "descricao", l.descricao, "unidade", l.unidade, "quantidade",
                                l.quantidade, "valor", l.valorUnitario, "total", l.total, "pct", l.pct));
                    }
                    m.put("ficha", obj("litros", fc.litrosProduzidos, "unidades", fc.unidades, "insumos", fc.insumos,
                            "maoDeObra", fc.maoDeObra, "energia", fc.energia, "aluguel", fc.aluguel, "fixos", fc.fixos,
                            "total", fc.total, "custoLitro", fc.custoLitro, "custoUnidade", fc.custoUnidade,
                            "margem", fc.margemPct, "base", fc.ultimoPreco ? "ULTIMO" : "MEDIO", "precoLitro", fc.precoSugeridoLitro, "precoUnidade", fc.precoSugeridoUnidade,
                            "linhas", linhas));
                } catch (Exception semFicha) {
                    m.put("ficha", null);
                }
                produtos.add(m);
            }

            List<Object> lotes = new ArrayList<>();
            List<Lote> todos = repo.lotes(null);
            for (int k = 0; k < todos.size() && k < 200; k++) {
                Lote l = todos.get(k);
                lotes.add(obj("numero", l.numero, "produto", l.produto, "status", l.status, "inicio", d(f, l.dataInicio),
                        "volumePrevisto", l.volumePrevisto, "volumeReal", l.volumeReal, "unidades", l.unidades,
                        "custoTotal", l.custoTotal, "custoLitro", l.custoLitro,
                        "liberacaoPrevista", l.liberacaoPrevista == null ? "" : l.liberacaoPrevista.toString(),
                        "validade", l.dataValidade == null ? "" : l.dataValidade.toString(), "descartado", l.litrosDescartados,
                        "liberadoEm", d(f, l.dataLiberacao), "liberadoPor", l.liberadoPor, "motivo", l.motivoReprovacao,
                        "usuario", l.usuario));
            }

            List<Object> equipamentos = new ArrayList<>();
            for (manufatura.FabricaRepository.Equipamento e : new manufatura.FabricaRepository().listar(true)) {
                equipamentos.add(obj("codigo", e.codigo, "nome", e.nome, "tipo", e.tipo, "status", e.status,
                        "capacidade", e.capacidade, "volume", e.volume, "lote", e.loteNumero, "produto", e.produto,
                        "desde", d(f, e.desde), "temperatura", e.temperatura));
            }

            Map<String, Object> dados = obj("insumos", insumos, "produtos", produtos, "lotes", lotes, "equipamentos", equipamentos);
            String hash = sha1(JsonInt.escrever(dados));
            if (hash.equals(svc.local().config(HASH))) return null;
            dados.put("geradoEm", f.format(new Date()));
            svc.integrador().enviarManufatura(dados);
            svc.local().gravarConfig(HASH, hash);
            return "Manufatura enviada para o Painel: " + insumos.size() + " insumo(s), " + produtos.size()
                    + " produto(s), " + lotes.size() + " lote(s), " + equipamentos.size() + " equipamento(s).";
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (m.contains("desconhecida")) return null;   // Painel antigo (antes da 1.17.0): sem a tela Manufatura
            return "ERRO na Manufatura: " + m.replace('\n', ' ');
        }
    }

    /** true só se a Manufatura já foi aberta nesta loja (tabela fab_produto existe). Não cria nada. */
    private static boolean temManufatura(RepositorioFilial local) {
        try (Connection c = local.conexao();
             ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, "fab_produto", null)) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    private static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static String d(SimpleDateFormat f, Date d) { return d == null ? "" : f.format(d); }

    private static String sha1(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
