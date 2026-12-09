package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;

import java.math.BigDecimal;
import java.util.Date;

/**
 * Bem de consumo (cadastro BC01): material de uso e consumo da empresa - limpeza, escritorio, copa,
 * manutencao, embalagens de uso interno... SEPARADO dos produtos de venda (nao aparece na pre-venda,
 * nao sai em NF-e, nao mexe no estoque de mercadorias).
 */
public class BemConsumo {
    public int id;
    public String codigo = "";
    public String ean = "";
    public String descricao = "";
    public String unidade = "UN";
    public String ncm = "";
    public String categoria = "";
    public BigDecimal ultimoCusto = BigDecimal.ZERO;
    public BigDecimal saldo = BigDecimal.ZERO;
    public BigDecimal minimo = BigDecimal.ZERO;
    public String ultimoFornecedor = "";
    public Date ultimaCompra;
    public String observacao = "";
    public boolean ativo = true;

    @Override
    public String toString() { return codigo + " - " + descricao; }
}
