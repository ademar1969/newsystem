package estoque;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/** 1.10.0: regras e formatos da agenda dos equipamentos (entrega / evento / retirada). */
public final class DatasEquipamento {

    public static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Locale BR = new Locale("pt", "BR");

    private DatasEquipamento() { }

    /**
     * Retirada sugerida: o proximo dia util DEPOIS do evento. Evento na sexta, sabado ou domingo -> segunda-feira.
     * Sem evento: null.
     */
    public static LocalDate retiradaSugerida(LocalDate evento) {
        if (evento == null) return null;
        return proximoDiaUtil(evento.plusDays(1));
    }

    /** O proprio dia se for de segunda a sexta; sabado/domingo -> segunda. */
    public static LocalDate proximoDiaUtil(LocalDate d) {
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.plusDays(1);
        return d;
    }

    public static boolean fimDeSemana(LocalDate d) {
        return d != null && (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
    }

    public static String fmt(LocalDate d) { return d == null ? "-" : d.format(DIA); }

    public static String fmt(java.sql.Date d) { return d == null ? "-" : fmt(d.toLocalDate()); }

    /** "sábado", "segunda-feira"... */
    public static String diaDaSemana(LocalDate d) {
        return d == null ? "" : d.getDayOfWeek().getDisplayName(TextStyle.FULL, BR);
    }

    /** dd/mm/aaaa, dd/mm/aa, ddmmaaaa ou dd/mm (ano atual). Vazio = null; invalido = excecao. */
    public static LocalDate ler(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return null;
        String n = t.replaceAll("[^0-9]", "");
        int ano = LocalDate.now().getYear();
        if (n.length() == 4) return LocalDate.of(ano, Integer.parseInt(n.substring(2, 4)), Integer.parseInt(n.substring(0, 2)));
        if (n.length() == 6) return LocalDate.of(2000 + Integer.parseInt(n.substring(4)), Integer.parseInt(n.substring(2, 4)), Integer.parseInt(n.substring(0, 2)));
        if (n.length() == 8) return LocalDate.of(Integer.parseInt(n.substring(4)), Integer.parseInt(n.substring(2, 4)), Integer.parseInt(n.substring(0, 2)));
        String[] p = t.split("[/.-]");
        if (p.length == 2) return LocalDate.of(ano, Integer.parseInt(p[1].trim()), Integer.parseInt(p[0].trim()));
        if (p.length == 3) {
            int a = Integer.parseInt(p[2].trim());
            return LocalDate.of(a < 100 ? 2000 + a : a, Integer.parseInt(p[1].trim()), Integer.parseInt(p[0].trim()));
        }
        throw new IllegalArgumentException("Data inválida: " + t);
    }
}
