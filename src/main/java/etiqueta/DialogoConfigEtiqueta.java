package etiqueta;

import javax.swing.*;
import java.awt.*;

/** Janela "Configurar etiqueta" (usada na Entrada de NF-e): o mesmo painel da subaba Impressora do modulo Etiquetas. */
public class DialogoConfigEtiqueta extends JDialog {

    private boolean salvo = false;

    public DialogoConfigEtiqueta(Window dono, ConfigEtiqueta atual, ImpressoraEtiqueta.Dados exemplo) {
        super(dono, "Configurar etiqueta", ModalityType.APPLICATION_MODAL);
        PainelConfigEtiqueta painel = new PainelConfigEtiqueta(atual, exemplo, () -> { salvo = true; dispose(); });
        JButton btnFechar = new JButton("Fechar");
        btnFechar.addActionListener(e -> dispose());
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        sul.add(btnFechar);
        JPanel raiz = new JPanel(new BorderLayout());
        raiz.add(painel, BorderLayout.CENTER);
        raiz.add(sul, BorderLayout.SOUTH);
        setContentPane(raiz);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        Dimension d = getSize();
        Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(d.width, tela.width - 40), Math.min(d.height, tela.height - 40));
        setLocationRelativeTo(dono);
    }

    public boolean isSalvo() { return salvo; }
}
