package numeracao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tela do Agente de Sequencia das Notas: mostra as series, os buracos e as notas presas
 * (PENDENTE / SEM_RESPOSTA / VERIFICAR), o que o agente ja resolveu sozinho e as acoes manuais.
 */
public class TelaAgenteSequencia extends JFrame {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);
    private static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONTE_B = new Font("Segoe UI", Font.BOLD, 12);

    private final JLabel lblSituacao = new JLabel();
    private final JLabel lblResumo = new JLabel(" ");
    private final JCheckBox chkAuto = new JCheckBox("Verificar sozinho a cada");
    private final JSpinner spIntervalo = new JSpinner(new SpinnerNumberModel(15, 5, 1440, 5));
    private final JCheckBox chkCorrigir = new JCheckBox("Corrigir sozinho (consulta a SEFAZ)");
    private final JSpinner spEspera = new JSpinner(new SpinnerNumberModel(30, 10, 10080, 5));
    private final JButton btnVerificar = botao("Verificar agora", VERDE);
    private final JButton btnXml = botao("Gerar XMLs que faltam", AZUL);

    private final DefaultTableModel mSeries = modelo("Documento", "Serie", "Ultimo numero", "Maior autorizado", "Presas", "Buracos");
    private final DefaultTableModel mProblemas = modelo("Documento", "Serie", "Numero(s)", "Situacao", "Problema", "O que fazer / o que o agente viu");
    private final JTable tSeries = new JTable(mSeries);
    private final JTable tProblemas = new JTable(mProblemas);
    private final JTextArea txtLog = new JTextArea();
    private final JTextArea txtHist = new JTextArea();

    private final JButton btnReaproveitar = botao("Reaproveitar numeros", AZUL);
    private final JButton btnLiberar = botao("Liberar (conferi no portal)", AZUL);
    private final JButton btnInutilizar = botao("Inutilizar na SEFAZ", VERMELHO);
    private final JButton btnChave = botao("Copiar chave", new Color(90, 100, 115));

    private final List<AgenteSequencia.Problema> problemas = new ArrayList<>();
    private final transient Consumer<String> ouvinteLog;
    private final transient Consumer<AgenteSequencia.Relatorio> ouvinteRel;
    private final String usuario;

    public TelaAgenteSequencia() {
        super("Agente de Sequencia das Notas (NF-e / NFC-e)");
        String u;
        try { u = visao.AutorizacaoAdmin.usuarioLogado(); } catch (Throwable t) { u = null; }
        usuario = u == null || u.trim().isEmpty() ? System.getProperty("user.name") : u;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        // ---- topo
        JPanel topo = new JPanel(new BorderLayout(8, 4));
        lblSituacao.setFont(FONTE_B.deriveFont(15f));
        topo.add(lblSituacao, BorderLayout.NORTH);
        JPanel cfg = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        spIntervalo.setEditor(new JSpinner.NumberEditor(spIntervalo, "#"));
        spEspera.setEditor(new JSpinner.NumberEditor(spEspera, "#"));
        cfg.add(chkAuto);
        cfg.add(spIntervalo);
        cfg.add(new JLabel("min   "));
        cfg.add(chkCorrigir);
        cfg.add(new JLabel("   Esperar"));
        cfg.add(spEspera);
        cfg.add(new JLabel("min com a nota parada"));
        topo.add(cfg, BorderLayout.CENTER);
        JButton salvar = new JButton("Salvar configuracao");
        salvar.addActionListener(e -> salvarConfig());
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dir.add(salvar);
        dir.add(btnXml);
        dir.add(btnVerificar);
        topo.add(dir, BorderLayout.EAST);
        lblResumo.setFont(FONTE);
        topo.add(lblResumo, BorderLayout.SOUTH);
        add(topo, BorderLayout.NORTH);

        // ---- tabelas
        ajustar(tSeries, 90, 50, 110, 120, 70, 70);
        ajustar(tProblemas, 70, 45, 110, 105, 250, 560);
        tProblemas.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                if (!sel) {
                    int m = t.convertRowIndexToModel(r);
                    String tipo = m < problemas.size() ? problemas.get(m).tipo : "";
                    comp.setForeground(AgenteSequencia.Problema.AUTORIZADA_SEM_VENDA.equals(tipo) ? VERMELHO
                            : AgenteSequencia.Problema.CONFERIR.equals(tipo) || AgenteSequencia.Problema.BURACO.equals(tipo) ? LARANJA
                            : Color.DARK_GRAY);
                }
                if (comp instanceof JComponent) ((JComponent) comp).setToolTipText(v == null ? null : String.valueOf(v));
                return comp;
            }
        });
        tProblemas.getSelectionModel().addListSelectionListener(e -> habilitar());

        JScrollPane spSeries = new JScrollPane(tSeries);
        spSeries.setBorder(titulo("Series"));
        spSeries.setPreferredSize(new Dimension(100, 120));
        JPanel pProb = new JPanel(new BorderLayout(4, 4));
        pProb.setBorder(titulo("Pontos de atencao"));
        pProb.add(new JScrollPane(tProblemas), BorderLayout.CENTER);
        JPanel acoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        acoes.add(btnReaproveitar);
        acoes.add(btnLiberar);
        acoes.add(btnInutilizar);
        acoes.add(btnChave);
        JLabel dica = new JLabel("  Vermelho = existe NF-e AUTORIZADA sem venda no sistema: confira o pedido ou cancele a nota na SEFAZ.");
        dica.setFont(FONTE.deriveFont(11f));
        dica.setForeground(VERMELHO);
        acoes.add(dica);
        pProb.add(acoes, BorderLayout.SOUTH);

        txtLog.setEditable(false);
        txtLog.setFont(new Font("Consolas", Font.PLAIN, 11));
        txtHist.setEditable(false);
        txtHist.setFont(new Font("Consolas", Font.PLAIN, 11));
        JTabbedPane abas = new JTabbedPane();
        abas.addTab("O que o agente esta fazendo", new JScrollPane(txtLog));
        abas.addTab("Historico de correcoes (todos os computadores)", new JScrollPane(txtHist));
        abas.setPreferredSize(new Dimension(100, 150));

        JPanel centro = new JPanel(new BorderLayout(6, 6));
        centro.add(spSeries, BorderLayout.NORTH);
        centro.add(pProb, BorderLayout.CENTER);
        centro.add(abas, BorderLayout.SOUTH);
        add(centro, BorderLayout.CENTER);

        // ---- eventos
        btnVerificar.addActionListener(e -> verificar());
        btnXml.setToolTipText("Gera so os XMLs autorizados que nao estao na pasta xml (NF-e enviada + protocolo da SEFAZ)");
        btnXml.addActionListener(e -> gerarXmls());
        btnReaproveitar.addActionListener(e -> reaproveitar());
        btnLiberar.addActionListener(e -> liberar());
        btnInutilizar.addActionListener(e -> inutilizar());
        btnChave.addActionListener(e -> copiarChave());

        AgenteSequencia.Config c = AgenteSequencia.Config.carregar();
        chkAuto.setSelected(c.automatico);
        chkCorrigir.setSelected(c.corrigirSozinho);
        spIntervalo.setValue(c.intervaloMin);
        spEspera.setValue(c.minutosPendente);

        for (String l : AgenteSequencia.historico()) txtLog.append(l + "\n");
        ouvinteLog = l -> SwingUtilities.invokeLater(() -> {
            txtLog.append(l + "\n");
            txtLog.setCaretPosition(txtLog.getDocument().getLength());
        });
        AgenteSequencia.ouvir(ouvinteLog);
        ouvinteRel = r -> SwingUtilities.invokeLater(() -> mostrar(r));
        AgenteSequencia.ouvirRelatorio(ouvinteRel);

        atualizarSituacao();
        habilitar();
        if (AgenteSequencia.ultimoRelatorio() != null) mostrar(AgenteSequencia.ultimoRelatorio());
        setSize(1180, 680);
        setLocationRelativeTo(null);
        SwingUtilities.invokeLater(this::verificarSoDiagnostico);
    }

    public static TelaAgenteSequencia abrir() {
        TelaAgenteSequencia t = new TelaAgenteSequencia();
        t.setVisible(true);
        return t;
    }

    // ==================================================================

    private void verificarSoDiagnostico() { executar(false); }

    private void verificar() { executar(true); }

    private void executar(boolean corrigir) {
        btnVerificar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblResumo.setText(corrigir ? "Verificando e consultando a SEFAZ..." : "Conferindo a sequencia...");
        new SwingWorker<AgenteSequencia.Relatorio, Void>() {
            @Override protected AgenteSequencia.Relatorio doInBackground() throws Exception {
                return AgenteSequencia.verificar(corrigir, usuario);
            }
            @Override protected void done() {
                btnVerificar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    mostrar(get());
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    lblResumo.setText("Erro: " + AgenteSequencia.msg(c));
                    lblResumo.setForeground(VERMELHO);
                }
                carregarHistorico();
            }
        }.execute();
    }

    private void mostrar(AgenteSequencia.Relatorio r) {
        mSeries.setRowCount(0);
        for (AgenteSequencia.Serie s : r.series) {
            mSeries.addRow(new Object[]{s.documento(), s.serie, s.ultimoNumero, s.maiorAutorizado == 0 ? "-" : s.maiorAutorizado,
                    s.presas, s.buracos});
        }
        problemas.clear();
        problemas.addAll(r.problemas);
        mProblemas.setRowCount(0);
        for (AgenteSequencia.Problema p : problemas) {
            mProblemas.addRow(new Object[]{p.documento(), p.serie, p.numeros(), p.status.isEmpty() ? "(sem nota)" : p.status,
                    p.titulo(), p.detalhe});
        }
        String quando = new SimpleDateFormat("dd/MM HH:mm:ss").format(r.quando);
        String txt = "Ultima verificacao " + quando + ": " + (r.problemas.isEmpty() ? "sequencia OK, nada pendente."
                : r.problemas.size() + " ponto(s) de atencao.") + (r.acoes.isEmpty() ? "" : "  Corrigido agora: " + String.join("; ", r.acoes))
                + (r.aviso.isEmpty() ? "" : "  " + r.aviso)
                + (r.xml == null || r.xml.faltando == 0 ? "" : "  XMLs: " + r.xml.resumo());
        lblResumo.setText(txt);
        lblResumo.setToolTipText(txt);
        lblResumo.setForeground(r.temAlerta() ? VERMELHO : r.problemas.isEmpty() ? VERDE : LARANJA);
        habilitar();
    }

    /** Pede o periodo e gera so os XMLs autorizados que faltam na pasta. */
    private void gerarXmls() {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String hoje = f.format(cal.getTime());
        cal.add(java.util.Calendar.MONTH, -1);
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1);
        JTextField de = new JTextField(f.format(cal.getTime()), 10);
        JTextField ate = new JTextField(hoje, 10);
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 6));
        p.add(new JLabel("Notas emitidas de:"));
        p.add(de);
        p.add(new JLabel("ate:"));
        p.add(ate);
        JLabel info = new JLabel("<html><br>Gera <b>so</b> os XMLs autorizados que nao estao na pasta xml.<br>"
                + "Usa a NF-e enviada guardada neste computador + o protocolo consultado na SEFAZ.<br>"
                + "Rode em cada computador que emite notas.</html>");
        JPanel tudo = new JPanel(new BorderLayout());
        tudo.add(p, BorderLayout.NORTH);
        tudo.add(info, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, tudo, "Gerar XMLs que faltam", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        java.util.Date d1, d2;
        try {
            d1 = f.parse(de.getText().trim());
            d2 = f.parse(ate.getText().trim());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Data invalida. Use dd/mm/aaaa.", "Gerar XMLs", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (d2.before(d1)) { java.util.Date x = d1; d1 = d2; d2 = x; }
        final java.util.Date ini = d1, fim = d2;
        btnXml.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblResumo.setText("Conferindo os XMLs e consultando a SEFAZ...");
        new SwingWorker<AgenteSequencia.ResultadoXml, Void>() {
            @Override protected AgenteSequencia.ResultadoXml doInBackground() throws Exception {
                // primeiro junta os XMLs que ficaram em outras pastas deste computador
                try {
                    fiscal.ExportarXmlZip.ResultadoJuntar rj = fiscal.ExportarXmlZip.juntarEspalhados();
                    AgenteSequencia.log("XMLs espalhados: " + rj.resumo());
                    for (String pz : rj.pastas) AgenteSequencia.log("  " + pz);
                } catch (Exception e) {
                    AgenteSequencia.log("Nao foi possivel procurar XMLs espalhados: " + e.getMessage());
                }
                return AgenteSequencia.gerarXmlsFaltantes(ini, fim, 500, usuario);
            }
            @Override protected void done() {
                btnXml.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    AgenteSequencia.ResultadoXml r = get();
                    lblResumo.setText("XMLs: " + r.resumo());
                    lblResumo.setForeground(r.faltando == r.gerados ? VERDE : LARANJA);
                    JTextArea txt = new JTextArea(r.resumo() + (r.linhas.isEmpty() ? "" : "\n\n" + String.join("\n", r.linhas)), 14, 80);
                    txt.setEditable(false);
                    txt.setFont(new Font("Consolas", Font.PLAIN, 11));
                    JOptionPane.showMessageDialog(TelaAgenteSequencia.this, new JScrollPane(txt), "Gerar XMLs que faltam",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(TelaAgenteSequencia.this, AgenteSequencia.msg(c), "Gerar XMLs", JOptionPane.ERROR_MESSAGE);
                }
                carregarHistorico();
            }
        }.execute();
    }

    private AgenteSequencia.Problema selecionado() {
        int v = tProblemas.getSelectedRow();
        if (v < 0) return null;
        int m = tProblemas.convertRowIndexToModel(v);
        return m < problemas.size() ? problemas.get(m) : null;
    }

    private void habilitar() {
        AgenteSequencia.Problema p = selecionado();
        String t = p == null ? "" : p.tipo;
        btnReaproveitar.setEnabled(AgenteSequencia.Problema.BURACO.equals(t));
        btnLiberar.setEnabled(AgenteSequencia.Problema.CONFERIR.equals(t) || AgenteSequencia.Problema.SEM_RESPOSTA.equals(t));
        btnInutilizar.setEnabled(AgenteSequencia.Problema.BURACO.equals(t) || AgenteSequencia.Problema.CONFERIR.equals(t));
        btnChave.setEnabled(p != null && p.chave != null && !p.chave.isEmpty());
    }

    private void reaproveitar() {
        AgenteSequencia.Problema p = selecionado();
        if (p == null) return;
        if (JOptionPane.showConfirmDialog(this, "Liberar os numeros " + p.numeros() + " (" + p.documento() + " serie " + p.serie + ") "
                        + "para o sistema usar nas proximas notas?\n\n"
                        + "Use quando o numero nunca foi emitido. Se ele ja existir na SEFAZ, o sistema descarta\n"
                        + "sozinho na hora de emitir e segue para o proximo.",
                "Reaproveitar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        acao(() -> AgenteSequencia.reaproveitarBuraco(p.modelo, p.serie, p.numeroIni, p.numeroFim, usuario));
    }

    private void liberar() {
        AgenteSequencia.Problema p = selecionado();
        if (p == null) return;
        if (JOptionPane.showConfirmDialog(this, "Voce conferiu no portal da NF-e que a " + p.documento() + " " + p.numeroIni
                        + " NAO foi autorizada?\n\nO numero volta a ser usado na proxima nota.\n"
                        + "Se estiver autorizada no portal, NAO confirme.",
                "Liberar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        acao(() -> AgenteSequencia.liberar(p.idNota, usuario));
    }

    private void inutilizar() {
        AgenteSequencia.Problema p = selecionado();
        if (p == null) return;
        String just = JOptionPane.showInputDialog(this, "Inutilizar na SEFAZ a " + p.documento() + " serie " + p.serie + " numeros "
                        + p.numeros() + ".\nEsta operacao NAO pode ser desfeita.\n\nJustificativa (minimo 15 caracteres):",
                "Numeracao nao utilizada por falha no sistema");
        if (just == null) return;
        acao(() -> AgenteSequencia.inutilizar(p.modelo, p.serie, p.numeroIni, p.numeroFim, just, usuario));
    }

    private void copiarChave() {
        AgenteSequencia.Problema p = selecionado();
        if (p == null || p.chave.isEmpty()) return;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(p.chave), null);
        JOptionPane.showMessageDialog(this, "Chave copiada:\n" + p.chave + "\n\nConsulte no portal da NF-e: www.nfe.fazenda.gov.br",
                "Chave", JOptionPane.INFORMATION_MESSAGE);
    }

    private interface Acao { String executar() throws Exception; }

    private void acao(Acao a) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return a.executar(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    JOptionPane.showMessageDialog(TelaAgenteSequencia.this, get(), "Agente de Sequencia", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(TelaAgenteSequencia.this, AgenteSequencia.msg(c), "Agente de Sequencia",
                            JOptionPane.ERROR_MESSAGE);
                }
                verificarSoDiagnostico();
            }
        }.execute();
    }

    private void salvarConfig() {
        try {
            AgenteSequencia.Config c = AgenteSequencia.Config.carregar();
            c.automatico = chkAuto.isSelected();
            c.corrigirSozinho = chkCorrigir.isSelected();
            c.intervaloMin = (Integer) spIntervalo.getValue();
            c.minutosPendente = (Integer) spEspera.getValue();
            c.salvar();
            if (c.automatico) AgenteSequencia.iniciar(c); else AgenteSequencia.parar();
            atualizarSituacao();
            JOptionPane.showMessageDialog(this, "Configuracao salva.", "Agente de Sequencia", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar: " + e.getMessage(), "Agente de Sequencia", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void atualizarSituacao() {
        boolean on = AgenteSequencia.ligado();
        lblSituacao.setText(on ? "●  Agente LIGADO - verifica sozinho a cada " + AgenteSequencia.Config.carregar().intervaloMin + " min"
                : "●  Agente DESLIGADO (so verifica quando voce clicar)");
        lblSituacao.setForeground(on ? VERDE : LARANJA);
    }

    private void carregarHistorico() {
        new SwingWorker<List<String>, Void>() {
            @Override protected List<String> doInBackground() { return AgenteSequencia.historicoBanco(300); }
            @Override protected void done() {
                try {
                    txtHist.setText(String.join("\n", get()));
                    txtHist.setCaretPosition(0);
                } catch (Exception ignored) { }
            }
        }.execute();
    }

    // ==================================================================

    private static DefaultTableModel modelo(String... cols) {
        return new DefaultTableModel(cols, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    private static void ajustar(JTable t, int... larg) {
        t.setFont(FONTE);
        t.setRowHeight(22);
        t.getTableHeader().setFont(FONTE_B);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
    }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(FONTE_B);
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setMargin(new Insets(5, 12, 5, 12));
        return b;
    }

    private static TitledBorder titulo(String t) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), t,
                TitledBorder.LEFT, TitledBorder.TOP, FONTE_B, AZUL);
    }

    @Override public void dispose() {
        AgenteSequencia.pararDeOuvir(ouvinteLog);
        AgenteSequencia.pararDeOuvirRelatorio(ouvinteRel);
        super.dispose();   // fechar a tela NAO desliga o agente
    }
}
