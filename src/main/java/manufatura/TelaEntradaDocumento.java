package manufatura;

import manufatura.EntradaDocumentoRepository.Lancamento;
import manufatura.ManufaturaRepository.Insumo;
import manufatura.compra.DocumentoCompra;
import manufatura.compra.LeitorDocumento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.34.0 - Entrada de insumos por documento de compra (como no VendasNFe): abre o XML da NF-e / NFC-e (cupom) ou o
 * PDF do DANFE / cupom, ou a chave de acesso digitada com os itens digitados. Para cada item escolhe o insumo e o
 * fator (o sistema lembra para a próxima compra do mesmo fornecedor), confere e grava: tudo vira ENTRADA no estoque.
 */
public class TelaEntradaDocumento extends JDialog {

    private static final Locale BR = new Locale("pt", "BR");
    private final EntradaDocumentoRepository repo = new EntradaDocumentoRepository();
    private final String usuario;
    private final List<Insumo> insumos;
    private DocumentoCompra doc;
    private List<Lancamento> lancs = new ArrayList<>();
    private final JLabel lblDoc = new JLabel("<html><i>Abra o XML ou o PDF da nota / cupom, ou digite a chave de acesso.</i></html>");
    private final Modelo modelo = new Modelo();
    private final JTable tabela = new JTable(modelo);
    private boolean gravou;

    public static boolean abrir(Component pai, String usuario) {
        try {
            TelaEntradaDocumento t = new TelaEntradaDocumento(SwingUtilities.getWindowAncestor(pai), usuario,
                    new ManufaturaRepository().insumos(null, true));
            t.setVisible(true);
            return t.gravou;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(pai, ex.getMessage(), "Entrada por documento", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private TelaEntradaDocumento(Window pai, String usuario, List<Insumo> insumos) {
        super(pai, "Entrada de insumos por cupom / nota (XML, PDF ou chave)", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario;
        this.insumos = insumos;
        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        topo.add(botao("Abrir XML ou PDF (nota ou cupom)...", this::abrirArquivo));
        topo.add(botao("Digitar chave de acesso...", this::digitarChave));
        topo.add(botao("Incluir item digitado", this::incluirItem));
        topo.add(botao("Documentos já lançados", this::historico));
        lblDoc.setBorder(new EmptyBorder(6, 10, 6, 10));
        JPanel norte = new JPanel(new BorderLayout());
        norte.add(topo, BorderLayout.NORTH);
        norte.add(lblDoc, BorderLayout.CENTER);

        tabela.setRowHeight(24);
        JComboBox<Object> cb = new JComboBox<>();
        cb.addItem("(escolha o insumo)");
        for (Insumo i : insumos) cb.addItem(i);
        tabela.getColumnModel().getColumn(5).setCellEditor(new DefaultCellEditor(cb));
        int[] larg = {50, 300, 50, 80, 90, 280, 60, 100, 100};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        sul.add(new JLabel("<html><i>Fator: quanto do insumo vem em 1 unidade do item (saco 25 KG = 25; pacote 1 KG em G = 1000).</i></html>"));
        sul.add(botao("Gravar entrada", this::gravar));
        sul.add(botao("Fechar", this::dispose));

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(norte, BorderLayout.NORTH);
        getContentPane().add(new JScrollPane(tabela), BorderLayout.CENTER);
        getContentPane().add(sul, BorderLayout.SOUTH);
        setSize(1200, 560);
        setLocationRelativeTo(pai);
        TeclaEsc.instalar(this, () -> {
            if (gravou || lancs.isEmpty()) return 0;
            int n = 0;
            for (Lancamento x : lancs) if (x.lancar || x.insumoId > 0) n++;
            return Math.max(1, n);
        }, this::dispose);
    }

    private void abrirArquivo() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("XML ou PDF da nota / cupom", "xml", "pdf"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            carregar(f.getName().toLowerCase().endsWith(".pdf") ? LeitorDocumento.dePdf(f) : LeitorDocumento.deXml(f));
        } catch (Exception ex) {
            erro("Não consegui ler o arquivo: " + ex.getMessage());
        }
    }

    private void digitarChave() {
        String s = JOptionPane.showInputDialog(this, "Chave de acesso (44 números, embaixo do QR Code do cupom ou no DANFE):");
        if (s == null) return;
        String ch = s.replaceAll("\\D", "");
        if (!DocumentoCompra.chaveValida(ch)) {
            erro("Chave inválida (precisa ter 44 números e o dígito verificador certo).");
            return;
        }
        DocumentoCompra d = new DocumentoCompra();
        d.origem = DocumentoCompra.MANUAL;
        d.aplicarChave(ch);
        String nome = JOptionPane.showInputDialog(this, "Nome do fornecedor (CNPJ " + d.emitente.cpfCnpj + "):");
        d.emitente.nome = nome == null ? "" : nome.trim().toUpperCase();
        d.avisos.add("Chave digitada: inclua os itens com \"Incluir item digitado\".");
        carregar(d);
    }

    private void incluirItem() {
        if (doc == null) {
            doc = new DocumentoCompra();
            doc.origem = DocumentoCompra.MANUAL;
        }
        JTextField desc = new JTextField(30), un = new JTextField("KG", 5), qtd = new JTextField(8), tot = new JTextField(10);
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 4));
        p.add(new JLabel("Descrição")); p.add(desc);
        p.add(new JLabel("Unidade")); p.add(un);
        p.add(new JLabel("Quantidade")); p.add(qtd);
        p.add(new JLabel("Valor total do item (R$)")); p.add(tot);
        if (TeclaEsc.confirmar(this, p, "Item digitado", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            DocumentoCompra.Item it = new DocumentoCompra.Item();
            it.descricao = desc.getText().trim().toUpperCase();
            it.unidade = un.getText().trim().toUpperCase();
            it.quantidade = dec(qtd.getText());
            it.valorTotal = dec(tot.getText());
            it.valorUnitario = it.quantidade.signum() > 0 ? it.valorTotal.divide(it.quantidade, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            doc.itens.add(it);
            Lancamento x = new Lancamento();
            x.item = it;
            lancs.add(x);
            mostrarCabecalho();
            modelo.fireTableDataChanged();
        } catch (Exception ex) {
            erro(ex.getMessage());
        }
    }

    private void carregar(DocumentoCompra d) {
        try {
            String ja = repo.jaLancado(d.chave);
            if (ja != null && TeclaEsc.confirmar(this, "Este documento já entrou na Manufatura " + ja
                    + ".\nAbrir mesmo assim? (não será possível gravar de novo)", "Documento repetido", JOptionPane.YES_NO_OPTION)
                    != JOptionPane.YES_OPTION) return;
            doc = d;
            lancs = repo.sugerir(d);
            mostrarCabecalho();
            modelo.fireTableDataChanged();
        } catch (Exception ex) {
            erro(ex.getMessage());
        }
    }

    private void mostrarCabecalho() {
        StringBuilder sb = new StringBuilder("<html><b style='font-size:13px'>").append(esc(doc.documentoTexto())).append("</b> · ")
                .append(esc(doc.emitente.nome)).append(" · CNPJ ").append(esc(doc.emitente.cpfCnpj));
        if (doc.emissao != null) sb.append(" · emissão ").append(new SimpleDateFormat("dd/MM/yyyy").format(doc.emissao));
        sb.append(" · total R$ ").append(n(doc.valorTotal == null ? 0 : doc.valorTotal.doubleValue(), "#,##0.00"))
                .append(" · ").append(doc.itens.size()).append(" item(ns)");
        if (!doc.chave.isEmpty()) sb.append("<br>Chave: ").append(doc.chave);
        for (String a : doc.avisos) sb.append("<br><span style='color:#B7791F'>⚠ ").append(esc(a)).append("</span>");
        lblDoc.setText(sb.append("</html>").toString());
    }

    private void gravar() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        if (doc == null || lancs.isEmpty()) {
            erro("Abra um documento ou inclua itens.");
            return;
        }
        int marcados = 0;
        for (Lancamento x : lancs) if (x.lancar) marcados++;
        if (TeclaEsc.confirmar(this, "Dar entrada de " + marcados + " item(ns) no estoque de insumos?\n"
                + "O custo médio e o último preço são atualizados.", "Gravar entrada", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            int n = repo.gravar(doc, lancs, usuario);
            gravou = true;
            JOptionPane.showMessageDialog(this, n + " item(ns) entraram no estoque de insumos.");
            dispose();
        } catch (Exception ex) {
            erro(ex.getMessage());
        }
    }

    private void historico() {
        try {
            String[] col = {"Lançado em", "Documento", "Fornecedor", "Valor (R$)", "Itens", "Origem", "Usuário", "Chave"};
            List<Object[]> l = repo.historico();
            Object[][] dados = new Object[l.size()][];
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm");
            for (int i = 0; i < l.size(); i++) {
                Object[] o = l.get(i);
                dados[i] = new Object[]{f.format((java.util.Date) o[0]), o[1], o[2], n((Double) o[3], "#,##0.00"), o[4], o[5], o[6], o[7]};
            }
            JTable t = new JTable(dados, col);
            t.setEnabled(false);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(1000, 360));
            JOptionPane.showMessageDialog(this, sp, "Documentos lançados na Manufatura", JOptionPane.PLAIN_MESSAGE);
        } catch (Exception ex) {
            erro(ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ tabela
    private class Modelo extends AbstractTableModel {
        private final String[] col = {"Entrar", "Item do documento", "Un", "Qtd.", "Valor (R$)", "Insumo da Manufatura", "Fator",
                "Qtd. no insumo", "Custo un. (R$)"};

        @Override public int getRowCount() { return lancs.size(); }

        @Override public int getColumnCount() { return col.length; }

        @Override public String getColumnName(int c) { return col[c]; }

        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }

        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 5 || c == 6; }

        @Override public Object getValueAt(int r, int c) {
            Lancamento x = lancs.get(r);
            switch (c) {
                case 0: return x.lancar;
                case 1: return x.item.descricao + (x.item.codigo.isEmpty() ? "" : "  [" + x.item.codigo + "]");
                case 2: return x.item.unidade;
                case 3: return n(x.item.quantidade.doubleValue(), "#,##0.###");
                case 4: return n(x.item.valorTotal.doubleValue(), "#,##0.00");
                case 5:
                    for (Insumo i : insumos) if (i.id == x.insumoId) return i;
                    return "(escolha o insumo)";
                case 6: return n(x.fator, "#,##0.####");
                case 7:
                    String un = "";
                    for (Insumo i : insumos) if (i.id == x.insumoId) un = " " + i.unidade;
                    return n(x.quantidadeInsumo(), "#,##0.###") + un;
                default: return n(x.custoInsumo(), "#,##0.0000");
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            Lancamento x = lancs.get(r);
            if (c == 0) x.lancar = Boolean.TRUE.equals(v);
            else if (c == 5) {
                x.insumoId = v instanceof Insumo ? ((Insumo) v).id : 0;
                if (x.insumoId > 0) x.lancar = true;
            } else if (c == 6) {
                try { x.fator = dec(String.valueOf(v)).doubleValue(); } catch (Exception ignore) { }
            }
            fireTableRowsUpdated(r, r);
        }
    }

    // ------------------------------------------------------------------ auxiliares
    private static JButton botao(String t, Runnable r) {
        JButton b = new JButton(t);
        b.addActionListener(e -> r.run());
        return b;
    }

    private static BigDecimal dec(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return BigDecimal.ZERO;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        return new BigDecimal(t);
    }

    private static String n(double v, String p) { return new DecimalFormat(p, DecimalFormatSymbols.getInstance(BR)).format(v); }

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;"); }

    private void erro(String m) { JOptionPane.showMessageDialog(this, m, "Entrada por documento", JOptionPane.WARNING_MESSAGE); }
}
