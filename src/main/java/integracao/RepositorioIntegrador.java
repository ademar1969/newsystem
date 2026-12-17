package integracao;

import integracao.Modelos.FaturamentoDia;
import integracao.Modelos.Filial;
import integracao.Modelos.ItemTransferencia;
import integracao.Modelos.Movimento;
import integracao.Modelos.ProdutoIntegrado;
import integracao.Modelos.ProdutoLocal;
import integracao.Modelos.Transferencia;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static integracao.Modelos.nv;
import static integracao.Modelos.nz;

/**
 * Acesso ao integrador na nuvem Aplica Digital (servidor IntegraNuvem, HTTPS + MariaDB).
 * Antes este repositorio gravava direto no SQL Server; os metodos sao os mesmos, agora cada um
 * e uma chamada HTTPS identificada pelo CNPJ do cliente, a filial e a chave desta loja.
 * A conexao so e aceita com o certificado do servidor verdadeiro (resources/integracao/nuvem.crt).
 */
public class RepositorioIntegrador {

    private static SSLSocketFactory fabrica;

    // =====================================================================
    // CHAMADA HTTPS
    // =====================================================================
    public static synchronized SSLSocketFactory fabrica() throws Exception {   // 1.11.0: publico (ponte do celular)
        if (fabrica != null) return fabrica;
        // 1.36.0: só para simulação nesta máquina (-Dintegracao.certificado.teste=arquivo.crt de um Painel de teste local)
        String teste = System.getProperty("integracao.certificado.teste", "").trim();
        try (InputStream in = teste.isEmpty() ? RepositorioIntegrador.class.getResourceAsStream("/integracao/nuvem.crt")
                : new java.io.FileInputStream(teste)) {
            if (in == null) throw new Exception("Certificado da nuvem (integracao/nuvem.crt) nao encontrado no sistema.");
            Certificate cert = CertificateFactory.getInstance("X.509").generateCertificate(in);
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            ks.setCertificateEntry("nuvem", cert);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            fabrica = ctx.getSocketFactory();
            return fabrica;
        }
    }

    /** POST /api/{op} com o corpo em JSON; devolve o campo "r" da resposta. */
    private Object chamar(String op, Map<String, Object> corpo) throws Exception {
        return chamar(op, corpo, true);
    }

    /** autenticado = false: ativação da matriz e conexão da filial (ainda não há chave). */
    private Object chamar(String op, Map<String, Object> corpo, boolean autenticado) throws Exception {
        ConfigIntegracao.carregar();
        if (autenticado && (ConfigIntegracao.CNPJ_CLIENTE.length() != 14 || ConfigIntegracao.CHAVE_FILIAL.isEmpty()))
            throw new Exception("Integração não configurada: na aba Sincronização clique em \"Gerar chave pelo CNPJ\"\n"
                    + "(CNPJ da matriz + número da loja + senha do admin do aplicativo).");
        byte[] dados = JsonInt.escrever(corpo == null ? new LinkedHashMap<String, Object>() : corpo).getBytes(StandardCharsets.UTF_8);
        boolean gz = dados.length > 8192;
        if (gz) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (GZIPOutputStream g = new GZIPOutputStream(b)) { g.write(dados); }
            dados = b.toByteArray();
        }
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(ConfigIntegracao.urlNuvem() + "/api/" + op).openConnection();
            // so o certificado da nuvem Aplica Digital e aceito (e o endereco tem que constar nele)
            if (c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(fabrica());
        } catch (IOException e) {
            throw new Exception("Endereço da nuvem inválido: " + e.getMessage(), e);
        }
        c.setConnectTimeout(15000);
        c.setReadTimeout(180000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept-Encoding", "gzip");
        if (gz) c.setRequestProperty("Content-Encoding", "gzip");
        if (autenticado) {
            c.setRequestProperty("X-Cnpj", ConfigIntegracao.CNPJ_CLIENTE);
            c.setRequestProperty("X-Filial", String.valueOf(ConfigIntegracao.FILIAL));
            c.setRequestProperty("X-Chave", ConfigIntegracao.CHAVE_FILIAL);
        }
        if (autenticado && !ConfigIntegracao.FILIAL_NOME.isEmpty())
            c.setRequestProperty("X-Filial-Nome", URLEncoder.encode(ConfigIntegracao.FILIAL_NOME, "UTF-8"));
        try {
            try (OutputStream os = c.getOutputStream()) { os.write(dados); }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) throw new Exception("O servidor da integração respondeu " + status + ".");
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
            Map<String, Object> resp;
            try (InputStream i = in) { resp = JsonInt.lerObjeto(new String(ler(i), StandardCharsets.UTF_8)); }
            if (status >= 400 || resp.containsKey("erro"))
                throw new Exception(JsonInt.str(resp, "erro", "O servidor da integração respondeu " + status + "."));
            return resp.get("r");
        } catch (javax.net.ssl.SSLException e) {
            throw new Exception("Conexão segura recusada: o servidor não é a nuvem Aplica Digital (" + e.getMessage() + ").", e);
        } catch (java.net.ConnectException | java.net.SocketTimeoutException | java.net.UnknownHostException e) {
            throw new Exception("Sem conexão com a nuvem Aplica Digital. Verifique a internet desta loja e tente de novo.", e);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] ler(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }

    private static Map<String, Object> obj(Object... kv) { return JsonInt.obj(kv); }

    /** 1.36.0: pedido de chopp à fábrica Kremer pela nuvem (POST /api/kremer/{op}), com a chave desta loja. */
    public Object kremer(String op, Map<String, Object> corpo) throws Exception {
        return chamar("kremer/" + op, corpo);
    }

    // =====================================================================
    // GERAL
    // =====================================================================
    /** Confere a conexao, o CNPJ e a chave. */
    public String testar() throws Exception {
        Map<String, Object> r = JsonInt.mapa(chamar("testar", null));
        return "Conectado na nuvem Aplica Digital (IntegraNuvem " + JsonInt.str(r, "versao", "") + ")\n"
                + "Cliente: " + JsonInt.str(r, "cliente", "") + " - CNPJ " + JsonInt.str(r, "cnpj", "") + "\n"
                + "Esta loja: filial " + JsonInt.str(r, "filial", "") + "\n"
                + "Na nuvem: " + JsonInt.str(r, "filiais", "0") + " filial(is) e " + JsonInt.str(r, "produtos", "0") + " produto(s) integrados.";
    }

    public List<Filial> listarFiliais() throws Exception {
        List<Filial> l = new ArrayList<>();
        for (Map<String, Object> m : JsonInt.objetos(chamar("filiais", null))) {
            Filial f = new Filial();
            f.codigo = JsonInt.inteiro(m, "codigo", 0);
            f.nome = JsonInt.str(m, "nome", "");
            f.sincProdutos = ts(m.get("sincProdutos"));
            f.sincEstoque = ts(m.get("sincEstoque"));
            f.sincFaturamento = ts(m.get("sincFaturamento"));
            l.add(f);
        }
        return l;
    }

    public void log(String tipo, int registros, boolean ok, String mensagem) {
        try {
            chamar("log", obj("tipo", tipo, "registros", registros, "ok", ok, "mensagem", mensagem));
        } catch (Exception e) {
            System.err.println("[Integracao] log: " + e.getMessage());
        }
    }

    // =====================================================================
    // PRODUTOS E ESTOQUE
    // =====================================================================
    private static Map<String, Object> produto(ProdutoLocal p, boolean comEstoque, boolean comMargem) {
        Map<String, Object> m = obj("chave", p.chave, "codigo", p.codigoProduto, "ean", p.ean, "descricao", p.descricao,
                "unidade", p.unidade, "ncm", p.ncm, "cfop", p.cfop, "grupo", p.grupo, "preco", p.preco, "custo", p.custo,
                "controle", p.controle, "ativo", p.ativo);   // 1.9.7: ativo/inativo vai para as outras lojas
        if (comEstoque) { m.put("saldo", p.saldo); m.put("minimo", p.estoqueMinimo); }
        if (comMargem) { m.put("precoMargem", p.precoMargem); m.put("margem", p.margem); }
        return m;
    }

    /**
     * Envia o cadastro e o saldo de TODOS os produtos desta filial (uma transacao no servidor).
     * Produtos desta filial que sumiram do banco local ficam inativos na integracao.
     */
    public void sincronizarProdutos(List<ProdutoLocal> produtos) throws Exception {
        List<Object> l = new ArrayList<>();
        for (ProdutoLocal p : produtos) l.add(produto(p, true, false));
        chamar("produtos/sincronizar", obj("produtos", l));
    }

    /**
     * Envia SO o CADASTRO dos produtos informados (novos ou alterados). NAO envia estoque.
     * @param desativarAusentes true = sincronizacao completa: produtos desta filial que nao estao na lista ficam inativos
     */
    public void enviarCadastroProdutos(List<ProdutoLocal> produtos, boolean desativarAusentes) throws Exception {
        if (produtos.isEmpty() && !desativarAusentes) return;
        List<Object> l = new ArrayList<>();
        for (ProdutoLocal p : produtos) l.add(produto(p, false, p.precoMargem != null || p.margem != null));
        chamar("produtos/cadastro", obj("produtos", l, "desativarAusentes", desativarAusentes));
    }

    /** Atualiza o saldo desta filial para as chaves informadas. */
    public void atualizarSaldos(Map<String, BigDecimal> saldos) throws Exception {
        if (saldos.isEmpty()) return;
        chamar("estoque/saldos", obj("saldos", new LinkedHashMap<String, Object>(saldos)));
    }

    /** Chaves ativas da filial -> saldo (null se sem registro de estoque). */
    public Map<String, BigDecimal> produtosDaFilial(int filial) throws Exception {
        Map<String, BigDecimal> m = new HashMap<>();
        Map<String, Object> r = JsonInt.mapa(chamar("produtos/da-filial", obj("filial", filial)));
        for (String k : r.keySet()) m.put(k, JsonInt.dec(r, k));
        return m;
    }

    public Map<String, ProdutoIntegrado> produtosIntegrados(Collection<String> chaves) throws Exception {
        Map<String, ProdutoIntegrado> m = new HashMap<>();
        if (chaves.isEmpty()) return m;
        Map<String, Object> r = JsonInt.mapa(chamar("produtos/integrados", obj("chaves", new ArrayList<Object>(chaves))));
        for (Map.Entry<String, Object> e : r.entrySet()) {
            Map<String, Object> x = JsonInt.mapa(e.getValue());
            ProdutoIntegrado p = new ProdutoIntegrado();
            p.chave = JsonInt.str(x, "chave", e.getKey());
            p.codigoProduto = JsonInt.str(x, "codigo", "");
            p.ean = JsonInt.str(x, "ean", "");
            p.descricao = JsonInt.str(x, "descricao", "");
            p.unidade = JsonInt.str(x, "unidade", "");
            p.ncm = JsonInt.str(x, "ncm", "");
            p.cfop = JsonInt.str(x, "cfop", "");
            p.grupo = JsonInt.str(x, "grupo", "");
            p.preco = nz(JsonInt.dec(x, "preco"));
            p.custo = nz(JsonInt.dec(x, "custo"));
            m.put(p.chave, p);
        }
        return m;
    }

    /** Saldo do produto nas filiais: {filial -> saldo}. */
    public Map<Integer, BigDecimal> saldosPorFilial(String chave) throws Exception {
        Map<Integer, BigDecimal> m = new HashMap<>();
        Map<String, Object> r = JsonInt.mapa(chamar("estoque/por-filial", obj("chave", chave)));
        for (String k : r.keySet()) m.put(Integer.parseInt(k), JsonInt.dec(r, k));
        return m;
    }

    // =====================================================================
    // TRANSFERENCIAS
    // =====================================================================
    /** Grava a ficha como RASCUNHO (e o cadastro dos produtos). Retorna o numero da transferencia. */
    public int criarTransferencia(Transferencia t, List<ProdutoLocal> produtos) throws Exception {
        List<Object> itens = new ArrayList<>();
        for (ItemTransferencia it : t.itens)
            itens.add(obj("chave", it.chave, "descricao", it.descricao, "unidade", it.unidade,
                    "qtdEnviada", it.qtdEnviada, "custoUnitario", it.custoUnitario));
        List<Object> prods = new ArrayList<>();
        for (ProdutoLocal p : produtos) prods.add(produto(p, false, false));
        Object r = chamar("transferencias/criar", obj("transferencia", obj("tipo", t.tipo, "filialOrigem", t.filialOrigem,
                "filialDestino", t.filialDestino, "valorTotal", t.valorTotal, "observacao", t.observacao,
                "usuarioEnvio", t.usuarioEnvio, "itens", itens), "produtos", prods));
        return ((Number) r).intValue();
    }

    /** Fichas em aberto no integrador: {destino, origem, status, quantidade, menor numero}. Para o diagnostico. */
    public List<Object[]> fichasEmAberto() throws Exception {
        List<Object[]> l = new ArrayList<>();
        for (Object o : JsonInt.lista(chamar("transferencias/abertas", null))) {
            List<Object> x = JsonInt.lista(o);
            l.add(new Object[]{((Number) x.get(0)).intValue(), ((Number) x.get(1)).intValue(), String.valueOf(x.get(2)),
                    ((Number) x.get(3)).intValue(), ((Number) x.get(4)).intValue()});
        }
        return l;
    }

    /**
     * Troca o status somente se estiver no status esperado. Retorna true se trocou.
     * extraSet (texto do SQL antigo) e convertido numa acao fixa; o servidor nao aceita SQL vindo de fora.
     */
    public boolean trocarStatus(int id, String de, String para, String extraSet, Object... extraParams) throws Exception {
        String acao = "";
        Object param = extraParams != null && extraParams.length > 0 ? extraParams[0] : null;
        if (extraSet != null) {
            String s = extraSet.toUpperCase();
            if (s.contains("CANCELADA")) acao = "cancelar";
            else if (s.contains("DATA_ENVIO")) acao = "enviar";
            else if (s.contains("USUARIO_RECEBIMENTO = NULL")) acao = "liberar";
            else if (s.contains("USUARIO_RECEBIMENTO")) acao = "receber";
            else throw new IllegalArgumentException("Alteração de transferência não suportada: " + extraSet);
        }
        Object r = chamar("transferencias/status", obj("id", id, "de", de, "para", para, "acao", acao,
                "param", param == null ? null : String.valueOf(param)));
        return Boolean.TRUE.equals(r);
    }

    public String status(int id) throws Exception {
        Object r = chamar("transferencias/status-atual", obj("id", id));
        return r == null ? null : r.toString();
    }

    /** Recebimento concluido: quantidades recebidas, produtos novos, status final (uma transacao no servidor). */
    public void concluirRecebimento(int id, List<ItemTransferencia> itens, String usuario, String obs) throws Exception {
        List<Object> l = new ArrayList<>();
        for (ItemTransferencia it : itens)
            l.add(obj("idItem", it.idItem, "chave", it.chave, "qtdEnviada", it.qtdEnviada, "qtdRecebida", it.qtdRecebida,
                    "produtoNovoDestino", it.produtoNovoDestino, "controleLocal", it.controleLocal));
        chamar("transferencias/concluir", obj("id", id, "itens", l, "usuario", usuario, "obs", obs));
    }

    public List<Transferencia> listarTransferencias(Integer destino, Integer origem, List<String> status, int limite) throws Exception {
        List<Transferencia> l = new ArrayList<>();
        for (Map<String, Object> m : JsonInt.objetos(chamar("transferencias/listar", obj("destino", destino, "origem", origem,
                "status", status == null ? new ArrayList<Object>() : new ArrayList<Object>(status), "limite", limite))))
            l.add(transferencia(m));
        return l;
    }

    private static Transferencia transferencia(Map<String, Object> m) {
        Transferencia t = new Transferencia();
        t.id = JsonInt.inteiro(m, "id", 0);
        t.tipo = JsonInt.str(m, "tipo", "");
        t.filialOrigem = JsonInt.inteiro(m, "filialOrigem", 0);
        t.filialDestino = JsonInt.inteiro(m, "filialDestino", 0);
        t.nomeOrigem = JsonInt.str(m, "nomeOrigem", "");
        t.nomeDestino = JsonInt.str(m, "nomeDestino", "");
        t.status = JsonInt.str(m, "status", "");
        t.qtdItens = JsonInt.inteiro(m, "qtdItens", 0);
        t.valorTotal = nz(JsonInt.dec(m, "valorTotal"));
        t.observacao = JsonInt.str(m, "observacao", "");
        t.usuarioEnvio = JsonInt.str(m, "usuarioEnvio", "");
        t.usuarioRecebimento = JsonInt.str(m, "usuarioRecebimento", "");
        t.obsRecebimento = JsonInt.str(m, "obsRecebimento", "");
        t.dataCriacao = ts(m.get("dataCriacao"));
        t.dataEnvio = ts(m.get("dataEnvio"));
        t.dataRecebimento = ts(m.get("dataRecebimento"));
        return t;
    }

    public Transferencia carregar(int id) throws Exception {
        Map<String, Object> m = JsonInt.mapa(chamar("transferencias/carregar", obj("id", id)));
        Transferencia t = transferencia(m);
        for (Map<String, Object> x : JsonInt.objetos(m.get("itens"))) {
            ItemTransferencia it = new ItemTransferencia();
            it.idItem = JsonInt.inteiro(x, "idItem", 0);
            it.chave = JsonInt.str(x, "chave", "");
            it.descricao = JsonInt.str(x, "descricao", "");
            it.unidade = JsonInt.str(x, "unidade", "");
            it.qtdEnviada = nz(JsonInt.dec(x, "qtdEnviada"));
            it.qtdRecebida = JsonInt.dec(x, "qtdRecebida");
            it.custoUnitario = nz(JsonInt.dec(x, "custoUnitario"));
            it.produtoNovoDestino = JsonInt.bool(x, "produtoNovoDestino", false);
            t.itens.add(it);
        }
        return t;
    }

    /** Transferencias paradas num status ha mais de N minutos (para a limpeza de pendencias). */
    public List<Transferencia> paradas(String status, String campoFilial, int minutos) throws Exception {
        List<Transferencia> l = new ArrayList<>();
        for (Map<String, Object> m : JsonInt.objetos(chamar("transferencias/paradas",
                obj("status", status, "campoFilial", campoFilial, "minutos", minutos))))
            l.add(transferencia(m));
        return l;
    }

    // =====================================================================
    // 1.33.0: INVENTARIO FEITO NO PAINEL DE GESTAO
    // =====================================================================
    /** Inventarios FINALIZADOS no Painel para esta filial (com os itens). */
    public List<Modelos.Inventario> inventariosPendentes() throws Exception {
        List<Modelos.Inventario> l = new ArrayList<>();
        for (Map<String, Object> m : JsonInt.objetos(chamar("inventarios/pendentes", null))) l.add(inventario(m));
        return l;
    }

    public Modelos.Inventario carregarInventario(int id) throws Exception {
        return inventario(JsonInt.mapa(chamar("inventarios/carregar", obj("id", id))));
    }

    private static Modelos.Inventario inventario(Map<String, Object> m) {
        Modelos.Inventario inv = new Modelos.Inventario();
        inv.id = JsonInt.inteiro(m, "id", 0);
        inv.filial = JsonInt.inteiro(m, "filial", 0);
        inv.descricao = JsonInt.str(m, "descricao", "");
        inv.status = JsonInt.str(m, "status", "");
        inv.usuario = JsonInt.str(m, "usuario", "");
        for (Map<String, Object> x : JsonInt.objetos(m.get("itens"))) {
            Modelos.ItemInventario it = new Modelos.ItemInventario();
            it.idItem = JsonInt.inteiro(x, "idItem", 0);
            it.chave = JsonInt.str(x, "chave", "");
            it.descricao = JsonInt.str(x, "descricao", "");
            it.unidade = JsonInt.str(x, "unidade", "");
            it.contagem = nz(JsonInt.dec(x, "contagem"));
            inv.itens.add(it);
        }
        return inv;
    }

    /** FINALIZADO -> APLICANDO (so um terminal consegue) ou APLICANDO -> FINALIZADO (falhou). */
    public boolean trocarStatusInventario(int id, String de, String para) throws Exception {
        return Boolean.TRUE.equals(chamar("inventarios/status", obj("id", id, "de", de, "para", para)));
    }

    /** Aplicado aqui: saldo antes/depois por item, APLICADO e saldo da filial no Painel (uma transacao no servidor). */
    public void concluirInventario(Modelos.Inventario inv, String obs) throws Exception {
        List<Object> l = new ArrayList<>();
        for (Modelos.ItemInventario it : inv.itens)
            l.add(obj("idItem", it.idItem, "chave", it.chave, "saldoAnterior", it.saldoAnterior,
                    "saldoPosterior", it.saldoPosterior, "resultado", it.resultado));
        chamar("inventarios/concluir", obj("id", inv.id, "itens", l, "obs", obs));
    }

    /** Inventarios desta filial parados em APLICANDO ha mais de N minutos. */
    public List<Integer> inventariosParados(int minutos) throws Exception {
        List<Integer> l = new ArrayList<>();
        for (Object o : JsonInt.lista(chamar("inventarios/parados", obj("minutos", minutos)))) l.add(((Number) o).intValue());
        return l;
    }

    // =====================================================================
    // FICHA DE MOVIMENTO
    // =====================================================================
    public void inserirMovimentos(List<RepositorioFilial.MovimentoLocal> movs) throws Exception {
        if (movs.isEmpty()) return;
        List<Object> l = new ArrayList<>();
        for (RepositorioFilial.MovimentoLocal ml : movs) {
            Movimento m = ml.m;
            l.add(obj("data", m.data == null ? null : m.data.toString(), "chave", m.chave, "descricao", m.descricao, "tipo", m.tipo,
                    "quantidade", m.quantidade, "saldoAnterior", m.saldoAnterior, "saldoPosterior", m.saldoPosterior,
                    "idTransferencia", m.idTransferencia, "usuario", m.usuario, "observacao", m.observacao));
        }
        chamar("movimentos/inserir", obj("movimentos", l));
    }

    public List<Movimento> movimentosDoProduto(String chave, int limite) throws Exception {
        List<Movimento> l = new ArrayList<>();
        for (Map<String, Object> x : JsonInt.objetos(chamar("movimentos/produto", obj("chave", chave, "limite", limite)))) {
            Movimento m = new Movimento();
            m.data = ts(x.get("data"));
            m.filial = JsonInt.inteiro(x, "filial", 0);
            m.chave = JsonInt.str(x, "chave", "");
            m.descricao = JsonInt.str(x, "descricao", "");
            m.tipo = JsonInt.str(x, "tipo", "");
            m.quantidade = nz(JsonInt.dec(x, "quantidade"));
            m.saldoAnterior = JsonInt.dec(x, "saldoAnterior");
            m.saldoPosterior = JsonInt.dec(x, "saldoPosterior");
            m.idTransferencia = x.get("idTransferencia") == null ? null : JsonInt.inteiro(x, "idTransferencia", 0);
            m.usuario = JsonInt.str(x, "usuario", "");
            m.observacao = JsonInt.str(x, "observacao", "");
            l.add(m);
        }
        return l;
    }

    // =====================================================================
    // FATURAMENTO (somente resultados)
    // =====================================================================
    public void gravarFaturamento(RepositorioFilial.ResultadoFaturamento r, LocalDate inicio) throws Exception {
        List<Object> dias = new ArrayList<>();
        for (FaturamentoDia f : r.dias.values()) {
            if (f.qtdVendas == 0 && f.recebidoCrediario.signum() == 0 && f.qtdNfce == 0 && f.qtdNfe == 0
                    && f.abertura.signum() == 0 && f.operadores.isEmpty() && f.qtdCancelados == 0 && f.qtdNotasCanceladas == 0) continue;
            dias.add(obj("data", f.data.toString(), "qtdVendas", f.qtdVendas, "total", f.total, "aVista", f.aVista,
                    "crediario", f.crediario, "ticket", f.ticket, "recebidoCrediario", f.recebidoCrediario,
                    "qtdNfce", f.qtdNfce, "valorNfce", f.valorNfce, "qtdNfe", f.qtdNfe, "valorNfe", f.valorNfe,
                    "abertura", f.abertura, "fechamento", f.fechamento, "operadores", f.operadores,
                    "qtdCancelados", f.qtdCancelados, "valorCancelados", f.valorCancelados,
                    "qtdNotasCanceladas", f.qtdNotasCanceladas, "valorNotasCanceladas", f.valorNotasCanceladas));
        }
        List<Object> formas = new ArrayList<>();
        for (Object[] f : r.formas)
            formas.add(obj("data", f[0].toString(), "forma", f[1], "qtd", f[2], "valor", f[3]));
        chamar("faturamento/gravar", obj("inicio", inicio.toString(), "dias", dias, "formas", formas));
    }

    /** Faturamento das filiais gravado no integrador (conferencia na tela). */
    public List<FaturamentoDia> listarFaturamento(int dias) throws Exception {
        List<FaturamentoDia> l = new ArrayList<>();
        for (Map<String, Object> x : JsonInt.objetos(chamar("faturamento/listar", obj("dias", dias)))) {
            FaturamentoDia f = new FaturamentoDia();
            f.filial = JsonInt.inteiro(x, "filial", 0);
            f.nomeFilial = JsonInt.str(x, "nomeFilial", "");
            f.data = java.sql.Date.valueOf(JsonInt.str(x, "data", ""));
            f.qtdVendas = JsonInt.inteiro(x, "qtdVendas", 0);
            f.total = nz(JsonInt.dec(x, "total"));
            f.aVista = nz(JsonInt.dec(x, "aVista"));
            f.crediario = nz(JsonInt.dec(x, "crediario"));
            f.ticket = nz(JsonInt.dec(x, "ticket"));
            f.recebidoCrediario = nz(JsonInt.dec(x, "recebidoCrediario"));
            f.qtdNfce = JsonInt.inteiro(x, "qtdNfce", 0);
            f.valorNfce = nz(JsonInt.dec(x, "valorNfce"));
            f.qtdNfe = JsonInt.inteiro(x, "qtdNfe", 0);
            f.valorNfe = nz(JsonInt.dec(x, "valorNfe"));
            l.add(f);
        }
        return l;
    }

    // =====================================================================
    // 1.8.0: ATIVACAO, CONEXAO DA FILIAL, VENDAS E ATUALIZACOES DE CADASTRO
    // =====================================================================
    /** Matriz: CNPJ do cadastro da empresa + codigo de ativacao da Aplica Digital + senha do admin do aplicativo. */
    public Map<String, Object> ativarMatriz(String cnpj, String codigo, String senha) throws Exception {
        return JsonInt.mapa(chamar("publico/ativar", obj("cnpj", cnpj, "codigo", codigo, "senha", senha), false));
    }

    /**
     * 1.16.0: chave da loja pelo CNPJ da matriz + numero da loja + senha do admin do aplicativo (sem codigo da Aplica).
     * CNPJ novo na nuvem: cadastra e a senha vira a do admin. Devolve cnpj, cliente, filial, nome, chave e chaveFormatada.
     */
    public Map<String, Object> chavePorCnpj(String cnpj, int filial, String nomeLoja, String razao, String senha) throws Exception {
        return JsonInt.mapa(chamar("publico/chave-cnpj", obj("cnpj", cnpj, "filial", filial, "nome", nomeLoja, "cliente", razao, "senha", senha), false));
    }

    /** Filial: codigo de conexao gerado na matriz (devolve cnpj, cliente, filial e chave). */
    public Map<String, Object> conectarFilial(String codigo) throws Exception {
        return JsonInt.mapa(chamar("publico/conectar", obj("codigo", codigo), false));
    }

    /** So na matriz: codigo que a filial digita para se conectar (vale 48 horas). */
    public String codigoParaFilial(int filial) throws Exception {
        return JsonInt.str(JsonInt.mapa(chamar("filial/codigo", obj("filial", filial))), "codigo", "");
    }

    // ---- 1.9.0: chaves das filiais geradas na matriz e usuarios do sistema

    /** So na matriz: gera a chave da filial (devolve chave "XXXX-XXXX-XXXX-XXXX/N", filial, nome, cnpj). A chave anterior deixa de valer. */
    public Map<String, Object> gerarChaveFilial(int filial, String nome, String cnpj) throws Exception {
        return JsonInt.mapa(chamar("filial/gerar-chave", obj("filial", filial, "nome", nome, "cnpj", cnpj)));
    }

    /** Filial: CNPJ (da matriz ou desta filial) + chave gerada na matriz. Devolve cnpj da matriz, cliente, filial, nome e a chave. */
    public Map<String, Object> conectarComChave(String cnpj, String chave) throws Exception {
        return JsonInt.mapa(chamar("publico/conectar-chave", obj("cnpj", cnpj, "chave", chave), false));
    }

    /** Lojas do cliente com CNPJ, se a chave esta ativa e o ultimo uso. */
    public List<Map<String, Object>> filiaisDetalhe() throws Exception {
        return JsonInt.objetos(chamar("filiais", null));
    }

    /** So na matriz: substitui na nuvem os usuarios do sistema (senha sempre em hash). Devolve quantos foram. */
    public int enviarUsuarios(List<Map<String, Object>> usuarios) throws Exception {
        Object r = chamar("usuarios/enviar", obj("usuarios", new ArrayList<Object>(usuarios)));
        return r instanceof Number ? ((Number) r).intValue() : usuarios.size();
    }

    /** 1.18.0: dados da empresa e logo (base64) para o aplicativo da nuvem (servidor 1.8.0). */
    public void enviarEmpresa(Map<String, Object> dados) throws Exception {
        chamar("empresa/gravar", dados);
    }

    /** 1.19.0: lista completa dos equipamentos controlados desta loja para o Painel (servidor 1.10.0). */
    public void enviarEquipamentos(List<Object> equipamentos) throws Exception {
        chamar("equipamentos/gravar", obj("equipamentos", new ArrayList<Object>(equipamentos)));
    }

    /** 1.34.0: foto da Manufatura (insumos, fichas de custo e lotes) para o Painel - so consulta (servidor 1.17.0). */
    public void enviarManufatura(Map<String, Object> dados) throws Exception {
        chamar("manufatura/gravar", obj("dados", dados));
    }

    /** 1.37.0: compras em aberto do crediario desta loja (troca a lista anterior) - so consulta no Painel (servidor 1.18.0). */
    public void enviarCrediario(List<Object> abertos) throws Exception {
        chamar("crediario/gravar", obj("abertos", new ArrayList<Object>(abertos)));
    }

    /** 1.17.0: clientes incluidos/alterados nesta loja (servidor 1.7.0). Devolve quantos foram gravados. */
    public int enviarClientes(List<Map<String, Object>> clientes) throws Exception {
        Object r = chamar("clientes/enviar", obj("clientes", new ArrayList<Object>(clientes)));
        return r instanceof Number ? ((Number) r).intValue() : clientes.size();
    }

    /** 1.17.0: clientes que as outras lojas mandaram depois de 'desde' (null = todos): {agora, clientes}. */
    public Map<String, Object> atualizacoesClientes(String desde) throws Exception {
        return JsonInt.mapa(chamar("clientes/atualizacoes", obj("desde", desde)));
    }

    /** Usuarios que a matriz enviou. */
    public List<Map<String, Object>> listarUsuarios() throws Exception {
        return JsonInt.objetos(chamar("usuarios/listar", null));
    }

    /** Vendas desta loja desde 'inicio' (com itens, preco de tabela x praticado e nota). Retorna quantas foram gravadas. */
    public int gravarVendas(java.time.LocalDate inicio, List<Map<String, Object>> vendas) throws Exception {
        Object r = chamar("vendas/gravar", obj("inicio", inicio.toString() + " 00:00:00", "vendas", new ArrayList<Object>(vendas)));
        return r instanceof Number ? ((Number) r).intValue() : vendas.size();
    }

    /** Cadastro de produtos que OUTRA loja enviou depois de 'desde' (null = tudo): {agora, produtos[]}. */
    public Map<String, Object> atualizacoesDeProdutos(String desde) throws Exception {
        return JsonInt.mapa(chamar("produtos/atualizacoes", obj("desde", desde)));
    }

    private static Timestamp ts(Object o) {
        if (o == null) return null;
        String s = nv(o.toString());
        if (s.isEmpty()) return null;
        if (s.length() == 16) s += ":00";
        return Timestamp.valueOf(s.replace('T', ' '));
    }

    static Timestamp agora() { return new Timestamp(System.currentTimeMillis()); }
}
