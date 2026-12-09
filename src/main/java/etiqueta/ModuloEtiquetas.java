package etiqueta;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * ETQ - Impressao de Etiquetas (menu Estoque). Modulo independente, com subabas:
 *   1. Produtos ........... busca um ou varios produtos, monta a fila e edita a quantidade de cada um;
 *   2. Notas de entrada ... escolhe a nota de compra e imprime a quantidade que deu entrada (editavel);
 *   3. Texto livre ........ qualquer texto, na quantidade que quiser (codigo de barras opcional);
 *   4. Historico .......... cada impressao fica guardada (produtos e quantidades): reimprimir ou editar;
 *   5. Impressora ......... tipo de impressora, medida da etiqueta (largura x altura), margens e testes.
 */
public class ModuloEtiquetas extends JPanel {

    private static final int AVISO_QUANTIDADE = 200;
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");

    private final String usuario;
    private final EtiquetaRepository repo = new EtiquetaRepository();
    private ConfigEtiqueta cfg = ConfigEtiqueta.carregar();

    private final JTabbedPane abas = new JTabbedPane();
    private final JLabel lblDestino = new JLabel(" ");
    private final List<PreviaEtiqueta> previas = new ArrayList<>();

    // ---- 1. Produtos ----
    private final JTextField txtBusca = new JTextField(28);
    private final ModeloProdutos modeloBusca = new ModeloProdutos();
    private final JTable tabBusca = new JTable(modeloBusca);
    private final ModeloFila fila = new ModeloFila(false);
    private final JTable tabFila = new JTable(fila);
    private final JLabel lblFila = new JLabel(" ");
    private final JRadioButton rbUltima = new JRadioButton("última quantidade impressa (ou 1)", true);
    private final JRadioButton rbEstoque = new JRadioButton("estoque atual");
    private final JRadioButton rbUma = new JRadioButton("1 etiqueta");
    private final PreviaEtiqueta previaFila = novaPrevia();

    // ---- 2. Notas de entrada ----
    private final JSpinner spNotaDe = campoData(-30);
    private final JSpinner spNotaAte = campoData(0);
    private final JTextField txtNotaFiltro = new JTextField(18);
    private final ModeloNotas modeloNotas = new ModeloNotas();
    private final JTable tabNotas = new JTable(modeloNotas);
    private final ModeloFila itensNota = new ModeloFila(true);
    private final JTable tabItensNota = new JTable(itensNota);
    private final JLabel lblNota = new JLabel(" ");
    private final PreviaEtiqueta previaNota = novaPrevia();

    // ---- 3. Texto livre ----
    private final JTextArea txtLivre = new JTextArea(6, 30);
    private final JTextField txtBarrasLivre = new JTextField(18);
    private final JSpinner spQtdLivre = new JSpinner(new SpinnerNumberModel(1, 1, 99999, 1));
    private final PreviaEtiqueta previaLivre = novaPrevia();

    // ---- 4. Historico ----
    private final JSpinner spHistDe = campoData(-30);
    private final JSpinner spHistAte = campoData(0);
    private final JTextField txtHistFiltro = new JTextField(18);
    private final ModeloLotes modeloLotes = new ModeloLotes();
    private final JTable tabLotes = new JTable(modeloLotes);
    private final ModeloRegistros modeloRegistros = new ModeloRegistros();
    private final JTable tabRegistros = new JTable(modeloRegistros);

    // ---- 5. Impressora ----
    private final JPanel painelImpressora = new JPanel(new BorderLayout());

    public ModuloEtiquetas(String usuario) {
        super(new BorderLayout());
        this.usuario = usuario == null ? "" : usuario;
        setBorder(new EmptyBorder(6, 8, 6, 8));

        JLabel titulo = new JLabel("ETQ - Impressão de Etiquetas");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, titulo.getFont().getSize2D() + 4f));
        JPanel topo = new JPanel(new BorderLayout(10, 0));
        topo.setBorder(new EmptyBorder(0, 2, 6, 2));
        topo.add(titulo, BorderLayout.WEST);
        lblDestino.setHorizontalAlignment(SwingConstants.RIGHT);
        topo.add(lblDestino, BorderLayout.CENTER);
        add(topo, BorderLayout.NORTH);

        abas.addTab("1. Produtos", criarAbaProdutos());
        abas.addTab("2. Notas de entrada", criarAbaNotas());
        abas.addTab("3. Texto livre", criarAbaTextoLivre());
        abas.addTab("4. Histórico / última impressão", criarAbaHistorico());
        abas.addTab("5. Impressora", painelImpressora);
        abas.addTab("6. Equipamentos (chopeira, cilindro, barril)", new EtiquetaEquipamento.Painel(usuario)); // 1.10.0
        montarImpressora();
        add(abas, BorderLayout.CENTER);
        abas.addChangeListener(e -> {
            if (abas.getSelectedIndex() == 3) consultarHistorico();
            if (abas.getSelectedIndex() == 1 && modeloNotas.lista.isEmpty()) consultarNotas();
        });

        atualizarDestino();
        if (!Files.exists(ConfigEtiqueta.ARQUIVO)) {
            abas.setSelectedIndex(4);
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                    "Primeiro configure a impressora de etiquetas: tipo, medida da etiqueta (largura x altura)\n"
                            + "e faça o Teste de medida. Depois é só salvar.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE));
        } else {
            SwingUtilities.invokeLater(() -> txtBusca.requestFocusInWindow());
        }
    }

    // =====================================================================
    // 1. PRODUTOS
    // =====================================================================
    private JComponent criarAbaProdutos() {
        JButton btnBuscar = new JButton("Buscar");
        btnBuscar.addActionListener(e -> buscarProdutos());
        txtBusca.addActionListener(e -> buscarProdutos());
        txtBusca.setToolTipText("Código, controle, código de barras (EAN) ou parte da descrição");
        JButton btnAdd = new JButton("Adicionar selecionados  ▼");
        btnAdd.setFont(btnAdd.getFont().deriveFont(Font.BOLD));
        btnAdd.addActionListener(e -> adicionarSelecionados());
        ButtonGroup bg = new ButtonGroup();
        bg.add(rbUltima); bg.add(rbEstoque); bg.add(rbUma);

        JPanel busca = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        busca.add(new JLabel("Produto:"));
        busca.add(txtBusca);
        busca.add(btnBuscar);
        busca.add(Box.createHorizontalStrut(12));
        busca.add(new JLabel("Ao adicionar, quantidade ="));
        busca.add(rbUltima); busca.add(rbEstoque); busca.add(rbUma);

        tabBusca.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tabBusca.setAutoCreateRowSorter(true);
        tabBusca.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) adicionarSelecionados(); }
        });
        tabBusca.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "adicionar");
        tabBusca.getActionMap().put("adicionar", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { adicionarSelecionados(); }
        });
        larguras(tabBusca, 90, 60, 380, 40, 80, 220);
        JPanel cima = new JPanel(new BorderLayout(0, 4));
        cima.add(busca, BorderLayout.NORTH);
        cima.add(new JScrollPane(tabBusca), BorderLayout.CENTER);
        JPanel addP = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        addP.add(btnAdd);
        addP.add(new JLabel("(ou dois cliques / Enter no produto; selecione vários com Ctrl ou Shift)"));
        cima.add(addP, BorderLayout.SOUTH);

        configurarFila(tabFila, fila, previaFila);
        JButton btnRemover = new JButton("Remover da fila");
        btnRemover.addActionListener(e -> fila.remover(linhasModelo(tabFila)));
        JButton btnLimpar = new JButton("Limpar fila");
        btnLimpar.addActionListener(e -> fila.definir(new ArrayList<>()));
        JButton btnQtd = new JButton("Quantidade dos selecionados...");
        btnQtd.addActionListener(e -> definirQuantidade(tabFila, fila));
        JButton btnUltima = new JButton("Carregar a última impressão");
        btnUltima.setToolTipText("Traz os produtos e as quantidades da última impressão para a fila (para repetir ou editar)");
        btnUltima.addActionListener(e -> carregarUltimaImpressao());
        JButton btnReimpUltima = new JButton("Reimprimir a última");
        btnReimpUltima.setToolTipText("Imprime de novo a última impressão, com as mesmas quantidades");
        btnReimpUltima.addActionListener(e -> reimprimirUltima());
        JButton btnImprimir = botaoImprimir();
        btnImprimir.addActionListener(e -> imprimirFila(fila, "Produtos"));

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        for (JComponent c : new JComponent[]{btnRemover, btnLimpar, btnQtd, btnUltima, btnReimpUltima}) botoes.add(c);
        JPanel sulFila = new JPanel(new BorderLayout());
        sulFila.add(botoes, BorderLayout.WEST);
        JPanel dirFila = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        dirFila.add(lblFila);
        dirFila.add(btnImprimir);
        sulFila.add(dirFila, BorderLayout.EAST);
        fila.addTableModelListener(e -> lblFila.setText(fila.resumo()));
        fila.definir(new ArrayList<>());

        JPanel baixo = new JPanel(new BorderLayout(6, 4));
        baixo.setBorder(BorderFactory.createTitledBorder("Fila de impressão (edite a coluna Etiquetas)"));
        baixo.add(new JScrollPane(tabFila), BorderLayout.CENTER);
        baixo.add(caixaPrevia(previaFila), BorderLayout.EAST);
        baixo.add(sulFila, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cima, baixo);
        split.setResizeWeight(0.45);
        split.setBorder(null);
        return split;
    }

    private void buscarProdutos() {
        String t = txtBusca.getText().trim();
        emSegundoPlano(() -> repo.buscarProdutos(t), lista -> {
            modeloBusca.definir(lista);
            if (lista.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Nenhum produto encontrado.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            } else {
                tabBusca.setRowSelectionInterval(0, 0);
                if (lista.size() == 1 && t.matches("\\d+")) adicionarSelecionados();   // leitor de codigo de barras
                else tabBusca.requestFocusInWindow();
            }
        });
    }

    private void adicionarSelecionados() {
        int[] sel = tabBusca.getSelectedRows();
        if (sel.length == 0) return;
        List<EtiquetaRepository.Produto> ps = new ArrayList<>();
        for (int v : sel) ps.add(modeloBusca.lista.get(tabBusca.convertRowIndexToModel(v)));
        final boolean ultima = rbUltima.isSelected(), estoque = rbEstoque.isSelected();
        List<Integer> ctrls = new ArrayList<>();
        for (EtiquetaRepository.Produto p : ps) ctrls.add(p.controle);
        emSegundoPlano(() -> ultima ? repo.ultimaQuantidade(ctrls) : new HashMap<Integer, Integer>(), mapa -> {
            for (EtiquetaRepository.Produto p : ps) {
                ItemFila it = ItemFila.de(p);
                if (ultima) it.etiquetas = Math.max(1, mapa.getOrDefault(p.controle, 1));
                else if (estoque) it.etiquetas = quantidadeInteira(p.estoque);
                fila.adicionar(it);
            }
            int ult = fila.getRowCount() - 1;
            if (ult >= 0) tabFila.getSelectionModel().setSelectionInterval(ult, ult);
            txtBusca.selectAll();
            txtBusca.requestFocusInWindow();
        });
    }

    private void carregarUltimaImpressao() {
        emSegundoPlano(() -> repo.itensDoLote(null), regs -> {
            if (regs.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Ainda não há impressão guardada.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            levarParaFila(regs);
        });
    }

    private void reimprimirUltima() {
        emSegundoPlano(() -> repo.itensDoLote(null), regs -> {
            if (regs.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Ainda não há impressão guardada.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int etq = 0;
            for (EtiquetaRepository.Registro r : regs) etq += r.quantidade;
            EtiquetaRepository.Registro p = regs.get(0);
            if (JOptionPane.showConfirmDialog(this, "Reimprimir a última impressão (" + (p.data == null ? "" : DATA_HORA.format(p.data))
                    + " - " + p.origem + ")?\n" + regs.size() + " item(ns), " + etq + " etiqueta(s).", "Reimprimir",
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            List<ImpressoraEtiqueta.Dados> l = new ArrayList<>();
            for (EtiquetaRepository.Registro r : regs) {
                if (r.textoLivre()) l.add(ImpressoraEtiqueta.Dados.textoLivre(r.texto, r.barras, r.quantidade));
                else l.add(new ImpressoraEtiqueta.Dados(r.descricao, r.codigo, r.controle, r.localizacao, r.quantidade));
            }
            imprimir(l, "Reimpressão");
        });
    }

    /** Coloca registros do historico na fila de produtos (textos livres vao para a aba Texto livre). */
    private void levarParaFila(List<EtiquetaRepository.Registro> regs) {
        List<ItemFila> novos = new ArrayList<>();
        EtiquetaRepository.Registro texto = null;
        for (EtiquetaRepository.Registro r : regs) {
            if (r.textoLivre()) { if (texto == null) texto = r; continue; }
            ItemFila it = new ItemFila();
            it.controle = r.controle;
            it.codigo = r.codigo;
            it.descricao = r.descricao;
            it.localizacao = r.localizacao;
            it.etiquetas = Math.max(1, r.quantidade);
            it.referencia = "impresso " + (r.data == null ? "" : DATA_HORA.format(r.data));
            novos.add(it);
        }
        if (!novos.isEmpty()) {
            fila.definir(novos);
            abas.setSelectedIndex(0);
        }
        if (texto != null) {
            txtLivre.setText(texto.texto);
            txtBarrasLivre.setText(texto.barras == null ? "" : texto.barras);
            spQtdLivre.setValue(Math.max(1, texto.quantidade));
            if (novos.isEmpty()) abas.setSelectedIndex(2);
        }
    }

    // =====================================================================
    // 2. NOTAS DE ENTRADA
    // =====================================================================
    private JComponent criarAbaNotas() {
        JButton btnBuscar = new JButton("Buscar notas");
        btnBuscar.addActionListener(e -> consultarNotas());
        txtNotaFiltro.addActionListener(e -> consultarNotas());
        txtNotaFiltro.setToolTipText("Fornecedor, CNPJ, número ou chave da nota");
        JPanel filtro = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtro.add(new JLabel("Entrada de")); filtro.add(spNotaDe);
        filtro.add(new JLabel("até")); filtro.add(spNotaAte);
        filtro.add(new JLabel("  Fornecedor / nº / chave:")); filtro.add(txtNotaFiltro);
        filtro.add(btnBuscar);

        tabNotas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabNotas.setAutoCreateRowSorter(true);
        tabNotas.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) carregarItensNota(); });
        larguras(tabNotas, 120, 70, 380, 60, 100);
        JPanel cima = new JPanel(new BorderLayout(0, 4));
        cima.add(filtro, BorderLayout.NORTH);
        cima.add(new JScrollPane(tabNotas), BorderLayout.CENTER);

        configurarFila(tabItensNota, itensNota, previaNota);
        JButton btnEntrada = new JButton("Quantidade que entrou");
        btnEntrada.setToolTipText("1 etiqueta por unidade que deu entrada (quantidade fracionada, como KG ou M = 1)");
        btnEntrada.addActionListener(e -> itensNota.todosPelaEntrada());
        JButton btnUma = new JButton("1 de cada item");
        btnUma.addActionListener(e -> itensNota.todos(1));
        JButton btnQtd = new JButton("Quantidade dos selecionados...");
        btnQtd.addActionListener(e -> definirQuantidade(tabItensNota, itensNota));
        JButton btnFila = new JButton("Enviar para a fila de Produtos");
        btnFila.setToolTipText("Junta os itens marcados na fila da aba Produtos (para imprimir com outros produtos)");
        btnFila.addActionListener(e -> {
            for (ItemFila it : itensNota.marcados()) fila.adicionar(it.copia());
            abas.setSelectedIndex(0);
        });
        JButton btnImprimir = botaoImprimir();
        btnImprimir.addActionListener(e -> imprimirFila(itensNota, lblNota.getText().trim()));

        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        for (JComponent c : new JComponent[]{btnEntrada, btnUma, btnQtd, btnFila}) bts.add(c);
        JPanel sul = new JPanel(new BorderLayout());
        sul.add(bts, BorderLayout.WEST);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JLabel tot = new JLabel(" ");
        itensNota.addTableModelListener(e -> tot.setText(itensNota.resumo()));
        dir.add(tot);
        dir.add(btnImprimir);
        sul.add(dir, BorderLayout.EAST);

        JPanel baixo = new JPanel(new BorderLayout(6, 4));
        lblNota.setFont(lblNota.getFont().deriveFont(Font.BOLD));
        JPanel tituloItens = new JPanel(new BorderLayout());
        tituloItens.add(lblNota, BorderLayout.WEST);
        tituloItens.add(new JLabel("Edite a coluna Etiquetas; desmarque Imprimir para pular o item"), BorderLayout.EAST);
        baixo.setBorder(BorderFactory.createTitledBorder("Itens da nota"));
        baixo.add(tituloItens, BorderLayout.NORTH);
        baixo.add(new JScrollPane(tabItensNota), BorderLayout.CENTER);
        baixo.add(caixaPrevia(previaNota), BorderLayout.EAST);
        baixo.add(sul, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cima, baixo);
        split.setResizeWeight(0.4);
        split.setBorder(null);
        return split;
    }

    private void consultarNotas() {
        Date de = (Date) spNotaDe.getValue(), ate = (Date) spNotaAte.getValue();
        String f = txtNotaFiltro.getText().trim();
        emSegundoPlano(() -> new entrada.ConsultaEntradaRepository().listarNotas(de, ate, f), l -> {
            modeloNotas.definir(l);
            itensNota.definir(new ArrayList<>());
            lblNota.setText(l.isEmpty() ? "Nenhuma nota de entrada no período." : "Selecione a nota acima.");
            if (!l.isEmpty()) tabNotas.setRowSelectionInterval(0, 0);
        });
    }

    private void carregarItensNota() {
        int v = tabNotas.getSelectedRow();
        if (v < 0) return;
        entrada.ConsultaEntradaRepository.NotaLancada n = modeloNotas.lista.get(tabNotas.convertRowIndexToModel(v));
        lblNota.setText("Nota " + n.numero + " - " + n.fornecedor);
        emSegundoPlano(() -> new entrada.ConsultaEntradaRepository().itensDaNota(n.id), itens -> {
            List<ItemFila> l = new ArrayList<>();
            for (entrada.ConsultaEntradaRepository.ItemLancado it : itens) {
                if (!it.temProduto()) continue;
                ItemFila f = new ItemFila();
                f.controle = it.controle;
                f.codigo = it.codigoProduto;
                f.descricao = it.descricaoProduto;
                f.localizacao = it.localizacao;
                f.unidade = it.unidade;
                f.referenciaQtd = it.qtdEstoque;
                f.etiquetas = quantidadeInteira(it.qtdEstoque);
                f.referencia = "entrou " + formatarQtd(it.qtdEstoque) + (it.unidade.isEmpty() ? "" : " " + it.unidade);
                l.add(f);
            }
            itensNota.definir(l);
            if (l.isEmpty()) lblNota.setText(lblNota.getText() + "  (nenhum item vinculado a produto)");
            else tabItensNota.setRowSelectionInterval(0, 0);
        });
    }

    // =====================================================================
    // 3. TEXTO LIVRE
    // =====================================================================
    private JComponent criarAbaTextoLivre() {
        txtLivre.setLineWrap(false);
        txtLivre.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
        txtLivre.setText("PROMOÇÃO\nR$ 9,90");
        txtBarrasLivre.setToolTipText("Opcional: conteúdo do código de barras (CODE 128) embaixo do texto");
        ((JSpinner.DefaultEditor) spQtdLivre.getEditor()).getTextField().setColumns(6);
        Runnable prev = () -> previaLivre.mostrar(cfg, dadosTextoLivre(1));
        txtLivre.getDocument().addDocumentListener(new Doc(prev));
        txtBarrasLivre.getDocument().addDocumentListener(new Doc(prev));

        JButton btnImprimir = botaoImprimir();
        btnImprimir.addActionListener(e -> imprimirTextoLivre());
        JButton btnLimpar = new JButton("Limpar");
        btnLimpar.addActionListener(e -> { txtLivre.setText(""); txtBarrasLivre.setText(""); spQtdLivre.setValue(1); });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.NORTHWEST;
        g.gridx = 0; g.gridy = 0;
        form.add(new JLabel("Texto (até 8 linhas; Enter = nova linha):"), g);
        g.gridy = 1; g.fill = GridBagConstraints.BOTH; g.weightx = 1; g.weighty = 1;
        form.add(new JScrollPane(txtLivre), g);
        g.gridy = 2; g.fill = GridBagConstraints.NONE; g.weighty = 0;
        JPanel barras = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        barras.add(new JLabel("Código de barras (opcional):"));
        barras.add(txtBarrasLivre);
        form.add(barras, g);
        g.gridy = 3;
        JPanel qtd = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JLabel lq = new JLabel("Quantidade de etiquetas:");
        lq.setFont(lq.getFont().deriveFont(Font.BOLD));
        qtd.add(lq);
        qtd.add(spQtdLivre);
        qtd.add(Box.createHorizontalStrut(16));
        qtd.add(btnLimpar);
        qtd.add(btnImprimir);
        form.add(qtd, g);

        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        p.add(form, BorderLayout.CENTER);
        p.add(caixaPrevia(previaLivre), BorderLayout.EAST);
        prev.run();
        return p;
    }

    private ImpressoraEtiqueta.Dados dadosTextoLivre(int copias) {
        return ImpressoraEtiqueta.Dados.textoLivre(txtLivre.getText(), txtBarrasLivre.getText(), copias);
    }

    private void imprimirTextoLivre() {
        if (txtLivre.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Digite o texto da etiqueta.", "Etiquetas", JOptionPane.WARNING_MESSAGE);
            txtLivre.requestFocusInWindow();
            return;
        }
        try { spQtdLivre.commitEdit(); } catch (Exception ignorado) { }
        int q = (Integer) spQtdLivre.getValue();
        imprimir(Collections.singletonList(dadosTextoLivre(q)), "Texto livre");
    }

    // =====================================================================
    // 4. HISTORICO
    // =====================================================================
    private JComponent criarAbaHistorico() {
        JButton btnBuscar = new JButton("Buscar");
        btnBuscar.addActionListener(e -> consultarHistorico());
        txtHistFiltro.addActionListener(e -> consultarHistorico());
        txtHistFiltro.setToolTipText("Produto, código, texto, origem ou usuário");
        JPanel filtro = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtro.add(new JLabel("De")); filtro.add(spHistDe);
        filtro.add(new JLabel("até")); filtro.add(spHistAte);
        filtro.add(new JLabel("  Filtro:")); filtro.add(txtHistFiltro);
        filtro.add(btnBuscar);

        tabLotes.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabLotes.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) carregarLote(); });
        tabLotes.setToolTipText("Dois cliques: reimprimir esta impressão");
        tabLotes.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || tabLotes.getSelectedRow() < 0) return;
                EtiquetaRepository.Lote x = modeloLotes.lista.get(tabLotes.getSelectedRow());
                emSegundoPlano(() -> repo.itensDoLote(x.lote), regs -> {
                    modeloRegistros.definir(regs);
                    if (JOptionPane.showConfirmDialog(ModuloEtiquetas.this, "Reimprimir a impressão de "
                            + (x.data == null ? "" : DATA_HORA.format(x.data)) + " (" + x.origem + ")?\n"
                            + x.itens + " item(ns), " + x.etiquetas + " etiqueta(s).", "Reimprimir",
                            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) reimprimir(false);
                });
            }
        });
        larguras(tabLotes, 130, 120, 320, 60, 80);
        JPanel cima = new JPanel(new BorderLayout(0, 4));
        cima.add(filtro, BorderLayout.NORTH);
        cima.add(new JScrollPane(tabLotes), BorderLayout.CENTER);

        tabRegistros.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        larguras(tabRegistros, 90, 60, 420, 220, 80);
        JButton btnReimprimir = new JButton("Reimprimir a impressão inteira");
        btnReimprimir.addActionListener(e -> reimprimir(false));
        JButton btnReimpSel = new JButton("Reimprimir só os selecionados");
        btnReimpSel.addActionListener(e -> reimprimir(true));
        JButton btnEditar = new JButton("Levar para a fila (editar quantidades)");
        btnEditar.setFont(btnEditar.getFont().deriveFont(Font.BOLD));
        btnEditar.addActionListener(e -> {
            if (modeloRegistros.lista.isEmpty()) return;
            levarParaFila(selecionadosOuTodos());
        });
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        for (JComponent c : new JComponent[]{btnEditar, btnReimprimir, btnReimpSel}) bts.add(c);

        JPanel baixo = new JPanel(new BorderLayout(0, 4));
        baixo.setBorder(BorderFactory.createTitledBorder("O que foi impresso (produtos / textos e quantidades)"));
        baixo.add(new JScrollPane(tabRegistros), BorderLayout.CENTER);
        baixo.add(bts, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cima, baixo);
        split.setResizeWeight(0.45);
        split.setBorder(null);
        return split;
    }

    private void consultarHistorico() {
        Date de = (Date) spHistDe.getValue(), ate = (Date) spHistAte.getValue();
        String f = txtHistFiltro.getText().trim();
        emSegundoPlano(() -> repo.lotes(de, ate, f, 500), l -> {
            modeloLotes.definir(l);
            modeloRegistros.definir(new ArrayList<>());
            if (!l.isEmpty()) tabLotes.setRowSelectionInterval(0, 0);
        });
    }

    private void carregarLote() {
        int v = tabLotes.getSelectedRow();
        if (v < 0) return;
        String lote = modeloLotes.lista.get(v).lote;
        emSegundoPlano(() -> repo.itensDoLote(lote), modeloRegistros::definir);
    }

    private List<EtiquetaRepository.Registro> selecionadosOuTodos() {
        int[] sel = tabRegistros.getSelectedRows();
        if (sel.length == 0) return new ArrayList<>(modeloRegistros.lista);
        List<EtiquetaRepository.Registro> l = new ArrayList<>();
        for (int v : sel) l.add(modeloRegistros.lista.get(v));
        return l;
    }

    private void reimprimir(boolean soSelecionados) {
        if (modeloRegistros.lista.isEmpty()) return;
        if (soSelecionados && tabRegistros.getSelectedRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Selecione as linhas para reimprimir.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<ImpressoraEtiqueta.Dados> l = new ArrayList<>();
        for (EtiquetaRepository.Registro r : soSelecionados ? selecionadosOuTodos() : modeloRegistros.lista) {
            if (r.textoLivre()) l.add(ImpressoraEtiqueta.Dados.textoLivre(r.texto, r.barras, r.quantidade));
            else l.add(new ImpressoraEtiqueta.Dados(r.descricao, r.codigo, r.controle, r.localizacao, r.quantidade));
        }
        imprimir(l, "Reimpressão");
    }

    // =====================================================================
    // 5. IMPRESSORA
    // =====================================================================
    private void montarImpressora() {
        painelImpressora.removeAll();
        PainelConfigEtiqueta p = new PainelConfigEtiqueta(ConfigEtiqueta.carregar(), null, () -> {
            cfg = ConfigEtiqueta.carregar();
            atualizarDestino();
            JOptionPane.showMessageDialog(this, "Configuração salva.\n" + cfg.descricaoDestino(), "Etiquetas",
                    JOptionPane.INFORMATION_MESSAGE);
        });
        painelImpressora.add(p, BorderLayout.CENTER);
        painelImpressora.revalidate();
    }

    private void atualizarDestino() {
        boolean ok = Files.exists(ConfigEtiqueta.ARQUIVO);
        lblDestino.setText(ok ? "<html>Imprimindo em: <b>" + html(cfg.descricaoDestino()) + "</b>"
                + (cfg.reduzida() ? "<br><font color='#B35C00'>" + cfg.colunas() + " por linha: cada etiqueta reduzida para "
                + DesenhoEtiqueta.medida(cfg) + " mm</font>" : "") + "</html>"
                : "<html><font color='#C0392B'><b>Impressora de etiquetas ainda não configurada (aba 5)</b></font></html>");
        for (PreviaEtiqueta p : previas) p.repaint();
        previaFila.mostrar(cfg, primeiro(tabFila, fila));
        previaNota.mostrar(cfg, primeiro(tabItensNota, itensNota));
        previaLivre.mostrar(cfg, dadosTextoLivre(1));
    }

    // =====================================================================
    // IMPRESSAO
    // =====================================================================
    private void imprimirFila(ModeloFila m, String origem) {
        if (m.getRowCount() > 0 && tabFila.isEditing()) tabFila.getCellEditor().stopCellEditing();
        if (tabItensNota.isEditing()) tabItensNota.getCellEditor().stopCellEditing();
        List<ImpressoraEtiqueta.Dados> l = new ArrayList<>();
        for (ItemFila it : m.marcados()) {
            if (it.etiquetas > 0) l.add(new ImpressoraEtiqueta.Dados(it.descricao, it.codigo, it.controle, it.localizacao, it.etiquetas));
        }
        if (l.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nenhum item marcado com quantidade maior que zero.", "Etiquetas",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        imprimir(l, origem.isEmpty() ? "Produtos" : origem);
    }

    private void imprimir(List<ImpressoraEtiqueta.Dados> lista, String origem) {
        if (!Files.exists(ConfigEtiqueta.ARQUIVO)) {
            JOptionPane.showMessageDialog(this, "Configure a impressora de etiquetas primeiro (aba 5. Impressora).", "Etiquetas",
                    JOptionPane.WARNING_MESSAGE);
            abas.setSelectedIndex(4);
            return;
        }
        int total = 0;
        for (ImpressoraEtiqueta.Dados d : lista) total += Math.max(0, d.copias);
        if (total <= 0) return;
        if (total > AVISO_QUANTIDADE && JOptionPane.showConfirmDialog(this, "Serão impressas " + total + " etiquetas. Continuar?",
                "Etiquetas", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        final ConfigEtiqueta c = cfg.copia();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Integer, Void>() {
            String erroHistorico;
            @Override protected Integer doInBackground() throws Exception {
                int n = ImpressoraEtiqueta.imprimir(c, lista);
                erroHistorico = repo.gravarLote(usuario, origem, lista);
                return n;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int n = get();
                    String msg = n + " etiqueta(s) enviada(s) para a impressora.";
                    if (erroHistorico != null) msg += "\n\n(Não foi possível guardar no histórico: " + erroHistorico + ")";
                    JOptionPane.showMessageDialog(ModuloEtiquetas.this, msg, "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(ModuloEtiquetas.this, "Não foi possível imprimir:\n" + t.getMessage()
                            + "\n\nConfira a impressora na aba 5.", "Etiquetas", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // =====================================================================
    // AUXILIARES DE TELA
    // =====================================================================
    private PreviaEtiqueta novaPrevia() {
        PreviaEtiqueta p = new PreviaEtiqueta(cfg);
        p.setPreferredSize(new Dimension(300, 200));
        previas.add(p);
        return p;
    }

    private static JComponent caixaPrevia(PreviaEtiqueta p) {
        JPanel c = new JPanel(new BorderLayout());
        c.setBorder(BorderFactory.createTitledBorder("Prévia"));
        c.add(p, BorderLayout.CENTER);
        return c;
    }

    private static JButton botaoImprimir() {
        JButton b = new JButton("IMPRIMIR");
        b.setFont(b.getFont().deriveFont(Font.BOLD, b.getFont().getSize2D() + 2f));
        b.setBackground(new Color(0x1F, 0x6F, 0xC5));
        b.setForeground(Color.WHITE);
        return b;
    }

    private void configurarFila(JTable t, ModeloFila m, PreviaEtiqueta previa) {
        t.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        t.setRowHeight(Math.max(t.getRowHeight(), 24));
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        larguras(t, 60, 90, 60, 360, 200, 120, 80);
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        t.getColumnModel().getColumn(ModeloFila.COL_ETQ).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(tb, v, s, f, r, c);
                setHorizontalAlignment(SwingConstants.CENTER);
                setFont(getFont().deriveFont(Font.BOLD));
                if (!s) setBackground(new Color(0xFF, 0xF8, 0xD6));
                return this;
            }
        });
        t.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) previa.mostrar(cfg, primeiro(t, m));
        });
        m.addTableModelListener(e -> previa.mostrar(cfg, primeiro(t, m)));
    }

    private ImpressoraEtiqueta.Dados primeiro(JTable t, ModeloFila m) {
        if (m.getRowCount() == 0) return null;
        int v = t.getSelectedRow();
        ItemFila it = m.lista.get(v < 0 ? 0 : Math.min(v, m.getRowCount() - 1));
        return new ImpressoraEtiqueta.Dados(it.descricao, it.codigo, it.controle, it.localizacao, 1);
    }

    private void definirQuantidade(JTable t, ModeloFila m) {
        if (m.getRowCount() == 0) return;
        int[] sel = linhasModelo(t);
        String r = JOptionPane.showInputDialog(this, "Quantidade de etiquetas para "
                + (sel.length == 0 ? "TODOS os itens" : sel.length + " item(ns) selecionado(s)") + ":", "1");
        if (r == null) return;
        try {
            int q = Integer.parseInt(r.trim());
            if (q < 0 || q > 99999) throw new NumberFormatException();
            if (sel.length == 0) m.todos(q);
            else for (int i : sel) m.lista.get(i).etiquetas = q;
            m.fireTableDataChanged();
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Digite um número de 0 a 99999.", "Etiquetas", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static int[] linhasModelo(JTable t) {
        int[] v = t.getSelectedRows();
        int[] m = new int[v.length];
        for (int i = 0; i < v.length; i++) m[i] = t.convertRowIndexToModel(v[i]);
        return m;
    }

    private static void larguras(JTable t, int... w) {
        TableColumnModel cm = t.getColumnModel();
        for (int i = 0; i < w.length && i < cm.getColumnCount(); i++) cm.getColumn(i).setPreferredWidth(w[i]);
    }

    private static JSpinner campoData(int diasAPartirDeHoje) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, diasAPartirDeHoje);
        JSpinner s = new JSpinner(new SpinnerDateModel(c.getTime(), null, null, Calendar.DAY_OF_MONTH));
        s.setEditor(new JSpinner.DateEditor(s, "dd/MM/yyyy"));
        return s;
    }

    /** Etiquetas pela quantidade: inteiro = a quantidade (ate 9999); fracionado (KG, M...) ou zero = 1. */
    static int quantidadeInteira(BigDecimal q) {
        if (q == null || q.signum() <= 0) return 1;
        BigDecimal s = q.stripTrailingZeros();
        if (s.scale() > 0) return 1;
        return Math.max(1, Math.min(s.intValue(), 9999));
    }

    static String formatarQtd(BigDecimal q) {
        if (q == null) return "0";
        BigDecimal s = q.stripTrailingZeros();
        return (s.scale() < 0 ? s.setScale(0) : s).toPlainString().replace('.', ',');
    }

    private static String html(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private interface Tarefa<T> { T executar() throws Exception; }

    private interface Retorno<T> { void ok(T valor); }

    private <T> void emSegundoPlano(Tarefa<T> tarefa, Retorno<T> retorno) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return tarefa.executar(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    retorno.ok(get());
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(ModuloEtiquetas.this, "Erro: " + t.getMessage(), "Etiquetas",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static class Doc implements javax.swing.event.DocumentListener {
        private final Runnable r;
        Doc(Runnable r) { this.r = r; }
        @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
        @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
        @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
    }

    // =====================================================================
    // MODELOS DAS GRADES
    // =====================================================================

    /** Um item da fila de impressao. */
    static class ItemFila {
        boolean imprimir = true;
        long codigo;
        int controle;
        String descricao = "";
        String localizacao = "";
        String unidade = "";
        String referencia = "";
        BigDecimal referenciaQtd;
        int etiquetas = 1;

        static ItemFila de(EtiquetaRepository.Produto p) {
            ItemFila it = new ItemFila();
            it.codigo = p.codigo;
            it.controle = p.controle;
            it.descricao = p.descricao;
            it.localizacao = p.localizacao;
            it.unidade = p.unidade;
            it.referencia = "estoque " + formatarQtd(p.estoque) + (p.unidade.isEmpty() ? "" : " " + p.unidade);
            it.referenciaQtd = p.estoque;
            return it;
        }

        ItemFila copia() {
            ItemFila n = new ItemFila();
            n.imprimir = imprimir; n.codigo = codigo; n.controle = controle; n.descricao = descricao;
            n.localizacao = localizacao; n.unidade = unidade; n.referencia = referencia;
            n.referenciaQtd = referenciaQtd; n.etiquetas = etiquetas;
            return n;
        }
    }

    static class ModeloFila extends AbstractTableModel {
        static final int COL_ETQ = 6;
        private final String[] cols;
        final List<ItemFila> lista = new ArrayList<>();

        ModeloFila(boolean nota) {
            cols = new String[]{"Imprimir", "Código", "Ctrl", "Descrição", "Localização", nota ? "Qtd entrada" : "Referência", "Etiquetas"};
        }

        void definir(List<ItemFila> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }

        /** Adiciona; se o produto ja esta na fila, soma as etiquetas. */
        void adicionar(ItemFila it) {
            for (ItemFila x : lista) {
                if (x.controle == it.controle && x.controle != 0) {
                    x.etiquetas += it.etiquetas;
                    x.imprimir = true;
                    fireTableDataChanged();
                    return;
                }
            }
            lista.add(it);
            fireTableDataChanged();
        }

        void remover(int[] linhas) {
            Arrays.sort(linhas);
            for (int i = linhas.length - 1; i >= 0; i--) lista.remove(linhas[i]);
            fireTableDataChanged();
        }

        void todos(int q) { for (ItemFila x : lista) x.etiquetas = q; fireTableDataChanged(); }

        void todosPelaEntrada() {
            for (ItemFila x : lista) x.etiquetas = quantidadeInteira(x.referenciaQtd);
            fireTableDataChanged();
        }

        List<ItemFila> marcados() {
            List<ItemFila> l = new ArrayList<>();
            for (ItemFila x : lista) if (x.imprimir) l.add(x);
            return l;
        }

        String resumo() {
            int itens = 0, etq = 0;
            for (ItemFila x : lista) if (x.imprimir && x.etiquetas > 0) { itens++; etq += x.etiquetas; }
            return "<html><b>" + itens + "</b> produto(s), <b>" + etq + "</b> etiqueta(s)</html>";
        }

        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == COL_ETQ ? Integer.class : Object.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == COL_ETQ; }

        @Override public Object getValueAt(int r, int c) {
            ItemFila x = lista.get(r);
            switch (c) {
                case 0: return x.imprimir;
                case 1: return x.codigo;
                case 2: return x.controle;
                case 3: return x.descricao;
                case 4: return x.localizacao;
                case 5: return x.referencia;
                default: return x.etiquetas;
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            ItemFila x = lista.get(r);
            if (c == 0) x.imprimir = Boolean.TRUE.equals(v);
            if (c == COL_ETQ && v instanceof Integer) x.etiquetas = Math.max(0, Math.min(99999, (Integer) v));
            fireTableRowsUpdated(r, r);
        }
    }

    static class ModeloProdutos extends AbstractTableModel {
        private static final String[] COLS = {"Código", "Ctrl", "Descrição", "Un", "Estoque", "Localização"};
        final List<EtiquetaRepository.Produto> lista = new ArrayList<>();
        void definir(List<EtiquetaRepository.Produto> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }
        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Long.class : c == 1 ? Integer.class : String.class; }
        @Override public Object getValueAt(int r, int c) {
            EtiquetaRepository.Produto p = lista.get(r);
            switch (c) {
                case 0: return p.codigo;
                case 1: return p.controle;
                case 2: return p.descricao;
                case 3: return p.unidade;
                case 4: return formatarQtd(p.estoque);
                default: return p.localizacao;
            }
        }
    }

    static class ModeloNotas extends AbstractTableModel {
        private static final String[] COLS = {"Entrada", "Nota", "Fornecedor", "Itens", "Valor"};
        final List<entrada.ConsultaEntradaRepository.NotaLancada> lista = new ArrayList<>();
        void definir(List<entrada.ConsultaEntradaRepository.NotaLancada> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }
        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public Object getValueAt(int r, int c) {
            entrada.ConsultaEntradaRepository.NotaLancada n = lista.get(r);
            switch (c) {
                case 0: return n.dataEntrada == null ? "" : DATA_HORA.format(n.dataEntrada);
                case 1: return n.numero;
                case 2: return n.fornecedor;
                case 3: return n.qtdItens;
                default: return String.format("%,.2f", n.valorTotal);
            }
        }
    }

    static class ModeloLotes extends AbstractTableModel {
        private static final String[] COLS = {"Data", "Usuário", "Origem", "Itens", "Etiquetas"};
        final List<EtiquetaRepository.Lote> lista = new ArrayList<>();
        void definir(List<EtiquetaRepository.Lote> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }
        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public Object getValueAt(int r, int c) {
            EtiquetaRepository.Lote x = lista.get(r);
            switch (c) {
                case 0: return x.data == null ? "" : DATA_HORA.format(x.data);
                case 1: return x.usuario;
                case 2: return x.origem;
                case 3: return x.itens;
                default: return x.etiquetas;
            }
        }
    }

    static class ModeloRegistros extends AbstractTableModel {
        private static final String[] COLS = {"Código", "Ctrl", "Produto / texto", "Localização", "Etiquetas"};
        final List<EtiquetaRepository.Registro> lista = new ArrayList<>();
        void definir(List<EtiquetaRepository.Registro> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }
        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public Object getValueAt(int r, int c) {
            EtiquetaRepository.Registro x = lista.get(r);
            switch (c) {
                case 0: return x.textoLivre() ? "" : String.valueOf(x.codigo);
                case 1: return x.textoLivre() ? "" : String.valueOf(x.controle);
                case 2: return x.textoLivre() ? "TEXTO: " + x.texto.replace("\n", " / ") : x.descricao;
                case 3: return x.localizacao;
                default: return x.quantidade;
            }
        }
    }
}
