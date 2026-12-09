package orcamento;

import util.Conexao;
import visao.PdfSimples;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ORÇAMENTO em PDF A4 (mesmo padrão visual do Pedido A4 / Ordem de Entrega).
 * Gerado sem bibliotecas externas (visao.PdfSimples).
 */
public class OrcamentoPdf {

    private static final float M = 36f;
    private static final float W = PdfSimples.A4_LARGURA - 2 * M;
    private static final float RODAPE = 40f;

    private static final float[] AZUL_ESCURO = PdfSimples.rgb(10, 42, 74);
    private static final float[] AZUL = PdfSimples.rgb(24, 76, 120);
    private static final float[] AZUL_FUNDO = PdfSimples.rgb(234, 242, 250);
    private static final float[] FUNDO = PdfSimples.rgb(242, 245, 249);
    private static final float[] ZEBRA = PdfSimples.rgb(248, 250, 252);
    private static final float[] BORDA = PdfSimples.rgb(200, 208, 218);
    private static final float[] TEXTO = PdfSimples.rgb(30, 38, 50);
    private static final float[] SUAVE = PdfSimples.rgb(100, 112, 128);
    private static final float[] BRANCO = PdfSimples.rgb(255, 255, 255);
    private static final float[] VERDE = PdfSimples.rgb(28, 122, 88);
    private static final float[] VERMELHO = PdfSimples.rgb(180, 40, 40);
    private static final float[] LARANJA = PdfSimples.rgb(214, 96, 20);

    static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    static final NumberFormat QTD = NumberFormat.getNumberInstance(new Locale("pt", "BR"));

    static {
        QTD.setMaximumFractionDigits(3);
    }

    // =========================================================================
    // EMPRESA
    // =========================================================================
    public static class Empresa {
        public String fantasia = "", razao = "", cnpj = "", ie = "", endereco = "", bairro = "", cidade = "",
                uf = "", cep = "", telefone = "", email = "";

        public String nome() { return !razao.isEmpty() ? razao : !fantasia.isEmpty() ? fantasia : "EMPRESA"; }
    }

    public static Empresa carregarEmpresa() {
        Empresa e = new Empresa();
        try (Connection c = Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("SELECT * FROM empresa LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                Set<String> cols = OrcamentoRepository.colunas(rs);
                e.fantasia = OrcamentoRepository.texto(rs, cols, "nome_fantasia", "fantasia", "nome");
                e.razao = OrcamentoRepository.texto(rs, cols, "razao_social", "razao");
                e.cnpj = formatarDoc(OrcamentoRepository.texto(rs, cols, "cnpj"));
                e.ie = OrcamentoRepository.texto(rs, cols, "ie", "inscricao_estadual", "insc_estadual");
                String rua = OrcamentoRepository.texto(rs, cols, "logradouro", "rua");
                String num = OrcamentoRepository.texto(rs, cols, "numero", "endereco_numero");
                String end = OrcamentoRepository.texto(rs, cols, "endereco");
                e.endereco = montarEndereco(rua, num, end);
                e.bairro = OrcamentoRepository.texto(rs, cols, "bairro");
                e.cidade = OrcamentoRepository.texto(rs, cols, "cidade", "municipio");
                e.uf = OrcamentoRepository.texto(rs, cols, "uf", "estado");
                e.cep = formatarCep(OrcamentoRepository.texto(rs, cols, "cep"));
                e.telefone = OrcamentoRepository.texto(rs, cols, "telefone", "fone", "celular");
                e.email = OrcamentoRepository.texto(rs, cols, "email", "e_mail");
            }
        } catch (Exception ex) {
            System.err.println("[Orçamento] Empresa não carregada: " + ex.getMessage());
        }
        return e;
    }

    // =========================================================================
    // LAYOUT
    // =========================================================================
    private final PdfSimples pdf = new PdfSimples();
    private final Orcamento o;
    private final Empresa e;
    private float y;

    private OrcamentoPdf(Orcamento o, Empresa e) {
        this.o = o;
        this.e = e;
    }

    public static File gerar(Orcamento o, Empresa e, File arquivo) throws Exception {
        OrcamentoPdf d = new OrcamentoPdf(o, e);
        d.montar();
        d.pdf.salvar(arquivo);
        return arquivo;
    }

    public static File pasta() {
        File docs = new File(System.getProperty("user.home"), "Documents");
        return new File(docs.isDirectory() ? docs : new File(System.getProperty("user.home")), "Orcamentos");
    }

    private void montar() {
        cabecalho(true);
        blocoCliente();
        blocoItens();
        blocoTotais();
        blocoPix();
        blocoCondicoes();
        blocoObservacoes();
        blocoAssinaturas();
        rodapes();
    }

    private void garantir(float h) {
        if (y + h > PdfSimples.A4_ALTURA - RODAPE - 10) {
            pdf.novaPagina();
            cabecalho(false);
        }
    }

    private void cabecalho(boolean completo) {
        pdf.retangulo(0, 0, PdfSimples.A4_LARGURA, 6, AZUL_ESCURO);
        pdf.retangulo(0, 6, PdfSimples.A4_LARGURA, 2, AZUL);
        float yTop = 26;
        if (!completo) {
            pdf.texto(e.nome(), M, yTop + 12, 12, true, AZUL_ESCURO);
            pdf.textoDireita("ORÇAMENTO Nº " + o.id + "  (continuação)", M + W, yTop + 12, 9, true, AZUL);
            pdf.linha(M, yTop + 22, M + W, yTop + 22, 0.8f, BORDA);
            y = yTop + 36;
            return;
        }
        float caixaW = 190, caixaX = M + W - caixaW, largEsq = W - caixaW - 16;
        float ly = yTop + 14;
        // Logo da empresa (mesmo arquivo do DANFE: LOGO_DANFE) a esquerda; o texto vai para o lado
        float xTxt = M;
        visao.DadosDocumento dd = visao.DadosDocumento.atual();   // 1.28.0: logo e linhas da tela "dados dos documentos"
        java.awt.image.BufferedImage logo = dd.logoImagem();
        if (logo != null) {
            float lh = 78, lw = Math.min(110, lh * logo.getWidth() / (float) Math.max(1, logo.getHeight()));
            lh = lw * logo.getHeight() / (float) Math.max(1, logo.getWidth());
            pdf.imagem(logo, M, yTop - 4, lw, lh);
            xTxt = M + lw + 12;
            largEsq -= lw + 12;
            ly = Math.max(ly, yTop + 10);
        }
        final float xt = xTxt;
        // 1.28.0: titulo = RAZAO SOCIAL (sem nome fantasia); a letra diminui para caber
        String titulo = e.nome();
        float tamTit = 17;
        while (tamTit > 13 && PdfSimples.larguraTexto(titulo, true, tamTit) > largEsq) tamTit -= 0.5f;
        java.util.List<String> linTit = PdfSimples.quebrar(titulo, true, tamTit, largEsq);
        for (int i = 0; i < Math.min(2, linTit.size()); i++) {
            if (i > 0) ly += tamTit + 1;
            pdf.texto(PdfSimples.cortar(linTit.get(i), true, tamTit, largEsq), xt, ly, tamTit, true, AZUL_ESCURO);
        }
        ly += 15;
        String docs = juntar("   ", e.cnpj.isEmpty() ? "" : "CNPJ: " + e.cnpj, e.ie.isEmpty() ? "" : "IE: " + e.ie);
        if (!docs.isEmpty()) { pdf.texto(docs, xt, ly, 8.5f, false, TEXTO); ly += 11; }
        String end = juntar(" - ", e.endereco, e.bairro);
        if (!end.isEmpty()) { pdf.texto(PdfSimples.cortar(end, false, 8.5f, largEsq), xt, ly, 8.5f, false, SUAVE); ly += 11; }
        String cid = juntar(" - ", juntar("/", e.cidade, e.uf), e.cep.isEmpty() ? "" : "CEP " + e.cep);
        if (!cid.isEmpty()) { pdf.texto(cid, xt, ly, 8.5f, false, SUAVE); ly += 11; }
        String cont = juntar("   ", e.telefone.isEmpty() ? "" : "Fone: " + e.telefone, e.email.toLowerCase());
        if (!cont.isEmpty()) { pdf.texto(PdfSimples.cortar(cont, false, 8.5f, largEsq), xt, ly, 8.5f, false, SUAVE); ly += 11; }
        int nl = 0;   // 1.28.0: outros telefones, WhatsApp, redes sociais, site (Cadastro da Empresa)
        for (String l : dd.linhasTexto()) {
            if (++nl > 6) break;
            pdf.texto(PdfSimples.cortar(l, nl == 1, 8.5f, largEsq), xt, ly, 8.5f, nl == 1, nl == 1 ? AZUL : TEXTO);
            ly += 11;
        }

        float cy = yTop - 4;
        pdf.retangulo(caixaX, cy, caixaW, 22, AZUL_ESCURO);
        pdf.textoCentro("ORÇAMENTO", caixaX + caixaW / 2, cy + 15, 11, true, BRANCO);
        pdf.retangulo(caixaX, cy + 22, caixaW, 96, FUNDO);
        pdf.moldura(caixaX, cy, caixaW, 118, 0.8f, BORDA);
        pdf.textoCentro("Nº " + o.id, caixaX + caixaW / 2, cy + 40, 15, true, AZUL_ESCURO);
        pdf.texto("Emissão:", caixaX + 10, cy + 56, 8, false, SUAVE);
        pdf.textoDireita(DATA_HORA.format(o.data != null ? o.data : new Date()), caixaX + caixaW - 10, cy + 56, 8.5f, true, TEXTO);
        pdf.texto("Válido até:", caixaX + 10, cy + 69, 8, false, SUAVE);
        pdf.textoDireita(o.validade != null ? DATA.format(o.validade) : "-", caixaX + caixaW - 10, cy + 69, 8.5f, true, LARANJA);
        String cod = "ORC" + o.id;
        float bw = PdfSimples.larguraCodigoBarras(cod, 1.0f);
        pdf.codigoBarras(cod, caixaX + (caixaW - bw) / 2, cy + 76, 24, 1.0f);
        String situacao = Orcamento.CONVERTIDO.equals(o.status) ? "CONVERTIDO EM VENDA"
                : Orcamento.CANCELADO.equals(o.status) ? "CANCELADO" : "Documento sem valor fiscal";
        pdf.textoCentro(situacao, caixaX + caixaW / 2, cy + 112, 6.8f, !situacao.startsWith("Doc"),
                Orcamento.CANCELADO.equals(o.status) ? VERMELHO : Orcamento.CONVERTIDO.equals(o.status) ? VERDE : SUAVE);
        y = Math.max(ly, cy + 118) + 14;
    }

    private void tituloSecao(String titulo) {
        garantir(30);
        pdf.retangulo(M, y, W, 16, FUNDO);
        pdf.retangulo(M, y, 3, 16, AZUL);
        pdf.texto(titulo, M + 9, y + 11.5f, 8.5f, true, AZUL_ESCURO);
        y += 22;
    }

    private void campo(String rotulo, String valor, float x, float largura) {
        pdf.texto(rotulo.toUpperCase(), x, y, 6.5f, true, SUAVE);
        pdf.texto(PdfSimples.cortar(valor == null || valor.isEmpty() ? "-" : valor, false, 9.5f, largura - 6),
                x, y + 11, 9.5f, false, TEXTO);
    }

    private void blocoCliente() {
        tituloSecao("CLIENTE");
        float col = W / 4;
        String nome = (o.clienteId.isEmpty() ? "" : o.clienteId + " - ") + o.clienteNome;
        campo("Nome", nome, M + 4, col * 2);
        campo("Telefone", o.clienteTelefone, M + 4 + col * 2, col);
        campo("CPF / CNPJ", formatarDoc(o.clienteDoc), M + 4 + col * 3, col);
        y += 26;
        campo("E-mail", o.clienteEmail.toLowerCase(), M + 4, col * 2);
        y += 30;
    }

    private static final float[] COLS = {26, 56, 0, 28, 44, 64, 70};
    private static final String[] TIT = {"ITEM", "CÓDIGO", "DESCRIÇÃO", "UN", "QTD", "VL. UNIT.", "TOTAL"};

    private float[] xs() {
        float fixo = 0;
        for (float w : COLS) fixo += w;
        float[] x = new float[COLS.length + 1];
        x[0] = M;
        for (int i = 0; i < COLS.length; i++) x[i + 1] = x[i] + (COLS[i] == 0 ? W - fixo : COLS[i]);
        return x;
    }

    private void cabecalhoTabela(float[] x) {
        pdf.retangulo(M, y, W, 16, AZUL_ESCURO);
        for (int i = 0; i < TIT.length; i++) {
            if (i >= 4) pdf.textoDireita(TIT[i], x[i + 1] - 5, y + 11, 7.5f, true, BRANCO);
            else pdf.texto(TIT[i], x[i] + 5, y + 11, 7.5f, true, BRANCO);
        }
        y += 16;
    }

    private void blocoItens() {
        tituloSecao("ITENS DO ORÇAMENTO");
        float[] x = xs();
        float largDesc = x[3] - x[2] - 10;
        cabecalhoTabela(x);
        boolean zebra = false;
        int n = 1;
        for (Orcamento.Item it : o.itens) {
            List<String> desc = PdfSimples.quebrar(it.descricao, false, 8.5f, largDesc);
            float h = 8 + desc.size() * 10.5f + 2;
            if (y + h > PdfSimples.A4_ALTURA - RODAPE - 10) {
                pdf.novaPagina();
                cabecalho(false);
                cabecalhoTabela(x);
            }
            if (zebra) pdf.retangulo(M, y, W, h, ZEBRA);
            zebra = !zebra;
            float base = y + 12;
            pdf.texto(String.format("%03d", n++), x[0] + 5, base, 8.5f, false, TEXTO);
            pdf.texto(it.codigoProduto.isEmpty() ? String.valueOf(it.controle) : it.codigoProduto,
                    x[1] + 5, base, 8.5f, false, TEXTO);
            float ly = base;
            for (String l : desc) { pdf.texto(l, x[2] + 5, ly, 8.5f, false, TEXTO); ly += 10.5f; }
            pdf.texto(it.unidade, x[3] + 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(QTD.format(it.quantidade), x[5] - 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(MOEDA.format(it.precoUnitario), x[6] - 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(MOEDA.format(it.total()), x[7] - 5, base, 8.5f, true, TEXTO);
            y += h;
            pdf.linha(M, y, M + W, y, 0.4f, BORDA);
        }
        y += 6;
    }

    private void blocoTotais() {
        garantir(70);
        double qtd = 0;
        for (Orcamento.Item it : o.itens) qtd += it.quantidade;
        pdf.texto("ATENDENTE", M + 4, y + 8, 6.5f, true, SUAVE);
        pdf.texto(o.usuario.isEmpty() ? "-" : o.usuario.toUpperCase(), M + 4, y + 20, 10, true, TEXTO);
        pdf.texto("VALIDADE", M + 170, y + 8, 6.5f, true, SUAVE);
        pdf.texto(o.validade != null ? DATA.format(o.validade) : "-", M + 170, y + 20, 10, true, LARANJA);

        float bw = 200, bx = M + W - bw;
        pdf.retangulo(bx, y, bw, 52, FUNDO);
        pdf.moldura(bx, y, bw, 52, 0.8f, BORDA);
        pdf.texto("Quantidade de itens", bx + 10, y + 15, 8.5f, false, SUAVE);
        pdf.textoDireita(o.itens.size() + " (" + QTD.format(qtd) + " un.)", bx + bw - 10, y + 15, 8.5f, false, TEXTO);
        pdf.linha(bx + 10, y + 22, bx + bw - 10, y + 22, 0.4f, BORDA);
        pdf.texto("VALOR TOTAL", bx + 10, y + 40, 10, true, AZUL_ESCURO);
        pdf.textoDireita(MOEDA.format(o.total()), bx + bw - 10, y + 41, 14, true, AZUL_ESCURO);
        y += 64;
    }

    /** 1.28.0: PIX em letra grande com QR Code (Cadastro da Empresa > dados dos documentos). */
    private void blocoPix() {
        visao.DadosDocumento dd = visao.DadosDocumento.atual();
        if (!dd.temPix() || Orcamento.CANCELADO.equals(o.status)) return;
        garantir(132);
        float h = dd.desenharPix(pdf, M, y, W, java.math.BigDecimal.valueOf(o.total()).setScale(2, java.math.RoundingMode.HALF_UP),
                "ORC" + o.id, AZUL_FUNDO, AZUL, AZUL_ESCURO, TEXTO, SUAVE);
        y += h + 12;
    }

    private void blocoCondicoes() {
        String validade = o.validade != null ? DATA.format(o.validade) : "a data indicada";
        String texto = "Orçamento válido até " + validade + ". Após essa data, preços e condições podem ser alterados sem aviso.\n"
                + "Este orçamento NÃO reserva mercadoria: a disponibilidade em estoque é confirmada no fechamento do pedido.\n"
                + "Forma de pagamento e prazo de entrega a combinar no fechamento.";
        List<String> linhas = PdfSimples.quebrar(texto, false, 8.5f, W - 24);
        float h = 26 + linhas.size() * 11 + 6;
        garantir(h + 6);
        pdf.retangulo(M, y, W, h, AZUL_FUNDO);
        pdf.retangulo(M, y, 3, h, AZUL);
        pdf.texto("CONDIÇÕES DO ORÇAMENTO", M + 12, y + 16, 9, true, AZUL);
        float ly = y + 30;
        for (String l : linhas) { pdf.texto(l, M + 12, ly, 8.5f, false, TEXTO); ly += 11; }
        y += h + 12;
    }

    private void blocoObservacoes() {
        if (o.observacoes == null || o.observacoes.trim().isEmpty()) return;
        tituloSecao("OBSERVAÇÕES");
        for (String l : PdfSimples.quebrar(o.observacoes.trim(), false, 9, W - 12)) {
            garantir(12);
            pdf.texto(l, M + 4, y + 2, 9, false, TEXTO);
            y += 12;
        }
        y += 8;
    }

    private void blocoAssinaturas() {
        garantir(70);
        y += 30;
        float meio = W / 2, l1 = M + 10, l2 = M + meio + 20, larg = meio - 40;
        pdf.linha(l1, y, l1 + larg, y, 0.8f, TEXTO);
        pdf.linha(l2, y, l2 + larg, y, 0.8f, TEXTO);
        pdf.textoCentro("ATENDENTE", l1 + larg / 2, y + 11, 8, true, TEXTO);
        pdf.textoCentro(e.nome(), l1 + larg / 2, y + 21, 7.5f, false, SUAVE);
        pdf.textoCentro("DE ACORDO (CLIENTE)", l2 + larg / 2, y + 11, 8, true, TEXTO);
        pdf.textoCentro(o.clienteNome, l2 + larg / 2, y + 21, 7.5f, false, SUAVE);
        y += 30;
    }

    private void rodapes() {
        int total = pdf.numeroPaginas();
        for (int i = 0; i < total; i++) {
            pdf.irParaPagina(i);
            float ry = PdfSimples.A4_ALTURA - RODAPE + 10;
            pdf.linha(M, ry, M + W, ry, 0.6f, BORDA);
            pdf.texto("Orçamento - documento sem valor fiscal  •  Impresso em " + DATA_HORA.format(new Date()),
                    M, ry + 12, 7, false, SUAVE);
            pdf.textoDireita("Orçamento Nº " + o.id + "  •  Página " + (i + 1) + " de " + total, M + W, ry + 12, 7, true, SUAVE);
        }
    }

    // =========================================================================
    // AUXILIARES
    // =========================================================================
    /**
     * Rua + numero + campo "endereco" (que no cadastro costuma ser o numero/complemento) sem repetir:
     * se um ja contem o outro (ex.: logradouro e endereco ambos "AV DOS IMIGRANTES, 507"), usa so um.
     */
    public static String montarEndereco(String rua, String num, String end) {
        rua = rua == null ? "" : rua.trim();
        num = num == null ? "" : num.trim();
        end = end == null ? "" : end.trim();
        if (rua.isEmpty()) { rua = end; end = ""; }
        String nr = norm(rua), ne = norm(end);
        if (ne.length() >= 5 && ne.matches(".*[A-Z].*")) {   // so texto de verdade (numero "15" nao some em "RUA 15 DE NOVEMBRO")
            if (nr.contains(ne)) end = "";
            else if (ne.contains(nr)) { rua = end; nr = ne; end = ""; }
        }
        if (!num.isEmpty() && rua.matches(".*[,\\s]" + java.util.regex.Pattern.quote(num) + "\\s*")) num = "";   // rua ja termina com o numero
        return juntar(", ", rua, juntar(" ", num, end));
    }

    private static String norm(String s) {
        return s == null ? "" : s.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    static String juntar(String sep, String... partes) {
        StringBuilder sb = new StringBuilder();
        for (String s : partes) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(s.trim());
        }
        return sb.toString();
    }

    static String formatarDoc(String d) {
        String n = d == null ? "" : d.replaceAll("\\D", "");
        if (n.length() == 11) return n.replaceFirst("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        if (n.length() == 14) return n.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return d == null ? "" : d;
    }

    static String formatarCep(String c) {
        String n = c == null ? "" : c.replaceAll("\\D", "");
        return n.length() == 8 ? n.substring(0, 5) + "-" + n.substring(5) : (c == null ? "" : c);
    }
}
