package financeiro;

import financeiro.GerencialDAO.RegistroDre;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Popup do DRE gerencial (RL06): lista os registros que formam o valor de uma conta do plano.
 * Duplo clique (ou Enter) no registro abre o Contas a pagar (FI01) ou o Contas a receber (FI02) ja
 * posicionado no titulo; registros de venda do PDV abrem a pre-venda.
 */
final class DialogoDetalheConta extends JDialog {

    private static final int C_DATA = 0, C_VENC = 1, C_TIPO = 2, C_PESSOA = 3, C_DOC = 4, C_PARC = 5, C_DESC = 6, C_CAT = 7, C_CONTA = 8, C_VALOR = 9;

    private final TelaPrincipal principal;
    private final List<RegistroDre> registros;
    private final DefaultTableModel modelo;
    private final JTable tabela;
    private final JButton btnAbrir = Ui.botaoPrincipal("Abrir");

    private DialogoDetalheConta(Window dono, TelaPrincipal principal, String titulo, String subtitulo, boolean caixa, boolean sintetica,
                                List<RegistroDre> registros, BigDecimal esperado) {
        super(dono, titulo, ModalityType.APPLICATION_MODAL);
        this.principal = principal;
        this.registros = registros;

        modelo = new DefaultTableModel(new Object[]{caixa ? "Pagamento" : "Vencimento", "Vencimento", "Tipo", "Pessoa", "Documento", "Parcela",
                "Descrição", "Categoria", "Conta", "Valor (R$)"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) { return c == C_DATA || c == C_VENC ? Date.class : c == C_VALOR ? BigDecimal.class : Object.class; }
        };
        BigDecimal total = BigDecimal.ZERO;
        for (RegistroDre r : registros) {
            modelo.addRow(new Object[]{r.data, r.vencimento, tipoTexto(r), r.pessoa, r.documento, r.titulo() ? r.parcela : "", r.descricao, r.categoria, r.conta, r.valor});
            total = total.add(r.valor);
        }
        tabela = Ui.tabela(modelo, new int[]{88, 88, 90, 220, 100, 60, 240, 150, 55, 100});
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        DefaultTableCellRenderer rend = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                Object m = v instanceof Date ? Fmt.data((Date) v) : v instanceof BigDecimal ? Fmt.moeda((BigDecimal) v) : v;
                super.getTableCellRendererComponent(t, m, s, f, row, col);
                setHorizontalAlignment(v instanceof BigDecimal ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (!s) setForeground(v instanceof BigDecimal && ((BigDecimal) v).signum() < 0 ? Ui.VERMELHO : TemaPadrao.TEXTO);
                return this;
            }
        };
        for (Class<?> k : new Class<?>[]{Object.class, Date.class, BigDecimal.class}) tabela.setDefaultRenderer(k, rend);
        if (!caixa) tabela.removeColumn(tabela.getColumnModel().getColumn(C_VENC));        // data e vencimento sao a mesma coisa
        if (!sintetica) tabela.removeColumn(tabela.getColumn("Conta"));                    // conta folha: todos os registros sao da mesma conta
        tabela.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) habilitar(); });
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) abrirRegistro(); }
        });
        tabela.getActionMap().put("abrir", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { abrirRegistro(); }
        });

        JLabel lblTitulo = new JLabel("<html><b style='font-size:13px'>" + DialogoBaixa.esc(titulo) + "</b><br><font color='#2E4F7A'>"
                + DialogoBaixa.esc(subtitulo) + "</font></html>");
        lblTitulo.setBorder(new EmptyBorder(10, 12, 8, 12));

        boolean confere = total.compareTo(esperado) == 0;
        JLabel lblRodape = new JLabel("<html><b>" + registros.size() + "</b> registro(s) &nbsp;|&nbsp; total <b>" + Fmt.reais(total) + "</b> &nbsp;|&nbsp; "
                + (confere ? "<font color='#107E3E'>● confere com o DRE</font>"
                : "<font color='#BB0000'>● DRE mostra " + Fmt.reais(esperado) + " (diferença " + Fmt.reais(esperado.subtract(total)) + ")</font>") + "</html>");
        JLabel lblDica = new JLabel("Duplo clique no registro abre o Contas a pagar / receber.");
        lblDica.setForeground(Ui.CINZA);

        btnAbrir.setFocusable(false);
        btnAbrir.addActionListener(e -> abrirRegistro());
        JButton btnFechar = Ui.botao("Fechar  Esc");
        btnFechar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        botoes.add(btnAbrir);
        botoes.add(btnFechar);
        JPanel sul = new JPanel(new BorderLayout(8, 2));
        sul.setBorder(new EmptyBorder(8, 12, 10, 12));
        JPanel textos = new JPanel(new GridLayout(0, 1));
        textos.add(lblRodape);
        textos.add(lblDica);
        sul.add(textos, BorderLayout.CENTER);
        sul.add(botoes, BorderLayout.EAST);

        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, TemaPadrao.BORDA));
        setLayout(new BorderLayout());
        add(lblTitulo, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(sul, BorderLayout.SOUTH);

        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(null);
        setSize(Math.min(1100, Toolkit.getDefaultToolkit().getScreenSize().width - 80), 460);
        setLocationRelativeTo(dono);
        habilitar();
        if (!registros.isEmpty()) tabela.setRowSelectionInterval(0, 0);
    }

    // =====================================================================
    /**
     * Carrega os registros da conta em segundo plano e abre o popup.
     * @param colunaCentro -1 = total; 0.. = coluna do DRE por centro de custo (indice em dre.centroIds)
     */
    static void abrir(Component pai, GerencialDAO dao, GerencialDAO.LinhaDre linha, GerencialDAO.Dre dre, int colunaDre,
                      Date de, Date ate, boolean caixa, boolean cmv, String periodoTexto) {
        Window w = SwingUtilities.getWindowAncestor(pai);
        TelaPrincipal principal = w instanceof TelaPrincipal ? (TelaPrincipal) w : null;
        int centro = -1;
        String colunaTxt = "";
        if (colunaDre >= 1 && colunaDre - 1 < dre.centroIds.size()) {
            centro = dre.centroIds.get(colunaDre - 1);
            colunaTxt = "  ·  centro de custo: " + dre.colunas.get(colunaDre);
        }
        final int centroFiltro = centro;
        final String sufixo = colunaTxt;
        BigDecimal esperado = colunaDre >= 1 ? linha.valores[colunaDre] : linha.valores[0];
        Ui.segundoPlano(pai, () -> dao.detalheConta(linha.codigo, de, ate, caixa, cmv, centroFiltro), (List<RegistroDre> regs) -> {
            String titulo = linha.codigo + "  " + linha.nome;
            String sub = periodoTexto + "  ·  " + (caixa ? "regime de caixa (pelo pagamento / recebimento)" : "regime de competência (pelo vencimento)") + sufixo;
            new DialogoDetalheConta(w, principal, titulo, sub, caixa, !linha.analitica, new ArrayList<>(regs), esperado).setVisible(true);
        }, "Detalhamento da conta " + linha.codigo);
    }

    // =====================================================================
    private RegistroDre selecionado() {
        int i = Ui.linha(tabela);
        return i < 0 || i >= registros.size() ? null : registros.get(i);
    }

    private static String tipoTexto(RegistroDre r) {
        switch (r.tipo) {
            case "R": return "A receber";
            case "V": return "Venda PDV";
            case "C": return "CMV (PDV)";
            default: return "A pagar";
        }
    }

    private void habilitar() {
        RegistroDre r = selecionado();
        btnAbrir.setEnabled(r != null && principal != null);
        if (r == null) { btnAbrir.setText("Abrir"); return; }
        btnAbrir.setText(r.titulo() ? ("R".equals(r.tipo) ? "Abrir no Contas a receber (FI02)" : "Abrir no Contas a pagar (FI01)") : "Abrir a pré-venda");
    }

    private void abrirRegistro() {
        RegistroDre r = selecionado();
        if (r == null || principal == null) return;
        dispose();
        if (r.titulo()) principal.abrirTitulo(r.tipo.equals("R") ? Titulo.RECEBER : Titulo.PAGAR, r.tituloId, r.vencimento);
        else principal.abrirPreVenda(r.preVendaId);
    }
}
