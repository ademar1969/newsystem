package financeiro;

import java.math.BigDecimal;
import java.util.Calendar;
import java.util.Date;

/**
 * Titulo do financeiro: uma parcela a PAGAR (fornecedor, despesa) ou a RECEBER (cliente).
 * Status gravado: ABERTO, PARCIAL (pago em parte), PAGO, CANCELADO. "Vencido" e calculado
 * (vencimento antes de hoje com saldo).
 */
public class Titulo {

    public static final String PAGAR = "P";
    public static final String RECEBER = "R";

    public static final String ABERTO = "ABERTO";
    public static final String PARCIAL = "PARCIAL";
    public static final String PAGO = "PAGO";
    public static final String CANCELADO = "CANCELADO";

    public static final String MANUAL = "MANUAL";
    public static final String NFE_ENTRADA = "NFE_ENTRADA";
    public static final String PRE_VENDA = "PRE_VENDA";
    /** Compra de uso e consumo / despesa lida de cupom, DANFE (PDF) ou XML (FI04). */
    public static final String DESPESA = "DESPESA";
    /** Credito com o fornecedor gerado por uma devolucao de compra (DV01). */
    public static final String DEVOLUCAO = "DEVOLUCAO";

    public static final String[] FORMAS = {"BOLETO", "PIX", "DINHEIRO", "TRANSFERENCIA", "CARTAO CREDITO", "CARTAO DEBITO",
            "CHEQUE", "DEBITO EM CONTA", "CREDIARIO", "OUTROS"};

    public int id;
    public String tipo = PAGAR;
    public String documento = "";
    public int parcela = 1;
    public int totalParcelas = 1;
    public int clienteId;
    public String cpfCnpj = "";
    public String pessoa = "";
    public String descricao = "";
    public String categoria = "";
    public Date emissao;
    public Date vencimento;
    public BigDecimal valor = BigDecimal.ZERO;
    public BigDecimal valorPago = BigDecimal.ZERO;
    /** Juros + multa - desconto ja recebidos/pagos nas baixas (informativo). */
    public BigDecimal acrescimos = BigDecimal.ZERO;
    public String status = ABERTO;
    public String forma = "";
    public String origem = MANUAL;
    public int origemId;
    public String observacao = "";
    public String usuario = "";
    public Date criadoEm;
    public Date ultimoPagamento;
    /** Plano de contas e centro de custo (0 = pela categoria / sem centro). */
    public int planoContaId;
    public int centroCustoId;

    public boolean pagar() { return PAGAR.equals(tipo); }

    public BigDecimal saldo() {
        if (CANCELADO.equals(status)) return BigDecimal.ZERO;
        BigDecimal s = valor.subtract(valorPago);
        return s.signum() < 0 ? BigDecimal.ZERO : s;
    }

    public boolean emAberto() { return ABERTO.equals(status) || PARCIAL.equals(status); }

    public boolean vencido() { return emAberto() && vencimento != null && vencimento.before(hoje()); }

    /** Dias de atraso (positivo) ou dias para vencer (negativo). */
    public int dias() {
        if (vencimento == null) return 0;
        long d = Math.round((hoje().getTime() - zerar(vencimento).getTime()) / 86_400_000.0);
        return (int) d;
    }

    public String parcelaTexto() { return totalParcelas > 1 ? parcela + "/" + totalParcelas : "única"; }

    /** Situacao para a tela: Vencido / Vence hoje / Em aberto / Parcial / Pago / Cancelado. */
    public String situacao() {
        if (CANCELADO.equals(status)) return "Cancelado";
        if (PAGO.equals(status)) return pagar() ? "Pago" : "Recebido";
        if (vencido()) return "Vencido";
        if (dias() == 0) return "Vence hoje";
        return PARCIAL.equals(status) ? (pagar() ? "Pago em parte" : "Recebido em parte") : "Em aberto";
    }

    public static Date hoje() { return zerar(new Date()); }

    public static Date zerar(Date d) {
        Calendar c = Calendar.getInstance();
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTime();
    }
}
