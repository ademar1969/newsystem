package fiscal;

import numeracao.AgenteSequencia;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Orquestra a emissao da NFC-e no fechamento da venda, DIRETO na SEFAZ (sem integradora):
 * valida itens -> reserva numero -> gera e assina o XML -> transmite -> grava resultado -> gera o DANFCE.
 *
 * Uma instancia por tela de recebimento: se a SEFAZ rejeitar, a nova tentativa
 * reaproveita o mesmo numero (nao cria buracos na numeracao).
 */
public class EmissorNfceService {

    /** Versao do pacote fiscal (aparece no titulo da tela de recebimento). */
    public static final String VERSAO = "v22-SEFAZ";

    /** Resultado devolvido para a tela. */
    public static class Resultado {
        public boolean autorizada;
        public int idPedido;
        public String chave = "";
        public String protocolo = "";
        public int numero;
        public File pdf;
        public String jsonEnviado = "";
        /** Dados do cupom para impressao direta (ESC/POS). */
        public CupomNfce cupom;
        public final List<String> erros = new ArrayList<>();
        /** 1.12.1: itens na ordem em que foram para a nota (posicao 0 = nItem 1), para corrigir rejeicoes por item. */
        public final List<ItemNfce> itensEnviados = new ArrayList<>();
        /** 1.13.0: valor dos itens de SERVICO que ficaram fora da nota (vao na NFS-e). */
        public java.math.BigDecimal valorServicos = java.math.BigDecimal.ZERO;
    }

    private final NfceRepository repo = new NfceRepository();
    private final NfceNotaBuilder builder = new NfceNotaBuilder();
    private final fiscal.sefaz.SefazNfeClient sefaz = new fiscal.sefaz.SefazNfeClient();

    private int idNotaEmAndamento = 0;
    private int numeroEmAndamento = 0;
    private int tentativaEmAndamento = 1;
    private boolean tentativaAnteriorSemResposta = false;
    /** Nota autorizada pela SEFAZ mas que nao conseguiu ser gravada no banco: bloqueia nova emissao. */
    private String autorizadaSemGravar = null;

    /** Itens de um pedido ja finalizado (itens_venda). null = usa a pre_vendas (fluxo normal do caixa). */
    private List<ItemNfce> itensInformados = null;

    /**
     * Emite a NFC-e de um PEDIDO JA FINALIZADO (tabelas vendas / itens_venda), pelo painel
     * de Pedidos Finalizados. Usa exatamente a mesma emissao do caixa (numeracao, envio,
     * PDF, cupom); so os itens vem do pedido. A nota fica ligada ao pedido (venda_documento_fiscal).
     */
    public Resultado emitirVenda(long idVenda, int codCliente, String ipTerminal, String cpfCnpj, String nomeCliente,
                                 String formaPagamento, double totalPedido) {
        Resultado res;
        try {
            ConfigFiscal.carregar();
            itensInformados = repo.carregarItensDaVenda(idVenda);
        } catch (Throwable e) {
            res = new Resultado();
            res.erros.add(e.getMessage() == null ? e.toString() : e.getMessage());
            return res;
        }
        try {
            res = emitir(codCliente, ipTerminal, cpfCnpj, nomeCliente, formaPagamento, totalPedido);
        } finally {
            itensInformados = null;
        }
        if (res.autorizada) {
            repo.registrarVinculoVenda(idVenda, "65", ConfigFiscal.SERIE, res.numero, res.chave, res.idPedido);
        }
        return res;
    }

    /** Produtos sem NCM de um pedido ja finalizado. */
    public List<ItemNfce> itensSemNcmDaVenda(long idVenda) throws Exception {
        ConfigFiscal.carregar();
        List<ItemNfce> lista = new ArrayList<>();
        java.util.Set<Integer> vistos = new java.util.HashSet<>();
        java.util.List<ItemNfce> todos = repo.carregarItensDaVenda(idVenda);
        nfse.SeparaServicos.tirarServicos(todos);   // 1.13.0: servico nao precisa de NCM
        for (ItemNfce it : todos) {
            if (it.produtoCadastrado && !ncmValido(it.ncm) && vistos.add(it.idProduto)) lista.add(it);
        }
        return lista;
    }

    public Resultado emitir(int codCliente, String ipTerminal, String cpfCnpj, String nomeCliente,
                            String formaPagamento, double totalTela) {
        Resultado res = new Resultado();
        if (autorizadaSemGravar != null) {
            res.erros.add("A NFC-e desta venda JA FOI AUTORIZADA (chave " + autorizadaSemGravar + "),");
            res.erros.add("mas houve erro ao gravar no banco. NAO emita novamente.");
            res.erros.add("Anote a chave, feche a tela e verifique o banco (a nota esta salva na pasta xml do PASTA_NFCE).");
            return res;
        }
        boolean sefazRespondeu = false;   // false = a nota NAO saiu deste computador
        try {
            ConfigFiscal.carregar();
            String doc = ConfigFiscal.somenteNumeros(cpfCnpj);

            // 1. Itens e validacoes (nada e gravado se houver erro aqui)
            List<ItemNfce> itens = itensInformados != null ? itensInformados : repo.carregarItens(codCliente, ipTerminal);
            // 1.13.0: os itens de SERVICO saem na NFS-e; o cupom leva so os produtos
            java.math.BigDecimal servicos = nfse.SeparaServicos.tirarServicos(itens);
            res.valorServicos = servicos;
            if (servicos.signum() > 0) {
                totalTela = java.math.BigDecimal.valueOf(totalTela).subtract(servicos).setScale(2, java.math.RoundingMode.HALF_UP).doubleValue();
                if (itens.isEmpty()) {
                    res.erros.add(nfse.SeparaServicos.mensagemSoServico("NFC-e"));
                    return res;
                }
            }
            validar(itens, totalTela, res.erros);
            if (!res.erros.isEmpty()) return res;

            BigDecimal total = BigDecimal.ZERO;
            for (ItemNfce it : itens) total = total.add(it.valorTotal);

            // 2. Numero: reaproveita o da tentativa anterior (rejeitada) ou reserva um novo
            if (idNotaEmAndamento == 0) {
                int[] reserva = repo.reservarNumero(doc);
                idNotaEmAndamento = reserva[0];
                numeroEmAndamento = reserva[1];
                tentativaEmAndamento = reserva[2];
            } else {
                tentativaEmAndamento = repo.novaTentativa(idNotaEmAndamento);
            }
            res.numero = numeroEmAndamento;

            // 3. XML, assinatura e envio para a SEFAZ
            res.itensEnviados.addAll(itens);
            fiscal.sefaz.NotaFiscal nota = builder.montar(numeroEmAndamento, doc, nomeCliente, itens,
                    NfceNotaBuilder.codigoPagamento(formaPagamento), total);
            String base = "NFCE_" + numeroEmAndamento + "_T" + tentativaEmAndamento;

            RetornoNfce r = sefaz.autorizar(nota);
            sefazRespondeu = true;
            // chave desta tentativa no banco: o Agente de Sequencia consulta a SEFAZ de qualquer computador
            AgenteSequencia.registrarChaveEnviada(idNotaEmAndamento, r.chave, r.autorizada);
            res.jsonEnviado = r.xmlEnviado;
            if (!r.xmlEnviado.isEmpty()) gravarArquivo(base + "_enviado.xml", r.xmlEnviado);
            gravarArquivo(base + "_retorno.log", "cStat " + r.cStat + " - " + r.motivo + "\n\n"
                    + (r.semResposta ? r.motivo : r.respostaBruta));

            // 4. Resultado
            if (r.autorizada) {
                salvarXml(r);
                File pdf = arquivoDanfe(r.chave);
                try {
                    res.idPedido = repo.confirmarAutorizacao(idNotaEmAndamento, r, itens, ipTerminal, codCliente,
                            total, formaPagamento, pdf == null ? null : pdf.getAbsolutePath());
                } catch (Exception gravacao) {
                    gravacao.printStackTrace();
                    autorizadaSemGravar = r.chave;
                    try {
                        repo.atualizarSituacao(idNotaEmAndamento, "AUTORIZADA",
                                "AUTORIZADA, MAS ERRO AO GRAVAR PEDIDO: " + gravacao.getMessage() + " | CHAVE " + r.chave
                                        + " | PROT " + r.protocolo, doc);
                    } catch (Exception ignorado) { }
                    res.pdf = gerarDanfe(montarCupom(r, numeroEmAndamento, doc, nomeCliente, itens, formaPagamento, total,
                            r.urlQrCode, 0), pdf);
                    res.erros.add("ATENCAO: a NFC-e numero " + numeroEmAndamento + " FOI AUTORIZADA pela SEFAZ.");
                    res.erros.add("Chave: " + r.chave + "  Protocolo: " + r.protocolo);
                    res.erros.add("Mas houve erro ao gravar a venda no banco: " + gravacao.getMessage());
                    res.erros.add("NAO emita novamente. O DANFE foi salvo em " + (pdf == null ? "(sem PDF)" : pdf.getAbsolutePath()));
                    return res;
                }
                // Registro tambem na tabela geral notas_fiscais (nao impede a venda se falhar)
                try {
                    repo.registrarEmNotasFiscais(res.idPedido, numeroEmAndamento, ConfigFiscal.SERIE,
                            doc.isEmpty() ? "CONSUMIDOR" : nomeCliente, r.chave, total);
                } catch (Exception semRegistro) {
                    System.err.println("[NFC-e] Nao foi possivel registrar em notas_fiscais: " + semRegistro);
                }

                // QR Code: o mesmo que foi no XML autorizado (infNFeSupl)
                String qr = r.urlQrCode;
                try {
                    repo.gravarDadosCupom(idNotaEmAndamento, qr, formaPagamento, total);
                } catch (Exception semDadosCupom) {
                    System.err.println("[NFC-e] Nao foi possivel gravar dados do cupom: " + semDadosCupom);
                }
                res.cupom = montarCupom(r, numeroEmAndamento, doc, nomeCliente, itens, formaPagamento, total, qr, res.idPedido);
                res.autorizada = true;
                res.chave = r.chave;
                res.protocolo = r.protocolo;
                res.pdf = gerarDanfe(res.cupom, pdf); // DANFCE com QR Code e codigo de barras do pedido
                idNotaEmAndamento = 0;
                return res;
            }

            if (r.isDuplicidade() && tentativaAnteriorSemResposta) {
                // A tentativa anterior ficou sem resposta e agora a SEFAZ diz que o numero ja existe:
                // muito provavelmente a nota FOI autorizada. Nao descarta e nao finaliza sem conferir.
                repo.atualizarSituacao(idNotaEmAndamento, "VERIFICAR", r.cStat + " - " + r.motivo, doc);
                res.erros.add("A NFC-e numero " + numeroEmAndamento + " provavelmente ja foi AUTORIZADA na tentativa anterior.");
                res.erros.add("Consulte a chave no portal da NFC-e (SEFAZ-SP) antes de vender de novo. Venda NAO finalizada.");
                idNotaEmAndamento = 0;
                tentativaAnteriorSemResposta = false;
                return res;
            }
            tentativaAnteriorSemResposta = r.semResposta;

            if (r.semResposta) {
                repo.atualizarSituacao(idNotaEmAndamento, "SEM_RESPOSTA", r.motivo, doc);
                res.erros.add(r.motivo);
                res.erros.add(r.naoEnviada ? "A nota NÃO foi enviada (a SEFAZ não recebeu nada). Resolva o problema acima e emita de novo: será usado o mesmo número (" + numeroEmAndamento + ")."
                        : "A nota pode ter sido autorizada. Tente novamente: sera usado o mesmo numero (" + numeroEmAndamento + ").");
            } else if (r.isDuplicidade()) {
                repo.atualizarSituacao(idNotaEmAndamento, r.isDenegada() ? "DENEGADA" : "DESCARTADA", r.cStat + " - " + r.motivo, doc);
                if (r.isDenegada() && !r.xml.isEmpty()) salvarXml(r);
                res.erros.add("Numero " + numeroEmAndamento + " ja utilizado (" + r.cStat + " - " + r.motivo + ").");
                res.erros.add("Confira a tabela controle_numeracao. Na proxima tentativa sera usado um novo numero.");
                idNotaEmAndamento = 0;
            } else {
                repo.atualizarSituacao(idNotaEmAndamento, "REJEITADA", r.cStat + " - " + r.motivo, doc);
                res.erros.add("Rejeicao " + (r.cStat.isEmpty() ? "" : r.cStat + " - ") + r.motivo);
                res.erros.add("Corrija e tente de novo: sera usado o mesmo numero (" + numeroEmAndamento + ").");
                res.erros.add("Se fechar a tela, este numero sera reaproveitado na proxima NFC-e (nao fica buraco).");
            }
        } catch (Throwable e) {
            e.printStackTrace();
            String msgErro = e.getMessage() == null ? e.toString() : e.getMessage();
            res.erros.add("Erro na emissao: " + msgErro);
            if (idNotaEmAndamento != 0 && !sefazRespondeu) {
                // Erro ANTES do envio (XML, assinatura, certificado): nada chegou na SEFAZ.
                // Nao deixa o numero PENDENTE: volta para REJEITADA e sera reaproveitado (nao fura a sequencia).
                try {
                    repo.atualizarSituacao(idNotaEmAndamento, "REJEITADA", "Erro antes do envio: " + msgErro, null);
                } catch (Exception ignorado) { }
                res.erros.add("A NFC-e NAO foi enviada a SEFAZ. Corrija e aperte F12 de novo: sera usado o mesmo numero ("
                        + numeroEmAndamento + ").");
            } else if (idNotaEmAndamento != 0) {
                res.erros.add("ATENCAO: se o erro ocorreu depois do envio, a NFC-e " + numeroEmAndamento
                        + " pode ter sido autorizada. Aperte F12 de novo: o sistema consulta a SEFAZ antes de reenviar.");
            }
        }
        return res;
    }

    /**
     * XML da NFC-e como sera enviado a SEFAZ, SEM assinatura (aba "Visualizar XML").
     * Nao reserva numero e nao grava nada: mostra o PROXIMO numero previsto.
     */
    public String previaJson(int codCliente, String ipTerminal, String cpfCnpj, String nomeCliente,
                             String formaPagamento) throws Exception {
        ConfigFiscal.carregar();
        List<ItemNfce> itens = repo.carregarItens(codCliente, ipTerminal);
        BigDecimal total = BigDecimal.ZERO;
        for (ItemNfce it : itens) total = total.add(it.valorTotal);
        int numero = numeroEmAndamento != 0 && idNotaEmAndamento != 0 ? numeroEmAndamento : repo.proximoNumeroPrevisto();
        fiscal.sefaz.NotaFiscal nota = builder.montar(numero, ConfigFiscal.somenteNumeros(cpfCnpj), nomeCliente, itens,
                NfceNotaBuilder.codigoPagamento(formaPagamento), total);
        try {
            return fiscal.sefaz.NfeXml.gerar(nota).xml.replace("><", ">\n<");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return "<!-- ATENCAO - corrija antes de emitir:\n" + e.getMessage() + "\n-->";
        }
    }

    private CupomNfce montarCupom(RetornoNfce r, int numero, String doc, String nome, List<ItemNfce> itens,
                                  String forma, BigDecimal total, String qr, int idPedido) {
        CupomNfce c = new CupomNfce();
        c.numero = numero;
        c.serie = ConfigFiscal.SERIE;
        c.chave = r.chave;
        c.protocolo = r.protocolo;
        c.dataAutorizacao = r.dataAutorizacao;
        c.ambiente = ConfigFiscal.AMBIENTE;
        c.cpfCnpj = doc;
        c.nomeCliente = doc.isEmpty() ? "" : nome;
        c.total = total;
        c.valorPago = total;
        c.formaPagamento = forma;
        c.urlQrCode = qr;
        c.urlConsulta = r.urlChave;
        c.tributos = r.tributos;
        c.idPedido = idPedido;
        for (ItemNfce i : itens) {
            if (ItemEspecial.especial(i.tipoEspecial)) continue;   // 1.31.4: nao esta na nota
            CupomNfce.Item it = new CupomNfce.Item();
            it.codigo = i.codigoNota();
            it.descricao = i.descricao;
            it.unidade = i.unidade;
            it.quantidade = i.quantidade;
            it.valorUnitario = i.valorUnitario;
            // 1.32.0: igual ao XML: total bruto do item + desconto
            it.desconto = fiscal.sefaz.NfeXml.descontoItem(i.quantidade, i.valorUnitario, i.valorTotal);
            it.valorTotal = i.valorTotal.setScale(2, java.math.RoundingMode.HALF_UP).add(it.desconto);
            c.itens.add(it);
        }
        return c;
    }

    /**
     * Se esta venda (mesmo cliente, caixa, total e itens) ja tem NFC-e autorizada na janela
     * configurada, devolve a nota; senao null. Usado para NAO emitir duas vezes.
     */
    public NfceRepository.NotaResumo vendaJaEmitida(int codCliente, String ipTerminal) {
        try {
            ConfigFiscal.carregar();
            List<ItemNfce> itens = repo.carregarItens(codCliente, ipTerminal);
            if (itens.isEmpty()) return null;
            BigDecimal total = BigDecimal.ZERO;
            for (ItemNfce it : itens) total = total.add(it.valorTotal);
            NfceRepository.NotaResumo n = repo.buscarNotaMesmaVenda(codCliente, ipTerminal, itens, total, ConfigFiscal.JANELA_DUPLICIDADE_MIN);
            if (n != null) return n;
            try {
                return repo.buscarNfeMesmaVenda(codCliente, ipTerminal, itens, total, ConfigFiscal.JANELA_DUPLICIDADE_MIN);
            } catch (Exception semTabelaNotasFiscais) {
                return null;
            }
        } catch (Exception e) {
            System.err.println("[NFC-e] Nao foi possivel verificar se a venda ja foi emitida: " + e);
            return null;
        }
    }

    /** NCM valido para NFC-e: 8 digitos, diferente de 00000000 e 99999999. */
    public static boolean ncmValido(String ncm) {
        return ncm != null && ncm.matches("\\d{8}") && !ncm.equals("00000000") && !ncm.equals("99999999");
    }

    /** Produtos da venda que estao cadastrados mas sem NCM valido (um por produto). */
    public List<ItemNfce> itensSemNcm(int codCliente, String ipTerminal) throws Exception {
        ConfigFiscal.carregar();
        List<ItemNfce> lista = new ArrayList<>();
        java.util.Set<Integer> vistos = new java.util.HashSet<>();
        java.util.List<ItemNfce> todos = repo.carregarItens(codCliente, ipTerminal);
        nfse.SeparaServicos.tirarServicos(todos);   // 1.13.0: servico nao precisa de NCM
        for (ItemNfce it : todos) {
            if (it.produtoCadastrado && !ncmValido(it.ncm) && vistos.add(it.idProduto)) lista.add(it);
        }
        return lista;
    }

    /** Grava o NCM informado pelo usuario no cadastro do produto. */
    public void gravarNcm(int idProduto, String ncm) throws Exception {
        if (!ncmValido(ncm)) throw new Exception("NCM invalido: " + ncm);
        repo.atualizarNcm(idProduto, ncm);
    }

    /** true quando ha um numero reservado que nao foi autorizado (para avisar ao sair da tela). */
    public boolean temNumeroPendente() {
        return idNotaEmAndamento != 0;
    }

    public int getNumeroPendente() {
        return numeroEmAndamento;
    }

    private void validar(List<ItemNfce> itens, double totalTela, List<String> erros) {
        if (itens.isEmpty()) {
            erros.add("Nenhum item em aberto encontrado para esta venda.");
            return;
        }
        if (ItemEspecial.itensDaNota(itens) == 0) {
            erros.add(ItemEspecial.MSG_SO_SEM_VALOR);
            return;
        }
        BigDecimal soma = BigDecimal.ZERO;
        for (ItemNfce it : itens) {
            if (ItemEspecial.especial(it.tipoEspecial)) continue;   // 1.31.4: vai so na observacao
            String nome = it.codigoNota() + " - " + it.descricao;
            if (!it.produtoCadastrado) erros.add("Produto nao encontrado na tabela produtos: " + nome);
            if (!ncmValido(it.ncm))
                erros.add("NCM invalido (" + it.ncm + ") no produto " + nome);
            if (it.quantidade == null || it.quantidade.signum() <= 0) erros.add("Quantidade invalida no produto " + nome);
            if (it.valorTotal == null || it.valorTotal.signum() <= 0) erros.add("Valor invalido no produto " + nome);
            String cfop = it.cfop == null || it.cfop.isEmpty() ? ConfigFiscal.CFOP_PADRAO : it.cfop;
            if (!cfop.startsWith("5"))
                erros.add("CFOP " + cfop + " nao permitido em NFC-e (somente operacoes dentro do estado) no produto " + nome);
            if ("5405".equals(cfop) && ConfigFiscal.CEST_PADRAO.length() != 7)
                erros.add("CFOP 5405 exige CEST: informe CEST no emitente.properties (produto " + nome + ")");
            if (it.valorTotal != null) soma = soma.add(it.valorTotal);
        }
        if (Math.abs(soma.doubleValue() - totalTela) > 0.009) {
            erros.add(String.format("Total dos itens (R$ %.2f) diferente do total da venda (R$ %.2f).",
                    soma.doubleValue(), totalTela));
        }
    }

    /** Guarda o XML autorizado (obrigatorio manter por 5 anos). */
    private void salvarXml(RetornoNfce r) {
        if (r.xml == null || r.xml.isEmpty()) return;
        try {
            Path pasta = pasta().resolve("xml");
            Files.createDirectories(pasta);
            Files.write(pasta.resolve(r.chave + "-nfce.xml"), r.xml.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[NFC-e] Nao foi possivel salvar o XML: " + e);
        }
        // copia organizada: PASTA_FISCAL/CNPJ/ANO/MES/NF-E|NFCE (servidor; sem servidor, C:/FISCAL)
        XmlMensal.gravar(r.chave, r.chave + "-nfce.xml", r.xml);
    }

    /** Arquivo do DANFCE desta chave: PASTA_NFCE/CNPJ/DANFE_NFCE_chave.pdf */
    private File arquivoDanfe(String chave) {
        try {
            return pasta().resolve("DANFE_NFCE_" + chave + ".pdf").toFile();
        } catch (Exception e) {
            return null;
        }
    }

    /** Gera o DANFCE em PDF (null se nao conseguir: a venda continua valida, so falta o PDF). */
    private static File gerarDanfe(CupomNfce c, File destino) {
        if (destino == null) return null;
        try {
            return DanfcePdf.gerar(c, destino);
        } catch (Throwable e) {
            System.err.println("[NFC-e] Nao foi possivel gerar o DANFCE: " + e);
            return null;
        }
    }

    /**
     * Gera de novo o DANFCE de uma NFC-e ja autorizada, a partir do XML salvo em PASTA_NFCE/CNPJ/xml.
     * Devolve o arquivo; null se o XML nao estiver neste computador.
     */
    public static File baixarDanfe(String chave) {
        try {
            ConfigFiscal.carregar();
            Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
            Path xml = pasta.resolve("xml").resolve(chave + "-nfce.xml");
            if (!Files.exists(xml)) return null;
            CupomNfce c = DanfcePdf.cupomDoXml(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8));
            c.segundaVia = true;
            return DanfcePdf.gerar(c, pasta.resolve("DANFE_NFCE_" + chave + ".pdf").toFile());
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    private void gravarArquivo(String nome, String conteudo) {
        try {
            Files.write(pasta().resolve(nome), conteudo.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("Nao foi possivel gravar " + nome + ": " + e.getMessage());
        }
    }

    private Path pasta() throws Exception {
        Path p = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
        Files.createDirectories(p);
        return p;
    }
}
