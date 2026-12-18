package nfse;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
 * Consulta de notas fiscais: NF-e (modelo 55), NFC-e (modelo 65) e NFS-e (nota de servico - padrao nacional).
 * NF-e / NFC-e vem da nfce_notas; NFS-e da tabela nfse.
 */
public class TelaNotasFiscais extends JDialog {

    /** Linha da grade. */
    private static class Linha {
        String tipo;          // "NF-e", "NFC-e", "NFS-e"
        int id;               // nfce_notas.ID_NOTA ou nfse.id
        long numero;
        String serie = "";
        Date data;
        long pedido;
        String cliente = "";
        BigDecimal valor = BigDecimal.ZERO;
        String status = "";
        String situacao = "";
        String chave = "";
        String pdf = "";
        String ambiente = "";
        boolean nfse() { return "NFS-e".equals(tipo); }
    }

    private final JTextField txtDe = new JTextField(8);
    private final JTextField txtAte = new JTextField(8);
    private final JComboBox<String> cbDoc = new JComboBox<>(new String[]{"Todos", "NF-e (55)", "NFC-e (65)", "NFS-e (serviço)"});
    private final JComboBox<String> cbStatus = new JComboBox<>(new String[]{"TODAS", "AUTORIZADA", "REJEITADA", "PENDENTE", "CANCELADA"});
    private final JTextField txtBusca = new JTextField(14);
    private final DefaultTableModel modelo = new DefaultTableModel(new Object[]{"Documento", "Número", "Série", "Emissão", "Pedido",
            "Cliente / tomador", "Valor (R$)", "Status", "Situação", "Chave de acesso"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final List<Linha> todas = new ArrayList<>();
    private final List<Linha> lista = new ArrayList<>();
    private final JLabel lblTotais = new JLabel(" ");
    private final JButton btnPdf = new JButton("DANFE / DANFSe (PDF)");
    private final JButton btnConsultar = new JButton("Consultar NFS-e");
    private final JButton btnRetorno = new JButton("Ver retorno");
    private final JButton btnXml = new JButton("XML NFS-e");
    private final JButton btnCancelar = new JButton("Cancelar NFS-e");

    public static void abrir(Component pai) {
        TelaNotasFiscais t = new TelaNotasFiscais(NfseTelas.janela(pai));
        t.setVisible(true);
    }

    private TelaNotasFiscais(Window dono) {
        super(dono, "Consulta de Notas Fiscais - NF-e (55) / NFC-e (65) / NFS-e", ModalityType.MODELESS);
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        Calendar c = Calendar.getInstance();
        txtAte.setText(f.format(c.getTime()));
        c.add(Calendar.DAY_OF_MONTH, -30);
        txtDe.setText(f.format(c.getTime()));

        JPanel sel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        sel.add(new JLabel("Emissão de"));
        sel.add(txtDe);
        sel.add(new JLabel("até"));
        sel.add(txtAte);
        sel.add(new JLabel("  Documento"));
        sel.add(cbDoc);
        sel.add(new JLabel("Status"));
        sel.add(cbStatus);
        sel.add(new JLabel("Pesquisar"));
        txtBusca.setToolTipText("número, pedido, cliente ou chave");
        sel.add(txtBusca);
        JButton btnExec = new JButton("Executar (F8)");
        btnExec.addActionListener(e -> consultar());
        sel.add(btnExec);
        cbDoc.addActionListener(e -> mostrar());
        cbStatus.addActionListener(e -> consultar());
        txtBusca.addActionListener(e -> mostrar());
        txtDe.addActionListener(e -> consultar());
        txtAte.addActionListener(e -> consultar());

        JToolBar barra = new JToolBar();
        barra.setFloatable(false);
        barra.add(btnPdf);
        barra.addSeparator();
        barra.add(btnConsultar);
        barra.add(btnRetorno);
        barra.add(btnXml);
        barra.addSeparator();
        btnCancelar.setForeground(new Color(187, 0, 0));
        barra.add(btnCancelar);
        barra.add(Box.createHorizontalGlue());
        JButton btnEmitir = new JButton("Emitir NFS-e de um pedido...");
        btnEmitir.addActionListener(e -> emitirDePedido());
        barra.add(btnEmitir);
        JButton btnCfg = new JButton("Configurar NFS-e");
        btnCfg.addActionListener(e -> NfseTelas.configurar(this));
        barra.add(btnCfg);
        btnPdf.addActionListener(e -> pdf());
        btnConsultar.addActionListener(e -> { Linha l = sel(); if (l != null) NfseTelas.consultar(this, l.id, this::consultar); });
        btnRetorno.addActionListener(e -> retorno());
        btnXml.addActionListener(e -> { Linha l = sel(); if (l != null) NfseTelas.xml(this, l.id); });
        btnCancelar.addActionListener(e -> {
            Linha l = sel();
            if (l == null) return;
            if (!"AUTORIZADA".equals(l.status)) { aviso("Só NFS-e AUTORIZADA pode ser cancelada."); return; }
            NfseTelas.cancelar(this, l.id, String.valueOf(l.numero), l.valor, this::consultar);
        });

        tabela.setAutoCreateRowSorter(true);
        tabela.setRowHeight(22);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        int[] larg = {70, 70, 50, 120, 70, 230, 90, 100, 300, 330};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean fo, int r, int col) {
                super.getTableCellRendererComponent(t, v, s, fo, r, col);
                String st = String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(r), 7));
                if (!s) setForeground("AUTORIZADA".equals(st) ? new Color(16, 126, 62) : "CANCELADA".equals(st) ? new Color(187, 0, 0)
                        : new Color(181, 90, 0));
                setHorizontalAlignment(col == 1 || col == 6 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                return this;
            }
        });
        tabela.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) habilitar(); });
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) retorno(); }
        });

        JPanel norte = new JPanel(new BorderLayout());
        norte.add(sel, BorderLayout.NORTH);
        norte.add(barra, BorderLayout.SOUTH);
        JPanel raiz = new JPanel(new BorderLayout());
        raiz.add(norte, BorderLayout.NORTH);
        raiz.add(new JScrollPane(tabela), BorderLayout.CENTER);
        lblTotais.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        raiz.add(lblTotais, BorderLayout.SOUTH);
        setContentPane(raiz);
        raiz.registerKeyboardAction(e -> consultar(), KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F8, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1180, 620);
        setLocationRelativeTo(dono);
        habilitar();
        consultar();
    }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Notas fiscais", JOptionPane.WARNING_MESSAGE); }

    private void consultar() {
        Date de, ate;
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            de = f.parse(txtDe.getText().trim());
            ate = f.parse(txtAte.getText().trim());
        } catch (Exception e) {
            aviso("Datas inválidas (dd/mm/aaaa).");
            return;
        }
        String st = cbStatus.getSelectedIndex() == 0 ? null : (String) cbStatus.getSelectedItem();
        NfseTelas.segundoPlano(this, "Consulta de notas", () -> {
            List<Linha> l = new ArrayList<>(notasSefaz(de, ate, st));
            for (Nfse n : new NfseRepository().listar(de, ate, null)) {
                if (st != null && !st.equals(n.status)) continue;
                Linha x = new Linha();
                x.tipo = "NFS-e";
                x.id = n.id;
                try { x.numero = n.numeroNfse.isEmpty() ? 0 : Long.parseLong(n.numeroNfse); } catch (Exception e) { x.numero = 0; }
                x.serie = n.serie;
                x.data = n.dataEmissao;
                x.pedido = n.idVenda;
                x.cliente = n.tomadorNome;
                x.valor = n.valor;
                x.status = n.status;
                x.ambiente = n.ambiente;
                x.chave = n.chave;
                String m = n.mensagem.replace('\n', ' ');
                x.situacao = "CANCELADA".equals(n.status) ? "Cancelada em " + NfseTelas.fmt(n.dataCancelamento) + " - " + n.motivoCancelamento
                        : (n.numeroNfse.isEmpty() ? "DPS " + n.numeroDps + " - " : "") + ConfigNfse.nomeMunicipio(n.municipio)
                        + ("2".equals(n.ambiente) ? " (HOMOLOGAÇÃO)" : "") + (m.isEmpty() ? "" : " - " + m);
                l.add(x);
            }
            l.sort((a, b) -> {
                Date da = a.data == null ? new Date(0) : a.data, db = b.data == null ? new Date(0) : b.data;
                return db.compareTo(da);
            });
            return l;
        }, r -> {
            todas.clear();
            todas.addAll(r);
            mostrar();
        });
    }

    /** NF-e / NFC-e da nfce_notas no periodo. */
    private static List<Linha> notasSefaz(Date de, Date ate, String status) {
        List<Linha> l = new ArrayList<>();
        String sql = "SELECT n.ID_NOTA, n.MODELO, n.NUMERO, n.SERIE, n.DATA_EMISSAO, n.ID_PEDIDO, n.CPF_CNPJ_DEST, n.STATUS, n.MOTIVO, "
                + "n.CHAVE, n.CAMINHO_PDF, n.VALOR_TOTAL FROM nfce_notas n WHERE n.DATA_EMISSAO >= ? AND n.DATA_EMISSAO < ? "
                + (status == null ? "" : "AND n.STATUS = ? ") + "ORDER BY n.DATA_EMISSAO DESC";
        try (Connection c = util.Conexao.getConexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            util.DataBanco.definir(ps, 1, new Timestamp(de.getTime()));
            util.DataBanco.definir(ps, 2, new Timestamp(ate.getTime() + 24L * 3600 * 1000));
            if (status != null) ps.setString(3, status);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Linha x = new Linha();
                    x.tipo = "55".equals(rs.getString("MODELO")) ? "NF-e" : "NFC-e";
                    x.id = rs.getInt("ID_NOTA");
                    x.numero = rs.getLong("NUMERO");
                    x.serie = String.valueOf(rs.getInt("SERIE"));
                    x.data = util.DataBanco.ler(rs, "DATA_EMISSAO");
                    x.pedido = rs.getLong("ID_PEDIDO");
                    x.cliente = rs.getString("CPF_CNPJ_DEST") == null ? "" : DanfsePdf.doc(rs.getString("CPF_CNPJ_DEST"));
                    x.valor = rs.getBigDecimal("VALOR_TOTAL") == null ? BigDecimal.ZERO : rs.getBigDecimal("VALOR_TOTAL");
                    x.status = rs.getString("STATUS") == null ? "" : rs.getString("STATUS").trim();
                    x.situacao = rs.getString("MOTIVO") == null ? "" : rs.getString("MOTIVO");
                    x.chave = rs.getString("CHAVE") == null ? "" : rs.getString("CHAVE");
                    x.pdf = rs.getString("CAMINHO_PDF") == null ? "" : rs.getString("CAMINHO_PDF");
                    l.add(x);
                }
            }
        } catch (Exception e) {
            System.err.println("[Notas] nfce_notas: " + e.getMessage());
        }
        return l;
    }

    private void mostrar() {
        int d = cbDoc.getSelectedIndex();
        String b = txtBusca.getText().trim().toLowerCase();
        lista.clear();
        modelo.setRowCount(0);
        int aut = 0, canc = 0, outras = 0;
        BigDecimal vAut = BigDecimal.ZERO;
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        for (Linha x : todas) {
            if (d == 1 && !"NF-e".equals(x.tipo)) continue;
            if (d == 2 && !"NFC-e".equals(x.tipo)) continue;
            if (d == 3 && !x.nfse()) continue;
            if (!b.isEmpty() && !(String.valueOf(x.numero).equals(b) || String.valueOf(x.pedido).equals(b) || x.chave.contains(b)
                    || x.cliente.toLowerCase().contains(b))) continue;
            lista.add(x);
            if ("AUTORIZADA".equals(x.status)) { aut++; vAut = vAut.add(x.valor); }
            else if ("CANCELADA".equals(x.status)) canc++;
            else outras++;
            modelo.addRow(new Object[]{x.tipo, x.numero == 0 ? "" : String.valueOf(x.numero), x.serie, x.data == null ? "" : f.format(x.data),
                    x.pedido == 0 ? "" : String.valueOf(x.pedido), x.cliente, NfseTelas.reais(x.valor).substring(3), x.status, x.situacao, x.chave});
        }
        lblTotais.setText("<html><b>" + lista.size() + "</b> nota(s) &nbsp;|&nbsp; <font color='#107E3E'>Autorizadas: <b>" + aut + "</b> "
                + NfseTelas.reais(vAut) + "</font> &nbsp;|&nbsp; <font color='#BB0000'>Canceladas: <b>" + canc + "</b></font>"
                + " &nbsp;|&nbsp; <font color='#B55A00'>Rejeitadas / pendentes: <b>" + outras + "</b></font></html>");
        habilitar();
    }

    private Linha sel() {
        int v = tabela.getSelectedRow();
        if (v < 0) { aviso("Selecione uma nota."); return null; }
        int m = tabela.convertRowIndexToModel(v);
        return m < lista.size() ? lista.get(m) : null;
    }

    private void habilitar() {
        int v = tabela.getSelectedRow();
        Linha l = v < 0 ? null : lista.get(tabela.convertRowIndexToModel(v));
        boolean ns = l != null && l.nfse();
        btnPdf.setEnabled(l != null && (ns ? ("AUTORIZADA".equals(l.status) || "CANCELADA".equals(l.status)) : !l.pdf.isEmpty()));
        btnConsultar.setEnabled(ns);
        btnRetorno.setEnabled(l != null);
        btnXml.setEnabled(ns);
        btnCancelar.setEnabled(ns && "AUTORIZADA".equals(l.status));
    }

    private void pdf() {
        Linha l = sel();
        if (l == null) return;
        if (l.nfse()) { NfseTelas.danfse(this, l.id); return; }
        File f = new File(l.pdf);
        if (!f.isFile()) { aviso("PDF não encontrado:\n" + l.pdf + "\n\nReimprima pela tela de Reimpressão / Ferramentas SEFAZ."); return; }
        NfseTelas.abrir(this, f);
    }

    private void retorno() {
        Linha l = sel();
        if (l == null) return;
        if (l.nfse()) { NfseTelas.retorno(this, l.id); return; }
        NfseTelas.texto(this, l.tipo + " nº " + l.numero, "Documento: " + l.tipo + "\nNúmero / série: " + l.numero + " / " + l.serie
                + "\nPedido: " + l.pedido + "\nStatus: " + l.status + "\nChave: " + l.chave + "\nValor: " + NfseTelas.reais(l.valor)
                + "\n\nRetorno da SEFAZ:\n" + l.situacao + "\n\nPDF: " + l.pdf
                + "\n\nCancelamento / CC-e da NF-e e NFC-e: menu Vendas > Cancelamento de NF-e / NFC-e na SEFAZ.");
    }

    private void emitirDePedido() {
        String s = JOptionPane.showInputDialog(this, "Número do pedido (finalizado) com os serviços:", "Emitir NFS-e", JOptionPane.QUESTION_MESSAGE);
        if (s == null) return;
        String n = s.replaceAll("[^0-9]", "");
        if (n.isEmpty()) return;
        NfseTelas.emitir(this, Long.parseLong(n));
    }
}
