package relatoriovendas;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.BaseFont;
import com.itextpdf.text.pdf.PdfContentByte;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPCellEvent;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 1.31.0: Relatorio de Fechamento de Caixa (A4, iText 5) de um dia.
 *
 * So desenha: quem chama monta os {@link Dados} (vendas do dia NAO canceladas, cancelados, empresa...).
 * O mesmo arquivo serve ao NewSystem (menu Relatorios e App de Vendas) e ao VendasNFe (copia em vendasnfe.relatorio,
 * so muda o pacote): manter os dois iguais.
 *
 * Secoes: cartoes (total, crediario, subtotal a vista, ticket medio), 1. resumo, 2. a vista por forma,
 * 3. movimento por caixa, 4. conferencia de dinheiro em gaveta, 5. vendas no crediario, 6. ocorrencias,
 * 7. vendas a vista por hora, 8. indicadores e assinaturas.
 */
public class FechamentoCaixaPdf {

    // =====================================================================
    // DADOS (preenchidos por quem chama)
    // =====================================================================

    public static class Empresa {
        public String fantasia = "", razao = "", cnpj = "", ie = "", endereco = "";
    }

    public static class Venda {
        public long pedido;
        public LocalDateTime dataHora;
        public String cliente = "";
        /** Grupo da secao 3 (ex.: "Caixa 3", "App de vendas (sem caixa)"). */
        public String grupo = "";
        /** Ordem do grupo na secao 3 (numero do caixa; sem caixa = Integer.MAX_VALUE). */
        public int grupoOrdem;
        /** true = tem gaveta (entra na conferencia de dinheiro mesmo sem venda em dinheiro). */
        public boolean gaveta;
        /** Origem curta na secao 5 (ex.: "App", "Caixa 3"). */
        public String origem = "";
        public String vendedor = "";
        public String forma = "";
        public boolean crediario;
        public BigDecimal valor = BigDecimal.ZERO;
    }

    public static class Ocorrencia {
        public String titulo = "", texto = "";

        public Ocorrencia() { }

        public Ocorrencia(String titulo, String texto) {
            this.titulo = titulo;
            this.texto = texto;
        }
    }

    public static class Dados {
        public Empresa empresa = new Empresa();
        public LocalDate data = LocalDate.now();
        public LocalDateTime emissao = LocalDateTime.now();
        public String sistema = "NewSystem";
        public String usuario = "";
        public final List<Venda> vendas = new ArrayList<>();
        public final List<Ocorrencia> ocorrencias = new ArrayList<>();
        /** Vendas do dia canceladas (indicador). */
        public int canceladosQtd;
        public BigDecimal canceladosValor = BigDecimal.ZERO;
        /** NF-e modelo 55 autorizadas no dia (null = nao mostra o indicador). */
        public Integer nfeAtivas;
        /** Observacoes abaixo da conferencia de dinheiro (situacao dos caixas, suprimento...). */
        public final List<String> notasGaveta = new ArrayList<>();
        /** Titulo da 1a coluna da secao 3 (VendasNFe: "OPERADOR"). */
        public String rotuloGrupo = "CAIXA";
        /** Titulo da secao 3 (VendasNFe: "MOVIMENTO POR OPERADOR"). */
        public String tituloSecao3 = "MOVIMENTO POR CAIXA";
    }

    // =====================================================================
    // FORMAS
    // =====================================================================

    public static final String CREDIARIO = "CREDIARIO", DINHEIRO = "DINHEIRO", PIX = "PIX", DEBITO = "DEBITO",
            CREDITO = "CREDITO", OUTRAS = "OUTRAS";
    private static final String[] FORMAS_VISTA = {DINHEIRO, PIX, DEBITO, CREDITO, OUTRAS};

    /** Classifica a forma gravada na venda (mesma regra do Resumo de Vendas Diarias). */
    public static String classificar(String forma, boolean crediario) {
        String f = forma == null ? "" : forma.toUpperCase(Locale.ROOT);
        if (crediario || f.contains("CREDIARIO") || f.contains("CREDIÁRIO") || f.contains("FIADO")) return CREDIARIO;
        if (f.contains("DINHEIRO")) return DINHEIRO;
        if (f.contains("PIX")) return PIX;
        if (f.contains("DEBITO") || f.contains("DÉBITO")) return DEBITO;
        if (f.contains("CREDITO") || f.contains("CRÉDITO")) return CREDITO;
        return OUTRAS;
    }

    private static String nomeForma(String k) {
        switch (k) {
            case DINHEIRO: return "Dinheiro";
            case PIX: return "PIX";
            case DEBITO: return "Cartão de débito";
            case CREDITO: return "Cartão de crédito";
            case CREDIARIO: return "Crediário";
            default: return "Outras formas";
        }
    }

    // =====================================================================
    // ESTILO
    // =====================================================================

    private static final BaseColor AZUL = new BaseColor(26, 74, 122);
    private static final BaseColor AZUL_ESC = new BaseColor(20, 58, 98);
    private static final BaseColor CAB = new BaseColor(237, 241, 246);
    private static final BaseColor LINHA = new BaseColor(218, 224, 232);
    private static final BaseColor BORDA_CARTAO = new BaseColor(214, 221, 230);
    private static final BaseColor BARRA_FUNDO = new BaseColor(226, 231, 238);
    private static final BaseColor CINZA = new BaseColor(100, 108, 118);
    private static final BaseColor TEXTO = new BaseColor(34, 38, 44);
    private static final BaseColor VERMELHO = new BaseColor(200, 40, 40);
    private static final BaseColor LARANJA = new BaseColor(178, 84, 0);
    private static final BaseColor LARANJA_BORDA = new BaseColor(230, 120, 20);
    private static final BaseColor AMARELO = new BaseColor(255, 248, 225);
    private static final BaseColor TOTAL_FUNDO = new BaseColor(246, 248, 251);

    private final Font fNomeEmp, fEmp, fTitulo, fPilula, fEmissao, fSecao, fCab, fTxt, fTxtB, fTxtVerm, fCartaoRot,
            fCartaoVal, fCartaoSub, fCartaoRotB, fCartaoValB, fCartaoSubB, fBandaB, fNota, fOcoTit, fOcoTxt, fRodape, fAssin;

    private FechamentoCaixaPdf() throws Exception {
        BaseFont h = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        BaseFont hb = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        fNomeEmp = new Font(hb, 15, Font.NORMAL, AZUL);
        fEmp = new Font(h, 7.5f, Font.NORMAL, CINZA);
        fTitulo = new Font(hb, 12.5f, Font.NORMAL, TEXTO);
        fPilula = new Font(hb, 9, Font.NORMAL, BaseColor.WHITE);
        fEmissao = new Font(h, 8, Font.NORMAL, CINZA);
        fSecao = new Font(hb, 9.5f, Font.NORMAL, AZUL);
        fCab = new Font(hb, 7, Font.NORMAL, AZUL);
        fTxt = new Font(h, 8.5f, Font.NORMAL, TEXTO);
        fTxtB = new Font(hb, 8.5f, Font.NORMAL, TEXTO);
        fTxtVerm = new Font(h, 8.5f, Font.NORMAL, VERMELHO);
        fCartaoRot = new Font(h, 7, Font.NORMAL, CINZA);
        fCartaoVal = new Font(hb, 13, Font.NORMAL, TEXTO);
        fCartaoSub = new Font(h, 7, Font.NORMAL, CINZA);
        fCartaoRotB = new Font(h, 7, Font.NORMAL, new BaseColor(210, 225, 240));
        fCartaoValB = new Font(hb, 13, Font.NORMAL, BaseColor.WHITE);
        fCartaoSubB = new Font(h, 7, Font.NORMAL, new BaseColor(210, 225, 240));
        fBandaB = new Font(hb, 10.5f, Font.NORMAL, BaseColor.WHITE);
        fNota = new Font(h, 7, Font.NORMAL, CINZA);
        fOcoTit = new Font(hb, 8.5f, Font.NORMAL, LARANJA);
        fOcoTxt = new Font(h, 8.5f, Font.NORMAL, TEXTO);
        fRodape = new Font(h, 6.5f, Font.NORMAL, new BaseColor(150, 155, 162));
        fAssin = new Font(h, 8, Font.NORMAL, CINZA);
    }

    // =====================================================================
    // CONTAS
    // =====================================================================

    private static final class Soma {
        int qtd;
        BigDecimal valor = BigDecimal.ZERO;

        void add(BigDecimal v) {
            qtd++;
            valor = valor.add(v);
        }
    }

    private static final class Grupo {
        String nome;
        int ordem;
        boolean gaveta;
        int vendas;
        final Map<String, Soma> formas = new LinkedHashMap<>();
        BigDecimal vista = BigDecimal.ZERO, cred = BigDecimal.ZERO, total = BigDecimal.ZERO;

        Soma forma(String k) {
            Soma s = formas.get(k);
            if (s == null) { s = new Soma(); formas.put(k, s); }
            return s;
        }
    }

    // =====================================================================
    // GERAR
    // =====================================================================

    /** Gera o PDF em memoria. */
    public static byte[] gerar(Dados d) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new FechamentoCaixaPdf().escrever(d, out);
        return out.toByteArray();
    }

    private void escrever(Dados d, java.io.OutputStream out) throws Exception {
        // ---- contas
        Soma total = new Soma(), cred = new Soma(), vista = new Soma();
        Map<String, Soma> porForma = new LinkedHashMap<>();
        Map<String, Grupo> grupos = new LinkedHashMap<>();
        TreeMap<Integer, Soma> porHora = new TreeMap<>();
        List<Venda> crediarios = new ArrayList<>();
        BigDecimal maiorVista = BigDecimal.ZERO;
        LocalDateTime primeira = null, ultima = null;
        List<Venda> ordenadas = new ArrayList<>(d.vendas);
        Collections.sort(ordenadas, (a, b) -> {
            int c = a.dataHora == null || b.dataHora == null ? 0 : a.dataHora.compareTo(b.dataHora);
            return c != 0 ? c : Long.compare(a.pedido, b.pedido);
        });
        for (Venda v : ordenadas) {
            BigDecimal val = v.valor == null ? BigDecimal.ZERO : v.valor;
            String k = classificar(v.forma, v.crediario);
            total.add(val);
            String gk = v.grupoOrdem + "|" + v.grupo;
            Grupo g = grupos.get(gk);
            if (g == null) {
                g = new Grupo();
                g.nome = v.grupo;
                g.ordem = v.grupoOrdem;
                grupos.put(gk, g);
            }
            g.gaveta |= v.gaveta;
            g.vendas++;
            g.total = g.total.add(val);
            if (CREDIARIO.equals(k)) {
                cred.add(val);
                g.cred = g.cred.add(val);
                crediarios.add(v);
                continue;
            }
            vista.add(val);
            g.vista = g.vista.add(val);
            g.forma(k).add(val);
            Soma f = porForma.get(k);
            if (f == null) { f = new Soma(); porForma.put(k, f); }
            f.add(val);
            if (val.compareTo(maiorVista) > 0) maiorVista = val;
            if (v.dataHora != null) {
                if (primeira == null) primeira = v.dataHora;
                ultima = v.dataHora;
                Soma h = porHora.get(v.dataHora.getHour());
                if (h == null) { h = new Soma(); porHora.put(v.dataHora.getHour(), h); }
                h.add(val);
            }
        }
        List<Grupo> listaGrupos = new ArrayList<>(grupos.values());
        Collections.sort(listaGrupos, (a, b) -> a.ordem != b.ordem ? Integer.compare(a.ordem, b.ordem) : a.nome.compareTo(b.nome));
        List<Map.Entry<String, Soma>> formasOrd = new ArrayList<>(porForma.entrySet());
        Collections.sort(formasOrd, (a, b) -> b.getValue().valor.compareTo(a.getValue().valor));
        boolean temOutras = porForma.containsKey(OUTRAS);

        Document doc = new Document(PageSize.A4, 34, 34, 30, 30);
        PdfWriter.getInstance(doc, out);
        doc.addTitle("Relatório de Fechamento de Caixa - " + d.data.format(DIA));
        doc.addCreator(d.sistema);
        doc.open();

        // ---- cabecalho
        doc.add(cabecalho(d));

        // ---- cartoes
        PdfPTable cartoes = new PdfPTable(new float[]{1, 1, 1, 1});
        cartoes.setWidthPercentage(100);
        cartoes.setSpacingBefore(10);
        cartoes.addCell(cartao("TOTAL DO DIA", rs(total.valor), total.qtd + (total.qtd == 1 ? " venda" : " vendas"), false));
        cartoes.addCell(cartao("(–) CREDIÁRIO", rs(cred.valor), cred.qtd + (cred.qtd == 1 ? " venda a prazo" : " vendas a prazo"), false));
        cartoes.addCell(cartao("SUBTOTAL À VISTA", rs(vista.valor), vista.qtd + (vista.qtd == 1 ? " venda" : " vendas"), true));
        cartoes.addCell(cartao("TICKET MÉDIO À VISTA", rs(media(vista)), "maior venda " + rs(maiorVista), false));
        doc.add(cartoes);

        // ---- 1. resumo
        PdfPTable s1 = secao("1. RESUMO DO CAIXA");
        PdfPTable t1 = tabela(new float[]{6, 1.4f, 2.2f});
        cab(t1, "DESCRIÇÃO", "QTD.", "VALOR");
        linha(t1, fTxt, new String[]{"Total das vendas do dia", String.valueOf(total.qtd), rs(total.valor)}, false, false);
        linha(t1, fTxtVerm, new String[]{"(–) Vendas no crediário (a receber)", String.valueOf(cred.qtd), "– " + rs(cred.valor)}, false, false);
        for (String s : new String[]{"SUBTOTAL RECEBIDO À VISTA", String.valueOf(vista.qtd), rs(vista.valor)}) {
            PdfPCell c = cel(s, fBandaB, t1.size() == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            c.setBackgroundColor(AZUL_ESC);
            c.setPaddingTop(5);
            c.setPaddingBottom(6);
            c.setBorder(Rectangle.NO_BORDER);
            t1.addCell(c);
        }
        alinharUltimaLinha(t1);
        doc.add(bloco(s1, t1, nota("Pedidos cancelados não entram em nenhum dos valores acima (ver seção 6).")));

        // ---- 2. a vista por forma
        PdfPTable s2 = secao("2. SUBTOTAL À VISTA POR FORMA DE PAGAMENTO");
        PdfPTable t2 = tabela(new float[]{3.2f, 1.1f, 1.8f, 1.0f, 3.4f});
        cab(t2, "FORMA DE PAGAMENTO", "QTD.", "VALOR", "%", "PARTICIPAÇÃO");
        t2.getRow(0).getCells()[4].setHorizontalAlignment(Element.ALIGN_LEFT);
        if (formasOrd.isEmpty()) vazio(t2, "Nenhuma venda à vista no dia.");
        for (Map.Entry<String, Soma> e : formasOrd) {
            BigDecimal p = pct(e.getValue().valor, vista.valor);
            linha(t2, fTxt, new String[]{nomeForma(e.getKey()), String.valueOf(e.getValue().qtd), rs(e.getValue().valor), pctTxt(p), null},
                    false, false);
            t2.getRow(t2.size() - 1).getCells()[4].setCellEvent(new Barra(p.doubleValue() / 100.0));
        }
        linha(t2, fTxtB, new String[]{"Subtotal à vista", String.valueOf(vista.qtd), rs(vista.valor), vista.qtd == 0 ? "–" : "100%", ""}, true, false);
        doc.add(bloco(s2, t2, temOutras ? nota("Outras formas: troca, boleto, cartão sem tipo e demais formas que não são dinheiro, PIX ou cartão de débito/crédito.") : null));

        // ---- 3. movimento por caixa
        PdfPTable s3 = secao("3. " + d.tituloSecao3);
        List<String> cols = new ArrayList<>();
        Collections.addAll(cols, DINHEIRO, PIX, DEBITO, CREDITO);
        if (temOutras) cols.add(OUTRAS);
        float[] larg3 = new float[4 + cols.size() + 1];
        larg3[0] = 2.3f;
        larg3[1] = 1.1f;
        for (int i = 0; i < cols.size(); i++) larg3[2 + i] = 1.25f;
        larg3[2 + cols.size()] = 1.5f;
        larg3[3 + cols.size()] = 1.35f;
        larg3[4 + cols.size()] = 1.4f;
        PdfPTable t3 = tabela(larg3);
        List<String> cab3 = new ArrayList<>();
        cab3.add(d.rotuloGrupo);
        cab3.add("VENDAS");
        for (String k : cols) cab3.add(k.equals(DEBITO) ? "DÉBITO" : k.equals(CREDITO) ? "CRÉDITO" : k);
        cab3.add("SUBTOTAL À VISTA");
        cab3.add("CREDIÁRIO");
        cab3.add("TOTAL");
        cab(t3, cab3.toArray(new String[0]));
        if (listaGrupos.isEmpty()) vazio(t3, "Nenhuma venda no dia.");
        Grupo soma = new Grupo();
        for (Grupo g : listaGrupos) {
            List<String> l = new ArrayList<>();
            l.add(g.nome);
            l.add(String.valueOf(g.vendas));
            for (String k : cols) {
                Soma s = g.formas.get(k);
                l.add(s == null ? "–" : num(s.valor));
                soma.forma(k).valor = soma.forma(k).valor.add(s == null ? BigDecimal.ZERO : s.valor);
            }
            l.add(num(g.vista));
            l.add(g.cred.signum() == 0 ? "–" : num(g.cred));
            l.add(num(g.total));
            linha(t3, fTxt, l.toArray(new String[0]), false, false);
            t3.getRow(t3.size() - 1).getCells()[2 + cols.size()].setPhrase(new Phrase(num(g.vista), fTxtB));
        }
        List<String> lt = new ArrayList<>();
        lt.add("Total");
        lt.add(String.valueOf(total.qtd));
        for (String k : cols) lt.add(num(soma.forma(k).valor));
        lt.add(num(vista.valor));
        lt.add(num(cred.valor));
        lt.add(num(total.valor));
        linha(t3, fTxtB, lt.toArray(new String[0]), true, false);
        doc.add(bloco(s3, t3, nota("Valores em R$.")));

        // ---- 4. conferencia de dinheiro
        PdfPTable s4 = secao("4. CONFERÊNCIA DE DINHEIRO EM GAVETA");
        PdfPTable t4 = tabela(new float[]{1.6f, 1.9f, 1.8f, 1.8f, 1.8f});
        cab(t4, d.rotuloGrupo, "VENDAS EM DINHEIRO", "VALOR NO SISTEMA", "VALOR CONTADO", "DIFERENÇA");
        int qDin = 0;
        BigDecimal vDin = BigDecimal.ZERO;
        int linhas4 = 0;
        for (Grupo g : listaGrupos) {
            Soma s = g.formas.get(DINHEIRO);
            if (s == null && !g.gaveta) continue;
            int q = s == null ? 0 : s.qtd;
            BigDecimal v = s == null ? BigDecimal.ZERO : s.valor;
            qDin += q;
            vDin = vDin.add(v);
            linha(t4, fTxt, new String[]{g.nome, String.valueOf(q), rs(v), "", ""}, false, false);
            espacosAssinatura(t4);
            linhas4++;
        }
        if (linhas4 == 0) vazio(t4, "Nenhuma venda em dinheiro no dia.");
        linha(t4, fTxtB, new String[]{"Total", String.valueOf(qDin), rs(vDin), "", ""}, true, false);
        espacosAssinatura(t4);
        StringBuilder n4 = new StringBuilder("Considera apenas as vendas em dinheiro de " + d.data.format(DIA) + ".");
        for (String s : d.notasGaveta) n4.append(' ').append(s);
        doc.add(bloco(s4, t4, nota(n4.toString())));

        // ---- 5. crediario
        PdfPTable s5 = secao("5. VENDAS NO CREDIÁRIO (A RECEBER)");
        PdfPTable t5 = tabela(new float[]{0.9f, 0.8f, 4.2f, 1.1f, 1.5f, 1.6f});
        cab(t5, "PEDIDO", "HORA", "CLIENTE", "ORIGEM", "VENDEDOR", "VALOR");
        alinhar(t5, 0, Element.ALIGN_LEFT, 0, 1, 2, 3, 4);
        if (crediarios.isEmpty()) vazio(t5, "Nenhuma venda no crediário no dia.");
        for (Venda v : crediarios) {
            linha(t5, fTxt, new String[]{String.valueOf(v.pedido), hora(v.dataHora), v.cliente, v.origem, v.vendedor, rs(v.valor)}, false, false);
            alinhar(t5, t5.size() - 1, Element.ALIGN_LEFT, 0, 1, 2, 3, 4);
        }
        PdfPCell tc = cel("Total no crediário", fTxtB, Element.ALIGN_LEFT);
        tc.setColspan(5);
        PdfPCell tv = cel(rs(cred.valor), fTxtB, Element.ALIGN_RIGHT);
        for (PdfPCell c : new PdfPCell[]{tc, tv}) {
            c.setBorder(Rectangle.TOP);
            c.setBorderWidthTop(1.4f);
            c.setBorderColorTop(AZUL_ESC);
            c.setBackgroundColor(TOTAL_FUNDO);
            t5.addCell(c);
        }
        if (crediarios.size() < 25) doc.add(bloco(s5, t5, null));
        else { doc.add(s5); doc.add(t5); }

        // ---- 6. ocorrencias
        PdfPTable s6 = secao("6. OCORRÊNCIAS DO DIA");
        if (d.ocorrencias.isEmpty()) {
            doc.add(bloco(s6, nota("Nenhuma ocorrência: nenhum pedido do dia foi cancelado."), null));
        }
        for (Ocorrencia o : d.ocorrencias) {
            PdfPTable to = new PdfPTable(1);
            to.setWidthPercentage(100);
            to.setSpacingAfter(4);
            to.setKeepTogether(true);
            Paragraph p = new Paragraph();
            p.setLeading(11.5f);
            p.add(new Chunk(o.titulo, fOcoTit));
            if (o.texto != null && !o.texto.isEmpty()) {
                p.add(Chunk.NEWLINE);
                p.add(new Chunk(o.texto, fOcoTxt));
            }
            PdfPCell c = new PdfPCell();
            c.addElement(p);
            c.setBackgroundColor(AMARELO);
            c.setBorder(Rectangle.LEFT);
            c.setBorderWidthLeft(3.5f);
            c.setBorderColorLeft(LARANJA_BORDA);
            c.setPaddingLeft(9);
            c.setPaddingTop(1);
            c.setPaddingBottom(6);
            to.addCell(c);
            if (s6 != null) {   // o titulo da secao fica junto da 1a ocorrencia
                doc.add(bloco(s6, to, null));
                s6 = null;
            } else {
                doc.add(to);
            }
        }

        // ---- 7 e 8 lado a lado
        PdfPTable lado = new PdfPTable(new float[]{1, 0.06f, 1});
        lado.setWidthPercentage(100);
        lado.setSpacingBefore(4);
        lado.setKeepTogether(true);

        PdfPTable t7 = tabela(new float[]{1.0f, 1.1f, 1.3f, 2.2f});
        cab(t7, "HORA", "VENDAS", "VALOR", "");
        t7.getRow(0).getCells()[0].setHorizontalAlignment(Element.ALIGN_LEFT);
        BigDecimal maxHora = BigDecimal.ZERO;
        int horaPico = -1;
        for (Map.Entry<Integer, Soma> e : porHora.entrySet()) {
            if (e.getValue().valor.compareTo(maxHora) > 0) { maxHora = e.getValue().valor; horaPico = e.getKey(); }
        }
        if (porHora.isEmpty()) vazio(t7, "Nenhuma venda à vista.");
        else {
            for (int h = porHora.firstKey(); h <= porHora.lastKey(); h++) {
                Soma s = porHora.get(h);
                BigDecimal v = s == null ? BigDecimal.ZERO : s.valor;
                linha(t7, fTxt, new String[]{String.format("%02dh", h), String.valueOf(s == null ? 0 : s.qtd), num(v), null}, false, true);
                t7.getRow(t7.size() - 1).getCells()[0].setHorizontalAlignment(Element.ALIGN_LEFT);
                t7.getRow(t7.size() - 1).getCells()[3].setCellEvent(new Barra(maxHora.signum() == 0 ? 0 : v.doubleValue() / maxHora.doubleValue()));
            }
        }
        linha(t7, fTxtB, new String[]{"Total", String.valueOf(vista.qtd), num(vista.valor), ""}, true, true);
        t7.getRow(t7.size() - 1).getCells()[0].setHorizontalAlignment(Element.ALIGN_LEFT);

        PdfPTable t8 = tabela(new float[]{2.4f, 1.3f});
        BigDecimal cartoesV = valor(porForma, DEBITO).add(valor(porForma, CREDITO));
        BigDecimal pixDin = valor(porForma, PIX).add(valor(porForma, DINHEIRO));
        String[][] ind = {
                {"Primeira venda à vista", primeira == null ? "–" : hora(primeira)},
                {"Última venda à vista", ultima == null ? "–" : hora(ultima)},
                {"Horário de pico", horaPico < 0 ? "–" : String.format("%02dh", horaPico) + " (" + rs(maxHora) + ")"},
                {"Ticket médio à vista", rs(media(vista))},
                {"Participação do crediário no total", pctTxt(pct(cred.valor, total.valor))},
                {"Participação à vista no total", pctTxt(pct(vista.valor, total.valor))},
                {"Recebido em cartões", rs(cartoesV)},
                {"Recebido em PIX + dinheiro", rs(pixDin)},
                d.nfeAtivas == null ? null : new String[]{"NF-e (modelo 55) do dia ativas", String.valueOf(d.nfeAtivas)},
                {"Pedidos cancelados", d.canceladosQtd == 0 ? "0" : d.canceladosQtd + " (" + rs(d.canceladosValor) + ")"},
        };
        for (String[] r : ind) {
            if (r == null) continue;
            linha(t8, fTxt, r, false, true);
            t8.getRow(t8.size() - 1).getCells()[0].setHorizontalAlignment(Element.ALIGN_LEFT);
        }
        // assinaturas
        PdfPTable ass = new PdfPTable(new float[]{1, 0.3f, 1});
        ass.setWidthPercentage(100);
        for (String s : new String[]{"Responsável pelo caixa", null, "Conferido por"}) {
            PdfPCell c = new PdfPCell(new Phrase(s == null ? "" : s, fAssin));
            c.setBorder(Rectangle.NO_BORDER);
            if (s != null) {   // definir a espessura religa a borda: so nas 2 colunas de assinatura
                c.setBorder(Rectangle.TOP);
                c.setBorderWidthTop(0.8f);
                c.setBorderColorTop(TEXTO);
            }
            c.setHorizontalAlignment(Element.ALIGN_CENTER);
            c.setPaddingTop(4);
            ass.addCell(c);
        }
        PdfPCell esq = new PdfPCell();
        esq.setBorder(Rectangle.NO_BORDER);
        esq.setPadding(0);
        esq.addElement(secao("7. VENDAS À VISTA POR HORA"));
        esq.addElement(t7);
        PdfPCell meio = new PdfPCell();
        meio.setBorder(Rectangle.NO_BORDER);
        PdfPCell dir = new PdfPCell();
        dir.setBorder(Rectangle.NO_BORDER);
        dir.setPadding(0);
        dir.addElement(secao("8. INDICADORES"));
        dir.addElement(t8);
        PdfPTable espaco = new PdfPTable(1);
        espaco.setWidthPercentage(100);
        espaco.setSpacingBefore(34);
        PdfPCell ec = new PdfPCell(ass);
        ec.setBorder(Rectangle.NO_BORDER);
        ec.setPaddingLeft(10);
        ec.setPaddingRight(10);
        espaco.addCell(ec);
        dir.addElement(espaco);
        lado.addCell(esq);
        lado.addCell(meio);
        lado.addCell(dir);
        doc.add(lado);

        // ---- rodape
        PdfPTable rod = new PdfPTable(1);
        rod.setWidthPercentage(100);
        rod.setSpacingBefore(12);
        PdfPCell rc = new PdfPCell(new Phrase("Relatório gerado a partir do banco de dados do sistema " + d.sistema
                + " (vendas não canceladas com data de " + d.data.format(DIA) + "). Valores em reais."
                + (d.usuario == null || d.usuario.isEmpty() ? "" : " Emitido por " + d.usuario + "."), fRodape));
        rc.setBorder(Rectangle.TOP);
        rc.setBorderColorTop(LINHA);
        rc.setHorizontalAlignment(Element.ALIGN_CENTER);
        rc.setPaddingTop(6);
        rod.addCell(rc);
        doc.add(rod);
        doc.close();
    }

    // =====================================================================
    // BLOCOS
    // =====================================================================

    private PdfPTable cabecalho(Dados d) throws Exception {
        PdfPTable t = new PdfPTable(new float[]{1.25f, 1});
        t.setWidthPercentage(100);
        Empresa e = d.empresa == null ? new Empresa() : d.empresa;
        String nome = !nv(e.fantasia).isEmpty() ? e.fantasia : nv(e.razao);
        PdfPCell a = new PdfPCell();
        a.setBorder(Rectangle.NO_BORDER);
        a.setPaddingLeft(0);
        Font fn = nome.length() <= 26 ? fNomeEmp : new Font(fNomeEmp.getBaseFont(), nome.length() <= 34 ? 12.5f : 11, Font.NORMAL, AZUL);
        Paragraph pn = new Paragraph(nome.toUpperCase(new Locale("pt", "BR")), fn);
        pn.setLeading(fn.getSize() + 2);
        pn.setSpacingAfter(2);
        a.addElement(pn);
        StringBuilder l2 = new StringBuilder();
        if (!nv(e.razao).isEmpty() && !e.razao.trim().equalsIgnoreCase(nome)) l2.append(e.razao);
        if (!nv(e.cnpj).isEmpty()) l2.append(l2.length() > 0 ? " · " : "").append(documento(e.cnpj));
        if (!nv(e.ie).isEmpty()) l2.append(l2.length() > 0 ? " · " : "").append("IE ").append(e.ie);
        if (l2.length() > 0) {
            Paragraph p = new Paragraph(l2.toString(), fEmp);
            p.setLeading(9.5f);
            a.addElement(p);
        }
        if (!nv(e.endereco).isEmpty()) {
            Paragraph p = new Paragraph(e.endereco, fEmp);
            p.setLeading(10);
            a.addElement(p);
        }
        t.addCell(a);

        PdfPCell b = new PdfPCell();
        b.setBorder(Rectangle.NO_BORDER);
        b.setPaddingRight(0);
        Paragraph pt = new Paragraph("Relatório de Fechamento de Caixa", fTitulo);
        pt.setAlignment(Element.ALIGN_RIGHT);
        pt.setLeading(15);
        b.addElement(pt);
        String dia = d.data.getDayOfWeek().getDisplayName(TextStyle.FULL, new Locale("pt", "BR"));
        PdfPTable pil = new PdfPTable(1);
        pil.setHorizontalAlignment(Element.ALIGN_RIGHT);
        String txtPil = "Movimento de " + d.data.format(DIA) + " (" + dia + ")";
        float w = fPilula.getBaseFont().getWidthPoint(txtPil, fPilula.getSize()) + 18;
        pil.setTotalWidth(w);
        pil.setLockedWidth(true);
        PdfPCell pc = new PdfPCell(new Phrase(txtPil, fPilula));
        pc.setBorder(Rectangle.NO_BORDER);
        pc.setCellEvent(new Arredondado(AZUL_ESC, null, 3));
        pc.setHorizontalAlignment(Element.ALIGN_CENTER);
        pc.setPaddingTop(2);
        pc.setPaddingBottom(4.5f);
        pil.addCell(pc);
        pil.setSpacingBefore(3);
        b.addElement(pil);
        Paragraph pe = new Paragraph("Emitido em " + d.emissao.format(DIA) + " às " + d.emissao.format(HORA), fEmissao);
        pe.setAlignment(Element.ALIGN_RIGHT);
        pe.setSpacingBefore(2);
        b.addElement(pe);
        t.addCell(b);

        PdfPCell linha = new PdfPCell(new Phrase(" ", new Font(Font.FontFamily.HELVETICA, 2)));
        linha.setColspan(2);
        linha.setBorder(Rectangle.BOTTOM);
        linha.setBorderWidthBottom(2.2f);
        linha.setBorderColorBottom(AZUL_ESC);
        linha.setFixedHeight(5);
        t.addCell(linha);
        return t;
    }

    private PdfPCell cartao(String rotulo, String valor, String sub, boolean destaque) {
        PdfPTable in = new PdfPTable(1);
        in.setWidthPercentage(100);
        Font[] f = destaque ? new Font[]{fCartaoRotB, fCartaoValB, fCartaoSubB} : new Font[]{fCartaoRot, fCartaoVal, fCartaoSub};
        String[] txt = {rotulo, valor, sub};
        for (int i = 0; i < 3; i++) {
            PdfPCell c = new PdfPCell(new Phrase(txt[i], f[i]));
            c.setBorder(Rectangle.NO_BORDER);
            c.setPaddingLeft(0);
            c.setPaddingTop(i == 1 ? 3 : 0);
            c.setPaddingBottom(i == 1 ? 4 : 1);
            in.addCell(c);
        }
        PdfPCell c = new PdfPCell(in);
        c.setBorder(Rectangle.NO_BORDER);
        c.setPadding(10);
        c.setPaddingTop(9);
        c.setPaddingBottom(10);
        c.setCellEvent(new Arredondado(destaque ? AZUL_ESC : BaseColor.WHITE, destaque ? null : BORDA_CARTAO, 4));
        return c;
    }

    private PdfPTable secao(String titulo) {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        t.setSpacingBefore(9);
        PdfPCell c = new PdfPCell(new Phrase(titulo, fSecao));
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColorBottom(LINHA);
        c.setBorderWidthBottom(0.8f);
        c.setPaddingLeft(0);
        c.setPaddingBottom(4);
        t.addCell(c);
        return t;
    }

    /** Titulo da secao + tabela (+ nota) sem quebrar de pagina entre eles. */
    private static PdfPTable bloco(PdfPTable titulo, Element corpo, Element nota) {
        PdfPTable b = new PdfPTable(1);
        b.setWidthPercentage(100);
        b.setKeepTogether(true);
        b.setSpacingBefore(titulo.spacingBefore());
        titulo.setSpacingBefore(0);
        for (Element e : new Element[]{titulo, corpo, nota}) {
            if (e == null) continue;
            PdfPCell c = new PdfPCell();
            c.setBorder(Rectangle.NO_BORDER);
            c.setPadding(0);
            c.addElement(e);
            b.addCell(c);
        }
        return b;
    }

    private Paragraph nota(String s) {
        Paragraph p = new Paragraph(s, fNota);
        p.setSpacingBefore(3);
        p.setLeading(9);
        return p;
    }

    private static PdfPTable tabela(float[] larg) {
        PdfPTable t = new PdfPTable(larg);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        return t;
    }

    private void cab(PdfPTable t, String... titulos) {
        for (int i = 0; i < titulos.length; i++) {
            PdfPCell c = cel(titulos[i], fCab, i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            c.setBackgroundColor(CAB);
            c.setBorder(Rectangle.BOTTOM);
            c.setBorderColorBottom(LINHA);
            c.setPaddingTop(5);
            c.setPaddingBottom(5.5f);
            c.setVerticalAlignment(Element.ALIGN_MIDDLE);
            t.addCell(c);
        }
    }

    /** Linha comum (1a coluna a esquerda, demais a direita). Celula null = vazia (barra). */
    private void linha(PdfPTable t, Font f, String[] v, boolean total, boolean compacta) {
        for (int i = 0; i < v.length; i++) {
            PdfPCell c = cel(v[i] == null ? "" : v[i], f, i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            c.setVerticalAlignment(Element.ALIGN_MIDDLE);
            if (compacta) { c.setPaddingTop(2.2f); c.setPaddingBottom(3.2f); }
            if (total) {
                c.setBorder(Rectangle.TOP);
                c.setBorderWidthTop(1.4f);
                c.setBorderColorTop(AZUL_ESC);
                c.setBackgroundColor(TOTAL_FUNDO);
            }
            t.addCell(c);
        }
    }

    private PdfPCell cel(String s, Font f, int alin) {
        PdfPCell c = new PdfPCell(new Phrase(s, f));
        c.setHorizontalAlignment(alin);
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColorBottom(LINHA);
        c.setBorderWidthBottom(0.5f);
        c.setPaddingLeft(5);
        c.setPaddingRight(5);
        c.setPaddingTop(3.5f);
        c.setPaddingBottom(4.5f);
        return c;
    }

    private void vazio(PdfPTable t, String msg) {
        PdfPCell c = cel(msg, fNota, Element.ALIGN_LEFT);
        c.setColspan(t.getNumberOfColumns());
        t.addCell(c);
    }

    private static void alinhar(PdfPTable t, int linha, int alin, int... colunas) {
        PdfPCell[] cs = t.getRow(linha).getCells();
        for (int c : colunas) if (cs[c] != null) cs[c].setHorizontalAlignment(alin);
    }

    private static void alinharUltimaLinha(PdfPTable t) {
        t.getRow(t.size() - 1).getCells()[0].setHorizontalAlignment(Element.ALIGN_LEFT);
    }

    /** Colunas "valor contado" e "diferenca": linha para escrever a mao. */
    private static void espacosAssinatura(PdfPTable t) {
        PdfPCell[] cs = t.getRow(t.size() - 1).getCells();
        for (int i = 3; i <= 4; i++) cs[i].setCellEvent(new LinhaEscrever());
    }

    // =====================================================================
    // DESENHOS
    // =====================================================================

    /** Fundo / borda arredondados (cartoes e "pilula" da data). */
    private static final class Arredondado implements PdfPCellEvent {
        private final BaseColor fundo, borda;
        private final float raio;

        Arredondado(BaseColor fundo, BaseColor borda, float raio) {
            this.fundo = fundo;
            this.borda = borda;
            this.raio = raio;
        }

        @Override public void cellLayout(PdfPCell cell, Rectangle r, PdfContentByte[] canvases) {
            PdfContentByte cb = canvases[PdfPTable.BACKGROUNDCANVAS];
            float m = 2.5f;
            boolean pilula = borda == null && raio <= 3;
            float x = r.getLeft() + (pilula ? 0 : m), y = r.getBottom() + (pilula ? 0 : m);
            float w = r.getWidth() - (pilula ? 0 : 2 * m), h = r.getHeight() - (pilula ? 0 : 2 * m);
            cb.saveState();
            cb.setColorFill(fundo);
            if (borda != null) {
                cb.setColorStroke(borda);
                cb.setLineWidth(0.7f);
                cb.roundRectangle(x, y, w, h, raio);
                cb.fillStroke();
            } else {
                cb.roundRectangle(x, y, w, h, raio);
                cb.fill();
            }
            cb.restoreState();
        }
    }

    /** Barra horizontal de participacao (0..1). */
    private static final class Barra implements PdfPCellEvent {
        private final double frac;

        Barra(double frac) { this.frac = Math.max(0, Math.min(1, frac)); }

        @Override public void cellLayout(PdfPCell cell, Rectangle r, PdfContentByte[] canvases) {
            PdfContentByte cb = canvases[PdfPTable.BACKGROUNDCANVAS];
            float x = r.getLeft() + 6, w = r.getWidth() - 12, h = 5.5f;
            float y = r.getBottom() + (r.getHeight() - h) / 2f;
            cb.saveState();
            cb.setColorFill(BARRA_FUNDO);
            cb.roundRectangle(x, y, w, h, 2.5f);
            cb.fill();
            if (frac > 0) {
                cb.setColorFill(AZUL_ESC);
                cb.roundRectangle(x, y, Math.max(h, (float) (w * frac)), h, 2.5f);
                cb.fill();
            }
            cb.restoreState();
        }
    }

    /** Traco para preencher a mao (valor contado / diferenca). */
    private static final class LinhaEscrever implements PdfPCellEvent {
        @Override public void cellLayout(PdfPCell cell, Rectangle r, PdfContentByte[] canvases) {
            PdfContentByte cb = canvases[PdfPTable.LINECANVAS];
            cb.saveState();
            cb.setColorStroke(new BaseColor(120, 130, 142));
            cb.setLineWidth(0.6f);
            cb.moveTo(r.getLeft() + 8, r.getBottom() + 4);
            cb.lineTo(r.getRight() - 2, r.getBottom() + 4);
            cb.stroke();
            cb.restoreState();
        }
    }

    // =====================================================================
    // FORMATOS
    // =====================================================================

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private static DecimalFormat fmt() {
        DecimalFormat f = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(new Locale("pt", "BR")));
        f.setRoundingMode(RoundingMode.HALF_UP);
        return f;
    }

    public static String num(BigDecimal v) { return fmt().format(v == null ? BigDecimal.ZERO : v); }

    public static String rs(BigDecimal v) { return "R$ " + num(v); }

    private static String hora(LocalDateTime t) { return t == null ? "" : t.format(HORA); }

    private static BigDecimal media(Soma s) {
        return s.qtd == 0 ? BigDecimal.ZERO : s.valor.divide(BigDecimal.valueOf(s.qtd), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal pct(BigDecimal parte, BigDecimal todo) {
        if (todo == null || todo.signum() == 0 || parte == null) return BigDecimal.ZERO;
        return parte.multiply(BigDecimal.valueOf(100)).divide(todo, 1, RoundingMode.HALF_UP);
    }

    private static String pctTxt(BigDecimal p) {
        DecimalFormat f = new DecimalFormat("0.0", new DecimalFormatSymbols(new Locale("pt", "BR")));
        return f.format(p) + "%";
    }

    private static BigDecimal valor(Map<String, Soma> m, String k) {
        Soma s = m.get(k);
        return s == null ? BigDecimal.ZERO : s.valor;
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    /** CNPJ / CPF com mascara e o rotulo. */
    public static String documento(String doc) {
        String d = doc == null ? "" : doc.replaceAll("\\D", "");
        if (d.length() == 14) return "CNPJ " + d.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        if (d.length() == 11) return "CPF " + d.replaceFirst("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        return doc == null ? "" : doc;
    }
}
