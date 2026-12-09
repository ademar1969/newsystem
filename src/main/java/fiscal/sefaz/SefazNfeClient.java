package fiscal.sefaz;

import fiscal.ConfigFiscal;
import fiscal.RetornoNfce;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import servico.CertificadoA1Service;
import servico.CertificadoSessao;
import servico.SefazHttp;
import servico.XmlUtil;

import java.io.File;
import java.time.format.DateTimeFormatter;

/**
 * Comunicacao DIRETA com a SEFAZ (sem integradora): autorizacao, consulta do recibo,
 * consulta do protocolo pela chave, status do servico, cancelamento e inutilizacao.
 *
 * Uma instancia por tela de emissao: guarda a ultima nota que ficou SEM RESPOSTA para,
 * no proximo envio do mesmo numero, CONSULTAR a SEFAZ antes (se ja tiver sido autorizada,
 * recupera o protocolo em vez de emitir de novo).
 *
 * Certificado A1: CERT_PATH e CERT_PASSWORD do emitente.properties (fica carregado na sessao).
 */
public class SefazNfeClient {

    /** Nota transmitida sem resposta conhecida. */
    private static class Pendente {
        String chave, nfeAssinada, modelo;
        int serie, numero;
    }

    private Pendente pendente;

    // ================================================================== autorizacao

    /** Gera o XML, assina, transmite e devolve o resultado (nunca lanca excecao de comunicacao). */
    public RetornoNfce autorizar(NotaFiscal n) throws Exception {
        ConfigFiscal.carregar();

        // 1. Envio anterior deste mesmo numero ficou sem resposta: consulta antes de reenviar
        if (pendente != null && pendente.modelo.equals(n.modelo) && pendente.serie == n.serie && pendente.numero == n.numero) {
            RetornoNfce c = consultarProtocolo(pendente.chave);
            if (c.autorizada) {
                c.xmlEnviado = pendente.nfeAssinada;
                c.xml = nfeProc(pendente.nfeAssinada, c.respostaBruta);
                c.recuperada = true;
                c.numero = String.valueOf(n.numero);
                c.motivo = "Autorizada no envio anterior (recuperada pela consulta da chave): " + c.motivo;
                pendente = null;
                return c;
            }
            if (c.semResposta) {
                c.motivo = "A SEFAZ continua sem responder. A NF " + n.numero + " pode ter sido autorizada; "
                        + "tente de novo em alguns minutos (" + c.motivo + ")";
                return c;
            }
            if (c.isDenegada()) {
                pendente = null;
                return c;
            }
            pendente = null; // 217 = nao consta na base da SEFAZ: pode emitir normalmente
        } else if (pendente != null && pendente.modelo.equals(n.modelo)) {
            pendente = null; // outra nota: a tela ja tratou a anterior
        }

        // 2. XML + assinatura
        CertificadoA1Service cert = certificado();
        NfeXml.Gerado g = NfeXml.gerar(n);
        Document doc = XmlUtil.parse(g.xml);
        AssinaturaXml.assinar(XmlUtil.primeiro(doc, "infNFe"), cert);
        String nfeAssinada = AssinaturaXml.serializar(doc.getDocumentElement());

        RetornoNfce r = new RetornoNfce();
        r.chave = g.chave;
        r.numero = String.valueOf(n.numero);
        r.urlQrCode = g.qrCode;
        r.urlChave = g.urlChave;
        r.xmlEnviado = nfeAssinada;

        // 3. Transmissao (sincrona; se a SEFAZ responder "lote recebido", consulta o recibo)
        String lote = "<enviNFe xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\">"
                + "<idLote>" + idLote() + "</idLote><indSinc>1</indSinc>" + nfeAssinada + "</enviNFe>";
        String resposta;
        try {
            resposta = enviar(n.modelo, WebServicesSefaz.Servico.AUTORIZACAO, lote, cert);
        } catch (servico.ConfiancaSefaz.NaoEnviadoException e) {
            // nada chegou na SEFAZ: nao fica pendente de consulta, o numero e reaproveitado no proximo envio
            r.semResposta = true;
            r.naoEnviada = true;
            r.motivo = e.getMessage();
            return r;
        } catch (Exception e) {
            marcarPendente(n, g.chave, nfeAssinada);
            r.semResposta = true;
            r.motivo = "Falha de comunicacao com a SEFAZ: " + e.getMessage();
            return r;
        }
        r.respostaBruta = resposta;

        // A partir daqui a nota JA FOI ENVIADA: nenhum erro pode escapar (senao a tela acharia que
        // a nota nao saiu e liberaria o numero). Qualquer falha vira "sem resposta" e a chave fica
        // marcada para ser consultada antes de reenviar.
        try {
        Document ret = XmlUtil.parse(resposta);
        Element retEnvi = XmlUtil.primeiro(ret, "retEnviNFe");
        if (retEnvi == null) {
            marcarPendente(n, g.chave, nfeAssinada);
            r.semResposta = true;
            r.motivo = "Resposta inesperada da SEFAZ (sem retEnviNFe). A nota pode ter sido autorizada.";
            return r;
        }
        String cStatLote = XmlUtil.texto(retEnvi, "cStat");
        if ("104".equals(cStatLote)) {
            lerProtocolo(r, retEnvi, nfeAssinada);
            return r;
        }
        if ("103".equals(cStatLote)) {
            String nRec = XmlUtil.texto(retEnvi, "nRec");
            for (int tentativa = 1; tentativa <= 6; tentativa++) {
                dormir(tentativa == 1 ? 1500 : 2500);
                String rr;
                try {
                    rr = enviar(n.modelo, WebServicesSefaz.Servico.RET_AUTORIZACAO,
                            "<consReciNFe xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\"><tpAmb>"
                                    + ConfigFiscal.AMBIENTE + "</tpAmb><nRec>" + nRec + "</nRec></consReciNFe>", cert);
                } catch (Exception e) {
                    continue;
                }
                r.respostaBruta = rr;
                Element retRec = XmlUtil.primeiro(XmlUtil.parse(rr), "retConsReciNFe");
                if (retRec == null) continue;
                String cs = XmlUtil.texto(retRec, "cStat");
                if ("104".equals(cs)) {
                    lerProtocolo(r, retRec, nfeAssinada);
                    return r;
                }
                if (!"105".equals(cs)) { // lote rejeitado
                    r.cStat = cs;
                    r.motivo = XmlUtil.texto(retRec, "xMotivo");
                    return r;
                }
            }
            marcarPendente(n, g.chave, nfeAssinada);
            r.semResposta = true;
            r.motivo = "Lote em processamento na SEFAZ (recibo " + nRec + "). Tente de novo: a nota sera consultada antes de reenviar.";
            return r;
        }
        // Lote rejeitado (schema, certificado, emitente...)
        r.cStat = cStatLote;
        r.motivo = XmlUtil.texto(retEnvi, "xMotivo");
        return r;
        } catch (Exception lerResposta) {
            marcarPendente(n, g.chave, nfeAssinada);
            r.autorizada = false;
            r.semResposta = true;
            r.motivo = "A resposta da SEFAZ nao pode ser lida (" + lerResposta.getMessage() + "). A nota pode ter sido autorizada: "
                    + "tente de novo (o sistema consulta a chave antes de reenviar).";
            return r;
        }
    }

    /** Le o protNFe da resposta (retEnviNFe ou retConsReciNFe). */
    private void lerProtocolo(RetornoNfce r, Element retorno, String nfeAssinada) throws Exception {
        Element prot = XmlUtil.primeiro(retorno, "protNFe");
        Element inf = XmlUtil.primeiro(prot, "infProt");
        if (inf == null) {
            r.cStat = XmlUtil.texto(retorno, "cStat");
            r.motivo = XmlUtil.texto(retorno, "xMotivo");
            return;
        }
        r.cStat = XmlUtil.texto(inf, "cStat");
        r.motivo = XmlUtil.texto(inf, "xMotivo");
        r.protocolo = XmlUtil.texto(inf, "nProt");
        r.dataAutorizacao = XmlUtil.texto(inf, "dhRecbto");
        r.autorizada = "100".equals(r.cStat) || "150".equals(r.cStat);
        if (r.autorizada || r.isDenegada()) {
            r.xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\">"
                    + nfeAssinada + XmlUtil.serializar(prot) + "</nfeProc>";
        }
    }

    private void marcarPendente(NotaFiscal n, String chave, String nfe) {
        pendente = new Pendente();
        pendente.chave = chave;
        pendente.nfeAssinada = nfe;
        pendente.modelo = n.modelo;
        pendente.serie = n.serie;
        pendente.numero = n.numero;
    }

    // ================================================================== consultas

    /**
     * Consulta a situacao da nota pela chave (NfeConsultaProtocolo).
     * autorizada=true com cStat 100/150; 101/151/155 = cancelada; 217 = nao consta na SEFAZ.
     * respostaBruta guarda o retorno (para montar o nfeProc).
     */
    public RetornoNfce consultarProtocolo(String chave) {
        RetornoNfce r = new RetornoNfce();
        r.chave = chave;
        try {
            ConfigFiscal.carregar();
            String modelo = chave.substring(20, 22);
            String xml = "<consSitNFe xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\"><tpAmb>" + ConfigFiscal.AMBIENTE
                    + "</tpAmb><xServ>CONSULTAR</xServ><chNFe>" + chave + "</chNFe></consSitNFe>";
            String resposta = enviar(modelo, WebServicesSefaz.Servico.CONSULTA_PROTOCOLO, xml, certificado());
            Element ret = XmlUtil.primeiro(XmlUtil.parse(resposta), "retConsSitNFe");
            if (ret == null) throw new Exception("resposta sem retConsSitNFe");
            r.cStat = XmlUtil.texto(ret, "cStat");
            r.motivo = XmlUtil.texto(ret, "xMotivo");
            Element prot = XmlUtil.primeiro(ret, "protNFe");
            if (prot != null) {
                Element inf = XmlUtil.primeiro(prot, "infProt");
                r.protocolo = XmlUtil.texto(inf, "nProt");
                r.dataAutorizacao = XmlUtil.texto(inf, "dhRecbto");
                String cStatProt = XmlUtil.texto(inf, "cStat");
                if ("100".equals(cStatProt) || "150".equals(cStatProt)) r.autorizada = "100".equals(r.cStat) || "150".equals(r.cStat);
                r.respostaBruta = XmlUtil.serializar(prot);
            } else {
                r.respostaBruta = resposta;
            }
        } catch (Exception e) {
            r.semResposta = true;
            r.motivo = "Falha na consulta da chave: " + e.getMessage();
        }
        return r;
    }

    /** Monta o nfeProc com a NFe assinada e o protNFe devolvido pela consulta. */
    private static String nfeProc(String nfeAssinada, String protNFe) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\">"
                + nfeAssinada + protNFe + "</nfeProc>";
    }

    /** Status do servico (107 = em operacao). Devolve "cStat - xMotivo". */
    public String statusServico(String modelo) throws Exception {
        ConfigFiscal.carregar();
        String xml = "<consStatServ xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\"><tpAmb>" + ConfigFiscal.AMBIENTE
                + "</tpAmb><cUF>" + ConfigFiscal.CODIGO_UF + "</cUF><xServ>STATUS</xServ></consStatServ>";
        String resposta = enviar(modelo, WebServicesSefaz.Servico.STATUS_SERVICO, xml, certificado());
        Element ret = XmlUtil.primeiro(XmlUtil.parse(resposta), "retConsStatServ");
        if (ret == null) throw new Exception("Resposta inesperada da SEFAZ.");
        return XmlUtil.texto(ret, "cStat") + " - " + XmlUtil.texto(ret, "xMotivo");
    }

    // ================================================================== eventos

    /** Resultado de cancelamento / inutilizacao. */
    public static class ResultadoEvento {
        public boolean sucesso;
        public String cStat = "", motivo = "", protocolo = "";
        /** XML para guardar (procEventoNFe ou procInutNFe). */
        public String xml = "";
    }

    /**
     * Cancelamento (evento 110111). Prazo: NFC-e 30 minutos, NF-e 24 horas apos a autorizacao.
     * justificativa: 15 a 255 caracteres.
     */
    public ResultadoEvento cancelar(String chave, String protocolo, String justificativa) throws Exception {
        ConfigFiscal.carregar();
        String just = NfeXml.limpar(justificativa, 255);
        if (just.length() < 15) throw new IllegalArgumentException("A justificativa precisa ter pelo menos 15 caracteres.");
        if (chave == null || !chave.matches("\\d{44}")) throw new IllegalArgumentException("Chave de acesso invalida.");
        String id = "ID110111" + chave + "01";
        String dh = NfeXml.dataHora(NfeXml.agora());
        String envEvento = "<envEvento xmlns=\"" + NfeXml.NS + "\" versao=\"1.00\"><idLote>" + idLote() + "</idLote>"
                + "<evento versao=\"1.00\"><infEvento Id=\"" + id + "\">"
                + "<cOrgao>" + chave.substring(0, 2) + "</cOrgao><tpAmb>" + ConfigFiscal.AMBIENTE + "</tpAmb>"
                + "<CNPJ>" + ConfigFiscal.CNPJ_EMITENTE + "</CNPJ><chNFe>" + chave + "</chNFe>"
                + "<dhEvento>" + dh + "</dhEvento><tpEvento>110111</tpEvento><nSeqEvento>1</nSeqEvento>"
                + "<verEvento>1.00</verEvento><detEvento versao=\"1.00\"><descEvento>Cancelamento</descEvento>"
                + "<nProt>" + protocolo.trim() + "</nProt><xJust>" + NfeXml.escapar(just) + "</xJust></detEvento>"
                + "</infEvento></evento></envEvento>";
        CertificadoA1Service cert = certificado();
        Document doc = XmlUtil.parse(envEvento);
        AssinaturaXml.assinar(XmlUtil.primeiro(doc, "infEvento"), cert);
        Element evento = XmlUtil.primeiro(doc, "evento");
        String eventoAssinado = AssinaturaXml.serializar(evento);
        String resposta = enviar(chave.substring(20, 22), WebServicesSefaz.Servico.RECEPCAO_EVENTO,
                AssinaturaXml.serializar(doc.getDocumentElement()), cert);

        ResultadoEvento res = new ResultadoEvento();
        Element ret = XmlUtil.primeiro(XmlUtil.parse(resposta), "retEnvEvento");
        if (ret == null) throw new Exception("Resposta inesperada da SEFAZ (retEnvEvento ausente).");
        res.cStat = XmlUtil.texto(ret, "cStat");
        res.motivo = XmlUtil.texto(ret, "xMotivo");
        if (!"128".equals(res.cStat)) return res;
        Element retEvento = XmlUtil.primeiro(ret, "retEvento");
        Element inf = XmlUtil.primeiro(retEvento, "infEvento");
        res.cStat = XmlUtil.texto(inf, "cStat");
        res.motivo = XmlUtil.texto(inf, "xMotivo");
        res.protocolo = XmlUtil.texto(inf, "nProt");
        res.sucesso = "135".equals(res.cStat) || "155".equals(res.cStat);
        if (res.sucesso) {
            res.xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><procEventoNFe xmlns=\"" + NfeXml.NS + "\" versao=\"1.00\">"
                    + eventoAssinado + XmlUtil.serializar(retEvento) + "</procEventoNFe>";
        }
        return res;
    }

    /** Texto fixo exigido pela SEFAZ no evento Carta de Correcao (xCondUso, sem acentos). */
    public static final String CCE_CONDICAO_USO = "A Carta de Correcao e disciplinada pelo paragrafo 1o-A do art. 7o do "
            + "Convenio S/N, de 15 de dezembro de 1970 e pode ser utilizada para regularizacao de erro ocorrido na emissao de "
            + "documento fiscal, desde que o erro nao esteja relacionado com: I - as variaveis que determinam o valor do imposto "
            + "tais como: base de calculo, aliquota, diferenca de preco, quantidade, valor da operacao ou da prestacao; "
            + "II - a correcao de dados cadastrais que implique mudanca do remetente ou do destinatario; "
            + "III - a data de emissao ou de saida.";

    /** XML do evento Carta de Correcao (sem assinatura) - publico para conferencia/testes. */
    public static String xmlCartaCorrecao(String chave, int sequencia, String correcao, String cnpj, String ambiente, String dhEvento) {
        String id = "ID110110" + chave + String.format("%02d", sequencia);
        return "<envEvento xmlns=\"" + NfeXml.NS + "\" versao=\"1.00\"><idLote>" + idLote() + "</idLote>"
                + "<evento versao=\"1.00\"><infEvento Id=\"" + id + "\">"
                + "<cOrgao>" + chave.substring(0, 2) + "</cOrgao><tpAmb>" + ambiente + "</tpAmb>"
                + "<CNPJ>" + cnpj + "</CNPJ><chNFe>" + chave + "</chNFe>"
                + "<dhEvento>" + dhEvento + "</dhEvento><tpEvento>110110</tpEvento><nSeqEvento>" + sequencia + "</nSeqEvento>"
                + "<verEvento>1.00</verEvento><detEvento versao=\"1.00\"><descEvento>Carta de Correcao</descEvento>"
                + "<xCorrecao>" + NfeXml.escapar(correcao) + "</xCorrecao><xCondUso>" + CCE_CONDICAO_USO + "</xCondUso>"
                + "</detEvento></infEvento></evento></envEvento>";
    }

    /**
     * Carta de Correcao Eletronica - CC-e (evento 110110), so para NF-e modelo 55.
     * correcao: 15 a 1000 caracteres. sequencia: 1 a 20 (cada CC-e nova SUBSTITUI a anterior).
     * Sucesso: 135 (registrado e vinculado) ou 136 (registrado, nao vinculado).
     */
    public ResultadoEvento cartaCorrecao(String chave, int sequencia, String correcao) throws Exception {
        ConfigFiscal.carregar();
        String texto = NfeXml.limpar(correcao, 1000);
        if (texto.length() < 15) throw new IllegalArgumentException("A correção precisa ter pelo menos 15 caracteres.");
        if (chave == null || !chave.matches("\\d{44}")) throw new IllegalArgumentException("Chave de acesso invalida.");
        if (!"55".equals(chave.substring(20, 22))) throw new IllegalArgumentException("Carta de Correção só existe para NF-e (modelo 55).");
        if (sequencia < 1 || sequencia > 20) throw new IllegalArgumentException("A SEFAZ aceita no máximo 20 cartas de correção por nota.");
        String envEvento = xmlCartaCorrecao(chave, sequencia, texto, ConfigFiscal.CNPJ_EMITENTE, ConfigFiscal.AMBIENTE,
                NfeXml.dataHora(NfeXml.agora()));
        CertificadoA1Service cert = certificado();
        Document doc = XmlUtil.parse(envEvento);
        AssinaturaXml.assinar(XmlUtil.primeiro(doc, "infEvento"), cert);
        String eventoAssinado = AssinaturaXml.serializar(XmlUtil.primeiro(doc, "evento"));
        String resposta = enviar("55", WebServicesSefaz.Servico.RECEPCAO_EVENTO,
                AssinaturaXml.serializar(doc.getDocumentElement()), cert);

        ResultadoEvento res = new ResultadoEvento();
        Element ret = XmlUtil.primeiro(XmlUtil.parse(resposta), "retEnvEvento");
        if (ret == null) throw new Exception("Resposta inesperada da SEFAZ (retEnvEvento ausente).");
        res.cStat = XmlUtil.texto(ret, "cStat");
        res.motivo = XmlUtil.texto(ret, "xMotivo");
        if (!"128".equals(res.cStat)) return res;
        Element retEvento = XmlUtil.primeiro(ret, "retEvento");
        Element inf = XmlUtil.primeiro(retEvento, "infEvento");
        res.cStat = XmlUtil.texto(inf, "cStat");
        res.motivo = XmlUtil.texto(inf, "xMotivo");
        res.protocolo = XmlUtil.texto(inf, "nProt");
        res.sucesso = "135".equals(res.cStat) || "136".equals(res.cStat);
        if (res.sucesso) {
            res.xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><procEventoNFe xmlns=\"" + NfeXml.NS + "\" versao=\"1.00\">"
                    + eventoAssinado + XmlUtil.serializar(retEvento) + "</procEventoNFe>";
        }
        return res;
    }

    /** Inutilizacao de uma faixa de numeros nao utilizados (102 = homologada). */
    public ResultadoEvento inutilizar(String modelo, int serie, int numeroInicial, int numeroFinal, String justificativa)
            throws Exception {
        ConfigFiscal.carregar();
        String just = NfeXml.limpar(justificativa, 255);
        if (just.length() < 15) throw new IllegalArgumentException("A justificativa precisa ter pelo menos 15 caracteres.");
        if (numeroInicial <= 0 || numeroFinal < numeroInicial) throw new IllegalArgumentException("Faixa de numeros invalida.");
        String ano = NfeXml.agora().format(DateTimeFormatter.ofPattern("yy"));
        String id = "ID" + ConfigFiscal.CODIGO_UF + ano + ConfigFiscal.CNPJ_EMITENTE + modelo + String.format("%03d", serie)
                + String.format("%09d", numeroInicial) + String.format("%09d", numeroFinal);
        String xml = "<inutNFe xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\"><infInut Id=\"" + id + "\">"
                + "<tpAmb>" + ConfigFiscal.AMBIENTE + "</tpAmb><xServ>INUTILIZAR</xServ><cUF>" + ConfigFiscal.CODIGO_UF + "</cUF>"
                + "<ano>" + ano + "</ano><CNPJ>" + ConfigFiscal.CNPJ_EMITENTE + "</CNPJ><mod>" + modelo + "</mod>"
                + "<serie>" + serie + "</serie><nNFIni>" + numeroInicial + "</nNFIni><nNFFin>" + numeroFinal + "</nNFFin>"
                + "<xJust>" + NfeXml.escapar(just) + "</xJust></infInut></inutNFe>";
        CertificadoA1Service cert = certificado();
        Document doc = XmlUtil.parse(xml);
        AssinaturaXml.assinar(XmlUtil.primeiro(doc, "infInut"), cert);
        String assinado = AssinaturaXml.serializar(doc.getDocumentElement());
        String resposta = enviar(modelo, WebServicesSefaz.Servico.INUTILIZACAO, assinado, cert);

        ResultadoEvento res = new ResultadoEvento();
        Element ret = XmlUtil.primeiro(XmlUtil.parse(resposta), "retInutNFe");
        if (ret == null) throw new Exception("Resposta inesperada da SEFAZ (retInutNFe ausente).");
        res.cStat = XmlUtil.texto(ret, "cStat");
        res.motivo = XmlUtil.texto(ret, "xMotivo");
        res.protocolo = XmlUtil.texto(ret, "nProt");
        res.sucesso = "102".equals(res.cStat);
        if (res.sucesso) {
            res.xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><procInutNFe xmlns=\"" + NfeXml.NS + "\" versao=\"" + NfeXml.VERSAO + "\">"
                    + assinado + XmlUtil.serializar(ret) + "</procInutNFe>";
        }
        return res;
    }

    // ================================================================== infraestrutura

    /** Certificado A1 do emitente (CERT_PATH / CERT_PASSWORD), carregado uma vez por sessao. */
    public static CertificadoA1Service certificado() throws Exception {
        String caminho = ConfigFiscal.CERT_PATH;
        if (caminho.isEmpty()) {
            throw new IllegalStateException("Certificado A1 nao configurado: informe CERT_PATH em Cadastros > Configuracao Fiscal do Emitente.");
        }
        if (!CertificadoSessao.carregadoDe(caminho)) {
            if (!new File(caminho).isFile()) throw new IllegalStateException("Certificado nao encontrado neste computador: " + caminho);
            if (ConfigFiscal.CERT_PASSWORD.isEmpty()) {
                throw new IllegalStateException("Senha do certificado (CERT_PASSWORD) nao informada no emitente.properties.");
            }
            try {
                CertificadoSessao.carregar(caminho, ConfigFiscal.CERT_PASSWORD.toCharArray());
            } catch (Exception e) {
                throw new IllegalStateException("Nao foi possivel abrir o certificado " + caminho + ": " + e.getMessage()
                        + " (confira a senha e a validade).");
            }
        }
        CertificadoA1Service cert = CertificadoSessao.get();
        String cnpjCert = cert.getCnpjTitular();
        if (!cnpjCert.isEmpty() && !CertificadoSessao.raizCnpj(cnpjCert).equals(CertificadoSessao.raizCnpj(ConfigFiscal.CNPJ_EMITENTE))) {
            throw new IllegalStateException("O certificado e do CNPJ " + cnpjCert + " e o emitente e " + ConfigFiscal.CNPJ_EMITENTE
                    + ". Use o certificado desta empresa.");
        }
        return cert;
    }

    private static String enviar(String modelo, WebServicesSefaz.Servico s, String corpo, CertificadoA1Service cert) throws Exception {
        String envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<soap12:Envelope xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                + "xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" xmlns:soap12=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap12:Body><nfeDadosMsg xmlns=\"" + s.namespace() + "\">" + corpo + "</nfeDadosMsg></soap12:Body>"
                + "</soap12:Envelope>";
        String url = WebServicesSefaz.url(ConfigFiscal.UF, modelo, ConfigFiscal.AMBIENTE, s);
        return new SefazHttp(cert).postSoap12(url, s.soapAction(), envelope);
    }

    private static String idLote() {
        return String.valueOf(System.currentTimeMillis() % 1_000_000_000_000_000L);
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
