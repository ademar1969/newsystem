package servico;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** Envia envelopes SOAP 1.2 para a SEFAZ autenticando com o certificado A1. */
public class SefazHttp {

    private final SSLSocketFactory socketFactory;

    public SefazHttp(CertificadoA1Service cert) throws Exception {
        this.socketFactory = cert.criarSSLContext().getSocketFactory();
    }

    public String postSoap12(String url, String soapAction, String envelope) throws Exception {
        HttpsURLConnection con = (HttpsURLConnection) URI.create(url).toURL().openConnection();
        con.setSSLSocketFactory(socketFactory);
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setConnectTimeout(30_000);
        con.setReadTimeout(60_000);
        con.setRequestProperty("Content-Type",
                "application/soap+xml; charset=utf-8; action=\"" + soapAction + "\"");

        // conexao + handshake acontecem aqui: se falhar, NADA chegou na SEFAZ
        OutputStream os;
        try {
            os = con.getOutputStream();
        } catch (java.io.IOException e) {
            String host = URI.create(url).getHost();
            String msg = ConfiancaSefaz.ehErroDeCadeia(e)
                    ? "Conexão segura com a SEFAZ recusada: o Java não confia no certificado do servidor " + host + ". "
                      + "Use Ferramentas SEFAZ > \"Instalar certificados da SEFAZ\"."
                    : e instanceof java.net.UnknownHostException
                    ? "Sem internet ou DNS: não foi possível achar o servidor " + host + "."
                    : "Não foi possível conectar na SEFAZ (" + host + "): " + e.getMessage();
            throw new ConfiancaSefaz.NaoEnviadoException(msg, e);
        }
        try (OutputStream o = os) {
            o.write(envelope.getBytes(StandardCharsets.UTF_8));
        }

        int status = con.getResponseCode();
        InputStream in = status >= 400 ? con.getErrorStream() : con.getInputStream();
        String resposta = "";
        if (in != null) {
            try (InputStream is = in) {
                resposta = new String(XmlUtil.lerTudo(is), StandardCharsets.UTF_8);
            }
        }
        if (status >= 400) {
            String trecho = resposta.length() > 500 ? resposta.substring(0, 500) + "..." : resposta;
            throw new Exception("SEFAZ respondeu HTTP " + status + ": " + trecho);
        }
        return resposta;
    }
}
