package fiscal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.Calendar;

/** Utilitarios > Gerar ZIP dos XMLs (para o contador). */
public class DialogoZipXml extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final String[] MESES = {"Janeiro", "Fevereiro", "Marco", "Abril", "Maio", "Junho", "Julho", "Agosto",
            "Setembro", "Outubro", "Novembro", "Dezembro"};

    private final JComboBox<String> cbMesIni = new JComboBox<>(MESES);
    private final JSpinner spAnoIni = ano();
    private final JComboBox<String> cbMesFim = new JComboBox<>(MESES);
    private final JSpinner spAnoFim = ano();
    private final JCheckBox chkNfe = new JCheckBox("NF-e (modelo 55)", true);
    private final JCheckBox chkNfce = new JCheckBox("NFC-e (modelo 65)", true);
    private final JCheckBox chkCanc = new JCheckBox("Cancelamentos", true);
    private final JCheckBox chkCce = new JCheckBox("Cartas de correcao", true);
    private final JCheckBox chkInut = new JCheckBox("Inutilizacoes", true);
    private final JCheckBox chkJuntar = new JCheckBox("Antes, procurar XMLs espalhados neste computador e juntar na pasta certa", true);
    private final JCheckBox chkFaltam = new JCheckBox("Antes, gerar os XMLs autorizados que faltam (consulta a SEFAZ)", true);
    private final JButton btnGerar = new JButton("Gerar ZIP...");
    private final JLabel lblStatus = new JLabel(" ");

    public DialogoZipXml(Window pai) {
        super(pai, "Gerar ZIP dos XMLs (contador)", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;

        // padrao: mes passado (o que o contador costuma pedir)
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MONTH, -1);
        cbMesIni.setSelectedIndex(c.get(Calendar.MONTH));
        spAnoIni.setValue(c.get(Calendar.YEAR));
        cbMesFim.setSelectedIndex(c.get(Calendar.MONTH));
        spAnoFim.setValue(c.get(Calendar.YEAR));

        g.gridx = 0; g.gridy = 0; p.add(new JLabel("Mes de emissao de:"), g);
        g.gridx = 1; p.add(linha(cbMesIni, spAnoIni), g);
        g.gridx = 0; g.gridy = 1; p.add(new JLabel("ate:"), g);
        g.gridx = 1; p.add(linha(cbMesFim, spAnoFim), g);

        JPanel tipos = new JPanel(new GridLayout(0, 2, 6, 2));
        tipos.setBorder(BorderFactory.createTitledBorder("Incluir"));
        tipos.add(chkNfe);
        tipos.add(chkNfce);
        tipos.add(chkCanc);
        tipos.add(chkCce);
        tipos.add(chkInut);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 2; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(tipos, g);
        g.gridy = 3; p.add(chkJuntar, g);
        g.gridy = 4; p.add(chkFaltam, g);
        JLabel info = new JLabel("<html><small>Os XMLs ficam na pasta de cada computador que emitiu. Gere o ZIP no computador "
                + "das notas (ou em cada caixa). O ZIP traz um RESUMO.txt com as notas autorizadas sem XML.</small></html>");
        g.gridy = 5; p.add(info, g);
        g.gridy = 6; p.add(lblStatus, g);

        JPanel bot = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton fechar = new JButton("Fechar");
        fechar.addActionListener(e -> dispose());
        bot.add(btnGerar);
        bot.add(fechar);
        btnGerar.addActionListener(e -> gerar());

        setLayout(new BorderLayout());
        add(p, BorderLayout.CENTER);
        add(bot, BorderLayout.SOUTH);
        pack();
        setMinimumSize(new Dimension(560, getHeight()));
        setLocationRelativeTo(pai);
    }

    public static void abrir(Component pai) {
        new DialogoZipXml(pai == null ? null : SwingUtilities.getWindowAncestor(pai) != null
                ? SwingUtilities.getWindowAncestor(pai) : (pai instanceof Window ? (Window) pai : null)).setVisible(true);
    }

    private void gerar() {
        ExportarXmlZip.Opcoes o = new ExportarXmlZip.Opcoes();
        o.anoMesIni = (Integer) spAnoIni.getValue() * 100 + cbMesIni.getSelectedIndex() + 1;
        o.anoMesFim = (Integer) spAnoFim.getValue() * 100 + cbMesFim.getSelectedIndex() + 1;
        o.nfe = chkNfe.isSelected();
        o.nfce = chkNfce.isSelected();
        o.cancelamentos = chkCanc.isSelected();
        o.cce = chkCce.isSelected();
        o.inutilizacoes = chkInut.isSelected();
        if (!o.nfe && !o.nfce && !o.cancelamentos && !o.cce && !o.inutilizacoes) {
            JOptionPane.showMessageDialog(this, "Marque pelo menos um tipo de XML.", "ZIP", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try { ConfigFiscal.carregar(); } catch (Throwable t) {
            JOptionPane.showMessageDialog(this, "Configuracao fiscal nao encontrada: " + t.getMessage(), "ZIP", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Salvar ZIP dos XMLs");
        File docs = new File(System.getProperty("user.home"), "Documents");
        fc.setSelectedFile(new File(docs.isDirectory() ? docs : new File(System.getProperty("user.home")), ExportarXmlZip.nomeSugerido(o)));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File destino = fc.getSelectedFile();
        if (!destino.getName().toLowerCase().endsWith(".zip")) destino = new File(destino.getParentFile(), destino.getName() + ".zip");
        if (destino.exists() && JOptionPane.showConfirmDialog(this, destino.getName() + " ja existe. Substituir?", "ZIP",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;

        final File arq = destino;
        final boolean completar = chkFaltam.isSelected() && (o.nfe || o.nfce);
        final boolean juntar = chkJuntar.isSelected();
        btnGerar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblStatus.setText("Preparando...");
        new SwingWorker<ExportarXmlZip.Resultado, String>() {
            String xmlInfo = "";
            @Override protected ExportarXmlZip.Resultado doInBackground() throws Exception {
                if (juntar) {
                    publish("Procurando XMLs espalhados neste computador...");
                    try {
                        ExportarXmlZip.ResultadoJuntar rj = ExportarXmlZip.juntarEspalhados();
                        xmlInfo += "\n\nXMLs espalhados: " + rj.resumo()
                                + (rj.pastas.isEmpty() ? "" : "\n  " + String.join("\n  ", rj.pastas));
                    } catch (Exception e) {
                        xmlInfo += "\n\nNao foi possivel procurar XMLs espalhados: " + e.getMessage();
                    }
                }
                if (completar) {
                    publish("Conferindo XMLs que faltam (SEFAZ)...");
                    try {
                        Calendar ini = Calendar.getInstance();
                        ini.clear();
                        ini.set(o.anoMesIni / 100, o.anoMesIni % 100 - 1, 1);
                        Calendar fim = Calendar.getInstance();
                        fim.clear();
                        fim.set(o.anoMesFim / 100, o.anoMesFim % 100 - 1, 1);
                        fim.add(Calendar.MONTH, 1);
                        fim.add(Calendar.DAY_OF_MONTH, -1);
                        String u;
                        try { u = visao.AutorizacaoAdmin.usuarioLogado(); } catch (Throwable t) { u = "ZIP"; }
                        numeracao.AgenteSequencia.ResultadoXml rx = numeracao.AgenteSequencia.gerarXmlsFaltantes(
                                ini.getTime(), fim.getTime(), 1000, u == null ? "ZIP" : u);
                        if (rx.faltando > 0) xmlInfo += "\n\nXMLs que faltavam: " + rx.resumo();
                    } catch (Exception e) {
                        xmlInfo += "\n\nNao foi possivel completar os XMLs que faltam: " + e.getMessage();
                    }
                    publish("Gerando o ZIP...");
                }
                return ExportarXmlZip.gerar(o, arq);
            }
            @Override protected void process(java.util.List<String> l) { lblStatus.setText(l.get(l.size() - 1)); }
            @Override protected void done() {
                btnGerar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    ExportarXmlZip.Resultado r = get();
                    lblStatus.setText(r.resumo());
                    Object[] op = {"Abrir pasta", "OK"};
                    JTextArea msg = new JTextArea("ZIP gerado:\n" + r.zip.getAbsolutePath() + "\n\n" + r.resumo()
                            + xmlInfo + (r.faltando.isEmpty() ? "" : "\n\nA lista das notas sem XML esta no RESUMO.txt dentro do ZIP."), 14, 70);
                    msg.setEditable(false);
                    msg.setLineWrap(true);
                    msg.setWrapStyleWord(true);
                    int esc = JOptionPane.showOptionDialog(DialogoZipXml.this, new JScrollPane(msg),
                            "ZIP dos XMLs", JOptionPane.DEFAULT_OPTION,
                            r.faltando.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE, null, op, op[0]);
                    if (esc == 0) {
                        try { Desktop.getDesktop().open(r.zip.getParentFile()); } catch (Exception ignored) { }
                    }
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    lblStatus.setText("Erro: " + c.getMessage());
                    JOptionPane.showMessageDialog(DialogoZipXml.this, "Nao foi possivel gerar o ZIP:\n" + c.getMessage(), "ZIP",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static JSpinner ano() {
        JSpinner s = new JSpinner(new SpinnerNumberModel(Calendar.getInstance().get(Calendar.YEAR), 2015, 2100, 1));
        s.setEditor(new JSpinner.NumberEditor(s, "#"));
        return s;
    }

    private static JPanel linha(JComponent a, JComponent b) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        p.add(a);
        p.add(b);
        return p;
    }
}
