package entrada;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EventObject;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.prefs.Preferences;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import servico.CertificadoA1Service;
import servico.DistribuicaoDFeService;
import servico.ManifestacaoDestinatarioService;

/**
 * Modulo independente de importacao de NF-e de entrada (XML, PDF do DANFE ou download da SEFAZ pela chave).
 *
 * Rodar sozinho:   java entrada.ModuloEntradaNF
 * Abrir do menu:   ModuloEntradaNF.abrir();
 */
public class ModuloEntradaNF extends JFrame {

    private final EntradaRepository repo = new EntradaRepository();
    private ComparadorProdutos comparador;
    private NotaEntrada nota;
    private File ultimaPasta;
    /** XML enviado pelo módulo Notas da SEFAZ antes de os produtos terminarem de carregar. */
    private File xmlPendente;

    private static final File PASTA_XML_SEFAZ = new File("xmls_baixados");
    private static final int TENTATIVAS_APOS_CIENCIA = 3;
    private static final long ESPERA_ENTRE_TENTATIVAS_MS = 15_000;

    // Cabecalho (editavel: no PDF alguns dados podem nao ser lidos)
    private final JTextField txtFornecedor = new JTextField();
    private final JTextField txtCnpj = new JTextField();
    private final JTextField txtNumero = new JTextField();
    private final JTextField txtSerie = new JTextField();
    private final JTextField txtEmissao = new JTextField();
    private final JTextField txtChave = new JTextField();
    private final JLabel lblOrigem = new JLabel(" ");
    private final JLabel lblTotais = new JLabel(" ");
    private final JLabel lblStatus = new JLabel("Carregando produtos...");
    private final JTextArea txtAvisos = new JTextArea(4, 40);

    private final ModeloItens modelo = new ModeloItens();
    private final JTable tabela = new JTable(modelo) {
        /** Ao editar: digitando, substitui o valor; com o mouse, seleciona tudo. */
        @Override public boolean editCellAt(int row, int col, EventObject e) {
            boolean ok = super.editCellAt(row, col, e);
            if (ok && getEditorComponent() instanceof JTextField) {
                JTextField tf = (JTextField) getEditorComponent();
                tf.setText(tf.getText().replace("%", "").trim());
                if (e instanceof KeyEvent) tf.setText("");
                else SwingUtilities.invokeLater(tf::selectAll);
                tf.requestFocusInWindow();
            }
            return ok;
        }
    };
    private final JButton btnIncluir = new JButton("INCLUIR NOTA");

    // Layout: abas principais (entrada / consultas), abas da nota e modo compacto da grid
    private final JTabbedPane abasPrincipais = new JTabbedPane();
    private final JTabbedPane abasNota = new JTabbedPane();
    private PainelNotasEntrada painelNotas;
    private PainelProdutosNovos painelNovos;
    private final JLabel lblAvisosResumo = new JLabel(" ");
    private final Map<Integer, javax.swing.table.TableColumn> colunasGrid = new LinkedHashMap<>();
    private boolean gridCompacta;
    private final JToggleButton btnColunas = new JToggleButton("Todas as colunas");

    // Fornecedor
    private final FornecedorRepository fornRepo = new FornecedorRepository();
    private boolean fornecedorCadastrado = true;
    private final JLabel lblFornecedor = new JLabel(" ");
    private final JButton btnCadFornecedor = new JButton("Cadastrar fornecedor...");

    // Impostos (null quando a nota veio de PDF)
    private ImpostosNFe impostos;
    private final Map<String, JLabel> camposImposto = new LinkedHashMap<>();
    private final JLabel lblConfereTotal = new JLabel(" ");
    private final ModeloImpostosItem modeloImpostos = new ModeloImpostosItem();
    private final JTextArea txtInfoAdic = new JTextArea();

    // Precos de venda
    private static final Preferences PREFS = Preferences.userNodeForPackage(ModuloEntradaNF.class);
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private Map<Integer, EntradaRepository.Precos> precosAtuais = new HashMap<>();
    private final Map<ItemEntrada, PrecoItem> precosItens = new IdentityHashMap<>();
    private final JTextField txtAumentoGeral = new JTextField(5);
    private final JTextField txtAcrescimoCartao = new JTextField(4);

    /** Escolhas de preco de um item (ficam so na tela ate INCLUIR NOTA). */
    private static class PrecoItem {
        BigDecimal aumento;       // % sobre o custo
        BigDecimal precoManual;   // preenchido quando o usuario digita o preco de venda
        boolean atualizar = true; // produto existente: atualizar o preco?
    }

    /** Sugestoes abaixo disto sao descartadas (ex.: JOELHEIRA x CHAPEU 47%). */
    private static final double SIMILARIDADE_MINIMA_SUGESTAO = 0.60;
    /** "Aceitar sugestoes" so aceita de uma vez as que tiverem pelo menos isto. */
    private static final double SIMILARIDADE_ACEITE_EM_LOTE = 0.70;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            ModuloEntradaNF f = new ModuloEntradaNF();
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setVisible(true);
        });
    }

    /** Para abrir a partir do menu do sistema (fechar a janela nao encerra o sistema). */
    public static void abrir() {
        SwingUtilities.invokeLater(() -> new ModuloEntradaNF().setVisible(true));
    }

    public ModuloEntradaNF() {
        super("Entrada de Notas Fiscais - importar XML / PDF");
        ConfigEntrada.carregar();
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        // Janela propria, ocupando a tela toda (organizada para caber em 1024 x 768)
        setSize(1024, 740);
        setMinimumSize(new Dimension(1000, 680));
        ToolTipManager.sharedInstance().setDismissDelay(30_000);
        setLocationRelativeTo(null);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setLayout(new BorderLayout());

        JPanel abaEntrada = new JPanel(new BorderLayout(0, 2));
        abaEntrada.add(criarTopo(), BorderLayout.NORTH);     // ~20%: fornecedor, nota e impostos
        abaEntrada.add(criarCentro(), BorderLayout.CENTER);  // ~80%: grid de produtos
        abaEntrada.add(criarRodape(), BorderLayout.SOUTH);

        painelNotas = new PainelNotasEntrada(this);
        painelNovos = new PainelProdutosNovos(this);
        abasPrincipais.addTab("Entrada da nota", abaEntrada);
        abasPrincipais.addTab("Notas lançadas", painelNotas);
        abasPrincipais.addTab("Produtos novos", painelNovos);
        abasPrincipais.addChangeListener(e -> {
            Component sel = abasPrincipais.getSelectedComponent();
            if (sel == painelNotas) painelNotas.atualizarSeVazio();
            else if (sel == painelNovos) painelNovos.atualizarSeVazio();
        });
        add(abasPrincipais, BorderLayout.CENTER);

        habilitar(false);
        carregarProdutos();
    }

    // =====================================================================
    // TELA
    // =====================================================================
    private JComponent criarTopo() {
        // Linha 1: botoes
        JPanel botoes = new JPanel(new BorderLayout(6, 0));
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton btnXml = compacto(new JButton("Abrir XML"));
        JButton btnPdf = compacto(new JButton("Abrir PDF (DANFE)"));
        JButton btnSefaz = compacto(new JButton("Baixar da SEFAZ (chave)"));
        JButton btnLimpar = compacto(new JButton("Limpar"));
        JButton btnRecarregar = compacto(new JButton("Recarregar produtos"));
        btnXml.setFont(btnXml.getFont().deriveFont(Font.BOLD));
        bts.add(btnXml);
        bts.add(btnPdf);
        bts.add(btnSefaz);
        bts.add(btnLimpar);
        bts.add(btnRecarregar);
        lblStatus.setFont(lblStatus.getFont().deriveFont(11f));
        lblStatus.setForeground(new Color(70, 70, 70));
        botoes.add(bts, BorderLayout.WEST);
        botoes.add(lblStatus, BorderLayout.CENTER);
        if (!LeitorPdfDanfe.pdfboxDisponivel()) btnPdf.setToolTipText("Requer a biblioteca Apache PDFBox no projeto");

        btnXml.addActionListener(e -> abrirArquivo(true));
        btnPdf.addActionListener(e -> abrirArquivo(false));
        btnSefaz.addActionListener(e -> baixarDaSefaz());
        btnLimpar.addActionListener(e -> limpar());
        btnRecarregar.addActionListener(e -> carregarProdutos());

        // Linhas 2 e 3: dados da nota (rotulos pequenos, valores em negrito)
        for (JTextField t : new JTextField[]{txtFornecedor, txtCnpj, txtNumero, txtSerie, txtEmissao, txtChave}) {
            t.setFont(t.getFont().deriveFont(Font.BOLD, 12f));
            t.setMargin(new Insets(1, 3, 1, 3));
        }
        txtFornecedor.setColumns(12);
        txtCnpj.setColumns(11);
        txtNumero.setColumns(6);
        txtSerie.setColumns(2);
        txtEmissao.setColumns(7);
        txtChave.setColumns(26);
        for (JTextField t : new JTextField[]{txtCnpj, txtNumero, txtSerie, txtEmissao, txtChave}) {
            t.setMinimumSize(t.getPreferredSize()); // nao deixa o GridBag esmagar os campos em 1024 px
        }
        txtFornecedor.setMinimumSize(new Dimension(150, txtFornecedor.getPreferredSize().height));

        JPanel cab = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(1, 3, 1, 3);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        celula(cab, c, 0, 0, 1, 0, rotulo("Fornecedor:"));
        celula(cab, c, 1, 0, 1, 1, txtFornecedor);
        celula(cab, c, 2, 0, 1, 0, rotulo("CNPJ:"));
        celula(cab, c, 3, 0, 1, 0, txtCnpj);
        celula(cab, c, 4, 0, 1, 0, rotulo("Nº:"));
        celula(cab, c, 5, 0, 1, 0, txtNumero);
        celula(cab, c, 6, 0, 1, 0, rotulo("Série:"));
        celula(cab, c, 7, 0, 1, 0, txtSerie);
        celula(cab, c, 8, 0, 1, 0, rotulo("Emissão:"));
        celula(cab, c, 9, 0, 1, 0, txtEmissao);
        txtEmissao.setToolTipText("Data de emissão no formato aaaa-mm-dd");

        lblOrigem.setFont(lblOrigem.getFont().deriveFont(11f));
        lblOrigem.setForeground(new Color(70, 70, 70));
        lblOrigem.addPropertyChangeListener("text", e -> lblOrigem.setToolTipText(lblOrigem.getText()));
        JPanel forn = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        forn.add(lblFornecedor);
        forn.add(compacto(btnCadFornecedor));
        btnCadFornecedor.setVisible(false);
        btnCadFornecedor.addActionListener(e -> cadastrarFornecedor());
        JPanel linhaInfo = new JPanel(new BorderLayout(6, 0));
        linhaInfo.add(lblOrigem, BorderLayout.CENTER);
        linhaInfo.add(forn, BorderLayout.EAST);
        celula(cab, c, 0, 1, 1, 0, rotulo("Chave:"));
        celula(cab, c, 1, 1, 1, 1, txtChave);
        celula(cab, c, 2, 1, 8, 0, linhaInfo);

        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(3, 6, 0, 6));
        for (JComponent comp : new JComponent[]{botoes, cab, criarPainelImpostos()}) {
            comp.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(comp);
        }
        return p;
    }

    /** Botao com margem pequena (cabecalho compacto). */
    private static <T extends AbstractButton> T compacto(T b) {
        b.setMargin(new Insets(2, 8, 2, 8));
        return b;
    }

    /** Rotulo pequeno e cinza: o destaque fica para os valores. */
    private static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 11f));
        l.setForeground(new Color(90, 90, 90));
        return l;
    }

    private static void celula(JPanel p, GridBagConstraints c, int x, int y, int largura, double peso, JComponent comp) {
        c.gridx = x; c.gridy = y; c.gridwidth = largura; c.weightx = peso;
        p.add(comp, c);
    }



    private static final String[] DICAS_ITENS = {
            "Número do item na nota",
            "Código do produto no sistema do fornecedor",
            "Descrição como veio na nota (passe o mouse para ver EAN, NCM e CFOP)",
            "Produto do SEU cadastro que vai receber a entrada",
            "Quanto a descrição da nota se parece com a do seu cadastro",
            "Como o produto foi encontrado",
            "Vincular = soma no produto existente | Cadastrar novo = cria o produto | Ignorar = não entra no estoque",
            "Unidade em que o fornecedor vendeu (CX, PC, UN, KG...)",
            "Quantidade na unidade do fornecedor",
            "FATOR: quantas unidades do SEU estoque vêm em 1 unidade da nota. Ex.: caixa com 12 → 12. Editável.",
            "Estoque atual do produto no seu cadastro (antes desta nota)",
            "Quanto vai entrar: Qtd × Fator",
            "Como o estoque vai ficar: atual + entrada",
            "Valor do produto na nota por unidade do SEU estoque (sem impostos)",
            "Impostos e despesas rateados por unidade: IPI + ICMS ST + frete + seguro + outras - desconto",
            "CUSTO por unidade = valor do produto + impostos rateados. Passe o mouse para ver a conta.",
            "Custo que está hoje no cadastro",
            "Preço de venda que está hoje no cadastro (passe o mouse para ver preço cartão e margem)",
            "AUMENTO % sobre o custo. Editável item a item, ou use 'Aplicar a todos' acima.",
            "PREÇO DE VENDA = custo × (1 + aumento). Editável: se digitar, o aumento % é recalculado.",
            "PREÇO CARTÃO (preco_margem) = preço de venda × (1 + acréscimo cartão)",
            "Marque para gravar o novo preço no produto. Produto novo sempre recebe o preço."};

    /** Larguras para 1024 px (modo compacto) e para telas maiores (todas as colunas). */
    private static final int[] LARGURAS_COMPACTA = {34, 50, 104, 104, 46, 58, 68, 34, 40, 36, 44, 44, 44, 52, 42, 56, 46, 50, 64, 58, 54, 34};
    private static final int[] LARGURAS_COMPLETA = {40, 75, 250, 250, 55, 125, 105, 40, 55, 50, 70, 65, 70, 70, 70, 75, 70, 75, 70, 85, 85, 60};
    /** Colunas escondidas no modo compacto: a informacao continua na dica (tooltip) da descricao e do custo. */
    private static final int[] COLUNAS_OCULTAS_COMPACTA = {ModeloItens.COL_COD, ModeloItens.COL_ORIGEM,
            ModeloItens.COL_IMPOSTOS, ModeloItens.COL_CUSTO_ANT};
    /** Titulos em duas linhas para as colunas numericas ficarem estreitas. */
    private static final String[] TITULOS_GRID = {"Item", "<html><center>Cód.<br>forn.</center></html>", "Descrição na nota",
            "Produto na base", "<html><center>Pare-<br>cido</center></html>", "Origem", "Ação", "Un", "Qtd", "Fator",
            "<html><center>Est.<br>atual</center></html>", "<html><center>Entra-<br>da</center></html>",
            "<html><center>Est.<br>final</center></html>", "<html><center>Valor<br>prod.</center></html>",
            "<html><center>Impos-<br>tos</center></html>", "<html><center><b>CUSTO</b></center></html>",
            "<html><center>Custo<br>ant.</center></html>", "<html><center>Preço<br>atual</center></html>",
            "<html><center>Aum.<br>%</center></html>", "<html><center><b>PREÇO<br>VENDA</b></center></html>",
            "<html><center>Preço<br>cartão</center></html>", "<html><center>Atua-<br>liza</center></html>"};
    /** 1.14.0: os mesmos títulos por extenso, usados quando a grade cabe na tela. */
    private static final String[] TITULOS_EXTENSO = {"Item", "<html><center>Código<br>fornecedor</center></html>",
            "Descrição na nota", "Produto na base", "Parecido", "Origem", "Ação", "<html><center>Uni-<br>dade</center></html>",
            "<html><center>Quanti-<br>dade</center></html>", "Fator",
            "<html><center>Estoque<br>atual</center></html>", "Entrada",
            "<html><center>Estoque<br>final</center></html>", "<html><center>Valor<br>produto</center></html>",
            "Impostos", "<html><center><b>CUSTO</b></center></html>",
            "<html><center>Custo<br>anterior</center></html>", "<html><center>Preço<br>atual</center></html>",
            "<html><center>Aumento<br>%</center></html>", "<html><center><b>PREÇO<br>VENDA</b></center></html>",
            "<html><center>Preço<br>cartão</center></html>", "<html><center>Atualiza<br>preço</center></html>"};

    private JComponent criarGrid() {
        tabela.setTableHeader(cabecalhoComDicas(tabela, DICAS_ITENS));
        tabela.setFont(tabela.getFont().deriveFont(12f));                       // mesmo tamanho do Segoe UI no Windows
        tabela.getTableHeader().setFont(tabela.getTableHeader().getFont().deriveFont(11f));
        tabela.setRowHeight(21);
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.setSurrendersFocusOnKeystroke(true);
        tabela.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        for (int i = 0; i < tabela.getColumnCount(); i++) {
            javax.swing.table.TableColumn col = tabela.getColumnModel().getColumn(i);
            col.setHeaderValue(TITULOS_GRID[i]);
            colunasGrid.put(i, col);
        }

        JComboBox<ItemEntrada.Acao> combo = new JComboBox<>(ItemEntrada.Acao.values());
        tabela.getColumnModel().getColumn(ModeloItens.COL_ACAO).setCellEditor(new DefaultCellEditor(combo));
        tabela.setDefaultRenderer(Object.class, new Renderizador());

        // Botao direito na linha (inclusive item verde): trocar o produto vinculado ou digitar o preco de venda
        JPopupMenu menuItem = new JPopupMenu();
        JMenuItem miTrocar = new JMenuItem("Trocar o produto (fazer novo vínculo)...");
        miTrocar.addActionListener(e -> vincularManual());
        JMenuItem miPreco = new JMenuItem("Alterar o preço de venda");
        miPreco.addActionListener(e -> {
            int r = tabela.getSelectedRow();
            if (r < 0) return;
            int c = tabela.convertColumnIndexToView(ModeloItens.COL_PRECO);
            if (c < 0) { erro("A coluna PREÇO VENDA está oculta. Mostre a grade completa para editar."); return; }
            if (tabela.editCellAt(r, c)) tabela.getEditorComponent().requestFocusInWindow();
        });
        menuItem.add(miTrocar);
        menuItem.add(miPreco);

        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int col = tabela.convertColumnIndexToModel(tabela.columnAtPoint(e.getPoint()));
                if (e.getClickCount() == 2 && !colunaEditavel(col)) {
                    vincularManual();
                }
            }
            @Override public void mousePressed(MouseEvent e) { abrirMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { abrirMenu(e); }
            private void abrirMenu(MouseEvent e) {
                if (!e.isPopupTrigger() || nota == null) return;
                int r = tabela.rowAtPoint(e.getPoint());
                if (r < 0) return;
                pararEdicao();
                tabela.setRowSelectionInterval(r, r);
                ItemEntrada it = nota.itens.get(tabela.convertRowIndexToModel(r));
                miPreco.setEnabled(it.acao != ItemEntrada.Acao.IGNORAR);
                menuItem.show(tabela, e.getX(), e.getY());
            }
        });

        txtAumentoGeral.setText(PREFS.get("aumentoGeral", "100"));
        txtAcrescimoCartao.setText(PREFS.get("acrescimoCartao", "5"));
        txtAumentoGeral.setHorizontalAlignment(SwingConstants.RIGHT);
        txtAcrescimoCartao.setHorizontalAlignment(SwingConstants.RIGHT);
        txtAumentoGeral.setFont(txtAumentoGeral.getFont().deriveFont(Font.BOLD));
        txtAcrescimoCartao.setFont(txtAcrescimoCartao.getFont().deriveFont(Font.BOLD));
        JButton btnAplicar = compacto(new JButton("Aplicar a todos"));
        JButton btnCartao = compacto(new JButton("Aplicar"));
        btnAplicar.addActionListener(e -> aplicarAumentoGeral());
        txtAumentoGeral.addActionListener(e -> aplicarAumentoGeral());
        btnCartao.addActionListener(e -> aplicarAcrescimoCartao());
        txtAcrescimoCartao.addActionListener(e -> aplicarAcrescimoCartao());

        JPanel precos = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        precos.add(rotulo("Aumento sobre o custo:"));
        precos.add(txtAumentoGeral);
        precos.add(rotulo("%"));
        precos.add(btnAplicar);
        precos.add(Box.createHorizontalStrut(10));
        precos.add(rotulo("Acréscimo cartão (preço_margem):"));
        precos.add(txtAcrescimoCartao);
        precos.add(rotulo("%"));
        precos.add(btnCartao);
        JLabel ajuda = new JLabel(" (?) ");
        ajuda.setForeground(new Color(0, 80, 180));
        ajuda.setFont(ajuda.getFont().deriveFont(Font.BOLD));
        ajuda.setToolTipText("<html>Preço venda = custo × (1 + aumento) &nbsp;|&nbsp; "
                + "Preço cartão = preço venda × (1 + acréscimo)<br>"
                + "Fator, Aumento % e Preço venda são editáveis em cada item (duplo clique ou digite na célula).</html>");
        precos.add(ajuda);

        // Modo compacto (1024 px): esconde colunas secundarias; o botao mostra todas
        btnColunas.setMargin(new Insets(2, 8, 2, 8));
        btnColunas.setToolTipText("<html>Compacto (padrão em telas pequenas): Cód. forn., Origem, Impostos e Custo ant.<br>"
                + "ficam na dica da Descrição e do CUSTO. Marque para ver todas as colunas.</html>");
        btnColunas.addActionListener(e -> aplicarModoGrid(!btnColunas.isSelected()));
        JPanel barra = new JPanel(new BorderLayout());
        barra.add(precos, BorderLayout.CENTER);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 1));
        dir.add(btnColunas);
        barra.add(dir, BorderLayout.EAST);

        JScrollPane sp = new JScrollPane(tabela);
        // Preenche a largura quando cabe; se nao couber, rolagem horizontal
        sp.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { ajustarLarguraGrid(sp); }
        });
        boolean telaPequena = Toolkit.getDefaultToolkit().getScreenSize().width < 1280;
        btnColunas.setSelected(!telaPequena);
        aplicarModoGrid(telaPequena);

        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        p.add(barra, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);

        JPanel legenda = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 1));
        legenda.add(etiqueta("Vinculado", VERDE));
        legenda.add(etiqueta("Sugestão - confirme", AMARELO));
        legenda.add(etiqueta("Cadastrar novo", LARANJA));
        legenda.add(etiqueta("Ignorar", CINZA));
        JLabel cores = new JLabel("<html>Preço <font color='#c00000'><b>vermelho</b></font> = abaixo do custo &nbsp; "
                + "<font color='#0050b4'><b>azul</b></font> = digitado &nbsp; "
                + "<font color='#999999'>cinza</font> = não atualiza &nbsp;|&nbsp; Duplo clique na descrição = escolher o produto</html>");
        cores.setFont(cores.getFont().deriveFont(11f));
        legenda.add(cores);
        p.add(legenda, BorderLayout.SOUTH);
        return p;
    }

    /** compacta = true: larguras para 1024 px e colunas secundarias escondidas. */
    private void aplicarModoGrid(boolean compacta) {
        pararEdicao();
        gridCompacta = compacta;
        javax.swing.table.TableColumnModel cm = tabela.getColumnModel();
        while (cm.getColumnCount() > 0) cm.removeColumn(cm.getColumn(0));
        java.util.Set<Integer> ocultas = new java.util.HashSet<>();
        if (compacta) for (int c : COLUNAS_OCULTAS_COMPACTA) ocultas.add(c);
        int[] larg = compacta ? LARGURAS_COMPACTA : LARGURAS_COMPLETA;
        for (Map.Entry<Integer, javax.swing.table.TableColumn> e : colunasGrid.entrySet()) {
            if (ocultas.contains(e.getKey())) continue;
            e.getValue().setPreferredWidth(larg[e.getKey()]);
            e.getValue().setWidth(larg[e.getKey()]);
            cm.addColumn(e.getValue());
        }
        btnColunas.setText(compacta ? "Todas as colunas" : "Colunas: compacto");
        Container sp = SwingUtilities.getAncestorOfClass(JScrollPane.class, tabela);
        if (sp != null) ajustarLarguraGrid((JScrollPane) sp);
    }

    /** Colunas de texto: ficam com a sobra da tela. As demais (valores) ficam só do tamanho do título e do conteúdo. */
    private static final java.util.Set<Integer> COLUNAS_TEXTO = new java.util.HashSet<>(java.util.Arrays.asList(
            ModeloItens.COL_DESC, ModeloItens.COL_PROD, ModeloItens.COL_ORIGEM, ModeloItens.COL_ACAO));

    /**
     * 1.14.0: cada coluna de valor fica com a largura do maior entre o título e o conteúdo (colunas próximas, sem cortar
     * o nome). Se a grade inteira couber com os títulos POR EXTENSO (Código fornecedor, Estoque atual...), usa eles;
     * senão usa os abreviados (Cód. forn., Est. atual...). A sobra da tela vai para a descrição e o produto.
     */
    private void ajustarLarguraGrid(JScrollPane sp) {
        int visivel = sp.getViewport().getWidth();
        if (visivel <= 0) visivel = sp.getWidth();
        javax.swing.table.TableColumnModel cm = tabela.getColumnModel();
        javax.swing.table.TableCellRenderer rh = tabela.getTableHeader().getDefaultRenderer();
        int n = cm.getColumnCount();
        int[] longo = new int[n], curto = new int[n], conteudo = new int[n];
        int linhas = Math.min(tabela.getRowCount(), 300);
        for (int v = 0; v < n; v++) {
            javax.swing.table.TableColumn c = cm.getColumn(v);
            int m = c.getModelIndex();
            longo[v] = rh.getTableCellRendererComponent(tabela, TITULOS_EXTENSO[m], false, false, -1, v).getPreferredSize().width + 10;
            curto[v] = rh.getTableCellRendererComponent(tabela, TITULOS_GRID[m], false, false, -1, v).getPreferredSize().width + 10;
            int w = 0;
            for (int r = 0; r < linhas; r++) {
                Component comp = tabela.prepareRenderer(tabela.getCellRenderer(r, v), r, v);
                w = Math.max(w, comp.getPreferredSize().width);
            }
            conteudo[v] = w + 8;
        }
        // soma com os títulos por extenso (texto com a largura padrão da grade)
        int[] base = gridCompacta ? LARGURAS_COMPACTA : LARGURAS_COMPLETA;
        int somaLongo = 0;
        for (int v = 0; v < n; v++) {
            int m = cm.getColumn(v).getModelIndex();
            somaLongo += COLUNAS_TEXTO.contains(m) ? base[m] : Math.max(longo[v], conteudo[v]);
        }
        boolean extenso = visivel > 0 && somaLongo <= visivel;
        int soma = 0;
        for (int v = 0; v < n; v++) {
            javax.swing.table.TableColumn c = cm.getColumn(v);
            int m = c.getModelIndex();
            c.setHeaderValue(extenso ? TITULOS_EXTENSO[m] : TITULOS_GRID[m]);
            if (COLUNAS_TEXTO.contains(m)) {
                c.setMinWidth(40);
                c.setMaxWidth(Integer.MAX_VALUE);
                c.setPreferredWidth(base[m]);
            } else {
                int w = Math.max(extenso ? longo[v] : curto[v], conteudo[v]);
                c.setMinWidth(Math.min(w, 30));
                c.setPreferredWidth(w);
                c.setMaxWidth(w + 30);       // não espalha: a sobra fica com a descrição / produto
            }
            soma += c.getPreferredWidth();
        }
        int modo = soma <= visivel ? JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS : JTable.AUTO_RESIZE_OFF;
        if (tabela.getAutoResizeMode() != modo) tabela.setAutoResizeMode(modo);
        tabela.getTableHeader().resizeAndRepaint();
        tabela.revalidate();
    }

    private void ajustarLarguraGrid() {
        Container sp = SwingUtilities.getAncestorOfClass(JScrollPane.class, tabela);
        if (sp != null) ajustarLarguraGrid((JScrollPane) sp);
    }

    private static JLabel etiqueta(String t, Color cor) {
        JLabel l = new JLabel(" " + t + " ");
        l.setFont(l.getFont().deriveFont(11f));
        l.setOpaque(true);
        l.setBackground(cor);
        l.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        return l;
    }

    private JComponent criarRodape() {
        txtAvisos.setEditable(false);
        txtAvisos.setForeground(new Color(160, 60, 0));
        txtAvisos.setLineWrap(true);
        txtAvisos.setWrapStyleWord(true);
        // Os avisos ficam na aba "Avisos"; aqui so o resumo (clicavel)
        txtAvisos.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { atualizarResumoAvisos(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { atualizarResumoAvisos(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { atualizarResumoAvisos(); }
        });
        lblAvisosResumo.setForeground(new Color(180, 60, 0));
        lblAvisosResumo.setFont(lblAvisosResumo.getFont().deriveFont(Font.BOLD, 12f));
        lblAvisosResumo.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lblAvisosResumo.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { abasNota.setSelectedIndex(abasNota.getTabCount() - 1); }
        });

        JButton btnVincular = compacto(new JButton("Escolher produto..."));
        JButton btnAceitar = compacto(new JButton("Aceitar sugestões"));
        JButton btnEtiquetas = compacto(new JButton("Etiquetas..."));
        btnEtiquetas.setToolTipText("Imprimir etiquetas de identificação dos itens desta nota");
        btnIncluir.setFont(btnIncluir.getFont().deriveFont(Font.BOLD, 14f));
        btnIncluir.setBackground(new Color(40, 167, 69));
        btnIncluir.setForeground(Color.WHITE);
        btnVincular.addActionListener(e -> vincularManual());
        btnAceitar.addActionListener(e -> aceitarSugestoes());
        btnIncluir.addActionListener(e -> incluirNota());
        btnEtiquetas.addActionListener(e -> etiquetasDaNotaNaTela());

        lblTotais.setFont(lblTotais.getFont().deriveFont(Font.PLAIN, 12f));

        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnVincular);
        bts.add(btnAceitar);
        bts.add(btnEtiquetas);
        bts.add(btnIncluir);

        JPanel linhaBotoes = new JPanel(new BorderLayout(8, 0));
        linhaBotoes.add(lblAvisosResumo, BorderLayout.CENTER);
        linhaBotoes.add(bts, BorderLayout.EAST);

        JPanel p = new JPanel(new BorderLayout(8, 2));
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(200, 200, 200)),
                BorderFactory.createEmptyBorder(2, 8, 4, 8)));
        p.add(lblTotais, BorderLayout.CENTER);
        p.add(linhaBotoes, BorderLayout.SOUTH);
        return p;
    }

    /** Botao "Etiquetas...": itens da nota que esta na tela (produtos ja existentes) ou escolher uma nota lancada. */
    private void etiquetasDaNotaNaTela() {
        if (nota == null) {
            abasPrincipais.setSelectedComponent(painelNotas);
            JOptionPane.showMessageDialog(this, "Escolha a nota na aba \"Notas lançadas\" e clique em Etiquetas.",
                    "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        pararEdicao();
        List<DialogoEtiquetas.Linha> linhas = new ArrayList<>();
        int semProduto = 0;
        for (ItemEntrada it : nota.itens) {
            if (it.acao == ItemEntrada.Acao.IGNORAR) continue;
            if (it.acao != ItemEntrada.Acao.VINCULAR || it.produto == null) { semProduto++; continue; }
            DialogoEtiquetas.Linha l = new DialogoEtiquetas.Linha();
            l.controle = it.produto.controle;
            l.codigoProduto = it.produto.codigoProduto;
            l.descricao = it.produto.descricao;
            l.qtdEntrada = it.quantidadeEstoque();
            linhas.add(l);
        }
        if (semProduto > 0) {
            JOptionPane.showMessageDialog(this, semProduto + " item(ns) ainda não têm código no seu cadastro "
                    + "(produto novo ou sem vínculo).\nEles aparecem nas etiquetas depois de INCLUIR NOTA.",
                    "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
        }
        if (linhas.isEmpty()) return;
        new DialogoEtiquetas(this, "Nota " + nota.numero + " - " + nota.nomeFornecedor, linhas).setVisible(true);
    }

    private void atualizarResumoAvisos() {
        String t = txtAvisos.getText().trim();
        int n = t.isEmpty() ? 0 : t.split("\n•").length;
        lblAvisosResumo.setText(n == 0 ? " " : "⚠ " + n + " aviso(s) - clique para ver");
        if (abasNota.getTabCount() > 0) {
            int i = abasNota.getTabCount() - 1;
            abasNota.setTitleAt(i, n == 0 ? "Avisos" : "Avisos (" + n + ")");
            abasNota.setForegroundAt(i, n == 0 ? null : new Color(180, 60, 0));
        }
    }

    // =====================================================================
    // ACOES
    // =====================================================================
    private void carregarProdutos() {
        lblStatus.setText("Carregando produtos...");
        new SwingWorker<List<ProdutoBase>, Void>() {
            Map<Integer, EntradaRepository.Precos> precos = new HashMap<>();
            String erroPrecos;

            @Override protected List<ProdutoBase> doInBackground() throws Exception {
                List<ProdutoBase> l = repo.carregarProdutos();
                try { precos = repo.carregarPrecos(); } catch (Exception e) { erroPrecos = causa(e); }
                return l;
            }
            @Override protected void done() {
                try {
                    List<ProdutoBase> lista = get();
                    comparador = new ComparadorProdutos(lista);
                    if (xmlPendente != null) {           // nota enviada pelo módulo Notas da SEFAZ
                        File arq = xmlPendente;
                        xmlPendente = null;
                        SwingUtilities.invokeLater(() -> processarArquivo(arq, true, false));
                    }
                    precosAtuais = precos;
                    lblStatus.setText(lista.size() + " produtos na base."
                            + (erroPrecos == null ? "" : " ATENÇÃO: preços atuais não carregados: " + erroPrecos));
                    if (nota != null) revincular();
                } catch (Exception e) {
                    lblStatus.setText("Erro ao carregar produtos.");
                    erro("Não foi possível carregar os produtos:\n" + causa(e));
                }
            }
        }.execute();
    }

    /**
     * Chamado pelo módulo "Notas da SEFAZ": carrega o XML como se o usuário tivesse aberto o arquivo
     * (mesmas conferências: nota já importada, vínculo dos itens, fornecedor, impostos).
     * Nada é gravado no estoque até o usuário clicar em INCLUIR NOTA.
     */
    public void importarXml(File arq) {
        SwingUtilities.invokeLater(() -> {
            if (arq == null || !arq.isFile()) { erro("Arquivo XML não encontrado."); return; }
            if (nota != null) {
                int r = JOptionPane.showConfirmDialog(this,
                        "Já existe uma nota na tela (Nº " + nota.numero + " - " + nota.nomeFornecedor + ").\n"
                                + "Substituir pela nota vinda da SEFAZ? (a nota atual ainda não foi incluída)",
                        "Entrada de NF", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (r != JOptionPane.YES_OPTION) return;
            }
            if (comparador == null) {
                xmlPendente = arq;
                lblStatus.setText("Nota recebida da SEFAZ. Aguardando o carregamento dos produtos...");
                return;
            }
            processarArquivo(arq, true, false);
        });
    }

    private void abrirArquivo(boolean xml) {
        if (comparador == null) { erro("Aguarde o carregamento dos produtos."); return; }
        if (!xml && !LeitorPdfDanfe.pdfboxDisponivel()) {
            erro("A leitura de PDF precisa da biblioteca Apache PDFBox no projeto.\nUse o XML da nota, que é mais completo.");
            return;
        }
        JFileChooser fc = new JFileChooser(ultimaPasta);
        fc.setFileFilter(xml ? new FileNameExtensionFilter("XML da NF-e (*.xml)", "xml")
                : new FileNameExtensionFilter("PDF do DANFE (*.pdf)", "pdf"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File arq = fc.getSelectedFile();
        ultimaPasta = arq.getParentFile();
        processarArquivo(arq, xml, false);
    }

    /** Le o arquivo, verifica duplicidade, vincula os itens e mostra na tela. */
    private void processarArquivo(File arq, boolean xml, boolean incluirAutomatico) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        final util.JanelaProcessando jp = util.JanelaProcessando.abrir(this, "Entrada de NF-e",
                "Lendo a nota e relacionando os produtos com o cadastro...");
        new SwingWorker<NotaEntrada, Void>() {
            String jaImportada;
            Map<String, EntradaRepository.Vinculo> vinculos;
            ImpostosNFe imp;

            @Override protected NotaEntrada doInBackground() throws Exception {
                NotaEntrada n = xml ? new LeitorXmlNFe().ler(arq) : new LeitorPdfDanfe().ler(arq);
                jaImportada = repo.notaJaImportada(n);
                vinculos = repo.carregarVinculos(n.cnpjFornecedor);
                comparador.vincular(n, vinculos);
                limparSugestoesFracas(n);
                if (xml) {
                    try { imp = ImpostosNFe.ler(arq); } catch (Exception ex) { imp = null; }
                }
                return n;
            }

            @Override protected void done() {
                jp.fechar();
                setCursor(Cursor.getDefaultCursor());
                try {
                    NotaEntrada n = get();
                    if (jaImportada != null) {
                        erro("Esta nota JÁ FOI IMPORTADA em " + jaImportada + ".\nNúmero " + n.numero
                                + " - " + n.nomeFornecedor);
                        return;
                    }
                    impostos = imp;
                    mostrarNota(n, arq.getName());
                    if (incluirAutomatico) {
                        String motivo = motivoSemInclusaoAutomatica();
                        if (motivo == null) {
                            // Tudo verde: pergunta antes, para dar chance de trocar um produto ou o preco de venda
                            Object[] op = {"Incluir agora", "Conferir / alterar antes"};
                            int r = JOptionPane.showOptionDialog(ModuloEntradaNF.this,
                                    "Todos os " + n.itens.size() + " itens estão vinculados (verdes).\n\n"
                                            + "Incluir agora = lança no estoque e NÃO muda os preços de venda.\n"
                                            + "Conferir / alterar antes = a nota fica na tela: duplo clique no produto para trocar o vínculo,\n"
                                            + "digite o PREÇO VENDA se quiser e depois clique em INCLUIR NOTA.",
                                    "Nota pronta para incluir", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
                            if (r == 0) incluirNota(true);
                            else lblStatus.setText("Nota carregada para conferência: duplo clique no produto troca o vínculo; "
                                    + "o preço de venda pode ser digitado. Depois clique em INCLUIR NOTA.");
                        } else {
                            lblStatus.setText("Nota carregada. Inclusão automática não feita: " + motivo);
                        }
                    }
                } catch (Exception e) {
                    erro("Não foi possível ler o arquivo:\n" + causa(e));
                }
            }
        }.execute();
    }

    private void revincular() {
        try {
            comparador.vincular(nota, repo.carregarVinculos(nota.cnpjFornecedor));
            limparSugestoesFracas(nota);
            modelo.fireTableDataChanged();
            modeloImpostos.fireTableDataChanged();
            atualizarTotais();
        } catch (Exception e) {
            erro(causa(e));
        }
    }

    private void mostrarNota(NotaEntrada n, String arquivo) {
        precosItens.clear();
        nota = n;
        txtFornecedor.setText(n.nomeFornecedor);
        txtCnpj.setText(n.cnpjFornecedor);
        txtNumero.setText(n.numero);
        txtSerie.setText(n.serie);
        txtEmissao.setText(n.dataEmissao);
        txtChave.setText(n.chave);
        lblOrigem.setText("Origem: " + n.origem + " - " + arquivo + "   |   Modelo " + n.modelo
                + (n.lojaDestino.isEmpty() ? "" : "   |   Nota da " + n.lojaDestino));
        txtAvisos.setText(n.avisos.isEmpty() ? "" : "• " + String.join("\n• ", n.avisos));
        txtAvisos.setCaretPosition(0);
        modelo.fireTableDataChanged();
        modeloImpostos.fireTableDataChanged();
        habilitar(true);
        atualizarTotais();
        atualizarImpostos();
        SwingUtilities.invokeLater(this::ajustarLarguraGrid);   // 1.14.0: colunas pelo conteúdo da nota
        verificarFornecedor();
    }

    private void limpar() {
        nota = null;
        for (JTextField t : new JTextField[]{txtFornecedor, txtCnpj, txtNumero, txtSerie, txtEmissao, txtChave}) t.setText("");
        lblOrigem.setText(" ");
        lblTotais.setText(" ");
        txtAvisos.setText("");
        impostos = null;
        precosItens.clear();
        fornecedorCadastrado = true;
        lblFornecedor.setText(" ");
        btnCadFornecedor.setVisible(false);
        modelo.fireTableDataChanged();
        modeloImpostos.fireTableDataChanged();
        atualizarImpostos();
        habilitar(false);
    }

    private void habilitar(boolean temNota) {
        btnIncluir.setEnabled(temNota);
        for (JTextField t : new JTextField[]{txtFornecedor, txtCnpj, txtNumero, txtSerie, txtEmissao, txtChave}) t.setEditable(temNota);
    }

    private void vincularManual() {
        int r = tabela.getSelectedRow();
        if (nota == null || r < 0 || comparador == null) return;
        ItemEntrada it = nota.itens.get(tabela.convertRowIndexToModel(r));
        DialogoBuscaProduto d = new DialogoBuscaProduto(this, comparador, it);
        d.setVisible(true);
        if (d.getEscolhido() != null) {
            it.produto = d.getEscolhido();
            it.similaridade = 1;
            it.origemVinculo = "MANUAL";
            it.acao = ItemEntrada.Acao.VINCULAR;
        } else if (d.isCadastrarNovo()) {
            it.produto = null;
            it.origemVinculo = "";
            it.acao = ItemEntrada.Acao.CADASTRAR;
        }
        modelo.fireTableRowsUpdated(r, r);
        atualizarTotais();
    }

    private void aceitarSugestoes() {
        if (nota == null) return;
        int n = 0, fracas = 0;
        for (ItemEntrada it : nota.itens) {
            if ("SUGESTAO".equals(it.origemVinculo) && it.acao == ItemEntrada.Acao.VINCULAR) {
                if (it.similaridade >= SIMILARIDADE_ACEITE_EM_LOTE) {
                    it.origemVinculo = "CONFIRMADO";
                    n++;
                } else {
                    fracas++;
                }
            }
        }
        modelo.fireTableDataChanged();
        atualizarTotais();
        JOptionPane.showMessageDialog(this, n + " sugestão(ões) aceita(s)."
                + (fracas == 0 ? "" : "\n\n" + fracas + " sugestão(ões) com semelhança abaixo de "
                + Math.round(SIMILARIDADE_ACEITE_EM_LOTE * 100) + "% continuam amarelas.\n"
                + "Confira uma a uma (duplo clique na linha) antes de incluir."));
    }

    private void atualizarTotais() {
        if (nota == null) { lblTotais.setText(" "); return; }
        int vinc = 0, novos = 0, ign = 0, sug = 0, abaixo = 0;
        BigDecimal custo = BigDecimal.ZERO, venda = BigDecimal.ZERO;
        for (ItemEntrada it : nota.itens) {
            switch (it.acao) {
                case IGNORAR: ign++; continue;
                case CADASTRAR: novos++; break;
                default:
                    vinc++;
                    if ("SUGESTAO".equals(it.origemVinculo)) sug++;
            }
            custo = custo.add(it.custoTotal());
            venda = venda.add(precoVenda(it).multiply(it.quantidadeEstoque()));
            if (precoVenda(it).compareTo(custoItem(it)) < 0) abaixo++;
        }
        DecimalFormat df = new DecimalFormat("R$ #,##0.00");
        String margem = custo.signum() == 0 ? "" : " (+" + new DecimalFormat("#,##0.0").format(
                venda.divide(custo, 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).multiply(CEM)) + "%)";
        lblTotais.setText("<html>" + nota.itens.size() + " itens: " + vinc + " vinculados"
                + (sug > 0 ? " (<font color='#b8860b'>" + sug + " a confirmar</font>)" : "")
                + ", " + novos + " novos, " + ign + " ignorados"
                + (abaixo > 0 ? " &nbsp;<font color='#c00000'><b>" + abaixo + " com preço abaixo do custo</b></font>" : "")
                + "<br>Total da nota: " + df.format(nota.valorTotal)
                + " &nbsp;|&nbsp; Custo da entrada: " + df.format(custo)
                + " &nbsp;|&nbsp; <b>Venda prevista: " + df.format(venda) + margem + "</b></html>");
    }

    // =====================================================================
    // PRECOS DE VENDA
    // =====================================================================
    private static BigDecimal parseBR(Object v, BigDecimal padrao) {
        if (v == null) return padrao;
        String t = String.valueOf(v).replace("%", "").replace("R$", "").trim();
        if (t.isEmpty()) return padrao;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try { return new BigDecimal(t); } catch (Exception e) { return padrao; }
    }

    private BigDecimal aumentoGeral() { return parseBR(txtAumentoGeral.getText(), CEM); }
    private BigDecimal acrescimoCartao() { return parseBR(txtAcrescimoCartao.getText(), BigDecimal.valueOf(5)); }

    private PrecoItem precoItem(ItemEntrada it) {
        PrecoItem p = precosItens.get(it);
        if (p == null) {
            p = new PrecoItem();
            p.aumento = aumentoGeral();
            precosItens.put(it, p);
        }
        return p;
    }

    private static BigDecimal custoItem(ItemEntrada it) { return nz(it.custoUnitarioEstoque()); }

    /** Valor do produto (sem impostos) por unidade do estoque. */
    private static BigDecimal valorProdutoUnit(ItemEntrada it) {
        BigDecimal q = nz(it.quantidadeEstoque());
        return q.signum() == 0 ? BigDecimal.ZERO : nz(it.valorTotal).divide(q, 6, RoundingMode.HALF_UP);
    }

    private static BigDecimal estoqueAtual(ItemEntrada it) {
        return it.acao == ItemEntrada.Acao.VINCULAR && it.produto != null ? nz(it.produto.saldo) : BigDecimal.ZERO;
    }

    private BigDecimal precoVenda(ItemEntrada it) {
        PrecoItem p = precoItem(it);
        if (p.precoManual != null) return p.precoManual;
        return custoItem(it).multiply(BigDecimal.ONE.add(p.aumento.divide(CEM, 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** Aumento % efetivo (recalculado quando o preco foi digitado). */
    private BigDecimal aumentoEfetivo(ItemEntrada it) {
        PrecoItem p = precoItem(it);
        if (p.precoManual == null) return p.aumento;
        BigDecimal custo = custoItem(it);
        if (custo.signum() == 0) return BigDecimal.ZERO;
        return p.precoManual.divide(custo, 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).multiply(CEM)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal precoCartao(ItemEntrada it) {
        return precoVenda(it).multiply(BigDecimal.ONE.add(acrescimoCartao().divide(CEM, 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private EntradaRepository.Precos precoAtual(ItemEntrada it) {
        if (it.produto == null || it.acao != ItemEntrada.Acao.VINCULAR) return null;
        return precosAtuais.get(it.produto.controle);
    }

    private boolean atualizaPreco(ItemEntrada it) {
        if (it.acao == ItemEntrada.Acao.IGNORAR) return false;
        if (it.acao == ItemEntrada.Acao.CADASTRAR) return true;
        return precoItem(it).atualizar;
    }

    private void pararEdicao() {
        if (tabela.isEditing() && tabela.getCellEditor() != null) tabela.getCellEditor().stopCellEditing();
    }

    private void aplicarAumentoGeral() {
        pararEdicao();
        BigDecimal a = parseBR(txtAumentoGeral.getText(), null);
        if (a == null) { erro("Aumento inválido."); return; }
        PREFS.put("aumentoGeral", txtAumentoGeral.getText().trim());
        if (nota == null) return;
        boolean substituirManuais = true;
        long manuais = nota.itens.stream().filter(i -> precoItem(i).precoManual != null).count();
        if (manuais > 0) {
            int r = JOptionPane.showConfirmDialog(this, manuais + " item(ns) têm o preço digitado por você.\n"
                    + "Substituir também esses preços pelo aumento de " + txtAumentoGeral.getText().trim() + "%?",
                    "Aplicar aumento", JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
            substituirManuais = r == JOptionPane.YES_OPTION;
        }
        for (ItemEntrada it : nota.itens) {
            PrecoItem p = precoItem(it);
            if (p.precoManual != null && !substituirManuais) continue;
            p.aumento = a;
            p.precoManual = null;
        }
        modelo.fireTableDataChanged();
        atualizarTotais();
    }

    private void aplicarAcrescimoCartao() {
        pararEdicao();
        if (parseBR(txtAcrescimoCartao.getText(), null) == null) { erro("Acréscimo do cartão inválido."); return; }
        PREFS.put("acrescimoCartao", txtAcrescimoCartao.getText().trim());
        modelo.fireTableDataChanged();
    }

    private void incluirNota() { incluirNota(false); }

    private void incluirNota(boolean automatico) {
        if (nota == null) return;
        tabela.editCellAt(-1, -1);
        if (tabela.getCellEditor() != null) tabela.getCellEditor().stopCellEditing();

        // Cabecalho editado na tela
        nota.nomeFornecedor = txtFornecedor.getText().trim();
        nota.cnpjFornecedor = txtCnpj.getText().replaceAll("[^0-9]", "");
        nota.numero = txtNumero.getText().replaceAll("[^0-9]", "");
        nota.serie = txtSerie.getText().replaceAll("[^0-9]", "");
        nota.dataEmissao = txtEmissao.getText().trim();
        nota.chave = txtChave.getText().replaceAll("[^0-9]", "");

        List<String> erros = new ArrayList<>();
        if (nota.numero.isEmpty()) erros.add("Informe o número da nota.");
        if (nota.cnpjFornecedor.length() != 14 && nota.cnpjFornecedor.length() != 11) erros.add("CNPJ do fornecedor inválido.");
        if (!nota.chave.isEmpty() && nota.chave.length() != 44) erros.add("A chave deve ter 44 dígitos (ou ficar vazia).");
        if (!nota.dataEmissao.isEmpty() && !nota.dataEmissao.matches("\\d{4}-\\d{2}-\\d{2}")) erros.add("Data de emissão no formato aaaa-mm-dd.");
        pararEdicao();
        int sugestoes = 0, novos = 0, vinc = 0, nPrecos = 0, abaixoCusto = 0;
        for (ItemEntrada it : nota.itens) {
            if (it.acao == ItemEntrada.Acao.IGNORAR) continue;
            if (atualizaPreco(it)) {
                nPrecos++;
                if (precoVenda(it).signum() <= 0) erros.add("Item " + it.numeroItem + ": preço de venda inválido.");
                if (precoVenda(it).compareTo(custoItem(it)) < 0) abaixoCusto++;
            }
            if (it.fator == null || it.fator.signum() <= 0) erros.add("Item " + it.numeroItem + ": fator inválido.");
            if (it.quantidade.signum() <= 0) erros.add("Item " + it.numeroItem + ": quantidade inválida.");
            if (it.acao == ItemEntrada.Acao.VINCULAR && it.produto == null)
                erros.add("Item " + it.numeroItem + " (" + it.descricao + "): escolha o produto ou marque Cadastrar/Ignorar.");
            if (it.acao == ItemEntrada.Acao.CADASTRAR) novos++; else vinc++;
            if (it.acao == ItemEntrada.Acao.VINCULAR && "SUGESTAO".equals(it.origemVinculo)) sugestoes++;
        }
        if (!erros.isEmpty()) { erro(String.join("\n", erros)); return; }

        verificarFornecedor();
        if (!fornecedorCadastrado) {
            if (automatico) {
                if (impostos != null) { // so com os dados completos do XML
                    try { fornRepo.cadastrar(dadosFornecedorAtual()); verificarFornecedor(); }
                    catch (Exception e) { lblStatus.setText("Fornecedor não foi cadastrado automaticamente: " + causa(e)); }
                }
            } else {
                int r = JOptionPane.showConfirmDialog(this, "O fornecedor " + nota.nomeFornecedor
                                + " ainda NÃO está cadastrado.\nDeseja cadastrá-lo agora?\n\n"
                                + "Sim = abrir o cadastro (dados já preenchidos pelo XML)\n"
                                + "Não = incluir a nota sem cadastrar o fornecedor",
                        "Fornecedor", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
                if (r == JOptionPane.YES_OPTION) cadastrarFornecedor();
            }
        }

        if (sugestoes > 0 && !automatico) {
            int op = JOptionPane.showConfirmDialog(this, sugestoes + " item(ns) estão com produto SUGERIDO (amarelo) e não confirmado.\n"
                    + "Deseja aceitar essas sugestões?", "Sugestões", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        int op = automatico ? JOptionPane.YES_OPTION : JOptionPane.showConfirmDialog(this,
                "Incluir a nota " + nota.numero + " de " + nota.nomeFornecedor + "?\n\n"
                        + vinc + " produto(s) terão estoque e custo atualizados\n"
                        + novos + " produto(s) novo(s) serão cadastrados\n"
                        + nPrecos + " preço(s) de venda / cartão serão gravados"
                        + (abaixoCusto > 0 ? "\n\nATENÇÃO: " + abaixoCusto + " item(ns) com preço de venda ABAIXO do custo!" : ""),
                "Confirmar entrada", JOptionPane.YES_NO_OPTION);
        if (op != JOptionPane.YES_OPTION) return;

        btnIncluir.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        final NotaEntrada n = nota;
        // Na inclusao automatica os precos de venda NAO sao alterados (ninguem conferiu).
        final Map<ItemEntrada, EntradaRepository.Precos> precosGravar = new IdentityHashMap<>();
        if (!automatico) {
            for (ItemEntrada it : nota.itens) {
                if (!atualizaPreco(it)) continue;
                EntradaRepository.Precos pv = new EntradaRepository.Precos();
                pv.preco = precoVenda(it);
                pv.precoMargem = precoCartao(it);
                pv.margem = aumentoEfetivo(it);
                precosGravar.put(it, pv);
            }
        }
        new SwingWorker<Integer, Void>() {
            @Override protected Integer doInBackground() throws Exception {
                String ja = repo.notaJaImportada(n);
                if (ja != null) throw new Exception("Esta nota já foi importada em " + ja + ".");
                return repo.gravar(n, precosGravar);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int id = get();
                    JOptionPane.showMessageDialog(ModuloEntradaNF.this, (automatico
                            ? "Nota " + n.numero + " de " + n.nomeFornecedor + " incluída AUTOMATICAMENTE!\n"
                            + n.itens.size() + " itens lançados no estoque. (entrada nº " + id + ")\n"
                            + "Os preços de venda não foram alterados (inclusão automática)."
                            : "Nota incluída com sucesso! (entrada nº " + id + ")"));
                    limpar();
                    carregarProdutos(); // inclui os produtos recem-cadastrados na comparacao
                    visao.SistemaVendasSAPExtendido.notificarProdutosAlterados(); // estoque/preco novos na tela de vendas
                    painelNotas.marcarDesatualizado();
                    painelNovos.marcarDesatualizado();
                    if (!automatico) {
                        int op = JOptionPane.showConfirmDialog(ModuloEntradaNF.this,
                                "Imprimir as etiquetas de identificação dos produtos desta nota?",
                                "Etiquetas", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                        if (op == JOptionPane.YES_OPTION) DialogoEtiquetas.abrirDaEntrada(ModuloEntradaNF.this, id);
                    }
                } catch (Exception e) {
                    btnIncluir.setEnabled(true);
                    erro("A nota NÃO foi incluída (nada foi gravado):\n" + causa(e));
                }
            }
        }.execute();
    }

    // =====================================================================
    // CLAREZA: sugestoes, origem, explicacao do custo
    // =====================================================================
    /** Sugestao muito fraca confunde mais do que ajuda: deixa o item sem produto para o usuario escolher. */
    private static void limparSugestoesFracas(NotaEntrada n) {
        for (ItemEntrada it : n.itens) {
            if (it.acao == ItemEntrada.Acao.VINCULAR && "SUGESTAO".equals(it.origemVinculo)
                    && it.similaridade < SIMILARIDADE_MINIMA_SUGESTAO) {
                it.produto = null;
                it.similaridade = 0;
                it.origemVinculo = "";
            }
        }
    }

    private static String textoOrigem(String o) {
        if (o == null || o.isEmpty()) return "";
        switch (o.toUpperCase()) {
            case "SUGESTAO": return "Sugestão - confirme";
            case "CONFIRMADO": return "Sugestão confirmada";
            case "MANUAL": return "Escolhido por você";
            case "DESCRICAO": return "Descrição igual";
            case "EAN": return "Código de barras";
            case "VINCULO": case "VINCULADO": case "FORNECEDOR": case "CODIGO": case "CODIGO_FORNECEDOR":
                return "Vínculo já salvo";
            default: return o.substring(0, 1).toUpperCase() + o.substring(1).toLowerCase();
        }
    }

    private static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    private static String explicarCusto(ItemEntrada it) {
        DecimalFormat d2 = new DecimalFormat("#,##0.00");
        DecimalFormat d4 = new DecimalFormat("#,##0.####");
        StringBuilder sb = new StringBuilder("<html><b>Como o custo foi calculado</b><br>");
        sb.append("Valor dos produtos: ").append(d2.format(nz(it.valorTotal))).append("<br>");
        if (nz(it.valorIpi).signum() != 0) sb.append("+ IPI: ").append(d2.format(it.valorIpi)).append("<br>");
        if (nz(it.valorSt).signum() != 0) sb.append("+ ICMS ST: ").append(d2.format(it.valorSt)).append("<br>");
        if (nz(it.valorFrete).signum() != 0) sb.append("+ Frete: ").append(d2.format(it.valorFrete)).append("<br>");
        if (nz(it.valorSeguro).signum() != 0) sb.append("+ Seguro: ").append(d2.format(it.valorSeguro)).append("<br>");
        if (nz(it.valorOutros).signum() != 0) sb.append("+ Outras despesas: ").append(d2.format(it.valorOutros)).append("<br>");
        if (nz(it.valorDesconto).signum() != 0) sb.append("- Desconto: ").append(d2.format(it.valorDesconto)).append("<br>");
        sb.append("= Custo total: <b>").append(d2.format(it.custoTotal())).append("</b><br>");
        sb.append("÷ Qtd estoque: ").append(d4.format(it.quantidadeEstoque()))
                .append(" (").append(d4.format(nz(it.quantidade))).append(" ").append(it.unidade)
                .append(" × fator ").append(d4.format(nz(it.fator))).append(")<br>");
        sb.append("= Custo unitário: <b>").append(d2.format(it.custoUnitarioEstoque())).append("</b></html>");
        return sb.toString();
    }

    private static JTableHeader cabecalhoComDicas(JTable t, String[] dicas) {
        return new JTableHeader(t.getColumnModel()) {
            @Override public String getToolTipText(MouseEvent e) {
                int col = columnAtPoint(e.getPoint());
                if (col < 0) return null;
                int m = t.convertColumnIndexToModel(col);
                return m >= 0 && m < dicas.length ? dicas[m] : null;
            }

            /**
             * 1.14.0: a altura do cabeçalho segue o título MAIS ALTO (os de duas linhas, ex.: "Cód.<br>forn.").
             * Antes o Swing media só a primeira coluna ("Item", uma linha) e cortava a segunda linha dos outros.
             */
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                int alto = d.height;
                javax.swing.table.TableCellRenderer padrao = getDefaultRenderer();
                for (int i = 0; i < getColumnModel().getColumnCount(); i++) {
                    javax.swing.table.TableColumn c = getColumnModel().getColumn(i);
                    javax.swing.table.TableCellRenderer r = c.getHeaderRenderer() != null ? c.getHeaderRenderer() : padrao;
                    if (r == null) continue;
                    Component comp = r.getTableCellRendererComponent(t, c.getHeaderValue(), false, false, -1, i);
                    alto = Math.max(alto, comp.getPreferredSize().height);
                }
                int duasLinhas = getFontMetrics(getFont()).getHeight() * 2 + 8;
                return new Dimension(d.width, Math.max(alto, duasLinhas));
            }
        };
    }

    // =====================================================================
    // FORNECEDOR
    // =====================================================================
    private void verificarFornecedor() {
        if (nota == null) return;
        String cnpj = txtCnpj.getText().replaceAll("[^0-9]", "");
        try {
            String nome = fornRepo.buscarNome(cnpj);
            fornecedorCadastrado = nome != null;
            if (fornecedorCadastrado) {
                lblFornecedor.setText("<html><font color='#1a7f37'><b>Fornecedor cadastrado</b></font></html>");
                lblFornecedor.setToolTipText("No seu cadastro como: " + nome);
            } else {
                lblFornecedor.setText("<html><font color='#c00000'><b>Fornecedor NÃO cadastrado</b></font></html>");
                lblFornecedor.setToolTipText("Clique em 'Cadastrar fornecedor...' para cadastrar com os dados da nota");
            }
            btnCadFornecedor.setVisible(!fornecedorCadastrado);
        } catch (Exception e) {
            fornecedorCadastrado = true; // nao bloqueia a entrada da nota
            btnCadFornecedor.setVisible(false);
            lblFornecedor.setText("<html><font color='#888888'>Cadastro de fornecedores indisponível</font></html>");
            lblFornecedor.setToolTipText(causa(e));
        }
    }

    private DadosFornecedor dadosFornecedorAtual() {
        DadosFornecedor d = new DadosFornecedor();
        if (impostos != null) {
            DadosFornecedor x = impostos.emitente;
            d.fantasia = x.fantasia; d.ie = x.ie; d.crt = x.crt;
            d.endereco = x.endereco; d.numero = x.numero; d.complemento = x.complemento; d.bairro = x.bairro;
            d.codMunicipio = x.codMunicipio; d.cidade = x.cidade; d.uf = x.uf; d.cep = x.cep; d.telefone = x.telefone;
        } else if (nota != null && nota.ieFornecedor != null) {
            d.ie = nota.ieFornecedor;
        }
        d.cnpj = txtCnpj.getText().replaceAll("[^0-9]", "");   // o que esta na tela (pode ter sido corrigido)
        d.razaoSocial = txtFornecedor.getText().trim();
        return d;
    }

    private void cadastrarFornecedor() {
        if (nota == null) return;
        DialogoFornecedor d = new DialogoFornecedor(this, fornRepo, dadosFornecedorAtual());
        d.setVisible(true);
        if (d.isCadastrado()) verificarFornecedor();
    }

    // =====================================================================
    // IMPOSTOS
    // =====================================================================
    private static final String[][] QUADRO_IMPOSTOS = {
            {"Base de cálculo ICMS", "Valor do ICMS", "Base cálc. ICMS ST", "Valor do ICMS ST", "FCP ST",
                    "Tributos aprox.", "Total dos produtos"},
            {"Frete", "Seguro", "Desconto", "Outras despesas", "Valor do IPI", "PIS + COFINS", "TOTAL DA NOTA"}};

    private static String explicacaoImposto(String campo) {
        switch (campo) {
            case "Base de cálculo ICMS": return "Valor sobre o qual o fornecedor calculou o ICMS próprio dele.";
            case "Valor do ICMS": return "ICMS próprio do fornecedor. NÃO soma no total: já está embutido no preço. "
                    + "Empresa do Simples Nacional não aproveita esse crédito.";
            case "Base cálc. ICMS ST": return "Preço de venda ao consumidor estimado pela SEFAZ (com MVA), usado para calcular a ST.";
            case "Valor do ICMS ST": return "ICMS que o fornecedor cobrou ANTECIPADO por você (Substituição Tributária). "
                    + "SOMA no total da nota e entra no seu custo. Na venda desses itens você não paga ICMS de novo.";
            case "FCP ST": return "Fundo de Combate à Pobreza cobrado junto com a ST. Soma no total e no custo.";
            case "Tributos aprox.": return "Estimativa de impostos (Lei da Transparência). Apenas informativo.";
            case "Total dos produtos": return "Soma do V. Total de todos os itens, antes de impostos, frete e desconto.";
            case "Frete": return "Frete cobrado na nota. Soma no total e é distribuído no custo dos itens.";
            case "Seguro": return "Seguro cobrado na nota. Soma no total e no custo.";
            case "Desconto": return "Desconto concedido. Diminui o total e o custo.";
            case "Outras despesas": return "Outras despesas acessórias. Somam no total e no custo.";
            case "Valor do IPI": return "Imposto federal cobrado pela indústria/importador. Soma no total e entra no custo.";
            case "PIS + COFINS": return "PIS e COFINS do fornecedor. NÃO somam no total (já estão no preço).";
            case "TOTAL DA NOTA": return "Valor a pagar ao fornecedor. Veja a conferência logo abaixo.";
            default: return null;
        }
    }

    private JComponent criarPainelImpostos() {
        // Quadro compacto: rotulo pequeno a esquerda, valor em negrito a direita (2 linhas x 7)
        JPanel grade = new JPanel(new GridLayout(2, 7, 3, 2));
        for (String[] linha : QUADRO_IMPOSTOS) {
            for (String titulo : linha) {
                JPanel caixa = new JPanel(new BorderLayout(4, 0));
                caixa.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(new Color(200, 200, 200)),
                        BorderFactory.createEmptyBorder(0, 4, 0, 4)));
                JLabel t = new JLabel(rotuloCurtoImposto(titulo));
                t.setFont(t.getFont().deriveFont(Font.PLAIN, 10f));
                t.setForeground(new Color(90, 90, 90));
                JLabel v = new JLabel("-", SwingConstants.RIGHT);
                v.setFont(v.getFont().deriveFont(Font.BOLD, 12f));
                String dica = "<html><b>" + titulo + "</b><br>" + explicacaoImposto(titulo) + "</html>";
                caixa.setToolTipText(dica);
                t.setToolTipText(dica);
                v.setToolTipText(dica);
                if (titulo.equals("TOTAL DA NOTA")) {
                    caixa.setBackground(new Color(225, 238, 255));
                    t.setFont(t.getFont().deriveFont(Font.BOLD));
                    v.setFont(v.getFont().deriveFont(Font.BOLD, 13f));
                }
                caixa.add(t, BorderLayout.WEST);
                caixa.add(v, BorderLayout.CENTER);
                grade.add(caixa);
                camposImposto.put(titulo, v);
            }
        }
        grade.setToolTipText("Cálculo do imposto (passe o mouse em cada campo para entender)");
        lblConfereTotal.setFont(lblConfereTotal.getFont().deriveFont(11f));
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setBorder(BorderFactory.createEmptyBorder(2, 3, 0, 3));
        p.add(grade, BorderLayout.CENTER);
        p.add(lblConfereTotal, BorderLayout.SOUTH);
        return p;
    }

    /** Rotulo curto do quadro compacto (o titulo completo fica na dica). */
    private static String rotuloCurtoImposto(String titulo) {
        switch (titulo) {
            case "Base de cálculo ICMS": return "Base ICMS";
            case "Valor do ICMS": return "ICMS";
            case "Base cálc. ICMS ST": return "Base ST";
            case "Valor do ICMS ST": return "ICMS ST";
            case "Tributos aprox.": return "Trib. aprox.";
            case "Total dos produtos": return "Produtos";
            case "Outras despesas": return "Outras";
            case "Valor do IPI": return "IPI";
            case "PIS + COFINS": return "PIS+COFINS";
            case "TOTAL DA NOTA": return "TOTAL";
            default: return titulo;
        }
    }

    private void atualizarImpostos() {
        DecimalFormat df = new DecimalFormat("#,##0.00");
        for (JLabel l : camposImposto.values()) l.setText("-");
        if (nota == null) {
            lblConfereTotal.setText(" ");
            txtInfoAdic.setText("");
            return;
        }
        ImpostosNFe i = impostos;
        if (i != null) {
            valor("Base de cálculo ICMS", i.vBC);
            valor("Valor do ICMS", i.vICMS);
            valor("Base cálc. ICMS ST", i.vBCST);
            valor("Valor do ICMS ST", i.vST);
            valor("FCP ST", i.vFCPST);
            valor("Tributos aprox.", i.vTotTrib);
            valor("Total dos produtos", i.vProd);
            valor("Frete", i.vFrete);
            valor("Seguro", i.vSeg);
            valor("Desconto", i.vDesc);
            valor("Outras despesas", i.vOutro);
            valor("Valor do IPI", i.vIPI);
            valor("PIS + COFINS", i.vPIS.add(i.vCOFINS));
            valor("TOTAL DA NOTA", i.vNF);

            StringBuilder c = new StringBuilder("<html>Conferência: Produtos ").append(df.format(i.vProd));
            if (i.vDesc.signum() != 0) c.append(" - Desconto ").append(df.format(i.vDesc));
            if (i.vICMSDeson.signum() != 0) c.append(" - ICMS desonerado ").append(df.format(i.vICMSDeson));
            if (i.vST.signum() != 0) c.append(" + ICMS ST ").append(df.format(i.vST));
            if (i.vFCPST.signum() != 0) c.append(" + FCP ST ").append(df.format(i.vFCPST));
            if (i.vIPI.signum() != 0) c.append(" + IPI ").append(df.format(i.vIPI));
            if (i.vIPIDevol.signum() != 0) c.append(" + IPI devolvido ").append(df.format(i.vIPIDevol));
            if (i.vFrete.signum() != 0) c.append(" + Frete ").append(df.format(i.vFrete));
            if (i.vSeg.signum() != 0) c.append(" + Seguro ").append(df.format(i.vSeg));
            if (i.vOutro.signum() != 0) c.append(" + Outras ").append(df.format(i.vOutro));
            if (i.vII.signum() != 0) c.append(" + Imp. importação ").append(df.format(i.vII));
            BigDecimal calc = i.totalCalculado();
            c.append(" = <b>").append(df.format(calc)).append("</b> &nbsp; ");
            BigDecimal dif = calc.subtract(i.vNF).abs();
            if (dif.compareTo(new BigDecimal("0.05")) <= 0) {
                c.append("<font color='#1a7f37'><b>OK - confere com o total da nota</b></font>");
            } else {
                c.append("<font color='#c00000'><b>ATENÇÃO: diferença de R$ ").append(df.format(dif))
                        .append(" em relação ao total da nota</b></font>");
            }
            DadosFornecedor e = i.emitente;
            if (!e.descricaoRegime().isEmpty()) {
                c.append(" &nbsp; | &nbsp; Fornecedor: <b>").append(e.descricaoRegime()).append("</b>");
            }
            lblConfereTotal.setText(c.append("</html>").toString());
        } else {
            // PDF: apenas o que o leitor do DANFE conseguiu extrair
            valor("Total dos produtos", nota.valorProdutos);
            valor("Frete", nota.valorFrete);
            valor("Desconto", nota.valorDesconto);
            valor("Valor do IPI", nota.valorIpi);
            valor("Valor do ICMS ST", nota.valorSt);
            valor("TOTAL DA NOTA", nota.valorTotal);
            lblConfereTotal.setText("<html><font color='#888888'>Nota lida do PDF: os detalhes de impostos "
                    + "ficam completos apenas com o XML ou baixando da SEFAZ.</font></html>");
        }
        txtInfoAdic.setText(textoInformacoesAdicionais());
        txtInfoAdic.setCaretPosition(0);
    }

    private void valor(String campo, BigDecimal v) {
        JLabel l = camposImposto.get(campo);
        if (l != null && v != null) l.setText(new DecimalFormat("#,##0.00").format(v));
    }

    private String textoInformacoesAdicionais() {
        if (impostos == null) return "Disponível apenas para notas importadas por XML ou baixadas da SEFAZ.";
        ImpostosNFe i = impostos;
        DecimalFormat df = new DecimalFormat("#,##0.00");
        StringBuilder sb = new StringBuilder();
        sb.append("NATUREZA DA OPERAÇÃO: ").append(i.naturezaOperacao).append("\n");
        DadosFornecedor e = i.emitente;
        sb.append("FORNECEDOR: ").append(e.razaoSocial);
        if (!e.fantasia.isEmpty()) sb.append(" (").append(e.fantasia).append(")");
        sb.append("\n   CNPJ ").append(FornecedorRepository.formatarDocumento(e.cnpj)).append("  IE ").append(e.ie);
        if (!e.descricaoRegime().isEmpty()) sb.append("  Regime: ").append(e.descricaoRegime());
        sb.append("\n   ").append(e.endereco).append(", ").append(e.numero)
                .append(e.complemento.isEmpty() ? "" : " - " + e.complemento)
                .append(" - ").append(e.bairro).append(" - ").append(e.cidade).append("/").append(e.uf)
                .append("  CEP ").append(e.cep).append(e.telefone.isEmpty() ? "" : "  Fone " + e.telefone).append("\n\n");

        sb.append("DUPLICATAS (contas a pagar):\n");
        if (i.duplicatas.isEmpty()) {
            sb.append("   Nenhuma duplicata informada na nota (pagamento à vista ou combinado fora da nota).\n");
        } else {
            BigDecimal soma = BigDecimal.ZERO;
            for (ImpostosNFe.Duplicata d : i.duplicatas) {
                sb.append(String.format("   Parcela %-5s  vencimento %s   R$ %12s%n", d.numero, formatarData(d.vencimento), df.format(d.valor)));
                soma = soma.add(d.valor);
            }
            sb.append(String.format("   Total das parcelas:                  R$ %12s%n", df.format(soma)));
        }
        if (!i.infCpl.isEmpty()) sb.append("\nINFORMAÇÕES COMPLEMENTARES:\n").append(i.infCpl).append("\n");
        if (!i.infAdFisco.isEmpty()) sb.append("\nINFORMAÇÕES AO FISCO:\n").append(i.infAdFisco).append("\n");
        return sb.toString();
    }

    private static String formatarData(String iso) {
        return iso != null && iso.matches("\\d{4}-\\d{2}-\\d{2}")
                ? iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) : iso;
    }

    private static final String[] DICAS_IMPOSTOS = {
            "Número do item", "Descrição na nota", "Código de barras informado pelo fornecedor",
            "NCM: classificação fiscal do produto",
            "CFOP do fornecedor: 5405/6404 e parecidos = com ST; 5102/6102 = venda normal",
            "CST/CSOSN = situação do ICMS. Ex.: 00/102 = tributado normal; 10/201/202 = com ST nesta nota; "
                    + "60/500 = ST já cobrada antes; 40/41/300/400 = isento/não tributado. O 1º dígito é a origem (0 = nacional).",
            "Base do ICMS próprio do fornecedor", "Alíquota do ICMS próprio", "ICMS próprio (já embutido no preço)",
            "Base da Substituição Tributária", "MVA: margem que a SEFAZ presume para calcular a ST",
            "Alíquota usada na ST", "ICMS ST cobrado antecipado (soma no custo)", "FCP da ST (soma no custo)",
            "Alíquota do IPI", "IPI (soma no custo)", "Frete rateado neste item", "Seguro + outras despesas deste item",
            "Desconto deste item", "Custo total do item (produto + IPI + ST + frete - desconto)",
            "Custo de cada unidade do seu estoque"};

    private JComponent criarGridImpostos() {
        JTable t = new JTable(modeloImpostos);
        t.setTableHeader(cabecalhoComDicas(t, DICAS_IMPOSTOS));
        t.getTableHeader().setReorderingAllowed(false);
        t.setRowHeight(22);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] larg = {40, 280, 110, 75, 50, 80, 85, 60, 80, 85, 60, 70, 80, 65, 55, 75, 70, 85, 75, 95, 95};
        for (int k = 0; k < larg.length; k++) t.getColumnModel().getColumn(k).setPreferredWidth(larg[k]);
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int k = 6; k < larg.length; k++) t.getColumnModel().getColumn(k).setCellRenderer(dir);
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        p.add(new JLabel("<html><small>Passe o mouse nos títulos das colunas para ver o significado. "
                + "ICMS próprio e PIS/COFINS já estão no preço; IPI, ICMS ST, FCP ST e frete são somados ao custo.</small></html>"),
                BorderLayout.SOUTH);
        return p;
    }

    private JComponent criarCentro() {
        txtInfoAdic.setEditable(false);
        txtInfoAdic.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        txtInfoAdic.setLineWrap(true);
        txtInfoAdic.setWrapStyleWord(true);

        abasNota.addTab("Itens da nota", criarGrid());
        abasNota.addTab("Impostos por item", criarGridImpostos());
        abasNota.addTab("Fornecedor, duplicatas e informações", new JScrollPane(txtInfoAdic));
        abasNota.addTab("Avisos", new JScrollPane(txtAvisos));

        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        p.add(abasNota, BorderLayout.CENTER);
        return p;
    }

    private class ModeloImpostosItem extends AbstractTableModel {
        private final String[] colunas = {"Item", "Descrição", "EAN", "NCM", "CFOP", "CST/CSOSN", "Base ICMS", "% ICMS", "ICMS",
                "Base ST", "% MVA", "% ICMS ST", "ICMS ST", "FCP ST", "% IPI", "IPI", "Frete", "Seguro/Outras",
                "Desconto", "Custo total", "Custo unit."};
        private final DecimalFormat d2 = new DecimalFormat("#,##0.00");

        @Override public int getRowCount() { return nota == null ? 0 : nota.itens.size(); }
        @Override public int getColumnCount() { return colunas.length; }
        @Override public String getColumnName(int c) { return colunas[c]; }

        @Override public Object getValueAt(int r, int c) {
            ItemEntrada it = nota.itens.get(r);
            ImpostosNFe.Item im = impostos == null ? null : impostos.itens.get(it.numeroItem);
            if (c == 2) return it.ean;
            if (c == 3) return it.ncm;
            if (c == 4) return it.cfop;
            if (c > 4) c -= 3; // demais colunas seguem a numeracao original
            switch (c) {
                case 0: return it.numeroItem;
                case 1: return it.descricao;
                case 2: return im == null ? "" : im.descricaoCst();
                case 3: return im == null ? "" : fz(im.vBC);
                case 4: return im == null ? "" : pct(im.pICMS);
                case 5: return im == null ? "" : fz(im.vICMS);
                case 6: return im == null ? "" : fz(im.vBCST);
                case 7: return im == null ? "" : pct(im.pMVAST);
                case 8: return im == null ? "" : pct(im.pICMSST);
                case 9: return fz(nz(it.valorSt));
                case 10: return im == null ? "" : fz(im.vFCPST);
                case 11: return im == null ? "" : pct(im.pIPI);
                case 12: return fz(nz(it.valorIpi));
                case 13: return fz(nz(it.valorFrete));
                case 14: return fz(nz(it.valorSeguro).add(nz(it.valorOutros)));
                case 15: return fz(nz(it.valorDesconto));
                case 16: return d2.format(it.custoTotal());
                case 17: return d2.format(it.custoUnitarioEstoque());
                default: return "";
            }
        }

        /** Zero aparece vazio para a tabela ficar limpa. */
        private String fz(BigDecimal v) { return v == null || v.signum() == 0 ? "" : d2.format(v); }
        private String pct(BigDecimal v) { return v == null || v.signum() == 0 ? "" : d2.format(v) + "%"; }
    }

    // =====================================================================
    // SEFAZ
    // =====================================================================
    private void baixarDaSefaz() {
        if (comparador == null) { erro("Aguarde o carregamento dos produtos."); return; }

        DialogoBaixarSefaz d = new DialogoBaixarSefaz(this, txtChave.getText());
        d.setVisible(true);
        if (!d.isConfirmado()) return;

        final String chave = d.getChave();
        final boolean producao = d.isProducao();
        final String uf = d.getUF();
        final boolean incluirAuto = d.isIncluirAutomatico();
        final CertificadoA1Service cert = d.getCertificado();

        // 1.14.0: a loja (matriz ou filial cadastrada) é o interessado na consulta e o autor da Ciência
        final String cnpjLoja = d.getCnpjLoja();
        if (!LojasEmpresa.ehDaEmpresa(cnpjLoja)) {
            int op = JOptionPane.showConfirmDialog(this, "O CNPJ " + cnpjLoja + " não é deste computador nem de uma filial\n"
                            + "cadastrada em Cadastros > Empresas. Continuar mesmo assim?",
                    "Certificado", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<File, String>() {
            @Override protected File doInBackground() throws Exception {
                String ja = repo.notaJaImportadaPorChave(chave);
                if (ja != null) throw new Exception("Esta nota JÁ FOI IMPORTADA em " + ja + ".");

                // Ja baixada antes? Nao consulta a SEFAZ de novo (evita bloqueio por consumo indevido).
                File arquivo = new File(PASTA_XML_SEFAZ, chave + ".xml");
                if (arquivo.exists()) return arquivo;

                DistribuicaoDFeService dist = new DistribuicaoDFeService(cert, producao, uf, cnpjLoja);
                publish("Consultando a nota na SEFAZ...");
                DistribuicaoDFeService.Retorno r = dist.consultarPorChave(chave);
                verificarConsumoIndevido(r);
                DistribuicaoDFeService.DocumentoDFe doc = r.notaCompleta();

                if (doc == null) {
                    publish("XML completo ainda não liberado. Enviando Ciência da Operação...");
                    ManifestacaoDestinatarioService man = new ManifestacaoDestinatarioService(cert, producao, cnpjLoja);
                    ManifestacaoDestinatarioService.Resultado m = man.cienciaDaOperacao(chave);
                    if (!m.sucesso) {
                        throw new Exception("A SEFAZ não aceitou a Ciência da Operação:\n" + m.cStat + " - " + m.xMotivo
                                + "\n\n(Resposta da consulta: " + r.cStat + " - " + r.xMotivo + ")");
                    }
                    for (int t = 1; t <= TENTATIVAS_APOS_CIENCIA && doc == null; t++) {
                        publish("Ciência registrada. Aguardando a SEFAZ liberar o XML (" + t + "/" + TENTATIVAS_APOS_CIENCIA + ")...");
                        Thread.sleep(ESPERA_ENTRE_TENTATIVAS_MS);
                        r = dist.consultarPorChave(chave);
                        verificarConsumoIndevido(r);
                        doc = r.notaCompleta();
                    }
                    if (doc == null) {
                        throw new Exception("A Ciência foi registrada, mas a SEFAZ ainda não liberou o XML completo ("
                                + r.cStat + " - " + r.xMotivo + ").\nTente de novo em alguns minutos.");
                    }
                }

                if (!PASTA_XML_SEFAZ.exists()) PASTA_XML_SEFAZ.mkdirs();
                Files.write(arquivo.toPath(), doc.xml.getBytes(StandardCharsets.UTF_8));
                return arquivo;
            }

            @Override protected void process(List<String> msgs) {
                lblStatus.setText(msgs.get(msgs.size() - 1));
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    File arq = get();
                    lblStatus.setText("XML obtido: " + arq.getName());
                    processarArquivo(arq, true, incluirAuto);
                } catch (Exception e) {
                    lblStatus.setText("Falha ao obter a nota na SEFAZ.");
                    erro(causa(e));
                }
            }
        }.execute();
    }

    private static void verificarConsumoIndevido(DistribuicaoDFeService.Retorno r) throws Exception {
        if (r.consumoIndevido()) {
            throw new Exception("A SEFAZ bloqueou as consultas temporariamente (656 - consumo indevido).\n"
                    + "Aguarde cerca de 1 hora antes de tentar de novo.");
        }
    }

    /** null = pode incluir sozinha; senao, o motivo para exigir conferencia. */
    private String motivoSemInclusaoAutomatica() {
        if (nota == null || nota.itens.isEmpty()) return "nota sem itens.";
        if (!nota.avisos.isEmpty()) return "há avisos na nota (veja a aba Avisos).";
        int pendentes = 0;
        for (ItemEntrada it : nota.itens) {
            boolean ok = it.acao == ItemEntrada.Acao.VINCULAR && it.produto != null
                    && !"SUGESTAO".equals(it.origemVinculo)
                    && it.fator != null && it.fator.signum() > 0 && it.quantidade.signum() > 0;
            if (!ok) pendentes++;
        }
        return pendentes == 0 ? null : pendentes + " item(ns) não verde(s) - confira e clique em INCLUIR NOTA.";
    }

    private void erro(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Entrada de NF", JOptionPane.ERROR_MESSAGE);
    }

    private static String causa(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && (t instanceof java.util.concurrent.ExecutionException
                || t instanceof java.lang.reflect.InvocationTargetException)) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    // =====================================================================
    // MODELO DA GRID
    // =====================================================================
    /** Colunas editaveis da grade de itens (metodo fora da classe interna: compativel com Java 8). */
    private static boolean colunaEditavel(int c) {
        return c == ModeloItens.COL_FATOR || c == ModeloItens.COL_ACAO || c == ModeloItens.COL_AUMENTO
                || c == ModeloItens.COL_PRECO || c == ModeloItens.COL_ATUALIZA;
    }

    private class ModeloItens extends AbstractTableModel {
        static final int COL_ITEM = 0, COL_COD = 1, COL_DESC = 2, COL_PROD = 3, COL_PARECIDO = 4, COL_ORIGEM = 5,
                COL_ACAO = 6, COL_UN = 7, COL_QTD = 8, COL_FATOR = 9, COL_EST_ATUAL = 10, COL_ENTRADA = 11,
                COL_EST_FINAL = 12, COL_VALOR = 13, COL_IMPOSTOS = 14, COL_CUSTO = 15, COL_CUSTO_ANT = 16,
                COL_PRECO_ATUAL = 17, COL_AUMENTO = 18, COL_PRECO = 19, COL_CARTAO = 20, COL_ATUALIZA = 21;
        private final String[] colunas = {"Item", "Cód. Forn.", "Descrição na nota", "Produto na base", "Parecido",
                "Origem", "Ação", "Un", "Qtd", "Fator", "Est. atual", "Entrada", "Est. final", "Valor prod.",
                "Impostos", "CUSTO", "Custo ant.", "Preço atual", "Aumento %", "PREÇO VENDA", "Preço cartão", "Atualiza"};
        private final DecimalFormat d2 = new DecimalFormat("#,##0.00");
        private final DecimalFormat d4 = new DecimalFormat("#,##0.####");

        private List<ItemEntrada> itens() { return nota == null ? Collections.emptyList() : nota.itens; }

        @Override public int getRowCount() { return itens().size(); }
        @Override public int getColumnCount() { return colunas.length; }
        @Override public String getColumnName(int c) { return colunas[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == COL_ATUALIZA ? Boolean.class : Object.class; }

        @Override public boolean isCellEditable(int r, int c) {
            ItemEntrada it = itens().get(r);
            if (c == COL_FATOR || c == COL_ACAO) return true;
            if (it.acao == ItemEntrada.Acao.IGNORAR) return false;
            if (c == COL_AUMENTO || c == COL_PRECO) return true;
            return c == COL_ATUALIZA && it.acao == ItemEntrada.Acao.VINCULAR;
        }

        @Override public Object getValueAt(int r, int c) {
            ItemEntrada it = itens().get(r);
            boolean ign = it.acao == ItemEntrada.Acao.IGNORAR;
            switch (c) {
                case COL_ITEM: return it.numeroItem;
                case COL_COD: return it.codigoFornecedor;
                case COL_DESC: return it.descricao;
                case COL_PROD: return it.acao == ItemEntrada.Acao.CADASTRAR ? "(será cadastrado)"
                        : ign ? ""
                        : it.produto == null ? ">> duplo clique para escolher o produto" : it.produto.toString();
                case COL_PARECIDO: return it.produto == null || it.acao != ItemEntrada.Acao.VINCULAR ? ""
                        : Math.round(it.similaridade * 100) + "%";
                case COL_ORIGEM: return it.acao == ItemEntrada.Acao.VINCULAR ? textoOrigem(it.origemVinculo) : "";
                case COL_ACAO: return it.acao;
                case COL_UN: return it.unidade;
                case COL_QTD: return d4.format(nz(it.quantidade));
                case COL_FATOR: return d4.format(nz(it.fator));
                case COL_EST_ATUAL: return ign ? "" : d4.format(estoqueAtual(it));
                case COL_ENTRADA: return ign ? "" : "+" + d4.format(it.quantidadeEstoque());
                case COL_EST_FINAL: return ign ? "" : d4.format(estoqueAtual(it).add(it.quantidadeEstoque()));
                case COL_VALOR: return ign ? "" : d2.format(valorProdutoUnit(it));
                case COL_IMPOSTOS: return ign ? "" : d2.format(custoItem(it).subtract(valorProdutoUnit(it)));
                case COL_CUSTO: return ign ? "" : d2.format(custoItem(it));
                case COL_CUSTO_ANT: return it.acao != ItemEntrada.Acao.VINCULAR || it.produto == null
                        || it.produto.custo == null ? "" : d2.format(it.produto.custo);
                case COL_PRECO_ATUAL: {
                    EntradaRepository.Precos pa = precoAtual(it);
                    if (it.acao == ItemEntrada.Acao.CADASTRAR) return "(novo)";
                    return pa == null ? "" : d2.format(pa.preco);
                }
                case COL_AUMENTO: return ign ? "" : d2.format(aumentoEfetivo(it)) + "%";
                case COL_PRECO: return ign ? "" : d2.format(precoVenda(it));
                case COL_CARTAO: return ign ? "" : d2.format(precoCartao(it));
                case COL_ATUALIZA: return atualizaPreco(it);
                default: return "";
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            ItemEntrada it = itens().get(r);
            if (c == COL_FATOR) {
                BigDecimal f = parseBR(v, null);
                if (f != null && f.signum() > 0) it.fator = f;
            } else if (c == COL_ACAO && v instanceof ItemEntrada.Acao) {
                it.acao = (ItemEntrada.Acao) v;
                if (it.acao == ItemEntrada.Acao.VINCULAR && it.produto == null) {
                    SwingUtilities.invokeLater(ModuloEntradaNF.this::vincularManual);
                }
            } else if (c == COL_AUMENTO) {
                BigDecimal a = parseBR(v, null);
                if (a != null) {
                    PrecoItem p = precoItem(it);
                    p.aumento = a;
                    p.precoManual = null;
                }
            } else if (c == COL_PRECO) {
                BigDecimal pv = parseBR(v, null);
                if (pv != null && pv.signum() > 0) precoItem(it).precoManual = pv.setScale(2, RoundingMode.HALF_UP);
            } else if (c == COL_ATUALIZA) {
                precoItem(it).atualizar = Boolean.TRUE.equals(v);
            }
            fireTableRowsUpdated(r, r);
            atualizarTotais();
        }
    }

    private static final Color VERDE = new Color(220, 245, 220);
    private static final Color AMARELO = new Color(255, 245, 190);
    private static final Color LARANJA = new Color(255, 225, 200);
    private static final Color CINZA = new Color(225, 225, 225);

    private static final Color AZUL = new Color(0, 80, 180);
    private static final Color VERMELHO = new Color(200, 0, 0);

    private class Renderizador extends DefaultTableCellRenderer {

        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            ItemEntrada it = nota.itens.get(t.convertRowIndexToModel(r));
            int m = t.convertColumnIndexToModel(c);
            if (!sel) {
                if (it.acao == ItemEntrada.Acao.IGNORAR) setBackground(CINZA);
                else if (it.acao == ItemEntrada.Acao.CADASTRAR) setBackground(LARANJA);
                else if (it.produto == null || "SUGESTAO".equals(it.origemVinculo)) setBackground(AMARELO);
                else setBackground(VERDE);
                setForeground(Color.BLACK);
            }
            boolean numero = m == ModeloItens.COL_PARECIDO || (m >= ModeloItens.COL_QTD && m <= ModeloItens.COL_CARTAO);
            setHorizontalAlignment(numero ? SwingConstants.RIGHT : SwingConstants.LEFT);

            boolean negrito = m == ModeloItens.COL_FATOR || m == ModeloItens.COL_AUMENTO || m == ModeloItens.COL_PRECO
                    || m == ModeloItens.COL_CUSTO || m == ModeloItens.COL_EST_FINAL;
            setFont(getFont().deriveFont(negrito ? Font.BOLD : Font.PLAIN));

            String dica = null;
            boolean ign = it.acao == ItemEntrada.Acao.IGNORAR;
            switch (m) {
                case ModeloItens.COL_DESC:
                    dica = "<html>" + it.descricao + "<br>EAN: " + it.ean + " &nbsp; NCM: " + it.ncm
                            + " &nbsp; CFOP: " + it.cfop
                            + "<br>Cód. fornecedor: <b>" + it.codigoFornecedor + "</b>"
                            + (it.acao == ItemEntrada.Acao.VINCULAR && it.produto != null
                               ? " &nbsp; Origem: <b>" + textoOrigem(it.origemVinculo) + "</b> &nbsp; Parecido: <b>"
                                 + Math.round(it.similaridade * 100) + "%</b>" : "")
                            + "</html>";
                    break;
                case ModeloItens.COL_PROD:
                    dica = v == null || String.valueOf(v).isEmpty() ? null
                            : "<html>" + String.valueOf(v).replace("<", "&lt;")
                              + (it.acao == ItemEntrada.Acao.IGNORAR ? ""
                                 : "<br><i>Duplo clique (ou botão direito) para trocar o produto / fazer novo vínculo.</i>") + "</html>";
                    if (!sel && it.produto == null && it.acao == ItemEntrada.Acao.VINCULAR) setForeground(new Color(150, 90, 0));
                    break;
                case ModeloItens.COL_IMPOSTOS:
                case ModeloItens.COL_CUSTO:
                    if (!ign) {
                        dica = explicarCusto(it);
                        if (it.acao == ItemEntrada.Acao.VINCULAR && it.produto != null && it.produto.custo != null) {
                            dica = dica.replace("</html>", "<br>Custo anterior no cadastro: <b>"
                                    + new DecimalFormat("#,##0.00").format(it.produto.custo) + "</b></html>");
                        }
                    }
                    break;
                case ModeloItens.COL_PRECO_ATUAL: {
                    EntradaRepository.Precos pa = precoAtual(it);
                    if (pa != null) {
                        DecimalFormat d2 = new DecimalFormat("#,##0.00");
                        dica = "<html>No cadastro hoje:<br>Preço: <b>" + d2.format(pa.preco) + "</b><br>Preço cartão: <b>"
                                + d2.format(pa.precoMargem) + "</b><br>Margem: <b>" + d2.format(pa.margem) + "%</b></html>";
                    }
                    break;
                }
                case ModeloItens.COL_PRECO:
                case ModeloItens.COL_CARTAO:
                case ModeloItens.COL_AUMENTO:
                    if (ign) break;
                    if (!sel) {
                        if (!atualizaPreco(it)) setForeground(Color.GRAY);
                        else if (m != ModeloItens.COL_CARTAO && precoVenda(it).compareTo(custoItem(it)) < 0) setForeground(VERMELHO);
                        else if (m != ModeloItens.COL_CARTAO && precoItem(it).precoManual != null) setForeground(AZUL);
                    }
                    dica = explicarPreco(it);
                    break;
                default:
                    break;
            }
            setToolTipText(dica);
            return this;
        }
    }

    private String explicarPreco(ItemEntrada it) {
        DecimalFormat d2 = new DecimalFormat("#,##0.00");
        PrecoItem p = precoItem(it);
        StringBuilder sb = new StringBuilder("<html><b>Preço de venda</b><br>");
        sb.append("Custo: ").append(d2.format(custoItem(it))).append("<br>");
        if (p.precoManual == null) {
            sb.append("× (1 + ").append(d2.format(p.aumento)).append("%) = <b>").append(d2.format(precoVenda(it))).append("</b><br>");
        } else {
            sb.append("Preço digitado: <b>").append(d2.format(p.precoManual)).append("</b> (aumento de ")
                    .append(d2.format(aumentoEfetivo(it))).append("% sobre o custo)<br>");
        }
        sb.append("Cartão: ").append(d2.format(precoVenda(it))).append(" × (1 + ").append(d2.format(acrescimoCartao()))
                .append("%) = <b>").append(d2.format(precoCartao(it))).append("</b>");
        EntradaRepository.Precos pa = precoAtual(it);
        if (pa != null && pa.preco.signum() > 0) {
            BigDecimal dif = precoVenda(it).subtract(pa.preco).divide(pa.preco, 6, RoundingMode.HALF_UP).multiply(CEM);
            sb.append("<br><br>Preço atual: ").append(d2.format(pa.preco)).append(" → novo: ").append(d2.format(precoVenda(it)))
                    .append(" (").append(dif.signum() >= 0 ? "+" : "").append(new DecimalFormat("#,##0.0").format(dif)).append("%)");
        }
        if (!atualizaPreco(it)) sb.append("<br><br><i>Não será gravado (Atualiza desmarcado)</i>");
        return sb.append("</html>").toString();
    }
}
