package faturamento;

import java.math.BigDecimal;

/** Um item de pedido (itens_venda) com os dados fiscais do cadastro de produtos. */
public class ItemFat {
    public long idVenda;
    /** Codigo gravado em itens_venda.codigo_produto (normalmente produtos.controle). */
    public String codigoProduto = "";
    /** produtos.controle encontrado (0 = produto nao encontrado no cadastro). */
    public int idProduto;
    public boolean produtoCadastrado;
    public String descricao = "";
    public String unidade = "UN";
    public BigDecimal quantidade = BigDecimal.ZERO;
    public BigDecimal valorUnitario = BigDecimal.ZERO;
    public BigDecimal valorTotal = BigDecimal.ZERO;
    public String ncm = "";
    public String cfopProduto = "";
    /** produtos.codigo_produto (o "codigo" do cadastro) - e o que sai na nota (cProd). */
    public String codigoProdutoCadastro = "";
    /** Observacao opcional do item na nota (ex.: CONSIGNADO, COM DEFEITO, TROCA, BRINDE) - vai em infAdProd. */
    public String observacao = "";

    /** Codigo impresso na nota: o codigo do cadastro; sem ele, o controle (ou o codigo gravado no pedido). */
    public String codigoNota() {
        String c = codigoProdutoCadastro == null ? "" : codigoProdutoCadastro.trim();
        if (!c.isEmpty() && !"0".equals(c)) return c;
        return produtoCadastrado ? String.valueOf(idProduto) : codigoProduto;
    }

    /** Copia (usada ao agrupar itens iguais de varios pedidos). */
    public ItemFat copia() {
        ItemFat c = new ItemFat();
        c.idVenda = idVenda;
        c.codigoProduto = codigoProduto;
        c.idProduto = idProduto;
        c.produtoCadastrado = produtoCadastrado;
        c.descricao = descricao;
        c.unidade = unidade;
        c.quantidade = quantidade;
        c.valorUnitario = valorUnitario;
        c.valorTotal = valorTotal;
        c.ncm = ncm;
        c.cfopProduto = cfopProduto;
        c.codigoProdutoCadastro = codigoProdutoCadastro;
        c.observacao = observacao;
        return c;
    }
}
