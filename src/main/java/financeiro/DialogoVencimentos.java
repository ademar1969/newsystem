package financeiro;


import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * FI06 - Aviso de boletos / contas vencendo: contas a pagar vencidas e que vencem nos proximos N dias, e as contas
 * a receber vencidas. Abre sozinho ao entrar no sistema (uma vez por dia, se houver algo), ou pelo menu.
 */
public class DialogoVencimentos extends JDialog {

    private static final Preferences PREF = Preferences.userNodeForPackage(DialogoVencimentos.class);
    private final JSpinner spDias = new JSpinner(new SpinnerNumberModel(diasPadrao(), 0, 60, 1));
    private final DefaultTableModel mPagar = Ui.modelo("", "Vencimento", "Dias", "Fornecedor / favorecido", "Documento", "Parcela", "Valor (R$)", "Forma");
    private final DefaultTableModel mReceber = Ui.modelo("", "Vencimento", "Dias", "Cliente", "Documento", "Parcela", "Valor (R$)", "Forma");
    private final JTable tPagar = Ui.tabela(mPagar, new int[]{26, 85, 85, 250, 95, 60, 95, 100}, 2, 6);
    private final JTable tReceber = Ui.tabela(mReceber, new int[]{26, 85, 85, 250, 95, 60, 95, 100}, 2, 6);
    private final List<Titulo> pagar = new ArrayList<>(), receber = new ArrayList<>();
    private final JLabel lblResumo = new JLabel(" ");
    private final JCheckBox chkHoje = new JCheckBox("Não mostrar de novo hoje");
    private final Component pai;

    static int diasPadrao() {
        try { return PREF.getInt("dias", 5); } catch (Exception e) { return 5; }
    }

    /** Ao entrar no sistema: busca em segundo plano e so abre se houver conta a pagar vencida / vencendo (1x por dia). */
    static boolean avisoAoEntrarLigado() { return PREF.getBoolean("avisoAoEntrar", true); }
    static void avisoAoEntrarLigado(boolean b) { PREF.putBoolean("avisoAoEntrar", b); }

    public static void avisarAoEntrar(Window tp) {
        if (!avisoAoEntrarLigado()) return;
        String hoje = new SimpleDateFormat("yyyyMMdd").format(new Date());
        try {
            if (hoje.equals(PREF.get("dispensado", ""))) return;
        } catch (Exception ignorado) { }
        int dias = diasPadrao();
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception { return buscar(dias); }
            @Override protected void done() {
                try {
                    Object[] r = get();
                    @SuppressWarnings("unchecked") List<Titulo> p = (List<Titulo>) r[0];
                    if (p.isEmpty()) return;
                    DialogoVencimentos d = new DialogoVencimentos(tp, r);
                    d.setVisible(true);
                } catch (Exception ignorado) { }
            }
        }.execute();
    }

    public static void abrir(Component pai) {
        try {
            new DialogoVencimentos(pai, buscar(diasPadrao())).setVisible(true);
        } catch (Exception e) {
            Ui.erro(pai, "Avisos de vencimento", e);
        }
    }

    /** {pagar (vencidos + vencendo ate N dias), receber (vencidos)}. */
    static Object[] buscar(int dias) throws Exception {
        FinanceiroDAO dao = new FinanceiroDAO();
        Date hoje = Titulo.hoje();
        List<Titulo> p = new ArrayList<>(dao.listar(Titulo.PAGAR, hoje, hoje, "VENCIDOS", ""));
        p.addAll(dao.listar(Titulo.PAGAR, hoje, DialogoTitulo.mais(hoje, dias), "ABERTOS", ""));
        List<Titulo> r = dao.listar(Titulo.RECEBER, hoje, hoje, "VENCIDOS", "");
        return new Object[]{p, r};
    }

    private DialogoVencimentos(Component pai, Object[] dados) {
        super(SwingUtilities.getWindowAncestor(pai) != null ? SwingUtilities.getWindowAncestor(pai) : (pai instanceof Window ? (Window) pai : null),
                "Aviso de boletos e contas vencendo", ModalityType.APPLICATION_MODAL);
        this.pai = pai;
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                List<Titulo> l = t == tPagar ? pagar : receber;
                Titulo x = row < l.size() ? l.get(t.convertRowIndexToModel(row)) : null;
                setIcon(null);
                setHorizontalAlignment(col == 2 || col == 6 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (x != null) {
                    Color c = x.vencido() ? Ui.VERMELHO : x.dias() == 0 ? Ui.LARANJA : TemaPadrao.DESTAQUE;
                    if (col == 0) {
                        setText("");
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setIcon(Icones.semaforo(c));
                    }
                    if (!s && col == 2) setForeground(c);
                    else if (!s) setForeground(TemaPadrao.TEXTO);
                }
                return this;
            }
        };
        tPagar.setDefaultRenderer(Object.class, r);
        tReceber.setDefaultRenderer(Object.class, r);
        tPagar.getColumnModel().getColumn(0).setMaxWidth(30);
        tReceber.getColumnModel().getColumn(0).setMaxWidth(30);

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        topo.add(Ui.rotulo("Mostrar o que vence nos próximos"));
        ((JSpinner.DefaultEditor) spDias.getEditor()).getTextField().setColumns(2);
        topo.add(spDias);
        topo.add(Ui.rotulo("dia(s)"));
        spDias.addChangeListener(e -> {
            try { PREF.putInt("dias", (Integer) spDias.getValue()); } catch (Exception ignorado) { }
            try { preencher(buscar((Integer) spDias.getValue())); } catch (Exception ex) { Ui.erro(this, "Avisos", ex); }
        });
        JScrollPane sp1 = new JScrollPane(tPagar), sp2 = new JScrollPane(tReceber);
        sp1.setPreferredSize(new Dimension(820, 230));
        sp2.setPreferredSize(new Dimension(820, 130));
        JPanel centro = new JPanel(new BorderLayout(0, 8));
        centro.add(Ui.quadro("Contas a PAGAR vencidas e vencendo (boletos)", sp1), BorderLayout.CENTER);
        centro.add(Ui.quadro("Contas a RECEBER vencidas (cobrar)", sp2), BorderLayout.SOUTH);
        JPanel conteudo = new JPanel(new BorderLayout(0, 6));
        conteudo.add(topo, BorderLayout.NORTH);
        conteudo.add(centro, BorderLayout.CENTER);
        conteudo.add(lblResumo, BorderLayout.SOUTH);

        JButton btnPagar = Ui.icone(Ui.botaoPrincipal("Abrir contas a pagar"), Icones.Tipo.TRANSACAO);
        btnPagar.addActionListener(e -> abrirTela("FI01"));
        JButton btnReceber = Ui.botao("Abrir contas a receber", Icones.Tipo.TRANSACAO);
        btnReceber.addActionListener(e -> abrirTela("FI02"));
        JButton btnFechar = Ui.botao("Fechar", Icones.Tipo.CANCELAR);
        btnFechar.addActionListener(e -> fechar());
        JPanel bts = new JPanel(new BorderLayout());
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        esq.setOpaque(false);
        chkHoje.setOpaque(false);
        esq.add(chkHoje);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dir.setOpaque(false);
        dir.add(btnPagar);
        dir.add(btnReceber);
        dir.add(btnFechar);
        bts.add(esq, BorderLayout.WEST);
        bts.add(dir, BorderLayout.EAST);
        setContentPane(Ui.janela(conteudo, bts));
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::fechar);
        preencher(dados);
        pack();
        setLocationRelativeTo(pai);
    }

    @SuppressWarnings("unchecked")
    private void preencher(Object[] dados) {
        pagar.clear();
        pagar.addAll((List<Titulo>) dados[0]);
        receber.clear();
        receber.addAll((List<Titulo>) dados[1]);
        BigDecimal vp = BigDecimal.ZERO, vv = BigDecimal.ZERO, vh = BigDecimal.ZERO, vr = BigDecimal.ZERO;
        mPagar.setRowCount(0);
        for (Titulo t : pagar) {
            mPagar.addRow(linha(t));
            if (t.vencido()) vv = vv.add(t.saldo());
            else if (t.dias() == 0) vh = vh.add(t.saldo());
            else vp = vp.add(t.saldo());
        }
        mReceber.setRowCount(0);
        for (Titulo t : receber) {
            mReceber.addRow(linha(t));
            vr = vr.add(t.saldo());
        }
        lblResumo.setText("<html><font color='#BB0000'>● vencido a pagar <b>" + Fmt.reais(vv) + "</b></font> &nbsp;|&nbsp; <font color='#E9730C'>● vence hoje <b>"
                + Fmt.reais(vh) + "</b></font> &nbsp;|&nbsp; <font color='#0A6ED1'>● próximos dias <b>" + Fmt.reais(vp) + "</b></font> &nbsp;|&nbsp; a receber vencido <b>"
                + Fmt.reais(vr) + "</b></html>");
    }

    private static Object[] linha(Titulo t) {
        int d = t.dias();
        return new Object[]{"", Fmt.data(t.vencimento), d > 0 ? "+" + d + " atraso" : d == 0 ? "hoje" : "em " + (-d), t.pessoa, t.documento, t.parcelaTexto(),
                Fmt.moeda(t.saldo()), t.forma};
    }

    private void abrirTela(String cod) {
        fechar();
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar(cod);
    }

    private void fechar() {
        if (chkHoje.isSelected()) {
            try { PREF.put("dispensado", new SimpleDateFormat("yyyyMMdd").format(new Date())); } catch (Exception ignorado) { }
        }
        dispose();
    }
}
