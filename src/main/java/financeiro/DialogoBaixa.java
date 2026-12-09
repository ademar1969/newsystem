package financeiro;


import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Date;
import java.util.List;

/**
 * Baixa (pagamento / recebimento) de um titulo: total ou parcial, com juros, multa e desconto.
 * Tambem faz a baixa em lote (varios titulos pelo saldo, na mesma data e forma).
 */
public class DialogoBaixa extends JDialog {

    private final Titulo t;
    private final boolean pagar;
    private final JTextField txtData = new JTextField(9);
    private final JTextField txtPrincipal = new JTextField(10);
    private final JTextField txtJuros = new JTextField(8);
    private final JTextField txtMulta = new JTextField(8);
    private final JTextField txtDesconto = new JTextField(8);
    private final JTextField txtMultaPct = new JTextField("2,00", 4);
    private final JTextField txtJurosPct = new JTextField("1,00", 4);
    private final JComboBox<String> cbForma = new JComboBox<>(Titulo.FORMAS);
    private final JComboBox<BancoDAO.ContaBanco> cbConta = ContasBanco.combo();
    private final JTextField txtObs = new JTextField(34);
    private final JLabel lblTotal = new JLabel(" ");
    private boolean feito;

    public static boolean abrir(Component pai, Titulo t) {
        DialogoBaixa d = new DialogoBaixa(pai, t);
        d.setVisible(true);
        return d.feito;
    }

    private DialogoBaixa(Component pai, Titulo t) {
        super(SwingUtilities.getWindowAncestor(pai), (t.pagar() ? "Pagar" : "Receber") + " - " + t.pessoa, ModalityType.APPLICATION_MODAL);
        this.t = t;
        this.pagar = t.pagar();
        int dias = t.dias();

        Ui.Form f = new Ui.Form();
        f.secao(pagar ? "Conta a pagar" : "Conta a receber");
        f.campo(pagar ? "Favorecido:" : "Cliente:", valor("<b>" + esc(t.pessoa) + "</b>" + (t.cpfCnpj.isEmpty() ? "" : " &nbsp; " + Fmt.documento(t.cpfCnpj))), 3, 1).linha();
        f.campo("Documento:", valor(esc(t.documento.isEmpty() ? "-" : t.documento) + " &nbsp; parcela " + t.parcelaTexto()
                + (t.descricao.isEmpty() ? "" : " &nbsp; " + esc(t.descricao))), 3, 1).linha();
        String atraso = dias > 0 ? " &nbsp; <font color='#BB0000'><b>vencido há " + dias + " dia(s)</b></font>"
                : dias == 0 ? " &nbsp; <font color='#E9730C'><b>vence hoje</b></font>" : " &nbsp; <font color='#2E4F7A'>vence em " + (-dias) + " dia(s)</font>";
        f.campo("Vencimento:", valor(Fmt.data(t.vencimento) + atraso), 3, 1).linha();
        f.campo("Valor:", valor(Fmt.reais(t.valor)), 1, 0).campo(pagar ? "Já pago:" : "Já recebido:", valor(Fmt.reais(t.valorPago)), 1, 0)
                .campo("Saldo:", valor("<b>" + Fmt.reais(t.saldo()) + "</b>"), 1, 0).linha();

        f.secao(pagar ? "Pagamento" : "Recebimento");
        txtData.setText(Fmt.data(new Date()));
        txtPrincipal.setText(Fmt.moeda(t.saldo()));
        cbForma.setSelectedItem(t.forma.isEmpty() ? "DINHEIRO" : t.forma);
        f.campo("Data:", txtData, 1, 0).campo("Forma:", cbForma, 1, 0).linha();
        f.campo("Banco / caixa:", cbConta, 3, 1).linha();
        f.campo("Valor da parcela (R$):", txtPrincipal, 1, 0).campo("Desconto (R$):", txtDesconto, 1, 0).linha();
        f.campo("Juros (R$):", txtJuros, 1, 0).campo("Multa (R$):", txtMulta, 1, 0).linha();
        JPanel calc = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        calc.setOpaque(false);
        calc.add(Ui.rotulo("multa"));
        calc.add(txtMultaPct);
        calc.add(Ui.rotulo("%  +  juros"));
        calc.add(txtJurosPct);
        calc.add(Ui.rotulo("% ao mês"));
        JButton btnCalc = Ui.botao("Calcular", Icones.Tipo.EXECUTAR);
        btnCalc.setToolTipText("Calcula multa e juros (pro rata dia) sobre o valor da parcela pelos dias de atraso");
        btnCalc.addActionListener(e -> calcularEncargos());
        btnCalc.setEnabled(dias > 0);
        calc.add(btnCalc);
        f.campo("Encargos:", calc, 3, 1).linha();
        f.campo("Observação:", txtObs, 3, 1).linha();

        lblTotal.setFont(lblTotal.getFont().deriveFont(14f));
        JPanel conteudo = new JPanel(new BorderLayout(0, 8));
        conteudo.add(f, BorderLayout.CENTER);
        conteudo.add(lblTotal, BorderLayout.SOUTH);

        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { total(); }
            public void removeUpdate(DocumentEvent e) { total(); }
            public void changedUpdate(DocumentEvent e) { total(); }
        };
        for (JTextField x : new JTextField[]{txtPrincipal, txtJuros, txtMulta, txtDesconto}) x.getDocument().addDocumentListener(dl);

        JButton btnOk = Ui.icone(Ui.botaoPrincipal(pagar ? "Confirmar pagamento" : "Confirmar recebimento"), Icones.Tipo.CONFIRMAR);
        JButton btnCancelar = Ui.botao("Cancelar", Icones.Tipo.CANCELAR);
        btnOk.addActionListener(e -> confirmar());
        btnCancelar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnOk);
        bts.add(btnCancelar);
        setContentPane(Ui.janela(conteudo, bts));
        getRootPane().setDefaultButton(btnOk);
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::dispose);
        total();
        pack();
        setLocationRelativeTo(pai);
        SwingUtilities.invokeLater(() -> { txtPrincipal.requestFocusInWindow(); txtPrincipal.selectAll(); });
    }

    private void calcularEncargos() {
        BigDecimal p = Fmt.ler(txtPrincipal.getText());
        if (p == null) return;
        int dias = Math.max(0, t.dias());
        BigDecimal multa = p.multiply(Fmt.lerOuZero(txtMultaPct.getText())).divide(new BigDecimal(100), 2, RoundingMode.HALF_UP);
        BigDecimal juros = p.multiply(Fmt.lerOuZero(txtJurosPct.getText())).multiply(new BigDecimal(dias))
                .divide(new BigDecimal(3000), 2, RoundingMode.HALF_UP);
        txtMulta.setText(Fmt.moeda(multa));
        txtJuros.setText(Fmt.moeda(juros));
    }

    private void total() {
        BigDecimal p = Fmt.ler(txtPrincipal.getText());
        if (p == null) {
            lblTotal.setText("<html><font color='#BB0000'>Informe o valor da parcela.</font></html>");
            return;
        }
        BigDecimal tot = p.add(Fmt.lerOuZero(txtJuros.getText())).add(Fmt.lerOuZero(txtMulta.getText())).subtract(Fmt.lerOuZero(txtDesconto.getText()));
        BigDecimal resta = t.saldo().subtract(p);
        String s = "<html>Total " + (pagar ? "pago" : "recebido") + ": <b><font color='#0A6ED1'>" + Fmt.reais(Fmt.duas(tot)) + "</font></b>";
        if (resta.signum() > 0) s += " &nbsp; <font color='#E9730C'>baixa parcial — ficará em aberto " + Fmt.reais(resta) + "</font>";
        else if (resta.signum() < 0) s += " &nbsp; <font color='#BB0000'>maior que o saldo</font>";
        else s += " &nbsp; <font color='#107E3E'>quita o título</font>";
        lblTotal.setText(s + "</html>");
    }

    private void confirmar() {
        Date d = DialogoTitulo.lerData(txtData.getText());
        if (d == null) {
            Ui.aviso(this, "Data inválida (dd/mm/aaaa).");
            return;
        }
        if (d.after(new Date())) {
            if (!Ui.confirma(this, "A data do " + (pagar ? "pagamento" : "recebimento") + " é futura (" + Fmt.data(d) + "). Confirmar assim mesmo?")) return;
        }
        BigDecimal p = Fmt.ler(txtPrincipal.getText());
        BigDecimal j = Fmt.ler(txtJuros.getText().trim().isEmpty() ? "0" : txtJuros.getText());
        BigDecimal m = Fmt.ler(txtMulta.getText().trim().isEmpty() ? "0" : txtMulta.getText());
        BigDecimal ds = Fmt.ler(txtDesconto.getText().trim().isEmpty() ? "0" : txtDesconto.getText());
        if (p == null || j == null || m == null || ds == null) {
            Ui.aviso(this, "Valores inválidos.");
            return;
        }
        try {
            new FinanceiroDAO().baixar(t.id, d, Fmt.duas(p), Fmt.duas(j), Fmt.duas(m), Fmt.duas(ds), String.valueOf(cbForma.getSelectedItem()),
                    txtObs.getText().trim(), Sessao.login(), ContasBanco.escolhida(cbConta));
            BigDecimal tot = Fmt.duas(p.add(j).add(m).subtract(ds));
            Ui.sucesso(getOwner(), (pagar ? "Pagamento" : "Recebimento") + " registrado: " + t.pessoa + " — " + Fmt.reais(tot)
                    + (p.compareTo(t.saldo()) < 0 ? " (parcial)" : ""));
            feito = true;
            dispose();
        } catch (Exception e) {
            Ui.erro(this, "Não foi possível registrar", e);
        }
    }

    // =====================================================================
    /** Baixa varios titulos pelo saldo, mesma data e forma. Devolve quantos foram baixados. */
    public static int lote(Component pai, List<Titulo> titulos) {
        boolean pagar = titulos.get(0).pagar();
        BigDecimal soma = BigDecimal.ZERO;
        for (Titulo x : titulos) soma = soma.add(x.saldo());
        JTextField data = new JTextField(Fmt.data(new Date()), 9);
        JComboBox<String> forma = new JComboBox<>(Titulo.FORMAS);
        forma.setSelectedItem(titulos.get(0).forma.isEmpty() ? "DINHEIRO" : titulos.get(0).forma);
        JComboBox<BancoDAO.ContaBanco> conta = ContasBanco.combo();
        Ui.Form f = new Ui.Form();
        f.secao((pagar ? "Pagar " : "Receber ") + titulos.size() + " títulos pelo saldo");
        f.campo("Total:", valor("<b>" + Fmt.reais(soma) + "</b> &nbsp; (sem juros, multa ou desconto)"), 3, 1).linha();
        f.campo("Data:", data, 1, 0).campo("Forma:", forma, 1, 0).linha();
        f.campo("Banco / caixa:", conta, 3, 1).linha();
        while (true) {
            if (JOptionPane.showConfirmDialog(pai, f, pagar ? "Pagamento em lote" : "Recebimento em lote", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return 0;
            Date d = DialogoTitulo.lerData(data.getText());
            if (d == null) {
                Ui.aviso(pai, "Data inválida (dd/mm/aaaa).");
                continue;
            }
            FinanceiroDAO dao = new FinanceiroDAO();
            int contaId = ContasBanco.escolhida(conta);
            int ok = 0;
            StringBuilder erros = new StringBuilder();
            for (Titulo x : titulos) {
                try {
                    dao.baixar(x.id, d, x.saldo(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, String.valueOf(forma.getSelectedItem()),
                            "baixa em lote", Sessao.login(), contaId);
                    ok++;
                } catch (Exception e) {
                    erros.append(x.pessoa).append(" ").append(Fmt.data(x.vencimento)).append(": ").append(e.getMessage()).append('\n');
                }
            }
            if (erros.length() > 0) Ui.aviso(pai, ok + " título(s) baixado(s). Com problema:\n" + erros);
            else Ui.sucesso(pai, ok + " título(s) " + (pagar ? "pagos" : "recebidos") + " — " + Fmt.reais(soma));
            return ok;
        }
    }

    static JLabel valor(String html) {
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setForeground(TemaPadrao.TEXTO);
        return l;
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
