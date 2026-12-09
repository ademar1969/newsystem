package faturamento;

import faturamento.DevolucaoCompraRepository.ItemCompra;
import faturamento.DevolucaoCompraRepository.ItemDevolvido;
import faturamento.DevolucaoCompraRepository.NotaCompra;
import fiscal.ConfigFiscal;
import fiscal.DanfeNfePdf;
import fiscal.DestinatarioNfe;
import fiscal.NfceNotaBuilder;
import fiscal.NfceRepository;
import fiscal.NfeNotaBuilder;
import fiscal.RetornoNfce;
import fiscal.sefaz.NfeXml;
import fiscal.sefaz.NotaFiscal;
import numeracao.AgenteSequencia;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * ============================================================================
 *  NF-e DE DEVOLUÇÃO DE COMPRA (devolução de mercadoria ao fornecedor)
 * ============================================================================
 *  Regras usadas (emitente do Simples Nacional - CRT 1/2):
 *   - finalidade 4 (devolução), saída (tpNF 1), nota de compra referenciada (NFref/refNFe);
 *   - destinatário = fornecedor da nota de compra;
 *   - CFOP: 5202 / 6202 (fora do estado); mercadoria com ICMS-ST: 5411 / 6411;
 *   - CSOSN 900, destacando o ICMS e o ICMS-ST da nota de compra, PROPORCIONAIS à quantidade
 *     devolvida (para o fornecedor recuperar o crédito); IPI da compra em impostoDevol (vIPIDevol);
 *   - PIS/COFINS CST 49 (outras operações de saída); pagamento 90 (sem pagamento);
 *   - os impostos de cada item vêm do XML da nota de compra (ImpostosNFe).
 *  O CFOP de cada item pode ser trocado na tela, se o contador orientar outro.
 *  Autorizada: baixa o estoque (Kardex SAIDA_DEVOL_FORNEC) e grava a nota.
 * ============================================================================
 */
public class DevolucaoCompraService {

    public static final String NATUREZA_PADRAO = "DEVOLUCAO DE COMPRA PARA COMERCIALIZACAO";

    private final DevolucaoCompraRepository repo = new DevolucaoCompraRepository();
    private final NfceRepository numeracao = new NfceRepository();
    private final fiscal.sefaz.SefazNfeClient sefaz = new fiscal.sefaz.SefazNfeClient();

    // tentativa em andamento (mesma tela): o número reservado é reaproveitado ao corrigir e emitir de novo
    private int idDev = 0, idNotaControle = 0, numero = 0, tentativa = 1, idNotaCompraEmAndamento = 0;
    private boolean anteriorSemResposta = false;
    private String bloqueio = null;

    /** Dados da tela. */
    public static class Pedido {
        public NotaCompra nota;
        public entrada.ImpostosNFe impostos;      // do XML da nota de compra
        public java.util.Map<Integer, String> cest = new java.util.HashMap<>();   // CEST de cada item (XML)
        public DestinatarioNfe fornecedor;
        public final List<ItemDevolvido> itens = new ArrayList<>();
        public String natureza = NATUREZA_PADRAO;
        public String motivo = "";
        public int modalidadeFrete = 9;
        public String usuario = "";
        /** 1.35.0: NF-e do PEDIDO DE DEVOLUÇÃO nº (0 = sem pedido): o estoque já saiu no pedido. */
        public int idPedido;
    }

    public static class Resultado {
        public boolean autorizada;
        public int numero;
        public String chave = "", protocolo = "";
        public File pdf, xml;
        public final List<String> erros = new ArrayList<>();
        public final List<String> avisos = new ArrayList<>();
    }

    public boolean temNumeroPendente() { return idDev != 0; }

    public int getNumeroPendente() { return numero; }

    // =====================================================================
    // XML DA NOTA DE COMPRA
    // =====================================================================
    /** Procura o XML da nota de compra (pasta xmls_baixados da Entrada de NF-e e pastas do sistema). */
    public static File localizarXml(String chave) {
        String k = chave == null ? "" : chave.replaceAll("\\D", "");
        if (k.length() != 44) return null;
        List<File> pastas = new ArrayList<>();
        pastas.add(new File("xmls_baixados"));
        File sis = util.Conexao.pastaDoSistema();
        if (sis != null) {
            pastas.add(new File(sis, "xmls_baixados"));
            if (sis.getParentFile() != null) pastas.add(new File(sis.getParentFile(), "xmls_baixados"));
        }
        try {
            ConfigFiscal.carregar();
            pastas.add(new File(new File(ConfigFiscal.PASTA_NFCE), "entradas"));
        } catch (Throwable ignorado) { }
        for (File p : pastas) {
            for (String nome : new String[]{k + ".xml", k + "-nfe.xml", k + "-procNFe.xml"}) {
                File f = new File(p, nome);
                if (f.isFile()) return f;
            }
        }
        return null;
    }

    /** CEST de cada item (det nItem -> prod/CEST) do XML da nota de compra. */
    public static java.util.Map<Integer, String> lerCest(File xml) {
        java.util.Map<Integer, String> m = new java.util.HashMap<>();
        try {
            javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setExpandEntityReferences(false);
            org.w3c.dom.Document doc = f.newDocumentBuilder().parse(xml);
            org.w3c.dom.NodeList dets = doc.getElementsByTagNameNS("*", "det");
            for (int i = 0; i < dets.getLength(); i++) {
                org.w3c.dom.Element det = (org.w3c.dom.Element) dets.item(i);
                org.w3c.dom.NodeList c = det.getElementsByTagNameNS("*", "CEST");
                if (c.getLength() > 0) {
                    String v = c.item(0).getTextContent().replaceAll("\\D", "");
                    if (v.length() == 7) m.put(Integer.parseInt(det.getAttribute("nItem")), v);
                }
            }
        } catch (Exception e) {
            System.err.println("[Devolução] CEST: " + e.getMessage());
        }
        return m;
    }

    /** Guarda uma cópia do XML escolhido à mão na pasta xmls_baixados (para a próxima vez). */
    public static void guardarXml(String chave, File xml) {
        try {
            File sis = util.Conexao.pastaDoSistema();
            File pasta = new File(sis != null ? sis : new File("."), "xmls_baixados");
            pasta.mkdirs();
            Files.copy(xml.toPath(), new File(pasta, chave + ".xml").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            System.err.println("[Devolução] Não foi possível guardar o XML: " + e.getMessage());
        }
    }

    // =====================================================================
    // REGRAS
    // =====================================================================
    /** O item foi comprado com ICMS-ST? (CFOP de ST, CST/CSOSN de ST ou ST destacado na nota) */
    public static boolean comSt(ItemCompra it, entrada.ImpostosNFe.Item imp) {
        String c = it.cfop == null ? "" : it.cfop;
        if (c.matches("[56]40[1-5]")) return true;
        if (imp != null) {
            if (imp.vICMSST != null && imp.vICMSST.signum() > 0) return true;
            String cst = imp.cst == null ? "" : imp.cst.trim();
            if (imp.csosn ? cst.matches("20[123]|500") : cst.matches("10|30|60|70")) return true;
        }
        return false;
    }

    /** CFOP padrão da devolução: 5202/6202, ou 5411/6411 quando a mercadoria tem ST. */
    public static String cfopPadrao(ItemCompra it, entrada.ImpostosNFe.Item imp, String ufFornecedor) {
        boolean fora = ufFornecedor != null && !ufFornecedor.trim().isEmpty()
                && !ufFornecedor.trim().equalsIgnoreCase(ConfigFiscal.UF);
        boolean st = comSt(it, imp);
        return (fora ? "6" : "5") + (st ? "411" : "202");
    }

    /** Fração devolvida do item (0..1). */
    private static BigDecimal fracao(ItemDevolvido d) {
        if (d.origem.quantidade.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal f = d.quantidade.divide(d.origem.quantidade, 10, RoundingMode.HALF_UP);
        return f.compareTo(BigDecimal.ONE) > 0 ? BigDecimal.ONE : f;
    }

    private static BigDecimal prop(BigDecimal valor, BigDecimal f) {
        return valor == null ? BigDecimal.ZERO : valor.multiply(f).setScale(2, RoundingMode.HALF_UP);
    }

    /** Impostos devolvidos de um item (para mostrar na tela): {ICMS, ICMS-ST, IPI}. */
    public static BigDecimal[] impostosDevolvidos(ItemDevolvido d, entrada.ImpostosNFe imp) {
        entrada.ImpostosNFe.Item i = imp == null ? null : imp.itens.get(d.origem.nItem);
        if (i == null) return new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        BigDecimal f = fracao(d);
        BigDecimal vbc = prop(i.vBC, f);
        BigDecimal icms = i.pICMS == null ? BigDecimal.ZERO
                : vbc.multiply(i.pICMS).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (i.vICMS == null || i.vICMS.signum() <= 0) icms = BigDecimal.ZERO;
        return new BigDecimal[]{icms, prop(i.vICMSST, f), prop(i.vIPI, f)};
    }

    // =====================================================================
    // MONTAGEM DA NOTA
    // =====================================================================
    public NotaFiscal montar(int numero, Pedido p) {
        if ("3".equals(ConfigFiscal.CRT)) {
            throw new IllegalStateException("A devolução de compra foi preparada para emitente do Simples Nacional (CRT 1/2). "
                    + "Este emitente é do Regime Normal (CRT 3): fale com o suporte antes de emitir.");
        }
        NotaFiscal n = new NotaFiscal();
        n.modelo = "55";
        n.serie = ConfigFiscal.SERIE_NFE;
        n.numero = numero;
        n.codigoNumerico = NfeXml.codigoNumerico(numero);
        n.dataEmissao = NfeXml.agora();
        n.dataSaida = n.dataEmissao;
        n.naturezaOperacao = (p.natureza == null || p.natureza.trim().isEmpty() ? NATUREZA_PADRAO : p.natureza).trim().toUpperCase();
        n.tipoOperacao = 1;
        n.finalidade = 4;
        n.consumidorFinal = 0;
        n.indicadorPresenca = 0;   // não se aplica (devolução)
        n.chavesReferenciadas.add(p.nota.chave);
        n.destinatario = NfeNotaBuilder.destinatario(p.fornecedor);
        n.modalidadeFrete = p.modalidadeFrete;
        n.informacoesComplementares = informacoes(p);

        for (ItemDevolvido d : p.itens) {
            ItemCompra o = d.origem;
            entrada.ImpostosNFe.Item imp = p.impostos == null ? null : p.impostos.itens.get(o.nItem);
            String cfop = d.cfop == null || !d.cfop.trim().matches("\\d{4}")
                    ? cfopPadrao(o, imp, p.fornecedor.uf) : d.cfop.trim();
            String cod = o.codigoFornecedor.isEmpty() ? (o.idProduto > 0 ? String.valueOf(o.idProduto) : "ITEM" + o.nItem)
                    : o.codigoFornecedor;
            NotaFiscal.Item i = NfceNotaBuilder.item(cod, o.descricao, o.ncm, cfop, o.unidade,
                    d.quantidade, o.valorUnitario, d.valorTotal());
            i.cstIcms = "900";
            String cest = p.cest.get(o.nItem);
            i.cest = cest == null ? "" : cest;
            i.origem = imp != null && imp.origem != null && imp.origem.matches("\\d") ? imp.origem : "0";
            i.cstPis = "49";
            i.cstCofins = "49";
            if (o.idProduto > 0) i.idProduto = o.idProduto;
            i.informacaoAdicional = "ITEM " + o.nItem + " DA NF-e " + p.nota.numero;
            if (imp != null) {
                BigDecimal f = fracao(d);
                if (imp.vICMS != null && imp.vICMS.signum() > 0 && imp.vBC != null && imp.vBC.signum() > 0) {
                    i.vBCIcms = prop(imp.vBC, f);
                    i.pIcmsDestaque = imp.pICMS;
                    // vICMS = vBC x aliquota (a SEFAZ confere a conta)
                    i.vIcmsDestaque = i.vBCIcms.multiply(imp.pICMS).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                }
                if (imp.vICMSST != null && imp.vICMSST.signum() > 0) {
                    i.vBCST = prop(imp.vBCST, f);
                    i.pICMSST = imp.pICMSST;
                    i.pMVAST = imp.pMVAST;
                    i.vICMSST = prop(imp.vICMSST, f);
                }
                if (imp.vIPI != null && imp.vIPI.signum() > 0) {
                    i.vIPIDevol = prop(imp.vIPI, f);
                    i.pDevol = f.multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP);
                }
            }
            n.itens.add(i);
        }
        // devolução: sem pagamento
        n.pagamentos.add(new NotaFiscal.Pagamento(-1, "90", "", BigDecimal.ZERO));
        return n;
    }

    /** "Devolução referente à NF-e nº 123 série 1 de 05/11/2026, chave ... Motivo: ..." */
    static String informacoes(Pedido p) {
        String data = p.nota.emissao == null ? "" : " de " + new SimpleDateFormat("dd/MM/yyyy").format(p.nota.emissao);
        StringBuilder sb = new StringBuilder("DEVOLUCAO REFERENTE A NF-e " + p.nota.numero + " SERIE " + p.nota.serie + data
                + ", CHAVE " + p.nota.chave + ".");
        if (p.motivo != null && !p.motivo.trim().isEmpty()) sb.append(" MOTIVO: ").append(p.motivo.trim()).append(".");
        return sb.toString().replace("\r", " ").replace("\n", " ");
    }

    /** Total da nota: produtos + ICMS-ST + IPI devolvido. */
    public static BigDecimal total(Pedido p) {
        BigDecimal t = BigDecimal.ZERO;
        for (ItemDevolvido d : p.itens) {
            BigDecimal[] imp = impostosDevolvidos(d, p.impostos);
            t = t.add(d.valorTotal()).add(imp[1]).add(imp[2]);
        }
        return t;
    }

    /** Confere os dados antes de reservar número (nada vai para a SEFAZ). Lista vazia = ok. */
    public List<String> conferir(Pedido p) {
        List<String> e = new ArrayList<>();
        if (p.nota == null || p.nota.chave.replaceAll("\\D", "").length() != 44)
            e.add("A nota de compra não tem a chave de acesso (44 números): não pode ser referenciada.");
        if (p.fornecedor == null) e.add("Fornecedor não encontrado.");
        else e.addAll(p.fornecedor.pendencias());
        if (p.itens.isEmpty()) e.add("Marque pelo menos um item com a quantidade a devolver.");
        for (ItemDevolvido d : p.itens) {
            if (d.quantidade.signum() <= 0) e.add("Quantidade inválida no item " + d.origem.nItem + ".");
            if (d.quantidade.compareTo(d.origem.disponivel()) > 0)
                e.add("Item " + d.origem.nItem + " (" + d.origem.descricao + "): devolvendo " + d.quantidade.stripTrailingZeros().toPlainString()
                        + ", mas só restam " + d.origem.disponivel().stripTrailingZeros().toPlainString() + " para devolver.");
            if (d.origem.ncm == null || !d.origem.ncm.matches("\\d{8}"))
                e.add("Item " + d.origem.nItem + " sem NCM válido na nota de compra.");
        }
        if (p.motivo == null || p.motivo.trim().length() < 5) e.add("Informe o motivo da devolução (aparece na nota).");
        if (e.isEmpty()) {
            try {
                ConfigFiscal.carregar();
                NfeXml.gerar(montar(Math.max(numeroPrevisto(), 1), p));
            } catch (IllegalArgumentException | IllegalStateException x) {
                e.add(x.getMessage());
            } catch (Exception x) {
                e.add("Erro ao montar a nota: " + x.getMessage());
            }
        }
        return e;
    }

    public int numeroPrevisto() {
        if (idDev != 0) return numero;
        try {
            return numeracao.proximoNumeroPrevisto("55", ConfigFiscal.SERIE_NFE);
        } catch (Exception e) {
            return 0;
        }
    }

    /** DANFE de pré-visualização (não vai para a SEFAZ e não usa número). */
    public File previa(Pedido p) throws Exception {
        ConfigFiscal.carregar();
        String xml = NfeXml.gerar(montar(Math.max(numeroPrevisto(), 1), p)).xml;
        Path pasta = pasta().resolve("previas");
        Files.createDirectories(pasta);
        return DanfeNfePdf.gerar(xml, pasta.resolve("PREVIA_DEVOLUCAO_" + System.currentTimeMillis() + ".pdf").toFile());
    }

    // =====================================================================
    // EMISSÃO
    // =====================================================================
    public Resultado emitir(Pedido p) {
        Resultado res = new Resultado();
        if (bloqueio != null) { res.erros.add(bloqueio); return res; }
        boolean sefazRespondeu = false;
        try {
            ConfigFiscal.carregar();
            List<String> erros = conferir(p);
            if (!erros.isEmpty()) {
                res.erros.add("Corrija antes de emitir (NADA foi enviado à SEFAZ):");
                res.erros.addAll(erros);
                return res;
            }
            // trocou de nota de compra com um número em andamento
            if (idDev != 0 && p.nota.id != idNotaCompraEmAndamento) {
                if (anteriorSemResposta) {
                    res.erros.add("A NF-e de devolução " + numero + " ficou SEM RESPOSTA. Emita de novo a MESMA devolução "
                            + "(o sistema consulta a SEFAZ antes) antes de fazer outra.");
                    return res;
                }
                idDev = 0;   // o número rejeitado é reaproveitado pela próxima reserva
            }
            BigDecimal total = total(p);
            String cnpj = p.fornecedor.cpfCnpj.replaceAll("\\D", "");
            if (idDev == 0) {
                int[] r = numeracao.reservarNumero("55", ConfigFiscal.SERIE_NFE, cnpj);
                idNotaControle = r[0];
                numero = r[1];
                tentativa = r[2];
                idDev = repo.criar(p.nota, idNotaControle, numero, ConfigFiscal.SERIE_NFE, cnpj, p.fornecedor.nome,
                        p.itens, total, p.motivo, p.usuario);
                idNotaCompraEmAndamento = p.nota.id;
                anteriorSemResposta = false;
            } else {
                tentativa = numeracao.novaTentativa(idNotaControle);
                repo.atualizarItens(idDev, p.itens, total, p.motivo);
                repo.atualizarSituacao(idDev, 0, "PENDENTE", null, tentativa);
            }
            res.numero = numero;

            NotaFiscal nota = montar(numero, p);
            String base = "DEVOLUCAO_NFE_" + numero + "_T" + tentativa;
            RetornoNfce r = sefaz.autorizar(nota);
            sefazRespondeu = true;
            AgenteSequencia.registrarChaveEnviada(idNotaControle, r.chave, r.autorizada);
            if (!r.xmlEnviado.isEmpty()) gravar(base + "_enviado.xml", r.xmlEnviado);
            gravar(base + "_retorno.log", "cStat " + r.cStat + " - " + r.motivo + "\n\n" + (r.semResposta ? r.motivo : r.respostaBruta));

            if (r.autorizada) {
                res.chave = r.chave;
                res.protocolo = r.protocolo;
                res.xml = salvarXml(r);
                res.pdf = salvarPdf(r);
                try {
                    List<String> semProduto = repo.confirmarAutorizacao(idDev, idNotaControle, r.chave, r.protocolo, r.motivo,
                            res.pdf == null ? null : res.pdf.getAbsolutePath(), total, p.itens,
                            "NF-e DEVOLUCAO " + numero + " (REF. NF-e " + p.nota.numero + ")", p.fornecedor.nome, p.usuario, p.idPedido);
                    if (p.idPedido > 0) res.avisos.add("Pedido de devolução " + p.idPedido + " FATURADO (o estoque já tinha saído no pedido).");
                    for (String s : semProduto) res.avisos.add("Estoque NÃO baixado (item sem produto ligado na entrada): " + s);
                } catch (Exception gravacao) {
                    gravacao.printStackTrace();
                    bloqueio = "A NF-e de devolução " + numero + " JÁ FOI AUTORIZADA (chave " + r.chave + "), mas houve erro ao "
                            + "gravar no banco / baixar o estoque. NÃO emita de novo; confira o estoque destes produtos.";
                    try {
                        repo.atualizarSituacao(idDev, idNotaControle, "AUTORIZADA", "AUTORIZADA, MAS ERRO AO GRAVAR: "
                                + gravacao.getMessage() + " | CHAVE " + r.chave + " | PROT " + r.protocolo, tentativa);
                    } catch (Exception ignorado) { }
                    res.erros.add(bloqueio);
                    return res;
                }
                idDev = 0;
                res.autorizada = true;
                return res;
            }

            if (r.isDuplicidade() && anteriorSemResposta) {
                repo.atualizarSituacao(idDev, idNotaControle, "VERIFICAR", r.cStat + " - " + r.motivo, tentativa);
                res.erros.add("A NF-e " + numero + " provavelmente JÁ FOI AUTORIZADA na tentativa anterior.");
                res.erros.add("Consulte a chave no portal da NF-e antes de emitir de novo.");
                bloqueio = "Confira a NF-e de devolução " + numero + " no portal da NF-e antes de emitir de novo.";
                idDev = 0;
                return res;
            }
            anteriorSemResposta = r.semResposta;
            if (r.semResposta) {
                repo.atualizarSituacao(idDev, idNotaControle, "SEM_RESPOSTA", r.motivo, tentativa);
                res.erros.add(r.motivo);
                res.erros.add(r.naoEnviada ? "A nota NÃO foi enviada. Resolva e emita de novo: será usado o mesmo número (" + numero + ")."
                        : "A nota pode ter sido autorizada. Emita de novo: o sistema consulta a SEFAZ antes e usa o mesmo número (" + numero + ").");
            } else if (r.isDuplicidade()) {
                repo.atualizarSituacao(idDev, idNotaControle, r.isDenegada() ? "DENEGADA" : "DESCARTADA", r.cStat + " - " + r.motivo, tentativa);
                res.erros.add("Número " + numero + " já utilizado na SEFAZ (" + r.cStat + " - " + r.motivo + "). Na próxima tentativa será usado outro número.");
                idDev = 0;
            } else {
                repo.atualizarSituacao(idDev, idNotaControle, "REJEITADA", r.cStat + " - " + r.motivo, tentativa);
                res.erros.add("Rejeição " + (r.cStat.isEmpty() ? "" : r.cStat + " - ") + r.motivo);
                res.erros.add("Corrija e emita de novo: será usado o mesmo número (" + numero + ").");
            }
        } catch (Throwable e) {
            e.printStackTrace();
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            res.erros.add("Erro na emissão da NF-e de devolução: " + msg);
            if (idDev != 0 && !sefazRespondeu) {
                try {
                    repo.atualizarSituacao(idDev, idNotaControle, "REJEITADA", "Erro antes do envio: " + msg, tentativa);
                } catch (Exception ignorado) { }
                res.erros.add("A nota NÃO foi enviada à SEFAZ. Corrija e emita de novo (mesmo número " + numero + ").");
            }
        }
        return res;
    }

    // ---------------------------------------------------------------------
    private File salvarPdf(RetornoNfce r) {
        try {
            return DanfeNfePdf.gerar(r.xml, pasta().resolve("DANFE_NFE_" + r.chave + ".pdf").toFile());
        } catch (Exception e) {
            System.err.println("[Devolução] Não foi possível gerar o DANFE: " + e);
            return null;
        }
    }

    private File salvarXml(RetornoNfce r) {
        if (r.xml == null || r.xml.isEmpty()) return null;
        File f = null;
        try {
            Path p = pasta().resolve("xml");
            Files.createDirectories(p);
            f = p.resolve(r.chave + "-nfe.xml").toFile();
            Files.write(f.toPath(), r.xml.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[Devolução] Não foi possível salvar o XML: " + e);
        }
        fiscal.XmlMensal.gravar(r.chave, r.chave + "-nfe.xml", r.xml);
        return f;
    }

    private void gravar(String nome, String conteudo) {
        try {
            Files.write(pasta().resolve(nome), conteudo.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[Devolução] Não foi possível gravar " + nome + ": " + e);
        }
    }

    private static Path pasta() throws Exception {
        Path p = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
        Files.createDirectories(p);
        return p;
    }
}
