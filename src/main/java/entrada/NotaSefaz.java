package entrada;

import java.math.BigDecimal;
import java.sql.Timestamp;

/** Uma nota emitida para a loja, como veio da SEFAZ (resumo ou XML completo) ou de um arquivo XML. */
public class NotaSefaz {

    public static final String AUTORIZADA = "AUTORIZADA";
    public static final String CANCELADA = "CANCELADA";
    public static final String DENEGADA = "DENEGADA";

    public static final String ORIGEM_SEFAZ = "SEFAZ";
    public static final String ORIGEM_ARQUIVO = "ARQUIVO";

    public String chave = "";
    public String nsu = "";
    public String modelo = "";            // 55 = NF-e, 65 = NFC-e
    public String serie = "";
    public String numero = "";
    public String cnpjEmitente = "";
    public String nomeEmitente = "";
    public String ieEmitente = "";
    public String cnpjDestinatario = "";
    public Timestamp dataEmissao;
    public BigDecimal valor = BigDecimal.ZERO;
    public String tipoNF = "";            // 0 = entrada (devolução do fornecedor), 1 = saída (venda para a loja)
    public String situacao = AUTORIZADA;
    public String protocolo = "";
    public String manifestacao = "";      // código do último evento do destinatário (210200/210210/210220/210240)
    public Timestamp dataManifestacao;
    public String xmlResumo;
    public String xmlCompleto;
    /** Listagem: true se o banco já tem o XML completo (o XML em si é lido só quando precisa). */
    public boolean possuiXmlNoBanco;
    public String origem = ORIGEM_SEFAZ;
    public String assinatura = "";        // VALIDA / INVALIDA / SEM_ASSINATURA (só para XML completo)
    public Timestamp dataConsulta;
    /** Data em que a nota entrou no estoque (tabela notas_entrada); null = ainda não integrada. */
    public Timestamp dataImportacao;

    public boolean temXmlCompleto() { return possuiXmlNoBanco || (xmlCompleto != null && !xmlCompleto.isEmpty()); }

    public boolean integrada() { return dataImportacao != null; }

    public String descricaoManifestacao() { return descricaoEvento(manifestacao); }

    public String descricaoModelo() {
        return "65".equals(modelo) ? "NFC-e" : "55".equals(modelo) ? "NF-e" : modelo;
    }

    public static String descricaoEvento(String tp) {
        if (tp == null) return "";
        switch (tp) {
            case "210200": return "Confirmação da Operação";
            case "210210": return "Ciência da Operação";
            case "210220": return "Desconhecimento da Operação";
            case "210240": return "Operação não Realizada";
            case "110111": return "Cancelamento";
            case "110110": return "Carta de Correção";
            default: return tp;
        }
    }

    /**
     * Preenche modelo, série, número e CNPJ do emitente a partir da chave de 44 dígitos:
     * cUF(2) AAMM(4) CNPJ(14) mod(2) serie(3) nNF(9) tpEmis(1) cNF(8) DV(1).
     */
    public void completarPelaChave() {
        if (chave == null || chave.length() != 44) return;
        if (cnpjEmitente.isEmpty()) cnpjEmitente = chave.substring(6, 20);
        if (modelo.isEmpty()) modelo = chave.substring(20, 22);
        if (serie.isEmpty()) serie = String.valueOf(Integer.parseInt(chave.substring(22, 25)));
        if (numero.isEmpty()) numero = String.valueOf(Long.parseLong(chave.substring(25, 34)));
    }

    /** Módulo 11 com pesos 2..9 da direita para a esquerda, sobre os 43 primeiros dígitos. */
    public static boolean chaveValida(String chave) {
        if (chave == null || !chave.matches("\\d{44}")) return false;
        int soma = 0, peso = 2;
        for (int i = 42; i >= 0; i--) {
            soma += (chave.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        int dv = resto < 2 ? 0 : 11 - resto;
        return dv == chave.charAt(43) - '0';
    }
}
