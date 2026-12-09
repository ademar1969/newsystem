package manufatura.compra;


import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Copiado do VendasNFe (1.34.0 - Manufatura: entrada de insumo por XML, PDF ou cupom).
 *
 *
 * Documento de compra lido de XML (NF-e / NFC-e), PDF (DANFE ou cupom NFC-e) ou digitado:
 * vira despesa / compra de uso e consumo (FI04).
 */
public class DocumentoCompra {

    public static final String XML = "XML", PDF = "PDF", MANUAL = "MANUAL";
    /** Cupom enviado pelo aplicativo do celular (servidor VendasNFe Nuvem). */
    public static final String APP = "APP";

    public int id;
    public String origem = MANUAL;
    public String arquivo = "";
    public String modelo = "";          // 55 NF-e, 65 NFC-e, "" outro (recibo, cupom antigo)
    public String chave = "";
    public int numero;
    public int serie;
    public Date emissao;
    public final Fornecedor emitente = new Fornecedor();
    public String destinatarioDoc = "";
    public String destinatarioNome = "";
    public BigDecimal valorTotal = BigDecimal.ZERO;
    public BigDecimal desconto = BigDecimal.ZERO;
    public String formaPagamento = "";
    public final List<NotaEntrada.Duplicata> duplicatas = new ArrayList<>();
    public final List<Item> itens = new ArrayList<>();
    /** Avisos da leitura (o que nao deu para ler e precisa conferir). */
    public final List<String> avisos = new ArrayList<>();
    // gravado
    public String status = "LANCADA";
    public String categoria = "";
    public String usuario = "";
    public Date criadoEm;
    public String observacao = "";
    public int fornecedorId;
    /** Listagem: quanto ainda esta a pagar e quantos itens. */
    public BigDecimal emAberto = BigDecimal.ZERO;
    public int qtdItens;

    public static class Item {
        public int id;
        public boolean lancar = true;
        public String codigo = "";
        public String ean = "";
        public String descricao = "";
        public String ncm = "";
        public String unidade = "UN";
        public BigDecimal quantidade = BigDecimal.ONE;
        public BigDecimal valorUnitario = BigDecimal.ZERO;
        public BigDecimal valorTotal = BigDecimal.ZERO;
        /** Bem de consumo do cadastro BC01 (0 = sera cadastrado como bem de consumo). */
        public int bemId;
        public String bemTexto = "";
        /** Como foi achado: FORNECEDOR (vinculo), EAN, NOME, MANUAL, NOVO. */
        public String vinculo = "";

        public boolean temEan() { return ean != null && ean.matches("\\d{8,14}"); }
    }

    public BigDecimal somaItens() {
        BigDecimal s = BigDecimal.ZERO;
        for (Item i : itens) if (i.lancar) s = s.add(i.valorTotal);
        return s;
    }

    /** Vencimento lido do documento (boleto / conta / fatura). */
    public Date vencimento;
    /** Tipo para documentos sem modelo fiscal: "Boleto", "Conta de energia", "Recibo"... */
    public String tipoTexto = "";

    /** Modelos: 55 NF-e, 65 NFC-e, 57 CT-e, SE NFS-e, BL boleto/conta/fatura, "" recibo/outro. */
    public static final String NFSE = "SE", BOLETO = "BL";

    public String modeloTexto() {
        switch (modelo) {
            case "65": return "NFC-e";
            case "55": return "NF-e";
            case "57": return "CT-e";
            case NFSE: return "NFS-e";
            case BOLETO: return tipoTexto.isEmpty() ? "Boleto / conta" : tipoTexto;
            default: return tipoTexto.isEmpty() ? "Recibo / outro" : tipoTexto;
        }
    }

    public String documentoTexto() {
        return modeloTexto() + (numero > 0 ? " " + numero + (serie > 0 ? "/" + serie : "") : "");
    }

    // =====================================================================
    /** CNPJ com dígitos verificadores corretos. */
    static boolean cnpjValido(String c) {
        if (c == null || !c.matches("[0-9]{14}") || c.chars().distinct().count() == 1) return false;
        int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2}, p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int s = 0;
        for (int i = 0; i < 12; i++) s += (c.charAt(i) - 48) * p1[i];
        int d1 = s % 11 < 2 ? 0 : 11 - s % 11;
        s = 0;
        for (int i = 0; i < 13; i++) s += (c.charAt(i) - 48) * p2[i];
        int d2 = s % 11 < 2 ? 0 : 11 - s % 11;
        return c.charAt(12) - 48 == d1 && c.charAt(13) - 48 == d2;
    }

    /** Confere o digito da chave de acesso (modulo 11). */
    public static boolean chaveValida(String c) {
        if (c == null || !c.matches("\\d{44}")) return false;
        int soma = 0, peso = 2;
        for (int i = 42; i >= 0; i--) {
            soma += (c.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int r = soma % 11;
        int dv = r < 2 ? 0 : 11 - r;
        return dv == c.charAt(43) - '0';
    }

    /** Preenche modelo, CNPJ do emitente, serie, numero e mes de emissao a partir da chave. */
    public void aplicarChave(String c) {
        chave = c;
        String doc = c.substring(6, 20);
        if (emitente.cpfCnpj.isEmpty()) emitente.cpfCnpj = doc.startsWith("000") && !cnpjValido(doc) ? doc.substring(3) : doc;
        modelo = c.substring(20, 22);
        serie = Integer.parseInt(c.substring(22, 25));
        numero = Integer.parseInt(c.substring(25, 34));
        if (emissao == null) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.clear();
            cal.set(2000 + Integer.parseInt(c.substring(2, 4)), Integer.parseInt(c.substring(4, 6)) - 1, 1);
            emissao = cal.getTime();
        }
    }
}
