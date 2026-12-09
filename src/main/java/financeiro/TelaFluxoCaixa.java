package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * FI03 - Fluxo de caixa por dia: o que esta previsto (saldo dos titulos em aberto pelo vencimento)
 * e o que ja foi realizado (pagamentos e recebimentos), com saldo do dia e acumulado.
 * A primeira linha traz o que esta EM ATRASO (vencido antes do periodo e ainda em aberto).
 */
public class TelaFluxoCaixa extends JPanel {

    private final FinanceiroDAO dao = new FinanceiroDAO();
    private final JTextField txtDe = new JTextField(8);
    private final JTextField txtAte = new JTextField(8);
    private final JTextField txtSaldo = new JTextField(10);
    private final JCheckBox chkAtraso = new JCheckBox("Somar os atrasados no saldo", true);
    private final DefaultTableModel modelo = Ui.modelo("Dia", "A receber (previsto)", "A pagar (previsto)", "Recebido", "Pago", "Saldo do dia", "Saldo acumulado");
    private final JTable tabela = Ui.tabela(modelo, new int[]{150, 140, 140, 120, 120, 130, 140});
    private final JLabel lblTotais = new JLabel(" ");
    private final List<Object[]> linhas = new ArrayList<>();
    private BigDecimal[] totais = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};

    // ---------- graficos
    private final JComboBox<String> cbAgrupar = new JComboBox<>(new String[]{"Automático", "Por dia", "Por semana", "Por mês"});
    private final GraficoBarras grEntSai = new GraficoBarras();
    private final GraficoBarras grSaldo = new GraficoBarras();
    private final GraficoBarras grPagar = new GraficoBarras();
    private final GraficoBarras grReceber = new GraficoBarras();
    private final JTabbedPane abasVis = new JTabbedPane();
    private FinanceiroDAO.Fluxo ultimo;
    private Map<String, BigDecimal> catPagar = new LinkedHashMap<>(), catReceber = new LinkedHashMap<>();
    private BigDecimal ultimoSaldoIni = BigDecimal.ZERO;
    private boolean ultimoAtraso;
    private String agrupadoTexto = "";

    public TelaFluxoCaixa() {
        super(new BorderLayout(0, 0));
        Date hoje = Titulo.hoje();
        txtDe.setText(Fmt.data(hoje));
        txtAte.setText(Fmt.data(DialogoTitulo.mais(hoje, 30)));
        String s = "0,00";
        try {
            s = Preferences.userNodeForPackage(TelaFluxoCaixa.class).get("saldoInicial", "0,00");
        } catch (Exception ignorado) { }
        txtSaldo.setText(s);
        txtSaldo.setToolTipText("Saldo em caixa / banco no início do período (fica gravado neste computador)");

        JPanel sel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        sel.setOpaque(false);
        sel.add(Ui.rotulo("Período de"));
        sel.add(txtDe);
        sel.add(Ui.rotulo("até"));
        sel.add(txtAte);
        sel.add(AtalhosPeriodo.botoes(txtDe, txtAte, this::consultar));
        sel.add(Box.createHorizontalStrut(6));
        sel.add(Ui.rotulo("Saldo inicial (R$)"));
        sel.add(txtSaldo);
        chkAtraso.setOpaque(false);
        chkAtraso.setToolTipText("Considera que os títulos vencidos e não quitados serão pagos/recebidos no primeiro dia");
        sel.add(chkAtraso);
        JButton btn = Ui.icone(Ui.botaoPrincipal("Executar  F8"), Icones.Tipo.EXECUTAR);
        btn.addActionListener(e -> consultar());
        txtSaldo.addActionListener(e -> consultar());
        chkAtraso.addActionListener(e -> consultar());
        sel.add(btn);
        JPanel criterios = Ui.grupo("Critérios de seleção", sel);
        criterios.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(6, 8, 6, 8), criterios.getBorder()));

        JToolBar barra = Ui.barraAplicacao();
        barra.add(Ui.botaoBarra("Contas a pagar", Icones.Tipo.TRANSACAO, () -> abrirTela("FI01")));
        barra.add(Ui.botaoBarra("Contas a receber", Icones.Tipo.TRANSACAO, () -> abrirTela("FI02")));
        barra.addSeparator();
        barra.add(Ui.botaoBarra("Imprimir tabela", Icones.Tipo.PDF, this::imprimir));
        barra.add(Ui.botaoBarra("Relatório de gráficos (PDF)", Icones.Tipo.PDF, this::imprimirGraficos));
        barra.addSeparator();
        barra.add(Ui.rotulo(" Gráficos:"));
        cbAgrupar.setMaximumSize(cbAgrupar.getPreferredSize());
        cbAgrupar.setFocusable(false);
        cbAgrupar.addActionListener(e -> montarGraficos());
        barra.add(cbAgrupar);

        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                int mc = t.convertColumnIndexToModel(col);
                Object m = v instanceof BigDecimal ? Fmt.moeda((BigDecimal) v) : v;
                super.getTableCellRendererComponent(t, m, s, f, row, col);
                setHorizontalAlignment(mc == 0 ? SwingConstants.LEFT : SwingConstants.RIGHT);
                int i = t.convertRowIndexToModel(row);
                boolean especial = i < linhas.size() && linhas.get(i)[7] != null;
                if (!s) {
                    Color c = TemaPadrao.TEXTO;
                    if (v instanceof BigDecimal && ((BigDecimal) v).signum() != 0) {
                        if (mc == 1 || mc == 3) c = Ui.VERDE;
                        else if (mc == 2 || mc == 4) c = Ui.VERMELHO;
                        else c = ((BigDecimal) v).signum() < 0 ? Ui.VERMELHO : Ui.AZUL;
                    }
                    if (especial && mc == 0) c = Ui.VERMELHO;
                    setForeground(c);
                }
                setFont(getFont().deriveFont(mc == 6 || especial ? Font.BOLD : Font.PLAIN));
                return this;
            }
        };
        tabela.setDefaultRenderer(Object.class, r);
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, TemaPadrao.BORDA));
        JPanel norte = new JPanel(new BorderLayout());
        norte.add(criterios, BorderLayout.NORTH);
        norte.add(barra, BorderLayout.SOUTH);
        lblTotais.setBorder(new EmptyBorder(5, 10, 5, 10));
        JPanel graf = new JPanel(new GridBagLayout());
        graf.setBackground(Color.WHITE);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(4, 4, 4, 4);
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 2; gc.weightx = 1; gc.weighty = 1.1;
        graf.add(moldura(grEntSai), gc);
        gc.gridy = 1; gc.gridwidth = 1; gc.weightx = 0.5; gc.weighty = 1;
        graf.add(moldura(grSaldo), gc);
        gc.gridx = 1;
        graf.add(moldura(grPagar), gc);
        gc.gridx = 0; gc.gridy = 2; gc.gridwidth = 2; gc.weighty = 0.8;
        graf.add(moldura(grReceber), gc);
        abasVis.addTab("Tabela por dia", sp);
        abasVis.addTab("Gráficos de barras", new JScrollPane(graf));
        add(norte, BorderLayout.NORTH);
        add(abasVis, BorderLayout.CENTER);
        add(lblTotais, BorderLayout.SOUTH);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::consultar);
        consultar();
    }

    private void abrirTela(String cod) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar(cod);
    }

    private void consultar() {
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        BigDecimal saldo = Fmt.ler(txtSaldo.getText().trim().isEmpty() ? "0" : txtSaldo.getText());
        if (de == null || ate == null || ate.before(de)) {
            Ui.aviso(this, "Período inválido (dd/mm/aaaa).");
            return;
        }
        if (saldo == null) {
            Ui.aviso(this, "Saldo inicial inválido.");
            return;
        }
        try {
            Preferences.userNodeForPackage(TelaFluxoCaixa.class).put("saldoInicial", Fmt.moeda(saldo));
        } catch (Exception ignorado) { }
        boolean atraso = chkAtraso.isSelected();
        Ui.segundoPlano(this, () -> new Object[]{dao.fluxo(de, ate), dao.porCategoria(Titulo.PAGAR, de, ate), dao.porCategoria(Titulo.RECEBER, de, ate)}, (Object[] r) -> {
            @SuppressWarnings("unchecked") Map<String, BigDecimal> p = (Map<String, BigDecimal>) r[1];
            @SuppressWarnings("unchecked") Map<String, BigDecimal> rc = (Map<String, BigDecimal>) r[2];
            catPagar = p;
            catReceber = rc;
            mostrar((FinanceiroDAO.Fluxo) r[0], saldo, atraso);
        }, "Erro ao montar o fluxo de caixa");
    }

    void mostrar(FinanceiroDAO.Fluxo f, BigDecimal saldoInicial, boolean somarAtraso) {
        ultimo = f;
        ultimoSaldoIni = saldoInicial;
        ultimoAtraso = somarAtraso;
        SwingUtilities.invokeLater(this::montarGraficos);
        linhas.clear();
        modelo.setRowCount(0);
        BigDecimal acum = saldoInicial, entradas = BigDecimal.ZERO, saidas = BigDecimal.ZERO;
        linhas.add(new Object[]{"Saldo inicial", null, null, null, null, null, saldoInicial, null});
        if (f.atrasadoReceber.signum() != 0 || f.atrasadoPagar.signum() != 0) {
            BigDecimal dia = f.atrasadoReceber.subtract(f.atrasadoPagar);
            if (somarAtraso) {
                acum = acum.add(dia);
                entradas = entradas.add(f.atrasadoReceber);
                saidas = saidas.add(f.atrasadoPagar);
            }
            linhas.add(new Object[]{"Em atraso", f.atrasadoReceber, f.atrasadoPagar, null, null, dia, somarAtraso ? acum : null, "X"});
        }
        java.text.SimpleDateFormat sem = new java.text.SimpleDateFormat("EEE", new java.util.Locale("pt", "BR"));
        for (FinanceiroDAO.DiaFluxo d : f.dias) {
            BigDecimal sd = d.saldoDia();
            acum = acum.add(sd);
            entradas = entradas.add(d.aReceber).add(d.recebido);
            saidas = saidas.add(d.aPagar).add(d.pago);
            linhas.add(new Object[]{Fmt.data(d.data) + "  " + sem.format(d.data), d.aReceber, d.aPagar, d.recebido, d.pago, sd, acum, null});
        }
        for (Object[] o : linhas) {
            Object[] v = new Object[7];
            System.arraycopy(o, 0, v, 0, 7);
            for (int i = 1; i < 7; i++) if (v[i] instanceof BigDecimal && ((BigDecimal) v[i]).signum() == 0 && i < 6) v[i] = "";
            modelo.addRow(v);
        }
        totais = new BigDecimal[]{entradas, saidas, acum};
        String corFinal = acum.signum() < 0 ? "#BB0000" : "#0A6ED1";
        lblTotais.setText("<html>Entradas <font color='#107E3E'><b>" + Fmt.reais(entradas) + "</b></font> &nbsp;|&nbsp; Saídas <font color='#BB0000'><b>"
                + Fmt.reais(saidas) + "</b></font> &nbsp;|&nbsp; Saldo final previsto <font color='" + corFinal + "'><b>" + Fmt.reais(acum) + "</b></font>"
                + (acum.signum() < 0 ? " &nbsp; <font color='#BB0000'>⚠ caixa negativo no período</font>" : "") + "</html>");
    }

    private static JComponent moldura(GraficoBarras g) {
        g.setBorder(BorderFactory.createLineBorder(TemaPadrao.BORDA));
        g.setPreferredSize(new Dimension(560, 260));
        return g;
    }

    /** Agrupa os dias (dia / semana / mes) e monta os 4 graficos. */
    void montarGraficos() {
        if (ultimo == null) return;
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        long dias = de == null || ate == null ? 0 : (ate.getTime() - de.getTime()) / 86_400_000L;
        int modo = cbAgrupar.getSelectedIndex();
        if (modo == 0) modo = dias <= 31 ? 1 : dias <= 120 ? 2 : 3;
        agrupadoTexto = modo == 1 ? "por dia" : modo == 2 ? "por semana" : "por mês";
        java.text.SimpleDateFormat fd = new java.text.SimpleDateFormat("dd/MM"), fm = new java.text.SimpleDateFormat("MMM/yy", new java.util.Locale("pt", "BR"));
        Map<String, double[]> b = new LinkedHashMap<>();      // rotulo -> {entradas, saidas, saldo acumulado no fim}
        double acum = ultimoSaldoIni.doubleValue();
        if (ultimo.atrasadoReceber.signum() != 0 || ultimo.atrasadoPagar.signum() != 0) {
            if (ultimoAtraso) acum += ultimo.atrasadoReceber.subtract(ultimo.atrasadoPagar).doubleValue();
            b.put("Atraso", new double[]{ultimo.atrasadoReceber.doubleValue(), ultimo.atrasadoPagar.doubleValue(), acum});
        }
        // todos os periodos do intervalo aparecem (mesmo sem movimento), para o eixo do tempo ficar continuo
        java.util.Calendar c = java.util.Calendar.getInstance();
        if (de != null && ate != null) {
            c.setTime(de);
            while (!c.getTime().after(ate)) {
                b.putIfAbsent(rotulo(c.getTime(), modo, fd, fm), new double[]{0, 0, Double.NaN});
                c.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
        }
        for (FinanceiroDAO.DiaFluxo d : ultimo.dias) {
            double[] v = b.computeIfAbsent(rotulo(d.data, modo, fd, fm), k -> new double[]{0, 0, Double.NaN});
            v[0] += d.aReceber.add(d.recebido).doubleValue();
            v[1] += d.aPagar.add(d.pago).doubleValue();
        }
        String[] cat = b.keySet().toArray(new String[0]);
        double[] ent = new double[cat.length], sai = new double[cat.length], sal = new double[cat.length];
        double corrente = ultimoSaldoIni.doubleValue();
        for (int i = 0; i < cat.length; i++) {
            double[] v = b.get(cat[i]);
            ent[i] = v[0];
            sai[i] = v[1];
            if ("Atraso".equals(cat[i])) corrente = v[2];
            else corrente += v[0] - v[1];
            sal[i] = Math.round(corrente * 100) / 100.0;
        }
        String per = txtDe.getText() + " a " + txtAte.getText();
        grEntSai.dados("Entradas x saídas " + agrupadoTexto, per + " - previsto + realizado", cat, false,
                new GraficoBarras.Serie("Entradas (a receber + recebido)", GraficoBarras.AZUL, ent),
                new GraficoBarras.Serie("Saídas (a pagar + pago)", GraficoBarras.LARANJA, sai));
        grSaldo.dados("Saldo acumulado " + agrupadoTexto, "a partir do saldo inicial " + Fmt.reais(ultimoSaldoIni), cat, false,
                new GraficoBarras.Serie("Saldo", GraficoBarras.AZUL, sal).negativo(GraficoBarras.LARANJA));
        grPagar.dados("Saídas por categoria", per, chaves(catPagar, 8), true, new GraficoBarras.Serie("", GraficoBarras.LARANJA, valores(catPagar, 8)));
        grReceber.dados("Entradas por categoria", per, chaves(catReceber, 6), true, new GraficoBarras.Serie("", GraficoBarras.AZUL, valores(catReceber, 6)));
        grPagar.vazio("Nenhuma saída no período.");
        grReceber.vazio("Nenhuma entrada no período.");
    }

    private static String rotulo(Date d, int modo, java.text.SimpleDateFormat fd, java.text.SimpleDateFormat fm) {
        if (modo == 1) return fd.format(d);
        if (modo == 3) return fm.format(d);
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        c.setFirstDayOfWeek(java.util.Calendar.MONDAY);
        c.set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY);
        if (c.getTime().after(d)) c.add(java.util.Calendar.DAY_OF_MONTH, -7);
        return "sem " + fd.format(c.getTime());
    }

    /** Maiores N categorias; o resto vira "Outras". */
    private static String[] chaves(Map<String, BigDecimal> m, int n) {
        List<String> l = new ArrayList<>(m.keySet());
        if (l.size() <= n) return l.toArray(new String[0]);
        List<String> r = new ArrayList<>(l.subList(0, n - 1));
        r.add("Outras");
        return r.toArray(new String[0]);
    }

    private static double[] valores(Map<String, BigDecimal> m, int n) {
        List<BigDecimal> l = new ArrayList<>(m.values());
        if (l.size() <= n) {
            double[] v = new double[l.size()];
            for (int i = 0; i < v.length; i++) v[i] = l.get(i).doubleValue();
            return v;
        }
        double[] v = new double[n];
        for (int i = 0; i < n - 1; i++) v[i] = l.get(i).doubleValue();
        double outras = 0;
        for (int i = n - 1; i < l.size(); i++) outras += l.get(i).doubleValue();
        v[n - 1] = outras;
        return v;
    }

    private void imprimirGraficos() {
        if (ultimo == null) {
            Ui.avisoStatus(this, "Execute o fluxo de caixa primeiro (F8).");
            return;
        }
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        if (de == null || ate == null) return;
        montarGraficos();
        java.awt.image.BufferedImage i1 = grEntSai.imagem(780, 300), i2 = grSaldo.imagem(780, 260), i3 = grPagar.imagem(780, 250), i4 = grReceber.imagem(780, 220);
        BigDecimal[] t = totais;
        BigDecimal ini = ultimoSaldoIni;
        Map<String, BigDecimal> cp = catPagar, cr = catReceber;
        Ui.segundoPlano(this, () -> Relatorios.fluxoGraficos(de, ate, ini, t, new java.awt.image.BufferedImage[]{i1, i2, i3, i4}, cp, cr),
                (File f) -> TelaPreVendas.abrirArquivo(this, f), "Erro ao gerar o PDF");
    }

    private void imprimir() {
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        if (de == null || ate == null) return;
        BigDecimal saldo = Fmt.lerOuZero(txtSaldo.getText());
        List<Object[]> l = new ArrayList<>();
        for (Object[] o : linhas) if (!"Saldo inicial".equals(o[0])) l.add(o);
        BigDecimal[] t = totais;
        Ui.segundoPlano(this, () -> Relatorios.fluxo(de, ate, saldo, l, t), (File f) -> TelaPreVendas.abrirArquivo(this, f), "Erro ao gerar o PDF");
    }
}
