package email;

import javax.activation.DataHandler;
import javax.activation.FileDataSource;
import javax.mail.Authenticator;
import javax.mail.Message;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.internet.MimeUtility;
import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/** Envio SMTP com anexos, usando a configuracao do modulo de e-mail. */
public final class ServicoEmail {

    /** Limite usual dos provedores (Gmail/Outlook ~25 MB, com folga para a codificacao). */
    public static final long LIMITE_ANEXOS = 18L * 1024 * 1024;

    private ServicoEmail() { }

    /** Separa enderecos digitados com ; , ou espaco. */
    public static List<String> enderecos(String texto) {
        List<String> l = new ArrayList<>();
        if (texto == null) return l;
        for (String p : texto.split("[;,\\s]+")) if (!p.trim().isEmpty()) l.add(p.trim());
        return l;
    }

    public static boolean emailValido(String e) {
        return e != null && e.trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    }

    public static void enviar(ConfigEmail cfg, String para, String copia, String assunto, String corpo, List<File> anexos)
            throws Exception {
        if (!cfg.configurado()) {
            throw new Exception("O e-mail do sistema ainda não foi configurado.\nMenu Cadastros > Configuração de E-mail.");
        }
        List<String> destinos = enderecos(para);
        if (destinos.isEmpty()) throw new Exception("Informe o e-mail do destinatário.");
        for (String d : destinos) if (!emailValido(d)) throw new Exception("E-mail inválido: " + d);
        for (String d : enderecos(copia)) if (!emailValido(d)) throw new Exception("E-mail inválido na cópia: " + d);
        long total = 0;
        for (File f : anexos) {
            if (!f.isFile()) throw new Exception("Anexo não encontrado: " + f.getAbsolutePath());
            total += f.length();
        }
        if (total > LIMITE_ANEXOS) {
            throw new Exception("Os anexos somam " + (total / 1024 / 1024) + " MB: passa do limite dos provedores de e-mail (cerca de 18 MB).");
        }

        Properties p = new Properties();
        p.put("mail.smtp.host", cfg.servidor.trim());
        p.put("mail.smtp.port", String.valueOf(cfg.porta));
        p.put("mail.smtp.auth", "true");
        p.put("mail.smtp.connectiontimeout", "20000");
        p.put("mail.smtp.timeout", "60000");
        p.put("mail.smtp.writetimeout", "60000");
        // Porta e seguranca precisam combinar: 465 = SSL, 587 = STARTTLS (combinacao trocada nao conecta)
        String seguranca = cfg.seguranca;
        if (cfg.porta == 587 && "SSL".equals(seguranca)) seguranca = "STARTTLS";
        if (cfg.porta == 465 && "STARTTLS".equals(seguranca)) seguranca = "SSL";
        String protocolos = protocolosTls();
        javax.net.ssl.SSLSocketFactory fabrica = fabricaSsl();
        if (fabrica != null) p.put("mail.smtp.ssl.socketFactory", fabrica);
        if ("SSL".equals(seguranca)) {
            p.put("mail.smtp.ssl.enable", "true");
            p.put("mail.smtp.ssl.checkserveridentity", "true");
            if (protocolos != null) p.put("mail.smtp.ssl.protocols", protocolos);
        } else if ("STARTTLS".equals(seguranca)) {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
            if (protocolos != null) p.put("mail.smtp.ssl.protocols", protocolos);
        }
        final String usuario = cfg.usuario.trim(), senha = senhaLimpa(cfg.senha);
        Session s = Session.getInstance(p, new Authenticator() {
            @Override protected PasswordAuthentication getPasswordAuthentication() { return new PasswordAuthentication(usuario, senha); }
        });

        MimeMessage m = new MimeMessage(s);
        m.setFrom(new InternetAddress(cfg.remetente(), cfg.nomeRemetente.trim().isEmpty() ? null : cfg.nomeRemetente.trim(), "UTF-8"));
        for (String d : destinos) m.addRecipient(Message.RecipientType.TO, new InternetAddress(d));
        for (String d : enderecos(copia)) m.addRecipient(Message.RecipientType.CC, new InternetAddress(d));
        for (String d : enderecos(cfg.copiaOculta)) if (emailValido(d)) m.addRecipient(Message.RecipientType.BCC, new InternetAddress(d));
        if (emailValido(cfg.responderPara)) m.setReplyTo(new InternetAddress[]{new InternetAddress(cfg.responderPara.trim())});
        m.setSubject(assunto == null ? "" : assunto, "UTF-8");
        m.setSentDate(new Date());

        MimeMultipart mp = new MimeMultipart();
        MimeBodyPart texto = new MimeBodyPart();
        String corpoFinal = (corpo == null ? "" : corpo)
                + (cfg.assinatura.trim().isEmpty() ? "" : "\n\n" + cfg.assinatura.trim());
        texto.setText(corpoFinal, "UTF-8");
        mp.addBodyPart(texto);
        for (File f : anexos) {
            MimeBodyPart a = new MimeBodyPart();
            a.setDataHandler(new DataHandler(new FileDataSource(f)));
            a.setFileName(MimeUtility.encodeText(f.getName(), "UTF-8", null));
            mp.addBodyPart(a);
        }
        m.setContent(mp);
        Transport.send(m);
    }

    /**
     * Senha como vai para o servidor: sem espacos/quebras nas pontas e, se for senha de app
     * (16 letras que o Google/Yahoo mostram em grupos "abcd efgh ijkl mnop"), sem os espacos do meio.
     */
    static String senhaLimpa(String s) {
        if (s == null) return "";
        String t = s.trim();
        String semEspaco = t.replaceAll("\\s+", "");
        return semEspaco.matches("[A-Za-z]{16}") ? semEspaco : t;
    }

    /**
     * TLS 1.2/1.3 que ESTE Java suporta. Java 8 antigo (antes do 8u261) nao tem TLSv1.3: pedir um protocolo
     * que o Java nao conhece faz o javax.mail falhar com "Could not connect to SMTP host" antes de conectar.
     */
    static String protocolosTls() {
        try {
            java.util.List<String> sup = java.util.Arrays.asList(
                    javax.net.ssl.SSLContext.getDefault().getSupportedSSLParameters().getProtocols());
            StringBuilder b = new StringBuilder();
            for (String pr : new String[]{"TLSv1.3", "TLSv1.2"}) if (sup.contains(pr)) b.append(b.length() == 0 ? "" : " ").append(pr);
            return b.length() == 0 ? null : b.toString();
        } catch (Exception e) {
            return null;   // deixa o padrao do Java
        }
    }

    private static javax.net.ssl.SSLSocketFactory fabricaCache;

    /**
     * Conexao segura que confia nos certificados do Java (cacerts) E nos do Windows.
     * Resolve o erro "PKIX path building failed": Java com cacerts antigo (sem a raiz atual do Google)
     * ou antivirus que inspeciona e-mail (ele instala o certificado dele so no Windows, nao no Java).
     */
    static synchronized javax.net.ssl.SSLSocketFactory fabricaSsl() {
        if (fabricaCache != null) return fabricaCache;
        try {
            final List<javax.net.ssl.X509TrustManager> lista = new ArrayList<>();
            adicionar(lista, null);                                     // cacerts do Java
            for (String tipo : new String[]{"Windows-ROOT", "Windows-CA"}) {
                try {
                    java.security.KeyStore ks = java.security.KeyStore.getInstance(tipo);
                    ks.load(null, null);
                    adicionar(lista, ks);
                } catch (Exception semWindows) { /* Linux/Mac ou Java sem o provedor do Windows */ }
            }
            javax.net.ssl.X509TrustManager tm = new javax.net.ssl.X509TrustManager() {
                @Override public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a)
                        throws java.security.cert.CertificateException {
                    lista.get(0).checkClientTrusted(c, a);
                }
                @Override public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a)
                        throws java.security.cert.CertificateException {
                    java.security.cert.CertificateException ultimo = null;
                    for (javax.net.ssl.X509TrustManager t : lista) {
                        try { t.checkServerTrusted(c, a); return; } catch (java.security.cert.CertificateException e) { ultimo = e; }
                    }
                    if (ultimo != null) throw ultimo;
                    throw new java.security.cert.CertificateException("Nenhum repositório de certificados disponível");
                }
                @Override public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                    List<java.security.cert.X509Certificate> todos = new ArrayList<>();
                    for (javax.net.ssl.X509TrustManager t : lista) todos.addAll(java.util.Arrays.asList(t.getAcceptedIssuers()));
                    return todos.toArray(new java.security.cert.X509Certificate[0]);
                }
            };
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, new javax.net.ssl.TrustManager[]{tm}, null);
            fabricaCache = ctx.getSocketFactory();
        } catch (Exception e) {
            System.err.println("[E-mail] Usando a confiança padrão do Java: " + e.getMessage());
            fabricaCache = null;
        }
        return fabricaCache;
    }

    private static void adicionar(List<javax.net.ssl.X509TrustManager> lista, java.security.KeyStore ks) throws Exception {
        javax.net.ssl.TrustManagerFactory f = javax.net.ssl.TrustManagerFactory.getInstance(
                javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        f.init(ks);
        for (javax.net.ssl.TrustManager t : f.getTrustManagers()) {
            if (t instanceof javax.net.ssl.X509TrustManager) { lista.add((javax.net.ssl.X509TrustManager) t); return; }
        }
    }

    /** Junta a mensagem do erro com as causas (o javax.mail esconde o motivo real na causa). */
    static String detalhe(Throwable e) {
        StringBuilder b = new StringBuilder();
        java.util.Set<Throwable> vistos = new java.util.HashSet<>();
        Throwable t = e;
        while (t != null && vistos.add(t)) {
            String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getClass().getSimpleName() + ": " + t.getMessage();
            if (b.indexOf(m) < 0) b.append(b.length() == 0 ? "" : "\n  causa: ").append(m);
            Throwable prox = t.getCause();
            if (prox == null && t instanceof javax.mail.MessagingException) prox = ((javax.mail.MessagingException) t).getNextException();
            t = prox;
        }
        return b.toString();
    }

    /** Mensagem amigavel para os erros mais comuns de SMTP. */
    public static String explicar(Throwable e) {
        String msg = detalhe(e);
        String low = msg.toLowerCase();
        if (low.contains("pkix") || low.contains("certificate") || low.contains("certpath")) {
            return "A conexão segura foi recusada pelo Java (certificado não reconhecido).\n"
                    + "Causas comuns: antivírus que inspeciona e-mail/SSL (Avast, Kaspersky, ESET...) ou Java muito antigo.\n"
                    + "  - No antivírus, desligue a \"verificação de e-mail\"/\"varredura SSL\" ou libere o NewSystem;\n"
                    + "  - ou atualize o Java do computador.\n\nDetalhe: " + msg;
        }
        if (low.contains("no appropriate protocol") || low.contains("unsupported protocol") || low.contains("tlsv1.3")
                || low.contains("handshake")) {
            return "Falha na conexão segura (TLS) com o servidor.\nO Java deste computador pode estar desatualizado: "
                    + "atualize o Java 8 ou use Java 11+.\n\nDetalhe: " + msg;
        }
        if (low.contains("5.7.139") || low.contains("smtpclientauthentication is disabled")) {
            return "A SENHA NÃO É O PROBLEMA: esta conta Microsoft 365 está com o envio por SMTP desligado pelo administrador "
                    + "da organização.\nO administrador precisa ligar o \"SMTP autenticado\", ou use outra conta (ex.: Gmail com senha de app)."
                    + "\n\nDetalhe: " + msg;
        }
        if (low.contains("badcredentials") || (low.contains("5.7.8") && low.contains("username and password"))) {
            return "O Gmail recusou o usuário/senha. Confira:\n"
                    + "  1) Usuário = o e-mail COMPLETO da conta onde a senha de app foi criada (ex.: nome@gmail.com);\n"
                    + "  2) Senha = a SENHA DE APP de 16 letras (myaccount.google.com/apppasswords), não a senha de entrar no Gmail;\n"
                    + "  3) A senha de app foi criada nessa MESMA conta (a verificação em duas etapas precisa estar ativada).\n"
                    + "Na dúvida, crie uma senha de app nova, cole de novo e salve antes de testar.\n\nDetalhe: " + msg;
        }
        if (low.contains("#auth005") || low.contains("too many bad auth")) {
            return "O provedor bloqueou temporariamente por várias tentativas com senha errada.\n"
                    + "Espere de 30 minutos a 1 hora, confira a senha de app e teste UMA vez.\n\nDetalhe: " + msg;
        }
        if (e instanceof javax.mail.AuthenticationFailedException || low.contains("535") || low.contains("authentication")) {
            return "O provedor recusou o usuário/senha.\n\nGmail e Outlook exigem uma SENHA DE APP (não a senha normal da conta):\n"
                    + "  Gmail: myaccount.google.com > Segurança > Verificação em duas etapas > Senhas de app.\n"
                    + "  Outlook: account.microsoft.com > Segurança > Senhas de app.\n\nDetalhe: " + msg;
        }
        if (low.contains("unknownhost") || low.contains("couldn't connect") || low.contains("could not connect")
                || low.contains("timed out") || low.contains("connection refused") || low.contains("connection reset")) {
            return "Não foi possível conectar ao servidor de e-mail.\n"
                    + "  - Gmail: porta 465 com SSL, ou porta 587 com STARTTLS (não misture);\n"
                    + "  - confira a internet; antivírus/firewall podem bloquear o Java nessas portas.\n\nDetalhe: " + msg;
        }
        return msg;
    }
}
