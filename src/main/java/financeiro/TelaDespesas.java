package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * FI04 - Despesas e compras de uso e consumo: le o PDF do cupom NFC-e / DANFE ou o XML (inclusive notas
 * emitidas para CPF ou outro CNPJ), cadastra o fornecedor, lanca os produtos como uso e consumo e
 * registra no caixa como pago ou no contas a pagar.
 */
public class TelaDespesas extends JPanel {

    private final DespesaDAO dao = new DespesaDAO();
    private final JTextField txtDe = new JTextField(8);
    private final JTextField txtAte = new JTextField(8);
    private final JTextField txtBusca = new JTextField(16);
    private final JCheckBox chkCanceladas = new JCheckBox("Mostrar canceladas");
    private final DefaultTableModel modelo = Ui.modelo("", "Nº", "Emissão", "Documento", "Fornecedor", "CPF / CNPJ", "Itens", "Valor (R$)",
            "Pagamento", "Categoria", "Origem", "Lançado por");
    private final JTable tabela = Ui.tabela(modelo, new int[]{26, 50, 120, 130, 270, 130, 45, 95, 130, 170, 90, 150}, 1, 6, 7);
    private final List<DocumentoCompra> lista = new ArrayList<>();
    private final JLabel lblTotais = new JLabel(" ");
    private final JButton btnCancelar = Ui.botaoPerigo("Cancelar lançamento", Icones.Tipo.CANCELAR);

    public TelaDespesas() {
        super(new BorderLayout(0, 0));
        txtAte.setText(Fmt.data(new Date()));
        txtDe.setText(Fmt.data(DialogoTitulo.mais(new Date(), -60)));
        JPanel sel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        sel.setOpaque(false);
        sel.add(Ui.rotulo("Emissão de"));
        sel.add(txtDe);
        sel.add(Ui.rotulo("até"));
        sel.add(txtAte);
        sel.add(AtalhosPeriodo.botoes(txtDe, txtAte, this::consultar));
        sel.add(Box.createHorizontalStrut(6));
        sel.add(Ui.rotulo("Pesquisar"));
        txtBusca.putClientProperty("JTextField.placeholderText", "fornecedor, CNPJ, nº ou chave");
        txtBusca.putClientProperty("JTextField.showClearButton", true);
        sel.add(txtBusca);
        chkCanceladas.setOpaque(false);
        sel.add(chkCanceladas);
        JButton btnExec = Ui.botao("Executar  F8", Icones.Tipo.EXECUTAR);
        btnExec.addActionListener(e -> consultar());
        txtBusca.addActionListener(e -> consultar());
        chkCanceladas.addActionListener(e -> consultar());
        sel.add(btnExec);
        JPanel criterios = Ui.grupo("Critérios de seleção", sel);
        criterios.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(6, 8, 4, 8), criterios.getBorder()));

        JButton btnPdf = Ui.icone(Ui.botaoPrincipal("Ler documento (PDF ou XML)"), Icones.Tipo.PDF);
        btnPdf.setFocusable(false);
        btnPdf.setToolTipText("<html>Lê qualquer documento com valor e preenche o lançamento:<br>cupom fiscal (NFC-e), DANFE da NF-e, boleto, conta de luz/água/telefone,"
                + "<br>fatura, recibo, NFS-e (PDF) ou o XML da NF-e, NFC-e, CT-e e NFS-e.</html>");
        btnPdf.addActionListener(e -> lerArquivo("todos"));
        btnCancelar.setFocusable(false);
        btnCancelar.addActionListener(e -> cancelar());
        JToolBar barra = Ui.barraAplicacao();
        barra.add(btnPdf);
        barra.add(Ui.botaoBarra("Bens de consumo (BC01)", Icones.Tipo.PASTA, () -> abrirTela("BC01")));
        barra.add(Ui.botaoBarra("Digitar (sem arquivo)", Icones.Tipo.NOVO, this::digitar));
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Ver itens", Icones.Tipo.INFO, this::ver));
        barra.add(Ui.botaoBarra("Contas a pagar (FI01)", Icones.Tipo.TRANSACAO, () -> abrirTela("FI01")));
        barra.add(Ui.botaoBarra("Fornecedores (FN01)", Icones.Tipo.TRANSACAO, () -> abrirTela("FN01")));
        barra.addSeparator();
        barra.add(btnCancelar);
        barra.add(Box.createHorizontalGlue());
        barra.add(Ui.botaoBarra("Atualizar", Icones.Tipo.ATUALIZAR, this::consultar));

        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        tabela.getColumnModel().getColumn(0).setMaxWidth(30);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                int mc = t.convertColumnIndexToModel(col);
                int i = t.convertRowIndexToModel(row);
                DocumentoCompra d = i < lista.size() ? lista.get(i) : null;
                setIcon(null);
                setHorizontalAlignment(mc == 1 || mc == 6 || mc == 7 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (d != null) {
                    boolean canc = !"LANCADA".equals(d.status);
                    boolean aberto = d.emAberto.signum() > 0;
                    if (mc == 0) {
                        setText("");
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setIcon(Icones.semaforo(canc ? Ui.CINZA : aberto ? Ui.LARANJA : Ui.VERDE));
                    }
                    if (!s) setForeground(canc ? Ui.CINZA : mc == 8 ? (aberto ? Ui.LARANJA : Ui.VERDE) : TemaPadrao.TEXTO);
                }
                return this;
            }
        });
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) ver(); }
        });
        tabela.getSelectionModel().addListSelectionListener(e -> habilitar());
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, TemaPadrao.BORDA));
        // arrastar o arquivo (PDF / XML) para a lista
        new DropTarget(tabela, DnDConstants.ACTION_COPY, new java.awt.dnd.DropTargetAdapter() {
            @Override public void drop(DropTargetDropEvent ev) { soltar(ev); }
        }, true);
        new DropTarget(sp, DnDConstants.ACTION_COPY, new java.awt.dnd.DropTargetAdapter() {
            @Override public void drop(DropTargetDropEvent ev) { soltar(ev); }
        }, true);

        JPanel norte = new JPanel(new BorderLayout());
        norte.add(criterios, BorderLayout.NORTH);
        norte.add(barra, BorderLayout.SOUTH);
        lblTotais.setBorder(new EmptyBorder(5, 10, 5, 10));
        add(norte, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(lblTotais, BorderLayout.SOUTH);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::consultar);
        habilitar();
        consultar();
    }

    private void abrirTela(String cod) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar(cod);
    }

    void consultar() {
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        if (de == null || ate == null) {
            Ui.aviso(this, "Datas inválidas (dd/mm/aaaa).");
            return;
        }
        String t = txtBusca.getText();
        boolean canc = chkCanceladas.isSelected();
        Ui.segundoPlano(this, () -> dao.listar(de, ate, t, canc), this::mostrar, "Despesas");
    }

    void mostrar(List<DocumentoCompra> l) {
        lista.clear();
        lista.addAll(l);
        modelo.setRowCount(0);
        BigDecimal total = BigDecimal.ZERO, aberto = BigDecimal.ZERO;
        for (DocumentoCompra d : l) {
            boolean canc = !"LANCADA".equals(d.status);
            String pag = canc ? "CANCELADA" : d.emAberto.signum() > 0 ? "a pagar " + Fmt.moeda(d.emAberto) : "pago" + (d.formaPagamento.isEmpty() ? "" : " - " + d.formaPagamento);
            modelo.addRow(new Object[]{"", d.id, Fmt.dataHora(d.emissao), d.documentoTexto(), d.emitente.nome, Fmt.documento(d.emitente.cpfCnpj), d.qtdItens,
                    Fmt.moeda(d.valorTotal), pag, d.categoria, d.origem + (d.arquivo.isEmpty() ? "" : ""), d.usuario + " " + Fmt.data(d.criadoEm)});
            if (canc) continue;
            total = total.add(d.valorTotal);
            aberto = aberto.add(d.emAberto);
        }
        lblTotais.setText("<html><b>" + l.size() + "</b> lançamento(s) &nbsp;|&nbsp; total <b>" + Fmt.reais(total) + "</b> &nbsp;|&nbsp; <font color='#107E3E'>pago "
                + Fmt.reais(total.subtract(aberto)) + "</font> &nbsp;|&nbsp; <font color='#E9730C'>a pagar " + Fmt.reais(aberto)
                + "</font> &nbsp; <font color='#2E4F7A'>(dica: arraste o PDF ou XML para a lista)</font></html>");
        habilitar();
    }

    private DocumentoCompra selecionado() {
        int i = Ui.linha(tabela);
        return i < 0 || i >= lista.size() ? null : lista.get(i);
    }

    private void habilitar() {
        DocumentoCompra d = selecionado();
        btnCancelar.setEnabled(d != null && "LANCADA".equals(d.status) && Sessao.admin());
    }

    // =====================================================================
    private void lerArquivo(String tipo) {
        Preferences pref = Preferences.userNodeForPackage(TelaDespesas.class);
        JFileChooser fc = new JFileChooser(pref.get("pasta", System.getProperty("user.home")));
        fc.setDialogTitle("Documento: cupom, DANFE, boleto, conta, recibo (PDF) ou XML (NF-e, NFC-e, CT-e, NFS-e)");
        fc.setFileFilter(new FileNameExtensionFilter("PDF ou XML (*.pdf, *.xml)", "pdf", "xml"));
        fc.setMultiSelectionEnabled(true);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            pref.put("pasta", fc.getCurrentDirectory().getAbsolutePath());
        } catch (Exception ignorado) { }
        processar(fc.getSelectedFiles());
    }

    private void soltar(DropTargetDropEvent ev) {
        try {
            ev.acceptDrop(DnDConstants.ACTION_COPY);
            @SuppressWarnings("unchecked") List<File> fs = (List<File>) ev.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
            ev.dropComplete(true);
            SwingUtilities.invokeLater(() -> processar(fs.toArray(new File[0])));
        } catch (Exception e) {
            ev.dropComplete(false);
        }
    }

    /** Le os arquivos um a um e abre a conferencia de cada. */
    private void processar(File[] arquivos) {
        List<File> l = new ArrayList<>();
        for (File f : arquivos) {
            String n = f.getName().toLowerCase();
            if (n.endsWith(".pdf") || n.endsWith(".xml")) l.add(f);
        }
        if (l.isEmpty()) {
            Ui.avisoStatus(this, "Use arquivos PDF ou XML.");
            return;
        }
        proximo(l, 0, 0);
    }

    private void proximo(List<File> l, int i, int lancadas) {
        if (i >= l.size()) {
            if (lancadas > 0) consultar();
            return;
        }
        File f = l.get(i);
        Ui.segundoPlano(this, () -> f.getName().toLowerCase().endsWith(".xml") ? LeitorDocumento.deXml(f) : LeitorDocumento.dePdf(f), d -> {
            boolean ok = DialogoDespesa.abrir(this, d);
            proximo(l, i + 1, lancadas + (ok ? 1 : 0));
        }, e -> {
            Ui.erro(this, "Não foi possível ler " + f.getName() + ":\n" + (e.getMessage() == null ? e.toString() : e.getMessage())
                    + (f.getName().toLowerCase().endsWith(".xml") ? "\n\n(o arquivo precisa ser o XML da NF-e / NFC-e)" : ""));
            proximo(l, i + 1, lancadas);
        });
    }

    private void digitar() {
        if (DialogoDespesa.abrir(this, new DocumentoCompra())) consultar();
    }

    private void ver() {
        DocumentoCompra sel = selecionado();
        if (sel == null) return;
        Ui.segundoPlano(this, () -> dao.buscar(sel.id), d -> {
            DefaultTableModel m = Ui.modelo("Cód. fornec.", "Descrição", "Un", "Qtd", "Vl. unit.", "Vl. total", "Bem de consumo", "Saldo");
            for (DocumentoCompra.Item it : d.itens) m.addRow(new Object[]{it.codigo, it.descricao, it.unidade, Fmt.qtd(it.quantidade), Fmt.moeda(it.valorUnitario),
                    Fmt.moeda(it.valorTotal), it.bemTexto, "ESTOQUE".equals(it.vinculo) ? "somou" : ""});
            JTable t = Ui.tabela(m, new int[]{90, 260, 40, 60, 75, 80, 240, 60}, 3, 4, 5);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(920, 260));
            JPanel p = new JPanel(new BorderLayout(0, 6));
            p.add(new JLabel("<html><b>" + DialogoBaixa.esc(d.documentoTexto()) + " - " + DialogoBaixa.esc(d.emitente.nome) + "</b> &nbsp; "
                    + Fmt.documento(d.emitente.cpfCnpj) + " &nbsp; emissão " + Fmt.dataHora(d.emissao) + " &nbsp; <b>" + Fmt.reais(d.valorTotal) + "</b>"
                    + (d.chave.isEmpty() ? "" : "<br><font face='monospaced'>" + d.chave + "</font>")
                    + (d.destinatarioDoc.isEmpty() ? "" : "<br>emitida para " + Fmt.documento(d.destinatarioDoc) + " " + DialogoBaixa.esc(d.destinatarioNome))
                    + (d.arquivo.isEmpty() ? "" : "<br><font color='#2E4F7A'>arquivo: " + DialogoBaixa.esc(d.arquivo) + "</font>")
                    + ("LANCADA".equals(d.status) ? "" : "<br><font color='#BB0000'>CANCELADA</font>") + "</html>"), BorderLayout.NORTH);
            p.add(sp, BorderLayout.CENTER);
            JOptionPane.showMessageDialog(this, p, "Despesa " + d.id, JOptionPane.PLAIN_MESSAGE);
        }, "Despesa");
    }

    private void cancelar() {
        DocumentoCompra d = selecionado();
        if (d == null || !Sessao.admin()) return;
        String motivo = JOptionPane.showInputDialog(this, "Cancelar a despesa " + d.id + " - " + d.emitente.nome + " - " + Fmt.reais(d.valorTotal) + "?\n\n"
                + "• o que entrou no estoque sai;\n• o pagamento é estornado e a conta cancelada (FI01).\n(Os produtos cadastrados continuam no cadastro.)\n\nMotivo:",
                "Cancelar lançamento", JOptionPane.WARNING_MESSAGE);
        if (motivo == null) return;
        if (motivo.trim().length() < 5) {
            Ui.aviso(this, "Informe o motivo (mínimo 5 letras).");
            return;
        }
        Ui.segundoPlano(this, () -> { dao.cancelar(d.id, motivo.trim(), Sessao.login()); return d.id; }, id -> {
            Ui.sucesso(this, "Despesa " + id + " cancelada.");
            consultar();
        }, "Não foi possível cancelar");
    }
}
