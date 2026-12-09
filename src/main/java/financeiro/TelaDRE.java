package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RL06 - DRE gerencial: receitas, custos, lucro bruto, despesas e resultado pelo plano de contas (CT01),
 * regime de caixa ou competencia, custo pelo CMV ou pelas compras, e opcionalmente por centro de custo.
 */
public class TelaDRE extends JPanel {

    private final GerencialDAO dao = new GerencialDAO();
    private final Periodo periodo = new Periodo(0);
    private final JComboBox<String> cbRegime = new JComboBox<>(new String[]{"Regime de caixa", "Regime de competência"});
    private final JComboBox<String> cbCusto = new JComboBox<>(new String[]{"Custo = CMV das vendas", "Custo = compras lançadas"});
    private final JCheckBox chkCentro = new JCheckBox("Por centro de custo");
    private DefaultTableModel modelo = Ui.modelo("Código", "Conta", "Total", "% receita");
    private final JTable tabela = new JTable(modelo);
    /** Linhas exibidas: LinhaDre, ou String "LB"/"RES"/"REC" para as linhas calculadas. */
    private final List<Object> exibidas = new ArrayList<>();
    private final GraficoBarras grafico = new GraficoBarras();
    private final JLabel lblInfo = new JLabel(" ");
    private GerencialDAO.Dre dre;
    /** Parametros da ultima consulta exibida (o detalhamento da conta usa estes, nao o que esta digitado nos campos). */
    private java.util.Date ultDe, ultAte;
    private boolean ultCaixa, ultCmv;
    private String ultPeriodo = "";

    public TelaDRE() {
        super(new BorderLayout(0, 0));
        chkCentro.setOpaque(false);
        JPanel crit = periodo.criterios(this::consultar, cbRegime, cbCusto, chkCentro);
        cbRegime.setToolTipText("Caixa: pelo que foi pago / recebido no período. Competência: pelo vencimento dos títulos.");
        cbCusto.setToolTipText("CMV: quantidade vendida x custo do produto (as compras de mercadoria 2.1 viram estoque). Compras: o que foi lançado em 2.1.");
        JToolBar barra = Ui.barraAplicacao();
        barra.add(Ui.botaoBarra("Imprimir (PDF)", Icones.Tipo.PDF, this::pdf));
        barra.add(Ui.botaoBarra("Plano de contas (CT01)", Icones.Tipo.PASTA, () -> abrir("CT01")));
        barra.add(Ui.botaoBarra("Fluxo de caixa (FI03)", Icones.Tipo.TRANSACAO, () -> abrir("FI03")));

        tabela.setRowHeight(24);
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.getTableHeader().setFont(tabela.getTableHeader().getFont().deriveFont(Font.BOLD));
        tabela.setDefaultEditor(Object.class, null);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, v, s, f, row, col);
                Object o = row < exibidas.size() ? exibidas.get(row) : null;
                boolean calc = o instanceof String;
                GerencialDAO.LinhaDre l = o instanceof GerencialDAO.LinhaDre ? (GerencialDAO.LinhaDre) o : null;
                boolean negrito = calc || l != null && !l.analitica;
                setFont(getFont().deriveFont(negrito ? Font.BOLD : Font.PLAIN));
                setHorizontalAlignment(col >= 2 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                int recuo = l != null && col == 1 ? 6 + 18 * (l.nivel() - 1) : 4;
                setBorder(new EmptyBorder(0, recuo, 0, 6));
                if (!s) {
                    Color fg = TemaPadrao.TEXTO;
                    if (col >= 2 && v != null && String.valueOf(v).startsWith("-")) fg = Ui.VERMELHO;
                    if (l != null && col == 0) fg = Ui.CINZA;
                    if (calc && "RES".equals(o) && col >= 2 && v != null && !String.valueOf(v).startsWith("-")) fg = Ui.VERDE;
                    setForeground(fg);
                    setBackground(calc ? ("RES".equals(o) ? new Color(0xDD, 0xEB, 0xF7) : TemaPadrao.BARRA)
                            : l != null && l.nivel() == 1 ? TemaPadrao.LINHA_ALTERNADA : t.getBackground());
                }
                return this;
            }
        });
        // clique na conta -> popup com os registros; clique no registro -> contas a pagar / receber
        tabela.setToolTipText("Duplo clique (ou Enter) na conta para ver os registros que a compõem");
        tabela.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() != 2) return;
                int row = tabela.rowAtPoint(e.getPoint()), col = tabela.columnAtPoint(e.getPoint());
                if (row >= 0) detalhar(row, col);
            }
        });
        tabela.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "detalhar");
        tabela.getActionMap().put("detalhar", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                int row = tabela.getSelectedRow();
                if (row >= 0) detalhar(row, 2);
            }
        });
        grafico.setPreferredSize(new Dimension(380, 300));
        JScrollPane sp = new JScrollPane(tabela);
        JPanel centro = new JPanel(new BorderLayout(8, 0));
        centro.setBorder(new EmptyBorder(6, 8, 0, 8));
        centro.add(sp, BorderLayout.CENTER);
        JPanel lado = new JPanel(new BorderLayout());
        lado.add(Periodo.moldura(grafico), BorderLayout.NORTH);
        centro.add(lado, BorderLayout.EAST);
        JPanel norte = new JPanel(new BorderLayout());
        norte.add(crit, BorderLayout.NORTH);
        norte.add(barra, BorderLayout.SOUTH);
        lblInfo.setBorder(new EmptyBorder(5, 10, 5, 10));
        add(norte, BorderLayout.NORTH);
        add(centro, BorderLayout.CENTER);
        add(lblInfo, BorderLayout.SOUTH);
        Ui.atalho(this, KeyEvent.VK_F8, 0, this::consultar);
        consultar();
    }

    private void abrir(String cod) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof TelaPrincipal) ((TelaPrincipal) w).executar(cod);
    }

    private void consultar() {
        if (!periodo.valido(this)) return;
        boolean caixa = cbRegime.getSelectedIndex() == 0, cmv = cbCusto.getSelectedIndex() == 0, cc = chkCentro.isSelected();
        java.util.Date de = periodo.de(), ate = periodo.ate();
        String texto = periodo.texto();
        Ui.segundoPlano(this, () -> dao.dre(de, ate, caixa, cmv, cc), (GerencialDAO.Dre r) -> {
            ultDe = de;
            ultAte = ate;
            ultCaixa = caixa;
            ultCmv = cmv;
            ultPeriodo = texto;
            mostrar(r);
        }, "DRE gerencial");
    }

    /**
     * Abre o popup com os registros da conta clicada. Coluna do DRE por centro de custo (a partir da 5a coluna)
     * detalha so aquele centro; as demais detalham o total. As linhas calculadas (= LUCRO BRUTO / = RESULTADO) nao abrem.
     */
    private void detalhar(int row, int col) {
        if (dre == null || ultDe == null || row >= exibidas.size()) return;
        Object o = exibidas.get(row);
        if (!(o instanceof GerencialDAO.LinhaDre)) return;
        GerencialDAO.LinhaDre l = (GerencialDAO.LinhaDre) o;
        int colunaDre = col >= 4 ? col - 3 : 0;
        if (colunaDre >= l.valores.length) colunaDre = 0;
        if (l.valores[colunaDre].signum() == 0) {
            Ui.status(this, "A conta " + l.codigo + " não tem valor " + (colunaDre > 0 ? "nessa coluna" : "no período") + ".", Ui.MSG_INFO);
            return;
        }
        DialogoDetalheConta.abrir(this, dao, l, dre, colunaDre, ultDe, ultAte, ultCaixa, ultCmv, ultPeriodo);
    }

    /** Monta as linhas da tabela / PDF: grupos 1 e 2, = LUCRO BRUTO, demais grupos, = RESULTADO. */
    private List<Object> ordem(GerencialDAO.Dre r) {
        List<Object> o = new ArrayList<>();
        boolean lb = false;
        for (GerencialDAO.LinhaDre l : r.linhas) {
            String g = l.codigo.split("\\.")[0];
            if (!lb && !g.equals("1") && !g.equals("2")) {
                o.add("LB");
                lb = true;
            }
            o.add(l);
        }
        if (!lb) o.add("LB");
        o.add("RES");
        return o;
    }

    private String nome(Object o) {
        if ("LB".equals(o)) return "= LUCRO BRUTO (receitas - custos)";
        if ("RES".equals(o)) return "= RESULTADO DO PERÍODO";
        GerencialDAO.LinhaDre l = (GerencialDAO.LinhaDre) o;
        String n = l.nivel() == 1 && "D".equals(l.tipo) && !l.codigo.equals("9") ? "(-) " + l.nome : l.nome;
        return l.nota.isEmpty() ? n : n + "  [" + l.nota + "]";
    }

    private BigDecimal[] valores(Object o) {
        if ("LB".equals(o)) return dre.lucroBruto;
        if ("RES".equals(o)) return dre.resultado;
        return ((GerencialDAO.LinhaDre) o).valores;
    }

    private String[] linha(Object o) {
        int nc = dre.colunas.size();
        String[] x = new String[3 + nc];
        x[0] = o instanceof GerencialDAO.LinhaDre ? ((GerencialDAO.LinhaDre) o).codigo : "";
        x[1] = nome(o);
        BigDecimal[] v = valores(o);
        x[2] = Fmt.moeda(v[0]);
        x[3] = TelaVendasOperador.pct(v[0], dre.receitas[0]);
        for (int i = 1; i < nc; i++) x[3 + i] = Fmt.moeda(v[i]);
        return x;
    }

    void mostrar(GerencialDAO.Dre r) {
        dre = r;
        List<String> cols = new ArrayList<>();
        cols.add("Código");
        cols.add("Conta");
        cols.add("Total");
        cols.add("% receita");
        for (int i = 1; i < r.colunas.size(); i++) cols.add(r.colunas.get(i));
        modelo = new DefaultTableModel(cols.toArray(), 0);
        exibidas.clear();
        exibidas.addAll(ordem(r));
        for (Object o : exibidas) modelo.addRow(linha(o));
        tabela.setModel(modelo);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(70);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(340);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(110);
        tabela.getColumnModel().getColumn(3).setPreferredWidth(75);
        for (int i = 4; i < cols.size(); i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(110);

        double rec = r.receitas[0].doubleValue(), cus = r.custos[0].doubleValue(), des = r.despesas[0].doubleValue(), res = r.resultado[0].doubleValue();
        grafico.dados("Resultado do período", periodo.texto(), new String[]{"Receitas", "Custos", "Despesas", "Resultado"}, false,
                new GraficoBarras.Serie("", GraficoBarras.AZUL, new double[]{rec, -cus, -des, res}).negativo(GraficoBarras.LARANJA))
                .vazio("Sem movimento no período.");
        lblInfo.setText("<html>" + DialogoBaixa.esc(r.regime) + " &nbsp;|&nbsp; " + DialogoBaixa.esc(r.custo) + "<br>"
                + "Vendas PDV <b>" + Fmt.reais(r.vendasPdv) + "</b> (" + r.vendasQtd + " venda(s)) &nbsp;|&nbsp; CMV estimado <b>" + Fmt.reais(r.cmv)
                + "</b> &nbsp;|&nbsp; compras de mercadoria (2.1) <b>" + Fmt.reais(r.comprasMercadorias) + "</b>"
                + (cbCusto.getSelectedIndex() == 0 ? " <font color='#2E4F7A'>(viram estoque - fora do resultado)</font>" : "")
                + " &nbsp;|&nbsp; margem <b>" + TelaVendasOperador.pct(r.resultado[0], r.receitas[0]) + "</b></html>");
    }

    private void pdf() {
        if (dre == null) { Ui.aviso(this, "Execute o relatório primeiro (F8)."); return; }
        int nc = dre.colunas.size();
        List<String[]> l = new ArrayList<>();
        for (Object o : exibidas) {
            String[] x = linha(o);
            boolean negrito = o instanceof String || !((GerencialDAO.LinhaDre) o).analitica;
            if (o instanceof GerencialDAO.LinhaDre) x[1] = repetir("    ", ((GerencialDAO.LinhaDre) o).nivel() - 1) + x[1];
            if (negrito) x[0] = "**" + x[0];
            l.add(x);
        }
        String[] cols = new String[3 + nc];
        float[] larg = new float[3 + nc];
        int[] dir = new int[1 + nc];
        cols[0] = "Código";
        cols[1] = "Conta";
        cols[2] = "Total";
        cols[3] = "% rec.";
        larg[0] = 7;
        larg[1] = nc > 1 ? 30 : 50;
        larg[2] = 13;
        larg[3] = 7;
        dir[0] = 2;
        dir[1] = 3;
        for (int i = 1; i < nc; i++) {
            cols[3 + i] = dre.colunas.get(i);
            larg[3 + i] = 11;
            dir[1 + i] = 3 + i;
        }
        Map<String, String> ind = new LinkedHashMap<>();
        ind.put("Receitas", Fmt.reais(dre.receitas[0]));
        ind.put("Custos", Fmt.reais(dre.custos[0]));
        ind.put("Lucro bruto", Fmt.reais(dre.lucroBruto[0]));
        ind.put("Despesas", Fmt.reais(dre.despesas[0]));
        ind.put("Resultado", Fmt.reais(dre.resultado[0]));
        List<BufferedImage> imgs = new ArrayList<>();
        imgs.add(grafico.imagem(560, 240));
        String sub = "Período: " + periodo.texto() + "  -  " + dre.regime + "  -  " + dre.custo;
        String rod = "Vendas do PDV: " + Fmt.reais(dre.vendasPdv) + " (" + dre.vendasQtd + ")  |  CMV estimado: " + Fmt.reais(dre.cmv)
                + "  |  Compras de mercadoria (2.1): " + Fmt.reais(dre.comprasMercadorias)
                + ". Contas a receber geradas de pré-venda não entram de novo (já estão nas vendas). Valores sem conta: 9 NÃO CLASSIFICADO.";
        Ui.segundoPlano(this, () -> Relatorios.generico("DRE gerencial", sub, "dre_gerencial", ind, imgs, cols, larg, l, dir, rod),
                (File f) -> TelaPreVendas.abrirArquivo(this, f), "Erro ao gerar o PDF");
    }

    private static String repetir(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(s);
        return b.toString();
    }
}
