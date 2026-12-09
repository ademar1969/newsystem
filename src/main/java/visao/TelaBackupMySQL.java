package visao;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;

public class TelaBackupMySQL {

    // Servidor, porta, usuario e banco vem do configuracao.xml (util.Conexao). Antes eram fixos (127.0.0.1 / root / NewSystem).
    private static final String DB_HOST = util.Conexao.getServidor();
    private static final String DB_PORTA = util.Conexao.getPorta();
    private static final String DB_USER = util.Conexao.getUsuario();
    private static final String DB_NAME = util.Conexao.getNomeBanco();

    private TelaMenuPrincipal telaMenuPrincipal;

    public TelaBackupMySQL(TelaMenuPrincipal telaMenuPrincipal) {
        this.telaMenuPrincipal = telaMenuPrincipal;
    }

    public void setVisible(boolean visible) {
        if (visible) {
            iniciarProcessoBackup();
        }
    }

    private void iniciarProcessoBackup() {
        char[] senhaDigitada = solicitarSenha();

        if (senhaDigitada == null || senhaDigitada.length == 0) {
            JOptionPane.showMessageDialog(telaMenuPrincipal, "Operação cancelada: Senha não informada.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        File pastaDestino = selecionarPasta();

        if (pastaDestino == null) {
            JOptionPane.showMessageDialog(telaMenuPrincipal, "Operação cancelada: Nenhuma pasta foi selecionada.", "Aviso", JOptionPane.WARNING_MESSAGE);
            Arrays.fill(senhaDigitada, ' ');
            return;
        }

        String dataFormatada = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        String nomeArquivo = DB_NAME + "_FULL_" + dataFormatada + ".sql";
        File arquivoFinal = new File(pastaDestino, nomeArquivo);

        try {
            String senhaString = new String(senhaDigitada);
            boolean sucesso = realizarBackupFull(DB_HOST, DB_USER, senhaString, DB_NAME, arquivoFinal.getAbsolutePath());

            if (sucesso) {
                JOptionPane.showMessageDialog(telaMenuPrincipal, "Backup FULL realizado com sucesso!\nSalvo em: " + arquivoFinal.getAbsolutePath(), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(telaMenuPrincipal, "Falha ao realizar o backup FULL.\nVerifique as credenciais ou o caminho do mysqldump.", "Erro", JOptionPane.ERROR_MESSAGE);
            }
        } catch (IOException | InterruptedException e) {
            JOptionPane.showMessageDialog(telaMenuPrincipal, "Erro durante o processo: " + e.getMessage(), "Erro de Execução", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
        } finally {
            Arrays.fill(senhaDigitada, ' ');
        }
    }

    /**
     * Localiza o mysqldump.exe: -Dnewsystem.mysqldump, pastas comuns do MySQL / MariaDB ou o PATH do Windows.
     * Antes o caminho era fixo em "MySQL Server 8.0".
     */
    static String localizarMysqldump() {
        return localizarExecutavel("mysqldump");
    }

    /** Localiza o cliente mysql.exe (usado para RESTAURAR um backup), nas mesmas pastas do mysqldump. */
    static String localizarMysql() {
        return localizarExecutavel("mysql");
    }

    private static String localizarExecutavel(String nome) {
        String prop = System.getProperty("newsystem." + nome);
        if (prop != null && new File(prop).isFile()) return prop;
        String[] raizes = {System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), "C:\\Program Files", "C:\\Program Files (x86)"};
        for (String raiz : raizes) {
            if (raiz == null) continue;
            for (String fab : new String[]{"MySQL", "MariaDB"}) {
                File base = new File(raiz, fab);
                File[] versoes = base.listFiles(File::isDirectory);
                if (versoes == null) continue;
                Arrays.sort(versoes, (a, b) -> b.getName().compareToIgnoreCase(a.getName())); // versao mais nova primeiro
                for (File v : versoes) {
                    File exe = new File(new File(v, "bin"), nome + ".exe");
                    if (exe.isFile()) return exe.getAbsolutePath();
                }
            }
        }
        for (String c : new String[]{"C:\\xampp\\mysql\\bin\\" + nome + ".exe", "C:\\wamp64\\bin\\mysql\\" + nome + ".exe"}) {
            if (new File(c).isFile()) return c;
        }
        return nome; // no PATH
    }

    private char[] solicitarSenha() {
        JPasswordField pf = new JPasswordField(util.Conexao.getSenha());
        int okCanceled = JOptionPane.showConfirmDialog(
                telaMenuPrincipal,
                pf,
                "Senha do MySQL (usuário " + DB_USER + " em " + DB_HOST + ":" + DB_PORTA + "):",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (okCanceled == JOptionPane.OK_OPTION) {
            return pf.getPassword();
        }
        return null;
    }

    private File selecionarPasta() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Selecione a pasta para salvar o backup");
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setAcceptAllFileFilterUsed(false);

        int retorno = fileChooser.showSaveDialog(telaMenuPrincipal);
        if (retorno == JFileChooser.APPROVE_OPTION) {
            return fileChooser.getSelectedFile();
        }
        return null;
    }

    private static boolean realizarBackupFull(String dbHost, String dbUser, String dbPassword, String dbName, String caminhoSaida)
            throws IOException, InterruptedException {

        ProcessBuilder processBuilder = new ProcessBuilder(
                localizarMysqldump(),
                "--host=" + dbHost,
                "--port=" + DB_PORTA,
                "-u", dbUser,
                "-p" + dbPassword,
                "--complete-insert",
                "--extended-insert",
                "--add-drop-table",
                "--routines",
                "--triggers",
                "--events",
                "--databases", dbName,
                "-r", caminhoSaida
        );

        processBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);

        Process process = processBuilder.start();
        return process.waitFor() == 0;
    }
}