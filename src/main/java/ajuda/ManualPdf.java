package ajuda;

import visao.PdfSimples;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manual do NewSystem em PDF, montado com os MESMOS textos do Dema (ajuda.txt):
 * capa, sumário e uma seção por módulo. Assim o manual e a ajuda nunca ficam diferentes.
 * Para detalhar um módulo no manual, basta escrever mais no ajuda.txt.
 */
public final class ManualPdf {

    /** Ordem do manual: {título da seção} ou {chave do tópico}. */
    private static final String[][] ESTRUTURA = {
            {"#Primeiros passos"}, {"BEMVINDO"}, {"MODULOS"}, {"@INÍCIO"},
            {"#Vendas e Atendimento"}, {"@VENDAS / PDV"}, {"@ORÇAMENTOS"}, {"@MONITOR TEMPO REAL"}, {"@CREDIÁRIO"},
            {"@CONTAS PIX"}, {"@FATURAMENTO"}, {"DIALOGODEVOLUCAOCOMPRA"}, {"@CANCELAR PEDIDO"}, {"@DEVOLUÇÃO / TROCA"},
            {"@RELATÓRIO FISCAL"},
            {"#Cadastros"}, {"@CADASTRO DE CLIENTES"}, {"@PRODUTOS"}, {"@USUÁRIOS"}, {"@EMPRESAS"}, {"@SEQUÊNCIA DE NOTAS"},
            {"#Estoque e notas fiscais"}, {"@EST - ESTOQUE"}, {"ENTRADA"}, {"@NOTAS DA SEFAZ"}, {"@CARTA DE CORREÇÃO"},
            {"@CANCELAR NF-E"},
            {"#Sistema"}, {"@BACKUP"}, {"@IMPORTAR"}, {"@PRODUTOS CONTROLADOS"}, {"@INTEGRAÇÃO FILIAIS"},
            {"@CENTRAL DOS AGENTES"},
    };

    // ---- aparência (mesmas cores do Pedido A4 / Dema)
    private static final float M = 46f;
    private static final float W = PdfSimples.A4_LARGURA - 2 * M;
    private static final float TOPO_CONTEUDO = 70f;
    private static final float FIM_CONTEUDO = PdfSimples.A4_ALTURA - 50f;
    private static final float[] AZUL_ESCURO = PdfSimples.rgb(10, 42, 74);
    private static final float[] AZUL = PdfSimples.rgb(24, 76, 120);
    private static final float[] TEXTO = PdfSimples.rgb(30, 38, 50);
    private static final float[] SUAVE = PdfSimples.rgb(100, 112, 128);
    private static final float[] BRANCO = PdfSimples.rgb(255, 255, 255);
    private static final float[] FUNDO = PdfSimples.rgb(242, 245, 249);
    private static final float[] BORDA = PdfSimples.rgb(200, 208, 218);
    private static final float[] DICA = PdfSimples.rgb(24, 110, 190);
    private static final float[] DICA_FUNDO = PdfSimples.rgb(235, 244, 252);
    private static final float[] ATENCAO = PdfSimples.rgb(214, 96, 20);
    private static final float[] ATENCAO_FUNDO = PdfSimples.rgb(253, 243, 234);
    private static final float TAM = 10.5f, ENTRELINHA = 15f;

    private final PdfSimples pdf = new PdfSimples();
    private float y;
    private String secaoAtual = "";

    private ManualPdf() { }

    // =====================================================================
    // USO
    // =====================================================================
    /** Gera o manual e abre o PDF (mostra o erro, se houver). */
    public static void gerarEAbrir(Component pai) {
        if (pai != null) pai.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            File f = gerar(new File(pasta(), "Manual_NewSystem_v" + util.Versao.VERSAO + ".pdf"));
            try {
                Desktop.getDesktop().open(f);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(pai, "Manual gerado em:\n" + f.getAbsolutePath(), "Manual (PDF)",
                        JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Não foi possível gerar o manual:\n" + e.getMessage(), "Manual (PDF)",
                    JOptionPane.ERROR_MESSAGE);
        } finally {
            if (pai != null) pai.setCursor(Cursor.getDefaultCursor());
        }
    }

    /** Pasta do manual: "manual" ao lado do NewSystemV1.jar (ou a pasta temporária). */
    static File pasta() {
        File base = null;
        try { base = util.Conexao.pastaDoSistema(); } catch (Exception ignorado) { }
        File p = new File(base != null ? base : new File(System.getProperty("java.io.tmpdir")), "manual");
        if (!p.isDirectory() && !p.mkdirs()) p = new File(System.getProperty("java.io.tmpdir"));
        return p;
    }

    public static File gerar(File arquivo) throws Exception {
        Ajuda.recarregar();                       // pega o ajuda.txt externo, se foi editado
        ManualPdf m = new ManualPdf();
        m.montar();
        m.pdf.salvar(arquivo);
        return arquivo;
    }

    // =====================================================================
    // MONTAGEM
    // =====================================================================
    private void montar() {
        // tópicos na ordem do manual (sem repetir o mesmo tópico)
        List<Object[]> itens = new ArrayList<>();          // {secao} ou {chave, Topico}
        Map<Ajuda.Topico, Boolean> usados = new IdentityHashMap<>();
        for (String[] e : ESTRUTURA) {
            String k = e[0];
            if (k.startsWith("#")) { itens.add(new Object[]{k.substring(1)}); continue; }
            Ajuda.Topico t = Ajuda.topico(k);
            if (t == null || usados.containsKey(t)) continue;
            usados.put(t, true);
            itens.add(new Object[]{k, t});
        }

        capa();
        sumario(itens);

        int n = 0;
        for (Object[] it : itens) {
            if (it.length == 1) { secaoAtual = (String) it[0]; continue; }
            Ajuda.Topico t = (Ajuda.Topico) it[1];
            n++;
            modulo(n, t);
        }
        rodapes();
    }

    private void capa() {
        pdf.retangulo(0, 0, PdfSimples.A4_LARGURA, 300, AZUL_ESCURO);
        pdf.texto("MANUAL DO SISTEMA", M, 90, 13, true, PdfSimples.rgb(170, 190, 212));
        pdf.texto("NewSystem", M, 140, 40, true, BRANCO);
        pdf.texto("Vendas • Orçamentos • Estoque • NF-e", M, 172, 14, false, PdfSimples.rgb(200, 215, 235));
        pdf.texto("Versão " + util.Versao.VERSAO + "  —  gerado em " + new SimpleDateFormat("dd/MM/yyyy").format(new Date()),
                M, 200, 11, false, PdfSimples.rgb(170, 190, 212));

        BufferedImage dema = imagemDema(340, 408);
        if (dema != null) pdf.imagem(dema, PdfSimples.A4_LARGURA - M - 170, 84, 170, 204);

        String razao = "", cnpj = "";
        try {
            fiscal.ConfigFiscal.carregar();
            razao = fiscal.ConfigFiscal.NOME_EMITENTE.trim();
            cnpj = fiscal.ConfigFiscal.CNPJ_EMITENTE.replaceAll("\\D", "");
        } catch (Throwable ignorado) { }
        float yy = 380;
        if (!razao.isEmpty()) {
            pdf.texto("Empresa", M, yy, 10, false, SUAVE);
            pdf.texto(razao, M, yy + 18, 14, true, TEXTO);
            if (cnpj.length() == 14) {
                pdf.texto("CNPJ " + cnpj.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5"),
                        M, yy + 36, 11, false, TEXTO);
            }
            yy += 70;
        }
        pdf.retangulo(M, yy, W, 120, FUNDO);
        pdf.moldura(M, yy, W, 120, 0.8f, BORDA);
        float ty = yy + 24;
        pdf.texto("Como usar este manual", M + 16, ty, 12, true, AZUL);
        ty += 20;
        for (String l : PdfSimples.quebrar("Este manual traz a explicação de cada módulo do NewSystem, com os mesmos textos "
                + "que o Dema, o assistente de ajuda, mostra no sistema. Dentro do sistema, clique no \"?\" azul do topo ou "
                + "tecle Ctrl+F1 para o Dema explicar a tela aberta. Os quadros azuis são dicas; os laranja, cuidados importantes.",
                false, 10.5f, W - 32)) {
            pdf.texto(l, M + 16, ty, 10.5f, false, TEXTO);
            ty += 15;
        }
    }

    private void sumario(List<Object[]> itens) {
        pdf.novaPagina();
        y = TOPO_CONTEUDO;
        pdf.texto("Sumário", M, y, 22, true, AZUL_ESCURO);
        y += 30;
        int n = 0;
        for (Object[] it : itens) {
            if (it.length == 1) {
                if (y > FIM_CONTEUDO - 40) { pdf.novaPagina(); y = TOPO_CONTEUDO; }
                y += 8;
                pdf.texto(((String) it[0]).toUpperCase(), M, y, 10, true, AZUL);
                y += 6;
                pdf.linha(M, y, M + W, y, 0.6f, BORDA);
                y += 14;
                continue;
            }
            if (y > FIM_CONTEUDO - 16) { pdf.novaPagina(); y = TOPO_CONTEUDO; }
            n++;
            Ajuda.Topico t = (Ajuda.Topico) it[1];
            pdf.texto(n + ".", M + 6, y, 11, true, SUAVE);
            pdf.texto(limpar(t.titulo), M + 30, y, 11, false, TEXTO);
            y += 17;
        }
    }

    private String secaoImpressa = null;
    private boolean primeiroModulo = true;

    private void modulo(int n, Ajuda.Topico t) {
        // módulos seguidos; página nova no 1º, quando muda a seção ou quando sobra pouco espaço
        boolean novaSecao = !secaoAtual.equals(secaoImpressa);
        if (primeiroModulo || novaSecao || y > FIM_CONTEUDO - 180) {
            pdf.novaPagina();
            y = TOPO_CONTEUDO;
        } else {
            y += 18;
        }
        primeiroModulo = false;
        if (novaSecao && !secaoAtual.isEmpty()) {
            pdf.texto(secaoAtual.toUpperCase(), M, y, 13, true, AZUL);
            y += 8;
            pdf.linha(M, y, M + W, y, 1.2f, AZUL);
            y += 16;
            secaoImpressa = secaoAtual;
        }
        pdf.retangulo(M, y, W, 36, AZUL_ESCURO);
        pdf.texto(n + ".  " + limpar(t.titulo), M + 14, y + 24, 16, true, BRANCO);
        y += 52;

        for (Ajuda.Fala f : t.falas) {
            List<Bloco> blocos = blocos(f.html);
            float[] cor = f.humor == Dema.Humor.DICA ? DICA : f.humor == Dema.Humor.ATENCAO ? ATENCAO : null;
            float[] fundo = f.humor == Dema.Humor.DICA ? DICA_FUNDO : f.humor == Dema.Humor.ATENCAO ? ATENCAO_FUNDO : null;
            if (cor == null) {
                for (Bloco b : blocos) desenhar(b, M, W);
                y += 6;
                continue;
            }
            // quadro de dica / atenção: mede antes para não quebrar no meio da página
            float altura = 34;
            for (Bloco b : blocos) altura += medir(b, W - 30);
            if (y + altura > FIM_CONTEUDO) { pdf.novaPagina(); y = TOPO_CONTEUDO; }
            float topo = y;
            pdf.retangulo(M, topo, W, altura, fundo);
            pdf.retangulo(M, topo, 4, altura, cor);
            pdf.texto(f.humor == Dema.Humor.DICA ? "DICA" : "ATENÇÃO", M + 14, topo + 15, 8.5f, true, cor);
            y = topo + 30;
            for (Bloco b : blocos) desenhar(b, M + 14, W - 30);
            y = topo + altura + 10;
        }
    }

    // =====================================================================
    // TEXTO (HTML simples do Dema -> parágrafos, listas e negrito)
    // =====================================================================
    private static final class Trecho {
        final String texto; final boolean negrito;
        boolean colado;   // grudado na palavra anterior (ex.: o "." depois de um negrito)
        Trecho(String t, boolean n) { texto = t; negrito = n; }
    }

    private static final class Bloco {
        final boolean item;                 // item de lista (com marcador)
        final List<Trecho> trechos = new ArrayList<>();
        Bloco(boolean item) { this.item = item; }
    }

    /** "<b>", "<ul><li>", "<br><br>" do texto do Dema viram blocos com negrito. */
    private static List<Bloco> blocos(String html) {
        List<Bloco> lista = new ArrayList<>();
        String h = html.replace("<br><br>", "\u0001").replace("<ul>", "\u0001").replace("</ul>", "\u0001")
                .replace("<li>", "\u0002").replace("</li>", "\u0001");
        Bloco atual = null;
        boolean negrito = false;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (c == '\u0001' || c == '\u0002') {
                if (atual != null) { fechar(atual, buf, negrito); if (!atual.trechos.isEmpty()) lista.add(atual); }
                atual = c == '\u0002' ? new Bloco(true) : null;
                continue;
            }
            if (h.startsWith("<b>", i) || h.startsWith("</b>", i)) {
                if (atual == null) atual = new Bloco(false);
                fechar(atual, buf, negrito);
                negrito = h.startsWith("<b>", i);
                i += negrito ? 2 : 3;
                continue;
            }
            if (atual == null) atual = new Bloco(false);
            buf.append(c);
        }
        if (atual != null) { fechar(atual, buf, negrito); if (!atual.trechos.isEmpty()) lista.add(atual); }
        return lista;
    }

    private static void fechar(Bloco b, StringBuilder buf, boolean negrito) {
        String t = limpar(buf.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&"));
        buf.setLength(0);
        if (!t.trim().isEmpty()) b.trechos.add(new Trecho(t, negrito));
    }

    /** Palavras com negrito, quebradas na largura. Cada linha = lista de {palavra, negrito}. */
    private static List<List<Trecho>> linhas(Bloco b, float largura) {
        List<List<Trecho>> linhas = new ArrayList<>();
        List<Trecho> linha = new ArrayList<>();
        float x = 0;
        float espaco = PdfSimples.larguraTexto(" ", false, TAM);
        boolean terminouComEspaco = true;
        for (Trecho t : b.trechos) {
            String[] palavras = t.texto.split(" ", -1);
            for (int i = 0; i < palavras.length; i++) {
                String p = palavras[i];
                if (p.isEmpty()) continue;
                // 1ª palavra do trecho sem espaço antes: gruda na anterior ("Início" + ".")
                boolean colado = i == 0 && !terminouComEspaco && !linha.isEmpty();
                float w = PdfSimples.larguraTexto(p, t.negrito, TAM);
                if (!colado && x > 0 && x + espaco + w > largura) {
                    linhas.add(linha);
                    linha = new ArrayList<>();
                    x = 0;
                }
                Trecho tr = new Trecho(p, t.negrito);
                tr.colado = colado;
                linha.add(tr);
                x += (x > 0 && !colado ? espaco : 0) + w;
            }
            terminouComEspaco = t.texto.endsWith(" ");
        }
        if (!linha.isEmpty()) linhas.add(linha);
        return linhas;
    }

    private float medir(Bloco b, float largura) {
        float recuo = b.item ? 16 : 0;
        return linhas(b, largura - recuo).size() * ENTRELINHA + (b.item ? 2 : 6);
    }

    private void desenhar(Bloco b, float x0, float largura) {
        float recuo = b.item ? 16 : 0;
        List<List<Trecho>> ls = linhas(b, largura - recuo);
        float espaco = PdfSimples.larguraTexto(" ", false, TAM);
        boolean primeira = true;
        for (List<Trecho> l : ls) {
            if (y + ENTRELINHA > FIM_CONTEUDO) { pdf.novaPagina(); y = TOPO_CONTEUDO; }
            if (b.item && primeira) pdf.texto("•", x0 + 4, y + 10, TAM + 1, true, AZUL);
            float x = x0 + recuo;
            boolean primeiraPalavra = true;
            for (Trecho t : l) {
                if (!primeiraPalavra && !t.colado) x += espaco;
                pdf.texto(t.texto, x, y + 10, TAM, t.negrito, t.negrito ? AZUL_ESCURO : TEXTO);
                x += PdfSimples.larguraTexto(t.texto, t.negrito, TAM);
                primeiraPalavra = false;
            }
            y += ENTRELINHA;
            primeira = false;
        }
        y += b.item ? 2 : 6;
    }

    // =====================================================================
    private void rodapes() {
        int total = pdf.numeroPaginas();
        String titulo = "Manual do NewSystem  •  versão " + util.Versao.VERSAO;
        for (int i = 1; i < total; i++) {               // capa sem rodapé
            pdf.irParaPagina(i);
            pdf.texto(titulo, M, 40, 8.5f, false, SUAVE);
            pdf.linha(M, 46, M + W, 46, 0.5f, BORDA);
            pdf.linha(M, PdfSimples.A4_ALTURA - 36, M + W, PdfSimples.A4_ALTURA - 36, 0.5f, BORDA);
            pdf.textoDireita("Página " + (i + 1) + " de " + total, M + W, PdfSimples.A4_ALTURA - 22, 8.5f, false, SUAVE);
            pdf.texto("Ajuda no sistema: botão ? do topo ou Ctrl+F1", M, PdfSimples.A4_ALTURA - 22, 8.5f, false, SUAVE);
        }
    }

    /** Troca símbolos que a fonte padrão do PDF não tem. */
    private static String limpar(String s) {
        return s == null ? "" : s.replace("✔", "(v)").replace("✉", "").replace("→", "->").replace(" ", " ");
    }

    /** O Dema desenhado numa imagem (para a capa). */
    private static BufferedImage imagemDema(int w, int h) {
        try {
            Dema d = new Dema();
            d.parar();
            d.setHumor(Dema.Humor.FELIZ);
            d.setSize(w, h);
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(new Color(10, 42, 74));
            g.fillRect(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            d.paint(g);
            g.dispose();
            return img;
        } catch (Throwable t) {
            return null;
        }
    }
}
