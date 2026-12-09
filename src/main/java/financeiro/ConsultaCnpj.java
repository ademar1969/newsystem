package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Consulta os dados publicos do CNPJ (base da Receita Federal) em servicos gratuitos, sem token:
 *   1. BrasilAPI  - https://brasilapi.com.br/api/cnpj/v1/{cnpj}
 *   2. ReceitaWS  - https://receitaws.com.br/v1/cnpj/{cnpj}  (reserva; limite de 3 consultas por minuto)
 * O codigo IBGE do municipio, quando nao vem, e buscado pelo CEP (ViaCEP).
 * A Inscricao Estadual NAO esta na Receita: vem da SEFAZ (consulta cadastro com o certificado).
 * Outro endereco pode ser forcado com -Dvendasnfe.cnpj.url=https://.../{cnpj}
 */
public final class ConsultaCnpj {

    public static class Dados {
        public String cnpj = "", razaoSocial = "", fantasia = "", situacao = "";
        public String logradouro = "", numero = "", complemento = "", bairro = "", municipio = "", ibge = "", uf = "", cep = "";
        public String telefone = "", email = "", cnae = "";
        /** null = nao informado pela fonte */
        public Boolean simples, mei;
        public String fonte = "";

        public boolean ativa() { return situacao.isEmpty() || situacao.toUpperCase().contains("ATIVA"); }

        /** CRT sugerido: 4 MEI, 1 Simples, 3 regime normal. */
        public String crtSugerido() {
            if (Boolean.TRUE.equals(mei)) return "4";
            if (Boolean.TRUE.equals(simples)) return "1";
            return "3";
        }
    }

    private ConsultaCnpj() { }

    public static Dados consultar(String cnpj) throws Exception {
        String c = Fmt.numeros(cnpj);
        if (!Documento.cnpjValido(c)) throw new Exception("CNPJ inválido: " + cnpj);
        List<String> erros = new ArrayList<>();
        String fixo = System.getProperty("vendasnfe.cnpj.url", "");
        String[] fontes = fixo.isEmpty()
                ? new String[]{"https://brasilapi.com.br/api/cnpj/v1/{cnpj}", "https://receitaws.com.br/v1/cnpj/{cnpj}"}
                : new String[]{fixo};
        for (String f : fontes) {
            String url = f.replace("{cnpj}", c);
            try {
                String json = get(url);
                Map<String, Object> m = Json.objeto(json);
                Dados d = m.containsKey("razao_social") ? brasilApi(m) : receitaWs(m);
                d.cnpj = c;
                d.fonte = new URL(url).getHost();
                if (d.ibge.length() != 7 && d.cep.length() == 8) {
                    try {
                        ViaCep.Endereco e = ViaCep.buscar(d.cep);
                        d.ibge = e.ibge;
                        if (d.municipio.isEmpty()) d.municipio = e.municipio;
                    } catch (Exception ignorado) { }
                }
                return d;
            } catch (Exception e) {
                erros.add(new URL(url).getHost() + ": " + e.getMessage());
            }
        }
        throw new Exception("Não foi possível consultar o CNPJ:\n" + String.join("\n", erros));
    }

    private static Dados brasilApi(Map<String, Object> m) {
        Dados d = new Dados();
        d.razaoSocial = Json.texto(m, "razao_social");
        d.fantasia = Json.texto(m, "nome_fantasia");
        d.situacao = Json.texto(m, "descricao_situacao_cadastral");
        String tipo = Json.texto(m, "descricao_tipo_de_logradouro");
        String lgr = Json.texto(m, "logradouro");
        d.logradouro = !tipo.isEmpty() && !lgr.toUpperCase().startsWith(tipo.toUpperCase()) ? tipo + " " + lgr : lgr;
        d.numero = Json.texto(m, "numero");
        d.complemento = Json.texto(m, "complemento");
        d.bairro = Json.texto(m, "bairro");
        d.municipio = Json.texto(m, "municipio");
        d.ibge = Fmt.numeros(Json.texto(m, "codigo_municipio_ibge"));
        d.uf = Json.texto(m, "uf").toUpperCase();
        d.cep = Fmt.numeros(Json.texto(m, "cep"));
        d.telefone = Fmt.numeros(Json.texto(m, "ddd_telefone_1"));
        d.email = Json.texto(m, "email").toLowerCase();
        d.cnae = Json.texto(m, "cnae_fiscal") + " " + Json.texto(m, "cnae_fiscal_descricao");
        d.simples = bool(Json.texto(m, "opcao_pelo_simples"));
        d.mei = bool(Json.texto(m, "opcao_pelo_mei"));
        return d;
    }

    private static Dados receitaWs(Map<String, Object> m) throws Exception {
        if ("ERROR".equalsIgnoreCase(Json.texto(m, "status"))) throw new Exception(Json.texto(m, "message"));
        Dados d = new Dados();
        d.razaoSocial = Json.texto(m, "nome");
        d.fantasia = Json.texto(m, "fantasia");
        d.situacao = Json.texto(m, "situacao");
        d.logradouro = Json.texto(m, "logradouro");
        d.numero = Json.texto(m, "numero");
        d.complemento = Json.texto(m, "complemento");
        d.bairro = Json.texto(m, "bairro");
        d.municipio = Json.texto(m, "municipio");
        d.uf = Json.texto(m, "uf").toUpperCase();
        d.cep = Fmt.numeros(Json.texto(m, "cep"));
        String fone = Json.texto(m, "telefone");
        if (fone.contains("/")) fone = fone.substring(0, fone.indexOf('/'));
        d.telefone = Fmt.numeros(fone);
        d.email = Json.texto(m, "email").toLowerCase();
        d.simples = bool(Json.texto(m, "simples.optante"));
        d.mei = bool(Json.texto(m, "simei.optante"));
        return d;
    }

    private static Boolean bool(String s) {
        if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
        return null;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(15000);
        con.setRequestProperty("Accept", "application/json");
        con.setRequestProperty("User-Agent", "VendasNFe");
        int st = con.getResponseCode();
        InputStream in = st >= 400 ? con.getErrorStream() : con.getInputStream();
        String corpo = "";
        if (in != null) {
            try (InputStream x = in) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = x.read(buf)) > 0; ) b.write(buf, 0, n);
                corpo = new String(b.toByteArray(), StandardCharsets.UTF_8);
            }
        }
        if (st == 404) throw new Exception("CNPJ não encontrado na base da Receita.");
        if (st == 429) throw new Exception("muitas consultas seguidas, aguarde 1 minuto.");
        if (st >= 400) throw new Exception("HTTP " + st + (corpo.length() > 150 ? "" : " " + corpo));
        return corpo;
    }
}
