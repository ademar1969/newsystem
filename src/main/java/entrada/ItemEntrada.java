package entrada;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Um item da nota de entrada e o vinculo com o produto da base. */
public class ItemEntrada {

    public enum Acao {
        VINCULAR("Vincular"), CADASTRAR("Cadastrar novo"), IGNORAR("Ignorar");
        private final String texto;
        Acao(String t) { texto = t; }
        @Override public String toString() { return texto; }
    }

    public int numeroItem;
    public String codigoFornecedor = "";
    public String descricao = "";
    public String ean = "";
    public String ncm = "";
    public String cest = "";
    public String cfop = "";
    public String unidade = "UN";
    public BigDecimal quantidade = BigDecimal.ZERO;
    public BigDecimal valorUnitario = BigDecimal.ZERO;
    public BigDecimal valorTotal = BigDecimal.ZERO;
    // Rateios que entram no custo
    public BigDecimal valorIpi = BigDecimal.ZERO;
    public BigDecimal valorSt = BigDecimal.ZERO;
    public BigDecimal valorFrete = BigDecimal.ZERO;
    public BigDecimal valorSeguro = BigDecimal.ZERO;
    public BigDecimal valorOutros = BigDecimal.ZERO;
    public BigDecimal valorDesconto = BigDecimal.ZERO;

    /** Quantas unidades de estoque vem em 1 unidade da nota (ex.: CX com 12 = 12). */
    public BigDecimal fator = BigDecimal.ONE;

    // Vinculo
    public ProdutoBase produto;          // null = sem vinculo
    public double similaridade;          // 0..1
    public String origemVinculo = "";    // VINCULO SALVO, EAN, DESCRICAO, MANUAL
    public Acao acao = Acao.VINCULAR;

    /** Quantidade que entra no estoque = quantidade da nota x fator. */
    public BigDecimal quantidadeEstoque() {
        return quantidade.multiply(fator);
    }

    /** Custo total do item: produtos + IPI + ST + frete + seguro + outras - desconto. */
    public BigDecimal custoTotal() {
        return valorTotal.add(valorIpi).add(valorSt).add(valorFrete).add(valorSeguro)
                .add(valorOutros).subtract(valorDesconto);
    }

    /** Unidade usada no cadastro de produto novo: com fator diferente de 1 vira UN. */
    public String unidadeEstoque() {
        return fator.compareTo(BigDecimal.ONE) == 0 ? unidade : "UN";
    }

    /** Custo por unidade de estoque. */
    public BigDecimal custoUnitarioEstoque() {
        BigDecimal q = quantidadeEstoque();
        if (q.signum() <= 0) return BigDecimal.ZERO;
        return custoTotal().divide(q, 4, RoundingMode.HALF_UP);
    }
}
