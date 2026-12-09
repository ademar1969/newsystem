package relatoriovendas;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 1.31.0: Relatorio de Fechamento de Caixa - escolhe o dia e gera o PDF (abrir, imprimir A4 ou enviar por e-mail).
 * Mostra um resumo dos numeros do dia na tela.
 */
public class TelaFechamentoCaixa extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String usuario;
    private final JTextField txtData = new JTextField(9);
    private final JButton btnPdf = new JButton("Gerar PDF");
    private final JButton btnA4 = new JButton("Imprimir A4");
    private final JButton btnEmail;
    private final JTextArea txtResumo = new JTextArea(14, 60);
    private final JLabel lblStatus = new JLabel(" ");

    public TelaFechamentoCaixa(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel topo = new JPanel(new BorderLayout(10, 0));
        ImageIcon logo = null;
        try { logo = visao.LogoSistema.icone(40); } catch (Throwable ignorado) { }
        if (logo != null) topo.add(new JLabel(logo), BorderLayout.WEST);
        JLabel lt = new JLabel("<html><span style='font-size:13pt'><b>Relatório de Fechamento de Caixa</b></span><br>"
                + "Total do dia, crediário, subtotal à vista por forma, movimento por caixa, conferência de dinheiro, "
                + "crediário, ocorrências (cancelados), vendas por hora e indicadores.</html>");
        lt.setForeground(AZUL);
        topo.add(lt, BorderLayout.CENTER);

        txtData.setText(LocalDate.now().format(DIA));
        JButton bHoje = new JButton("Hoje"), bOntem = new JButton("Ontem"), bAnt = new JButton("◀"), bProx = new JButton("▶");
        bHoje.addActionListener(e -> txtData.setText(LocalDate.now().format(DIA)));
        bOntem.addActionListener(e -> txtData.setText(LocalDate.now().minusDays(1).format(DIA)));
        bAnt.setToolTipText("Dia anterior");
        bProx.setToolTipText("Próximo dia");
        bAnt.addActionListener(e -> mover(-1));
        bProx.addActionListener(e -> mover(1));
        btnPdf.setFont(btnPdf.getFont().deriveFont(Font.BOLD));
        btnPdf.addActionListener(e -> executar(Saida.PDF));
        btnA4.setToolTipText("Gera o PDF e manda direto para a impressora padrão do Windows");
        btnA4.addActionListener(e -> executar(Saida.A4));
        btnEmail = email.EnvioEmail.botao(() -> { executar(Saida.EMAIL); return null; });

        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.setBorder(new TitledBorder("Dia do movimento"));
        filtros.add(new JLabel("Data (dd/mm/aaaa):"));
        filtros.add(bAnt);
        filtros.add(txtData);
        filtros.add(bProx);
        filtros.add(bHoje);
        filtros.add(bOntem);
        filtros.add(Box.createHorizontalStrut(14));
        filtros.add(btnPdf);
        filtros.add(btnA4);
        filtros.add(btnEmail);
        txtData.addActionListener(e -> executar(Saida.PDF));

        JPanel norte = new JPanel(new BorderLayout(4, 6));
        norte.add(topo, BorderLayout.NORTH);
        norte.add(filtros, BorderLayout.CENTER);
        add(norte, BorderLayout.NORTH);

        txtResumo.setEditable(false);
        txtResumo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        txtResumo.setText("Escolha o dia e clique em \"Gerar PDF\", \"Imprimir A4\" ou \"Enviar por e-mail\".\n\n"
                + "Vendas canceladas não entram nos totais (aparecem em Ocorrências do dia).\n"
                + "Crediário = venda marcada como crediário. Sem caixa = vendas do App de Vendas.");
        JScrollPane sp = new JScrollPane(txtResumo);
        sp.setBorder(new TitledBorder("Resumo do dia"));
        add(sp, BorderLayout.CENTER);
        add(lblStatus, BorderLayout.SOUTH);
    }

    private void mover(int dias) {
        try {
            txtData.setText(LocalDate.parse(txtData.getText().trim(), DIA).plusDays(dias).format(DIA));
        } catch (DateTimeParseException e) {
            txtData.setText(LocalDate.now().format(DIA));
        }
    }

    private enum Saida { PDF, A4, EMAIL }

    private void executar(Saida saida) {
        final LocalDate dia;
        try {
            dia = LocalDate.parse(txtData.getText().trim(), DIA);
        } catch (DateTimeParseException e) {
            JOptionPane.showMessageDialog(this, "Data inválida. Use dd/mm/aaaa.", "Fechamento de Caixa", JOptionPane.WARNING_MESSAGE);
            return;
        }
        botoes(false);
        lblStatus.setText("Consultando o movimento de " + dia.format(DIA) + "...");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                FechamentoCaixaPdf.Dados d = FechamentoCaixaRepository.carregar(dia, usuario);
                File pdf = FechamentoCaixaRepository.gravar(d);
                return new Object[]{d, pdf};
            }

            @Override protected void done() {
                botoes(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    Object[] o = get();
                    FechamentoCaixaPdf.Dados d = (FechamentoCaixaPdf.Dados) o[0];
                    File pdf = (File) o[1];
                    txtResumo.setText(resumo(d));
                    txtResumo.setCaretPosition(0);
                    lblStatus.setText("PDF: " + pdf.getAbsolutePath());
                    if (saida == Saida.PDF) abrir(pdf);
                    if (saida == Saida.A4) imprimir(pdf);
                    if (saida == Saida.EMAIL) {
                        email.EnvioEmail.abrir(TelaFechamentoCaixa.this, email.EnvioEmail.documento(email.ConfigEmail.Tipo.RELATORIO, "")
                                .descricao("Fechamento de Caixa - " + dia.format(DIA))
                                .anexo(pdf));
                    }
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    t.printStackTrace();
                    lblStatus.setText("Erro: " + t.getMessage());
                    JOptionPane.showMessageDialog(TelaFechamentoCaixa.this, "Não foi possível gerar o relatório:\n\n" + t.getMessage(),
                            "Fechamento de Caixa", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Resumo em texto (mesmas contas do PDF). */
    static String resumo(FechamentoCaixaPdf.Dados d) {
        BigDecimal total = BigDecimal.ZERO, cred = BigDecimal.ZERO, vista = BigDecimal.ZERO;
        int qt = 0, qc = 0, qv = 0;
        java.util.Map<String, BigDecimal> formas = new java.util.LinkedHashMap<>();
        for (FechamentoCaixaPdf.Venda v : d.vendas) {
            String k = FechamentoCaixaPdf.classificar(v.forma, v.crediario);
            total = total.add(v.valor);
            qt++;
            if (FechamentoCaixaPdf.CREDIARIO.equals(k)) { cred = cred.add(v.valor); qc++; continue; }
            vista = vista.add(v.valor);
            qv++;
            formas.put(k, formas.getOrDefault(k, BigDecimal.ZERO).add(v.valor));
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Movimento de ").append(d.data.format(DIA)).append("\n\n");
        sb.append(String.format("%-40s %5d %18s%n", "Total das vendas do dia", qt, FechamentoCaixaPdf.rs(total)));
        sb.append(String.format("%-40s %5d %18s%n", "(-) Vendas no crediário", qc, FechamentoCaixaPdf.rs(cred)));
        sb.append(String.format("%-40s %5d %18s%n", "SUBTOTAL RECEBIDO À VISTA", qv, FechamentoCaixaPdf.rs(vista)));
        sb.append('\n');
        for (java.util.Map.Entry<String, BigDecimal> e : formas.entrySet()) {
            sb.append(String.format("   %-37s %24s%n", e.getKey(), FechamentoCaixaPdf.rs(e.getValue())));
        }
        sb.append('\n').append("Pedidos cancelados no dia: ").append(d.canceladosQtd)
                .append(d.canceladosQtd == 0 ? "" : " (" + FechamentoCaixaPdf.rs(d.canceladosValor) + ")").append('\n');
        if (d.nfeAtivas != null) sb.append("NF-e (modelo 55) autorizadas no dia: ").append(d.nfeAtivas).append('\n');
        for (FechamentoCaixaPdf.Ocorrencia o : d.ocorrencias) sb.append("\n").append(o.titulo).append("\n   ").append(o.texto).append('\n');
        return sb.toString();
    }

    private void botoes(boolean on) {
        btnPdf.setEnabled(on);
        btnA4.setEnabled(on);
        btnEmail.setEnabled(on);
    }

    private void imprimir(File pdf) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.PRINT)) {
                Desktop.getDesktop().print(pdf);
                lblStatus.setText("Enviado para a impressora padrão (A4)   |   PDF: " + pdf.getAbsolutePath());
                return;
            }
        } catch (Exception ignorado) { }
        abrir(pdf);
    }

    private void abrir(File pdf) {
        try {
            if (Desktop.isDesktopSupported()) { Desktop.getDesktop().open(pdf); return; }
        } catch (Exception ignorado) { }
        JOptionPane.showMessageDialog(this, "PDF gerado em:\n" + pdf.getAbsolutePath(), "Fechamento de Caixa", JOptionPane.INFORMATION_MESSAGE);
    }
}
