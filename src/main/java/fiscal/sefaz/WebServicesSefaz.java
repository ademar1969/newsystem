package fiscal.sefaz;

/**
 * Enderecos dos web services da SEFAZ (leiaute 4.00).
 *
 * Fonte: Portal da Fazenda SP
 *   NF-e : https://portal.fazenda.sp.gov.br/servicos/nfe/Paginas/URL-WEBSERVICES.aspx
 *   NFC-e: https://portal.fazenda.sp.gov.br/servicos/nfce/Paginas/WebServices.aspx
 *
 * Somente SP esta cadastrado: emitentes de outros estados precisam incluir os enderecos da sua UF.
 */
public final class WebServicesSefaz {

    public enum Servico {
        AUTORIZACAO("NFeAutorizacao4", "nfeAutorizacaoLote", "nfeautorizacao4.asmx", "NFeAutorizacao4.asmx"),
        RET_AUTORIZACAO("NFeRetAutorizacao4", "nfeRetAutorizacaoLote", "nferetautorizacao4.asmx", "NFeRetAutorizacao4.asmx"),
        CONSULTA_PROTOCOLO("NFeConsultaProtocolo4", "nfeConsultaNF", "nfeconsultaprotocolo4.asmx", "NFeConsultaProtocolo4.asmx"),
        STATUS_SERVICO("NFeStatusServico4", "nfeStatusServicoNF", "nfestatusservico4.asmx", "NFeStatusServico4.asmx"),
        RECEPCAO_EVENTO("NFeRecepcaoEvento4", "nfeRecepcaoEvento", "nferecepcaoevento4.asmx", "NFeRecepcaoEvento4.asmx"),
        INUTILIZACAO("NFeInutilizacao4", "nfeInutilizacaoNF", "nfeinutilizacao4.asmx", "NFeInutilizacao4.asmx");

        /** Nome do servico no WSDL (namespace do nfeDadosMsg). */
        public final String wsdl;
        public final String operacao;
        final String arquivoNfe;
        final String arquivoNfce;

        Servico(String wsdl, String operacao, String arquivoNfe, String arquivoNfce) {
            this.wsdl = wsdl;
            this.operacao = operacao;
            this.arquivoNfe = arquivoNfe;
            this.arquivoNfce = arquivoNfce;
        }

        public String namespace() {
            return "http://www.portalfiscal.inf.br/nfe/wsdl/" + wsdl;
        }

        public String soapAction() {
            return namespace() + "/" + operacao;
        }
    }

    private WebServicesSefaz() { }

    /**
     * URL do servico.
     * @param uf       UF do emitente (somente SP)
     * @param modelo   "55" (NF-e) ou "65" (NFC-e)
     * @param ambiente "1" producao, "2" homologacao
     */
    public static String url(String uf, String modelo, String ambiente, Servico s) {
        String u = uf == null ? "" : uf.trim().toUpperCase();
        if (!"SP".equals(u)) {
            throw new IllegalStateException("Emissao direta na SEFAZ configurada somente para SP (UF do emitente: "
                    + (u.isEmpty() ? "vazia" : u) + "). Inclua os enderecos da sua UF em fiscal.sefaz.WebServicesSefaz.");
        }
        boolean producao = "1".equals(ambiente == null ? "" : ambiente.trim());
        if ("65".equals(modelo)) {
            return (producao ? "https://nfce.fazenda.sp.gov.br/ws/" : "https://homologacao.nfce.fazenda.sp.gov.br/ws/")
                    + s.arquivoNfce;
        }
        return (producao ? "https://nfe.fazenda.sp.gov.br/ws/" : "https://homologacao.nfe.fazenda.sp.gov.br/ws/")
                + s.arquivoNfe;
    }

    /** Codigo IBGE da UF (cUF). */
    public static String codigoUf(String uf) {
        String[][] t = {
                {"RO", "11"}, {"AC", "12"}, {"AM", "13"}, {"RR", "14"}, {"PA", "15"}, {"AP", "16"}, {"TO", "17"},
                {"MA", "21"}, {"PI", "22"}, {"CE", "23"}, {"RN", "24"}, {"PB", "25"}, {"PE", "26"}, {"AL", "27"},
                {"SE", "28"}, {"BA", "29"}, {"MG", "31"}, {"ES", "32"}, {"RJ", "33"}, {"SP", "35"}, {"PR", "41"},
                {"SC", "42"}, {"RS", "43"}, {"MS", "50"}, {"MT", "51"}, {"GO", "52"}, {"DF", "53"}};
        String u = uf == null ? "" : uf.trim().toUpperCase();
        for (String[] l : t) if (l[0].equals(u)) return l[1];
        return "";
    }
}
