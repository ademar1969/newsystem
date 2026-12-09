package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.concurrent.Callable;

/** Pre-visualizacao da nota (espelho local) + DANFE de pre-visualizacao (gerado pelo sistema) + XML. */
class DialogoPrevia extends JDialog {

    DialogoPrevia(Window pai, String html, Callable<File> danfeOficial, Callable<String> json) {
        super(pai, "Pré-visualização da NF-e (sem valor fiscal)", ModalityType.APPLICATION_MODAL);
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(new EmptyBorder(8, 8, 8, 8));

        JEditorPane ed = new JEditorPane("text/html", html);
        ed.setEditable(false);
        ed.setCaretPosition(0);
        raiz.add(new JScrollPane(ed), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnDanfe = UiFat.botao("DANFE de pré-visualização", UiFat.AZUL);
        btnDanfe.setToolTipText("Gera o PDF do DANFE com a tarja SEM VALOR FISCAL. Não vai para a SEFAZ e não usa número.");
        JButton btnJson = UiFat.botaoLeve("Ver XML");
        JButton btnFechar = UiFat.botaoLeve("Fechar");
        if (danfeOficial != null) rodape.add(btnDanfe);
        if (json != null) rodape.add(btnJson);
        rodape.add(btnFechar);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnDanfe.addActionListener(e -> {
            btnDanfe.setEnabled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<File, Void>() {
                @Override protected File doInBackground() throws Exception { return danfeOficial.call(); }
                @Override protected void done() {
                    setCursor(Cursor.getDefaultCursor());
                    btnDanfe.setEnabled(true);
                    try {
                        UiFat.abrirArquivo(DialogoPrevia.this, get());
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        JOptionPane.showMessageDialog(DialogoPrevia.this,
                                c.getMessage() + "\n\nO espelho desta tela continua valendo para conferência.",
                                "DANFE de pré-visualização", JOptionPane.WARNING_MESSAGE);
                    }
                }
            }.execute();
        });
        btnJson.addActionListener(e -> {
            try {
                JTextArea ta = new JTextArea(json.call(), 30, 90);
                ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                ta.setEditable(false);
                ta.setCaretPosition(0);
                JOptionPane.showMessageDialog(this, new JScrollPane(ta), "XML da NF-e (como será enviado, sem assinatura)", JOptionPane.PLAIN_MESSAGE);
            } catch (Exception ex) {
                UiFat.erro(this, "XML", ex);
            }
        });
        btnFechar.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setContentPane(raiz);
        Dimension tela = Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(1000, tela.width - 80), Math.min(820, tela.height - 80));
        setLocationRelativeTo(pai);
    }
}
