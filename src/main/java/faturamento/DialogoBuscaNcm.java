package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;

/**
 * Pesquisa o NCM na web (tabela oficial Siscomex, com BrasilAPI de reserva) e deixa o usuario escolher.
 * Devolve o NCM escolhido (8 numeros) ou null se cancelar.
 */
class DialogoBuscaNcm extends JDialog {

    private final JTextField txtBusca = new JTextField(40);
    private final JButton btnPesquisar = UiFat.botao("Pesquisar", UiFat.AZUL);
    private final JButton btnUsar = UiFat.botao("Usar este NCM", UiFat.VERDE);
    private final JLabel lblStatus = UiFat.rotulo(" ");
    private final JLabel lblDetalhe = new JLabel(" ");
    private final DefaultTableModel modelo = new DefaultTableModel(new String[]{"NCM", "Item (o que diferencia)", "Posição / grupo"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<BuscaNcmService.Ncm> resultados = Collections.emptyList();
    private SwingWorker<BuscaNcmService.Resultado, Void> tarefa;
    private String escolhido;

    private DialogoBuscaNcm(Window pai, String descricaoProduto, String ncmAtual) {
        super(pai, "Buscar NCM na web", ModalityType.APPLICATION_MODAL);

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));

        // topo: campo de pesquisa
        JPanel topo = new JPanel(new BorderLayout(6, 4));
        JLabel instr = UiFat.rotulo("<html>Pesquise pela descrição do produto (ex.: <i>parafuso aço</i>) ou pelo código (ex.: <i>7318</i>).</html>");
        instr.setForeground(UiFat.CINZA);
        topo.add(instr, BorderLayout.NORTH);
        txtBusca.setFont(new Font(UiFat.FONTE, Font.PLAIN, 13));
        topo.add(txtBusca, BorderLayout.CENTER);
        topo.add(btnPesquisar, BorderLayout.EAST);
        raiz.add(topo, BorderLayout.NORTH);

        // centro: resultados
        UiFat.estilizar(tabela);
        tabela.setAutoCreateRowSorter(false); // mantem a ordem por relevancia
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        UiFat.larguras(tabela, 130, 450, 320);
        tabela.getColumnModel().getColumn(0).setMaxWidth(150);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                if (c == 0) setFont(getFont().deriveFont(Font.BOLD));
                boolean atual = r < resultados.size() && ncmAtual != null && resultados.get(r).codigo.equals(ncmAtual);
                if (!sel) comp.setBackground(atual ? UiFat.LINHA_AVISO : t.getBackground());
                if (c == 0 && atual) setText(v + "  (atual)");
                setToolTipText(r < resultados.size()
                        ? "<html><body style='width:420px'>" + PreviaNotaHtml.esc(resultados.get(r).caminho) + "</body></html>" : null);
                return comp;
            }
        });
        JPanel centro = new JPanel(new BorderLayout(4, 4));
        centro.add(new JScrollPane(tabela), BorderLayout.CENTER);
        lblDetalhe.setFont(new Font(UiFat.FONTE, Font.PLAIN, 12));
        lblDetalhe.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(UiFat.BORDA), new EmptyBorder(6, 8, 6, 8)));
        lblDetalhe.setPreferredSize(new Dimension(10, 58));
        lblDetalhe.setVerticalAlignment(SwingConstants.TOP);
        centro.add(lblDetalhe, BorderLayout.SOUTH);
        raiz.add(centro, BorderLayout.CENTER);

        // rodape
        JPanel rodape = new JPanel(new BorderLayout());
        lblStatus.setForeground(UiFat.CINZA);
        rodape.add(lblStatus, BorderLayout.CENTER);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnCancelar = UiFat.botaoLeve("Cancelar");
        botoes.add(btnUsar);
        botoes.add(btnCancelar);
        rodape.add(botoes, BorderLayout.EAST);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnPesquisar.addActionListener(e -> pesquisar());
        txtBusca.addActionListener(e -> pesquisar());
        txtBusca.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_DOWN && tabela.getRowCount() > 0) {
                    tabela.requestFocusInWindow();
                    tabela.setRowSelectionInterval(0, 0);
                }
            }
        });
        btnUsar.addActionListener(e -> usarSelecionado());
        btnCancelar.addActionListener(e -> dispose());
        tabela.getSelectionModel().addListSelectionListener(e -> mostrarDetalhe());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) usarSelecionado(); }
        });
        tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "usar");
        tabela.getActionMap().put("usar", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { usarSelecionado(); }
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setContentPane(raiz);
        setSize(920, 540);
        setLocationRelativeTo(pai);
        mostrarDetalhe();

        String inicial = descricaoProduto == null ? "" : descricaoProduto.trim();
        txtBusca.setText(inicial);
        if (!inicial.isEmpty()) SwingUtilities.invokeLater(this::pesquisar);
        else SwingUtilities.invokeLater(txtBusca::requestFocusInWindow);
    }

    private void pesquisar() {
        String q = txtBusca.getText().trim();
        if (q.isEmpty()) { txtBusca.requestFocusInWindow(); return; }
        if (tarefa != null && !tarefa.isDone()) tarefa.cancel(true);
        btnPesquisar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblStatus.setForeground(UiFat.CINZA);
        lblStatus.setText("Pesquisando na tabela oficial de NCM... (na primeira vez a tabela é baixada, pode levar alguns segundos)");
        tarefa = new SwingWorker<BuscaNcmService.Resultado, Void>() {
            @Override protected BuscaNcmService.Resultado doInBackground() throws Exception {
                return BuscaNcmService.pesquisar(q);
            }

            @Override protected void done() {
                if (isCancelled()) return;
                btnPesquisar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    BuscaNcmService.Resultado r = get();
                    mostrar(r.itens);
                    if (r.itens.isEmpty()) {
                        lblStatus.setForeground(UiFat.VERMELHO);
                        lblStatus.setText("Nada encontrado. Tente uma palavra mais genérica (ex.: em vez de \"parafuso sextavado inox\", só \"parafuso\").");
                    } else {
                        lblStatus.setForeground(UiFat.CINZA);
                        lblStatus.setText(r.itens.size() + " resultado(s) — " + r.origem + ". Duplo clique ou Enter para escolher.");
                    }
                } catch (Exception ex) {
                    mostrar(Collections.<BuscaNcmService.Ncm>emptyList());
                    Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
                    lblStatus.setForeground(UiFat.VERMELHO);
                    lblStatus.setText("Falha na pesquisa — verifique a conexão com a internet.");
                    UiFat.erro(DialogoBuscaNcm.this, "Buscar NCM", causa);
                }
            }
        };
        tarefa.execute();
    }

    private void mostrar(List<BuscaNcmService.Ncm> lista) {
        resultados = lista;
        modelo.setRowCount(0);
        for (BuscaNcmService.Ncm n : lista) modelo.addRow(new Object[]{n.codigoFormatado(), n.item, n.posicao});
        if (!lista.isEmpty()) tabela.setRowSelectionInterval(0, 0);
        mostrarDetalhe();
    }

    private void mostrarDetalhe() {
        int r = tabela.getSelectedRow();
        boolean ok = r >= 0 && r < resultados.size();
        btnUsar.setEnabled(ok);
        if (!ok) { lblDetalhe.setText(" "); return; }
        BuscaNcmService.Ncm n = resultados.get(r);
        lblDetalhe.setText("<html><b>" + n.codigoFormatado() + "</b> — " + PreviaNotaHtml.esc(n.caminho) + "</html>");
        tabela.scrollRectToVisible(tabela.getCellRect(r, 0, true));
    }

    private void usarSelecionado() {
        int r = tabela.getSelectedRow();
        if (r < 0 || r >= resultados.size()) return;
        escolhido = resultados.get(r).codigo;
        dispose();
    }

    @Override public void dispose() {
        if (tarefa != null && !tarefa.isDone()) tarefa.cancel(true);
        super.dispose();
    }

    /**
     * Abre a pesquisa ja preenchida com a descricao do produto.
     * @return NCM escolhido (8 numeros) ou null se o usuario cancelar.
     */
    static String escolher(Component pai, String descricaoProduto, String ncmAtual) {
        String atual = ncmAtual == null ? "" : ncmAtual.replaceAll("[^0-9]", "");
        Window janela = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        DialogoBuscaNcm d = new DialogoBuscaNcm(janela, descricaoProduto, atual);
        d.setVisible(true);
        return d.escolhido;
    }
}
