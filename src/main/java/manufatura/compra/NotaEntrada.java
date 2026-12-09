package manufatura.compra;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Copiado do VendasNFe (1.34.0 - Manufatura: entrada de insumo por XML, PDF ou cupom).
 *
 *
 * NF-e recebida (emitida por um fornecedor contra o CNPJ da empresa): vem da consulta na SEFAZ
 * (Distribuicao DF-e) ou de um arquivo XML importado.
 *
 * Status do controle:
 *   RESUMO   - so o resumo da SEFAZ (falta manifestar e baixar o XML completo)
 *   XML      - XML completo baixado, pronto para dar entrada no estoque
 *   ESTOQUE  - entrada no estoque feita
 *   IGNORADA - nao vai dar entrada (ex.: nota de servico, devolucao, uso e consumo)
 */
public class NotaEntrada {

    public static final String RESUMO = "RESUMO";
    public static final String XML = "XML";
    public static final String ESTOQUE = "ESTOQUE";
    public static final String IGNORADA = "IGNORADA";

    /** Situacao da NF-e na SEFAZ. */
    public static final String AUTORIZADA = "AUTORIZADA";
    public static final String CANCELADA = "CANCELADA";
    public static final String DENEGADA = "DENEGADA";

    public int id;
    public String chave = "";
    public String nsu = "";
    public String cnpjEmitente = "";
    public String nomeEmitente = "";
    public String ieEmitente = "";
    public String ufEmitente = "";
    public String cnpjDestinatario = "";
    public int numero;
    public int serie;
    public Date dataEmissao;
    public BigDecimal valor = BigDecimal.ZERO;
    /** 0 = entrada, 1 = saida (na visao do emitente). */
    public String tipoNf = "1";
    public String naturezaOperacao = "";
    public String situacaoNfe = AUTORIZADA;
    public String status = RESUMO;
    /** CIENCIA, CONFIRMADA, DESCONHECIDA, NAO_REALIZADA (vazio = nao manifestada). */
    public String manifestacao = "";
    public String protocoloManifestacao = "";
    public Date dataManifestacao;
    /** SEFAZ ou ARQUIVO. */
    public String origem = "SEFAZ";
    public Date dataConsulta;
    public Date dataEntrada;
    public String usuarioEntrada = "";
    public String observacao = "";
    public String xml = "";
    public final List<Item> itens = new ArrayList<>();
    /** Duplicatas da cobranca (cobr/dup) - lidas do XML. */
    public final List<Duplicata> duplicatas = new ArrayList<>();

    public static class Duplicata {
        public String numero = "";
        public Date vencimento;
        public BigDecimal valor = BigDecimal.ZERO;
    }

    public boolean temXml() { return !xml.isEmpty() || XML.equals(status) || ESTOQUE.equals(status); }

    public String statusTexto() {
        switch (status) {
            case RESUMO: return "Só resumo";
            case XML: return "XML baixado";
            case ESTOQUE: return "Entrada no estoque";
            case IGNORADA: return "Ignorada";
            default: return status;
        }
    }

    /** Item da nota (produto do fornecedor) e o vinculo com o produto do sistema. */
    public static class Item {
        public int id;
        public int numero;
        public String codigo = "";
        public String ean = "";
        public String descricao = "";
        public String ncm = "";
        public String cest = "";
        public String cfop = "";
        public String unidade = "";
        public int origem;
        public BigDecimal quantidade = BigDecimal.ZERO;
        public BigDecimal valorUnitario = BigDecimal.ZERO;
        public BigDecimal valorTotal = BigDecimal.ZERO;
        /** Valor do item + IPI + ST + frete + seguro + outras - desconto (custo de aquisicao). */
        public BigDecimal valorCusto = BigDecimal.ZERO;
        // ---- vinculo com o cadastro
        public int produtoId;
        public String produtoTexto = "";
        /** Quantas unidades do sistema tem 1 unidade do fornecedor (ex.: CX com 12 = 12). */
        public BigDecimal fator = BigDecimal.ONE;
        public boolean lancar = true;
        /** FORNECEDOR (vinculo salvo), EAN (codigo de barras), MANUAL, NOVO (produto criado). */
        public String vinculo = "";
        public BigDecimal qtdEstoque = BigDecimal.ZERO;

        public BigDecimal quantidadeEstoque() {
            return quantidade.multiply(fator == null || fator.signum() <= 0 ? BigDecimal.ONE : fator);
        }

        /** EAN valido para procurar o produto (a nota traz "SEM GTIN" quando nao tem). */
        public boolean temEan() { return ean.matches("\\d{8,14}"); }
    }
}
