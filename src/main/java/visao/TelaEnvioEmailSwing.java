package visao;

import com.formdev.flatlaf.FlatLightLaf;

import javax.activation.DataHandler;
import javax.mail.*;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.util.ByteArrayDataSource;
import javax.swing.*;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.awt.*;
import java.io.File;
import java.sql.*;
import java.util.Properties;

public class TelaEnvioEmailSwing extends JFrame {

    // Configurações Fixas do Gmail
    private static final String SMTP_HOST = "smtp.gmail.com";
    private static final String SMTP_PORT = "587";
    private static final String EMAIL_REMETENTE = "matrizinovar@gmail.com";

    // Componentes da Interface Gráfica
    private JPasswordField txtSenhaApp;
    private JTextField txtDestinatario;
    private JTextField txtAssunto;
    private JTextArea txtMensagem;
    private JTextField txtIdDocumento;
    private JButton btnEnviar;
    private JProgressBar progressBar;

    public TelaEnvioEmailSwing() {
        super("Envio de Documento por E-mail - NewSystem");
        initComponents();
    }

    private void initComponents() {
        // Configurações básicas da janela
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(550, 600);
        setLocationRelativeTo(null); // Centraliza a tela
        setResizable(false);

        // Painel Principal com Layout de Grade/Formulário
        JPanel panelMain = new JPanel(new GridBagLayout());
        panelMain.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- Remetente (Fixo) ---
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        panelMain.add(new JLabel("E-mail Remetente:"), gbc);

        JTextField txtRemetente = new JTextField(EMAIL_REMETENTE);
        txtRemetente.setEditable(false);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0;
        panelMain.add(txtRemetente, gbc);

        // --- Senha do App Google ---
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        panelMain.add(new JLabel("Senha de App (Google):"), gbc);

        txtSenhaApp = new JPasswordField();
        txtSenhaApp.setToolTipText("Digite a senha de 16 caracteres gerada na sua Conta Google");
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        panelMain.add(txtSenhaApp, gbc);

        // --- Destinatário ---
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0;
        panelMain.add(new JLabel("E-mail Destinatário:"), gbc);

        txtDestinatario = new JTextField();
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        panelMain.add(txtDestinatario, gbc);

        // --- ID do Documento no Banco MySQL ---
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0;
        panelMain.add(new JLabel("ID do Doc. no Banco:"), gbc);

        txtIdDocumento = new JTextField("1");
        gbc.gridx = 1; gbc.gridy = 3; gbc.weightx = 1.0;
        panelMain.add(txtIdDocumento, gbc);

        // --- Assunto do E-mail ---
        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0;
        panelMain.add(new JLabel("Assunto:"), gbc);

        txtAssunto = new JTextField("Documento em Anexo");
        gbc.gridx = 1; gbc.gridy = 4; gbc.weightx = 1.0;
        panelMain.add(txtAssunto, gbc);

        // --- Mensagem do E-mail ---
        gbc.gridx = 0; gbc.gridy = 5; gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.NORTH;
        panelMain.add(new JLabel("Mensagem:"), gbc);

        txtMensagem = new JTextArea(6, 20);
        txtMensagem.setLineWrap(true);
        txtMensagem.setWrapStyleWord(true);
        txtMensagem.setText("Olá,\n\nSegue em anexo o documento solicitado do sistema.\n\nAtenciosamente,\nEquipe Inovar.");
        JScrollPane scrollPane = new JScrollPane(txtMensagem);

        gbc.gridx = 1; gbc.gridy = 5; gbc.weightx = 1.0; gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        panelMain.add(scrollPane, gbc);

        // --- Barra de Progresso ---
        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weighty = 0;
        progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        progressBar.setVisible(false);
        panelMain.add(progressBar, gbc);

        // --- Botão de Enviar ---
        gbc.gridx = 0; gbc.gridy = 7; gbc.gridwidth = 2;
        btnEnviar = new JButton("Enviar E-mail com Anexo");
        btnEnviar.setFont(new Font("SansSerif", Font.BOLD, 14));
        btnEnviar.addActionListener(e -> acaoEnviarEmail());
        panelMain.add(btnEnviar, gbc);

        add(panelMain);
    }

    private void acaoEnviarEmail() {
        String senhaApp = new String(txtSenhaApp.getPassword()).trim();
        String destinatario = txtDestinatario.getText().trim();
        String assunto = txtAssunto.getText().trim();
        String mensagemTexto = txtMensagem.getText().trim();
        String idStr = txtIdDocumento.getText().trim();

        // Validações básicas
        if (senhaApp.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Por favor, digite a Senha de App do Google.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (destinatario.isEmpty() || !destinatario.contains("@")) {
            JOptionPane.showMessageDialog(this, "Por favor, insira um e-mail de destino válido.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (idStr.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Por favor, informe o ID do documento.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int idDocumento;
        try {
            idDocumento = Integer.parseInt(idStr);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "O ID do documento deve ser um número inteiro válido.", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        // Bloqueia a UI e executa em segundo plano (evita travar a tela)
        btnEnviar.setEnabled(false);
        progressBar.setVisible(true);

        SwingWorker<Void, Void> worker = new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                // 1. Lê configuracao.xml
                ConfigBanco config = carregarConfiguracaoXML("configuracao.xml");

                // 2. Busca documento no MySQL
                Documento doc = buscarDocumentoNoBanco(idDocumento, config);

                if (doc == null) {
                    throw new Exception("Documento com ID " + idDocumento + " não foi encontrado no banco de dados.");
                }

                // 3. Envia o e-mail
                enviarEmailComAnexo(destinatario, assunto, mensagemTexto, doc, senhaApp);
                return null;
            }

            @Override
            protected void done() {
                btnEnviar.setEnabled(true);
                progressBar.setVisible(false);
                try {
                    get(); // Lança exceção se houver algum erro no doInBackground
                    JOptionPane.showMessageDialog(TelaEnvioEmailSwing.this, "E-mail enviado com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                    txtSenhaApp.setText("");
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(TelaEnvioEmailSwing.this, "Erro ao enviar e-mail:\n" + cause.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
                }
            }
        };

        worker.execute();
    }

    // --- Leitura do XML de Configuração ---
    private ConfigBanco carregarConfiguracaoXML(String caminhoArquivo) throws Exception {
        // configuracao.xml localizado por util.Conexao (pasta do sistema; <servidor> ou <host>)
        return new ConfigBanco(util.Conexao.getUrl(), util.Conexao.getUsuario(), util.Conexao.getSenha());
    }

    // --- Consulta JDBC ao MySQL ---
    private Documento buscarDocumentoNoBanco(int id, ConfigBanco config) throws SQLException {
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

    // --- Envio do E-mail ---
    private void enviarEmailComAnexo(String destinatario, String assunto, String mensagemTexto, Documento doc, String senhaApp) throws MessagingException {
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", SMTP_HOST);
        props.put("mail.smtp.port", SMTP_PORT);

        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(EMAIL_REMETENTE, senhaApp);
            }
        });

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(EMAIL_REMETENTE));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(destinatario));
        message.setSubject(assunto);

        // Corpo de texto
        MimeBodyPart textBodyPart = new MimeBodyPart();
        textBodyPart.setText(mensagemTexto);

        // Anexo do Banco de Dados
        MimeBodyPart attachmentBodyPart = new MimeBodyPart();
        ByteArrayDataSource dataSource = new ByteArrayDataSource(doc.getConteudo(), "application/octet-stream");
        attachmentBodyPart.setDataHandler(new DataHandler(dataSource));
        attachmentBodyPart.setFileName(doc.getNome());

        Multipart multipart = new MimeMultipart();
        multipart.addBodyPart(textBodyPart);
        multipart.addBodyPart(attachmentBodyPart);

        message.setContent(multipart);
        Transport.send(message);
    }

    // --- Classes DTO ---
    private static class ConfigBanco {
        private final String url, usuario, senha;
        public ConfigBanco(String url, String usuario, String senha) {
            this.url = url; this.usuario = usuario; this.senha = senha;
        }
        public String getUrl() { return url; }
        public String getUsuario() { return usuario; }
        public String getSenha() { return senha; }
    }

    private static class Documento {
        private final String nome;
        private final byte[] conteudo;
        public Documento(String nome, byte[] conteudo) {
            this.nome = nome; this.conteudo = conteudo;
        }
        public String getNome() { return nome; }
        public byte[] getConteudo() { return conteudo; }
    }

    // --- Método Main para testar a tela diretamente ---
    public static void main(String[] args) {
        // Aplica o tema moderno FlatLaf (já presente no seu pom.xml)
        FlatLightLaf.setup();

        SwingUtilities.invokeLater(() -> {
            new TelaEnvioEmailSwing().setVisible(true);
        });
    }
}