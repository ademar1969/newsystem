package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.31.1 - Vendas > Agenda de Entregas: o mes num calendario com as ENTREGAS (azul) e RETIRADAS (laranja)
 * marcadas no "Entregar" da tela Emitir Documento (e as datas escolhidas no App de Vendas).
 * Clique num dia = lista embaixo; duplo clique na lista = abre o "Entregar" do pedido (muda datas / reimprime).
 */
public class TelaAgendaEntregas extends JPanel {

    private static final Locale BR = new Locale("pt", "BR");
    private static final Color AZUL = new Color(21, 101, 192), LARANJA = new Color(230, 81, 0),
            TITULO = new Color(10, 42, 74), FUNDO_HOJE = new Color(255, 248, 225), FUNDO_SEL = new Color(227, 238, 250),
            BORDA = new Color(214, 221, 230), SUAVE = new Color(120, 130, 145);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String usuario;
    private YearMonth mes = YearMonth.now();
    private LocalDate selecionado = LocalDate.now();
    private List<EntregaPedido.Marca> marcas = new ArrayList<>();

    private final JLabel lblMes = new JLabel("", SwingConstants.CENTER);
    private final JPanel grade = new JPanel(new GridLayout(0, 7, 3, 3));
    private final JLabel lblDia = new JLabel();
    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"Tipo", "Pedido", "Cliente", "Endereço de entrega", "Observações", "Valor"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final List<EntregaPedido.Marca> linhas = new ArrayList<>();

    public TelaAgendaEntregas(String usuario) {
        super(new BorderLayout(8, 8));
        this.usuario = usuario == null ? "" : usuario;
        setBorder(new EmptyBorder(10, 10, 10, 10));

        // ---- topo: mes e navegacao
        JPanel topo = new JPanel(new BorderLayout());
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton ant = new JButton("◀"), prox = new JButton("▶"), hoje = new JButton("Hoje"), atualizar = new JButton("Atualizar");
        ant.addActionListener(e -> { mes = mes.minusMonths(1); carregar(); });
        prox.addActionListener(e -> { mes = mes.plusMonths(1); carregar(); });
        hoje.addActionListener(e -> { mes = YearMonth.now(); selecionado = LocalDate.now(); carregar(); });
        atualizar.addActionListener(e -> carregar());
        nav.add(ant); nav.add(prox); nav.add(hoje); nav.add(atualizar);
        topo.add(nav, BorderLayout.WEST);
        lblMes.setFont(new Font("Segoe UI", Font.BOLD, 18));
        lblMes.setForeground(TITULO);
        topo.add(lblMes, BorderLayout.CENTER);
        JLabel legenda = new JLabel("<html><font color='#1565C0'>■ Entrega</font> &nbsp; <font color='#E65100'>■ Retirada</font></html>");
        topo.add(legenda, BorderLayout.EAST);
        add(topo, BorderLayout.NORTH);

        // ---- calendario
        JPanel cal = new JPanel(new BorderLayout(0, 3));
        JPanel semana = new JPanel(new GridLayout(1, 7, 3, 3));
        for (int i = 0; i < 7; i++) {
            DayOfWeek d = DayOfWeek.SUNDAY.plus(i);
            JLabel l = new JLabel(d.getDisplayName(TextStyle.SHORT, BR).toUpperCase(BR), SwingConstants.CENTER);
            l.setFont(new Font("Segoe UI", Font.BOLD, 12));
            l.setForeground(i == 0 || i == 6 ? new Color(198, 40, 40) : TITULO);
            semana.add(l);
        }
        cal.add(semana, BorderLayout.NORTH);
        cal.add(grade, BorderLayout.CENTER);

        // ---- lista do dia
        JPanel baixo = new JPanel(new BorderLayout(0, 4));
        lblDia.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblDia.setForeground(TITULO);
        baixo.add(lblDia, BorderLayout.NORTH);
        tabela.setRowHeight(22);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(70);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(60);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(220);
        tabela.getColumnModel().getColumn(3).setPreferredWidth(320);
        tabela.getColumnModel().getColumn(4).setPreferredWidth(220);
        tabela.getColumnModel().getColumn(5).setPreferredWidth(80);
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) abrirLinha();
            }
        });
        baixo.add(new JScrollPane(tabela), BorderLayout.CENTER);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton abrir = new JButton("Abrir / mudar a entrega do pedido (duplo clique)");
        abrir.addActionListener(e -> abrirLinha());
        botoes.add(abrir);
        baixo.add(botoes, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cal, baixo);
        split.setResizeWeight(0.68);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);

        carregar();
    }

    private void carregar() {
        LocalDate ini = mes.atDay(1), fim = mes.atEndOfMonth();
        try {
            marcas = EntregaPedido.marcas(ini, fim);
        } catch (Exception e) {
            marcas = new ArrayList<>();
            JOptionPane.showMessageDialog(this, "Não foi possível carregar a agenda:\n" + e.getMessage(),
                    "Agenda de Entregas", JOptionPane.ERROR_MESSAGE);
        }
        String nomeMes = mes.getMonth().getDisplayName(TextStyle.FULL, BR);
        lblMes.setText(Character.toUpperCase(nomeMes.charAt(0)) + nomeMes.substring(1) + " de " + mes.getYear());
        if (!YearMonth.from(selecionado).equals(mes)) selecionado = ini;
        desenharGrade();
        desenharDia();
    }

    private void desenharGrade() {
        grade.removeAll();
        LocalDate primeiro = mes.atDay(1);
        int vazios = primeiro.getDayOfWeek().getValue() % 7;   // domingo = 0
        for (int i = 0; i < vazios; i++) grade.add(new JLabel());
        for (int d = 1; d <= mes.lengthOfMonth(); d++) grade.add(celula(mes.atDay(d)));
        int total = vazios + mes.lengthOfMonth();
        while (total % 7 != 0) { grade.add(new JLabel()); total++; }
        grade.revalidate();
        grade.repaint();
    }

    private JComponent celula(LocalDate dia) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(dia.equals(selecionado) ? FUNDO_SEL : dia.equals(LocalDate.now()) ? FUNDO_HOJE : Color.WHITE);
        p.setBorder(new LineBorder(dia.equals(selecionado) ? AZUL : BORDA, dia.equals(selecionado) ? 2 : 1));
        JLabel num = new JLabel(" " + dia.getDayOfMonth());
        num.setFont(new Font("Segoe UI", Font.BOLD, 13));
        num.setForeground(dia.getDayOfWeek() == DayOfWeek.SUNDAY || dia.getDayOfWeek() == DayOfWeek.SATURDAY
                ? new Color(198, 40, 40) : TITULO);
        p.add(num);
        int n = 0, mais = 0;
        for (EntregaPedido.Marca m : marcas) {
            if (!m.dia.equals(dia)) continue;
            if (n >= 4) { mais++; continue; }
            JLabel l = new JLabel(" " + (m.retirada ? "R " : "E ") + m.pedido + " " + nomeCurto(m.cliente));
            l.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            l.setForeground(m.retirada ? LARANJA : AZUL);
            p.add(l);
            n++;
        }
        if (mais > 0) {
            JLabel l = new JLabel(" + " + mais + " mais");
            l.setFont(new Font("Segoe UI", Font.ITALIC, 11));
            l.setForeground(SUAVE);
            p.add(l);
        }
        p.setPreferredSize(new Dimension(120, 92));
        p.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        p.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                selecionado = dia;
                desenharGrade();
                desenharDia();
            }
        });
        return p;
    }

    private void desenharDia() {
        modelo.setRowCount(0);
        linhas.clear();
        int ent = 0, ret = 0;
        for (EntregaPedido.Marca m : marcas) {
            if (!m.dia.equals(selecionado)) continue;
            linhas.add(m);
            if (m.retirada) ret++; else ent++;
            modelo.addRow(new Object[]{m.retirada ? "RETIRADA" : "ENTREGA", m.pedido, m.cliente, m.endereco,
                    m.observacoes.replaceAll("\\s+", " "),
                    String.format(BR, "R$ %,.2f", m.valor) + (m.status.toUpperCase().contains("CANCEL") ? " (cancelado)" : "")});
        }
        String sem = selecionado.getDayOfWeek().getDisplayName(TextStyle.FULL, BR);
        lblDia.setText(selecionado.format(DIA) + " (" + sem + ") - " + ent + " entrega(s), " + ret + " retirada(s)");
    }

    private void abrirLinha() {
        int r = tabela.getSelectedRow();
        if (r < 0 || r >= linhas.size()) {
            JOptionPane.showMessageDialog(this, "Escolha um pedido na lista.", "Agenda de Entregas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        EntregaPedido.abrir(this, linhas.get(r).pedido, usuario);
        carregar();
    }

    private static String nomeCurto(String s) {
        String t = s.replaceFirst("^\\d+ - ", "");
        return t.length() > 16 ? t.substring(0, 16) : t;
    }
}
