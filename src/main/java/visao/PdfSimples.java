package visao;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Gerador de PDF simples, SEM bibliotecas externas (texto, linhas, retângulos,
 * cores e código de barras Code 128). Usado pelo Pedido A4.
 *
 * Coordenadas em pontos (1 mm = 2,835 pt), com a ORIGEM NO CANTO SUPERIOR ESQUERDO
 * (y cresce para baixo), para facilitar a montagem do layout.
 * Fontes: Helvetica e Helvetica-Bold (padrão do PDF, com acentos em português).
 */
public class PdfSimples {

    public static final float A4_LARGURA = 595.28f;
    public static final float A4_ALTURA = 841.89f;

    private static final Charset WIN = Charset.forName("windows-1252");
    private static final int[] LARG_HELV = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,278,278,355,556,556,889,667,191,333,333,389,584,278,333,278,278,556,556,556,556,556,556,556,556,556,556,278,278,584,584,584,556,1015,667,667,722,722,667,611,778,722,278,500,667,556,833,722,778,667,778,722,667,611,722,667,944,667,667,611,278,278,278,469,556,333,556,556,500,556,556,278,556,556,222,222,500,222,833,556,556,556,556,333,500,278,556,500,722,500,500,500,334,260,334,584,761,556,0,222,556,333,1000,556,556,333,1000,667,333,1000,0,611,0,0,222,222,333,333,350,556,1000,333,1000,500,333,944,0,500,667,278,333,556,556,556,556,260,556,333,737,370,556,584,333,737,333,400,584,333,333,333,556,537,278,333,333,365,556,834,834,834,611,667,667,667,667,667,667,1000,722,667,667,667,667,278,278,278,278,722,722,778,778,778,778,778,584,778,722,722,722,722,667,667,611,556,556,556,556,556,556,889,500,556,556,556,556,278,278,278,278,556,556,556,556,556,556,556,584,611,556,556,556,556,500,556,500};
    private static final int[] LARG_HELV_B = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,278,333,474,556,556,889,722,238,333,333,389,584,278,333,278,278,556,556,556,556,556,556,556,556,556,556,333,333,584,584,584,611,975,722,722,722,722,667,611,778,722,278,556,722,611,833,722,778,667,778,722,667,611,722,667,944,667,667,611,333,278,333,584,556,333,556,611,556,611,556,333,611,611,278,278,556,278,889,611,611,611,611,389,556,333,611,556,778,556,556,500,389,280,389,584,761,556,0,278,556,500,1000,556,556,333,1000,667,333,1000,0,611,0,0,278,278,500,500,350,556,1000,333,1000,556,333,944,0,500,667,278,333,556,556,556,556,280,556,333,737,370,556,584,333,737,333,400,584,333,333,333,611,556,278,333,333,365,556,834,834,834,611,722,722,722,722,722,722,1000,722,667,667,667,667,278,278,278,278,722,722,778,778,778,778,778,584,778,722,722,722,722,667,667,611,556,556,556,556,556,556,889,556,556,556,556,556,278,278,278,278,611,611,611,611,611,611,611,584,611,611,611,611,611,556,611,556};
    private static final String[] CODE128 = {"212222","222122","222221","121223","121322","131222","122213","122312","132212","221213","221312","231212","112232","122132","122231","113222","123122","123221","223211","221132","221231","213212","223112","312131","311222","321122","321221","312212","322112","322211","212123","212321","232121","111323","131123","131321","112313","132113","132311","211313","231113","231311","112133","112331","132131","113123","113321","133121","313121","211331","231131","213113","213311","213131","311123","311321","331121","312113","312311","332111","314111","221411","431111","111224","111422","121124","121421","141122","141221","112214","112412","122114","122411","142112","142211","241211","221114","413111","241112","134111","111242","121142","121241","114212","124112","124211","411212","421112","421211","212141","214121","412121","111143","111341","131141","114113","114311","411113","411311","113141","114131","311141","411131","211412","211214","211232","2331112"};

    private final List<StringBuilder> paginas = new ArrayList<>();
    private StringBuilder atual;
    /** Imagens usadas (cada uma gravada uma vez e reaproveitada em todas as páginas). */
    private final List<java.awt.image.BufferedImage> imagens = new ArrayList<>();

    public PdfSimples() {
        novaPagina();
    }

    public void novaPagina() {
        atual = new StringBuilder();
        paginas.add(atual);
    }

    public int numeroPaginas() { return paginas.size(); }

    /** Seleciona a página (0 = primeira) para desenhar nela (ex.: rodapé "página x de y"). */
    public void irParaPagina(int indice) { atual = paginas.get(indice); }

    // ------------------------------------------------------------------ medidas
    public static float larguraTexto(String s, boolean negrito, float tamanho) {
        if (s == null) return 0;
        int[] t = negrito ? LARG_HELV_B : LARG_HELV;
        byte[] b = s.getBytes(WIN);
        float soma = 0;
        for (byte x : b) soma += t[x & 0xFF];
        return soma * tamanho / 1000f;
    }

    /** Quebra o texto em linhas que caibam na largura. */
    public static List<String> quebrar(String texto, boolean negrito, float tamanho, float largura) {
        List<String> linhas = new ArrayList<>();
        if (texto == null) return linhas;
        for (String paragrafo : texto.split("\n", -1)) {
            StringBuilder linha = new StringBuilder();
            for (String palavra : paragrafo.split(" ")) {
                String teste = linha.length() == 0 ? palavra : linha + " " + palavra;
                if (larguraTexto(teste, negrito, tamanho) <= largura || linha.length() == 0) {
                    linha.setLength(0);
                    linha.append(teste);
                } else {
                    linhas.add(linha.toString());
                    linha.setLength(0);
                    linha.append(palavra);
                }
            }
            linhas.add(linha.toString());
        }
        return linhas;
    }

    /** Corta o texto com "..." se passar da largura. */
    public static String cortar(String s, boolean negrito, float tamanho, float largura) {
        if (s == null) return "";
        if (larguraTexto(s, negrito, tamanho) <= largura) return s;
        String r = s;
        while (r.length() > 1 && larguraTexto(r + "...", negrito, tamanho) > largura) r = r.substring(0, r.length() - 1);
        return r + "...";
    }

    // ------------------------------------------------------------------ desenho
    /** Texto com a linha de base em y (coordenada a partir do topo). */
    public void texto(String s, float x, float y, float tamanho, boolean negrito, float[] rgb) {
        if (s == null || s.isEmpty()) return;
        cor(rgb, false);
        atual.append("BT /").append(negrito ? "F2" : "F1").append(' ').append(n(tamanho)).append(" Tf ")
                .append(n(x)).append(' ').append(n(A4_ALTURA - y)).append(" Td ")
                .append(literal(s)).append(" Tj ET\n");
    }

    public void textoDireita(String s, float xDireita, float y, float tamanho, boolean negrito, float[] rgb) {
        texto(s, xDireita - larguraTexto(s, negrito, tamanho), y, tamanho, negrito, rgb);
    }

    public void textoCentro(String s, float xCentro, float y, float tamanho, boolean negrito, float[] rgb) {
        texto(s, xCentro - larguraTexto(s, negrito, tamanho) / 2f, y, tamanho, negrito, rgb);
    }

    /** Retângulo preenchido (y = topo do retângulo). */
    public void retangulo(float x, float y, float w, float h, float[] preenchimento) {
        cor(preenchimento, false);
        atual.append(n(x)).append(' ').append(n(A4_ALTURA - y - h)).append(' ')
                .append(n(w)).append(' ').append(n(h)).append(" re f\n");
    }

    /** Contorno de retângulo. */
    public void moldura(float x, float y, float w, float h, float espessura, float[] rgb) {
        cor(rgb, true);
        atual.append(n(espessura)).append(" w ")
                .append(n(x)).append(' ').append(n(A4_ALTURA - y - h)).append(' ')
                .append(n(w)).append(' ').append(n(h)).append(" re S\n");
    }

    public void linha(float x1, float y1, float x2, float y2, float espessura, float[] rgb) {
        cor(rgb, true);
        atual.append(n(espessura)).append(" w ")
                .append(n(x1)).append(' ').append(n(A4_ALTURA - y1)).append(" m ")
                .append(n(x2)).append(' ').append(n(A4_ALTURA - y2)).append(" l S\n");
    }

    /** Linha tracejada (para assinatura / recorte). */
    public void linhaTracejada(float x1, float y1, float x2, float y2, float espessura, float[] rgb) {
        atual.append("[3 2] 0 d\n");
        linha(x1, y1, x2, y2, espessura, rgb);
        atual.append("[] 0 d\n");
    }

    /**
     * Imagem (PNG/JPG já lido, com transparência) no retângulo x, y (topo), w x h.
     * A mesma imagem usada em várias páginas é gravada uma vez só.
     */
    public void imagem(java.awt.image.BufferedImage img, float x, float y, float w, float h) {
        if (img == null || w <= 0 || h <= 0) return;
        int idx = -1;
        for (int i = 0; i < imagens.size(); i++) if (imagens.get(i) == img) idx = i;
        if (idx < 0) { imagens.add(img); idx = imagens.size() - 1; }
        atual.append("q ").append(n(w)).append(" 0 0 ").append(n(h)).append(' ')
                .append(n(x)).append(' ').append(n(A4_ALTURA - y - h)).append(" cm /Im").append(idx).append(" Do Q\n");
    }

    /** Código de barras Code 128 (conjunto B), largura do módulo em pontos. */
    public float codigoBarras(String dados, float x, float y, float altura, float modulo) {
        List<Integer> codigos = new ArrayList<>();
        codigos.add(104); // START B
        int soma = 104;
        byte[] b = dados.getBytes(WIN);
        for (int i = 0; i < b.length; i++) {
            int v = (b[i] & 0xFF) - 32;
            if (v < 0 || v > 94) v = 0;
            codigos.add(v);
            soma += v * (i + 1);
        }
        codigos.add(soma % 103);
        codigos.add(106); // STOP
        float cx = x;
        atual.append("0 0 0 rg\n");
        for (int c : codigos) {
            String p = CODE128[c];
            for (int i = 0; i < p.length(); i++) {
                float w = (p.charAt(i) - '0') * modulo;
                if (i % 2 == 0) {
                    atual.append(n(cx)).append(' ').append(n(A4_ALTURA - y - altura)).append(' ')
                            .append(n(w)).append(' ').append(n(altura)).append(" re f\n");
                }
                cx += w;
            }
        }
        return cx - x;
    }

    public static float larguraCodigoBarras(String dados, float modulo) {
        // start(11) + dados(11 cada) + verificador(11) + stop(13)
        return (11 + dados.length() * 11 + 11 + 13) * modulo;
    }

    // ------------------------------------------------------------------ gravação
    public void salvar(File arquivo) throws IOException {
        List<byte[]> objetos = new ArrayList<>();
        int total = paginas.size();
        // 1 catalog, 2 pages, 3 F1, 4 F2, depois (page, content) por página, depois (imagem, mascara) por imagem
        int primeiraImagem = 5 + total * 2;
        StringBuilder xobj = new StringBuilder();
        for (int i = 0; i < imagens.size(); i++) xobj.append("/Im").append(i).append(' ').append(primeiraImagem + i * 2).append(" 0 R ");
        String recursoImagens = imagens.isEmpty() ? "" : " /XObject << " + xobj + ">>";
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < total; i++) kids.append(5 + i * 2).append(" 0 R ");
        objetos.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        objetos.add(ascii("<< /Type /Pages /Kids [" + kids + "] /Count " + total + " >>"));
        objetos.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"));
        objetos.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"));
        for (int i = 0; i < total; i++) {
            int conteudo = 6 + i * 2;
            objetos.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + n(A4_LARGURA) + " " + n(A4_ALTURA)
                    + "] /Resources << /Font << /F1 3 0 R /F2 4 0 R >>" + recursoImagens + " >> /Contents " + conteudo + " 0 R >>"));
            byte[] dados = paginas.get(i).toString().getBytes(WIN);
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            s.write(ascii("<< /Length " + dados.length + " >>\nstream\n"));
            s.write(dados);
            s.write(ascii("\nendstream"));
            objetos.add(s.toByteArray());
        }
        for (int i = 0; i < imagens.size(); i++) {
            java.awt.image.BufferedImage img = imagens.get(i);
            int w = img.getWidth(), h = img.getHeight();
            if (Math.max(w, h) > 600) {      // logo muito grande: reduz (o PDF fica leve e a impressao continua nitida)
                double f = 600.0 / Math.max(w, h);
                int nw = Math.max(1, (int) Math.round(w * f)), nh = Math.max(1, (int) Math.round(h * f));
                java.awt.image.BufferedImage r = new java.awt.image.BufferedImage(nw, nh, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D g = r.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(img, 0, 0, nw, nh, null);
                g.dispose();
                img = r;
                w = nw;
                h = nh;
            }
            byte[] rgbBytes = new byte[w * h * 3];
            byte[] alfa = new byte[w * h];
            int k = 0;
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    int argb = img.getRGB(xx, yy);
                    rgbBytes[k * 3] = (byte) (argb >> 16);
                    rgbBytes[k * 3 + 1] = (byte) (argb >> 8);
                    rgbBytes[k * 3 + 2] = (byte) argb;
                    alfa[k++] = (byte) (argb >>> 24);
                }
            }
            int mascara = primeiraImagem + i * 2 + 1;
            objetos.add(fluxo("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /SMask " + mascara + " 0 R", comprimir(rgbBytes)));
            objetos.add(fluxo("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                    + " /ColorSpace /DeviceGray /BitsPerComponent 8", comprimir(alfa)));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(ascii("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n"));
        long[] posicoes = new long[objetos.size()];
        for (int i = 0; i < objetos.size(); i++) {
            posicoes[i] = out.size();
            out.write(ascii((i + 1) + " 0 obj\n"));
            out.write(objetos.get(i));
            out.write(ascii("\nendobj\n"));
        }
        long xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objetos.size() + 1) + "\n0000000000 65535 f \n");
        for (long p : posicoes) x.append(String.format(Locale.ROOT, "%010d 00000 n \n", p));
        x.append("trailer\n<< /Size ").append(objetos.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                .append(xref).append("\n%%EOF\n");
        out.write(ascii(x.toString()));

        File pasta = arquivo.getParentFile();
        if (pasta != null) pasta.mkdirs();
        try (FileOutputStream f = new FileOutputStream(arquivo)) {
            out.writeTo(f);
        }
    }

    private static byte[] comprimir(byte[] dados) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (java.util.zip.DeflaterOutputStream z = new java.util.zip.DeflaterOutputStream(b,
                new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION))) {
            z.write(dados);
        }
        return b.toByteArray();
    }

    /** Objeto stream com /Filter /FlateDecode (dicionario sem o ">>" final). */
    private static byte[] fluxo(String dicionario, byte[] dados) throws IOException {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        s.write(ascii(dicionario + " /Filter /FlateDecode /Length " + dados.length + " >>\nstream\n"));
        s.write(dados);
        s.write(ascii("\nendstream"));
        return s.toByteArray();
    }

    // ------------------------------------------------------------------ auxiliares
    private void cor(float[] rgb, boolean contorno) {
        if (rgb == null) rgb = new float[]{0, 0, 0};
        atual.append(n(rgb[0])).append(' ').append(n(rgb[1])).append(' ').append(n(rgb[2]))
                .append(contorno ? " RG\n" : " rg\n");
    }

    private static String literal(String s) {
        StringBuilder sb = new StringBuilder("(");
        for (char c : s.toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') sb.append('\\');
            if (c == '\r' || c == '\n' || c == '\t') c = ' ';
            // caracteres fora do Windows-1252 viram '?'
            if (!WIN.newEncoder().canEncode(c)) c = '?';
            sb.append(c);
        }
        return sb.append(')').toString();
    }

    private static String n(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(Charset.forName("ISO-8859-1"));
    }

    /** Cor a partir de 0-255. */
    public static float[] rgb(int r, int g, int b) {
        return new float[]{r / 255f, g / 255f, b / 255f};
    }
}
