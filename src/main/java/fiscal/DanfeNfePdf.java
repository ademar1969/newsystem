package fiscal;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.Barcode128;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfPageEventHelper;
import com.itextpdf.text.pdf.PdfWriter;
import org.w3c.dom.NodeList;
import servico.XmlUtil;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * DANFE da NF-e (modelo 55) em A4 retrato, gerado a partir do XML (nfeProc ou NFe sem protocolo).
 * Sem protocolo, sai com a tarja "PRE-VISUALIZACAO - SEM VALOR FISCAL" (usado na previa do Faturamento).
 */
public final class DanfeNfePdf {

    private static final DecimalFormat D2 = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));
    private static final DecimalFormat D4 = new DecimalFormat("#,##0.00##", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));
    private static final Font ROT = new Font(Font.FontFamily.HELVETICA, 5.5f);
    private static final Font VAL = new Font(Font.FontFamily.HELVETICA, 7.5f);
    private static final Font VALB = new Font(Font.FontFamily.HELVETICA, 7.5f, Font.BOLD);
    private static final Font TIT = new Font(Font.FontFamily.HELVETICA, 7f, Font.BOLD);
    private static final Font PEQ = new Font(Font.FontFamily.HELVETICA, 6f);
    private static final Font GRANDE = new Font(Font.FontFamily.HELVETICA, 12f, Font.BOLD);

    /** Colunas da grade de produtos (a mesma grade continua ate o rodape da pagina). */
    private static final float[] LARGURAS_ITENS = {9, 33, 8, 5, 6, 5, 7, 9, 9, 9};

    private DanfeNfePdf() { }

    /** Logo configurado em LOGO_DANFE (emitente.properties). Sem arquivo ou com erro: DANFE sai sem logo. */
    private static Image logoEmitente() {
        try {
            String caminho = ConfigFiscal.LOGO_DANFE == null ? "" : ConfigFiscal.LOGO_DANFE.trim();
            if (caminho.isEmpty()) return null;
            File f = new File(caminho);
            if (!f.isFile()) return null;
            return Image.getInstance(f.getAbsolutePath());
        } catch (Exception e) {
            System.err.println("[DANFE] Nao foi possivel carregar o logo: " + e);
            return null;
        }
    }

    public static File gerar(String xml, File destino) throws Exception {
        Files.write(destino.toPath(), gerar(xml));
        return destino;
    }

    public static byte[] gerar(String xml) throws Exception {
        org.w3c.dom.Document d = XmlUtil.parse(xml);
        org.w3c.dom.Element inf = XmlUtil.primeiro(d, "infNFe");
        if (inf == null) throw new IllegalArgumentException("XML sem infNFe.");
        String chave = inf.getAttribute("Id").replace("NFe", "");
        org.w3c.dom.Element ide = XmlUtil.primeiro(inf, "ide");
        org.w3c.dom.Element emit = XmlUtil.primeiro(inf, "emit");
        org.w3c.dom.Element dest = XmlUtil.primeiro(inf, "dest");
        org.w3c.dom.Element tot = XmlUtil.primeiro(inf, "ICMSTot");
        org.w3c.dom.Element transp = XmlUtil.primeiro(inf, "transp");
        org.w3c.dom.Element prot = XmlUtil.primeiro(d, "infProt");
        String nProt = prot == null ? "" : XmlUtil.texto(prot, "nProt");
        boolean homologacao = "2".equals(XmlUtil.texto(ide, "tpAmb"));
        boolean previa = nProt.isEmpty();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 20, 20, 20, 20);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        final String tarja = previa ? "PRÉ-VISUALIZAÇÃO - SEM VALOR FISCAL" : homologacao ? "SEM VALOR FISCAL - HOMOLOGAÇÃO" : null;
        w.setPageEvent(new PdfPageEventHelper() {
            @Override public void onEndPage(PdfWriter writer, Document document) {
                if (tarja == null) return;
                PdfContentByte cb = writer.getDirectContentUnder();
                Font f = new Font(Font.FontFamily.HELVETICA, 36, Font.BOLD, new BaseColor(220, 220, 220));
                ColumnText.showTextAligned(cb, Element.ALIGN_CENTER, new Phrase(tarja, f), 297, 421, 45);
            }
        });
        doc.addTitle("DANFE NF-e " + XmlUtil.texto(ide, "nNF"));
        doc.open();

        // ---------- Canhoto ----------
        PdfPTable canhoto = new PdfPTable(new float[]{80, 20});
        canhoto.setWidthPercentage(100);
        canhoto.addCell(campo("RECEBEMOS DE " + XmlUtil.texto(emit, "xNome") + " OS PRODUTOS CONSTANTES DA NOTA FISCAL INDICADA AO LADO",
                "DATA DE RECEBIMENTO / IDENTIFICAÇÃO E ASSINATURA DO RECEBEDOR", 2));
        canhoto.addCell(centro(new Phrase("NF-e\nNº " + numeroNota(XmlUtil.texto(ide, "nNF")) + "\nSÉRIE " + XmlUtil.texto(ide, "serie"), TIT)));
        doc.add(canhoto);
        espaco(doc);

        // ---------- Cabecalho ----------
        PdfPTable cab = new PdfPTable(new float[]{38, 17, 45});
        cab.setWidthPercentage(100);
        org.w3c.dom.Element ender = XmlUtil.primeiro(emit, "enderEmit");
        Phrase pe = new Phrase();
        pe.add(new Chunk(XmlUtil.texto(emit, "xNome") + "\n", VALB));
        pe.add(new Chunk(XmlUtil.texto(ender, "xLgr") + ", " + XmlUtil.texto(ender, "nro") + "\n"
                + XmlUtil.texto(ender, "xBairro") + " - " + cep(XmlUtil.texto(ender, "CEP")) + "\n"
                + XmlUtil.texto(ender, "xMun") + " - " + XmlUtil.texto(ender, "UF")
                + (XmlUtil.texto(ender, "fone").isEmpty() ? "" : "  Fone: " + XmlUtil.texto(ender, "fone")), VAL));
        PdfPCell ce;
        Image logo = logoEmitente();
        if (logo != null) {
            // Logo a esquerda + dados do emitente a direita, no mesmo quadro
            PdfPTable emitente = new PdfPTable(new float[]{32, 68});
            emitente.setWidthPercentage(100);
            PdfPCell cLogo = new PdfPCell(logo, true);
            cLogo.setBorder(Rectangle.NO_BORDER);
            cLogo.setPadding(2);
            cLogo.setFixedHeight(68);
            cLogo.setHorizontalAlignment(Element.ALIGN_CENTER);
            cLogo.setVerticalAlignment(Element.ALIGN_MIDDLE);
            emitente.addCell(cLogo);
            PdfPCell cTxt = new PdfPCell(pe);
            cTxt.setBorder(Rectangle.NO_BORDER);
            cTxt.setVerticalAlignment(Element.ALIGN_MIDDLE);
            cTxt.setPaddingLeft(4);
            emitente.addCell(cTxt);
            ce = new PdfPCell(emitente);
            ce.setPadding(3);
        } else {
            ce = new PdfPCell(pe);
            ce.setPadding(4);
        }
        cab.addCell(ce);
        Phrase pd = new Phrase();
        pd.add(new Chunk("DANFE\n", GRANDE));
        pd.add(new Chunk("Documento Auxiliar da\nNota Fiscal Eletrônica\n\n", PEQ));
        pd.add(new Chunk(("0".equals(XmlUtil.texto(ide, "tpNF")) ? "0 - ENTRADA" : "1 - SAÍDA") + "\n\n", VALB));
        pd.add(new Chunk("Nº " + numeroNota(XmlUtil.texto(ide, "nNF")) + "\nSÉRIE " + XmlUtil.texto(ide, "serie")
                + "\nFOLHA 1", VALB));
        cab.addCell(centro(pd));
        PdfPTable direita = new PdfPTable(1);
        Barcode128 b = new Barcode128();
        b.setCodeType(Barcode128.CODE_C);
        b.setCode(chave);
        b.setFont(null);
        b.setBarHeight(30);
        Image bar = Image.getInstance(b.createAwtImage(java.awt.Color.BLACK, java.awt.Color.WHITE), null);
        bar.scaleAbsolute(230, 32);
        PdfPCell cbar = new PdfPCell(bar);
        cbar.setHorizontalAlignment(Element.ALIGN_CENTER);
        cbar.setPadding(4);
        direita.addCell(cbar);
        direita.addCell(campo("CHAVE DE ACESSO", DanfcePdf.chaveFormatada(chave), 1));
        direita.addCell(campo("", "Consulta de autenticidade no portal nacional da NF-e www.nfe.fazenda.gov.br/portal "
                + "ou no site da Sefaz Autorizadora", 1));
        PdfPCell cd = new PdfPCell(direita);
        cd.setPadding(0);
        cab.addCell(cd);
        doc.add(cab);

        PdfPTable nat = new PdfPTable(new float[]{55, 45});
        nat.setWidthPercentage(100);
        nat.addCell(campo("NATUREZA DA OPERAÇÃO", XmlUtil.texto(ide, "natOp"), 1));
        nat.addCell(campo("PROTOCOLO DE AUTORIZAÇÃO DE USO", previa ? "(não autorizada)"
                : nProt + " - " + DanfcePdf.dataAutorizacao(XmlUtil.texto(prot, "dhRecbto")), 1));
        doc.add(nat);
        PdfPTable ies = new PdfPTable(3);
        ies.setWidthPercentage(100);
        ies.addCell(campo("INSCRIÇÃO ESTADUAL", XmlUtil.texto(emit, "IE"), 1));
        ies.addCell(campo("INSC. ESTADUAL DO SUBST. TRIB.", XmlUtil.texto(emit, "IEST"), 1));
        ies.addCell(campo("CNPJ", DanfcePdf.cnpj(XmlUtil.texto(emit, "CNPJ")), 1));
        doc.add(ies);

        // ---------- Destinatario ----------
        titulo(doc, "DESTINATÁRIO / REMETENTE");
        org.w3c.dom.Element endD = XmlUtil.primeiro(dest, "enderDest");
        PdfPTable d1 = new PdfPTable(new float[]{55, 27, 18});
        d1.setWidthPercentage(100);
        String docDest = XmlUtil.texto(dest, "CNPJ").isEmpty() ? cpfFormat(XmlUtil.texto(dest, "CPF")) : DanfcePdf.cnpj(XmlUtil.texto(dest, "CNPJ"));
        d1.addCell(campo("NOME / RAZÃO SOCIAL", XmlUtil.texto(dest, "xNome"), 1));
        d1.addCell(campo("CNPJ / CPF", docDest, 1));
        d1.addCell(campo("DATA DA EMISSÃO", data(XmlUtil.texto(ide, "dhEmi")), 1));
        d1.addCell(campo("ENDEREÇO", XmlUtil.texto(endD, "xLgr") + ", " + XmlUtil.texto(endD, "nro")
                + (XmlUtil.texto(endD, "xCpl").isEmpty() ? "" : " " + XmlUtil.texto(endD, "xCpl")), 1));
        d1.addCell(campo("BAIRRO / DISTRITO", XmlUtil.texto(endD, "xBairro"), 1));
        d1.addCell(campo("CEP", cep(XmlUtil.texto(endD, "CEP")), 1));
        d1.addCell(campo("MUNICÍPIO", XmlUtil.texto(endD, "xMun"), 1));
        d1.addCell(campo("UF   /   INSCRIÇÃO ESTADUAL", XmlUtil.texto(endD, "UF") + "   " + XmlUtil.texto(dest, "IE"), 1));
        d1.addCell(campo("DATA DA SAÍDA", data(XmlUtil.texto(ide, "dhSaiEnt")), 1));
        doc.add(d1);

        // ---------- Fatura ----------
        NodeList dups = inf.getElementsByTagNameNS("*", "dup");
        if (dups.getLength() > 0) {
            titulo(doc, "FATURA / DUPLICATAS");
            PdfPTable f = new PdfPTable(4);
            f.setWidthPercentage(100);
            for (int i = 0; i < dups.getLength(); i++) {
                org.w3c.dom.Element dp = (org.w3c.dom.Element) dups.item(i);
                f.addCell(campo("Nº " + XmlUtil.texto(dp, "nDup") + "  VENC. " + dataCurta(XmlUtil.texto(dp, "dVenc")),
                        "R$ " + D2.format(new BigDecimal(XmlUtil.texto(dp, "vDup"))), 1));
            }
            int resto = (4 - dups.getLength() % 4) % 4;
            for (int i = 0; i < resto; i++) f.addCell(campo("", "", 1));
            doc.add(f);
        }

        // ---------- Calculo do imposto ----------
        titulo(doc, "CÁLCULO DO IMPOSTO");
        PdfPTable imp = new PdfPTable(6);
        imp.setWidthPercentage(100);
        imp.addCell(valor("BASE DE CÁLC. DO ICMS", tot, "vBC"));
        imp.addCell(valor("VALOR DO ICMS", tot, "vICMS"));
        imp.addCell(valor("BASE DE CÁLC. ICMS S.T.", tot, "vBCST"));
        imp.addCell(valor("VALOR DO ICMS SUBST.", tot, "vST"));
        imp.addCell(valor("VALOR DO IPI", tot, "vIPI"));
        imp.addCell(valor("VALOR TOTAL DOS PRODUTOS", tot, "vProd"));
        imp.addCell(valor("VALOR DO FRETE", tot, "vFrete"));
        imp.addCell(valor("VALOR DO SEGURO", tot, "vSeg"));
        imp.addCell(valor("DESCONTO", tot, "vDesc"));
        imp.addCell(valor("OUTRAS DESPESAS", tot, "vOutro"));
        imp.addCell(valor("IPI DEVOLVIDO", tot, "vIPIDevol"));   // NF-e de devolução de compra
        imp.addCell(valor("VALOR TOTAL DA NOTA", tot, "vNF"));
        doc.add(imp);

        // ---------- Transportador ----------
        titulo(doc, "TRANSPORTADOR / VOLUMES TRANSPORTADOS");
        org.w3c.dom.Element tr = XmlUtil.primeiro(transp, "transporta");
        org.w3c.dom.Element vol = XmlUtil.primeiro(transp, "vol");
        org.w3c.dom.Element vei = XmlUtil.primeiro(transp, "veicTransp");
        PdfPTable t1 = new PdfPTable(new float[]{34, 18, 12, 10, 26});
        t1.setWidthPercentage(100);
        t1.addCell(campo("NOME / RAZÃO SOCIAL", XmlUtil.texto(tr, "xNome"), 1));
        t1.addCell(campo("FRETE POR CONTA", frete(XmlUtil.texto(transp, "modFrete")), 1));
        t1.addCell(campo("PLACA DO VEÍCULO", XmlUtil.texto(vei, "placa"), 1));
        t1.addCell(campo("UF", XmlUtil.texto(vei, "UF"), 1));
        String docTr = XmlUtil.texto(tr, "CNPJ").isEmpty() ? cpfFormat(XmlUtil.texto(tr, "CPF")) : DanfcePdf.cnpj(XmlUtil.texto(tr, "CNPJ"));
        t1.addCell(campo("CNPJ / CPF", docTr, 1));
        doc.add(t1);
        PdfPTable t2 = new PdfPTable(new float[]{16, 16, 16, 16, 18, 18});
        t2.setWidthPercentage(100);
        t2.addCell(campo("QUANTIDADE", XmlUtil.texto(vol, "qVol"), 1));
        t2.addCell(campo("ESPÉCIE", XmlUtil.texto(vol, "esp"), 1));
        t2.addCell(campo("MARCA", XmlUtil.texto(vol, "marca"), 1));
        t2.addCell(campo("MUNICÍPIO / UF", XmlUtil.texto(tr, "xMun") + " " + XmlUtil.texto(tr, "UF"), 1));
        t2.addCell(campo("PESO BRUTO", XmlUtil.texto(vol, "pesoB"), 1));
        t2.addCell(campo("PESO LÍQUIDO", XmlUtil.texto(vol, "pesoL"), 1));
        doc.add(t2);

        // ---------- Produtos ----------
        titulo(doc, "DADOS DOS PRODUTOS / SERVIÇOS");
        PdfPTable p = new PdfPTable(LARGURAS_ITENS);
        p.setWidthPercentage(100);
        p.setHeaderRows(1);
        for (String h : new String[]{"CÓDIGO", "DESCRIÇÃO DO PRODUTO / SERVIÇO", "NCM/SH", "CST", "CFOP", "UN", "QUANT.",
                "VALOR UNIT.", "VALOR TOTAL", "VALOR ICMS"}) {
            PdfPCell h1 = new PdfPCell(new Phrase(h, ROT));
            h1.setBackgroundColor(new BaseColor(235, 235, 235));
            p.addCell(h1);
        }
        NodeList dets = inf.getElementsByTagNameNS("*", "det");
        for (int i = 0; i < dets.getLength(); i++) {
            org.w3c.dom.Element det = (org.w3c.dom.Element) dets.item(i);
            org.w3c.dom.Element prod = XmlUtil.primeiro(det, "prod");
            org.w3c.dom.Element icms = XmlUtil.primeiro(det, "ICMS");
            String cst = XmlUtil.texto(icms, "orig") + (XmlUtil.texto(icms, "CSOSN").isEmpty() ? XmlUtil.texto(icms, "CST") : XmlUtil.texto(icms, "CSOSN"));
            String desc = XmlUtil.texto(prod, "xProd");
            String adic = XmlUtil.texto(det, "infAdProd");
            if (!adic.isEmpty()) desc += "\n" + adic;
            p.addCell(item(XmlUtil.texto(prod, "cProd"), Element.ALIGN_LEFT));
            p.addCell(item(desc, Element.ALIGN_LEFT));
            p.addCell(item(XmlUtil.texto(prod, "NCM"), Element.ALIGN_CENTER));
            p.addCell(item(cst, Element.ALIGN_CENTER));
            p.addCell(item(XmlUtil.texto(prod, "CFOP"), Element.ALIGN_CENTER));
            p.addCell(item(XmlUtil.texto(prod, "uCom"), Element.ALIGN_CENTER));
            p.addCell(item(D4.format(new BigDecimal(XmlUtil.texto(prod, "qCom"))), Element.ALIGN_RIGHT));
            p.addCell(item(D4.format(new BigDecimal(XmlUtil.texto(prod, "vUnCom"))), Element.ALIGN_RIGHT));
            p.addCell(item(D2.format(new BigDecimal(XmlUtil.texto(prod, "vProd"))), Element.ALIGN_RIGHT));
            String vIcms = XmlUtil.texto(icms, "vICMS");
            p.addCell(item(vIcms.isEmpty() ? "0,00" : D2.format(new BigDecimal(vIcms)), Element.ALIGN_RIGHT));
        }

        // ---------- Dados adicionais (montado antes para medir a altura) ----------
        PdfPTable ad = new PdfPTable(new float[]{65, 35});
        ad.setWidthPercentage(100);
        String infCpl = XmlUtil.texto(inf, "infCpl");
        if (homologacao) infCpl = "EMITIDA EM AMBIENTE DE HOMOLOGAÇÃO - SEM VALOR FISCAL. " + infCpl;
        PdfPCell a1 = campo("INFORMAÇÕES COMPLEMENTARES", infCpl, 1);
        a1.setMinimumHeight(70);
        ad.addCell(a1);
        ad.addCell(campo("RESERVADO AO FISCO", XmlUtil.texto(inf, "infAdFisco"), 1));

        // ---------- Ocupa a folha A4 inteira ----------
        // Depois dos itens, a grade continua (linhas verticais das colunas) ate o "Dados adicionais"
        // ficar no rodape da ULTIMA pagina, como no DANFE padrao. Vale para 1 ou mais paginas.
        float largura = doc.right() - doc.left();
        p.setTotalWidth(largura);
        p.setLockedWidth(true);
        doc.add(p);
        ad.setTotalWidth(largura);
        ad.setLockedWidth(true);
        PdfPTable tituloAd = tabelaTitulo("DADOS ADICIONAIS");
        tituloAd.setTotalWidth(largura);
        tituloAd.setLockedWidth(true);
        float sobra = w.getVerticalPosition(true) - doc.bottom()
                - tituloAd.getTotalHeight() - tituloAd.getSpacingBefore() - ad.getTotalHeight() - 3;
        if (sobra > 4) {
            PdfPTable grade = new PdfPTable(LARGURAS_ITENS);
            grade.setTotalWidth(largura);
            grade.setLockedWidth(true);
            for (int i = 0; i < LARGURAS_ITENS.length; i++) {
                PdfPCell vazio = new PdfPCell(new Phrase(" ", PEQ));
                vazio.setFixedHeight(sobra);
                vazio.setBorderWidthTop(0);
                grade.addCell(vazio);
            }
            doc.add(grade);
        }
        doc.add(tituloAd);
        doc.add(ad);

        doc.close();
        return out.toByteArray();
    }

    // ------------------------------------------------------------------

    private static PdfPCell campo(String rotulo, String valor, int linhas) {
        Phrase ph = new Phrase();
        if (rotulo != null && !rotulo.isEmpty()) ph.add(new Chunk(rotulo + "\n", ROT));
        ph.add(new Chunk(valor == null ? "" : valor, VAL));
        PdfPCell c = new PdfPCell(ph);
        c.setPadding(2);
        c.setPaddingTop(1);
        c.setMinimumHeight(linhas * 18f);
        return c;
    }

    private static PdfPCell valor(String rotulo, org.w3c.dom.Element tot, String tag) {
        String v = XmlUtil.texto(tot, tag);
        PdfPCell c = campo(rotulo, v.isEmpty() ? "0,00" : D2.format(new BigDecimal(v)), 1);
        c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        return c;
    }

    private static PdfPCell item(String texto, int alinhamento) {
        PdfPCell c = new PdfPCell(new Phrase(texto, PEQ));
        c.setHorizontalAlignment(alinhamento);
        c.setPadding(2);
        c.setBorderWidthTop(0);
        return c;
    }

    private static PdfPCell centro(Phrase p) {
        PdfPCell c = new PdfPCell(p);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        c.setVerticalAlignment(Element.ALIGN_MIDDLE);
        c.setPadding(4);
        return c;
    }

    private static void titulo(Document doc, String t) throws Exception {
        doc.add(tabelaTitulo(t));
    }

    private static PdfPTable tabelaTitulo(String t) {
        PdfPTable x = new PdfPTable(1);
        x.setWidthPercentage(100);
        x.setSpacingBefore(3);
        PdfPCell c = new PdfPCell(new Phrase(t, TIT));
        c.setBorder(Rectangle.NO_BORDER);
        c.setPadding(1);
        x.addCell(c);
        return x;
    }

    private static void espaco(Document doc) throws Exception {
        PdfPTable x = new PdfPTable(1);
        x.setWidthPercentage(100);
        PdfPCell c = new PdfPCell(new Phrase(" ", PEQ));
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderWidthBottom(0.5f);
        x.addCell(c);
        x.setSpacingAfter(6);
        doc.add(x);
    }

    private static String numeroNota(String n) {
        try {
            String s = String.format("%09d", Long.parseLong(n));
            return s.substring(0, 3) + "." + s.substring(3, 6) + "." + s.substring(6);
        } catch (Exception e) {
            return n;
        }
    }

    private static String data(String iso) {
        if (iso == null || iso.isEmpty()) return "";
        try {
            return OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch (Exception e) {
            return iso;
        }
    }

    private static String dataCurta(String iso) {
        try {
            return java.time.LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch (Exception e) {
            return iso;
        }
    }

    private static String cep(String c) {
        String d = ConfigFiscal.somenteNumeros(c);
        return d.length() == 8 ? d.substring(0, 5) + "-" + d.substring(5) : d;
    }

    private static String cpfFormat(String c) {
        String d = ConfigFiscal.somenteNumeros(c);
        return d.length() == 11 ? d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9) : d;
    }

    private static String frete(String mod) {
        switch (mod) {
            case "0": return "0 - EMITENTE";
            case "1": return "1 - DESTINATÁRIO";
            case "2": return "2 - TERCEIROS";
            case "3": return "3 - PRÓPRIO REMETENTE";
            case "4": return "4 - PRÓPRIO DESTINAT.";
            default: return "9 - SEM FRETE";
        }
    }
}
