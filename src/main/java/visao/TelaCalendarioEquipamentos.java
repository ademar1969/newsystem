package visao;

import estoque.DatasEquipamento;
import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.*;
import java.util.List;

/**
 * 1.10.0 - Menu Controle de Equipamentos > Calendario de Equipamentos.
 * Mes na tela com os clientes que estao com equipamento: ENTREGA prevista (azul), dia do EVENTO (verde) e
 * RETIRADA prevista (laranja; vermelho = atrasada). Cada marcacao: codigo e nome do cliente, numero e nome do equipamento.
 * Clique num dia = lista embaixo; duplo clique na lista = muda as datas; "Rota de retirada" do dia escolhido.
 */
public class TelaCalendarioEquipamentos extends JPanel {

    static final Color AZUL = new Color(21, 101, 192), VERDE = new Color(46, 125, 50), LARANJA = new Color(230, 81, 0),
            VERMELHO = new Color(198, 40, 40), TITULO = new Color(10, 42, 74), ROXO = new Color(106, 27, 154);
    private static final Locale BR = new Locale("pt", "BR");

    /** Uma marcacao no calendario (um tipo de data de um cliente num dia, com 1 ou mais equipamentos). */
    static class Marca {
        final String tipo; // E, V, R, S (saida, sem data marcada)
        final LocalDate dia;
        final String clienteId, clienteNome;
        final List<Unidade> unidades = new ArrayList<>();

        Marca(String tipo, LocalDate dia, String id, String nome) {
            this.tipo = tipo;
            this.dia = dia;
            this.clienteId = id;
            this.clienteNome = nome;
        }

        boolean atrasada() { return "R".equals(tipo) && dia.isBefore(LocalDate.now()); }

        String tipoNome() {
            return "E".equals(tipo) ? "Entrega" : "V".equals(tipo) ? "Evento" : "S".equals(tipo) ? "Saída (sem data)"
                    : atrasada() ? "Retirada ATRASADA" : "Retirada";
        }

        Color cor() { return "E".equals(tipo) ? AZUL : "V".equals(tipo) ? VERDE : "S".equals(tipo) ? ROXO : atrasada() ? VERMELHO : LARANJA; }

        String cliente() { return (clienteId.isEmpty() ? "" : clienteId + " ") + clienteNome; }

        /** "942560-001, 942561-001 CHOPEIRA ELETRICA" (agrupado por produto). */
        String equipamentos() {
            Map<String, List<String>> porProduto = new TreeMap<>();
            for (Unidade u : unidades) porProduto.computeIfAbsent(nv(u.descricao), k -> new ArrayList<>()).add(u.identificacao);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, List<String>> e : porProduto.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(String.join(", ", e.getValue())).append(' ').append(e.getKey());
            }
            return sb.toString();
        }
    }

    private final String usuario;
    private final EquipamentoRepository repo;
    private YearMonth mes = YearMonth.now();
    private LocalDate selecionado = LocalDate.now();
    private List<Unidade> unidades = new ArrayList<>();
    private final Map<LocalDate, List<Marca>> marcas = new HashMap<>();

    private final JLabel lblMes = new JLabel("", SwingConstants.CENTER);
    private final GradeMes grade = new GradeMes();
    private final JScrollPane spGrade = new JScrollPane(grade);

    /** Grade do mes: acompanha a largura da tela; rola na vertical se os dias tiverem muitas marcacoes. */
    private static class GradeMes extends JPanel implements Scrollable {
        GradeMes() { super(new GridLayout(0, 7, 3, 3)); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 24; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }
    private final JCheckBox ckEntrega = new JCheckBox("Entrega", true), ckEvento = new JCheckBox("Evento", true),
            ckRetirada = new JCheckBox("Retirada", true), ckSaida = new JCheckBox("Saída (sem data)", true);
    /** 1.10.0: dias com retirada atrasada (fundo laranja pulsando). */
    private final List<JComponent> pulsando = new ArrayList<>();
    private final javax.swing.Timer pulso = new javax.swing.Timer(70, e -> pulsar());
    private int fasePulso;

    private void pulsar() {
        if (pulsando.isEmpty()) { pulso.stop(); return; }
        fasePulso++;
        double t = (Math.sin(fasePulso * 0.18) + 1) / 2;
        Color c = new Color(255, (int) (255 + (143 - 255) * t), (int) (255 - 255 * t));
        for (JComponent j : pulsando) { j.setBackground(c); j.repaint(); }
    }
    private final JLabel lblStatus = new JLabel(" ");
    private final ModeloDia modeloDia = new ModeloDia();
    private final JTable tabDia = new JTable(modeloDia);
    private final ModeloSemData modeloSemData = new ModeloSemData();
    private final JTable tabSemData = new JTable(modeloSemData);
    private final JTabbedPane abasBaixo = new JTabbedPane();
    private final TitledBorder bordaDia = new TitledBorder("");
    private boolean divisaoFeita;

    public TelaCalendarioEquipamentos(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        this.repo = new EquipamentoRepository(this.usuario);
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        // ---- topo
        JPanel topo = new JPanel(new BorderLayout(8, 4));
        JLabel tit = new JLabel("<html><span style='font-size:13pt'><b>Calendário de Equipamentos</b></span><br>"
                + "Entrega prevista, dia do evento e retirada de cada cliente que está com equipamento. "
                + "<i>Clique num dia para ver a lista; duplo clique na lista muda as datas.</i></html>");
        tit.setForeground(TITULO);
        topo.add(tit, BorderLayout.NORTH);
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton ant = new JButton("◀"), prox = new JButton("▶"), hoje = new JButton("Hoje"), atualizar = new JButton("Atualizar (F5)");
        ant.addActionListener(e -> { mes = mes.minusMonths(1); desenhar(); });
        prox.addActionListener(e -> { mes = mes.plusMonths(1); desenhar(); });
        hoje.addActionListener(e -> { mes = YearMonth.now(); selecionado = LocalDate.now(); desenhar(); });
        atualizar.addActionListener(e -> carregar());
        lblMes.setFont(lblMes.getFont().deriveFont(Font.BOLD, 17f));
        lblMes.setForeground(TITULO);
        lblMes.setPreferredSize(new Dimension(230, 28));
        nav.add(ant);
        nav.add(lblMes);
        nav.add(prox);
        nav.add(hoje);
        nav.add(new JLabel("     Mostrar:"));
        for (JCheckBox ck : new JCheckBox[]{ckEntrega, ckEvento, ckRetirada, ckSaida}) {
            ck.addActionListener(e -> { montarMarcas(); desenhar(); });
            nav.add(ck);
        }
        ckEntrega.setForeground(AZUL);
        ckEvento.setForeground(VERDE);
        ckRetirada.setForeground(LARANJA);
        ckSaida.setForeground(ROXO);
        ckSaida.setToolTipText("Equipamento com cliente sem nenhuma data marcada aparece no dia em que saiu");
        nav.add(new JLabel("   "));
        nav.add(atualizar);
        JButton rota = new JButton("Rota de retirada do dia");
        rota.setFont(rota.getFont().deriveFont(Font.BOLD));
        rota.setToolTipText("Relatório de retirada com a rota (pelas coordenadas) do dia selecionado");
        rota.addActionListener(e -> abrirRota());
        nav.add(rota);
        topo.add(nav, BorderLayout.CENTER);
        JLabel leg = new JLabel("<html><span style='color:#1565c0'>■ Entrega</span> &nbsp; <span style='color:#2e7d32'>■ Evento</span> &nbsp; "
                + "<span style='color:#e65100'>■ Retirada</span> &nbsp; <span style='color:#c62828'>■ Retirada atrasada (dia pulsando em laranja)</span> &nbsp; "
                + "<span style='color:#6a1b9a'>■ Saída (sem data marcada)</span> &nbsp; "
                + "<i>cada linha: código e nome do cliente — nº e nome do equipamento</i></html>");
        topo.add(leg, BorderLayout.SOUTH);
        add(topo, BorderLayout.NORTH);

        // ---- calendario + listas
        JPanel cal = new JPanel(new BorderLayout(0, 3));
        JPanel semana = new JPanel(new GridLayout(1, 7, 3, 3));
        for (DayOfWeek d : new DayOfWeek[]{DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY}) {
            JLabel l = new JLabel(d.getDisplayName(TextStyle.FULL, BR).toUpperCase(BR), SwingConstants.CENTER);
            l.setOpaque(true);
            l.setBackground(TITULO);
            l.setForeground(Color.WHITE);
            l.setFont(l.getFont().deriveFont(Font.BOLD));
            l.setBorder(new EmptyBorder(3, 0, 3, 0));
            semana.add(l);
        }
        cal.add(semana, BorderLayout.NORTH);
        spGrade.setBorder(null);
        spGrade.getVerticalScrollBar().setUnitIncrement(24);
        cal.add(spGrade, BorderLayout.CENTER);
        javax.swing.Timer redesenho = new javax.swing.Timer(250, e -> desenhar());
        redesenho.setRepeats(false);
        spGrade.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            private int larguraAnterior = -1;
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                int w = spGrade.getViewport().getWidth();
                if (Math.abs(w - larguraAnterior) > 20) { larguraAnterior = w; redesenho.restart(); }
            }
        });

        configurarTabela(tabDia);
        tabDia.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) editar(modeloDia.unidadesDe(tabDia.getSelectedRows(), tabDia));
            }
        });
        configurarTabela(tabSemData);
        tabSemData.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) editar(modeloSemData.unidadesDe(tabSemData.getSelectedRows(), tabSemData));
            }
        });
        JPanel pDia = new JPanel(new BorderLayout(4, 4));
        pDia.add(new JScrollPane(tabDia), BorderLayout.CENTER);
        JButton bDatas = new JButton("Mudar as datas das linhas selecionadas");
        bDatas.addActionListener(e -> editar(modeloDia.unidadesDe(tabDia.getSelectedRows(), tabDia)));
        JPanel pb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        pb.add(bDatas);
        pDia.add(pb, BorderLayout.SOUTH);
        pDia.setBorder(bordaDia);
        JPanel pSem = new JPanel(new BorderLayout(4, 4));
        pSem.add(new JScrollPane(tabSemData), BorderLayout.CENTER);
        JButton bMarcar = new JButton("Marcar datas das linhas selecionadas");
        bMarcar.addActionListener(e -> editar(modeloSemData.unidadesDe(tabSemData.getSelectedRows(), tabSemData)));
        JPanel pb2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        pb2.add(bMarcar);
        pb2.add(new JLabel("  (equipamentos que estão com cliente e ainda não têm entrega / evento / retirada marcada)"));
        pSem.add(pb2, BorderLayout.SOUTH);
        abasBaixo.setPreferredSize(new Dimension(100, 190));
        abasBaixo.addTab("Dia selecionado", pDia);
        abasBaixo.addTab("Com cliente, sem data", pSem);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cal, abasBaixo);
        split.setResizeWeight(0.72);
        spGrade.setPreferredSize(new Dimension(100, 470));
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing() && !pulsando.isEmpty()) pulso.start();
                if (!isShowing()) pulso.stop();
            }
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && !divisaoFeita) {
                divisaoFeita = true;
                SwingUtilities.invokeLater(() -> split.setDividerLocation(0.72));
            }
        });
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
        add(lblStatus, BorderLayout.SOUTH);

        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F5, 0), "atualizar");
        getActionMap().put("atualizar", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { carregar(); }
        });
        desenhar();
        SwingUtilities.invokeLater(this::carregar);
    }

    private static void configurarTabela(JTable t) {
        t.setRowHeight(22);
        t.setAutoCreateRowSorter(true);
        t.setFillsViewportHeight(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(tb, v, s, f, r, c);
                if (!s && tb.getModel() instanceof ModeloDia && c == 0) {
                    Marca m = ((ModeloDia) tb.getModel()).linhas.get(tb.convertRowIndexToModel(r));
                    comp.setForeground(m.cor());
                    setFont(getFont().deriveFont(Font.BOLD));
                } else if (!s) comp.setForeground(Color.BLACK);
                return comp;
            }
        });
    }

    // ------------------------------------------------------------------ dados

    /** Le as unidades com cliente (fora da tela) e redesenha. */
    void carregar() {
        lblStatus.setText("Carregando...");
        new SwingWorker<List<Unidade>, Void>() {
            @Override protected List<Unidade> doInBackground() throws Exception {
                return repo.listar(null, EquipamentoRepository.EM_CLIENTE, null);
            }

            @Override protected void done() {
                try {
                    setDados(get());
                } catch (Exception e) {
                    Throwable t = e.getCause() == null ? e : e.getCause();
                    lblStatus.setText("Erro: " + t.getMessage());
                }
            }
        }.execute();
    }

    /** Usado tambem nos testes (sem banco). */
    void setDados(List<Unidade> lista) {
        unidades = lista;
        montarMarcas();
        desenhar();
        int comData = 0;
        for (Unidade u : unidades) if (u.temAgenda()) comData++;
        lblStatus.setText(unidades.size() + " equipamento(s) com cliente, " + comData + " com data marcada, "
                + (unidades.size() - comData) + " sem data.   Atualizado às " + java.time.LocalTime.now().withNano(0));
    }

    void irPara(LocalDate dia) {
        mes = YearMonth.from(dia);
        selecionado = dia;
        desenhar();
    }

    private void montarMarcas() {
        marcas.clear();
        Map<String, Marca> idx = new HashMap<>();
        List<Unidade> semData = new ArrayList<>();
        for (Unidade u : unidades) {
            if (!u.temAgenda()) {
                semData.add(u);
                if (ckSaida.isSelected() && u.dataSaida != null) marcar(idx, "S", new java.sql.Date(u.dataSaida.getTime()), u);
                continue;
            }
            if (ckEntrega.isSelected()) marcar(idx, "E", u.dataEntrega, u);
            if (ckEvento.isSelected()) marcar(idx, "V", u.dataEvento, u);
            if (ckRetirada.isSelected()) marcar(idx, "R", u.dataRetirada, u);
        }
        for (List<Marca> l : marcas.values()) l.sort(Comparator.comparing((Marca m) -> "RSEV".indexOf(m.tipo)).thenComparing(m -> m.clienteNome));
        semData.sort(Comparator.comparing((Unidade u) -> nv(u.clienteNome)).thenComparing(u -> nv(u.identificacao)));
        modeloSemData.set(semData);
        abasBaixo.setTitleAt(1, "Com cliente, sem data (" + semData.size() + ")");
    }

    private void marcar(Map<String, Marca> idx, String tipo, java.sql.Date data, Unidade u) {
        if (data == null) return;
        LocalDate d = data.toLocalDate();
        String id = nv(u.clienteId);
        String nome = nv(u.clienteNome);
        String chave = tipo + "|" + d + "|" + (id.isEmpty() ? nome : id);
        Marca m = idx.get(chave);
        if (m == null) {
            m = new Marca(tipo, d, id, nome);
            idx.put(chave, m);
            marcas.computeIfAbsent(d, k -> new ArrayList<>()).add(m);
        }
        m.unidades.add(u);
    }

    // ------------------------------------------------------------------ desenho

    private void desenhar() {
        lblMes.setText(mes.getMonth().getDisplayName(TextStyle.FULL, BR).toUpperCase(BR) + " " + mes.getYear());
        grade.removeAll();
        pulsando.clear();
        LocalDate inicio = mes.atDay(1);
        int vazio = inicio.getDayOfWeek().getValue() % 7;
        LocalDate d = inicio.minusDays(vazio);
        for (int i = 0; i < 42; i++, d = d.plusDays(1)) grade.add(new CelulaDia(d, !YearMonth.from(d).equals(mes)));
        grade.revalidate();
        grade.repaint();
        spGrade.revalidate();
        if (pulsando.isEmpty()) pulso.stop(); else if (!pulso.isRunning()) pulso.start();
        mostrarDia();
    }

    private void mostrarDia() {
        List<Marca> l = marcas.getOrDefault(selecionado, Collections.emptyList());
        modeloDia.set(l);
        int eq = 0;
        for (Marca m : l) eq += m.unidades.size();
        bordaDia.setTitle(DatasEquipamento.diaDaSemana(selecionado) + ", " + DatasEquipamento.fmt(selecionado) + "  -  "
                + l.size() + " marcação(ões), " + eq + " equipamento(s)");
        abasBaixo.repaint();
    }

    /** Um dia do calendario. */
    private class CelulaDia extends JPanel {
        CelulaDia(LocalDate dia, boolean foraDoMes) {
            super(new BorderLayout(0, 1));
            boolean hoje = dia.equals(LocalDate.now()), sel = dia.equals(selecionado);
            boolean fds = DatasEquipamento.fimDeSemana(dia);
            setBackground(sel ? new Color(255, 249, 196) : foraDoMes ? new Color(238, 238, 238) : fds ? new Color(250, 244, 244) : Color.WHITE);
            setBorder(new LineBorder(sel ? new Color(245, 124, 0) : hoje ? AZUL : new Color(200, 205, 212), sel || hoje ? 2 : 1));
            List<Marca> l = marcas.getOrDefault(dia, Collections.emptyList());
            JLabel num = new JLabel(" " + dia.getDayOfMonth() + (hoje ? "  hoje" : "") + (l.isEmpty() ? "" : "   (" + l.size() + ")"));
            num.setFont(num.getFont().deriveFont(Font.BOLD, 12f));
            num.setForeground(foraDoMes ? Color.GRAY : fds ? VERMELHO : TITULO);
            add(num, BorderLayout.NORTH);
            JPanel linhas = new JPanel();
            linhas.setOpaque(false);
            linhas.setLayout(new BoxLayout(linhas, BoxLayout.Y_AXIS));
            int max = 3;
            StringBuilder dica = new StringBuilder("<html><b>" + DatasEquipamento.fmt(dia) + "</b>");
            for (int i = 0; i < l.size(); i++) {
                Marca m = l.get(i);
                dica.append("<br><span style='color:").append(hex(m.cor())).append("'><b>").append(m.tipoNome()).append("</b></span> ")
                        .append(esc(m.cliente())).append(" — ").append(esc(m.equipamentos()));
                if (i < max) {
                    // 2 linhas por marcacao: "R 1023 BAR DO ZE" / "942560-001 CHOPEIRA ELETRICA" (corta com ... se nao couber)
                    JLabel c1 = new JLabel((m.tipo.equals("V") ? "Ev " : m.tipo.equals("S") ? "Saiu " : m.tipo + " ") + m.cliente());
                    c1.setFont(c1.getFont().deriveFont(Font.BOLD, 11f));
                    JLabel c2 = new JLabel("    " + m.equipamentos());
                    c2.setFont(c2.getFont().deriveFont(Font.PLAIN, 11f));
                    for (JLabel x : new JLabel[]{c1, c2}) {
                        x.setForeground(m.cor());
                        x.setAlignmentX(LEFT_ALIGNMENT);
                        x.setMaximumSize(new Dimension(Integer.MAX_VALUE, x.getPreferredSize().height));
                        x.setMinimumSize(new Dimension(10, x.getPreferredSize().height));
                        x.setBorder(new EmptyBorder(0, 3, 0, 2));
                        linhas.add(x);
                    }
                    linhas.add(Box.createVerticalStrut(2));
                }
            }
            if (l.size() > max) {
                JLabel mais = new JLabel("  + " + (l.size() - max) + " mais...");
                mais.setFont(mais.getFont().deriveFont(Font.ITALIC, 11f));
                linhas.add(mais);
            }
            add(linhas, BorderLayout.CENTER);
            if (!l.isEmpty()) setToolTipText(dica + "</html>");
            boolean atrasada = false;
            for (Marca m : l) atrasada |= m.atrasada();
            if (atrasada && !sel) pulsando.add(this);
            setPreferredSize(new Dimension(60, Math.max(70, getPreferredSize().height)));
            MouseAdapter clique = new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    selecionado = dia;
                    if (foraDoMes) mes = YearMonth.from(dia);
                    abasBaixo.setSelectedIndex(0);
                    desenhar();
                    if (e.getClickCount() == 2 && !l.isEmpty()) {
                        tabDia.selectAll();
                    }
                }
            };
            addMouseListener(clique);
            for (Component c : linhas.getComponents()) c.addMouseListener(clique);
            num.addMouseListener(clique);
        }
    }

    // ------------------------------------------------------------------ acoes

    private void editar(List<Unidade> sel) {
        if (sel.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Selecione uma ou mais linhas da lista.", "Calendário", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<Integer> ids = new ArrayList<>();
        StringBuilder desc = new StringBuilder();
        for (Unidade u : sel) {
            ids.add(u.id);
            desc.append(u.identificacao).append(" - ").append(nv(u.descricao)).append("  →  ")
                    .append(nv(u.clienteId).isEmpty() ? "" : u.clienteId + " - ").append(nv(u.clienteNome)).append("\n");
        }
        Unidade p = sel.get(0);
        if (estoque.PainelAgendaEquipamento.editar(this, repo, ids, desc.toString().trim(),
                p.dataEntrega == null ? null : p.dataEntrega.toLocalDate(),
                p.dataEvento == null ? null : p.dataEvento.toLocalDate(),
                p.dataRetirada == null ? null : p.dataRetirada.toLocalDate())) {
            carregar();
        }
    }

    private void abrirRota() {
        Window w = SwingUtilities.getWindowAncestor(this);
        JDialog d = new JDialog(w, "Rota de retirada - " + DatasEquipamento.fmt(selecionado), Dialog.ModalityType.MODELESS);
        d.setContentPane(new relatoriovendas.TelaRotaRetirada(usuario, selecionado));
        d.setSize(1250, 780);
        d.setLocationRelativeTo(w);
        d.setVisible(true);
    }

    // ------------------------------------------------------------------ tabelas

    private static class ModeloDia extends AbstractTableModel {
        private static final String[] COLS = {"Tipo", "Cód. cliente", "Cliente", "Nº equipamento", "Equipamento", "Entrega", "Evento", "Retirada"};
        List<Marca> linhas = new ArrayList<>();
        /** uma linha por unidade */
        private final List<Object[]> flat = new ArrayList<>();

        void set(List<Marca> l) {
            linhas = new ArrayList<>();
            flat.clear();
            for (Marca m : l) for (Unidade u : m.unidades) { linhas.add(m); flat.add(new Object[]{m, u}); }
            fireTableDataChanged();
        }

        List<Unidade> unidadesDe(int[] sel, JTable t) {
            List<Unidade> r = new ArrayList<>();
            for (int v : sel) r.add((Unidade) flat.get(t.convertRowIndexToModel(v))[1]);
            return r;
        }

        @Override public int getRowCount() { return flat.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            Marca m = (Marca) flat.get(r)[0];
            Unidade u = (Unidade) flat.get(r)[1];
            switch (c) {
                case 0: return m.tipoNome();
                case 1: return m.clienteId;
                case 2: return m.clienteNome;
                case 3: return u.identificacao;
                case 4: return nv(u.descricao);
                case 5: return DatasEquipamento.fmt(u.dataEntrega);
                case 6: return DatasEquipamento.fmt(u.dataEvento);
                case 7: return DatasEquipamento.fmt(u.dataRetirada);
                default: return "";
            }
        }
    }

    private static class ModeloSemData extends AbstractTableModel {
        private static final String[] COLS = {"Cód. cliente", "Cliente", "Nº equipamento", "Equipamento", "Saída", "Pedido"};
        private List<Unidade> dados = new ArrayList<>();

        void set(List<Unidade> l) { dados = l; fireTableDataChanged(); }

        List<Unidade> unidadesDe(int[] sel, JTable t) {
            List<Unidade> r = new ArrayList<>();
            for (int v : sel) r.add(dados.get(t.convertRowIndexToModel(v)));
            return r;
        }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            Unidade u = dados.get(r);
            switch (c) {
                case 0: return nv(u.clienteId);
                case 1: return nv(u.clienteNome);
                case 2: return u.identificacao;
                case 3: return nv(u.descricao);
                case 4: return u.dataSaida == null ? "" : new java.text.SimpleDateFormat("dd/MM/yyyy").format(u.dataSaida);
                case 5: return nv(u.pedido);
                default: return "";
            }
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private static String esc(String s) { return nv(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private static String hex(Color c) { return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue()); }
}
