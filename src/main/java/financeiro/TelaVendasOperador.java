package financeiro;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class TelaVendasOperador {
    private TelaVendasOperador() { }

    static String pct(BigDecimal v, BigDecimal t) {
        if (t == null || t.signum() == 0) return "";
        return v.multiply(BigDecimal.valueOf(100)).divide(t, 1, RoundingMode.HALF_UP).toString().replace('.', ',') + "%";
    }
}
