package agente;

import java.io.File;
import java.nio.file.Files;

/**
 * 1.20.0: o Painel de Gestão (nuvem) pede pela ponte o DANFE (PDF) ou o XML de uma nota desta loja, pela CHAVE.
 * O pedido chega pelo canal da ponte, que a loja abriu autenticada com CNPJ + filial + chave da integração; a nuvem só
 * repassa pedidos de usuários logados no Painel da MESMA empresa e de chaves que a própria loja enviou.
 * Aqui só se LÊ arquivos já gravados (PASTA_NFCE/CNPJ/xml) - nada é emitido, alterado ou apagado.
 * Modelo pela chave (posições 21-22): 55 = NF-e (DANFE A4), 65 = NFC-e (cupom).
 */
final class DocumentoPainel {

    private DocumentoPainel() { }

    /**
     * 1.21.0: além do documento pela chave, o Painel pode
     *  - "login": abrir o App de Vendas desta loja dentro do Painel (sessão de administrador, sem senha da loja);
     *  - "imprimir": imprimir aqui (impressora padrão) o DANFE de uma nota emitida em OUTRA loja da empresa.
     */
    static AgenteVendas.Resposta atender(java.util.Map<String, Object> m) {
        String tipo = Json.str(m, "documento");
        try {
            if ("login".equals(tipo)) {
                AgenteVendas.Resposta r = new AgenteVendas.Resposta();
                r.dados = Json.escrever(AgenteVendas.loginPainel(Json.str(m, "usuario"))).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return r;
            }
            if ("email".equals(tipo)) return email(m);
            // 1.24.1: Painel › Fiscal - todas as notas desta loja (NF-e, NFC-e, NFS-e) e o PDF de cada uma (só leitura)
            if ("fiscal".equals(tipo)) {
                AgenteVendas.Resposta r = new AgenteVendas.Resposta();
                r.dados = Json.escrever(FiscalAgente.listar(Json.str(m, "de"), Json.str(m, "ate"), Json.str(m, "tipo"), Json.str(m, "q")))
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return r;
            }
            if ("fiscal-pdf".equals(tipo)) return FiscalAgente.documento(Json.str(m, "tipo"), Json.str(m, "chave"), Json.inteiro(m, "id", 0));
            if ("imprimir".equals(tipo)) {
                String b64 = Json.str(m, "pdf");
                byte[] pdf = b64.isEmpty() ? new byte[0] : java.util.Base64.getDecoder().decode(b64);
                java.util.Map<String, Object> res = ImpressaoLoja.imprimirRecebido(pdf, Json.inteiro(m, "vias", 1),
                        Json.str(m, "nome"), Json.str(m, "origem"));
                AgenteVendas.Resposta r = new AgenteVendas.Resposta();
                r.dados = Json.escrever(res).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return r;
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            return AgenteVendas.Resposta.erro(400, e.getMessage());
        } catch (Throwable t) {
            return AgenteVendas.Resposta.erro(500, ClienteAgente.msg(t));
        }
        return atender(tipo, Json.str(m, "chave"));
    }

    /**
     * 1.22.0: Painel › Notas › "E-mail": manda o DANFE/cupom + XML da nota (pela chave) com o e-mail configurado no
     * NewSystem desta loja. Destino digitado no Painel; vazio = e-mail da ficha do cliente (pelo CPF/CNPJ da nota).
     */
    private static AgenteVendas.Resposta email(java.util.Map<String, Object> m) throws Exception {
        String k = Json.str(m, "chave").replaceAll("\\D", "");
        if (k.length() != 44) return AgenteVendas.Resposta.erro(400, "Chave da nota inválida.");
        boolean nfce = "65".equals(k.substring(20, 22));
        String numero = Json.str(m, "numero").trim();
        if (numero.isEmpty()) numero = String.valueOf(Long.parseLong(k.substring(25, 34)));
        String para = Json.str(m, "para").trim();
        String nomeCliente = Json.str(m, "cliente").trim();
        String idCliente = "";
        String doc = Json.str(m, "documentoCliente").replaceAll("\\D", "");
        java.io.File xmlNota = email.EnvioEmail.xmlFiscal(k, nfce ? "nfce" : "nfe");
        String emailXml = "";
        if (xmlNota != null && xmlNota.isFile()) {
            // destinatário da própria nota: CPF/CNPJ (para achar a ficha) e o e-mail informado na nota
            String x = new String(java.nio.file.Files.readAllBytes(xmlNota.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher md = java.util.regex.Pattern.compile("<dest>(.*?)</dest>", java.util.regex.Pattern.DOTALL).matcher(x);
            if (md.find()) {
                String dest = md.group(1);
                java.util.regex.Matcher mc = java.util.regex.Pattern.compile("<(?:CNPJ|CPF)>(\\d{11,14})</").matcher(dest);
                if (doc.isEmpty() && mc.find()) doc = mc.group(1);
                java.util.regex.Matcher me = java.util.regex.Pattern.compile("<email>([^<]{3,120})</email>").matcher(dest);
                if (me.find()) emailXml = me.group(1).trim();
                if (nomeCliente.isEmpty()) {
                    java.util.regex.Matcher mn = java.util.regex.Pattern.compile("<xNome>([^<]{1,120})</xNome>").matcher(dest);
                    if (mn.find()) nomeCliente = mn.group(1).trim();
                }
            }
        }
        if (doc.length() == 11 || doc.length() == 14) {
            String[] cli = email.EnvioEmail.clientePorDocumento(doc);
            if (cli != null && cli.length > 0) {
                idCliente = cli[0] == null ? "" : cli[0];
                if (para.isEmpty()) para = email.EnvioEmail.emailDoCliente(idCliente);
            }
        }
        para = para == null ? "" : para.trim();
        if (para.isEmpty()) para = emailXml;
        if (para.isEmpty()) throw new IllegalArgumentException("Informe o e-mail (o cliente não tem e-mail na ficha nem na nota).");
        if (!para.matches("[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+")) throw new IllegalArgumentException("E-mail inválido: " + para);
        java.io.File pdf = nfce ? fiscal.EmissorNfceService.baixarDanfe(k) : fiscal.EmissorNfeService.pdfDaChave(k);
        java.io.File xml = xmlNota;
        email.EnvioEmail.Documento d = email.EnvioEmail.documento(nfce ? email.ConfigEmail.Tipo.NFCE : email.ConfigEmail.Tipo.NFE, numero)
                .anexo(pdf).anexo(xml).cliente(idCliente, nomeCliente, para);
        if (d.anexos.isEmpty()) throw new IllegalStateException("DANFE / XML desta nota não estão neste computador da loja.");
        String usado = email.EmailAutomatico.enviar(d, para, "PAINEL");
        AgenteVendas.log("Painel: " + (nfce ? "NFC-e " : "NF-e ") + numero + " enviada por e-mail para " + usado);
        AgenteVendas.Resposta r = new AgenteVendas.Resposta();
        r.dados = Json.escrever(Json.obj("ok", true, "mensagem", (nfce ? "NFC-e " : "NF-e ") + numero + " enviada para " + usado))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return r;
    }

    static AgenteVendas.Resposta atender(String tipo, String chave) {
        String k = chave == null ? "" : chave.replaceAll("\\D", "");
        if (k.length() != 44) return AgenteVendas.Resposta.erro(400, "Chave da nota inválida.");
        boolean nfce = "65".equals(k.substring(20, 22));
        try {
            File f;
            String nome;
            String mime;
            if ("xml".equals(tipo)) {
                f = email.EnvioEmail.xmlFiscal(k, nfce ? "nfce" : "nfe");
                nome = k + (nfce ? "-nfce.xml" : "-nfe.xml");
                mime = "application/xml";
            } else {
                f = nfce ? fiscal.EmissorNfceService.baixarDanfe(k) : fiscal.EmissorNfeService.pdfDaChave(k);
                nome = (nfce ? "CUPOM_NFCE_" : "DANFE_NFE_") + k + ".pdf";
                mime = "application/pdf";
            }
            if (f == null || !f.isFile())
                return AgenteVendas.Resposta.erro(404, "O " + ("xml".equals(tipo) ? "XML" : nfce ? "cupom" : "DANFE")
                        + " desta nota não está neste computador da loja.");
            AgenteVendas.Resposta r = new AgenteVendas.Resposta();
            r.tipo = mime;
            r.dados = Files.readAllBytes(f.toPath());
            r.disposicao = ("xml".equals(tipo) ? "attachment" : "inline") + "; filename=\"" + nome + "\"";
            return r;
        } catch (Throwable t) {
            return AgenteVendas.Resposta.erro(500, "Não foi possível ler o documento: " + ClienteAgente.msg(t));
        }
    }
}
