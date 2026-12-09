package financeiro;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/** Divide um valor em parcelas: a diferenca dos centavos vai para a ultima parcela. */
public final class Parcelamento {

    public static class Parcela {
        public int numero;
        public Date vencimento;
        public BigDecimal valor;

        public Parcela(int numero, Date vencimento, BigDecimal valor) {
            this.numero = numero;
            this.vencimento = vencimento;
            this.valor = valor;
        }
    }

    private Parcelamento() { }

    /**
     * @param intervaloDias 0 = mensal (mesmo dia do mes; dia 31 vira o ultimo dia dos meses curtos)
     */
    public static List<Parcela> gerar(BigDecimal total, int quantidade, Date primeiroVencimento, int intervaloDias) {
        if (total == null || total.signum() <= 0) throw new IllegalArgumentException("Informe o valor.");
        if (quantidade < 1 || quantidade > 120) throw new IllegalArgumentException("Parcelas: de 1 a 120.");
        if (primeiroVencimento == null) throw new IllegalArgumentException("Informe o primeiro vencimento.");
        BigDecimal t = total.setScale(2, RoundingMode.HALF_UP);
        BigDecimal base = t.divide(BigDecimal.valueOf(quantidade), 2, RoundingMode.DOWN);
        List<Parcela> l = new ArrayList<>();
        Calendar c0 = Calendar.getInstance();
        c0.setTime(Titulo.zerar(primeiroVencimento));
        int dia = c0.get(Calendar.DAY_OF_MONTH);
        BigDecimal soma = BigDecimal.ZERO;
        for (int i = 0; i < quantidade; i++) {
            Calendar c = (Calendar) c0.clone();
            if (intervaloDias > 0) {
                c.add(Calendar.DAY_OF_MONTH, intervaloDias * i);
            } else {
                c.set(Calendar.DAY_OF_MONTH, 1);
                c.add(Calendar.MONTH, i);
                c.set(Calendar.DAY_OF_MONTH, Math.min(dia, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
            }
            BigDecimal v = i == quantidade - 1 ? t.subtract(soma) : base;
            soma = soma.add(v);
            l.add(new Parcela(i + 1, c.getTime(), v));
        }
        return l;
    }
}
