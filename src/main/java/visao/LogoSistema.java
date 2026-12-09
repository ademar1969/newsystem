package visao;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Logo da empresa nas telas do sistema (login, menu principal e icone das janelas).
 * Usa o MESMO arquivo do DANFE: LOGO_DANFE do emitente.properties (padrao C:/certificados/logo.png).
 * Sem arquivo, as telas ficam como antes (nada quebra).
 */
public final class LogoSistema {

    private static BufferedImage imagem;
    private static boolean lido;

    private LogoSistema() { }

    /** Esquece o logo lido (chamado depois de salvar a Configuracao Fiscal com outro arquivo). */
    public static synchronized void recarregar() {
        lido = false;
        imagem = null;
    }

    /** Imagem original (null se nao houver logo configurado). */
    public static synchronized BufferedImage imagem() {
        if (lido) return imagem;
        lido = true;
        String caminho = "";
        try {
            fiscal.ConfigFiscal.carregar();
            caminho = fiscal.ConfigFiscal.LOGO_DANFE == null ? "" : fiscal.ConfigFiscal.LOGO_DANFE.trim();
        } catch (Throwable semConfig) {
            // emitente.properties ainda nao configurado: tenta o local padrao
            caminho = "C:/certificados/logo.png";
        }
        if (caminho.isEmpty()) return null;   // logo removido na Configuracao Fiscal
        try {
            File f = new File(caminho);
            if (f.isFile()) imagem = ImageIO.read(f);
        } catch (Exception e) {
            System.err.println("[Logo] Nao foi possivel ler " + caminho + ": " + e.getMessage());
        }
        return imagem;
    }

    /** Logo redimensionado (alta qualidade) para caber em altura x altura. null se nao houver logo. */
    public static ImageIcon icone(int altura) {
        BufferedImage img = imagem();
        if (img == null) return null;
        return new ImageIcon(redimensionar(img, altura));
    }

    /** Icone da janela e da barra de tarefas do Windows. */
    public static void aplicarIcone(Window janela) {
        BufferedImage img = imagem();
        if (img == null || janela == null) return;
        List<Image> tamanhos = new ArrayList<>();
        for (int t : new int[]{16, 24, 32, 48, 64, 128}) tamanhos.add(redimensionar(img, t));
        janela.setIconImages(tamanhos);
    }

    private static BufferedImage redimensionar(BufferedImage img, int altura) {
        int largura = Math.max(1, Math.round(img.getWidth() * (altura / (float) img.getHeight())));
        // reduz em etapas (fica nitido mesmo em tamanhos pequenos)
        BufferedImage atual = img;
        int w = img.getWidth(), h = img.getHeight();
        while (w / 2 >= largura && h / 2 >= altura) {
            w /= 2;
            h /= 2;
            atual = desenhar(atual, w, h);
        }
        return desenhar(atual, largura, altura);
    }

    private static BufferedImage desenhar(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }
}
