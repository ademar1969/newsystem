package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 1.9.2: o que o sistema faz ao SAIR (depois que o usuario confirma):
 *  1. Integracao entre filiais (so se a loja estiver conectada a nuvem): um ciclo do Agente (vendas, faturamento e
 *     produtos novos/alterados) e os usuarios (a matriz envia, a filial recebe).
 *  2. Backup do banco MySQL (mysqldump compactado em .zip) na pasta de backup; guarda so os ultimos N.
 * Tudo com limite de tempo e botao "Sair sem esperar": nunca prende o usuario.
 * Configuracao em saida.properties (na pasta do sistema, criado na primeira vez):
 *   INTEGRAR_AO_SAIR=true  BACKUP_AO_SAIR=true  PASTA_BACKUP=(vazio = pasta "backup" do sistema)  MANTER_BACKUPS=10
 */
public final class RotinaSaida {

    private static final String ARQUIVO = "saida.properties";
    private static final int LIMITE_INTEGRACAO_S = 90;
    private static final int LIMITE_BACKUP_S = 300;

    private RotinaSaida() { }

    /** Mostra o progresso e roda as tarefas. Volta quando terminar (ou o usuario clicar em sair sem esperar). */
    public static void executar(JFrame pai) {
        Properties cfg = carregarConfig();
        boolean integrar = !"false".equalsIgnoreCase(cfg.getProperty("INTEGRAR_AO_SAIR", "true").trim()) && integracaoConfigurada();
        boolean backup = !"false".equalsIgnoreCase(cfg.getProperty("BACKUP_AO_SAIR", "true").trim());
        if (!integrar && !backup) return;

        JDialog d = new JDialog(pai, "Saindo do sistema", Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JLabel titulo = new JLabel("Finalizando antes de sair...");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 15f));
        JTextArea txt = new JTextArea(7, 52);
        txt.setEditable(false);
        txt.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JProgressBar barra = new JProgressBar();
        barra.setIndeterminate(true);
        JButton pular = new JButton("Sair sem esperar");
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        p.add(titulo, BorderLayout.NORTH);
        p.add(new JScrollPane(txt));
        JPanel sul = new JPanel(new BorderLayout(8, 0));
        sul.add(barra);
        sul.add(pular, BorderLayout.EAST);
        p.add(sul, BorderLayout.SOUTH);
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(pai);

        Thread t = new Thread(() -> {
            if (integrar) {
                linha(txt, "Integração: enviando vendas, produtos e usuários para a nuvem...");
                linha(txt, comLimite(RotinaSaida::integrar, LIMITE_INTEGRACAO_S, "integração"));
            }
            if (backup) {
                linha(txt, "Backup: copiando o banco de dados...");
                linha(txt, comLimite(() -> fazerBackup(cfg), LIMITE_BACKUP_S, "backup"));
            }
            linha(txt, "Pronto. Fechando...");
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            SwingUtilities.invokeLater(d::dispose);
        }, "rotina-saida");
        t.setDaemon(true);
        pular.addActionListener(e -> d.dispose());
        t.start();
        d.setVisible(true); // bloqueia ate fechar
    }

    // ------------------------------------------------------------------ integracao

    private static boolean integracaoConfigurada() {
        try {
            integracao.ConfigIntegracao.carregar();
            return integracao.ConfigIntegracao.CNPJ_CLIENTE.length() == 14 && !integracao.ConfigIntegracao.CHAVE_FILIAL.isEmpty();
        } catch (Throwable e) {
            return false;
        }
    }

    private static String integrar() throws Exception {
        integracao.AgenteIntegracao.Situacao s = integracao.AgenteIntegracao.executar(false);
        String r = s.ok ? "Integração OK: " + s.resumo() : "Integração FALHOU: " + s.erro;
        try {
            r += "\n  " + new integracao.IntegracaoService().sincronizarUsuarios();
        } catch (Exception e) {
            r += "\n  Usuários: " + e.getMessage();
        }
        return r;
    }

    // ------------------------------------------------------------------ backup

    /** Pasta onde o backup automatico (ao sair) e gravado - usada tambem pela tela de Restaurar Backup. */
    static File pastaBackupConfigurada() {
        return pastaBackup(carregarConfig());
    }

    /**
     * 1.9.12: troca a pasta do backup automatico (PASTA_BACKUP no saida.properties), mantendo as outras linhas do arquivo.
     * A pasta vai com barras normais (C:/Backup/NewSystem) para nao ter problema de escape no .properties.
     */
    static void salvarPastaBackup(File pasta) throws IOException {
        File f = new File(pastaSistema(), ARQUIVO);
        if (!f.isFile()) carregarConfig();   // cria o arquivo padrao
        List<String> linhas = new ArrayList<>(Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8));
        String nova = "PASTA_BACKUP=" + pasta.getAbsolutePath().replace('\\', '/');
        boolean trocou = false;
        for (int i = 0; i < linhas.size(); i++) {
            if (linhas.get(i).trim().startsWith("PASTA_BACKUP")) { linhas.set(i, nova); trocou = true; }
        }
        if (!trocou) linhas.add(nova);
        Files.write(f.toPath(), linhas, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Backup agora (ex.: antes de restaurar outro). tipo vai no nome: BANCO_<tipo>_data.zip. Nao apaga antigos. */
    static String fazerBackupAgora(String tipo) throws Exception {
        return fazerBackup(carregarConfig(), tipo);
    }

    private static String fazerBackup(Properties cfg) throws Exception {
        return fazerBackup(cfg, "SAIDA");
    }

    private static String fazerBackup(Properties cfg, String tipo) throws Exception {
        File pasta = pastaBackup(cfg);
        if (!pasta.isDirectory() && !pasta.mkdirs()) throw new IOException("não consegui criar a pasta " + pasta);
        String banco = util.Conexao.getNomeBanco();
        String quando = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        File sql = new File(pasta, banco + "_" + tipo + "_" + quando + ".sql");
        ProcessBuilder pb = new ProcessBuilder(TelaBackupMySQL.localizarMysqldump(),
                "--host=" + util.Conexao.getServidor(), "--port=" + util.Conexao.getPorta(),
                "-u", util.Conexao.getUsuario(), "--single-transaction", "--quick",
                "--complete-insert", "--extended-insert", "--add-drop-table", "--routines", "--triggers", "--events",
                "--databases", banco, "-r", sql.getAbsolutePath());
        pb.environment().put("MYSQL_PWD", util.Conexao.getSenha() == null ? "" : util.Conexao.getSenha()); // senha fora da linha de comando
        pb.redirectErrorStream(true);
        Process pr = pb.start();
        String saida;
        try (InputStream in = pr.getInputStream()) { saida = new String(lerTudo(in), "UTF-8").trim(); }
        if (pr.waitFor() != 0 || !sql.isFile() || sql.length() == 0) {
            sql.delete();
            throw new IOException("mysqldump falhou" + (saida.isEmpty() ? "" : ": " + saida));
        }
        // 1.9.12: compacta num arquivo temporario e so troca para .zip no fim - se o usuario sair no meio,
        // nao fica um .zip pela metade (fica o .sql completo, que tambem pode ser restaurado)
        File zip = new File(pasta, sql.getName().replace(".sql", ".zip"));
        File tmp = new File(pasta, zip.getName() + ".parcial");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(tmp))) {
            z.putNextEntry(new ZipEntry(sql.getName()));
            Files.copy(sql.toPath(), z);
            z.closeEntry();
        }
        Files.move(tmp.toPath(), zip.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        sql.delete();
        int apagados = "SAIDA".equals(tipo) ? limparAntigos(pasta, banco, inteiro(cfg.getProperty("MANTER_BACKUPS", "10"), 10)) : 0;
        return "Backup OK: " + zip.getAbsolutePath() + " (" + (zip.length() / 1024) + " KB)"
                + (apagados > 0 ? ". " + apagados + " backup(s) antigo(s) apagado(s)." : ".");
    }

    private static File pastaBackup(Properties cfg) {
        String p = cfg.getProperty("PASTA_BACKUP", "").trim();
        return p.isEmpty() ? new File(pastaSistema(), "backup") : new File(p);
    }

    /** Mantem so os N backups de saida mais novos deste banco. */
    private static int limparAntigos(File pasta, String banco, int manter) {
        File[] l = pasta.listFiles((dir, n) -> n.startsWith(banco + "_SAIDA_") && n.endsWith(".zip"));
        if (l == null || l.length <= manter) return 0;
        Arrays.sort(l, Comparator.comparing(File::getName).reversed());
        int n = 0;
        for (int i = Math.max(1, manter); i < l.length; i++) if (l[i].delete()) n++;
        return n;
    }

    // ------------------------------------------------------------------ utilidades

    private static String comLimite(Callable<String> tarefa, int segundos, String nome) {
        ExecutorService ex = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "saida-" + nome); t.setDaemon(true); return t; });
        try {
            return ex.submit(tarefa).get(segundos, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return "Aviso: " + nome + " demorou mais de " + segundos + " s e foi deixada de lado.";
        } catch (ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            return "Aviso: " + nome + " não foi feita: " + (c.getMessage() == null ? c.toString() : c.getMessage());
        } catch (InterruptedException e) {
            return "Aviso: " + nome + " interrompida.";
        } finally {
            ex.shutdownNow();
        }
    }

    private static void linha(JTextArea t, String s) {
        String agora = new SimpleDateFormat("HH:mm:ss").format(new Date());
        SwingUtilities.invokeLater(() -> {
            t.append(agora + "  " + s.replace("\n", "\n          ") + "\n");
            t.setCaretPosition(t.getDocument().getLength());
        });
    }

    private static File pastaSistema() {
        try {
            File f = new File(RotinaSaida.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File dir = f.isFile() ? f.getParentFile() : f;
            if (dir != null && dir.isDirectory()) return dir;
        } catch (Exception ignored) { }
        return new File(System.getProperty("user.dir"));
    }

    private static Properties carregarConfig() {
        Properties p = new Properties();
        File f = new File(pastaSistema(), ARQUIVO);
        if (f.isFile()) {
            try (Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8")) { p.load(r); } catch (Exception ignored) { }
        } else {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8")) {
                w.write("# O que o NewSystem faz ao SAIR do sistema (true = sim, false = nao)\r\n"
                        + "# Integracao: so roda se a loja estiver conectada a nuvem (modulo Integracao entre Filiais).\r\n"
                        + "INTEGRAR_AO_SAIR=true\r\n"
                        + "BACKUP_AO_SAIR=true\r\n"
                        + "# Pasta do backup (vazio = pasta 'backup' ao lado do NewSystemV1.jar). Ex.: D:\\\\BackupNewSystem\r\n"
                        + "PASTA_BACKUP=\r\n"
                        + "# Quantos backups de saida guardar (os mais antigos sao apagados)\r\n"
                        + "MANTER_BACKUPS=10\r\n");
            } catch (Exception ignored) { }
        }
        return p;
    }

    private static int inteiro(String s, int padrao) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return padrao; }
    }

    private static byte[] lerTudo(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }
}
