package consulta;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Leitor JSON completo e pequeno: objeto -> Map, lista -> List, texto/numero -> String. */
final class LeitorJson {
    private final String s;
    private int i;

    LeitorJson(String s) { this.s = s; }

    Object ler() throws IOException {
        espacos();
        Object v = valor();
        return v;
    }

    private Object valor() throws IOException {
        espacos();
        if (i >= s.length()) throw new IOException("JSON incompleto");
        char c = s.charAt(i);
        if (c == '{') return objeto();
        if (c == '[') return lista();
        if (c == '"') return texto();
        int ini = i;
        while (i < s.length() && ",}] \t\r\n".indexOf(s.charAt(i)) < 0) i++;
        String t = s.substring(ini, i);
        if (t.isEmpty()) throw new IOException("JSON inválido na posição " + ini);
        return "null".equals(t) ? null : t;
    }

    private Map<String, Object> objeto() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        i++;
        espacos();
        if (i < s.length() && s.charAt(i) == '}') { i++; return m; }
        while (true) {
            espacos();
            String k = texto();
            espacos();
            if (i >= s.length() || s.charAt(i) != ':') throw new IOException("JSON inválido: esperado ':'");
            i++;
            m.put(k, valor());
            espacos();
            if (i >= s.length()) throw new IOException("JSON incompleto");
            char c = s.charAt(i++);
            if (c == '}') return m;
            if (c != ',') throw new IOException("JSON inválido: esperado ',' ou '}'");
        }
    }

    private List<Object> lista() throws IOException {
        List<Object> l = new ArrayList<>();
        i++;
        espacos();
        if (i < s.length() && s.charAt(i) == ']') { i++; return l; }
        while (true) {
            l.add(valor());
            espacos();
            if (i >= s.length()) throw new IOException("JSON incompleto");
            char c = s.charAt(i++);
            if (c == ']') return l;
            if (c != ',') throw new IOException("JSON inválido: esperado ',' ou ']'");
        }
    }

    private String texto() throws IOException {
        if (i >= s.length() || s.charAt(i) != '"') throw new IOException("JSON inválido: esperado texto");
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c != '\\') { sb.append(c); continue; }
            if (i >= s.length()) break;
            char e = s.charAt(i++);
            switch (e) {
                case 'n': sb.append('\n'); break;
                case 'r': sb.append('\r'); break;
                case 't': sb.append('\t'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'u':
                    if (i + 4 > s.length()) throw new IOException("JSON incompleto");
                    sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                    break;
                default: sb.append(e);
            }
        }
        throw new IOException("JSON incompleto (texto sem fim)");
    }

    private void espacos() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        if (i == 0 && s.length() > 0 && s.charAt(0) == '\uFEFF') i++; // BOM
    }
}
