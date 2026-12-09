package visao;

import java.awt.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  MANUTENCAO DE EMPRESAS / FILIAIS - classe independente (um unico arquivo)
 * ============================================================================
 *  Incluir, alterar e excluir registros da tabela "empresa".
 *  Mesmas regras do cadastro de usuarios:
 *   - Somente ADMINISTRADOR (perfil_acesso = 1) pode abrir.
 *   - Operador precisa da autorizacao (nome + senha) de um administrador.
 *
 *  Depende apenas de util.Conexao (conexao do configuracao.xml).
 *
 *  Uso pelo menu principal (abre dentro de uma aba):
 *        ManutencaoEmpresa.criarComAdministrador(this, nomeAdmin)
 *  Uso em janela propria:
 *        ManutencaoEmpresa.abrirComAdministrador(janela, nomeAdmin);
 *  Execucao isolada: main() pede login de administrador.
 * ============================================================================
 */
public class ManutencaoEmpresa extends JDialog {

    private static final int PERFIL_ADMINISTRADOR = 1;

    private static final String[] UFS = {"", "AC", "AL", "AM", "AP", "BA", "CE", "DF", "ES", "GO", "MA",
            "MG", "MS", "MT", "PA", "PB", "PE", "PI", "PR", "RJ", "RN", "RO", "RR", "RS", "SC", "SE", "SP", "TO"};

    private static final Pattern EMAIL = Pattern.compile("^[\\w.%+-]+@[\\w.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9.:-]{1,45}$");

    // ------------------------------------------------------------------
    // MODELO
    // ------------------------------------------------------------------
    public static class Empresa {
        public int id;
        public String nomeFantasia;
        public String codigoFilial;
        public String nomeFilial;
        public String logradouro;
        public String bairro;
        public String uf;
        public String cep;
        public String razaoSocial;
        public String cnpj;
        public String inscricaoEstadual;
        public String endereco;
        public String email;
        public String ipHostServidor;
        public String cidade;
        /** Codigo IBGE do municipio (7 digitos) - obrigatorio para a NF-e na SEFAZ. */
        public String codMunicipio;
        public String telefone;
        // 1.12.0: dados fiscais e certificado (antes so no emitente.properties) e coordenadas do mapa
        /** 1 = Simples, 2 = Simples excesso, 3 = Normal, 4 = MEI. */
        public String crt;
        public String inscricaoMunicipal;
        public Double latitude;
        public Double longitude;
        /** Copia do .pfx na pasta de certificados (C:/certificados/CNPJ.pfx). Cada filial tem o seu. */
        public String certArquivo;
        public String certSenha;
    }

    /** Dados minimos do administrador que abriu a tela. */
    private static class Admin {
        int id;
        String nome;
        String cnpjEmpresa;
        String codigoFilial;
    }

    // ------------------------------------------------------------------
    // ESTADO / COMPONENTES
    // ------------------------------------------------------------------
    private final Admin admin;
    private final List<Empresa> empresas = new ArrayList<>();
    /** 1.16.2: confere a ficha do emitente uma vez, na primeira carga da lista. */
    private boolean conferiuEmitente;
    private Empresa emEdicao; // null = incluindo

    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"ID", "Nome Fantasia", "CNPJ", "Filial", "Nome da Filial", "UF", "IP Servidor"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final JTextField txtPesquisa = new JTextField(24);

    private final JLabel lblModo = new JLabel();
    private final JTextField txtRazaoSocial = new JTextField(30);
    private final JTextField txtNomeFantasia = new JTextField(30);
    private final JTextField txtCnpj = new JTextField(18);
    private final JTextField txtIe = new JTextField(14);
    private final JTextField txtCodigoFilial = new JTextField(6);
    private final JTextField txtNomeFilial = new JTextField(30);
    private final JTextField txtLogradouro = new JTextField(30);
    /** 1.22.2: numero do endereco em campo proprio (antes ia junto com o complemento e a nota saia S/N). */
    private final JTextField txtNumero = new JTextField(8);
    /** Complemento. Gravado na coluna endereco como "numero, complemento" (formato lido pela NF-e e relatorios). */
    private final JTextField txtEndereco = new JTextField(30);
    private final JTextField txtBairro = new JTextField(20);
    private final JComboBox<String> cbUf = new JComboBox<>(UFS);
    private final JTextField txtCep = new JTextField(9);
    private final JTextField txtEmail = new JTextField(30);
    private final JTextField txtIpHost = new JTextField(15);
    private final JTextField txtCidade = new JTextField(20);
    private final JTextField txtIbge = new JTextField(7);
    private final JTextField txtTelefone = new JTextField(15);

    // 1.12.0: certificado A1 (opcional) - ao escolher, preenche a ficha inteira
    private final JTextField txtCert = new JTextField(30);
    private final JPasswordField txtSenhaCert = new JPasswordField(12);
    private final JButton btnCertEscolher = new JButton("Escolher...");
    private final JButton btnCertLer = new JButton("Ler certificado e preencher");
    private final JLabel lblCert = new JLabel(" ");
    private static final String[] CRTS = {"", "1 - Simples Nacional", "2 - Simples (excesso de sublimite)",
            "3 - Regime Normal", "4 - MEI"};
    private final JComboBox<String> cbCrt = new JComboBox<>(CRTS);
    private final JTextField txtIm = new JTextField(14);
    private final JTextField txtLatitude = new JTextField(10);
    private final JTextField txtLongitude = new JTextField(10);
    private final JButton btnCoordenadas = new JButton("Buscar no mapa");

    // Consultas (mesmas da ficha do cliente)
    private final JButton btnReceita = consulta.DialogoConsultaCnpj.criarBotao();
    private final JButton btnSintegra = new JButton("Sintegra");
    private final JButton btnCep = new JButton("Buscar CEP");
    private final JButton btnIbge = new JButton("IBGE");

    private final JButton btnNovo = new JButton("Novo");
    private final JButton btnSalvar = new JButton("Salvar");
    private final JButton btnExcluir = new JButton("Excluir");
    private final JButton btnFechar = new JButton("Fechar");

    // ==================================================================
    // PONTOS DE ENTRADA
    // ==================================================================

    /** Cria a tela SEM exibir (o menu principal coloca em uma aba). Null se o admin nao for valido. */
    public static ManutencaoEmpresa criarComAdministrador(Window dono, String nomeAdministrador) throws SQLException {
        Admin a = buscarAdministradorAtivo(nomeAdministrador);
        if (a == null) {
            JOptionPane.showMessageDialog(dono,
                    "Administrador '" + nomeAdministrador + "' nao encontrado, inativo ou sem perfil 1.",
                    "Acesso negado", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return new ManutencaoEmpresa(dono, a);
    }

    /** Abre em janela propria. */
    public static void abrirComAdministrador(Window dono, String nomeAdministrador) {
        try {
            ManutencaoEmpresa tela = criarComAdministrador(dono, nomeAdministrador);
            if (tela != null) tela.setVisible(true);
        } catch (SQLException e) {
            mostrarErro(dono, "Nao foi possivel abrir o Cadastro de Empresas.", e);
        }
    }

    /** Execucao isolada: login de administrador e abre a tela. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) { }

            // Lista os administradores da tabela usuario; o operador seleciona e digita a senha
            String admin = AutorizacaoAdmin.solicitar(null, "Cadastro de Empresas", null);
            if (admin != null) abrirComAdministrador(null, admin);
            System.exit(0);
        });
    }

    // ==================================================================
    // TELA
    // ==================================================================
    private ManutencaoEmpresa(Window dono, Admin admin) {
        super(dono, "Cadastro de Empresas / Filiais - administrador: " + admin.nome, ModalityType.APPLICATION_MODAL);
        this.admin = admin;
        montarTela();
        configurarEventos();
        carregarLista();
        novo();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(900, 760));
        pack();
        setLocationRelativeTo(dono);
    }

    private void montarTela() {
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT));
        topo.add(new JLabel("Pesquisar (nome, razao social ou CNPJ):"));
        topo.add(txtPesquisa);
        raiz.add(topo, BorderLayout.NORTH);

        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setRowHeight(22);
        int[] larguras = {40, 220, 130, 50, 160, 35, 110};
        for (int i = 0; i < larguras.length; i++) {
            tabela.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        }
        JScrollPane scroll = new JScrollPane(tabela);
        scroll.setPreferredSize(new Dimension(880, 200));
        scroll.setBorder(BorderFactory.createTitledBorder("Empresas / Filiais"));
        raiz.add(scroll, BorderLayout.CENTER);

        // ---- formulario em blocos ----
        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));

        lblModo.setFont(lblModo.getFont().deriveFont(Font.BOLD, 13f));
        lblModo.setAlignmentX(Component.LEFT_ALIGNMENT);
        lblModo.setBorder(BorderFactory.createEmptyBorder(0, 4, 6, 0));
        form.add(lblModo);

        // 1.12.0: certificado A1 (opcional) - le o CNPJ e consulta Receita, SEFAZ, CEP, IBGE e mapa
        JPanel certificado = bloco("Certificado digital A1 (opcional) - preenche a ficha inteira e o emitente das notas");
        campo(certificado, 0, 0, "Certificado (.pfx):", comBotoes(txtCert, btnCertEscolher), 1);
        campo(certificado, 0, 2, "Senha:", comBotoes(txtSenhaCert, btnCertLer), 1);
        GridBagConstraints gl = new GridBagConstraints();
        gl.gridy = 1; gl.gridx = 1; gl.gridwidth = 3; gl.anchor = GridBagConstraints.WEST;
        gl.insets = new Insets(0, 6, 3, 6);
        certificado.add(lblCert, gl);
        form.add(certificado);

        JPanel identificacao = bloco("Identificacao");
        campo(identificacao, 0, 0, "Razao Social: *", txtRazaoSocial, 3);
        campo(identificacao, 1, 0, "Nome Fantasia: *", txtNomeFantasia, 3);
        campo(identificacao, 2, 0, "CNPJ: *", comBotoes(txtCnpj, btnReceita), 1);
        campo(identificacao, 2, 2, "Inscricao Estadual:", comBotoes(txtIe, btnSintegra), 1);
        campo(identificacao, 3, 0, "Regime (CRT):", cbCrt, 1);
        campo(identificacao, 3, 2, "Inscricao Municipal:", txtIm, 1);
        form.add(identificacao);

        JPanel filial = bloco("Filial");
        campo(filial, 0, 0, "Codigo da Filial:", txtCodigoFilial, 1);
        campo(filial, 0, 2, "Nome da Filial:", txtNomeFilial, 1);
        form.add(filial);

        JPanel endereco = bloco("Endereco");
        campo(endereco, 0, 0, "Logradouro:", txtLogradouro, 3);
        campo(endereco, 1, 0, "Numero: *", txtNumero, 1);
        campo(endereco, 1, 2, "Complemento:", txtEndereco, 1);
        campo(endereco, 2, 0, "Bairro:", txtBairro, 1);
        campo(endereco, 2, 2, "CEP:", comBotoes(txtCep, btnCep), 1);
        campo(endereco, 3, 0, "Cidade:", txtCidade, 1);
        campo(endereco, 3, 2, "UF:", cbUf, 1);
        campo(endereco, 4, 0, "Codigo IBGE:", comBotoes(txtIbge, btnIbge), 1);
        JPanel coord = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        coord.add(new JLabel("Lat."));
        coord.add(txtLatitude);
        coord.add(new JLabel("Long."));
        coord.add(txtLongitude);
        coord.add(btnCoordenadas);
        campo(endereco, 4, 2, "Mapa:", coord, 1);
        form.add(endereco);

        JPanel contato = bloco("Contato e Sistema");
        campo(contato, 0, 0, "E-mail:", txtEmail, 1);
        campo(contato, 0, 2, "Telefone:", txtTelefone, 1);
        campo(contato, 1, 0, "IP / Host do Servidor:", txtIpHost, 1);
        form.add(contato);

        btnSintegra.setToolTipText("Abre o Sintegra para conferir a Inscricao Estadual (o CNPJ e copiado)");
        btnCep.setToolTipText("Busca o CEP na internet e preenche rua, bairro, cidade, UF e codigo IBGE");
        btnIbge.setToolTipText("Procura o codigo IBGE pelo CEP ou pela cidade/UF");
        btnCertEscolher.setToolTipText("Escolha o certificado A1 (.pfx) desta empresa/filial. Uma copia vai para "
                + fiscal.EmpresaCertificado.pastaCertificados().getAbsolutePath());
        btnCertLer.setToolTipText("Le o CNPJ do certificado e consulta Receita, SEFAZ (IE), CEP, codigo IBGE e coordenadas");
        btnCoordenadas.setToolTipText("Busca latitude e longitude do endereco (OpenStreetMap) para o Mapa / Rota");
        txtCert.setToolTipText("Opcional. Ao salvar, os dados desta empresa e o certificado vao para o emitente.properties");
        txtLatitude.setToolTipText("Latitude (ex.: -22.905600). Usada no Mapa / Rota dos equipamentos");
        txtLongitude.setToolTipText("Longitude (ex.: -47.060800)");
        cbCrt.setToolTipText("Regime tributario usado na NF-e / NFC-e");
        for (JButton b : new JButton[]{btnSintegra, btnCep, btnIbge, btnCertEscolher, btnCertLer, btnCoordenadas}) {
            b.setFocusable(false);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        for (JButton b : new JButton[]{btnReceita, btnSintegra, btnCep, btnIbge, btnCertEscolher, btnCertLer, btnCoordenadas}) {
            b.setMargin(new Insets(1, 6, 1, 6));
        }
        txtIbge.setToolTipText("Codigo IBGE da cidade (7 numeros). Obrigatorio na NF-e. O botao Buscar CEP preenche sozinho.");
        txtCnpj.setToolTipText("Digite o CNPJ e clique em Consultar Receita para preencher a ficha");

        txtLogradouro.setToolTipText("Rua, avenida etc.");
        txtNumero.setToolTipText("Numero do endereco (ex.: 1500). Sem numero, digite S/N. Vai na NF-e e na NFC-e.");
        txtEndereco.setToolTipText("Complemento (ex.: SALA 2, GALPAO B). Opcional.");
        txtIpHost.setToolTipText("IP ou nome do computador onde roda o banco/servidor desta filial");
        txtIe.setToolTipText("Somente numeros ou ISENTO");

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        // 1.28.0: logo, telefones, redes sociais e PIX que vao no Pedido / Ordem de Entrega e no Orcamento
        JButton btnDocumentos = new JButton("Logo, telefones, redes e PIX dos documentos...");
        btnDocumentos.setToolTipText("O que aparece no comeco do Pedido / Ordem de Entrega e do Orcamento, e o PIX com QR Code");
        btnDocumentos.addActionListener(ev -> DialogoDadosDocumento.abrir(this, null));
        botoes.add(btnDocumentos);
        botoes.add(btnNovo);
        botoes.add(btnSalvar);
        botoes.add(btnExcluir);
        botoes.add(btnFechar);

        JPanel sul = new JPanel(new BorderLayout());
        sul.add(form, BorderLayout.CENTER);
        sul.add(botoes, BorderLayout.SOUTH);
        raiz.add(sul, BorderLayout.SOUTH);

        setContentPane(raiz);
        getRootPane().setDefaultButton(btnSalvar);
    }

    private static JPanel bloco(String titulo) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder(titulo));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Campo de texto com botoes ao lado. */
    private static JPanel comBotoes(JComponent campo, JButton... botoes) {
        JPanel p = new JPanel(new BorderLayout(3, 0));
        p.add(campo, BorderLayout.CENTER);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        for (JButton b : botoes) dir.add(b);
        p.add(dir, BorderLayout.EAST);
        return p;
    }

    /** Rotulo + campo em uma grade de 4 colunas (rotulo, campo, rotulo, campo). */
    private static void campo(JPanel p, int linha, int coluna, String rotulo, JComponent comp, int largura) {
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 6, 3, 6);
        c.gridy = linha;
        c.gridx = coluna;
        c.anchor = GridBagConstraints.EAST;
        p.add(new JLabel(rotulo), c);

        c.gridx = coluna + 1;
        c.gridwidth = largura;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        p.add(comp, c);
    }

    private void configurarEventos() {
        btnNovo.addActionListener(e -> novo());
        btnSalvar.addActionListener(e -> salvar());
        btnExcluir.addActionListener(e -> excluir());
        btnFechar.addActionListener(e -> dispose());
        btnReceita.addActionListener(e -> consultarReceita());
        btnSintegra.addActionListener(e -> abrirSintegra());
        btnCep.addActionListener(e -> buscarCep(true));
        btnCertEscolher.addActionListener(e -> escolherCertificado());
        btnCertLer.addActionListener(e -> lerCertificado());
        btnCoordenadas.addActionListener(e -> buscarCoordenadas(true));
        btnIbge.addActionListener(e -> {
            String cod = resolverIbge();
            if (!fiscal.CodigoMunicipio.valido(cod)) {
                aviso("Codigo IBGE nao encontrado. Confira CEP, cidade e UF (ou digite o codigo).", txtIbge);
            }
        });

        txtPesquisa.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
        });

        tabela.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && tabela.getSelectedRow() >= 0) {
                editar(empresas.get(tabela.convertRowIndexToModel(tabela.getSelectedRow())));
            }
        });

        // formata CNPJ e CEP ao sair do campo
        txtCnpj.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                txtCnpj.setText(formatarCnpj(txtCnpj.getText()));
            }
        });
        txtCep.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                txtCep.setText(formatarCep(txtCep.getText()));
                // igual a ficha do cliente: ao sair do CEP completo, busca o endereco sem mensagem
                if (!e.isTemporary() && soDigitos(txtCep.getText()).length() == 8
                        && (txtCidade.getText().trim().isEmpty() || txtIbge.getText().trim().isEmpty())) {
                    buscarCep(false);
                }
            }
        });
    }

    // ==================================================================
    // CONSULTAS: RECEITA (CNPJ), SINTEGRA (IE), CEP e IBGE (SEFAZ)
    // ==================================================================

    /** Consulta o CNPJ na Receita e preenche a ficha. Nao grava: o usuario confere e clica em Salvar. */
    private void consultarReceita() {
        consulta.DadosCnpj d = consulta.DialogoConsultaCnpj.consultar(this, txtCnpj.getText());
        if (d == null) return;

        if (emEdicao != null && !txtRazaoSocial.getText().trim().isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this,
                    "Substituir os dados de '" + txtRazaoSocial.getText().trim() + "' pelos dados da Receita?\n"
                  + "(Telefone e e-mail so sao trocados se a Receita informar.)",
                    "Consulta CNPJ", JOptionPane.YES_NO_OPTION);
            if (op != JOptionPane.YES_OPTION) return;
        }

        txtCnpj.setText(d.cnpjFormatado());
        preencherSeInformado(txtRazaoSocial, d.razaoSocial);
        preencherSeInformado(txtNomeFantasia, d.nomeFantasia.isEmpty() ? d.razaoSocial : d.nomeFantasia);
        preencherSeInformado(txtIe, d.inscricaoEstadual);
        preencherSeInformado(txtLogradouro, d.logradouroCompleto());
        preencherSeInformado(txtNumero, d.numero);
        preencherSeInformado(txtEndereco, d.complemento);
        preencherSeInformado(txtBairro, d.bairro);
        preencherSeInformado(txtCidade, d.cidade);
        if (!d.uf.isEmpty()) cbUf.setSelectedItem(d.uf.toUpperCase());
        preencherSeInformado(txtCep, d.cepFormatado());
        preencherSeInformado(txtEmail, d.email.toLowerCase());
        preencherSeInformado(txtTelefone, d.telefone);
        if (fiscal.CodigoMunicipio.valido(d.codigoIbge)) txtIbge.setText(d.codigoIbge);
        else txtIbge.setText(fiscal.CodigoMunicipio.resolver(d.cep, d.cidade, d.uf));

        String falta = d.inscricaoEstadual.isEmpty() ? "\n\nA Inscricao Estadual nao veio na consulta: clique em Sintegra, "
                + "confira e preencha o campo (ou ISENTO)." : "";
        String semIbge = fiscal.CodigoMunicipio.valido(txtIbge.getText()) ? ""
                : "\n\nO codigo IBGE da cidade nao foi encontrado: clique em Buscar CEP ou digite o codigo.";
        String situacao = d.ativa() ? "" : "\n\nATENCAO: situacao na Receita: " + d.situacao;
        JOptionPane.showMessageDialog(this, "Ficha preenchida com os dados da Receita Federal.\n"
                        + "Confira e clique em Salvar para gravar." + situacao + falta + semIbge,
                "Consulta CNPJ", d.ativa() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        txtRazaoSocial.requestFocusInWindow();
        txtRazaoSocial.setCaretPosition(0);
    }

    /** Abre o Sintegra (consulta da IE) no navegador e copia o CNPJ para colar. */
    private void abrirSintegra() {
        String cnpj = soDigitos(txtCnpj.getText());
        if (!cnpj.isEmpty()) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(cnpj), null);
            } catch (Exception ignored) { }
        }
        String url = "http://www.sintegra.gov.br/";
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
                if (!cnpj.isEmpty()) {
                    info("O Sintegra foi aberto no navegador. Escolha a UF " + nvl((String) cbUf.getSelectedItem())
                            + " e cole o CNPJ (Ctrl+V), que ja foi copiado.\n"
                            + "Depois preencha a Inscricao Estadual nesta tela.");
                }
                return;
            }
        } catch (Exception ignored) { }
        info("Abra no navegador: " + url + (cnpj.isEmpty() ? "" : "\nCNPJ (ja copiado): " + cnpj));
    }

    /**
     * Busca o CEP na internet e preenche cidade, UF e codigo IBGE (e rua/bairro se estiverem vazios).
     * @param avisar true = mostra mensagem (botao); false = silencioso (ao sair do campo CEP)
     */
    private void buscarCep(boolean avisar) {
        String cep = txtCep.getText();
        if (soDigitos(cep).length() != 8) {
            if (avisar) aviso("Digite o CEP com 8 numeros.", txtCep);
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<consulta.CepService.Endereco, Void>() {
            @Override protected consulta.CepService.Endereco doInBackground() throws Exception {
                return consulta.CepService.consultar(cep);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                consulta.CepService.Endereco e;
                try {
                    e = get();
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    if (avisar) aviso(c.getMessage()
                            + "\n\nSe nao tiver internet, digite o codigo IBGE da cidade no campo Codigo IBGE.", txtCep);
                    return;
                }
                txtCep.setText(consulta.CepService.formatar(e.cep));
                if (txtLogradouro.getText().trim().isEmpty() && !e.logradouro.isEmpty()) txtLogradouro.setText(e.logradouro.toUpperCase());
                if (txtBairro.getText().trim().isEmpty() && !e.bairro.isEmpty()) txtBairro.setText(e.bairro.toUpperCase());
                txtCidade.setText(e.cidade.toUpperCase());
                if (!e.uf.isEmpty()) cbUf.setSelectedItem(e.uf.toUpperCase());
                if (!e.ibge.isEmpty()) txtIbge.setText(e.ibge);
                if (avisar) {
                    JOptionPane.showMessageDialog(ManutencaoEmpresa.this, "CEP " + consulta.CepService.formatar(e.cep) + ":\n" + e
                                    + (e.ibge.isEmpty() ? "\n\nO codigo IBGE nao veio: clique em IBGE ou digite o codigo." : "")
                                    + "\n\nConfira e clique em Salvar para gravar.",
                            "CEP", JOptionPane.INFORMATION_MESSAGE);
                }
                if (txtNumero.getText().trim().isEmpty()) txtNumero.requestFocusInWindow();
                else if (avisar) buscarCoordenadas(false);   // 1.12.0: endereco novo -> coordenadas do mapa
            }
        }.execute();
    }

    /** Codigo IBGE: o digitado ou, se vazio, procurado pelo CEP / cidade (pode usar a internet). */
    private String resolverIbge() {
        String atual = soDigitos(txtIbge.getText());
        if (fiscal.CodigoMunicipio.valido(atual)) return atual;
        if (txtCidade.getText().trim().isEmpty() && soDigitos(txtCep.getText()).length() != 8) return "";
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            String cod = fiscal.CodigoMunicipio.resolver(txtCep.getText(), txtCidade.getText(), (String) cbUf.getSelectedItem());
            if (fiscal.CodigoMunicipio.valido(cod)) txtIbge.setText(cod);
            return fiscal.CodigoMunicipio.valido(cod) ? cod : "";
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    // ==================================================================
    // 1.12.0: CERTIFICADO A1 -> FICHA INTEIRA (Receita, SEFAZ, CEP, IBGE, mapa)
    // ==================================================================

    private void escolherCertificado() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Selecione o certificado A1 (.pfx) desta empresa / filial");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Certificado A1 (*.pfx, *.p12)", "pfx", "p12"));
        String atual = txtCert.getText().trim();
        if (!atual.isEmpty()) fc.setSelectedFile(new java.io.File(atual));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        txtCert.setText(fc.getSelectedFile().getAbsolutePath().replace('\\', '/'));
        txtSenhaCert.setText("");
        lerCertificado();
    }

    /** Pede a senha (se vazia), le o certificado e consulta tudo em segundo plano. */
    private void lerCertificado() {
        String caminho = txtCert.getText().trim();
        if (caminho.isEmpty()) { escolherCertificado(); return; }
        if (txtSenhaCert.getPassword().length == 0) {
            JPasswordField pf = new JPasswordField(16);
            int op = JOptionPane.showConfirmDialog(this, new Object[]{"Senha do certificado:", pf}, "Certificado A1",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.OK_OPTION || pf.getPassword().length == 0) return;
            txtSenhaCert.setText(new String(pf.getPassword()));
        }
        String senha = new String(txtSenhaCert.getPassword());
        String[] c;
        try {
            c = fiscal.EmpresaCertificado.lerCertificado(caminho, senha);
        } catch (Exception ex) {
            statusCert(ex.getMessage(), true);
            aviso("Nao foi possivel abrir o certificado:\n" + ex.getMessage(), txtSenhaCert);
            return;
        }
        String cnpjCert = c[0];
        if (emEdicao == null && cnpjCert.length() == 14) abrirExistentePeloCnpj(cnpjCert, caminho, senha);
        String cnpjFicha = soDigitos(txtCnpj.getText());
        if (cnpjCert.length() != 14) {
            aviso("O certificado nao tem CNPJ (e-CPF?). Use o certificado e-CNPJ da empresa.", txtCert);
            return;
        }
        if (cnpjFicha.length() == 14 && !cnpjFicha.equals(cnpjCert)) {
            int op = JOptionPane.showConfirmDialog(this, "O certificado e do CNPJ " + formatarCnpj(cnpjCert)
                            + ",\nmas a ficha esta com o CNPJ " + formatarCnpj(cnpjFicha) + ".\n\n"
                            + "Trocar os dados da ficha pelos do certificado?",
                    "Certificado de outro CNPJ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        } else if (emEdicao != null && !txtRazaoSocial.getText().trim().isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this, "Atualizar a ficha de '" + txtRazaoSocial.getText().trim()
                            + "' com os dados do certificado, da Receita e da SEFAZ?\n"
                            + "(Campos que as consultas nao trouxerem ficam como estao.)",
                    "Certificado", JOptionPane.YES_NO_OPTION);
            if (op != JOptionPane.YES_OPTION) {
                statusCert(c[1] + " - " + (c[3].isEmpty() ? "valido ate " : "VENCIDO em ") + c[2], !c[3].isEmpty());
                return;
            }
        }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        btnCertLer.setEnabled(false);
        btnCertEscolher.setEnabled(false);
        new SwingWorker<fiscal.EmpresaCertificado.Resultado, String>() {
            @Override protected fiscal.EmpresaCertificado.Resultado doInBackground() throws Exception {
                return fiscal.EmpresaCertificado.consultar(caminho, senha, this::publish);
            }
            @Override protected void process(List<String> etapas) {
                statusCert(etapas.get(etapas.size() - 1), false);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnCertLer.setEnabled(true);
                btnCertEscolher.setEnabled(true);
                fiscal.EmpresaCertificado.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    statusCert(t.getMessage(), true);
                    aviso("Nao foi possivel ler o certificado:\n" + t.getMessage(), txtCert);
                    return;
                }
                aplicarCertificado(r);
            }
        }.execute();
    }

    /**
     * 1.12.0: em modo INCLUIR, se o CNPJ do certificado ja esta cadastrado, passa a ALTERAR essa empresa
     * (a filial cujo codigo bate com o numero do CNPJ, ou a primeira). Mantem o certificado e a senha escolhidos.
     */
    private void abrirExistentePeloCnpj(String cnpj, String caminho, String senha) {
        List<Empresa> achadas;
        try {
            achadas = listar(cnpj);
        } catch (SQLException ex) {
            return;
        }
        achadas.removeIf(x -> !soDigitos(x.cnpj).equals(cnpj));
        if (achadas.isEmpty()) return;
        String ordem = "1";
        try { ordem = String.valueOf(Integer.parseInt(cnpj.substring(8, 12))); } catch (Exception ignorado) { }
        Empresa alvo = achadas.get(0);
        for (Empresa x : achadas) if (ordem.equals(nvl(x.codigoFilial).trim())) { alvo = x; break; }
        if (!txtPesquisa.getText().isEmpty()) txtPesquisa.setText("");   // a linha precisa estar na lista
        selecionar(alvo.id);
        if (emEdicao == null || emEdicao.id != alvo.id) editar(alvo);
        txtCert.setText(caminho);
        txtSenhaCert.setText(senha);
    }

    /** Preenche a ficha com o resultado (so troca o que veio preenchido) e mostra o resumo das consultas. */
    private void aplicarCertificado(fiscal.EmpresaCertificado.Resultado r) {
        txtCert.setText(r.certCopia);
        txtCnpj.setText(formatarCnpj(r.cnpj));
        preencherSeInformado(txtRazaoSocial, r.razaoSocial);
        preencherSeInformado(txtNomeFantasia, r.nomeFantasia.isEmpty() ? r.razaoSocial : r.nomeFantasia);
        preencherSeInformado(txtIe, r.ie);
        if (!r.crt.isEmpty()) selecionarCrt(r.crt);
        preencherSeInformado(txtLogradouro, r.logradouro);
        preencherSeInformado(txtNumero, r.numero);
        preencherSeInformado(txtEndereco, r.complemento);
        preencherSeInformado(txtBairro, r.bairro);
        preencherSeInformado(txtCidade, r.cidade);
        if (!r.uf.isEmpty()) cbUf.setSelectedItem(r.uf);
        if (r.cep.length() == 8) txtCep.setText(formatarCep(r.cep));
        if (fiscal.CodigoMunicipio.valido(r.ibge)) txtIbge.setText(r.ibge);
        preencherSeInformado(txtTelefone, r.telefone);
        if (txtEmail.getText().trim().isEmpty()) preencherSeInformado(txtEmail, r.email);
        if (r.latitude != null && r.longitude != null) {
            txtLatitude.setText(fiscal.EmpresaCertificado.fmt(r.latitude));
            txtLongitude.setText(fiscal.EmpresaCertificado.fmt(r.longitude));
        }
        // filial nova: 0001 = matriz; 0002... = filial pelo numero do CNPJ
        if (emEdicao == null && txtCodigoFilial.getText().trim().isEmpty()) {
            int ordem = 1;
            try { ordem = Integer.parseInt(r.cnpj.substring(8, 12)); } catch (Exception ignorado) { }
            txtCodigoFilial.setText(String.valueOf(ordem));
            if (txtNomeFilial.getText().trim().isEmpty()) txtNomeFilial.setText(ordem == 1 ? "MATRIZ" : "FILIAL " + ordem);
        }
        if (txtIpHost.getText().trim().isEmpty()) txtIpHost.setText(nvl(util.Conexao.getServidor()));
        statusCert(r.titular + " - " + (r.vencido ? "VENCIDO em " : "valido ate ") + r.validade, r.vencido);

        StringBuilder sb = new StringBuilder("Ficha preenchida pelo certificado:\n\n");
        for (String et : r.etapas) sb.append("  - ").append(et).append('\n');
        sb.append("\nConfira e clique em Salvar. Ao salvar, os dados e o certificado tambem vao para o\n"
                + "emitente das notas (emitente.properties) deste computador.");
        if (r.vencido) sb.append("\n\nATENCAO: o certificado esta VENCIDO. A SEFAZ nao aceita notas com ele.");
        JOptionPane.showMessageDialog(this, sb.toString(), "Certificado A1",
                r.vencido ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
        txtRazaoSocial.setCaretPosition(0);
    }

    private void statusCert(String msg, boolean erro) {
        lblCert.setText(msg == null || msg.isEmpty() ? " " : msg);
        lblCert.setForeground(erro ? new Color(180, 30, 30) : new Color(0, 110, 40));
    }

    private void selecionarCrt(String crt) {
        cbCrt.setSelectedIndex(0);
        for (int i = 1; i < CRTS.length; i++) {
            if (CRTS[i].startsWith(nvl(crt).trim() + " ")) { cbCrt.setSelectedIndex(i); return; }
        }
    }

    private String crtSelecionado() {
        String s = (String) cbCrt.getSelectedItem();
        return s == null || s.isEmpty() ? null : s.substring(0, 1);
    }

    /** Latitude/longitude pelo endereco da ficha (OpenStreetMap / BrasilAPI), em segundo plano. */
    private void buscarCoordenadas(boolean avisar) {
        String[] end = {txtLogradouro.getText().trim(), txtNumero.getText().trim()};
        String bairro = txtBairro.getText().trim(), cidade = txtCidade.getText().trim();
        String uf = nvl((String) cbUf.getSelectedItem()), cep = soDigitos(txtCep.getText());
        if (cidade.isEmpty() && cep.length() != 8) {
            if (avisar) aviso("Preencha o endereco (ou o CEP) antes de buscar no mapa.", txtCep);
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        btnCoordenadas.setEnabled(false);
        new SwingWorker<double[], Void>() {
            @Override protected double[] doInBackground() {
                return fiscal.EmpresaCertificado.coordenadas(end[0], end[1], bairro, cidade, uf, cep);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnCoordenadas.setEnabled(true);
                double[] g = null;
                try { g = get(); } catch (Exception ignorado) { }
                if (g == null) {
                    if (avisar) aviso("Coordenadas nao encontradas para este endereco (sem internet?).\n"
                            + "Digite a latitude e a longitude, se souber.", txtLatitude);
                    return;
                }
                txtLatitude.setText(fiscal.EmpresaCertificado.fmt(g[0]));
                txtLongitude.setText(fiscal.EmpresaCertificado.fmt(g[1]));
                if (avisar) info("Coordenadas: " + fiscal.EmpresaCertificado.fmt(g[0]) + ", " + fiscal.EmpresaCertificado.fmt(g[1])
                        + (g.length > 2 && g[2] > 0 ? "\n(aproximado: centro da cidade - confira o numero e a rua)" : "")
                        + "\n\nClique em Salvar para gravar.");
            }
        }.execute();
    }

    private static Double numero(String s) {
        String t = s == null ? "" : s.trim().replace(',', '.');
        if (t.isEmpty()) return null;
        return Double.valueOf(t);
    }

    private static void preencherSeInformado(JTextField campo, String valor) {
        if (campo == null || valor == null || valor.trim().isEmpty()) return;
        campo.setText(valor.trim());
        campo.setCaretPosition(0);
    }

    // ==================================================================
    // ACOES
    // ==================================================================
    private void carregarLista() {
        if (!conferiuEmitente) {
            conferiuEmitente = true;
            try {
                String msg = restaurarDoEmitente();
                if (msg != null) System.out.println("[Empresa] " + msg);
            } catch (Exception e) {
                System.err.println("[Empresa] Nao foi possivel conferir o emitente.properties: " + e.getMessage());
            }
        }
        try {
            empresas.clear();
            empresas.addAll(listar(txtPesquisa.getText()));
        } catch (SQLException e) {
            mostrarErro(this, "Nao foi possivel carregar as empresas.", e);
            return;
        }
        modelo.setRowCount(0);
        for (Empresa emp : empresas) {
            modelo.addRow(new Object[]{emp.id, emp.nomeFantasia, formatarCnpj(emp.cnpj), nvl(emp.codigoFilial),
                    nvl(emp.nomeFilial), nvl(emp.uf), nvl(emp.ipHostServidor)});
        }
    }

    private void novo() {
        emEdicao = null;
        tabela.clearSelection();
        lblModo.setText("INCLUIR nova empresa / filial");
        for (JTextField t : new JTextField[]{txtRazaoSocial, txtNomeFantasia, txtCnpj, txtIe, txtCodigoFilial,
                txtNomeFilial, txtLogradouro, txtNumero, txtEndereco, txtBairro, txtCep, txtEmail, txtIpHost,
                txtCidade, txtIbge, txtTelefone, txtCert, txtIm, txtLatitude, txtLongitude}) {
            t.setText("");
        }
        txtSenhaCert.setText("");
        cbCrt.setSelectedIndex(0);
        statusCert("Opcional: escolha o certificado A1 para preencher a ficha sozinha.", false);
        lblCert.setForeground(Color.GRAY);
        cbUf.setSelectedItem("SP");
        btnExcluir.setEnabled(false);
        txtRazaoSocial.requestFocusInWindow();
    }

    private void editar(Empresa emp) {
        emEdicao = emp;
        lblModo.setText("ALTERAR: " + emp.nomeFantasia + " (ID " + emp.id + ")");
        txtRazaoSocial.setText(nvl(emp.razaoSocial));
        txtNomeFantasia.setText(nvl(emp.nomeFantasia));
        txtCnpj.setText(formatarCnpj(emp.cnpj));
        txtIe.setText(nvl(emp.inscricaoEstadual));
        txtCodigoFilial.setText(nvl(emp.codigoFilial));
        txtNomeFilial.setText(nvl(emp.nomeFilial));
        // rua / numero / complemento separados do que esta gravado (logradouro + "numero, complemento",
        // ou o formato antigo do Primeiro Acesso "RUA X, 123" nos dois campos)
        String[] end = fiscal.EmpresaCertificado.separarEndereco(emp.logradouro, emp.endereco);
        txtLogradouro.setText(end[0]);
        txtNumero.setText(end[1]);
        txtEndereco.setText(end[2]);
        txtLogradouro.setCaretPosition(0);
        txtBairro.setText(nvl(emp.bairro));
        txtCep.setText(formatarCep(emp.cep));
        cbUf.setSelectedItem(emp.uf == null ? "" : emp.uf.toUpperCase());
        txtEmail.setText(nvl(emp.email));
        txtIpHost.setText(nvl(emp.ipHostServidor));
        txtCidade.setText(nvl(emp.cidade));
        txtIbge.setText(nvl(emp.codMunicipio));
        txtTelefone.setText(nvl(emp.telefone));
        selecionarCrt(emp.crt);
        txtIm.setText(nvl(emp.inscricaoMunicipal));
        txtLatitude.setText(emp.latitude == null ? "" : fiscal.EmpresaCertificado.fmt(emp.latitude));
        txtLongitude.setText(emp.longitude == null ? "" : fiscal.EmpresaCertificado.fmt(emp.longitude));
        txtCert.setText(nvl(emp.certArquivo));
        txtSenhaCert.setText(nvl(emp.certSenha));
        if (nvl(emp.certArquivo).isEmpty()) {
            statusCert("Sem certificado. Opcional: escolha o .pfx para preencher a ficha e o emitente.", false);
            lblCert.setForeground(Color.GRAY);
        } else {
            try {
                String[] c = fiscal.EmpresaCertificado.lerCertificado(emp.certArquivo, nvl(emp.certSenha));
                statusCert(c[1] + " - " + (c[3].isEmpty() ? "valido ate " : "VENCIDO em ") + c[2], !c[3].isEmpty());
            } catch (Exception ex) {
                statusCert("Certificado: " + ex.getMessage(), true);
            }
        }
        btnExcluir.setEnabled(true);
    }

    private void salvar() {
        Empresa e = new Empresa();
        e.razaoSocial = txtRazaoSocial.getText().trim();
        e.nomeFantasia = txtNomeFantasia.getText().trim();
        e.cnpj = soDigitos(txtCnpj.getText());
        e.inscricaoEstadual = vazioParaNull(txtIe.getText().trim().toUpperCase());
        e.codigoFilial = vazioParaNull(txtCodigoFilial.getText().trim());
        e.nomeFilial = vazioParaNull(txtNomeFilial.getText().trim());
        e.logradouro = vazioParaNull(txtLogradouro.getText().trim().toUpperCase());
        String numeroEnd = txtNumero.getText().trim().toUpperCase().replace(",", " ").replaceAll("\\s+", " ");
        if (numeroEnd.matches("S\\.?/?\\s*N\\.?|SN|SEM NUMERO|SEM N[UÚ]MERO")) numeroEnd = "S/N";
        String complemento = txtEndereco.getText().trim().toUpperCase();
        if (e.logradouro == null) { aviso("Informe o Logradouro (rua, avenida...).", txtLogradouro); return; }
        if (numeroEnd.isEmpty()) {
            aviso("Informe o Numero do endereco.\nSe o local nao tiver numero, digite S/N.\n\n"
                    + "Ele vai no endereco do emitente da NF-e e da NFC-e.", txtNumero);
            return;
        }
        if (numeroEnd.length() > 60) { aviso("Numero: maximo 60 caracteres.", txtNumero); return; }
        // gravado como "numero, complemento" na coluna endereco (formato lido pela NF-e, DANFE e relatorios)
        e.endereco = numeroEnd + (complemento.isEmpty() ? "" : ", " + complemento);
        e.bairro = vazioParaNull(txtBairro.getText().trim());
        e.cep = vazioParaNull(formatarCep(txtCep.getText()));
        e.uf = vazioParaNull((String) cbUf.getSelectedItem());
        e.email = vazioParaNull(txtEmail.getText().trim());
        e.ipHostServidor = vazioParaNull(txtIpHost.getText().trim());
        e.cidade = vazioParaNull(txtCidade.getText().trim().toUpperCase());
        e.telefone = vazioParaNull(txtTelefone.getText().trim());
        e.codMunicipio = vazioParaNull(resolverIbge());
        e.crt = crtSelecionado();
        e.inscricaoMunicipal = vazioParaNull(txtIm.getText().trim().toUpperCase());
        e.certArquivo = vazioParaNull(txtCert.getText().trim().replace('\\', '/'));
        e.certSenha = e.certArquivo == null ? null : new String(txtSenhaCert.getPassword());
        try {
            e.latitude = numero(txtLatitude.getText());
            e.longitude = numero(txtLongitude.getText());
        } catch (NumberFormatException ex) {
            aviso("Latitude / longitude invalida (use numeros como -22.905600).", txtLatitude); return;
        }
        if ((e.latitude == null) != (e.longitude == null)
                || (e.latitude != null && (Math.abs(e.latitude) > 90 || Math.abs(e.longitude) > 180))) {
            aviso("Informe latitude (-90 a 90) e longitude (-180 a 180), ou deixe as duas vazias.", txtLatitude); return;
        }
        if (e.inscricaoMunicipal != null && e.inscricaoMunicipal.length() > 20) { aviso("Inscricao Municipal: maximo 20 caracteres.", txtIm); return; }

        // ---- validacoes ----
        if (e.razaoSocial.isEmpty()) { aviso("Informe a Razao Social.", txtRazaoSocial); return; }
        if (e.razaoSocial.length() > 100) { aviso("Razao Social: maximo 100 caracteres.", txtRazaoSocial); return; }
        if (e.nomeFantasia.isEmpty()) { aviso("Informe o Nome Fantasia.", txtNomeFantasia); return; }
        if (e.nomeFantasia.length() > 100) { aviso("Nome Fantasia: maximo 100 caracteres.", txtNomeFantasia); return; }
        if (!cnpjValido(e.cnpj)) { aviso("CNPJ invalido.", txtCnpj); return; }
        if (e.inscricaoEstadual != null && !e.inscricaoEstadual.equals("ISENTO")
                && !e.inscricaoEstadual.matches("[0-9.\\-/]{2,20}")) {
            aviso("Inscricao Estadual: use somente numeros ou ISENTO.", txtIe); return;
        }
        if (e.codigoFilial != null && e.codigoFilial.length() > 10) {
            aviso("Codigo da filial: maximo 10 caracteres.", txtCodigoFilial); return;
        }
        if (e.nomeFilial != null && e.nomeFilial.length() > 100) { aviso("Nome da filial: maximo 100 caracteres.", txtNomeFilial); return; }
        if (e.logradouro != null && e.logradouro.length() > 150) { aviso("Logradouro: maximo 150 caracteres.", txtLogradouro); return; }
        if (e.endereco != null && e.endereco.length() > 150) { aviso("Endereco: maximo 150 caracteres.", txtEndereco); return; }
        if (e.bairro != null && e.bairro.length() > 60) { aviso("Bairro: maximo 60 caracteres.", txtBairro); return; }
        if (e.cep != null && soDigitos(e.cep).length() != 8) { aviso("CEP deve ter 8 digitos.", txtCep); return; }
        if (e.email != null && (e.email.length() > 80 || !EMAIL.matcher(e.email).matches())) {
            aviso("E-mail invalido.", txtEmail); return;
        }
        if (e.ipHostServidor != null && !HOST.matcher(e.ipHostServidor).matches()) {
            aviso("IP / Host invalido (use algo como 192.168.0.10 ou SERVIDOR).", txtIpHost); return;
        }
        if (e.cidade != null && e.cidade.length() > 60) { aviso("Cidade: maximo 60 caracteres.", txtCidade); return; }
        if (e.telefone != null && e.telefone.length() > 20) { aviso("Telefone: maximo 20 caracteres.", txtTelefone); return; }
        if (!soDigitos(txtIbge.getText()).isEmpty() && !fiscal.CodigoMunicipio.valido(soDigitos(txtIbge.getText()))) {
            aviso("Codigo IBGE deve ter 7 numeros.", txtIbge); return;
        }
        if (e.codMunicipio == null) {
            int r = JOptionPane.showConfirmDialog(this,
                    "O codigo IBGE da cidade nao foi encontrado (sem internet?).\n"
                  + "Sem ele a NF-e nao e aceita pela SEFAZ. Clique em Buscar CEP ou digite o codigo.\n\n"
                  + "Salvar assim mesmo?",
                    "Codigo IBGE", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) { txtIbge.requestFocusInWindow(); return; }
        }
        // 1.12.0: certificado informado precisa abrir com a senha e ser deste CNPJ
        if (e.certArquivo != null) {
            try {
                String[] c = fiscal.EmpresaCertificado.lerCertificado(e.certArquivo, e.certSenha);
                if (c[0].length() == 14 && !c[0].equals(e.cnpj)) {
                    aviso("O certificado e do CNPJ " + formatarCnpj(c[0]) + ", diferente do CNPJ da ficha.\n"
                            + "Cada filial usa o certificado do seu CNPJ.", txtCert);
                    return;
                }
                // escolhido e salvo sem clicar em "Ler": copia agora para a pasta de certificados
                java.io.File copia = fiscal.EmpresaCertificado.copiarCertificado(new java.io.File(e.certArquivo), e.cnpj);
                e.certArquivo = copia.getAbsolutePath().replace('\\', '/');
                txtCert.setText(e.certArquivo);
            } catch (Exception ex) {
                aviso("Certificado: " + ex.getMessage() + "\n\nConfira o arquivo e a senha, ou apague o campo Certificado.", txtSenhaCert);
                return;
            }
        }

        try {
            // 1.12.0: em modo INCLUIR com CNPJ + filial que ja existem (ex.: leu o certificado sem selecionar a linha),
            // oferece atualizar a empresa existente em vez de recusar
            if (emEdicao == null) {
                Empresa existente = buscarPorCnpjFilial(e.cnpj, e.codigoFilial);
                if (existente != null) {
                    int op = JOptionPane.showConfirmDialog(this, "A empresa " + nvl(existente.nomeFantasia) + " (CNPJ "
                                    + formatarCnpj(existente.cnpj) + ", filial " + nvl(existente.codigoFilial) + ", ID "
                                    + existente.id + ") ja esta cadastrada.\n\nAtualizar esta empresa com os dados da ficha?",
                            "Empresa ja cadastrada", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                    if (op != JOptionPane.YES_OPTION) return;
                    emEdicao = existente;
                    lblModo.setText("ALTERAR: " + nvl(existente.nomeFantasia) + " (ID " + existente.id + ")");
                    btnExcluir.setEnabled(true);
                }
            }
            int idAtual = emEdicao == null ? 0 : emEdicao.id;
            if (existe(e.cnpj, e.codigoFilial, idAtual)) {
                aviso("Ja existe uma empresa com este CNPJ e codigo de filial.", txtCnpj); return;
            }

            if (emEdicao == null) {
                incluir(e);
                info("Empresa " + e.nomeFantasia + " incluida.");
            } else {
                e.id = emEdicao.id;
                boolean mudouChave = !soDigitos(emEdicao.cnpj).equals(e.cnpj)
                        || !nvl(emEdicao.codigoFilial).equals(nvl(e.codigoFilial));
                boolean levarUsuarios = false;

                if (mudouChave) {
                    int vinculados = contarUsuariosVinculados(emEdicao.cnpj, emEdicao.codigoFilial);
                    if (vinculados > 0) {
                        int r = JOptionPane.showConfirmDialog(this,
                                "O CNPJ ou o codigo da filial foi alterado e existem " + vinculados
                              + " usuario(s) ligados a esta empresa.\n\n"
                              + "Deseja atualizar tambem esses usuarios para o novo CNPJ/filial?\n"
                              + "(Se escolher Nao, eles ficarao sem empresa valida.)",
                                "Usuarios vinculados", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                        if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
                        levarUsuarios = (r == JOptionPane.YES_OPTION);
                    }
                }
                alterar(e, emEdicao, levarUsuarios);
                info("Empresa " + e.nomeFantasia + " alterada.");
            }
            atualizarEmitente(e, emEdicao);
            carregarLista();
            selecionar(e.id);
        } catch (SQLException ex) {
            mostrarErro(this, "Nao foi possivel salvar a empresa.", ex);
        }
    }

    /**
     * 1.12.0: a empresa e a fonte dos dados do emitente. Depois de salvar, grava no emitente.properties
     * deste computador quando esta empresa/filial ja e o emitente (ou ainda nao ha emitente).
     * Se o computador emite por outro CNPJ e esta filial tem certificado, pergunta se deve trocar.
     */
    private void atualizarEmitente(Empresa e, Empresa antiga) {
        String[] atual = fiscal.EmpresaCertificado.emitenteAtual();
        String cnpjAtual = atual[0], filialAtual = atual[1];
        String cnpjAntigo = antiga == null ? "" : soDigitos(antiga.cnpj);
        boolean ehEmitente = cnpjAtual.isEmpty()
                || ((cnpjAtual.equals(e.cnpj) || cnpjAtual.equals(cnpjAntigo))
                    && (filialAtual.isEmpty() || filialAtual.equals(nvl(e.codigoFilial))
                        || (antiga != null && filialAtual.equals(nvl(antiga.codigoFilial)))));
        if (!ehEmitente) {
            if (e.certArquivo == null) return;   // outra filial sem certificado: nada a fazer neste computador
            String nomeAtual = nvl(fiscal.ArquivoEmitente.lerSeExistir().getProperty("NOME_EMITENTE"));
            int op = JOptionPane.showConfirmDialog(this, "Este computador emite as notas hoje por:\n  "
                            + (nomeAtual.isEmpty() ? "" : nomeAtual + " - ") + "CNPJ " + formatarCnpj(cnpjAtual)
                            + (filialAtual.isEmpty() ? "" : " (filial " + filialAtual + ")") + "\n\n"
                            + "Passar a emitir por " + e.razaoSocial + " - CNPJ " + formatarCnpj(e.cnpj)
                            + (e.codigoFilial == null ? "" : " (filial " + e.codigoFilial + ")") + "?\n\n"
                            + "(Sim = o emitente.properties deste computador passa a usar esta filial e o certificado dela.)",
                    "Emitente deste computador", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        try {
            java.io.File f = fiscal.EmpresaCertificado.gravarEmitente(e);
            System.out.println("[Empresa] emitente.properties atualizado pela empresa " + e.cnpj + ": " + f.getAbsolutePath());
            if (!ehEmitente || cnpjAtual.isEmpty()) {
                info("Emitente das notas deste computador: " + e.razaoSocial + "\nArquivo: " + f.getAbsolutePath()
                        + (e.certArquivo == null ? "\n\nSem certificado A1 o sistema ainda nao emite notas." : ""));
            }
        } catch (Exception ex) {
            mostrarErro(this, "A empresa foi salva, mas o emitente.properties nao pode ser atualizado.", ex);
        }
    }

    private void excluir() {
        if (emEdicao == null) return;
        Empresa emp = emEdicao;
        try {
            if (soDigitos(emp.cnpj).equals(soDigitos(admin.cnpjEmpresa))
                    && nvl(emp.codigoFilial).equals(nvl(admin.codigoFilial))) {
                aviso("Esta e a empresa/filial do administrador que esta usando o sistema e nao pode ser excluida.", null);
                return;
            }
            int vinculados = contarUsuariosVinculados(emp.cnpj, emp.codigoFilial);
            if (vinculados > 0) {
                aviso("Existem " + vinculados + " usuario(s) ligados a esta empresa/filial.\n"
                    + "Mova ou exclua esses usuarios antes de excluir a empresa.", null);
                return;
            }
            int r = JOptionPane.showConfirmDialog(this,
                    "Excluir definitivamente a empresa " + emp.nomeFantasia
                  + (emp.codigoFilial != null ? " (filial " + emp.codigoFilial + ")" : "") + "?\n"
                  + "Esta operacao nao pode ser desfeita.",
                    "Confirmar exclusao", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;

            excluirDoBanco(emp.id);
            info("Empresa " + emp.nomeFantasia + " excluida.");
            carregarLista();
            novo();
        } catch (SQLIntegrityConstraintViolationException ex) {
            aviso("Esta empresa possui registros ligados a ela (vendas, notas etc.) e nao pode ser excluida.", null);
        } catch (SQLException ex) {
            mostrarErro(this, "Nao foi possivel excluir a empresa.", ex);
        }
    }

    private void selecionar(int id) {
        for (int i = 0; i < empresas.size(); i++) {
            if (empresas.get(i).id == id) {
                int v = tabela.convertRowIndexToView(i);
                tabela.setRowSelectionInterval(v, v);
                tabela.scrollRectToVisible(tabela.getCellRect(v, 0, true));
                return;
            }
        }
        novo();
    }

    private void aviso(String msg, JComponent foco) {
        JOptionPane.showMessageDialog(this, msg, "Atencao", JOptionPane.WARNING_MESSAGE);
        if (foco != null) foco.requestFocusInWindow();
    }

    private void info(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Empresas", JOptionPane.INFORMATION_MESSAGE);
    }

    private static void mostrarErro(Component pai, String msg, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(pai, msg + "\n\nDetalhe: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
    }

    // ==================================================================
    // BANCO DE DADOS
    // ==================================================================
    private static Connection conectar() throws SQLException {
        try {
            Connection con = util.Conexao.getConexao();
            if (con == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
            garantirColunas(con);
            return con;
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw new SQLException("Falha ao obter conexao: " + e.getMessage(), e);
        }
    }

    /** CNPJ sem pontuacao, direto no SQL (funciona com dados antigos gravados com mascara). */
    private static final String CNPJ_SQL = "REPLACE(REPLACE(REPLACE(cnpj, '.', ''), '/', ''), '-', '')";
    private static final String CNPJ_USUARIO_SQL =
            "REPLACE(REPLACE(REPLACE(cnpj_empresa, '.', ''), '/', ''), '-', '')";

    private static final String COLUNAS = "id, nome_fantasia, codigo_filial, nome_filial, logradouro, bairro, uf, "
            + "cep, razao_social, cnpj, inscricao_estadual, endereco, email, ip_host_servidor, cidade, cod_municipio, telefone, crt, inscricao_municipal, latitude, longitude, cert_arquivo, cert_senha";

    private static volatile boolean colunasOk;

    /** Cria as colunas cidade, cod_municipio e telefone na tabela empresa se ainda nao existirem (bancos antigos). */
    public static void garantirColunas(Connection con) {
        if (colunasOk) return;
        synchronized (ManutencaoEmpresa.class) {
            if (colunasOk) return;
            String[][] novas = {
                    {"cidade", "VARCHAR(60) NULL"},
                    {"cod_municipio", "VARCHAR(7) NULL"},
                    {"telefone", "VARCHAR(20) NULL"},
                    // 1.12.0: dados fiscais, certificado da filial e coordenadas do mapa
                    {"crt", "CHAR(1) NULL"},
                    {"inscricao_municipal", "VARCHAR(20) NULL"},
                    {"latitude", "DOUBLE NULL"},
                    {"longitude", "DOUBLE NULL"},
                    {"cert_arquivo", "VARCHAR(255) NULL"},
                    {"cert_senha", "VARCHAR(200) NULL"}};
            try {
                for (String[] c : novas) {
                    try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND LOWER(TABLE_NAME) = 'empresa' AND LOWER(COLUMN_NAME) = ?")) {
                        ps.setString(1, c[0]);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next() && rs.getInt(1) > 0) continue;
                        }
                    }
                    try (Statement st = con.createStatement()) {
                        st.execute("ALTER TABLE empresa ADD COLUMN " + c[0] + " " + c[1]);
                        System.out.println("[Empresa] coluna empresa." + c[0] + " criada");
                    }
                }
                colunasOk = true;
            } catch (SQLException ex) {
                System.err.println("[Empresa] Nao foi possivel criar colunas novas: " + ex.getMessage());
            }
        }
    }

    private static Empresa ler(ResultSet rs) throws SQLException {
        Empresa e = new Empresa();
        e.id = rs.getInt("id");
        e.nomeFantasia = rs.getString("nome_fantasia");
        e.codigoFilial = rs.getString("codigo_filial");
        e.nomeFilial = rs.getString("nome_filial");
        e.logradouro = rs.getString("logradouro");
        e.bairro = rs.getString("bairro");
        e.uf = rs.getString("uf");
        e.cep = rs.getString("cep");
        e.razaoSocial = rs.getString("razao_social");
        e.cnpj = rs.getString("cnpj");
        e.inscricaoEstadual = rs.getString("inscricao_estadual");
        e.endereco = rs.getString("endereco");
        e.email = rs.getString("email");
        e.ipHostServidor = rs.getString("ip_host_servidor");
        e.cidade = rs.getString("cidade");
        e.codMunicipio = rs.getString("cod_municipio");
        e.telefone = rs.getString("telefone");
        e.crt = rs.getString("crt");
        e.inscricaoMunicipal = rs.getString("inscricao_municipal");
        e.latitude = rs.getObject("latitude") == null ? null : rs.getDouble("latitude");
        e.longitude = rs.getObject("longitude") == null ? null : rs.getDouble("longitude");
        e.certArquivo = rs.getString("cert_arquivo");
        e.certSenha = abrirSenha(rs.getString("cert_senha"));
        return e;
    }

    public static List<Empresa> listar(String filtro) throws SQLException {
        String f = filtro == null ? "" : filtro.trim();
        String sql = "SELECT " + COLUNAS + " FROM empresa "
                   + "WHERE nome_fantasia LIKE ? OR razao_social LIKE ? OR " + CNPJ_SQL + " LIKE ? "
                   + "ORDER BY nome_fantasia, codigo_filial";
        List<Empresa> lista = new ArrayList<>();
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, "%" + f + "%");
            ps.setString(2, "%" + f + "%");
            ps.setString(3, "%" + soDigitos(f) + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lista.add(ler(rs));
            }
        }
        return lista;
    }

    public static Empresa buscarPorCnpjFilial(String cnpj, String codigoFilial) throws SQLException {
        String sql = "SELECT " + COLUNAS + " FROM empresa WHERE " + CNPJ_SQL + " = ? "
                   + "AND COALESCE(codigo_filial, '') = ? LIMIT 1";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, soDigitos(cnpj));
            ps.setString(2, nvl(codigoFilial));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    private static boolean existe(String cnpj, String codigoFilial, int ignorarId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM empresa WHERE " + CNPJ_SQL + " = ? "
                   + "AND COALESCE(codigo_filial, '') = ? AND id <> ?";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, soDigitos(cnpj));
            ps.setString(2, nvl(codigoFilial));
            ps.setInt(3, ignorarId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static int contarUsuariosVinculados(String cnpj, String codigoFilial) throws SQLException {
        String sql = "SELECT COUNT(*) FROM usuario WHERE " + CNPJ_USUARIO_SQL + " = ? "
                   + "AND COALESCE(codigo_filial, '') = ?";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, soDigitos(cnpj));
            ps.setString(2, nvl(codigoFilial));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static void preencher(PreparedStatement ps, Empresa e) throws SQLException {
        ps.setString(1, e.nomeFantasia);
        ps.setString(2, e.codigoFilial);
        ps.setString(3, e.nomeFilial);
        ps.setString(4, e.logradouro);
        ps.setString(5, e.bairro);
        ps.setString(6, e.uf);
        ps.setString(7, e.cep);
        ps.setString(8, e.razaoSocial);
        ps.setString(9, soDigitos(e.cnpj));
        ps.setString(10, e.inscricaoEstadual);
        ps.setString(11, e.endereco);
        ps.setString(12, e.email);
        ps.setString(13, e.ipHostServidor);
        ps.setString(14, e.cidade);
        ps.setString(15, e.codMunicipio);
        ps.setString(16, e.telefone);
        ps.setString(17, e.crt);
        ps.setString(18, e.inscricaoMunicipal);
        if (e.latitude == null) ps.setNull(19, Types.DOUBLE); else ps.setDouble(19, e.latitude);
        if (e.longitude == null) ps.setNull(20, Types.DOUBLE); else ps.setDouble(20, e.longitude);
        ps.setString(21, e.certArquivo);
        ps.setString(22, guardarSenha(e.certSenha));
    }

    /**
     * 1.16.2: se a ficha da empresa emitente sumiu do banco (ou ficou com campos em branco), refaz com os dados do
     * emitente.properties deste computador. Só preenche o que está vazio. Retorna o que fez, ou null se nada mudou.
     */
    public static String restaurarDoEmitente() throws SQLException {
        java.util.Properties p = fiscal.ArquivoEmitente.lerSeExistir();
        String cnpj = soDigitos(p.getProperty("CNPJ_EMITENTE", ""));
        if (cnpj.length() != 14 && cnpj.length() != 11) return null;
        String filial = nvl(p.getProperty("FILIAL_EMITENTE", "")).trim();
        Empresa e = buscarPorCnpjFilial(cnpj, filial);
        if (e == null) e = buscarPorCnpj(cnpj);
        boolean nova = e == null;
        if (nova) {
            e = new Empresa();
            e.cnpj = cnpj;
            e.codigoFilial = filial.isEmpty() ? null : filial;
        }
        int antes = contarPreenchidos(e);
        String nome = v(p, "NOME_EMITENTE");
        if (vazio(e.razaoSocial)) e.razaoSocial = nome;
        if (vazio(e.nomeFantasia)) e.nomeFantasia = nome;
        if (vazio(e.inscricaoEstadual)) e.inscricaoEstadual = v(p, "IE_EMITENTE");
        if (vazio(e.inscricaoMunicipal)) e.inscricaoMunicipal = v(p, "IM");
        if (vazio(e.crt)) e.crt = v(p, "CRT");
        if (vazio(e.logradouro)) e.logradouro = v(p, "ENDERECO");
        if (vazio(e.endereco)) e.endereco = v(p, "NRO");
        if (vazio(e.bairro)) e.bairro = v(p, "BAIRRO");
        if (vazio(e.cidade)) e.cidade = v(p, "MUNICIPIO");
        if (vazio(e.codMunicipio)) e.codMunicipio = v(p, "COD_MUNICIPIO");
        if (vazio(e.uf)) e.uf = v(p, "UF") == null ? null : v(p, "UF").toUpperCase();
        if (vazio(e.cep)) e.cep = v(p, "CEP") == null ? null : soDigitos(v(p, "CEP"));
        if (vazio(e.telefone)) e.telefone = v(p, "FONE");
        if (vazio(e.certArquivo)) e.certArquivo = v(p, "CERT_PATH");
        if (vazio(e.certSenha) && !vazio(e.certArquivo)) e.certSenha = v(p, "CERT_PASSWORD");
        if (vazio(e.nomeFantasia)) return null;
        if (nova) {
            incluir(e);
            return "ficha da empresa " + cnpj + " refeita a partir do emitente.properties (ID " + e.id + ")";
        }
        if (contarPreenchidos(e) == antes) return null;
        alterar(e, e, false);
        return "campos em branco da empresa " + cnpj + " preenchidos pelo emitente.properties";
    }

    private static Empresa buscarPorCnpj(String cnpj) throws SQLException {
        String sql = "SELECT id, nome_fantasia, codigo_filial, nome_filial, logradouro, bairro, uf, cep, razao_social, cnpj, "
                + "inscricao_estadual, endereco, email, ip_host_servidor, cidade, cod_municipio, telefone, crt, inscricao_municipal, "
                + "latitude, longitude, cert_arquivo, cert_senha FROM empresa "
                + "WHERE REPLACE(REPLACE(REPLACE(cnpj, '.', ''), '/', ''), '-', '') = ? ORDER BY id LIMIT 1";
        try (Connection c = conectar(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, cnpj);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    private static String v(java.util.Properties p, String chave) {
        String s = p.getProperty(chave);
        return s != null && !s.trim().isEmpty() ? s.trim() : null;
    }

    private static boolean vazio(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static int contarPreenchidos(Empresa e) {
        int n = 0;
        for (String s : new String[]{e.razaoSocial, e.nomeFantasia, e.inscricaoEstadual, e.inscricaoMunicipal, e.crt, e.logradouro,
                e.endereco, e.bairro, e.cidade, e.codMunicipio, e.uf, e.cep, e.telefone, e.certArquivo, e.certSenha}) {
            if (!vazio(s)) n++;
        }
        return n;
    }

    public static void incluir(Empresa e) throws SQLException {
        String sql = "INSERT INTO empresa (nome_fantasia, codigo_filial, nome_filial, logradouro, bairro, uf, cep, "
                   + "razao_social, cnpj, inscricao_estadual, endereco, email, ip_host_servidor, cidade, cod_municipio, telefone, "
                   + "crt, inscricao_municipal, latitude, longitude, cert_arquivo, cert_senha) "
                   + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection con = conectar();
             PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            preencher(ps, e);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) e.id = rs.getInt(1);
            }
        }
    }

    /**
     * Altera a empresa. Se levarUsuarios = true, os usuarios que estavam no CNPJ/filial antigo
     * passam para o novo, na mesma transacao.
     */
    public static void alterar(Empresa nova, Empresa antiga, boolean levarUsuarios) throws SQLException {
        String sql = "UPDATE empresa SET nome_fantasia = ?, codigo_filial = ?, nome_filial = ?, logradouro = ?, "
                   + "bairro = ?, uf = ?, cep = ?, razao_social = ?, cnpj = ?, inscricao_estadual = ?, "
                   + "endereco = ?, email = ?, ip_host_servidor = ?, cidade = ?, cod_municipio = ?, telefone = ?, "
                   + "crt = ?, inscricao_municipal = ?, latitude = ?, longitude = ?, cert_arquivo = ?, cert_senha = ? WHERE id = ?";
        try (Connection con = conectar()) {
            boolean autoCommit = con.getAutoCommit();
            con.setAutoCommit(false);
            try {
                try (PreparedStatement ps = con.prepareStatement(sql)) {
                    preencher(ps, nova);
                    ps.setInt(23, nova.id);
                    ps.executeUpdate();
                }
                if (levarUsuarios) {
                    String sqlU = "UPDATE usuario SET cnpj_empresa = ?, codigo_filial = ? WHERE "
                                + CNPJ_USUARIO_SQL + " = ? AND COALESCE(codigo_filial, '') = ?";
                    try (PreparedStatement ps = con.prepareStatement(sqlU)) {
                        ps.setString(1, soDigitos(nova.cnpj));
                        ps.setString(2, nvl(nova.codigoFilial));
                        ps.setString(3, soDigitos(antiga.cnpj));
                        ps.setString(4, nvl(antiga.codigoFilial));
                        ps.executeUpdate();
                    }
                }
                con.commit();
            } catch (SQLException ex) {
                con.rollback();
                throw ex;
            } finally {
                con.setAutoCommit(autoCommit);
            }
        }
    }

    /**
     * Senha do certificado na tabela empresa: guardada em Base64 com o prefixo B64: so para nao ficar
     * legivel de relance (NAO e criptografia; o emitente.properties tambem guarda a senha).
     */
    static String guardarSenha(String s) {
        if (s == null || s.isEmpty()) return null;
        return "B64:" + Base64.getEncoder().encodeToString(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static String abrirSenha(String s) {
        if (s == null || !s.startsWith("B64:")) return s;
        try {
            return new String(Base64.getDecoder().decode(s.substring(4)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    public static void excluirDoBanco(int id) throws SQLException {
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement("DELETE FROM empresa WHERE id = ?")) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
    }

    // ==================================================================
    // ADMINISTRADOR (mesmas regras do cadastro de usuarios)
    // ==================================================================
    private static Admin buscarAdministradorAtivo(String nome) throws SQLException {
        String sql = "SELECT id, nome, cnpj_empresa, codigo_filial FROM usuario "
                   + "WHERE nome = ? AND perfil_acesso = ? AND ativo = 1 ORDER BY id LIMIT 1";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, nome == null ? "" : nome.trim());
            ps.setInt(2, PERFIL_ADMINISTRADOR);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Admin a = new Admin();
                a.id = rs.getInt("id");
                a.nome = rs.getString("nome");
                a.cnpjEmpresa = rs.getString("cnpj_empresa");
                a.codigoFilial = rs.getString("codigo_filial");
                return a;
            }
        }
    }

    /** Senha de administrador: aceita hash PBKDF2 e senha antiga em texto puro (convertida no uso). */
    public static boolean validarSenhaAdministrador(String nome, char[] senha) throws SQLException {
        String sql = "SELECT id, senha FROM usuario WHERE nome = ? AND perfil_acesso = ? AND ativo = 1";
        int id;
        String armazenado;
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, nome == null ? "" : nome.trim().toUpperCase());
            ps.setInt(2, PERFIL_ADMINISTRADOR);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return false;
                id = rs.getInt("id");
                armazenado = rs.getString("senha");
            }
        }
        if (senha == null || senha.length == 0 || armazenado == null) return false;
        if (armazenado.startsWith("pbkdf2$") && armazenado.split("\\$").length == 4) {
            return verificarPbkdf2(senha, armazenado);
        }
        if (armazenado.equals(new String(senha))) {
            try (Connection con = conectar();
                 PreparedStatement ps = con.prepareStatement("UPDATE usuario SET senha = ? WHERE id = ?")) {
                ps.setString(1, gerarPbkdf2(senha));
                ps.setInt(2, id);
                ps.executeUpdate();
            }
            return true;
        }
        return false;
    }

    private static boolean verificarPbkdf2(char[] senha, String armazenado) {
        try {
            String[] p = armazenado.split("\\$");
            byte[] salt = Base64.getDecoder().decode(p[2]);
            byte[] esperado = Base64.getDecoder().decode(p[3]);
            return MessageDigest.isEqual(esperado, pbkdf2(senha, salt, Integer.parseInt(p[1])));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String gerarPbkdf2(char[] senha) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        int it = 120_000;
        Base64.Encoder b = Base64.getEncoder();
        return "pbkdf2$" + it + "$" + b.encodeToString(salt) + "$" + b.encodeToString(pbkdf2(senha, salt, it));
    }

    private static byte[] pbkdf2(char[] senha, byte[] salt, int iteracoes) {
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(senha, salt, iteracoes, 256)).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao gerar hash da senha", e);
        }
    }

    // ==================================================================
    // UTILITARIOS (CNPJ, CEP, textos)
    // ==================================================================
    public static boolean cnpjValido(String cnpj) {
        String d = soDigitos(cnpj);
        if (d.length() != 14 || d.chars().distinct().count() == 1) return false;
        return d.charAt(12) == digitoCnpj(d, 12) && d.charAt(13) == digitoCnpj(d, 13);
    }

    private static char digitoCnpj(String d, int tam) {
        int soma = 0, peso = 2;
        for (int i = tam - 1; i >= 0; i--) {
            soma += (d.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        return (char) ('0' + (resto < 2 ? 0 : 11 - resto));
    }

    private static String formatarCnpj(String cnpj) {
        String d = soDigitos(cnpj);
        if (d.length() != 14) return cnpj == null ? "" : cnpj;
        return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/"
             + d.substring(8, 12) + "-" + d.substring(12);
    }

    private static String formatarCep(String cep) {
        String d = soDigitos(cep);
        if (d.length() != 8) return cep == null ? "" : cep.trim();
        return d.substring(0, 5) + "-" + d.substring(5);
    }

    private static String soDigitos(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String vazioParaNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }
}
