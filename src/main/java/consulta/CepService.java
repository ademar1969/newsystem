package consulta;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Consulta de endereco pelo CEP, com o codigo IBGE do municipio (obrigatorio na NF-e desde que o sistema
 * passou a emitir direto na SEFAZ, sem o BrasilNFe).
 *
 *  1. ViaCEP    (viacep.com.br)  - traz o codigo IBGE junto
 *  2. BrasilAPI (brasilapi.com.br) - reserva; o IBGE e procurado depois pelo nome da cidade
 *
 * Servicos publicos e gratuitos, sem cadastro. So leitura: quem chama decide o que gravar.
 */
public final class CepService {

    public static class Endereco {
        /** So numeros. */
        public String cep = "";
        public String logradouro = "";
        public String complemento = "";
        public String bairro = "";
        public String cidade = "";
        public String uf = "";
        /** Codigo IBGE do municipio (7 digitos) ou "" se a fonte nao informou. */
        public String ibge = "";
        public String fonte = "";

        @Override public String toString() {
            return logradouro + " - " + bairro + " - " + cidade + "/" + uf + (ibge.isEmpty() ? "" : " (IBGE " + ibge + ")");
        }
    }

    private CepService() { }

    /**
     * Endereco do CEP.
     * @throws Exception CEP invalido, inexistente ou sem internet (mensagem pronta para o usuario)
     */
    public static Endereco consultar(String cep) throws Exception {
        String c = cep == null ? "" : cep.replaceAll("[^0-9]", "");
        if (c.length() != 8) throw new Exception("O CEP precisa ter 8 números (informado: '" + (cep == null ? "" : cep.trim()) + "').");
        Exception erroVia;
        try {
            Endereco e = viaCep(c);
            if (e != null) return e;
            throw new Exception("CEP " + formatar(c) + " não encontrado nos Correios. Confira o número.");
        } catch (CepInexistente ex) {
            throw new Exception("CEP " + formatar(c) + " não existe. Confira o número.");
        } catch (Exception ex) {
            erroVia = ex;
        }
        try {
            Endereco e = brasilApi(c);
            if (e != null) return e;
        } catch (CepInexistente ex) {
            throw new Exception("CEP " + formatar(c) + " não existe. Confira o número.");
        } catch (Exception ignorado) { }
        throw new Exception("Não foi possível consultar o CEP " + formatar(c) + " na internet.\n" + erroVia.getMessage());
    }

    /** "13274-350" */
    public static String formatar(String cep) {
        String c = cep == null ? "" : cep.replaceAll("[^0-9]", "");
        return c.length() == 8 ? c.substring(0, 5) + "-" + c.substring(5) : c;
    }

    // ------------------------------------------------------------------

    private static class CepInexistente extends Exception { }

    private static Endereco viaCep(String c) throws Exception {
        Map<String, Object> j = json(System.getProperty("newsystem.viacep", "https://viacep.com.br/ws/") + c + "/json/");
        if (j == null) return null;
        if (j.containsKey("erro")) throw new CepInexistente();
        Endereco e = new Endereco();
        e.cep = c;
        e.logradouro = s(j, "logradouro");
        e.complemento = s(j, "complemento");
        e.bairro = s(j, "bairro");
        e.cidade = s(j, "localidade");
        e.uf = s(j, "uf").toUpperCase();
        e.ibge = s(j, "ibge").replaceAll("[^0-9]", "");
        if (e.ibge.length() != 7) e.ibge = "";
        e.fonte = "ViaCEP";
        return e.cidade.isEmpty() ? null : e;
    }

    private static Endereco brasilApi(String c) throws Exception {
        Map<String, Object> j;
        try {
            j = json(System.getProperty("newsystem.brasilapi.cep", "https://brasilapi.com.br/api/cep/v1/") + c);
        } catch (Http404 ex) {
            throw new CepInexistente();
        }
        if (j == null) return null;
        Endereco e = new Endereco();
        e.cep = c;
        e.logradouro = s(j, "street");
        e.bairro = s(j, "neighborhood");
        e.cidade = s(j, "city");
        e.uf = s(j, "state").toUpperCase();
        e.fonte = "BrasilAPI";
        if (e.cidade.isEmpty()) return null;
        e.ibge = fiscal.sefaz.MunicipioIbge.codigo(e.cidade, e.uf);
        return e;
    }

    private static class Http404 extends Exception { }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("Accept", "application/json");
            con.setRequestProperty("User-Agent", "NewSystem/1.0");
            int st = con.getResponseCode();
            if (st == 404) throw new Http404();
            if (st >= 400) throw new Exception("O serviço de CEP respondeu HTTP " + st + ".");
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) != -1) out.write(b, 0, n);
                Object o = new LeitorJson(new String(out.toByteArray(), StandardCharsets.UTF_8)).ler();
                return o instanceof Map ? (Map<String, Object>) o : null;
            }
        } catch (java.net.UnknownHostException ex) {
            throw new Exception("Sem acesso à internet (" + ex.getMessage() + ").");
        } catch (java.net.SocketTimeoutException ex) {
            throw new Exception("O serviço de CEP demorou para responder.");
        } finally {
            con.disconnect();
        }
    }

    private static String s(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }
}
