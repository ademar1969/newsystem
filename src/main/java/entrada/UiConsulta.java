package entrada;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;

/** Utilitarios de tela das abas de consulta da Entrada de NF-e. */
final class UiConsulta {

    private UiConsulta() { }

    static final DecimalFormat D2 = new DecimalFormat("#,##0.00");
    static final DecimalFormat D4 = new DecimalFormat("#,##0.####");

    static String data(Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy").format(d);
    }

    static String dataHora(Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yy HH:mm").format(d);
    }

    static Date lerData(JTextField t) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        try {
            return f.parse(t.getText().trim());
        } catch (Exception e) {
            t.requestFocusInWindow();
            throw new Exception("Data inválida: \"" + t.getText().trim() + "\" (use dd/mm/aaaa).");
        }
    }

    static Date diasAtras(int dias) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -dias);
        return c.getTime();
    }

    static JTextField campoData(Date d) {
        JTextField t = new JTextField(data(d), 8);
        t.setFont(t.getFont().deriveFont(Font.BOLD));
        return t;
    }

    static String num(BigDecimal v) { return v == null ? "" : D4.format(v); }

    static String dinheiro(BigDecimal v) { return v == null ? "" : D2.format(v); }

    /** Modelo somente leitura. */
    static DefaultTableModel modelo(String... colunas) {
        return new DefaultTableModel(colunas, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    /** Tabela padrao das consultas: linhas de 22px, ordenavel, larguras e colunas numericas a direita. */
    static JTable tabela(DefaultTableModel m, int[] larguras, int... colunasDireita) {
        JTable t = new JTable(m);
        t.setFont(t.getFont().deriveFont(12f));
        t.getTableHeader().setFont(t.getTableHeader().getFont().deriveFont(11f));
        t.setRowHeight(21);
        t.setAutoCreateRowSorter(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        for (int i = 0; i < larguras.length && i < t.getColumnCount(); i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        }
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c : colunasDireita) t.getColumnModel().getColumn(c).setCellRenderer(dir);
        return t;
    }

    static JButton botao(String texto) {
        JButton b = new JButton(texto);
        b.setMargin(new Insets(2, 8, 2, 8));
        return b;
    }

    static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 11f));
        l.setForeground(new Color(90, 90, 90));
        return l;
    }

    static String causa(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && t instanceof java.util.concurrent.ExecutionException) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }
}
