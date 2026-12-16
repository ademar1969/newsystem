package servico;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * ============================================================================
 *  CONFIANCA NOS SERVIDORES DA SEFAZ (cadeia ICP-Brasil)
 * ============================================================================
 *  O Java nao traz as Autoridades Certificadoras da ICP-Brasil, usadas pelos servidores da SEFAZ
 *  (erro "PKIX path building failed"). O servidor e aceito se QUALQUER uma destas bases confiar nele:
 *
 *   1. cacerts padrao do Java;
 *   2. certificados que vao DENTRO do programa (src/main/resources/cadeia: AC Raiz v10 + AC SOLUTI SSL EV G4,
 *      a cadeia atual da SEFAZ-SP; e, desde a 1.36.1, as cadeias do Ambiente Nacional, que NAO sao ICP-Brasil:
 *      www.nfe.fazenda.gov.br (manifestacao) = YR2 / Root YR / ISRG Root X1 (Let's Encrypt) e
 *      www1.nfe.fazenda.gov.br (busca pela chave, DistribuicaoDFe) = AC SERPRO AR46 OV TLS CA 2025 / GlobalSign Root R46);
 *   3. truststore_sefaz.jks (senha changeit) na pasta atual, em PASTA_NFCE ou em %USERPROFILE%\.newsystem;
 *   4. arquivos .cer/.crt/.pem/.p7b (ou o ACcompactado.zip do ITI) na pasta "cadeia":
 *      PASTA_NFCE\cadeia, %USERPROFILE%\.newsystem\cadeia ou cadeia na pasta atual.
 *
 *  Se a SEFAZ trocar de Autoridade Certificadora: Ferramentas SEFAZ > "Instalar certificados da SEFAZ"
 *  captura a cadeia apresentada pelo servidor, completa ate a AC Raiz e grava na pasta cadeia.
 * ============================================================================
 */
public final class ConfiancaSefaz {

    private static final String[] EMBUTIDOS = {"/cadeia/ICP-Brasil_Raiz_v10.crt", "/cadeia/AC_SOLUTI_SSL_EV_G4.crt",
            // Ambiente Nacional (busca pela chave e manifestacao do destinatario)
            "/cadeia/YR2.crt", "/cadeia/Root_YR.crt", "/cadeia/ISRG_Root_X1.crt",
            "/cadeia/AC_SERPRO_AR46_OV_TLS_CA_2025.crt", "/cadeia/GlobalSign_Root_R46.crt"};

    /** Servidores do Ambiente Nacional usados pela busca pela chave (DistribuicaoDFe) e pela manifestacao. */
    public static final String[] URLS_AMBIENTE_NACIONAL = {
            "https://www1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx",
            "https://www.nfe.fazenda.gov.br/NFeRecepcaoEvento4/NFeRecepcaoEvento4.asmx"};

    private ConfiancaSefaz() { }

    /** Falha antes de qualquer byte chegar na SEFAZ (conexao segura recusada, sem internet...). Nada foi enviado. */
    public static class NaoEnviadoException extends Exception {
        public NaoEnviadoException(String m, Throwable c) { super(m, c); }
    }

    // =====================================================================
    // TRUST MANAGER
    // =====================================================================

    public static TrustManager[] gerentes() throws Exception {
        return new TrustManager[]{gerente()};
    }

    public static X509TrustManager gerente() throws Exception {
        final List<X509TrustManager> lista = new ArrayList<>();
        lista.add(deKeyStore(null));                                   // cacerts do Java
        List<X509Certificate> extras = new ArrayList<>(embutidos());
        extras.addAll(daPastaCadeia());
        if (!extras.isEmpty()) {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int n = 0;
            for (X509Certificate c : extras) ks.setCertificateEntry("c" + (n++), c);
            lista.add(deKeyStore(ks));
        }
        for (File jks : truststores()) {
            try (InputStream in = new FileInputStream(jks)) {
                KeyStore ts = KeyStore.getInstance(KeyStore.getDefaultType());
                ts.load(in, CertificadoA1Service.SENHA_TRUSTSTORE.toCharArray());
                lista.add(deKeyStore(ts));
            } catch (Exception e) {
                System.err.println("[SEFAZ] truststore ignorado " + jks + ": " + e.getMessage());
            }
        }
        return new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String t) throws CertificateException {
                lista.get(0).checkClientTrusted(c, t);
            }

            @Override public void checkServerTrusted(X509Certificate[] c, String t) throws CertificateException {
                CertificateException ultimo = null;
                for (X509TrustManager tm : lista) {
                    try {
                        tm.checkServerTrusted(c, t);
                        return;
                    } catch (CertificateException e) {
                        ultimo = e;
                    }
                }
                throw new CertificateException("O certificado do servidor da SEFAZ não é confiável para o Java (emitido por "
                        + (c.length > 0 ? cn(c[0].getIssuerX500Principal().getName()) : "?") + "). Use Ferramentas SEFAZ > "
                        + "\"Instalar certificados da SEFAZ\" ou coloque os certificados da ICP-Brasil (.crt/.cer ou o "
                        + "ACcompactado.zip do ITI) na pasta " + pastaGravacao().getAbsolutePath(), ultimo);
            }

            @Override public X509Certificate[] getAcceptedIssuers() {
                List<X509Certificate> todos = new ArrayList<>();
                for (X509TrustManager tm : lista) for (X509Certificate x : tm.getAcceptedIssuers()) todos.add(x);
                return todos.toArray(new X509Certificate[0]);
            }
        };
    }

    private static X509TrustManager deKeyStore(KeyStore ks) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) if (tm instanceof X509TrustManager) return (X509TrustManager) tm;
        throw new IllegalStateException("TrustManager X509 indisponível");
    }

    // =====================================================================
    // ONDE PROCURAR
    // =====================================================================

    private static File pastaNfce() {
        String p = fiscal.ConfigFiscal.PASTA_NFCE;
        return p == null || p.trim().isEmpty() ? null : new File(p.trim());
    }

    private static File pastaUsuario() {
        return new File(System.getProperty("user.home", "."), ".newsystem");
    }

    /** Pastas "cadeia" procuradas (a primeira e onde o sistema grava). */
    public static List<File> pastasCadeia() {
        List<File> l = new ArrayList<>();
        File nfce = pastaNfce();
        if (nfce != null) adicionar(l, new File(nfce, "cadeia"));
        adicionar(l, new File(pastaUsuario(), "cadeia"));
        adicionar(l, new File(System.getProperty("user.dir", "."), "cadeia"));
        return l;
    }

    public static File pastaGravacao() {
        return pastasCadeia().get(0);
    }

    private static List<File> truststores() {
        List<File> l = new ArrayList<>();
        File nfce = pastaNfce();
        for (File d : new File[]{new File(System.getProperty("user.dir", ".")), nfce, pastaUsuario()}) {
            if (d == null) continue;
            File f = new File(d, CertificadoA1Service.ARQUIVO_TRUSTSTORE);
            if (f.isFile()) adicionar(l, f);
        }
        return l;
    }

    private static void adicionar(List<File> l, File f) {
        File a = f.getAbsoluteFile();
        for (File x : l) if (x.getAbsolutePath().equalsIgnoreCase(a.getAbsolutePath())) return;
        l.add(a);
    }

    public static List<X509Certificate> embutidos() {
        List<X509Certificate> l = new ArrayList<>();
        for (String r : EMBUTIDOS) {
            try (InputStream in = ConfiancaSefaz.class.getResourceAsStream(r)) {
                if (in != null) ler(in, l);
            } catch (Exception e) {
                System.err.println("[SEFAZ] certificado embutido " + r + ": " + e.getMessage());
            }
        }
        return l;
    }

    /** .cer/.crt/.pem/.der/.p7b das pastas cadeia, inclusive de dentro de .zip (ACcompactado.zip do ITI). */
    public static List<X509Certificate> daPastaCadeia() {
        List<X509Certificate> todos = new ArrayList<>();
        for (File pasta : pastasCadeia()) {
            File[] arqs = pasta.listFiles();
            if (arqs == null) continue;
            for (File a : arqs) {
                String n = a.getName().toLowerCase();
                try {
                    if (n.endsWith(".zip")) {
                        try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new FileInputStream(a))) {
                            for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) {
                                if (!e.isDirectory() && e.getName().toLowerCase().matches(".*\\.(cer|crt|pem|der|p7b|p7c)$")) {
                                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                                    byte[] buf = new byte[8192];
                                    for (int r; (r = z.read(buf)) > 0; ) b.write(buf, 0, r);
                                    ler(new ByteArrayInputStream(b.toByteArray()), todos);
                                }
                            }
                        }
                    } else if (n.matches(".*\\.(cer|crt|pem|der|p7b|p7c)$")) {
                        try (InputStream in = new FileInputStream(a)) {
                            ler(in, todos);
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[SEFAZ] certificado ignorado " + a + ": " + e.getMessage());
                }
            }
        }
        return todos;
    }

    private static void ler(InputStream in, List<X509Certificate> destino) {
        try {
            for (java.security.cert.Certificate c : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                if (c instanceof X509Certificate) destino.add((X509Certificate) c);
            }
        } catch (Exception ignorado) { }
    }

    // =====================================================================
    // CAPTURA DA CADEIA (Ferramentas SEFAZ > Instalar certificados da SEFAZ)
    // =====================================================================

    public static final class Captura {
        public String host = "";
        public final List<X509Certificate> cadeia = new ArrayList<>();   // [0] servidor ... [n] raiz
        public final List<String> avisos = new ArrayList<>();
        /** O servidor ja e confiavel com o que o sistema tem hoje. */
        public boolean jaConfiavel;

        public X509Certificate topo() { return cadeia.isEmpty() ? null : cadeia.get(cadeia.size() - 1); }

        public boolean raizIcpBrasil() {
            X509Certificate t = topo();
            if (t == null) return false;
            return t.getSubjectX500Principal().getName().contains("O=ICP-Brasil")
                    || t.getIssuerX500Principal().getName().contains("O=ICP-Brasil");
        }

        /** As ACs (sem o certificado do proprio servidor, que muda todo ano). */
        public List<X509Certificate> paraGravar() {
            return cadeia.size() <= 1 ? new ArrayList<>(cadeia) : new ArrayList<>(cadeia.subList(1, cadeia.size()));
        }
    }

    /**
     * Conecta no servidor, guarda os certificados apresentados e completa a cadeia ate a AC Raiz
     * pelo endereco "Authority Information Access" (o mesmo caminho dos navegadores).
     * @param km chaves do certificado A1 (a SEFAZ exige TLS mutuo); pode ser null
     */
    public static Captura capturar(String url, KeyManager[] km) throws Exception {
        URI u = new URI(url);
        Captura r = new Captura();
        r.host = u.getHost();
        int porta = u.getPort() > 0 ? u.getPort() : 443;
        final List<X509Certificate> apresentados = new ArrayList<>();
        TrustManager captura = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String t) { }
            @Override public void checkServerTrusted(X509Certificate[] c, String t) {
                apresentados.clear();
                for (X509Certificate x : c) apresentados.add(x);
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(km, new TrustManager[]{captura}, null);
        try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket()) {
            s.connect(new java.net.InetSocketAddress(r.host, porta), 15000);
            s.setSoTimeout(15000);
            s.startHandshake();
        } catch (Exception e) {
            if (apresentados.isEmpty()) throw new Exception("Não foi possível conectar em " + r.host + ":" + porta + " - " + e.getMessage(), e);
        }
        if (apresentados.isEmpty()) throw new Exception("O servidor " + r.host + " não apresentou certificado.");
        r.cadeia.addAll(apresentados);
        try {
            gerente().checkServerTrusted(apresentados.toArray(new X509Certificate[0]), "RSA");
            r.jaConfiavel = true;
        } catch (Exception naoConfia) {
            r.jaConfiavel = false;
        }
        for (int i = 0; i < 6; i++) {
            X509Certificate ultimo = r.topo();
            if (autoAssinado(ultimo)) break;
            X509Certificate emissor = baixarEmissor(ultimo, r);
            if (emissor == null) break;
            r.cadeia.add(emissor);
        }
        for (int i = 0; i + 1 < r.cadeia.size(); i++) {
            try {
                r.cadeia.get(i).verify(r.cadeia.get(i + 1).getPublicKey());
            } catch (Exception e) {
                throw new Exception("Cadeia inconsistente: " + cn(r.cadeia.get(i)) + " não foi assinado por " + cn(r.cadeia.get(i + 1)));
            }
        }
        if (!autoAssinado(r.topo())) r.avisos.add("Não foi possível chegar até a AC Raiz; será gravado até " + cn(r.topo()) + ".");
        return r;
    }

    /** Grava os certificados (PEM) na pasta cadeia. */
    public static List<File> gravar(List<X509Certificate> certs) throws Exception {
        File pasta = pastaGravacao();
        if (!pasta.isDirectory() && !pasta.mkdirs()) throw new Exception("Não foi possível criar a pasta " + pasta.getAbsolutePath());
        List<File> gravados = new ArrayList<>();
        for (X509Certificate c : certs) {
            String nome = cn(c).replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_|_$", "");
            if (nome.isEmpty()) nome = "certificado";
            File f = new File(pasta, nome + "_" + sha256(c).substring(0, 8).toLowerCase() + ".crt");
            String pem = "-----BEGIN CERTIFICATE-----\r\n"
                    + Base64.getMimeEncoder(64, "\r\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(c.getEncoded())
                    + "\r\n-----END CERTIFICATE-----\r\n";
            java.nio.file.Files.write(f.toPath(), pem.getBytes(StandardCharsets.US_ASCII));
            gravados.add(f);
        }
        return gravados;
    }

    private static boolean autoAssinado(X509Certificate c) {
        if (!c.getSubjectX500Principal().equals(c.getIssuerX500Principal())) return false;
        try {
            c.verify(c.getPublicKey());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static X509Certificate baixarEmissor(X509Certificate c, Captura r) {
        for (String url : urlsEmissor(c)) {
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                if (con instanceof HttpsURLConnection) continue;   // AIA da ICP-Brasil e http
                con.setConnectTimeout(15000);
                con.setReadTimeout(20000);
                con.setInstanceFollowRedirects(true);
                try (InputStream in = con.getInputStream()) {
                    for (java.security.cert.Certificate x : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                        X509Certificate cand = (X509Certificate) x;
                        if (cand.getSubjectX500Principal().equals(c.getIssuerX500Principal())) {
                            c.verify(cand.getPublicKey());
                            return cand;
                        }
                    }
                }
            } catch (Exception e) {
                r.avisos.add("Falha ao baixar " + url + ": " + e.getMessage());
            }
        }
        return null;
    }

    /** Enderecos "caIssuers" da extensao Authority Information Access (1.3.6.1.5.5.7.1.1). */
    static List<String> urlsEmissor(X509Certificate c) {
        List<String> l = new ArrayList<>();
        byte[] ext = c.getExtensionValue("1.3.6.1.5.5.7.1.1");
        if (ext == null) return l;
        try {
            int[] p = {0};
            byte[] seq = conteudo(ext, p, 0x04);
            p[0] = 0;
            byte[] lista = conteudo(seq, p, 0x30);
            int[] q = {0};
            while (q[0] < lista.length) {
                byte[] ad = conteudo(lista, q, 0x30);
                int[] r = {0};
                byte[] oid = conteudo(ad, r, 0x06);
                byte[] nome = conteudo(ad, r, -1);
                boolean caIssuers = oid.length == 8 && (oid[7] & 0xff) == 2;   // 1.3.6.1.5.5.7.48.2
                String s = new String(nome, StandardCharsets.US_ASCII);
                if (caIssuers && s.startsWith("http") && !l.contains(s)) l.add(s);
            }
        } catch (Exception e) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+?\\.(crt|cer|p7b|p7c|der)")
                    .matcher(new String(ext, StandardCharsets.ISO_8859_1));
            while (m.find()) if (!l.contains(m.group())) l.add(m.group());
        }
        return l;
    }

    private static byte[] conteudo(byte[] b, int[] p, int tagEsperada) {
        int tag = b[p[0]++] & 0xff;
        if (tagEsperada >= 0 && tag != tagEsperada) throw new IllegalArgumentException("tag " + tag);
        int len = b[p[0]++] & 0xff;
        if (len > 0x80) {
            int n = len - 0x80;
            len = 0;
            for (int i = 0; i < n; i++) len = (len << 8) | (b[p[0]++] & 0xff);
        }
        byte[] r = java.util.Arrays.copyOfRange(b, p[0], p[0] + len);
        p[0] += len;
        return r;
    }

    public static String cn(X509Certificate c) {
        return cn(c.getSubjectX500Principal().getName());
    }

    static String cn(String dn) {
        for (String p : dn.split(",(?=[A-Z]+=)")) if (p.trim().startsWith("CN=")) return p.trim().substring(3);
        return dn;
    }

    public static String sha256(X509Certificate c) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** true se a falha (ou uma causa) e de certificado nao confiavel / handshake. */
    public static boolean ehErroDeCadeia(Throwable t) {
        for (Throwable x = t; x != null; x = x.getCause() == x ? null : x.getCause()) {
            String m = String.valueOf(x.getMessage());
            if (x instanceof javax.net.ssl.SSLHandshakeException || x instanceof CertificateException
                    || m.contains("PKIX") || m.contains("não é confiável")) return true;
        }
        return false;
    }
}
