package faturamento;

/** Leitura simples de "campo": valor em qualquer nivel de um JSON (sem bibliotecas, sem regex). */
final class JsonSimples {

    private JsonSimples() { }

    static String valor(String json, String campo) {
        if (json == null || campo == null) return "";
        String alvo = "\"" + campo + "\"";
        int n = json.length();
        int de = 0;
        while (true) {
            int k = indexOfIgnoreCase(json, alvo, de);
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
                        char esc = json.charAt(i + 1);
                        if (esc == 'n') sb.append('\n');
                        else if (esc == 'r') sb.append('\r');
                        else if (esc == 't') sb.append('\t');
                        else if (esc == 'u' && i + 5 < n) {
                            try { sb.append((char) Integer.parseInt(json.substring(i + 2, i + 6), 16)); }
                            catch (NumberFormatException e) { sb.append('?'); }
                            i += 6;
                            continue;
                        } else sb.append(esc);
                        i += 2;
                        continue;
                    }
                    if (ch == '"') break;
                    sb.append(ch);
                    i++;
                }
                return sb.toString().trim();
            }
            if (c == '[' || c == '{') {
                // devolve o bloco inteiro (ex.: lista de erros)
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
                    else if (ch == '[' || ch == '{') nivel++;
                    else if (ch == ']' || ch == '}') { nivel--; if (nivel == 0) { i++; break; } }
                }
                String bloco = json.substring(ini, Math.min(i, n)).trim();
                return bloco.equals("[]") || bloco.equals("{}") ? "" : bloco;
            }
            int ini = i;
            while (i < n && "{}[],".indexOf(json.charAt(i)) < 0 && !Character.isWhitespace(json.charAt(i))) i++;
            String token = json.substring(ini, i).trim();
            return "null".equalsIgnoreCase(token) ? "" : token;
        }
    }

    static String primeiro(String... valores) {
        for (String v : valores) if (v != null && !v.isEmpty()) return v;
        return "";
    }

    private static int indexOfIgnoreCase(String texto, String alvo, int de) {
        int max = texto.length() - alvo.length();
        for (int i = Math.max(0, de); i <= max; i++) {
            if (texto.regionMatches(true, i, alvo, 0, alvo.length())) return i;
        }
        return -1;
    }
}
