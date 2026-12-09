package manufatura;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntSupplier;

/**
 * 1.34.0 - ESC fecha as telas da Manufatura. Se houver algo digitado e não gravado, abre antes um aviso VERMELHO
 * ("Sair sem gravar?") dizendo quantos campos foram alterados.
 */
public final class TeclaEsc {

    private static final KeyStroke ESC = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
    private static final Color VERMELHO = new Color(0xC62828);

    private TeclaEsc() { }

    /** Conta os campos alterados pelo usuário dentro de um painel (texto, combos e caixas de marcar). */
    public static class Rastreador implements IntSupplier {
        private final Set<Component> alterados = new HashSet<>();

        public static Rastreador em(Container raiz) {
            Rastreador r = new Rastreador();
            r.ligar(raiz);
            return r;
        }

        private void ligar(Container c) {
            for (Component x : c.getComponents()) {
                if (x instanceof JTextComponent && ((JTextComponent) x).isEditable()) {
                    final Component alvo = x;
                    ((JTextComponent) x).getDocument().addDocumentListener(new DocumentListener() {
                        @Override public void insertUpdate(DocumentEvent e) { alterados.add(alvo); }

                        @Override public void removeUpdate(DocumentEvent e) { alterados.add(alvo); }

                        @Override public void changedUpdate(DocumentEvent e) { }
                    });
                } else if (x instanceof JComboBox) {
                    final Component alvo = x;
                    ((JComboBox<?>) x).addActionListener(e -> alterados.add(alvo));
                } else if (x instanceof JCheckBox || x instanceof JRadioButton) {
                    final Component alvo = x;
                    ((AbstractButton) x).addItemListener(e -> alterados.add(alvo));
                }
                if (x instanceof Container && !(x instanceof JComboBox)) ligar((Container) x);
            }
        }

        @Override public int getAsInt() { return alterados.size(); }
    }

    /** ESC na janela: fecha; com alterações (alteracoes > 0) pergunta antes no aviso vermelho. */
    public static void instalar(RootPaneContainer janela, IntSupplier alteracoes, Runnable fechar) {
        JRootPane rp = janela.getRootPane();
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ESC, "manufaturaEsc");
        rp.getActionMap().put("manufaturaEsc", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                int n = alteracoes == null ? 0 : alteracoes.getAsInt();
                if (n == 0 || sairSemGravar((Component) janela, n)) fechar.run();
            }
        });
    }

    /** Aviso vermelho. @return true = sair sem gravar. */
    public static boolean sairSemGravar(Component pai, int campos) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(w, "Atenção: dados não gravados", Dialog.ModalityType.APPLICATION_MODAL);
        final boolean[] sair = {false};
        JPanel p = new JPanel(new BorderLayout(0, 14));
        p.setBackground(VERMELHO);
        p.setBorder(BorderFactory.createEmptyBorder(18, 22, 16, 22));
        JLabel msg = new JLabel("<html><div style='color:white;font-size:14px'><b>Você digitou e não gravou.</b><br><br>"
                + (campos == 1 ? "1 campo foi alterado." : campos + " campos foram alterados.")
                + (campos >= 3 ? "<br><b>São muitas alterações!</b>" : "")
                + "<br><br>Se sair agora, o que foi digitado será perdido.</div></html>");
        p.add(msg, BorderLayout.CENTER);
        JButton continuar = new JButton("Continuar digitando");
        JButton descartar = new JButton("Sair sem gravar");
        continuar.addActionListener(e -> d.dispose());
        descartar.addActionListener(e -> {
            sair[0] = true;
            d.dispose();
        });
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        b.setOpaque(false);
        b.add(descartar);
        b.add(continuar);
        p.add(b, BorderLayout.SOUTH);
        d.setContentPane(p);
        d.getRootPane().setDefaultButton(continuar);
        d.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ESC, "fechar");
        d.getRootPane().getActionMap().put("fechar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { d.dispose(); }   // ESC aqui = continuar digitando
        });
        d.pack();
        d.setLocationRelativeTo(w);
        Toolkit.getDefaultToolkit().beep();
        d.setVisible(true);
        return sair[0];
    }

    /**
     * Igual a JOptionPane.showConfirmDialog, mas o ESC confere se há campos digitados no formulário e, se houver,
     * pede confirmação no aviso vermelho.
     */
    public static int confirmar(Component pai, Object msg, String titulo, int opcoes, int tipo) {
        JOptionPane op = new JOptionPane(msg, tipo, opcoes);
        JDialog d = op.createDialog(pai, titulo);
        Rastreador r = msg instanceof Container ? Rastreador.em((Container) msg) : null;
        op.getActionMap().put("close", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                int n = r == null ? 0 : r.getAsInt();
                if (n == 0 || sairSemGravar(d, n)) op.setValue(JOptionPane.CLOSED_OPTION);
            }
        });
        d.setResizable(true);
        d.setVisible(true);
        d.dispose();
        Object v = op.getValue();
        return v instanceof Integer ? (Integer) v : JOptionPane.CLOSED_OPTION;
    }

    public static int confirmar(Component pai, Object msg, String titulo, int opcoes) {
        return confirmar(pai, msg, titulo, opcoes, JOptionPane.QUESTION_MESSAGE);
    }
}
