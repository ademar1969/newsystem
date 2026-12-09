package fiscal.sefaz;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Codigo IBGE do municipio (7 digitos), obrigatorio no XML (cMun / cMunFG).
 *
 * A tabela "cadastro" guarda so o NOME da cidade. O codigo e procurado:
 *  1. no cache local  ~/.newsystem/ibge_UF.txt  (codigo;NOME)
 *  2. se nao houver cache, na API publica do IBGE (servicodados.ibge.gov.br), que e gravada no cache.
 * Nome comparado sem acentos, sem pontuacao e em maiusculas ("Sao Paulo" = "SÃO PAULO").
 */
public final class MunicipioIbge {

    private static final String API = System.getProperty("newsystem.ibge.api",
            "https://servicodados.ibge.gov.br/api/v1/localidades/estados/%s/municipios");
    private static final String API_RESERVA = System.getProperty("newsystem.ibge.reserva",
            "https://brasilapi.com.br/api/ibge/municipios/v1/%s");
    private static final Map<String, Map<String, String>> MEMORIA = new ConcurrentHashMap<>();
    /** UF cuja tabela nao pode ser baixada: nao tenta de novo por 10 minutos. */
    private static final Map<String, Long> FALHA = new ConcurrentHashMap<>();

    private MunicipioIbge() { }

    /** Codigo IBGE do municipio, ou "" se nao encontrar. */
    public static String codigo(String municipio, String uf) {
        if (municipio == null || uf == null) return "";
        String u = uf.trim().toUpperCase();
        if (!u.matches("[A-Z]{2}")) return "";
        Map<String, String> tabela = tabela(u);
        String c = tabela.get(normalizar(municipio));
        return c == null ? "" : c;
    }

    static String normalizar(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toUpperCase().replaceAll("[^A-Z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static synchronized Map<String, String> tabela(String uf) {
        Map<String, String> m = MEMORIA.get(uf);
        if (m != null && !m.isEmpty()) return m;
        m = new HashMap<>();
        File cache = arquivoCache(uf);
        try {
            if (cache.isFile()) {
                for (String linha : new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8).split("\n")) {
                    String[] p = linha.trim().split(";", 2);
                    if (p.length == 2 && p[0].matches("\\d{7}")) m.put(normalizar(p[1]), p[0]);
                }
            }
        } catch (Exception e) {
            System.err.println("[IBGE] Cache ilegivel " + cache + ": " + e);
        }
        Long falhou = FALHA.get(uf);
        boolean tentarInternet = falhou == null || System.currentTimeMillis() - falhou > 10 * 60 * 1000L;
        if (m.isEmpty() && tentarInternet) {
            try {
                String json = baixar(String.format(API, uf));
                StringBuilder conteudo = new StringBuilder();
                Matcher mt = Pattern.compile("\"id\"\\s*:\\s*(\\d{7})\\s*,\\s*\"nome\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                while (mt.find()) {
                    String nome = decodificar(mt.group(2));
                    m.put(normalizar(nome), mt.group(1));
                    conteudo.append(mt.group(1)).append(';').append(nome).append('\n');
                }
                if (!m.isEmpty()) {
                    cache.getParentFile().mkdirs();
                    Files.write(cache.toPath(), conteudo.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                System.err.println("[IBGE] Nao foi possivel baixar os municipios de " + uf + ": " + e);
            }
        }
        if (m.isEmpty() && tentarInternet) {
            // reserva: BrasilAPI (outro servidor; ajuda quando a rede bloqueia o site do IBGE)
            try {
                String json = baixar(String.format(API_RESERVA, uf));
                StringBuilder conteudo = new StringBuilder();
                Matcher a = Pattern.compile("\"nome\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"codigo_ibge\"\\s*:\\s*\"?(\\d{7})").matcher(json);
                while (a.find()) {
                    String nome = decodificar(a.group(1));
                    m.put(normalizar(nome), a.group(2));
                    conteudo.append(a.group(2)).append(';').append(nome).append('\n');
                }
                if (m.isEmpty()) {
                    Matcher b = Pattern.compile("\"codigo_ibge\"\\s*:\\s*\"?(\\d{7})\"?\\s*,\\s*\"nome\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                    while (b.find()) {
                        String nome = decodificar(b.group(2));
                        m.put(normalizar(nome), b.group(1));
                        conteudo.append(b.group(1)).append(';').append(nome).append('\n');
                    }
                }
                if (!m.isEmpty()) {
                    cache.getParentFile().mkdirs();
                    Files.write(cache.toPath(), conteudo.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                System.err.println("[IBGE] BrasilAPI tambem falhou para " + uf + ": " + e);
            }
        }
        if (!m.isEmpty()) { MEMORIA.put(uf, m); FALHA.remove(uf); }
        else if (tentarInternet) FALHA.put(uf, System.currentTimeMillis());
        return m;
    }

    private static File arquivoCache(String uf) {
        return new File(new File(System.getProperty("user.home"), ".newsystem"), "ibge_" + uf + ".txt");
    }

    private static String baixar(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            con.setConnectTimeout(10000);
            con.setReadTimeout(20000);
            con.setRequestProperty("Accept", "application/json");
            int status = con.getResponseCode();
            if (status >= 400) throw new Exception("HTTP " + status);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) != -1) out.write(b, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            con.disconnect();
        }
    }

    /** Converte escapes \\uXXXX do JSON. */
    private static String decodificar(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 5 < s.length() + 0 && s.charAt(i + 1) == 'u') {
                try {
                    b.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                    i += 5;
                    continue;
                } catch (Exception ignored) { }
            }
            b.append(c);
        }
        return b.toString();
    }
}
