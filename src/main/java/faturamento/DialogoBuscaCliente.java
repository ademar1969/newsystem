package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** Pesquisa de cliente (tabela cadastro) por nome, CPF/CNPJ ou codigo. */
public class DialogoBuscaCliente extends JDialog {

    private final FaturamentoRepository repo = new FaturamentoRepository();
    private final JTextField txtFiltro = new JTextField(30);
    private final DefaultTableModel modelo = new DefaultTableModel(new String[]{"Código", "Nome / Razão social", "CPF / CNPJ", "Cidade"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<FaturamentoRepository.ClienteResumo> resultado = new ArrayList<>();
    private FaturamentoRepository.ClienteResumo escolhido;

    DialogoBuscaCliente(Window pai, String filtroInicial) {
        super(pai, "Pesquisar cliente", ModalityType.APPLICATION_MODAL);
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        topo.add(UiFat.rotulo("Nome, CPF/CNPJ ou código:"));
        topo.add(txtFiltro);
        JButton btn = UiFat.botao("Pesquisar", UiFat.AZUL);
        topo.add(btn);
        raiz.add(topo, BorderLayout.NORTH);

        UiFat.estilizar(tabela);
        UiFat.larguras(tabela, 70, 360, 150, 160);
        raiz.add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton ok = UiFat.botao("Selecionar", UiFat.VERDE);
        JButton cancelar = UiFat.botaoLeve("Cancelar");
        rodape.add(ok);
        rodape.add(cancelar);
        raiz.add(rodape, BorderLayout.SOUTH);

        btn.addActionListener(e -> pesquisar());
        txtFiltro.addActionListener(e -> pesquisar());
        ok.addActionListener(e -> confirmar());
        cancelar.addActionListener(e -> dispose());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) confirmar(); }
        });
        tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ok");
        tabela.getActionMap().put("ok", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { confirmar(); }
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setContentPane(raiz);
        setSize(820, 480);
        setLocationRelativeTo(pai);
        txtFiltro.setText(filtroInicial == null ? "" : filtroInicial);
        if (!txtFiltro.getText().trim().isEmpty()) SwingUtilities.invokeLater(this::pesquisar);
    }

    private void pesquisar() {
        try {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            resultado = repo.buscarClientes(txtFiltro.getText());
            modelo.setRowCount(0);
            for (FaturamentoRepository.ClienteResumo c : resultado) {
                modelo.addRow(new Object[]{c.id, c.nome, PreviaNotaHtml.fmtDoc(c.documento), c.cidade});
            }
            if (!resultado.isEmpty()) {
                tabela.setRowSelectionInterval(0, 0);
                tabela.requestFocusInWindow();
            }
        } catch (Exception e) {
            UiFat.erro(this, "Pesquisar cliente", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void confirmar() {
        int v = tabela.getSelectedRow();
        if (v < 0) return;
        escolhido = resultado.get(tabela.convertRowIndexToModel(v));
        dispose();
    }

    public static FaturamentoRepository.ClienteResumo escolher(Component pai, String filtro) {
        DialogoBuscaCliente d = new DialogoBuscaCliente(SwingUtilities.getWindowAncestor(pai), filtro);
        d.setVisible(true);
        return d.escolhido;
    }
}
