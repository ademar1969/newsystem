package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;

/** Cores, fontes e componentes padrao do Modulo Faturamento (mesma paleta do menu principal). */
final class UiFat {

    static final Color AZUL_ESCURO = new Color(10, 42, 74);
    static final Color AZUL = new Color(24, 76, 120);
    static final Color VERDE = new Color(28, 122, 88);
    static final Color LARANJA = new Color(214, 96, 20);
    static final Color VERMELHO = new Color(176, 32, 32);
    static final Color CINZA = new Color(84, 98, 116);
    static final Color FUNDO = new Color(242, 245, 249);
    static final Color BORDA = new Color(214, 221, 230);
    static final Color LINHA_BLOQUEADA = new Color(238, 238, 238);
    static final Color LINHA_ERRO = new Color(253, 226, 226);
    static final Color LINHA_AVISO = new Color(255, 248, 225);
    static final String FONTE = "Segoe UI";

    static final java.text.DecimalFormatSymbols BR = new java.text.DecimalFormatSymbols(new java.util.Locale("pt", "BR"));
    static final DecimalFormat MOEDA = new DecimalFormat("#,##0.00", BR);
    static final DecimalFormat QTD = new DecimalFormat("#,##0.###", BR);

    private UiFat() { }

    static String data(java.util.Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(d);
    }

    static String moeda(BigDecimal v) { return v == null ? "0,00" : MOEDA.format(v); }

    static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setFont(new Font(FONTE, Font.BOLD, 12));
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(8, 14, 8, 14));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    static JButton botaoLeve(String texto) {
        JButton b = new JButton(texto);
        b.setFont(new Font(FONTE, Font.PLAIN, 12));
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    static TitledBorder titulo(String t) {
        TitledBorder tb = BorderFactory.createTitledBorder(BorderFactory.createLineBorder(BORDA), t);
        tb.setTitleFont(new Font(FONTE, Font.BOLD, 12));
        tb.setTitleColor(AZUL_ESCURO);
        return tb;
    }

    static void estilizar(JTable t) {
        t.setRowHeight(24);
        t.setFont(new Font(FONTE, Font.PLAIN, 12));
        t.setFillsViewportHeight(true);
        t.setShowVerticalLines(false);
        t.setGridColor(BORDA);
        t.setSelectionBackground(new Color(204, 224, 245));
        t.setSelectionForeground(Color.BLACK);
        t.setAutoCreateRowSorter(true);
        JTableHeader h = t.getTableHeader();
        h.setFont(new Font(FONTE, Font.BOLD, 12));
        h.setReorderingAllowed(false);
    }

    static void larguras(JTable t, int... larguras) {
        for (int i = 0; i < larguras.length && i < t.getColumnCount(); i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        }
    }

    /** Alinha a direita as colunas indicadas. */
    static void direita(JTable t, int... colunas) {
        DefaultTableCellRenderer r = new DefaultTableCellRenderer();
        r.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c : colunas) t.getColumnModel().getColumn(c).setCellRenderer(r);
    }

    static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font(FONTE, Font.PLAIN, 12));
        return l;
    }

    static JLabel rotuloForte(String t, int tamanho, Color cor) {
        JLabel l = new JLabel(t);
        l.setFont(new Font(FONTE, Font.BOLD, tamanho));
        l.setForeground(cor);
        return l;
    }

    static void erro(Component pai, String titulo, Throwable e) {
        if (e != null) e.printStackTrace();
        JOptionPane.showMessageDialog(pai, (e == null || e.getMessage() == null) ? String.valueOf(e) : e.getMessage(),
                titulo, JOptionPane.ERROR_MESSAGE);
    }

    static void abrirArquivo(Component pai, java.io.File f) {
        try {
            if (f == null || !f.exists()) throw new Exception("Arquivo não encontrado: " + f);
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Não foi possível abrir o arquivo:\n" + e.getMessage(), "Arquivo",
                    JOptionPane.WARNING_MESSAGE);
        }
    }
}
