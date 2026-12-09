package financeiro;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Formatacao brasileira (1.234,56) e leitura de numeros digitados. */
public final class Fmt {

    private static final DecimalFormatSymbols BR = new DecimalFormatSymbols(new Locale("pt", "BR"));

    private Fmt() { }

    public static String moeda(BigDecimal v) {
        return new DecimalFormat("#,##0.00", BR).format(v == null ? BigDecimal.ZERO : v);
    }

    public static String reais(BigDecimal v) {
        return "R$ " + moeda(v);
    }

    public static String qtd(BigDecimal v) {
        return new DecimalFormat("#,##0.####", BR).format(v == null ? BigDecimal.ZERO : v);
    }

    public static String data(Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy").format(d);
    }

    public static String dataHora(Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(d);
    }

    /** Le "1.234,56", "1234,56" ou "1234.56". Retorna null se invalido. */
    public static BigDecimal ler(String s) {
        if (s == null) return null;
        String t = s.replace("R$", "").replace("%", "").trim();
        if (t.isEmpty()) return null;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try {
            return new BigDecimal(t);
        } catch (Exception e) {
            return null;
        }
    }

    public static BigDecimal lerOuZero(String s) {
        BigDecimal b = ler(s);
        return b == null ? BigDecimal.ZERO : b;
    }

    public static BigDecimal duas(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    public static String numeros(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }

    public static String vazio(String s) {
        return s == null ? "" : s.trim();
    }

    /** CPF 000.000.000-00 / CNPJ 00.000.000/0000-00 */
    public static String documento(String d) {
        String n = numeros(d);
        if (n.length() == 11) return n.replaceAll("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        if (n.length() == 14) return n.replaceAll("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return n;
    }
}
