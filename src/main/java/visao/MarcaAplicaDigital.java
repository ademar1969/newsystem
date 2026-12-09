package visao;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

/**
 * Selo pequeno "Aplica Digital" (quem desenvolveu o sistema): ícone + nome.
 * Aparece no rodapé do login e na barra de status do Menu Principal.
 * Clique abre o site aplicadigital.app.br. Sem a imagem, mostra só o texto (nada quebra).
 */
public final class MarcaAplicaDigital {

    public static final String SITE = "https://aplicadigital.app.br";
    private static BufferedImage imagem;
    private static boolean lido;

    private MarcaAplicaDigital() { }

    /** Selo com ícone da altura dada e texto em cinza (cor) do tamanho dado. */
    public static JLabel selo(int altura, float tamanhoFonte, Color cor) {
        JLabel l = new JLabel("<html><span style='color:" + hex(cor) + "'>Aplica</span>"
                + "<b style='color:#0A6ED1'>Digital</b></html>");
        BufferedImage img = imagem();
        if (img != null) l.setIcon(new ImageIcon(img.getScaledInstance(altura, altura, Image.SCALE_SMOOTH)));
        l.setIconTextGap(5);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, tamanhoFonte));
        l.setToolTipText("Desenvolvido por Aplica Digital - aplicadigital.app.br");
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                try { Desktop.getDesktop().browse(new java.net.URI(SITE)); } catch (Exception ignorado) { }
            }
        });
        return l;
    }

    private static synchronized BufferedImage imagem() {
        if (lido) return imagem;
        lido = true;
        try (java.io.InputStream in = MarcaAplicaDigital.class.getResourceAsStream("/imagens/aplicadigital.png")) {
            if (in != null) imagem = ImageIO.read(in);
        } catch (Exception e) {
            System.err.println("[AplicaDigital] Ícone não carregado: " + e.getMessage());
        }
        return imagem;
    }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }
}
