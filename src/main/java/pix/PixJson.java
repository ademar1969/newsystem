package pix;

/** Leitura / escrita minima de JSON para a API Pix (sem bibliotecas externas, compativel com Java 8). */
final class PixJson {

    private PixJson() { }

    /** Escapa texto para dentro de aspas JSON. */
    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < 0x20) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Valor do primeiro "campo" encontrado em qualquer nivel do JSON.
     * Texto -> sem aspas; numero/booleano -> literal; objeto/lista -> o bloco inteiro.
     * Retorna "" se nao encontrar.
     */
    static String valor(String json, String campo) {
        if (json == null || campo == null) return "";
        String alvo = "\"" + campo + "\"";
        int n = json.length();
        int de = 0;
        while (true) {
            int k = json.indexOf(alvo, de);
            if (k < 0) return "";
            int i = k + alvo.length();
            while (i < n && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= n || json.charAt(i) != ':') { de = k + 1; continue; }
            i++;
            while (i < n && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= n) return "";
            char c = json.charAt(i);
            if (c == '"') {
                StringBuilder sb = new StringBuilder();
                i++;
                while (i < n) {
                    char ch = json.charAt(i);
                    if (ch == '\\' && i + 1 < n) {
                        char e = json.charAt(i + 1);
                        if (e == 'n') sb.append('\n');
                        else if (e == 'r') sb.append('\r');
                        else if (e == 't') sb.append('\t');
                        else if (e == 'u' && i + 5 < n) {
                            try { sb.append((char) Integer.parseInt(json.substring(i + 2, i + 6), 16)); }
                            catch (NumberFormatException ex) { sb.append('?'); }
                            i += 6;
                            continue;
                        } else sb.append(e);
                        i += 2;
                        continue;
                    }
                    if (ch == '"') break;
                    sb.append(ch);
                    i++;
                }
                return sb.toString().trim();
            }
            if (c == '{' || c == '[') {
                int nivel = 0, ini = i;
                boolean emTexto = false;
                for (; i < n; i++) {
                    char ch = json.charAt(i);
                    if (emTexto) {
                        if (ch == '\\') i++;
                        else if (ch == '"') emTexto = false;
                        continue;
                    }
                    if (ch == '"') emTexto = true;
                    else if (ch == '{' || ch == '[') nivel++;
                    else if (ch == '}' || ch == ']') {
                        nivel--;
                        if (nivel == 0) return json.substring(ini, i + 1);
                    }
                }
                return json.substring(ini);
            }
            int ini = i;
            while (i < n && ",}] \r\n\t".indexOf(json.charAt(i)) < 0) i++;
            String v = json.substring(ini, i).trim();
            return "null".equals(v) ? "" : v;
        }
    }
}
