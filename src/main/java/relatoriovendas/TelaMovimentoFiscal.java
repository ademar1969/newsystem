package relatoriovendas;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;

/**
 * Menu: Relatorios > Movimento de Estoque por Notas Fiscais
 * Execucao isolada: java -cp NewSystemV1.jar relatoriovendas.TelaMovimentoFiscal
 */
public class TelaMovimentoFiscal extends PainelRelatorio {

    private JTextField txtProduto, txtGrupo;
    private JCheckBox ckSemMovimento;

    public TelaMovimentoFiscal(String usuario) {
        super(usuario, "Movimento de Estoque por Notas Fiscais",
                "Estoque inicial do período  +  notas de entrada  -  NF-e de saída  -  NFC-e (cupom)  =  estoque final.");
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        txtProduto = new JTextField(22);
        txtProduto.setToolTipText("Código do produto ou parte da descrição (vazio = todos)");
        txtGrupo = new JTextField(14);
        txtGrupo.setToolTipText("Parte do nome do grupo do produto (vazio = todos)");
        ckSemMovimento = new JCheckBox("Incluir produtos com estoque e sem nota no período");

        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(txtProduto);
        l1.add(new JLabel("   Grupo:"));
        l1.add(txtGrupo);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Produto (código ou descrição):"), c);
        c.gridx = 1; p.add(l1, c);
        c.gridx = 1; c.gridy = linha + 1; p.add(ckSemMovimento, c);
        return linha + 2;
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        MovimentoFiscalRepository.Filtro f = new MovimentoFiscalRepository.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        f.produto = txtProduto.getText();
        f.grupo = txtGrupo.getText();
        f.incluirSemMovimento = ckSemMovimento.isSelected();
        return new MovimentoFiscalRepository().gerar(f);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Movimento de Estoque por Notas Fiscais");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new TelaMovimentoFiscal(System.getProperty("user.name")));
            f.setSize(1200, 760);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
