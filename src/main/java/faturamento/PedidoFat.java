package faturamento;

import java.math.BigDecimal;
import java.sql.Timestamp;

/** Um pedido (tabela vendas) visto pelo Modulo Faturamento. */
public class PedidoFat {

    /** Situacao financeira calculada a partir do crediario_movimento. */
    public enum SituacaoFinanceira {
        A_RECEBER("A receber"),
        PARCIAL("Pago parcial"),
        QUITADO("Quitado"),
        A_VISTA("Pago a vista");

        public final String descricao;
        SituacaoFinanceira(String d) { this.descricao = d; }
    }

    public long idVenda;
    public Timestamp data;
    public int idCliente;
    public String nomeCliente = "";
    public BigDecimal valorTotal = BigDecimal.ZERO;
    public String formaPagamento = "";
    public boolean crediario;
    public String usuario = "";

    /** Quanto deste pedido ja foi pago (rateio dos pagamentos do crediario, do mais antigo para o mais novo). */
    public BigDecimal valorPago = BigDecimal.ZERO;
    public SituacaoFinanceira situacao = SituacaoFinanceira.A_RECEBER;

    /** Documento fiscal ja ligado ao pedido (vazio = nenhum). Ex.: "NFC-e 1520", "NF-e 88 (Faturamento)". */
    public String documento = "";
    /** true quando o documento impede faturar de novo (autorizado ou aguardando conferencia). */
    public boolean bloqueado;

    public boolean temDocumento() { return documento != null && !documento.isEmpty(); }

    public BigDecimal saldoDevedor() {
        BigDecimal s = valorTotal.subtract(valorPago);
        return s.signum() < 0 ? BigDecimal.ZERO : s;
    }
}
