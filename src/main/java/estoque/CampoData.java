package estoque;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.10.0: campo de data opcional (dd/mm/aaaa) com botao que abre um calendario para escolher o dia,
 * e o dia da semana escrito ao lado (sabado/domingo em vermelho).
 */
public class CampoData extends JPanel {

    private final JTextField txt = new JTextField(9);
    private final JLabel lblDia = new JLabel(" ");
    private final List<Runnable> ouvintes = new ArrayList<>();
    private boolean silencioso;

    public CampoData() {
        super(new FlowLayout(FlowLayout.LEFT, 3, 0));
        setOpaque(false);
        txt.setToolTipText("dd/mm/aaaa (opcional). Pode digitar só ddmm ou ddmmaa.");
        JButton b = new JButton(new IconeCalendario());
        b.setToolTipText("Escolher no calendário");
        b.setMargin(new Insets(1, 4, 1, 4));
        b.addActionListener(e -> abrirCalendario(b));
        JButton limpar = new JButton("x");
        limpar.setToolTipText("Limpar a data");
        limpar.setMargin(new Insets(1, 4, 1, 4));
        limpar.addActionListener(e -> setData(null));
        lblDia.setPreferredSize(new Dimension(105, lblDia.getPreferredSize().height));
        add(txt);
        add(b);
        add(limpar);
        add(lblDia);
        txt.addActionListener(e -> normalizar());
        txt.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { normalizar(); }
        });
    }

    /** Chamado quando a data muda (digitada ou escolhida). */
    public void aoMudar(Runnable r) { ouvintes.add(r); }

    public JTextField texto() { return txt; }

    /** Data valida ou null (vazio). Data invalida: excecao. */
    public LocalDate getData() { return DatasEquipamento.ler(txt.getText()); }

    /** Data valida ou null (vazio ou invalida). */
    public LocalDate getDataOuNull() {
        try { return getData(); } catch (Exception e) { return null; }
    }

    public void setData(LocalDate d) {
        txt.setText(d == null ? "" : d.format(DatasEquipamento.DIA));
        atualizarDia(d);
        if (!silencioso) for (Runnable r : ouvintes) r.run();
    }

    /** Muda sem avisar os ouvintes (para preencher automaticamente). */
    public void setDataSilencioso(LocalDate d) {
        silencioso = true;
        try { setData(d); } finally { silencioso = false; }
    }

    private void normalizar() {
        try {
            LocalDate d = getData();
            setData(d);
        } catch (Exception e) {
            lblDia.setText("data inválida");
            lblDia.setForeground(new Color(198, 40, 40));
        }
    }

    private void atualizarDia(LocalDate d) {
        lblDia.setText(d == null ? " " : DatasEquipamento.diaDaSemana(d));
        lblDia.setForeground(DatasEquipamento.fimDeSemana(d) ? new Color(198, 40, 40) : new Color(10, 42, 74));
    }

    private void abrirCalendario(Component ancora) {
        LocalDate atual = getDataOuNull();
        JPopupMenu pop = new JPopupMenu();
        Seletor s = new Seletor(atual == null ? LocalDate.now() : atual, atual, d -> { pop.setVisible(false); setData(d); });
        pop.add(s);
        pop.show(ancora, 0, ancora.getHeight());
    }

    /** Iconezinho de calendario desenhado (emoji nem sempre aparece no Windows). */
    static class IconeCalendario implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 15; }
        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(Color.WHITE);
            g.fillRect(x + 1, y + 2, 14, 12);
            g.setColor(new Color(198, 40, 40));
            g.fillRect(x + 1, y + 2, 14, 4);
            g.setColor(new Color(10, 42, 74));
            g.drawRect(x + 1, y + 2, 14, 12);
            g.fillRect(x + 4, y, 2, 4);
            g.fillRect(x + 10, y, 2, 4);
            for (int i = 0; i < 3; i++) for (int k = 0; k < 2; k++) g.fillRect(x + 3 + i * 4, y + 8 + k * 3, 2, 2);
            g.dispose();
        }
    }

    /** Calendario de um mes para escolher um dia. */
    static class Seletor extends JPanel {
        private YearMonth mes;
        private final LocalDate marcado;
        private final java.util.function.Consumer<LocalDate> escolha;
        private final JLabel titulo = new JLabel("", SwingConstants.CENTER);
        private final JPanel grade = new JPanel(new GridLayout(0, 7, 2, 2));

        Seletor(LocalDate base, LocalDate marcado, java.util.function.Consumer<LocalDate> escolha) {
            super(new BorderLayout(4, 4));
            this.mes = YearMonth.from(base);
            this.marcado = marcado;
            this.escolha = escolha;
            setBorder(new EmptyBorder(6, 6, 6, 6));
            JButton ant = new JButton("◀"), prox = new JButton("▶"), hoje = new JButton("Hoje");
            ant.addActionListener(e -> { mes = mes.minusMonths(1); montar(); });
            prox.addActionListener(e -> { mes = mes.plusMonths(1); montar(); });
            hoje.addActionListener(e -> escolha.accept(LocalDate.now()));
            titulo.setFont(titulo.getFont().deriveFont(Font.BOLD));
            JPanel topo = new JPanel(new BorderLayout(4, 0));
            topo.add(ant, BorderLayout.WEST);
            topo.add(titulo, BorderLayout.CENTER);
            topo.add(prox, BorderLayout.EAST);
            add(topo, BorderLayout.NORTH);
            add(grade, BorderLayout.CENTER);
            add(hoje, BorderLayout.SOUTH);
            montar();
        }

        private void montar() {
            grade.removeAll();
            titulo.setText(mes.getMonth().getDisplayName(TextStyle.FULL, new Locale("pt", "BR")).toUpperCase() + " " + mes.getYear());
            String[] sem = {"D", "S", "T", "Q", "Q", "S", "S"};
            for (String x : sem) {
                JLabel l = new JLabel(x, SwingConstants.CENTER);
                l.setFont(l.getFont().deriveFont(Font.BOLD));
                grade.add(l);
            }
            int vazio = mes.atDay(1).getDayOfWeek().getValue() % 7; // domingo = 0
            for (int i = 0; i < vazio; i++) grade.add(new JLabel(""));
            for (int d = 1; d <= mes.lengthOfMonth(); d++) {
                LocalDate dia = mes.atDay(d);
                JButton b = new JButton(String.valueOf(d));
                b.setMargin(new Insets(2, 2, 2, 2));
                b.setFocusable(false);
                if (dia.getDayOfWeek() == DayOfWeek.SATURDAY || dia.getDayOfWeek() == DayOfWeek.SUNDAY) b.setForeground(new Color(198, 40, 40));
                if (dia.equals(LocalDate.now())) b.setFont(b.getFont().deriveFont(Font.BOLD));
                if (dia.equals(marcado)) { b.setBackground(new Color(21, 101, 192)); b.setForeground(Color.WHITE); }
                b.addActionListener(e -> escolha.accept(dia));
                grade.add(b);
            }
            grade.revalidate();
            grade.repaint();
            Window w = SwingUtilities.getWindowAncestor(this);
            if (w != null) w.pack();
        }
    }
}
