package entrada;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Aba "Notas lançadas": consulta das notas que entraram pela Entrada de NF-e.
 * Em cima as notas do periodo; embaixo os itens da nota selecionada com o codigo do produto,
 * o estoque atual e a localizacao. Daqui tambem saem as etiquetas de identificacao.
 */
public class PainelNotasEntrada extends JPanel {

    private final Window dono;
    private final ConsultaEntradaRepository repo = new ConsultaEntradaRepository();

    private final JTextField txtDe = UiConsulta.campoData(UiConsulta.diasAtras(30));
    private final JTextField txtAte = UiConsulta.campoData(new Date());
    private final JTextField txtFiltro = new JTextField(16);
    private final JLabel lblResumo = new JLabel(" ");
    private final JLabel lblItens = new JLabel(" ");

    private final DefaultTableModel mNotas = UiConsulta.modelo("Entrada", "Nº nota", "Série", "Fornecedor", "CNPJ",
            "Emissão", "Itens", "Novos", "Valor total", "Origem", "ID");
    private final JTable tNotas = UiConsulta.tabela(mNotas,
            new int[]{100, 58, 40, 290, 120, 78, 45, 45, 85, 50, 45}, 1, 6, 7, 8, 10);
    private final DefaultTableModel mItens = UiConsulta.modelo("Item", "Código", "Controle", "Descrição (cadastro)",
            "Ação", "Un", "Qtd entr.", "Estoque", "Localização", "Custo", "Preço");
    private final JTable tItens = UiConsulta.tabela(mItens,
            new int[]{36, 58, 54, 300, 70, 34, 62, 62, 170, 60, 62}); // alinhamento/cores no RenderizadorItens

    private final List<ConsultaEntradaRepository.NotaLancada> notas = new ArrayList<>();
    private final List<ConsultaEntradaRepository.ItemLancado> itens = new ArrayList<>();
    private boolean carregado = false;

    public PainelNotasEntrada(Window dono) {
        super(new BorderLayout(4, 4));
        this.dono = dono;
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        filtros.add(UiConsulta.rotulo("Entrada de:"));
        filtros.add(txtDe);
        filtros.add(UiConsulta.rotulo("até:"));
        filtros.add(txtAte);
        JLabel lf = UiConsulta.rotulo("Fornecedor / CNPJ / nº / chave:");
        txtFiltro.setToolTipText("Parte do nome do fornecedor, CNPJ, número da nota ou a chave de acesso");
        filtros.add(lf);
        filtros.add(txtFiltro);
        JButton btnConsultar = botaoGrande("Consultar", new Color(0, 105, 180));
        filtros.add(btnConsultar);
        filtros.add(lblResumo);
        btnConsultar.addActionListener(e -> consultar());
        txtFiltro.addActionListener(e -> consultar());
        txtDe.addActionListener(e -> consultar());
        txtAte.addActionListener(e -> consultar());

        tNotas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tNotas.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) carregarItens();
        });
        tItens.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tItens.setDefaultRenderer(Object.class, new RenderizadorItens());

        JScrollPane spNotas = new JScrollPane(tNotas);
        spNotas.setBorder(BorderFactory.createTitledBorder("Notas lançadas"));

        JPanel painelItens = new JPanel(new BorderLayout(4, 2));
        painelItens.setBorder(BorderFactory.createTitledBorder("Itens da nota selecionada"));
        painelItens.add(new JScrollPane(tItens), BorderLayout.CENTER);
        JPanel rodapeItens = new JPanel(new BorderLayout());
        rodapeItens.add(lblItens, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        JButton btnEtqNota = botaoGrande("Etiquetas da nota...", new Color(40, 167, 69));
        JButton btnEtqSel = botaoGrande("Etiquetas dos selecionados...", new Color(0, 123, 255));
        btnEtqNota.addActionListener(e -> etiquetas(false));
        btnEtqSel.addActionListener(e -> etiquetas(true));
        bts.add(btnEtqNota);
        bts.add(btnEtqSel);
        rodapeItens.add(bts, BorderLayout.WEST);
        painelItens.add(rodapeItens, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, spNotas, painelItens);
        split.setResizeWeight(0.42);
        split.setBorder(null);

        add(filtros, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    /** Botao maior, colorido, texto branco em negrito. */
    private static JButton botaoGrande(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 13f));
        b.setMargin(new Insets(6, 16, 6, 16));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Chamado ao abrir a aba: so consulta na primeira vez (ou depois de incluir uma nota). */
    public void atualizarSeVazio() {
        if (!carregado) consultar();
    }

    public void marcarDesatualizado() {
        carregado = false;
        txtAte.setText(UiConsulta.data(new Date()));
    }

    private void consultar() {
        final Date de, ate;
        try {
            de = UiConsulta.lerData(txtDe);
            ate = UiConsulta.lerData(txtAte);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Notas lançadas", JOptionPane.WARNING_MESSAGE);
            return;
        }
        carregado = true;
        final String filtro = txtFiltro.getText();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        final util.JanelaProcessando jp = util.JanelaProcessando.abrir(this, "Notas lançadas",
                "Consultando as notas que deram entrada...");
        new SwingWorker<List<ConsultaEntradaRepository.NotaLancada>, Void>() {
            @Override protected List<ConsultaEntradaRepository.NotaLancada> doInBackground() throws Exception {
                return repo.listarNotas(de, ate, filtro);
            }
            @Override protected void done() {
                jp.fechar();
                setCursor(Cursor.getDefaultCursor());
                notas.clear();
                mNotas.setRowCount(0);
                mItens.setRowCount(0);
                itens.clear();
                lblItens.setText(" ");
                try {
                    notas.addAll(get());
                } catch (Exception e) {
                    lblResumo.setText("Erro na consulta.");
                    JOptionPane.showMessageDialog(PainelNotasEntrada.this, "Não foi possível consultar as notas:\n"
                            + UiConsulta.causa(e), "Notas lançadas", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                BigDecimal total = BigDecimal.ZERO;
                int novos = 0;
                for (ConsultaEntradaRepository.NotaLancada n : notas) {
                    mNotas.addRow(new Object[]{UiConsulta.dataHora(n.dataEntrada), n.numero, n.serie, n.fornecedor,
                            FornecedorRepository.formatarDocumento(n.cnpj), UiConsulta.data(n.dataEmissao), n.qtdItens,
                            n.qtdNovos == 0 ? "" : n.qtdNovos, UiConsulta.dinheiro(n.valorTotal), n.origem, n.id});
                    total = total.add(n.valorTotal);
                    novos += n.qtdNovos;
                }
                lblResumo.setText("<html>&nbsp;&nbsp;<b>" + notas.size() + "</b> nota(s) &nbsp;•&nbsp; Total <b>R$ "
                        + UiConsulta.dinheiro(total) + "</b> &nbsp;•&nbsp; <b>" + novos + "</b> produto(s) novo(s)</html>");
                if (!notas.isEmpty()) tNotas.setRowSelectionInterval(0, 0);
            }
        }.execute();
    }

    private ConsultaEntradaRepository.NotaLancada notaSelecionada() {
        int v = tNotas.getSelectedRow();
        return v < 0 ? null : notas.get(tNotas.convertRowIndexToModel(v));
    }

    private void carregarItens() {
        final ConsultaEntradaRepository.NotaLancada n = notaSelecionada();
        mItens.setRowCount(0);
        itens.clear();
        if (n == null) { lblItens.setText(" "); return; }
        lblItens.setText("Carregando os itens da nota " + n.numero + "...");
        final util.JanelaProcessando jp = util.JanelaProcessando.abrir(this, "Notas lançadas",
                "Carregando os itens da nota Nº " + n.numero + " - " + n.fornecedor);
        new SwingWorker<List<ConsultaEntradaRepository.ItemLancado>, Void>() {
            @Override protected List<ConsultaEntradaRepository.ItemLancado> doInBackground() throws Exception {
                return repo.itensDaNota(n.id);
            }
            @Override protected void done() {
                jp.fechar();
                if (n != notaSelecionada()) return; // trocou de nota enquanto carregava
                try {
                    itens.addAll(get());
                } catch (Exception e) {
                    lblItens.setText("Erro ao carregar os itens: " + UiConsulta.causa(e));
                    return;
                }
                BigDecimal unidades = BigDecimal.ZERO;
                for (ConsultaEntradaRepository.ItemLancado it : itens) {
                    boolean ign = !it.temProduto();
                    mItens.addRow(new Object[]{it.nItem, ign ? "" : it.codigoProduto, ign ? "" : it.controle,
                            it.descricaoProduto, textoAcao(it.acao), it.unidade, UiConsulta.num(it.qtdEstoque),
                            ign ? "" : UiConsulta.num(it.estoqueAtual), it.localizacao,
                            UiConsulta.dinheiro(it.custoUnitario), ign ? "" : UiConsulta.dinheiro(it.preco)});
                    if (!ign) unidades = unidades.add(it.qtdEstoque);
                }
                lblItens.setText("<html>Nota <b>" + n.numero + "</b> - " + n.fornecedor + " &nbsp;•&nbsp; <b>"
                        + itens.size() + "</b> item(ns) &nbsp;•&nbsp; <b>" + UiConsulta.num(unidades)
                        + "</b> unidade(s) no estoque</html>");
            }
        }.execute();
    }

    static String textoAcao(String a) {
        if ("CADASTRAR".equalsIgnoreCase(a)) return "NOVO";
        if ("IGNORAR".equalsIgnoreCase(a)) return "Ignorado";
        return "Vinculado";
    }

    private void etiquetas(boolean somenteSelecionados) {
        ConsultaEntradaRepository.NotaLancada n = notaSelecionada();
        if (n == null) {
            JOptionPane.showMessageDialog(this, "Selecione uma nota.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<DialogoEtiquetas.Linha> linhas = new ArrayList<>();
        int[] sel = tItens.getSelectedRows();
        if (somenteSelecionados && sel.length == 0) {
            JOptionPane.showMessageDialog(this, "Selecione os itens (Ctrl+clique para vários).", "Etiquetas",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (somenteSelecionados) {
            for (int v : sel) adicionar(linhas, itens.get(tItens.convertRowIndexToModel(v)));
        } else {
            for (ConsultaEntradaRepository.ItemLancado it : itens) adicionar(linhas, it);
        }
        if (linhas.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nenhum item com produto no cadastro (itens ignorados não têm etiqueta).",
                    "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new DialogoEtiquetas(dono, "Nota " + n.numero + " - " + n.fornecedor, linhas).setVisible(true);
    }

    private static void adicionar(List<DialogoEtiquetas.Linha> linhas, ConsultaEntradaRepository.ItemLancado it) {
        if (!it.temProduto()) return;
        linhas.add(DialogoEtiquetas.Linha.de(it));
    }

    /** NOVO em laranja, Ignorado em cinza. */
    private class RenderizadorItens extends javax.swing.table.DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            ConsultaEntradaRepository.ItemLancado it = itens.get(t.convertRowIndexToModel(r));
            if (!sel) {
                setBackground(it.novo() ? new Color(255, 232, 210) : !it.temProduto() ? new Color(232, 232, 232) : Color.WHITE);
                setForeground(Color.BLACK);
            }
            int m = t.convertColumnIndexToModel(c);
            boolean negrito = m == 1 || m == 6 || m == 7;
            setFont(getFont().deriveFont(negrito ? Font.BOLD : Font.PLAIN));
            setHorizontalAlignment(m == 0 || m == 1 || m == 2 || m == 6 || m == 7 || m >= 9
                    ? SwingConstants.RIGHT : SwingConstants.LEFT);
            setToolTipText(m == 3 ? "<html>Na nota: " + it.descricaoNota + "</html>" : null);
            return this;
        }
    }
}
