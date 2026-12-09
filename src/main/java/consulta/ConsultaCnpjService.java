package consulta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consulta os dados cadastrais de um CNPJ na base publica da Receita Federal.
 *
 * A Receita nao tem uma API aberta propria (o site oficial exige captcha); estas fontes publicam os
 * mesmos dados abertos do CNPJ da Receita. Sao tentadas nesta ordem, passando para a proxima se uma
 * estiver fora do ar ou limitando consultas:
 *   1. BrasilAPI    https://brasilapi.com.br/api/cnpj/v1/{cnpj}
 *   2. CNPJ.ws      https://publica.cnpj.ws/cnpj/{cnpj}      (tambem traz a Inscricao Estadual)
 *   3. ReceitaWS    https://receitaws.com.br/v1/cnpj/{cnpj}
 * Quando a fonte usada nao traz a IE, tenta buscar so a IE no CNPJ.ws (sem atrapalhar se falhar).
 *
 * Independente das telas: pode ser usado pela ficha do cliente, do fornecedor ou qualquer outra.
 */
public final class ConsultaCnpjService {

    /** CNPJ que nenhuma fonte encontrou (ou invalido). */
    public static class CnpjNaoEncontradoException extends IOException {
        public CnpjNaoEncontradoException(String msg) { super(msg); }
    }

    private static final Map<String, DadosCnpj> CACHE = new LinkedHashMap<String, DadosCnpj>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, DadosCnpj> e) { return size() > 50; }
    };

    private ConsultaCnpjService() { }

    // ------------------------------------------------------------------ validacao

    public static String digitos(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    public static boolean cnpjValido(String cnpj) {
        String c = digitos(cnpj);
        if (c.length() != 14 || c.matches("(\\d)\\1{13}")) return false;
        int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int s = 0;
        for (int i = 0; i < 12; i++) s += (c.charAt(i) - '0') * p1[i];
        int d1 = s % 11 < 2 ? 0 : 11 - s % 11;
        s = 0;
        for (int i = 0; i < 13; i++) s += (c.charAt(i) - '0') * p2[i];
        int d2 = s % 11 < 2 ? 0 : 11 - s % 11;
        return d1 == c.charAt(12) - '0' && d2 == c.charAt(13) - '0';
    }

    // ------------------------------------------------------------------ consulta

    /** Consulta o CNPJ (chamar fora da thread da tela: faz acesso a internet). */
    public static DadosCnpj consultar(String cnpjDigitado) throws IOException {
        String cnpj = digitos(cnpjDigitado);
        if (cnpj.length() != 14) throw new CnpjNaoEncontradoException("Informe um CNPJ com 14 números.");
        if (!cnpjValido(cnpj)) throw new CnpjNaoEncontradoException("CNPJ inválido: " + DadosCnpj.formatarCnpj(cnpj) + " (dígito verificador não confere).");
        synchronized (CACHE) {
            DadosCnpj c = CACHE.get(cnpj);
            if (c != null) return c;
        }

        List<String> falhas = new ArrayList<>();
        boolean naoEncontrado = false;
        DadosCnpj d = null;
        for (int fonte = 0; fonte < 3 && d == null; fonte++) {
            try {
                if (fonte == 0) d = brasilApi(cnpj);
                else if (fonte == 1) d = cnpjWs(cnpj);
                else d = receitaWs(cnpj);
            } catch (CnpjNaoEncontradoException e) {
                naoEncontrado = true;
                falhas.add(e.getMessage());
            } catch (Exception e) {
                falhas.add(nomeFonte(fonte) + ": " + e.getMessage());
            }
        }
        if (d == null) {
            if (naoEncontrado) throw new CnpjNaoEncontradoException("CNPJ " + DadosCnpj.formatarCnpj(cnpj) + " não encontrado na Receita Federal.");
            throw new IOException("Não foi possível consultar o CNPJ agora. Verifique a internet e tente de novo.\n\n"
                    + String.join("\n", falhas));
        }
        if (d.inscricaoEstadual.isEmpty() && !"CNPJ.ws".equals(d.fonte)) {
            try {
                DadosCnpj ie = cnpjWs(cnpj);
                d.inscricaoEstadual = ie.inscricaoEstadual;
                if (d.email.isEmpty()) d.email = ie.email;
            } catch (Exception ignorada) { /* IE e opcional */ }
        }
        synchronized (CACHE) { CACHE.put(cnpj, d); }
        return d;
    }

    private static String nomeFonte(int i) { return i == 0 ? "BrasilAPI" : i == 1 ? "CNPJ.ws" : "ReceitaWS"; }

    // ------------------------------------------------------------------ fontes

    static DadosCnpj brasilApi(String cnpj) throws IOException {
        Resposta r = get("https://brasilapi.com.br/api/cnpj/v1/" + cnpj);
        if (r.status == 404 || r.status == 400) throw new CnpjNaoEncontradoException("BrasilAPI: " + mensagem(r, "não encontrado"));
        exigirOk(r);
        return deBrasilApi(objeto(r.corpo));
    }

    static DadosCnpj deBrasilApi(Map<String, Object> j) throws IOException {
        DadosCnpj d = new DadosCnpj();
        d.fonte = "BrasilAPI";
        d.cnpj = digitos(s(j, "cnpj"));
        d.razaoSocial = s(j, "razao_social");
        d.nomeFantasia = s(j, "nome_fantasia");
        d.situacao = s(j, "descricao_situacao_cadastral");
        d.dataSituacao = data(s(j, "data_situacao_cadastral"));
        d.motivoSituacao = s(j, "descricao_motivo_situacao_cadastral");
        d.dataAbertura = data(s(j, "data_inicio_atividade"));
        d.naturezaJuridica = s(j, "natureza_juridica");
        d.porte = s(j, "porte");
        String cnae = s(j, "cnae_fiscal"), cnaeDesc = s(j, "cnae_fiscal_descricao");
        d.atividadePrincipal = cnaeDesc.isEmpty() ? cnae : (cnae.isEmpty() ? "" : cnae + " - ") + cnaeDesc;
        d.tipoLogradouro = s(j, "descricao_tipo_de_logradouro");
        d.logradouro = s(j, "logradouro");
        d.numero = s(j, "numero");
        d.complemento = s(j, "complemento");
        d.bairro = s(j, "bairro");
        d.cidade = s(j, "municipio");
        d.codigoIbge = digitos(s(j, "codigo_municipio_ibge"));
        d.uf = s(j, "uf").toUpperCase();
        d.cep = digitos(s(j, "cep"));
        d.telefone = telefone(s(j, "ddd_telefone_1"));
        d.telefone2 = telefone(s(j, "ddd_telefone_2"));
        d.email = s(j, "email").toLowerCase();
        d.optanteSimples = bool(j.get("opcao_pelo_simples"));
        d.mei = bool(j.get("opcao_pelo_mei"));
        Object qsa = j.get("qsa");
        if (qsa instanceof List) for (Object o : (List<?>) qsa) if (o instanceof Map) adicionar(d.socios, s(map(o), "nome_socio"));
        return validar(d);
    }

    static DadosCnpj cnpjWs(String cnpj) throws IOException {
        Resposta r = get("https://publica.cnpj.ws/cnpj/" + cnpj);
        if (r.status == 404 || r.status == 400) throw new CnpjNaoEncontradoException("CNPJ.ws: " + mensagem(r, "não encontrado"));
        exigirOk(r);
        return deCnpjWs(objeto(r.corpo));
    }

    static DadosCnpj deCnpjWs(Map<String, Object> j) throws IOException {
        DadosCnpj d = new DadosCnpj();
        d.fonte = "CNPJ.ws";
        Map<String, Object> e = map(j.get("estabelecimento"));
        d.cnpj = digitos(s(e, "cnpj"));
        d.razaoSocial = s(j, "razao_social");
        d.nomeFantasia = s(e, "nome_fantasia");
        d.situacao = s(e, "situacao_cadastral").toUpperCase();
        d.dataSituacao = data(s(e, "data_situacao_cadastral"));
        d.motivoSituacao = s(map(e.get("motivo_situacao_cadastral")), "descricao");
        d.dataAbertura = data(s(e, "data_inicio_atividade"));
        d.naturezaJuridica = s(map(j.get("natureza_juridica")), "descricao");
        d.porte = s(map(j.get("porte")), "descricao");
        Map<String, Object> at = map(e.get("atividade_principal"));
        String cod = s(at, "subclasse").isEmpty() ? s(at, "id") : s(at, "subclasse");
        d.atividadePrincipal = (cod.isEmpty() ? "" : cod + " - ") + s(at, "descricao");
        d.tipoLogradouro = s(e, "tipo_logradouro");
        d.logradouro = s(e, "logradouro");
        d.numero = s(e, "numero");
        d.complemento = s(e, "complemento");
        d.bairro = s(e, "bairro");
        Map<String, Object> cid = map(e.get("cidade"));
        d.cidade = s(cid, "nome");
        d.codigoIbge = digitos(s(cid, "ibge_id"));
        d.uf = s(map(e.get("estado")), "sigla").toUpperCase();
        d.cep = digitos(s(e, "cep"));
        d.telefone = telefone(s(e, "ddd1") + s(e, "telefone1"));
        d.telefone2 = telefone(s(e, "ddd2") + s(e, "telefone2"));
        d.email = s(e, "email").toLowerCase();
        Map<String, Object> simples = map(j.get("simples"));
        if (!simples.isEmpty()) {
            d.optanteSimples = bool(simples.get("simples"));
            d.mei = bool(simples.get("mei"));
        }
        Object ies = e.get("inscricoes_estaduais");
        if (ies instanceof List) {
            for (Object o : (List<?>) ies) {
                Map<String, Object> ie = map(o);
                if (Boolean.FALSE.equals(bool(ie.get("ativo")))) continue;
                String num = s(ie, "inscricao_estadual");
                String uf = s(map(ie.get("estado")), "sigla");
                if (num.isEmpty()) continue;
                if (d.inscricaoEstadual.isEmpty() || uf.equalsIgnoreCase(d.uf)) d.inscricaoEstadual = num;
                if (uf.equalsIgnoreCase(d.uf)) break;
            }
        }
        Object socios = j.get("socios");
        if (socios instanceof List) for (Object o : (List<?>) socios) adicionar(d.socios, s(map(o), "nome"));
        return validar(d);
    }

    static DadosCnpj receitaWs(String cnpj) throws IOException {
        Resposta r = get("https://receitaws.com.br/v1/cnpj/" + cnpj);
        exigirOk(r);
        Map<String, Object> j = objeto(r.corpo);
        if ("ERROR".equalsIgnoreCase(s(j, "status"))) {
            String m = s(j, "message");
            if (m.toLowerCase().contains("inv") || m.toLowerCase().contains("encontr") || m.toLowerCase().contains("rejeit"))
                throw new CnpjNaoEncontradoException("ReceitaWS: " + m);
            throw new IOException(m);
        }
        return deReceitaWs(j);
    }

    static DadosCnpj deReceitaWs(Map<String, Object> j) throws IOException {
        DadosCnpj d = new DadosCnpj();
        d.fonte = "ReceitaWS";
        d.cnpj = digitos(s(j, "cnpj"));
        d.razaoSocial = s(j, "nome");
        d.nomeFantasia = s(j, "fantasia");
        d.situacao = s(j, "situacao").toUpperCase();
        d.dataSituacao = data(s(j, "data_situacao"));
        d.motivoSituacao = s(j, "motivo_situacao");
        d.dataAbertura = data(s(j, "abertura"));
        d.naturezaJuridica = s(j, "natureza_juridica");
        d.porte = s(j, "porte");
        Object at = j.get("atividade_principal");
        if (at instanceof List && !((List<?>) at).isEmpty()) {
            Map<String, Object> a = map(((List<?>) at).get(0));
            d.atividadePrincipal = (s(a, "code").isEmpty() ? "" : s(a, "code") + " - ") + s(a, "text");
        }
        d.logradouro = s(j, "logradouro");
        d.numero = s(j, "numero");
        d.complemento = s(j, "complemento");
        d.bairro = s(j, "bairro");
        d.cidade = s(j, "municipio");
        d.uf = s(j, "uf").toUpperCase();
        d.cep = digitos(s(j, "cep"));
        String[] tels = s(j, "telefone").split("/");
        d.telefone = tels.length > 0 ? telefone(tels[0]) : "";
        d.telefone2 = tels.length > 1 ? telefone(tels[1]) : "";
        d.email = s(j, "email").toLowerCase();
        d.optanteSimples = bool(map(j.get("simples")).get("optante"));
        d.mei = bool(map(j.get("simei")).get("optante"));
        Object qsa = j.get("qsa");
        if (qsa instanceof List) for (Object o : (List<?>) qsa) adicionar(d.socios, s(map(o), "nome"));
        return validar(d);
    }

    private static DadosCnpj validar(DadosCnpj d) throws IOException {
        if (d.razaoSocial.isEmpty()) throw new IOException("resposta sem razão social");
        return d;
    }

    // ------------------------------------------------------------------ utilitarios de campos

    private static void adicionar(List<String> l, String v) { if (!v.isEmpty() && !l.contains(v)) l.add(v); }

    /** Texto do campo (null, "null" e numeros viram texto limpo). */
    static String s(Map<String, Object> m, String campo) {
        if (m == null) return "";
        Object v = m.get(campo);
        if (v == null || v instanceof Map || v instanceof List) return "";
        String t = String.valueOf(v).trim();
        if (t.endsWith(".0") && t.matches("\\d+\\.0")) t = t.substring(0, t.length() - 2);
        return "null".equalsIgnoreCase(t) ? "" : t.replaceAll("\\s+", " ");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<String, Object>(); }

    static Boolean bool(Object o) {
        if (o == null) return null;
        String t = String.valueOf(o).trim().toLowerCase();
        if (t.equals("true") || t.equals("sim") || t.equals("s") || t.equals("1")) return Boolean.TRUE;
        if (t.equals("false") || t.equals("nao") || t.equals("não") || t.equals("n") || t.equals("0")) return Boolean.FALSE;
        return null;
    }

    /** 2005-01-31 ou 31/01/2005 -> 31/01/2005 */
    static String data(String d) {
        if (d == null) return "";
        if (d.matches("\\d{4}-\\d{2}-\\d{2}.*")) return d.substring(8, 10) + "/" + d.substring(5, 7) + "/" + d.substring(0, 4);
        return d;
    }

    /** "1133334444" ou "(11) 3333-4444" -> "(11) 3333-4444". */
    static String telefone(String t) {
        String n = digitos(t);
        if (n.length() < 10) return t == null ? "" : t.trim();
        if (n.length() > 11) n = n.substring(n.length() - 11);
        String ddd = n.substring(0, 2), num = n.substring(2);
        return "(" + ddd + ") " + num.substring(0, num.length() - 4) + "-" + num.substring(num.length() - 4);
    }

    // ------------------------------------------------------------------ HTTP

    private static final class Resposta {
        final int status;
        final String corpo;
        Resposta(int status, String corpo) { this.status = status; this.corpo = corpo; }
    }

    private static Resposta get(String endereco) throws IOException {
        if (System.getProperty("java.net.useSystemProxies") == null) System.setProperty("java.net.useSystemProxies", "true");
        HttpURLConnection c = (HttpURLConnection) new URL(endereco).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "NewSystem/1.0 (Java)");
            int st = c.getResponseCode();
            InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
            String corpo = "";
            if (in != null) {
                try (InputStream i = in) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = i.read(buf)) > 0) out.write(buf, 0, n);
                    corpo = new String(out.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            return new Resposta(st, corpo);
        } catch (javax.net.ssl.SSLException e) {
            throw new IOException("falha de certificado/SSL", e);
        } catch (java.net.UnknownHostException e) {
            throw new IOException("sem internet ou site não encontrado", e);
        } catch (java.net.SocketTimeoutException e) {
            throw new IOException("tempo esgotado", e);
        } finally {
            c.disconnect();
        }
    }

    private static void exigirOk(Resposta r) throws IOException {
        if (r.status == 429) throw new IOException("muitas consultas seguidas, aguarde 1 minuto");
        if (r.status != 200) throw new IOException("HTTP " + r.status + (r.corpo.isEmpty() ? "" : " - " + mensagem(r, "")));
    }

    private static String mensagem(Resposta r, String padrao) {
        try {
            String m = s(objeto(r.corpo), "message");
            return m.isEmpty() ? padrao : m;
        } catch (Exception e) {
            return padrao;
        }
    }

    private static Map<String, Object> objeto(String json) throws IOException {
        Object o = new LeitorJson(json).ler();
        if (!(o instanceof Map)) throw new IOException("resposta em formato inesperado");
        return map(o);
    }
}
