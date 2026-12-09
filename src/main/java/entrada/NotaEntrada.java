package entrada;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Cabecalho da nota de entrada lida do XML ou do PDF. */
public class NotaEntrada {
    public String origem = "";          // XML ou PDF
    public String chave = "";
    public String numero = "";
    public String serie = "";
    public String modelo = "55";
    public String dataEmissao = "";     // yyyy-MM-dd
    public String cnpjFornecedor = "";
    public String nomeFornecedor = "";
    public String ieFornecedor = "";
    public BigDecimal valorProdutos = BigDecimal.ZERO;
    public BigDecimal valorTotal = BigDecimal.ZERO;
    public BigDecimal valorFrete = BigDecimal.ZERO;
    public BigDecimal valorDesconto = BigDecimal.ZERO;
    public BigDecimal valorIpi = BigDecimal.ZERO;
    public BigDecimal valorSt = BigDecimal.ZERO;
    public final List<ItemEntrada> itens = new ArrayList<>();
    /** Avisos da leitura (principalmente do PDF). */
    public final List<String> avisos = new ArrayList<>();
    /** CNPJ do destinatario da NF-e (vazio no PDF). */
    public String cnpjDestinatario = "";
    /** 1.14.0: rotulo da filial cadastrada que recebeu a nota (vazio = esta loja). Entra no mesmo estoque. */
    public String lojaDestino = "";
}
