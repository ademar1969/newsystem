package nfse;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Cliente REST da Sefin Nacional (NFS-e padrao nacional), com o certificado A1 (mTLS).
 *  POST /nfse                 {"dpsXmlGZipB64": ...}                -> NFS-e autorizada
 *  GET  /nfse/{chave}                                               -> XML da NFS-e
 *  GET  /dps/{idDps}                                                -> chave da NFS-e gerada pela DPS
 *  POST /nfse/{chave}/eventos {"pedidoRegistroEventoXmlGZipB64": ...}-> evento (cancelamento)
 *  ADN  /danfse/{chave}                                             -> PDF do DANFSe
 */
public class SefinNacional {

    private final ConfigNfse cf;
    private final SSLContext ssl;
    private static final int TEMPO = 60000;

    public SefinNacional(ConfigNfse cf, SSLContext ssl) {
        this.cf = cf;
        this.ssl = ssl;
    }

    /** Retorno de uma chamada. */
    public static class Resposta {
        public int http;
        public boolean ok;
        public String chave = "";
        public String xml = "";
        public String numero = "";
        public String codVerificacao = "";
        public String dhProc = "";
        public final List<String> erros = new ArrayList<>();
        public String bruto = "";

        /** Erro do servidor / rede: vale tentar de novo (ou consultar a DPS). */
        public boolean temporario() { return http >= 500 || http == 0 || http == 429; }

        public String mensagem() {
            if (ok) return "Autorizada";
            if (erros.isEmpty()) return "HTTP " + http + (bruto.isEmpty() ? "" : ": " + corta(bruto, 400));
            return String.join("\n", erros);
        }
    }

    public Resposta emitir(String xmlAssinado) throws Exception {
        String corpo = "{\"dpsXmlGZipB64\":\"" + gzipB64(xmlAssinado) + "\"}";
        return interpretar(chamar("POST", cf.urlSefin() + "/nfse", corpo));
    }

    public Resposta consultarNfse(String chave) throws Exception {
        return interpretar(chamar("GET", cf.urlSefin() + "/nfse/" + chave, null));
    }

    /** Chave da NFS-e gerada por uma DPS (para quando o envio caiu sem resposta). */
    public Resposta consultarDps(String idDps) throws Exception {
        Resposta r = interpretar(chamar("GET", cf.urlSefin() + "/dps/" + idDps, null));
        if (r.http == 200 && !r.chave.isEmpty()) r.ok = true;
        return r;
    }

    public Resposta cancelar(String chave, String xmlEventoAssinado) throws Exception {
        String corpo = "{\"pedidoRegistroEventoXmlGZipB64\":\"" + gzipB64(xmlEventoAssinado) + "\"}";
        Resposta r = interpretar(chamar("POST", cf.urlSefin() + "/nfse/" + chave + "/eventos", corpo));
        if (r.http >= 200 && r.http < 300 && r.erros.isEmpty()) r.ok = true;
        return r;
    }

    /** PDF oficial do DANFSe (ADN). null se o servico nao respondeu com um PDF. */
    public byte[] danfse(String chave) {
        try {
            Http h = chamar("GET", cf.urlAdn() + "/danfse/" + chave, null);
            if (h.codigo == 200 && h.corpo.length > 4 && h.corpo[0] == '%' && h.corpo[1] == 'P') return h.corpo;
        } catch (Exception ignorar) { }
        return null;
    }

    /** Diferenca (ms) entre o relogio da Sefin e o deste computador; calculada uma vez por execucao. */
    private static volatile Long diferencaRelogio;

    /**
     * Hora certa para a dhEmi / dhEvento: a do servidor da Sefin (cabecalho Date) menos 1 minuto. Evita a rejeicao
     * E0008 (data de emissao posterior ao processamento) quando o relogio ou o fuso do Windows estao adiantados.
     */
    public java.util.Date horaEmissao() {
        Long dif = diferencaRelogio;
        if (dif == null) {
            dif = 0L;
            try {
                HttpsURLConnection con = (HttpsURLConnection) new URL(cf.urlSefin() + "/nfse").openConnection();
                con.setSSLSocketFactory(ssl.getSocketFactory());
                con.setConnectTimeout(15000);
                con.setReadTimeout(15000);
                con.setRequestMethod("GET");
                long antes = System.currentTimeMillis();
                con.getResponseCode();
                long depois = System.currentTimeMillis();
                long srv = con.getHeaderFieldDate("Date", 0);
                con.disconnect();
                if (srv > 0) {
                    dif = srv - (antes + depois) / 2;
                    if (Math.abs(dif) < 5000) dif = 0L;      // relogio certo
                    diferencaRelogio = dif;
                }
            } catch (Exception semResposta) { /* usa o relogio do computador */ }
        }
        return new java.util.Date(System.currentTimeMillis() + dif - 90000);
    }

    // ------------------------------------------------------------------ HTTP

    static class Http {
        int codigo;
        byte[] corpo = new byte[0];
    }

    private Http chamar(String metodo, String url, String json) throws Exception {
        HttpsURLConnection con = (HttpsURLConnection) new URL(url).openConnection();
        con.setSSLSocketFactory(ssl.getSocketFactory());
        con.setConnectTimeout(TEMPO);
        con.setReadTimeout(TEMPO);
        con.setRequestMethod(metodo);
        con.setRequestProperty("Accept", "application/json, application/pdf, */*");
        if (json != null) {
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream o = con.getOutputStream()) {
                o.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
        Http h = new Http();
        h.codigo = con.getResponseCode();
        InputStream in = h.codigo >= 400 ? con.getErrorStream() : con.getInputStream();
        if (in != null) {
            try (InputStream i = in) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
                h.corpo = b.toByteArray();
            }
        }
        con.disconnect();
        return h;
    }

    @SuppressWarnings("unchecked")
    static Resposta interpretar(Http h) {
        Resposta r = new Resposta();
        r.http = h.codigo;
        r.bruto = new String(h.corpo, StandardCharsets.UTF_8).trim();
        Map<String, Object> m = null;
        try {
            if (r.bruto.startsWith("{")) m = JsonMin.objeto(r.bruto);
        } catch (Exception ignorar) { }
        if (m == null) return r;
        for (String k : new String[]{"erros", "erro", "Erros", "Erro"}) {
            Object o = m.get(k);
            List<Object> lista = new ArrayList<>();
            if (o instanceof List) lista.addAll((List<Object>) o);
            else if (o instanceof Map) lista.add(o);
            for (Object e : lista) {
                if (!(e instanceof Map)) continue;
                Map<String, Object> em = (Map<String, Object>) e;
                String cod = primeiro(em, "Codigo", "codigo", "code");
                String desc = primeiro(em, "Descricao", "descricao", "message", "mensagem");
                String comp = primeiro(em, "Complemento", "complemento");
                r.erros.add((cod.isEmpty() ? "" : cod + " - ") + desc + (comp.isEmpty() ? "" : " (" + comp + ")"));
            }
        }
        r.chave = primeiro(m, "chaveAcesso", "ChaveAcesso", "chNFSe");
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (e.getKey().endsWith("XmlGZipB64") && e.getValue() instanceof String) {
                try {
                    r.xml = gunzipB64((String) e.getValue());
                } catch (Exception ignorar) { }
            }
        }
        if (!r.xml.isEmpty()) {
            r.numero = valorTag(r.xml, "nNFSe");
            r.codVerificacao = valorTag(r.xml, "cVerif");
            r.dhProc = valorTag(r.xml, "dhProc");
            if (r.chave.isEmpty()) {
                String id = atributo(r.xml, "infNFSe", "Id");
                if (id.startsWith("NFS")) r.chave = id.substring(3);
            }
        }
        r.ok = r.http >= 200 && r.http < 300 && r.erros.isEmpty() && !r.chave.isEmpty();
        return r;
    }

    // ------------------------------------------------------------------ utilitarios

    /** A Sefin exige a declaracao UTF-8 no inicio do XML (rejeicao E1229). */
    static String comDeclaracao(String xml) {
        String t = xml.startsWith("\uFEFF") ? xml.substring(1) : xml;
        return t.trim().startsWith("<?xml") ? t.trim() : "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + t.trim();
    }

    static String gzipB64(String xml) throws Exception {
        xml = comDeclaracao(xml);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(b)) {
            g.write(xml.getBytes(StandardCharsets.UTF_8));
        }
        return Base64.getEncoder().encodeToString(b.toByteArray());
    }

    static String gunzipB64(String b64) throws Exception {
        byte[] z = Base64.getDecoder().decode(b64.replaceAll("\\s", ""));
        try (GZIPInputStream g = new GZIPInputStream(new ByteArrayInputStream(z))) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = g.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static String valorTag(String xml, String tag) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(?:\\w+:)?" + tag + ">([^<]*)</").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    static String atributo(String xml, String tag, String attr) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(?:\\w+:)?" + tag + "\\b[^>]*\\b" + attr + "=\"([^\"]*)\"").matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static String primeiro(Map<String, Object> m, String... chaves) {
        for (String k : chaves) {
            String v = JsonMin.texto(m, k);
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    private static String corta(String s, int n) {
        return s.length() > n ? s.substring(0, n) + "..." : s;
    }
}
