package agente;

import integracao.ConfigIntegracao;
import integracao.RepositorioIntegrador;

import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 1.11.0 - Ponte do App de Vendas pela nuvem Aplica Digital (IntegraNuvem).
 *
 * O celular, em qualquer lugar com internet, abre  https://NUVEM/celular/CODIGO/ . O servidor da nuvem
 * guarda cada chamada do celular numa fila; este computador busca a fila (so conexao de SAIDA, nao precisa
 * abrir porta no roteador), atende com a MESMA logica do Wi-Fi (AgenteVendas.processar) e devolve a resposta.
 *
 *   CELULAR --https--> NUVEM (fila em memoria) <--busca (espera ate 25 s)-- ESTE COMPUTADOR --> banco / SEFAZ / e-mail
 *   CELULAR <--resposta-- NUVEM <--resposta (pagina, JSON, DANFE em PDF)-- ESTE COMPUTADOR
 *
 * A loja se identifica na nuvem com o CNPJ do cliente + filial + chave da integracao (integracao.properties).
 * O login do celular continua sendo o usuario e a senha do sistema, conferidos AQUI (a nuvem nao ve senha guardada).
 * O certificado digital nunca sai deste computador.
 */
public final class PonteNuvem {

    private static final String LETRAS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile boolean ligada;
    private static volatile Thread laco;
    private static volatile String situacao = "Ponte pela nuvem desligada";
    private static volatile boolean conectada;
    private static volatile long ultimoContato;

    /** Atende ate 4 chamadas do celular ao mesmo tempo (a emissao da NF-e continua uma por vez). */
    private static final ExecutorService TRABALHO = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "ponte-celular");
        t.setDaemon(true);
        return t;
    });

    private PonteNuvem() { }

    // ==================================================================
    // LIGAR / DESLIGAR
    // ==================================================================

    public static synchronized void ligar() throws Exception {
        if (ligada) return;
        ConfigIntegracao.carregar();
        if (ConfigIntegracao.CNPJ_CLIENTE.length() != 14 || ConfigIntegracao.CHAVE_FILIAL.isEmpty()) {
            throw new IllegalStateException("Esta loja ainda nao esta conectada na nuvem Aplica Digital.\n"
                    + "Gere a chave em Integracao entre Filiais > aba 5 (Sincronizacao) > \"Gerar chave pelo CNPJ\"\n"
                    + "(CNPJ da matriz + numero da loja + senha do admin) e ligue a ponte de novo.");
        }
        codigo();   // gera o codigo na primeira vez
        try { VendaAgente.garantirEstrutura(); } catch (Exception e) { AgenteVendas.log("Banco: " + e.getMessage()); }
        ligada = true;
        conectada = false;
        situacao = "Conectando na nuvem...";
        Thread t = new Thread(PonteNuvem::rodar, "ponte-nuvem");
        t.setDaemon(true);
        laco = t;
        t.start();
        AgenteVendas.log("Ponte pela nuvem ligada. No celular (qualquer internet) abra: " + endereco());
    }

    public static synchronized void desligar() {
        if (!ligada) return;
        ligada = false;
        conectada = false;
        Thread t = laco;
        laco = null;
        if (t != null) t.interrupt();
        situacao = "Ponte pela nuvem desligada";
        AgenteVendas.log("Ponte pela nuvem desligada.");
    }

    public static boolean ligada() { return ligada; }

    /** true quando a ultima busca na nuvem deu certo (ha menos de 1 minuto). */
    public static boolean conectada() { return ligada && conectada && System.currentTimeMillis() - ultimoContato < 60_000; }

    public static String situacao() { return situacao; }

    /** Endereco que o celular abre (https://NUVEM/celular/CODIGO/). */
    public static String endereco() {
        try { ConfigIntegracao.carregar(); } catch (Throwable ignored) { }
        String c = AgenteConfig.carregar().codigoCelular;
        // tunel SSH (NUVEM_URL=https://127.0.0.1:porta, rede que bloqueia a 8091): o celular usa o endereco publico
        String base = ConfigIntegracao.urlNuvem();
        if (base.matches("(?i)https?://(127\\.0\\.0\\.1|localhost)(:\\d+)?/?")) base = ConfigIntegracao.NUVEM_PADRAO;
        return base + "/celular/" + (c.isEmpty() ? "?" : c) + "/";
    }

    /** Codigo desta loja no endereco do celular. Gerado (e salvo) na primeira vez. */
    public static synchronized String codigo() throws Exception {
        AgenteConfig c = AgenteConfig.carregar();
        if (c.codigoCelular.isEmpty()) {
            c.codigoCelular = novoCodigo();
            c.salvar();
        }
        return c.codigoCelular;
    }

    /** Troca o codigo (o endereco antigo deixa de funcionar). */
    public static synchronized String trocarCodigo() throws Exception {
        AgenteConfig c = AgenteConfig.carregar();
        c.codigoCelular = novoCodigo();
        c.salvar();
        AgenteVendas.log("Codigo do celular trocado. Endereco novo: " + endereco());
        return c.codigoCelular;
    }

    private static String novoCodigo() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(LETRAS.charAt(RANDOM.nextInt(LETRAS.length())));
        return sb.toString();
    }

    /** Chamado ao abrir o sistema: liga a ponte se PONTE_NUVEM=true. */
    public static void ligarSeConfigurado() {
        if (!AgenteConfig.carregar().ponteNuvem) return;
        try {
            ligar();
        } catch (Exception e) {
            AgenteVendas.log("Ponte pela nuvem nao ligada: " + ClienteAgente.msg(e));
        }
    }

    // ==================================================================
    // LACO: busca as chamadas do celular na nuvem
    // ==================================================================

    private static void rodar() {
        int falhas = 0;
        String ultimoErro = "";
        while (ligada && Thread.currentThread() == laco) {
            try {
                String cod = codigo();
                Map<String, Object> r = chamar("celular/esperar",
                        Json.obj("codigo", cod, "versao", util.Versao.VERSAO, "empresa", empresa()), 45_000);
                ultimoContato = System.currentTimeMillis();
                if (!conectada) AgenteVendas.log("Ponte: conectada na nuvem. Celulares podem usar " + endereco());
                conectada = true;
                situacao = "Conectada na nuvem";
                falhas = 0;
                ultimoErro = "";
                for (Object o : Json.lista(r, "pedidos")) {
                    if (!(o instanceof Map)) continue;
                    @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
                    TRABALHO.submit(() -> atender(m));
                }
            } catch (Throwable t) {
                if (!ligada) break;
                conectada = false;
                falhas++;
                String m = ClienteAgente.msg(t);
                situacao = "Sem conexao com a nuvem: " + m;
                if (!m.equals(ultimoErro)) AgenteVendas.log("Ponte: " + m + " (tentando de novo...)");
                ultimoErro = m;
                try {
                    Thread.sleep(Math.min(60_000L, 3_000L * falhas));
                } catch (InterruptedException ie) {
                    break;
                }
            }
        }
    }

    /** Uma chamada do celular: processa aqui e devolve a resposta para a nuvem. */
    private static void atender(Map<String, Object> m) {
        String id = Json.str(m, "id");
        AgenteVendas.Resposta resp;
        try {
            // 1.20.0: pedido do Painel de Gestão (DANFE / cupom / XML pela chave), atendido aqui sem passar pelo login do app
            if ("1".equals(Json.str(m, "painel"))) {
                resp = DocumentoPainel.atender(m);
                responderNuvem(id, resp);
                return;
            }
            AgenteVendas.Pedido p = new AgenteVendas.Pedido();
            p.origem = "nuvem";
            p.metodo = Json.str(m, "metodo").toUpperCase();
            p.caminho = Json.str(m, "caminho");
            p.query = Json.str(m, "query");
            p.autorizacao = Json.str(m, "autorizacao");
            p.ip = Json.str(m, "ip");
            String corpo = Json.str(m, "corpo");
            p.corpo = corpo.isEmpty() ? new byte[0] : Base64.getDecoder().decode(corpo);
            resp = AgenteVendas.processar(p);
        } catch (Throwable t) {
            resp = AgenteVendas.Resposta.erro(500, ClienteAgente.msg(t));
        }
        responderNuvem(id, resp);
    }

    private static void responderNuvem(String id, AgenteVendas.Resposta resp) {
        try {
            chamar("celular/responder", Json.obj("id", id, "status", resp.status, "tipo", resp.tipo,
                    "disposicao", resp.disposicao == null ? "" : resp.disposicao, "cache", resp.cache == null ? "" : resp.cache,
                    "dados", Base64.getEncoder().encodeToString(resp.dados)), 60_000);
        } catch (Throwable t) {
            AgenteVendas.log("Ponte: resposta nao entregue ao celular - " + ClienteAgente.msg(t));
        }
    }

    // ==================================================================
    // HTTPS com a nuvem (mesmo certificado e chave da integracao)
    // ==================================================================

    @SuppressWarnings("unchecked")
    private static Map<String, Object> chamar(String op, Map<String, Object> corpo, int tempoLeitura) throws Exception {
        ConfigIntegracao.carregar();
        byte[] dados = Json.escrever(corpo).getBytes(StandardCharsets.UTF_8);
        boolean gz = dados.length > 8192;
        if (gz) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (GZIPOutputStream g = new GZIPOutputStream(b)) { g.write(dados); }
            dados = b.toByteArray();
        }
        HttpURLConnection c = (HttpURLConnection) new URL(ConfigIntegracao.urlNuvem() + "/api/" + op).openConnection();
        if (c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(RepositorioIntegrador.fabrica());
        c.setConnectTimeout(15_000);
        c.setReadTimeout(tempoLeitura);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept-Encoding", "gzip");
        if (gz) c.setRequestProperty("Content-Encoding", "gzip");
        c.setRequestProperty("X-Cnpj", ConfigIntegracao.CNPJ_CLIENTE);
        c.setRequestProperty("X-Filial", String.valueOf(ConfigIntegracao.FILIAL));
        c.setRequestProperty("X-Chave", ConfigIntegracao.CHAVE_FILIAL);
        try {
            try (OutputStream os = c.getOutputStream()) { os.write(dados); }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) throw new Exception("A nuvem respondeu " + status + ".");
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
            Map<String, Object> resp;
            try (InputStream i = in) { resp = Json.lerObjeto(new String(ler(i), StandardCharsets.UTF_8)); }
            if (status == 404 && !resp.containsKey("erro")) throw new Exception("A nuvem ainda nao tem a ponte do celular (IntegraNuvem 1.4.0 ou mais novo).");
            if (status >= 400 || resp.containsKey("erro")) throw new Exception(Json.str(resp, "erro").isEmpty() ? "A nuvem respondeu " + status + "." : Json.str(resp, "erro"));
            Object r = resp.get("r");
            return r instanceof Map ? (Map<String, Object>) r : new java.util.LinkedHashMap<>();
        } catch (javax.net.ssl.SSLException e) {
            throw new Exception("Conexao segura recusada: o servidor nao e a nuvem Aplica Digital.", e);
        } catch (java.net.ConnectException | java.net.UnknownHostException e) {
            throw new Exception("Sem internet ou nuvem fora do ar.", e);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] ler(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }

    private static String empresa() {
        try {
            fiscal.ConfigFiscal.carregar();
            return fiscal.ConfigFiscal.NOME_EMITENTE == null ? "" : fiscal.ConfigFiscal.NOME_EMITENTE;
        } catch (Throwable t) {
            return "";
        }
    }
}
