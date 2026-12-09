package fiscal;

import numeracao.AgenteSequencia;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Emissao da NF-e (modelo 55) DIRETO na SEFAZ no fechamento da venda.
 * Numeracao controlada pelo sistema (controle_numeracao modelo 55), igual a NFC-e:
 * reserva com trava, reenvio com o mesmo numero e reaproveitamento de numeros rejeitados.
 * Uma instancia por tela de recebimento.
 */
public class EmissorNfeService {

    private final NfceRepository repo = new NfceRepository();
    private final NfeNotaBuilder builder = new NfeNotaBuilder();
    private final fiscal.sefaz.SefazNfeClient sefaz = new fiscal.sefaz.SefazNfeClient();

    /** Motivo pelo qual nao se deve reenviar (autorizada sem gravar). null = liberado. */
    private String bloqueio = null;

    // Numero em andamento nesta tela (reenvios usam o mesmo numero)
    private int idNotaEmAndamento = 0;
    private int numeroEmAndamento = 0;
    private int tentativaEmAndamento = 1;
    private boolean tentativaAnteriorSemResposta = false;

    /** Itens de um pedido ja finalizado (itens_venda). null = usa a pre_vendas (fluxo normal do caixa). */
    private List<ItemNfce> itensInformados = null;
    /** 1.23.0: texto por item na nota (infAdProd), pela ID_PRE_VENDA - App de Vendas (codigo do cliente). */
    private java.util.Map<Integer, String> textoPorItem = java.util.Collections.emptyMap();

    public void setInformacaoAdicionalItens(java.util.Map<Integer, String> textos) {
        textoPorItem = textos == null ? java.util.Collections.<Integer, String>emptyMap() : textos;
    }
    private long vendaInformada = 0;

    /**
     * Emite a NF-e de um PEDIDO JA FINALIZADO (vendas / itens_venda), pelo painel de Pedidos
     * Finalizados. Mesma emissao do caixa; so os itens vem do pedido. A nota fica ligada ao pedido.
     */
    public EmissorNfceService.Resultado emitirVenda(long idVenda, int codCliente, int idCadastro, String ipTerminal,
                                                    String cpfCnpjTela, String cfopTela, String formaPagamento,
                                                    double totalPedido) {
        EmissorNfceService.Resultado res;
        try {
            ConfigFiscal.carregar();
            itensInformados = repo.carregarItensDaVenda(idVenda);
            vendaInformada = idVenda;
        } catch (Throwable e) {
            res = new EmissorNfceService.Resultado();
            res.erros.add(e.getMessage() == null ? e.toString() : e.getMessage());
            return res;
        }
        try {
            res = emitir(codCliente, idCadastro, ipTerminal, cpfCnpjTela, cfopTela, formaPagamento, totalPedido);
        } finally {
            itensInformados = null;
            vendaInformada = 0;
        }
        if (res.autorizada) {
            repo.registrarVinculoVenda(idVenda, "55", ConfigFiscal.SERIE_NFE, res.numero, res.chave, res.idPedido);
        }
        return res;
    }

    /** Resultado para a tela (mesma estrutura da NFC-e). */
    public EmissorNfceService.Resultado emitir(int codCliente, int idCadastro, String ipTerminal, String cpfCnpjTela,
                                               String cfopTela, String formaPagamento, double totalTela) {
        EmissorNfceService.Resultado res = new EmissorNfceService.Resultado();
        if (bloqueio != null) {
            res.erros.add(bloqueio);
            return res;
        }
        boolean sefazRespondeu = false;   // false = a nota NAO saiu deste computador
        try {
            ConfigFiscal.carregar();
            Preparo p = preparar(codCliente, idCadastro, ipTerminal, cpfCnpjTela, cfopTela, totalTela, res.erros);
            res.valorServicos = p.valorServicos;
            if (!res.erros.isEmpty()) return res;

            // Numero: reaproveita o da tentativa anterior desta tela, um rejeitado, ou o proximo
            if (idNotaEmAndamento == 0) {
                int[] reserva = repo.reservarNumero("55", ConfigFiscal.SERIE_NFE, p.dest.cpfCnpj);
                idNotaEmAndamento = reserva[0];
                numeroEmAndamento = reserva[1];
                tentativaEmAndamento = reserva[2];
            } else {
                tentativaEmAndamento = repo.novaTentativa(idNotaEmAndamento);
            }
            res.numero = numeroEmAndamento;

            res.itensEnviados.addAll(p.itens);
            fiscal.sefaz.NotaFiscal nota = builder.montar(numeroEmAndamento, p.dest, p.itens, p.cfop,
                    NfceNotaBuilder.codigoPagamento(formaPagamento), p.total, "PEDIDO " + p.pedidoPreVenda);
            String base = "NFE_" + numeroEmAndamento + "_T" + tentativaEmAndamento;

            RetornoNfce r = sefaz.autorizar(nota);
            sefazRespondeu = true;
            // chave desta tentativa no banco: o Agente de Sequencia consulta a SEFAZ de qualquer computador
            AgenteSequencia.registrarChaveEnviada(idNotaEmAndamento, r.chave, r.autorizada);
            res.jsonEnviado = r.xmlEnviado;
            if (!r.xmlEnviado.isEmpty()) gravar(base + "_enviado.xml", r.xmlEnviado);
            gravar(base + "_retorno.log", "cStat " + r.cStat + " - " + r.motivo + "\n\n" + (r.semResposta ? r.motivo : r.respostaBruta));

            if (r.autorizada) {
                res.chave = r.chave;
                res.protocolo = r.protocolo;
                salvarXml(r);
                res.pdf = salvarPdf(r);
                try {
                    res.idPedido = repo.confirmarAutorizacaoNfe(idNotaEmAndamento, r, numeroEmAndamento, p.itens, ipTerminal,
                            codCliente, p.dest.nome, p.total, formaPagamento,
                            res.pdf == null ? null : res.pdf.getAbsolutePath());
                } catch (Exception gravacao) {
                    gravacao.printStackTrace();
                    bloqueio = "A NF-e " + numeroEmAndamento + " JA FOI AUTORIZADA (chave " + r.chave + "), mas houve erro "
                            + "ao gravar a venda no banco. NAO emita novamente.";
                    try {
                        repo.atualizarSituacao(idNotaEmAndamento, "AUTORIZADA", "AUTORIZADA, MAS ERRO AO GRAVAR: "
                                + gravacao.getMessage() + " | CHAVE " + r.chave + " | PROT " + r.protocolo, p.dest.cpfCnpj);
                    } catch (Exception ignorado) { }
                    res.erros.add(bloqueio);
                    res.erros.add("Erro: " + gravacao.getMessage());
                    return res;
                }
                idNotaEmAndamento = 0;
                res.autorizada = true;
                return res;
            }

            // Mesmo numero ja usado e a tentativa anterior ficou sem resposta: provavelmente autorizada
            if (r.isDuplicidade() && tentativaAnteriorSemResposta) {
                repo.atualizarSituacao(idNotaEmAndamento, "VERIFICAR", r.cStat + " - " + r.motivo, p.dest.cpfCnpj);
                res.erros.add("A NF-e " + numeroEmAndamento + " provavelmente ja foi AUTORIZADA na tentativa anterior.");
                res.erros.add("Consulte a chave no portal da NF-e (www.nfe.fazenda.gov.br). Venda NAO finalizada.");
                bloqueio = "Confira a NF-e " + numeroEmAndamento + " no portal da NF-e antes de emitir de novo.";
                idNotaEmAndamento = 0;
                return res;
            }
            tentativaAnteriorSemResposta = r.semResposta;

            if (r.semResposta) {
                repo.atualizarSituacao(idNotaEmAndamento, "SEM_RESPOSTA", r.motivo, p.dest.cpfCnpj);
                res.erros.add(r.motivo);
                res.erros.add(r.naoEnviada ? "A nota NÃO foi enviada (a SEFAZ não recebeu nada). Resolva o problema acima e emita de novo: será usado o mesmo número (" + numeroEmAndamento + ")."
                        : "A nota pode ter sido autorizada. Tente de novo: o sistema consulta a SEFAZ antes e usa o mesmo numero (" + numeroEmAndamento + ").");
            } else if (r.isDuplicidade()) {
                repo.atualizarSituacao(idNotaEmAndamento, r.isDenegada() ? "DENEGADA" : "DESCARTADA", r.cStat + " - " + r.motivo, p.dest.cpfCnpj);
                if (r.isDenegada()) salvarXml(r);
                res.erros.add("Numero " + numeroEmAndamento + " ja utilizado na SEFAZ (" + r.cStat + " - " + r.motivo + ").");
                res.erros.add("Confira o ULTIMO_NUMERO do modelo 55 na controle_numeracao. Na proxima tentativa sera usado outro numero.");
                idNotaEmAndamento = 0;
            } else {
                repo.atualizarSituacao(idNotaEmAndamento, "REJEITADA", r.cStat + " - " + r.motivo, p.dest.cpfCnpj);
                res.erros.add("Rejeicao " + (r.cStat.isEmpty() ? "" : r.cStat + " - ") + r.motivo);
                res.erros.add("Corrija e aperte F12 de novo: sera usado o mesmo numero (" + numeroEmAndamento + ").");
            }
        } catch (Throwable e) {
            e.printStackTrace();
            String msgErro = e.getMessage() == null ? e.toString() : e.getMessage();
            res.erros.add("Erro na emissao da NF-e: " + msgErro);
            if (idNotaEmAndamento != 0 && !sefazRespondeu) {
                // Erro ANTES do envio (XML, assinatura, certificado): nada chegou na SEFAZ.
                // Nao deixa o numero PENDENTE: volta para REJEITADA e sera reaproveitado (nao fura a sequencia).
                try {
                    repo.atualizarSituacao(idNotaEmAndamento, "REJEITADA", "Erro antes do envio: " + msgErro, null);
                } catch (Exception ignorado) { }
                res.erros.add("A NF-e NAO foi enviada a SEFAZ. Corrija e aperte F12 de novo: sera usado o mesmo numero ("
                        + numeroEmAndamento + ").");
            } else if (idNotaEmAndamento != 0) {
                res.erros.add("Se o erro ocorreu depois do envio, confira a NF-e "
                        + numeroEmAndamento + ": aperte F12 de novo (o sistema consulta a SEFAZ antes de reenviar).");
            }
        }
        return res;
    }

    /** XML (sem assinatura) como sera enviado (aba "Visualizar XML"). */
    public String previaJson(int codCliente, int idCadastro, String ipTerminal, String cpfCnpjTela, String cfopTela,
                             String formaPagamento, double totalTela) throws Exception {
        ConfigFiscal.carregar();
        List<String> erros = new java.util.ArrayList<>();
        Preparo p = preparar(codCliente, idCadastro, ipTerminal, cpfCnpjTela, cfopTela, totalTela, erros);
        int numero;
        try {
            numero = idNotaEmAndamento != 0 ? numeroEmAndamento : repo.proximoNumeroPrevisto("55", ConfigFiscal.SERIE_NFE);
        } catch (Exception semNumeracao) {
            numero = 0;
            erros.add("Numeracao da NF-e nao cadastrada: INSERT INTO controle_numeracao VALUES ('55', "
                    + ConfigFiscal.SERIE_NFE + ", <ultimo numero de NF-e>);");
        }
        if (numero == 0 && erros.isEmpty()) erros.add("Numeracao da NF-e (modelo 55) nao cadastrada na controle_numeracao.");
        String xml;
        try {
            xml = fiscal.sefaz.NfeXml.gerar(builder.montar(Math.max(numero, 1), p.dest, p.itens, p.cfop,
                    NfceNotaBuilder.codigoPagamento(formaPagamento), p.total, "PEDIDO " + p.pedidoPreVenda)).xml.replace("><", ">\n<");
        } catch (IllegalArgumentException | IllegalStateException e) {
            xml = "";
            erros.add(e.getMessage());
        }
        return (erros.isEmpty() ? "" : "<!-- ATENCAO - corrija antes de emitir:\n - " + String.join("\n - ", erros) + "\n-->\n") + xml;
    }

    /** 1.11.0: natureza da operacao da nota (vazio = "VENDA DE MERCADORIA"). Usado pelo app do celular. */
    public void setNaturezaOperacao(String natureza) { builder.naturezaOperacao = natureza == null ? "" : natureza; }

    /** 1.30.0: vencimentos do crediario (null/vazio = uma parcela no dia da emissao). Vale para as proximas emissoes desta tela. */
    public void setVencimentos(List<java.time.LocalDate> vencimentos) { builder.vencimentos = vencimentos; }

    /** true se ha numero de NF-e reservado e nao autorizado nesta tela. */
    public boolean temNumeroPendente() { return idNotaEmAndamento != 0; }

    public int getNumeroPendente() { return numeroEmAndamento; }

    // ------------------------------------------------------------------

    private static class Preparo {
        List<ItemNfce> itens;
        DestinatarioNfe dest;
        String cfop;
        BigDecimal total = BigDecimal.ZERO;
        int pedidoPreVenda;
        BigDecimal valorServicos = BigDecimal.ZERO;
    }

    private Preparo preparar(int codCliente, int idCadastro, String ip, String cpfCnpjTela, String cfopTela,
                             double totalTela, List<String> erros) throws Exception {
        Preparo p = new Preparo();
        p.itens = itensInformados != null ? itensInformados : repo.carregarItens(codCliente, ip);
        for (ItemNfce it : p.itens) {
            String tx = textoPorItem.get(it.idPreVenda);
            if (tx != null && !tx.trim().isEmpty()) it.informacaoAdicional = tx.trim();
        }
        // 1.13.0: os itens de SERVICO saem na NFS-e; a NF-e leva so os produtos
        java.math.BigDecimal servicos = nfse.SeparaServicos.tirarServicos(p.itens);
        p.valorServicos = servicos;
        if (servicos.signum() > 0) {
            totalTela = java.math.BigDecimal.valueOf(totalTela).subtract(servicos).setScale(2, java.math.RoundingMode.HALF_UP).doubleValue();
            if (p.itens.isEmpty()) {
                erros.add(nfse.SeparaServicos.mensagemSoServico("NF-e"));
                return p;
            }
        }
        if (itensInformados != null) p.pedidoPreVenda = (int) vendaInformada; // identifica pelo numero do pedido
        if (!p.itens.isEmpty() && ItemEspecial.itensDaNota(p.itens) == 0) erros.add(ItemEspecial.MSG_SO_SEM_VALOR);
        for (ItemNfce it : p.itens) {
            if (itensInformados == null && (p.pedidoPreVenda == 0 || it.idPreVenda < p.pedidoPreVenda)) p.pedidoPreVenda = it.idPreVenda;
            if (ItemEspecial.especial(it.tipoEspecial)) continue;   // 1.31.4: sem valor, vai so na observacao
            p.total = p.total.add(it.valorTotal);
            String nome = it.codigoNota() + " - " + it.descricao;
            if (!it.produtoCadastrado) erros.add("Produto nao encontrado na tabela produtos: " + nome);
            if (!EmissorNfceService.ncmValido(it.ncm)) erros.add("NCM invalido (" + it.ncm + ") no produto " + nome);
            if (it.quantidade == null || it.quantidade.signum() <= 0) erros.add("Quantidade invalida no produto " + nome);
        }
        if (Math.abs(p.total.doubleValue() - totalTela) > 0.009) {
            erros.add(String.format("Total dos itens (R$ %.2f) diferente do total da venda (R$ %.2f).", p.total.doubleValue(), totalTela));
        }

        // Destinatario (cadastro do cliente)
        p.dest = repo.carregarDestinatario(idCadastro);
        String docTela = ConfigFiscal.somenteNumeros(cpfCnpjTela);
        if (p.dest.cpfCnpj.isEmpty() && !docTela.isEmpty()) p.dest.cpfCnpj = docTela;
        List<String> falta = p.dest.pendencias();
        if (!falta.isEmpty()) {
            erros.add("Complete o cadastro do cliente " + idCadastro + " para emitir NF-e. Falta: " + String.join(", ", falta));
        }

        // CFOP x estado do cliente
        String cfop = ConfigFiscal.somenteNumeros(cfopTela);
        if (cfop.length() != 4) cfop = ConfigFiscal.CFOP_PADRAO == null || ConfigFiscal.CFOP_PADRAO.trim().length() != 4
                ? "5102" : ConfigFiscal.CFOP_PADRAO.trim(); // 1.10.0: produto sem CFOP = padrao da Configuracao do Emitente
        boolean foraDoEstado = !p.dest.uf.trim().isEmpty() && !p.dest.uf.trim().equalsIgnoreCase(ConfigFiscal.UF);
        if (foraDoEstado && cfop.equals("5102")) cfop = "6102";
        if (!foraDoEstado && cfop.equals("6102")) cfop = "5102";
        if (foraDoEstado && cfop.startsWith("5")) erros.add("Cliente de outro estado (" + p.dest.uf + "): o CFOP " + cfop + " nao serve. Use uma operacao interestadual (6xxx).");
        if (!foraDoEstado && cfop.startsWith("6")) erros.add("Cliente de SP: o CFOP " + cfop + " (interestadual) nao serve.");
        if (("5405".equals(cfop)) && ConfigFiscal.CEST_PADRAO.length() != 7) erros.add("CFOP 5405 exige CEST no emitente.properties.");
        p.cfop = cfop;
        return p;
    }

    /** DANFE A4 gerado pelo sistema a partir do XML autorizado. */
    private File salvarPdf(RetornoNfce r) {
        try {
            return DanfeNfePdf.gerar(r.xml, pasta().resolve("DANFE_NFE_" + r.chave + ".pdf").toFile());
        } catch (Exception e) {
            System.err.println("[NF-e] Nao foi possivel salvar o PDF: " + e);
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
            System.err.println("[NF-e] Nao foi possivel salvar o XML: " + e);
        }
        // copia organizada: PASTA_FISCAL/CNPJ/ANO/MES/NF-E|NFCE (servidor; sem servidor, C:/FISCAL)
        XmlMensal.gravar(r.chave, r.chave + "-nfe.xml", r.xml);
    }

    /** DANFE de uma NF-e ja emitida (para reimpressao); se o PDF sumiu, gera de novo pelo XML salvo. */
    public static File pdfDaChave(String chave) {
        try {
            ConfigFiscal.carregar();
            Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
            File pdf = pasta.resolve("DANFE_NFE_" + chave + ".pdf").toFile();
            Path xml = pasta.resolve("xml").resolve(chave + "-nfe.xml");
            if (!pdf.isFile() && Files.exists(xml)) {
                DanfeNfePdf.gerar(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8), pdf);
            }
            return pdf;
        } catch (Exception e) {
            return null;
        }
    }

    private void gravar(String nome, String conteudo) {
        try {
            Files.write(pasta().resolve(nome), conteudo.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[NF-e] Nao foi possivel gravar " + nome + ": " + e);
        }
    }

    private Path pasta() throws Exception {
        Path p = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
        Files.createDirectories(p);
        return p;
    }
}
