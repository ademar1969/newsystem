package ajuda;

import javax.swing.SwingUtilities;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.prefs.Preferences;

/**
 * Voz do Dema: síntese de voz do próprio Windows (SAPI), pela voz em português ("Maria").
 *
 * NÃO usa PowerShell: o antivírus AVG de um cliente colocou o powershell.exe do Windows em quarentena
 * por causa do PowerShell escondido com comando codificado (IDP.HELU.PSE). Agora a fala usa um VBScript
 * FIXO (ajuda_voz\falar.vbs, ao lado do sistema), rodado pelo wscript.exe, que lê o texto de um arquivo.
 *
 * A voz vem DESLIGADA: o usuário liga no alto-falante do Dema ou em Ajuda > Voz do Dema.
 * Se não houver voz em português, o Dema continua só com o balão.
 */
public final class Voz {

    public static final int OK = 0, SEM_VOZ_PT = 3;

    private static final Preferences PREF = Preferences.userNodeForPackage(Voz.class);
    /** Chave nova: quem tinha a voz ligada na versão com PowerShell começa com ela desligada. */
    private static final String CHAVE = "vozLigada";
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");
    private static Process atual;
    private static volatile boolean semVozPt;
    private static int geracao;

    /** Script fixo: arg 0 = arquivo com o texto (Unicode). Sai com 3 se não houver voz em português. */
    private static final String VBS =
            "Option Explicit\r\n"
            + "Dim fso, f, texto, v, vozes, i, lang, achou\r\n"
            + "Set fso = CreateObject(\"Scripting.FileSystemObject\")\r\n"
            + "Set f = fso.OpenTextFile(WScript.Arguments(0), 1, False, -1)\r\n"
            + "texto = f.ReadAll\r\n"
            + "f.Close\r\n"
            + "Set v = CreateObject(\"SAPI.SpVoice\")\r\n"
            + "Set vozes = v.GetVoices\r\n"
            + "achou = False\r\n"
            + "For i = 0 To vozes.Count - 1\r\n"
            + "  lang = LCase(vozes.Item(i).GetAttribute(\"Language\"))\r\n"
            + "  If InStr(lang, \"416\") > 0 Or InStr(lang, \"816\") > 0 Then\r\n"
            + "    Set v.Voice = vozes.Item(i)\r\n"
            + "    achou = True\r\n"
            + "    Exit For\r\n"
            + "  End If\r\n"
            + "Next\r\n"
            + "If Not achou Then WScript.Quit 3\r\n"
            + "v.Rate = 1\r\n"
            + "v.Volume = 100\r\n"
            + "v.Speak texto\r\n"
            + "WScript.Quit 0\r\n";

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(Voz::parar));
    }

    private Voz() { }

    public interface Fim { void terminou(int codigo); }

    /** Voz ligada pelo usuário (padrão: DESLIGADA). */
    public static boolean ligada() { return PREF.getBoolean(CHAVE, false); }

    public static void setLigada(boolean v) {
        PREF.putBoolean(CHAVE, v);
        if (!v) parar();
    }

    /** Há como falar neste computador? */
    public static boolean disponivel() { return WINDOWS && !semVozPt; }

    public static synchronized void parar() {
        geracao++;
        if (atual != null) {
            atual.destroy();
            atual = null;
        }
    }

    /** Pasta da voz: ajuda_voz ao lado do sistema (ou a pasta do usuário, se não der para gravar lá). */
    private static File pasta() {
        File base = null;
        try { base = util.Conexao.pastaDoSistema(); } catch (Throwable ignorado) { }
        File p = new File(base != null ? base : new File(System.getProperty("user.home")), "ajuda_voz");
        if (!p.isDirectory() && !p.mkdirs()) p = new File(System.getProperty("user.home"), "NewSystem_ajuda_voz");
        p.mkdirs();
        return p;
    }

    /**
     * Fala o texto em segundo plano (interrompe a fala anterior).
     * aoTerminar roda no EDT com o código de saída (OK, SEM_VOZ_PT ou outro erro).
     */
    public static void falar(String texto, Fim aoTerminar) {
        final int minha;
        synchronized (Voz.class) {
            parar();
            minha = geracao;
        }
        if (!disponivel() || !ligada()) {
            if (aoTerminar != null) SwingUtilities.invokeLater(() -> aoTerminar.terminou(-1));
            return;
        }
        final String falado = paraFala(texto);
        Thread t = new Thread(() -> {
            int codigo;
            try {
                File dir = pasta();
                File vbs = new File(dir, "falar.vbs");
                byte[] conteudo = VBS.getBytes(StandardCharsets.US_ASCII);
                if (!vbs.isFile() || vbs.length() != conteudo.length) {
                    try (OutputStream o = new FileOutputStream(vbs)) { o.write(conteudo); }
                }
                // texto em Unicode (UTF-16LE com BOM): o VBScript lê os acentos certinho
                File txt = new File(dir, "fala.txt");
                try (OutputStream o = new FileOutputStream(txt)) {
                    o.write(new byte[]{(byte) 0xFF, (byte) 0xFE});
                    o.write(falado.getBytes(StandardCharsets.UTF_16LE));
                }
                ProcessBuilder pb = new ProcessBuilder("wscript.exe", "//B", "//Nologo",
                        vbs.getAbsolutePath(), txt.getAbsolutePath());
                pb.redirectErrorStream(true);
                pb.redirectOutput(new File("NUL"));   // Java 8 não tem Redirect.DISCARD
                Process p;
                synchronized (Voz.class) {
                    if (minha != geracao) return;          // já pediram outra fala
                    p = pb.start();
                    atual = p;
                }
                codigo = p.waitFor();
                if (codigo == SEM_VOZ_PT) semVozPt = true;
            } catch (Exception e) {
                codigo = 1;
            }
            final int c = codigo;
            synchronized (Voz.class) {
                if (minha != geracao) return;              // foi interrompida: quem interrompeu cuida da tela
                atual = null;
            }
            if (aoTerminar != null) SwingUtilities.invokeLater(() -> aoTerminar.terminou(c));
        }, "Voz do Dema");
        t.setDaemon(true);
        t.start();
    }

    /** Ajustes para a voz ler melhor siglas e símbolos. */
    static String paraFala(String t) {
        String s = t.replaceAll("<[^>]+>", " ")
                .replace("NFC-e", "N F C e").replace("NF-e", "N F e")
                .replace("Ctrl+", "Control mais ").replace("ex.:", "por exemplo,")
                .replace("SEFAZ", "Sefaz").replace("•", ",").replace("*", "")
                .replace("→", ",").replace(" / ", " ou ")
                .replaceAll("\\s+", " ").trim();
        return s.length() > 3000 ? s.substring(0, 3000) : s;
    }
}
