package servico;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Enumeration;

public class CertificadoA1Service {

    /**
     * Truststore opcional com a cadeia ICP-Brasil (usada pelos servidores da SEFAZ).
     * Se o arquivo existir na pasta do sistema, ele é usado; senão, usa o cacerts padrão do Java.
     */
    public static final String ARQUIVO_TRUSTSTORE = "truststore_sefaz.jks";
    public static final String SENHA_TRUSTSTORE = "changeit";

    private KeyStore keyStore;
    private String alias;
    private X509Certificate certificado;
    private PrivateKey chavePrivada;
    private char[] senha;

    public void carregarCertificadoA1(String caminho, String senhaTexto) throws Exception {
        char[] senhaChars = senhaTexto.toCharArray();

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(caminho)) {
            ks.load(in, senhaChars); // lança exceção se a senha estiver errada
        }

        String aliasEncontrado = null;
        Enumeration<String> aliases = ks.aliases();
        while (aliases.hasMoreElements()) {
            String a = aliases.nextElement();
            if (ks.isKeyEntry(a)) { aliasEncontrado = a; break; }
        }
        if (aliasEncontrado == null) {
            throw new Exception("Nenhuma chave privada encontrada no arquivo .pfx.");
        }

        X509Certificate cert = (X509Certificate) ks.getCertificate(aliasEncontrado);
        if (new Date().after(cert.getNotAfter())) {
            throw new Exception("Certificado vencido em " + cert.getNotAfter());
        }

        this.keyStore = ks;
        this.alias = aliasEncontrado;
        this.certificado = cert;
        this.chavePrivada = (PrivateKey) ks.getKey(aliasEncontrado, senhaChars);
        this.senha = senhaChars;
    }

    public String getNomeTitular() {
        if (certificado == null) return "";
        String dn = certificado.getSubjectX500Principal().getName();
        for (String parte : dn.split(",")) {
            parte = parte.trim();
            if (parte.startsWith("CN=")) return parte.substring(3);
        }
        return dn;
    }

    /** No e-CNPJ ICP-Brasil o CN costuma ser "RAZAO SOCIAL:12345678000199". */
    public String getCnpjTitular() {
        String cn = getNomeTitular();
        int p = cn.lastIndexOf(':');
        if (p >= 0) {
            String digitos = cn.substring(p + 1).replaceAll("\\D", "");
            if (digitos.length() == 14) return digitos;
        }
        return "";
    }

    /** SSLContext com o certificado A1 como credencial de cliente (TLS mútuo exigido pela SEFAZ). */
    public SSLContext criarSSLContext() throws Exception {
        if (!isCarregado()) throw new IllegalStateException("Certificado A1 não carregado.");

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, senha);

        // cacerts do Java + cadeia ICP-Brasil embutida + truststore_sefaz.jks + pasta cadeia (ver ConfiancaSefaz)
        TrustManager[] trustManagers = ConfiancaSefaz.gerentes();

        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(kmf.getKeyManagers(), trustManagers, null);
        return ctx;
    }

    /** Chaves do A1 (TLS mutuo), para a captura da cadeia da SEFAZ. */
    public javax.net.ssl.KeyManager[] gerentesChave() throws Exception {
        if (!isCarregado()) return null;
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, senha);
        return kmf.getKeyManagers();
    }

    public boolean isCarregado() { return certificado != null; }
    public KeyStore getKeyStore() { return keyStore; }
    public String getAlias() { return alias; }
    public X509Certificate getCertificado() { return certificado; }
    public PrivateKey getChavePrivada() { return chavePrivada; }
    public char[] getSenha() { return senha; }
}
