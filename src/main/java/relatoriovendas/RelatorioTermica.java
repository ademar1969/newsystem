package relatoriovendas;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Qualquer RelatorioTabela em linhas de texto para a impressora termica (bobina 48/42/32 colunas):
 * titulo e filtros; grupos entre "==="; cada linha com a descricao e, embaixo, os valores alinhados a direita;
 * totais destacados; e o quadro de resumo no fim.
 */
public final class RelatorioTermica {

    private RelatorioTermica() { }

    public static List<String> linhas(RelatorioTabela r, int col, String usuario) {
        List<String> l = new ArrayList<>();
        l.add(centro(r.titulo, col));
        if (!RelatorioTabela.nv(r.subtitulo).isEmpty()) l.add(centro(r.subtitulo, col));
        l.add(centro(new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date()) + (usuario == null ? "" : " - " + usuario), col));
        for (String f : r.filtros) l.add(f);
        l.add(repetir('=', col));
        for (RelatorioTabela.Linha x : r.linhas) {
            String desc = x.celulas.length == 0 ? "" : x.celulas[0].trim();
            StringBuilder vals = new StringBuilder();
            for (int i = 1; i < x.celulas.length; i++) {
                String v = x.celulas[i] == null ? "" : x.celulas[i].trim();
                if (!v.isEmpty()) vals.append(vals.length() == 0 ? "" : "  ").append(v);
            }
            switch (x.tipo) {
                case GRUPO:
                    l.add("");
                    l.add("== " + desc + " ==");
                    break;
                case SUBTOTAL:
                    l.add(repetir('-', col));
                    l.add(desc);
                    if (vals.length() > 0) l.add(direita(vals.toString(), col));
                    break;
                case TOTAL:
                    l.add(repetir('=', col));
                    l.add(desc);
                    if (vals.length() > 0) l.add(direita(vals.toString(), col));
                    l.add(repetir('=', col));
                    break;
                default:
                    int recuo = x.celulas.length == 0 ? 0 : x.celulas[0].length() - x.celulas[0].replaceAll("^\\s+", "").length();
                    String pre = recuo >= 6 ? "    " : recuo > 0 ? "  " : "";
                    l.add(pre + (x.alerta ? "* " : "") + desc);
                    if (vals.length() > 0) l.add(direita(vals.toString(), col));
            }
        }
        if (!r.resumo.isEmpty()) {
            l.add("");
            l.add(centro("RESUMO", col));
            l.add(repetir('-', col));
            for (String[] kv : r.resumo) {
                String rot = kv[0].startsWith("=") ? kv[0].substring(1).trim() : kv[0];
                String v = kv.length > 1 ? kv[1] : "";
                if (rot.length() + v.length() + 1 <= col) l.add(rot + repetir(' ', col - rot.length() - v.length()) + v);
                else { l.add(rot); l.add(direita(v, col)); }
            }
        }
        boolean temAlerta = false;
        for (RelatorioTabela.Linha x : r.linhas) temAlerta |= x.alerta;
        if (temAlerta) l.add("* = destaque (no PDF sai em vermelho)");
        List<String> semAcento = new ArrayList<>();
        for (String s : l) {
            s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("\\s+$", "");
            String recuo = s.replaceAll("^(\\s*).*$", "$1");
            if (recuo.length() > 8) recuo = "    ";
            while (s.length() > col) {          // quebra no ultimo espaco que cabe
                int corte = s.lastIndexOf(' ', col);
                if (corte <= recuo.length()) corte = col;
                semAcento.add(s.substring(0, corte).replaceAll("\\s+$", ""));
                s = recuo + s.substring(corte).trim();
            }
            semAcento.add(s);
        }
        return semAcento;
    }

    private static String centro(String s, int col) {
        s = s == null ? "" : s.trim();
        return s.length() >= col ? s : repetir(' ', (col - s.length()) / 2) + s;
    }

    private static String direita(String s, int col) {
        return s.length() >= col ? s : repetir(' ', col - s.length()) + s;
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
