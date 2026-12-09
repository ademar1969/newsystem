package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 1.9.12: RESTAURAR um backup do banco MySQL.
 * Lista os backups da pasta do backup automatico (saida.properties > PASTA_BACKUP, padrao: pasta "backup" ao lado do jar)
 * e permite escolher outro arquivo (.zip do NewSystem ou .sql do mysqldump).
 *
 * Seguranca:
 *  - so administrador (o menu chama via executarComAutorizacaoAdmin);
 *  - confirmacao digitando RESTAURAR;
 *  - ANTES de restaurar faz um backup do banco atual (BANCO_ANTES_RESTAURAR_data.zip), que tambem aparece na lista;
 *  - o backup e sempre restaurado no banco que o sistema usa agora (os comandos CREATE DATABASE / USE do arquivo
 *    sao trocados pelo nome do banco atual).
 * A restauracao usa o cliente mysql.exe (mesma pasta do mysqldump), com a senha fora da linha de comando (MYSQL_PWD).
 */
public class TelaRestaurarBackup extends JDialog {

    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final Pattern RE_USE = Pattern.compile("^(USE\\s+)`[^`]+`(\\s*;.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_CREATE_DB = Pattern.compile("^(CREATE DATABASE.*?)`[^`]+`(.*)$", Pattern.CASE_INSENSITIVE);

    private File pasta;
    private final JLabel topo = new JLabel();
    private final JButton bPasta = new JButton("Escolher a pasta do backup...");
    private final List<File> arquivos = new ArrayList<>();
    private final DefaultTableModel modelo = new DefaultTableModel(new String[]{"Arquivo de backup", "Tipo", "Data", "Tamanho"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final JTextArea log = new JTextArea(8, 70);
    private final JButton bRestaurar = new JButton("Restaurar o backup selecionado...");
    private final JButton bOutro = new JButton("Escolher outro arquivo...");
    private final JButton bAbrirPasta = new JButton("Abrir a pasta");
    private final JButton bFechar = new JButton("Fechar");
    private final JProgressBar barra = new JProgressBar();
    private final String usuarioAdmin;

    public static void abrir(Component pai, String usuarioAdmin) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        new TelaRestaurarBackup(w, usuarioAdmin).setVisible(true);
    }

    private TelaRestaurarBackup(Window pai, String usuarioAdmin) {
        super(pai, "Restaurar Backup do Banco de Dados", ModalityType.APPLICATION_MODAL);
        this.usuarioAdmin = usuarioAdmin == null ? "" : usuarioAdmin;
        this.pasta = RotinaSaida.pastaBackupConfigurada();

        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        atualizarTopo();
        p.add(topo, BorderLayout.NORTH);

        tabela.setRowHeight(22);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(380);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(170);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(120);
        tabela.getColumnModel().getColumn(3).setPreferredWidth(80);
        JScrollPane sp = new JScrollPane(tabela);
        sp.setPreferredSize(new Dimension(780, 260));

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel centro = new JPanel(new BorderLayout(6, 6));
        centro.add(sp, BorderLayout.CENTER);
        centro.add(new JScrollPane(log), BorderLayout.SOUTH);
        p.add(centro, BorderLayout.CENTER);

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bRestaurar.setFont(bRestaurar.getFont().deriveFont(Font.BOLD));
        bRestaurar.setForeground(new Color(150, 0, 0));
        botoes.add(bPasta);
        botoes.add(bAbrirPasta);
        botoes.add(bOutro);
        botoes.add(bRestaurar);
        botoes.add(bFechar);
        JPanel sul = new JPanel(new BorderLayout(8, 0));
        sul.add(barra, BorderLayout.CENTER);
        sul.add(botoes, BorderLayout.EAST);
        p.add(sul, BorderLayout.SOUTH);
        setContentPane(p);

        bFechar.addActionListener(e -> dispose());
        bAbrirPasta.addActionListener(e -> {
            try { if (pasta.isDirectory()) Desktop.getDesktop().open(pasta); else linha("A pasta ainda não existe (nenhum backup automático feito)."); }
            catch (Exception ex) { linha("Não consegui abrir a pasta: " + ex.getMessage()); }
        });
        bOutro.addActionListener(e -> escolherOutro());
        bPasta.setToolTipText("Escolhe a pasta dos backups. Ela passa a ser TAMBÉM a pasta do backup automático feito ao sair do sistema.");
        bPasta.addActionListener(e -> escolherPasta());
        bRestaurar.addActionListener(e -> {
            int r = tabela.getSelectedRow();
            if (r < 0 || r >= arquivos.size()) { JOptionPane.showMessageDialog(this, "Selecione um backup na lista."); return; }
            restaurar(arquivos.get(r));
        });
        tabela.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && bRestaurar.isEnabled()) bRestaurar.doClick();
            }
        });
        getRootPane().registerKeyboardAction(e -> { if (bFechar.isEnabled()) dispose(); },
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);

        carregarLista();
        pack();
        setLocationRelativeTo(pai);
    }

    private void atualizarTopo() {
        topo.setText("<html><b style='font-size:13px'>Restaurar um backup</b><br>"
                + "Banco atual: <b>" + util.Conexao.getNomeBanco() + "</b> em " + util.Conexao.getServidor() + ":" + util.Conexao.getPorta()
                + "<br>Pasta do backup (a mesma do backup automático ao sair): <b>" + pasta.getAbsolutePath() + "</b>"
                + "<br><font color='#B00000'><b>Atenção:</b> restaurar SUBSTITUI todos os dados atuais pelos do backup. "
                + "Feche o NewSystem nos outros computadores antes. Um backup do banco atual é feito automaticamente antes.<br>"
                + "Para restaurar é preciso digitar RESTAURAR e a senha de DOIS administradores diferentes.</font></html>");
    }

    /** 1.9.12: escolhe a pasta dos backups; ela passa a ser tambem a pasta do backup automatico (saida.properties). */
    private void escolherPasta() {
        JFileChooser fc = new JFileChooser(pasta.isDirectory() ? pasta : null);
        fc.setDialogTitle("Escolha a pasta do backup (a mesma do backup automático)");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setAcceptAllFileFilterUsed(false);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File nova = fc.getSelectedFile();
        if (nova == null || nova.equals(pasta)) return;
        if (JOptionPane.showConfirmDialog(this, "Usar a pasta\n" + nova.getAbsolutePath() + "\n\n"
                        + "Ela passa a ser TAMBÉM a pasta do backup automático feito ao sair do sistema (neste computador).\n"
                        + "Os backups antigos continuam na pasta anterior:\n" + pasta.getAbsolutePath(),
                "Pasta do backup", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            if (!nova.isDirectory() && !nova.mkdirs()) throw new IOException("não consegui criar a pasta");
            RotinaSaida.salvarPastaBackup(nova);
            linha("Pasta do backup alterada de " + pasta.getAbsolutePath() + " para " + nova.getAbsolutePath()
                    + " (vale também para o backup automático).");
            pasta = nova;
            atualizarTopo();
            carregarLista();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível usar a pasta:\n" + ex.getMessage(), "Pasta do backup", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void carregarLista() {
        arquivos.clear();
        modelo.setRowCount(0);
        File[] l = pasta.listFiles((d, n) -> {
            String s = n.toLowerCase();
            return s.endsWith(".zip") || s.endsWith(".sql");
        });
        if (l != null) {
            Arrays.sort(l, Comparator.comparingLong(File::lastModified).reversed());
            for (File f : l) adicionar(f);
        }
        if (arquivos.isEmpty()) linha("Nenhum backup na pasta " + pasta.getAbsolutePath() + ". Use \"Escolher outro arquivo...\".");
        else {
            tabela.setRowSelectionInterval(0, 0);
            linha(arquivos.size() + " backup(s) na pasta. O mais novo está selecionado.");
        }
    }

    private void adicionar(File f) {
        arquivos.add(f);
        String n = f.getName().toUpperCase();
        String tipo = n.contains("_ANTES_RESTAURAR_") ? "Antes de restaurar" : n.contains("_SAIDA_") ? "Automático (ao sair)"
                : n.contains("_FULL_") ? "Manual (Backup FULL)" : "Outro";
        modelo.addRow(new Object[]{f.getName(), tipo, DATA.format(new Date(f.lastModified())), tamanho(f.length())});
    }

    private void escolherOutro() {
        JFileChooser fc = new JFileChooser(pasta.isDirectory() ? pasta : null);
        fc.setDialogTitle("Escolha o arquivo de backup (.zip ou .sql)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Backup do banco (*.zip, *.sql)", "zip", "sql"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        int i = arquivos.indexOf(f);
        if (i < 0) { adicionar(f); i = arquivos.size() - 1; }
        tabela.setRowSelectionInterval(i, i);
        tabela.scrollRectToVisible(tabela.getCellRect(i, 0, true));
    }

    // ------------------------------------------------------------------ restaurar

    /**
     * Confere se o backup esta inteiro: abre o .zip (ou o .sql), le ate o fim e procura a ultima linha do mysqldump
     * ("-- Dump completed"). Devolve null se estiver OK, ou o motivo do problema.
     */
    static String conferirBackup(File arq) {
        try (InputStream bruto = new FileInputStream(arq)) {
            InputStream in = bruto;
            if (arq.getName().toLowerCase().endsWith(".zip")) {
                ZipInputStream zip = new ZipInputStream(bruto, StandardCharsets.UTF_8);
                ZipEntry e;
                boolean achou = false;
                while ((e = zip.getNextEntry()) != null) {
                    if (!e.isDirectory() && e.getName().toLowerCase().endsWith(".sql")) { achou = true; break; }
                }
                if (!achou) return "o .zip não tem nenhum arquivo .sql dentro (ou está danificado).";
                in = zip;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
            String s, ultima = "";
            boolean temTabela = false;
            while ((s = br.readLine()) != null) {
                if (!s.trim().isEmpty()) ultima = s.trim();
                if (!temTabela && s.startsWith("CREATE TABLE")) temTabela = true;
            }
            if (!temTabela) return "o arquivo não parece um backup do banco (não tem CREATE TABLE).";
            if (!ultima.startsWith("-- Dump completed")) return "o backup está INCOMPLETO (foi interrompido antes de terminar).";
            return null;
        } catch (Exception e) {
            return "o arquivo está danificado e não pode ser lido (" + (e.getMessage() == null ? e.toString() : e.getMessage()) + ").";
        }
    }

    private void restaurar(File arq) {
        String banco = util.Conexao.getNomeBanco();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        String problema;
        try { problema = conferirBackup(arq); } finally { setCursor(Cursor.getDefaultCursor()); }
        if (problema != null) {
            linha("NÃO restaurado: " + arq.getName() + " - " + problema);
            JOptionPane.showMessageDialog(this, "Este backup não pode ser restaurado:\n" + arq.getName() + "\n\n" + problema
                    + "\n\nEscolha outro backup da lista (se houver um .sql com o mesmo horário, use ele).", "Backup com problema", JOptionPane.ERROR_MESSAGE);
            return;
        }
        linha("Backup conferido: " + arq.getName() + " está completo.");
        JTextField conf = new JTextField(12);
        Object[] msg = {
                "<html>Restaurar o backup<br><b>" + arq.getName() + "</b> (" + DATA.format(new Date(arq.lastModified())) + ", " + tamanho(arq.length()) + ")"
                        + "<br>no banco <b>" + banco + "</b>?<br><br>"
                        + "<font color='#B00000'>TODOS os dados atuais (vendas, notas, estoque, cadastros...) serão substituídos<br>"
                        + "pelos dados do backup. O que foi feito depois desse backup será perdido.</font><br><br>"
                        + "Antes, será feito um backup do banco atual (para poder voltar).<br>"
                        + "Feche o NewSystem nos outros computadores.<br><br>"
                        + "Para confirmar, digite <b>RESTAURAR</b>:</html>", conf};
        int r = JOptionPane.showConfirmDialog(this, msg, "Confirmar restauração", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        if (!"RESTAURAR".equals(conf.getText().trim().toUpperCase())) {
            JOptionPane.showMessageDialog(this, "Restauração cancelada: a palavra RESTAURAR não foi digitada.", "Cancelado", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // 1.9.12: exige a senha de DOIS administradores diferentes
        String[] admins = AutorizacaoAdmin.solicitarDoisAdministradores(this, "Restaurar Backup",
                "Restaurar o backup " + arq.getName() + "\nsubstitui TODOS os dados do banco " + banco + ".");
        if (admins == null) {
            linha("Restauração cancelada: faltou a autorização de dois administradores.");
            JOptionPane.showMessageDialog(this, "Restauração cancelada: é preciso a senha de DOIS administradores diferentes.",
                    "Cancelado", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final String autorizadoPor = admins[0] + " e " + admins[1];
        linha("Autorizado por " + autorizadoPor + ".");
        travar(true);
        new SwingWorker<Boolean, String>() {
            String erro = "";
            @Override protected Boolean doInBackground() {
                try {
                    publish("1/3 Backup do banco atual antes de restaurar...");
                    publish("   " + RotinaSaida.fazerBackupAgora("ANTES_RESTAURAR"));
                    publish("2/3 Preparando o arquivo " + arq.getName() + "...");
                    publish("3/3 Restaurando no banco " + banco + " (pode levar alguns minutos)...");
                    executarRestauracao(arq, banco, s -> publish("   " + s));
                    System.out.println("[Backup] Restaurado " + arq.getAbsolutePath() + " no banco " + banco + " por " + usuarioAdmin
                            + " (autorizado por " + autorizadoPor + ")");
                    return true;
                } catch (Exception e) {
                    erro = e.getMessage() == null ? e.toString() : e.getMessage();
                    return false;
                }
            }
            @Override protected void process(List<String> l) { for (String s : l) linha(s); }
            @Override protected void done() {
                travar(false);
                boolean ok;
                try { ok = get(); } catch (Exception e) { ok = false; erro = e.getMessage(); }
                if (ok) {
                    linha("RESTAURAÇÃO CONCLUÍDA.");
                    int sair = JOptionPane.showConfirmDialog(TelaRestaurarBackup.this,
                            "Backup restaurado com sucesso!\n\nPara o sistema usar os dados restaurados, FECHE e abra o NewSystem de novo.\n"
                                    + "Fechar o sistema agora?", "Restauração concluída", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
                    if (sair == JOptionPane.YES_OPTION) System.exit(0);
                } else {
                    linha("ERRO: " + erro);
                    JOptionPane.showMessageDialog(TelaRestaurarBackup.this, "A restauração NÃO foi concluída:\n" + erro
                                    + "\n\nO backup feito antes (ANTES_RESTAURAR) está na pasta e pode ser restaurado para voltar ao estado anterior.",
                            "Erro na restauração", JOptionPane.ERROR_MESSAGE);
                }
                carregarLista();
            }
        }.execute();
    }

    /** Roda o mysql.exe com o .sql do backup (de dentro do .zip, se for zip) trocando o nome do banco pelo atual. */
    static void executarRestauracao(File arq, String banco, java.util.function.Consumer<String> aviso) throws Exception {
        String mysql = TelaBackupMySQL.localizarMysql();
        ProcessBuilder pb = new ProcessBuilder(mysql, "--host=" + util.Conexao.getServidor(), "--port=" + util.Conexao.getPorta(),
                "-u", util.Conexao.getUsuario(), "--default-character-set=utf8mb4", "--max_allowed_packet=512M");
        pb.environment().put("MYSQL_PWD", util.Conexao.getSenha() == null ? "" : util.Conexao.getSenha());
        pb.redirectErrorStream(true);
        Process pr;
        try {
            pr = pb.start();
        } catch (IOException e) {
            throw new IOException("não encontrei o mysql.exe (" + mysql + "). Ele fica na pasta bin do MySQL/MariaDB.", e);
        }
        // saida do mysql (erros) lida em paralelo para nao travar o processo
        StringBuilder saida = new StringBuilder();
        Thread leitor = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(pr.getInputStream(), StandardCharsets.UTF_8))) {
                String s;
                while ((s = br.readLine()) != null) { synchronized (saida) { if (saida.length() < 4000) saida.append(s).append('\n'); } }
            } catch (IOException ignored) { }
        }, "restaurar-saida");
        leitor.setDaemon(true);
        leitor.start();

        long linhas = 0;
        boolean achouSql = false;
        try (InputStream bruto = new FileInputStream(arq);
             Writer w = new BufferedWriter(new OutputStreamWriter(pr.getOutputStream(), StandardCharsets.UTF_8), 1 << 16)) {
            InputStream in = bruto;
            ZipInputStream zip = null;
            if (arq.getName().toLowerCase().endsWith(".zip")) {
                zip = new ZipInputStream(bruto, StandardCharsets.UTF_8);
                ZipEntry e;
                while ((e = zip.getNextEntry()) != null) {
                    if (!e.isDirectory() && e.getName().toLowerCase().endsWith(".sql")) { achouSql = true; break; }
                }
                if (!achouSql) throw new IOException("o .zip não tem nenhum arquivo .sql dentro.");
                in = zip;
            } else achouSql = true;
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
            String s;
            while ((s = br.readLine()) != null) {
                // sempre restaura no banco atual
                Matcher m = RE_USE.matcher(s);
                if (m.matches()) s = m.group(1) + "`" + banco + "`" + m.group(2);
                else {
                    m = RE_CREATE_DB.matcher(s);
                    if (m.matches()) s = m.group(1) + "`" + banco + "`" + m.group(2);
                }
                w.write(s);
                w.write('\n');
                if (++linhas % 20000 == 0) aviso.accept(linhas + " linhas enviadas...");
            }
            w.flush();
        } catch (IOException e) {
            if (!pr.isAlive()) { leitor.join(2000); throw new IOException("o mysql parou: " + saida.toString().trim(), e); }
            throw e;
        }
        int cod = pr.waitFor();
        leitor.join(5000);
        String out = saida.toString().trim();
        if (cod != 0) throw new IOException("mysql terminou com erro " + cod + (out.isEmpty() ? "" : ":\n" + out));
        aviso.accept(linhas + " linhas restauradas." + (out.isEmpty() ? "" : " Avisos: " + out));
    }

    // ------------------------------------------------------------------ util

    private void travar(boolean ocupado) {
        barra.setIndeterminate(ocupado);
        for (JButton b : new JButton[]{bRestaurar, bOutro, bFechar, bAbrirPasta, bPasta}) b.setEnabled(!ocupado);
        tabela.setEnabled(!ocupado);
        setDefaultCloseOperation(ocupado ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
    }

    private void linha(String s) {
        log.append(new SimpleDateFormat("HH:mm:ss").format(new Date()) + "  " + s + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    private static String tamanho(long b) {
        if (b >= 1024L * 1024) return String.format("%.1f MB", b / 1048576.0);
        return Math.max(1, b / 1024) + " KB";
    }
}
