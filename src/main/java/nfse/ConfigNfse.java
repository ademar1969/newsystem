package nfse;

import java.math.BigDecimal;

/**
 * Configuracao da NFS-e (padrao nacional - Sefin Nacional), gravada no banco (tabela nfse_config).
 * O certificado A1, o CNPJ e o endereco do prestador vem do emitente (EM01).
 */
public class ConfigNfse {

    /** Municipios atendidos (IBGE). Todos usam o Emissor Nacional para o Simples Nacional. */
    public static final String[][] MUNICIPIOS = {
            {"3556206", "Valinhos / SP"},
            {"3509502", "Campinas / SP"},
            {"3556701", "Vinhedo / SP"},
    };

    /** 1 = producao, 2 = homologacao (producao restrita). */
    public String ambiente = "2";
    /** Municipio do prestador (cLocEmi) e local da prestacao padrao. */
    public String codMunicipio = "3556206";
    /** Inscricao municipal (opcional no padrao nacional). */
    public String im = "";
    /** Serie da DPS (1 a 99999, so numeros). */
    public String serie = "1";
    /** 1 = nao optante, 2 = MEI, 3 = ME/EPP do Simples Nacional. */
    public String opSimpNac = "3";
    /** Para ME/EPP: 1 = tributos federais e ISS pelo SN; 2 = federais pelo SN e ISS fora; 3 = tudo fora do SN. */
    public String regApTribSN = "1";
    /** Percentual aproximado dos tributos do Simples (Lei 12.741 - informativo, ex.: 6.00). */
    public BigDecimal pTotTribSN = new BigDecimal("6.00");
    /** Codigo de tributacao nacional usado quando o produto nao tem (6 numeros, ex.: 140101). */
    public String cTribNacPadrao = "";
    /** Texto acrescentado no fim da descricao do servico (ex.: dados bancarios, observacao). */
    public String infoCompl = "";
    /** AUTO (producao = leiaute 1.01, homologacao = producao restrita 20/10/2026), V101 ou PRODREST. */
    public String leiaute = "AUTO";

    public DpsXml.Leiaute leiauteEfetivo() {
        if ("V101".equals(leiaute)) return DpsXml.Leiaute.V101;
        if ("PRODREST".equals(leiaute)) return DpsXml.Leiaute.PRODREST;
        return producao() ? DpsXml.Leiaute.V101 : DpsXml.Leiaute.PRODREST;
    }

    public boolean producao() { return "1".equals(ambiente); }

    public static String nomeMunicipio(String ibge) {
        for (String[] m : MUNICIPIOS) if (m[0].equals(ibge)) return m[1];
        return ibge;
    }

    public String urlSefin() {
        return producao() ? "https://sefin.nfse.gov.br/SefinNacional" : "https://sefin.producaorestrita.nfse.gov.br/SefinNacional";
    }

    public String urlAdn() {
        return producao() ? "https://adn.nfse.gov.br" : "https://adn.producaorestrita.nfse.gov.br";
    }

    /** Consulta publica (gov.br) - usada no QR Code do DANFSe. */
    public static String urlConsultaPublica(String chave) {
        return "https://www.nfse.gov.br/ConsultaPublica/?tpc=1&chave=" + chave;
    }
}
