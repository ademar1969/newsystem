package visao;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.List;

/**
 * Painel com os pedidos finalizados (cliente e valor).
 * A qualquer momento permite imprimir: Cupom NFC-e, NF-e ou Pedido.
 * Duplo clique ou Enter no pedido abre a escolha do documento.
 */
public class PainelPedidosFinalizados extends JPanel {

    private final DefaultTableModel modelo;
    private final JTable grid;
    private final JComboBox<String> cbPeriodo;
    private final JTextField txtNumero;

    private static final String[] PERIODOS = {"Hoje", "Últimos 7 dias", "Últimos 30 dias"};
    private static final int[] DIAS = {1, 7, 30};

    public PainelPedidosFinalizados() {
        super(new BorderLayout(4, 4));
        setBorder(BorderFactory.createTitledBorder("Pedidos Finalizados"));

        // Filtro de período
        cbPeriodo = new JComboBox<>(PERIODOS);
        cbPeriodo.addActionListener(e -> atualizar());
        JButton btnAtualizar = new JButton("Atualizar");
        btnAtualizar.addActionListener(e -> atualizar());
        // 1.31.4: bonificado / consignado consumido pelo cliente vira venda efetiva (sem mexer no estoque)
        JButton btnFaturar = botao("Faturar Bonif.", "Faturar item bonificado / consignado / brinde / troca que o cliente consumiu "
                + "(gera um pedido de venda; o estoque não muda)");
        btnFaturar.setBackground(new Color(110, 50, 150));
        btnFaturar.setForeground(Color.WHITE);
        btnFaturar.addActionListener(e -> faturarSemValor());
        // 1.36.0: busca pelo número do pedido (de qualquer data), ao lado do Faturar Bonif.
        txtNumero = new JTextField(5);
        txtNumero.setToolTipText("Número do pedido: digite e tecle Enter (ou clique em Buscar)");
        txtNumero.addActionListener(e -> buscarPorNumero());
        JButton btnBuscar = botao("Buscar", "Mostra na lista o pedido com este número (de qualquer data)");
        btnBuscar.addActionListener(e -> buscarPorNumero());
        // linha 1: período + Atualizar; linha 2: Nº do pedido + Buscar, ao lado do Faturar Bonif.
        JPanel linha1 = new JPanel(new BorderLayout(4, 0));
        linha1.add(cbPeriodo, BorderLayout.CENTER);
        linha1.add(btnAtualizar, BorderLayout.EAST);
        JPanel linha2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        linha2.add(new JLabel("Pedido Nº"));
        linha2.add(txtNumero);
        linha2.add(btnBuscar);
        linha2.add(btnFaturar);
        JPanel topo = new JPanel(new GridLayout(2, 1, 0, 3));
        topo.add(linha1);
        topo.add(linha2);
        add(topo, BorderLayout.NORTH);

        // Grade
        modelo = new DefaultTableModel(new String[]{"Pedido", "Hora", "Cliente", "Valor R$", "Documento"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        grid = new JTable(modelo);
        grid.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        grid.setRowHeight(22);
        grid.getColumnModel().getColumn(0).setPreferredWidth(50);
        grid.getColumnModel().getColumn(1).setPreferredWidth(78);
        grid.getColumnModel().getColumn(2).setPreferredWidth(130);
        grid.getColumnModel().getColumn(3).setPreferredWidth(70);
        grid.getColumnModel().getColumn(4).setPreferredWidth(78);
        DefaultTableCellRenderer direita = new DefaultTableCellRenderer();
        direita.setHorizontalAlignment(SwingConstants.RIGHT);
        // Pedido cancelado: linha em vermelho
        DefaultTableCellRenderer cores = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, foco, row, col);
                boolean cancelado = String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(row), 2)).startsWith("[CANCELADO]");
                if (!sel) {
                    c.setForeground(cancelado ? new Color(180, 30, 30) : Color.BLACK);
                    c.setBackground(cancelado ? new Color(253, 235, 235) : Color.WHITE);
                }
                setHorizontalAlignment(col == 3 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                // Documento vinculado: azul sublinhado (clique abre o DANFE / cupom)
                if (col == 4 && v != null && !String.valueOf(v).isEmpty()) {
                    setText("<html><u>" + v + "</u></html>");
                    if (!sel) c.setForeground(String.valueOf(v).startsWith("NF-e") ? new Color(24, 76, 160) : new Color(20, 120, 80));
                }
                return c;
            }
        };
        for (int i = 0; i < 5; i++) grid.getColumnModel().getColumn(i).setCellRenderer(cores);

        grid.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int col = grid.columnAtPoint(e.getPoint());
                int row = grid.rowAtPoint(e.getPoint());
                // clique no documento vinculado: abre direto o DANFE (NF-e) ou o cupom (NFC-e)
                if (e.getClickCount() == 1 && col == 4 && row >= 0) {
                    Object v = grid.getValueAt(row, 4);
                    if (v != null && !String.valueOf(v).isEmpty()) {
                        abrirDocumentoDaLinha(row);
                        return;
                    }
                }
                if (e.getClickCount() == 2) perguntarDocumento();
            }
            @Override public void mouseMoved(MouseEvent e) { }
        });
        grid.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                int col = grid.columnAtPoint(e.getPoint());
                int row = grid.rowAtPoint(e.getPoint());
                boolean link = col == 4 && row >= 0 && grid.getValueAt(row, 4) != null
                        && !String.valueOf(grid.getValueAt(row, 4)).isEmpty();
                grid.setCursor(link ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }
        });
        grid.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ESCOLHER_DOC");
        grid.getActionMap().put("ESCOLHER_DOC", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { perguntarDocumento(); }
        });
        add(new JScrollPane(grid), BorderLayout.CENTER);

        // Botões NFC-e / NF-e / Pedido / Crediário retirados (v1.1.2, a pedido do usuário).
        // A emissão continua pelo duplo clique / Enter no pedido (pergunta o documento).
        grid.setToolTipText("Duplo clique ou Enter: emitir / imprimir o documento do pedido");

        atualizar();
    }

    private static JButton botao(String texto, String dica) {
        JButton b = new JButton(texto);
        b.setToolTipText(dica);
        b.setMargin(new Insets(3, 4, 3, 4));
        b.setFont(b.getFont().deriveFont(Font.PLAIN, 12f));
        b.setFocusable(false);
        return b;
    }

    /** Recarrega a lista do banco (chamar após finalizar uma venda). */
    public void atualizar() {
        int dias = DIAS[Math.max(0, cbPeriodo.getSelectedIndex())];
        SimpleDateFormat fmt = new SimpleDateFormat(dias == 1 ? "HH:mm" : "dd/MM HH:mm");

        new SwingWorker<List<Object[]>, Void>() {
            private java.util.Map<Long, DocumentoFiscalPedido> docs = new java.util.HashMap<>();

            @Override protected List<Object[]> doInBackground() {
                List<Object[]> vendas = VendaFinalizadaDAO.listarVendas(dias);
                // cupom / nota de cada pedido (para a coluna Documento)
                java.util.List<Long> ids = new java.util.ArrayList<>();
                for (Object[] v : vendas) ids.add((Long) v[0]);
                docs = DocumentoFiscalPedido.localizarVarios(ids);
                return vendas;
            }

            @Override protected void done() {
                try {
                    preencher(get(), docs, fmt);
                } catch (Exception e) {
                    System.err.println("[Pedidos Finalizados] Erro ao carregar: " + e.getMessage());
                }
            }
        }.execute();
    }

    /** Mostra as vendas na grade (lista do período ou o pedido buscado pelo número). */
    private void preencher(List<Object[]> vendas, java.util.Map<Long, DocumentoFiscalPedido> docs, SimpleDateFormat fmt) {
        documentos = docs;
        modelo.setRowCount(0);
        for (Object[] v : vendas) {
            java.util.Date data = (java.util.Date) v[1];
            double valor = (Double) v[3];
            boolean cancelado = v.length > 5 && "CANCELADO".equals(v[5]);
            DocumentoFiscalPedido doc = docs.get((Long) v[0]);
            modelo.addRow(new Object[]{
                    v[0],
                    data != null ? fmt.format(data) : "",
                    (cancelado ? "[CANCELADO] " : "") + (v[2] == null ? "" : v[2]),
                    String.format("%,.2f", valor),
                    doc == null ? "" : doc.curto()
            });
        }
        // resumo "N pedidos / R$" retirado da tela (a pedido do usuário)
    }

    /**
     * 1.36.0: busca o pedido pelo número digitado e mostra só ele na grade, já selecionado
     * (duplo clique / Enter / Faturar Bonif. funcionam como na lista). "Atualizar" volta à lista do período.
     */
    private void buscarPorNumero() {
        String txt = txtNumero.getText().replaceAll("[^0-9]", "");
        if (txt.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Digite o número do pedido.", "Buscar pedido", JOptionPane.INFORMATION_MESSAGE);
            txtNumero.requestFocusInWindow();
            return;
        }
        long numero;
        try {
            numero = Long.parseLong(txt);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Número de pedido inválido.", "Buscar pedido", JOptionPane.WARNING_MESSAGE);
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            Object[] venda = VendaFinalizadaDAO.buscarVenda(numero);
            if (venda == null) {
                JOptionPane.showMessageDialog(this, "Pedido " + numero + " não encontrado.", "Buscar pedido",
                        JOptionPane.WARNING_MESSAGE);
                txtNumero.selectAll();
                txtNumero.requestFocusInWindow();
                return;
            }
            java.util.List<Long> ids = new java.util.ArrayList<>();
            ids.add(numero);
            preencher(java.util.Collections.singletonList(venda), DocumentoFiscalPedido.localizarVarios(ids),
                    new SimpleDateFormat("dd/MM HH:mm"));
            grid.setRowSelectionInterval(0, 0);
            grid.requestFocusInWindow();
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private Long idSelecionado() {
        int row = grid.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "Selecione um pedido na lista.", "Pedidos Finalizados", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return Long.valueOf(modelo.getValueAt(grid.convertRowIndexToModel(row), 0).toString());
    }

    /** Cupom / nota de cada pedido da lista (carregado junto com a lista). */
    private java.util.Map<Long, DocumentoFiscalPedido> documentos = new java.util.HashMap<>();

    private void abrirDocumentoDaLinha(int viewRow) {
        long id = Long.parseLong(modelo.getValueAt(grid.convertRowIndexToModel(viewRow), 0).toString());
        DocumentoFiscalPedido d = documentos.get(id);
        if (d == null) d = DocumentoFiscalPedido.localizar(id);
        if (d != null) EscolhaDocumentoVenda.abrirDocumento(SwingUtilities.getWindowAncestor(this), id, d);
    }

    /** 1.31.4: faturar bonificado / consignado do pedido selecionado (ou de outro número). */
    private void faturarSemValor() {
        int row = grid.getSelectedRow();
        Long sel = row < 0 ? null : Long.valueOf(modelo.getValueAt(grid.convertRowIndexToModel(row), 0).toString());
        FaturarItensSemValor.abrir(this, sel);
        atualizar();
    }

    private void perguntarDocumento() {
        Long id = idSelecionado();
        if (id != null) EscolhaDocumentoVenda.perguntarEEmitir(SwingUtilities.getWindowAncestor(this), id);
    }

    private void emitirSelecionado(String opcao) {
        Long id = idSelecionado();
        if (id != null) EscolhaDocumentoVenda.emitir(SwingUtilities.getWindowAncestor(this), id, opcao);
    }
}
