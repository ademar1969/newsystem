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
 *   javaw -cp <pasta>\atualizador atualizacao.Trocador <jar> <jar.novo> <jar.bak> <javaw> <log>
 *
 *  1) espera o NewSystem fechar (o Windows libera o arquivo do jar);
 *  2) guarda o jar atual como .bak e coloca o novo no lugar (se falhar, volta o .bak);
 *  3) abre o NewSystem de novo.
 * Não usa nenhuma outra classe do sistema (só a biblioteca padrão do Java 8).
 */
public final class Trocador {

    public static void main(String[] a) {
        if (a.length < 5) return;
        File jar = new File(a[0]), novo = new File(a[1]), bak = new File(a[2]), log = new File(a[4]);
        String javaw = a[3];
        log(log, "Atualizacao: aguardando o NewSystem fechar.");
        boolean ok = false;
        // até 60 s: enquanto o NewSystem estiver aberto, o Windows não deixa mexer no jar
        for (int i = 0; i < 120 && !ok; i++) {
            try {
                Thread.sleep(500);
                if (!novo.isFile()) { log(log, "Arquivo novo nao encontrado: " + novo); break; }
                if (bak.exists() && !bak.delete()) continue;
                if (!jar.renameTo(bak)) continue;            // jar ainda em uso: tenta de novo
                if (novo.renameTo(jar)) {
                    ok = true;
                    log(log, "Jar trocado com sucesso.");
                } else {
                    bak.renameTo(jar);                        // não conseguiu: volta o anterior
                    log(log, "Nao foi possivel colocar o novo jar; versao anterior mantida.");
                    break;
                }
            } catch (Exception e) {
                log(log, "Tentativa " + i + ": " + e.getMessage());
            }
        }
        if (!ok) log(log, "Atualizacao NAO aplicada: o sistema continua na versao anterior.");
        try {
            new ProcessBuilder(javaw, "-jar", jar.getAbsolutePath()).directory(jar.getParentFile()).start();
            log(log, "NewSystem aberto de novo.");
        } catch (Exception e) {
            log(log, "Nao foi possivel abrir o NewSystem: " + e.getMessage());
        }
    }

    private static void log(File f, String m) {
        try (PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(new FileOutputStream(f, true), "UTF-8"))) {
            w.println(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "  " + m);
        } catch (Exception ignorado) { }
    }
}
