package fiscal;

/** Resultado da transmissao da NF-e / NFC-e direto para a SEFAZ. */
public class RetornoNfce {
    public boolean autorizada;
    /** true quando nao houve resposta (rede/timeout/lote em processamento): a nota pode ou nao ter sido autorizada. */
    public boolean semResposta;
    /** A conexao falhou ANTES do envio (certificado do servidor nao confiavel, sem internet): a SEFAZ nao recebeu nada. */
    public boolean naoEnviada;
    /** true quando a autorizacao foi recuperada pela consulta do protocolo (envio anterior sem resposta). */
    public boolean recuperada;
    public int httpStatus;
    public String cStat = "";
    public String motivo = "";
    public String chave = "";
    public String protocolo = "";
    public String numero = "";
    /** Envelope/resposta da SEFAZ, para o log. */
    public String respostaBruta = "";
    public String urlQrCode = "";
    /** XML autorizado (nfeProc = NFe assinada + protNFe): guardar por 5 anos. */
    public String xml = "";
    /** NFe assinada exatamente como foi transmitida. */
    public String xmlEnviado = "";
    public String urlChave = "";
    public String dataAutorizacao = "";
    public String tributos = "";

    /**
     * Numero consumido na SEFAZ e que NAO pode ser reaproveitado:
     * duplicidade (204/539) ou uso denegado (110, 301, 302, 303).
     */
    public boolean isDuplicidade() {
        switch (cStat) {
            case "204": case "539":
            case "110": case "301": case "302": case "303":
                return true;
            default:
                return false;
        }
    }

    public boolean isDenegada() {
        return "110".equals(cStat) || "301".equals(cStat) || "302".equals(cStat) || "303".equals(cStat);
    }
}
