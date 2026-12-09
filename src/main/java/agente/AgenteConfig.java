package agente;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/**
 * Configuracao do agente do App de Vendas (arquivo agente.properties na pasta do sistema).
 *
 *   PORTA=8085                     porta HTTP que o celular acessa
 *   INICIAR_COM_SISTEMA=false      sobe o agente junto com o Menu Principal
 *   CFOP_PADRAO=5102               CFOP da NF-e emitida pelo app (fora do estado vira 6102 sozinho)
 *   ENVIAR_EMAIL_PADRAO=true       app ja vem marcado "enviar a nota por e-mail"
 *   SESSAO_HORAS=12                tempo de login no celular
 *   PONTE_NUVEM=false              1.11.0: celular fora da loja pela nuvem Aplica Digital (IntegraNuvem)
 *   CODIGO_CELULAR=xxxxxxxxxx      1.11.0: codigo desta loja no endereco do celular (gerado sozinho)
 */
public final class AgenteConfig {

    public static final String ARQUIVO = "agente.properties";

    public int porta = 8085;
    public boolean iniciarComSistema = false;
    public String cfopPadrao = "5102";
    public boolean enviarEmailPadrao = true;
    public int sessaoHoras = 12;
    /** 1.11.0: ponte pela nuvem (celular fora da rede da loja). */
    public boolean ponteNuvem = false;
    /** 1.11.0: codigo da loja no endereco https://nuvem/celular/CODIGO/ (aleatorio, sem letras parecidas). */
    public String codigoCelular = "";

    public static File arquivo() {
        File pasta;
        try {
            pasta = util.Conexao.pastaDoSistema();
        } catch (Throwable t) {
            pasta = null;
        }
        if (pasta == null) pasta = new File(System.getProperty("user.dir"));
        return new File(pasta, ARQUIVO);
    }

    public static AgenteConfig carregar() {
        AgenteConfig c = new AgenteConfig();
        File f = arquivo();
        if (!f.isFile()) return c;
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(f)) {
            p.load(in);
        } catch (Exception e) {
            AgenteVendas.log("Nao foi possivel ler " + f + ": " + e.getMessage());
            return c;
        }
        try { c.porta = Integer.parseInt(p.getProperty("PORTA", "8085").trim()); } catch (Exception ignored) { }
        c.iniciarComSistema = "true".equalsIgnoreCase(p.getProperty("INICIAR_COM_SISTEMA", "false").trim());
        String cfop = p.getProperty("CFOP_PADRAO", "5102").replaceAll("[^0-9]", "");
        c.cfopPadrao = cfop.length() == 4 ? cfop : "5102";
        c.enviarEmailPadrao = !"false".equalsIgnoreCase(p.getProperty("ENVIAR_EMAIL_PADRAO", "true").trim());
        try { c.sessaoHoras = Math.max(1, Integer.parseInt(p.getProperty("SESSAO_HORAS", "12").trim())); } catch (Exception ignored) { }
        c.ponteNuvem = "true".equalsIgnoreCase(p.getProperty("PONTE_NUVEM", "false").trim());
        c.codigoCelular = p.getProperty("CODIGO_CELULAR", "").trim().toLowerCase();
        if (!c.codigoCelular.matches("[a-z0-9]{10,32}")) c.codigoCelular = "";
        return c;
    }

    public void salvar() throws Exception {
        Properties p = new Properties();
        p.setProperty("PORTA", String.valueOf(porta));
        p.setProperty("INICIAR_COM_SISTEMA", String.valueOf(iniciarComSistema));
        p.setProperty("CFOP_PADRAO", cfopPadrao);
        p.setProperty("ENVIAR_EMAIL_PADRAO", String.valueOf(enviarEmailPadrao));
        p.setProperty("SESSAO_HORAS", String.valueOf(sessaoHoras));
        p.setProperty("PONTE_NUVEM", String.valueOf(ponteNuvem));
        p.setProperty("CODIGO_CELULAR", codigoCelular == null ? "" : codigoCelular);
        try (OutputStream out = new FileOutputStream(arquivo())) {
            p.store(out, "Agente do App de Vendas (celular)");
        }
    }
}
