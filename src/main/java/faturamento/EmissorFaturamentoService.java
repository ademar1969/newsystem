package faturamento;

import numeracao.AgenteSequencia;

import fiscal.ConfigFiscal;
import fiscal.DanfeNfePdf;
import fiscal.DestinatarioNfe;
import fiscal.NfceRepository;
import fiscal.RetornoNfce;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Emissao da NF-e (modelo 55) dos pedidos selecionados no Modulo Faturamento, DIRETO na SEFAZ.
 *
 * Usa a MESMA numeracao da NF-e do caixa (controle_numeracao / nfce_notas modelo 55), com as mesmas
 * protecoes: reenvio com o mesmo numero apos rejeicao, "sem resposta" nunca gera numero novo,
 * duplicidade descarta o numero. Uma instancia por tela.
 */
public class EmissorFaturamentoService {

    private final FaturamentoRepository repo = new FaturamentoRepository();
    private final NfceRepository numeracao = new NfceRepository();
    private final NfeFaturamentoNotaBuilder builder = new NfeFaturamentoNotaBuilder();
    private final fiscal.sefaz.SefazNfeClient sefaz = new fiscal.sefaz.SefazNfeClient();

    private String bloqueio = null;
    private int idFat = 0;
    private int idNotaControle = 0;
    private int numero = 0;
    private int tentativa = 1;
    private boolean anteriorSemResposta = false;
    private String pedidosEmAndamento = "";

    public static class Resultado {
        public boolean autorizada;
        public int numero;
        public String chave = "", protocolo = "";
        public File pdf;
        public String json = "";
        public final List<String> erros = new ArrayList<>();
    }

    /** true se ha numero reservado aguardando nova tentativa nesta tela. */
    public boolean temNumeroPendente() { return idFat != 0; }

    public int getNumeroPendente() { return numero; }

    /** Pedidos da nota em andamento (ids separados por virgula). */
    public String getPedidosEmAndamento() { return pedidosEmAndamento; }

    /** Tentativa anterior sem resposta: nao pode trocar os pedidos antes de conferir no painel. */
    public boolean aguardandoConferencia() { return idFat != 0 && anteriorSemResposta; }

    public String getBloqueio() { return bloqueio; }

    static String assinatura(List<PedidoFat> pedidos) {
        List<Long> ids = new ArrayList<>();
        for (PedidoFat p : pedidos) ids.add(p.idVenda);
        java.util.Collections.sort(ids);
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) sb.append(sb.length() > 0 ? "," : "").append(id);
        return sb.toString();
    }

    static List<Long> ids(List<PedidoFat> pedidos) {
        List<Long> l = new ArrayList<>();
        for (PedidoFat p : pedidos) l.add(p.idVenda);
        return l;
    }

    public Resultado emitir(List<PedidoFat> pedidos, List<ItemFat> itens, DestinatarioNfe dest, DadosNotaFat dados,
                            String usuario) {
        Resultado res = new Resultado();
        if (bloqueio != null) {
            res.erros.add(bloqueio);
            return res;
        }
        boolean sefazRespondeu = false;   // false = a nota NAO saiu deste computador
        try {
            ConfigFiscal.carregar();
            String ass = assinatura(pedidos);

            // Trocou os pedidos com um numero ainda em andamento
            if (idFat != 0 && !ass.equals(pedidosEmAndamento)) {
                if (anteriorSemResposta) {
                    res.erros.add("A NF-e " + numero + " (pedidos " + pedidosEmAndamento + ") ficou SEM RESPOSTA.");
                    res.erros.add("Reenvie com os mesmos pedidos (o sistema consulta a SEFAZ antes) antes de faturar outros pedidos.");
                    return res;
                }
                idFat = 0; // o numero rejeitado fica REJEITADA e sera reaproveitado pela proxima reserva
            }

            // Outro terminal faturou algum pedido nesse meio tempo?
            if (idFat == 0) {
                List<Long> ja = repo.pedidosJaFaturados(pedidos);
                if (!ja.isEmpty()) {
                    res.erros.add("Pedido(s) " + ja + " já possuem nota/cupom. Atualize a pesquisa.");
                    return res;
                }
            }

            List<ItemFat> itensNota = NfeFaturamentoNotaBuilder.itensDaNota(itens, dados.agruparItensIguais);
            BigDecimal total = NfeFaturamentoNotaBuilder.total(itensNota);

            // Confere tributacao / dados do XML ANTES de reservar numero e gravar a nota.
            // Erro aqui (CST/CSOSN, NCM, municipio...) nao vai para a SEFAZ e nao pode bloquear os pedidos.
            try {
                int numTeste = idFat != 0 ? numero : Math.max(numeroPrevisto(), 1);
                fiscal.sefaz.NfeXml.gerar(builder.montar(numTeste, dest, itensNota, dados, ids(pedidos)));
            } catch (IllegalArgumentException | IllegalStateException erroDados) {
                res.erros.add("Erro nos dados da nota (tributação/cadastro). NADA foi enviado à SEFAZ "
                        + "e os pedidos continuam liberados:\n" + erroDados.getMessage());
                res.erros.add("Corrija o cadastro do produto/cliente ou a configuração fiscal e clique em Emitir de novo.");
                return res;
            }

            if (idFat == 0) {
                int[] reserva = numeracao.reservarNumero("55", ConfigFiscal.SERIE_NFE, dest.cpfCnpj);
                idNotaControle = reserva[0];
                numero = reserva[1];
                tentativa = reserva[2];
                idFat = repo.criarNota(idNotaControle, numero, ConfigFiscal.SERIE_NFE, pedidos.get(0).idCliente, dest.nome,
                        dest.cpfCnpj, dados, total, pedidos, usuario);
                pedidosEmAndamento = ass;
                anteriorSemResposta = false;
            } else {
                tentativa = numeracao.novaTentativa(idNotaControle);
                repo.atualizarSituacao(idFat, 0, "PENDENTE", null, tentativa);
            }
            res.numero = numero;

            fiscal.sefaz.NotaFiscal nota = builder.montar(numero, dest, itensNota, dados, ids(pedidos));
            String base = "FAT_NFE_" + numero + "_T" + tentativa;

            RetornoNfce r = sefaz.autorizar(nota);
            sefazRespondeu = true;
            // chave desta tentativa no banco: o Agente de Sequencia consulta a SEFAZ de qualquer computador
            AgenteSequencia.registrarChaveEnviada(idNotaControle, r.chave, r.autorizada);
            res.json = r.xmlEnviado;
            if (!r.xmlEnviado.isEmpty()) gravar(base + "_enviado.xml", r.xmlEnviado);
            gravar(base + "_retorno.log", "cStat " + r.cStat + " - " + r.motivo + "\n\n" + (r.semResposta ? r.motivo : r.respostaBruta));

            if (r.autorizada) {
                res.chave = r.chave;
                res.protocolo = r.protocolo;
                salvarXml(r);
                res.pdf = salvarPdf(r);
                try {
                    repo.confirmarAutorizacao(idFat, idNotaControle, r.chave, r.protocolo, r.motivo,
                            res.pdf == null ? null : res.pdf.getAbsolutePath(), total, dados.descricaoCondicao);
                } catch (Exception gravacao) {
                    gravacao.printStackTrace();
                    bloqueio = "A NF-e " + numero + " JA FOI AUTORIZADA (chave " + r.chave + "), mas houve erro ao gravar "
                            + "no banco. NAO emita novamente estes pedidos.";
                    try {
                        repo.atualizarSituacao(idFat, idNotaControle, "AUTORIZADA", "AUTORIZADA, MAS ERRO AO GRAVAR: "
                                + gravacao.getMessage() + " | CHAVE " + r.chave + " | PROT " + r.protocolo, tentativa);
                    } catch (Exception ignorado) { }
                    res.erros.add(bloqueio);
                    res.erros.add("Erro: " + gravacao.getMessage());
                    return res;
                }
                repo.registrarEmNotasFiscais(pedidos.get(0).idVenda, numero, ConfigFiscal.SERIE_NFE, ConfigFiscal.NUM_CAIXA,
                        dest.nome, r.chave, total);
                idFat = 0;
                pedidosEmAndamento = "";
                res.autorizada = true;
                return res;
            }

            if (r.isDuplicidade() && anteriorSemResposta) {
                repo.atualizarSituacao(idFat, idNotaControle, "VERIFICAR", r.cStat + " - " + r.motivo, tentativa);
                res.erros.add("A NF-e " + numero + " provavelmente JÁ FOI AUTORIZADA na tentativa anterior.");
                res.erros.add("Consulte a chave no portal da NF-e. Os pedidos ficam bloqueados até a conferência.");
                bloqueio = "Confira a NF-e " + numero + " no portal da NF-e antes de emitir de novo.";
                idFat = 0;
                return res;
            }
            anteriorSemResposta = r.semResposta;

            if (r.semResposta) {
                repo.atualizarSituacao(idFat, idNotaControle, "SEM_RESPOSTA", r.motivo, tentativa);
                res.erros.add(r.motivo);
                res.erros.add(r.naoEnviada ? "A nota NÃO foi enviada (a SEFAZ não recebeu nada). Resolva o problema acima e emita de novo: será usado o mesmo número (" + numero + ")."
                        : "A nota pode ter sido autorizada. Clique em Emitir de novo: o sistema consulta a SEFAZ antes e usa o mesmo número (" + numero + ").");
            } else if (r.isDuplicidade()) {
                repo.atualizarSituacao(idFat, idNotaControle, r.isDenegada() ? "DENEGADA" : "DESCARTADA", r.cStat + " - " + r.motivo, tentativa);
                if (r.isDenegada()) salvarXml(r);
                res.erros.add("Número " + numero + " já utilizado na SEFAZ (" + r.cStat + " - " + r.motivo + ").");
                res.erros.add("Confira o ULTIMO_NUMERO do modelo 55 na controle_numeracao. Na próxima tentativa será usado outro número.");
                idFat = 0;
                pedidosEmAndamento = "";
            } else {
                repo.atualizarSituacao(idFat, idNotaControle, "REJEITADA", r.cStat + " - " + r.motivo, tentativa);
                res.erros.add("Rejeição " + (r.cStat.isEmpty() ? "" : r.cStat + " - ") + r.motivo);
                res.erros.add("Corrija e clique em Emitir de novo: será usado o mesmo número (" + numero + ").");
            }
        } catch (Throwable e) {
            e.printStackTrace();
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            res.erros.add("Erro na emissão da NF-e: " + msg);
            if (idFat != 0 && !sefazRespondeu) {
                // Erro ao montar o XML: a nota nao chegou a ser enviada. Nao deixa PENDENTE (bloquearia os pedidos).
                try {
                    repo.atualizarSituacao(idFat, idNotaControle, "REJEITADA", "Erro antes do envio: " + msg, tentativa);
                } catch (Exception ignorado) { }
                res.erros.add("A nota NÃO foi enviada à SEFAZ e os pedidos continuam liberados. "
                        + "Corrija e clique em Emitir de novo (será usado o mesmo número " + numero + ").");
            } else if (idFat != 0) {
                res.erros.add("Se o erro ocorreu depois do envio, confira a NF-e " + numero
                        + ": clique em Emitir de novo (o sistema consulta a SEFAZ antes de reenviar).");
            }
        }
        return res;
    }

    /** XML (sem assinatura) como seria enviado agora (numero previsto). */
    public String jsonPrevio(List<PedidoFat> pedidos, List<ItemFat> itens, DestinatarioNfe dest, DadosNotaFat dados) throws Exception {
        return xmlPrevio(pedidos, itens, dest, dados).replace("><", ">\n<");
    }

    private String xmlPrevio(List<PedidoFat> pedidos, List<ItemFat> itens, DestinatarioNfe dest, DadosNotaFat dados) throws Exception {
        ConfigFiscal.carregar();
        int num = Math.max(numeroPrevisto(), 1);
        List<ItemFat> itensNota = NfeFaturamentoNotaBuilder.itensDaNota(itens, dados.agruparItensIguais);
        try {
            return fiscal.sefaz.NfeXml.gerar(builder.montar(num, dest, itensNota, dados, ids(pedidos))).xml;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new Exception("Corrija antes de emitir:\n" + e.getMessage());
        }
    }

    public int numeroPrevisto() {
        if (idFat != 0) return numero;
        try {
            return numeracao.proximoNumeroPrevisto("55", ConfigFiscal.SERIE_NFE);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * DANFE de pre-visualizacao gerado pelo sistema (tarja "PRE-VISUALIZACAO - SEM VALOR FISCAL").
     * Nao vai para a SEFAZ e nao consome numero. Retorna o arquivo PDF salvo.
     */
    public File previaDanfe(List<PedidoFat> pedidos, List<ItemFat> itens, DestinatarioNfe dest, DadosNotaFat dados) throws Exception {
        String xml = xmlPrevio(pedidos, itens, dest, dados);
        Path pasta = pasta().resolve("previas");
        Files.createDirectories(pasta);
        return DanfeNfePdf.gerar(xml, pasta.resolve("PREVIA_NFE_" + System.currentTimeMillis() + ".pdf").toFile());
    }

    // ------------------------------------------------------------------
    /** DANFE A4 gerado pelo sistema a partir do XML autorizado. */
    private File salvarPdf(RetornoNfce r) {
        try {
            return DanfeNfePdf.gerar(r.xml, pasta().resolve("DANFE_NFE_" + r.chave + ".pdf").toFile());
        } catch (Exception e) {
            System.err.println("[Faturamento] Nao foi possivel gerar o DANFE: " + e);
            return null;
        }
    }

    private void salvarXml(RetornoNfce r) {
        if (r.xml == null || r.xml.isEmpty()) return;
        try {
            Path p = pasta().resolve("xml");
            Files.createDirectories(p);
            Files.write(p.resolve(r.chave + "-nfe.xml"), r.xml.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[Faturamento] Nao foi possivel salvar o XML: " + e);
        }
        // copia organizada: PASTA_FISCAL/CNPJ/ANO/MES/NF-E|NFCE (servidor; sem servidor, C:/FISCAL)
        fiscal.XmlMensal.gravar(r.chave, r.chave + "-nfe.xml", r.xml);
    }

    /** XML autorizado da nota (para enviar ao cliente). null se nao estiver neste computador. */
    public File xmlDaNota(String chave) {
        try {
            ConfigFiscal.carregar();
            File f = pasta().resolve("xml").resolve(chave + "-nfe.xml").toFile();
            return f.isFile() ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** DANFE de uma nota autorizada (reimpressao): usa o PDF salvo ou gera de novo pelo XML salvo. */
    public File baixarDanfe(String chave) throws Exception {
        ConfigFiscal.carregar();
        Path arq = pasta().resolve("DANFE_NFE_" + chave + ".pdf");
        if (Files.exists(arq)) return arq.toFile();
        Path xml = pasta().resolve("xml").resolve(chave + "-nfe.xml");
        if (!Files.exists(xml)) {
            throw new Exception("O XML desta NF-e não está neste computador (" + xml + ").\n"
                    + "Copie o XML para essa pasta ou baixe-o pelo portal da NF-e.");
        }
        return DanfeNfePdf.gerar(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8), arq.toFile());
    }

    private void gravar(String nome, String conteudo) {
        try {
            Files.write(pasta().resolve(nome), conteudo.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[Faturamento] Nao foi possivel gravar " + nome + ": " + e);
        }
    }

    private static Path pasta() throws Exception {
        Path p = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
        Files.createDirectories(p);
        return p;
    }
}
