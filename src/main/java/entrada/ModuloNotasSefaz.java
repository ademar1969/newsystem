package entrada;

import servico.CertificadoA1Service;
import servico.CertificadoSessao;
import servico.DistribuicaoDFeService;
import servico.ManifestacaoDestinatarioService;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/**
 * ============================================================================
 *  NOTAS DA SEFAZ - NF-e emitidas para o CNPJ da loja
 * ============================================================================
 *  1. "Consultar SEFAZ" (F5): busca na SEFAZ (Distribuição DF-e) todas as NF-e emitidas
 *     para o CNPJ da loja nos últimos 90 dias, com o certificado digital A1;
 *  2. "Ciência da Operação" (F6): libera o XML completo das notas selecionadas;
 *  3. "Integrar na Entrada" (Enter): manda o XML completo para o módulo Entrada de NF-e,
 *     com todos os dados (fornecedor, itens, impostos) para conferência e INCLUIR NOTA;
 *  4. "Importar XML" (F7): NF-e ou NFC-e recebida por e-mail/arquivo. A NFC-e (modelo 65)
 *     NÃO é distribuída pela SEFAZ para o comprador, por isso entra só por arquivo.
 *
 *  Segurança:
 *   - aberto somente com a senha de um administrador (menu principal);
 *   - a senha do certificado fica só na memória (servico.CertificadoSessao), nunca em disco;
 *   - o certificado só consulta CNPJs da mesma raiz (matriz/filiais);
 *   - comunicação com TLS mútuo (certificado do cliente) - servico.SefazHttp;
 *   - XML lido com proteção contra XXE e com a ASSINATURA DIGITAL conferida: XML alterado
 *     ou sem assinatura só entra com nova senha de administrador;
 *   - limites da SEFAZ respeitados (1 hora após 137/656, 20 consultas por chave/hora,
 *     um terminal por vez) para o CNPJ não ser bloqueado;
 *   - toda ação fica registrada na tabela sefaz_dfe_log (usuário e administrador).
 * ============================================================================
 */
public class ModuloNotasSefaz extends JFrame {

    private static final Preferences PREFS = Preferences.userNodeForPackage(DialogoBaixarSefaz.class);
    private static final File PASTA_XML = new File("xmls_baixados");
    private static final long TAMANHO_MAXIMO_XML = 5L * 1024 * 1024;

    private static final Color AZUL_ESCURO = new Color(10, 42, 74);
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color FUNDO = new Color(245, 247, 250);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(180, 40, 40);
    private static final Color LARANJA = new Color(196, 90, 10);
    private static final Font F_LABEL = new Font("SansSerif", Font.BOLD, 12);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM HH:mm");
    private static final DecimalFormat MOEDA =
            new DecimalFormat("#,##0.00", new java.text.DecimalFormatSymbols(new java.util.Locale("pt", "BR")));

    private static final String[] SITUACOES = {"Pendentes de entrada no estoque", "Todas", "Sem XML completo",
            "Com XML completo", "Já integradas no estoque", "Canceladas / denegadas"};
    private static final String[] SITUACOES_COD = {"PENDENTES", "TODAS", "SEM_XML", "COM_XML", "INTEGRADAS", "CANCELADAS"};

    private final String usuario;
    private final String autorizadoPor;
    private final Consumer<File> aoIntegrar;
    private final NotasSefazRepository repo = new NotasSefazRepository();

    // ---- certificado / loja
    private final JLabel lblCertificado = new JLabel();
    private final JTextField txtCnpjLoja = new JTextField(15);
    private final JComboBox<String> cbAmbiente = new JComboBox<>(new String[]{"Produção", "Homologação"});
    private final JTextField txtUF = new JTextField(3);
    private final JLabel lblFila = new JLabel(" ");

    // ---- filtros
    private final JTextField txtDe = new JTextField(9);
    private final JTextField txtAte = new JTextField(9);
    private final JComboBox<String> cbSituacao = new JComboBox<>(SITUACOES);
    private final JTextField txtBusca = new JTextField(22);

    // ---- grade
    private final ModeloNotas modelo = new ModeloNotas();
    private final JTable tabela = new JTable(modelo);
    private final JLabel lblTotais = new JLabel(" ");
    private final JLabel lblStatus = new JLabel(" ");
    private final JProgressBar barra = new JProgressBar(0, 100);
    private javax.swing.Timer relogio;
    private long inicioProcesso;
    private String etapa = "";
    private final List<JComponent> botoesSefaz = new ArrayList<>();
    private boolean ocupado = false;

    /**
     * @param usuario       usuário logado
     * @param autorizadoPor administrador que liberou o módulo (auditoria)
     * @param aoIntegrar    recebe o XML para abrir na Entrada de NF-e (null = abre a Entrada em janela própria)
     */
    public ModuloNotasSefaz(String usuario, String autorizadoPor, Consumer<File> aoIntegrar) {
        super("Notas da SEFAZ - NF-e emitidas para a loja");
        this.usuario = usuario == null ? "" : usuario;
        this.autorizadoPor = autorizadoPor == null ? "" : autorizadoPor;
        this.aoIntegrar = aoIntegrar;
        ConfigEntrada.carregar();

        Rectangle util = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1366, util.width), Math.min(780, util.height));
        setMinimumSize(new Dimension(Math.min(980, util.width), Math.min(560, util.height)));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(criarTopo(), BorderLayout.NORTH);
        JPanel centro = new JPanel(new BorderLayout(6, 6));
        centro.setBackground(FUNDO);
        centro.setBorder(new EmptyBorder(6, 8, 6, 8));
        JPanel norte = new JPanel(new BorderLayout(0, 4));
        norte.setOpaque(false);
        norte.add(criarPainelCertificado(), BorderLayout.NORTH);
        norte.add(criarFiltros(), BorderLayout.SOUTH);
        centro.add(norte, BorderLayout.NORTH);
        centro.add(criarGrade(), BorderLayout.CENTER);
        centro.add(criarRodape(), BorderLayout.SOUTH);
        add(centro, BorderLayout.CENTER);

        carregarPreferencias();
        configurarAtalhos();
        carregarCertificadoDaLoja(false);   // 1.14.0: certificado e senha do cadastro, sem perguntar
        SwingUtilities.invokeLater(() -> { atualizarFila(); listar(); });
    }

    // =========================================================================
    // TELA
    // =========================================================================
    private JComponent criarTopo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(AZUL_ESCURO);
        p.setBorder(new EmptyBorder(8, 15, 8, 15));
        JLabel t = new JLabel("NOTAS DA SEFAZ");
        t.setFont(new Font("SansSerif", Font.BOLD, 17));
        t.setForeground(Color.WHITE);
        t.setBorder(new EmptyBorder(0, 0, 0, 20));
        JLabel d = new JLabel("F5 Consultar SEFAZ  •  F6 Ciência  •  Enter Integrar na Entrada  •  F7 Importar XML (NF-e / NFC-e)  •  Esc Fechar");
        d.setFont(new Font("SansSerif", Font.ITALIC, 12));
        d.setForeground(new Color(200, 210, 225));
        d.setHorizontalAlignment(SwingConstants.RIGHT);
        d.setMinimumSize(new Dimension(0, 0));
        p.add(t, BorderLayout.WEST);
        p.add(d, BorderLayout.CENTER);
        return p;
    }

    private JComponent criarPainelCertificado() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBackground(FUNDO);
        p.setBorder(borda(" CERTIFICADO DIGITAL E LOJA "));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 5, 2, 5);
        g.anchor = GridBagConstraints.WEST;

        JButton bCert = botao("Certificado A1...", AZUL);
        bCert.addActionListener(e -> escolherCertificado());
        lblCertificado.setFont(new Font("SansSerif", Font.PLAIN, 12));
        // tamanhos mínimos: em tela menor (1024) o layout não pode "sumir" com os campos
        lblCertificado.setMinimumSize(new Dimension(120, 20));
        txtCnpjLoja.setMinimumSize(txtCnpjLoja.getPreferredSize());
        txtUF.setMinimumSize(txtUF.getPreferredSize());

        g.gridx = 0; g.gridy = 0; p.add(bCert, g);
        g.gridx = 1; g.gridwidth = 7; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(lblCertificado, g);
        g.gridwidth = 1; g.weightx = 0; g.fill = GridBagConstraints.NONE;

        txtCnpjLoja.setToolTipText("CNPJ da loja (destinatário das notas). Pode ser filial com a mesma raiz do certificado.");
        txtUF.setToolTipText("Código IBGE da UF da loja (ex.: 35 = SP)");
        g.gridy = 1;
        g.gridx = 0; p.add(rotulo("CNPJ da loja:"), g);
        JPanel pLoja = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        pLoja.setOpaque(false);
        pLoja.add(txtCnpjLoja);
        JButton bLojas = new JButton("Lojas ▾");
        bLojas.setMargin(new Insets(1, 4, 1, 4));
        bLojas.setToolTipText("Matriz e filiais cadastradas em Cadastros > Empresas (cada uma com o seu certificado)");
        bLojas.addActionListener(e -> escolherLoja(bLojas));
        pLoja.add(bLojas);
        g.gridx = 1; p.add(pLoja, g);
        g.gridx = 2; p.add(rotulo("Ambiente:"), g);
        g.gridx = 3; p.add(cbAmbiente, g);
        g.gridx = 4; p.add(rotulo("UF (IBGE):"), g);
        g.gridx = 5; p.add(txtUF, g);
        lblFila.setFont(new Font("SansSerif", Font.PLAIN, 12));
        lblFila.setForeground(new Color(70, 80, 95));
        lblFila.setMinimumSize(new Dimension(80, 20));
        g.gridx = 6; g.weightx = 1; g.gridwidth = 2;
        p.add(Box.createHorizontalGlue(), g);
        // situação da fila da SEFAZ numa linha própria (não corta em tela menor)
        g.gridx = 0; g.gridy = 2; g.gridwidth = 8; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(lblFila, g);

        cbAmbiente.addActionListener(e -> { salvarPreferencias(); atualizarFila(); listar(); });
        txtCnpjLoja.addActionListener(e -> trocarLoja());
        return p;
    }

    /** 1.14.0: lista a matriz e as filiais cadastradas para escolher a loja. */
    private void escolherLoja(JComponent origem) {
        JPopupMenu m = new JPopupMenu();
        for (LojasEmpresa.Loja l : LojasEmpresa.listar()) {
            JMenuItem it = new JMenuItem(l.rotulo() + (l.temCertificado() ? "" : "  (sem certificado próprio)"));
            it.addActionListener(e -> { txtCnpjLoja.setText(l.cnpj); trocarLoja(); });
            m.add(it);
        }
        if (m.getComponentCount() == 0) m.add(new JMenuItem("Nenhuma loja cadastrada (Cadastros > Empresas)")).setEnabled(false);
        m.show(origem, 0, origem.getHeight());
    }

    private void trocarLoja() {
        salvarPreferencias();
        carregarCertificadoDaLoja(false);
        atualizarFila();
        listar();
    }

    /**
     * 1.14.0: o certificado da loja (matriz ou filial) vem do cadastro com a senha salva.
     * @param podePerguntar true = se não houver certificado cadastrado ou ele falhar, pede o arquivo e a senha.
     */
    private boolean carregarCertificadoDaLoja(boolean podePerguntar) {
        String loja = cnpjLoja();
        boolean ok;
        if (loja.length() != 14) {
            ok = CertificadoSessao.isCarregado();
        } else {
            ok = LojasEmpresa.certificado(this, LojasEmpresa.porCnpjOuAvulsa(loja), podePerguntar) != null;
        }
        atualizarCertificado();
        return ok;
    }

    private JComponent criarFiltros() {
        // esquerda: período e situação; o campo de busca ocupa o resto e encolhe em tela menor
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setBackground(FUNDO);
        p.setBorder(borda(" FILTROS "));
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        esq.setOpaque(false);
        JPanel dir = new JPanel(new BorderLayout(6, 0));
        dir.setOpaque(false);
        dir.setBorder(new EmptyBorder(3, 0, 3, 4));
        Calendar c = Calendar.getInstance();
        txtAte.setText(DATA.format(c.getTime()));
        c.add(Calendar.DAY_OF_MONTH, -90);
        txtDe.setText(DATA.format(c.getTime()));
        esq.add(rotulo("Emissão de:"));
        esq.add(txtDe);
        esq.add(rotulo("até:"));
        esq.add(txtAte);
        esq.add(rotulo("Situação:"));
        esq.add(cbSituacao);
        JLabel lBusca = rotulo("Buscar:");
        txtBusca.setToolTipText("Fornecedor, CNPJ, número da nota ou parte da chave de acesso");
        lBusca.setToolTipText(txtBusca.getToolTipText());
        JButton bFiltrar = botao("Filtrar", Color.GRAY);
        bFiltrar.addActionListener(e -> listar());
        dir.add(lBusca, BorderLayout.WEST);
        dir.add(txtBusca, BorderLayout.CENTER);
        dir.add(bFiltrar, BorderLayout.EAST);
        p.add(esq, BorderLayout.WEST);
        p.add(dir, BorderLayout.CENTER);
        txtBusca.addActionListener(e -> listar());
        cbSituacao.addActionListener(e -> listar());
        return p;
    }

    private JComponent criarGrade() {
        tabela.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tabela.setRowHeight(23);
        tabela.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        tabela.getTableHeader().setReorderingAllowed(false);
        tabela.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tabela.setAutoCreateRowSorter(true);
        Render render = new Render();
        // datas e números também passam pelo mesmo desenho (cores da linha, formato brasileiro)
        tabela.setDefaultRenderer(Object.class, render);
        tabela.setDefaultRenderer(Number.class, render);
        tabela.setDefaultRenderer(Date.class, render);
        int[] w = {78, 62, 38, 52, 250, 132, 88, 102, 160, 68, 98, 122, 190};
        for (int i = 0; i < w.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) duploClique(); }
        });
        tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "integrar");
        tabela.getActionMap().put("integrar", acao(this::integrarSelecionada));

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBackground(FUNDO);
        p.setBorder(borda(" NOTAS EMITIDAS PARA A LOJA (duplo clique = baixar o XML e abrir os itens na Entrada • Ctrl/Shift = várias) "));
        p.add(new JScrollPane(tabela), BorderLayout.CENTER);
        lblTotais.setFont(F_LABEL);
        lblTotais.setForeground(AZUL_ESCURO);
        p.add(lblTotais, BorderLayout.SOUTH);
        return p;
    }

    private JComponent criarRodape() {
        JPanel bot = new JPanel(new GridLayout(2, 1, 0, 2));
        bot.setBackground(FUNDO);
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        l1.setOpaque(false);
        l2.setOpaque(false);

        JButton bConsultar = botao("Consultar SEFAZ (F5)", AZUL);
        JButton bCiencia = botao("Ciência da Operação (F6)", AZUL);
        JButton bManifestar = botao("Manifestar...", AZUL);
        JButton bBaixar = botao("Baixar XML completo", AZUL);
        JButton bChave = botao("Buscar pela chave (F8)", new Color(0, 105, 120));
        bChave.setToolTipText("Digite ou leia no leitor de código de barras a chave do DANFE: "
                + "o sistema consulta a SEFAZ, libera o XML e manda a nota para a Entrada de NF-e.");
        JButton bVer = botao("Detalhes / Salvar XML", Color.GRAY);
        JButton bImportar = botao("Importar XML - NF-e / NFC-e (F7)", new Color(90, 60, 140));
        JButton bIntegrar = botao("INTEGRAR NA ENTRADA DE NF-e (Enter)", VERDE);
        JButton bFechar = botao("Fechar (Esc)", Color.GRAY);
        bIntegrar.setFont(new Font("SansSerif", Font.BOLD, 13));

        bConsultar.addActionListener(e -> consultarSefaz());
        bCiencia.addActionListener(e -> manifestarSelecionadas(ManifestacaoDestinatarioService.CIENCIA));
        bManifestar.addActionListener(e -> menuManifestar(bManifestar));
        bBaixar.addActionListener(e -> baixarXmlSelecionadas());
        bChave.addActionListener(e -> buscarPorChave());
        bVer.addActionListener(e -> verDetalhes());
        bImportar.addActionListener(e -> importarArquivo());
        bIntegrar.addActionListener(e -> integrarSelecionada());
        bFechar.addActionListener(e -> fechar());
        for (JButton b : new JButton[]{bConsultar, bChave, bCiencia, bManifestar, bBaixar}) botoesSefaz.add(b);
        botoesSefaz.add(bIntegrar);
        botoesSefaz.add(bImportar);

        lblStatus.setFont(new Font("SansSerif", Font.ITALIC, 12));
        lblStatus.setForeground(new Color(70, 80, 95));
        JPanel status = new JPanel(new BorderLayout(0, 2));
        status.setOpaque(false);
        status.add(lblStatus, BorderLayout.CENTER);
        // 1.14.0: barra de processamento (aparece só enquanto a SEFAZ / a leitura dos arquivos está trabalhando)
        barra.setStringPainted(true);
        barra.setFont(new Font("SansSerif", Font.BOLD, 12));
        barra.setForeground(new Color(28, 122, 88));
        barra.setPreferredSize(new Dimension(100, 22));
        barra.setVisible(false);
        status.add(barra, BorderLayout.SOUTH);

        for (JButton b : new JButton[]{bConsultar, bChave, bCiencia, bManifestar, bBaixar}) l1.add(b);
        for (JButton b : new JButton[]{bVer, bImportar, bIntegrar, bFechar}) l2.add(b);
        bot.add(l1);
        bot.add(l2);

        JPanel p = new JPanel(new BorderLayout(4, 2));
        p.setOpaque(false);
        p.add(status, BorderLayout.NORTH);
        p.add(bot, BorderLayout.CENTER);
        return p;
    }

    private void configurarAtalhos() {
        JRootPane r = getRootPane();
        atalho(r, KeyEvent.VK_F5, this::consultarSefaz);
        atalho(r, KeyEvent.VK_F6, () -> manifestarSelecionadas(ManifestacaoDestinatarioService.CIENCIA));
        atalho(r, KeyEvent.VK_F7, this::importarArquivo);
        atalho(r, KeyEvent.VK_F8, this::buscarPorChave);
        atalho(r, KeyEvent.VK_ESCAPE, this::fechar);
    }

    // =========================================================================
    // CERTIFICADO / PREFERÊNCIAS
    // =========================================================================
    private void carregarPreferencias() {
        cbAmbiente.setSelectedIndex(PREFS.getInt("ambiente", 0));
        txtUF.setText(PREFS.get("uf", "35"));
        String cnpj = PREFS.get("cnpjLoja", "");
        // 1.14.0: CNPJ lembrado que não é desta empresa (nem filial cadastrada) volta para a loja deste computador
        java.util.List<LojasEmpresa.Loja> lojas = LojasEmpresa.listar();
        if (!lojas.isEmpty() && LojasEmpresa.porCnpj(lojas, cnpj) == null) cnpj = lojas.get(0).cnpj;
        if (cnpj.isEmpty()) cnpj = ConfigEntrada.CNPJ_LOJA;
        if (cnpj.isEmpty() && CertificadoSessao.isCarregado()) cnpj = CertificadoSessao.get().getCnpjTitular();
        txtCnpjLoja.setText(cnpj);
    }

    private void salvarPreferencias() {
        PREFS.putInt("ambiente", cbAmbiente.getSelectedIndex());
        if (txtUF.getText().trim().matches("\\d{2}")) PREFS.put("uf", txtUF.getText().trim());
        String c = cnpjLoja();
        if (!c.isEmpty()) PREFS.put("cnpjLoja", c);
    }

    private void escolherCertificado() {
        // 1.14.0: primeiro o certificado e a senha do cadastro da loja; a janela de senha só se faltar ou falhar
        if (cnpjLoja().length() == 14) {
            CertificadoA1Service doCadastro = LojasEmpresa.certificado(this, LojasEmpresa.porCnpjOuAvulsa(cnpjLoja()), false);
            if (doCadastro != null) {
                atualizarCertificado();
                atualizarFila();
                listar();
                int r = JOptionPane.showConfirmDialog(this, "Certificado do cadastro carregado (sem precisar da senha):\n"
                                + doCadastro.getNomeTitular() + "\n\nQuer usar OUTRO arquivo de certificado?",
                        "Certificado Digital A1", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
                if (r != JOptionPane.YES_OPTION) return;
            }
        }
        JTextField txtArq = new JTextField(PREFS.get("certificado", ""), 34);
        JPasswordField txtSenha = new JPasswordField(14);
        JButton bSel = new JButton("Selecionar...");
        bSel.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(txtArq.getText().isEmpty() ? null : new File(txtArq.getText()).getParentFile());
            fc.setFileFilter(new FileNameExtensionFilter("Certificado A1 (*.pfx, *.p12)", "pfx", "p12"));
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) txtArq.setText(fc.getSelectedFile().getAbsolutePath());
        });
        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0; f.add(new JLabel("Arquivo do certificado (.pfx):"), g);
        g.gridx = 1; f.add(txtArq, g);
        g.gridx = 2; f.add(bSel, g);
        g.gridx = 0; g.gridy = 1; f.add(new JLabel("Senha do certificado:"), g);
        g.gridx = 1; f.add(txtSenha, g);
        g.gridx = 1; g.gridy = 2; g.gridwidth = 2;
        f.add(new JLabel("<html><small>A senha fica só na memória enquanto o sistema estiver aberto. Não é gravada.</small></html>"), g);
        txtSenha.addAncestorListener(new javax.swing.event.AncestorListener() {
            public void ancestorAdded(javax.swing.event.AncestorEvent e) { SwingUtilities.invokeLater(txtSenha::requestFocusInWindow); }
            public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });

        int r = JOptionPane.showConfirmDialog(this, f, "Certificado Digital A1", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) { txtSenha.setText(""); return; }
        String arq = txtArq.getText().trim();
        if (arq.isEmpty() || !new File(arq).isFile()) { aviso("Selecione o arquivo .pfx do certificado."); return; }
        try {
            CertificadoSessao.carregar(arq, txtSenha.getPassword());
            PREFS.put("certificado", arq);
            CertificadoA1Service c = CertificadoSessao.get();
            if (c.getCnpjTitular().isEmpty()) {
                aviso("O certificado foi aberto, mas não é um e-CNPJ. A SEFAZ exige o certificado da empresa.");
            } else if (cnpjLoja().isEmpty()) {
                txtCnpjLoja.setText(c.getCnpjTitular());
                salvarPreferencias();
            }
            log("CERTIFICADO", null, "", "", c.getNomeTitular());
        } catch (Exception e) {
            aviso("Não foi possível abrir o certificado (senha errada ou arquivo inválido):\n" + e.getMessage());
        } finally {
            txtSenha.setText("");
        }
        atualizarCertificado();
        atualizarFila();
        listar();
    }

    private void atualizarCertificado() {
        if (!CertificadoSessao.isCarregado()) {
            lblCertificado.setText("<html><font color='#B42828'><b>Certificado não carregado.</b></font> "
                    + "Clique em \"Certificado A1...\" para consultar a SEFAZ (a lista abaixo continua disponível).</html>");
            return;
        }
        CertificadoA1Service c = CertificadoSessao.get();
        Date venc = c.getCertificado().getNotAfter();
        long dias = (venc.getTime() - System.currentTimeMillis()) / 86_400_000L;
        String cor = dias <= 30 ? "#C45A0A" : "#1C7A58";
        lblCertificado.setText("<html><font color='" + cor + "'><b>" + c.getNomeTitular() + "</b></font>"
                + " &nbsp; válido até " + DATA.format(venc) + (dias <= 30 ? " <b>(vence em " + dias + " dia(s)!)</b>" : "")
                + "</html>");
    }

    /** Confere certificado, CNPJ e UF. @return null se estiver tudo certo, ou o motivo. */
    private String validarParaSefaz() {
        // 1.14.0: usa o certificado cadastrado da loja; só pergunta se faltar ou falhar
        boolean certDaLoja = CertificadoSessao.isCarregado() && cnpjLoja().length() == 14
                && CertificadoSessao.raizCnpj(cnpjLoja()).equals(CertificadoSessao.raizCnpj(CertificadoSessao.get().getCnpjTitular()));
        if (!certDaLoja) carregarCertificadoDaLoja(true);
        if (!CertificadoSessao.isCarregado()) return "Carregue o certificado digital A1 (botão \"Certificado A1...\").";
        String cnpjCert = CertificadoSessao.get().getCnpjTitular();
        if (cnpjCert.isEmpty()) return "O certificado carregado não é um e-CNPJ.";
        String loja = cnpjLoja();
        if (loja.length() != 14) return "Informe o CNPJ da loja (14 caracteres).";
        if (!CertificadoSessao.raizCnpj(loja).equals(CertificadoSessao.raizCnpj(cnpjCert))) {
            return "O certificado é do CNPJ " + cnpjCert + " e não pode consultar a loja " + loja
                    + ".\nUse o certificado da própria empresa (matriz ou filial com a mesma raiz).";
        }
        if (!txtUF.getText().trim().matches("\\d{2}")) return "Informe o código IBGE da UF (ex.: 35 = SP).";
        if (!ConfigEntrada.CNPJ_LOJA.isEmpty()
                && !CertificadoSessao.raizCnpj(ConfigEntrada.CNPJ_LOJA).equals(CertificadoSessao.raizCnpj(loja))
                && !LojasEmpresa.ehDaEmpresa(loja)) {
            return "O CNPJ informado (" + loja + ") não é da empresa configurada no sistema (" + ConfigEntrada.CNPJ_LOJA + ").";
        }
        return null;
    }

    private String cnpjLoja() { return txtCnpjLoja.getText().replaceAll("[^0-9A-Za-z]", "").toUpperCase(); }

    private int tpAmb() { return cbAmbiente.getSelectedIndex() == 0 ? 1 : 2; }

    private SincronizadorDFe sincronizador(boolean comSefaz) throws Exception {
        servico.ConsultaDFe fonte = comSefaz
                ? new DistribuicaoDFeService(CertificadoSessao.get(), tpAmb() == 1, txtUF.getText().trim(), cnpjLoja())
                : null;
        return new SincronizadorDFe(repo, fonte, cnpjLoja(), tpAmb(), usuario, autorizadoPor)
                .aoProgredir(this::mostrarProgresso);
    }

    // =========================================================================
    // AÇÕES
    // =========================================================================
    /** F5: busca as notas novas na SEFAZ. */
    private void consultarSefaz() {
        if (ocupado) return;
        String erro = validarParaSefaz();
        if (erro != null) { aviso(erro); return; }
        salvarPreferencias();
        executar("Consultando a SEFAZ...", () -> {
            SincronizadorDFe.Resultado r = sincronizador(true).sincronizar();
            StringBuilder sb = new StringBuilder();
            sb.append("Consulta concluída (").append(r.cStat).append(" - ").append(r.xMotivo).append(")\n\n");
            sb.append("Documentos recebidos: ").append(r.documentos).append("\n");
            sb.append("   Resumos de NF-e: ").append(r.resumos).append("\n");
            sb.append("   NF-e com XML completo: ").append(r.completas).append("\n");
            sb.append("   Eventos (cancelamento / manifestação): ").append(r.eventos).append("\n");
            if (r.comErro > 0) sb.append("   Com erro (ver auditoria): ").append(r.comErro).append("\n");
            sb.append("\n");
            if (r.haMais) sb.append("Ainda há documentos na SEFAZ: clique em Consultar SEFAZ de novo para continuar.");
            else if (r.proximaConsulta != null)
                sb.append("Todas as notas foram recebidas. Pela regra da SEFAZ, a próxima consulta\n"
                        + "fica liberada às " + DATA_HORA.format(r.proximaConsulta) + ".");
            return sb.toString();
        });
    }

    private void menuManifestar(JComponent origem) {
        JPopupMenu m = new JPopupMenu();
        m.add(itemMenu("Ciência da Operação (libera o XML)", () -> manifestarSelecionadas(ManifestacaoDestinatarioService.CIENCIA)));
        m.add(itemMenu("Confirmação da Operação (mercadoria recebida)", () -> manifestarSelecionadas(ManifestacaoDestinatarioService.CONFIRMACAO)));
        m.addSeparator();
        m.add(itemMenu("Desconhecimento da Operação (não reconheço esta nota)", () -> manifestarSelecionadas(ManifestacaoDestinatarioService.DESCONHECIMENTO)));
        m.add(itemMenu("Operação não Realizada (devolvida / não entregue)", () -> manifestarSelecionadas(ManifestacaoDestinatarioService.NAO_REALIZADA)));
        m.show(origem, 0, -m.getPreferredSize().height);
    }

    private void manifestarSelecionadas(String tpEvento) {
        if (ocupado) return;
        List<NotaSefaz> sel = selecionadas();
        if (sel.isEmpty()) { aviso("Selecione uma ou mais notas na lista."); return; }
        String erro = validarParaSefaz();
        if (erro != null) { aviso(erro); return; }

        List<String> chaves = new ArrayList<>();
        int ignoradas = 0;
        for (NotaSefaz n : sel) {
            boolean jaFeita = tpEvento.equals(n.manifestacao)
                    || (ManifestacaoDestinatarioService.CIENCIA.equals(tpEvento) && !n.manifestacao.isEmpty());
            if (!"55".equals(n.modelo) || !NotaSefaz.AUTORIZADA.equals(n.situacao) || jaFeita
                    || NotaSefaz.ORIGEM_ARQUIVO.equals(n.origem)) ignoradas++;
            else chaves.add(n.chave);
        }
        if (chaves.isEmpty()) {
            aviso("Nenhuma das notas selecionadas precisa deste evento\n(já manifestadas, canceladas, NFC-e ou importadas de arquivo).");
            return;
        }
        String desc = NotaSefaz.descricaoEvento(tpEvento);
        String justificativa = null;
        if (ManifestacaoDestinatarioService.NAO_REALIZADA.equals(tpEvento)) {
            justificativa = JOptionPane.showInputDialog(this, "Justificativa (15 a 255 caracteres):", desc, JOptionPane.QUESTION_MESSAGE);
            if (justificativa == null) return;
            justificativa = justificativa.trim();
            if (justificativa.length() < 15 || justificativa.length() > 255) { aviso("A justificativa deve ter de 15 a 255 caracteres."); return; }
        }
        boolean definitivo = !ManifestacaoDestinatarioService.CIENCIA.equals(tpEvento);
        int r = JOptionPane.showConfirmDialog(this, "Enviar \"" + desc + "\" para " + chaves.size() + " nota(s)?"
                        + (ignoradas > 0 ? "\n(" + ignoradas + " selecionada(s) ignorada(s): já manifestadas, canceladas ou de arquivo)" : "")
                        + (definitivo ? "\n\nATENÇÃO: este evento é registrado na SEFAZ e fica no histórico da nota." : ""),
                desc, JOptionPane.YES_NO_OPTION, definitivo ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;

        final String just = justificativa;
        executar("Enviando " + desc + "...", () -> {
            ManifestacaoDestinatarioService man = new ManifestacaoDestinatarioService(CertificadoSessao.get(), tpAmb() == 1, cnpjLoja());
            List<String> erros = sincronizador(false).manifestar(chaves, tpEvento, just, man::manifestar);
            int okCount = chaves.size() - erros.size();
            String msg = desc + ": " + okCount + " de " + chaves.size() + " nota(s) registrada(s) na SEFAZ.";
            if (!erros.isEmpty()) msg += "\n\nNão aceitas:\n" + String.join("\n", erros.subList(0, Math.min(10, erros.size())));
            if (ManifestacaoDestinatarioService.CIENCIA.equals(tpEvento) && okCount > 0) {
                msg += "\n\nO XML completo fica disponível em alguns minutos: use \"Baixar XML completo\""
                        + "\nou \"Integrar\" (baixa na hora), ou espere a próxima \"Consultar SEFAZ\".";
            }
            return msg;
        });
    }

    private void baixarXmlSelecionadas() {
        if (ocupado) return;
        List<NotaSefaz> sel = selecionadas();
        if (sel.isEmpty()) { aviso("Selecione uma ou mais notas na lista."); return; }
        String erro = validarParaSefaz();
        if (erro != null) { aviso(erro); return; }
        List<NotaSefaz> faltando = new ArrayList<>();
        for (NotaSefaz n : sel) if (!n.temXmlCompleto() && NotaSefaz.AUTORIZADA.equals(n.situacao) && "55".equals(n.modelo)) faltando.add(n);
        if (faltando.isEmpty()) { aviso("As notas selecionadas já têm o XML completo (ou estão canceladas)."); return; }
        if (faltando.size() > 10) {
            aviso("Selecione no máximo 10 notas por vez.\nA SEFAZ aceita só 20 consultas por chave por hora.");
            return;
        }
        executar("Baixando XML...", () -> {
            SincronizadorDFe s = sincronizador(true);
            int baixados = 0;
            List<String> pend = new ArrayList<>();
            int i = 0;
            for (NotaSefaz n : faltando) {
                i++;
                mostrarProgresso("Baixando o XML da nota Nº " + n.numero + " (" + i + "/" + faltando.size() + ")...");
                if (n.manifestacao.isEmpty()) {
                    pend.add("Nº " + n.numero + ": falta a Ciência da Operação (F6)");
                    continue;
                }
                if (s.baixarPorChave(n.chave)) baixados++;
                else pend.add("Nº " + n.numero + ": a SEFAZ ainda não liberou o XML");
            }
            return baixados + " XML completo(s) baixado(s)." + (pend.isEmpty() ? "" : "\n\n" + String.join("\n", pend));
        });
    }

    /**
     * F8: busca UMA nota pela chave de acesso (digitada ou lida do código de barras do DANFE),
     * mesmo que ainda não tenha chegado pela fila da "Consultar SEFAZ", e manda para a Entrada de NF-e.
     * Usa a consulta por chave da Distribuição DF-e (limite de 20/hora, controlado pelo SincronizadorDFe)
     * e, se a SEFAZ ainda não liberou a nota para a loja, envia a Ciência da Operação.
     */
    private void buscarPorChave() {
        if (ocupado) return;
        String erro = validarParaSefaz();
        if (erro != null) { aviso(erro); return; }
        String digitada = JOptionPane.showInputDialog(this,
                "Chave de acesso da NF-e (44 números).\nDigite ou leia o código de barras do DANFE:",
                "Buscar nota pela chave", JOptionPane.QUESTION_MESSAGE);
        if (digitada == null) return;
        final String chave = digitada.replaceAll("[^0-9]", "");
        if (chave.length() != 44) { aviso("A chave deve ter 44 números (foram informados " + chave.length() + ")."); return; }
        if (!NotaSefaz.chaveValida(chave)) { aviso("Chave de acesso inválida (dígito verificador não confere). Confira a digitação."); return; }
        if (!"55".equals(chave.substring(20, 22))) {
            aviso("Esta chave é de NFC-e (modelo " + chave.substring(20, 22) + ").\nA SEFAZ não distribui NFC-e para o comprador: "
                    + "use \"Importar XML (F7)\" com o arquivo recebido do fornecedor.");
            return;
        }
        salvarPreferencias();
        setOcupado(true, "Buscando a nota " + chave.substring(25, 34) + " na SEFAZ...");
        new SwingWorker<NotaSefaz, Void>() {
            @Override protected NotaSefaz doInBackground() throws Exception {
                NotaSefaz n = notaDoBanco(chave);
                if (n != null && (n.temXmlCompleto() || n.integrada() || !NotaSefaz.AUTORIZADA.equals(n.situacao))) return n;
                SincronizadorDFe s = sincronizador(true);
                if (n == null) {
                    s.baixarPorChave(chave);          // grava o resumo ou o XML completo que a SEFAZ devolver
                    n = notaDoBanco(chave);
                }
                if (n == null) {
                    // A SEFAZ ainda não liberou nada desta nota para a loja: a Ciência da Operação libera.
                    mostrarProgresso("Nota ainda não liberada para a loja. Enviando Ciência da Operação...");
                    ManifestacaoDestinatarioService man = new ManifestacaoDestinatarioService(CertificadoSessao.get(), tpAmb() == 1, cnpjLoja());
                    List<String> erros = s.manifestar(java.util.Collections.singletonList(chave),
                            ManifestacaoDestinatarioService.CIENCIA, null, man::manifestar);
                    if (!erros.isEmpty()) {
                        throw new Exception("A SEFAZ não encontrou esta NF-e para a loja " + cnpjLoja() + ".\n" + erros.get(0)
                                + "\n\nConfira se a nota foi emitida para este CNPJ e se o ambiente (Produção/Homologação) está certo.");
                    }
                    for (int t = 1; t <= SincronizadorDFe.TENTATIVAS_APOS_CIENCIA && n == null; t++) {
                        final int tt = t;
                        mostrarProgresso("Ciência registrada. Aguardando a SEFAZ liberar o XML ("
                                + tt + "/" + SincronizadorDFe.TENTATIVAS_APOS_CIENCIA + ")...");
                        Thread.sleep(SincronizadorDFe.ESPERA_ENTRE_TENTATIVAS_MS);
                        s.baixarPorChave(chave);
                        n = notaDoBanco(chave);
                    }
                    if (n == null) {
                        throw new Exception("A Ciência da Operação foi registrada, mas a SEFAZ ainda não liberou a nota.\n"
                                + "Isso costuma levar alguns minutos: use \"Buscar pela chave\" de novo mais tarde.");
                    }
                }
                return n;
            }

            @Override protected void done() {
                setOcupado(false, " ");
                NotaSefaz n;
                try {
                    n = get();
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    boolean bloqueio = c instanceof SincronizadorDFe.ConsultaBloqueadaException;
                    JOptionPane.showMessageDialog(ModuloNotasSefaz.this, causa(e), bloqueio ? "Consulta aguardando" : "SEFAZ",
                            bloqueio ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
                    atualizarFila();
                    return;
                }
                // Mostra a nota na grade (sem filtro de período) e segue para a integração normal
                txtDe.setText("");
                txtAte.setText("");
                cbSituacao.setSelectedIndex(0);
                txtBusca.setText(chave);
                listar();
                atualizarFila();
                integrar(n);
            }
        }.execute();
    }

    /** Nota gravada no banco para esta chave (null se a loja ainda não recebeu nem o resumo). */
    private NotaSefaz notaDoBanco(String chave) throws Exception {
        NotasSefazRepository.Filtro f = new NotasSefazRepository.Filtro();
        f.cnpjLoja = cnpjLoja();
        f.tpAmb = tpAmb();
        f.texto = chave;
        for (NotaSefaz n : repo.listar(f)) if (chave.equals(n.chave)) return n;
        return null;
    }

    /** Enter: manda a nota para a Entrada de NF-e. */
    private void integrarSelecionada() {
        if (ocupado) return;
        List<NotaSefaz> sel = selecionadas();
        if (sel.size() != 1) { aviso("Selecione UMA nota para integrar na Entrada de NF-e."); return; }
        integrar(sel.get(0));
    }

    /**
     * 1.14.0: duplo clique na linha = mesmo caminho da "Buscar pela chave (F8)": baixa e grava o XML (com a Ciência,
     * se precisar, sem perguntar) e abre os itens na Entrada de NF-e para conferir o custo e o preço.
     * Nota já integrada, cancelada ou NFC-e sem XML abre só os detalhes (com os itens).
     */
    private void duploClique() {
        if (ocupado) return;
        List<NotaSefaz> sel = selecionadas();
        if (sel.size() != 1) return;
        NotaSefaz n = sel.get(0);
        if (n.integrada() || !NotaSefaz.AUTORIZADA.equals(n.situacao) || (!n.temXmlCompleto() && !"55".equals(n.modelo))) {
            verDetalhes();
            return;
        }
        integrar(n, false);
    }

    private void integrar(NotaSefaz n) {
        integrar(n, true);
    }

    /** @param perguntarCiencia false = envia a Ciência da Operação sem perguntar (como a busca pela chave). */
    private void integrar(NotaSefaz n, boolean perguntarCiencia) {
        if (ocupado) return;

        if (!NotaSefaz.AUTORIZADA.equals(n.situacao)) {
            aviso("Esta nota está " + n.situacao + " na SEFAZ e não pode entrar no estoque.");
            return;
        }
        if (n.integrada()) {
            aviso("Esta nota já entrou no estoque em " + DATA_HORA.format(n.dataImportacao) + ".");
            return;
        }
        if (!n.temXmlCompleto()) {
            String erro = validarParaSefaz();
            if (erro != null) { aviso("Esta nota ainda não tem o XML completo.\n\n" + erro); return; }
            if (n.manifestacao.isEmpty() && perguntarCiencia) {
                int r = JOptionPane.showConfirmDialog(this, "Esta nota ainda não tem o XML completo.\n"
                                + "Enviar a Ciência da Operação e baixar o XML da SEFAZ agora?",
                        "Integrar", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (r != JOptionPane.YES_OPTION) return;
            }
        }

        setOcupado(true, n.temXmlCompleto() ? "Abrindo os itens da nota Nº " + n.numero + "..."
                : "Baixando o XML da nota Nº " + n.numero + " na SEFAZ...");
        final util.JanelaProcessando jp = util.JanelaProcessando.abrir(this, "Notas da SEFAZ",
                n.temXmlCompleto() ? "Abrindo os itens da nota Nº " + n.numero + " - " + n.nomeEmitente
                        : "Baixando o XML da nota Nº " + n.numero + " na SEFAZ - " + n.nomeEmitente);
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                if (n.temXmlCompleto()) return repo.carregarXml(n.chave);
                ManifestacaoDestinatarioService man = new ManifestacaoDestinatarioService(CertificadoSessao.get(), tpAmb() == 1, cnpjLoja());
                return sincronizador(true).obterXmlParaIntegrar(n, man::manifestar);
            }

            @Override protected void done() {
                jp.fechar();
                setOcupado(false, " ");
                try {
                    String xml = get();
                    if (xml == null) { aviso("XML completo não encontrado no banco."); return; }
                    enviarParaEntrada(n, xml);
                } catch (Exception e) {
                    aviso(causa(e));
                }
                listar();
            }
        }.execute();
    }

    /** Conferências de segurança e envio do XML para o módulo Entrada de NF-e. */
    private void enviarParaEntrada(NotaSefaz resumo, String xml) {
        NotaSefaz n;
        try {
            n = LeitorDocumentoSefaz.lerNotaCompleta(servico.XmlUtil.parse(xml), xml);
        } catch (Exception e) {
            aviso("O XML gravado está inválido: " + e.getMessage());
            return;
        }
        if (!NotaSefaz.chaveValida(n.chave) || !n.chave.equals(resumo.chave)) {
            aviso("A chave do XML (" + n.chave + ") não confere com a nota selecionada. Integração cancelada.");
            log("INTEGRACAO_RECUSADA", resumo.chave, "", "", "Chave do XML diferente");
            return;
        }
        // Assinatura: XML alterado ou sem assinatura só com nova senha de administrador
        if (!AssinaturaXmlNFe.VALIDA.equals(n.assinatura)) {
            String motivo = AssinaturaXmlNFe.SEM_ASSINATURA.equals(n.assinatura)
                    ? "O XML NÃO TEM ASSINATURA DIGITAL." : "A ASSINATURA DIGITAL DO XML NÃO CONFERE (o arquivo pode ter sido alterado).";
            String admin = visao.AutorizacaoAdmin.solicitar(this, "XML sem assinatura válida",
                    motivo + "\nNº " + n.numero + " - " + n.nomeEmitente + "\nPara integrar mesmo assim, um administrador precisa autorizar.");
            if (admin == null) {
                log("INTEGRACAO_RECUSADA", n.chave, "", "", "Assinatura " + n.assinatura);
                return;
            }
            log("INTEGRACAO_AUTORIZADA", n.chave, "", "", "Assinatura " + n.assinatura + " liberada por " + admin);
        }
        // Destinatário: a nota precisa ser para a loja
        String loja = cnpjLoja();
        if (!n.cnpjDestinatario.isEmpty() && !loja.isEmpty() && !n.cnpjDestinatario.equalsIgnoreCase(loja)
                && !LojasEmpresa.ehDaEmpresa(n.cnpjDestinatario)) {   // 1.14.0: filial cadastrada entra no mesmo estoque
            int r = JOptionPane.showConfirmDialog(this, "O destinatário desta nota é o CNPJ " + n.cnpjDestinatario
                            + ",\nnão a loja " + loja + ". Integrar mesmo assim?",
                    "Destinatário diferente", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }
        if ("0".equals(n.tipoNF)) {
            int r = JOptionPane.showConfirmDialog(this, "Esta é uma nota de ENTRADA emitida pelo fornecedor\n"
                            + "(normalmente devolução de mercadoria). Integrar no estoque mesmo assim?",
                    "Tipo da nota", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }

        try {
            if (!PASTA_XML.exists() && !PASTA_XML.mkdirs()) throw new Exception("Não foi possível criar a pasta " + PASTA_XML);
            File arq = new File(PASTA_XML, n.chave + ".xml");   // chave validada: só 44 dígitos
            Files.write(arq.toPath(), xml.getBytes(StandardCharsets.UTF_8));
            log("INTEGRACAO_ENVIADA", n.chave, "", "", "Nº " + n.numero + " - " + n.nomeEmitente);
            if (aoIntegrar != null) {
                aoIntegrar.accept(arq);
            } else {
                ModuloEntradaNF m = new ModuloEntradaNF();
                m.setVisible(true);
                m.importarXml(arq);
            }
            lblStatus.setText("Nota Nº " + n.numero + " enviada para a Entrada de NF-e. Confira os itens e clique em INCLUIR NOTA.");
        } catch (Exception e) {
            aviso("Não foi possível enviar para a Entrada de NF-e:\n" + e.getMessage());
        }
    }

    /** F7: NF-e ou NFC-e recebida por arquivo (a NFC-e não vem pela SEFAZ). */
    private void importarArquivo() {
        if (ocupado) return;
        String loja = cnpjLoja();
        if (loja.length() != 14) { aviso("Informe o CNPJ da loja antes de importar."); return; }
        JFileChooser fc = new JFileChooser(PREFS.get("pastaXml", null));
        fc.setFileFilter(new FileNameExtensionFilter("XML de NF-e / NFC-e (*.xml)", "xml"));
        fc.setMultiSelectionEnabled(true);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File[] arquivos = fc.getSelectedFiles();
        if (arquivos.length > 0) PREFS.put("pastaXml", arquivos[0].getParent());

        // 1.14.0: a leitura dos arquivos roda fora da tela, com a barra de processamento (arquivo n de total)
        setOcupado(true, "Lendo os arquivos XML...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() { return importarArquivos(arquivos, loja); }
            @Override protected void done() {
                setOcupado(false, " ");
                listar();
                try {
                    Object[] r = get();
                    @SuppressWarnings("unchecked") List<String> resultado = (List<String>) r[0];
                    int importados = (Integer) r[1];
                    JTextArea ta = new JTextArea(String.join("\n", resultado), Math.min(15, resultado.size() + 2), 70);
                    ta.setEditable(false);
                    JOptionPane.showMessageDialog(ModuloNotasSefaz.this, new JScrollPane(ta),
                            importados + " de " + arquivos.length + " XML importado(s)", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    aviso("Erro ao importar: " + causa(e));
                }
            }
        }.execute();
    }

    /** Lê e grava os XML (fora da tela). @return {lista de resultados, quantidade importada} */
    private Object[] importarArquivos(File[] arquivos, String loja) {
        List<String> resultado = new ArrayList<>();
        int importados = 0;
        int nArq = 0;
        for (File f : arquivos) {
            nArq++;
            mostrarProgresso("Lendo " + f.getName() + " (" + nArq + "/" + arquivos.length + ")...");
            try {
                if (f.length() > TAMANHO_MAXIMO_XML) throw new Exception("arquivo maior que 5 MB");
                String xml = lerTextoXml(Files.readAllBytes(f.toPath()));
                NotaSefaz n = LeitorDocumentoSefaz.lerNotaCompleta(servico.XmlUtil.parse(xml), xml);
                if (!NotaSefaz.chaveValida(n.chave)) throw new Exception("chave de acesso inválida");
                if (!"55".equals(n.modelo) && !"65".equals(n.modelo)) throw new Exception("modelo " + n.modelo + " não suportado");
                if (n.protocolo.isEmpty()) throw new Exception("XML sem protocolo de autorização da SEFAZ (não é o XML final)");
                StringBuilder obs = new StringBuilder();
                if (!AssinaturaXmlNFe.VALIDA.equals(n.assinatura)) obs.append(" ATENÇÃO: assinatura ").append(n.assinatura).append(".");
                if (n.cnpjDestinatario.isEmpty()) obs.append(" Sem destinatário identificado.");
                else if (!n.cnpjDestinatario.equalsIgnoreCase(loja)) {
                    LojasEmpresa.Loja fil = LojasEmpresa.porCnpj(n.cnpjDestinatario);
                    obs.append(" Destinatário ").append(n.cnpjDestinatario)
                            .append(fil != null ? " (" + fil.rotulo() + ")." : " (não é a loja nem filial cadastrada).");
                }
                n.origem = NotaSefaz.ORIGEM_ARQUIVO;
                repo.salvarNota(n, loja, tpAmb());
                log("IMPORTACAO_ARQUIVO", n.chave, "", "", f.getName() + obs);
                importados++;
                resultado.add("OK  " + n.descricaoModelo() + " Nº " + n.numero + " - " + n.nomeEmitente + obs);
            } catch (Exception e) {
                resultado.add("ERRO  " + f.getName() + ": " + e.getMessage());
            }
        }
        return new Object[]{resultado, importados};
    }

    private void verDetalhes() {
        List<NotaSefaz> sel = selecionadas();
        if (sel.size() != 1) { aviso("Selecione uma nota."); return; }
        NotaSefaz n = sel.get(0);
        String texto = "<html><table cellpadding='2'>"
                + linha("Modelo", n.descricaoModelo() + "  -  Série " + n.serie + "  -  Nº " + n.numero)
                + linha("Chave", n.chave)
                + linha("Emitente", n.nomeEmitente + "  (CNPJ " + n.cnpjEmitente + ", IE " + n.ieEmitente + ")")
                + linha("Emissão", n.dataEmissao == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(n.dataEmissao))
                + linha("Valor", "R$ " + MOEDA.format(n.valor == null ? BigDecimal.ZERO : n.valor))
                + linha("Situação na SEFAZ", n.situacao + (n.protocolo.isEmpty() ? "" : "  (protocolo " + n.protocolo + ")"))
                + linha("Manifestação", n.manifestacao.isEmpty() ? "nenhuma" : n.descricaoManifestacao()
                        + (n.dataManifestacao == null ? "" : " em " + DATA_HORA.format(n.dataManifestacao)))
                + linha("XML", n.temXmlCompleto() ? "completo" : "só o resumo (falta a Ciência / download)")
                + linha("Assinatura digital", textoAssinatura(n.assinatura))
                + linha("Origem", NotaSefaz.ORIGEM_ARQUIVO.equals(n.origem) ? "arquivo importado" : "SEFAZ (NSU " + n.nsu + ")")
                + linha("Estoque", n.integrada() ? "integrada em " + DATA_HORA.format(n.dataImportacao) : "pendente")
                + "</table></html>";
        // 1.14.0: janela com o cabeçalho e os ITENS da nota (lidos do XML completo)
        JDialog d = new JDialog(this, "Nota Nº " + n.numero + " - " + n.nomeEmitente, true);
        d.setLayout(new BorderLayout(6, 6));
        JLabel cab = new JLabel(texto);
        cab.setBorder(new EmptyBorder(8, 10, 0, 10));
        d.add(cab, BorderLayout.NORTH);

        javax.swing.table.DefaultTableModel mi = new javax.swing.table.DefaultTableModel(
                new Object[]{"Item", "Código", "Descrição", "EAN", "NCM", "CFOP", "Un", "Quantidade", "Valor unit.", "Valor total"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable ti = new JTable(mi);
        ti.setRowHeight(22);
        ti.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        int[] larg = {40, 90, 330, 110, 75, 50, 40, 85, 90, 90};
        for (int i = 0; i < larg.length; i++) ti.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        javax.swing.table.DefaultTableCellRenderer dir = new javax.swing.table.DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int i = 7; i <= 9; i++) ti.getColumnModel().getColumn(i).setCellRenderer(dir);
        JLabel lblItens = new JLabel(" ");
        lblItens.setBorder(new EmptyBorder(2, 4, 2, 4));
        JPanel pItens = new JPanel(new BorderLayout(2, 2));
        pItens.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(0, 8, 0, 8), borda(" ITENS DA NOTA ")));
        pItens.add(new JScrollPane(ti), BorderLayout.CENTER);
        pItens.add(lblItens, BorderLayout.SOUTH);
        d.add(pItens, BorderLayout.CENTER);

        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        if (n.temXmlCompleto()) {
            JButton bSalvar = new JButton("Salvar XML...");
            bSalvar.addActionListener(e -> salvarXml(n));
            bts.add(bSalvar);
            if (!n.integrada() && NotaSefaz.AUTORIZADA.equals(n.situacao)) {
                JButton bInt = new JButton("Integrar na Entrada de NF-e");
                bInt.addActionListener(e -> { d.dispose(); integrar(n); });
                bts.add(bInt);
            }
        } else if (NotaSefaz.AUTORIZADA.equals(n.situacao) && "55".equals(n.modelo)) {
            JButton bBaixar = new JButton("Baixar XML completo");
            bBaixar.addActionListener(e -> { d.dispose(); baixarXmlSelecionadas(); });
            bts.add(bBaixar);
        }
        JButton bFechar = new JButton("Fechar");
        bFechar.addActionListener(e -> d.dispose());
        bts.add(bFechar);
        d.add(bts, BorderLayout.SOUTH);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        if (!n.temXmlCompleto()) {
            lblItens.setText("<html><b>Os itens só aparecem com o XML completo.</b> Esta nota ainda tem só o resumo da SEFAZ: "
                    + "dê a Ciência da Operação (F6) e clique em \"Baixar XML completo\".</html>");
        } else {
            lblItens.setText("Lendo os itens do XML...");
            final util.JanelaProcessando jp = util.JanelaProcessando.abrir(d, "Notas da SEFAZ",
                    "Lendo os itens da nota Nº " + n.numero + " - " + n.nomeEmitente);
            new SwingWorker<NotaEntrada, Void>() {
                @Override protected NotaEntrada doInBackground() throws Exception {
                    String xml = repo.carregarXml(n.chave);
                    if (xml == null || xml.isEmpty()) throw new Exception("XML não encontrado no banco.");
                    File tmp = File.createTempFile("nfe_itens", ".xml");
                    try {
                        Files.write(tmp.toPath(), xml.getBytes(StandardCharsets.UTF_8));
                        return new LeitorXmlNFe().ler(tmp);
                    } finally {
                        tmp.delete();
                    }
                }
                @Override protected void done() {
                    jp.fechar();
                    try {
                        NotaEntrada ne = get();
                        BigDecimal total = BigDecimal.ZERO;
                        for (ItemEntrada it : ne.itens) {
                            mi.addRow(new Object[]{it.numeroItem, it.codigoFornecedor, it.descricao, it.ean, it.ncm, it.cfop,
                                    it.unidade, MOEDA.format(it.quantidade), MOEDA.format(it.valorUnitario), MOEDA.format(it.valorTotal)});
                            total = total.add(it.valorTotal == null ? BigDecimal.ZERO : it.valorTotal);
                        }
                        lblItens.setText(ne.itens.size() + " item(ns)   •   Total dos produtos: R$ " + MOEDA.format(total)
                                + (ne.lojaDestino.isEmpty() ? "" : "   •   Nota da " + ne.lojaDestino));
                    } catch (Exception ex) {
                        lblItens.setText("Não foi possível ler os itens: " + causa(ex));
                    }
                }
            }.execute();
        }
        d.setSize(1000, 600);
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    private void salvarXml(NotaSefaz n) {
        try {
            String xml = repo.carregarXml(n.chave);
            if (xml == null) { aviso("XML não encontrado."); return; }
            JFileChooser fc = new JFileChooser(PREFS.get("pastaXml", null));
            fc.setSelectedFile(new File(n.chave + ".xml"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            Files.write(fc.getSelectedFile().toPath(), xml.getBytes(StandardCharsets.UTF_8));
            log("XML_SALVO", n.chave, "", "", fc.getSelectedFile().getName());
        } catch (Exception e) {
            aviso("Não foi possível salvar: " + e.getMessage());
        }
    }

    private void fechar() {
        if (ocupado) {
            aviso("Aguarde terminar a comunicação com a SEFAZ.");
            return;
        }
        dispatchEvent(new java.awt.event.WindowEvent(this, java.awt.event.WindowEvent.WINDOW_CLOSING));
        if (isDisplayable()) dispose();
    }

    // =========================================================================
    // LISTA
    // =========================================================================
    private void listar() {
        String loja = cnpjLoja();
        if (loja.isEmpty()) { modelo.setDados(new ArrayList<>()); atualizarTotais(); return; }
        NotasSefazRepository.Filtro f = new NotasSefazRepository.Filtro();
        f.cnpjLoja = loja;
        f.tpAmb = tpAmb();
        f.de = data(txtDe.getText());
        f.ate = data(txtAte.getText());
        f.situacao = SITUACOES_COD[Math.max(0, cbSituacao.getSelectedIndex())];
        f.texto = txtBusca.getText();
        new SwingWorker<List<NotaSefaz>, Void>() {
            @Override protected List<NotaSefaz> doInBackground() throws Exception { return repo.listar(f); }
            @Override protected void done() {
                try {
                    modelo.setDados(get());
                } catch (Exception e) {
                    lblStatus.setText("Erro ao listar: " + causa(e));
                }
                atualizarTotais();
            }
        }.execute();
    }

    /** Exibe dados prontos (usado na demonstração/teste da tela sem banco). */
    void mostrarDados(List<NotaSefaz> notas, String textoFila) {
        modelo.setDados(notas);
        lblFila.setText(textoFila);
        atualizarTotais();
    }

    private void atualizarTotais() {
        BigDecimal total = BigDecimal.ZERO;
        int pendentes = 0, semXml = 0;
        for (NotaSefaz n : modelo.dados) {
            if (n.valor != null) total = total.add(n.valor);
            if (NotaSefaz.AUTORIZADA.equals(n.situacao) && !n.integrada()) pendentes++;
            if (NotaSefaz.AUTORIZADA.equals(n.situacao) && !n.temXmlCompleto()) semXml++;
        }
        lblTotais.setText(modelo.dados.size() + " nota(s)   •   R$ " + MOEDA.format(total)
                + "   •   " + pendentes + " pendente(s) de entrada no estoque   •   " + semXml + " sem XML completo");
    }

    private void atualizarFila() {
        String loja = cnpjLoja();
        if (loja.isEmpty()) { lblFila.setText(" "); return; }
        new SwingWorker<NotasSefazRepository.Controle, Void>() {
            @Override protected NotasSefazRepository.Controle doInBackground() throws Exception {
                return repo.lerControle(loja, tpAmb());
            }
            @Override protected void done() {
                try {
                    NotasSefazRepository.Controle k = get();
                    StringBuilder sb = new StringBuilder("<html>");
                    if (k.ultimaConsulta == null) {
                        sb.append("Nunca consultado neste ambiente: a 1ª consulta traz as notas dos últimos 90 dias.");
                    } else {
                        sb.append("Última consulta ").append(DATA_HORA.format(k.ultimaConsulta))
                                .append(" (").append(k.ultimoCStat).append(") • NSU ").append(SincronizadorDFe.numero(k.ultNsu))
                                .append(" de ").append(SincronizadorDFe.numero(k.maxNsu));
                        if (k.proximaConsulta != null && k.proximaConsulta.getTime() > System.currentTimeMillis()) {
                            sb.append(" • <font color='#C45A0A'><b>próxima liberada às ")
                                    .append(DATA_HORA.format(k.proximaConsulta)).append("</b></font>");
                        } else {
                            sb.append(" • <font color='#1C7A58'><b>consulta liberada</b></font>");
                        }
                    }
                    lblFila.setText(sb.append("</html>").toString());
                } catch (Exception e) {
                    lblFila.setText("Banco indisponível: " + causa(e));
                }
            }
        }.execute();
    }

    private List<NotaSefaz> selecionadas() {
        List<NotaSefaz> l = new ArrayList<>();
        for (int v : tabela.getSelectedRows()) l.add(modelo.dados.get(tabela.convertRowIndexToModel(v)));
        return l;
    }

    // =========================================================================
    // AUXILIARES
    // =========================================================================
    private interface Tarefa { String executar() throws Exception; }

    /** Roda a tarefa fora da tela (sem travar) e mostra o resultado. */
    private void executar(String mensagem, Tarefa t) {
        setOcupado(true, mensagem);
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return t.executar(); }
            @Override protected void done() {
                setOcupado(false, " ");
                try {
                    String msg = get();
                    JOptionPane.showMessageDialog(ModuloNotasSefaz.this, msg, "SEFAZ", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    boolean bloqueio = c instanceof SincronizadorDFe.ConsultaBloqueadaException;
                    JOptionPane.showMessageDialog(ModuloNotasSefaz.this, causa(e), bloqueio ? "Consulta aguardando" : "SEFAZ",
                            bloqueio ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
                }
                atualizarFila();
                listar();
            }
        }.execute();
    }

    private void setOcupado(boolean b, String msg) {
        ocupado = b;
        for (JComponent c : botoesSefaz) c.setEnabled(!b);
        setCursor(Cursor.getPredefinedCursor(b ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
        lblStatus.setText(msg);
        // barra de processamento com o tempo decorrido
        if (relogio != null) { relogio.stop(); relogio = null; }
        if (b) {
            inicioProcesso = System.currentTimeMillis();
            barra.setIndeterminate(true);
            barra.setValue(0);
            barra.setVisible(true);
            mostrarProgresso(msg);
            relogio = new javax.swing.Timer(1000, e -> atualizarTextoBarra());
            relogio.start();
        } else {
            barra.setIndeterminate(false);
            barra.setVisible(false);
        }
        barra.getParent().revalidate();
    }

    /**
     * Mensagem do andamento (pode ser chamada de qualquer thread). Se tiver "n/total" (ex.: "3/10"),
     * a barra mostra a porcentagem; senão fica andando (indeterminada) com o tempo decorrido.
     */
    private void mostrarProgresso(String msg) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> mostrarProgresso(msg)); return; }
        etapa = msg == null ? "" : msg.trim();
        lblStatus.setText(msg);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*/\\s*(\\d+)").matcher(etapa);
        if (m.find() && Integer.parseInt(m.group(2)) > 0) {
            int atual = Integer.parseInt(m.group(1)), total = Integer.parseInt(m.group(2));
            barra.setIndeterminate(false);
            barra.setValue(Math.min(100, Math.max(0, atual * 100 / total)));
        } else {
            barra.setIndeterminate(true);
        }
        atualizarTextoBarra();
    }

    private void atualizarTextoBarra() {
        long s = (System.currentTimeMillis() - inicioProcesso) / 1000;
        String tempo = s < 60 ? s + " s" : (s / 60) + " min " + (s % 60) + " s";
        String txt = etapa.length() > 90 ? etapa.substring(0, 87) + "..." : etapa;
        barra.setString((barra.isIndeterminate() ? "" : barra.getValue() + "%  -  ") + txt + "   (" + tempo + ")");
    }

    private void log(String acao, String chave, String cStat, String xMotivo, String detalhe) {
        String loja = cnpjLoja();
        new Thread(() -> repo.log(loja, usuario, autorizadoPor, acao, chave, cStat, xMotivo, detalhe), "log-sefaz").start();
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Notas da SEFAZ", JOptionPane.WARNING_MESSAGE);
    }

    static String causa(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && (t instanceof java.util.concurrent.ExecutionException || t.getMessage() == null)) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    private static String textoAssinatura(String a) {
        if (AssinaturaXmlNFe.VALIDA.equals(a)) return "<font color='#1C7A58'><b>válida</b></font> (XML original do emitente)";
        if (AssinaturaXmlNFe.INVALIDA.equals(a)) return "<font color='#B42828'><b>NÃO CONFERE</b></font> (XML alterado?)";
        if (AssinaturaXmlNFe.SEM_ASSINATURA.equals(a)) return "<font color='#B42828'><b>sem assinatura</b></font>";
        return "-";
    }

    private static String linha(String rotulo, String valor) {
        return "<tr><td><b>" + rotulo + ":</b></td><td>" + valor + "</td></tr>";
    }

    private static Date data(String s) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            return s == null || s.trim().isEmpty() ? null : f.parse(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static TitledBorder borda(String t) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(AZUL, 2), t,
                TitledBorder.LEFT, TitledBorder.TOP, new Font("SansSerif", Font.BOLD, 12), AZUL);
    }

    private static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(F_LABEL);
        return l;
    }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        return b;
    }

    private static JMenuItem itemMenu(String t, Runnable r) {
        JMenuItem i = new JMenuItem(t);
        i.addActionListener(e -> r.run());
        return i;
    }

    private static AbstractAction acao(Runnable r) {
        return new AbstractAction() { public void actionPerformed(java.awt.event.ActionEvent e) { r.run(); } };
    }

    private static void atalho(JComponent c, int tecla, Runnable r) {
        String nome = "sefaz_" + tecla;
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), nome);
        c.getActionMap().put(nome, acao(r));
    }

    // =========================================================================
    // GRADE
    // =========================================================================
    private static class ModeloNotas extends AbstractTableModel {
        private final String[] cols = {"Emissão", "Número", "Série", "Modelo", "Fornecedor (emitente)", "CNPJ",
                "Valor (R$)", "Situação", "Manifestação", "XML", "Assinatura", "Estoque", "Chave de acesso"};
        List<NotaSefaz> dados = new ArrayList<>();

        void setDados(List<NotaSefaz> d) { dados = d; fireTableDataChanged(); }

        public int getRowCount() { return dados.size(); }
        public int getColumnCount() { return cols.length; }
        public String getColumnName(int c) { return cols[c]; }

        @Override public Class<?> getColumnClass(int c) {
            return c == 1 ? Long.class : c == 6 ? BigDecimal.class : c == 0 ? Timestamp.class : String.class;
        }

        public Object getValueAt(int r, int c) {
            NotaSefaz n = dados.get(r);
            switch (c) {
                case 0: return n.dataEmissao;
                case 1: try { return Long.parseLong(n.numero); } catch (Exception e) { return 0L; }
                case 2: return n.serie;
                case 3: return n.descricaoModelo();
                case 4: return n.nomeEmitente.isEmpty() ? "(aguardando resumo)" : n.nomeEmitente;
                case 5: return cnpjFormatado(n.cnpjEmitente);
                case 6: return n.valor;
                case 7: return n.situacao;
                case 8: return n.manifestacao.isEmpty() ? "-" : n.descricaoManifestacao();
                case 9: return n.temXmlCompleto() ? "Completo" : "Resumo";
                case 10: return AssinaturaXmlNFe.VALIDA.equals(n.assinatura) ? "Válida"
                        : AssinaturaXmlNFe.INVALIDA.equals(n.assinatura) ? "NÃO CONFERE"
                        : AssinaturaXmlNFe.SEM_ASSINATURA.equals(n.assinatura) ? "Sem assinatura" : "-";
                case 11: return n.integrada() ? "Integrada " + DATA_HORA.format(n.dataImportacao) : "Pendente";
                default: return n.chave;
            }
        }
    }

    /** Texto do XML respeitando o encoding declarado (a NF-e é UTF-8, mas há arquivos em ISO-8859-1). */
    static String lerTextoXml(byte[] b) {
        java.nio.charset.Charset cs = StandardCharsets.UTF_8;
        String inicio = new String(b, 0, Math.min(b.length, 200), StandardCharsets.US_ASCII);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("encoding\\s*=\\s*[\"']([A-Za-z0-9_\\-]+)[\"']").matcher(inicio);
        if (m.find()) {
            try { cs = java.nio.charset.Charset.forName(m.group(1)); } catch (Exception ignored) { }
        }
        String xml = new String(b, cs);
        if (xml.startsWith("\uFEFF")) xml = xml.substring(1);
        // a declaração é removida: o texto já está decodificado e será gravado/lido como UTF-8
        return xml.replaceFirst("^\\s*<\\?xml[^>]*\\?>", "");
    }

    static String cnpjFormatado(String c) {
        if (c == null || c.length() != 14) return c == null ? "" : c;
        return c.substring(0, 2) + "." + c.substring(2, 5) + "." + c.substring(5, 8) + "/" + c.substring(8, 12) + "-" + c.substring(12);
    }

    private class Render extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            Object mostrar = v;
            if (v instanceof Timestamp) mostrar = DATA.format((Timestamp) v);
            else if (v instanceof BigDecimal) mostrar = MOEDA.format(v);
            Component comp = super.getTableCellRendererComponent(t, mostrar, sel, foco, r, c);
            NotaSefaz n = modelo.dados.get(t.convertRowIndexToModel(r));
            setHorizontalAlignment(c == 1 || c == 6 ? SwingConstants.RIGHT : c == 2 || c == 3 || c == 9 ? SwingConstants.CENTER : SwingConstants.LEFT);
            setFont(getFont().deriveFont(c == 11 || c == 7 ? Font.BOLD : Font.PLAIN));
            if (!sel) {
                Color fundo = Color.WHITE, letra = Color.BLACK;
                if (!NotaSefaz.AUTORIZADA.equals(n.situacao)) { fundo = new Color(255, 225, 225); letra = VERMELHO; }
                else if (n.integrada()) fundo = new Color(225, 244, 232);
                else if (!n.temXmlCompleto()) fundo = new Color(255, 246, 222);
                comp.setBackground(fundo);
                comp.setForeground(letra);
                if (c == 11 && n.integrada()) comp.setForeground(VERDE);
                if (c == 11 && !n.integrada() && NotaSefaz.AUTORIZADA.equals(n.situacao)) comp.setForeground(LARANJA);
                if (c == 10 && !AssinaturaXmlNFe.VALIDA.equals(n.assinatura) && !n.assinatura.isEmpty()) comp.setForeground(VERMELHO);
            }
            return comp;
        }
    }
}
