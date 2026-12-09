package pix;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cliente da API Pix do Bradesco (padrao API Pix do Banco Central).
 *
 *  Autenticacao: mTLS com o certificado (.pfx) cadastrado no Bradesco + OAuth2 client_credentials
 *      POST {urlToken}   Authorization: Basic base64(client_id:client_secret)   grant_type=client_credentials
 *
 *  Cobranca imediata:
 *      PUT  {urlApi}/cob-emv/{txid}   -> devolve o "emv" (copia e cola) pronto  (preferido)
 *      PUT  {urlApi}/cob/{txid}       -> padrao Bacen (pixCopiaECola ou location)  (alternativa)
 *      GET  {urlApi}/cob/{txid}       -> status ATIVA / CONCLUIDA e lista "pix" com o pagamento
 *      PATCH {urlApi}/cob/{txid}      -> status REMOVIDA_PELO_USUARIO_RECEBEDOR (cancelar)
 *
 * Compativel com Java 8 (HttpsURLConnection).
 */
public class BradescoPixClient {

    /** Resposta da criacao / consulta de uma cobranca. */
    public static class Cobranca {
        public String txid = "";
        public String status = "";        // ATIVA, CONCLUIDA, REMOVIDA_PELO_USUARIO_RECEBEDOR, REMOVIDA_PELO_PSP
        public String emv = "";           // pix copia e cola
        public String location = "";
        public String e2eid = "";
        public BigDecimal valorPago;
        public String horarioPagamento = "";
        public String pagador = "";
        public String json = "";

        public boolean paga() {
            return "CONCLUIDA".equalsIgnoreCase(status) && (!e2eid.isEmpty() || valorPago != null);
        }

        public boolean removida() {
            return status.toUpperCase().startsWith("REMOVIDA");
        }
    }

    /** Erro da API com o HTTP e a mensagem do banco. */
    public static class PixApiException extends Exception {
        public final int http;
        public final String corpo;

        PixApiException(String msg, int http, String corpo) {
            super(msg);
            this.http = http;
            this.corpo = corpo == null ? "" : corpo;
        }
    }

    private static final class Token {
        final String valor;
        final long expiraEm;
        Token(String v, long e) { valor = v; expiraEm = e; }
    }

    private static final Map<String, Token> TOKENS = new ConcurrentHashMap<>();
    private static final Map<String, SSLSocketFactory> SSL = new ConcurrentHashMap<>();

    private static final int TIMEOUT_CONEXAO = 15000;
    private static final int TIMEOUT_LEITURA = 30000;

    private final PixConta conta;

    public BradescoPixClient(PixConta conta) {
        this.conta = conta;
    }

    // =====================================================================
    // COBRANCA
    // =====================================================================

    /**
     * Cria a cobranca imediata. cpfCnpj / nome do devedor sao opcionais
     * (so vao para o banco se o documento for valido e o nome estiver preenchido).
     */
    public Cobranca criarCobranca(String txid, BigDecimal valor, String cpfCnpjDevedor, String nomeDevedor,
                                  String solicitacao) throws Exception {
        String corpo = montarCorpoCobranca(valor, cpfCnpjDevedor, nomeDevedor, solicitacao);
        String resp;
        try {
            resp = chamar("PUT", conta.urlApiEfetiva() + "/cob-emv/" + txid, corpo);
        } catch (PixApiException e) {
            // Conta sem o recurso cob-emv: usa o endpoint padrao do Banco Central
            if (e.http == 404 || e.http == 405 || e.http == 501) {
                resp = chamar("PUT", conta.urlApiEfetiva() + "/cob/" + txid, corpo);
            } else {
                throw e;
            }
        }
        Cobranca c = interpretar(resp);
        if (c.txid.isEmpty()) c.txid = txid;
        if (c.emv.isEmpty() && !c.location.isEmpty()) {
            c.emv = PixBrCode.dinamico(c.location, conta.nomeRecebedor, conta.cidadeRecebedor, valor);
        }
        if (c.emv.isEmpty()) {
            throw new PixApiException("O banco criou a cobrança mas não devolveu o Pix Copia e Cola nem a location.", 200, resp);
        }
        return c;
    }

    public Cobranca consultarCobranca(String txid) throws Exception {
        return interpretar(chamar("GET", conta.urlApiEfetiva() + "/cob/" + txid, null));
    }

    /** Pede ao banco para remover a cobranca (o QR deixa de aceitar pagamento). */
    public void cancelarCobranca(String txid) throws Exception {
        chamar("PATCH", conta.urlApiEfetiva() + "/cob/" + txid, "{\"status\":\"REMOVIDA_PELO_USUARIO_RECEBEDOR\"}");
    }

    /** So obtem o token: usado no botao "Testar conexão" da manutencao. */
    public String testarConexao() throws Exception {
        TOKENS.remove(chaveCache());
        String t = token();
        return "Token obtido com sucesso (" + Math.min(t.length(), 12) + " primeiros caracteres: "
                + t.substring(0, Math.min(t.length(), 12)) + "...)";
    }

    private String montarCorpoCobranca(BigDecimal valor, String doc, String nome, String solicitacao) {
        StringBuilder j = new StringBuilder("{");
        j.append("\"calendario\":{\"expiracao\":").append(Math.max(60, conta.expiracaoSeg)).append("},");
        String d = doc == null ? "" : doc.replaceAll("[^0-9]", "");
        String n = nome == null ? "" : PixBrCode.limpar(nome, 200);
        if (!n.isEmpty() && !n.startsWith("CONSUMIDOR") && (d.length() == 11 || d.length() == 14)) {
            j.append("\"devedor\":{\"").append(d.length() == 11 ? "cpf" : "cnpj").append("\":\"").append(d)
                    .append("\",\"nome\":\"").append(PixJson.esc(n)).append("\"},");
        }
        j.append("\"valor\":{\"original\":\"").append(valor.setScale(2, RoundingMode.HALF_UP).toPlainString()).append("\"},");
        j.append("\"chave\":\"").append(PixJson.esc(conta.chaveNormalizada())).append("\"");
        if (solicitacao != null && !solicitacao.trim().isEmpty()) {
            String s = solicitacao.trim();
            if (s.length() > 140) s = s.substring(0, 140);
            j.append(",\"solicitacaoPagador\":\"").append(PixJson.esc(s)).append("\"");
        }
        j.append("}");
        return j.toString();
    }

    static Cobranca interpretar(String json) {
        Cobranca c = new Cobranca();
        c.json = json == null ? "" : json;
        c.txid = PixJson.valor(json, "txid");
        c.status = PixJson.valor(json, "status");
        c.emv = PixJson.valor(json, "emv");
        if (c.emv.isEmpty()) c.emv = PixJson.valor(json, "pixCopiaECola");
        c.location = PixJson.valor(json, "location");
        String listaPix = PixJson.valor(json, "pix");
        if (listaPix.startsWith("[")) {
            c.e2eid = PixJson.valor(listaPix, "endToEndId");
            String v = PixJson.valor(listaPix, "valor");
            try { if (!v.isEmpty()) c.valorPago = new BigDecimal(v); } catch (NumberFormatException ignorado) { }
            c.horarioPagamento = PixJson.valor(listaPix, "horario");
            String pag = PixJson.valor(listaPix, "pagador");
            String nomePag = pag.isEmpty() ? "" : PixJson.valor(pag, "nome");
            c.pagador = nomePag.isEmpty() ? PixJson.valor(listaPix, "infoPagador") : nomePag;
        }
        return c;
    }

    // =====================================================================
    // HTTP + OAUTH + mTLS
    // =====================================================================

    private String chamar(String metodo, String url, String corpo) throws Exception {
        try {
            return http(metodo, url, corpo, "Bearer " + token(), "application/json");
        } catch (PixApiException e) {
            if (e.http == 401) { // token expirado/revogado: pega outro e tenta 1 vez
                TOKENS.remove(chaveCache());
                return http(metodo, url, corpo, "Bearer " + token(), "application/json");
            }
            throw e;
        }
    }

    private String chaveCache() {
        return conta.id + "|" + conta.urlTokenEfetiva() + "|" + conta.clientId;
    }

    private synchronized String token() throws Exception {
        Token t = TOKENS.get(chaveCache());
        if (t != null && System.currentTimeMillis() < t.expiraEm) return t.valor;

        if (conta.clientId == null || conta.clientId.trim().isEmpty()
                || conta.clientSecret == null || conta.clientSecret.trim().isEmpty()) {
            throw new PixApiException("Client ID / Client Secret do Bradesco não informados na conta PIX.", 0, "");
        }
        String basic = Base64.getEncoder().encodeToString(
                (conta.clientId.trim() + ":" + conta.clientSecret.trim()).getBytes(StandardCharsets.UTF_8));
        String resp = http("POST", conta.urlTokenEfetiva(), "grant_type=client_credentials",
                "Basic " + basic, "application/x-www-form-urlencoded");
        String acesso = PixJson.valor(resp, "access_token");
        if (acesso.isEmpty()) throw new PixApiException("O banco não devolveu o access_token.", 200, resp);
        long expira = 300;
        try { expira = Long.parseLong(PixJson.valor(resp, "expires_in")); } catch (Exception ignorado) { }
        // renova 60s antes de vencer
        TOKENS.put(chaveCache(), new Token(acesso, System.currentTimeMillis() + Math.max(30, expira - 60) * 1000L));
        return acesso;
    }

    private SSLSocketFactory ssl() throws Exception {
        String caminho = conta.certificadoCaminho == null ? "" : conta.certificadoCaminho.trim();
        if (caminho.isEmpty()) {
            throw new PixApiException("Informe o certificado digital (.pfx / .p12) cadastrado no Bradesco para a API Pix.", 0, "");
        }
        File f = new File(caminho);
        if (!f.exists()) throw new PixApiException("Certificado não encontrado: " + f.getAbsolutePath(), 0, "");
        String chave = f.getAbsolutePath() + "|" + f.lastModified() + "|" + conta.certificadoSenha;
        SSLSocketFactory s = SSL.get(chave);
        if (s != null) return s;

        char[] senha = conta.certificadoSenha == null ? new char[0] : conta.certificadoSenha.toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(f)) {
            ks.load(in, senha);
        } catch (Exception e) {
            throw new PixApiException("Não foi possível abrir o certificado (senha incorreta ou arquivo inválido): "
                    + e.getMessage(), 0, "");
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, senha);
        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(kmf.getKeyManagers(), null, null); // confianca: cacerts padrao do Java
        s = ctx.getSocketFactory();
        SSL.put(chave, s);
        return s;
    }

    private String http(String metodo, String url, String corpo, String autorizacao, String contentType) throws Exception {
        int codigo;
        String resp;
        if ("PATCH".equals(metodo)) {
            // HttpURLConnection nao aceita PATCH (e no Java 9+ nao da para forcar): requisicao HTTP/1.1 direta
            String[] r = requisicaoDireta(metodo, url, corpo, autorizacao, contentType);
            codigo = Integer.parseInt(r[0]);
            resp = r[1];
        } else {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            if (con instanceof HttpsURLConnection) ((HttpsURLConnection) con).setSSLSocketFactory(ssl());
            con.setConnectTimeout(TIMEOUT_CONEXAO);
            con.setReadTimeout(TIMEOUT_LEITURA);
            con.setRequestMethod(metodo);
            con.setRequestProperty("Authorization", autorizacao);
            con.setRequestProperty("Accept", "application/json");
            if (corpo != null) {
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", contentType + "; charset=UTF-8");
                try (OutputStream out = con.getOutputStream()) {
                    out.write(corpo.getBytes(StandardCharsets.UTF_8));
                }
            }
            codigo = con.getResponseCode();
            resp = ler(codigo >= 400 ? con.getErrorStream() : con.getInputStream());
            con.disconnect();
        }
        if (codigo >= 400) {
            String msg = PixJson.valor(resp, "detail");
            if (msg.isEmpty()) msg = PixJson.valor(resp, "mensagem");
            if (msg.isEmpty()) msg = PixJson.valor(resp, "message");
            if (msg.isEmpty()) msg = PixJson.valor(resp, "error_description");
            if (msg.isEmpty()) msg = PixJson.valor(resp, "title");
            if (msg.isEmpty()) msg = resp.length() > 300 ? resp.substring(0, 300) : resp;
            throw new PixApiException("Bradesco Pix HTTP " + codigo + " (" + metodo + " " + url + "): " + msg, codigo, resp);
        }
        return resp;
    }

    /** Envia a requisicao direto no socket (TLS com o certificado da conta). Retorna {codigo, corpo}. */
    private String[] requisicaoDireta(String metodo, String url, String corpo, String autorizacao, String contentType)
            throws Exception {
        URL u = new URL(url);
        boolean https = "https".equalsIgnoreCase(u.getProtocol());
        int porta = u.getPort() > 0 ? u.getPort() : (https ? 443 : 80);
        byte[] dados = corpo == null ? new byte[0] : corpo.getBytes(StandardCharsets.UTF_8);
        java.net.Socket sock;
        if (https) {
            javax.net.ssl.SSLSocket ss = (javax.net.ssl.SSLSocket) ssl().createSocket();
            ss.connect(new java.net.InetSocketAddress(u.getHost(), porta), TIMEOUT_CONEXAO);
            javax.net.ssl.SSLParameters prm = ss.getSSLParameters();
            prm.setEndpointIdentificationAlgorithm("HTTPS"); // confere o nome do servidor no certificado
            ss.setSSLParameters(prm);
            ss.startHandshake();
            sock = ss;
        } else {
            sock = new java.net.Socket();
            sock.connect(new java.net.InetSocketAddress(u.getHost(), porta), TIMEOUT_CONEXAO);
        }
        try (java.net.Socket s = sock) {
            s.setSoTimeout(TIMEOUT_LEITURA);
            String caminho = u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery());
            StringBuilder h = new StringBuilder();
            h.append(metodo).append(' ').append(caminho.isEmpty() ? "/" : caminho).append(" HTTP/1.1\r\n");
            h.append("Host: ").append(u.getHost()).append(u.getPort() > 0 ? ":" + u.getPort() : "").append("\r\n");
            h.append("Authorization: ").append(autorizacao).append("\r\n");
            h.append("Accept: application/json\r\n");
            h.append("Content-Type: ").append(contentType).append("; charset=UTF-8\r\n");
            h.append("Content-Length: ").append(dados.length).append("\r\n");
            h.append("Connection: close\r\n\r\n");
            OutputStream out = s.getOutputStream();
            out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(dados);
            out.flush();

            InputStream in = new java.io.BufferedInputStream(s.getInputStream());
            String status = linha(in);
            String[] partes = status.split(" ");
            if (partes.length < 2) throw new PixApiException("Resposta HTTP inválida: " + status, 0, "");
            int codigo = Integer.parseInt(partes[1]);
            int tamanho = -1;
            boolean chunked = false;
            String l;
            while (!(l = linha(in)).isEmpty()) {
                String low = l.toLowerCase();
                if (low.startsWith("content-length:")) tamanho = Integer.parseInt(l.substring(15).trim());
                else if (low.startsWith("transfer-encoding:") && low.contains("chunked")) chunked = true;
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (chunked) {
                while (true) {
                    String tam = linha(in);
                    int n = Integer.parseInt(tam.split(";")[0].trim(), 16);
                    if (n == 0) break;
                    for (int i = 0; i < n; i++) { int c = in.read(); if (c < 0) break; b.write(c); }
                    linha(in);
                }
            } else if (tamanho >= 0) {
                for (int i = 0; i < tamanho; i++) { int c = in.read(); if (c < 0) break; b.write(c); }
            } else {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            }
            return new String[]{String.valueOf(codigo), new String(b.toByteArray(), StandardCharsets.UTF_8)};
        }
    }

    private static String linha(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
        }
        return sb.toString();
    }

    private static String ler(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** txid da cobranca imediata: 26 a 35 caracteres [a-zA-Z0-9]. Aqui: NS + data/hora + aleatorio = 32. */
    public static String novoTxid() {
        String base = "NS" + new java.text.SimpleDateFormat("yyMMddHHmmss").format(new java.util.Date());
        StringBuilder sb = new StringBuilder(base);
        java.security.SecureRandom r = new java.security.SecureRandom();
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        while (sb.length() < 32) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }
}
