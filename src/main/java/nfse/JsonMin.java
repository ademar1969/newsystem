package nfse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Leitor JSON minimo (objeto -> Map, lista -> List, texto, numero, true/false, null). Sem bibliotecas externas. */
public final class JsonMin {

    private final String s;
    private int i;

    private JsonMin(String s) { this.s = s; }

    public static Object ler(String texto) {
        JsonMin j = new JsonMin(texto);
        j.espacos();
        Object v = j.valor();
        return v;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> objeto(String texto) {
        Object o = ler(texto);
        if (!(o instanceof Map)) throw new IllegalArgumentException("Resposta não é um objeto JSON.");
        return (Map<String, Object>) o;
    }

    /** Texto de um campo (aceita caminho com ponto: "simples.optante"); "" se nao existir ou for null. */
    @SuppressWarnings("unchecked")
    public static String texto(Map<String, Object> m, String caminho) {
        Object o = m;
        for (String parte : caminho.split("\\.")) {
            if (!(o instanceof Map)) return "";
            o = ((Map<String, Object>) o).get(parte);
        }
        if (o == null) return "";
        if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        }
        return String.valueOf(o).trim();
    }

    private Object valor() {
        char c = s.charAt(i);
        if (c == '{') return objeto();
        if (c == '[') return lista();
        if (c == '"') return texto();
        if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
        if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
        if (s.startsWith("null", i)) { i += 4; return null; }
        int ini = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        if (ini == i) throw new IllegalArgumentException("JSON inválido na posição " + i);
        return Double.valueOf(s.substring(ini, i));
    }

    private Map<String, Object> objeto() {
        Map<String, Object> m = new LinkedHashMap<>();
        i++;
        espacos();
        if (s.charAt(i) == '}') { i++; return m; }
        while (true) {
            espacos();
            String k = texto();
            espacos();
            i++; // ':'
            espacos();
            m.put(k, valor());
            espacos();
            char c = s.charAt(i++);
            if (c == '}') return m;
        }
    }

    private List<Object> lista() {
        List<Object> l = new ArrayList<>();
        i++;
        espacos();
        if (s.charAt(i) == ']') { i++; return l; }
        while (true) {
            espacos();
            l.add(valor());
            espacos();
            char c = s.charAt(i++);
            if (c == ']') return l;
        }
    }

    private String texto() {
        StringBuilder sb = new StringBuilder();
        i++;
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: sb.append(e);
                }
            } else sb.append(c);
        }
    }

    private void espacos() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }
}
