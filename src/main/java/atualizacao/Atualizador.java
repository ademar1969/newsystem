package atualizacao;

import agente.Json;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.prefs.Preferences;
import java.util.zip.ZipFile;

/**
 * ============================================================================
 *  ATUALIZAÇÃO AUTOMÁTICA PELO GITHUB (NewSystem)
 * ============================================================================
 *  Cada versão nova é publicada como um "Release" no GitHub:
 *    - tag ........ v1.3.2            (o mesmo número do util.Versao)
 *    - anexo ...... NewSystemV1.jar
 *    - descrição .. as principais mudanças (aparecem para o usuário)
 *
 *  Ao entrar no sistema: consulta o último release. Se for mais novo, pergunta;
 *  com a permissão do usuário baixa o jar (barra de progresso), confere o arquivo,
 *  guarda o jar atual como NewSystemV1.jar.bak, troca (classe Trocador, sem PowerShell) e abre o sistema de novo.
 *  Depois de atualizado, mostra a janela "O que mudou".
 *
 *  Configuração: atualizacao.properties, na pasta do NewSystemV1.jar
 *    repositorio=usuario/newsystem     (em branco = não procura atualização)
 *    verificar=true
 * ============================================================================
 */
public final class Atualizador {

    private static final String ARQ_CONFIG = "atualizacao.properties";
    private static final String NOME_JAR = "NewSystemV1.jar";
    private static final String AGENTE = "NewSystem-Atualizador";
    private static final Preferences PREF = Preferences.userNodeForPackage(Atualizador.class);
    private static final Color AZUL_ESCURO = new Color(10, 42, 74);

    /** Release encontrado no GitHub. */
    public static final class Release {
        public String versao = "";       // "1.3.2"
        public String tag = "";          // "v1.3.2"
        public String titulo = "";
        public String notas = "";        // descrição (markdown)
        public String urlJar = "";
        public long tamanho;
        public String pagina = "";       // html_url
    }

    private Atualizador() { }

    // =====================================================================
    // AO ENTRAR NO SISTEMA
    // =====================================================================
    /**
     * Chamado pelo Menu Principal depois do login: mostra "O que mudou" se acabou de atualizar
     * e, em segundo plano, procura versão nova no GitHub.
     */
    public static void aoEntrar(JFrame dono) {
        if (avisarTrocaQueFalhou(dono)) return;   // escolheu tentar de novo: o sistema vai fechar
        mostrarNovidadesSeAtualizou(dono);
        Properties cfg = config();
        String repo = cfg.getProperty("repositorio", "").trim();
        if (repo.isEmpty() || !"true".equalsIgnoreCase(cfg.getProperty("verificar", "true").trim())) return;
        Thread t = new Thread(() -> {
            try {
                Release r = ultimoRelease(repo);
                if (r != null && versaoMaior(r.versao, util.Versao.VERSAO)) {
                    SwingUtilities.invokeLater(() -> perguntar(dono, r));
                }
            } catch (Exception e) {
                System.err.println("[Atualização] Não foi possível consultar o GitHub: " + e.getMessage());
            }
        }, "verifica-atualizacao");
        t.setDaemon(true);
        t.start();
    }

    /** Menu Ajuda > Procurar atualização: mesma coisa, mas avisa também quando já está atualizado. */
    public static void verificarAgora(JFrame dono) {
        String repo = config().getProperty("repositorio", "").trim();
        if (repo.isEmpty()) {
            JOptionPane.showMessageDialog(dono, "O repositório do GitHub ainda não foi configurado.\n\n"
                            + "Preencha \"repositorio=usuario/nome\" no arquivo:\n" + arquivoConfig().getAbsolutePath(),
                    "Atualização", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        dono.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            Release r = ultimoRelease(repo);
            if (r == null) {
                JOptionPane.showMessageDialog(dono, "Nenhuma versão publicada no GitHub (" + repo + ").",
                        "Atualização", JOptionPane.INFORMATION_MESSAGE);
            } else if (versaoMaior(r.versao, util.Versao.VERSAO)) {
                perguntar(dono, r);
            } else {
                JOptionPane.showMessageDialog(dono, "O NewSystem está atualizado (versão " + util.Versao.VERSAO + ").",
                        "Atualização", JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(dono, "Não foi possível consultar o GitHub:\n" + e.getMessage(),
                    "Atualização", JOptionPane.WARNING_MESSAGE);
        } finally {
            dono.setCursor(Cursor.getDefaultCursor());
        }
    }

    // =====================================================================
    // GITHUB
    // =====================================================================
    /** Último release publicado (null se não houver ou se não tiver o NewSystemV1.jar anexado). */
    @SuppressWarnings("unchecked")
    static Release ultimoRelease(String repo) throws Exception {
        String json = get("https://api.github.com/repos/" + repo + "/releases/latest");
        if (json == null) return null;
        return montar(Json.lerObjeto(json));
    }

    /** Release de uma versão (para mostrar "O que mudou" quando as notas não foram guardadas). */
    static Release releaseDaVersao(String repo, String versao) throws Exception {
        String json = get("https://api.github.com/repos/" + repo + "/releases/tags/v" + versao);
        if (json == null) json = get("https://api.github.com/repos/" + repo + "/releases/tags/" + versao);
        return json == null ? null : montar(Json.lerObjeto(json));
    }

    @SuppressWarnings("unchecked")
    private static Release montar(Map<String, Object> m) {
        Release r = new Release();
        r.tag = Json.str(m, "tag_name");
        r.versao = r.tag.replaceFirst("^[vV]", "").trim();
        r.titulo = Json.str(m, "name");
        r.notas = Json.str(m, "body");
        r.pagina = Json.str(m, "html_url");
        List<Object> assets = Json.lista(m, "assets");
        if (assets != null) {
            for (Object o : assets) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> a = (Map<String, Object>) o;
                if (NOME_JAR.equalsIgnoreCase(Json.str(a, "name"))) {
                    r.urlJar = Json.str(a, "browser_download_url");
                    r.tamanho = Json.num(a, "size") == null ? 0 : Json.num(a, "size").longValue();
                }
            }
        }
        return r;
    }

    /** GET simples; null se 404 (nada publicado). */
    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", AGENTE);
        int st = c.getResponseCode();
        if (st == 404) return null;
        if (st != 200) throw new IOException("GitHub respondeu " + st);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** "1.10.0" > "1.9.3" (compara número a número). */
    public static boolean versaoMaior(String a, String b) {
        String[] x = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] y = b.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    // =====================================================================
    // PERGUNTA, DOWNLOAD E TROCA
    // =====================================================================
    private static void perguntar(JFrame dono, Release r) {
        if (r.urlJar.isEmpty()) {
            System.err.println("[Atualização] Release " + r.tag + " sem o " + NOME_JAR + " anexado.");
            return;
        }
        if (r.versao.equals(PREF.get("pularVersao", ""))) return;   // usuário escolheu pular esta versão

        JPanel p = new JPanel(new BorderLayout(0, 10));
        JLabel topo = new JLabel("<html><b style='font-size:13px'>Nova versão do NewSystem disponível!</b><br>"
                + "Versão instalada: <b>" + util.Versao.VERSAO + "</b> &nbsp;&nbsp;→&nbsp;&nbsp; nova: <b>" + r.versao + "</b>"
                + (r.tamanho > 0 ? " &nbsp;(" + (r.tamanho / (1024 * 1024)) + " MB)" : "") + "</html>");
        p.add(topo, BorderLayout.NORTH);
        JEditorPane notas = painelNotas(r.notas.isEmpty() ? "(sem descrição das mudanças)" : r.notas);
        JScrollPane sp = new JScrollPane(notas);
        sp.setPreferredSize(new Dimension(560, 260));
        sp.setBorder(BorderFactory.createTitledBorder("Principais mudanças"));
        p.add(sp, BorderLayout.CENTER);
        p.add(new JLabel("<html>O sistema baixa a versão nova, fecha, atualiza e abre de novo.<br>"
                + "A versão atual fica guardada (NewSystemV1.jar.bak) caso seja preciso voltar.</html>"), BorderLayout.SOUTH);

        Object[] op = {"Atualizar agora", "Depois", "Pular esta versão"};
        int esc = JOptionPane.showOptionDialog(dono, p, "Atualização do NewSystem", JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
        if (esc == 2) { PREF.put("pularVersao", r.versao); return; }
        if (esc != 0) return;

        File jar = jarEmUso();
        if (jar == null) {
            JOptionPane.showMessageDialog(dono, "O sistema não está rodando pelo " + NOME_JAR + " (ex.: aberto pelo IntelliJ).\n"
                    + "A atualização automática só funciona no sistema instalado.", "Atualização", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!Trocador.pastaGravavel(jar.getParentFile())) {
            JOptionPane.showMessageDialog(dono, "<html>A atualização não pode ser instalada: <b>sem permissão para gravar na pasta</b><br>"
                    + jar.getParentFile().getAbsolutePath() + "<br><br>"
                    + "Peça para quem cuida do computador rodar o <b>Liberar-e-Atualizar-NewSystem.bat</b><br>"
                    + "como administrador (botão direito &gt; Executar como administrador).<br>"
                    + "Ele libera a pasta e já instala a versão nova.</html>", "Atualização", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JOptionPane.showMessageDialog(dono, "<html>Antes de continuar, <b>feche o NewSystem nos outros lugares</b> deste computador<br>"
                + "(outra janela do sistema ou outro usuário do Windows logado).<br>"
                + "Com o sistema aberto em outro lugar, o Windows não deixa trocar o arquivo.</html>",
                "Atualização", JOptionPane.INFORMATION_MESSAGE);
        baixarEAtualizar(dono, r, jar);
    }

    // =====================================================================
    // TROCA QUE NÃO DEU CERTO NA ÚLTIMA VEZ
    // =====================================================================
    /**
     * Se o Trocador não conseguiu trocar o jar, ele deixa "atualizacao.falhou" com o motivo.
     * Mostra o motivo e oferece tentar de novo com o arquivo já baixado (NewSystemV1.jar.novo).
     * @return true se o usuário escolheu tentar de novo (o sistema vai fechar)
     */
    private static boolean avisarTrocaQueFalhou(JFrame dono) {
        File jar = jarEmUso();
        if (jar == null) return false;
        File pasta = jar.getParentFile();
        File falhou = new File(pasta, Trocador.ARQ_FALHOU);
        if (!falhou.isFile()) return false;
        Properties p = new Properties();
        try (Reader rd = new InputStreamReader(new FileInputStream(falhou), StandardCharsets.UTF_8)) {
            p.load(rd);
        } catch (IOException ignorado) { }
        String versao = p.getProperty("versao", "").trim();
        String motivo = p.getProperty("motivo", "").trim();
        if (!versao.isEmpty() && !versaoMaior(versao, util.Versao.VERSAO)) {   // já está na versão (ex.: trocado à mão)
            falhou.delete();
            new File(pasta, NOME_JAR + ".novo").delete();
            return false;
        }
        falhou.delete();
        File novo = new File(pasta, NOME_JAR + ".novo");
        boolean temNovo = novo.isFile();
        if (temNovo) {
            try { conferirJar(novo, versao); } catch (IOException e) { temNovo = false; novo.delete(); }
        }
        String txt = "<html><b style='font-size:12px'>A atualização" + (versao.isEmpty() ? "" : " para a versão " + versao)
                + " NÃO foi instalada.</b><br>O sistema continua na versão " + util.Versao.VERSAO + ".<br><br>"
                + "<b>Motivo:</b> " + esc(motivo) + "<br><br>"
                + (temNovo ? "O arquivo novo já está baixado. Feche o NewSystem nos outros lugares deste computador<br>"
                + "e clique em <b>Tentar de novo</b>.</html>"
                : "Feche o NewSystem nos outros lugares e use Ajuda &gt; Procurar atualização.</html>");
        if (!temNovo) {
            JOptionPane.showMessageDialog(dono, txt, "Atualização não instalada", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        Object[] op = {"Tentar de novo", "Depois"};
        int esc = JOptionPane.showOptionDialog(dono, txt, "Atualização não instalada", JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, op, op[0]);
        if (esc != 0) return false;
        try {
            iniciarTroca(jar, novo, versao);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(dono, "Não foi possível instalar a atualização:\n" + e.getMessage(),
                    "Atualização", JOptionPane.ERROR_MESSAGE);
            return false;
        }
        sair();
        return true;
    }

    /** Fecha o sistema para o Trocador poder mexer no jar; se algo travar o fechamento, força em 10 s. */
    private static void sair() {
        Thread forcar = new Thread(() -> {
            try { Thread.sleep(10_000); } catch (InterruptedException ignorado) { }
            Runtime.getRuntime().halt(0);
        }, "forca-saida-atualizacao");
        forcar.setDaemon(true);
        forcar.start();
        System.exit(0);
    }

    private static void baixarEAtualizar(JFrame dono, Release r, File jar) {
        File novo = new File(jar.getParentFile(), NOME_JAR + ".novo");

        // ---- janela com a barra de progresso
        JDialog d = new JDialog(dono, "Atualizando o NewSystem", Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel raiz = new JPanel(new BorderLayout(0, 10));
        raiz.setBorder(new EmptyBorder(16, 18, 16, 18));
        JLabel lbl = new JLabel("Baixando a versão " + r.versao + "...");
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 13f));
        lbl.setForeground(AZUL_ESCURO);
        JProgressBar barra = new JProgressBar(0, 100);
        barra.setStringPainted(true);
        barra.setPreferredSize(new Dimension(440, 24));
        if (r.tamanho <= 0) barra.setIndeterminate(true);
        JLabel det = new JLabel(" ");
        raiz.add(lbl, BorderLayout.NORTH);
        raiz.add(barra, BorderLayout.CENTER);
        raiz.add(det, BorderLayout.SOUTH);
        d.setContentPane(raiz);
        d.pack();
        d.setLocationRelativeTo(dono);

        SwingWorker<Void, long[]> w = new SwingWorker<Void, long[]>() {
            @Override protected Void doInBackground() throws Exception {
                HttpURLConnection c = (HttpURLConnection) new URL(r.urlJar).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", AGENTE);
                c.setInstanceFollowRedirects(true);
                if (c.getResponseCode() != 200) throw new IOException("Download respondeu " + c.getResponseCode());
                long total = r.tamanho > 0 ? r.tamanho : c.getContentLengthLong();
                long lido = 0;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(novo)) {
                    byte[] b = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        out.write(b, 0, n);
                        lido += n;
                        publish(new long[]{lido, total});
                    }
                }
                if (r.tamanho > 0 && novo.length() != r.tamanho) {
                    throw new IOException("Arquivo incompleto (" + novo.length() + " de " + r.tamanho + " bytes).");
                }
                conferirJar(novo, r.versao);
                return null;
            }

            @Override protected void process(List<long[]> v) {
                long[] u = v.get(v.size() - 1);
                if (u[1] > 0) {
                    barra.setIndeterminate(false);
                    int pct = (int) (u[0] * 100 / u[1]);
                    barra.setValue(pct);
                    det.setText(String.format("%.1f de %.1f MB", u[0] / 1048576.0, u[1] / 1048576.0));
                } else {
                    det.setText(String.format("%.1f MB", u[0] / 1048576.0));
                }
            }

            @Override protected void done() {
                try {
                    get();
                } catch (Exception e) {
                    d.dispose();
                    novo.delete();
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(dono, "Não foi possível baixar a atualização:\n" + c.getMessage()
                            + "\n\nO sistema continua na versão " + util.Versao.VERSAO + ".", "Atualização", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                barra.setIndeterminate(true);
                barra.setString("Instalando...");
                lbl.setText("Instalando a versão " + r.versao + " e reiniciando...");
                guardarNotas(jar.getParentFile(), r);
                try {
                    iniciarTroca(jar, novo, r.versao);
                } catch (Exception e) {
                    d.dispose();
                    JOptionPane.showMessageDialog(dono, "Não foi possível instalar a atualização:\n" + e.getMessage(),
                            "Atualização", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                // deixa a barra rolando um instante e fecha: o script troca o jar e abre o sistema de novo
                Timer t = new Timer(1500, ev -> sair());
                t.setRepeats(false);
                t.start();
            }
        };
        w.execute();
        d.setVisible(true);
    }

    /** O arquivo baixado é mesmo um NewSystemV1.jar? (zip válido com as classes do sistema) */
    private static void conferirJar(File f, String versao) throws IOException {
        try (ZipFile z = new ZipFile(f)) {
            if (z.getEntry("BOOT-INF/classes/util/Versao.class") == null) {
                throw new IOException("O arquivo baixado não é o NewSystemV1.jar.");
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException("O arquivo baixado está corrompido.");
        }
    }

    /**
     * Troca do jar SEM PowerShell (o AVG colocou o powershell.exe em quarentena por causa do script escondido):
     * copia a classe Trocador para a pasta "atualizador" do sistema e a roda num Java separado.
     * Ela espera este programa fechar, guarda o jar atual como .bak, troca pelo novo e abre o sistema de novo.
     */
    private static void iniciarTroca(File jar, File novo, String versao) throws IOException {
        File pasta = jar.getParentFile();
        File bak = new File(pasta, NOME_JAR + ".bak");
        File log = new File(pasta, "atualizacao.log");
        File dirClasse = new File(new File(pasta, "atualizador"), "atualizacao");
        if (!dirClasse.isDirectory() && !dirClasse.mkdirs()) throw new IOException("Não foi possível criar a pasta " + dirClasse);
        try (InputStream in = Atualizador.class.getResourceAsStream("/atualizacao/Trocador.class")) {
            if (in == null) throw new IOException("Classe do trocador não encontrada no sistema.");
            Files.copy(in, new File(dirClasse, "Trocador.class").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        String javaw = new File(new File(System.getProperty("java.home"), "bin"), "javaw.exe").getAbsolutePath();
        new ProcessBuilder(javaw, "-cp", dirClasse.getParentFile().getAbsolutePath(), "atualizacao.Trocador",
                jar.getAbsolutePath(), novo.getAbsolutePath(), bak.getAbsolutePath(), javaw, log.getAbsolutePath(),
                versao == null ? "" : versao)
                .directory(pasta).start();
    }

    // =====================================================================
    // "O QUE MUDOU" (depois de atualizar)
    // =====================================================================
    private static void guardarNotas(File pasta, Release r) {
        try {
            File dir = new File(pasta, "novidades");
            dir.mkdirs();
            Files.write(new File(dir, "v" + r.versao + ".md").toPath(),
                    ((r.titulo.isEmpty() ? "" : "# " + r.titulo + "\n\n") + r.notas).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println("[Atualização] notas: " + e.getMessage());
        }
    }

    /** Primeira vez nesta versão (depois de atualizar): abre a janela com as principais mudanças. */
    private static void mostrarNovidadesSeAtualizou(JFrame dono) {
        String atual = util.Versao.VERSAO;
        String vista = PREF.get("versaoVista", "");
        PREF.put("versaoVista", atual);
        if (vista.isEmpty() || vista.equals(atual) || !versaoMaior(atual, vista)) return;   // 1º uso ou mesma versão

        File pasta = jarEmUso() != null ? jarEmUso().getParentFile() : null;
        File md = pasta == null ? null : new File(new File(pasta, "novidades"), "v" + atual + ".md");
        if (md != null && md.isFile()) {
            try {
                String txt = new String(Files.readAllBytes(md.toPath()), StandardCharsets.UTF_8);
                SwingUtilities.invokeLater(() -> janelaNovidades(dono, vista, atual, txt));
                return;
            } catch (IOException ignorado) { }
        }
        // notas não guardadas (ex.: jar trocado à mão): busca no GitHub
        String repo = config().getProperty("repositorio", "").trim();
        if (repo.isEmpty()) return;
        new Thread(() -> {
            try {
                Release r = releaseDaVersao(repo, atual);
                if (r != null && !r.notas.isEmpty()) {
                    SwingUtilities.invokeLater(() -> janelaNovidades(dono, vista, atual, r.notas));
                }
            } catch (Exception ignorado) { }
        }, "novidades-versao").start();
    }

    public static void janelaNovidades(JFrame dono, String anterior, String atual, String markdown) {
        JDialog d = new JDialog(dono, "O que mudou no NewSystem", Dialog.ModalityType.MODELESS);
        JPanel raiz = new JPanel(new BorderLayout());
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(14, 18, 14, 18));
        JLabel t1 = new JLabel("O NewSystem foi atualizado!");
        t1.setFont(t1.getFont().deriveFont(Font.BOLD, 18f));
        t1.setForeground(Color.WHITE);
        JLabel t2 = new JLabel("Versão " + anterior + "  →  " + atual + "      Principais mudanças:");
        t2.setForeground(new Color(200, 215, 235));
        topo.add(t1, BorderLayout.NORTH);
        topo.add(t2, BorderLayout.SOUTH);
        raiz.add(topo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(painelNotas(markdown));
        sp.setBorder(new EmptyBorder(6, 10, 6, 10));
        raiz.add(sp, BorderLayout.CENTER);
        JButton ok = new JButton("Entendi");
        ok.addActionListener(e -> d.dispose());
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        sul.add(ok);
        raiz.add(sul, BorderLayout.SOUTH);
        d.setContentPane(raiz);
        d.getRootPane().setDefaultButton(ok);
        d.setSize(680, 520);
        d.setLocationRelativeTo(dono);
        d.setVisible(true);
    }

    /** Markdown simples do release (#, ##, - itens, **negrito**, `código`) em HTML. */
    static JEditorPane painelNotas(String md) {
        StringBuilder h = new StringBuilder("<html><body style='font-family:Segoe UI,sans-serif;font-size:11px;margin:6px'>");
        boolean lista = false;
        for (String linha : md.replace("\r", "").split("\n")) {
            String l = linha.trim();
            boolean item = l.startsWith("- ") || l.startsWith("* ");
            if (!item && lista) { h.append("</ul>"); lista = false; }
            String txt = esc(item ? l.substring(2) : l.replaceFirst("^#+\\s*", ""))
                    .replaceAll("\\*\\*([^*]+)\\*\\*", "<b>$1</b>").replaceAll("`([^`]+)`", "<code>$1</code>");
            if (l.isEmpty()) continue;
            if (item) {
                if (!lista) { h.append("<ul style='margin-top:2px'>"); lista = true; }
                h.append("<li>").append(txt).append("</li>");
            } else if (l.startsWith("#")) {
                h.append("<h3 style='color:#0A2A4A;margin-bottom:2px'>").append(txt).append("</h3>");
            } else {
                h.append("<p style='margin-top:4px'>").append(txt).append("</p>");
            }
        }
        if (lista) h.append("</ul>");
        h.append("</body></html>");
        JEditorPane p = new JEditorPane("text/html", h.toString());
        p.setEditable(false);
        p.setCaretPosition(0);
        return p;
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // =====================================================================
    // ARQUIVOS
    // =====================================================================
    /** O NewSystemV1.jar em execução (null se rodando pelo IntelliJ / classes soltas). */
    static File jarEmUso() {
        try {
            String s = java.net.URLDecoder.decode(
                    Atualizador.class.getProtectionDomain().getCodeSource().getLocation().toString(), "UTF-8");
            if (s.startsWith("jar:")) s = s.substring(4);
            if (s.startsWith("nested:")) s = s.substring(7);
            int ex = s.indexOf("!/");
            if (ex >= 0) s = s.substring(0, ex);
            if (s.endsWith("/!")) s = s.substring(0, s.length() - 2);
            if (s.startsWith("file:")) s = s.substring(5);
            if (s.matches("^/[A-Za-z]:.*")) s = s.substring(1);
            File f = new File(s);
            return f.isFile() && f.getName().toLowerCase().endsWith(".jar") ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    static File arquivoConfig() {
        File jar = jarEmUso();
        File pasta = jar != null ? jar.getParentFile() : util.Conexao.pastaDoSistema();
        return new File(pasta != null ? pasta : new File("."), ARQ_CONFIG);
    }

    /** Lê o atualizacao.properties; se não existir, cria com o modelo (repositório em branco). */
    static Properties config() {
        Properties p = new Properties();
        File f = arquivoConfig();
        if (!f.isFile()) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.ISO_8859_1)) {
                w.write("# Atualizacao automatica do NewSystem pelo GitHub\r\n"
                        + "# repositorio = usuario/nome do repositorio no GitHub (em branco = nao procura atualizacao)\r\n"
                        + "#   exemplo: repositorio=minhaempresa/newsystem\r\n"
                        + "# verificar = true procura versao nova ao entrar no sistema\r\n"
                        + "repositorio=ademar1969/newsystem\r\n"
                        + "verificar=true\r\n");
            } catch (IOException ignorado) { }
        }
        try (InputStream in = new FileInputStream(f)) {
            p.load(in);
        } catch (IOException ignorado) { }
        return p;
    }

}
