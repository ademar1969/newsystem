package relatoriofiscal;

import relatoriofiscal.RelatorioFiscalRepository.Filtro;
import relatoriofiscal.RelatorioFiscalRepository.Resultado;
import relatoriofiscal.RelatorioFiscalRepository.Secao;
import relatoriofiscal.RelatorioFiscalRepository.Situacao;
import relatoriofiscal.RelatorioFiscalRepository.Totais;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * ============================================================================
 *  RELATORIO FISCAL - NF-e (55) / NFC-e (65)  (tela)
 * ============================================================================
 *  Menu: Relatorios > Relatorio Fiscal NF-e / NFC-e (PDF)
 *  Execucao isolada: java -cp NewSystemV1.jar relatoriofiscal.TelaRelatorioFiscal
 *
 *  Filtros: periodo, modelo (55 / 65 / ambos), serie. Gera o PDF com todas as notas
 *  (autorizadas, canceladas, inutilizadas, nao autorizadas), os numeros sem nota,
 *  resumo por serie e o TOTAL GERAL no final, e abre o PDF.
 *  Botao "Registrar inutilizacao": grava uma faixa inutilizada fora do sistema
 *  (portal da SEFAZ / outro emissor) para entrar no relatorio e nunca mais ser usada.
 * ============================================================================
 */
public class TelaRelatorioFiscal extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String usuario;
    private final JTextField txtIni = new JTextField(10);
    private final JTextField txtFim = new JTextField(10);
    private final JComboBox<String> cbModelo = new JComboBox<>(new String[]{"NF-e (55), NFC-e (65) e NFS-e", "Somente NF-e (55)", "Somente NFC-e (65)", "Somente NFS-e (serviço)"});
    private final JTextField txtSerie = new JTextField(5);
    private final JCheckBox ckNaoAut = new JCheckBox("Listar notas não autorizadas (rejeitadas / pendentes)", true);
    private final JCheckBox ckSemNota = new JCheckBox("Listar números sem nota (buracos na sequência)", true);
    private final JButton btnGerar = new JButton("Gerar relatório em PDF");
    private final JTextArea txtResumo = new JTextArea(14, 80);
    private final DecimalFormat moeda = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(new Locale("pt", "BR")));

    public TelaRelatorioFiscal(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JLabel titulo = new JLabel("<html><span style='font-size:13pt'><b>Relatório Fiscal</b></span>"
                + " &nbsp; NF-e (modelo 55) e NFC-e (modelo 65) - numeração, emitidas, canceladas e inutilizadas</html>");
        titulo.setForeground(AZUL);
        add(titulo, BorderLayout.NORTH);

        LocalDate hoje = LocalDate.now();
        txtIni.setText(hoje.withDayOfMonth(1).format(DIA));
        txtFim.setText(hoje.format(DIA));
        txtSerie.setToolTipText("Vazio = todas as séries");

        JPanel f = new JPanel(new GridBagLayout());
        f.setBorder(new TitledBorder("Filtros"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;

        JPanel periodo = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        periodo.add(txtIni);
        periodo.add(new JLabel("até"));
        periodo.add(txtFim);
        JButton bMes = new JButton("Mês atual");
        JButton bAnt = new JButton("Mês anterior");
        JButton bAno = new JButton("Ano atual");
        bMes.addActionListener(e -> { txtIni.setText(LocalDate.now().withDayOfMonth(1).format(DIA)); txtFim.setText(LocalDate.now().format(DIA)); });
        bAnt.addActionListener(e -> {
            LocalDate p = LocalDate.now().minusMonths(1).withDayOfMonth(1);
            txtIni.setText(p.format(DIA));
            txtFim.setText(p.withDayOfMonth(p.lengthOfMonth()).format(DIA));
        });
        bAno.addActionListener(e -> { txtIni.setText(LocalDate.now().withDayOfYear(1).format(DIA)); txtFim.setText(LocalDate.now().format(DIA)); });
        periodo.add(bMes);
        periodo.add(bAnt);
        periodo.add(bAno);

        int y = 0;
        c.gridx = 0; c.gridy = y; f.add(new JLabel("Período (dd/mm/aaaa):"), c);
        c.gridx = 1; f.add(periodo, c);
        c.gridx = 0; c.gridy = ++y; f.add(new JLabel("Documento:"), c);
        JPanel doc = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        doc.add(cbModelo);
        doc.add(new JLabel("   Série:"));
        doc.add(txtSerie);
        doc.add(new JLabel("(vazio = todas)"));
        c.gridx = 1; f.add(doc, c);
        c.gridx = 1; c.gridy = ++y; f.add(ckNaoAut, c);
        c.gridx = 1; c.gridy = ++y; f.add(ckSemNota, c);

        btnGerar.setFont(btnGerar.getFont().deriveFont(Font.BOLD, 13f));
        btnGerar.addActionListener(e -> gerar());
        JButton btnInut = new JButton("Registrar inutilização feita fora do sistema...");
        btnInut.addActionListener(e -> registrarInutilizacao());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        botoes.add(btnGerar);
        botoes.add(btnInut);
        c.gridx = 1; c.gridy = ++y; c.insets = new Insets(10, 6, 4, 6); f.add(botoes, c);

        txtResumo.setEditable(false);
        txtResumo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        txtResumo.setText("Escolha o período e clique em \"Gerar relatório em PDF\".\n\n"
                + "O relatório lista nota a nota (número, data, situação, destinatário, chave, protocolo e valor),\n"
                + "as faixas inutilizadas, os números sem nota, o resumo de cada série e o TOTAL GERAL no final.");
        JScrollPane sp = new JScrollPane(txtResumo);
        sp.setBorder(new TitledBorder("Resumo do último relatório"));

        JPanel centro = new JPanel(new BorderLayout(6, 6));
        centro.add(f, BorderLayout.NORTH);
        centro.add(sp, BorderLayout.CENTER);
        add(centro, BorderLayout.CENTER);
    }

    // =====================================================================
    private Filtro filtro() {
        Filtro f = new Filtro();
        try {
            f.dataInicial = LocalDate.parse(txtIni.getText().trim(), DIA);
            f.dataFinal = LocalDate.parse(txtFim.getText().trim(), DIA);
        } catch (DateTimeParseException e) {
            aviso("Data inválida. Use dd/mm/aaaa.");
            return null;
        }
        if (f.dataFinal.isBefore(f.dataInicial)) { aviso("A data final é anterior à data inicial."); return null; }
        int m = cbModelo.getSelectedIndex();
        f.modelo = m == 1 ? "55" : m == 2 ? "65" : m == 3 ? "SE" : null;
        String s = txtSerie.getText().trim();
        if (!s.isEmpty()) {
            if (!s.matches("\\d{1,3}")) { aviso("Série inválida (0 a 999) ou deixe vazio para todas."); return null; }
            f.serie = Integer.parseInt(s);
        }
        f.listarNaoAutorizadas = ckNaoAut.isSelected();
        f.listarSemNota = ckSemNota.isSelected();
        return f;
    }

    private void gerar() {
        Filtro f = filtro();
        if (f == null) return;
        btnGerar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        txtResumo.setText("Gerando relatório...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                Resultado r = new RelatorioFiscalRepository().consultar(f);
                File pdf = gerarPdf(r, usuario);
                return new Object[]{r, pdf};
            }

            @Override protected void done() {
                btnGerar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    Object[] o = get();
                    Resultado r = (Resultado) o[0];
                    File pdf = (File) o[1];
                    txtResumo.setText(resumo(r) + "\nPDF: " + pdf.getAbsolutePath());
                    txtResumo.setCaretPosition(0);
                    abrir(pdf);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    t.printStackTrace();
                    txtResumo.setText("Não foi possível gerar o relatório:\n" + t.getMessage());
                    JOptionPane.showMessageDialog(TelaRelatorioFiscal.this, "Não foi possível gerar o relatório:\n\n" + t.getMessage(),
                            "Relatório Fiscal", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Gera o PDF na pasta PASTA_NFCE/relatorios (ou na pasta do usuario). */
    public static File gerarPdf(Resultado r, String usuario) throws Exception {
        RelatorioFiscalPdf.Emitente emit = new RelatorioFiscalPdf.Emitente();
        String pastaBase = System.getProperty("user.home");
        try {
            fiscal.ConfigFiscal.carregar();
            emit.nome = nv(fiscal.ConfigFiscal.NOME_EMITENTE);
            emit.cnpj = nv(fiscal.ConfigFiscal.CNPJ_EMITENTE);
            emit.ie = nv(fiscal.ConfigFiscal.IE_EMITENTE);
            emit.ambiente = "1".equals(fiscal.ConfigFiscal.AMBIENTE) ? "PRODUÇÃO" : "HOMOLOGAÇÃO (teste)";
            if (!nv(fiscal.ConfigFiscal.PASTA_NFCE).isEmpty()) pastaBase = fiscal.ConfigFiscal.PASTA_NFCE;
        } catch (Throwable ignorado) { /* sem emitente.properties: relatorio sai sem cabecalho do emitente */ }
        File pasta = new File(pastaBase, "relatorios");
        if (!pasta.isDirectory() && !pasta.mkdirs()) pasta = new File(System.getProperty("java.io.tmpdir"));
        String nome = "RelatorioFiscal_" + r.filtro.dataInicial.format(DateTimeFormatter.BASIC_ISO_DATE)
                + "_a_" + r.filtro.dataFinal.format(DateTimeFormatter.BASIC_ISO_DATE)
                + "_" + new java.text.SimpleDateFormat("HHmmss").format(new java.util.Date()) + ".pdf";
        File destino = new File(pasta, nome);
        new RelatorioFiscalPdf().gerar(r, emit, usuario, destino);
        return destino;
    }

    private String resumo(Resultado r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Período: ").append(r.filtro.dataInicial.format(DIA)).append(" a ").append(r.filtro.dataFinal.format(DIA)).append("\n\n");
        if (r.secoes.isEmpty()) return sb.append("Nenhuma nota no período.\n").toString();
        for (Secao s : r.secoes) {
            sb.append(String.format("%-6s série %-3d  números %d a %d%n", s.documento(), s.serie, s.menorNumero, s.maiorNumero));
            linhasTotais(sb, s.totais, "   ");
        }
        sb.append("\nTOTAL GERAL\n");
        linhasTotais(sb, r.totalGeral, "   ");
        sb.append(String.format("   %-44s R$ %14s%n", "TOTAL FATURADO (autorizadas)", moeda.format(r.totalGeral.valor(Situacao.AUTORIZADA))));
        return sb.toString();
    }

    private void linhasTotais(StringBuilder sb, Totais t, String pre) {
        for (Situacao s : Situacao.values()) {
            int q = t.qtd(s);
            if (q == 0) continue;
            BigDecimal v = t.valor(s);
            sb.append(String.format("%s%-44s %6d   %s%n", pre, s.titulo, q, v.signum() == 0 ? "" : "R$ " + moeda.format(v)));
        }
    }

    // =====================================================================
    private void registrarInutilizacao() {
        JComboBox<String> cb = new JComboBox<>(new String[]{"55 - NF-e", "65 - NFC-e"});
        JTextField serie = new JTextField("1", 4);
        JTextField ini = new JTextField(9);
        JTextField fim = new JTextField(9);
        JTextField data = new JTextField(LocalDate.now().format(DIA), 10);
        JTextField prot = new JTextField(18);
        JTextField just = new JTextField(40);

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int y = 0;
        p.add(new JLabel("<html>Use para faixas inutilizadas <b>fora do sistema</b> (portal da SEFAZ, outro emissor)<br>"
                + "ou números que você inativou. Elas entram no relatório e o sistema<br>"
                + "<b>nunca mais usa</b> esses números. Notas autorizadas não são alteradas.</html>"), gbc(c, 0, y++, 2));
        p.add(new JLabel("Documento:"), gbc(c, 0, y, 1)); p.add(cb, gbc(c, 1, y++, 1));
        p.add(new JLabel("Série:"), gbc(c, 0, y, 1)); p.add(serie, gbc(c, 1, y++, 1));
        JPanel fx = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        fx.add(ini); fx.add(new JLabel("ao nº")); fx.add(fim); fx.add(new JLabel("(vazio = só um número)"));
        p.add(new JLabel("Do nº:"), gbc(c, 0, y, 1)); p.add(fx, gbc(c, 1, y++, 1));
        p.add(new JLabel("Data da inutilização:"), gbc(c, 0, y, 1)); p.add(data, gbc(c, 1, y++, 1));
        p.add(new JLabel("Protocolo SEFAZ:"), gbc(c, 0, y, 1)); p.add(prot, gbc(c, 1, y++, 1));
        p.add(new JLabel("Justificativa (mín. 15):"), gbc(c, 0, y, 1)); p.add(just, gbc(c, 1, y++, 1));

        while (true) {
            int r = JOptionPane.showConfirmDialog(this, p, "Registrar inutilização", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return;
            String modelo = String.valueOf(cb.getSelectedItem()).substring(0, 2);
            int s, a, b;
            LocalDate d;
            try {
                s = Integer.parseInt(serie.getText().trim());
                a = Integer.parseInt(ini.getText().trim());
                b = fim.getText().trim().isEmpty() ? a : Integer.parseInt(fim.getText().trim());
                d = LocalDate.parse(data.getText().trim(), DIA);
            } catch (Exception e) {
                aviso("Informe série, números e data (dd/mm/aaaa) válidos.");
                continue;
            }
            if (a <= 0 || b < a) { aviso("Faixa inválida."); continue; }
            if (just.getText().trim().length() < 15) { aviso("A justificativa precisa ter pelo menos 15 caracteres."); continue; }
            int conf = JOptionPane.showConfirmDialog(this, "Registrar como INUTILIZADOS os números " + a + (b > a ? " a " + b : "")
                            + "\n" + (modelo.equals("55") ? "NF-e" : "NFC-e") + " série " + s + "?\n\n"
                            + "O sistema não vai mais usar esses números.",
                    "Confirmar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (conf != JOptionPane.YES_OPTION) return;
            String admin = visao.AutorizacaoAdmin.autorizarSeNecessario(this, "Registrar inutilização",
                    "Registrar inutilização " + modelo + "/" + s + " nº " + a + (b > a ? " a " + b : ""));
            if (admin == null) { aviso("Não autorizado. Nada foi gravado."); return; }
            try {
                String msg = new InutilizacaoRepository().registrar(modelo, s, a, b, Timestamp.valueOf(d.atTime(12, 0)),
                        prot.getText().trim(), just.getText().trim(), "MANUAL", admin);
                JOptionPane.showMessageDialog(this, msg, "Inutilização registrada", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception e) {
                e.printStackTrace();
                JOptionPane.showMessageDialog(this, "Não foi gravado:\n\n" + e.getMessage(), "Registrar inutilização", JOptionPane.ERROR_MESSAGE);
            }
            return;
        }
    }

    private static GridBagConstraints gbc(GridBagConstraints c, int x, int y, int w) {
        c.gridx = x; c.gridy = y; c.gridwidth = w;
        return c;
    }

    private void abrir(File pdf) {
        boolean abriu = false;
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(pdf);
                abriu = true;
            }
        } catch (Exception ignorado) { }
        // Botao "Enviar por e-mail" (destinatario padrao: e-mail do contador da Configuracao de E-mail)
        email.EnvioEmail.oferecerEnvio(this, "Relatório Fiscal",
                abriu ? "Relatório gerado: " + pdf.getName() : "PDF gerado em:\n" + pdf.getAbsolutePath(),
                email.EnvioEmail.documento(email.ConfigEmail.Tipo.RELATORIO, "")
                        .descricao("Relatório Fiscal (" + pdf.getName().replaceFirst("\\.pdf$", "") + ")")
                        .anexo(pdf));
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Relatório Fiscal", JOptionPane.WARNING_MESSAGE);
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    /** Execucao isolada. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Relatório Fiscal - NF-e / NFC-e");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new TelaRelatorioFiscal(System.getProperty("user.name")));
            f.setSize(1000, 620);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
