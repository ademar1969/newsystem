package fiscal;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.Barcode128;
import com.itextpdf.text.pdf.BarcodeQRCode;
import com.itextpdf.text.pdf.qrcode.EncodeHintType;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import com.itextpdf.text.pdf.qrcode.ErrorCorrectionLevel;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DANFE NFC-e em PDF para bobina de 80 mm (Manual de Padroes do DANFE NFC-e), gerado pelo proprio sistema.
 * Substitui o PDF/HTML que vinha da integradora. Inclui QR Code e o codigo de barras do pedido.
 */
public final class DanfcePdf {

    private static final float LARGURA = 226.77f; // 80 mm
    private static final float MARGEM = 8f;
    private static final DecimalFormat D2 = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));
    private static final DecimalFormat D3 = new DecimalFormat("#,##0.###", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));
    private static final Font F7 = new Font(Font.FontFamily.HELVETICA, 6.5f);
    private static final Font F7B = new Font(Font.FontFamily.HELVETICA, 6.5f, Font.BOLD);
    private static final Font F8B = new Font(Font.FontFamily.HELVETICA, 8f, Font.BOLD);

    private DanfcePdf() { }

    /** Gera o PDF e grava no arquivo informado. */
    public static File gerar(CupomNfce c, File destino) throws Exception {
        Files.write(destino.toPath(), gerar(c));
        return destino;
    }

    public static byte[] gerar(CupomNfce c) throws Exception {
        ConfigFiscal.carregar();
        PdfPTable t = conteudo(c);
        t.setTotalWidth(LARGURA - 2 * MARGEM);
        t.setLockedWidth(true);
        float altura = t.getTotalHeight() + 2 * MARGEM;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(new Rectangle(LARGURA, Math.max(altura, 200f)), MARGEM, MARGEM, MARGEM, MARGEM);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        doc.addTitle("DANFE NFC-e " + c.numero);
        doc.open();
        t.writeSelectedRows(0, -1, MARGEM, Math.max(altura, 200f) - MARGEM, w.getDirectContent());
        doc.close();
        return out.toByteArray();
    }

    /**
     * Mesmo DANFCE em folha A4 (para quem nao tem termica ou quer o cupom em papel comum):
     * o conteudo do cupom de 80 mm e ampliado e centralizado no alto da folha.
     */
    public static File gerarA4(CupomNfce c, File destino) throws Exception {
        ConfigFiscal.carregar();
        PdfPTable t = conteudo(c);
        float largura = LARGURA - 2 * MARGEM;
        t.setTotalWidth(largura);
        t.setLockedWidth(true);
        float altura = t.getTotalHeight();

        Rectangle folha = com.itextpdf.text.PageSize.A4;
        float m = 36f;
        // amplia ate 1,7x, mas sempre cabendo inteiro na folha
        float escala = Math.min(1.7f, Math.min((folha.getWidth() - 2 * m) / largura, (folha.getHeight() - 2 * m) / altura));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(folha, m, m, m, m);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        doc.addTitle("DANFE NFC-e " + c.numero);
        doc.open();
        com.itextpdf.text.pdf.PdfContentByte cb = w.getDirectContent();
        com.itextpdf.text.pdf.PdfTemplate modelo = cb.createTemplate(largura, altura);
        t.writeSelectedRows(0, -1, 0, altura, modelo);
        float x = (folha.getWidth() - largura * escala) / 2;
        float y = folha.getHeight() - m - altura * escala;
        cb.addTemplate(modelo, escala, 0, 0, escala, x, y);
        doc.close();
        Files.write(destino.toPath(), out.toByteArray());
        return destino;
    }

    private static PdfPTable conteudo(CupomNfce c) throws Exception {
        boolean homologacao = "2".equals(c.ambiente);
        PdfPTable t = new PdfPTable(1);

        // Divisao I - emitente
        centro(t, ConfigFiscal.NOME_EMITENTE, F8B);
        centro(t, "CNPJ " + cnpj(ConfigFiscal.CNPJ_EMITENTE) + "   IE " + ConfigFiscal.IE_EMITENTE, F7);
        centro(t, (ConfigFiscal.ENDERECO + ", " + (ConfigFiscal.NRO.isEmpty() ? "S/N" : ConfigFiscal.NRO) + " - "
                + ConfigFiscal.BAIRRO + " - " + ConfigFiscal.MUNICIPIO + "/" + ConfigFiscal.UF), F7);
        linha(t);
        // Divisao II
        centro(t, "Documento Auxiliar da Nota Fiscal de Consumidor Eletrônica", F7B);
        if (c.segundaVia) centro(t, "2ª VIA", F7B);
        linha(t);

        // Divisao III - itens
        PdfPTable itens = new PdfPTable(new float[]{14, 40, 11, 7, 13, 15});
        itens.setWidthPercentage(100);
        for (String h : new String[]{"Cód", "Descrição", "Qtde", "UN", "Vl Unit", "Vl Total"}) itens.addCell(cel(h, F7B, Element.ALIGN_LEFT));
        int n = 0;
        for (CupomNfce.Item it : c.itens) {
            n++;
            itens.addCell(cel(it.codigo, F7, Element.ALIGN_LEFT));
            itens.addCell(cel(n == 1 && homologacao ? "NOTA FISCAL EMITIDA EM AMBIENTE DE HOMOLOGACAO - SEM VALOR FISCAL" : it.descricao,
                    F7, Element.ALIGN_LEFT));
            itens.addCell(cel(D3.format(it.quantidade), F7, Element.ALIGN_RIGHT));
            itens.addCell(cel(it.unidade, F7, Element.ALIGN_LEFT));
            itens.addCell(cel(D2.format(it.valorUnitario), F7, Element.ALIGN_RIGHT));
            itens.addCell(cel(D2.format(it.valorTotal), F7, Element.ALIGN_RIGHT));
        }
        PdfPCell ci = new PdfPCell(itens);
        ci.setBorder(Rectangle.NO_BORDER);
        t.addCell(ci);
        linha(t);

        // Divisao IV - totais e pagamento
        par(t, "Qtde. total de itens", String.valueOf(c.itens.size()), F7);
        if (c.desconto().signum() > 0) {   // 1.32.0: desconto nos itens
            par(t, "Valor total R$", D2.format(c.totalBruto()), F7);
            par(t, "Desconto R$", "-" + D2.format(c.desconto()), F7);
            par(t, "Valor a pagar R$", D2.format(c.total), F8B);
        } else {
            par(t, "Valor total R$", D2.format(c.total), F8B);
        }
        par(t, "FORMA PAGAMENTO", "VALOR PAGO R$", F7B);
        par(t, c.formaPagamento, D2.format(c.valorPago == null || c.valorPago.signum() == 0 ? c.total : c.valorPago), F7);
        if (c.troco != null && c.troco.signum() > 0) par(t, "Troco R$", D2.format(c.troco), F7);
        linha(t);

        // Divisao V - consulta pela chave
        centro(t, "Consulte pela Chave de Acesso em", F7B);
        centro(t, c.urlConsulta == null || c.urlConsulta.isEmpty() ? QrCodeNfce.urlConsulta(c.ambiente) : c.urlConsulta, F7);
        centro(t, chaveFormatada(c.chave), F7);
        linha(t);

        // Divisao VI - consumidor
        String doc = c.cpfCnpj == null ? "" : c.cpfCnpj;
        if (doc.isEmpty()) centro(t, "CONSUMIDOR NÃO IDENTIFICADO", F7B);
        else centro(t, "CONSUMIDOR " + (doc.length() == 14 ? "CNPJ " + cnpj(doc) : "CPF " + cpf(doc))
                + (c.nomeCliente == null || c.nomeCliente.isEmpty() ? "" : " - " + c.nomeCliente), F7B);
        linha(t);

        // Divisao VII - identificacao e protocolo
        centro(t, "NFC-e nº " + String.format("%09d", c.numero) + "  Série " + String.format("%03d", c.serie) + "  "
                + c.dataEmissao.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")), F7B);
        centro(t, "Protocolo de autorização: " + c.protocolo, F7);
        if (c.dataAutorizacao != null && !c.dataAutorizacao.isEmpty()) {
            centro(t, "Data de autorização: " + dataAutorizacao(c.dataAutorizacao), F7);
        }
        if (homologacao) centro(t, "EMITIDA EM AMBIENTE DE HOMOLOGAÇÃO - SEM VALOR FISCAL", F7B);

        // QR Code
        if (c.urlQrCode != null && !c.urlQrCode.isEmpty()) {
            Map<EncodeHintType, Object> dicas = new HashMap<>();
            dicas.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            Image qr = new BarcodeQRCode(c.urlQrCode, 120, 120, dicas).getImage();
            qr.scaleAbsolute(110, 110);
            PdfPCell cq = new PdfPCell(qr);
            cq.setBorder(Rectangle.NO_BORDER);
            cq.setHorizontalAlignment(Element.ALIGN_CENTER);
            cq.setPadding(4);
            t.addCell(cq);
        }
        if (c.tributos != null && !c.tributos.isEmpty()) {
            centro(t, "Tributos totais incidentes (Lei Federal 12.741/2012): R$ " + c.tributos, F7);
        }

        // Codigo de barras do pedido
        if (c.idPedido > 0) {
            linha(t);
            Barcode128 b = new Barcode128();
            b.setCode(String.valueOf(c.idPedido));
            b.setBarHeight(22);
            b.setX(0.9f);
            b.setFont(null);
            Image img = Image.getInstance(b.createAwtImage(java.awt.Color.BLACK, java.awt.Color.WHITE), null);
            img.scaleAbsolute(Math.min(150f, img.getWidth() * 1.2f), 26f);
            PdfPCell cb = new PdfPCell(img);
            cb.setBorder(Rectangle.NO_BORDER);
            cb.setHorizontalAlignment(Element.ALIGN_CENTER);
            cb.setPaddingTop(3);
            t.addCell(cb);
            centro(t, "PEDIDO " + c.idPedido, F7B);
        }
        return t;
    }

    // ------------------------------------------------------------------

    private static void centro(PdfPTable t, String texto, Font f) {
        PdfPCell c = new PdfPCell(new Phrase(texto == null ? "" : texto, f));
        c.setBorder(Rectangle.NO_BORDER);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        c.setPadding(1);
        t.addCell(c);
    }

    private static void par(PdfPTable t, String esquerda, String direita, Font f) {
        PdfPTable p = new PdfPTable(2);
        p.setWidthPercentage(100);
        p.addCell(cel(esquerda, f, Element.ALIGN_LEFT));
        p.addCell(cel(direita, f, Element.ALIGN_RIGHT));
        PdfPCell c = new PdfPCell(p);
        c.setBorder(Rectangle.NO_BORDER);
        t.addCell(c);
    }

    private static void linha(PdfPTable t) {
        PdfPCell c = new PdfPCell(new Paragraph(" ", new Font(Font.FontFamily.HELVETICA, 2)));
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderWidthBottom(0.5f);
        c.setBorderColorBottom(BaseColor.GRAY);
        c.setPaddingBottom(2);
        t.addCell(c);
    }

    private static PdfPCell cel(String texto, Font f, int alinhamento) {
        PdfPCell c = new PdfPCell(new Phrase(texto == null ? "" : texto, f));
        c.setBorder(Rectangle.NO_BORDER);
        c.setHorizontalAlignment(alinhamento);
        c.setPadding(1);
        return c;
    }

    static String chaveFormatada(String chave) {
        if (chave == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < chave.length(); i++) {
            if (i > 0 && i % 4 == 0) b.append(' ');
            b.append(chave.charAt(i));
        }
        return b.toString();
    }

    static String cnpj(String c) {
        String d = ConfigFiscal.somenteNumeros(c);
        if (d.length() != 14) return c == null ? "" : c;
        return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12) + "-" + d.substring(12);
    }

    /** CPF mascarado no DANFE NFC-e (XXX.456.789-XX). */
    static String cpf(String c) {
        String d = ConfigFiscal.somenteNumeros(c);
        if (d.length() != 11) return c == null ? "" : c;
        return "XXX." + d.substring(3, 6) + "." + d.substring(6, 9) + "-XX";
    }

    static String dataAutorizacao(String iso) {
        try {
            return OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        } catch (Exception e) {
            return iso;
        }
    }

    static String moeda(BigDecimal v) {
        return D2.format(v == null ? BigDecimal.ZERO : v);
    }

    /** Dados do cupom a partir do XML autorizado (nfeProc), para gerar a 2a via. */
    public static CupomNfce cupomDoXml(String xml) throws Exception {
        org.w3c.dom.Document d = servico.XmlUtil.parse(xml);
        org.w3c.dom.Element inf = servico.XmlUtil.primeiro(d, "infNFe");
        org.w3c.dom.Element ide = servico.XmlUtil.primeiro(inf, "ide");
        org.w3c.dom.Element dest = servico.XmlUtil.primeiro(inf, "dest");
        org.w3c.dom.Element prot = servico.XmlUtil.primeiro(d, "infProt");
        CupomNfce c = new CupomNfce();
        c.chave = inf.getAttribute("Id").replace("NFe", "");
        c.numero = Integer.parseInt(servico.XmlUtil.texto(ide, "nNF"));
        c.serie = Integer.parseInt(servico.XmlUtil.texto(ide, "serie"));
        c.ambiente = servico.XmlUtil.texto(ide, "tpAmb");
        try {
            c.dataEmissao = OffsetDateTime.parse(servico.XmlUtil.texto(ide, "dhEmi")).toLocalDateTime();
        } catch (Exception ignored) { }
        c.protocolo = servico.XmlUtil.texto(prot, "nProt");
        c.dataAutorizacao = servico.XmlUtil.texto(prot, "dhRecbto");
        String doc = servico.XmlUtil.texto(dest, "CPF");
        if (doc.isEmpty()) doc = servico.XmlUtil.texto(dest, "CNPJ");
        c.cpfCnpj = doc;
        c.nomeCliente = servico.XmlUtil.texto(dest, "xNome");
        org.w3c.dom.NodeList dets = inf.getElementsByTagNameNS("*", "det");
        for (int i = 0; i < dets.getLength(); i++) {
            org.w3c.dom.Element prod = servico.XmlUtil.primeiro(dets.item(i), "prod");
            CupomNfce.Item it = new CupomNfce.Item();
            it.codigo = servico.XmlUtil.texto(prod, "cProd");
            it.descricao = servico.XmlUtil.texto(prod, "xProd");
            it.unidade = servico.XmlUtil.texto(prod, "uCom");
            it.quantidade = new BigDecimal(servico.XmlUtil.texto(prod, "qCom"));
            it.valorUnitario = new BigDecimal(servico.XmlUtil.texto(prod, "vUnCom"));
            it.valorTotal = new BigDecimal(servico.XmlUtil.texto(prod, "vProd"));
            String vDesc = servico.XmlUtil.texto(prod, "vDesc");   // 1.32.0
            if (vDesc != null && !vDesc.trim().isEmpty()) it.desconto = new BigDecimal(vDesc.trim());
            c.itens.add(it);
        }
        c.total = new BigDecimal(servico.XmlUtil.texto(servico.XmlUtil.primeiro(inf, "ICMSTot"), "vNF"));
        c.valorPago = c.total;
        c.formaPagamento = formaPagamento(servico.XmlUtil.texto(servico.XmlUtil.primeiro(inf, "detPag"), "tPag"));
        c.urlQrCode = servico.XmlUtil.texto(d, "qrCode");
        c.urlConsulta = servico.XmlUtil.texto(d, "urlChave");
        return c;
    }

    static String formaPagamento(String tPag) {
        switch (tPag) {
            case "01": return "DINHEIRO";
            case "03": return "CARTAO CREDITO";
            case "04": return "CARTAO DEBITO";
            case "05": return "CREDIARIO";
            case "17": return "PIX";
            default: return "OUTROS";
        }
    }
}
