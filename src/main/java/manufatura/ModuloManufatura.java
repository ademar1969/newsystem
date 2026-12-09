package manufatura;

import manufatura.ManufaturaRepository.FichaCusto;
import manufatura.ManufaturaRepository.Insumo;
import manufatura.ManufaturaRepository.ItemFormula;
import manufatura.ManufaturaRepository.LinhaCusto;
import manufatura.ManufaturaRepository.Lote;
import manufatura.ManufaturaRepository.Produto;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1.34.0 - MANUFATURA (fábrica de cerveja), módulo separado em tela inteira, só para administradores.
 * Aberto pelo menu Manufatura do NewSystem (TelaMenuPrincipal.abrirManufatura).
 */
public class ModuloManufatura extends JFrame {

    private static final Color AZUL = new Color(0x1F4E79), FUNDO = new Color(0xF4F6F9), AMBAR = new Color(0xB7791F);
    private static final Locale BR = new Locale("pt", "BR");
    private static final SimpleDateFormat DH = new SimpleDateFormat("dd/MM/yyyy HH:mm"), D = new SimpleDateFormat("dd/MM/yyyy");

    private static ModuloManufatura aberto;

    private static final String ABA_PAINEL = "Painel", ABA_FABRICA = "Fábrica (caldeira e tanques)", ABA_INSUMOS = "Insumos e Estoque",
            ABA_PRODUTOS = "Produtos e Fórmulas", ABA_FICHA = "Ficha de Custo", ABA_LOTES = "Lotes de Fabricação",
            ABA_QUARENTENA = "Quarentena", ABA_CUSTOS = "Custos Indiretos", ABA_RELATORIO = "Relatório de Produção";

    private void irPara(String aba) {
        int i = abas.indexOfTab(aba);
        if (i >= 0) abas.setSelectedIndex(i);
    }

    private final ManufaturaRepository repo = new ManufaturaRepository();
    private final String usuario, administrador;
    private final JTabbedPane abas = new JTabbedPane();

    // painel
    private final JLabel lblResumo = new JLabel();
    // insumos
    private final DefaultTableModel mInsumos = modelo("Código", "Descrição", "Categoria", "Un", "Custo médio (R$)", "Último preço (R$)", "Maior preço (R$)", "Valor digitado (R$)",
            "Estoque", "Mínimo", "Validade", "Grupo / origem", "Fornecedor", "Produto do sistema (notas)", "Ativo");
    private final JTable tInsumos = tabela(mInsumos);
    private List<Insumo> listaInsumos;
    private final JTextField txtFiltroInsumo = new JTextField(20);
    private final JCheckBox chkInsumoInativos = new JCheckBox("Mostrar inativos");
    private final DefaultTableModel mMovInsumo = modelo("Data", "Insumo", "Tipo", "Quantidade", "Custo un.",
            "Saldo antes", "Saldo depois", "Documento", "Usuário", "Obs");
    // produtos
    private final DefaultListModel<Produto> mProdutos = new DefaultListModel<>();
    private final JList<Produto> lstProdutos = new JList<>(mProdutos);
    private final DefaultTableModel mFormula = modelo("Etapa", "Insumo", "Categoria", "Un", "Qtd. por lote",
            "Custo un. (R$)", "Total (R$)");
    private final JTable tFormula = tabela(mFormula);
    private List<ItemFormula> listaFormula;
    private final JLabel lblProduto = new JLabel(" ");
    // ficha de custo
    private final JComboBox<Produto> cbFichaProduto = new JComboBox<>();
    private final JTextField txtFichaVolume = new JTextField(8);
    private final JComboBox<String> cbFichaBase = new JComboBox<>(new String[]{"Padrão da ficha da fórmula", "Custo médio",
            "Último preço de compra", "Maior preço de compra", "Valor digitado no insumo"});
    private final DefaultTableModel mFicha = modelo("Grupo", "Descrição", "Un", "Quantidade", "Valor un. (R$)",
            "Total (R$)", "% do custo");
    private final JTable tFicha = tabela(mFicha);
    private final JLabel lblFichaTotais = new JLabel(" ");
    private FichaCusto fichaAtual;
    // lotes
    private final JComboBox<String> cbStatusLote = new JComboBox<>(new String[]{"TODOS", ManufaturaRepository.PRODUCAO,
            ManufaturaRepository.QUARENTENA, ManufaturaRepository.LIBERADO, ManufaturaRepository.REPROVADO});
    private final DefaultTableModel mLotes = modelo("Lote", "Produto", "Status", "Início", "Volume previsto (L)",
            "Volume real (L)", "Unidades", "Custo total (R$)", "Custo/L (R$)", "Liberação prevista", "Liberado em", "Validade", "Descartado (L)", "Usuário");
    private final JTable tLotes = tabela(mLotes);
    private List<Lote> listaLotes;
    private final DefaultTableModel mQuarentena = modelo("Lote", "Produto", "Em quarentena desde", "Liberação prevista",
            "Situação", "Volume real (L)", "Unidades", "Custo/L (R$)", "Validade", "Entra no estoque de");
    private final JTable tQuarentena = tabela(mQuarentena);
    private List<Lote> listaQuarentena;
    // parâmetros
    private final DefaultTableModel mParam = new DefaultTableModel(new Object[]{"Parâmetro", "Valor", "chave"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c == 1; }
    };

    /** Abre (ou traz para a frente) o módulo. O chamador já conferiu que é administrador. */
    public static void abrir(String usuario, String administrador) {
        if (aberto != null && aberto.isDisplayable()) {
            aberto.setExtendedState(JFrame.MAXIMIZED_BOTH);
            aberto.toFront();
            return;
        }
        aberto = new ModuloManufatura(usuario, administrador);
        aberto.setVisible(true);
    }

    private ModuloManufatura(String usuario, String administrador) {
        super("Manufatura - Fábrica de Cerveja (NewSystem)");
        this.usuario = usuario;
        this.administrador = administrador;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(1100, 700));
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        try { setIconImages(Window.getWindows().length > 0 ? Window.getWindows()[0].getIconImages() : null); }
        catch (Exception ignore) { }

        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL);
        topo.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel titulo = new JLabel("MANUFATURA  ·  Fábrica de Cerveja");
        titulo.setForeground(Color.WHITE);
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 20f));
        JLabel quem = new JLabel("Administrador: " + administrador + "   ");
        quem.setForeground(Color.WHITE);
        JButton fechar = new JButton("Fechar");
        fechar.addActionListener(e -> dispose());
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dir.setOpaque(false);
        dir.add(quem);
        dir.add(fechar);
        topo.add(titulo, BorderLayout.WEST);
        topo.add(dir, BorderLayout.EAST);

        abas.setFont(abas.getFont().deriveFont(Font.BOLD, 13f));
        abas.addTab(ABA_PAINEL, criarPainel());
        abas.addTab(ABA_FABRICA, criarFabrica());
        abas.addTab(ABA_INSUMOS, criarInsumos());
        abas.addTab(ABA_PRODUTOS, criarProdutos());
        abas.addTab(ABA_FICHA, criarFicha());
        abas.addTab(ABA_LOTES, criarLotes());
        abas.addTab(ABA_QUARENTENA, criarQuarentena());
        abas.addTab(ABA_RELATORIO, criarRelatorio());
        abas.addTab(ABA_CUSTOS, criarParametros());
        abas.addChangeListener(e -> recarregarAbaAtual());

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(topo, BorderLayout.NORTH);
        getContentPane().add(abas, BorderLayout.CENTER);
        getContentPane().setBackground(FUNDO);
        pack();
        setLocationRelativeTo(null);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        TeclaEsc.instalar(this, null, this::dispose);   // ESC fecha o módulo
        recarregarAbaAtual();
    }

    private void recarregarAbaAtual() {
        try {
            int idx = abas.getSelectedIndex();
            switch (idx < 0 ? "" : abas.getTitleAt(idx)) {
                case ABA_PAINEL: carregarResumo(); break;
                case ABA_FABRICA: carregarFabrica(); break;
                case ABA_INSUMOS: carregarInsumos(); break;
                case ABA_PRODUTOS: carregarProdutos(); break;
                case ABA_FICHA: carregarComboFicha(); break;
                case ABA_LOTES: carregarLotes(); break;
                case ABA_QUARENTENA: carregarQuarentena(); break;
                case ABA_CUSTOS: carregarParametros(); break;
                case ABA_RELATORIO: gerarRelatorio(); break;
                default: break;
            }
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // PAINEL
    // =====================================================================
    private JComponent criarPainel() {
        JPanel p = new JPanel(new BorderLayout(0, 16));
        p.setBorder(new EmptyBorder(24, 28, 24, 28));
        p.setBackground(FUNDO);
        lblResumo.setFont(lblResumo.getFont().deriveFont(15f));
        lblResumo.setVerticalAlignment(SwingConstants.TOP);
        p.add(lblResumo, BorderLayout.NORTH);

        JPanel atalhos = new JPanel(new GridLayout(0, 3, 14, 14));
        atalhos.setOpaque(false);
        atalhos.add(atalho("Fábrica: caldeira e tanques", "Desenho da fábrica: o que está em cada tanque", () -> irPara(ABA_FABRICA)));
        atalhos.add(atalho("Novo lote de fabricação", "Abre o lote e dá baixa nos insumos da fórmula", () -> {
            irPara(ABA_LOTES);
            novoLote();
        }));
        atalhos.add(atalho("Quarentena", "Liberar lotes para o estoque de venda ou reprovar", () -> irPara(ABA_QUARENTENA)));
        atalhos.add(atalho("Ficha de custo", "Planilha detalhada do custo por produto", () -> irPara(ABA_FICHA)));
        atalhos.add(atalho("Entrada de insumo", "Compra de malte, lúpulo, fermento... (custo médio)", () -> {
            irPara(ABA_INSUMOS);
            movimentarInsumo("ENTRADA");
        }));
        atalhos.add(atalho("Produtos e fórmulas", "Composição de cada cerveja por lote", () -> irPara(ABA_PRODUTOS)));
        atalhos.add(atalho("Relatório de produção", "Litros por mês, custo, rendimento, validade e descartes", () -> irPara(ABA_RELATORIO)));
        atalhos.add(atalho("Custos indiretos", "Hora homem, energia, aluguel, despesas fixas", () -> irPara(ABA_CUSTOS)));
        JPanel norte = new JPanel(new BorderLayout());
        norte.setOpaque(false);
        norte.add(atalhos, BorderLayout.NORTH);
        p.add(norte, BorderLayout.CENTER);
        return p;
    }

    private JComponent atalho(String titulo, String desc, Runnable acao) {
        JButton b = new JButton("<html><div style='padding:6px'><b style='font-size:13px'>" + titulo
                + "</b><br><span style='color:#555'>" + desc + "</span></div></html>");
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setBackground(Color.WHITE);
        b.setPreferredSize(new Dimension(280, 80));
        b.addActionListener(e -> acao.run());
        return b;
    }

    private void carregarResumo() throws Exception {
        int[] r = repo.resumo();
        lblResumo.setText("<html><h2 style='color:#1F4E79;margin:0'>Resumo da produção</h2><br>"
                + "Lotes em produção: <b>" + r[0] + "</b> &nbsp;&nbsp;·&nbsp;&nbsp; Lotes em quarentena: <b>" + r[1]
                + "</b> &nbsp;&nbsp;·&nbsp;&nbsp; Liberados neste mês: <b>" + r[2] + "</b> &nbsp;&nbsp;·&nbsp;&nbsp; "
                + (r[3] > 0 ? "<span style='color:#B00020'>Insumos abaixo do mínimo: <b>" + r[3] + "</b></span>"
                : "Insumos abaixo do mínimo: <b>0</b>") + "</html>");
    }

    // =====================================================================
    // INSUMOS
    // =====================================================================
    private JComponent criarInsumos() {
        JPanel barra = barra();
        barra.add(new JLabel("Pesquisar:"));
        barra.add(txtFiltroInsumo);
        txtFiltroInsumo.addActionListener(e -> recarregarAbaAtual());
        barra.add(botao("Pesquisar", this::recarregarAbaAtual));
        barra.add(chkInsumoInativos);
        chkInsumoInativos.addActionListener(e -> recarregarAbaAtual());
        barra.add(botao("Novo insumo", () -> editarInsumo(null)));
        barra.add(botao("Alterar", () -> { Insumo i = insumoSelecionado(); if (i != null) editarInsumo(i); }));
        barra.add(botao("Inativar / reativar", () -> {
            Insumo i = insumoSelecionado();
            if (i == null) return;
            if (TeclaEsc.confirmar(this, (i.ativo ? "Inativar " : "Reativar ") + i.descricao + "?" + (i.ativo
                    ? "\nInativo não aparece na escolha de insumos nem na entrada por cupom / nota."
                    + "\nAs fórmulas que já usam continuam funcionando." : ""),
                    "Insumo", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            try {
                i.ativo = !i.ativo;
                repo.salvarInsumo(i);
                carregarInsumos();
            } catch (Exception ex) {
                erro(ex);
            }
        }));
        barra.add(botao("Fornecedores e compras", () -> { Insumo i = insumoSelecionado(); if (i != null) fornecedoresInsumo(i); }));
        barra.add(new JSeparator(SwingConstants.VERTICAL));
        barra.add(botao("Entrada (compra)", () -> movimentarInsumo("ENTRADA")));
        barra.add(botao("Ajuste +/-", () -> movimentarInsumo("AJUSTE")));
        barra.add(botao("Inventário", () -> movimentarInsumo("INVENTARIO")));
        barra.add(botao("Descarte", this::descartarInsumo));
        barra.add(new JSeparator(SwingConstants.VERTICAL));
        barra.add(botao("Importar das notas de entrada", this::importarNotas));
        barra.add(botao("Entrada por cupom / nota (XML, PDF ou chave)", () -> {
            if (TelaEntradaDocumento.abrir(this, usuario)) recarregarAbaAtual();
        }));

        tInsumos.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) carregarMovimentosInsumo();
        });
        tInsumos.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
                if (!s && listaInsumos != null && r < listaInsumos.size()) {
                    Insumo i = listaInsumos.get(t.convertRowIndexToModel(r));
                    if (!i.ativo) { comp.setForeground(Color.GRAY); if (v instanceof Number) setHorizontalAlignment(RIGHT); else setHorizontalAlignment(LEFT); return comp; }
                    comp.setForeground((i.estoqueMinimo > 0 && i.estoque < i.estoqueMinimo) || (i.validade != null && i.validade.before(new Date()))
                            ? new Color(0xB00020) : Color.BLACK);
                    if (c == 1 && !i.perfil.isEmpty()) ((JComponent) comp).setToolTipText(i.perfil);
                }
                if (v instanceof Number) setHorizontalAlignment(RIGHT); else setHorizontalAlignment(LEFT);
                return comp;
            }
        });
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, rolagem(tInsumos, "Insumos (em vermelho: abaixo do mínimo ou vencido) - pesquise também por grupo ou país, ex.: OCEANIA, ALEMANHA"),
                rolagem(tabela(mMovInsumo), "Movimentos do insumo selecionado"));
        split.setResizeWeight(0.55);
        return comBarra(barra, split);
    }

    private void carregarInsumos() throws Exception {
        listaInsumos = repo.insumos(txtFiltroInsumo.getText(), !chkInsumoInativos.isSelected());
        mInsumos.setRowCount(0);
        for (Insumo i : listaInsumos) {
            mInsumos.addRow(new Object[]{i.codigo, i.descricao, i.categoria, i.unidade, n4(i.custoUnitario),
                    i.ultimoCusto > 0 ? n4(i.ultimoCusto) + (i.dataUltimoCusto == null ? "" : "  (" + D.format(i.dataUltimoCusto) + ")") : "",
                    i.maiorCusto > 0 ? n4(i.maiorCusto) : "", i.custoDigitado > 0 ? n4(i.custoDigitado) : "",
                    n3(i.estoque),
                    n3(i.estoqueMinimo), i.validade == null ? "" : D.format(i.validade) + (i.validade.before(new Date()) ? "  VENCIDO" : ""),
                    i.grupo.isEmpty() ? i.origem : i.grupo + (i.origem.isEmpty() ? "" : " - " + i.origem), i.fornecedor, i.controleProduto == null ? "" : i.controleProduto + " - "
                    + i.descricaoProdutoSistema + (i.fatorNota != 1 ? "  (x " + n4(i.fatorNota) + ")" : ""), i.ativo ? "Sim" : "Não"});
        }
        mMovInsumo.setRowCount(0);
    }

    private Insumo insumoSelecionado() {
        int r = tInsumos.getSelectedRow();
        if (r < 0) {
            aviso("Selecione um insumo na lista.");
            return null;
        }
        return listaInsumos.get(tInsumos.convertRowIndexToModel(r));
    }

    private void carregarMovimentosInsumo() {
        int r = tInsumos.getSelectedRow();
        mMovInsumo.setRowCount(0);
        if (r < 0) return;
        try {
            for (Object[] m : repo.movimentosInsumo(listaInsumos.get(tInsumos.convertRowIndexToModel(r)).id)) {
                mMovInsumo.addRow(new Object[]{DH.format((Date) m[0]), m[1], m[2], n3((Double) m[3]), n4((Double) m[4]),
                        n3((Double) m[5]), n3((Double) m[6]), m[7], m[8], m[9]});
            }
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void editarInsumo(Insumo atual) {
        Insumo i = atual == null ? new Insumo() : atual;
        JTextField cod = new JTextField(i.codigo, 12), desc = new JTextField(i.descricao, 30), un = new JTextField(i.unidade, 6),
                custo = new JTextField(n4(i.custoUnitario), 10), min = new JTextField(n3(i.estoqueMinimo), 10),
                forn = new JTextField(i.fornecedor, 30), origem = new JTextField(i.origem, 20), grupo = new JTextField(i.grupo, 30),
                perfil = new JTextField(i.perfil, 30), validade = new JTextField(i.validade == null ? "" : D.format(i.validade), 10),
                digitado = new JTextField(i.custoDigitado > 0 ? n4(i.custoDigitado) : "", 10);
        JComboBox<String> cat = new JComboBox<>(ManufaturaRepository.CATEGORIAS);
        cat.setSelectedItem(i.categoria);
        JCheckBox ativo = new JCheckBox("Ativo", i.ativo);
        final Integer[] controle = {i.controleProduto};
        JLabel lblSist = new JLabel(i.controleProduto == null ? "(nenhum)" : i.controleProduto + " - " + i.descricaoProdutoSistema);
        JButton escolher = new JButton("Escolher...");
        JButton desligar = new JButton("Desligar");
        escolher.addActionListener(e -> {
            estoque.EstoqueMateriaisRepository.Produto v = escolherProdutoVenda();
            if (v != null) {
                controle[0] = v.controle;
                lblSist.setText(v.controle + " - " + v.descricao + "  (" + v.unidade + ")");
                if (desc.getText().trim().isEmpty()) desc.setText(v.descricao);
            }
        });
        desligar.addActionListener(e -> {
            controle[0] = null;
            lblSist.setText("(nenhum)");
        });
        JPanel sist = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        sist.add(lblSist);
        sist.add(escolher);
        sist.add(desligar);
        JTextField fator = new JTextField(n4(i.fatorNota), 8);
        JPanel f = formulario(new String[]{"Código", "Descrição", "Categoria", "Unidade (KG, G, L, M3, UN)",
                        "Custo unitário (R$)", "Valor digitado para a ficha de custo (R$, opcional)" + (i.obsCusto.isEmpty() ? "" : " - " + i.obsCusto), "Estoque mínimo", "Fornecedor principal", "Grupo (região / fornecedor)", "País de origem",
                        "Perfil (aroma / sabor)", "Validade (dd/mm/aaaa)",
                        "Produto do sistema (chega pelas notas de entrada)",
                        "Fator: quanto do insumo vem em 1 unidade do produto (saco 25 KG = 25)", ""},
                new JComponent[]{cod, desc, cat, un, custo, digitado, min, forn, grupo, origem, perfil, validade, sist, fator, ativo});
        if (atual == null) f.add(new JLabel("<html><i>O estoque começa em zero: use \"Importar das notas de entrada\" "
                + "ou Entrada (compra) depois de gravar.</i></html>"));
        if (TeclaEsc.confirmar(this, f, atual == null ? "Novo insumo" : "Alterar insumo",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            i.codigo = cod.getText();
            i.descricao = desc.getText();
            i.categoria = (String) cat.getSelectedItem();
            i.unidade = un.getText().trim().isEmpty() ? "KG" : un.getText();
            i.custoUnitario = num(custo.getText());
            i.estoqueMinimo = num(min.getText());
            i.fornecedor = forn.getText();
            i.grupo = grupo.getText();
            i.origem = origem.getText();
            i.perfil = perfil.getText();
            i.validade = data(validade.getText());
            i.custoDigitado = digitado.getText().trim().isEmpty() ? 0 : num(digitado.getText());
            i.ativo = ativo.isSelected();
            i.controleProduto = controle[0];
            i.fatorNota = num(fator.getText());
            if (i.fatorNota <= 0) throw new Exception("O fator deve ser maior que zero (1 quando a unidade é a mesma).");
            repo.salvarInsumo(i);
            carregarInsumos();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /**
     * Traz para o estoque de insumos os itens das notas de entrada do sistema (Entrada de NF-e) cujo produto
     * está ligado a um insumo. O item sai do estoque de venda (Kardex) para não contar duas vezes.
     */
    private void importarNotas() {
        try {
            List<ManufaturaRepository.ItemNota> itens = repo.itensNotasPendentes();
            if (itens.isEmpty()) {
                info("Nenhum item de nota de entrada para importar.\n\nPara as notas aparecerem aqui, ligue cada insumo ao "
                        + "produto do sistema (Alterar insumo > Produto do sistema). Depois, todo item desses produtos "
                        + "lançado na Entrada de NF-e fica disponível para importar.");
                return;
            }
            DefaultTableModel m = new DefaultTableModel(new Object[]{"Importar", "Entrada", "NF", "Fornecedor",
                    "Item da nota", "Qtd. nota", "Custo nota (R$)", "→ Insumo", "Qtd. insumo", "Custo insumo (R$)"}, 0) {
                @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
                @Override public boolean isCellEditable(int r, int c) { return c == 0; }
            };
            for (ManufaturaRepository.ItemNota it : itens) {
                m.addRow(new Object[]{Boolean.TRUE, dh(it.dataEntrada), it.numero, it.fornecedor, it.descricao,
                        n3(it.qtdNota), n4(it.custoNota), it.insumo, n3(it.qtdInsumo()) + " " + it.unidadeInsumo,
                        n4(it.custoInsumo())});
            }
            JTable t = new JTable(m);
            t.setRowHeight(24);
            t.getColumnModel().getColumn(0).setMaxWidth(70);
            t.getColumnModel().getColumn(4).setPreferredWidth(260);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(1100, 380));
            JPanel p = new JPanel(new BorderLayout(0, 8));
            p.add(new JLabel("<html>Itens das notas de entrada dos produtos ligados a insumos. Os marcados <b>entram no estoque "
                    + "de insumos</b> (com o custo da nota, atualizando o custo médio) e <b>saem do estoque de venda</b> do "
                    + "produto (ficha Kardex: Transferido para a Manufatura). Cada item só é importado uma vez.</html>"),
                    BorderLayout.NORTH);
            p.add(sp, BorderLayout.CENTER);
            if (TeclaEsc.confirmar(this, p, "Importar das notas de entrada", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            List<ManufaturaRepository.ItemNota> escolhidos = new java.util.ArrayList<>();
            for (int r = 0; r < m.getRowCount(); r++) if (Boolean.TRUE.equals(m.getValueAt(r, 0))) escolhidos.add(itens.get(r));
            if (escolhidos.isEmpty()) return;
            int n = repo.importarItensNota(escolhidos, usuario, administrador);
            carregarInsumos();
            info(n + " item(ns) de nota importado(s) para o estoque de insumos.");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void movimentarInsumo(String tipo) {
        try {
            if (listaInsumos == null) carregarInsumos();
        } catch (Exception ex) {
            erro(ex);
            return;
        }
        Insumo sel = null;
        int r = tInsumos.getSelectedRow();
        if (r >= 0) sel = listaInsumos.get(tInsumos.convertRowIndexToModel(r));
        JComboBox<Insumo> cb = new JComboBox<>();
        for (Insumo i : listaInsumos) if (i.ativo) cb.addItem(i);
        if (cb.getItemCount() == 0) {
            aviso("Cadastre um insumo primeiro.");
            return;
        }
        if (sel != null) cb.setSelectedItem(sel);
        JTextField qtd = new JTextField(10), custo = new JTextField(10), doc = new JTextField(20), obs = new JTextField(30);
        String rotuloQtd = "ENTRADA".equals(tipo) ? "Quantidade comprada" : "INVENTARIO".equals(tipo)
                ? "Contagem física (estoque fica igual a ela)" : "Quantidade (+ entra / - sai)";
        JPanel f = "ENTRADA".equals(tipo)
                ? formulario(new String[]{"Insumo", rotuloQtd, "Custo unitário da compra (R$)", "Nota / documento", "Observação"},
                new JComponent[]{cb, qtd, custo, doc, obs})
                : formulario(new String[]{"Insumo", rotuloQtd, "Documento", "Motivo / observação"},
                new JComponent[]{cb, qtd, doc, obs});
        String titulo = "ENTRADA".equals(tipo) ? "Entrada de insumo (compra)" : "INVENTARIO".equals(tipo)
                ? "Inventário de insumo" : "Ajuste de estoque de insumo";
        if (TeclaEsc.confirmar(this, f, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) return;
        try {
            Insumo i = (Insumo) cb.getSelectedItem();
            double q = num(qtd.getText());
            if (!"ENTRADA".equals(tipo) && !"INVENTARIO".equals(tipo) && obs.getText().trim().isEmpty())
                throw new Exception("Informe o motivo do ajuste.");
            double novo = repo.movimentarInsumo(i.id, tipo, q, "ENTRADA".equals(tipo) ? num(custo.getText()) : 0,
                    doc.getText(), usuario + (usuario.equals(administrador) ? "" : " (aut. " + administrador + ")"), obs.getText());
            carregarInsumos();
            info(i.descricao + ": estoque agora " + n3(novo) + " " + i.unidade + ".");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // PRODUTOS E FÓRMULAS
    // =====================================================================
    private JComponent criarProdutos() {
        lstProdutos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lstProdutos.setFont(lstProdutos.getFont().deriveFont(13f));
        lstProdutos.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) carregarFormula(); });
        JPanel esq = new JPanel(new BorderLayout(0, 6));
        esq.add(new JScrollPane(lstProdutos), BorderLayout.CENTER);
        JPanel be = new JPanel(new GridLayout(4, 1, 4, 4));
        be.add(botao("Nova fórmula a partir desta (ex.: outro lúpulo)", this::duplicarProduto));
        be.add(botao("Inativar / reativar fórmula", () -> {
            Produto p = lstProdutos.getSelectedValue();
            if (p == null) return;
            if (TeclaEsc.confirmar(this, (p.ativo ? "Inativar " : "Reativar ") + p.descricao + "?"
                    + (p.ativo ? "\nInativa não aparece para abrir lotes nem na ficha de custo." : ""), "Fórmula", JOptionPane.YES_NO_OPTION)
                    != JOptionPane.YES_OPTION) return;
            try {
                p.ativo = !p.ativo;
                repo.salvarProduto(p);
                carregarProdutos();
            } catch (Exception ex) {
                erro(ex);
            }
        }));
        be.add(botao("Novo produto fabricado", () -> editarProduto(null)));
        be.add(botao("Alterar dados do produto", () -> { Produto p = lstProdutos.getSelectedValue(); if (p != null) editarProduto(p); }));
        esq.add(be, BorderLayout.SOUTH);
        esq.setBorder(new TitledBorder("Produtos fabricados"));
        esq.setPreferredSize(new Dimension(330, 100));

        JPanel barra = barra();
        barra.add(botao("Adicionar insumo à fórmula", this::adicionarItemFormula));
        barra.add(botao("Alterar quantidade / etapa", this::alterarItemFormula));
        barra.add(botao("Retirar da fórmula", this::excluirItemFormula));
        barra.add(botao("Ver ficha de custo", () -> {
            Produto p = lstProdutos.getSelectedValue();
            irPara(ABA_FICHA);
            if (p != null) selecionarFicha(p.id);
        }));
        lblProduto.setBorder(new EmptyBorder(6, 8, 6, 8));
        JPanel dir = new JPanel(new BorderLayout());
        dir.add(lblProduto, BorderLayout.NORTH);
        dir.add(comBarra(barra, rolagem(tFormula, "Fórmula (composição por lote)")), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        split.setResizeWeight(0.25);
        return split;
    }

    private void carregarProdutos() throws Exception {
        Produto sel = lstProdutos.getSelectedValue();
        mProdutos.clear();
        for (Produto p : repo.produtos(false)) mProdutos.addElement(p);
        if (mProdutos.isEmpty()) return;
        int idx = 0;
        for (int i = 0; sel != null && i < mProdutos.size(); i++) if (mProdutos.get(i).id == sel.id) idx = i;
        lstProdutos.setSelectedIndex(idx);
        carregarFormula();
    }

    private void carregarFormula() {
        Produto p = lstProdutos.getSelectedValue();
        mFormula.setRowCount(0);
        if (p == null) {
            lblProduto.setText(" ");
            return;
        }
        try {
            listaFormula = repo.formula(p.id);
            double tot = 0;
            for (ItemFormula it : listaFormula) {
                mFormula.addRow(new Object[]{it.etapa, it.insumo, it.categoria, it.unidade, n4(it.quantidade),
                        n4(it.custoUnitario), n2(it.total())});
                tot += it.total();
            }
            lblProduto.setText("<html><b style='font-size:13px'>" + p.descricao + "</b>" + (p.ativo ? "" : " (inativo)")
                    + " &nbsp; Estilo: " + p.estilo + "<br>Lote padrão: <b>" + n3(p.volumeLote) + " L</b> · Rendimento: "
                    + n2(p.rendimentoPct) + "% · " + n3(p.litrosPorUnidade) + " L por unidade · Hora homem: "
                    + n2(p.horasHomemLote) + " h · Energia: " + n2(p.kwhLote) + " kWh<br>Fermentação " + p.diasFermentacao
                    + " dias · Maturação " + p.diasMaturacao + " dias · Quarentena " + p.diasQuarentena + " dias · Validade " + p.diasValidade + " dias · "
                    + "Entra no estoque de: <b>" + (p.controleProduto == null ? "(nenhum produto de venda ligado)"
                    : p.controleProduto + " - " + p.descricaoProdutoVenda) + "</b><br>Custo dos insumos por lote: <b>R$ "
                    + n2(tot) + "</b></html>");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void editarProduto(Produto atual) {
        Produto p = atual == null ? new Produto() : atual;
        JTextField cod = new JTextField(p.codigo, 12), desc = new JTextField(p.descricao, 30), estilo = new JTextField(p.estilo, 20),
                sigla = new JTextField(p.sigla, 6),
                vol = new JTextField(n3(p.volumeLote), 8), lpu = new JTextField(n3(p.litrosPorUnidade), 8),
                rend = new JTextField(n2(p.rendimentoPct), 8), hh = new JTextField(n2(p.horasHomemLote), 8),
                kwh = new JTextField(n2(p.kwhLote), 8), dFer = new JTextField(String.valueOf(p.diasFermentacao), 5),
                dMat = new JTextField(String.valueOf(p.diasMaturacao), 5), dQua = new JTextField(String.valueOf(p.diasQuarentena), 5), dVal = new JTextField(String.valueOf(p.diasValidade), 5),
                hBra = new JTextField(n2(p.horasBrassagem), 5), hRes = new JTextField(n2(p.horasResfriamento), 5),
                obs = new JTextField(p.obs, 30);
        final Integer[] controle = {p.controleProduto};
        JLabel lblVenda = new JLabel(p.controleProduto == null ? "(nenhum)" : p.controleProduto + " - " + p.descricaoProdutoVenda);
        JButton escolher = new JButton("Escolher...");
        JButton limpar = new JButton("Desligar");
        escolher.addActionListener(e -> {
            estoque.EstoqueMateriaisRepository.Produto v = escolherProdutoVenda();
            if (v != null) {
                controle[0] = v.controle;
                lblVenda.setText(v.controle + " - " + v.descricao);
            }
        });
        limpar.addActionListener(e -> {
            controle[0] = null;
            lblVenda.setText("(nenhum)");
        });
        JPanel venda = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        venda.add(lblVenda);
        venda.add(escolher);
        venda.add(limpar);
        JComboBox<Object> cbModelo = new JComboBox<>();
        cbModelo.addItem("Custos Indiretos (padrão)");
        try {
            for (FichaModeloRepository.Modelo m : new FichaModeloRepository().listar(false)) {
                if (m.ativo || (p.fichaModeloId != null && m.id == p.fichaModeloId)) cbModelo.addItem(m);
                if (p.fichaModeloId != null && m.id == p.fichaModeloId) cbModelo.setSelectedItem(m);
            }
        } catch (Exception ex) {
            erro(ex);
        }
        JCheckBox ativo = new JCheckBox("Ativo", p.ativo);
        JPanel f = formulario(new String[]{"Código", "Descrição", "Estilo", "Sigla para o número do lote (ex.: PIL, LAG, CIT)", "Volume do lote padrão (L)",
                        "Litros por unidade de venda (ex.: barril 30 L = 30)", "Rendimento (% do volume que vira produto)",
                        "Horas homem por lote", "Energia por lote (kWh)", "Tempo médio de brassagem (h)", "Tempo de resfriamento (h)", "Dias de fermentação", "Dias de maturação",
                        "Dias de quarentena", "Validade da cerveja (dias após o envase)", "Ficha de custo usada", "Produto de venda (recebe o estoque)", "Observação", ""},
                new JComponent[]{cod, desc, estilo, sigla, vol, lpu, rend, hh, kwh, hBra, hRes, dFer, dMat, dQua, dVal, cbModelo, venda, obs, ativo});
        if (TeclaEsc.confirmar(this, f, atual == null ? "Novo produto fabricado" : "Alterar produto fabricado",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            p.codigo = cod.getText();
            p.descricao = desc.getText();
            p.estilo = estilo.getText();
            p.sigla = sigla.getText();
            p.fichaModeloId = cbModelo.getSelectedItem() instanceof FichaModeloRepository.Modelo
                    ? ((FichaModeloRepository.Modelo) cbModelo.getSelectedItem()).id : null;
            p.volumeLote = num(vol.getText());
            p.litrosPorUnidade = num(lpu.getText());
            p.rendimentoPct = num(rend.getText());
            p.horasHomemLote = num(hh.getText());
            p.kwhLote = num(kwh.getText());
            p.horasBrassagem = num(hBra.getText());
            p.horasResfriamento = num(hRes.getText());
            p.diasFermentacao = (int) num(dFer.getText());
            p.diasMaturacao = (int) num(dMat.getText());
            p.diasQuarentena = (int) num(dQua.getText());
            p.diasValidade = (int) num(dVal.getText());
            p.controleProduto = controle[0];
            p.obs = obs.getText();
            p.ativo = ativo.isSelected();
            if (p.rendimentoPct <= 0 || p.rendimentoPct > 100) throw new Exception("Rendimento deve ser de 1 a 100%.");
            repo.salvarProduto(p);
            carregarProdutos();
            for (int i = 0; i < mProdutos.size(); i++) if (mProdutos.get(i).id == p.id) lstProdutos.setSelectedIndex(i);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Pesquisa um produto de venda do NewSystem (tabela produtos). */
    private estoque.EstoqueMateriaisRepository.Produto escolherProdutoVenda() {
        String termo = JOptionPane.showInputDialog(this, "Pesquisar produto de venda (descrição, código ou EAN):", "CHOPP");
        if (termo == null || termo.trim().isEmpty()) return null;
        try {
            List<estoque.EstoqueMateriaisRepository.Produto> l = new estoque.EstoqueMateriaisRepository().pesquisar(termo);
            l.removeIf(x -> x.controlaUnidades || !x.ativo);
            if (l.isEmpty()) {
                aviso("Nenhum produto ativo encontrado (equipamentos controlados por unidade não aparecem).");
                return null;
            }
            JList<estoque.EstoqueMateriaisRepository.Produto> lista = new JList<>(
                    l.toArray(new estoque.EstoqueMateriaisRepository.Produto[0]));
            lista.setSelectedIndex(0);
            JScrollPane sp = new JScrollPane(lista);
            sp.setPreferredSize(new Dimension(560, 300));
            if (TeclaEsc.confirmar(this, sp, "Escolha o produto de venda", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
            return lista.getSelectedValue();
        } catch (Exception ex) {
            erro(ex);
            return null;
        }
    }

    private void adicionarItemFormula() {
        Produto p = lstProdutos.getSelectedValue();
        if (p == null) {
            aviso("Selecione o produto fabricado.");
            return;
        }
        try {
            JComboBox<Insumo> cb = new JComboBox<>();
            for (Insumo i : repo.insumos(null, true)) cb.addItem(i);
            JComboBox<String> etapa = new JComboBox<>(ManufaturaRepository.ETAPAS);
            JTextField qtd = new JTextField(10);
            JPanel f = formulario(new String[]{"Insumo", "Etapa", "Quantidade por lote de " + n3(p.volumeLote) + " L"},
                    new JComponent[]{cb, etapa, qtd});
            if (TeclaEsc.confirmar(this, f, "Adicionar insumo à fórmula", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            Insumo i = (Insumo) cb.getSelectedItem();
            if (i == null) throw new Exception("Cadastre o insumo primeiro.");
            repo.adicionarItemFormula(p.id, i.id, num(qtd.getText()), (String) etapa.getSelectedItem());
            carregarFormula();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private ItemFormula itemFormulaSelecionado() {
        int r = tFormula.getSelectedRow();
        if (r < 0 || listaFormula == null) {
            aviso("Selecione um item da fórmula.");
            return null;
        }
        return listaFormula.get(tFormula.convertRowIndexToModel(r));
    }

    private void alterarItemFormula() {
        ItemFormula it = itemFormulaSelecionado();
        if (it == null) return;
        JComboBox<String> etapa = new JComboBox<>(ManufaturaRepository.ETAPAS);
        etapa.setSelectedItem(it.etapa);
        JTextField qtd = new JTextField(n4(it.quantidade), 10);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Insumo", "Etapa", "Quantidade por lote"},
                        new JComponent[]{new JLabel(it.insumo + " (" + it.unidade + ")"), etapa, qtd}),
                "Alterar item da fórmula", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            repo.alterarItemFormula(it.id, num(qtd.getText()), (String) etapa.getSelectedItem());
            carregarFormula();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void excluirItemFormula() {
        ItemFormula it = itemFormulaSelecionado();
        if (it == null) return;
        if (TeclaEsc.confirmar(this, "Retirar " + it.insumo + " da fórmula?", "Fórmula",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            repo.excluirItemFormula(it.id);
            carregarFormula();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // FICHA DE CUSTO
    // =====================================================================
    private JComponent criarFicha() {
        JPanel barra = barra();
        barra.add(new JLabel("Produto:"));
        cbFichaProduto.setPreferredSize(new Dimension(320, 26));
        barra.add(cbFichaProduto);
        barra.add(new JLabel("Volume do lote (L, vazio = padrão):"));
        barra.add(txtFichaVolume);
        barra.add(new JLabel("Custo dos insumos:"));
        barra.add(cbFichaBase);
        cbFichaBase.addActionListener(e -> calcularFicha());
        barra.add(botao("Calcular", this::calcularFicha));
        barra.add(botao("Exportar planilha (Excel)", this::exportarFicha));
        barra.add(botao("Fichas de custo (modelos)...", this::modelosFicha));
        cbFichaProduto.addActionListener(e -> { txtFichaVolume.setText(""); calcularFicha(); });
        txtFichaVolume.addActionListener(e -> calcularFicha());
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c = 3; c <= 6; c++) tFicha.getColumnModel().getColumn(c).setCellRenderer(dir);
        tFicha.getColumnModel().getColumn(1).setPreferredWidth(320);
        lblFichaTotais.setBorder(new EmptyBorder(10, 12, 12, 12));
        lblFichaTotais.setFont(lblFichaTotais.getFont().deriveFont(14f));
        JPanel centro = new JPanel(new BorderLayout());
        centro.add(rolagem(tFicha, "Planilha detalhada do custo do lote"), BorderLayout.CENTER);
        centro.add(lblFichaTotais, BorderLayout.SOUTH);
        return comBarra(barra, centro);
    }

    private boolean carregandoCombo;

    private void carregarComboFicha() throws Exception {
        Produto sel = (Produto) cbFichaProduto.getSelectedItem();
        carregandoCombo = true;
        cbFichaProduto.removeAllItems();
        for (Produto p : repo.produtos(true)) cbFichaProduto.addItem(p);
        carregandoCombo = false;
        if (sel != null) selecionarFicha(sel.id);
        else calcularFicha();
    }

    private void selecionarFicha(int produtoId) {
        try {
            if (cbFichaProduto.getItemCount() == 0) carregarComboFicha();
        } catch (Exception ex) {
            erro(ex);
        }
        for (int i = 0; i < cbFichaProduto.getItemCount(); i++) {
            if (cbFichaProduto.getItemAt(i).id == produtoId) {
                cbFichaProduto.setSelectedIndex(i);
                break;
            }
        }
        calcularFicha();
    }

    private void calcularFicha() {
        if (carregandoCombo) return;
        Produto p = (Produto) cbFichaProduto.getSelectedItem();
        mFicha.setRowCount(0);
        fichaAtual = null;
        if (p == null) {
            lblFichaTotais.setText(" ");
            return;
        }
        try {
            double vol = txtFichaVolume.getText().trim().isEmpty() ? 0 : num(txtFichaVolume.getText());
            Integer base = cbFichaBase.getSelectedIndex() == 0 ? null : cbFichaBase.getSelectedIndex() - 1;
            FichaCusto f = repo.fichaCustoBase(p.id, vol, base);
            fichaAtual = f;
            String grupo = null;
            for (LinhaCusto l : f.linhas) {
                mFicha.addRow(new Object[]{l.grupo.equals(grupo) ? "" : l.grupo, l.descricao, l.unidade, n4(l.quantidade),
                        n4(l.valorUnitario), n2(l.total), n2(l.pct) + "%"});
                grupo = l.grupo;
            }
            mFicha.addRow(new Object[]{"", "", "", "", "", "", ""});
            mFicha.addRow(new Object[]{"SUBTOTAIS", "Insumos", "", "", "", n2(f.insumos), pct(f.insumos, f.total)});
            mFicha.addRow(new Object[]{"", "Mão de obra (hora homem)", "", "", "", n2(f.maoDeObra), pct(f.maoDeObra, f.total)});
            mFicha.addRow(new Object[]{"", "Energia elétrica", "", "", "", n2(f.energia), pct(f.energia, f.total)});
            mFicha.addRow(new Object[]{"", "Aluguel", "", "", "", n2(f.aluguel), pct(f.aluguel, f.total)});
            mFicha.addRow(new Object[]{"", "Despesas fixas", "", "", "", n2(f.fixos), pct(f.fixos, f.total)});
            mFicha.addRow(new Object[]{"TOTAL", "Custo total do lote", "", "", "", n2(f.total), "100,00%"});
            lblFichaTotais.setText("<html>Ficha: <b>" + (f.modelo.isEmpty() ? "Custos Indiretos (padrão)" : f.modelo)
                    + "</b> &nbsp;·&nbsp; Insumos pelo <b>" + ManufaturaRepository.NOMES_BASE[f.base].toLowerCase()
                    + "</b> &nbsp;·&nbsp; Lote de <b>" + n3(f.volumeLote) + " L</b> · rendimento " + n2(p.rendimentoPct)
                    + "% = <b>" + n3(f.litrosProduzidos) + " L</b> produzidos = <b>" + n3(f.unidades) + "</b> unidades de "
                    + n3(p.litrosPorUnidade) + " L<br>Custo total: <b>R$ " + n2(f.total) + "</b> &nbsp;·&nbsp; Custo por litro: "
                    + "<b>R$ " + n4(f.custoLitro) + "</b> &nbsp;·&nbsp; Custo por unidade: <b>R$ " + n4(f.custoUnidade)
                    + "</b><br>Preço sugerido (margem " + n2(f.margemPct) + "%): <b style='color:#1F4E79'>R$ "
                    + n2(f.precoSugeridoLitro) + " / litro</b> &nbsp;·&nbsp; <b style='color:#1F4E79'>R$ "
                    + n2(f.precoSugeridoUnidade) + " / unidade</b></html>");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Planilha .csv (separador ; e acentos em UTF-8 com BOM) que o Excel abre direto. */
    private void exportarFicha() {
        if (fichaAtual == null) {
            aviso("Calcule a ficha primeiro.");
            return;
        }
        FichaCusto f = fichaAtual;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("FICHA-CUSTO-" + f.produto.descricao.replaceAll("[^A-Za-z0-9]+", "-") + "-"
                + new SimpleDateFormat("yyyyMMdd").format(new Date()) + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File arq = fc.getSelectedFile();
        try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new java.io.FileOutputStream(arq), StandardCharsets.UTF_8))) {
            w.print('﻿');
            w.println("FICHA DE CUSTO;" + f.produto.descricao);
            w.println("Custo dos insumos;" + (f.ultimoPreco ? "Último preço de compra" : "Custo médio"));
            w.println("Data;" + DH.format(new Date()) + ";Volume do lote (L);" + n3(f.volumeLote) + ";Litros produzidos;"
                    + n3(f.litrosProduzidos) + ";Unidades;" + n3(f.unidades));
            w.println();
            w.println("Grupo;Descrição;Un;Quantidade;Valor unitário (R$);Total (R$);% do custo");
            for (LinhaCusto l : f.linhas) {
                w.println(l.grupo + ";" + l.descricao + ";" + l.unidade + ";" + n4(l.quantidade) + ";" + n4(l.valorUnitario)
                        + ";" + n2(l.total) + ";" + n2(l.pct));
            }
            w.println();
            w.println(";Insumos;;;;" + n2(f.insumos));
            w.println(";Mão de obra;;;;" + n2(f.maoDeObra));
            w.println(";Energia elétrica;;;;" + n2(f.energia));
            w.println(";Aluguel;;;;" + n2(f.aluguel));
            w.println(";Despesas fixas;;;;" + n2(f.fixos));
            w.println("TOTAL;Custo total do lote;;;;" + n2(f.total));
            w.println(";Custo por litro;;;;" + n4(f.custoLitro));
            w.println(";Custo por unidade;;;;" + n4(f.custoUnidade));
            w.println(";Preço sugerido por litro (margem " + n2(f.margemPct) + "%);;;;" + n2(f.precoSugeridoLitro));
            w.println(";Preço sugerido por unidade;;;;" + n2(f.precoSugeridoUnidade));
        } catch (Exception ex) {
            erro(ex);
            return;
        }
        try { Desktop.getDesktop().open(arq); } catch (Exception ex) { info("Planilha gravada em " + arq.getAbsolutePath()); }
    }

    // =====================================================================
    // LOTES
    // =====================================================================
    private JComponent criarLotes() {
        JPanel barra = barra();
        barra.add(new JLabel("Situação:"));
        barra.add(cbStatusLote);
        cbStatusLote.addActionListener(e -> recarregarAbaAtual());
        barra.add(botao("Novo lote de fabricação", this::novoLote));
        barra.add(botao("Fim da produção → Quarentena", this::enviarQuarentena));
        barra.add(botao("Reprovar lote", () -> reprovar(loteSelecionado(tLotes, listaLotes))));
        barra.add(botao("Descarte de cerveja", () -> descartarLote(loteSelecionado(tLotes, listaLotes))));
        barra.add(botao("Etiquetas do lote", () -> imprimirEtiquetas(loteSelecionado(tLotes, listaLotes))));
        barra.add(botao("Detalhes / custo do lote", () -> detalhesLote(loteSelecionado(tLotes, listaLotes))));
        return comBarra(barra, rolagem(tLotes, "Lotes de fabricação"));
    }

    private void carregarLotes() throws Exception {
        String st = (String) cbStatusLote.getSelectedItem();
        listaLotes = repo.lotes("TODOS".equals(st) ? null : st);
        mLotes.setRowCount(0);
        for (Lote l : listaLotes) {
            mLotes.addRow(new Object[]{l.numero, l.produto, l.status, dh(l.dataInicio), n3(l.volumePrevisto),
                    l.volumeReal > 0 ? n3(l.volumeReal) : "", l.unidades > 0 ? n3(l.unidades) : "",
                    l.custoTotal > 0 ? n2(l.custoTotal) : "", l.custoLitro > 0 ? n4(l.custoLitro) : "",
                    l.liberacaoPrevista == null ? "" : D.format(l.liberacaoPrevista), dh(l.dataLiberacao),
                    l.dataValidade == null ? "" : D.format(l.dataValidade), l.litrosDescartados > 0 ? n3(l.litrosDescartados) : "", l.usuario});
        }
    }

    private Lote loteSelecionado(JTable t, List<Lote> lista) {
        int r = t.getSelectedRow();
        if (r < 0 || lista == null) {
            aviso("Selecione um lote na lista.");
            return null;
        }
        return lista.get(t.convertRowIndexToModel(r));
    }

    private void novoLote() { abrirLote(false); }

    /** Abre o lote (baixa dos insumos). Na trilha (quadro 1) já coloca no primeiro tanque de brassagem livre. */
    private Lote abrirLote(boolean trilha) {
        try {
            List<Produto> prods = repo.produtos(true);
            if (prods.isEmpty()) {
                aviso("Cadastre um produto fabricado com fórmula primeiro.");
                return null;
            }
            JComboBox<Produto> cb = new JComboBox<>(prods.toArray(new Produto[0]));
            JTextField vol = new JTextField(n3(prods.get(0).volumeLote), 10);
            JTextField numero = new JTextField(repo.sugerirNumeroLote(prods.get(0).id), 16);
            cb.addActionListener(e -> {
                vol.setText(n3(((Produto) cb.getSelectedItem()).volumeLote));
                try { numero.setText(repo.sugerirNumeroLote(((Produto) cb.getSelectedItem()).id)); } catch (Exception ignore) { }
            });
            JTextField obs = new JTextField(30);
            JPanel f = formulario(new String[]{"Produto", "Número do lote (sugerido, pode alterar)", "Volume do lote (L)",
                            "Observação (tanque, receita...)"},
                    new JComponent[]{cb, numero, vol, obs});
            f.add(new JLabel("<html><i>Ao gravar, os insumos da fórmula saem do estoque (proporcional ao volume).</i></html>"));
            if (TeclaEsc.confirmar(this, f, trilha ? "Trilha de produção - 1. Novo lote" : "Novo lote de fabricação", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
            Produto p = (Produto) cb.getSelectedItem();
            double v = num(vol.getText());
            Lote l;
            try {
                l = repo.criarLote(p.id, v, numero.getText(), usuario, obs.getText(), false);
            } catch (ManufaturaRepository.FaltaInsumoException fe) {
                if (TeclaEsc.confirmar(this, fe.getMessage() + "\n\nProduzir mesmo assim? (o estoque desses "
                        + "insumos fica negativo até lançar a entrada)", "Insumos insuficientes", JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return null;
                l = repo.criarLote(p.id, v, numero.getText(), usuario, obs.getText(), true);
            }
            cbStatusLote.setSelectedItem("TODOS");
            carregarLotes();
            if (trilha) {
                iniciarBrassagem(l);
                return l;
            }
            info("Lote " + l.numero + " aberto: " + n3(l.volumePrevisto) + " L de " + l.produto
                    + ".\nOs insumos já saíram do estoque. No fim da produção use \"Fim da produção → Quarentena\".");
            return l;
        } catch (Exception ex) {
            erro(ex);
            return null;
        }
    }

    private void enviarQuarentena() { enviarQuarentena(loteSelecionado(tLotes, listaLotes)); }

    private void enviarQuarentena(Lote l) {
        if (l == null) return;
        if (!ManufaturaRepository.PRODUCAO.equals(l.status)) {
            aviso("Só lotes em PRODUCAO vão para a quarentena.");
            return;
        }
        try {
            Produto p = repo.produto(l.produtoId);
            double fator = l.volumePrevisto / p.volumeLote;
            JTextField vol = new JTextField(n3(l.volumePrevisto * p.rendimentoPct / 100.0), 10),
                    hh = new JTextField(n2(p.horasHomemLote * fator), 8), kwh = new JTextField(n2(p.kwhLote * fator), 8);
            JPanel f = formulario(new String[]{"Lote", "Volume real envasado (L)", "Horas homem gastas", "Energia gasta (kWh)"},
                    new JComponent[]{new JLabel(l.numero + " - " + l.produto), vol, hh, kwh});
            f.add(new JLabel("<html><i>O custo real do lote é calculado agora. Quarentena de " + p.diasQuarentena
                    + " dias.</i></html>"));
            if (TeclaEsc.confirmar(this, f, "Fim da produção → Quarentena", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            Lote r = repo.enviarQuarentena(l.id, num(vol.getText()), num(hh.getText()), num(kwh.getText()), usuario);
            carregarLotes();
            if (painelFabrica != null && painelFabrica.isShowing()) carregarFabrica();
            info("Lote " + r.numero + " em quarentena até " + D.format(r.liberacaoPrevista) + ".\nCusto total R$ "
                    + n2(r.custoTotal) + " · R$ " + n4(r.custoLitro) + " por litro.");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void detalhesLote(Lote l) {
        if (l == null) return;
        try {
            StringBuilder sb = new StringBuilder("<html><h3 style='margin:0'>Lote " + l.numero + " - " + l.produto + "</h3>")
                    .append("Situação: <b>").append(l.status).append("</b><br>Início: ").append(dh(l.dataInicio))
                    .append(" · por ").append(l.usuario).append("<br>Volume previsto: ").append(n3(l.volumePrevisto))
                    .append(" L · real: ").append(n3(l.volumeReal)).append(" L · unidades: ").append(n3(l.unidades))
                    .append(l.dataValidade == null ? "" : "<br>Validade: <b>" + D.format(l.dataValidade) + "</b>")
                    .append(l.litrosDescartados > 0 ? "<br>Descartado: <b>" + n3(l.litrosDescartados) + " L</b>" : "")
                    .append("<br><br><b>Insumos consumidos</b><table border=0 cellpadding=2>");
            for (Object[] o : repo.insumosDoLote(l.id)) {
                sb.append("<tr><td>").append(o[0]).append("</td><td align=right>").append(n4((Double) o[2])).append(" ")
                        .append(o[1]).append("</td><td align=right>R$ ").append(n4((Double) o[3])).append("</td><td align=right>R$ ")
                        .append(n2((Double) o[4])).append("</td></tr>");
            }
            sb.append("</table>");
            if (l.custoTotal > 0) {
                sb.append("<br><b>Custo real</b>: insumos R$ ").append(n2(l.custoInsumos)).append(" · mão de obra R$ ")
                        .append(n2(l.custoMaoObra)).append(" · energia R$ ").append(n2(l.custoEnergia))
                        .append(" · aluguel e fixos R$ ").append(n2(l.custoRateio)).append("<br>Total <b>R$ ")
                        .append(n2(l.custoTotal)).append("</b> · <b>R$ ").append(n4(l.custoLitro)).append(" por litro</b>");
            }
            if (!l.liberadoPor.isEmpty()) sb.append("<br><br>").append(ManufaturaRepository.REPROVADO.equals(l.status)
                    ? "Reprovado" : "Liberado").append(" por ").append(l.liberadoPor).append(" em ").append(dh(l.dataLiberacao));
            if (!l.documentoEstoque.isEmpty()) sb.append("<br>Entrada no estoque: ").append(l.documentoEstoque);
            if (!l.motivoReprovacao.isEmpty()) sb.append("<br>Motivo da reprovação: ").append(l.motivoReprovacao);
            if (!l.obs.isEmpty()) sb.append("<br>Obs.: ").append(l.obs);
            JOptionPane.showMessageDialog(this, new JLabel(sb.append("</html>").toString()), "Lote " + l.numero,
                    JOptionPane.PLAIN_MESSAGE);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void reprovar(Lote l) {
        if (l == null) return;
        String motivo = JOptionPane.showInputDialog(this, "Motivo da reprovação do lote " + l.numero
                + " (nada entra no estoque):", "Reprovar lote", JOptionPane.WARNING_MESSAGE);
        if (motivo == null) return;
        try {
            repo.reprovarLote(l.id, motivo, administrador);
            recarregarAbaAtual();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // QUARENTENA
    // =====================================================================
    private JComponent criarQuarentena() {
        JPanel barra = barra();
        barra.add(botao("Liberar lote → estoque de venda", this::liberar));
        barra.add(botao("Reprovar lote", () -> reprovar(loteSelecionado(tQuarentena, listaQuarentena))));
        barra.add(botao("Descarte de cerveja", () -> descartarLote(loteSelecionado(tQuarentena, listaQuarentena))));
        barra.add(botao("Etiquetas do lote", () -> imprimirEtiquetas(loteSelecionado(tQuarentena, listaQuarentena))));
        barra.add(botao("Detalhes / custo do lote", () -> detalhesLote(loteSelecionado(tQuarentena, listaQuarentena))));
        return comBarra(barra, rolagem(tQuarentena, "Lotes em quarentena (aguardando análise e liberação)"));
    }

    private void carregarQuarentena() throws Exception {
        listaQuarentena = repo.lotes(ManufaturaRepository.QUARENTENA);
        mQuarentena.setRowCount(0);
        Date hoje = new Date();
        for (Lote l : listaQuarentena) {
            Produto p = repo.produto(l.produtoId);
            boolean pronto = l.liberacaoPrevista == null || !l.liberacaoPrevista.after(hoje);
            mQuarentena.addRow(new Object[]{l.numero, l.produto, dh(l.dataQuarentena),
                    l.liberacaoPrevista == null ? "" : D.format(l.liberacaoPrevista),
                    pronto ? "Pronto para liberar" : "Aguardando prazo", n3(l.volumeReal), n3(l.unidades), n4(l.custoLitro),
                    l.dataValidade == null ? "" : D.format(l.dataValidade),
                    p == null || p.controleProduto == null ? "(nenhum: só registra)" : p.controleProduto + " - "
                            + p.descricaoProdutoVenda});
        }
    }

    private void liberar() {
        Lote l = loteSelecionado(tQuarentena, listaQuarentena);
        if (l == null) return;
        try {
            Produto p = repo.produto(l.produtoId);
            final Integer[] destino = {p.controleProduto};
            final String[] nomeDestino = {p.controleProduto == null ? "" : p.descricaoProdutoVenda};
            JLabel lblDest = new JLabel();
            Runnable atualiza = () -> lblDest.setText("<html>" + (destino[0] == null
                    ? "<b>(nenhum)</b> - o lote só fica registrado como liberado"
                    : "Entram <b>" + n3(l.unidades) + "</b> unidades no estoque de <b>" + destino[0] + " - " + nomeDestino[0]
                    + "</b><br>(ficha Kardex: Entrada de produção)") + "</html>");
            atualiza.run();
            JButton trocar = new JButton("Escolher / trocar produto de venda...");
            JButton nenhum = new JButton("Não dar entrada");
            JCheckBox lembrar = new JCheckBox("Ligar este produto de venda à fórmula (próximos lotes já vêm com ele)", false);
            trocar.addActionListener(e -> {
                estoque.EstoqueMateriaisRepository.Produto v = escolherProdutoVenda();
                if (v != null) {
                    destino[0] = v.controle;
                    nomeDestino[0] = v.descricao;
                    lembrar.setSelected(p.controleProduto == null);
                    atualiza.run();
                }
            });
            nenhum.addActionListener(e -> {
                destino[0] = null;
                lembrar.setSelected(false);
                atualiza.run();
            });
            JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            bts.add(trocar);
            bts.add(nenhum);
            String aviso = l.liberacaoPrevista != null && l.liberacaoPrevista.after(new Date())
                    ? "<html><b style='color:#B00020'>ATENÇÃO: a quarentena vai até " + D.format(l.liberacaoPrevista) + ".</b></html>" : " ";
            JTextField obs = new JTextField(30);
            JCheckBox etiquetas = new JCheckBox("Imprimir as etiquetas do lote depois de liberar", true);
            JPanel f = formulario(new String[]{"Lote", "Validade", "Vai para o estoque de venda", "", "", "", "Análise / observação", ""},
                    new JComponent[]{new JLabel(l.numero + " - " + l.produto), new JLabel(l.dataValidade == null ? "(sem validade)"
                            : D.format(l.dataValidade)), lblDest, bts, lembrar, new JLabel(aviso), obs, etiquetas});
            if (TeclaEsc.confirmar(this, f, "Liberar lote da quarentena", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
            Lote r = repo.liberarLote(l.id, destino[0] == null ? 0 : destino[0], usuario, administrador, obs.getText());
            if (lembrar.isSelected() && destino[0] != null) {
                p.controleProduto = destino[0];
                repo.salvarProduto(p);
            }
            carregarQuarentena();
            info("Lote " + r.numero + " liberado." + (r.documentoEstoque.isEmpty() ? "" : "\nEstoque de venda atualizado ("
                    + r.documentoEstoque + ")."));
            if (etiquetas.isSelected()) imprimirEtiquetas(r);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Etiquetas do lote (PDF): produto, lote, fabricação, envase, liberação, validade e código de barras. */
    private void imprimirEtiquetas(Lote l) {
        if (l == null) return;
        try {
            Produto p = repo.produto(l.produtoId);
            JComboBox<String> fmt = new JComboBox<>();
            for (Object[] o : EtiquetaLote.FORMATOS) fmt.addItem((String) o[0]);
            int sug = (int) Math.max(1, Math.ceil(l.unidades > 0 ? l.unidades : l.volumePrevisto / Math.max(1, p.litrosPorUnidade)));
            JTextField qtd = new JTextField(String.valueOf(sug), 6), emp = new JTextField(30),
                    nome = new JTextField(l.produto, 34), cont = new JTextField(n3(p.litrosPorUnidade) + " L", 10);
            JTextField val = new JTextField(l.dataValidade == null ? "" : D.format(l.dataValidade), 10);
            if (TeclaEsc.confirmar(this, formulario(new String[]{"Lote", "Formato", "Quantidade de etiquetas",
                                    "Nome na etiqueta", "Conteúdo (ex.: 30 L, 600 ML)", "Validade (dd/mm/aaaa)", "Empresa / fábrica (opcional)"},
                            new JComponent[]{new JLabel(l.numero + " (" + l.status + ")"), fmt, qtd, nome, cont, val, emp}),
                    "Etiquetas do lote", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            EtiquetaLote.Dados d = new EtiquetaLote.Dados();
            d.empresa = emp.getText().trim();
            d.produto = nome.getText().trim();
            d.estilo = p.estilo;
            d.conteudo = cont.getText().trim();
            d.lote = l.numero;
            d.fabricacao = l.dataInicio;
            d.envase = l.dataQuarentena;
            d.liberacao = l.dataLiberacao;
            d.validade = data(val.getText());
            int n = (int) num(qtd.getText());
            if (n <= 0 || n > 5000) throw new Exception("Quantidade de etiquetas: de 1 a 5000.");
            File arq = File.createTempFile("etiquetas-" + l.numero.replaceAll("[^A-Za-z0-9-]", "") + "-", ".pdf");
            EtiquetaLote.gerar(d, fmt.getSelectedIndex(), n, arq);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(arq);
            else info("Etiquetas gravadas em\n" + arq.getAbsolutePath());
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // CUSTOS INDIRETOS (parâmetros)
    // =====================================================================
    private JComponent criarParametros() {
        JTable t = new JTable(mParam);
        t.setRowHeight(26);
        t.removeColumn(t.getColumnModel().getColumn(2));
        t.getColumnModel().getColumn(0).setPreferredWidth(520);
        JPanel barra = barra();
        barra.add(botao("Gravar", () -> {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            try {
                for (int r = 0; r < mParam.getRowCount(); r++) {
                    repo.salvarParametro((String) mParam.getValueAt(r, 2), num(String.valueOf(mParam.getValueAt(r, 1))));
                }
                carregarParametros();
                info("Custos indiretos gravados. As próximas fichas de custo e lotes usam os valores novos.");
            } catch (Exception ex) {
                erro(ex);
            }
        }));
        JLabel ajuda = new JLabel("<html>Aluguel e despesas fixas são divididos pela produção mensal em litros e cobrados "
                + "por litro produzido. Hora homem e energia são cobradas pelas horas e kWh de cada lote (cadastro do produto "
                + "ou valor real informado no fim da produção).</html>");
        ajuda.setBorder(new EmptyBorder(8, 10, 8, 10));
        JPanel c = new JPanel(new BorderLayout());
        c.add(rolagem(t, "Custos indiretos (clique no valor para alterar)"), BorderLayout.CENTER);
        c.add(ajuda, BorderLayout.SOUTH);
        JTabbedPane sub = new JTabbedPane();
        sub.addTab("Parâmetros", comBarra(barra, c));
        sub.addTab("Contas de consumo (energia, água, gás, aluguel...)", criarContas());
        sub.addTab("Planilha da hora homem", criarHoraHomem());
        return sub;
    }

    private void carregarParametros() throws Exception {
        mParam.setRowCount(0);
        carregarContas();
        carregarPessoas();
        for (Map.Entry<String, Object[]> e : repo.parametros().entrySet()) {
            mParam.addRow(new Object[]{e.getValue()[1], n4((Double) e.getValue()[0]), e.getKey()});
        }
    }

    // =====================================================================
    // FÁBRICA (caldeira e tanques) - desenho + ações por clique
    // =====================================================================
    private final FabricaRepository fab = new FabricaRepository();
    private PainelFabrica painelFabrica;
    private List<FabricaRepository.Equipamento> listaEquip;
    private final JLabel lblFabrica = new JLabel(" ");

    private JComponent criarFabrica() {
        painelFabrica = new PainelFabrica(this::acoesEquipamento);
        JPanel barra = barra();
        barra.add(botao("Atualizar", this::recarregarAbaAtual));
        barra.add(botao("Novo equipamento", () -> editarEquipamento(null)));
        barra.add(botao("Equipamentos (cadastro)", this::listaEquipamentos));
        barra.add(botao("Histórico de um lote", this::historicoLote));
        lblFabrica.setBorder(new EmptyBorder(0, 12, 0, 0));
        barra.add(lblFabrica);
        JScrollPane sp = new JScrollPane(painelFabrica);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setBorder(BorderFactory.createEmptyBorder());
        trilha = new TrilhaProducao(this::acoesTrilha);
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(barra, BorderLayout.NORTH);
        topo.add(trilha, BorderLayout.CENTER);
        lblAvanco.setBorder(new EmptyBorder(2, 20, 4, 8));
        lblAvanco.setForeground(new Color(0xB71C1C));
        topo.add(lblAvanco, BorderLayout.SOUTH);
        // a cada 30 s: avanço automático dos tanques (se ligado) e atualização do desenho (outros computadores podem mexer)
        new Timer(30000, e -> {
            avancoAutomatico();
            if (painelFabrica.isShowing()) recarregarAbaAtual();
        }).start();
        return comBarra(topo, sp);
    }

    // ------------------------------------------------------------------ TRILHA DE PRODUÇÃO
    private TrilhaProducao trilha;
    private final JLabel lblAvanco = new JLabel(" ");
    private final java.util.Set<String> avisosMostrados = new java.util.HashSet<>();

    /** Lote que acabou de ser aberto no quadro 1: vai para o primeiro tanque de brassagem (ou caldeira) livre. */
    private void iniciarBrassagem(Lote l) {
        try {
            FabricaRepository.Equipamento b = fab.primeiroLivre(FabricaRepository.BRASSAGEM, l.volumePrevisto);
            if (b == null) b = fab.primeiroLivre(FabricaRepository.CALDEIRA, l.volumePrevisto);
            if (b == null) {
                aviso("Lote " + l.numero + " aberto (insumos já baixados), mas nenhum tanque de brassagem está LIVRE com capacidade para "
                        + n3(l.volumePrevisto) + " L.\nQuando liberar, clique no tanque e use \"Colocar lote em produção\".");
            } else {
                fab.alocar(b.id, l.id, l.volumePrevisto, usuario, "Trilha: início da brassagem");
                FabricaRepository.Equipamento agora = null;
                for (FabricaRepository.Equipamento x : fab.listar(true)) if (x.id == b.id) agora = x;
                info("Lote " + l.numero + " - " + l.produto + " (" + n3(l.volumePrevisto) + " L)\nem brassagem no " + b.codigo + " - " + b.nome
                        + (agora != null && agora.previstoFim != null ? "\nFim previsto: " + new SimpleDateFormat("dd/MM HH:mm").format(agora.previstoFim)
                        + " (" + PainelFabrica.falta(agora.previstoFim) + ")" : "")
                        + "\n\nAo acabar o tempo o lote passa sozinho para o resfriamento (parâmetro \"" + ManufaturaRepository.P_AVANCO_AUTO + "\").");
            }
            carregarFabrica();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Clique num quadro da trilha. */
    private void acoesTrilha(int etapa, Component origem, int x, int y) {
        if (etapa == TrilhaProducao.NOVO) {
            abrirLote(true);
            return;
        }
        try {
            if (listaEquip == null) carregarFabrica();
            JPopupMenu m = new JPopupMenu();
            boolean algum = false;
            int etapaLotes = etapa == TrilhaProducao.ENVASE ? TrilhaProducao.MATURACAO : etapa;
            for (FabricaRepository.Equipamento e : listaEquip) {
                if (!e.ativo || !e.emUso() || TrilhaProducao.etapa(e.tipo) != etapaLotes) continue;
                algum = true;
                String situacao = e.pronto() ? "TEMPO CONCLUÍDO" : e.previstoFim != null ? PainelFabrica.falta(e.previstoFim) : "em andamento";
                JMenu sub = new JMenu("Lote " + e.loteNumero + " - " + e.produto + "  [" + e.codigo + " · " + situacao + "]");
                String prox = FabricaRepository.proximoTipo(e.tipo);
                if (prox != null && etapa != TrilhaProducao.ENVASE) {
                    sub.add(menuItem("Avançar agora para " + FabricaRepository.nomeTipo(prox).toLowerCase() + " (primeiro tanque livre)", () -> {
                        if (!e.pronto() && TeclaEsc.confirmar(this, "O tempo da etapa do lote " + e.loteNumero + " ainda não acabou ("
                                + PainelFabrica.falta(e.previstoFim) + ").\nAvançar mesmo assim?", "Trilha de produção",
                                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                        fabAcao(() -> {
                            FabricaRepository.Equipamento d = fab.avancar(e.id, usuario, "Trilha: avanço manual");
                            lblAvanco.setText("Lote " + e.loteNumero + ": " + e.codigo + " → " + d.codigo + " (" + FabricaRepository.nomeTipo(d.tipo) + ")");
                        });
                    }));
                } else {
                    sub.add(menuItem("Fim da produção → Quarentena", () -> {
                        try { enviarQuarentena(repo.lote(e.loteId)); } catch (Exception ex) { erro(ex); }
                    }));
                }
                sub.add(menuItem("Transferir para outro tanque (escolher)", () -> transferirDe(e)));
                sub.add(menuItem("Ver o lote", () -> {
                    try { detalhesLote(repo.lote(e.loteId)); } catch (Exception ex) { erro(ex); }
                }));
                m.add(sub);
            }
            if (!algum) {
                JMenuItem vazio = new JMenuItem(etapa == TrilhaProducao.ENVASE ? "Nenhum lote na maturação" : "Nenhum lote nesta etapa");
                vazio.setEnabled(false);
                m.add(vazio);
            }
            if (etapa == TrilhaProducao.ENVASE) {
                m.addSeparator();
                m.add(menuItem("Abrir a Quarentena (análise e liberação)", () -> irPara(ABA_QUARENTENA)));
            }
            m.show(origem, x, y);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Timer de 30 s: com o parâmetro ligado, passa sozinho para o próximo tanque o lote cujo tempo acabou. */
    private void avancoAutomatico() {
        try {
            Object[] p = repo.parametros().get(ManufaturaRepository.P_AVANCO_AUTO);
            if (p == null || ((Double) p[0]) < 1) return;
            List<String> msgs = fab.avancarVencidos(usuario);
            if (msgs.isEmpty()) return;
            StringBuilder novos = new StringBuilder();
            for (String s : msgs) if (avisosMostrados.add(s)) novos.append(s).append('\n');
            lblAvanco.setText("<html><b>Trilha:</b> " + String.join(" · ", msgs) + "</html>");
            if (painelFabrica.isShowing()) carregarFabrica();
            if (novos.length() > 0 && isShowing()) {
                Toolkit.getDefaultToolkit().beep();
                JOptionPane.showMessageDialog(this, "Tempo da etapa concluído:\n\n" + novos, "Trilha de produção",
                        JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception ex) {
            lblAvanco.setText("Avanço automático: " + ex.getMessage());
        }
    }

    private void carregarFabrica() throws Exception {
        listaEquip = fab.listar(false);
        painelFabrica.setEquipamentos(listaEquip);
        if (trilha != null) {
            java.util.Set<Integer> noTanque = new java.util.HashSet<>();
            for (FabricaRepository.Equipamento e : listaEquip) if (e.emUso() && e.loteId != null) noTanque.add(e.loteId);
            int semTanque = 0;
            for (Lote l : repo.lotes(ManufaturaRepository.PRODUCAO)) if (!noTanque.contains(l.id)) semTanque++;
            trilha.atualizar(listaEquip, semTanque, repo.lotes(ManufaturaRepository.QUARENTENA).size());
        }
        int uso = 0, livre = 0, limp = 0;
        for (FabricaRepository.Equipamento e : listaEquip) {
            if (!e.ativo) continue;
            if (e.emUso()) uso++;
            else if (FabricaRepository.LIVRE.equals(e.status)) livre++;
            else if (FabricaRepository.LIMPEZA.equals(e.status)) limp++;
        }
        lblFabrica.setText("<html>Em uso: <b>" + uso + "</b> · Livres: <b>" + livre + "</b> · Em limpeza: <b>" + limp
                + "</b> · atualizado " + new SimpleDateFormat("HH:mm:ss").format(new Date())
                + " · <i>clique no equipamento para as ações</i></html>");
    }

    /** Menu de ações conforme a situação do equipamento clicado. */
    private void acoesEquipamento(FabricaRepository.Equipamento e, Component origem, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        JMenuItem titulo = new JMenuItem(e.codigo + " - " + e.nome + "  (" + FabricaRepository.nomeStatus(e.status) + ")");
        titulo.setEnabled(false);
        m.add(titulo);
        m.addSeparator();
        switch (e.status) {
            case FabricaRepository.LIVRE:
                m.add(menuItem(FabricaRepository.CALDEIRA.equals(e.tipo) ? "Iniciar batelada (colocar lote)" : "Colocar lote em produção",
                        () -> alocarLote(e)));
                m.add(menuItem("Receber de outro equipamento (transferência)", () -> receberTransferencia(e)));
                m.add(menuItem("Entrar em manutenção", () -> fabAcao(() -> fab.manutencao(e.id, true, usuario, pedirObs("Motivo da manutenção")))));
                break;
            case FabricaRepository.EM_USO:
                m.add(menuItem("Transferir lote para outro equipamento", () -> transferirDe(e)));
                m.add(menuItem(FabricaRepository.CALDEIRA.equals(e.tipo) ? "Fim da batelada (esvaziar → limpeza)"
                        : "Esvaziar (envase / fim da etapa → limpeza)", () -> {
                    if (TeclaEsc.confirmar(this, "Esvaziar " + e.codigo + " (lote " + e.loteNumero + ")?\nO equipamento vai para LIMPEZA.",
                            "Fábrica", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
                        fabAcao(() -> fab.esvaziar(e.id, usuario, pedirObs("Observação (opcional)")));
                }));
                m.add(menuItem("Registrar temperatura", () -> {
                    String t = JOptionPane.showInputDialog(this, "Temperatura atual de " + e.codigo + " (°C):",
                            e.temperatura == null ? "" : n2(e.temperatura));
                    if (t != null && !t.trim().isEmpty()) fabAcao(() -> fab.temperatura(e.id, num(t), usuario));
                }));
                m.add(menuItem("Ver o lote " + e.loteNumero, () -> {
                    try { detalhesLote(repo.lote(e.loteId)); } catch (Exception ex) { erro(ex); }
                }));
                break;
            case FabricaRepository.LIMPEZA:
                m.add(menuItem("Limpeza / sanitização concluída (fica livre)",
                        () -> fabAcao(() -> fab.limpezaConcluida(e.id, usuario, pedirObs("Produto / observação da limpeza (opcional)")))));
                m.add(menuItem("Entrar em manutenção", () -> fabAcao(() -> fab.manutencao(e.id, true, usuario, pedirObs("Motivo da manutenção")))));
                break;
            case FabricaRepository.MANUTENCAO:
                m.add(menuItem("Manutenção concluída (fica livre)",
                        () -> fabAcao(() -> fab.manutencao(e.id, false, usuario, pedirObs("Serviço feito (opcional)")))));
                break;
            default: break;
        }
        m.addSeparator();
        m.add(menuItem("Histórico do equipamento", () -> mostrarHistorico("Histórico - " + e.codigo, e.id, 0)));
        m.add(menuItem("Alterar cadastro", () -> editarEquipamento(e)));
        m.show(origem, x, y);
    }

    private interface AcaoBanco { void executar() throws Exception; }

    private void fabAcao(AcaoBanco a) {
        try {
            a.executar();
            carregarFabrica();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private static JMenuItem menuItem(String texto, Runnable r) {
        JMenuItem i = new JMenuItem(texto);
        i.addActionListener(ev -> r.run());
        return i;
    }

    private String pedirObs(String pergunta) {
        String s = JOptionPane.showInputDialog(this, pergunta, "Fábrica", JOptionPane.PLAIN_MESSAGE);
        return s == null ? "" : s.trim();
    }

    private void alocarLote(FabricaRepository.Equipamento e) {
        try {
            List<Lote> lotes = repo.lotes(ManufaturaRepository.PRODUCAO);
            if (lotes.isEmpty()) {
                aviso("Nenhum lote em produção. Abra um lote em \"Lotes de Fabricação\" (ele dá baixa nos insumos).");
                return;
            }
            JComboBox<String> cb = new JComboBox<>();
            for (Lote l : lotes) cb.addItem(l.numero + " - " + l.produto + " (" + n3(l.volumePrevisto) + " L)");
            JTextField vol = new JTextField(n3(Math.min(lotes.get(0).volumePrevisto, e.capacidade)), 8);
            cb.addActionListener(ev -> vol.setText(n3(Math.min(lotes.get(cb.getSelectedIndex()).volumePrevisto, e.capacidade))));
            JTextField obs = new JTextField(25);
            if (TeclaEsc.confirmar(this, formulario(new String[]{"Equipamento", "Lote em produção", "Volume (L)", "Observação"},
                            new JComponent[]{new JLabel(e.toString()), cb, vol, obs}),
                    FabricaRepository.CALDEIRA.equals(e.tipo) ? "Iniciar batelada" : "Colocar lote", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            Lote l = lotes.get(cb.getSelectedIndex());
            fabAcao(() -> fab.alocar(e.id, l.id, num(vol.getText()), usuario, obs.getText()));
        } catch (Exception ex) {
            erro(ex);
        }
    }

    /** Escolhe o destino LIVRE para o lote que está em "origem". */
    private void transferirDe(FabricaRepository.Equipamento origem) {
        List<FabricaRepository.Equipamento> livres = new java.util.ArrayList<>();
        for (FabricaRepository.Equipamento x : listaEquip) if (x.ativo && FabricaRepository.LIVRE.equals(x.status)) livres.add(x);
        if (livres.isEmpty()) {
            aviso("Nenhum equipamento livre (os que estão em limpeza precisam da \"Limpeza concluída\").");
            return;
        }
        // sugere o próximo tipo do processo
        int sugerido = 0;
        int ordemOrigem = java.util.Arrays.asList(FabricaRepository.TIPOS).indexOf(origem.tipo);
        for (int i = 0; i < livres.size(); i++) {
            if (java.util.Arrays.asList(FabricaRepository.TIPOS).indexOf(livres.get(i).tipo) > ordemOrigem) { sugerido = i; break; }
        }
        JComboBox<FabricaRepository.Equipamento> cb = new JComboBox<>(livres.toArray(new FabricaRepository.Equipamento[0]));
        cb.setSelectedIndex(sugerido);
        JTextField vol = new JTextField(n3(origem.volume), 8), obs = new JTextField(25);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"De", "Lote", "Para", "Volume transferido (L)", "Observação"},
                        new JComponent[]{new JLabel(origem.toString()), new JLabel(origem.loteNumero + " - " + origem.produto), cb, vol, obs}),
                "Transferir lote", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        FabricaRepository.Equipamento d = (FabricaRepository.Equipamento) cb.getSelectedItem();
        fabAcao(() -> fab.transferir(origem.id, d.id, num(vol.getText()), usuario, obs.getText()));
    }

    /** Clicou num equipamento LIVRE: escolhe de onde vem o lote. */
    private void receberTransferencia(FabricaRepository.Equipamento destino) {
        List<FabricaRepository.Equipamento> ocupados = new java.util.ArrayList<>();
        for (FabricaRepository.Equipamento x : listaEquip) if (x.ativo && x.emUso()) ocupados.add(x);
        if (ocupados.isEmpty()) {
            aviso("Nenhum equipamento com lote para transferir.");
            return;
        }
        JComboBox<String> cb = new JComboBox<>();
        for (FabricaRepository.Equipamento x : ocupados) cb.addItem(x.codigo + " - lote " + x.loteNumero + " (" + x.produto + ", " + n3(x.volume) + " L)");
        JTextField vol = new JTextField(n3(Math.min(ocupados.get(0).volume, destino.capacidade)), 8), obs = new JTextField(25);
        cb.addActionListener(ev -> vol.setText(n3(Math.min(ocupados.get(cb.getSelectedIndex()).volume, destino.capacidade))));
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Para", "Vem de", "Volume (L)", "Observação"},
                        new JComponent[]{new JLabel(destino.toString()), cb, vol, obs}),
                "Receber lote", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        FabricaRepository.Equipamento o = ocupados.get(cb.getSelectedIndex());
        fabAcao(() -> fab.transferir(o.id, destino.id, num(vol.getText()), usuario, obs.getText()));
    }

    private void editarEquipamento(FabricaRepository.Equipamento atual) {
        FabricaRepository.Equipamento e = atual == null ? new FabricaRepository.Equipamento() : atual;
        JTextField cod = new JTextField(e.codigo, 10), nome = new JTextField(e.nome, 25), cap = new JTextField(n3(e.capacidade), 8),
                ordem = new JTextField(String.valueOf(e.ordem), 5), obs = new JTextField(e.obs, 25);
        JComboBox<String> tipo = new JComboBox<>(FabricaRepository.TIPOS);
        tipo.setSelectedItem(e.tipo);
        JCheckBox ativo = new JCheckBox("Ativo (aparece no desenho)", e.ativo);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Código (ex.: FT-04)", "Nome", "Tipo / etapa", "Capacidade (L)",
                                "Ordem na coluna", "Observação", ""},
                        new JComponent[]{cod, nome, tipo, cap, ordem, obs, ativo}),
                atual == null ? "Novo equipamento" : "Alterar equipamento", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) return;
        try {
            e.codigo = cod.getText();
            e.nome = nome.getText();
            e.tipo = (String) tipo.getSelectedItem();
            e.capacidade = num(cap.getText());
            e.ordem = (int) num(ordem.getText());
            e.obs = obs.getText();
            e.ativo = ativo.isSelected();
            fab.salvar(e);
            carregarFabrica();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void listaEquipamentos() {
        try {
            DefaultTableModel m = modelo("Código", "Nome", "Tipo", "Capacidade (L)", "Situação", "Lote", "Desde", "Ativo");
            List<FabricaRepository.Equipamento> l = fab.listar(false);
            for (FabricaRepository.Equipamento e : l) {
                m.addRow(new Object[]{e.codigo, e.nome, FabricaRepository.nomeTipo(e.tipo), n3(e.capacidade),
                        FabricaRepository.nomeStatus(e.status), e.loteNumero, dh(e.desde), e.ativo ? "Sim" : "Não"});
            }
            JTable t = tabela(m);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(850, 320));
            Object[] op = {"Alterar o selecionado", "Fechar"};
            int r = JOptionPane.showOptionDialog(this, sp, "Equipamentos da fábrica", JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, op, op[1]);
            if (r == 0 && t.getSelectedRow() >= 0) editarEquipamento(l.get(t.convertRowIndexToModel(t.getSelectedRow())));
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void historicoLote() {
        try {
            List<Lote> lotes = repo.lotes(null);
            if (lotes.isEmpty()) {
                aviso("Nenhum lote ainda.");
                return;
            }
            JComboBox<String> cb = new JComboBox<>();
            for (Lote l : lotes) cb.addItem(l.numero + " - " + l.produto + " (" + l.status + ")");
            if (TeclaEsc.confirmar(this, cb, "Histórico do lote nos equipamentos", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            Lote l = lotes.get(cb.getSelectedIndex());
            mostrarHistorico("Lote " + l.numero + " nos equipamentos", 0, l.id);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void mostrarHistorico(String titulo, int equipamentoId, int loteId) {
        try {
            DefaultTableModel m = modelo("Data", "Equipamento", "Lote", "Ação", "Volume (L)", "Temp. (°C)", "Usuário", "Obs");
            for (Object[] o : fab.historico(equipamentoId, loteId)) {
                m.addRow(new Object[]{DH.format((Date) o[0]), o[1], o[2], nomeAcao((String) o[3]),
                        o[4] == null ? "" : n3((Double) o[4]), o[5] == null ? "" : n2((Double) o[5]), o[6], o[7]});
            }
            JScrollPane sp = new JScrollPane(tabela(m));
            sp.setPreferredSize(new Dimension(950, 380));
            JOptionPane.showMessageDialog(this, sp, titulo, JOptionPane.PLAIN_MESSAGE);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private static String nomeAcao(String a) {
        switch (a == null ? "" : a) {
            case "ENTRADA": return "Entrou o lote";
            case "SAIDA": return "Saiu o lote";
            case "LIMPEZA_OK": return "Limpeza concluída";
            case "MANUTENCAO": return "Entrou em manutenção";
            case "MANUTENCAO_OK": return "Manutenção concluída";
            case "TEMPERATURA": return "Temperatura";
            default: return a;
        }
    }

    // =====================================================================
    // DESCARTE, NOVA FÓRMULA E RELATÓRIO DE PRODUÇÃO
    // =====================================================================
    private final ProducaoRepository prodRepo = new ProducaoRepository();
    private final JTextField txtRelDe = new JTextField(10), txtRelAte = new JTextField(10);
    private final GraficoProducao grafico = new GraficoProducao();
    private final DefaultTableModel mRelProduto = modelo("Produto / fórmula", "Lotes", "Previsto (L)", "Envasado (L)", "Rendimento",
            "Unidades", "Descartado (L)", "Custo total (R$)", "Custo/L (R$)");
    private final DefaultTableModel mRelLotes = modelo("Lote", "Produto", "Situação", "Início", "Fim da produção", "Envasado (L)",
            "Descartado (L)", "Custo/L (R$)", "Validade");
    private final DefaultTableModel mRelDescarte = modelo("Data", "Tipo", "Descrição", "Quantidade", "Un", "Custo (R$)", "Motivo",
            "Usuário", "Autorizado por");
    private final JLabel lblRelTotais = new JLabel(" ");

    /** dd/mm/aaaa -> Date (vazio = null). */
    private static Date data(String s) throws Exception {
        if (s == null || s.trim().isEmpty()) return null;
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        try { return f.parse(s.trim()); } catch (Exception e) { throw new Exception("Data inválida: " + s + " (use dd/mm/aaaa)."); }
    }

    private void descartarInsumo() {
        Insumo i = insumoSelecionado();
        if (i == null) return;
        JTextField qtd = new JTextField(10), motivo = new JTextField(30);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Insumo", "Estoque atual", "Quantidade descartada (" + i.unidade + ")",
                        "Motivo (vencido, avariado, contaminado...)"},
                new JComponent[]{new JLabel(i.descricao), new JLabel(n3(i.estoque) + " " + i.unidade
                        + (i.validade == null ? "" : "  ·  validade " + D.format(i.validade))), qtd, motivo}),
                "Descarte de insumo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            double novo = prodRepo.descartarInsumo(i.id, num(qtd.getText()), motivo.getText(), usuario, administrador);
            carregarInsumos();
            info("Descarte registrado. Estoque de " + i.descricao + ": " + n3(novo) + " " + i.unidade + ".");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void descartarLote(Lote l) {
        if (l == null) return;
        boolean quar = ManufaturaRepository.QUARENTENA.equals(l.status);
        if (!quar && !ManufaturaRepository.PRODUCAO.equals(l.status)) {
            aviso("Só lotes em produção ou em quarentena. Depois de liberado, a cerveja já está no estoque de venda:"
                    + "\nuse o acerto de estoque do produto.");
            return;
        }
        double vol = quar ? l.volumeReal : l.volumePrevisto;
        JTextField litros = new JTextField(10), motivo = new JTextField(30);
        JPanel f = formulario(new String[]{"Lote", "Volume atual", "Litros descartados", "Motivo (contaminação, vazamento, sabor...)"},
                new JComponent[]{new JLabel(l.numero + " - " + l.produto + " (" + l.status + ")"), new JLabel(n3(vol) + " L"), litros, motivo});
        f.add(new JLabel("<html><i>" + (quar ? "O custo do lote fica nos litros que sobram (custo por litro sobe)."
                : "O custo dos insumos já consumidos vira perda.") + " Descartando tudo, o lote fica REPROVADO.</i></html>"));
        if (TeclaEsc.confirmar(this, f, "Descarte de cerveja", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            Lote r = prodRepo.descartarLote(l.id, num(litros.getText()), motivo.getText(), usuario, administrador);
            recarregarAbaAtual();
            info(ManufaturaRepository.REPROVADO.equals(r.status) ? "Lote " + r.numero + " descartado por inteiro (REPROVADO)."
                    : "Descarte registrado. Lote " + r.numero + ": " + n3(quar ? r.volumeReal : r.volumePrevisto) + " L"
                    + (quar ? " · R$ " + n4(r.custoLitro) + " por litro." : "."));
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void duplicarProduto() {
        Produto p = lstProdutos.getSelectedValue();
        if (p == null) {
            aviso("Selecione na lista a fórmula que serve de base.");
            return;
        }
        JTextField desc = new JTextField(p.descricao + " - LUPULO ", 34), cod = new JTextField(12);
        JPanel f = formulario(new String[]{"Base", "Nome da nova fórmula", "Código"}, new JComponent[]{new JLabel(p.descricao), desc, cod});
        f.add(new JLabel("<html><i>Copia os dados e todos os insumos. Depois troque o lúpulo (ou o que mudar) na fórmula nova.</i></html>"));
        if (TeclaEsc.confirmar(this, f, "Nova fórmula a partir desta", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            int novo = repo.duplicarProduto(p.id, desc.getText(), cod.getText());
            carregarProdutos();
            for (int i = 0; i < mProdutos.size(); i++) if (mProdutos.get(i).id == novo) lstProdutos.setSelectedIndex(i);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private JComponent criarRelatorio() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        txtRelAte.setText(D.format(cal.getTime()));
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1);
        cal.add(java.util.Calendar.MONTH, -2);
        txtRelDe.setText(D.format(cal.getTime()));
        JPanel barra = barra();
        barra.add(new JLabel("De:"));
        barra.add(txtRelDe);
        barra.add(new JLabel("até:"));
        barra.add(txtRelAte);
        barra.add(botao("Gerar", this::recarregarAbaAtual));
        barra.add(botao("Exportar planilha (CSV)", this::exportarRelatorio));
        lblRelTotais.setBorder(new EmptyBorder(0, 12, 0, 0));
        barra.add(lblRelTotais);

        JTabbedPane det = new JTabbedPane();
        det.addTab("Por produto / fórmula", new JScrollPane(tabela(mRelProduto)));
        det.addTab("Lotes do período", new JScrollPane(tabela(mRelLotes)));
        det.addTab("Descartes do período", new JScrollPane(tabela(mRelDescarte)));
        grafico.setBorder(new EmptyBorder(6, 6, 6, 6));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, grafico, det);
        split.setResizeWeight(0.45);
        return comBarra(barra, split);
    }

    private void gerarRelatorio() throws Exception {
        Date de = data(txtRelDe.getText()), ate = data(txtRelAte.getText());
        if (de == null || ate == null) throw new Exception("Informe o período (dd/mm/aaaa).");
        grafico.setDados(prodRepo.mensal(12));
        mRelProduto.setRowCount(0);
        double prev = 0, litros = 0, desc = 0, custo = 0;
        int lotes = 0;
        for (ProducaoRepository.LinhaProduto x : prodRepo.porProduto(de, ate)) {
            mRelProduto.addRow(new Object[]{x.produto, x.lotes, n3(x.previsto), n3(x.litros), n2(x.rendimento()) + "%",
                    n3(x.unidades), n3(x.descartados), n2(x.custoTotal), n4(x.custoLitro())});
            prev += x.previsto;
            litros += x.litros;
            desc += x.descartados;
            custo += x.custoTotal;
            lotes += x.lotes;
        }
        mRelLotes.setRowCount(0);
        for (Lote l : prodRepo.lotesDoPeriodo(de, ate)) {
            mRelLotes.addRow(new Object[]{l.numero, l.produto, l.status, dh(l.dataInicio), dh(l.dataQuarentena), n3(l.volumeReal),
                    l.litrosDescartados > 0 ? n3(l.litrosDescartados) : "", n4(l.custoLitro),
                    l.dataValidade == null ? "" : D.format(l.dataValidade)});
        }
        mRelDescarte.setRowCount(0);
        double custoDesc = 0;
        for (Object[] o : prodRepo.descartes(de, ate)) {
            mRelDescarte.addRow(new Object[]{DH.format((Date) o[0]), o[1], o[2], n3((Double) o[3]), o[4], n2((Double) o[5]), o[6], o[7], o[8]});
            custoDesc += (Double) o[5];
        }
        lblRelTotais.setText("<html>Lotes: <b>" + lotes + "</b> · Envasado: <b>" + n3(litros) + " L</b> · Rendimento: <b>"
                + (prev > 0 ? n2(litros * 100 / prev) : "0") + "%</b> · Descartado: <b>" + n3(desc) + " L</b> · Custo: <b>R$ "
                + n2(custo) + "</b> (" + (litros > 0 ? "R$ " + n4(custo / litros) + "/L" : "-") + ") · Perdas em descarte: <b>R$ "
                + n2(custoDesc) + "</b></html>");
    }

    private void exportarRelatorio() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new java.io.File("relatorio-producao-" + new SimpleDateFormat("yyyyMMdd").format(new Date()) + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(fc.getSelectedFile()),
                java.nio.charset.StandardCharsets.UTF_8)) {
            w.write('\ufeff');
            w.write("RELATÓRIO DE PRODUÇÃO;" + txtRelDe.getText() + " a " + txtRelAte.getText() + "\r\n\r\n");
            csv(w, "POR PRODUTO / FÓRMULA", mRelProduto);
            csv(w, "LOTES DO PERÍODO", mRelLotes);
            csv(w, "DESCARTES DO PERÍODO", mRelDescarte);
            info("Planilha gravada em\n" + fc.getSelectedFile().getAbsolutePath());
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private static void csv(java.io.Writer w, String titulo, DefaultTableModel m) throws java.io.IOException {
        w.write(titulo + "\r\n");
        for (int c = 0; c < m.getColumnCount(); c++) w.write((c > 0 ? ";" : "") + m.getColumnName(c));
        w.write("\r\n");
        for (int r = 0; r < m.getRowCount(); r++) {
            for (int c = 0; c < m.getColumnCount(); c++) {
                Object v = m.getValueAt(r, c);
                w.write((c > 0 ? ";" : "") + (v == null ? "" : v.toString().replace(";", ",").replace("\n", " ")));
            }
            w.write("\r\n");
        }
        w.write("\r\n");
    }

    // =====================================================================
    // FORNECEDORES DO INSUMO, MODELOS DE FICHA, CONTAS DE CONSUMO E HORA HOMEM
    // =====================================================================
    private final CustosRepository custos = new CustosRepository();
    private final FichaModeloRepository modelos = new FichaModeloRepository();
    private final DefaultTableModel mContas = modelo("Mês", "Tipo", "Fornecedor", "Documento", "Valor (R$)", "Consumo", "R$ por kWh", "Vencimento", "Obs");
    private List<CustosRepository.Conta> listaContas;
    private final JTable tContas = tabela(mContas);
    private final JLabel lblContas = new JLabel(" ");
    private final DefaultTableModel mPessoas = modelo("Nome", "Função", "Salário (R$)", "Encargos (%)", "Benefícios (R$)", "Horas/mês",
            "Custo mensal (R$)", "Custo da hora (R$)", "Ativo");
    private List<CustosRepository.Pessoa> listaPessoas;
    private final JTable tPessoas = tabela(mPessoas);
    private final JLabel lblPessoas = new JLabel(" ");
    private static final SimpleDateFormat MES = new SimpleDateFormat("MM/yyyy");

    private void fornecedoresInsumo(Insumo i) {
        try {
            DefaultTableModel mf = modelo("Fornecedor", "CNPJ", "Compras", "Última compra", "Último preço (R$)", "Menor (R$)", "Maior (R$)", "Médio (R$)");
            for (Object[] o : repo.fornecedoresDoInsumo(i.id)) {
                mf.addRow(new Object[]{o[0], o[1], o[2], dh((Date) o[3]), n4((Double) o[4]), n4((Double) o[5]), n4((Double) o[6]), n4((Double) o[7])});
            }
            DefaultTableModel mc = modelo("Data", "Fornecedor", "Documento", "Quantidade", "Preço (R$)", "Origem", "Usuário");
            for (Object[] o : repo.comprasDoInsumo(i.id)) {
                mc.addRow(new Object[]{dh((Date) o[0]), o[1], o[2], n3((Double) o[3]), n4((Double) o[4]), o[5], o[6]});
            }
            JPanel p = new JPanel(new GridLayout(2, 1, 0, 8));
            p.add(rolagem(tabela(mf), "Fornecedores de " + i.descricao + " (fornecedor principal: "
                    + (i.fornecedor.isEmpty() ? "não informado" : i.fornecedor) + ")"));
            p.add(rolagem(tabela(mc), "Compras (entrada manual, notas de entrada, cupom / XML / PDF)"));
            p.setPreferredSize(new Dimension(1000, 520));
            JOptionPane.showMessageDialog(this, p, "Fornecedores e compras - " + i.descricao, JOptionPane.PLAIN_MESSAGE);
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void modelosFicha() {
        try {
            List<FichaModeloRepository.Modelo> l = modelos.listar(false);
            DefaultTableModel m = modelo("Ficha", "Base dos insumos", "Hora homem", "kWh", "Aluguel", "Fixos", "Produção/mês (L)", "Margem %", "Situação");
            for (FichaModeloRepository.Modelo x : l) {
                m.addRow(new Object[]{x.nome, x.base < 0 ? "Padrão" : ManufaturaRepository.NOMES_BASE[x.base], n2(x.horaHomem), n4(x.kwh),
                        n2(x.aluguel), n2(x.fixos), n3(x.producaoMensal), n2(x.margem), x.ativo ? "Ativa" : "Inativa"});
            }
            JTable t = tabela(m);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(980, 300));
            JPanel p = new JPanel(new BorderLayout(0, 6));
            p.add(new JLabel("<html>Cada fórmula escolhe a sua ficha em <b>Produtos e Fórmulas → Alterar dados do produto</b>."
                    + " Sem ficha, a fórmula usa os Custos Indiretos.</html>"), BorderLayout.NORTH);
            p.add(sp, BorderLayout.CENTER);
            Object[] op = {"Nova ficha", "Alterar", "Copiar", "Inativar / reativar", "Excluir", "Fechar"};
            int r = JOptionPane.showOptionDialog(this, p, "Fichas de custo (modelos)", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, op, op[5]);
            if (r < 0 || r == 5) return;
            FichaModeloRepository.Modelo sel = t.getSelectedRow() >= 0 ? l.get(t.convertRowIndexToModel(t.getSelectedRow())) : null;
            if (r != 0 && sel == null) {
                aviso("Selecione uma ficha na lista.");
                modelosFicha();
                return;
            }
            switch (r) {
                case 0: editarModelo(modelos.novoComPadrao()); break;
                case 1: editarModelo(sel); break;
                case 2:
                    sel.id = 0;
                    sel.nome = sel.nome + " (CÓPIA)";
                    sel.ativo = true;
                    editarModelo(sel);
                    break;
                case 3:
                    sel.ativo = !sel.ativo;
                    modelos.salvar(sel);
                    break;
                case 4:
                    if (TeclaEsc.confirmar(this, "Excluir a ficha " + sel.nome + "?", "Excluir ficha", JOptionPane.YES_NO_OPTION)
                            == JOptionPane.YES_OPTION) modelos.excluir(sel.id);
                    break;
                default: break;
            }
            calcularFicha();
            modelosFicha();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void editarModelo(FichaModeloRepository.Modelo x) throws Exception {
        JTextField nome = new JTextField(x.nome, 28), hh = new JTextField(n4(x.horaHomem), 10), kwh = new JTextField(n4(x.kwh), 10),
                alu = new JTextField(n2(x.aluguel), 10), fix = new JTextField(n2(x.fixos), 10), prod = new JTextField(n3(x.producaoMensal), 10),
                marg = new JTextField(n2(x.margem), 8), obs = new JTextField(x.obs, 30);
        JComboBox<String> base = new JComboBox<>();
        base.addItem("Padrão (Custos Indiretos)");
        for (String s : ManufaturaRepository.NOMES_BASE) base.addItem(s);
        base.setSelectedIndex(x.base + 1);
        JCheckBox ativo = new JCheckBox("Ativa", x.ativo);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Nome (ex.: FICHA LAGER)", "Base do preço dos insumos", "Valor da hora homem (R$)",
                        "Valor do kWh (R$)", "Aluguel mensal (R$)", "Despesas fixas mensais (R$)", "Produção mensal para o rateio (L)",
                        "Margem para o preço sugerido (%)", "Observação", ""},
                new JComponent[]{nome, base, hh, kwh, alu, fix, prod, marg, obs, ativo}),
                x.id == 0 ? "Nova ficha de custo" : "Alterar ficha de custo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) return;
        x.nome = nome.getText();
        x.base = base.getSelectedIndex() - 1;
        x.horaHomem = num(hh.getText());
        x.kwh = num(kwh.getText());
        x.aluguel = num(alu.getText());
        x.fixos = num(fix.getText());
        x.producaoMensal = num(prod.getText());
        x.margem = num(marg.getText());
        x.obs = obs.getText();
        x.ativo = ativo.isSelected();
        modelos.salvar(x);
    }

    // ------------------------------------------------------------------ contas de consumo
    private JComponent criarContas() {
        JPanel barra = barra();
        barra.add(botao("Ler conta (PDF ou XML)...", () -> editarConta(null, true)));
        barra.add(botao("Digitar conta", () -> editarConta(null, false)));
        barra.add(botao("Alterar", () -> { CustosRepository.Conta x = contaSelecionada(); if (x != null) editarConta(x, false); }));
        barra.add(botao("Excluir", () -> {
            CustosRepository.Conta x = contaSelecionada();
            if (x == null) return;
            if (TeclaEsc.confirmar(this, "Excluir a conta " + x.tipo + " de " + MES.format(x.referencia) + "?", "Excluir",
                    JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            try { custos.excluirConta(x.id); carregarContas(); } catch (Exception ex) { erro(ex); }
        }));
        barra.add(botao("Aplicar a média aos Custos Indiretos", this::aplicarMediaContas));
        lblContas.setBorder(new EmptyBorder(6, 10, 6, 10));
        JPanel c = new JPanel(new BorderLayout());
        c.add(rolagem(tContas, "Contas dos últimos 12 meses"), BorderLayout.CENTER);
        c.add(lblContas, BorderLayout.SOUTH);
        return comBarra(barra, c);
    }

    private CustosRepository.Conta contaSelecionada() {
        int r = tContas.getSelectedRow();
        if (r < 0) {
            aviso("Selecione uma conta na lista.");
            return null;
        }
        return listaContas.get(tContas.convertRowIndexToModel(r));
    }

    private void carregarContas() throws Exception {
        listaContas = custos.contas(12);
        mContas.setRowCount(0);
        for (CustosRepository.Conta x : listaContas) {
            mContas.addRow(new Object[]{MES.format(x.referencia), x.tipo, x.fornecedor, x.documento, n2(x.valor),
                    x.consumo > 0 ? n3(x.consumo) + ("ENERGIA".equals(x.tipo) ? " kWh" : " m3") : "",
                    "ENERGIA".equals(x.tipo) && x.consumo > 0 ? n4(x.valor / x.consumo) : "",
                    x.vencimento == null ? "" : D.format(x.vencimento), x.obs});
        }
        double[] md = custos.medias(3);
        lblContas.setText("<html>Média dos últimos 3 meses fechados (" + (int) md[4] + " mês(es) com conta): energia <b>R$ " + n2(md[3])
                + "</b>/mês" + (md[0] > 0 ? " = <b>R$ " + n4(md[0]) + " por kWh</b>" : " (informe os kWh para calcular o valor do kWh)")
                + " · aluguel <b>R$ " + n2(md[1]) + "</b>/mês · demais despesas fixas <b>R$ " + n2(md[2]) + "</b>/mês</html>");
    }

    private void editarConta(CustosRepository.Conta atual, boolean lerArquivo) {
        CustosRepository.Conta x = atual == null ? new CustosRepository.Conta() : atual;
        try {
            if (lerArquivo) {
                JFileChooser fc = new JFileChooser();
                fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Conta em PDF ou XML", "pdf", "xml"));
                if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
                File f = fc.getSelectedFile();
                manufatura.compra.DocumentoCompra d = f.getName().toLowerCase().endsWith(".pdf")
                        ? manufatura.compra.LeitorDocumento.dePdf(f) : manufatura.compra.LeitorDocumento.deXml(f);
                x.arquivo = f.getName();
                x.fornecedor = d.emitente.nome == null ? "" : d.emitente.nome;
                x.documento = d.documentoTexto();
                x.valor = d.valorTotal == null ? 0 : d.valorTotal.doubleValue();
                x.vencimento = d.vencimento;
                String t = (x.fornecedor + " " + d.tipoTexto).toUpperCase();
                x.tipo = t.contains("ENERG") || t.contains("ELETR") || t.contains("LUZ") ? "ENERGIA"
                        : t.contains("AGUA") || t.contains("ÁGUA") || t.contains("SANEA") ? "AGUA" : t.contains("GAS") || t.contains("GÁS") ? "GAS" : "OUTRAS";
                if (d.emissao != null) x.referencia = d.emissao;
                if (!d.avisos.isEmpty()) x.obs = "Conferir: " + d.avisos.get(0);
            }
            java.util.Calendar cal = java.util.Calendar.getInstance();
            if (x.referencia != null) cal.setTime(x.referencia); else cal.add(java.util.Calendar.MONTH, -1);
            JComboBox<String> tipo = new JComboBox<>(CustosRepository.TIPOS_CONTA);
            tipo.setSelectedItem(x.tipo);
            JTextField mes = new JTextField(MES.format(cal.getTime()), 8), forn = new JTextField(x.fornecedor, 28),
                    doc = new JTextField(x.documento, 20), valor = new JTextField(x.valor > 0 ? n2(x.valor) : "", 10),
                    cons = new JTextField(x.consumo > 0 ? n3(x.consumo) : "", 10),
                    venc = new JTextField(x.vencimento == null ? "" : D.format(x.vencimento), 10), obs = new JTextField(x.obs, 30);
            if (TeclaEsc.confirmar(this, formulario(new String[]{"Tipo", "Mês de referência (mm/aaaa)", "Fornecedor", "Documento", "Valor (R$)",
                            "Consumo (kWh na energia; m3 na água e gás)", "Vencimento (dd/mm/aaaa)", "Observação"},
                    new JComponent[]{tipo, mes, forn, doc, valor, cons, venc, obs}),
                    lerArquivo ? "Conta lida do arquivo: confira" : (atual == null ? "Nova conta de consumo" : "Alterar conta"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            x.tipo = (String) tipo.getSelectedItem();
            x.referencia = data("01/" + mes.getText().trim());
            x.fornecedor = forn.getText().trim();
            x.documento = doc.getText().trim();
            x.valor = num(valor.getText());
            x.consumo = cons.getText().trim().isEmpty() ? 0 : num(cons.getText());
            x.vencimento = data(venc.getText());
            x.obs = obs.getText();
            custos.salvarConta(x, usuario);
            carregarContas();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    private void aplicarMediaContas() {
        try {
            double[] md = custos.medias(3);
            if (md[4] == 0) {
                aviso("Não há contas nos últimos 3 meses fechados.");
                return;
            }
            JCheckBox kwh = new JCheckBox("Valor do kWh = R$ " + n4(md[0]), md[0] > 0), alu = new JCheckBox("Aluguel mensal = R$ " + n2(md[1]), md[1] > 0),
                    fix = new JCheckBox("Despesas fixas mensais = R$ " + n2(md[2]), md[2] > 0);
            kwh.setEnabled(md[0] > 0);
            JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
            p.add(new JLabel("Atualizar os Custos Indiretos com a média das contas:"));
            p.add(kwh);
            p.add(alu);
            p.add(fix);
            if (TeclaEsc.confirmar(this, p, "Aplicar média das contas", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
            if (kwh.isSelected()) repo.salvarParametro(ManufaturaRepository.P_KWH, md[0]);
            if (alu.isSelected()) repo.salvarParametro(ManufaturaRepository.P_ALUGUEL, md[1]);
            if (fix.isSelected()) repo.salvarParametro(ManufaturaRepository.P_FIXOS, md[2]);
            carregarParametros();
            info("Custos Indiretos atualizados. As fichas que usam um modelo próprio não mudam (altere o modelo se quiser).");
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // ------------------------------------------------------------------ hora homem
    private JComponent criarHoraHomem() {
        JPanel barra = barra();
        barra.add(botao("Incluir pessoa", () -> editarPessoa(null)));
        barra.add(botao("Alterar", () -> { CustosRepository.Pessoa p = pessoaSelecionada(); if (p != null) editarPessoa(p); }));
        barra.add(botao("Excluir", () -> {
            CustosRepository.Pessoa p = pessoaSelecionada();
            if (p == null) return;
            if (TeclaEsc.confirmar(this, "Excluir " + p.nome + " da planilha?", "Excluir", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            try { custos.excluirPessoa(p.id); carregarPessoas(); } catch (Exception ex) { erro(ex); }
        }));
        barra.add(botao("Aplicar ao valor da hora homem", () -> {
            try {
                double[] h = custos.horaHomem();
                if (h[0] <= 0) { aviso("Inclua as pessoas da produção com salário e horas."); return; }
                if (TeclaEsc.confirmar(this, "Valor da hora homem dos Custos Indiretos = R$ " + n4(h[0]) + "?", "Hora homem",
                        JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                repo.salvarParametro(ManufaturaRepository.P_HORA_HOMEM, h[0]);
                carregarParametros();
            } catch (Exception ex) {
                erro(ex);
            }
        }));
        lblPessoas.setBorder(new EmptyBorder(6, 10, 6, 10));
        JPanel c = new JPanel(new BorderLayout());
        c.add(rolagem(tPessoas, "Pessoas da produção (custo da hora = (salário + encargos + benefícios) ÷ horas por mês)"), BorderLayout.CENTER);
        c.add(lblPessoas, BorderLayout.SOUTH);
        return comBarra(barra, c);
    }

    private CustosRepository.Pessoa pessoaSelecionada() {
        int r = tPessoas.getSelectedRow();
        if (r < 0) {
            aviso("Selecione uma pessoa na lista.");
            return null;
        }
        return listaPessoas.get(tPessoas.convertRowIndexToModel(r));
    }

    private void carregarPessoas() throws Exception {
        listaPessoas = custos.pessoas();
        mPessoas.setRowCount(0);
        for (CustosRepository.Pessoa p : listaPessoas) {
            mPessoas.addRow(new Object[]{p.nome, p.funcao, n2(p.salario), n2(p.encargosPct), n2(p.beneficios), n2(p.horasMes),
                    n2(p.custoMensal()), n4(p.custoHora()), p.ativo ? "Sim" : "Não"});
        }
        double[] h = custos.horaHomem();
        lblPessoas.setText("<html>Pessoas ativas: custo mensal <b>R$ " + n2(h[1]) + "</b> · <b>" + n2(h[2]) + " h</b> por mês · "
                + "custo médio da hora: <b style='color:#1F4E79'>R$ " + n4(h[0]) + "</b></html>");
    }

    private void editarPessoa(CustosRepository.Pessoa atual) {
        CustosRepository.Pessoa p = atual == null ? new CustosRepository.Pessoa() : atual;
        JTextField nome = new JTextField(p.nome, 26), func = new JTextField(p.funcao, 20), sal = new JTextField(n2(p.salario), 10),
                enc = new JTextField(n2(p.encargosPct), 8), ben = new JTextField(n2(p.beneficios), 10), hrs = new JTextField(n2(p.horasMes), 8);
        JCheckBox ativo = new JCheckBox("Ativo (entra no cálculo)", p.ativo);
        if (TeclaEsc.confirmar(this, formulario(new String[]{"Nome", "Função (cervejeiro, auxiliar...)", "Salário mensal (R$)",
                        "Encargos (% INSS, FGTS, férias, 13º...)", "Benefícios mensais (VT, VR, plano...) R$", "Horas trabalhadas por mês", ""},
                new JComponent[]{nome, func, sal, enc, ben, hrs, ativo}), atual == null ? "Incluir pessoa" : "Alterar pessoa",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            p.nome = nome.getText();
            p.funcao = func.getText();
            p.salario = num(sal.getText());
            p.encargosPct = num(enc.getText());
            p.beneficios = num(ben.getText());
            p.horasMes = num(hrs.getText());
            p.ativo = ativo.isSelected();
            custos.salvarPessoa(p);
            carregarPessoas();
        } catch (Exception ex) {
            erro(ex);
        }
    }

    // =====================================================================
    // AUXILIARES DE TELA
    // =====================================================================
    private static DefaultTableModel modelo(String... colunas) {
        return new DefaultTableModel(colunas, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    private static JTable tabela(DefaultTableModel m) {
        JTable t = new JTable(m);
        t.setRowHeight(24);
        t.setAutoCreateRowSorter(true);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.getTableHeader().setFont(t.getTableHeader().getFont().deriveFont(Font.BOLD));
        return t;
    }

    private static JScrollPane rolagem(JComponent c, String titulo) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(new TitledBorder(titulo));
        return sp;
    }

    private static JPanel barra() {
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        b.setBackground(new Color(0xE8EDF3));
        return b;
    }

    private static JComponent comBarra(JPanel barra, JComponent centro) {
        JPanel p = new JPanel(new BorderLayout());
        p.add(barra, BorderLayout.NORTH);
        p.add(centro, BorderLayout.CENTER);
        return p;
    }

    private static JButton botao(String texto, Runnable acao) {
        JButton b = new JButton(texto);
        b.addActionListener(e -> acao.run());
        return b;
    }

    private static JPanel formulario(String[] rotulos, JComponent[] campos) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < rotulos.length; i++) {
            g.gridx = 0;
            g.gridy = i;
            g.fill = GridBagConstraints.NONE;
            p.add(new JLabel(rotulos[i]), g);
            g.gridx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            p.add(campos[i], g);
        }
        return new JPanel(new BorderLayout()) {{
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            add(p);
        }};
    }

    /** Aceita 905 | 905,5 | 1.149,25 | 905.5 */
    static double num(String s) throws Exception {
        String t = s == null ? "" : s.trim().replace("R$", "").replace("%", "").replace(" ", "");
        if (t.isEmpty()) return 0;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        else if (t.matches("\\d{1,3}(\\.\\d{3})+")) t = t.replace(".", "");
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            throw new Exception("Número inválido: " + s);
        }
    }

    private static String fmt(double v, String padrao) { return new DecimalFormat(padrao, DecimalFormatSymbols.getInstance(BR)).format(v); }

    static String n2(double v) { return fmt(v, "#,##0.00"); }

    static String n3(double v) { return fmt(v, "#,##0.###"); }

    static String n4(double v) { return fmt(v, "#,##0.00##"); }

    private static String pct(double v, double total) { return total > 0 ? n2(v * 100 / total) + "%" : ""; }

    private static String dh(Date d) { return d == null ? "" : DH.format(d); }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Manufatura", JOptionPane.WARNING_MESSAGE); }

    private void info(String m) { JOptionPane.showMessageDialog(this, m, "Manufatura", JOptionPane.INFORMATION_MESSAGE); }

    private void erro(Exception ex) {
        String m = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        JOptionPane.showMessageDialog(this, m, "Manufatura", JOptionPane.ERROR_MESSAGE);
    }
}
