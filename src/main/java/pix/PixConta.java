package pix;

/** Conta / chave PIX cadastrada para recebimento (tabela pix_conta). */
public class PixConta {

    /** Formato brasileiro de numeros (1.234,56) independente do idioma do Windows. */
    public static final java.text.DecimalFormatSymbols BR = new java.text.DecimalFormatSymbols(new java.util.Locale("pt", "BR"));

    /** "R$ 1.234,56" */
    public static String reais(java.math.BigDecimal v) {
        return new java.text.DecimalFormat("R$ #,##0.00", BR).format(v == null ? java.math.BigDecimal.ZERO : v);
    }

    public static final String BRADESCO_CODIGO = "237";
    public static final String BRADESCO_NOME = "BRADESCO";

    /** URLs padrao da API Pix do Bradesco (podem ser trocadas na tela de manutencao). */
    public static final String BRADESCO_API_PRODUCAO = "https://qrpix.bradesco.com.br/v2";
    public static final String BRADESCO_API_HOMOLOGACAO = "https://qrpix-h.bradesco.com.br/v2";
    public static final String BRADESCO_TOKEN_PRODUCAO = "https://qrpix.bradesco.com.br/oauth/token";
    public static final String BRADESCO_TOKEN_HOMOLOGACAO = "https://qrpix-h.bradesco.com.br/oauth/token";

    public int id;
    public String descricao = "";
    public String bancoCodigo = BRADESCO_CODIGO;
    public String bancoNome = BRADESCO_NOME;
    public String agencia = "";
    public String conta = "";
    public String contaDigito = "";
    /** CNPJ, CPF, EMAIL, TELEFONE ou ALEATORIA */
    public String tipoChave = "CNPJ";
    public String chave = "";
    public String nomeRecebedor = "";
    public String cidadeRecebedor = "";
    /** H = homologacao | P = producao */
    public String ambiente = "H";
    /** API = cobranca dinamica com baixa automatica | ESTATICO = QR estatico, baixa manual */
    public String modo = "API";
    public String clientId = "";
    public String clientSecret = "";
    public String certificadoCaminho = "";
    public String certificadoSenha = "";
    public String urlApi = "";
    public String urlToken = "";
    public int expiracaoSeg = 900;
    public int intervaloConsultaSeg = 3;
    public boolean permiteBaixaManual = true;
    public boolean padrao;
    public boolean ativo = true;

    public boolean usaApi() {
        return "API".equalsIgnoreCase(modo);
    }

    public boolean producao() {
        return "P".equalsIgnoreCase(ambiente);
    }

    /** URL base da API (ex.: https://qrpix.bradesco.com.br/v2), sem barra no final. */
    public String urlApiEfetiva() {
        String u = urlApi == null ? "" : urlApi.trim();
        if (u.isEmpty()) u = producao() ? BRADESCO_API_PRODUCAO : BRADESCO_API_HOMOLOGACAO;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    public String urlTokenEfetiva() {
        String u = urlToken == null ? "" : urlToken.trim();
        return u.isEmpty() ? (producao() ? BRADESCO_TOKEN_PRODUCAO : BRADESCO_TOKEN_HOMOLOGACAO) : u;
    }

    /** Chave no formato exigido pelo PIX (CPF/CNPJ so numeros, telefone com +55, e-mail minusculo). */
    public String chaveNormalizada() {
        return normalizarChave(tipoChave, chave);
    }

    public static String normalizarChave(String tipo, String chave) {
        String c = chave == null ? "" : chave.trim();
        if (tipo == null) return c;
        switch (tipo.toUpperCase()) {
            case "CPF":
            case "CNPJ":
                return c.replaceAll("[^0-9]", "");
            case "TELEFONE": {
                String n = c.replaceAll("[^0-9]", "");
                if (n.startsWith("55") && n.length() >= 12) return "+" + n;
                return "+55" + n;
            }
            case "EMAIL":
                return c.toLowerCase();
            default:
                return c.toLowerCase();
        }
    }

    public String contaFormatada() {
        String ag = agencia == null ? "" : agencia.trim();
        String ct = conta == null ? "" : conta.trim();
        String dg = contaDigito == null ? "" : contaDigito.trim();
        return "Ag. " + ag + "  C/C " + ct + (dg.isEmpty() ? "" : "-" + dg);
    }

    @Override
    public String toString() {
        return descricao + " - " + bancoNome + " " + contaFormatada() + (padrao ? "  [PADRÃO]" : "");
    }
}
