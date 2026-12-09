package email;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ============================================================================
 *  CONFIGURACAO DE E-MAIL (SMTP) - uma so para o sistema todo
 * ============================================================================
 *  Gravada no banco (tabela email_config), entao vale para TODOS os computadores.
 *  Mensagens padrao por tipo de documento na tabela email_modelo e historico de envios
 *  na tabela email_enviado. As tabelas sao criadas sozinhas.
 *
 *  A senha do e-mail e gravada CRIPTOGRAFADA (AES). Para Gmail/Outlook use uma
 *  "senha de app" (a senha normal da conta e recusada pelo provedor).
 * ============================================================================
 */
public class ConfigEmail {

    /** Tipos de documento com mensagem padrao propria. */
    public enum Tipo {
        ORCAMENTO("Orçamento"), PEDIDO("Pedido / Ordem de entrega"), NFE("NF-e (DANFE)"), NFCE("NFC-e (cupom)"),
        CCE("Carta de Correção"), RELATORIO("Relatório"), OUTRO("Outros documentos");
        public final String descricao;
        Tipo(String d) { descricao = d; }
        @Override public String toString() { return descricao; }
    }

    /** Provedores conhecidos: {nome, servidor, porta, seguranca}. */
    public static final String[][] PROVEDORES = {
            {"Gmail", "smtp.gmail.com", "587", "STARTTLS"},
            {"Outlook / Hotmail / Live", "smtp-mail.outlook.com", "587", "STARTTLS"},
            {"Microsoft 365 (empresa)", "smtp.office365.com", "587", "STARTTLS"},
            {"Yahoo", "smtp.mail.yahoo.com", "465", "SSL"},
            {"UOL", "smtps.uol.com.br", "587", "STARTTLS"},
            {"Locaweb", "email-ssl.com.br", "465", "SSL"},
            {"KingHost", "smtpi.kinghost.net", "587", "STARTTLS"},
            {"Hostinger", "smtp.hostinger.com", "465", "SSL"},
            {"Zoho", "smtp.zoho.com", "465", "SSL"},
            {"Outro (digitar)", "", "587", "STARTTLS"},
    };

    public String servidor = "", seguranca = "STARTTLS", usuario = "", senha = "";
    public int porta = 587;
    public String nomeRemetente = "", emailRemetente = "", responderPara = "", copiaOculta = "";
    public String emailContador = "", assinatura = "";
    public final Map<Tipo, String[]> modelos = new LinkedHashMap<>();   // {assunto, mensagem}

    public boolean configurado() { return !servidor.trim().isEmpty() && !usuario.trim().isEmpty() && !senha.isEmpty(); }

    public String remetente() { return emailRemetente.trim().isEmpty() ? usuario.trim() : emailRemetente.trim(); }

    public String[] modelo(Tipo t) {
        String[] m = modelos.get(t);
        return m != null ? m : modeloPadrao(t);
    }

    public static String[] modeloPadrao(Tipo t) {
        switch (t) {
            case ORCAMENTO: return new String[]{"Orçamento nº {numero} - {empresa}",
                    "Olá {cliente},\n\nSegue em anexo o orçamento nº {numero}.\nQualquer dúvida, estamos à disposição.\n\nAtenciosamente,"};
            case PEDIDO: return new String[]{"Pedido nº {numero} - {empresa}",
                    "Olá {cliente},\n\nSegue em anexo o pedido nº {numero}.\n\nAtenciosamente,"};
            case NFE: return new String[]{"NF-e nº {numero} - {empresa}",
                    "Olá {cliente},\n\nSegue em anexo a Nota Fiscal Eletrônica nº {numero} (DANFE em PDF e arquivo XML).\n"
                            + "Guarde o XML: ele é o documento fiscal válido.\n\nAtenciosamente,"};
            case NFCE: return new String[]{"NFC-e nº {numero} - {empresa}",
                    "Olá {cliente},\n\nSegue em anexo o cupom fiscal eletrônico (NFC-e) nº {numero}.\n\nAtenciosamente,"};
            case CCE: return new String[]{"Carta de Correção - NF-e nº {numero} - {empresa}",
                    "Olá {cliente},\n\nSegue em anexo a Carta de Correção Eletrônica da NF-e nº {numero} (PDF e XML).\n\nAtenciosamente,"};
            case RELATORIO: return new String[]{"{documento} - {empresa}",
                    "Olá,\n\nSegue em anexo: {documento}.\n\nAtenciosamente,"};
            default: return new String[]{"{documento} - {empresa}", "Olá {cliente},\n\nSegue em anexo: {documento}.\n\nAtenciosamente,"};
        }
    }

    // =====================================================================
    // BANCO
    // =====================================================================
    private static volatile boolean estruturaOk;

    static void garantirEstrutura(Connection c) throws Exception {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS email_config ("
                    + " ID INT PRIMARY KEY, SERVIDOR VARCHAR(120), PORTA INT, SEGURANCA VARCHAR(10), USUARIO VARCHAR(150),"
                    + " SENHA VARCHAR(400), NOME_REMETENTE VARCHAR(120), EMAIL_REMETENTE VARCHAR(150), RESPONDER_PARA VARCHAR(150),"
                    + " COPIA_OCULTA VARCHAR(300), EMAIL_CONTADOR VARCHAR(300), ASSINATURA TEXT,"
                    + " ALTERADO_POR VARCHAR(60), ALTERADO_EM DATETIME)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS email_modelo ("
                    + " TIPO VARCHAR(20) PRIMARY KEY, ASSUNTO VARCHAR(250), MENSAGEM TEXT)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS email_enviado ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, DATA DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " USUARIO VARCHAR(60), TIPO VARCHAR(20), DOCUMENTO VARCHAR(120), ID_CLIENTE VARCHAR(20),"
                    + " PARA VARCHAR(500), ASSUNTO VARCHAR(250), ANEXOS VARCHAR(1000), SITUACAO VARCHAR(10), ERRO VARCHAR(500),"
                    + " INDEX idx_email_data (DATA))");
        }
        estruturaOk = true;
    }

    public static ConfigEmail carregar() throws Exception {
        ConfigEmail cfg = new ConfigEmail();
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM email_config WHERE ID = 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    cfg.servidor = nv(rs.getString("SERVIDOR"));
                    cfg.porta = rs.getInt("PORTA") > 0 ? rs.getInt("PORTA") : 587;
                    cfg.seguranca = nv(rs.getString("SEGURANCA")).isEmpty() ? "STARTTLS" : rs.getString("SEGURANCA");
                    cfg.usuario = nv(rs.getString("USUARIO"));
                    cfg.senha = abrirSenha(nv(rs.getString("SENHA")));
                    cfg.nomeRemetente = nv(rs.getString("NOME_REMETENTE"));
                    cfg.emailRemetente = nv(rs.getString("EMAIL_REMETENTE"));
                    cfg.responderPara = nv(rs.getString("RESPONDER_PARA"));
                    cfg.copiaOculta = nv(rs.getString("COPIA_OCULTA"));
                    cfg.emailContador = nv(rs.getString("EMAIL_CONTADOR"));
                    cfg.assinatura = nv(rs.getString("ASSINATURA"));
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT TIPO, ASSUNTO, MENSAGEM FROM email_modelo");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        cfg.modelos.put(Tipo.valueOf(rs.getString(1)), new String[]{nv(rs.getString(2)), nv(rs.getString(3))});
                    } catch (IllegalArgumentException ignorado) { }
                }
            }
        }
        return cfg;
    }

    public void salvar(String usuarioSistema) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("REPLACE INTO email_config (ID, SERVIDOR, PORTA, SEGURANCA, USUARIO, SENHA,"
                        + " NOME_REMETENTE, EMAIL_REMETENTE, RESPONDER_PARA, COPIA_OCULTA, EMAIL_CONTADOR, ASSINATURA, ALTERADO_POR, ALTERADO_EM)"
                        + " VALUES (1,?,?,?,?,?,?,?,?,?,?,?,?,NOW())")) {
                    ps.setString(1, servidor.trim());
                    ps.setInt(2, porta);
                    ps.setString(3, seguranca);
                    ps.setString(4, usuario.trim());
                    ps.setString(5, fecharSenha(senha));
                    ps.setString(6, nomeRemetente.trim());
                    ps.setString(7, emailRemetente.trim());
                    ps.setString(8, responderPara.trim());
                    ps.setString(9, copiaOculta.trim());
                    ps.setString(10, emailContador.trim());
                    ps.setString(11, assinatura);
                    ps.setString(12, usuarioSistema);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("REPLACE INTO email_modelo (TIPO, ASSUNTO, MENSAGEM) VALUES (?,?,?)")) {
                    for (Map.Entry<Tipo, String[]> e : modelos.entrySet()) {
                        ps.setString(1, e.getKey().name());
                        ps.setString(2, e.getValue()[0]);
                        ps.setString(3, e.getValue()[1]);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Historico de envio (nao interrompe o envio se o banco falhar). */
    public static void registrar(String usuario, Tipo tipo, String documento, String idCliente, String para, String assunto,
                          String anexos, boolean ok, String erro) {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO email_enviado (USUARIO, TIPO, DOCUMENTO, ID_CLIENTE, PARA, ASSUNTO,"
                    + " ANEXOS, SITUACAO, ERRO) VALUES (?,?,?,?,?,?,?,?,?)")) {
                ps.setString(1, corta(usuario, 60));
                ps.setString(2, tipo == null ? "OUTRO" : tipo.name());
                ps.setString(3, corta(documento, 120));
                ps.setString(4, corta(idCliente, 20));
                ps.setString(5, corta(para, 500));
                ps.setString(6, corta(assunto, 250));
                ps.setString(7, corta(anexos, 1000));
                ps.setString(8, ok ? "ENVIADO" : "ERRO");
                ps.setString(9, corta(erro, 500));
                ps.executeUpdate();
            }
        } catch (Exception e) {
            System.err.println("[E-mail] Historico nao gravado: " + e.getMessage());
        }
    }

    // =====================================================================
    // SENHA CRIPTOGRAFADA
    // =====================================================================
    private static final String PREFIXO = "ENC1:";

    private static SecretKeySpec chave() throws Exception {
        byte[] k = MessageDigest.getInstance("SHA-256").digest("NewSystem|email_config|v1".getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(k, "AES");
    }

    static String fecharSenha(String s) throws Exception {
        if (s == null || s.isEmpty()) return "";
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, chave(), new GCMParameterSpec(128, iv));
        byte[] cif = c.doFinal(s.getBytes(StandardCharsets.UTF_8));
        byte[] tudo = new byte[iv.length + cif.length];
        System.arraycopy(iv, 0, tudo, 0, iv.length);
        System.arraycopy(cif, 0, tudo, iv.length, cif.length);
        return PREFIXO + Base64.getEncoder().encodeToString(tudo);
    }

    static String abrirSenha(String s) {
        if (s == null || s.isEmpty()) return "";
        if (!s.startsWith(PREFIXO)) return s;
        try {
            byte[] tudo = Base64.getDecoder().decode(s.substring(PREFIXO.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, chave(), new GCMParameterSpec(128, tudo, 0, 12));
            return new String(c.doFinal(tudo, 12, tudo.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
