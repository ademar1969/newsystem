package visao;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * 1.9.3: janela de quantidade + valor feita toda pelo teclado (Ficha do Material do PDV e Incluir no orçamento):
 *  - abre com a Quantidade selecionada (azul): é só digitar por cima;
 *  - Enter na quantidade vai para o Valor (também selecionado);
 *  - Enter no valor vai para o OK; Enter no OK confirma;
 *  - ESC fecha sem incluir.
 */
public final class DialogoQuantidadeValor {

    private DialogoQuantidadeValor() { }

    /** true = OK. "campos" ja contem tq e tv. */
    public static boolean mostrar(Component pai, String titulo, JComponent campos, JTextField tq, JTextField tv) {
        Window dono = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(dono, titulo, Dialog.ModalityType.APPLICATION_MODAL);
        JButton ok = new JButton("OK"), cancelar = new JButton("Cancelar");
        boolean[] confirmado = {false};
        ok.addActionListener(e -> { confirmado[0] = true; d.dispose(); });
        cancelar.addActionListener(e -> d.dispose());

        FocusAdapter selecionar = new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                JTextField t = (JTextField) e.getComponent();
                SwingUtilities.invokeLater(t::selectAll);
            }
        };
        tq.addFocusListener(selecionar);
        tv.addFocusListener(selecionar);
        tq.addActionListener(e -> tv.requestFocusInWindow());   // Enter na quantidade -> valor
        tv.addActionListener(e -> ok.requestFocusInWindow());   // Enter no valor -> OK

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
        botoes.add(ok);
        botoes.add(cancelar);
        JPanel conteudo = new JPanel(new BorderLayout(6, 10));
        conteudo.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        conteudo.add(campos);
        conteudo.add(botoes, BorderLayout.SOUTH);
        d.setContentPane(conteudo);
        d.getRootPane().setDefaultButton(ok); // com o foco no OK, Enter confirma
        d.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fechar");
        d.getRootPane().getActionMap().put("fechar", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { d.dispose(); }
        });
        d.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { tq.requestFocusInWindow(); tq.selectAll(); }
        });
        d.pack();
        d.setLocationRelativeTo(pai);
        d.setVisible(true);
        return confirmado[0];
    }
}
