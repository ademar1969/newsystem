package visao;

// Imports para manipulação do arquivo XML de configuração
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import java.io.File;

// Imports para conexão com banco de dados MySQL
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

// Imports javax.mail para envio de e-mail (Spring Boot 2.7.18 / Java 1.8)
import java.util.Properties;
import javax.mail.Authenticator;
import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.Multipart;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.util.ByteArrayDataSource;
import javax.activation.DataHandler;

public class EnvioDocumentoApp {

    // Configurações do Servidor SMTP do Gmail configuradas para a sua conta
    private static final String SMTP_HOST = "smtp.gmail.com";
    private static final String SMTP_PORT = "587";
    private static final String EMAIL_REMETENTE = "matrizinovar@gmail.com";

    // ATENÇÃO: Substitua pelo código de 16 caracteres gerado no Painel de Segurança do Google (Senhas de App)
    private static final String SENHA_REMETENTE = "COLOQUE_SUA_SENHA_DE_APP_AQUI";

    public static void main(String[] args) {
        int idDocumento = 1;
        String emailDestinatario = "destinatario@email.com"; // Altere para o e-mail de destino desejado

        try {
            // 1. Carrega as configurações de conexão do MySQL a partir do arquivo configuracao.xml
            ConfigBanco config = carregarConfiguracaoXML("configuracao.xml");

            // 2. Busca o documento no banco MySQL
            Documento doc = buscarDocumentoNoBanco(idDocumento, config);

            if (doc != null) {
                // 3. Envia o e-mail de matrizinovar@gmail.com com o anexo
                enviarEmailComAnexo(emailDestinatario, doc);
                System.out.println("E-mail enviado com sucesso de matrizinovar@gmail.com!");
            } else {
                System.out.println("Documento não encontrado no banco de dados.");
            }

        } catch (Exception e) {
            System.err.println("Erro ao processar o envio de e-mail:");
            e.printStackTrace();
        }
    }

    /**
     * Lê o arquivo XML de configuração do banco de dados (configuracao.xml)
     */
    private static ConfigBanco carregarConfiguracaoXML(String caminhoArquivo) throws Exception {
        // configuracao.xml localizado por util.Conexao (o caminho informado e ignorado)
        return new ConfigBanco(util.Conexao.getUrl(), util.Conexao.getUsuario(), util.Conexao.getSenha());
    }

    /**
     * Consulta no banco MySQL e recupera o arquivo e seu nome
     */
    private static Documento buscarDocumentoNoBanco(int id, ConfigBanco config) throws SQLException {
        String sql = "SELECT nome_arquivo, conteudo FROM documentos WHERE id = ?";

        try (Connection conn = DriverManager.getConnection(config.getUrl(), config.getUsuario(), config.getSenha());
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String nome = rs.getString("nome_arquivo");
                    byte[] bytes = rs.getBytes("conteudo");
                    return new Documento(nome, bytes);
                }
            }
        }
        return null;
    }

    /**
     * Envia o e-mail através do servidor SMTP do Google
     */
    private static void enviarEmailComAnexo(String destinatario, Documento doc) throws MessagingException {
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", SMTP_HOST);
        props.put("mail.smtp.port", SMTP_PORT);

        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(EMAIL_REMETENTE, SENHA_REMETENTE);
            }
        });

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(EMAIL_REMETENTE));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(destinatario));
        message.setSubject("Documento Anexo: " + doc.getNome());

        // Corpo da mensagem
        MimeBodyPart textBodyPart = new MimeBodyPart();
        textBodyPart.setText("Olá,\n\nSegue em anexo o documento solicitado.");

        // Anexo a partir dos bytes lidos do MySQL
        MimeBodyPart attachmentBodyPart = new MimeBodyPart();
        ByteArrayDataSource dataSource = new ByteArrayDataSource(doc.getConteudo(), "application/octet-stream");
        attachmentBodyPart.setDataHandler(new DataHandler(dataSource));
        attachmentBodyPart.setFileName(doc.getNome());

        Multipart multipart = new MimeMultipart();
        multipart.addBodyPart(textBodyPart);
        multipart.addBodyPart(attachmentBodyPart);

        message.setContent(multipart);

        // Dispara o e-mail
        Transport.send(message);
    }

    // DTO da Configuração do Banco
    private static class ConfigBanco {
        private final String url;
        private final String usuario;
        private final String senha;

        public ConfigBanco(String url, String usuario, String senha) {
            this.url = url;
            this.usuario = usuario;
            this.senha = senha;
        }

        public String getUrl() { return url; }
        public String getUsuario() { return usuario; }
        public String getSenha() { return senha; }
    }

    // DTO do Documento
    private static class Documento {
        private final String nome;
        private final byte[] conteudo;

        public Documento(String nome, byte[] conteudo) {
            this.nome = nome;
            this.conteudo = conteudo;
        }

        public String getNome() { return nome; }
        public byte[] getConteudo() { return conteudo; }
    }
}