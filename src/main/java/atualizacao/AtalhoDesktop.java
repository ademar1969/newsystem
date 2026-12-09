package atualizacao;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Ícone do NewSystem na Área de Trabalho, com a versão no nome ("NewSystem 1.5.3").
 *
 *  - aponta para o NewSystemV1.jar em uso (javaw -jar), com "Iniciar em" = pasta do sistema;
 *  - imagem: o logo da empresa (o mesmo do DANFE) ou um ícone padrão "NS";
 *  - a cada versão nova troca o ícone (apaga só os "NewSystem x.y.z" criados por ele);
 *  - SEM PowerShell (o AVG bloqueia): um VBScript fixo (WScript.Shell.CreateShortcut) pelo wscript.exe.
 *    A pasta da Área de Trabalho vem do próprio Windows (funciona também com Área de Trabalho no OneDrive).
 */
public final class AtalhoDesktop {

    private static final Preferences PREF = Preferences.userNodeForPackage(AtalhoDesktop.class);
    private static final Color AZUL = new Color(10, 42, 74);

    /** Script fixo. Args: 0 nome do atalho, 1 javaw, 2 jar, 3 pasta, 4 ícone, 5 descrição. Sai com 0 se criou. */
    private static final String VBS =
            "Option Explicit\r\n"
            + "Dim sh, fso, desk, f, re, lnk\r\n"
            + "Set sh = CreateObject(\"WScript.Shell\")\r\n"
            + "Set fso = CreateObject(\"Scripting.FileSystemObject\")\r\n"
            + "desk = sh.SpecialFolders(\"Desktop\")\r\n"
            + "Set re = New RegExp\r\n"
            + "re.IgnoreCase = True\r\n"
            + "re.Pattern = \"^NewSystem \\d+\\.\\d+\\.\\d+\\.lnk$\"\r\n"
            + "For Each f In fso.GetFolder(desk).Files\r\n"
            + "  If re.Test(f.Name) And LCase(f.Name) <> LCase(WScript.Arguments(0) & \".lnk\") Then f.Delete True\r\n"
            + "Next\r\n"
            + "Set lnk = sh.CreateShortcut(desk & \"\\\" & WScript.Arguments(0) & \".lnk\")\r\n"
            + "lnk.TargetPath = WScript.Arguments(1)\r\n"
            + "lnk.Arguments = \"-jar \"\"\" & WScript.Arguments(2) & \"\"\"\"\r\n"
            + "lnk.WorkingDirectory = WScript.Arguments(3)\r\n"
            + "If fso.FileExists(WScript.Arguments(4)) Then lnk.IconLocation = WScript.Arguments(4) & \",0\"\r\n"
            + "lnk.Description = WScript.Arguments(5)\r\n"
            + "lnk.Save\r\n"
            + "WScript.Quit 0\r\n";

    private AtalhoDesktop() { }

    /** Ao entrar: cria/atualiza o ícone se ainda não foi criado nesta versão (em segundo plano). */
    public static void garantirAoEntrar() {
        if (Atualizador.jarEmUso() == null) return;                 // rodando pelo IntelliJ: não mexe
        if (util.Versao.VERSAO.equals(PREF.get("atalhoVersao", ""))) return;
        Thread t = new Thread(() -> {
            String erro = criar();
            if (erro == null) PREF.put("atalhoVersao", util.Versao.VERSAO);
            else System.err.println("[Atalho] " + erro);
        }, "atalho-desktop");
        t.setDaemon(true);
        t.start();
    }

    /** Cria o ícone agora. Devolve null se deu certo, ou a mensagem do problema. */
    public static String criar() {
        File jar = Atualizador.jarEmUso();
        if (jar == null) return "O sistema não está rodando pelo NewSystemV1.jar (ex.: aberto pelo IntelliJ).";
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return "Só funciona no Windows.";
        try {
            File pasta = jar.getParentFile();
            File dir = new File(pasta, "atalho");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                dir = new File(System.getProperty("user.home"), "NewSystem_atalho");
                dir.mkdirs();
            }
            File ico = new File(dir, "newsystem.ico");
            gravarIco(ico);
            File vbs = new File(dir, "criar_atalho.vbs");
            try (OutputStream o = new FileOutputStream(vbs)) { o.write(VBS.getBytes(StandardCharsets.US_ASCII)); }

            String javaw = new File(new File(System.getProperty("java.home"), "bin"), "javaw.exe").getAbsolutePath();
            String nome = "NewSystem " + util.Versao.VERSAO;
            Process p = new ProcessBuilder("wscript.exe", "//B", "//Nologo", vbs.getAbsolutePath(), nome, javaw,
                    jar.getAbsolutePath(), pasta.getAbsolutePath(), ico.getAbsolutePath(),
                    "NewSystem - versão " + util.Versao.texto()).start();
            int c = p.waitFor();
            return c == 0 ? null : "O Windows não criou o atalho (código " + c + ").";
        } catch (Exception e) {
            return "Não foi possível criar o ícone: " + e.getMessage();
        }
    }

    // =====================================================================
    // ÍCONE (.ico com imagens PNG: 16, 32, 48 e 256)
    // =====================================================================
    static void gravarIco(File destino) throws Exception {
        BufferedImage base = null;
        try { base = visao.LogoSistema.imagem(); } catch (Throwable ignorado) { }
        int[] tamanhos = {16, 32, 48, 256};
        List<byte[]> pngs = new ArrayList<>();
        for (int t : tamanhos) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ImageIO.write(desenhar(base, t), "png", b);
            pngs.add(b.toByteArray());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        le16(out, 0); le16(out, 1); le16(out, tamanhos.length);         // ICONDIR
        int offset = 6 + 16 * tamanhos.length;
        for (int i = 0; i < tamanhos.length; i++) {                     // ICONDIRENTRY
            int t = tamanhos[i];
            out.write(t >= 256 ? 0 : t);
            out.write(t >= 256 ? 0 : t);
            out.write(0); out.write(0);
            le16(out, 1); le16(out, 32);
            le32(out, pngs.get(i).length);
            le32(out, offset);
            offset += pngs.get(i).length;
        }
        for (byte[] png : pngs) out.write(png);
        try (OutputStream o = new FileOutputStream(destino)) { o.write(out.toByteArray()); }
    }

    /** Logo centralizado num quadrado transparente; sem logo, um quadrado azul com "NS". */
    private static BufferedImage desenhar(BufferedImage logo, int t) {
        BufferedImage img = new BufferedImage(t, t, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (logo != null) {
            double esc = Math.min(t / (double) logo.getWidth(), t / (double) logo.getHeight());
            int w = Math.max(1, (int) Math.round(logo.getWidth() * esc));
            int h = Math.max(1, (int) Math.round(logo.getHeight() * esc));
            g.drawImage(logo, (t - w) / 2, (t - h) / 2, w, h, null);
        } else {
            int r = Math.max(3, t / 5);
            g.setColor(AZUL);
            g.fillRoundRect(0, 0, t, t, r, r);
            g.setColor(Color.WHITE);
            g.setFont(new Font("Segoe UI", Font.BOLD, Math.max(7, (int) (t * 0.5))));
            FontMetrics fm = g.getFontMetrics();
            String s = "NS";
            g.drawString(s, (t - fm.stringWidth(s)) / 2, (t - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
        return img;
    }

    private static void le16(ByteArrayOutputStream o, int v) { o.write(v & 0xFF); o.write((v >> 8) & 0xFF); }

    private static void le32(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF); o.write((v >> 16) & 0xFF); o.write((v >> 24) & 0xFF);
    }
}
