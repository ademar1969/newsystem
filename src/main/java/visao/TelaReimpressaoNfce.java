package visao;

import fiscal.ConfigFiscal;
import fiscal.CupomNfce;
import fiscal.DanfeNfceEscPos;
import fiscal.NfceRepository;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Reimpressao (2a via) de NFC-e autorizadas.
 * Busca pelo numero da nota, pelo numero do pedido (pode ler o codigo de barras do cupom) ou pela chave.
 */
public class TelaReimpressaoNfce extends JDialog {

    private final NfceRepository repo = new NfceRepository();
    private final JTextField txtBusca = new JTextField(25);
    private final DefaultTableModel modelo = new DefaultTableModel(
            new String[]{"NFC-e", "Série", "Data", "Pedido", "CPF/CNPJ", "Total", "Chave"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<NfceRepository.NotaResumo> notas = new ArrayList<>();

    public static void abrir(Window dono) {
        TelaReimpressaoNfce t = new TelaReimpressaoNfce(dono);
        t.setVisible(true);
    }

    public TelaReimpressaoNfce(Window dono) {
        super(dono, "Reimprimir NFC-e (2ª via)", ModalityType.APPLICATION_MODAL);
        setSize(980, 520);
        setLocationRelativeTo(dono);
        setLayout(new BorderLayout(8, 8));

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        topo.add(new JLabel("Nº da NFC-e, nº do pedido (leitor de código de barras) ou chave:"));
        txtBusca.setFont(new Font("SansSerif", Font.BOLD, 14));
        topo.add(txtBusca);
        JButton btnBuscar = new JButton("Buscar [Enter]");
        topo.add(btnBuscar);
        add(topo, BorderLayout.NORTH);

        tabela.setRowHeight(24);
        tabela.getColumnModel().getColumn(6).setPreferredWidth(330);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton btnImprimir = new JButton("Reimprimir na térmica [F9]");
        JButton btnPdf = new JButton("Abrir DANFCE (PDF)");
        JButton btnFechar = new JButton("Fechar [Esc]");
        JButton btnTeste = new JButton("Imprimir teste");
        btnTeste.setToolTipText("Imprime um cupom de exemplo (sem valor fiscal) para conferir a impressora");
        rodape.add(btnTeste);
        btnTeste.addActionListener(e -> imprimirTeste());
        btnImprimir.setFont(btnImprimir.getFont().deriveFont(Font.BOLD));
        rodape.add(btnPdf);
        rodape.add(email.EnvioEmail.botao(this::documentoEmail));
        rodape.add(btnImprimir);
        rodape.add(btnFechar);
        add(rodape, BorderLayout.SOUTH);

        btnBuscar.addActionListener(e -> buscar());
        txtBusca.addActionListener(e -> buscar());
        btnImprimir.addActionListener(e -> reimprimir());
        btnPdf.addActionListener(e -> abrirPdf());
        btnFechar.addActionListener(e -> dispose());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) reimprimir(); }
        });
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> reimprimir(),
                KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        SwingUtilities.invokeLater(() -> { buscar(); txtBusca.requestFocusInWindow(); });
    }

    private void buscar() {
        try {
            notas = repo.listarAutorizadas(txtBusca.getText());
        } catch (Exception e) {
            erro("Não foi possível buscar as notas:\n" + e.getMessage());
            return;
        }
        modelo.setRowCount(0);
        SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        DecimalFormat moeda = new DecimalFormat("#,##0.00");
        for (NfceRepository.NotaResumo n : notas) {
            modelo.addRow(new Object[]{n.numero, n.serie, n.data == null ? "" : df.format(n.data),
                    n.idPedido > 0 ? n.idPedido : "", n.cpf == null ? "" : n.cpf,
                    n.total == null ? "" : moeda.format(n.total), n.chave == null ? "" : n.chave});
        }
        if (!notas.isEmpty()) tabela.setRowSelectionInterval(0, 0);
        if (!txtBusca.getText().trim().isEmpty()) {
            if (notas.isEmpty()) erro("Nenhuma NFC-e autorizada encontrada para \"" + txtBusca.getText().trim() + "\".");
            txtBusca.selectAll();
        }
    }

    private NfceRepository.NotaResumo selecionada() {
        int r = tabela.getSelectedRow();
        if (r < 0) { erro("Selecione uma nota."); return null; }
        return notas.get(tabela.convertRowIndexToModel(r));
    }

    private void reimprimir() {
        NfceRepository.NotaResumo n = selecionada();
        if (n == null) return;
        try {
            ConfigFiscal.carregar();
            CupomNfce c = repo.carregarCupom(n.idNota);
            if (c.itens.isEmpty()) {
                // Nota sem itens ligados (ex.: venda fechada manualmente): usa o PDF (ou gera pelo XML salvo)
                abrirPdf();
                return;
            }
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            DanfeNfceEscPos.imprimir(c);
            JOptionPane.showMessageDialog(this, "2ª via da NFC-e nº " + c.numero + " enviada para a impressora.");
        } catch (Exception e) {
            erro("Não foi possível reimprimir:\n" + e.getMessage());
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void imprimirTeste() {
        try {
            ConfigFiscal.carregar();
            DanfeNfceEscPos.imprimir(DanfeNfceEscPos.cupomTeste());
            JOptionPane.showMessageDialog(this, "Cupom de teste enviado para a impressora"
                    + (ConfigFiscal.IMPRESSORA_NFCE.isEmpty() ? " padrão." : " \"" + ConfigFiscal.IMPRESSORA_NFCE + "\".")
                    + "\n\nConfira: cabeçalho, item, CPF mascarado (XXX.456.789-XX), chave, QR Code e o código de barras do pedido 123456.");
        } catch (Exception e) {
            erro("Não foi possível imprimir o teste:\n" + e.getMessage());
        }
    }

    private void abrirPdf() {
        NfceRepository.NotaResumo n = selecionada();
        if (n == null) return;
        File pdf = n.caminhoPdf == null ? null : new File(n.caminhoPdf);
        if (pdf == null || !pdf.exists()) {
            pdf = fiscal.EmissorNfceService.baixarDanfe(n.chave); // gera de novo pelo XML autorizado salvo
        }
        if (pdf == null || !pdf.exists()) {
            erro("O PDF e o XML desta nota não estão neste computador.\nUse \"Reimprimir na térmica\".");
            return;
        }
        try {
            Desktop.getDesktop().open(pdf);
        } catch (Exception e) {
            erro("Não foi possível abrir o PDF:\n" + e.getMessage());
        }
    }

    /** Botao "Enviar por e-mail": DANFCE (PDF) + XML; se o CPF/CNPJ da nota estiver no cadastro, traz o e-mail. */
    private email.EnvioEmail.Documento documentoEmail() {
        NfceRepository.NotaResumo n = selecionada();
        if (n == null) return null;
        File pdf = n.caminhoPdf == null ? null : new File(n.caminhoPdf);
        if (pdf == null || !pdf.exists()) pdf = fiscal.EmissorNfceService.baixarDanfe(n.chave);
        email.EnvioEmail.Documento d = email.EnvioEmail.documento(email.ConfigEmail.Tipo.NFCE, String.valueOf(n.numero))
                .anexo(pdf)
                .anexo(email.EnvioEmail.xmlFiscal(n.chave, "nfce"));
        String[] cli = email.EnvioEmail.clientePorDocumento(n.cpf);
        if (cli != null) d.cliente(cli[0], cli[1], cli[2]);
        return d;
    }

    private void erro(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Reimprimir NFC-e", JOptionPane.WARNING_MESSAGE);
    }
}
