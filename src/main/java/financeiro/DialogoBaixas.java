package financeiro;


import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Pagamentos / recebimentos de um titulo, com estorno (administrador). */
public class DialogoBaixas extends JDialog {

    private final Titulo t;
    private final FinanceiroDAO dao = new FinanceiroDAO();
    private final DefaultTableModel modelo = Ui.modelo("Data", "Parcela (R$)", "Juros", "Multa", "Desconto", "Total", "Forma", "Usuário", "Situação / observação");
    private final JTable tabela = Ui.tabela(modelo, new int[]{85, 90, 70, 70, 75, 95, 110, 80, 300}, 1, 2, 3, 4, 5);
    private final List<Object[]> linhas = new ArrayList<>();
    private final JButton btnEstornar = Ui.botaoPerigo("Estornar", Icones.Tipo.CANCELAR);
    private boolean alterou;

    public static boolean abrir(Component pai, Titulo t) {
        DialogoBaixas d = new DialogoBaixas(pai, t);
        d.setVisible(true);
        return d.alterou;
    }

    private DialogoBaixas(Component pai, Titulo t) {
        super(SwingUtilities.getWindowAncestor(pai), (t.pagar() ? "Pagamentos" : "Recebimentos") + " - " + t.pessoa + " - " + Fmt.data(t.vencimento),
                ModalityType.APPLICATION_MODAL);
        this.t = t;
        JLabel chave = new JLabel(t.pessoa);
        JLabel extra = new JLabel("<html>&nbsp; doc. " + DialogoBaixa.esc(t.documento) + " &nbsp; parcela " + t.parcelaTexto() + " &nbsp; valor <b>"
                + Fmt.reais(t.valor) + "</b> &nbsp; saldo <b>" + Fmt.reais(t.saldo()) + "</b></html>");
        JPanel cab = Ui.cabecalhoObjeto(t.pagar() ? "Conta a pagar" : "Conta a receber", chave, extra);
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(tb, v, s, f, row, col);
                int mc = tb.convertColumnIndexToModel(col);
                setHorizontalAlignment(mc >= 1 && mc <= 5 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                int i = tb.convertRowIndexToModel(row);
                boolean est = i < linhas.size() && (Boolean) linhas.get(i)[9];
                if (!s) setForeground(est ? Ui.CINZA : TemaPadrao.TEXTO);
                Font fn = getFont();
                if (est) {
                    java.util.Map<java.awt.font.TextAttribute, Object> a = new java.util.HashMap<>();
                    a.put(java.awt.font.TextAttribute.STRIKETHROUGH, java.awt.font.TextAttribute.STRIKETHROUGH_ON);
                    if (mc != 8) setFont(fn.deriveFont(a));
                }
                return this;
            }
        };
        tabela.setDefaultRenderer(Object.class, r);
        tabela.getSelectionModel().addListSelectionListener(e -> habilitar());
        JScrollPane sp = new JScrollPane(tabela);
        sp.setPreferredSize(new Dimension(980, 220));
        JPanel conteudo = new JPanel(new BorderLayout(0, 6));
        conteudo.add(cab, BorderLayout.NORTH);
        conteudo.add(sp, BorderLayout.CENTER);
        JLabel dica = new JLabel(Sessao.admin() ? "Estornar desfaz o pagamento selecionado: o valor volta para o saldo do título."
                : "Somente o administrador pode estornar pagamentos.");
        dica.setForeground(Ui.CINZA);
        conteudo.add(dica, BorderLayout.SOUTH);

        btnEstornar.addActionListener(e -> estornar());
        JButton btnFechar = Ui.botao("Fechar", Icones.Tipo.CANCELAR);
        btnFechar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnEstornar);
        bts.add(btnFechar);
        setContentPane(Ui.janela(conteudo, bts));
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::dispose);
        carregar();
        pack();
        setLocationRelativeTo(pai);
    }

    private void carregar() {
        try {
            mostrar(dao.baixas(t.id));
        } catch (Exception e) {
            Ui.erro(this, "Pagamentos", e);
        }
    }

    private void mostrar(List<Object[]> l) {
        linhas.clear();
        linhas.addAll(l);
        modelo.setRowCount(0);
        for (Object[] o : l) {
            modelo.addRow(new Object[]{Fmt.data((Date) o[1]), Fmt.moeda((BigDecimal) o[2]), Fmt.moeda((BigDecimal) o[3]), Fmt.moeda((BigDecimal) o[4]),
                    Fmt.moeda((BigDecimal) o[5]), Fmt.moeda((BigDecimal) o[6]), o[7], o[8], o[10]});
        }
        if (l.isEmpty()) modelo.addRow(new Object[]{"", "", "", "", "", "", "", "", "Nenhum pagamento registrado."});
        habilitar();
    }

    private void habilitar() {
        int i = Ui.linha(tabela);
        btnEstornar.setEnabled(Sessao.admin() && i >= 0 && i < linhas.size() && !(Boolean) linhas.get(i)[9]);
    }

    private void estornar() {
        int i = Ui.linha(tabela);
        if (i < 0 || i >= linhas.size()) return;
        Object[] o = linhas.get(i);
        String motivo = JOptionPane.showInputDialog(this, "Estornar o pagamento de " + Fmt.reais((BigDecimal) o[6]) + " em " + Fmt.data((Date) o[1])
                + "?\nO valor de " + Fmt.reais((BigDecimal) o[2]) + " volta para o saldo do título.\n\nMotivo:", "Estornar", JOptionPane.WARNING_MESSAGE);
        if (motivo == null) return;
        if (motivo.trim().length() < 5) {
            Ui.aviso(this, "Informe o motivo (mínimo 5 letras).");
            return;
        }
        try {
            dao.estornarBaixa((Integer) o[0], motivo.trim(), Sessao.login());
            alterou = true;
            Ui.sucesso(getOwner(), "Pagamento estornado.");
            carregar();
        } catch (Exception e) {
            Ui.erro(this, "Não foi possível estornar", e);
        }
    }
}
