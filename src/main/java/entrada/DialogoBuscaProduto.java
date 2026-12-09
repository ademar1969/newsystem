package entrada;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;

/** Busca de produto da base por descricao, codigo ou EAN, ordenada pela similaridade. */
public class DialogoBuscaProduto extends JDialog {

    private final ComparadorProdutos comparador;
    private final JTextField txtBusca = new JTextField();
    private final DefaultTableModel modelo = new DefaultTableModel(
            new String[]{"Código", "Descrição", "EAN", "Un", "Custo", "Estoque", "Parecido"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<ComparadorProdutos.Candidato> resultado = new ArrayList<>();

    private ProdutoBase escolhido;
    private boolean cadastrarNovo;

    public DialogoBuscaProduto(Window dono, ComparadorProdutos comparador, ItemEntrada item) {
        super(dono, "Vincular produto - item " + item.numeroItem, ModalityType.APPLICATION_MODAL);
        this.comparador = comparador;
        setSize(900, 480);
        setLocationRelativeTo(dono);
        setLayout(new BorderLayout(8, 8));

        JPanel topo = new JPanel(new BorderLayout(6, 6));
        topo.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        JLabel info = new JLabel("<html><b>Na nota:</b> " + escapar(item.descricao)
                + "  &nbsp; <b>Cód. fornecedor:</b> " + escapar(item.codigoFornecedor)
                + (item.ean.isEmpty() ? "" : "  &nbsp; <b>EAN:</b> " + item.ean) + "</html>");
        topo.add(info, BorderLayout.NORTH);
        topo.add(new JLabel("Buscar (descrição, código ou EAN):"), BorderLayout.WEST);
        topo.add(txtBusca, BorderLayout.CENTER);
        add(topo, BorderLayout.NORTH);

        tabela.setRowHeight(22);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(420);
        add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton btnUsar = new JButton("Usar este produto [Enter]");
        JButton btnNovo = new JButton("Cadastrar como produto novo");
        JButton btnCancelar = new JButton("Cancelar [Esc]");
        botoes.add(btnNovo);
        botoes.add(btnUsar);
        botoes.add(btnCancelar);
        add(botoes, BorderLayout.SOUTH);

        btnUsar.addActionListener(e -> usarSelecionado());
        btnNovo.addActionListener(e -> { cadastrarNovo = true; dispose(); });
        btnCancelar.addActionListener(e -> dispose());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) usarSelecionado(); }
        });
        txtBusca.addActionListener(e -> usarSelecionado());
        txtBusca.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { pesquisar(); }
            public void removeUpdate(DocumentEvent e) { pesquisar(); }
            public void changedUpdate(DocumentEvent e) { pesquisar(); }
        });
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        // setas no campo de busca movem a selecao da tabela
        txtBusca.registerKeyboardAction(e -> mover(1), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);
        txtBusca.registerKeyboardAction(e -> mover(-1), KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), JComponent.WHEN_FOCUSED);

        txtBusca.setText(item.descricao);
        txtBusca.selectAll();
    }

    private void mover(int d) {
        int n = modelo.getRowCount();
        if (n == 0) return;
        int r = Math.max(0, Math.min(n - 1, tabela.getSelectedRow() + d));
        tabela.setRowSelectionInterval(r, r);
        tabela.scrollRectToVisible(tabela.getCellRect(r, 0, true));
    }

    private void pesquisar() {
        resultado = comparador.buscar(txtBusca.getText(), 50);
        modelo.setRowCount(0);
        DecimalFormat df = new DecimalFormat("#,##0.00");
        for (ComparadorProdutos.Candidato c : resultado) {
            ProdutoBase p = c.produto;
            modelo.addRow(new Object[]{p.codigoProduto, p.descricao, p.ean, p.unidade,
                    df.format(p.custo), df.format(p.saldo), Math.round(c.similaridade * 100) + "%"});
        }
        if (modelo.getRowCount() > 0) tabela.setRowSelectionInterval(0, 0);
    }

    private void usarSelecionado() {
        int r = tabela.getSelectedRow();
        if (r < 0) return;
        escolhido = resultado.get(tabela.convertRowIndexToModel(r)).produto;
        dispose();
    }

    public ProdutoBase getEscolhido() { return escolhido; }

    public boolean isCadastrarNovo() { return cadastrarNovo; }

    private static String escapar(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
