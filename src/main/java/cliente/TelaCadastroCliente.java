package cliente;

import consulta.CepService;
import consulta.ConsultaCnpjService;
import consulta.DadosCnpj;
import fiscal.CodigoMunicipio;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.*;
import java.util.HashSet;
import java.util.Set;

/**
 * Cadastro de Clientes (tela independente) com consultas automaticas.
 *
 * Ao digitar um CNPJ completo e valido, a tela busca sozinha:
 *   1. se o cliente ja existe no banco (evita duplicado);
 *   2. Receita Federal  - razao social, endereco, telefone, e-mail, situacao;
 *   3. IBGE             - codigo do municipio (obrigatorio na NF-e);
 *   4. SEFAZ            - Inscricao Estadual e situacao no cadastro do ICMS (precisa do certificado A1).
 * O botao Sintegra abre o site para conferencia manual da IE.
 *
 * Grava na mesma tabela "cadastro" usada pelo PDV, com as mesmas colunas, entao o cliente
 * cadastrado aqui aparece normalmente nas vendas.
 *
 * Para abrir: {@code TelaCadastroCliente.abrir();}  ou rode o main desta classe.
 */
public class TelaCadastroCliente extends JFrame {

    private static final long serialVersionUID = 1L;

    // ---- cores / fontes
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);
    private static final Color CINZA = new Color(110, 120, 132);
    private static final Color FUNDO = new Color(244, 246, 249);
    private static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONTE_B = new Font("Segoe UI", Font.BOLD, 12);

    private static final String[] UFS = {"", "AC", "AL", "AM", "AP", "BA", "CE", "DF", "ES", "GO", "MA", "MG", "MS", "MT",
            "PA", "PB", "PE", "PI", "PR", "RJ", "RN", "RO", "RR", "RS", "SC", "SE", "SP", "TO"};
    private static final String FILIAL_PADRAO = "000701";

    // ---- pesquisa
    private final JTextField txtBusca = new JTextField(30);
    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"Codigo", "Nome", "CPF/CNPJ", "Telefone", "Cidade/UF", "Status"}, 0) {
        private static final long serialVersionUID = 1L;
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);

    // ---- ficha
    private final JTextField txtCodigo = new JTextField(6);
    private final JComboBox<String> cbTipo = new JComboBox<>(new String[]{"Juridica", "Fisica"});
    private final JComboBox<String> cbStatus = new JComboBox<>(new String[]{"Ativo", "Inativo"});
    private final JTextField txtDoc = new JTextField(18);
    private final JTextField txtRgIe = new JTextField(14);
    private final JTextField txtNome = new JTextField(40);
    private final JTextField txtTelefone = new JTextField(15);
    private final JTextField txtEmail = new JTextField(25);
    private final JTextField txtCep = new JTextField(9);
    private final JTextField txtEndereco = new JTextField(35);
    private final JTextField txtComplemento = new JTextField(20);
    private final JTextField txtBairro = new JTextField(20);
    private final JTextField txtCidade = new JTextField(20);
    private final JComboBox<String> cbUf = new JComboBox<>(UFS);
    private final JTextField txtIbge = new JTextField(7);
    private final JLabel lblDoc = new JLabel(" ");

    // ---- consultas
    private final JLabel stBanco = status("aguardando documento");
    private final JLabel stReceita = status("aguardando CNPJ");
    private final JLabel stSefaz = status("aguardando CNPJ");
    private final JLabel stIbge = status("aguardando CEP / cidade");
    /** 1.10.0: coordenadas do endereco para o Mapa / Rota dos equipamentos. */
    private final JLabel stMapa = status("busca ao achar o CEP e ao salvar");
    /** 1.10.0: busca o CEP sozinho 3 segundos depois de digitar os 8 numeros. */
    private final javax.swing.Timer timerCep = new javax.swing.Timer(3000, e -> buscarCepAutomatico());
    private String ultimoCepBuscado = "";
    private final JTextArea txtResumo = new JTextArea(9, 30);
    private final JButton btnReceita = botao("Consultar", AZUL);
    private final JButton btnSefaz = botao("Consultar", AZUL);
    private final JButton btnSintegra = botao("Abrir", AZUL);
    private final JButton btnIbge = botao("Buscar", AZUL);
    private final JButton btnCep = botao("CEP", VERDE);
    private final JButton btnTudo = botao("Consultar tudo", VERDE);

    // ---- acoes
    private final JButton btnNovo = botao("Novo (F5)", new Color(70, 130, 180));
    private final JButton btnSalvar = botao("Salvar (F10)", VERDE);
    private final JButton btnInativar = botao("Inativar", VERMELHO);
    private final JButton btnFechar = botao("Fechar", CINZA);

    private int idAtual = 0;
    private String ultimoAutomatico = "";
    private boolean carregando = false;
    private transient SwingWorker<Void, Runnable> consultaEmAndamento;
    private final Timer gatilho;

    public TelaCadastroCliente() {
        super("Cadastro de Clientes - Consultas Receita / SEFAZ / Sintegra / IBGE");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getContentPane().setBackground(cadastro.EstiloCadastro.FUNDO);
        setLayout(new BorderLayout());

        // 1.9.4: visual igual ao do VendasNFe - barra no topo, LISTA à esquerda e FICHA à direita (com divisória)
        add(montarBotoes(), BorderLayout.NORTH);
        add(cadastro.EstiloCadastro.divisao(montarPesquisa(),
                cadastro.EstiloCadastro.ficha(cadastro.EstiloCadastro.cabecalho("Cliente", lblCabCodigo, lblNfe),
                        montarFicha(), montarConsultas())), BorderLayout.CENTER);

        // consulta automatica: dispara 500 ms depois de parar de digitar o documento
        gatilho = new Timer(500, e -> automatico());
        gatilho.setRepeats(false);
        ligarEventos();
        limpar();

        setSize(1180, 720);
        setMinimumSize(new Dimension(1000, 620));
        setLocationRelativeTo(null);
        SwingUtilities.invokeLater(() -> { pesquisar(); txtDoc.requestFocusInWindow(); });
    }

    /** Abre a tela (pode ser chamado de qualquer menu). */
    public static TelaCadastroCliente abrir() {
        TelaCadastroCliente t = new TelaCadastroCliente();
        t.setVisible(true);
        return t;
    }

    public static void main(String[] args) {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
        SwingUtilities.invokeLater(() -> {
            TelaCadastroCliente t = abrir();
            t.setDefaultCloseOperation(EXIT_ON_CLOSE);
        });
    }

    // ==================================================================
    // MONTAGEM DA TELA
    // ==================================================================

    // 1.9.4: cabeçalho da ficha (código) e situação para NF-e, como no VendasNFe
    private final JLabel lblCabCodigo = new JLabel("(novo)");
    private final JLabel lblNfe = new JLabel(" ");
    private final JCheckBox chkInativos = new JCheckBox("Mostrar inativos");

    private JComponent montarPesquisa() {
        tabela.setFont(cadastro.EstiloCadastro.FONTE);
        tabela.setRowHeight(24);
        tabela.getTableHeader().setFont(cadastro.EstiloCadastro.FONTE_B);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setShowVerticalLines(false);
        tabela.setSelectionBackground(new Color(220, 235, 252));
        tabela.setSelectionForeground(Color.BLACK);
        tabela.setFillsViewportHeight(true);
        tabela.setAutoCreateRowSorter(true);
        int[] larg = {50, 230, 125, 95, 130, 55};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        chkInativos.addActionListener(e -> pesquisar());
        // clicou na linha: abre o cliente na ficha (igual ao VendasNFe)
        tabela.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && tabela.getSelectedRow() >= 0 && !carregando) {
                int v = tabela.getSelectedRow();   // um clique só carrega; duplo clique/Enter também consulta a Receita
                carregar((Integer) modelo.getValueAt(tabela.convertRowIndexToModel(v), 0));
            }
        });
        JPanel c = new JPanel(new BorderLayout(4, 6));
        c.add(cadastro.EstiloCadastro.linhaBusca(txtBusca, "nome, CPF/CNPJ ou código", this::pesquisar, chkInativos), BorderLayout.NORTH);
        c.add(new JScrollPane(tabela));
        return cadastro.EstiloCadastro.quadro("Lista de clientes", c);
    }

    private cadastro.EstiloCadastro.Form montarFicha() {
        cadastro.EstiloCadastro.Form f = new cadastro.EstiloCadastro.Form();
        txtCodigo.setEditable(false);
        txtCodigo.setBackground(new Color(236, 239, 243));
        txtIbge.setToolTipText("Codigo IBGE do municipio (7 numeros) - obrigatorio na NF-e");
        txtDoc.setToolTipText("Digite o CNPJ: a tela consulta Receita, IBGE e SEFAZ sozinha");
        txtDoc.setFont(FONTE_B.deriveFont(13f));
        lblDoc.setFont(FONTE.deriveFont(11f));
        txtDoc.setMinimumSize(new Dimension(160, txtDoc.getPreferredSize().height));
        txtDoc.setPreferredSize(new Dimension(170, txtDoc.getPreferredSize().height));
        txtRgIe.setMinimumSize(new Dimension(120, txtRgIe.getPreferredSize().height));
        txtCep.setMinimumSize(new Dimension(90, txtCep.getPreferredSize().height));
        txtCep.setPreferredSize(new Dimension(100, txtCep.getPreferredSize().height));
        lblDoc.setPreferredSize(new Dimension(50, 16));
        txtIbge.setMinimumSize(new Dimension(80, txtIbge.getPreferredSize().height));
        txtIbge.setPreferredSize(new Dimension(80, txtIbge.getPreferredSize().height));   // texto longo nao alarga as colunas
        for (JComboBox<?> cb : new JComboBox<?>[]{cbTipo, cbStatus, cbUf}) {
            Dimension dm = new Dimension(cb == cbUf ? 70 : 110, cb.getPreferredSize().height);
            cb.setMinimumSize(dm);
            cb.setPreferredSize(dm);
        }

        // 1.9.4: seções iguais ao cadastro de clientes do VendasNFe
        JButton bReceita = cadastro.EstiloCadastro.botaoCampo("Receita", () -> consultarTudo(true));
        bReceita.setToolTipText("Busca o CNPJ na Receita Federal e preenche a ficha");
        JButton bCep = cadastro.EstiloCadastro.botaoCampo("Buscar CEP", () -> btnCep.doClick());
        f.secao("Identificação")
                .campo("Tipo", cbTipo, 1, 0).campo("Situação", cbStatus, 1, 0).linha()
                .campo("CPF / CNPJ *", comBotoes(txtDoc, bReceita, btnSintegraMini()), 5, 1).linha()
                .campo("", lblDoc, 5, 1).linha()
                .campo("Nome / Razão Social *", txtNome, 5, 1).linha()
                .campo("Inscrição Est. / RG", txtRgIe, 1, 0.5).campo("Telefone", txtTelefone, 1, 0.5).linha()
                .campo("E-mail", txtEmail, 5, 1)
                .secao("Endereço (obrigatório para NF-e)")
                .campo("CEP", comBotoes(txtCep, bCep), 1, 0).linha()
                .campo("Logradouro, nº", txtEndereco, 5, 1).linha()
                .campo("Complemento", txtComplemento, 1, 0.5).campo("Bairro", txtBairro, 1, 0.5).linha()
                .campo("Cidade", txtCidade, 1, 1).campo("Cód. IBGE", txtIbge, 1, 0).campo("UF", cbUf, 1, 0).linha();
        txtDoc.setFont(cadastro.EstiloCadastro.FONTE_B);
        lblDoc.setFont(cadastro.EstiloCadastro.FONTE.deriveFont(11.5f));
        // mantém o atualizador do documento e do NF-e em dia
        javax.swing.event.DocumentListener nfe = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { atualizarNfe(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { atualizarNfe(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { atualizarNfe(); }
        };
        for (JTextField t : new JTextField[]{txtDoc, txtNome, txtEndereco, txtBairro, txtCidade, txtIbge, txtCodigo})
            t.getDocument().addDocumentListener(nfe);
        cbUf.addActionListener(e -> atualizarNfe());
        return f;
    }

    /** 1.9.4: cabeçalho mostra o código e se os dados obrigatórios da NF-e estão completos (igual ao VendasNFe). */
    private void atualizarNfe() {
        String cod = txtCodigo.getText().trim();
        lblCabCodigo.setText(cod.isEmpty() ? "(novo)" : "código " + cod);
        java.util.List<String> falta = new java.util.ArrayList<>();
        if (txtDoc.getText().replaceAll("\\D", "").isEmpty()) falta.add("CPF/CNPJ");
        if (txtNome.getText().trim().isEmpty()) falta.add("nome");
        if (txtEndereco.getText().trim().isEmpty()) falta.add("logradouro");
        if (txtBairro.getText().trim().isEmpty()) falta.add("bairro");
        if (txtCidade.getText().trim().isEmpty()) falta.add("cidade");
        Object uf = cbUf.getSelectedItem();
        if (uf == null || uf.toString().trim().isEmpty()) falta.add("UF");
        if (txtIbge.getText().replaceAll("\\D", "").length() != 7) falta.add("cód. IBGE");
        if (falta.isEmpty()) {
            lblNfe.setText("✔ Pronto para NF-e");
            lblNfe.setForeground(cadastro.EstiloCadastro.VERDE);
        } else {
            lblNfe.setText("Para NF-e falta: " + String.join(", ", falta));
            lblNfe.setForeground(cadastro.EstiloCadastro.LARANJA);
        }
    }

    private JButton btnSintegraMini;
    private JButton btnSintegraMini() {
        btnSintegraMini = botao("Sintegra", AZUL);
        btnSintegraMini.setToolTipText("Abre o Sintegra para conferir a Inscricao Estadual (o documento e copiado)");
        return btnSintegraMini;
    }

    private JComponent montarConsultas() {
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.setBackground(Color.WHITE);
        p.setBorder(titulo("Consultas automaticas"));
        p.setPreferredSize(new Dimension(390, 300));   // 1.9.4: fica embaixo da ficha

        JPanel g = new JPanel(new GridBagLayout());
        g.setOpaque(false);
        int y = 0;
        itemConsulta(g, y++, "Cadastro (banco)", stBanco, null);
        itemConsulta(g, y++, "Receita Federal", stReceita, btnReceita);
        itemConsulta(g, y++, "SEFAZ (cad. ICMS)", stSefaz, btnSefaz);
        itemConsulta(g, y++, "Sintegra", status("conferencia manual no site"), btnSintegra);
        itemConsulta(g, y++, "IBGE (municipio)", stIbge, btnIbge);
        itemConsulta(g, y++, "Mapa (coordenadas)", stMapa, null);
        p.add(g, BorderLayout.NORTH);

        txtResumo.setEditable(false);
        txtResumo.setLineWrap(true);
        txtResumo.setWrapStyleWord(true);
        txtResumo.setFont(new Font("Consolas", Font.PLAIN, 11));
        txtResumo.setBackground(new Color(250, 251, 253));
        JScrollPane sp = new JScrollPane(txtResumo);
        sp.setBorder(BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)),
                "Detalhes das consultas", TitledBorder.LEFT, TitledBorder.TOP, FONTE_B, AZUL));
        p.add(sp, BorderLayout.CENTER);

        btnReceita.setToolTipText("Busca o CNPJ na Receita Federal e preenche a ficha");
        btnSefaz.setToolTipText("Consulta IE e situacao no cadastro de contribuintes do ICMS (usa o certificado A1)");
        btnSintegra.setToolTipText("Abre o Sintegra no navegador (o documento e copiado)");
        btnIbge.setToolTipText("Procura o codigo IBGE pelo CEP ou cidade/UF");
        btnCep.setToolTipText("Busca o endereco e o codigo IBGE pelo CEP");
        btnTudo.setToolTipText("Refaz todas as consultas para o documento digitado");
        return p;
    }

    private static void itemConsulta(JPanel g, int y, String nome, JLabel st, JButton b) {
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 2, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.gridy = y;
        c.gridx = 0;
        JLabel l = new JLabel(nome);
        l.setFont(FONTE_B);
        l.setPreferredSize(new Dimension(118, 20));
        g.add(l, c);
        c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        g.add(st, c);
        c.gridx = 2; c.weightx = 0; c.fill = GridBagConstraints.NONE;
        if (b != null) g.add(b, c);
    }

    /** 1.9.4: barra no topo igual ao VendasNFe (Novo F7, Salvar F8, Receita, SEFAZ, Sintegra, CEP...). */
    private JComponent montarBotoes() {
        JToolBar b = cadastro.EstiloCadastro.barra();
        b.add(cadastro.EstiloCadastro.botaoBarra("Novo (F7)", this::novo));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoPrincipal("Salvar (F8)", this::salvar));
        b.addSeparator();
        b.add(cadastro.EstiloCadastro.botaoBarra("Consultar CNPJ na Receita", () -> consultarTudo(true)));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Consultar IE (SEFAZ)", this::consultarSefazManual));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Sintegra", this::abrirSintegra));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Buscar CEP", () -> buscarCep(true)));
        b.addSeparator();
        b.add(cadastro.EstiloCadastro.botaoBarra("Inativar", this::inativar));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Excluir", this::excluirCliente));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Clientes excluídos", this::abrirExcluidos));
        b.addSeparator(new Dimension(6, 0));
        b.add(cadastro.EstiloCadastro.botaoBarra("Atualizar lista", this::pesquisar));
        b.add(Box.createHorizontalGlue());
        b.add(cadastro.EstiloCadastro.botaoBarra("Fechar", this::dispose));
        return b;
    }

    // ==================================================================
    // EVENTOS
    // ==================================================================

    private void ligarEventos() {
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) abrirSelecionado(); }
        });
        tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "abrir");
        tabela.getActionMap().put("abrir", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { abrirSelecionado(); }
        });

        // documento: tipo de pessoa + validacao + consulta automatica
        txtDoc.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { docMudou(); }
            @Override public void removeUpdate(DocumentEvent e) { docMudou(); }
            @Override public void changedUpdate(DocumentEvent e) { docMudou(); }
        });
        txtDoc.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { formatarDoc(); }
        });
        txtCep.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                String c = dig(txtCep.getText());
                if (c.length() == 8) {
                    if (!c.equals(ultimoCepBuscado)) { timerCep.stop(); buscarCep(true); }
                    else txtCep.setText(CepService.formatar(c));
                }
            }
        });
        // 1.10.0: digitou o CEP -> 3 segundos depois busca sozinho (so quando o usuario digita no campo)
        timerCep.setRepeats(false);
        txtCep.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { mudou(); }
            @Override public void removeUpdate(DocumentEvent e) { mudou(); }
            @Override public void changedUpdate(DocumentEvent e) { mudou(); }
            private void mudou() {
                if (!txtCep.isFocusOwner()) return;
                String c = dig(txtCep.getText());
                if (c.length() == 8 && !c.equals(ultimoCepBuscado)) {
                    timerCep.restart();
                    setSt(stIbge, "CEP digitado - buscando em 3 segundos...", LARANJA);
                } else timerCep.stop();
            }
        });

        btnTudo.addActionListener(e -> { ultimoAutomatico = ""; consultarTudo(true); });
        btnReceita.addActionListener(e -> consultarTudo(true));
        btnSefaz.addActionListener(e -> consultarSefazManual());
        btnSintegra.addActionListener(e -> abrirSintegra());
        btnSintegraMini.addActionListener(e -> abrirSintegra());
        btnCep.addActionListener(e -> buscarCep(true));
        btnIbge.addActionListener(e -> buscarIbge(true));
        btnNovo.addActionListener(e -> novo());
        btnSalvar.addActionListener(e -> salvar());
        btnInativar.addActionListener(e -> inativar());
        btnFechar.addActionListener(e -> dispose());

        JRootPane rp = getRootPane();
        rp.registerKeyboardAction(e -> novo(), KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        rp.registerKeyboardAction(e -> salvar(), KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        rp.registerKeyboardAction(e -> novo(), KeyStroke.getKeyStroke(KeyEvent.VK_F7, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        rp.registerKeyboardAction(e -> salvar(), KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        rp.registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    private void docMudou() {
        if (carregando) return;
        String d = dig(txtDoc.getText());
        if (d.length() == 11) {
            cbTipo.setSelectedItem("Fisica");
            marcarDoc(util.ClienteDocumento.valido(d) ? "CPF valido" : "CPF invalido - confira os numeros",
                    util.ClienteDocumento.valido(d) ? VERDE : VERMELHO);
        } else if (d.length() == 14) {
            cbTipo.setSelectedItem("Juridica");
            boolean ok = ConsultaCnpjService.cnpjValido(d);
            marcarDoc(ok ? "CNPJ valido - consultando..." : "CNPJ invalido - confira os numeros", ok ? VERDE : VERMELHO);
        } else {
            marcarDoc(d.isEmpty() ? " " : d.length() + " numeros digitados (CPF = 11, CNPJ = 14)", CINZA);
        }
        gatilho.restart();
    }

    private void marcarDoc(String t, Color c) {
        lblDoc.setText(t);
        lblDoc.setForeground(c);
    }

    private void formatarDoc() {
        String d = dig(txtDoc.getText());
        String f = d.length() == 14 ? DadosCnpj.formatarCnpj(d) : d.length() == 11 ? formatarCpf(d) : null;
        if (f != null && !f.equals(txtDoc.getText())) {
            carregando = true;
            try { txtDoc.setText(f); } finally { carregando = false; }
        }
    }

    // ==================================================================
    // CONSULTA AUTOMATICA
    // ==================================================================

    /** Chamado pelo timer quando o usuario para de digitar o documento. */
    private void automatico() {
        String d = dig(txtDoc.getText());
        boolean completo = (d.length() == 14 && ConsultaCnpjService.cnpjValido(d))
                || (d.length() == 11 && util.ClienteDocumento.valido(d));
        if (!completo || d.equals(ultimoAutomatico)) return;
        ultimoAutomatico = d;
        formatarDoc();
        consultarTudo(false);
    }

    /**
     * Consulta banco, Receita, IBGE e SEFAZ em segundo plano, atualizando a tela a cada etapa.
     * @param manual true = clicou no botao (mostra mensagens); false = automatico (silencioso)
     */
    private void consultarTudo(boolean manual) {
        String d = dig(txtDoc.getText());
        if (d.length() != 14 && d.length() != 11) {
            if (manual) aviso("Digite o CPF (11 numeros) ou CNPJ (14 numeros).", txtDoc);
            return;
        }
        boolean cnpj = d.length() == 14;
        if (cnpj ? !ConsultaCnpjService.cnpjValido(d) : !util.ClienteDocumento.valido(d)) {
            if (manual) aviso((cnpj ? "CNPJ" : "CPF") + " invalido. Confira os numeros.", txtDoc);
            return;
        }
        ultimoAutomatico = d;

        // 1) ja existe no banco?
        if (!jaCadastradoPergunta(d)) return;

        if (!cnpj) {
            setSt(stReceita, "CPF: a Receita nao tem consulta publica", CINZA);
            setSt(stSefaz, "clique em Consultar (produtor rural)", CINZA);
            resumo("CPF " + formatarCpf(d) + "\nA Receita nao disponibiliza dados de CPF: preencha a ficha.\n"
                    + "Se for produtor rural com IE, use SEFAZ > Consultar.");
            return;
        }

        if (consultaEmAndamento != null && !consultaEmAndamento.isDone()) consultaEmAndamento.cancel(true);
        final boolean sobrescrever = idAtual == 0;   // cliente novo: preenche tudo; existente: so campos vazios
        final String ufTela = nvl((String) cbUf.getSelectedItem());
        final StringBuilder det = new StringBuilder();
        setSt(stReceita, "consultando...", LARANJA);
        setSt(stSefaz, "aguardando Receita...", CINZA);
        btnTudo.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        consultaEmAndamento = new SwingWorker<Void, Runnable>() {
            @Override protected Void doInBackground() {
                // 2) Receita Federal
                DadosCnpj r = null;
                try {
                    r = ConsultaCnpjService.consultar(d);
                    final DadosCnpj rf = r;
                    publish(() -> aplicarReceita(rf, sobrescrever, det));
                } catch (Exception ex) {
                    final String m = msg(ex);
                    publish(() -> { setSt(stReceita, "falhou: " + curto(m), VERMELHO); det.append("RECEITA: ").append(m).append("\n\n"); });
                }
                if (isCancelled()) return null;

                // 3) IBGE
                String uf = r != null ? r.uf : "";
                String ibge = r != null && CodigoMunicipio.valido(r.codigoIbge) ? r.codigoIbge : "";
                if (ibge.isEmpty() && r != null) ibge = CodigoMunicipio.resolver(r.cep, r.cidade, r.uf);
                final String ib = ibge;
                publish(() -> {
                    if (CodigoMunicipio.valido(ib)) {
                        if (sobrescrever || txtIbge.getText().trim().isEmpty()) txtIbge.setText(ib);
                        setSt(stIbge, "OK: " + ib, VERDE);
                    } else if (!CodigoMunicipio.valido(dig(txtIbge.getText()))) {
                        setSt(stIbge, "nao encontrado - use CEP ou digite", LARANJA);
                    }
                });
                if (isCancelled()) return null;

                // 4) SEFAZ (cadastro do ICMS)
                if (uf == null || uf.isEmpty()) uf = ufTela;
                final String ufF = uf;
                if (!ConsultaCadastroSefaz.ufAtendida(uf)) {
                    publish(() -> setSt(stSefaz, nvl(ufF).isEmpty() ? "UF nao informada - use Sintegra"
                            : "UF " + ufF + " sem web service - use Sintegra", CINZA));
                    return null;
                }
                servico.CertificadoA1Service cert;
                try {
                    cert = certificado();
                } catch (Exception ex) {
                    final String m = msg(ex);
                    publish(() -> { setSt(stSefaz, "sem certificado - use Sintegra", CINZA); det.append("SEFAZ: ").append(m).append("\n\n"); });
                    return null;
                }
                publish(() -> setSt(stSefaz, "consultando SEFAZ-" + ufF + "...", LARANJA));
                try {
                    ConsultaCadastroSefaz.Resultado s = ConsultaCadastroSefaz.consultar(uf, d, cert);
                    publish(() -> aplicarSefaz(s, sobrescrever, det));
                } catch (Exception ex) {
                    final String m = msg(ex);
                    publish(() -> { setSt(stSefaz, "falhou: " + curto(m), VERMELHO); det.append("SEFAZ: ").append(m).append("\n\n"); });
                }
                return null;
            }

            @Override protected void process(java.util.List<Runnable> passos) {
                if (isCancelled()) return;
                for (Runnable p : passos) p.run();
                resumo(det.toString());
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnTudo.setEnabled(true);
                if (isCancelled()) return;
                resumo(det.toString());
                if (dig(txtDoc.getText()).length() == 14) marcarDoc("CNPJ valido - consultas concluidas (veja os detalhes ao lado), confira e clique em Salvar", VERDE);
                if (txtNome.getText().trim().isEmpty()) txtNome.requestFocusInWindow();
            }
        };
        consultaEmAndamento.execute();
    }

    private void aplicarReceita(DadosCnpj r, boolean sobrescrever, StringBuilder det) {
        preencher(txtNome, r.razaoSocial, 100, sobrescrever);
        preencher(txtRgIe, r.inscricaoEstadual, 20, sobrescrever);
        preencher(txtTelefone, r.telefone, 20, sobrescrever);
        preencher(txtEmail, r.email == null ? "" : r.email.toLowerCase(), 150, sobrescrever);
        preencher(txtCep, r.cepFormatado(), 20, sobrescrever);
        preencher(txtEndereco, r.enderecoComNumero(), 150, sobrescrever);
        preencher(txtComplemento, r.complemento, 50, sobrescrever);
        preencher(txtBairro, r.bairro, 50, sobrescrever);
        preencher(txtCidade, r.cidade, 50, sobrescrever);
        if (!nvl(r.uf).isEmpty() && (sobrescrever || nvl((String) cbUf.getSelectedItem()).isEmpty())) cbUf.setSelectedItem(r.uf.toUpperCase());
        if (sobrescrever) cbStatus.setSelectedItem(r.ativa() ? "Ativo" : "Inativo");

        setSt(stReceita, r.ativa() ? "OK: " + nvl(r.situacao, "ATIVA") : "ATENCAO: " + r.situacao, r.ativa() ? VERDE : VERMELHO);
        det.append("RECEITA FEDERAL (").append(nvl(r.fonte)).append(")\n")
           .append(" Razao: ").append(nvl(r.razaoSocial)).append('\n');
        if (!nvl(r.nomeFantasia).isEmpty()) det.append(" Fantasia: ").append(r.nomeFantasia).append('\n');
        det.append(" Situacao: ").append(nvl(r.situacao)).append(nvl(r.dataSituacao).isEmpty() ? "" : " desde " + r.dataSituacao).append('\n');
        if (!nvl(r.motivoSituacao).isEmpty()) det.append(" Motivo: ").append(r.motivoSituacao).append('\n');
        if (!nvl(r.dataAbertura).isEmpty()) det.append(" Abertura: ").append(r.dataAbertura).append('\n');
        if (!nvl(r.atividadePrincipal).isEmpty()) det.append(" Atividade: ").append(r.atividadePrincipal).append('\n');
        if (!r.descricaoRegime().isEmpty()) det.append(" Regime: ").append(r.descricaoRegime()).append('\n');
        if (!nvl(r.inscricaoEstadual).isEmpty()) det.append(" IE: ").append(r.inscricaoEstadual).append('\n');
        det.append('\n');
    }

    private void aplicarSefaz(ConsultaCadastroSefaz.Resultado s, boolean sobrescrever, StringBuilder det) {
        det.append("SEFAZ - CADASTRO ICMS\n Retorno: ").append(s.cStat).append(" - ").append(s.xMotivo).append('\n');
        if (!s.encontrou()) {
            setSt(stSefaz, s.cStat + " - " + curto(s.xMotivo), LARANJA);
            det.append(" Sem inscricao estadual nesta UF (pode ser nao contribuinte: IE = ISENTO ou vazio).\n\n");
            return;
        }
        ConsultaCadastroSefaz.Contribuinte c = s.principal();
        for (ConsultaCadastroSefaz.Contribuinte x : s.contribuintes) {
            det.append(" IE ").append(x.ie).append(" - ").append(x.situacaoTexto())
               .append(x.regime.isEmpty() ? "" : " - " + x.regime).append('\n');
        }
        if (!c.municipio.isEmpty()) det.append(" Endereco SEFAZ: ").append(c.enderecoComNumero()).append(" - ")
                .append(c.bairro).append(" - ").append(c.municipio).append('/').append(c.uf).append('\n');
        det.append('\n');

        // A IE da SEFAZ e a oficial: substitui a da Receita (ou campo vazio)
        if (!c.ie.isEmpty() && (sobrescrever || txtRgIe.getText().trim().isEmpty())) txtRgIe.setText(c.ie);
        preencher(txtNome, c.nome, 100, false);
        preencher(txtEndereco, c.enderecoComNumero(), 150, false);
        preencher(txtBairro, c.bairro, 50, false);
        preencher(txtCidade, c.municipio, 50, false);
        if (CodigoMunicipio.valido(c.codMunicipio) && txtIbge.getText().trim().isEmpty()) {
            txtIbge.setText(c.codMunicipio);
            setSt(stIbge, "OK (SEFAZ): " + c.codMunicipio, VERDE);
        }
        setSt(stSefaz, (c.habilitado() ? "HABILITADO" : "NAO HABILITADO") + " - IE " + c.ie, c.habilitado() ? VERDE : VERMELHO);
    }

    /** Botao SEFAZ: consulta por CNPJ, CPF ou, se vazio, pela IE digitada. */
    private void consultarSefazManual() {
        String uf = nvl((String) cbUf.getSelectedItem());
        if (uf.isEmpty()) { aviso("Escolha a UF do cliente antes de consultar a SEFAZ.", cbUf); return; }
        if (!ConsultaCadastroSefaz.ufAtendida(uf)) {
            aviso("A consulta direta na SEFAZ esta configurada para SP, RS, AC, PB, RN e SC.\n"
                    + "Para " + uf + " use o botao Sintegra.", btnSintegra);
            return;
        }
        String doc = dig(txtDoc.getText());
        if (doc.length() != 14 && doc.length() != 11) doc = dig(txtRgIe.getText());
        if (doc.isEmpty()) { aviso("Digite o CNPJ, CPF ou IE para consultar.", txtDoc); return; }
        final String d = doc;
        final StringBuilder det = new StringBuilder();
        setSt(stSefaz, "consultando SEFAZ-" + uf + "...", LARANJA);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<ConsultaCadastroSefaz.Resultado, Void>() {
            @Override protected ConsultaCadastroSefaz.Resultado doInBackground() throws Exception {
                return ConsultaCadastroSefaz.consultar(uf, d, certificado());
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    aplicarSefaz(get(), idAtual == 0, det);
                    resumo(det.toString());
                } catch (Exception ex) {
                    String m = msg(ex);
                    setSt(stSefaz, "falhou: " + curto(m), VERMELHO);
                    resumo("SEFAZ: " + m);
                    JOptionPane.showMessageDialog(TelaCadastroCliente.this, m, "Consulta SEFAZ", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    /** Certificado A1 configurado no emitente (mesmo da NF-e). */
    private static servico.CertificadoA1Service certificado() throws Exception {
        try {
            fiscal.ConfigFiscal.carregar();
        } catch (Exception ex) {
            throw new IllegalStateException("Configuracao fiscal do emitente nao encontrada: " + msg(ex));
        }
        return fiscal.sefaz.SefazNfeClient.certificado();
    }

    /** Se o documento ja existe no banco, pergunta se quer abrir o cliente. false = parar a consulta. */
    private boolean jaCadastradoPergunta(String d) {
        try (Connection c = conexao()) {
            util.ClienteDocumento.Existente ja = util.ClienteDocumento.buscar(c, d, idAtual);
            if (ja == null) {
                setSt(stBanco, idAtual > 0 ? "cliente " + idAtual + " aberto" : "novo - nao cadastrado", VERDE);
                return true;
            }
            setSt(stBanco, "JA CADASTRADO: " + curto(ja.toString()), LARANJA);
            int op = JOptionPane.showOptionDialog(this, "Este documento ja esta cadastrado:\n\n" + ja
                            + "\n\nDeseja abrir este cliente?",
                    "Cliente ja cadastrado", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                    new Object[]{"Abrir cliente", "Continuar sem abrir"}, "Abrir cliente");
            if (op == 0) {
                carregar(ja.id);
                consultarTudoDepoisDeAbrir();
                return false;
            }
            return true;
        } catch (Exception ex) {
            setSt(stBanco, "erro: " + curto(msg(ex)), VERMELHO);
            return true;
        }
    }

    /** Depois de abrir um cliente existente, atualiza as consultas (sem sobrescrever o que ja tem). */
    private void consultarTudoDepoisDeAbrir() {
        SwingUtilities.invokeLater(() -> {
            ultimoAutomatico = dig(txtDoc.getText());
            if (ultimoAutomatico.length() == 14) consultarTudo(false);
        });
    }

    // ==================================================================
    // CEP / IBGE / SINTEGRA
    // ==================================================================

    private void buscarCepAutomatico() {
        String c = dig(txtCep.getText());
        if (c.length() == 8 && !c.equals(ultimoCepBuscado)) buscarCep(true);
    }

    private void buscarCep(boolean avisar) {
        String cep = dig(txtCep.getText());
        if (cep.length() != 8) { if (avisar) aviso("Digite o CEP com 8 numeros.", txtCep); return; }
        timerCep.stop();
        ultimoCepBuscado = cep;
        setSt(stIbge, "consultando CEP...", LARANJA);
        new SwingWorker<CepService.Endereco, Void>() {
            @Override protected CepService.Endereco doInBackground() throws Exception { return CepService.consultar(cep); }
            @Override protected void done() {
                try {
                    CepService.Endereco e = get();
                    txtCep.setText(CepService.formatar(e.cep));
                    // 1.10.0: o CEP manda no endereco. A rua so e trocada se for outra rua (mantem o numero digitado).
                    String rua = e.logradouro.toUpperCase().trim(), atual = txtEndereco.getText().trim().toUpperCase();
                    if (!rua.isEmpty() && !semAcento(atual).startsWith(semAcento(rua))) {
                        txtEndereco.setText(corta(rua + ", ", 150));
                    }
                    preencher(txtBairro, e.bairro.toUpperCase(), 50, true);
                    preencher(txtCidade, e.cidade.toUpperCase(), 50, true);
                    if (!e.uf.isEmpty()) cbUf.setSelectedItem(e.uf.toUpperCase());
                    if (CodigoMunicipio.valido(e.ibge)) {
                        txtIbge.setText(e.ibge);
                        setSt(stIbge, "OK: " + e.ibge + " (" + e.cidade + ")", VERDE);
                    } else {
                        buscarIbge(false);
                    }
                    if (txtEndereco.getText().trim().isEmpty() || !txtEndereco.getText().matches(".*\\d.*")) {
                        txtEndereco.requestFocusInWindow();
                        txtEndereco.setCaretPosition(txtEndereco.getText().length());
                    }
                    buscarCoordenadas(e);
                } catch (Exception ex) {
                    String m = msg(ex);
                    boolean naoExiste = m.contains("não existe") || m.contains("não encontrado");
                    setSt(stIbge, naoExiste ? "CEP " + CepService.formatar(cep) + " NAO ENCONTRADO" : "CEP falhou: " + curto(m), VERMELHO);
                    if (avisar) aviso(naoExiste ? "CEP " + CepService.formatar(cep) + " não foi encontrado.\n\nConfira o número do CEP."
                            : m + "\n\nSem internet? Digite o codigo IBGE da cidade.", txtCep);
                }
            }
        }.execute();
    }

    /** 1.10.0: coordenadas do endereco do CEP (para o Mapa / Rota dos equipamentos). */
    private void buscarCoordenadas(CepService.Endereco e) {
        setSt(stMapa, "buscando coordenadas...", LARANJA);
        final String rua = txtEndereco.getText().trim().isEmpty() ? e.logradouro : txtEndereco.getText().trim();
        new SwingWorker<double[], Void>() {
            @Override protected double[] doInBackground() {
                return visao.MapaEquipamentos.coordenadaEndereco(rua, e.bairro, e.cidade, e.uf, e.cep);
            }
            @Override protected void done() {
                double[] r = null;
                try { r = get(); } catch (Exception ignored) { }
                if (r == null) setSt(stMapa, "coordenadas nao encontradas (o mapa usa a cidade)", LARANJA);
                else setSt(stMapa, String.format(java.util.Locale.ROOT, "%s: %.6f, %.6f", r[2] > 0 ? "aproximado (cidade)" : "OK", r[0], r[1]),
                        r[2] > 0 ? LARANJA : VERDE);
            }
        }.execute();
    }

    private static String semAcento(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("[^A-Z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private void buscarIbge(boolean avisar) {
        String cep = txtCep.getText(), cid = txtCidade.getText(), uf = (String) cbUf.getSelectedItem();
        if (dig(cep).length() != 8 && (cid.trim().isEmpty() || nvl(uf).isEmpty())) {
            if (avisar) aviso("Informe o CEP ou a cidade e a UF.", txtCep);
            return;
        }
        setSt(stIbge, "procurando...", LARANJA);
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() { return CodigoMunicipio.resolver(cep, cid, uf); }
            @Override protected void done() {
                String cod = "";
                try { cod = get(); } catch (Exception ignored) { }
                if (CodigoMunicipio.valido(cod)) {
                    txtIbge.setText(cod);
                    setSt(stIbge, "OK: " + cod, VERDE);
                } else {
                    setSt(stIbge, "nao encontrado - digite o codigo", LARANJA);
                    if (avisar) aviso("Codigo IBGE nao encontrado. Confira CEP, cidade e UF, ou digite o codigo (7 numeros).", txtIbge);
                }
            }
        }.execute();
    }

    private void abrirSintegra() {
        String d = dig(txtDoc.getText());
        if (!d.isEmpty()) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(d), null);
            } catch (Exception ignored) { }
        }
        String url = "http://www.sintegra.gov.br/";
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
                JOptionPane.showMessageDialog(this, "O Sintegra foi aberto no navegador.\n"
                        + "Escolha a UF " + nvl((String) cbUf.getSelectedItem()) + (d.isEmpty() ? "" : " e cole o documento (Ctrl+V), que ja foi copiado") + ".\n"
                        + "Depois confira / preencha o campo RG / IE nesta tela.", "Sintegra", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        } catch (Exception ignored) { }
        JOptionPane.showMessageDialog(this, "Abra no navegador: " + url + (d.isEmpty() ? "" : "\nDocumento (copiado): " + d),
                "Sintegra", JOptionPane.INFORMATION_MESSAGE);
    }

    // ==================================================================
    // BANCO: PESQUISA / CARREGAR / SALVAR / INATIVAR
    // ==================================================================

    private static Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("Sem conexao com o banco.");
        return c;
    }

    private void pesquisar() {
        String termo = txtBusca.getText().trim();
        modelo.setRowCount(0);
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            String limpo = "REPLACE(REPLACE(REPLACE(REPLACE(COALESCE(cpf_cnpj,''),'.',''),'-',''),'/',''),' ','')";
            String sql = "SELECT " + pk + " AS cod, nome, cpf_cnpj, telefone, cidade, estado, controle FROM cadastro"
                    + (termo.isEmpty() ? "" : " WHERE nome LIKE ? OR cpf_cnpj LIKE ? OR " + limpo + " LIKE ? OR " + pk + " = ?")
                    + " ORDER BY nome LIMIT 300";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (!termo.isEmpty()) {
                    ps.setString(1, "%" + termo + "%");
                    ps.setString(2, "%" + termo + "%");
                    String dg = dig(termo);
                    ps.setString(3, dg.isEmpty() ? "\u0000" : "%" + dg + "%");
                    int id = 0;
                    try { id = Integer.parseInt(termo); } catch (NumberFormatException ignored) { }
                    ps.setInt(4, id);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (!chkInativos.isSelected() && "Inativo".equals(statusDe(rs.getString("controle")))) continue;
                        String cid = nvl(rs.getString("cidade")), uf = nvl(rs.getString("estado"));
                        modelo.addRow(new Object[]{rs.getInt("cod"), nvl(rs.getString("nome")), nvl(rs.getString("cpf_cnpj")),
                                nvl(rs.getString("telefone")), cid + (uf.isEmpty() ? "" : "/" + uf),
                                statusDe(rs.getString("controle"))});
                    }
                }
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao pesquisar clientes:\n" + msg(ex), "Clientes", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void abrirSelecionado() {
        int v = tabela.getSelectedRow();
        if (v < 0) return;
        int id = (Integer) modelo.getValueAt(tabela.convertRowIndexToModel(v), 0);
        carregar(id);
        consultarTudoDepoisDeAbrir();
    }

    private void carregar(int id) {
        try (Connection c = conexao()) {
            CodigoMunicipio.garantirColuna(c);
            String pk = util.ClienteDocumento.chavePrimaria(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM cadastro WHERE " + pk + " = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) { aviso("Cliente " + id + " nao encontrado.", txtBusca); return; }
                    Set<String> cols = colunas(rs);
                    carregando = true;
                    try {
                        limparCampos();
                        idAtual = id;
                        txtCodigo.setText(String.valueOf(id));
                        txtDoc.setText(col(rs, cols, "cpf_cnpj"));
                        txtRgIe.setText(col(rs, cols, "rg_ie"));
                        txtNome.setText(col(rs, cols, "nome"));
                        txtTelefone.setText(col(rs, cols, "telefone"));
                        txtEmail.setText(col(rs, cols, "email"));
                        txtEndereco.setText(col(rs, cols, "endereco"));
                        txtComplemento.setText(col(rs, cols, "complemento"));
                        txtBairro.setText(col(rs, cols, "bairro"));
                        txtCidade.setText(col(rs, cols, "cidade"));
                        cbUf.setSelectedItem(col(rs, cols, "estado").toUpperCase());
                        txtCep.setText(col(rs, cols, "cep"));
                        ultimoCepBuscado = dig(txtCep.getText()); // cliente aberto: so busca se o CEP mudar
                        timerCep.stop();
                        setSt(stMapa, "busca ao mudar o CEP e ao salvar", CINZA);
                        txtIbge.setText(col(rs, cols, CodigoMunicipio.COLUNA));
                        String st = col(rs, cols, "controle");
                        if (!"ATIVO".equalsIgnoreCase(st) && !"INATIVO".equalsIgnoreCase(st)) st = col(rs, cols, "status");
                        cbStatus.setSelectedItem(statusDe(st));
                        cbTipo.setSelectedItem(dig(txtDoc.getText()).length() == 11 ? "Fisica" : "Juridica");
                    } finally {
                        carregando = false;
                    }
                }
            }
            String d = dig(txtDoc.getText());
            ultimoAutomatico = d;
            marcarDoc("Cliente " + id + " aberto" + (d.isEmpty() ? " (sem CPF/CNPJ)" : ""), AZUL);
            setSt(stBanco, "cliente " + id + " aberto", AZUL);
            setSt(stIbge, CodigoMunicipio.valido(txtIbge.getText()) ? "OK: " + txtIbge.getText().trim() : "falta o codigo - use CEP",
                    CodigoMunicipio.valido(txtIbge.getText()) ? VERDE : LARANJA);
            btnInativar.setEnabled(true);
            txtNome.requestFocusInWindow();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao abrir o cliente:\n" + msg(ex), "Clientes", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void salvar() {
        String nome = txtNome.getText().trim().toUpperCase();
        String doc = txtDoc.getText().trim();
        String d = dig(doc);

        if (nome.isEmpty()) { aviso("Informe o Nome / Razao Social.", txtNome); return; }
        if (!d.isEmpty() && !util.ClienteDocumento.valido(d)) {
            aviso("CPF/CNPJ invalido. Confira os numeros (ou deixe em branco).", txtDoc); return;
        }
        if (!txtEmail.getText().trim().isEmpty() && !txtEmail.getText().trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            aviso("E-mail invalido.", txtEmail); return;
        }
        String ibgeDig = dig(txtIbge.getText());
        if (!ibgeDig.isEmpty() && !CodigoMunicipio.valido(ibgeDig)) { aviso("Codigo IBGE deve ter 7 numeros.", txtIbge); return; }

        // codigo IBGE: tenta achar antes de gravar
        String ibge = ibgeDig;
        if (ibge.isEmpty()) {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            try {
                ibge = CodigoMunicipio.resolver(txtCep.getText(), txtCidade.getText(), (String) cbUf.getSelectedItem());
            } finally { setCursor(Cursor.getDefaultCursor()); }
            if (CodigoMunicipio.valido(ibge)) txtIbge.setText(ibge); else ibge = "";
        }
        if (ibge.isEmpty()) {
            int r = JOptionPane.showConfirmDialog(this, "O codigo IBGE da cidade nao foi encontrado.\n"
                            + "Sem ele nao e possivel emitir NF-e para este cliente.\n\nSalvar assim mesmo?",
                    "Codigo IBGE", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) { txtIbge.requestFocusInWindow(); return; }
        }

        String docGravar = d.length() == 14 ? DadosCnpj.formatarCnpj(d) : d.length() == 11 ? formatarCpf(d) : "";
        String status = (String) cbStatus.getSelectedItem();

        try (Connection c = conexao()) {
            CodigoMunicipio.garantirColuna(c);
            util.ClienteDocumento.Existente ja = d.isEmpty() ? null : util.ClienteDocumento.buscar(c, d, idAtual);
            if (ja != null) {
                aviso("Ja existe outro cliente com este CPF/CNPJ:\n\n" + ja + "\n\nNao foi gravado para nao duplicar.", txtDoc);
                return;
            }
            String pk = util.ClienteDocumento.chavePrimaria(c);
            boolean temStatus = colunaExiste(c, "status");
            String[] v = {
                    corta(nome, 100), docGravar, corta(txtRgIe.getText().trim().toUpperCase(), 20), corta(txtTelefone.getText().trim(), 20),
                    corta(txtEmail.getText().trim().toLowerCase(), 150), corta(txtEndereco.getText().trim().toUpperCase(), 150),
                    corta(txtBairro.getText().trim().toUpperCase(), 50), corta(txtCidade.getText().trim().toUpperCase(), 50),
                    nvl((String) cbUf.getSelectedItem()), corta(txtCep.getText().trim(), 20),
                    corta(txtComplemento.getText().trim().toUpperCase(), 50), status};
            String base = "nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle";

            if (idAtual == 0) {
                String sql = "INSERT INTO cadastro (" + base + ", filial, " + CodigoMunicipio.COLUNA + (temStatus ? ", status" : "")
                        + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?" + (temStatus ? ",?" : "") + ")";
                try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    int i = 1;
                    for (String s : v) ps.setString(i++, s);
                    ps.setString(i++, FILIAL_PADRAO);
                    ps.setString(i++, ibge.isEmpty() ? null : ibge);
                    if (temStatus) ps.setString(i, status);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (k.next()) idAtual = k.getInt(1);
                    }
                }
                JOptionPane.showMessageDialog(this, "Cliente incluido com o codigo " + idAtual + ".", "Clientes", JOptionPane.INFORMATION_MESSAGE);
            } else {
                String sql = "UPDATE cadastro SET nome=?, cpf_cnpj=?, rg_ie=?, telefone=?, email=?, endereco=?, bairro=?, cidade=?, "
                        + "estado=?, cep=?, complemento=?, controle=?, " + CodigoMunicipio.COLUNA + "=?" + (temStatus ? ", status=?" : "")
                        + " WHERE " + pk + " = ?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    int i = 1;
                    for (String s : v) ps.setString(i++, s);
                    ps.setString(i++, ibge.isEmpty() ? null : ibge);
                    if (temStatus) ps.setString(i++, status);
                    ps.setInt(i, idAtual);
                    if (ps.executeUpdate() == 0) { aviso("Cliente " + idAtual + " nao encontrado para alterar.", txtNome); return; }
                }
                JOptionPane.showMessageDialog(this, "Cliente " + idAtual + " alterado.", "Clientes", JOptionPane.INFORMATION_MESSAGE);
            }
            txtCodigo.setText(String.valueOf(idAtual));
            btnInativar.setEnabled(true);
            setSt(stBanco, "gravado - cliente " + idAtual, VERDE);
            atualizarMapaDoCliente(idAtual, nome);
            txtBusca.setText(nome);
            pesquisar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao gravar o cliente:\n" + msg(ex), "Clientes", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** 1.10.0: depois de salvar, guarda a coordenada do endereco do cliente (Mapa / Rota dos equipamentos). */
    private void atualizarMapaDoCliente(int id, String nome) {
        setSt(stMapa, "atualizando coordenadas...", LARANJA);
        new SwingWorker<visao.MapaEquipamentos.Local, Void>() {
            @Override protected visao.MapaEquipamentos.Local doInBackground() throws Exception {
                try (Connection c = conexao()) { return visao.MapaEquipamentos.localCliente(c, String.valueOf(id), nome); }
            }
            @Override protected void done() {
                try {
                    visao.MapaEquipamentos.Local l = get();
                    if (!l.achado) setSt(stMapa, "endereco nao achado no mapa - confira rua e cidade", LARANJA);
                    else setSt(stMapa, String.format(java.util.Locale.ROOT, "%s: %.6f, %.6f (gravado para o mapa)",
                            l.aproximado ? "aproximado (cidade)" : "OK", l.lat, l.lon), l.aproximado ? LARANJA : VERDE);
                } catch (Exception ex) {
                    setSt(stMapa, "sem internet para as coordenadas", CINZA);
                }
            }
        }.execute();
    }

    private void inativar() {
        if (idAtual == 0) return;
        if (JOptionPane.showConfirmDialog(this, "Inativar o cliente " + idAtual + " - " + txtNome.getText().trim() + "?",
                "Inativar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            boolean temStatus = colunaExiste(c, "status");
            try (PreparedStatement ps = c.prepareStatement("UPDATE cadastro SET controle = 'Inativo'"
                    + (temStatus ? ", status = 'Inativo'" : "") + " WHERE " + pk + " = ?")) {
                ps.setInt(1, idAtual);
                ps.executeUpdate();
            }
            cbStatus.setSelectedItem("Inativo");
            pesquisar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao inativar:\n" + msg(ex), "Clientes", JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * 1.9.8: exclui o cliente SÓ se ele não tiver nenhum registro (vendas, notas, crediário, orçamentos...).
     * Ele vai para "Clientes excluídos" (tabela cadastro_excluido), de onde pode ser consultado e restaurado.
     */
    private void excluirCliente() {
        if (idAtual == 0) {
            JOptionPane.showMessageDialog(this, "Abra um cliente da lista primeiro.", "Excluir", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try (Connection c = conexao()) {
            String pk = util.ClienteDocumento.chavePrimaria(c);
            java.util.List<String> usos = cadastro.ExclusaoCadastro.usos(c, cadastro.ExclusaoCadastro.REFS_CLIENTE,
                    String.valueOf(idAtual), txtDoc.getText());
            if (!usos.isEmpty()) {
                JOptionPane.showMessageDialog(this, "O cliente " + idAtual + " - " + txtNome.getText().trim()
                                + " NÃO pode ser excluído: ele tem registros no sistema:\n\n• " + String.join("\n• ", usos)
                                + "\n\nSe não for mais usar, use INATIVAR.", "Excluir cliente", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(this, "Excluir o cliente " + idAtual + " - " + txtNome.getText().trim() + "?\n\n"
                            + "Ele não tem nenhum registro no sistema. Fica guardado em \"Clientes excluídos\" para consulta\n"
                            + "e pode ser restaurado depois.", "Excluir cliente", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                    != JOptionPane.YES_OPTION) return;
            cadastro.ExclusaoCadastro.excluir(c, "cadastro", pk, idAtual, visao.AutorizacaoAdmin.usuarioLogado());
            novo();
            pesquisar();
            JOptionPane.showMessageDialog(this, "Cliente excluído (fica em \"Clientes excluídos\").", "Excluir cliente", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao excluir:\n" + msg(ex), "Clientes", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** 1.9.8: consulta dos clientes excluídos (com Restaurar). */
    private void abrirExcluidos() {
        String pk = "id";
        try (Connection c = conexao()) { pk = util.ClienteDocumento.chavePrimaria(c); } catch (Exception ignored) { }
        cadastro.ExclusaoCadastro.abrirExcluidos(this, "Clientes excluídos", "cadastro",
                new String[]{pk, "nome", "cpf_cnpj", "telefone", "cidade", "estado"},
                new String[]{"Código", "Nome", "CPF/CNPJ", "Telefone", "Cidade", "UF"}, this::pesquisar);
    }

    private void novo() {
        if (consultaEmAndamento != null && !consultaEmAndamento.isDone()) consultaEmAndamento.cancel(true);
        limpar();
        ultimoCepBuscado = "";
        timerCep.stop();
        setSt(stMapa, "busca ao achar o CEP e ao salvar", CINZA);
        txtDoc.requestFocusInWindow();
    }

    private void limpar() {
        carregando = true;
        try { limparCampos(); } finally { carregando = false; }
        idAtual = 0;
        ultimoAutomatico = "";
        txtCodigo.setText("novo");
        cbStatus.setSelectedItem("Ativo");
        cbTipo.setSelectedItem("Juridica");
        cbUf.setSelectedItem("");
        btnInativar.setEnabled(false);
        marcarDoc("Digite o CNPJ: Receita, IBGE e SEFAZ sao consultados automaticamente", CINZA);
        setSt(stBanco, "aguardando documento", CINZA);
        setSt(stReceita, "aguardando CNPJ", CINZA);
        setSt(stSefaz, "aguardando CNPJ", CINZA);
        setSt(stIbge, "aguardando CEP / cidade", CINZA);
        resumo("");
    }

    private void limparCampos() {
        for (JTextField t : new JTextField[]{txtDoc, txtRgIe, txtNome, txtTelefone, txtEmail, txtCep, txtEndereco,
                txtComplemento, txtBairro, txtCidade, txtIbge}) t.setText("");
    }

    // ==================================================================
    // AUXILIARES
    // ==================================================================

    private static Set<String> colunas(ResultSet rs) throws SQLException {
        Set<String> s = new HashSet<>();
        ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase());
        return s;
    }

    private static String col(ResultSet rs, Set<String> cols, String nome) throws SQLException {
        return cols.contains(nome.toLowerCase()) ? nvl(rs.getString(nome)).trim() : "";
    }

    private static Boolean statusCache;
    private static synchronized boolean colunaExiste(Connection c, String coluna) {
        if (statusCache != null) return statusCache;
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "cadastro", coluna)) {
            statusCache = rs.next();
        } catch (Exception e) {
            statusCache = false;
        }
        return statusCache;
    }

    private static String statusDe(String s) { return "INATIVO".equalsIgnoreCase(nvl(s).trim()) ? "Inativo" : "Ativo"; }

    private static void preencher(JTextField campo, String valor, int max, boolean sobrescrever) {
        if (valor == null || valor.trim().isEmpty()) return;
        if (!sobrescrever && !campo.getText().trim().isEmpty()) return;
        campo.setText(corta(valor.trim(), max));
        campo.setCaretPosition(0);
    }

    private void setSt(JLabel l, String t, Color c) {
        l.setText("● " + t);
        l.setForeground(c);
        l.setToolTipText(t);
    }

    private void resumo(String t) {
        txtResumo.setText(t);
        txtResumo.setCaretPosition(0);
    }

    private void aviso(String m, JComponent foco) {
        JOptionPane.showMessageDialog(this, m, "Cadastro de Clientes", JOptionPane.WARNING_MESSAGE);
        if (foco != null) foco.requestFocusInWindow();
    }

    private static JLabel status(String t) {
        JLabel l = new JLabel("● " + t);
        l.setFont(FONTE);
        l.setForeground(CINZA);
        return l;
    }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(FONTE_B);
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setFocusPainted(false);
        b.setFocusable(false);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setMargin(new Insets(3, 10, 3, 10));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JLabel rotulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(FONTE_B);
        return l;
    }

    private static TitledBorder titulo(String t) {
        TitledBorder b = BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), t,
                TitledBorder.LEFT, TitledBorder.TOP, FONTE_B.deriveFont(13f), AZUL);
        return b;
    }

    private static JPanel comBotoes(JComponent campo, JButton... botoes) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(campo, BorderLayout.CENTER);
        JPanel d = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        d.setOpaque(false);
        for (JButton b : botoes) { b.setMargin(new Insets(1, 8, 1, 8)); d.add(b); }
        p.add(d, BorderLayout.EAST);
        return p;
    }

    private static GridBagConstraints gbc(int x, int y, int largura) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = x;
        g.gridy = y;
        g.gridwidth = largura;
        g.insets = new Insets(4, 6, 4, 6);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        return g;
    }

    /** Linha com ate 3 pares rotulo/campo. */
    private static void linha(JPanel p, int y, String r1, JComponent c1, String r2, JComponent c2, String r3, JComponent c3) {
        GridBagConstraints g = gbc(0, y, 1); g.weightx = 0; p.add(rotulo(r1), g);
        g = gbc(1, y, r2 == null ? 5 : 1); g.weightx = 1; p.add(c1, g);
        if (r2 != null) {
            g = gbc(2, y, 1); g.weightx = 0; p.add(rotulo(r2), g);
            g = gbc(3, y, r3 == null ? 3 : 1); g.weightx = 1; p.add(c2, g);
        }
        if (r3 != null) {
            g = gbc(4, y, 1); g.weightx = 0; p.add(rotulo(r3), g);
            g = gbc(5, y, 1); g.weightx = 0.4; p.add(c3, g);
        }
    }

    /** Linha com um unico campo largo. */
    private static void linha(JPanel p, int y, String r1, JComponent c1, int largura) {
        GridBagConstraints g = gbc(0, y, 1); g.weightx = 0; p.add(rotulo(r1), g);
        g = gbc(1, y, largura); g.weightx = 1; p.add(c1, g);
    }

    private static String dig(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    private static String nvl(String s) { return s == null ? "" : s; }

    private static String nvl(String s, String padrao) { return s == null || s.trim().isEmpty() ? padrao : s; }

    private static String corta(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }

    private static String curto(String s) { s = nvl(s).replace('\n', ' '); return s.length() > 48 ? s.substring(0, 45) + "..." : s; }

    private static String msg(Throwable e) {
        Throwable c = e;
        while ((c instanceof java.util.concurrent.ExecutionException || c instanceof RuntimeException && c.getMessage() == null)
                && c.getCause() != null) c = c.getCause();
        return c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
    }

    private static String formatarCpf(String d) {
        return d.length() != 11 ? d : d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
    }

    @Override public void dispose() {
        gatilho.stop();
        if (consultaEmAndamento != null && !consultaEmAndamento.isDone()) consultaEmAndamento.cancel(true);
        super.dispose();
    }
}
