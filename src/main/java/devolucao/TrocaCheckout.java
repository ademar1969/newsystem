package devolucao;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Tela do PDV quando o cliente tem CREDITO DE TROCA (devolucao).
 * Mostra o credito, desconta do pedido e recebe so a diferenca (ou nada).
 * O pedido de troca NAO emite cupom/NF: sai apenas o pedido "PRODUTO EM TROCA".
 */
public class TrocaCheckout extends JDialog {

    public enum Resultado { USAR_CREDITO, VENDA_NORMAL, CANCELADO }

    public static final String[] FORMAS = {"DINHEIRO", "PIX", "CARTAO DEBITO", "CARTAO CREDITO", "CREDIARIO"};

    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    private static final Color VERDE = new Color(20, 120, 50);
    private static final Color AZUL = new Color(10, 42, 74);

    private Resultado resultado = Resultado.CANCELADO;
    private final BigDecimal creditoUsado;
    private final BigDecimal diferenca;
    private final JComboBox<String> cbForma = new JComboBox<>(FORMAS);
    private final JTextField txtRecebido = new JTextField(10);
    private final JLabel lblTroco = new JLabel(" ");

    private TrocaCheckout(Component pai, String cliente, BigDecimal saldo, BigDecimal total) {
        super(pai == null ? null : (pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai)), "Cliente com CRÉDITO DE TROCA", ModalityType.APPLICATION_MODAL);
        creditoUsado = saldo.min(total).setScale(2, RoundingMode.HALF_UP);
        diferenca = total.subtract(creditoUsado).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(new EmptyBorder(14, 18, 14, 18));
        JLabel tit = new JLabel("<html><b style='font-size:15px'>" + esc(cliente) + "</b><br>"
                + "tem crédito de devolução / troca disponível.</html>");
        tit.setForeground(AZUL);
        p.add(tit, BorderLayout.NORTH);

        JPanel g = new JPanel(new GridLayout(0, 2, 10, 6));
        g.add(rot("Crédito disponível:"));  g.add(val(saldo, AZUL));
        g.add(rot("Total do pedido:"));     g.add(val(total, Color.BLACK));
        g.add(rot("Crédito usado (desconto):")); g.add(val(creditoUsado.negate(), VERDE));
        g.add(rot("VALOR A PAGAR:"));       JLabel pagar = val(diferenca, diferenca.signum() == 0 ? VERDE : new Color(180, 30, 30));
        pagar.setFont(pagar.getFont().deriveFont(Font.BOLD, 22f)); g.add(pagar);
        BigDecimal sobra = saldo.subtract(creditoUsado);
        g.add(rot("Crédito que sobra:"));   g.add(val(sobra, Color.DARK_GRAY));
        if (diferenca.signum() > 0) {
            g.add(rot("Forma da diferença:")); g.add(cbForma);
            g.add(rot("Valor recebido (dinheiro):")); g.add(txtRecebido);
            g.add(rot("Troco:")); g.add(lblTroco);
            lblTroco.setFont(lblTroco.getFont().deriveFont(Font.BOLD, 16f));
            txtRecebido.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { troco(); }
                public void removeUpdate(DocumentEvent e) { troco(); }
                public void changedUpdate(DocumentEvent e) { troco(); }
            });
            cbForma.addActionListener(e -> {
                boolean din = "DINHEIRO".equals(cbForma.getSelectedItem());
                txtRecebido.setEnabled(din);
                if (!din) txtRecebido.setText("");
                troco();
            });
        }
        p.add(g, BorderLayout.CENTER);

        JLabel obs = new JLabel("<html><small>Pedido de <b>PRODUTO EM TROCA</b>: não emite cupom NFC-e / NF-e "
                + "(imposto já recolhido na venda original). Sai apenas o pedido sem efeito fiscal.</small></html>");
        JButton btUsar = new JButton("F1 - Usar crédito e finalizar");
        JButton btNormal = new JButton("Venda normal (não usar crédito)");
        JButton btVoltar = new JButton("Voltar (ESC)");
        btUsar.setFont(btUsar.getFont().deriveFont(Font.BOLD, 14f));
        btUsar.setBackground(VERDE);
        btUsar.setForeground(Color.WHITE);
        btUsar.addActionListener(e -> confirmar());
        btNormal.addActionListener(e -> { resultado = Resultado.VENDA_NORMAL; dispose(); });
        btVoltar.addActionListener(e -> { resultado = Resultado.CANCELADO; dispose(); });
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bts.add(btVoltar); bts.add(btNormal); bts.add(btUsar);
        JPanel sul = new JPanel(new BorderLayout(4, 6));
        sul.add(obs, BorderLayout.NORTH);
        sul.add(bts, BorderLayout.SOUTH);
        p.add(sul, BorderLayout.SOUTH);

        setContentPane(p);
        getRootPane().setDefaultButton(btUsar);
        getRootPane().registerKeyboardAction(e -> confirmar(), KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> { resultado = Resultado.CANCELADO; dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setMinimumSize(new Dimension(520, getHeight()));
        setLocationRelativeTo(pai);
    }

    private void troco() {
        if (!"DINHEIRO".equals(cbForma.getSelectedItem())) { lblTroco.setText(" "); return; }
        BigDecimal rec = valor(txtRecebido.getText());
        if (rec == null) { lblTroco.setText(" "); return; }
        BigDecimal t = rec.subtract(diferenca);
        lblTroco.setText(t.signum() < 0 ? "faltam " + MOEDA.format(t.negate()) : MOEDA.format(t));
        lblTroco.setForeground(t.signum() < 0 ? new Color(180, 30, 30) : VERDE);
    }

    private void confirmar() {
        if (diferenca.signum() > 0 && "DINHEIRO".equals(cbForma.getSelectedItem())
                && !txtRecebido.getText().trim().isEmpty()) {
            BigDecimal rec = valor(txtRecebido.getText());
            if (rec == null || rec.compareTo(diferenca) < 0) {
                JOptionPane.showMessageDialog(this, "Valor recebido menor que o valor a pagar.", "Troca", JOptionPane.WARNING_MESSAGE);
                return;
            }
        }
        resultado = Resultado.USAR_CREDITO;
        dispose();
    }

    public Resultado getResultado() { return resultado; }
    public BigDecimal getCreditoUsado() { return creditoUsado; }
    public BigDecimal getDiferenca() { return diferenca; }
    public String getFormaDiferenca() { return diferenca.signum() > 0 ? String.valueOf(cbForma.getSelectedItem()) : ""; }
    public boolean isDiferencaNoCrediario() { return "CREDIARIO".equals(getFormaDiferenca()); }

    /** Forma gravada na venda: "TROCA" ou "TROCA+PIX" etc. (sempre comeca com TROCA = sem efeito fiscal). */
    public String getFormaPagamentoVenda() {
        String f = getFormaDiferenca();
        return f.isEmpty() ? DevolucaoRepository.FORMA_TROCA : DevolucaoRepository.FORMA_TROCA + "+" + f;
    }

    /** Abre a tela. */
    public static TrocaCheckout mostrar(Component pai, String cliente, BigDecimal saldo, BigDecimal total) {
        TrocaCheckout d = new TrocaCheckout(pai, cliente, saldo, total);
        d.setVisible(true);
        return d;
    }

    /** true se a forma de pagamento indica pedido de troca (sem efeito fiscal). */
    public static boolean ehTroca(String formaPagamento) {
        return formaPagamento != null && formaPagamento.trim().toUpperCase(Locale.ROOT).startsWith(DevolucaoRepository.FORMA_TROCA);
    }

    private static BigDecimal valor(String s) {
        try {
            String t = s.trim().replace("R$", "").replace(" ", "");
            if (t.contains(",")) t = t.replace(".", "").replace(',', '.');
            return t.isEmpty() ? null : new BigDecimal(t);
        } catch (Exception e) {
            return null;
        }
    }

    private static JLabel rot(String s) {
        JLabel l = new JLabel(s, SwingConstants.RIGHT);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 14f));
        return l;
    }

    private static JLabel val(BigDecimal v, Color c) {
        JLabel l = new JLabel(MOEDA.format(v));
        l.setFont(l.getFont().deriveFont(Font.BOLD, 16f));
        l.setForeground(c);
        return l;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;");
    }
}
