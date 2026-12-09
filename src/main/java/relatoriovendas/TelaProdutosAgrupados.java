package relatoriovendas;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;

/**
 * Menu: Relatorios > Produtos Agrupados - Vendas (pedidos e faturamento)
 * Execucao isolada: java -cp NewSystemV1.jar relatoriovendas.TelaProdutosAgrupados
 */
public class TelaProdutosAgrupados extends PainelRelatorio {

    private JTextField txtCliente, txtProduto, txtGrupo;
    private JComboBox<String> cbSituacao;

    public TelaProdutosAgrupados(String usuario) {
        super(usuario, "Produtos Agrupados - Vendas",
                "Tudo que gerou pedido, agrupado por produto, e se o pedido foi faturado (NF-e / NFC-e).");
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        txtCliente = new JTextField(7);
        txtCliente.setToolTipText("Código do cliente (vazio = todos)");
        txtProduto = new JTextField(22);
        txtProduto.setToolTipText("Código do produto ou parte da descrição (vazio = todos)");
        txtGrupo = new JTextField(14);
        txtGrupo.setToolTipText("Parte do nome do grupo do produto (vazio = todos)");
        cbSituacao = new JComboBox<>(new String[]{"Todos os pedidos", "Somente faturados", "Somente NÃO faturados"});

        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(cbSituacao);
        l1.add(new JLabel("   Cliente (código):"));
        l1.add(txtCliente);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Pedidos:"), c);
        c.gridx = 1; p.add(l1, c);

        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l2.add(txtProduto);
        l2.add(new JLabel("   Grupo:"));
        l2.add(txtGrupo);
        c.gridx = 0; c.gridy = linha + 1; p.add(new JLabel("Produto (código ou descrição):"), c);
        c.gridx = 1; p.add(l2, c);
        return linha + 2;
    }

    @Override protected String validar() {
        String cli = txtCliente.getText().trim();
        if (!cli.isEmpty() && !cli.matches("\\d{1,9}")) return "Código do cliente inválido (somente números) ou deixe vazio.";
        return null;
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        ProdutosAgrupadosRepository.Filtro f = new ProdutosAgrupadosRepository.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        String cli = txtCliente.getText().trim();
        f.idCliente = cli.isEmpty() ? 0 : Integer.parseInt(cli);
        f.produto = txtProduto.getText();
        f.grupo = txtGrupo.getText();
        int s = cbSituacao.getSelectedIndex();
        f.situacao = s == 1 ? ProdutosAgrupadosRepository.Situacao.FATURADOS
                : s == 2 ? ProdutosAgrupadosRepository.Situacao.NAO_FATURADOS : ProdutosAgrupadosRepository.Situacao.TODOS;
        return new ProdutosAgrupadosRepository().gerar(f);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Produtos Agrupados - Vendas");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new TelaProdutosAgrupados(System.getProperty("user.name")));
            f.setSize(1200, 760);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
