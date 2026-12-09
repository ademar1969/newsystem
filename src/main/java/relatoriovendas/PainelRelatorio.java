package relatoriovendas;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Tela padrao dos relatorios novos: periodo, Sintetico / Analitico, filtros do relatorio
 * e os botoes TELA, PDF e E-MAIL. A subclasse so monta o RelatorioTabela.
 */
public abstract class PainelRelatorio extends JPanel {

    protected static final Color AZUL = new Color(10, 42, 74);
    protected static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    protected final String usuario;
    protected final JTextField txtIni = new JTextField(9);
    protected final JTextField txtFim = new JTextField(9);
    protected final JRadioButton rbSintetico = new JRadioButton("Sintético (resumo por produto)", true);
    protected final JRadioButton rbAnalitico = new JRadioButton("Analítico (detalhado)");
    private final JButton btnTela = new JButton("Visualizar na tela (F5)");
    private final JButton btnPdf = new JButton("Gerar PDF");
    private final JButton btnA4 = new JButton("Imprimir A4");
    private final JButton btnTermica = new JButton("Imprimir na térmica");
    private final JButton btnEmail;
    private final Modelo modelo = new Modelo();
    private final JTable tabela = new JTable(modelo);
    private final JTextArea txtResumo = new JTextArea(5, 40);
    private final JLabel lblStatus = new JLabel(" ");

    protected PainelRelatorio(String usuario, String titulo, String descricao) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel topo = new JPanel(new BorderLayout(10, 0));
        ImageIcon logo = null;
        try { logo = visao.LogoSistema.icone(40); } catch (Throwable ignorado) { }
        if (logo != null) topo.add(new JLabel(logo), BorderLayout.WEST);
        JLabel lt = new JLabel("<html><span style='font-size:13pt'><b>" + titulo + "</b></span><br>" + descricao + "</html>");
        lt.setForeground(AZUL);
        topo.add(lt, BorderLayout.CENTER);

        LocalDate hoje = LocalDate.now();
        txtIni.setText(hoje.withDayOfMonth(1).format(DIA));
        txtFim.setText(hoje.format(DIA));
        ButtonGroup g = new ButtonGroup();
        g.add(rbSintetico);
        g.add(rbAnalitico);

        JPanel filtros = new JPanel(new GridBagLayout());
        filtros.setBorder(new TitledBorder("Filtros"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 6, 3, 6);
        c.anchor = GridBagConstraints.WEST;
        JPanel periodo = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        periodo.add(txtIni);
        periodo.add(new JLabel("até"));
        periodo.add(txtFim);
        JButton bMes = new JButton("Mês atual"), bAnt = new JButton("Mês anterior");
        bMes.addActionListener(e -> { txtIni.setText(LocalDate.now().withDayOfMonth(1).format(DIA)); txtFim.setText(LocalDate.now().format(DIA)); });
        bAnt.addActionListener(e -> {
            LocalDate p = LocalDate.now().minusMonths(1).withDayOfMonth(1);
            txtIni.setText(p.format(DIA));
            txtFim.setText(p.withDayOfMonth(p.lengthOfMonth()).format(DIA));
        });
        periodo.add(bMes);
        periodo.add(bAnt);
        c.gridx = 0; c.gridy = 0; filtros.add(new JLabel("Período (dd/mm/aaaa):"), c);
        c.gridx = 1; filtros.add(periodo, c);
        JPanel tipo = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tipo.add(rbSintetico);
        tipo.add(rbAnalitico);
        c.gridx = 0; c.gridy = 1; filtros.add(new JLabel("Tipo:"), c);
        c.gridx = 1; filtros.add(tipo, c);
        int linha = montarFiltros(filtros, c, 2);

        btnTela.setFont(btnTela.getFont().deriveFont(Font.BOLD));
        btnPdf.setFont(btnPdf.getFont().deriveFont(Font.BOLD));
        btnTela.addActionListener(e -> executar(Saida.TELA));
        btnPdf.addActionListener(e -> executar(Saida.PDF));
        btnA4.setToolTipText("Gera o PDF (folha A4) e manda direto para a impressora padrão do Windows");
        btnA4.addActionListener(e -> executar(Saida.A4));
        btnTermica.setToolTipText("Imprime o relatório na impressora térmica (bobina)");
        btnTermica.addActionListener(e -> executar(Saida.TERMICA));
        btnEmail = email.EnvioEmail.botao(() -> { executar(Saida.EMAIL); return null; });
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        bts.add(btnTela);
        bts.add(btnA4);
        bts.add(btnPdf);
        bts.add(btnEmail);
        bts.add(btnTermica);
        botoesExtras(bts);
        c.gridx = 1; c.gridy = linha; c.insets = new Insets(8, 6, 4, 6); filtros.add(bts, c);

        JPanel norte = new JPanel(new BorderLayout(4, 6));
        norte.add(topo, BorderLayout.NORTH);
        norte.add(filtros, BorderLayout.CENTER);
        add(norte, BorderLayout.NORTH);

        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        tabela.setRowHeight(20);
        tabela.setFillsViewportHeight(true);
        tabela.setDefaultRenderer(Object.class, new Renderer());
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() != 2 || modelo.r == null) return;
                int v = tabela.rowAtPoint(e.getPoint());
                if (v < 0 || v >= modelo.r.linhas.size()) return;
                RelatorioTabela.Linha l = modelo.r.linhas.get(v);
                if (l.chave != null && !l.chave.isEmpty()) aoDuploClique(l);
            }
        });
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(new TitledBorder("Relatório"));

        txtResumo.setEditable(false);
        txtResumo.setLineWrap(true);
        txtResumo.setWrapStyleWord(true);
        txtResumo.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        txtResumo.setText("Escolha os filtros e clique em \"Visualizar na tela\", \"Imprimir A4\", \"Gerar PDF\", \"Enviar por e-mail\" ou \"Imprimir na térmica\".");
        JScrollPane spr = new JScrollPane(txtResumo);
        spr.setBorder(new TitledBorder("Resumo"));
        spr.setPreferredSize(new Dimension(100, 130));

        JPanel centro = new JPanel(new BorderLayout(4, 4));
        centro.add(sp, BorderLayout.CENTER);
        centro.add(spr, BorderLayout.SOUTH);
        add(centro, BorderLayout.CENTER);
        add(lblStatus, BorderLayout.SOUTH);

        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "tela");
        getActionMap().put("tela", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { executar(Saida.TELA); }
        });
    }

    /** Acrescenta os filtros proprios a partir da linha indicada; devolve a proxima linha livre. */
    protected abstract int montarFiltros(JPanel p, GridBagConstraints c, int linha);

    /** Monta o relatorio (roda fora da tela). */
    protected abstract RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception;

    /** Botoes a mais na linha dos botoes (ex.: "Abrir rota no mapa"). Padrao: nenhum. */
    protected void botoesExtras(JPanel bts) { }

    /** Duplo clique numa linha com chave (ex.: cliente). Padrao: nada. */
    protected void aoDuploClique(RelatorioTabela.Linha linha) { }

    /** Refaz o relatorio na tela com os filtros atuais (como F5). */
    protected void visualizar() { executar(Saida.TELA); }

    /** Validacao dos filtros proprios (null = ok). Roda na tela, antes de consultar. */
    protected String validar() { return null; }

    // =====================================================================
    private enum Saida { TELA, PDF, EMAIL, A4, TERMICA }

    private void executar(Saida saida) {
        final LocalDate ini, fim;
        try {
            ini = LocalDate.parse(txtIni.getText().trim(), DIA);
            fim = LocalDate.parse(txtFim.getText().trim(), DIA);
        } catch (DateTimeParseException e) {
            aviso("Data inválida. Use dd/mm/aaaa.");
            return;
        }
        if (fim.isBefore(ini)) { aviso("A data final é anterior à data inicial."); return; }
        String erro = validar();
        if (erro != null) { aviso(erro); return; }
        final boolean analitico = rbAnalitico.isSelected();
        botoes(false);
        lblStatus.setText("Consultando...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                RelatorioTabela r = montar(ini, fim, analitico);
                File pdf = saida == Saida.TELA || saida == Saida.TERMICA ? null : RelatorioTabelaPdf.gerar(r, usuario);
                return new Object[]{r, pdf};
            }

            @Override protected void done() {
                botoes(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    Object[] o = get();
                    RelatorioTabela r = (RelatorioTabela) o[0];
                    File pdf = (File) o[1];
                    mostrar(r);
                    lblStatus.setText(r.linhas.size() + " linha(s)" + (pdf == null ? "" : "   |   PDF: " + pdf.getAbsolutePath()));
                    if (saida == Saida.PDF) abrirPdf(pdf);
                    if (saida == Saida.A4) imprimirA4(pdf);
                    if (saida == Saida.TERMICA) {
                        int col = Math.max(32, termica.ConfigTermica.carregar().colunas);
                        termica.ImpressoraTermica.imprimirLinhas(PainelRelatorio.this, RelatorioTermica.linhas(r, col, usuario), r.titulo);
                    }
                    if (saida == Saida.EMAIL) {
                        email.EnvioEmail.abrir(PainelRelatorio.this, email.EnvioEmail.documento(email.ConfigEmail.Tipo.RELATORIO, "")
                                .descricao(r.titulo + " - " + ini.format(DIA) + " a " + fim.format(DIA))
                                .anexo(pdf));
                    }
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    t.printStackTrace();
                    lblStatus.setText("Erro: " + t.getMessage());
                    JOptionPane.showMessageDialog(PainelRelatorio.this, "Não foi possível gerar o relatório:\n\n" + t.getMessage(),
                            "Relatório", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    }

    private void botoes(boolean on) {
        btnTela.setEnabled(on);
        btnPdf.setEnabled(on);
        btnA4.setEnabled(on);
        btnTermica.setEnabled(on);
        btnEmail.setEnabled(on);
    }

    private void mostrar(RelatorioTabela r) {
        modelo.r = r;
        modelo.fireTableStructureChanged();
        float soma = 0;
        for (RelatorioTabela.Coluna col : r.colunas) soma += col.largura;
        int total = Math.max(800, tabela.getParent() == null ? 1000 : tabela.getParent().getWidth());
        for (int i = 0; i < r.colunas.size(); i++) {
            TableColumn tc = tabela.getColumnModel().getColumn(i);
            tc.setPreferredWidth(Math.max(40, Math.round(total * r.colunas.get(i).largura / soma)));
        }
        StringBuilder sb = new StringBuilder();
        for (String[] kv : r.resumo) {
            String rot = kv[0].startsWith("=") ? kv[0].substring(1).trim() : kv[0];
            sb.append(String.format("%-52s %20s%n", rot, kv[1]));
        }
        for (String n : r.notas) sb.append("\n").append(n);
        txtResumo.setFont(new Font(Font.MONOSPACED, r.notas.isEmpty() ? Font.BOLD : Font.PLAIN, 12));
        txtResumo.setText(sb.length() == 0 ? "-" : sb.toString());
        txtResumo.setCaretPosition(0);
    }

    /** A4: imprime o PDF pela impressora padrao do Windows (sem abrir); se nao der, abre o PDF para imprimir. */
    private void imprimirA4(File pdf) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.PRINT)) {
                Desktop.getDesktop().print(pdf);
                lblStatus.setText("Enviado para a impressora padrão (A4)   |   PDF: " + pdf.getAbsolutePath());
                return;
            }
        } catch (Exception ignorado) { /* sem programa associado para imprimir PDF */ }
        abrirPdf(pdf);
    }

    private void abrirPdf(File pdf) {
        try {
            if (Desktop.isDesktopSupported()) { Desktop.getDesktop().open(pdf); return; }
        } catch (Exception ignorado) { }
        JOptionPane.showMessageDialog(this, "PDF gerado em:\n" + pdf.getAbsolutePath(), "Relatório", JOptionPane.INFORMATION_MESSAGE);
    }

    protected void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Relatório", JOptionPane.WARNING_MESSAGE);
    }

    // =====================================================================
    private static class Modelo extends AbstractTableModel {
        RelatorioTabela r;

        @Override public int getRowCount() { return r == null ? 0 : r.linhas.size(); }
        @Override public int getColumnCount() { return r == null ? 0 : r.colunas.size(); }
        @Override public String getColumnName(int c) { return r.colunas.get(c).titulo; }
        @Override public Object getValueAt(int l, int c) {
            RelatorioTabela.Linha ln = r.linhas.get(l);
            if (ln.tipo != RelatorioTabela.Tipo.GRUPO) return ln.celulas[c];
            // na tela a linha de grupo nao junta colunas: o texto vai na coluna de texto mais larga
            return c == colunaGrupo() ? ln.celulas[0] : "";
        }

        int colunaGrupo() {
            int melhor = 0;
            float larg = -1;
            for (int i = 0; i < r.colunas.size(); i++) {
                RelatorioTabela.Coluna col = r.colunas.get(i);
                if (!col.direita && col.largura > larg) { larg = col.largura; melhor = i; }
            }
            return melhor;
        }
        @Override public boolean isCellEditable(int l, int c) { return false; }
    }

    private class Renderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int l, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, l, c);
            RelatorioTabela.Linha ln = modelo.r.linhas.get(l);
            setHorizontalAlignment(modelo.r.colunas.get(c).direita && ln.tipo != RelatorioTabela.Tipo.GRUPO ? RIGHT : LEFT);
            setFont(t.getFont().deriveFont(ln.tipo == RelatorioTabela.Tipo.NORMAL && !ln.alerta ? Font.PLAIN : Font.BOLD));
            if (!sel) {
                switch (ln.tipo) {
                    case GRUPO: setBackground(new Color(220, 230, 245)); setForeground(AZUL); break;
                    case SUBTOTAL: setBackground(new Color(240, 240, 240)); setForeground(Color.BLACK); break;
                    case TOTAL: setBackground(AZUL); setForeground(Color.WHITE); break;
                    default:
                        setBackground(l % 2 == 0 ? Color.WHITE : new Color(248, 249, 251));
                        setForeground(ln.alerta ? new Color(170, 20, 20) : Color.BLACK);
                }
            }
            return this;
        }
    }
}
