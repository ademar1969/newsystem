package financeiro;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Busca o endereco e o codigo IBGE do municipio pelo CEP (viacep.com.br). O codigo IBGE e obrigatorio na NF-e. */
public final class ViaCep {

    public static class Endereco {
        public String logradouro = "";
        public String bairro = "";
        public String municipio = "";
        public String uf = "";
        public String ibge = "";
    }

    private ViaCep() { }

    public static Endereco buscar(String cep) throws Exception {
        String c = Fmt.numeros(cep);
        if (c.length() != 8) throw new Exception("CEP deve ter 8 números.");
        HttpURLConnection con = (HttpURLConnection) new URL("https://viacep.com.br/ws/" + c + "/json/").openConnection();
        con.setConnectTimeout(8000);
        con.setReadTimeout(8000);
        int st = con.getResponseCode();
        if (st != 200) throw new Exception("ViaCEP respondeu HTTP " + st);
        String json;
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            json = new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
        if (json.contains("\"erro\"")) throw new Exception("CEP não encontrado.");
        Endereco e = new Endereco();
        e.logradouro = campo(json, "logradouro");
        e.bairro = campo(json, "bairro");
        e.municipio = campo(json, "localidade");
        e.uf = campo(json, "uf");
        e.ibge = campo(json, "ibge");
        return e;
    }

    static String campo(String json, String nome) {
        String alvo = "\"" + nome + "\"";
        int i = json.indexOf(alvo);
        if (i < 0) return "";
        i = json.indexOf(':', i);
        int a = json.indexOf('"', i + 1);
        if (a < 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int k = a + 1; k < json.length(); k++) {
            char ch = json.charAt(k);
            if (ch == '\\' && k + 1 < json.length()) {
                char e = json.charAt(++k);
                if (e == 'u' && k + 4 < json.length()) {
                    sb.append((char) Integer.parseInt(json.substring(k + 1, k + 5), 16));
                    k += 4;
                } else sb.append(e);
                continue;
            }
            if (ch == '"') break;
            sb.append(ch);
        }
        return sb.toString().trim();
    }
}
