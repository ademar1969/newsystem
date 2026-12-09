package nfse;

import fiscal.ConfigFiscal;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import java.io.File;
import java.io.StringReader;
import java.math.BigDecimal;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Emissao da NFS-e (padrao nacional - Sefin Nacional) com os itens de SERVICO de um pedido finalizado
 * (vendas / itens_venda). Uma NFS-e por codigo de tributacao (normalmente uma so).
 * Prestador, certificado A1 e municipio vem do emitente.properties (ConfigFiscal) e da configuracao da NFS-e.
 */
public class EmissorNfse {

    private final NfseRepository repo = new NfseRepository();

    public static String verAplic() {
        return "NewSystem_" + util.Versao.VERSAO;
    }

    /** Certificado A1 do emitente carregado. */
    private static servico.CertificadoA1Service certificado() throws Exception {
        ConfigFiscal.carregar();
        if (ConfigFiscal.CERT_PATH == null || ConfigFiscal.CERT_PATH.trim().isEmpty())
            throw new Exception("Certificado A1 não configurado (Configuração Fiscal do Emitente).");
        servico.CertificadoA1Service c = new servico.CertificadoA1Service();
        c.carregarCertificadoA1(ConfigFiscal.CERT_PATH, ConfigFiscal.CERT_PASSWORD);
        if (new Date().after(c.getCertificado().getNotAfter()))
            throw new Exception("O certificado digital venceu em " + new SimpleDateFormat("dd/MM/yyyy").format(c.getCertificado().getNotAfter()) + ".");
        return c;
    }

    /** Mensagens do que falta para emitir (vazio = pode emitir). */
    public List<String> pendencias(long idVenda, List<NfseRepository.ItemServico> itens) throws Exception {
        List<String> e = new ArrayList<>();
        ConfigFiscal.carregar();
        ConfigNfse cf = repo.config();
        String cnpj = DpsXml.so(ConfigFiscal.CNPJ_EMITENTE);
        if (cnpj.length() != 14 && cnpj.length() != 11) e.add("CNPJ do emitente não informado (Configuração Fiscal do Emitente).");
        if (ConfigFiscal.CERT_PATH == null || ConfigFiscal.CERT_PATH.trim().isEmpty()) e.add("Certificado A1 não configurado.");
        if (DpsXml.so(cf.codMunicipio).length() != 7) e.add("Município da NFS-e não configurado (Configuração da NFS-e).");
        if (itens.isEmpty()) e.add("O pedido " + idVenda + " não tem itens de SERVIÇO (marque \"É serviço\" no cadastro do produto).");
        for (NfseRepository.ItemServico it : itens) {
            String ct = DpsXml.so(it.cTribNac).isEmpty() ? DpsXml.so(cf.cTribNacPadrao) : DpsXml.so(it.cTribNac);
            if (ct.length() != 6) e.add("Serviço " + it.codigo + " - " + it.descricao + ": informe o código de tributação nacional (6 números) no cadastro.");
            if (!DpsXml.so(it.cNbs).isEmpty() && DpsXml.so(it.cNbs).length() != 9) e.add("Serviço " + it.codigo + ": o NBS deve ter 9 números.");
        }
        return e;
    }

    /** Emite as NFS-e do pedido. idCliente = cadastro.id (0/1 = consumidor). */
    public List<Nfse> emitir(long idVenda, int idCliente, String observacao) throws Exception {
        Nfse ja = repo.daVenda(idVenda);
        if (ja != null) throw new Exception("O pedido " + idVenda + " já tem NFS-e " + (ja.autorizada() ? "nº " + ja.numeroNfse : "pendente (DPS " + ja.numeroDps + ")") + ".");
        List<NfseRepository.ItemServico> itens = repo.itensServicoDaVenda(idVenda);
        List<String> pend = pendencias(idVenda, itens);
        if (!pend.isEmpty()) throw new Exception("Não é possível emitir a NFS-e:\n- " + String.join("\n- ", pend));

        ConfigNfse cf = repo.config();
        servico.CertificadoA1Service cert = certificado();
        SefinNacional sefin = new SefinNacional(cf, cert.criarSSLContext());

        DpsXml.Prestador prest = new DpsXml.Prestador();
        prest.cnpj = DpsXml.so(ConfigFiscal.CNPJ_EMITENTE);
        prest.im = cf.im.isEmpty() ? ConfigFiscal.IM : cf.im;
        prest.fone = ConfigFiscal.FONE_EMITENTE;

        DpsXml.Tomador toma = null;
        if (idCliente > 1) {
            fiscal.DestinatarioNfe d = new fiscal.NfceRepository().carregarDestinatario(idCliente);
            if (d != null && !DpsXml.so(d.cpfCnpj).isEmpty()) {
                String doc = DpsXml.so(d.cpfCnpj);
                if (doc.length() != 11 && doc.length() != 14) throw new Exception("CPF/CNPJ do cliente " + idCliente + " inválido.");
                toma = new DpsXml.Tomador();
                toma.documento = doc;
                toma.nome = d.nome;
                toma.codMunicipio = d.codigoMunicipio;
                toma.cep = d.cep;
                toma.logradouro = d.logradouro;
                toma.numero = d.numero;
                toma.complemento = d.complemento;
                toma.bairro = d.bairro;
                toma.fone = d.telefone;
                toma.email = d.email;
            }
        }

        Map<String, DpsXml.Servico> grupos = new LinkedHashMap<>();
        Map<String, StringBuilder> textos = new HashMap<>();
        for (NfseRepository.ItemServico it : itens) {
            String ct = DpsXml.so(it.cTribNac).isEmpty() ? DpsXml.so(cf.cTribNacPadrao) : DpsXml.so(it.cTribNac);
            String chave = ct + "|" + DpsXml.so(it.cTribMun) + "|" + DpsXml.so(it.cNbs);
            DpsXml.Servico s = grupos.get(chave);
            if (s == null) {
                s = new DpsXml.Servico();
                s.cTribNac = ct;
                s.cTribMun = it.cTribMun;
                s.cNbs = it.cNbs;
                s.localPrestacao = cf.codMunicipio;
                grupos.put(chave, s);
                textos.put(chave, new StringBuilder());
            }
            s.valor = s.valor.add(it.valorTotal);
            StringBuilder t = textos.get(chave);
            if (t.length() > 0) t.append("; ");
            t.append(it.quantidade.compareTo(BigDecimal.ONE) == 0 ? "" : it.quantidade.stripTrailingZeros().toPlainString() + " x ")
                    .append(it.descricao).append(" - R$ ").append(it.valorTotal.setScale(2).toPlainString().replace('.', ','));
        }

        List<Nfse> notas = new ArrayList<>();
        for (Map.Entry<String, DpsXml.Servico> g : grupos.entrySet()) {
            DpsXml.Servico s = g.getValue();
            String desc = textos.get(g.getKey()) + " - Pedido " + idVenda;
            if (observacao != null && !observacao.trim().isEmpty()) desc += ". " + observacao.trim();
            if (!cf.infoCompl.trim().isEmpty()) desc += ". " + cf.infoCompl.trim();
            s.descricao = desc;

            Nfse n = new Nfse();
            n.idVenda = idVenda;
            n.clienteId = idCliente;
            n.ambiente = cf.ambiente;
            n.serie = DpsXml.so(cf.serie).isEmpty() ? "1" : DpsXml.so(cf.serie);
            n.municipio = cf.codMunicipio;
            n.prestadorDoc = prest.cnpj;
            n.tomadorDoc = toma == null ? "" : DpsXml.so(toma.documento);
            n.tomadorNome = toma == null ? "CONSUMIDOR NÃO IDENTIFICADO" : toma.nome;
            n.valor = s.valor;
            n.descricao = DpsXml.limpo(desc, 2000);
            n.dataEmissao = sefin.horaEmissao();   // hora da Sefin - 90 s: a Sefin rejeita dhEmi no "futuro" (E0008)
            repo.reservar(n);
            enviar(n, cf, cert, sefin, prest, toma, s);
            notas.add(n);
        }
        return notas;
    }

    private void enviar(Nfse n, ConfigNfse cf, servico.CertificadoA1Service cert, SefinNacional sefin, DpsXml.Prestador prest,
                        DpsXml.Tomador toma, DpsXml.Servico s) throws Exception {
        String xml = DpsXml.dps(cf.leiauteEfetivo(), cf, prest, toma, s, n.serie, n.numeroDps, n.dataEmissao, verAplic());
        String assinado = AssinadorDps.assinar(xml, "infDPS", cert.getChavePrivada(), cert.getCertificado());
        n.xmlDps = assinado;
        List<String> erros = validar(assinado, cf.leiauteEfetivo(), "DPS_v1.01.xsd");
        if (!erros.isEmpty()) {
            n.status = Nfse.REJEITADA;
            n.mensagem = "Erro de leiaute (não enviada):\n" + String.join("\n", erros);
            repo.atualizarRetorno(n);
            return;
        }
        SefinNacional.Resposta r;
        try {
            r = sefin.emitir(assinado);
        } catch (Exception e) {
            n.status = Nfse.PENDENTE;
            n.mensagem = "Sem resposta da Sefin Nacional (" + e.getMessage() + "). Use \"Consultar\" antes de emitir de novo.";
            repo.atualizarRetorno(n);
            return;
        }
        aplicar(n, r);
        if (!r.ok && r.temporario()) {
            n.status = Nfse.PENDENTE;
            n.mensagem = "Sefin Nacional indisponível: " + r.mensagem() + "\nUse \"Consultar\" depois.";
        }
        repo.atualizarRetorno(n);
        gravarArquivo(n);
    }

    private static void aplicar(Nfse n, SefinNacional.Resposta r) {
        if (r.ok) {
            n.status = Nfse.AUTORIZADA;
            n.chave = r.chave;
            n.xmlNfse = r.xml;
            n.numeroNfse = r.numero;
            n.codVerificacao = r.codVerificacao;
            n.dataAutorizacao = lerData(r.dhProc);
            if (n.dataAutorizacao == null) n.dataAutorizacao = new Date();
            n.mensagem = "Autorizada";
        } else {
            n.status = Nfse.REJEITADA;
            n.mensagem = r.mensagem();
        }
    }

    /** Pasta dos arquivos da NFS-e (PASTA_FISCAL_LOCAL/NFSe/producao|homologacao). */
    public static File pasta(String ambiente) {
        String base = ConfigFiscal.PASTA_FISCAL_LOCAL == null || ConfigFiscal.PASTA_FISCAL_LOCAL.trim().isEmpty()
                ? "C:/FISCAL" : ConfigFiscal.PASTA_FISCAL_LOCAL;
        File f = new File(new File(ConfigFiscal.pastaAbsoluta(base), "NFSe"), "1".equals(ambiente) ? "producao" : "homologacao");
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    static void gravarArquivo(Nfse n) {
        if (!n.autorizada() || n.xmlNfse.isEmpty()) return;
        try {
            java.nio.file.Files.write(new File(pasta(n.ambiente), "NFSe-" + n.chave + ".xml").toPath(), n.xmlNfse.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignorar) { }
    }

    /** Pendente: pergunta a Sefin se a DPS virou NFS-e. Autorizada: atualiza pelo XML oficial. */
    public Nfse consultar(int id) throws Exception {
        Nfse n = repo.carregar(id);
        if (n == null) throw new Exception("NFS-e não encontrada.");
        ConfigNfse cf = repo.config();
        cf.ambiente = n.ambiente;
        SefinNacional sefin = new SefinNacional(cf, certificado().criarSSLContext());
        String chave = n.chave;
        if (chave.isEmpty()) {
            SefinNacional.Resposta d = sefin.consultarDps(n.idDps);
            if (!d.ok) {
                if (d.http == 404) {
                    if (Nfse.PENDENTE.equals(n.status)) {
                        n.status = Nfse.REJEITADA;
                        n.mensagem = "A Sefin Nacional não recebeu esta DPS (nenhuma NFS-e gerada). Pode emitir de novo.";
                        repo.atualizarRetorno(n);
                    }
                    return n;
                }
                throw new Exception("Consulta da DPS: " + d.mensagem());
            }
            chave = d.chave;
        }
        SefinNacional.Resposta r = sefin.consultarNfse(chave);
        if (r.chave.isEmpty()) r.chave = chave;
        r.ok = r.ok || (r.http == 200 && !r.xml.isEmpty());
        if (!r.ok) throw new Exception("Consulta da NFS-e: " + r.mensagem());
        if (!Nfse.CANCELADA.equals(n.status)) {
            aplicar(n, r);
            repo.atualizarRetorno(n);
            gravarArquivo(n);
        }
        return n;
    }

    /** cMotivo: 1 erro na emissao, 2 servico nao prestado, 9 outros. */
    public void cancelar(int id, String cMotivo, String justificativa) throws Exception {
        Nfse n = repo.carregar(id);
        if (n == null || !n.autorizada()) throw new Exception("Só é possível cancelar NFS-e autorizada.");
        String j = justificativa == null ? "" : justificativa.trim();
        if (j.length() < 15) throw new Exception("A justificativa precisa ter pelo menos 15 letras.");
        ConfigNfse cf = repo.config();
        cf.ambiente = n.ambiente;
        servico.CertificadoA1Service cert = certificado();
        SefinNacional sefinCanc = new SefinNacional(cf, cert.criarSSLContext());
        String xml = DpsXml.cancelamento(n.ambiente, ConfigFiscal.CNPJ_EMITENTE, n.chave, cMotivo, j, sefinCanc.horaEmissao(), verAplic());
        String assinado = AssinadorDps.assinar(xml, "infPedReg", cert.getChavePrivada(), cert.getCertificado());
        List<String> erros = validar(assinado, cf.leiauteEfetivo(), "pedRegEvento_v1.01.xsd");
        if (!erros.isEmpty()) throw new Exception("Erro de leiaute no cancelamento:\n" + String.join("\n", erros));
        SefinNacional.Resposta r = sefinCanc.cancelar(n.chave, assinado);
        if (!r.ok) throw new Exception("Cancelamento recusado pela Sefin Nacional:\n" + r.mensagem());
        repo.registrarCancelamento(n.id, j, r.xml.isEmpty() ? assinado : r.xml);
    }

    /** PDF do DANFSe (gerado pelo sistema a partir do XML; sem XML, tenta o do ADN). */
    public byte[] danfse(int id) throws Exception {
        Nfse n = repo.carregar(id);
        if (n == null || n.chave.isEmpty()) throw new Exception("A NFS-e ainda não foi autorizada.");
        if (!n.xmlNfse.isEmpty()) return DanfsePdf.gerar(n);
        ConfigNfse cf = repo.config();
        cf.ambiente = n.ambiente;
        byte[] oficial = new SefinNacional(cf, certificado().criarSSLContext()).danfse(n.chave);
        if (oficial != null) return oficial;
        throw new Exception("O XML da NFS-e não está gravado; use \"Consultar\".");
    }

    // ------------------------------------------------------------------ validacao (XSD oficial)

    private static final Map<String, Schema> SCHEMAS = new HashMap<>();

    public static synchronized List<String> validar(String xml, DpsXml.Leiaute l, String arquivo) throws Exception {
        String pasta = l == DpsXml.Leiaute.PRODREST ? "prodrest" : "1.01";
        String chave = pasta + "/" + arquivo;
        Schema sc = SCHEMAS.get(chave);
        if (sc == null) {
            URL u = EmissorNfse.class.getResource("/nfse/" + chave);
            if (u == null) return new ArrayList<>();
            sc = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(u);
            SCHEMAS.put(chave, sc);
        }
        final List<String> erros = new ArrayList<>();
        Validator v = sc.newValidator();
        v.setErrorHandler(new org.xml.sax.ErrorHandler() {
            @Override public void warning(org.xml.sax.SAXParseException e) { }
            @Override public void error(org.xml.sax.SAXParseException e) { erros.add(e.getMessage().replace("cvc-", "")); }
            @Override public void fatalError(org.xml.sax.SAXParseException e) { erros.add(e.getMessage()); }
        });
        try {
            v.validate(new StreamSource(new StringReader(xml)));
        } catch (org.xml.sax.SAXParseException e) {
            if (erros.isEmpty()) erros.add(e.getMessage());
        }
        return erros;
    }

    static Date lerData(String s) {
        if (s == null || s.length() < 19) return null;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX");
            return f.parse(s.length() > 25 ? s.substring(0, 19) + s.substring(s.length() - 6) : s);
        } catch (Exception e) {
            try {
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss");
                f.setTimeZone(TimeZone.getTimeZone("America/Sao_Paulo"));
                return f.parse(s.substring(0, 19));
            } catch (Exception e2) {
                return null;
            }
        }
    }
}
