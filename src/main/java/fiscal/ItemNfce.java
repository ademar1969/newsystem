package fiscal;

import java.math.BigDecimal;

/** Um item da pre-venda com os dados fiscais do produto. */
public class ItemNfce {
    public int idPreVenda;
    public long codProduto;
    public String descricao;
    public String unidade;
    public BigDecimal quantidade;
    public BigDecimal valorUnitario;
    public BigDecimal valorTotal;
    public String ncm;
    public String cfop;
    public boolean produtoCadastrado;
    /** produtos.controle do produto encontrado (0 = nao encontrado). */
    public int idProduto;
    /** produtos.codigo_produto (o "codigo" do cadastro) - e o que sai na nota/cupom. */
    public String codigoProdutoCadastro = "";
    /** 1.23.0: texto do item na nota (infAdProd), ex.: codigo do produto no cliente. */
    public String informacaoAdicional = "";
    /** 1.31.4: BRINDE / BONIFICADO / TROCA / CONSIGNADO (item sem valor: nao vai na nota, so na observacao). */
    public String tipoEspecial = "";

    /** Codigo impresso na nota e no cupom (cProd): o codigo do cadastro; sem ele, o codigo gravado na venda. */
    public String codigoNota() {
        String c = codigoProdutoCadastro == null ? "" : codigoProdutoCadastro.trim();
        if (!c.isEmpty() && !"0".equals(c)) return c;
        return String.valueOf(codProduto);
    }
}
