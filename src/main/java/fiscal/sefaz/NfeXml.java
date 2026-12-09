package fiscal.sefaz;

import fiscal.ConfigFiscal;
import fiscal.QrCodeNfce;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Gera o XML da NF-e / NFC-e no leiaute 4.00 (MOC 7.0 + NTs vigentes), ainda SEM assinatura.
 * A ordem das tags segue o schema nfe_v4.00.xsd: qualquer tag fora de ordem gera a rejeicao 225.
 *
 * Grupos gerados:
 *  - ICMS: Simples Nacional (CRT 1/2) CSOSN 102/103/300/400 (ICMSSN102), 500 (ICMSSN500), 900 (ICMSSN900);
 *          Regime Normal (CRT 3) CST 00 (ICMS00), 40/41/50 (ICMS40), 60 (ICMS60).
 *  - PIS/COFINS: CST 01/02 (Aliq, 0%), 04 a 09 (NT), 49 a 99 (Outr, 0%).
 *  - Sem IPI e sem IBS/CBS (Reforma Tributaria: grupo nao enviado; ver LEIA-ME-SEFAZ.txt).
 */
public final class NfeXml {

    public static final String NS = "http://www.portalfiscal.inf.br/nfe";
    public static final String VERSAO = "4.00";
    public static final String VERSAO_APLICATIVO = "NewSystem 2.0";

    static final String HOMOLOGACAO_NFE = "NF-E EMITIDA EM AMBIENTE DE HOMOLOGACAO - SEM VALOR FISCAL";
    static final String HOMOLOGACAO_NFCE_ITEM = "NOTA FISCAL EMITIDA EM AMBIENTE DE HOMOLOGACAO - SEM VALOR FISCAL";

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    /** Resultado da geracao. */
    public static class Gerado {
        public String chave = "";
        /** Elemento NFe completo (infNFe + infNFeSupl), sem assinatura. */
        public String xml = "";
        public String qrCode = "";
        public String urlChave = "";
    }

    private NfeXml() { }

    /** Data/hora de emissao no formato da SEFAZ: 1 minuto antes de agora (evita a rejeicao 703 por relogio adiantado). */
    public static OffsetDateTime agora() {
        return OffsetDateTime.now(FUSO).minusMinutes(1).truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * 1.30.0: "CONDICAO DE PAGAMENTO: CREDIARIO DA LOJA - VENCIMENTO: 001 03/12/2026 R$ 5.555,40".
     * Vazio quando a nota nao tem duplicatas.
     */
    public static String textoCondicao(NotaFiscal n) {
        if (n.duplicatas.isEmpty()) return "";
        String tPag = n.pagamentos.isEmpty() || n.pagamentos.get(0).forma == null ? "" : n.pagamentos.get(0).forma.trim();
        String nome;
        switch (tPag) {
            case "05": nome = "CREDIARIO DA LOJA"; break;
            case "15": nome = "BOLETO BANCARIO"; break;
            case "14": nome = "DUPLICATA MERCANTIL"; break;
            case "99": nome = vazio(n.pagamentos.get(0).descricao) ? "A PRAZO" : n.pagamentos.get(0).descricao.trim().toUpperCase(); break;
            default: nome = "A PRAZO";
        }
        java.text.NumberFormat moeda = java.text.NumberFormat.getNumberInstance(new java.util.Locale("pt", "BR"));
        moeda.setMinimumFractionDigits(2);
        moeda.setMaximumFractionDigits(2);
        DateTimeFormatter br = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        StringBuilder sb = new StringBuilder("CONDICAO DE PAGAMENTO: ").append(nome);
        if (n.duplicatas.size() > 1) sb.append(" EM ").append(n.duplicatas.size()).append(" PARCELAS");
        sb.append(" - ").append(n.duplicatas.size() > 1 ? "VENCIMENTOS: " : "VENCIMENTO: ");
        for (int i = 0; i < n.duplicatas.size(); i++) {
            NotaFiscal.Duplicata d = n.duplicatas.get(i);
            if (i > 0) sb.append("; ");
            sb.append(vazio(d.numero) ? String.format("%03d", i + 1) : d.numero).append(' ')
              .append(d.vencimento == null ? "" : d.vencimento.format(br))
              .append(" R$ ").append(moeda.format(d.valor == null ? BigDecimal.ZERO : d.valor));
        }
        return sb.toString();
    }

    /** cNF: 8 digitos aleatorios, diferente do numero da nota (recomendacao da SEFAZ). */
    public static String codigoNumerico(int numeroNota) {
        String nNF = String.format("%08d", numeroNota % 100000000);
        String c;
        do {
            c = String.format("%08d", ALEATORIO.nextInt(100000000));
        } while (c.equals(nNF) || c.equals("00000000"));
        return c;
    }

    public static Gerado gerar(NotaFiscal n) {
        StRetido.preencher(n);   // CST 60 / CSOSN 500: ST retido da ultima compra (rejeicao 938)
        List<String> erros = validar(n);
        if (!erros.isEmpty()) throw new IllegalArgumentException(String.join("\n", erros));

        String ambiente = ConfigFiscal.AMBIENTE.trim();
        boolean homologacao = "2".equals(ambiente);
        boolean nfce = n.isNfce();
        if (n.dataEmissao == null) n.dataEmissao = agora();
        if (n.codigoNumerico == null || !n.codigoNumerico.matches("\\d{8}")) n.codigoNumerico = codigoNumerico(n.numero);

        String cUF = ConfigFiscal.CODIGO_UF;
        String cMunEmit = municipioEmitente();
        String chave = chave(cUF, n.dataEmissao, ConfigFiscal.CNPJ_EMITENTE, n.modelo, n.serie, n.numero, "1", n.codigoNumerico);

        NotaFiscal.Destinatario d = n.destinatario;
        String ufDest = d != null && !d.uf.trim().isEmpty() ? d.uf.trim().toUpperCase() : ConfigFiscal.UF;
        int idDest = nfce || ufDest.equalsIgnoreCase(ConfigFiscal.UF) ? 1 : 2;
        boolean simples = !"3".equals(ConfigFiscal.CRT);

        X x = new X(8192);
        x.raw("<NFe xmlns=\"").raw(NS).raw("\">");
        x.raw("<infNFe versao=\"").raw(VERSAO).raw("\" Id=\"NFe").raw(chave).raw("\">");

        // ---------------- ide ----------------
        x.abre("ide");
        x.tag("cUF", cUF);
        x.tag("cNF", n.codigoNumerico);
        x.texto("natOp", n.naturezaOperacao, 60);
        x.tag("mod", n.modelo);
        x.tag("serie", String.valueOf(n.serie));
        x.tag("nNF", String.valueOf(n.numero));
        x.tag("dhEmi", dataHora(n.dataEmissao));
        if (!nfce && n.dataSaida != null) x.tag("dhSaiEnt", dataHora(n.dataSaida));
        x.tag("tpNF", String.valueOf(n.tipoOperacao));
        x.tag("idDest", String.valueOf(idDest));
        x.tag("cMunFG", cMunEmit);
        x.tag("tpImp", nfce ? "4" : "1");
        x.tag("tpEmis", "1");
        x.tag("cDV", chave.substring(43));
        x.tag("tpAmb", ambiente);
        x.tag("finNFe", String.valueOf(n.finalidade));
        x.tag("indFinal", String.valueOf(n.consumidorFinal));
        x.tag("indPres", String.valueOf(n.indicadorPresenca));
        int p = n.indicadorPresenca;
        if (p == 2 || p == 3 || p == 4 || p == 9) x.tag("indIntermed", "0"); // operacao sem intermediador
        x.tag("procEmi", "0");
        x.tag("verProc", VERSAO_APLICATIVO);
        // Nota(s) referenciada(s): na devolucao, a NF-e de compra (vem por ultimo no grupo ide)
        for (String ref : n.chavesReferenciadas) {
            String k = ConfigFiscal.somenteNumeros(ref);
            if (k.length() == 44) x.abre("NFref").tag("refNFe", k).fecha("NFref");
        }
        x.fecha("ide");

        // ---------------- emit ----------------
        x.abre("emit");
        x.tag("CNPJ", ConfigFiscal.CNPJ_EMITENTE);
        x.texto("xNome", ConfigFiscal.NOME_EMITENTE, 60);
        x.abre("enderEmit");
        x.texto("xLgr", ConfigFiscal.ENDERECO, 60);
        x.texto("nro", vazio(ConfigFiscal.NRO) ? "S/N" : ConfigFiscal.NRO, 60);
        x.texto("xBairro", ConfigFiscal.BAIRRO, 60);
        x.tag("cMun", cMunEmit);
        x.texto("xMun", ConfigFiscal.MUNICIPIO, 60);
        x.tag("UF", ConfigFiscal.UF.toUpperCase());
        x.tag("CEP", ConfigFiscal.somenteNumeros(ConfigFiscal.CEP));
        x.tag("cPais", "1058");
        x.tag("xPais", "BRASIL");
        if (ConfigFiscal.FONE_EMITENTE.length() >= 6) x.tag("fone", limitar(ConfigFiscal.FONE_EMITENTE, 14));
        x.fecha("enderEmit");
        x.tag("IE", ConfigFiscal.somenteNumeros(ConfigFiscal.IE_EMITENTE));
        if (!vazio(ConfigFiscal.IM)) {
            x.texto("IM", ConfigFiscal.IM, 15);
        }
        x.tag("CRT", ConfigFiscal.CRT);
        x.fecha("emit");

        // ---------------- dest ----------------
        if (d != null && !ConfigFiscal.somenteNumeros(d.cpfCnpj).isEmpty()) {
            String doc = ConfigFiscal.somenteNumeros(d.cpfCnpj);
            x.abre("dest");
            x.tag(doc.length() == 14 ? "CNPJ" : "CPF", doc);
            String nome = homologacao ? HOMOLOGACAO_NFE : d.nome;
            if (!vazio(nome)) x.texto("xNome", nome, 60);
            if (d.temEndereco()) {
                x.abre("enderDest");
                x.texto("xLgr", d.logradouro, 60);
                x.texto("nro", vazio(d.numero) ? "S/N" : d.numero, 60);
                if (!vazio(d.complemento)) x.texto("xCpl", d.complemento, 60);
                x.texto("xBairro", vazio(d.bairro) ? "CENTRO" : d.bairro, 60);
                x.tag("cMun", d.codigoMunicipio);
                x.texto("xMun", d.municipio, 60);
                x.tag("UF", d.uf.trim().toUpperCase());
                String cep = ConfigFiscal.somenteNumeros(d.cep);
                if (cep.length() == 8) x.tag("CEP", cep);
                x.tag("cPais", "1058");
                x.tag("xPais", "BRASIL");
                String fone = ConfigFiscal.somenteNumeros(d.telefone);
                if (fone.length() >= 6 && fone.length() <= 14) x.tag("fone", fone);
                x.fecha("enderDest");
            }
            int indIe = nfce ? 9 : d.indicadorIe;
            x.tag("indIEDest", String.valueOf(indIe));
            if (indIe == 1) x.tag("IE", ConfigFiscal.somenteNumeros(d.ie));
            if (!nfce && !vazio(d.email) && d.email.contains("@")) x.texto("email", d.email.trim(), 60);
            x.fecha("dest");
        }

        // ---------------- det ----------------
        BigDecimal vProd = BigDecimal.ZERO, vBC = BigDecimal.ZERO, vICMS = BigDecimal.ZERO;
        BigDecimal vBCST = BigDecimal.ZERO, vST = BigDecimal.ZERO, vIPIDevol = BigDecimal.ZERO;   // devolucao
        BigDecimal vDescTot = BigDecimal.ZERO;
        for (int i = 0; i < n.itens.size(); i++) {
            NotaFiscal.Item it = n.itens.get(i);
            // valor = valor LIQUIDO do item (base dos impostos e do total da nota)
            BigDecimal valor = it.valorTotal.setScale(2, RoundingMode.HALF_UP);
            // 1.32.0: desconto no item = quantidade x preco - total liquido -> vProd bruto + vDesc
            BigDecimal descItem = descontoItem(it.quantidade, it.valorUnitario, valor);
            BigDecimal bruto = valor.add(descItem);
            vProd = vProd.add(bruto);
            vDescTot = vDescTot.add(descItem);

            x.raw("<det nItem=\"").raw(String.valueOf(i + 1)).raw("\">");
            x.abre("prod");
            x.texto("cProd", it.codigo, 60);
            x.tag("cEAN", "SEM GTIN");
            String descricao = nfce && homologacao && i == 0 ? HOMOLOGACAO_NFCE_ITEM : it.descricao;
            x.texto("xProd", descricao, 120);
            x.tag("NCM", it.ncm);
            if (!vazio(it.cest)) x.tag("CEST", ConfigFiscal.somenteNumeros(it.cest));
            x.tag("CFOP", it.cfop);
            String un = unidade(it.unidade);
            x.texto("uCom", un, 6);
            x.tag("qCom", dec(it.quantidade, 4));
            x.tag("vUnCom", unitario(it.valorUnitario));
            x.tag("vProd", dec(bruto, 2));
            x.tag("cEANTrib", "SEM GTIN");
            x.texto("uTrib", un, 6);
            x.tag("qTrib", dec(it.quantidade, 4));
            x.tag("vUnTrib", unitario(it.valorUnitario));
            if (descItem.signum() > 0) x.tag("vDesc", dec(descItem, 2));
            x.tag("indTot", "1");
            x.fecha("prod");

            x.abre("imposto");
            // ICMS
            x.abre("ICMS");
            String cst = ConfigFiscal.somenteNumeros(it.cstIcms);
            String orig = vazio(it.origem) ? "0" : it.origem;
            if (simples) {
                switch (cst) {
                    case "102": case "103": case "300": case "400":
                        x.abre("ICMSSN102").tag("orig", orig).tag("CSOSN", cst).fecha("ICMSSN102");
                        break;
                    case "500":
                        x.abre("ICMSSN500").tag("orig", orig).tag("CSOSN", cst);
                        stRetido(x, it, nfce, n.consumidorFinal == 0);
                        x.fecha("ICMSSN500");
                        break;
                    case "900": {
                        x.abre("ICMSSN900").tag("orig", orig).tag("CSOSN", cst);
                        // Devolucao: destaca o ICMS e o ICMS-ST da nota de origem (proporcionais), se houver
                        if (positivo(it.vIcmsDestaque) && positivo(it.vBCIcms)) {
                            BigDecimal b = it.vBCIcms.setScale(2, RoundingMode.HALF_UP);
                            BigDecimal v = it.vIcmsDestaque.setScale(2, RoundingMode.HALF_UP);
                            x.tag("modBC", "3").tag("vBC", dec(b, 2))
                                    .tag("pICMS", dec(it.pIcmsDestaque == null ? BigDecimal.ZERO : it.pIcmsDestaque, 4))
                                    .tag("vICMS", dec(v, 2));
                            vBC = vBC.add(b);
                            vICMS = vICMS.add(v);
                        }
                        if (positivo(it.vICMSST) && positivo(it.vBCST)) {
                            BigDecimal b = it.vBCST.setScale(2, RoundingMode.HALF_UP);
                            BigDecimal v = it.vICMSST.setScale(2, RoundingMode.HALF_UP);
                            x.tag("modBCST", "4");
                            if (positivo(it.pMVAST)) x.tag("pMVAST", dec(it.pMVAST, 4));
                            x.tag("vBCST", dec(b, 2))
                                    .tag("pICMSST", dec(it.pICMSST == null ? BigDecimal.ZERO : it.pICMSST, 4))
                                    .tag("vICMSST", dec(v, 2));
                            vBCST = vBCST.add(b);
                            vST = vST.add(v);
                        }
                        x.fecha("ICMSSN900");
                        break;
                    }
                    default:
                        throw new IllegalArgumentException("CSOSN " + it.cstIcms + " nao suportado para o Simples Nacional "
                                + "(use 102, 103, 300, 400, 500 ou 900). Produto: " + it.descricao);
                }
            } else {
                switch (cst) {
                    case "00": {
                        BigDecimal aliq = it.aliquotaIcms == null || it.aliquotaIcms.signum() <= 0 ? ConfigFiscal.ALIQ_ICMS : it.aliquotaIcms;
                        BigDecimal icms = valor.multiply(aliq).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                        vBC = vBC.add(valor);
                        vICMS = vICMS.add(icms);
                        x.abre("ICMS00").tag("orig", orig).tag("CST", "00").tag("modBC", "3")
                                .tag("vBC", dec(valor, 2)).tag("pICMS", dec(aliq, 4)).tag("vICMS", dec(icms, 2)).fecha("ICMS00");
                        break;
                    }
                    case "40": case "41": case "50":
                        x.abre("ICMS40").tag("orig", orig).tag("CST", cst).fecha("ICMS40");
                        break;
                    case "60":
                        x.abre("ICMS60").tag("orig", orig).tag("CST", "60");
                        stRetido(x, it, nfce, n.consumidorFinal == 0);
                        x.fecha("ICMS60");
                        break;
                    default:
                        throw new IllegalArgumentException("CST de ICMS " + it.cstIcms + " nao suportado no Regime Normal "
                                + "(use 00, 40, 41, 50 ou 60). Produto: " + it.descricao);
                }
            }
            x.fecha("ICMS");
            pisCofins(x, "PIS", it.cstPis, valor);
            pisCofins(x, "COFINS", it.cstCofins, valor);
            x.fecha("imposto");
            // Devolucao: IPI da nota de origem devolvido (impostoDevol vem depois de imposto)
            if (positivo(it.vIPIDevol)) {
                BigDecimal v = it.vIPIDevol.setScale(2, RoundingMode.HALF_UP);
                BigDecimal pDev = it.pDevol == null ? new BigDecimal("100") : it.pDevol;
                if (pDev.compareTo(new BigDecimal("100")) > 0) pDev = new BigDecimal("100");
                x.abre("impostoDevol").tag("pDevol", dec(pDev, 2)).abre("IPI").tag("vIPIDevol", dec(v, 2)).fecha("IPI")
                        .fecha("impostoDevol");
                vIPIDevol = vIPIDevol.add(v);
            }
            if (!vazio(it.informacaoAdicional)) x.texto("infAdProd", it.informacaoAdicional, 500);
            x.raw("</det>");
        }

        // ---------------- total ----------------
        String zero = "0.00";
        x.abre("total").abre("ICMSTot");
        x.tag("vBC", dec(vBC, 2));
        x.tag("vICMS", dec(vICMS, 2));
        x.tag("vICMSDeson", zero);
        x.tag("vFCP", zero);
        x.tag("vBCST", dec(vBCST, 2));
        x.tag("vST", dec(vST, 2));
        x.tag("vFCPST", zero);
        x.tag("vFCPSTRet", zero);
        x.tag("vProd", dec(vProd, 2));
        x.tag("vFrete", zero);
        x.tag("vSeg", zero);
        x.tag("vDesc", dec(vDescTot, 2));
        x.tag("vII", zero);
        x.tag("vIPI", zero);
        x.tag("vIPIDevol", dec(vIPIDevol, 2));
        x.tag("vPIS", zero);
        x.tag("vCOFINS", zero);
        x.tag("vOutro", zero);
        // vNF = produtos - desconto + ICMS-ST + IPI devolvido (sem desconto/devolucao: igual a antes)
        BigDecimal vNF = vProd.subtract(vDescTot).add(vST).add(vIPIDevol);
        x.tag("vNF", dec(vNF, 2));
        x.fecha("ICMSTot").fecha("total");

        // ---------------- transp ----------------
        x.abre("transp");
        x.tag("modFrete", String.valueOf(nfce ? 9 : n.modalidadeFrete));
        if (!nfce && n.modalidadeFrete != 9) {
            NotaFiscal.Transportadora t = n.transportadora;
            if (t != null && (!vazio(t.nome) || !vazio(t.cpfCnpj))) {
                x.abre("transporta");
                String doc = ConfigFiscal.somenteNumeros(t.cpfCnpj);
                if (doc.length() == 14) x.tag("CNPJ", doc);
                else if (doc.length() == 11) x.tag("CPF", doc);
                if (!vazio(t.nome)) x.texto("xNome", t.nome, 60);
                if (!vazio(t.ie)) x.tag("IE", "ISENTO".equalsIgnoreCase(t.ie.trim()) ? "ISENTO" : ConfigFiscal.somenteNumeros(t.ie));
                if (!vazio(t.endereco)) x.texto("xEnder", t.endereco, 60);
                if (!vazio(t.municipio)) x.texto("xMun", t.municipio, 60);
                if (t.uf != null && t.uf.trim().length() == 2) x.tag("UF", t.uf.trim().toUpperCase());
                x.fecha("transporta");
            }
            String placa = n.veiculoPlaca == null ? "" : n.veiculoPlaca.toUpperCase().replaceAll("[^A-Z0-9]", "");
            if (!placa.isEmpty() && idDest == 1) {
                x.abre("veicTransp").tag("placa", placa);
                if (n.veiculoUf != null && n.veiculoUf.trim().length() == 2) x.tag("UF", n.veiculoUf.trim().toUpperCase());
                x.fecha("veicTransp");
            }
        }
        if (!nfce) {
            for (NotaFiscal.Volume v : n.volumes) {
                x.abre("vol");
                if (v.quantidade > 0) x.tag("qVol", String.valueOf(v.quantidade));
                if (!vazio(v.especie)) x.texto("esp", v.especie, 60);
                if (!vazio(v.marca)) x.texto("marca", v.marca, 60);
                if (v.pesoLiquido != null && v.pesoLiquido.signum() > 0) x.tag("pesoL", dec(v.pesoLiquido, 3));
                if (v.pesoBruto != null && v.pesoBruto.signum() > 0) x.tag("pesoB", dec(v.pesoBruto, 3));
                x.fecha("vol");
            }
        }
        x.fecha("transp");

        // ---------------- cobr (somente NF-e) ----------------
        // 1.31.5: UMA parcela vencendo no proprio dia da emissao a SEFAZ entende como pagamento a vista e
        // rejeita (853 - dados de cobranca para pagamento a vista, NT 2025.001), mesmo com indPag=1.
        // Nesse caso a nota sai sem o grupo cobr; o vencimento continua no texto da condicao de pagamento (infCpl).
        boolean umaParcelaNoDia = n.duplicatas.size() == 1 && n.duplicatas.get(0).vencimento != null
                && n.dataEmissao != null && !n.duplicatas.get(0).vencimento.isAfter(n.dataEmissao.toLocalDate());
        if (!nfce && !n.duplicatas.isEmpty() && !umaParcelaNoDia) {
            x.abre("cobr");
            x.abre("fat");
            x.texto("nFat", vazio(n.faturaNumero) ? String.valueOf(n.numero) : n.faturaNumero, 60);
            x.tag("vOrig", dec(vProd, 2));
            x.tag("vDesc", dec(vDescTot, 2));
            x.tag("vLiq", dec(vProd.subtract(vDescTot), 2));
            x.fecha("fat");
            for (int i = 0; i < n.duplicatas.size(); i++) {
                NotaFiscal.Duplicata dp = n.duplicatas.get(i);
                x.abre("dup");
                x.tag("nDup", vazio(dp.numero) ? String.format("%03d", i + 1) : dp.numero);
                x.tag("dVenc", dp.vencimento.toString());
                x.tag("vDup", dec(dp.valor, 2));
                x.fecha("dup");
            }
            x.fecha("cobr");
        }

        // ---------------- pag ----------------
        x.abre("pag");
        List<NotaFiscal.Pagamento> pags = n.pagamentos.isEmpty()
                ? java.util.Collections.singletonList(new NotaFiscal.Pagamento(-1, "01", "", vNF)) : n.pagamentos;
        for (NotaFiscal.Pagamento pg : pags) {
            x.abre("detPag");
            if (pg.indicador == 0 || pg.indicador == 1) x.tag("indPag", String.valueOf(pg.indicador));
            String tPag = vazio(pg.forma) ? "01" : pg.forma.trim();
            x.tag("tPag", tPag);
            if ("99".equals(tPag)) x.texto("xPag", vazio(pg.descricao) ? "OUTROS" : pg.descricao, 60);
            x.tag("vPag", "90".equals(tPag) ? zero : dec(pg.valor, 2));
            // Cartao (03/04) e PIX (17) exigem o grupo card. Padrao tpIntegra=2 (nao integrado): funciona
            // mesmo quando o cliente nao tem a chave da API do banco cadastrada (sem CNPJ/autorizacao).
            if ("03".equals(tPag) || "04".equals(tPag) || "17".equals(tPag)) {
                x.abre("card").tag("tpIntegra", "2").fecha("card"); // 2 = pagamento nao integrado ao sistema
            }
            x.fecha("detPag");
        }
        if (n.troco != null && n.troco.signum() > 0) x.tag("vTroco", dec(n.troco, 2));
        x.fecha("pag");

        // ---------------- infAdic ----------------
        // (texto da condicao: ver textoCondicao)
        String infCpl = n.informacoesComplementares == null ? "" : n.informacoesComplementares.trim();
        // 1.34.0: numero do lote de fabricacao (Manufatura) dos produtos vendidos que vieram da fabrica
        java.util.Map<Integer, Double> qtdLote = manufatura.LotesVenda.mapa();
        for (NotaFiscal.Item it : n.itens) {
            manufatura.LotesVenda.somar(qtdLote, it.idProduto, it.quantidade == null ? 0 : it.quantidade.doubleValue());
        }
        infCpl = manufatura.LotesVenda.juntar(infCpl, manufatura.LotesVenda.texto(qtdLote));
        // 1.30.0: condicao de pagamento e vencimentos tambem no texto (aparece no DANFE e no XML)
        String cond = textoCondicao(n);
        if (!nfce && !cond.isEmpty() && !infCpl.toUpperCase().contains("CONDICAO DE PAGAMENTO")) {
            infCpl = infCpl.isEmpty() ? cond : infCpl + " | " + cond;
        }
        if (!nfce && simples) {
            String aviso = "DOCUMENTO EMITIDO POR ME OU EPP OPTANTE PELO SIMPLES NACIONAL";
            if (!infCpl.toUpperCase().contains("SIMPLES NACIONAL")) infCpl = infCpl.isEmpty() ? aviso : infCpl + " | " + aviso;
        }
        if (!vazio(n.informacoesFisco) || !infCpl.isEmpty()) {
            x.abre("infAdic");
            if (!vazio(n.informacoesFisco)) x.texto("infAdFisco", n.informacoesFisco, 2000);
            if (!infCpl.isEmpty()) x.texto("infCpl", infCpl, 5000);
            x.fecha("infAdic");
        }

        // ---------------- infRespTec ----------------
        if (ConfigFiscal.RESP_TEC_CNPJ.length() == 14) {
            x.abre("infRespTec");
            x.tag("CNPJ", ConfigFiscal.RESP_TEC_CNPJ);
            x.texto("xContato", vazio(ConfigFiscal.RESP_TEC_CONTATO) ? "SUPORTE" : ConfigFiscal.RESP_TEC_CONTATO, 60);
            x.texto("email", ConfigFiscal.RESP_TEC_EMAIL, 60);
            x.tag("fone", limitar(ConfigFiscal.RESP_TEC_FONE, 14));
            x.fecha("infRespTec");
        }

        x.raw("</infNFe>");

        Gerado g = new Gerado();
        g.chave = chave;

        // ---------------- infNFeSupl (QR Code da NFC-e) ----------------
        if (nfce) {
            g.qrCode = QrCodeNfce.gerar(chave, ambiente);
            g.urlChave = QrCodeNfce.urlConsulta(ambiente);
            x.abre("infNFeSupl");
            x.raw("<qrCode>").raw(escapar(g.qrCode)).raw("</qrCode>");
            x.tag("urlChave", g.urlChave);
            x.fecha("infNFeSupl");
        }
        x.raw("</NFe>");
        g.xml = x.toString();
        return g;
    }

    /** Erros que impedem gerar o XML (mensagens para o usuario). */
    public static List<String> validar(NotaFiscal n) {
        List<String> e = new ArrayList<>();
        if (ConfigFiscal.CNPJ_EMITENTE.length() != 14) e.add("CNPJ do emitente invalido no emitente.properties.");
        if (vazio(ConfigFiscal.NOME_EMITENTE)) e.add("Razao social do emitente (NOME_EMITENTE) nao informada.");
        if (ConfigFiscal.somenteNumeros(ConfigFiscal.IE_EMITENTE).length() < 2) e.add("Inscricao estadual do emitente (IE_EMITENTE) nao informada.");
        if (vazio(ConfigFiscal.ENDERECO) || vazio(ConfigFiscal.BAIRRO) || vazio(ConfigFiscal.MUNICIPIO))
            e.add("Endereco do emitente incompleto (ENDERECO, BAIRRO, MUNICIPIO) no emitente.properties.");
        if (ConfigFiscal.somenteNumeros(ConfigFiscal.CEP).length() != 8) e.add("CEP do emitente invalido no emitente.properties.");
        if (ConfigFiscal.CODIGO_UF.length() != 2) e.add("UF do emitente invalida no emitente.properties.");
        if (!ConfigFiscal.CRT.matches("[1234]")) e.add("CRT invalido no emitente.properties (1, 2, 3 ou 4=MEI).");
        if (n.numero <= 0 || n.numero > 999999999) e.add("Numero da nota invalido: " + n.numero);
        if (n.serie < 0 || n.serie > 999) e.add("Serie invalida: " + n.serie);
        if (n.itens.isEmpty()) e.add("A nota nao tem itens.");
        if (n.finalidade == 4) {
            boolean temRef = false;
            for (String r : n.chavesReferenciadas) if (ConfigFiscal.somenteNumeros(r).length() == 44) temRef = true;
            if (!temRef) e.add("NF-e de devolucao sem a chave (44 numeros) da nota de origem referenciada.");
        }
        if (n.itens.size() > 990) e.add("A nota tem mais de 990 itens.");
        for (NotaFiscal.Item it : n.itens) {
            String nome = it.codigo + " - " + it.descricao;
            if (it.ncm == null || !it.ncm.matches("\\d{8}")) e.add("NCM invalido (" + it.ncm + ") no produto " + nome);
            if (it.cfop == null || !it.cfop.matches("\\d{4}")) e.add("CFOP invalido (" + it.cfop + ") no produto " + nome);
            if (it.quantidade == null || it.quantidade.signum() <= 0) e.add("Quantidade invalida no produto " + nome);
            if (it.valorTotal == null || it.valorTotal.signum() <= 0) e.add("Valor invalido no produto " + nome);
            if (!validoPisCofins(it.cstPis)) e.add("CST do PIS (" + it.cstPis + ") invalido. Use 01, 02, 04 a 09 ou 49 a 99 (PIS_CST no emitente.properties).");
            if (!validoPisCofins(it.cstCofins)) e.add("CST da COFINS (" + it.cstCofins + ") invalido. Use 01, 02, 04 a 09 ou 49 a 99 (COFINS_CST no emitente.properties).");
        }
        NotaFiscal.Destinatario d = n.destinatario;
        if (!n.isNfce()) {
            if (d == null) e.add("NF-e sem destinatario.");
            else {
                String doc = ConfigFiscal.somenteNumeros(d.cpfCnpj);
                if (doc.length() != 11 && doc.length() != 14) e.add("CPF/CNPJ do destinatario invalido.");
                if (!d.temEndereco()) e.add("Endereco do destinatario incompleto.");
                if (d.codigoMunicipio == null || !d.codigoMunicipio.matches("\\d{7}"))
                    e.add("Codigo IBGE do municipio do destinatario nao encontrado (" + d.municipio + "/" + d.uf + "). "
                            + "Abra o cadastro do cliente e clique em CEP (ou preencha o campo IBGE).");
                if (d.indicadorIe == 1 && ConfigFiscal.somenteNumeros(d.ie).length() < 2) e.add("IE do destinatario nao informada.");
            }
        } else if (d != null) {
            String doc = ConfigFiscal.somenteNumeros(d.cpfCnpj);
            if (!doc.isEmpty() && doc.length() != 11 && doc.length() != 14) e.add("CPF/CNPJ do consumidor invalido.");
            if (d.temEndereco() && (d.codigoMunicipio == null || !d.codigoMunicipio.matches("\\d{7}"))) {
                d.logradouro = ""; // NFC-e: endereco e opcional; sem o codigo IBGE, nao envia
            }
        }
        return e;
    }

    // ------------------------------------------------------------------ chave de acesso

    public static String chave(String cUF, OffsetDateTime emissao, String cnpj, String modelo, int serie, int numero,
                               String tpEmis, String cNF) {
        String aamm = emissao.format(DateTimeFormatter.ofPattern("yyMM"));
        String base = cUF + aamm + cnpj + modelo + String.format("%03d", serie) + String.format("%09d", numero) + tpEmis + cNF;
        if (base.length() != 43) throw new IllegalArgumentException("Chave de acesso com tamanho invalido: " + base);
        return base + digitoVerificador(base);
    }

    /** Digito verificador da chave (modulo 11, pesos 2 a 9 da direita para a esquerda). */
    public static String digitoVerificador(String chave43) {
        int soma = 0, peso = 2;
        for (int i = chave43.length() - 1; i >= 0; i--) {
            soma += (chave43.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        return String.valueOf(resto < 2 ? 0 : 11 - resto);
    }

    // ------------------------------------------------------------------ auxiliares

    private static boolean positivo(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    private static void pisCofins(X x, String grupo, String cstInformado, BigDecimal valor) {
        String cst = cstPadrao(cstInformado);
        int c = Integer.parseInt(cst);
        String p = "PIS".equals(grupo) ? "PIS" : "COFINS";
        x.abre(grupo);
        if (c == 1 || c == 2) {
            x.abre(p + "Aliq").tag("CST", cst).tag("vBC", dec(valor, 2)).tag("p" + p, "0.0000").tag("v" + p, "0.00").fecha(p + "Aliq");
        } else if (c >= 4 && c <= 9) {
            x.abre(p + "NT").tag("CST", cst).fecha(p + "NT");
        } else {
            x.abre(p + "Outr").tag("CST", cst).tag("vBC", "0.00").tag("p" + p, "0.0000").tag("v" + p, "0.00").fecha(p + "Outr");
        }
        x.fecha(grupo);
    }

    private static String cstPadrao(String cst) {
        String c = ConfigFiscal.somenteNumeros(cst);
        if (c.length() == 1) c = "0" + c;
        return c;
    }

    static boolean validoPisCofins(String cst) {
        String c = cstPadrao(cst);
        if (!c.matches("\\d{2}")) return false;
        int v = Integer.parseInt(c);
        return v == 1 || v == 2 || (v >= 4 && v <= 9) || (v >= 49 && v <= 56) || (v >= 60 && v <= 67)
                || (v >= 70 && v <= 75) || v == 98 || v == 99;
    }

    private static String municipioEmitente() {
        String cod = ConfigFiscal.COD_MUNICIPIO;
        if (cod.matches("\\d{7}")) return cod;
        String achado = MunicipioIbge.codigo(ConfigFiscal.MUNICIPIO, ConfigFiscal.UF);
        if (achado.isEmpty()) {
            throw new IllegalArgumentException("Informe o codigo IBGE do municipio do emitente (COD_MUNICIPIO) "
                    + "em Cadastros > Configuracao Fiscal do Emitente. Municipio: " + ConfigFiscal.MUNICIPIO + "/" + ConfigFiscal.UF);
        }
        ConfigFiscal.COD_MUNICIPIO = achado;
        return achado;
    }

    public static String dataHora(OffsetDateTime d) {
        return d.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * vBCSTRet, pST, vICMSSubstituto e vICMSSTRet (+ FCP-ST retido). Obrigatorios na NF-e para contribuinte
     * (indFinal = 0, rejeicao 938); sem nota de entrada com ST vao zerados.
     */
    private static void stRetido(X x, NotaFiscal.Item it, boolean nfce, boolean contribuinte) {
        if (nfce) return;
        boolean tem = it.vICMSSTRet != null;
        if (!tem && !contribuinte) return;
        x.tag("vBCSTRet", dec(tem ? it.vBCSTRet : null, 2));
        x.tag("pST", dec(tem ? it.pST : null, 4));
        x.tag("vICMSSubstituto", dec(tem ? it.vICMSSubstituto : null, 2));
        x.tag("vICMSSTRet", dec(tem ? it.vICMSSTRet : null, 2));
        if (tem && it.vFCPSTRet != null && it.vFCPSTRet.signum() > 0) {
            x.tag("vBCFCPSTRet", dec(it.vBCFCPSTRet, 2));
            x.tag("pFCPSTRet", dec(it.pFCPSTRet, 4));
            x.tag("vFCPSTRet", dec(it.vFCPSTRet, 2));
        }
    }

    public static String dec(BigDecimal v, int casas) {
        return (v == null ? BigDecimal.ZERO : v).setScale(casas, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * 1.32.0: desconto do item = quantidade x preco unitario (como vao no XML) - valor total liquido.
     * Zero quando nao ha diferenca (ou o total e maior que quantidade x preco). E o vDesc do item.
     */
    public static BigDecimal descontoItem(BigDecimal quantidade, BigDecimal unitario, BigDecimal totalLiquido) {
        if (quantidade == null || unitario == null || totalLiquido == null) return BigDecimal.ZERO;
        BigDecimal bruto = quantidade.setScale(4, RoundingMode.HALF_UP)
                .multiply(new BigDecimal(unitario(unitario))).setScale(2, RoundingMode.HALF_UP);
        BigDecimal d = bruto.subtract(totalLiquido.setScale(2, RoundingMode.HALF_UP));
        return d.signum() > 0 ? d : BigDecimal.ZERO;
    }

    /** Unitario com 2 casas; se tiver mais casas significativas, ate 10 (o schema aceita ate 10). */
    static String unitario(BigDecimal v) {
        BigDecimal dois = v.setScale(2, RoundingMode.HALF_UP);
        if (dois.compareTo(v) == 0) return dois.toPlainString();
        return v.setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private static String unidade(String u) {
        String s = u == null ? "" : u.trim().toUpperCase();
        return s.isEmpty() ? "UN" : limitar(s, 6);
    }

    static boolean vazio(String s) {
        return s == null || s.trim().isEmpty();
    }

    static String limitar(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max);
    }

    /**
     * Texto no padrao da SEFAZ: sem caracteres de controle, sem espacos duplicados ou nas pontas
     * (a SEFAZ rejeita por schema) e com &amp; &lt; &gt; &quot; &apos; escapados.
     */
    public static String limpar(String s, int max) {
        if (s == null) return "";
        s = latin1Sefaz(consertarAcentoQuebrado(s));
        StringBuilder b = new StringBuilder(s.length());
        boolean espaco = false;
        for (char c : s.toCharArray()) {
            if (c < 0x20 || (c >= 0x7F && c <= 0x9F) || Character.isWhitespace(c) || c == ' ') {
                espaco = b.length() > 0;
                continue;
            }
            if (espaco) b.append(' ');
            espaco = false;
            b.append(c);
        }
        return limitar(b.toString().trim(), max).trim();
    }

    /**
     * Texto gravado com acento quebrado (UTF-8 lido como Windows-1252), ex.: "LTDA â€“ ME", "JOSÃ‰".
     * Tenta desfazer: volta aos bytes originais e le como UTF-8. So aceita se a conversao for perfeita.
     */
    static String consertarAcentoQuebrado(String s) {
        if (s.indexOf('Ã') < 0 && s.indexOf('â') < 0 && s.indexOf('Â') < 0) return s;
        try {
            java.nio.charset.Charset cp1252 = java.nio.charset.Charset.forName("windows-1252");
            if (!cp1252.newEncoder().canEncode(s)) return s;
            byte[] bytes = s.getBytes(cp1252);
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (Exception naoEraAcentoQuebrado) {
            return s;
        }
    }

    /**
     * A SEFAZ so aceita caracteres ate U+00FF (Latin-1); fora disso e Rejeicao 225 (Schema).
     * Troca os comuns (travessao, aspas curvas, reticencias, euro...) e remove o resto.
     */
    static String latin1Sefaz(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c <= 0xFF) { b.append(c); continue; }
            switch (c) {
                case '‐': case '‑': case '‒': case '–': case '—': case '―': case '−':
                case '•':
                    b.append('-'); break;
                case '‘': case '’': case '‚': case '′': b.append('\''); break;
                case '“': case '”': case '„': case '″': b.append('"'); break;
                case '…': b.append("..."); break;
                case '€': b.append("EUR"); break;
                case '™': b.append("TM"); break;
                case 'Œ': b.append("OE"); break;
                case 'œ': b.append("oe"); break;
                default:
                    // outros (Š, emoji, simbolos): fica so com a letra sem o acento; se nao houver, vira espaco
                    String base = java.text.Normalizer.normalize(String.valueOf(c), java.text.Normalizer.Form.NFD)
                            .replaceAll("[^\\x20-\\x7E\\xA0-\\xFF]", "");
                    b.append(base.isEmpty() ? " " : base);
            }
        }
        return b.toString();
    }

    public static String escapar(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** Montador de XML simples (sem espacos entre as tags). */
    static final class X {
        private final StringBuilder sb;

        X(int tamanho) { sb = new StringBuilder(tamanho); }

        X raw(String s) { sb.append(s); return this; }

        X abre(String tag) { sb.append('<').append(tag).append('>'); return this; }

        X fecha(String tag) { sb.append("</").append(tag).append('>'); return this; }

        /** Tag com valor ja no formato correto (numeros, codigos). */
        X tag(String tag, String valor) {
            sb.append('<').append(tag).append('>').append(escapar(valor == null ? "" : valor.trim())).append("</").append(tag).append('>');
            return this;
        }

        /** Tag de texto livre: limpa e limita ao tamanho do schema. */
        X texto(String tag, String valor, int max) {
            String v = limpar(valor, max);
            if (v.isEmpty()) v = "-";
            return tag(tag, v);
        }

        @Override public String toString() { return sb.toString(); }
    }
}
