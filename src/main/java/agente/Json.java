package agente;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON minimo (sem bibliotecas): le para Map / List / String / BigDecimal / Boolean / null
 * e escreve Map / List / String / Number / Boolean / null.
 */
public final class Json {

    private Json() { }

    // ------------------------------------------------------------------ escrita

    public static String escrever(Object o) {
        StringBuilder sb = new StringBuilder();
        escrever(sb, o);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static void escrever(StringBuilder sb, Object o) {
        if (o == null) {
            sb.append("null");
        } else if (o instanceof String) {
            texto(sb, (String) o);
        } else if (o instanceof BigDecimal) {
            sb.append(((BigDecimal) o).stripTrailingZeros().toPlainString());
        } else if (o instanceof Double || o instanceof Float) {
            double d = ((Number) o).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
            else sb.append(BigDecimal.valueOf(d).stripTrailingZeros().toPlainString());
        } else if (o instanceof Number || o instanceof Boolean) {
            sb.append(o);
        } else if (o instanceof Map) {
            sb.append('{');
            boolean primeiro = true;
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) o).entrySet()) {
                if (!primeiro) sb.append(',');
                primeiro = false;
                texto(sb, String.valueOf(e.getKey()));
                sb.append(':');
                escrever(sb, e.getValue());
            }
            sb.append('}');
        } else if (o instanceof Collection) {
            sb.append('[');
            boolean primeiro = true;
            for (Object x : (Collection<Object>) o) {
                if (!primeiro) sb.append(',');
                primeiro = false;
                escrever(sb, x);
            }
            sb.append(']');
        } else if (o instanceof Object[]) {
            List<Object> l = new ArrayList<>();
            for (Object x : (Object[]) o) l.add(x);
            escrever(sb, l);
        } else {
            texto(sb, o.toString());
        }
    }

    private static void texto(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20 || c == ' ' || c == ' ') sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }

    /** Atalho para montar objetos: obj("a", 1, "b", "x"). */
    public static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    // ------------------------------------------------------------------ leitura

    public static Object ler(String s) {
        if (s == null || s.trim().isEmpty()) return new LinkedHashMap<String, Object>();
        Leitor l = new Leitor(s);
        Object o = l.valor();
        l.espacos();
        if (l.i < s.length()) throw new IllegalArgumentException("JSON invalido (sobra texto na posicao " + l.i + ")");
        return o;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> lerObjeto(String s) {
        Object o = ler(s);
        if (!(o instanceof Map)) throw new IllegalArgumentException("Esperado um objeto JSON.");
        return (Map<String, Object>) o;
    }

    private static final class Leitor {
        final String s;
        int i;

        Leitor(String s) { this.s = s; }

        void espacos() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

        Object valor() {
            espacos();
            if (i >= s.length()) throw new IllegalArgumentException("JSON incompleto");
            char c = s.charAt(i);
            if (c == '{') return objeto();
            if (c == '[') return lista();
            if (c == '"') return texto();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            return numero();
        }

        Map<String, Object> objeto() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            espacos();
            if (i < s.length() && s.charAt(i) == '}') { i++; return m; }
            while (true) {
                espacos();
                String k = texto();
                espacos();
                esperar(':');
                m.put(k, valor());
                espacos();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                esperar('}');
                return m;
            }
        }

        List<Object> lista() {
            List<Object> l = new ArrayList<>();
            i++;
            espacos();
            if (i < s.length() && s.charAt(i) == ']') { i++; return l; }
            while (true) {
                l.add(valor());
                espacos();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                esperar(']');
                return l;
            }
        }

        String texto() {
            esperar('"');
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (i >= s.length()) break;
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u':
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                            break;
                        default: sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Texto JSON sem fechar aspas");
        }

        BigDecimal numero() {
            int ini = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (ini == i) throw new IllegalArgumentException("JSON invalido na posicao " + i);
            return new BigDecimal(s.substring(ini, i));
        }

        void esperar(char c) {
            if (i >= s.length() || s.charAt(i) != c) throw new IllegalArgumentException("JSON invalido: esperado '" + c + "' na posicao " + i);
            i++;
        }
    }

    // ------------------------------------------------------------------ leitura de campos

    public static String str(Map<String, Object> m, String k) {
        Object o = m == null ? null : m.get(k);
        if (o == null) return "";
        if (o instanceof BigDecimal) return ((BigDecimal) o).stripTrailingZeros().toPlainString();
        return String.valueOf(o).trim();
    }

    public static BigDecimal num(Map<String, Object> m, String k) {
        Object o = m == null ? null : m.get(k);
        if (o instanceof BigDecimal) return (BigDecimal) o;
        if (o == null) return null;
        try {
            String t = String.valueOf(o).trim();
            if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
            return t.isEmpty() ? null : new BigDecimal(t);
        } catch (Exception e) {
            return null;
        }
    }

    public static int inteiro(Map<String, Object> m, String k, int padrao) {
        BigDecimal b = num(m, k);
        return b == null ? padrao : b.intValue();
    }

    public static boolean bool(Map<String, Object> m, String k) {
        Object o = m == null ? null : m.get(k);
        return Boolean.TRUE.equals(o) || "true".equalsIgnoreCase(String.valueOf(o)) || "1".equals(String.valueOf(o));
    }

    @SuppressWarnings("unchecked")
    public static List<Object> lista(Map<String, Object> m, String k) {
        Object o = m == null ? null : m.get(k);
        return o instanceof List ? (List<Object>) o : new ArrayList<>();
    }
}
