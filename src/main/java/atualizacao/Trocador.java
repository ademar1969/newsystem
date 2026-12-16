package atualizacao;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Troca do NewSystemV1.jar depois de baixar a versão nova, SEM PowerShell nem script
 * (antivírus como o AVG bloqueiam PowerShell escondido; foi o que aconteceu num cliente).
 *
 * Roda num Java separado, a partir de uma cópia desta classe na pasta "atualizador" do sistema:
 *   javaw -cp <pasta>\atualizador atualizacao.Trocador <jar> <jar.novo> <jar.bak> <javaw> <log> [versao]
 *
 *  1) espera o NewSystem fechar (o Windows libera o arquivo do jar) - até 3 minutos;
 *  2) guarda o jar atual como .bak e coloca o novo no lugar (se falhar, volta o .bak);
 *  3) se NÃO conseguir, grava o motivo em "atualizacao.falhou" (o sistema mostra ao abrir
 *     e oferece tentar de novo sem baixar outra vez);
 *  4) abre o NewSystem de novo.
 * Não usa nenhuma outra classe do sistema (só a biblioteca padrão do Java 8).
 */
public final class Trocador {

    /** Arquivo de aviso deixado na pasta do sistema quando a troca não foi feita. */
    public static final String ARQ_FALHOU = "atualizacao.falhou";

    private static final int ESPERA_MS = 500;
    private static final int TENTATIVAS = 360;          // 360 x 0,5 s = 3 minutos

    public static void main(String[] a) {
        if (a.length < 5) return;
        File jar = new File(a[0]), novo = new File(a[1]), bak = new File(a[2]), log = new File(a[4]);
        String javaw = a[3];
        String versao = a.length > 5 ? a[5] : "";
        File pasta = jar.getAbsoluteFile().getParentFile();
        File falhou = new File(pasta, ARQ_FALHOU);
        log(log, "Atualizacao" + (versao.isEmpty() ? "" : " para a versao " + versao) + ": aguardando o NewSystem fechar.");

        boolean ok = false;
        String motivo = "";
        int bloqueado = 0;
        for (int i = 0; i < TENTATIVAS && !ok; i++) {
            try {
                Thread.sleep(ESPERA_MS);
                if (!novo.isFile()) {
                    motivo = "O arquivo baixado (" + novo.getName() + ") sumiu da pasta. O antivirus pode te-lo apagado.";
                    break;
                }
                if (!pastaGravavel(pasta)) {
                    motivo = "SEM PERMISSAO para gravar na pasta " + pasta + ". Rode o \"Liberar-e-Atualizar-NewSystem.bat\" como administrador.";
                    break;
                }
                if (bak.exists() && !bak.delete()) {
                    bloqueado++;
                    motivo = "Nao foi possivel apagar o " + bak.getName() + " antigo (em uso ou sem permissao).";
                    continue;
                }
                if (!jar.renameTo(bak)) {                     // jar ainda em uso: tenta de novo
                    bloqueado++;
                    motivo = "O " + jar.getName() + " continuou EM USO por 3 minutos: ha outro NewSystem aberto neste computador "
                            + "(outra janela, outro usuario do Windows logado ou um javaw.exe preso no Gerenciador de Tarefas).";
                    if (bloqueado == 1 || bloqueado % 60 == 0) log(log, "Jar ainda em uso, aguardando... (" + (i + 1) / 2 + " s)");
                    continue;
                }
                if (novo.renameTo(jar)) {
                    ok = true;
                    log(log, "Jar trocado com sucesso.");
                } else {
                    bak.renameTo(jar);                        // não conseguiu: volta o anterior
                    motivo = "Nao foi possivel colocar o novo jar no lugar (antivirus ou permissao).";
                    break;
                }
            } catch (Exception e) {
                motivo = "Erro: " + e;
                log(log, "Tentativa " + i + ": " + e);
            }
        }

        if (ok) {
            falhou.delete();
        } else {
            log(log, "Atualizacao NAO aplicada: " + motivo);
            log(log, "O sistema continua na versao anterior. O arquivo baixado ficou em " + novo.getName() + ".");
            gravar(falhou, "versao=" + versao + "\r\nquando=" + agora() + "\r\nmotivo=" + motivo + "\r\n");
        }
        try {
            new ProcessBuilder(javaw, "-jar", jar.getAbsolutePath()).directory(pasta).start();
            log(log, "NewSystem aberto de novo.");
        } catch (Exception e) {
            log(log, "Nao foi possivel abrir o NewSystem: " + e.getMessage());
        }
    }

    /** Consegue criar um arquivo na pasta? (sem permissão de Modificar, a troca nunca funciona) */
    static boolean pastaGravavel(File pasta) {
        File t = new File(pasta, "teste-gravacao.tmp");
        try {
            if (t.exists()) t.delete();
            if (!t.createNewFile()) return false;
            return t.delete();
        } catch (Exception e) {
            return false;
        }
    }

    private static String agora() {
        return new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date());
    }

    private static void gravar(File f, String txt) {
        try (PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(new FileOutputStream(f, false), "UTF-8"))) {
            w.print(txt);
        } catch (Exception ignorado) { }
    }

    private static void log(File f, String m) {
        try (PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(new FileOutputStream(f, true), "UTF-8"))) {
            w.println(agora() + "  " + m);
        } catch (Exception ignorado) { }
    }
}
