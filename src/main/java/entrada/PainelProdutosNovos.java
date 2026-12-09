package entrada;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Aba "Produtos novos": relacao dos produtos cadastrados pelas notas de entrada
 * (acao "Cadastrar novo"), com codigo, controle, estoque atual e localizacao.
 */
public class PainelProdutosNovos extends JPanel {

    private final Window dono;
    private final ConsultaEntradaRepository repo = new ConsultaEntradaRepository();

    private final JTextField txtDe = UiConsulta.campoData(UiConsulta.diasAtras(30));
    private final JTextField txtAte = UiConsulta.campoData(new Date());
    private final JTextField txtFiltro = new JTextField(14);
    private final JCheckBox chkSemLocal = new JCheckBox("Só sem localização");
    private final JCheckBox chkComEstoque = new JCheckBox("Só com estoque");
    private final JLabel lblResumo = new JLabel(" ");

    private final DefaultTableModel modelo = UiConsulta.modelo("Entrada", "Nota", "Fornecedor", "Código", "Controle",
            "Descrição", "Un", "Qtd entr.", "Estoque", "Localização", "Custo", "Preço");
    private final JTable tabela = UiConsulta.tabela(modelo,
            new int[]{100, 52, 110, 56, 52, 214, 34, 60, 60, 150, 56, 58});
    private final List<ConsultaEntradaRepository.ItemLancado> linhas = new ArrayList<>();
    private boolean carregado = false;

    public PainelProdutosNovos(Window dono) {
        super(new BorderLayout(4, 4));
        this.dono = dono;
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        filtros.add(UiConsulta.rotulo("Entrada de:"));
        filtros.add(txtDe);
        filtros.add(UiConsulta.rotulo("até:"));
        filtros.add(txtAte);
        JLabel lf = UiConsulta.rotulo("Filtro:");
        lf.setToolTipText("Parte da descrição, código do produto ou nome do fornecedor");
        txtFiltro.setToolTipText(lf.getToolTipText());
        filtros.add(lf);
        filtros.add(txtFiltro);
        filtros.add(chkSemLocal);
        filtros.add(chkComEstoque);
        JButton btnConsultar = UiConsulta.botao("Consultar");
        btnConsultar.setFont(btnConsultar.getFont().deriveFont(Font.BOLD));
        filtros.add(btnConsultar);
        btnConsultar.addActionListener(e -> consultar());
        txtFiltro.addActionListener(e -> consultar());
        chkSemLocal.addActionListener(e -> preencher());
        chkComEstoque.addActionListener(e -> preencher());

        tabela.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tabela.setDefaultRenderer(Object.class, new Renderizador());

        JPanel rodape = new JPanel(new BorderLayout());
        rodape.add(lblResumo, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnSel = UiConsulta.botao("Etiquetas dos selecionados...");
        JButton btnTodos = UiConsulta.botao("Etiquetas de todos...");
        btnTodos.setFont(btnTodos.getFont().deriveFont(Font.BOLD));
        btnSel.addActionListener(e -> etiquetas(true));
        btnTodos.addActionListener(e -> etiquetas(false));
        bts.add(btnSel);
        bts.add(btnTodos);
        rodape.add(bts, BorderLayout.EAST);

        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(BorderFactory.createTitledBorder("Produtos cadastrados pelas notas de entrada"));
        add(filtros, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(rodape, BorderLayout.SOUTH);
    }

    public void atualizarSeVazio() {
        if (!carregado) consultar();
    }

    public void marcarDesatualizado() {
        carregado = false;
        txtAte.setText(UiConsulta.data(new Date()));
    }

    private final List<ConsultaEntradaRepository.ItemLancado> todos = new ArrayList<>();

    private void consultar() {
        final Date de, ate;
        try {
            de = UiConsulta.lerData(txtDe);
            ate = UiConsulta.lerData(txtAte);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Produtos novos", JOptionPane.WARNING_MESSAGE);
            return;
        }
        carregado = true;
        final String filtro = txtFiltro.getText();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<List<ConsultaEntradaRepository.ItemLancado>, Void>() {
            @Override protected List<ConsultaEntradaRepository.ItemLancado> doInBackground() throws Exception {
                return repo.produtosNovos(de, ate, filtro);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                todos.clear();
                try {
                    todos.addAll(get());
                } catch (Exception e) {
                    lblResumo.setText("Erro na consulta.");
                    JOptionPane.showMessageDialog(PainelProdutosNovos.this, "Não foi possível consultar os produtos novos:\n"
                            + UiConsulta.causa(e), "Produtos novos", JOptionPane.ERROR_MESSAGE);
                }
                preencher();
            }
        }.execute();
    }

    /** Aplica os filtros de tela (sem localizacao / com estoque) sem ir ao banco de novo. */
    private void preencher() {
        modelo.setRowCount(0);
        linhas.clear();
        int semLocal = 0;
        for (ConsultaEntradaRepository.ItemLancado it : todos) {
            if (!it.temProduto()) continue;
            if (chkSemLocal.isSelected() && !it.localizacao.isEmpty()) continue;
            if (chkComEstoque.isSelected() && it.estoqueAtual.signum() <= 0) continue;
            linhas.add(it);
            if (it.localizacao.isEmpty()) semLocal++;
            modelo.addRow(new Object[]{UiConsulta.dataHora(it.dataEntrada), it.numeroNota, it.fornecedor, it.codigoProduto,
                    it.controle, it.descricaoProduto, it.unidade, UiConsulta.num(it.qtdEstoque),
                    UiConsulta.num(it.estoqueAtual), it.localizacao.isEmpty() ? "(sem localização)" : it.localizacao,
                    UiConsulta.dinheiro(it.custoUnitario), UiConsulta.dinheiro(it.preco)});
        }
        lblResumo.setText("<html><b>" + linhas.size() + "</b> produto(s) novo(s)"
                + (semLocal > 0 ? " &nbsp;•&nbsp; <font color='#b05000'><b>" + semLocal
                + "</b> sem localização (cadastre em Produtos)</font>" : "") + "</html>");
    }

    private void etiquetas(boolean somenteSelecionados) {
        List<DialogoEtiquetas.Linha> l = new ArrayList<>();
        if (somenteSelecionados) {
            int[] sel = tabela.getSelectedRows();
            if (sel.length == 0) {
                JOptionPane.showMessageDialog(this, "Selecione os produtos (Ctrl+clique para vários).", "Etiquetas",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            for (int v : sel) l.add(DialogoEtiquetas.Linha.de(linhas.get(tabela.convertRowIndexToModel(v))));
        } else {
            for (ConsultaEntradaRepository.ItemLancado it : linhas) l.add(DialogoEtiquetas.Linha.de(it));
        }
        if (l.isEmpty()) return;
        new DialogoEtiquetas(dono, "Produtos novos", l).setVisible(true);
    }

    private class Renderizador extends javax.swing.table.DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            int m = t.convertColumnIndexToModel(c);
            ConsultaEntradaRepository.ItemLancado it = linhas.get(t.convertRowIndexToModel(r));
            if (!sel) {
                setBackground(Color.WHITE);
                setForeground(m == 9 && it.localizacao.isEmpty() ? new Color(176, 80, 0) : Color.BLACK);
            }
            setFont(getFont().deriveFont(m == 3 || m == 8 ? Font.BOLD : Font.PLAIN));
            setHorizontalAlignment(m == 1 || m == 3 || m == 4 || m == 7 || m == 8 || m >= 10
                    ? SwingConstants.RIGHT : SwingConstants.LEFT);
            return this;
        }
    }
}
