package financeiro;

import java.awt.Component;
import java.awt.Desktop;
import java.io.File;
import javax.swing.JOptionPane;

/** 1.34.0 - Abre o PDF gerado (no VendasNFe ficava na tela de pré-vendas). */
final class TelaPreVendas {
    private TelaPreVendas() { }

    static void abrirArquivo(Component pai, File f) {
        try {
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Relatório gravado em:\n" + f.getAbsolutePath(), "Financeiro", JOptionPane.INFORMATION_MESSAGE);
        }
    }
}
