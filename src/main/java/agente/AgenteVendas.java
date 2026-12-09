package agente;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agente do App de Vendas: servidor HTTP que roda dentro do sistema (ou sozinho, pelo main)
 * e atende o aplicativo do celular.
 *
 *  - Serve o app (pagina instalavel no Android) em  http://IP-DO-COMPUTADOR:PORTA/
 *  - API JSON em /api/... (login com o usuario e senha do sistema)
 *
 * Usa o servidor HTTP que ja vem no Java (com.sun.net.httpserver): nenhuma biblioteca nova.
 */
public final class AgenteVendas {

    private static HttpServer servidor;
    private static int portaAtual;
    private static AgenteConfig config = AgenteConfig.carregar();
    private static final SecureRandom RANDOM = new SecureRandom();

    private AgenteVendas() { }

    // ==================================================================
    // LOG (aparece na tela do agente)
    // ==================================================================

    private static final LinkedList<String> LOG = new LinkedList<>();
    private static final List<Consumer<String>> OUVINTES = new CopyOnWriteArrayList<>();

    private static int inteiro(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    /**
     * 1.31.8: dados do Fechamento de Caixa (os mesmos do PDF) para a tela do App montar no celular.
     * Cada venda vai com a forma ja classificada (DINHEIRO, PIX, DEBITO, CREDITO, OUTRAS ou CREDIARIO).
     */
    static Map<String, Object> dadosCaixa(relatoriovendas.FechamentoCaixaPdf.Dados d) {
        List<Object> vendas = new ArrayList<>();
        for (relatoriovendas.FechamentoCaixaPdf.Venda v : d.vendas) {
            vendas.add(Json.obj("pedido", v.pedido,
                    "hora", v.dataHora == null ? "" : v.dataHora.toLocalTime().withNano(0).toString(),
                    "cliente", v.cliente, "grupo", v.grupo, "grupoOrdem", v.grupoOrdem, "gaveta", v.gaveta,
                    "origem", v.origem, "vendedor", v.vendedor,
                    "forma", relatoriovendas.FechamentoCaixaPdf.classificar(v.forma, v.crediario),
                    "valor", v.valor == null ? java.math.BigDecimal.ZERO : v.valor));
        }
        List<Object> ocorrencias = new ArrayList<>();
        for (relatoriovendas.FechamentoCaixaPdf.Ocorrencia o : d.ocorrencias)
            ocorrencias.add(Json.obj("titulo", o.titulo, "texto", o.texto));
        return Json.obj("ok", true, "data", d.data.toString(),
                "emissao", d.emissao == null ? "" : d.emissao.withNano(0).toString(),
                "empresa", Json.obj("fantasia", d.empresa.fantasia, "razao", d.empresa.razao),
                "rotuloGrupo", d.rotuloGrupo, "vendas", vendas, "ocorrencias", ocorrencias,
                "notasGaveta", new ArrayList<Object>(d.notasGaveta),
                "canceladosQtd", d.canceladosQtd, "canceladosValor", d.canceladosValor,
                "nfeAtivas", d.nfeAtivas);
    }

    public static void log(String m) {
        String linha = new SimpleDateFormat("dd/MM HH:mm:ss").format(new Date()) + "  " + m;
        System.out.println("[Agente] " + linha);
        synchronized (LOG) {
            LOG.add(linha);
            while (LOG.size() > 500) LOG.removeFirst();
        }
        for (Consumer<String> o : OUVINTES) {
            try { o.accept(linha); } catch (Exception ignored) { }
        }
    }

    public static List<String> historico() {
        synchronized (LOG) { return new ArrayList<>(LOG); }
    }

    public static void ouvir(Consumer<String> o) { OUVINTES.add(o); }

    public static void pararDeOuvir(Consumer<String> o) { OUVINTES.remove(o); }

    // ==================================================================
    // INICIAR / PARAR
    // ==================================================================

    public static AgenteConfig config() { return config; }

    public static synchronized boolean rodando() { return servidor != null; }

    public static synchronized int porta() { return portaAtual; }

    public static synchronized void iniciar() throws IOException {
        if (servidor != null) return;
        config = AgenteConfig.carregar();
        HttpServer s = HttpServer.create(new InetSocketAddress(config.porta), 0);
        s.createContext("/", AgenteVendas::atender);
        s.setExecutor(Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "agente-http");
            t.setDaemon(true);
            return t;
        }));
        s.start();
        servidor = s;
        portaAtual = config.porta;
        try { VendaAgente.garantirEstrutura(); } catch (Exception e) { log("Banco: " + e.getMessage()); }
        log("Agente iniciado na porta " + portaAtual + ". No celular abra: " + String.join("  ou  ", enderecos()));
    }

    public static synchronized void parar() {
        if (servidor == null) return;
        servidor.stop(1);
        servidor = null;
        SESSOES.clear();
        log("Agente parado.");
    }

    /**
     * Chamado ao abrir o sistema: sobe o agente (Wi-Fi) se INICIAR_COM_SISTEMA=true
     * e a ponte pela nuvem se PONTE_NUVEM=true (1.11.0).
     */
    public static void iniciarSeConfigurado() {
        AgenteConfig c = AgenteConfig.carregar();
        if (!c.iniciarComSistema && !c.ponteNuvem) return;
        new Thread(() -> {
            if (c.iniciarComSistema) {
                try {
                    iniciar();
                } catch (Exception e) {
                    log("Nao foi possivel iniciar o agente: " + e.getMessage());
                }
            }
            PonteNuvem.ligarSeConfigurado();
        }, "agente-inicio").start();
    }

    /** Enderecos para digitar no celular (IPs da rede local deste computador). */
    public static List<String> enderecos() {
        List<String> l = new ArrayList<>();
        int p = rodando() ? portaAtual : config.porta;
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface ni : Collections.list(nis)) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String nome = (ni.getDisplayName() + " " + ni.getName()).toLowerCase();
                if (nome.contains("virtual") || nome.contains("vmware") || nome.contains("vbox") || nome.contains("hyper-v")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                        l.add("http://" + a.getHostAddress() + ":" + p + "/");
                    }
                }
            }
        } catch (Exception ignored) { }
        if (l.isEmpty()) l.add("http://localhost:" + p + "/");
        return l;
    }

    /** Agente sozinho (sem o sistema aberto): java -cp sistema.jar agente.AgenteVendas */
    public static void main(String[] args) throws Exception {
        iniciar();
        // 1.11.0: "--ponte" liga tambem a ponte pela nuvem (celular fora da loja)
        if (java.util.Arrays.asList(args).contains("--ponte")) PonteNuvem.ligar();
        log("Rodando sem tela. Ctrl+C para parar.");
        Thread.currentThread().join();
    }

    // ==================================================================
    // SESSOES (login com usuario do sistema)
    // ==================================================================

    static final class Sessao {
        final String usuario;
        final int perfil;
        final long expira;
        Sessao(String u, int p, long e) { usuario = u; perfil = p; expira = e; }
        boolean admin() { return perfil == 1; }
    }

    private static final Map<String, Sessao> SESSOES = new ConcurrentHashMap<>();
    private static final Map<String, long[]> TENTATIVAS = new ConcurrentHashMap<>();   // ip -> {falhas, bloqueadoAte}

    /**
     * 1.21.0: entrada pelo Painel de Gestão. Só chega aqui pelo canal da ponte (aberto pela loja com a chave da integração);
     * a nuvem só manda este pedido para usuário ADMINISTRADOR logado no Painel da mesma empresa. Sessão de administrador.
     */
    static Map<String, Object> loginPainel(String usuarioPainel) {
        String u = usuarioPainel == null ? "" : usuarioPainel.replaceAll("[^\\p{L}\\p{N} ._-]", "").trim();
        if (u.isEmpty()) u = "PAINEL";
        if (u.length() > 20) u = u.substring(0, 20).trim();
        byte[] r = new byte[24];
        RANDOM.nextBytes(r);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
        SESSOES.put(token, new Sessao(u, 1, System.currentTimeMillis() + Math.max(1, config.sessaoHoras) * 3_600_000L));
        log("Login no app pelo Painel de Gestão: " + u);
        return Json.obj("ok", true, "token", token, "usuario", u, "admin", true,
                "empresa", empresa(), "formas", VendaAgente.FORMAS, "enviarEmailPadrao", config.enviarEmailPadrao,
                "naturezas", VendaAgente.naturezas(), "naturezaPadrao", config.cfopPadrao);
    }

    private static Map<String, Object> login(String ip, Map<String, Object> b) {
        long[] t = TENTATIVAS.computeIfAbsent(ip, k -> new long[2]);
        if (t[1] > System.currentTimeMillis()) {
            throw new ErroHttp(429, "Muitas tentativas. Aguarde 1 minuto.");
        }
        String usuario = Json.str(b, "usuario");
        String senha = Json.str(b, "senha");
        if (usuario.isEmpty() || senha.isEmpty()) throw new ErroHttp(400, "Informe usuario e senha.");
        int perfil = new visao.AutenticadorBanco().autenticarEObterPerfil(usuario, senha);
        if (perfil < 0) {
            t[0]++;
            if (t[0] >= 5) { t[0] = 0; t[1] = System.currentTimeMillis() + 60_000; }
            log("Login recusado no app: " + usuario + " (" + ip + ")");
            throw new ErroHttp(401, "Usuario ou senha invalidos.");
        }
        TENTATIVAS.remove(ip);
        byte[] r = new byte[24];
        RANDOM.nextBytes(r);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
        SESSOES.put(token, new Sessao(usuario, perfil, System.currentTimeMillis() + config.sessaoHoras * 3_600_000L));
        log("Login no app: " + usuario + " (" + ip + ")");
        return Json.obj("ok", true, "token", token, "usuario", usuario, "admin", perfil == 1,
                "empresa", empresa(), "formas", VendaAgente.FORMAS, "enviarEmailPadrao", config.enviarEmailPadrao,
                "naturezas", VendaAgente.naturezas(), "naturezaPadrao", config.cfopPadrao);
    }

    private static Sessao sessao(String autorizacao, Map<String, String> q) {
        String h = autorizacao;
        String token = h != null && h.startsWith("Bearer ") ? h.substring(7).trim() : q.getOrDefault("t", "");
        Sessao s = token.isEmpty() ? null : SESSOES.get(token);
        if (s == null || s.expira < System.currentTimeMillis()) {
            if (s != null) SESSOES.remove(token);
            throw new ErroHttp(401, "Sessao expirada. Entre de novo.");
        }
        return s;
    }

    // ==================================================================
    // PEDIDO / RESPOSTA (o mesmo para o Wi-Fi da loja e para a ponte da nuvem)
    // ==================================================================

    /** Uma chamada do celular: veio pelo Wi-Fi (HttpExchange) ou pela ponte da nuvem (PonteNuvem). */
    public static final class Pedido {
        public String metodo = "GET";
        public String caminho = "/";
        public String query = "";
        public String autorizacao = "";
        public String ip = "";
        public String origem = "wifi";
        public byte[] corpo = new byte[0];
    }

    /** O que volta para o celular. */
    public static final class Resposta {
        public int status = 200;
        public String tipo = "application/json; charset=utf-8";
        public String disposicao = null;
        public String cache = "no-store";
        public byte[] dados = new byte[0];

        static Resposta json(int status, Object o) {
            Resposta r = new Resposta();
            r.status = status;
            r.dados = Json.escrever(o).getBytes(StandardCharsets.UTF_8);
            return r;
        }

        static Resposta erro(int status, String m) {
            return json(status, Json.obj("ok", false, "mensagem", m == null ? "Erro" : m));
        }
    }

    // ==================================================================
    // ROTEAMENTO
    // ==================================================================

    private static final Pattern CLIENTE_ID = Pattern.compile("^/api/clientes/(\\d+)$");
    private static final Pattern VENDA = Pattern.compile("^/api/vendas/(\\d+)(/(nota|email|cancelar|excluir|danfe|imprimir|forma))?$");

    /** Wi-Fi da loja: le o pedido do HttpExchange, processa e responde. */
    private static void atender(HttpExchange ex) {
        try {
            Pedido p = new Pedido();
            p.metodo = ex.getRequestMethod().toUpperCase();
            p.caminho = ex.getRequestURI().getPath();
            p.query = ex.getRequestURI().getRawQuery() == null ? "" : ex.getRequestURI().getRawQuery();
            p.autorizacao = ex.getRequestHeaders().getFirst("Authorization");
            p.ip = ex.getRemoteAddress().getAddress().getHostAddress();
            Resposta r;
            try {
                if ("POST".equals(p.metodo) || "PUT".equals(p.metodo)) p.corpo = lerCorpo(ex.getRequestBody());
                r = processar(p);
            } catch (ErroHttp e) {
                r = Resposta.erro(e.status, e.getMessage());
            }
            ex.getResponseHeaders().set("Content-Type", r.tipo);
            if (r.disposicao != null) ex.getResponseHeaders().set("Content-Disposition", r.disposicao);
            if (r.cache != null) ex.getResponseHeaders().set("Cache-Control", r.cache);
            ex.sendResponseHeaders(r.status, r.dados.length == 0 ? -1 : r.dados.length);
            if (r.dados.length > 0) {
                try (OutputStream os = ex.getResponseBody()) { os.write(r.dados); }
            }
        } catch (Throwable t) {
            log("Erro ao responder: " + ClienteAgente.msg(t));
        } finally {
            ex.close();
        }
    }

    /** Toda a logica do app: arquivos da pagina e a API JSON. Nunca lanca excecao. */
    public static Resposta processar(Pedido p) {
        String metodo = p.metodo == null ? "GET" : p.metodo.toUpperCase();
        String caminho = p.caminho == null || p.caminho.isEmpty() ? "/" : p.caminho;
        try {
            if (!caminho.startsWith("/api/")) return arquivo(caminho);
            Map<String, String> q = query(p.query);
            Map<String, Object> corpo = ("POST".equals(metodo) || "PUT".equals(metodo)) && p.corpo != null && p.corpo.length > 0
                    ? Json.lerObjeto(new String(p.corpo, StandardCharsets.UTF_8)) : new LinkedHashMap<>();

            if (caminho.equals("/api/status")) {
                return Resposta.json(200, Json.obj("ok", true, "agente", "App de Vendas", "empresa", empresa(), "origem", p.origem,
                        "versao", util.Versao.VERSAO));
            }
            if (caminho.equals("/api/login") && "POST".equals(metodo)) {
                return Resposta.json(200, login(p.origem + ":" + p.ip, corpo));
            }
            Sessao s = sessao(p.autorizacao, q);

            if (caminho.equals("/api/logout")) {
                String h = p.autorizacao;
                if (h != null && h.startsWith("Bearer ")) SESSOES.remove(h.substring(7).trim());
                return Resposta.json(200, Json.obj("ok", true));
            }
            // ---- clientes
            if (caminho.equals("/api/clientes") && "GET".equals(metodo)) {
                return Resposta.json(200, Json.obj("ok", true, "clientes", ClienteAgente.pesquisar(q.get("q"), s.admin() ? null : s.usuario)));
            }
            if (caminho.equals("/api/clientes/consultar") && "POST".equals(metodo)) {
                return Resposta.json(200, ClienteAgente.cadastrarPorDocumento(Json.str(corpo, "documento"), s.usuario));
            }
            if (caminho.equals("/api/clientes") && "POST".equals(metodo)) {
                return Resposta.json(200, ClienteAgente.salvarManual(0, corpo, s.usuario));
            }
            Matcher mc = CLIENTE_ID.matcher(caminho);
            if (mc.matches()) {
                int id = Integer.parseInt(mc.group(1));
                if ("PUT".equals(metodo)) {
                    if (!s.admin()) throw new ErroHttp(403, "So o administrador altera os dados do cliente.");
                    return Resposta.json(200, ClienteAgente.salvarManual(id, corpo, s.usuario));
                }
                if (!s.admin() && !ClienteAgente.doVendedor(id, s.usuario)) throw new ErroHttp(403, "Este cliente nao e da sua carteira.");
                Map<String, Object> c = ClienteAgente.cliente(id);
                if (c == null) throw new ErroHttp(404, "Cliente " + id + " nao encontrado.");
                return Resposta.json(200, Json.obj("ok", true, "cliente", c));
            }
            // ---- produtos
            if (caminho.equals("/api/produtos")) {
                // 1.23.0: com o cliente da venda, traz o codigo dele no produto e as chopeiras que ja estao com ele
                int cliProd = 0;
                try { cliProd = Integer.parseInt(q.getOrDefault("cliente", "0").trim()); } catch (Exception ignored) { }
                if (cliProd > 0 && !s.admin() && !ClienteAgente.doVendedor(cliProd, s.usuario)) cliProd = 0;
                return Resposta.json(200, Json.obj("ok", true, "produtos", VendaAgente.produtos(q.get("q"), cliProd)));
            }
            // ---- 1.26.0: cadastro de produto pelo app (so administrador): ver, alterar/inativar, incluir
            if (caminho.equals("/api/produto/detalhe") || caminho.equals("/api/produto/alterar") || caminho.equals("/api/produto/incluir")
                    || caminho.equals("/api/produto/origem") || caminho.equals("/api/produto/derivados")) {
                if (!s.admin()) throw new ErroHttp(403, "So o administrador altera o cadastro de produtos.");
                try {
                    if (caminho.endsWith("/detalhe")) return Resposta.json(200, ProdutoAgente.detalhe(inteiro(q.get("controle"))));
                    if (caminho.endsWith("/derivados") && !"POST".equals(metodo))   // 1.27.1: produtos que baixam desta origem
                        return Resposta.json(200, ProdutoAgente.derivados(inteiro(q.get("controle")), q.get("q")));
                    if (caminho.endsWith("/derivados")) return Resposta.json(200, ProdutoAgente.gravarDerivados(corpo, s.usuario));
                    if (!"POST".equals(metodo)) throw new ErroHttp(405, "Use POST.");
                    if (caminho.endsWith("/incluir")) return Resposta.json(200, ProdutoAgente.incluir(corpo, s.usuario));
                    if (caminho.endsWith("/origem")) return Resposta.json(200, ProdutoAgente.origem(corpo, s.usuario));   // 1.27.1
                    return Resposta.json(200, ProdutoAgente.alterar(corpo, s.usuario));
                } catch (ErroHttp e) {
                    throw e;
                } catch (IllegalArgumentException e) {
                    throw new ErroHttp(400, e.getMessage());
                } catch (Exception e) {
                    throw new ErroHttp(409, ClienteAgente.msg(e));
                }
            }
            // ---- 1.25.0: aba Estoque (so administrador): contagem / entrada pelo mesmo caminho da tela EST do desktop
            if (caminho.equals("/api/estoque/produtos") || caminho.equals("/api/estoque/lancar") || caminho.equals("/api/estoque/imprimir")) {
                if (!s.admin()) throw new ErroHttp(403, "So o administrador lanca estoque.");
                try {
                    if (caminho.endsWith("/produtos")) return Resposta.json(200, EstoqueAgente.pesquisar(q.get("q")));
                    if (!"POST".equals(metodo)) throw new ErroHttp(405, "Use POST.");
                    if (caminho.endsWith("/imprimir")) {   // 1.25.1: comprovante dos ajustes na termica da loja
                        Object ids = corpo.get("movimentos");
                        return Resposta.json(200, EstoqueAgente.imprimir(ids instanceof List ? (List<?>) ids : new ArrayList<>(), s.usuario));
                    }
                    return Resposta.json(200, EstoqueAgente.gravar(corpo, s.usuario));   // ok:false + precisaSegundoAdmin = pedir a 2a senha
                } catch (ErroHttp e) {
                    throw e;
                } catch (IllegalArgumentException e) {
                    throw new ErroHttp(400, e.getMessage());
                } catch (Exception e) {
                    throw new ErroHttp(409, ClienteAgente.msg(e));   // ex.: o saldo mudou enquanto a tela estava aberta
                }
            }
            // ---- 1.24.0: aba Fiscal (so administrador): notas emitidas e o PDF de cada uma
            if (caminho.equals("/api/fiscal/notas") || caminho.equals("/api/fiscal/danfe") || caminho.equals("/api/fiscal/sefaz")) {
                if (!s.admin()) throw new ErroHttp(403, "So o administrador ve as notas fiscais da loja.");
                if (caminho.endsWith("/sefaz")) {   // 1.29.0: situacao da nota na SEFAZ pela chave (certificado da loja)
                    try {
                        return Resposta.json(200, FiscalAgente.consultarSefaz(q.get("chave")));
                    } catch (IllegalArgumentException e) {
                        throw new ErroHttp(400, e.getMessage());
                    }
                }
                if (caminho.endsWith("/notas"))
                    return Resposta.json(200, FiscalAgente.listar(q.get("de"), q.get("ate"), q.get("tipo"), q.get("q")));
                int idNota = 0;
                try { idNota = Integer.parseInt(q.getOrDefault("id", "0").trim()); } catch (Exception ignored) { }
                return FiscalAgente.documento(q.get("tipo"), q.get("chave"), idNota);
            }
            // ---- 1.31.3: Agenda de Entregas do mes (entregas / retiradas marcadas no "Entregar" e no app)
            if (caminho.equals("/api/agenda") && "GET".equals(metodo)) {
                return Resposta.json(200, Json.obj("ok", true, "marcas", VendaAgente.agenda(q.get("mes"))));
            }
            // ---- 1.31.8: dados do Fechamento de Caixa do dia para a tela do App (JSON), so administrador
            if (caminho.equals("/api/relatorio/caixa/dados") && "GET".equals(metodo)) {
                if (!s.admin()) throw new ErroHttp(403, "So o administrador ve o fechamento de caixa.");
                java.time.LocalDate dia;
                try {
                    String dt = q.getOrDefault("data", "").trim();
                    dia = dt.isEmpty() ? java.time.LocalDate.now() : java.time.LocalDate.parse(dt);
                } catch (Exception e) {
                    throw new ErroHttp(400, "Data invalida (use aaaa-mm-dd).");
                }
                return Resposta.json(200, dadosCaixa(relatoriovendas.FechamentoCaixaRepository.carregar(dia, s.usuario)));
            }
            // ---- 1.31.0: Relatorio de Fechamento de Caixa do dia (PDF), so administrador
            if (caminho.equals("/api/relatorio/caixa")) {
                if (!s.admin()) throw new ErroHttp(403, "So o administrador ve o fechamento de caixa.");
                java.time.LocalDate dia;
                try {
                    String dt = q.getOrDefault("data", "").trim();
                    dia = dt.isEmpty() ? java.time.LocalDate.now() : java.time.LocalDate.parse(dt);
                } catch (Exception e) {
                    throw new ErroHttp(400, "Data invalida (use aaaa-mm-dd).");
                }
                Resposta r = new Resposta();
                r.tipo = "application/pdf";
                r.disposicao = "inline; filename=\"fechamento-caixa-" + dia + ".pdf\"";
                r.dados = relatoriovendas.FechamentoCaixaRepository.pdf(dia, s.usuario);
                return r;
            }
            // ---- vendas
            if (caminho.equals("/api/vendas") && "GET".equals(metodo)) {
                boolean todas = s.admin() && !"0".equals(q.get("todas"));   // administrador ve os pedidos de todos
                return Resposta.json(200, Json.obj("ok", true, "vendas", VendaAgente.listar(s.usuario, todas)));
            }
            if (caminho.equals("/api/vendas") && "POST".equals(metodo)) {
                if (!s.admin()) {
                    // operador: pedido sempre com o valor de tabela e so para clientes da carteira dele
                    Object itens = corpo.get("itens");
                    if (itens instanceof List) for (Object it : (List<?>) itens) if (it instanceof Map) ((Map<?, ?>) it).remove("preco");
                    int cli = Json.inteiro(corpo, "clienteId", 0);
                    if (cli > 0 && !ClienteAgente.doVendedor(cli, s.usuario)) throw new ErroHttp(403, "Este cliente nao e da sua carteira.");
                }
                Map<String, Object> v = VendaAgente.criar(corpo, s.usuario);
                return Resposta.json(200, Json.obj("ok", true, "mensagem", "Venda gravada em pre-vendas (#" + v.get("id") + ").", "venda", v));
            }
            Matcher mv = VENDA.matcher(caminho);
            if (mv.matches()) {
                int id = Integer.parseInt(mv.group(1));
                String acao = mv.group(3) == null ? "" : mv.group(3);
                if (!s.admin()) {
                    if (!acao.isEmpty() && !"danfe".equals(acao))
                        throw new ErroHttp(403, "So o administrador fatura, imprime, envia, cancela e exclui pedidos.");
                    Map<String, Object> dono = VendaAgente.detalhe(id);
                    if (dono == null) throw new ErroHttp(404, "Venda " + id + " nao encontrada.");
                    if (!s.usuario.equalsIgnoreCase(String.valueOf(dono.get("operador"))))
                        throw new ErroHttp(403, "Este pedido e de outro vendedor.");
                }
                switch (acao) {
                    case "":
                        Map<String, Object> v = VendaAgente.detalhe(id);
                        if (v == null) throw new ErroHttp(404, "Venda " + id + " nao encontrada.");
                        Map<String, Object> imp = ImpressaoLoja.situacao(id);
                        if (imp != null) v.put("impressao", imp);
                        return Resposta.json(200, Json.obj("ok", true, "venda", v));
                    case "imprimir":
                        // 1.31.1: "entrega" / "retirada" (aaaa-mm-dd) saem na Ordem; "somenteOrdem" = reimprime so a Ordem de Entrega
                        if (corpo.containsKey("entrega") || corpo.containsKey("retirada"))
                            VendaAgente.gravarEntrega(id, Json.str(corpo, "entrega"), Json.str(corpo, "retirada"));
                        // 1.31.3: observacao que sai na Ordem de Entrega (fica gravada no pedido)
                        if (corpo.containsKey("observacao")) VendaAgente.gravarObsOrdem(id, Json.str(corpo, "observacao"), s.usuario);
                        return Resposta.json(200, ImpressaoLoja.pedir(id, Json.inteiro(corpo, "vias", 1), s.usuario,
                                Json.bool(corpo, "ordem"), !Json.bool(corpo, "somenteOrdem")));
                    case "forma":   // 1.31.2: troca a forma de pagamento (condicao da nota) antes de emitir
                        return Resposta.json(200, VendaAgente.gravarForma(id, Json.str(corpo, "formaPagamento"), s.usuario));
                    case "nota":
                        // 1.23.0: "vias" > 0 = imprime na loja assim que autorizar; "ordem" = junto a Ordem de Entrega
                        // 1.30.0: "vencimento" (aaaa-mm-dd) do crediario; vazio = dia da emissao
                        // 1.31.2: "formaPagamento" troca a condicao antes de emitir
                        if (corpo.containsKey("formaPagamento")) VendaAgente.gravarForma(id, Json.str(corpo, "formaPagamento"), s.usuario);
                        if (corpo.containsKey("vencimento")) VendaAgente.gravarVencimento(id, Json.str(corpo, "vencimento"));
                        if (corpo.containsKey("entrega") || corpo.containsKey("retirada"))
                            VendaAgente.gravarEntrega(id, Json.str(corpo, "entrega"), Json.str(corpo, "retirada"));
                        return Resposta.json(200, VendaAgente.solicitarNota(id, Json.bool(corpo, "enviarEmail"),
                                Json.str(corpo, "email"), Json.inteiro(corpo, "vias", 0), Json.bool(corpo, "ordem"), s.usuario));
                    case "email":
                        return Resposta.json(200, VendaAgente.enviarEmail(id, Json.str(corpo, "email"), s.usuario));
                    case "cancelar":
                        return Resposta.json(200, VendaAgente.cancelar(id, s.usuario));
                    case "excluir":   // 1.31.0: apaga o pedido sem nota (pre-venda aberta e cancelada antes, estoque devolvido)
                        return Resposta.json(200, VendaAgente.excluir(id, s.usuario));
                    case "danfe":
                        File pdf = VendaAgente.danfe(id);
                        if (pdf == null || !pdf.isFile()) throw new ErroHttp(404, "DANFE ainda nao disponivel.");
                        Resposta r = new Resposta();
                        r.tipo = "application/pdf";
                        r.disposicao = "inline; filename=\"" + pdf.getName() + "\"";
                        r.dados = ler(new FileInputStream(pdf));
                        return r;
                    default:
                        break;
                }
            }
            throw new ErroHttp(404, "Rota nao encontrada: " + metodo + " " + caminho);
        } catch (ErroHttp e) {
            return Resposta.erro(e.status, e.getMessage());
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resposta.erro(400, e.getMessage());
        } catch (Throwable t) {
            log("Erro em " + metodo + " " + caminho + ": " + ClienteAgente.msg(t));
            return Resposta.erro(500, ClienteAgente.msg(t));
        }
    }

    static final class ErroHttp extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int status;
        ErroHttp(int status, String m) { super(m); this.status = status; }
    }

    // ==================================================================
    // ARQUIVOS DO APP
    // ==================================================================

    private static final java.util.Set<String> AVISOU_PASTA_ANTIGA = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static volatile long dataSistema = -1;

    /** Data do arquivo do sistema em uso (NewSystemV1.jar); 0 = nao deu para saber (ex.: rodando pela IDE). */
    private static long dataDoSistema() {
        if (dataSistema < 0) {
            long d = 0;
            try {
                java.net.URL u = AgenteVendas.class.getProtectionDomain().getCodeSource().getLocation();
                String s = u.toString();
                if (s.startsWith("jar:")) s = s.substring(4);
                int ex = s.indexOf(".jar");
                if (ex > 0) s = s.substring(0, ex + 4);
                if (s.startsWith("nested:")) s = "file:" + s.substring(7);
                File f = new File(new java.net.URI(s.replace(" ", "%20")));
                if (f.isFile() && f.getName().endsWith(".jar")) d = f.lastModified();
            } catch (Throwable ignored) { }
            dataSistema = d;
        }
        return dataSistema;
    }

    /** Arquivos do app (src/main/resources/agente/app). Uma pasta "agente-app" ao lado do sistema tem prioridade. */
    private static Resposta arquivo(String caminho) throws IOException {
        String nome = caminho.equals("/") || caminho.isEmpty() ? "index.html" : caminho.substring(1);
        if (nome.contains("..") || nome.contains("\\") || !nome.matches("[A-Za-z0-9_./-]+")) {
            return Resposta.erro(404, "Nao encontrado");
        }
        byte[] dados = null;
        try {
            File externo = new File(new File(AgenteConfig.arquivo().getParentFile(), "agente-app"), nome);
            // 1.24.3: copia na pasta agente-app mais ANTIGA que o sistema instalado e ignorada (senao o celular
            // continuava com o app velho depois de atualizar o NewSystem)
            if (externo.isFile()) {
                long sistema = dataDoSistema();
                if (sistema > 0 && externo.lastModified() < sistema) {
                    if (AVISOU_PASTA_ANTIGA.add(nome))
                        log("Pasta agente-app: " + nome + " e mais antigo que o sistema instalado - usando o app da atualizacao.");
                } else {
                    dados = ler(new FileInputStream(externo));
                }
            }
        } catch (Exception ignored) { }
        if (dados == null) {
            InputStream in = AgenteVendas.class.getResourceAsStream("/agente/app/" + nome);
            if (in != null) dados = ler(in);
        }
        if (dados == null) {
            // rota do app (ex.: /venda/3): devolve a pagina principal
            InputStream in = nome.contains(".") ? null : AgenteVendas.class.getResourceAsStream("/agente/app/index.html");
            if (in == null) return Resposta.erro(404, "Nao encontrado: " + nome);
            dados = ler(in);
            nome = "index.html";
        }
        // 1.24.2: o celular guardava o app.js antigo por 1 hora depois de atualizar o sistema (tela nova nao aparecia).
        // A pagina pede "app.js?v=VERSAO" e o app.js/sw.js/html sempre conferem com o agente.
        if (nome.equals("index.html")) {
            dados = new String(dados, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("src=\"app.js\"", "src=\"app.js?v=" + util.Versao.VERSAO + "\"")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        Resposta r = new Resposta();
        r.tipo = tipo(nome);
        r.cache = nome.equals("sw.js") || nome.endsWith(".html") || nome.endsWith(".js") ? "no-cache" : "max-age=3600";
        r.dados = dados;
        return r;
    }

    private static String tipo(String nome) {
        String n = nome.toLowerCase();
        if (n.endsWith(".html")) return "text/html; charset=utf-8";
        if (n.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".webmanifest") || n.endsWith(".json")) return "application/manifest+json; charset=utf-8";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    // ==================================================================
    // LEITURA
    // ==================================================================

    static byte[] lerCorpo(InputStream entrada) throws IOException {
        try (InputStream in = entrada) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 1_000_000) throw new ErroHttp(413, "Requisicao muito grande.");
                bo.write(buf, 0, n);
            }
            return bo.toByteArray();
        }
    }

    private static byte[] ler(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return m;
        for (String par : raw.split("&")) {
            int i = par.indexOf('=');
            try {
                String k = URLDecoder.decode(i < 0 ? par : par.substring(0, i), "UTF-8");
                String v = i < 0 ? "" : URLDecoder.decode(par.substring(i + 1), "UTF-8");
                m.put(k, v);
            } catch (Exception ignored) { }
        }
        return m;
    }


    static String empresa() {
        try {
            fiscal.ConfigFiscal.carregar();
            return fiscal.ConfigFiscal.NOME_EMITENTE == null ? "" : fiscal.ConfigFiscal.NOME_EMITENTE;
        } catch (Throwable t) {
            return "";
        }
    }
}
