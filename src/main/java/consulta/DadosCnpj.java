package consulta;

import java.util.ArrayList;
import java.util.List;

/**
 * Dados cadastrais de um CNPJ, como constam na Receita Federal.
 * Preenchido por {@link ConsultaCnpjService}; usado pelas fichas de cliente e de fornecedor.
 */
public class DadosCnpj {

    /** So numeros (14 digitos). */
    public String cnpj = "";
    public String razaoSocial = "";
    public String nomeFantasia = "";
    /** ATIVA, BAIXADA, INAPTA, SUSPENSA, NULA. */
    public String situacao = "";
    public String dataSituacao = "";
    public String motivoSituacao = "";
    public String dataAbertura = "";
    public String naturezaJuridica = "";
    public String porte = "";
    public String atividadePrincipal = "";
    public String tipoLogradouro = "";
    public String logradouro = "";
    public String numero = "";
    public String complemento = "";
    public String bairro = "";
    public String cidade = "";
    /** Codigo IBGE do municipio (7 digitos), quando a fonte informa. */
    public String codigoIbge = "";
    public String uf = "";
    /** So numeros (8 digitos). */
    public String cep = "";
    /** Ja formatado: (11) 1234-5678. */
    public String telefone = "";
    public String telefone2 = "";
    public String email = "";
    /** null = a fonte nao informou. */
    public Boolean optanteSimples;
    public Boolean mei;
    /** Inscricao estadual ativa na UF do endereco (nem todas as fontes informam). */
    public String inscricaoEstadual = "";
    public final List<String> socios = new ArrayList<>();
    /** De onde vieram os dados (ex.: "BrasilAPI"). */
    public String fonte = "";

    public boolean ativa() { return situacao == null || situacao.isEmpty() || situacao.toUpperCase().startsWith("ATIV"); }

    /** "RUA DAS FLORES" (com o tipo, sem repetir). */
    public String logradouroCompleto() {
        String t = tipoLogradouro == null ? "" : tipoLogradouro.trim();
        String l = logradouro == null ? "" : logradouro.trim();
        if (t.isEmpty() || l.toUpperCase().startsWith(t.toUpperCase() + " ")) return l;
        return (t + " " + l).trim();
    }

    /** "RUA DAS FLORES, 123" — para cadastros que guardam rua e numero no mesmo campo. */
    public String enderecoComNumero() {
        String l = logradouroCompleto();
        String n = numero == null ? "" : numero.trim();
        return n.isEmpty() ? l : l + ", " + n;
    }

    /** 1 = Simples Nacional, 3 = Regime Normal, 4 = MEI; "" se a fonte nao informou. */
    public String crt() {
        if (Boolean.TRUE.equals(mei)) return "4";
        if (Boolean.TRUE.equals(optanteSimples)) return "1";
        if (Boolean.FALSE.equals(optanteSimples)) return "3";
        return "";
    }

    public String descricaoRegime() {
        switch (crt()) {
            case "4": return "MEI";
            case "1": return "Simples Nacional";
            case "3": return "Regime Normal (não optante do Simples)";
            default: return "";
        }
    }

    public String cnpjFormatado() { return formatarCnpj(cnpj); }

    public String cepFormatado() {
        return cep != null && cep.length() == 8 ? cep.substring(0, 5) + "-" + cep.substring(5) : cep;
    }

    public static String formatarCnpj(String c) {
        if (c == null) return "";
        String d = c.replaceAll("[^0-9]", "");
        if (d.length() != 14) return c;
        return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12) + "-" + d.substring(12);
    }
}
