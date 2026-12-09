package cancelamento;

import fiscal.CancelamentoNotaService;
import fiscal.CancelamentoNotaService.Nota;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;

/**
 * ============================================================================
 *  MODULO CANCELAMENTO DE NF-e / NFC-e (independente)
 * ============================================================================
 *  - Lista as notas autorizadas (NFC-e do caixa, NF-e do caixa e do Faturamento) com o tempo desde a
 *    autorizacao e o prazo usual (NFC-e 30 min, NF-e 24 h).
 *  - Cancela na SEFAZ (evento 110111) com justificativa e a senha de um administrador.
 *  - Grava o XML do cancelamento, marca a nota como CANCELADA em todas as tabelas e registra a auditoria.
 *  - Depois oferece abrir o Cancelamento de Pedido no pedido da nota (estoque e estorno do cliente).
 * ============================================================================
 */
public class ModuloCancelamentoNota extends JPanel {

    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final Color VERDE = new Color(30, 130, 70);
    private static final Color LARANJA = new Color(190, 100, 0);
    private static final Color AZUL = new Color(10, 42, 74);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));

    private final String usuario;
    private final LongConsumer abrirCancelamentoPedido;
    private final CancelamentoNotaService servico = new CancelamentoNotaService();

    private final JTextField txtInicio = new JTextField(8);
    private final JTextField txtFim = new JTextField(8);
    private final JComboBox<String> cbModelo = new JComboBox<>(new String[]{"Todas", "NFC-e (65)", "NF-e (55)"});
    private final JTextField txtBusca = new JTextField(14);
    private final JCheckBox chkCanceladas = new JCheckBox("Mostrar canceladas");

    private final DefaultTableModel mNotas = new DefaultTableModel(
            new Object[]{"Tipo", "Número", "Série", "Autorização", "Há", "Cliente", "CPF/CNPJ", "Valor", "Situação", "Origem"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tNotas = new JTable(mNotas);
    private final List<Nota> notas = new ArrayList<>();

    private final JLabel lblDetalhe = new JLabel(" ");
    private final JTextArea txtJust = new JTextArea(3, 60);
    private final JLabel lblContador = new JLabel("0 caracteres (mínimo 15, máximo 255)");
    private final JButton btnCancelar = new JButton("Cancelar nota na SEFAZ  (senha de administrador)");
    private final JButton btnConsultar = new JButton("Consultar na SEFAZ");
    private final JButton btnPedido = new JButton("Cancelar o pedido desta nota...");
    private List<Long> pedidosSelecionada = new ArrayList<>();

    private final JTextField txtHistInicio = new JTextField(8);
    private final JTextField txtHistFim = new JTextField(8);
    private final DefaultTableModel mHist = new DefaultTableModel(
            new Object[]{"Data", "Tipo", "Número", "Série", "Valor", "Protocolo canc.", "Autorizado por", "Usuário", "Justificativa", "Chave"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    /**
     * @param abrirCancelamentoPedido abre o Cancelamento de Pedido no pedido informado (pode ser null)
     */
    public ModuloCancelamentoNota(String usuario, LongConsumer abrirCancelamentoPedido) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        this.abrirCancelamentoPedido = abrirCancelamentoPedido;
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(8, 8, 8, 8));

        Calendar cal = Calendar.getInstance();
        txtFim.setText(DATA.format(cal.getTime()));
        txtHistFim.setText(DATA.format(cal.getTime()));
        cal.add(Calendar.DAY_OF_MONTH, -2);
        txtInicio.setText(DATA.format(cal.getTime()));
        cal.add(Calendar.DAY_OF_MONTH, -28);
        txtHistInicio.setText(DATA.format(cal.getTime()));

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Cancelar NF-e / NFC-e", montarAbaCancelar());
        abas.addTab("Notas canceladas (histórico)", montarAbaHistorico());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) carregarHistorico(); });
        add(abas, BorderLayout.CENTER);
        SwingUtilities.invokeLater(this::buscar);
    }

    // =====================================================================
    // ABA CANCELAR
    // =====================================================================

    private JPanel montarAbaCancelar() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtros.add(new JLabel("De:"));
        filtros.add(txtInicio);
        filtros.add(new JLabel("até:"));
        filtros.add(txtFim);
        filtros.add(new JLabel("Tipo:"));
        filtros.add(cbModelo);
        filtros.add(chkCanceladas);
        filtros.add(new JLabel("Nota / CPF / cliente / chave:"));
        filtros.add(txtBusca);
        JButton btnBuscar = new JButton("Buscar");
        estilo(btnBuscar, AZUL);
        filtros.add(btnBuscar);
        btnBuscar.addActionListener(e -> buscar());
        txtBusca.addActionListener(e -> buscar());
        cbModelo.addActionListener(e -> buscar());
        chkCanceladas.addActionListener(e -> buscar());

        tNotas.setRowHeight(24);
        tNotas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tNotas.getTableHeader().setReorderingAllowed(false);
        int[] larg = {55, 70, 45, 120, 80, 230, 120, 90, 95, 90};
        for (int i = 0; i < larg.length; i++) tNotas.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tNotas.setDefaultRenderer(Object.class, new Renderizador());
        tNotas.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mostrarDetalhe(); });

        // ---- detalhe e justificativa
        lblDetalhe.setVerticalAlignment(SwingConstants.TOP);
        txtJust.setLineWrap(true);
        txtJust.setWrapStyleWord(true);
        txtJust.setFont(txtJust.getFont().deriveFont(13f));
        txtJust.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { contar(); }
            @Override public void removeUpdate(DocumentEvent e) { contar(); }
            @Override public void changedUpdate(DocumentEvent e) { contar(); }
        });
        lblContador.setFont(lblContador.getFont().deriveFont(11f));

        estilo(btnCancelar, VERMELHO);
        estilo(btnConsultar, AZUL);
        estilo(btnPedido, LARANJA);
        btnCancelar.addActionListener(e -> cancelar());
        btnConsultar.addActionListener(e -> consultar());
        btnPedido.addActionListener(e -> abrirPedido());
        JButton btnPasta = new JButton("Pasta dos XML");
        btnPasta.addActionListener(e -> abrirPastaXml());

        JPanel just = new JPanel(new BorderLayout(4, 4));
        just.setBorder(new TitledBorder("Justificativa do cancelamento (vai para a SEFAZ)"));
        just.add(new JScrollPane(txtJust), BorderLayout.CENTER);
        JPanel sulJust = new JPanel(new BorderLayout());
        sulJust.add(lblContador, BorderLayout.WEST);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnPasta);
        bts.add(btnConsultar);
        bts.add(btnPedido);
        bts.add(btnCancelar);
        sulJust.add(bts, BorderLayout.EAST);
        just.add(sulJust, BorderLayout.SOUTH);

        JPanel detalhe = new JPanel(new BorderLayout(6, 6));
        detalhe.setBorder(new TitledBorder("Nota selecionada"));
        lblDetalhe.setBorder(new EmptyBorder(2, 6, 4, 6));
        detalhe.add(lblDetalhe, BorderLayout.NORTH);
        detalhe.add(just, BorderLayout.CENTER);

        JLabel aviso = new JLabel("<html>O cancelamento <b>fiscal</b> não devolve o estoque nem estorna o cliente: depois de cancelar a nota, "
                + "use <b>Cancelar o pedido desta nota</b>. Prazo usual: <b>NFC-e 30 minutos</b> e <b>NF-e 24 horas</b> após a "
                + "autorização (fora do prazo a SEFAZ recusa - rejeição 501; nesse caso fale com o contador).</html>");
        aviso.setForeground(new Color(90, 90, 90));
        aviso.setBorder(new EmptyBorder(0, 4, 4, 4));

        JPanel topo = new JPanel(new BorderLayout());
        topo.add(filtros, BorderLayout.NORTH);
        topo.add(aviso, BorderLayout.SOUTH);

        detalhe.setMinimumSize(new Dimension(200, 250));
        detalhe.setPreferredSize(new Dimension(800, 260));
        JScrollPane spNotas = new JScrollPane(tNotas);
        spNotas.setMinimumSize(new Dimension(200, 120));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, spNotas, detalhe);
        split.setResizeWeight(1.0);   // a lista fica com o espaco que sobrar; o detalhe mantem a altura
        split.setBorder(null);

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(topo, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        habilitar(null);
        return p;
    }

    private void buscar() {
        Date ini = lerData(txtInicio), fim = lerData(txtFim);
        if (ini == null || fim == null) { aviso("Informe as datas no formato dd/mm/aaaa."); return; }
        String modelo = cbModelo.getSelectedIndex() == 1 ? "65" : cbModelo.getSelectedIndex() == 2 ? "55" : null;
        String busca = txtBusca.getText();
        boolean canc = chkCanceladas.isSelected();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<List<Nota>, Void>() {
            @Override protected List<Nota> doInBackground() throws Exception { return servico.listar(ini, fim, modelo, busca, canc); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    List<Nota> r = get();
                    notas.clear();
                    notas.addAll(r);
                    mNotas.setRowCount(0);
                    for (Nota n : r) {
                        mNotas.addRow(new Object[]{n.tipo(), n.numero, n.serie, n.emissao == null ? "" : DATA_HORA.format(n.emissao),
                                n.cancelada() ? "-" : n.tempoTexto(), n.cliente, formatarDoc(n.cpfCnpj), MOEDA.format(n.valor),
                                n.status, n.origem});
                    }
                    if (r.size() == 1) tNotas.setRowSelectionInterval(0, 0);
                    else habilitar(null);
                } catch (Exception ex) {
                    erro("Não foi possível listar as notas", ex);
                }
            }
        }.execute();
    }

    private Nota selecionada() {
        int v = tNotas.getSelectedRow();
        if (v < 0) return null;
        int i = tNotas.convertRowIndexToModel(v);
        return i >= 0 && i < notas.size() ? notas.get(i) : null;
    }

    private void mostrarDetalhe() {
        Nota n = selecionada();
        habilitar(n);
        if (n == null) { lblDetalhe.setText(" "); return; }
        pedidosSelecionada = servico.pedidosDaNota(n);
        String prazo;
        if (n.cancelada()) prazo = "<font color='#b41e1e'><b>CANCELADA</b></font>";
        else if (n.foraDoPrazo()) prazo = "<font color='#b41e1e'><b>Autorizada há " + n.tempoTexto() + ": passou o prazo usual de "
                + (n.nfce() ? "30 minutos" : "24 horas") + ". A SEFAZ deve recusar (501).</b></font>";
        else prazo = "<font color='#1e8246'>Autorizada há " + n.tempoTexto() + " - dentro do prazo usual de "
                + (n.nfce() ? "30 minutos" : "24 horas") + ".</font>";
        String pedidos = pedidosSelecionada.isEmpty() ? (n.idPedidoFiscal > 0 ? "pedido fiscal (caixa) " + n.idPedidoFiscal : "não localizado")
                : "pedido(s) de venda " + juntar(pedidosSelecionada);
        lblDetalhe.setText("<html><b style='font-size:12px'>" + n.tipo() + " nº " + n.numero + "</b> &nbsp; série " + n.serie
                + " &nbsp;•&nbsp; " + esc(n.cliente.isEmpty() ? "consumidor" : n.cliente) + " &nbsp;•&nbsp; <b>" + MOEDA.format(n.valor) + "</b>"
                + " &nbsp;•&nbsp; " + n.origem
                + "<br>Chave: " + formatarChave(n.chave) + " &nbsp;•&nbsp; Protocolo: " + n.protocolo
                + "<br>Ligada a: " + pedidos + "<br>" + prazo + "</html>");
        btnPedido.setEnabled(n.cancelada() && !pedidosSelecionada.isEmpty() && abrirCancelamentoPedido != null);
    }

    private void habilitar(Nota n) {
        boolean aut = n != null && n.autorizada();
        btnCancelar.setEnabled(aut);
        txtJust.setEnabled(aut);
        btnConsultar.setEnabled(n != null);
        btnPedido.setEnabled(false);
    }

    private void contar() {
        int t = CancelamentoNotaService.limparJustificativa(txtJust.getText()).length();
        lblContador.setText(t + " caracteres (mínimo 15, máximo 255)");
        lblContador.setForeground(t < 15 || t > 255 ? VERMELHO : VERDE);
    }

    private void consultar() {
        Nota n = selecionada();
        if (n == null) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() { return servico.consultar(n); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    JOptionPane.showMessageDialog(ModuloCancelamentoNota.this, n.tipo() + " nº " + n.numero + " na SEFAZ:\n" + get(),
                            "Consulta na SEFAZ", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    erro("Consulta na SEFAZ", ex);
                }
            }
        }.execute();
    }

    private void cancelar() {
        Nota n = selecionada();
        if (n == null || !n.autorizada()) return;
        String just = CancelamentoNotaService.limparJustificativa(txtJust.getText());
        if (just.length() < 15 || just.length() > 255) {
            aviso("Escreva a justificativa do cancelamento: de 15 a 255 caracteres (tem " + just.length() + ").\n"
                    + "Ex.: \"Erro na digitação do valor do produto\" ou \"Cliente desistiu da compra\".");
            txtJust.requestFocusInWindow();
            return;
        }
        if (n.foraDoPrazo()) {
            int op = JOptionPane.showConfirmDialog(this, "A " + n.tipo() + " nº " + n.numero + " foi autorizada há " + n.tempoTexto()
                            + ".\nO prazo usual é de " + (n.nfce() ? "30 minutos" : "24 horas") + ": a SEFAZ deve recusar o cancelamento.\n\n"
                            + "Tentar assim mesmo?", "Fora do prazo", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        int op = JOptionPane.showConfirmDialog(this, "CANCELAR NA SEFAZ a " + n.tipo() + " nº " + n.numero + " (série " + n.serie + ")?\n\n"
                        + "Cliente: " + (n.cliente.isEmpty() ? "consumidor" : n.cliente) + "\nValor: " + MOEDA.format(n.valor)
                        + "\nJustificativa: " + just + "\n\nEsta operação NÃO pode ser desfeita.",
                "Cancelar nota", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return;

        String admin = visao.AutorizacaoAdmin.solicitar(this, "Cancelar " + n.tipo() + " nº " + n.numero,
                "O cancelamento da nota na SEFAZ precisa da senha de um administrador.");
        if (admin == null) return;

        btnCancelar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<CancelamentoNotaService.Resultado, Void>() {
            @Override protected CancelamentoNotaService.Resultado doInBackground() throws Exception {
                return servico.cancelar(n, just, admin, usuario);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                CancelamentoNotaService.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    erro("Cancelamento", ex);
                    buscar();
                    return;
                }
                if (!r.cancelada) {
                    String dica = "501".equals(r.cStat) ? "\n\nO prazo de cancelamento acabou. Fale com o contador sobre a "
                            + (n.nfce() ? "correção da NFC-e." : "nota de devolução / entrada.") : "";
                    JOptionPane.showMessageDialog(ModuloCancelamentoNota.this, "A SEFAZ NÃO cancelou a nota:\n" + r.cStat + " - "
                            + r.motivo + dica, "Cancelamento rejeitado", JOptionPane.ERROR_MESSAGE);
                    btnCancelar.setEnabled(true);
                    return;
                }
                txtJust.setText("");
                StringBuilder m = new StringBuilder(n.tipo() + " nº " + n.numero + " CANCELADA na SEFAZ.\n");
                if (r.jaEstavaCancelada) m.append("(Ela já estava cancelada na SEFAZ: o sistema foi acertado.)\n");
                else m.append("Protocolo do cancelamento: ").append(r.protocolo).append("\n");
                if (!r.caminhoXml.isEmpty()) m.append("XML: ").append(r.caminhoXml).append("\n");
                for (String a : r.avisos) m.append("\nATENÇÃO: ").append(a);
                List<Long> peds = servico.pedidosDaNota(n);
                if (!peds.isEmpty() && abrirCancelamentoPedido != null) {
                    m.append("\n\nA venda e o estoque ainda NÃO foram estornados.\nAbrir agora o Cancelamento do pedido ")
                            .append(juntar(peds)).append("?");
                    int abrir = JOptionPane.showConfirmDialog(ModuloCancelamentoNota.this, m.toString(), "Nota cancelada",
                            JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
                    if (abrir == JOptionPane.YES_OPTION) abrirCancelamentoPedido.accept(peds.get(0));
                } else {
                    m.append("\nSe precisar devolver o estoque, use o Cancelamento de Pedido de Venda.");
                    JOptionPane.showMessageDialog(ModuloCancelamentoNota.this, m.toString(), "Nota cancelada", JOptionPane.INFORMATION_MESSAGE);
                }
                buscar();
            }
        }.execute();
    }

    private void abrirPedido() {
        if (pedidosSelecionada.isEmpty() || abrirCancelamentoPedido == null) return;
        long id = pedidosSelecionada.get(0);
        if (pedidosSelecionada.size() > 1) {
            Object esc = JOptionPane.showInputDialog(this, "Esta nota tem mais de um pedido. Qual cancelar?", "Pedidos da nota",
                    JOptionPane.QUESTION_MESSAGE, null, pedidosSelecionada.toArray(), pedidosSelecionada.get(0));
            if (esc == null) return;
            id = (Long) esc;
        }
        abrirCancelamentoPedido.accept(id);
    }

    private void abrirPastaXml() {
        try {
            fiscal.ConfigFiscal.carregar();
            java.io.File f = java.nio.file.Paths.get(fiscal.ConfigFiscal.PASTA_NFCE, fiscal.ConfigFiscal.CNPJ_EMITENTE, "xml").toFile();
            f.mkdirs();
            Desktop.getDesktop().open(f);
        } catch (Throwable ex) {
            aviso("Não foi possível abrir a pasta: " + ex.getMessage());
        }
    }

    // =====================================================================
    // ABA HISTORICO
    // =====================================================================

    private JPanel montarAbaHistorico() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtros.add(new JLabel("De:"));
        filtros.add(txtHistInicio);
        filtros.add(new JLabel("até:"));
        filtros.add(txtHistFim);
        JButton b = new JButton("Atualizar");
        estilo(b, AZUL);
        b.addActionListener(e -> carregarHistorico());
        filtros.add(b);
        JTable t = new JTable(mHist);
        t.setRowHeight(22);
        int[] larg = {115, 50, 70, 45, 85, 120, 110, 90, 320, 330};
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(filtros, BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        return p;
    }

    private void carregarHistorico() {
        Date ini = lerData(txtHistInicio), fim = lerData(txtHistFim);
        if (ini == null || fim == null) { aviso("Informe as datas no formato dd/mm/aaaa."); return; }
        try {
            mHist.setRowCount(0);
            for (CancelamentoNotaService.Registro r : servico.historico(ini, fim)) {
                mHist.addRow(new Object[]{r.data == null ? "" : DATA_HORA.format(r.data), "65".equals(r.modelo) ? "NFC-e" : "NF-e",
                        r.numero, r.serie, MOEDA.format(r.valor), r.protocolo, r.admin, r.usuario, r.justificativa, r.chave});
            }
        } catch (Exception ex) {
            erro("Histórico de cancelamentos", ex);
        }
    }

    // =====================================================================

    private class Renderizador extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            int m = t.convertColumnIndexToModel(c);
            setHorizontalAlignment(m == 1 || m == 2 || m == 7 ? SwingConstants.RIGHT : SwingConstants.LEFT);
            int i = t.convertRowIndexToModel(r);
            Nota n = i >= 0 && i < notas.size() ? notas.get(i) : null;
            if (!sel && n != null) {
                if (m == 8) setForeground(n.cancelada() ? VERMELHO : VERDE);
                else if (m == 4) setForeground(n.autorizada() && n.foraDoPrazo() ? VERMELHO : Color.BLACK);
                else setForeground(Color.BLACK);
            }
            setFont(getFont().deriveFont(m == 8 || m == 1 ? Font.BOLD : Font.PLAIN));
            return this;
        }
    }

    private static void estilo(JButton b, Color cor) {
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.setMargin(new Insets(4, 10, 4, 10));
    }

    private static Date lerData(JTextField t) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            return f.parse(t.getText().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatarDoc(String d) {
        String n = d == null ? "" : d.replaceAll("[^0-9]", "");
        if (n.length() == 11) return n.replaceAll("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        if (n.length() == 14) return n.replaceAll("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return n;
    }

    private static String formatarChave(String c) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < c.length(); i += 4) sb.append(i == 0 ? "" : " ").append(c, i, Math.min(c.length(), i + 4));
        return sb.toString();
    }

    private static String juntar(List<Long> l) {
        StringBuilder sb = new StringBuilder();
        for (Long x : l) sb.append(sb.length() == 0 ? "" : ", ").append(x);
        return sb.toString();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void aviso(String m) {
        JOptionPane.showMessageDialog(this, m, "Cancelamento de nota", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String titulo, Exception ex) {
        Throwable c = ex.getCause() != null && ex instanceof java.util.concurrent.ExecutionException ? ex.getCause() : ex;
        JOptionPane.showMessageDialog(this, titulo + ":\n" + (c.getMessage() == null ? c.toString() : c.getMessage()),
                "Cancelamento de nota", JOptionPane.ERROR_MESSAGE);
    }
}
