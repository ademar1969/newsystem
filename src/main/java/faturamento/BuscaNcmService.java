package faturamento;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Busca de NCM na web.
 *
 * Fonte principal: tabela oficial da Receita Federal / Siscomex (Portal Unico), baixada uma vez e
 * guardada em cache em ~/.newsystem/ncm_siscomex.json (renovada a cada 7 dias). A pesquisa e feita
 * localmente, sem acento e por todas as palavras, e so devolve NCMs de 8 digitos vigentes, com a
 * descricao completa (capitulo > posicao > subposicao > item).
 *
 * Fonte reserva: BrasilAPI (pesquisa online), usada se a tabela oficial nao puder ser baixada.
 */
final class BuscaNcmService {

    static final String URL_SISCOMEX = "https://portalunico.siscomex.gov.br/classif/api/publico/nomenclatura/download/json";
    static final String URL_BRASILAPI = "https://brasilapi.com.br/api/ncm/v1?search=";
    private static final long VALIDADE_CACHE_MS = 7L * 24 * 60 * 60 * 1000;
    private static final int LIMITE_RESULTADOS = 150;

    /** Um NCM de 8 digitos com sua descricao. */
    static final class Ncm {
        final String codigo;      // so numeros, 8 digitos
        final String descricao;   // descricao do proprio item
        final String caminho;     // descricao completa (hierarquia)
        final String item;        // descricao a partir da subposicao (o que diferencia um NCM do outro)
        final String posicao;     // descricao da posicao (4 digitos), o "grupo" do produto
        final String textoBusca;  // caminho normalizado (sem acento, minusculo)
        int pontos;

        Ncm(String codigo, String descricao, String caminho) {
            this(codigo, descricao, caminho, descricao, "");
        }

        Ncm(String codigo, String descricao, String caminho, String item, String posicao) {
            this.codigo = codigo;
            this.descricao = descricao;
            this.caminho = caminho;
            this.item = item;
            this.posicao = posicao;
            this.textoBusca = normalizar(caminho);
        }

        String codigoFormatado() { return formatar(codigo); }
    }

    /** Resultado de uma pesquisa: lista e de onde veio. */
    static final class Resultado {
        final List<Ncm> itens;
        final String origem;
        Resultado(List<Ncm> itens, String origem) { this.itens = itens; this.origem = origem; }
    }

    private static volatile List<Ncm> tabela;
    private static volatile String origemTabela = "";

    private BuscaNcmService() { }

    // ------------------------------------------------------------------ pesquisa

    static Resultado pesquisar(String consulta) throws IOException {
        String q = consulta == null ? "" : consulta.trim();
        if (q.isEmpty()) return new Resultado(Collections.<Ncm>emptyList(), "");

        IOException falhaOficial = null;
        try {
            List<Ncm> todos = carregarTabela();
            return new Resultado(filtrar(todos, q), origemTabela);
        } catch (IOException e) {
            falhaOficial = e;
        }
        try {
            return new Resultado(pesquisarBrasilApi(q), "BrasilAPI (tabela oficial indisponível)");
        } catch (IOException e2) {
            throw new IOException("Não foi possível consultar o NCM na internet.\n"
                    + "Tabela oficial (Siscomex): " + falhaOficial.getMessage() + "\n"
                    + "BrasilAPI: " + e2.getMessage(), e2);
        }
    }

    /** Filtra e ordena por relevancia. Consulta so com numeros = pesquisa pelo codigo. */
    static List<Ncm> filtrar(List<Ncm> todos, String consulta) {
        String digitos = consulta.replaceAll("[^0-9]", "");
        boolean porCodigo = !digitos.isEmpty() && consulta.replaceAll("[0-9.\\-\\s]", "").isEmpty();
        List<Ncm> saida = new ArrayList<>();
        if (porCodigo) {
            for (Ncm n : todos) if (n.codigo.startsWith(digitos)) saida.add(n);
            return saida.size() > LIMITE_RESULTADOS ? new ArrayList<>(saida.subList(0, LIMITE_RESULTADOS)) : saida;
        }

        List<String> palavras = palavrasChave(consulta);
        if (palavras.isEmpty()) return saida;
        for (Ncm n : todos) {
            String folha = normalizar(n.descricao);
            int achou = 0, pontos = 0;
            for (String p : palavras) {
                int peso = pesoPalavra(n.textoBusca, folha, p);
                if (peso > 0) { achou++; pontos += peso; }
            }
            if (achou == 0) continue;
            // quem tem todas as palavras vem primeiro; depois mais palavras; depois peso
            n.pontos = (achou == palavras.size() ? 100000 : 0) + achou * 1000 + pontos;
            saida.add(n);
        }
        Collections.sort(saida, (a, b) -> b.pontos != a.pontos ? b.pontos - a.pontos : a.codigo.compareTo(b.codigo));
        // se ha resultados com todas as palavras, nao mostra os que tem so uma (evita "lixo")
        if (palavras.size() > 1 && !saida.isEmpty() && saida.get(0).pontos >= 100000) {
            int corte = 0;
            while (corte < saida.size() && saida.get(corte).pontos >= 100000) corte++;
            if (corte >= 5) saida = new ArrayList<>(saida.subList(0, corte));
        }
        return saida.size() > LIMITE_RESULTADOS ? new ArrayList<>(saida.subList(0, LIMITE_RESULTADOS)) : saida;
    }

    private static int pesoPalavra(String texto, String folha, String p) {
        if (contemPalavra(folha, p)) return 30;
        if (contemPalavra(texto, p)) return 10;
        // plural/singular e radical (ex.: "parafusos" x "parafuso", "eletrico" x "eletricos")
        String radical = p.length() >= 6 ? p.substring(0, p.length() - 2) : p.endsWith("s") ? p.substring(0, p.length() - 1) : p;
        if (radical.length() >= 4 && !radical.equals(p)) {
            if (folha.contains(radical)) return 15;
            if (texto.contains(radical)) return 5;
        }
        return 0;
    }

    private static boolean contemPalavra(String texto, String p) {
        int i = texto.indexOf(p);
        while (i >= 0) {
            boolean ini = i == 0 || !Character.isLetterOrDigit(texto.charAt(i - 1));
            if (ini) return true; // aceita prefixo: "parafus" acha "parafusos"
            i = texto.indexOf(p, i + 1);
        }
        return false;
    }

    private static final Set<String> IGNORAR = new HashSet<>(Arrays.asList(
            "de", "da", "do", "das", "dos", "e", "em", "com", "para", "por", "sem", "a", "o", "as", "os", "um", "uma",
            "kit", "cx", "caixa", "pct", "pacote", "un", "und", "unid", "pc", "pcs", "peca", "pecas", "kg", "g", "gr",
            "ml", "lt", "l", "mm", "cm", "m", "mt", "pol", "tipo", "modelo", "mod", "ref", "cor", "novo", "nova",
            "branco", "branca", "preto", "preta", "azul", "verde", "vermelho", "vermelha", "amarelo", "amarela",
            "cinza", "marrom", "rosa", "grande", "pequeno", "pequena", "medio", "media", "c", "p", "x"));

    /** Nomes comuns no comercio x como a tabela oficial escreve. */
    private static final Map<String, String> SINONIMOS = new HashMap<>();
    static {
        String[][] s = {
                {"shampoo", "xampus"}, {"xampu", "xampus"}, {"condicionador", "capilares"}, {"creme", "cremes"},
                {"celular", "telefones"}, {"smartphone", "telefones"}, {"notebook", "portateis"}, {"laptop", "portateis"},
                {"tv", "televisao"}, {"televisor", "televisao"}, {"geladeira", "refrigeradores"}, {"freezer", "congeladores"},
                {"fogao", "fogoes"}, {"microondas", "micro-ondas"}, {"pneu", "pneumaticos"}, {"pneus", "pneumaticos"},
                {"refrigerante", "aguas"}, {"suco", "sucos"}, {"bolacha", "bolachas"}, {"biscoito", "bolachas"},
                {"chinelo", "calcados"}, {"tenis", "calcados"}, {"sapato", "calcados"}, {"bota", "calcados"},
                {"camiseta", "camisetas"}, {"camisa", "camisas"}, {"calca", "calcas"}, {"sabonete", "saboes"},
                {"detergente", "tensoativos"}, {"lampada", "lampadas"}, {"led", "diodos"}, {"tomada", "tomadas"},
                {"interruptor", "interruptores"}, {"fio", "fios"}, {"mangueira", "tubos"}, {"cano", "tubos"},
                {"torneira", "torneiras"}, {"registro", "torneiras"}, {"tinta", "tintas"}, {"verniz", "vernizes"},
                {"cola", "colas"}, {"fita", "fitas"}, {"prego", "pregos"}, {"bucha", "buchas"}, {"arruela", "anilhas"},
                {"porca", "porcas"}, {"broca", "brocas"}, {"martelo", "martelos"}, {"alicate", "alicates"},
                {"chave", "chaves"}, {"serra", "serras"}, {"lixadeira", "lixadeiras"},
                {"bateria", "acumuladores"}, {"pilha", "pilhas"}, {"carregador", "conversores"}, {"fone", "fones"},
                {"teclado", "teclados"}, {"impressora", "impressoras"},
                {"cerveja", "cervejas"}, {"vinho", "vinhos"}, {"acucar", "acucares"},
                {"feijao", "feijoes"}, {"oleo", "oleos"}, {"queijo", "queijos"}, {"carne", "carnes"},
                {"frango", "galos"}, {"remedio", "medicamentos"}, {"vitamina", "vitaminas"}, {"fralda", "fraldas"},
                {"absorvente", "absorventes"}, {"racao", "alimentacao de animais"}};
        for (String[] p : s) SINONIMOS.put(p[0], p[1]);
    }

    static List<String> palavrasChave(String consulta) {
        List<String> r = new ArrayList<>();
        for (String w : normalizar(consulta).split("[^a-z0-9]+")) {
            if (w.length() < 2 || IGNORAR.contains(w) || w.matches(".*\\d.*")) continue;
            if (w.length() < 3 && !SINONIMOS.containsKey(w)) continue;
            String sin = SINONIMOS.get(w);
            if (sin != null) w = sin.split(" ")[0];
            if (!r.contains(w)) r.add(w);
        }
        return r;
    }

    static String normalizar(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT);
    }

    static String formatar(String c) {
        if (c == null || c.length() != 8) return c;
        return c.substring(0, 4) + "." + c.substring(4, 6) + "." + c.substring(6);
    }

    // ------------------------------------------------------------------ tabela oficial (Siscomex)

    static List<Ncm> carregarTabela() throws IOException {
        List<Ncm> t = tabela;
        if (t != null) return t;
        synchronized (BuscaNcmService.class) {
            if (tabela != null) return tabela;
            File cache = arquivoCache();
            String json = null;
            boolean cacheValido = cache.isFile() && System.currentTimeMillis() - cache.lastModified() < VALIDADE_CACHE_MS;
            if (cacheValido) json = ler(cache);
            if (json == null) {
                try {
                    byte[] bytes = baixar(URL_SISCOMEX, 60000);
                    json = new String(bytes, StandardCharsets.UTF_8);
                    if (!json.contains("Nomenclaturas")) throw new IOException("resposta inesperada do Siscomex");
                    salvar(cache, bytes);
                } catch (IOException e) {
                    if (cache.isFile()) json = ler(cache); // usa o cache antigo
                    if (json == null) throw e;
                }
            }
            tabela = montar(json);
            String vigencia = JsonSimples.valor(json, "Data_Ultima_Atualizacao_NCM");
            origemTabela = "Tabela oficial NCM (Siscomex)" + (vigencia.isEmpty() ? "" : " — " + vigencia);
            return tabela;
        }
    }

    /** Monta a lista de NCMs de 8 digitos vigentes, com a descricao completa da hierarquia. */
    static List<Ncm> montar(String json) throws IOException {
        Object raiz = new LeitorJson(json).ler();
        if (!(raiz instanceof Map)) throw new IOException("tabela NCM em formato inesperado");
        Object lista = ((Map<?, ?>) raiz).get("Nomenclaturas");
        if (!(lista instanceof List)) throw new IOException("tabela NCM sem a lista Nomenclaturas");

        String hoje = new SimpleDateFormat("yyyyMMdd").format(new Date());
        Map<String, String> descPorCodigo = new HashMap<>();
        List<String[]> folhas = new ArrayList<>();
        for (Object o : (List<?>) lista) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            String cod = String.valueOf(m.get("Codigo")).replaceAll("[^0-9]", "");
            if (cod.isEmpty()) continue;
            if (!vigente(texto(m.get("Data_Inicio")), texto(m.get("Data_Fim")), hoje)) continue;
            String desc = limparDescricao(texto(m.get("Descricao")));
            descPorCodigo.put(cod, desc);
            if (cod.length() == 8) folhas.add(new String[]{cod, desc});
        }
        List<Ncm> r = new ArrayList<>(folhas.size());
        for (String[] f : folhas) {
            StringBuilder caminho = new StringBuilder();
            StringBuilder item = new StringBuilder();
            String posicao = "";
            for (int tam : new int[]{2, 4, 5, 6, 7}) {
                String pai = descPorCodigo.get(f[0].substring(0, tam));
                if (pai == null || pai.isEmpty()) continue;
                pai = semPontoFinal(pai);
                if (caminho.toString().endsWith(pai + " > ") || (tam >= 5 && pai.equals(semPontoFinal(f[1])))) continue; // "Outros > Outros"
                if (tam == 4) posicao = pai;
                if (tam >= 5) item.append(pai).append(" > ");
                caminho.append(pai).append(" > ");
            }
            caminho.append(f[1]);
            item.append(f[1]);
            r.add(new Ncm(f[0], f[1], caminho.toString(), item.toString(), posicao));
        }
        if (r.isEmpty()) throw new IOException("tabela NCM vazia");
        return r;
    }

    private static boolean vigente(String inicio, String fim, String hoje) {
        String i = dataAmd(inicio), f = dataAmd(fim);
        return (i.isEmpty() || i.compareTo(hoje) <= 0) && (f.isEmpty() || f.compareTo(hoje) >= 0);
    }

    /** dd/MM/yyyy ou yyyy-MM-dd -> yyyyMMdd */
    private static String dataAmd(String d) {
        if (d == null) return "";
        d = d.trim();
        if (d.matches("\\d{2}/\\d{2}/\\d{4}.*")) return d.substring(6, 10) + d.substring(3, 5) + d.substring(0, 2);
        if (d.matches("\\d{4}-\\d{2}-\\d{2}.*")) return d.substring(0, 4) + d.substring(5, 7) + d.substring(8, 10);
        return "";
    }

    private static String limparDescricao(String d) {
        String s = d.replaceAll("<[^>]*>", "").replaceAll("^[\\s\\-–]+", "").replaceAll("\\s+", " ").trim();
        return s;
    }

    private static String semPontoFinal(String s) {
        return s.replaceAll("[\\s.:;]+$", "");
    }

    private static String texto(Object o) { return o == null ? "" : String.valueOf(o); }

    private static File arquivoCache() {
        File dir = new File(System.getProperty("user.home"), ".newsystem");
        if (!dir.isDirectory()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        return new File(dir, "ncm_siscomex.json");
    }

    private static String ler(File f) {
        try { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
        catch (IOException e) { return null; }
    }

    private static void salvar(File f, byte[] bytes) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
        } catch (IOException e) {
            return; // sem cache, segue so em memoria
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }

    // ------------------------------------------------------------------ reserva: BrasilAPI

    static List<Ncm> pesquisarBrasilApi(String consulta) throws IOException {
        String q = consulta;
        List<String> palavras = palavrasChave(consulta);
        String digitos = consulta.replaceAll("[^0-9]", "");
        if (!digitos.isEmpty() && consulta.replaceAll("[0-9.\\-\\s]", "").isEmpty()) q = digitos;
        else if (!palavras.isEmpty()) q = palavras.get(0); // a API pesquisa por um termo
        String json = new String(baixar(URL_BRASILAPI + URLEncoder.encode(q, "UTF-8"), 20000), StandardCharsets.UTF_8);
        Object raiz = new LeitorJson(json).ler();
        if (!(raiz instanceof List)) throw new IOException("resposta inesperada da BrasilAPI");
        List<Ncm> todos = new ArrayList<>();
        for (Object o : (List<?>) raiz) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            String cod = texto(m.get("codigo")).replaceAll("[^0-9]", "");
            if (cod.length() != 8) continue;
            String desc = limparDescricao(texto(m.get("descricao")));
            todos.add(new Ncm(cod, desc, desc));
        }
        // reordena pelas demais palavras digitadas
        return palavras.size() > 1 ? filtrar(todos, consulta) : todos;
    }

    // ------------------------------------------------------------------ HTTP

    private static byte[] baixar(String endereco, int timeoutLeitura) throws IOException {
        if (System.getProperty("java.net.useSystemProxies") == null) System.setProperty("java.net.useSystemProxies", "true");
        HttpURLConnection c = (HttpURLConnection) new URL(endereco).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(timeoutLeitura);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "NewSystem/1.0 (Java)");
            int st = c.getResponseCode();
            if (st != 200) throw new IOException("HTTP " + st);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } catch (javax.net.ssl.SSLException e) {
            throw new IOException("falha de certificado/SSL (" + e.getMessage() + ")", e);
        } catch (java.net.UnknownHostException e) {
            throw new IOException("sem internet ou endereço não encontrado (" + e.getMessage() + ")", e);
        } catch (java.net.SocketTimeoutException e) {
            throw new IOException("tempo esgotado", e);
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ leitor JSON minimo

    /** Leitor JSON completo e pequeno: objeto -> Map, lista -> List, texto/numero -> String. */
    static final class LeitorJson {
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
}
