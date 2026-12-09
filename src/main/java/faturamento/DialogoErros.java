package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Supplier;

/** Lista de erros/avisos com atalho para corrigir o cadastro do cliente ou do produto. */
class DialogoErros extends JDialog {

    private final DefaultTableModel modelo = new DefaultTableModel(new String[]{"Nível", "Tipo", "Referência", "Problema"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final JLabel lblResumo = new JLabel();
    private final JButton btnCorrigir = UiFat.botao("Corrigir cadastro", UiFat.LARANJA);
    private List<Pendencia> pendencias;
    private final Supplier<List<Pendencia>> reverificar;
    private final Runnable abrirClientes, abrirProdutos;
    private boolean alterouCadastro = false;

    private DialogoErros(Window pai, List<Pendencia> lista, Supplier<List<Pendencia>> reverificar, Runnable previa,
                         Runnable abrirClientes, Runnable abrirProdutos) {
        super(pai, "Verificação de erros do faturamento", ModalityType.APPLICATION_MODAL);
        this.reverificar = reverificar;
        this.abrirClientes = abrirClientes;
        this.abrirProdutos = abrirProdutos;

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));
        lblResumo.setFont(new Font(UiFat.FONTE, Font.BOLD, 14));
        raiz.add(lblResumo, BorderLayout.NORTH);

        UiFat.estilizar(tabela);
        tabela.setAutoCreateRowSorter(false);
        UiFat.larguras(tabela, 70, 110, 260, 560);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                if (!sel && r < pendencias.size()) comp.setBackground(pendencias.get(r).erro ? UiFat.LINHA_ERRO : UiFat.LINHA_AVISO);
                setToolTipText(v == null ? null : "<html><body style='width:400px'>" + PreviaNotaHtml.esc(String.valueOf(v)) + "</body></html>");
                return comp;
            }
        });
        raiz.add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout());
        JLabel dica = UiFat.rotulo("Duplo clique na linha de cliente/produto abre o cadastro para correção.");
        dica.setForeground(UiFat.CINZA);
        rodape.add(dica, BorderLayout.WEST);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnReverificar = UiFat.botao("Verificar novamente", UiFat.AZUL);
        JButton btnPrevia = UiFat.botao("Pré-visualizar nota", UiFat.CINZA);
        JButton btnFechar = UiFat.botaoLeve("Fechar");
        botoes.add(btnCorrigir);
        botoes.add(btnReverificar);
        if (previa != null) botoes.add(btnPrevia);
        botoes.add(btnFechar);
        rodape.add(botoes, BorderLayout.EAST);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnCorrigir.addActionListener(e -> corrigirSelecionada());
        btnReverificar.addActionListener(e -> atualizar(reverificar.get()));
        btnPrevia.addActionListener(e -> { dispose(); previa.run(); });
        btnFechar.addActionListener(e -> dispose());
        tabela.getSelectionModel().addListSelectionListener(e -> habilitar());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) corrigirSelecionada(); }
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setContentPane(raiz);
        setSize(1060, 460);
        setLocationRelativeTo(pai);
        atualizar(lista);
    }

    private void atualizar(List<Pendencia> lista) {
        this.pendencias = lista;
        modelo.setRowCount(0);
        int erros = 0;
        for (Pendencia p : lista) {
            if (p.erro) erros++;
            modelo.addRow(new Object[]{p.erro ? "ERRO" : "Aviso", p.tipo.descricao, p.referencia, p.mensagem});
        }
        int avisos = lista.size() - erros;
        if (lista.isEmpty()) {
            lblResumo.setText("Nenhum erro encontrado. Os pedidos podem ser faturados.");
            lblResumo.setForeground(UiFat.VERDE);
        } else if (erros == 0) {
            lblResumo.setText("Nenhum erro. " + avisos + " aviso(s) para conferir — a nota pode ser emitida.");
            lblResumo.setForeground(new Color(138, 109, 0));
        } else {
            lblResumo.setText(erros + " erro(s) impedem a emissão" + (avisos > 0 ? " e " + avisos + " aviso(s)" : "") + ".");
            lblResumo.setForeground(UiFat.VERMELHO);
        }
        for (int i = 0; i < lista.size(); i++) {
            if (lista.get(i).podeCorrigirNoCadastro()) { tabela.setRowSelectionInterval(i, i); break; }
        }
        habilitar();
    }

    private void habilitar() {
        int r = tabela.getSelectedRow();
        btnCorrigir.setEnabled(r >= 0 && r < pendencias.size() && pendencias.get(r).podeCorrigirNoCadastro());
    }

    private void corrigirSelecionada() {
        int r = tabela.getSelectedRow();
        if (r < 0 || r >= pendencias.size()) return;
        Pendencia p = pendencias.get(r);
        if (!p.podeCorrigirNoCadastro()) {
            if (p.tipo == Pendencia.Tipo.PRODUTO && abrirProdutos != null) {
                int op = JOptionPane.showConfirmDialog(this, "Este produto não está no cadastro. Abrir a tela de Produtos?",
                        "Produto", JOptionPane.YES_NO_OPTION);
                if (op == JOptionPane.YES_OPTION) { dispose(); abrirProdutos.run(); }
            }
            return;
        }
        if (DialogoCorrigirCadastro.corrigir(this, p, abrirClientes == null ? null : () -> { dispose(); abrirClientes.run(); },
                abrirProdutos == null ? null : () -> { dispose(); abrirProdutos.run(); })) {
            alterouCadastro = true;
            if (isDisplayable()) atualizar(reverificar.get());
        }
    }

    /** Mostra a lista. Retorna true se algum cadastro foi alterado (a tela recarrega os itens). */
    static boolean mostrar(Component pai, List<Pendencia> lista, Supplier<List<Pendencia>> reverificar, Runnable previa,
                           Runnable abrirClientes, Runnable abrirProdutos) {
        DialogoErros d = new DialogoErros(SwingUtilities.getWindowAncestor(pai), lista, reverificar, previa, abrirClientes, abrirProdutos);
        d.setVisible(true);
        return d.alterouCadastro;
    }
}
