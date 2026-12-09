package fiscal.sefaz;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Dados de uma NF-e (modelo 55) ou NFC-e (modelo 65) no leiaute 4.00, independentes de tela.
 * Os montadores (NFC-e do caixa, NF-e do caixa e Faturamento) preenchem este objeto e
 * {@link NfeXml} gera o XML que vai para a SEFAZ.
 *
 * Os dados do EMITENTE vem do emitente.properties (fiscal.ConfigFiscal).
 */
public class NotaFiscal {

    // ---- Identificacao (ide) ----
    public String modelo = "65";
    public int serie = 1;
    public int numero;
    /** cNF: 8 digitos aleatorios (diferente do numero da nota). */
    public String codigoNumerico = "";
    public OffsetDateTime dataEmissao;
    /** Somente NF-e: data/hora de saida (null = nao informa). */
    public OffsetDateTime dataSaida;
    public String naturezaOperacao = "VENDA DE MERCADORIA";
    /** 0 = entrada, 1 = saida. */
    public int tipoOperacao = 1;
    /** 1 = normal, 2 = complementar, 3 = ajuste, 4 = devolucao. */
    public int finalidade = 1;
    /** 0 = normal, 1 = consumidor final. */
    public int consumidorFinal = 1;
    /** 1 = presencial, 2 = internet, 3 = teleatendimento, 4 = entrega a domicilio (NFC-e), 9 = outros. */
    public int indicadorPresenca = 1;
    /** NF-e referenciadas (NFref/refNFe, 44 digitos). Obrigatorio na devolucao (finalidade 4): a nota de compra. */
    public final List<String> chavesReferenciadas = new ArrayList<>();

    // ---- Destinatario (null = NFC-e sem identificacao) ----
    public Destinatario destinatario;

    // ---- Itens ----
    public final List<Item> itens = new ArrayList<>();

    // ---- Transporte ----
    /** 0 emitente, 1 destinatario, 2 terceiros, 3 proprio remetente, 4 proprio destinatario, 9 sem frete. */
    public int modalidadeFrete = 9;
    public Transportadora transportadora;
    public String veiculoPlaca = "";
    public String veiculoUf = "";
    public final List<Volume> volumes = new ArrayList<>();

    // ---- Cobranca (somente NF-e) ----
    public String faturaNumero = "";
    public final List<Duplicata> duplicatas = new ArrayList<>();

    // ---- Pagamento ----
    public final List<Pagamento> pagamentos = new ArrayList<>();
    public BigDecimal troco = BigDecimal.ZERO;

    // ---- Informacoes adicionais ----
    public String informacoesComplementares = "";
    public String informacoesFisco = "";

    public static class Destinatario {
        public String cpfCnpj = "";
        public String nome = "";
        /** 1 = contribuinte com IE, 2 = isento, 9 = nao contribuinte. */
        public int indicadorIe = 9;
        public String ie = "";
        public String email = "";
        public String telefone = "";
        /** Endereco: obrigatorio na NF-e; na NFC-e pode ficar em branco. */
        public String logradouro = "";
        public String numero = "";
        public String complemento = "";
        public String bairro = "";
        public String codigoMunicipio = "";
        public String municipio = "";
        public String uf = "";
        public String cep = "";

        public boolean temEndereco() {
            return !logradouro.trim().isEmpty() && !municipio.trim().isEmpty() && !uf.trim().isEmpty();
        }
    }

    public static class Item {
        public String codigo = "";
        public String descricao = "";
        public String ncm = "";
        public String cest = "";
        public String cfop = "";
        public String unidade = "UN";
        public BigDecimal quantidade = BigDecimal.ZERO;
        public BigDecimal valorUnitario = BigDecimal.ZERO;
        public BigDecimal valorTotal = BigDecimal.ZERO;
        /** CST (regime normal, 2 digitos) ou CSOSN (Simples, 3 digitos) do ICMS. */
        public String cstIcms = "";
        public String origem = "0";
        public BigDecimal aliquotaIcms = BigDecimal.ZERO;
        public String cstPis = "";
        public String cstCofins = "";
        public String informacaoAdicional = "";
        /** produtos.controle (usado para achar o ST retido na ultima nota de entrada). */
        public int idProduto;
        /** ICMS-ST retido anteriormente (CST 60 / CSOSN 500). Null = nao informado (ver StRetido). */
        public BigDecimal vBCSTRet, pST, vICMSSubstituto, vICMSSTRet;
        public BigDecimal vBCFCPSTRet, pFCPSTRet, vFCPSTRet;

        // ---- Devolucao (CSOSN 900): impostos da nota de origem, proporcionais a quantidade devolvida.
        //      Null / zero = nao destaca (CSOSN 900 sem valores, como antes).
        /** ICMS proprio destacado: base, aliquota e valor. */
        public BigDecimal vBCIcms, pIcmsDestaque, vIcmsDestaque;
        /** ICMS-ST: MVA (opcional), base, aliquota e valor. */
        public BigDecimal pMVAST, vBCST, pICMSST, vICMSST;
        /** IPI devolvido (impostoDevol): percentual da mercadoria devolvida e valor do IPI. */
        public BigDecimal pDevol, vIPIDevol;
    }

    public static class Transportadora {
        public String cpfCnpj = "";
        public String nome = "";
        public String ie = "";
        public String endereco = "";
        public String municipio = "";
        public String uf = "";
    }

    public static class Volume {
        public int quantidade;
        public String especie = "";
        public String marca = "";
        public BigDecimal pesoLiquido = BigDecimal.ZERO;
        public BigDecimal pesoBruto = BigDecimal.ZERO;
    }

    public static class Duplicata {
        public String numero = "";
        public LocalDate vencimento;
        public BigDecimal valor = BigDecimal.ZERO;

        public Duplicata() { }

        public Duplicata(String numero, LocalDate vencimento, BigDecimal valor) {
            this.numero = numero;
            this.vencimento = vencimento;
            this.valor = valor;
        }
    }

    public static class Pagamento {
        /** 0 = a vista, 1 = a prazo, -1 = nao informa. */
        public int indicador = -1;
        /** tPag: 01 dinheiro, 03 credito, 04 debito, 05 credito loja, 15 boleto, 17 PIX, 90 sem pagamento, 99 outros. */
        public String forma = "01";
        /** Obrigatorio quando forma = 99. */
        public String descricao = "";
        public BigDecimal valor = BigDecimal.ZERO;

        public Pagamento() { }

        public Pagamento(int indicador, String forma, String descricao, BigDecimal valor) {
            this.indicador = indicador;
            this.forma = forma;
            this.descricao = descricao == null ? "" : descricao;
            this.valor = valor;
        }
    }

    public boolean isNfce() {
        return "65".equals(modelo);
    }

    public BigDecimal totalProdutos() {
        BigDecimal t = BigDecimal.ZERO;
        for (Item it : itens) t = t.add(it.valorTotal);
        return t;
    }
}
