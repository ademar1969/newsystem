package email;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Envio de documento por e-mail SEM tela (usado pelo agente do App de Vendas).
 * Usa a mesma configuracao, os mesmos modelos de mensagem e o mesmo historico (email_enviado)
 * da tela "Enviar por e-mail".
 */
public final class EmailAutomatico {

    private EmailAutomatico() { }

    /**
     * Envia o documento para o e-mail informado (ou o do cadastro do cliente, se vazio).
     * @return o endereco usado
     * @throws Exception se o e-mail do sistema nao estiver configurado, o cliente nao tiver e-mail ou o envio falhar
     */
    public static String enviar(EnvioEmail.Documento d, String para, String usuario) throws Exception {
        ConfigEmail cfg = ConfigEmail.carregar();
        if (!cfg.configurado()) {
            throw new Exception("O e-mail do sistema nao esta configurado (Cadastros > Configuracao de E-mail).");
        }
        String destino = para == null || para.trim().isEmpty() ? d.emailCliente : para.trim();
        if (destino == null || destino.trim().isEmpty()) destino = EnvioEmail.emailDoCliente(d.idCliente);
        if (destino == null || destino.trim().isEmpty()) {
            throw new Exception("O cliente nao tem e-mail na ficha. Informe o e-mail para enviar.");
        }
        String[] modelo = cfg.modelo(d.tipo);
        String assunto = EnvioEmail.preencher(modelo[0], d);
        String corpo = EnvioEmail.preencher(modelo[1], d);
        List<File> anexos = new ArrayList<>(d.anexos);
        StringBuilder nomes = new StringBuilder();
        for (File f : anexos) nomes.append(nomes.length() == 0 ? "" : ", ").append(f.getName());
        String quem = usuario == null || usuario.trim().isEmpty() ? "APP" : "APP:" + usuario.trim();
        try {
            ServicoEmail.enviar(cfg, destino, "", assunto, corpo, anexos);
            ConfigEmail.registrar(quem, d.tipo, d.descricao, d.idCliente, destino, assunto, nomes.toString(), true, null);
        } catch (Exception e) {
            ConfigEmail.registrar(quem, d.tipo, d.descricao, d.idCliente, destino, assunto, nomes.toString(), false,
                    ServicoEmail.explicar(e));
            throw new Exception(ServicoEmail.explicar(e), e);
        }
        return destino;
    }

    /** true se o envio de e-mail do sistema esta configurado. */
    public static boolean configurado() {
        try {
            return ConfigEmail.carregar().configurado();
        } catch (Exception e) {
            return false;
        }
    }
}
