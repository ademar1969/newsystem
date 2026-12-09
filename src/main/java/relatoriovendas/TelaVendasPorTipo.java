package relatoriovendas;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;

/**
 * Menu: Relatorios > Vendas por Tipo e Embalagem (litros)
 * Ex.: CHOPP CLARO  -> embalagem 50 L: 1 (50 L) + embalagem 40 L: 1 (40 L) = 90 L.
 */
public class TelaVendasPorTipo extends PainelRelatorio {

    private JTextField txtProduto;
    private JComboBox<String> cbSituacao;
    private JCheckBox ckSemTipo;

    public TelaVendasPorTipo(String usuario) {
        super(usuario, "Vendas por Tipo e Embalagem (litros)",
                "Vendas agrupadas por tipo (chopp claro, escuro, vinho...) e por embalagem (50 L, 40 L, 30 L...), com o total em litros.");
        rbSintetico.setText("Sintético (tipo e embalagem)");
        rbAnalitico.setText("Analítico (mostra os produtos de cada embalagem)");
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        cbSituacao = new JComboBox<>(new String[]{"Todos os pedidos", "Somente faturados", "Somente NÃO faturados"});
        txtProduto = new JTextField(22);
        txtProduto.setToolTipText("Código do produto ou parte da descrição (vazio = todos)");
        ckSemTipo = new JCheckBox("Incluir produtos sem tipo (copos, garrafas...) em OUTROS");
        JButton bTipos = new JButton("Tipos dos produtos...");
        bTipos.setToolTipText("Qual produto é chopp claro, escuro, vinho... e quantos litros tem cada unidade (barril 50 L = 50)");
        bTipos.addActionListener(e -> new TelaMapaTipos.DialogoTipos(SwingUtilities.getWindowAncestor(this)).setVisible(true));

        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(cbSituacao);
        l1.add(new JLabel("      "));
        l1.add(bTipos);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Pedidos:"), c);
        c.gridx = 1; p.add(l1, c);

        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l2.add(txtProduto);
        l2.add(new JLabel("   "));
        l2.add(ckSemTipo);
        c.gridx = 0; c.gridy = linha + 1; p.add(new JLabel("Produto (código ou descrição):"), c);
        c.gridx = 1; p.add(l2, c);
        return linha + 2;
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        VendasPorTipoRepository.Filtro f = new VendasPorTipoRepository.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        f.produto = txtProduto.getText();
        f.incluirSemTipo = ckSemTipo.isSelected();
        int s = cbSituacao.getSelectedIndex();
        f.situacao = s == 1 ? ProdutosAgrupadosRepository.Situacao.FATURADOS
                : s == 2 ? ProdutosAgrupadosRepository.Situacao.NAO_FATURADOS : ProdutosAgrupadosRepository.Situacao.TODOS;
        return new VendasPorTipoRepository().gerar(f);
    }
}
