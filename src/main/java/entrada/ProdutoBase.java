package entrada;

import java.math.BigDecimal;

/** Produto da tabela produtos (dados usados na comparacao). */
public class ProdutoBase {
    public int controle;
    public long codigoProduto;
    public String ean = "";
    public String descricao = "";
    public String unidade = "";
    public String ncm = "";
    public BigDecimal custo = BigDecimal.ZERO;
    public BigDecimal saldo = BigDecimal.ZERO;

    /** Descricao normalizada (cache para a comparacao). */
    String normalizada;

    @Override
    public String toString() {
        return codigoProduto + " - " + descricao;
    }
}
