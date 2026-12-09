package entrada;

import servico.ConsultaDFe;
import servico.DistribuicaoDFeService;
import servico.ManifestacaoDestinatarioService;

import java.sql.Connection;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Busca na SEFAZ (Distribuição DF-e do Ambiente Nacional) as notas emitidas para o CNPJ da loja
 * e grava no banco. Respeita as regras da NT 2014.002 para não bloquear o CNPJ:
 *
 *  - consulta sempre a partir do ÚLTIMO NSU recebido (sequencial), no máximo 50 documentos por lote;
 *  - cStat 137 (nenhum documento novo) ou fim da fila (ultNSU = maxNSU): só consulta de novo após 1 HORA;
 *  - cStat 656 (consumo indevido): bloqueia o módulo por 1 hora;
 *  - consulta por chave: no máximo 20 por hora (contadas no banco, valem para todos os terminais);
 *  - só um terminal consulta por vez (trava GET_LOCK no MySQL).
 *
 * Os documentos ficam disponíveis na SEFAZ por 90 dias: na primeira consulta (NSU 0) vêm as notas
 * dos últimos 3 meses.
 */
public class SincronizadorDFe {

    public static final long UMA_HORA_MS = 3_600_000L;
    /** Lotes de 50 documentos por clique (1.000 notas). Se houver mais, o próximo clique continua. */
    public static int MAX_LOTES_POR_CONSULTA = 20;
    /** A SEFAZ aceita 20 consultas por chave por hora; o sistema para em 19 por segurança. */
    public static int LIMITE_CONSULTAS_CHAVE_HORA = 19;
    /** Depois da Ciência, quantas vezes tentar baixar o XML completo e quanto esperar entre as tentativas. */
    public static int TENTATIVAS_APOS_CIENCIA = 3;
    public static long ESPERA_ENTRE_TENTATIVAS_MS = 15_000;

    /** Envia um evento de manifestação (na tela: ManifestacaoDestinatarioService::manifestar). */
    public interface EnvioEvento {
        ManifestacaoDestinatarioService.Resultado enviar(String chave, String tpEvento, String descEvento,
                                                         String justificativa) throws Exception;
    }

    /** Consulta recusada pelo próprio sistema para não tomar bloqueio da SEFAZ. */
    public static class ConsultaBloqueadaException extends Exception {
        public final Timestamp liberadaEm;

        ConsultaBloqueadaException(String msg, Timestamp liberadaEm) {
            super(msg);
            this.liberadaEm = liberadaEm;
        }
    }

    public static class Resultado {
        public int lotes;
        public int documentos;
        public int resumos;
        public int completas;
        public int eventos;
        public int ignorados;
        public int comErro;
        public String cStat = "";
        public String xMotivo = "";
        public String ultNsu = "";
        public String maxNsu = "";
        public Timestamp proximaConsulta;
        /** true = ainda há documentos na SEFAZ (parou pelo limite de lotes deste clique). */
        public boolean haMais;
    }

    private final NotasSefazRepository repo;
    private final ConsultaDFe fonte;
    private final String cnpjLoja;
    private final int tpAmb;
    private final String usuario;
    private final String autorizadoPor;
    private Consumer<String> progresso = m -> { };

    public SincronizadorDFe(NotasSefazRepository repo, ConsultaDFe fonte, String cnpjLoja, int tpAmb,
                            String usuario, String autorizadoPor) {
        this.repo = repo;
        this.fonte = fonte;
        this.cnpjLoja = cnpjLoja;
        this.tpAmb = tpAmb;
        this.usuario = usuario;
        this.autorizadoPor = autorizadoPor;
    }

    public SincronizadorDFe aoProgredir(Consumer<String> p) {
        this.progresso = p == null ? m -> { } : p;
        return this;
    }

    // =========================================================================
    // CONSULTA DAS NOTAS (distNSU)
    // =========================================================================
    public Resultado sincronizar() throws Exception {
        Connection trava = repo.obterTrava(cnpjLoja, tpAmb);
        if (trava == null) {
            throw new Exception("Outro computador está consultando a SEFAZ agora. Aguarde alguns instantes e tente de novo.");
        }
        try {
            NotasSefazRepository.Controle k = repo.lerControle(cnpjLoja, tpAmb);
            long agora = System.currentTimeMillis();
            if (k.proximaConsulta != null && k.proximaConsulta.getTime() > agora) {
                throw new ConsultaBloqueadaException("Para não bloquear o CNPJ na SEFAZ, a próxima consulta só é permitida às "
                        + hora(k.proximaConsulta) + ".\n(Último retorno: " + k.ultimoCStat + " - " + k.ultimoMotivo + ")",
                        k.proximaConsulta);
            }

            Resultado res = new Resultado();
            for (int lote = 1; lote <= MAX_LOTES_POR_CONSULTA; lote++) {
                progresso.accept("Consultando a SEFAZ - lote " + lote + " (a partir do NSU " + k.ultNsu + ")...");
                DistribuicaoDFeService.Retorno r = fonte.consultarPorNSU(k.ultNsu);
                agora = System.currentTimeMillis();
                res.lotes = lote;
                res.cStat = r.cStat;
                res.xMotivo = r.xMotivo;
                k.ultimaConsulta = new Timestamp(agora);
                k.ultimoCStat = r.cStat;
                k.ultimoMotivo = r.xMotivo;

                if (r.consumoIndevido()) {
                    k.proximaConsulta = new Timestamp(agora + UMA_HORA_MS);
                    repo.gravarControle(k);
                    repo.log(cnpjLoja, usuario, autorizadoPor, "CONSULTA_NSU", null, r.cStat, r.xMotivo, "NSU " + k.ultNsu);
                    throw new ConsultaBloqueadaException("A SEFAZ bloqueou as consultas deste CNPJ por 1 hora (656 - "
                            + r.xMotivo + ").\nNova consulta liberada às " + hora(k.proximaConsulta) + ".", k.proximaConsulta);
                }

                if (r.semDocumentos()) {
                    if (!r.ultNSU.isEmpty()) k.ultNsu = r.ultNSU;
                    if (!r.maxNSU.isEmpty()) k.maxNsu = r.maxNSU;
                    k.proximaConsulta = new Timestamp(agora + UMA_HORA_MS);
                    repo.gravarControle(k);
                    repo.log(cnpjLoja, usuario, autorizadoPor, "CONSULTA_NSU", null, r.cStat, r.xMotivo,
                            "Sem documentos novos. NSU " + k.ultNsu);
                    break;
                }

                if (!r.comDocumentos()) {
                    repo.gravarControle(k);
                    repo.log(cnpjLoja, usuario, autorizadoPor, "CONSULTA_NSU", null, r.cStat, r.xMotivo, "NSU " + k.ultNsu);
                    throw new Exception("A SEFAZ recusou a consulta: " + r.cStat + " - " + r.xMotivo);
                }

                // 138: documentos localizados
                for (DistribuicaoDFeService.DocumentoDFe d : r.documentos) processarDocumento(d, res);
                k.ultNsu = r.ultNSU;
                k.maxNsu = r.maxNSU;
                boolean fimDaFila = numero(r.ultNSU) >= numero(r.maxNSU);
                k.proximaConsulta = fimDaFila ? new Timestamp(agora + UMA_HORA_MS) : null;
                repo.gravarControle(k);   // grava a cada lote: se cair a internet, continua de onde parou
                repo.log(cnpjLoja, usuario, autorizadoPor, "CONSULTA_NSU", null, r.cStat, r.xMotivo,
                        r.documentos.size() + " documento(s). NSU " + r.ultNSU + " de " + r.maxNSU);
                if (fimDaFila) break;
                if (lote == MAX_LOTES_POR_CONSULTA) res.haMais = true;
            }
            res.ultNsu = k.ultNsu;
            res.maxNsu = k.maxNsu;
            res.proximaConsulta = k.proximaConsulta;
            return res;
        } finally {
            repo.liberarTrava(trava, cnpjLoja, tpAmb);
        }
    }

    /** Grava um documento recebido. Um documento com problema não interrompe os demais. */
    void processarDocumento(DistribuicaoDFeService.DocumentoDFe d, Resultado res) {
        res.documentos++;
        try {
            Object o = LeitorDocumentoSefaz.ler(d.xml);
            if (o instanceof NotaSefaz) {
                NotaSefaz n = (NotaSefaz) o;
                if (!NotaSefaz.chaveValida(n.chave)) { res.ignorados++; return; }
                n.nsu = d.nsu;
                n.origem = NotaSefaz.ORIGEM_SEFAZ;
                repo.salvarNota(n, cnpjLoja, tpAmb);
                if (n.temXmlCompleto()) res.completas++;
                else res.resumos++;
            } else if (o instanceof LeitorDocumentoSefaz.Evento) {
                repo.aplicarEvento((LeitorDocumentoSefaz.Evento) o, cnpjLoja, tpAmb);
                res.eventos++;
            } else {
                res.ignorados++;   // ex.: resumo de evento de CT-e/MDF-e
            }
        } catch (Exception e) {
            res.comErro++;
            repo.log(cnpjLoja, usuario, autorizadoPor, "ERRO_DOCUMENTO", null, "", "", "NSU " + d.nsu + ": " + e.getMessage());
        }
    }

    // =========================================================================
    // CONSULTA POR CHAVE (baixar o XML completo de uma nota)
    // =========================================================================
    /** @return true se o XML completo já está no banco depois da consulta. */
    public boolean baixarPorChave(String chave) throws Exception {
        if (!NotaSefaz.chaveValida(chave)) throw new Exception("Chave de acesso inválida: " + chave);
        verificarBloqueio();
        int usadas = repo.consultasPorChaveUltimaHora(cnpjLoja);
        if (usadas >= LIMITE_CONSULTAS_CHAVE_HORA) {
            throw new ConsultaBloqueadaException("Limite de consultas por chave atingido (" + usadas + " na última hora; a SEFAZ "
                    + "aceita 20).\nUse \"Consultar SEFAZ\" (o XML chega pela fila de documentos) ou tente mais tarde.",
                    new Timestamp(System.currentTimeMillis() + UMA_HORA_MS));
        }
        DistribuicaoDFeService.Retorno r = fonte.consultarPorChave(chave);
        repo.log(cnpjLoja, usuario, autorizadoPor, "CONSULTA_CHAVE", chave, r.cStat, r.xMotivo, "");
        if (r.consumoIndevido()) {
            NotasSefazRepository.Controle k = repo.lerControle(cnpjLoja, tpAmb);
            k.proximaConsulta = new Timestamp(System.currentTimeMillis() + UMA_HORA_MS);
            k.ultimoCStat = r.cStat;
            k.ultimoMotivo = r.xMotivo;
            repo.gravarControle(k);
            throw new ConsultaBloqueadaException("A SEFAZ bloqueou as consultas deste CNPJ por 1 hora (656).",
                    k.proximaConsulta);
        }
        Resultado res = new Resultado();
        for (DistribuicaoDFeService.DocumentoDFe d : r.documentos) processarDocumento(d, res);
        return repo.carregarXml(chave) != null;
    }

    /**
     * XML completo para integrar na Entrada. Se ainda não houver, envia a Ciência da Operação
     * (se a loja ainda não manifestou) e tenta baixar pela chave.
     */
    public String obterXmlParaIntegrar(NotaSefaz n, EnvioEvento envio) throws Exception {
        String xml = repo.carregarXml(n.chave);
        if (xml != null) return xml;
        if (!NotaSefaz.AUTORIZADA.equals(n.situacao)) {
            throw new Exception("Esta nota está " + n.situacao + " na SEFAZ e não pode entrar no estoque.");
        }
        if (n.manifestacao == null || n.manifestacao.isEmpty()) {
            progresso.accept("Enviando Ciência da Operação para liberar o XML...");
            List<String> erros = manifestar(java.util.Collections.singletonList(n.chave),
                    ManifestacaoDestinatarioService.CIENCIA, null, envio);
            if (!erros.isEmpty()) throw new Exception(erros.get(0));
            n.manifestacao = ManifestacaoDestinatarioService.CIENCIA;
        }
        for (int t = 1; t <= TENTATIVAS_APOS_CIENCIA; t++) {
            progresso.accept("Baixando o XML completo da SEFAZ (" + t + "/" + TENTATIVAS_APOS_CIENCIA + ")...");
            if (baixarPorChave(n.chave)) return repo.carregarXml(n.chave);
            if (t < TENTATIVAS_APOS_CIENCIA) Thread.sleep(ESPERA_ENTRE_TENTATIVAS_MS);
        }
        throw new Exception("A Ciência da Operação está registrada, mas a SEFAZ ainda não liberou o XML completo.\n"
                + "Isso costuma levar alguns minutos. Tente \"Integrar\" de novo mais tarde.");
    }

    // =========================================================================
    // MANIFESTAÇÃO DO DESTINATÁRIO
    // =========================================================================
    /** Envia o evento para cada chave. @return mensagens de erro (vazia = todas aceitas). */
    public List<String> manifestar(List<String> chaves, String tpEvento, String justificativa, EnvioEvento envio) {
        List<String> erros = new ArrayList<>();
        String desc = descricaoSefaz(tpEvento);
        for (String chave : chaves) {
            progresso.accept(NotaSefaz.descricaoEvento(tpEvento) + ": " + chave + "...");
            try {
                ManifestacaoDestinatarioService.Resultado r = envio.enviar(chave, tpEvento, desc, justificativa);
                repo.log(cnpjLoja, usuario, autorizadoPor, "MANIFESTACAO_" + tpEvento, chave, r.cStat, r.xMotivo, r.protocolo);
                if (r.sucesso) {
                    repo.registrarManifestacao(chave, tpEvento, new Timestamp(System.currentTimeMillis()));
                } else {
                    erros.add("Nota " + chave.substring(25, 34) + ": " + r.cStat + " - " + r.xMotivo);
                }
            } catch (Exception e) {
                erros.add("Nota " + chave.substring(25, 34) + ": " + e.getMessage());
                repo.log(cnpjLoja, usuario, autorizadoPor, "MANIFESTACAO_" + tpEvento, chave, "", "", "ERRO: " + e.getMessage());
            }
        }
        return erros;
    }

    /** Texto do campo descEvento exigido pela SEFAZ (sem acento). */
    public static String descricaoSefaz(String tpEvento) {
        switch (tpEvento) {
            case ManifestacaoDestinatarioService.CONFIRMACAO: return "Confirmacao da Operacao";
            case ManifestacaoDestinatarioService.CIENCIA: return "Ciencia da Operacao";
            case ManifestacaoDestinatarioService.DESCONHECIMENTO: return "Desconhecimento da Operacao";
            case ManifestacaoDestinatarioService.NAO_REALIZADA: return "Operacao nao Realizada";
            default: throw new IllegalArgumentException("Evento inválido: " + tpEvento);
        }
    }

    private void verificarBloqueio() throws Exception {
        NotasSefazRepository.Controle k = repo.lerControle(cnpjLoja, tpAmb);
        if ("656".equals(k.ultimoCStat) && k.proximaConsulta != null
                && k.proximaConsulta.getTime() > System.currentTimeMillis()) {
            throw new ConsultaBloqueadaException("A SEFAZ bloqueou as consultas deste CNPJ. Liberado às "
                    + hora(k.proximaConsulta) + ".", k.proximaConsulta);
        }
    }

    static long numero(String nsu) {
        try {
            return nsu == null || nsu.trim().isEmpty() ? 0 : Long.parseLong(nsu.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    static String hora(Timestamp t) {
        return t == null ? "" : new SimpleDateFormat("dd/MM HH:mm").format(t);
    }
}
