package util;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Janelinha "Processando..." com a barra andando (mesmo estilo da janela do backup ao sair),
 * para o usuario saber que o sistema esta puxando os dados.
 * Nao bloqueia: o trabalho roda num SwingWorker e chama {@link #fechar()} no done().
 * So aparece se o trabalho demorar mais que 250 ms (evita piscar em consultas rapidas).
 * Uso:  JanelaProcessando j = JanelaProcessando.abrir(this, "Notas", "Carregando os itens...");  ...  j.fechar();
 */
public final class JanelaProcessando {

    private final JDialog d;
    private final JLabel lblMsg = new JLabel(" ");
    private final JLabel lblTempo = new JLabel(" ");
    private final long inicio = System.currentTimeMillis();
    private final Timer relogio;
    private final Timer atraso;
    private boolean fechada;

    private JanelaProcessando(Component pai, String titulo, String msg) {
        Window dono = pai == null ? null : (pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai));
        d = new JDialog(dono, titulo, Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        d.setFocusableWindowState(false);   // nao rouba o foco da tela
        JLabel cab = new JLabel("Aguarde, processando...");
        cab.setFont(cab.getFont().deriveFont(Font.BOLD, 15f));
        lblMsg.setText(msg);
        lblMsg.setFont(lblMsg.getFont().deriveFont(Font.PLAIN, 13f));
        lblTempo.setFont(lblTempo.getFont().deriveFont(Font.PLAIN, 11f));
        lblTempo.setForeground(Color.GRAY);
        JProgressBar barra = new JProgressBar();
        barra.setIndeterminate(true);
        barra.setPreferredSize(new Dimension(420, 20));
        JPanel meio = new JPanel(new BorderLayout(4, 4));
        meio.add(lblMsg, BorderLayout.NORTH);
        meio.add(barra, BorderLayout.CENTER);
        meio.add(lblTempo, BorderLayout.SOUTH);
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(12, 14, 12, 14));
        p.add(cab, BorderLayout.NORTH);
        p.add(meio, BorderLayout.CENTER);
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(dono);
        relogio = new Timer(1000, e -> {
            long s = (System.currentTimeMillis() - inicio) / 1000;
            lblTempo.setText("Tempo: " + (s < 60 ? s + " s" : (s / 60) + " min " + (s % 60) + " s"));
        });
        atraso = new Timer(250, e -> { if (!fechada) { d.setVisible(true); relogio.start(); } });
        atraso.setRepeats(false);
    }

    /** Cria e mostra (apos 250 ms) a janela. Chamar na thread da tela (EDT). */
    public static JanelaProcessando abrir(Component pai, String titulo, String msg) {
        JanelaProcessando j = new JanelaProcessando(pai, titulo, msg);
        j.atraso.start();
        return j;
    }

    /** Troca a mensagem (pode ser chamada de qualquer thread). */
    public void mensagem(String msg) {
        SwingUtilities.invokeLater(() -> { lblMsg.setText(msg); d.pack(); });
    }

    /** Fecha a janela (pode ser chamada de qualquer thread, mais de uma vez). */
    public void fechar() {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(this::fechar); return; }
        fechada = true;
        atraso.stop();
        relogio.stop();
        d.dispose();
    }
}
