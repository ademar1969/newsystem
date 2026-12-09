package visao;

import java.awt.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  MANUTENCAO DE USUARIOS
 * ============================================================================
 *  Incluir, alterar, excluir, ativar/desativar usuarios da tabela "usuario",
 *  com perfil ADMINISTRADOR (1) ou OPERADOR (2).
 *
 *  Usa a conexao do sistema (util.Conexao), a mesma do configuracao.xml.
 *
 *  Chamada pelo menu principal:
 *        ManutencaoUsuario.abrirComAdministrador(this, nomeDoAdministrador);
 *
 *  Senhas sao gravadas como hash PBKDF2 (nunca em texto puro).
 *  Senhas antigas em texto puro continuam aceitas e sao convertidas no primeiro uso.
 * ============================================================================
 */
public class ManutencaoUsuario extends JDialog {

    private static final int TAMANHO_MINIMO_SENHA = 6;

    // ------------------------------------------------------------------
    // PERFIS
    // ------------------------------------------------------------------
    public static final int PERFIL_ADMINISTRADOR = 1;
    public static final int PERFIL_OPERADOR = 2;

    private static final String[] NOMES_PERFIL = {"Administrador", "Operador"};

    private static int perfilDoIndice(int indice) {
        return indice == 0 ? PERFIL_ADMINISTRADOR : PERFIL_OPERADOR;
    }

    private static int indiceDoPerfil(int perfil) {
        return perfil == PERFIL_ADMINISTRADOR ? 0 : 1;
    }

    public static String nomePerfil(int perfil) {
        return perfil == PERFIL_ADMINISTRADOR ? "Administrador"
             : perfil == PERFIL_OPERADOR ? "Operador"
             : "Perfil " + perfil;
    }

    // ------------------------------------------------------------------
    // MODELO
    // ------------------------------------------------------------------
    public static class Usuario {
        public int id;
        public String nome;
        public String senhaHash;
        public String cnpjEmpresa;
        public String codigoFilial;
        public int perfilAcesso = PERFIL_OPERADOR;
        public boolean ativo = true;
        public Timestamp dataCadastro;

        public boolean isAdministrador() { return perfilAcesso == PERFIL_ADMINISTRADOR; }
    }

    // ------------------------------------------------------------------
    // ESTADO DA TELA
    // ------------------------------------------------------------------
    private final Usuario logado;
    private final List<Usuario> usuarios = new ArrayList<>();
    private Usuario emEdicao; // null = incluindo

    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"ID", "Nome", "Perfil", "Filial", "Situacao", "Cadastro"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private final JTextField txtPesquisa = new JTextField(20);

    private final JLabel lblModo = new JLabel();
    private final JTextField txtNome = new JTextField(25);
    private final JPasswordField txtSenha = new JPasswordField(15);
    private final JPasswordField txtConfirma = new JPasswordField(15);
    private final JLabel lblDicaSenha = new JLabel(" ");
    private final JTextField txtCnpj = new JTextField(18);
    private final JTextField txtFilial = new JTextField(6);
    private final JComboBox<String> cbPerfil = new JComboBox<>(NOMES_PERFIL);
    private final JCheckBox chkAtivo = new JCheckBox("Ativo", true);

    private final JButton btnNovo = new JButton("Novo");
    private final JButton btnSalvar = new JButton("Salvar");
    private final JButton btnExcluir = new JButton("Excluir");
    private final JButton btnFechar = new JButton("Fechar");

    // ==================================================================
    // PONTOS DE ENTRADA
    // ==================================================================

    /** Abre a manutencao a partir do sistema, com o usuario ja logado. */
    public static void abrir(Window dono, int idUsuarioLogado) {
        try {
            Usuario u = buscarPorId(idUsuarioLogado);
            if (u == null || !u.ativo) {
                JOptionPane.showMessageDialog(dono, "Usuario logado nao encontrado ou inativo.");
                return;
            }
            if (!u.isAdministrador()) {
                JOptionPane.showMessageDialog(dono, "Somente administradores podem manter usuarios.",
                        "Acesso negado", JOptionPane.WARNING_MESSAGE);
                return;
            }
            new ManutencaoUsuario(dono, u).setVisible(true);
        } catch (SQLException e) {
            mostrarErro(dono, "Nao foi possivel abrir a manutencao de usuarios.", e);
        }
    }

    /**
     * Abre a manutencao em nome de um administrador (perfil 1).
     * Usado pelo menu principal: o proprio usuario logado, se for administrador,
     * ou o administrador que autorizou o acesso de um operador.
     */
    public static void abrirComAdministrador(Window dono, String nomeAdministrador) {
        try {
            ManutencaoUsuario tela = criarComAdministrador(dono, nomeAdministrador);
            if (tela != null) tela.setVisible(true);
        } catch (SQLException e) {
            mostrarErro(dono, "Nao foi possivel abrir o Cadastro de Usuarios.", e);
        }
    }

    /**
     * Cria a tela SEM exibir (usado pelo menu principal para abrir dentro de uma aba).
     * Devolve null se o administrador nao for valido.
     */
    public static ManutencaoUsuario criarComAdministrador(Window dono, String nomeAdministrador) throws SQLException {
        Usuario admin = buscarAdministradorAtivo(nomeAdministrador);
        if (admin == null) {
            JOptionPane.showMessageDialog(dono,
                    "Administrador '" + nomeAdministrador + "' nao encontrado, inativo ou sem perfil 1.",
                    "Acesso negado", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return new ManutencaoUsuario(dono, admin);
    }

    /** Execucao independente: pede login de administrador e abre a tela. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) { }

            Usuario u = telaLogin();
            if (u == null) {
                System.exit(0);
                return;
            }
            if (!u.isAdministrador()) {
                JOptionPane.showMessageDialog(null, "Somente administradores podem manter usuarios.",
                        "Acesso negado", JOptionPane.WARNING_MESSAGE);
                System.exit(0);
                return;
            }
            ManutencaoUsuario tela = new ManutencaoUsuario(null, u);
            tela.setVisible(true);
            System.exit(0);
        });
    }

    /**
     * Login da execucao isolada: lista os administradores da tabela usuario,
     * o operador seleciona um e digita a senha. Devolve o usuario ou null se cancelar.
     */
    public static Usuario telaLogin() {
        String admin = AutorizacaoAdmin.solicitar(null, "Manutencao de Usuarios", null);
        if (admin == null) return null;
        try {
            return buscarAdministradorAtivo(admin);
        } catch (SQLException e) {
            mostrarErro(null, "Erro ao conectar no banco.", e);
            return null;
        }
    }

    // ==================================================================
    // TELA
    // ==================================================================
    private ManutencaoUsuario(Window dono, Usuario logado) {
        super(dono, "Manutencao de Usuarios - logado: " + logado.nome, ModalityType.APPLICATION_MODAL);
        this.logado = logado;
        montarTela();
        configurarEventos();
        carregarLista();
        novo();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(740, 600));
        pack();
        setLocationRelativeTo(dono);
    }

    private void montarTela() {
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        // Pesquisa
        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT));
        topo.add(new JLabel("Pesquisar nome:"));
        topo.add(txtPesquisa);
        raiz.add(topo, BorderLayout.NORTH);

        // Lista
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setRowHeight(22);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(40);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(200);
        JScrollPane scroll = new JScrollPane(tabela);
        scroll.setPreferredSize(new Dimension(700, 220));
        scroll.setBorder(BorderFactory.createTitledBorder("Usuarios"));
        raiz.add(scroll, BorderLayout.CENTER);

        // Formulario
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Dados do usuario"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;

        lblModo.setFont(lblModo.getFont().deriveFont(Font.BOLD));
        lblDicaSenha.setFont(lblDicaSenha.getFont().deriveFont(Font.ITALIC, 11f));

        linha(form, c, 0, lblModo, null);
        linha(form, c, 1, new JLabel("Nome (login):"), txtNome);
        linha(form, c, 2, new JLabel("Senha:"), txtSenha);
        linha(form, c, 3, new JLabel("Confirmar senha:"), txtConfirma);
        linha(form, c, 4, new JLabel(""), lblDicaSenha);
        linha(form, c, 5, new JLabel("CNPJ da empresa:"), txtCnpj);
        linha(form, c, 6, new JLabel("Codigo da filial:"), txtFilial);
        linha(form, c, 7, new JLabel("Perfil de acesso:"), cbPerfil);
        linha(form, c, 8, new JLabel(""), chkAtivo);

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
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

    private static void linha(JPanel p, GridBagConstraints c, int y, JComponent rotulo, JComponent campo) {
        c.gridy = y;
        c.gridx = 0;
        c.weightx = 0;
        c.gridwidth = campo == null ? 2 : 1;
        p.add(rotulo, c);
        if (campo != null) {
            c.gridx = 1;
            c.weightx = 1;
            p.add(campo, c);
        }
        c.gridwidth = 1;
    }

    private void configurarEventos() {
        btnNovo.addActionListener(e -> novo());
        btnSalvar.addActionListener(e -> salvar());
        btnExcluir.addActionListener(e -> excluir());
        btnFechar.addActionListener(e -> dispose());
        txtPesquisa.addActionListener(e -> carregarLista());
        txtPesquisa.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { carregarLista(); }
        });
        tabela.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && tabela.getSelectedRow() >= 0) {
                editar(usuarios.get(tabela.convertRowIndexToModel(tabela.getSelectedRow())));
            }
        });
    }

    // ==================================================================
    // ACOES DA TELA
    // ==================================================================
    private void carregarLista() {
        try {
            usuarios.clear();
            usuarios.addAll(listar(logado.cnpjEmpresa, txtPesquisa.getText()));
        } catch (SQLException e) {
            mostrarErro(this, "Nao foi possivel carregar os usuarios.", e);
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        modelo.setRowCount(0);
        for (Usuario u : usuarios) {
            modelo.addRow(new Object[]{u.id, u.nome, nomePerfil(u.perfilAcesso), u.codigoFilial,
                    u.ativo ? "Ativo" : "Inativo", u.dataCadastro == null ? "" : f.format(u.dataCadastro)});
        }
    }

    private void novo() {
        emEdicao = null;
        tabela.clearSelection();
        lblModo.setText("INCLUIR novo usuario");
        txtNome.setText("");
        limparSenhas();
        lblDicaSenha.setText("Obrigatoria. Minimo de " + TAMANHO_MINIMO_SENHA + " caracteres.");
        txtCnpj.setText(formatarCnpj(logado.cnpjEmpresa));
        txtFilial.setText(logado.codigoFilial);
        cbPerfil.setSelectedIndex(indiceDoPerfil(PERFIL_OPERADOR));
        chkAtivo.setSelected(true);
        btnExcluir.setEnabled(false);
        txtNome.requestFocusInWindow();
    }

    private void editar(Usuario u) {
        emEdicao = u;
        lblModo.setText("ALTERAR usuario: " + u.nome + " (ID " + u.id + ")");
        txtNome.setText(u.nome);
        limparSenhas();
        lblDicaSenha.setText("Deixe em branco para manter a senha atual.");
        txtCnpj.setText(formatarCnpj(u.cnpjEmpresa));
        txtFilial.setText(u.codigoFilial);
        cbPerfil.setSelectedIndex(indiceDoPerfil(u.perfilAcesso));
        chkAtivo.setSelected(u.ativo);
        btnExcluir.setEnabled(u.id != logado.id);
    }

    private void salvar() {
        String nome = txtNome.getText().trim().toUpperCase();
        String cnpj = txtCnpj.getText().replaceAll("\\D", "");
        String filial = txtFilial.getText().trim();
        int perfil = perfilDoIndice(cbPerfil.getSelectedIndex());
        boolean ativo = chkAtivo.isSelected();
        char[] senha = txtSenha.getPassword();
        char[] confirma = txtConfirma.getPassword();

        try {
            // --- validacoes ---
            if (nome.isEmpty()) { aviso("Informe o nome.", txtNome); return; }
            if (nome.length() > 80) { aviso("Nome com no maximo 80 caracteres.", txtNome); return; }
            if (!cnpjValido(cnpj)) { aviso("CNPJ invalido.", txtCnpj); return; }
            if (filial.isEmpty() || filial.length() > 10) {
                aviso("Informe o codigo da filial (ate 10 caracteres).", txtFilial); return;
            }

            boolean trocandoSenha = senha.length > 0 || confirma.length > 0;
            if (emEdicao == null && !trocandoSenha) { aviso("Informe a senha.", txtSenha); return; }
            if (trocandoSenha) {
                if (senha.length < TAMANHO_MINIMO_SENHA) {
                    aviso("A senha deve ter pelo menos " + TAMANHO_MINIMO_SENHA + " caracteres.", txtSenha); return;
                }
                if (!Arrays.equals(senha, confirma)) {
                    aviso("A confirmacao nao confere com a senha.", txtConfirma); return;
                }
            }

            if (existeNome(nome, cnpj, emEdicao == null ? 0 : emEdicao.id)) {
                aviso("Ja existe um usuario com esse nome nesta empresa.", txtNome); return;
            }

            if (emEdicao != null) {
                if (emEdicao.id == logado.id && (!ativo || perfil != PERFIL_ADMINISTRADOR)) {
                    aviso("Voce nao pode desativar nem tirar o perfil de administrador do proprio usuario.", cbPerfil);
                    return;
                }
                boolean deixaDeSerAdminAtivo = emEdicao.isAdministrador() && emEdicao.ativo
                        && (perfil != PERFIL_ADMINISTRADOR || !ativo);
                if (deixaDeSerAdminAtivo && contarAdminsAtivos(emEdicao.cnpjEmpresa) <= 1) {
                    aviso("Este e o unico administrador ativo da empresa.", cbPerfil); return;
                }
            }

            // --- gravacao ---
            Usuario u = emEdicao == null ? new Usuario() : emEdicao;
            u.nome = nome;
            u.cnpjEmpresa = cnpj;
            u.codigoFilial = filial;
            u.perfilAcesso = perfil;
            u.ativo = ativo;

            if (emEdicao == null) {
                incluir(u, senha);
                info("Usuario " + nome + " incluido como " + nomePerfil(perfil) + ".");
            } else {
                alterar(u, trocandoSenha ? senha : null);
                info("Usuario " + nome + " alterado.");
            }
            carregarLista();
            selecionar(u.id);

        } catch (SQLException e) {
            mostrarErro(this, "Nao foi possivel salvar o usuario.", e);
        } finally {
            Arrays.fill(senha, '\0');
            Arrays.fill(confirma, '\0');
            limparSenhas();
        }
    }

    private void excluir() {
        if (emEdicao == null) return;
        Usuario u = emEdicao;

        if (u.id == logado.id) { aviso("Voce nao pode excluir o proprio usuario.", null); return; }
        try {
            if (u.isAdministrador() && u.ativo && contarAdminsAtivos(u.cnpjEmpresa) <= 1) {
                aviso("Este e o unico administrador ativo e nao pode ser excluido.", null); return;
            }
            int r = JOptionPane.showConfirmDialog(this,
                    "Excluir definitivamente o usuario " + u.nome + "?\nEsta operacao nao pode ser desfeita.",
                    "Confirmar exclusao", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;

            excluirDoBanco(u.id);
            info("Usuario " + u.nome + " excluido.");
            carregarLista();
            novo();

        } catch (SQLIntegrityConstraintViolationException e) {
            // Usuario ja tem vendas/notas ligadas a ele: nao da para apagar
            int r = JOptionPane.showConfirmDialog(this,
                    "O usuario " + u.nome + " possui registros ligados a ele (vendas, notas etc.)\n"
                  + "e nao pode ser excluido.\n\nDeseja DESATIVAR em vez de excluir?",
                    "Nao foi possivel excluir", JOptionPane.YES_NO_OPTION);
            if (r == JOptionPane.YES_OPTION) {
                try {
                    u.ativo = false;
                    alterar(u, null);
                    carregarLista();
                    selecionar(u.id);
                } catch (SQLException ex) {
                    mostrarErro(this, "Nao foi possivel desativar.", ex);
                }
            }
        } catch (SQLException e) {
            mostrarErro(this, "Nao foi possivel excluir o usuario.", e);
        }
    }

    private void selecionar(int id) {
        for (int i = 0; i < usuarios.size(); i++) {
            if (usuarios.get(i).id == id) {
                int v = tabela.convertRowIndexToView(i);
                tabela.setRowSelectionInterval(v, v);
                tabela.scrollRectToVisible(tabela.getCellRect(v, 0, true));
                return;
            }
        }
        novo();
    }

    private void limparSenhas() {
        txtSenha.setText("");
        txtConfirma.setText("");
    }

    private void aviso(String msg, JComponent foco) {
        JOptionPane.showMessageDialog(this, msg, "Atencao", JOptionPane.WARNING_MESSAGE);
        if (foco != null) foco.requestFocusInWindow();
    }

    private void info(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Usuarios", JOptionPane.INFORMATION_MESSAGE);
    }

    private static void mostrarErro(Component pai, String msg, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(pai, msg + "\n\nDetalhe: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
    }

    // ==================================================================
    // BANCO DE DADOS
    // ==================================================================
    /** Usa a conexao padrao do sistema (util.Conexao / configuracao.xml). */
    private static Connection conectar() throws SQLException {
        try {
            Connection con = util.Conexao.getConexao();
            if (con == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
            return con;
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw new SQLException("Falha ao obter conexao: " + e.getMessage(), e);
        }
    }

    private static final String COLUNAS =
            "id, nome, senha, cnpj_empresa, codigo_filial, perfil_acesso, ativo, data_cadastro";

    private static Usuario ler(ResultSet rs) throws SQLException {
        Usuario u = new Usuario();
        u.id = rs.getInt("id");
        u.nome = rs.getString("nome");
        u.senhaHash = rs.getString("senha");
        u.cnpjEmpresa = rs.getString("cnpj_empresa");
        u.codigoFilial = rs.getString("codigo_filial");
        u.perfilAcesso = rs.getInt("perfil_acesso");
        u.ativo = rs.getBoolean("ativo");
        u.dataCadastro = rs.getTimestamp("data_cadastro");
        return u;
    }

    public static List<Usuario> listar(String cnpjEmpresa, String filtroNome) throws SQLException {
        String sql = "SELECT " + COLUNAS + " FROM usuario WHERE cnpj_empresa = ? AND nome LIKE ? ORDER BY nome";
        List<Usuario> lista = new ArrayList<>();
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, cnpjEmpresa);
            ps.setString(2, "%" + (filtroNome == null ? "" : filtroNome.trim()) + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lista.add(ler(rs));
            }
        }
        return lista;
    }

    public static Usuario buscarPorId(int id) throws SQLException {
        try (Connection con = conectar();
             PreparedStatement ps = con.prepareStatement("SELECT " + COLUNAS + " FROM usuario WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    private static boolean existeNome(String nome, String cnpj, int ignorarId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM usuario WHERE nome = ? AND cnpj_empresa = ? AND id <> ?";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, nome);
            ps.setString(2, cnpj);
            ps.setInt(3, ignorarId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static int contarAdminsAtivos(String cnpj) throws SQLException {
        String sql = "SELECT COUNT(*) FROM usuario WHERE cnpj_empresa = ? AND perfil_acesso = ? AND ativo = 1";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, cnpj);
            ps.setInt(2, PERFIL_ADMINISTRADOR);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static void incluir(Usuario u, char[] senha) throws SQLException {
        String sql = "INSERT INTO usuario (nome, senha, cnpj_empresa, codigo_filial, perfil_acesso, ativo) "
                   + "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection con = conectar();
             PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, u.nome);
            ps.setString(2, gerarHash(senha));
            ps.setString(3, u.cnpjEmpresa);
            ps.setString(4, u.codigoFilial);
            ps.setInt(5, u.perfilAcesso);
            ps.setBoolean(6, u.ativo);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) u.id = rs.getInt(1);
            }
        }
    }

    /** Altera os dados. Se novaSenha for null, a senha atual e mantida. */
    public static void alterar(Usuario u, char[] novaSenha) throws SQLException {
        boolean comSenha = novaSenha != null && novaSenha.length > 0;
        String sql = "UPDATE usuario SET nome = ?, cnpj_empresa = ?, codigo_filial = ?, perfil_acesso = ?, ativo = ?"
                   + (comSenha ? ", senha = ?" : "") + " WHERE id = ?";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, u.nome);
            ps.setString(i++, u.cnpjEmpresa);
            ps.setString(i++, u.codigoFilial);
            ps.setInt(i++, u.perfilAcesso);
            ps.setBoolean(i++, u.ativo);
            if (comSenha) ps.setString(i++, gerarHash(novaSenha));
            ps.setInt(i, u.id);
            ps.executeUpdate();
        }
    }

    public static void excluirDoBanco(int id) throws SQLException {
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement("DELETE FROM usuario WHERE id = ?")) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
    }

    /** Administrador (perfil 1) ativo com esse nome, ou null. */
    public static Usuario buscarAdministradorAtivo(String nome) throws SQLException {
        String sql = "SELECT " + COLUNAS + " FROM usuario WHERE nome = ? AND perfil_acesso = ? AND ativo = 1 "
                   + "ORDER BY id LIMIT 1";
        try (Connection con = conectar(); PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, nome == null ? "" : nome.trim());
            ps.setInt(2, PERFIL_ADMINISTRADOR);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ler(rs) : null;
            }
        }
    }

    /**
     * Confere a senha de um administrador (perfil 1, ativo).
     * Aceita senha com hash e tambem senha antiga em texto puro (que e convertida para hash).
     */
    public static boolean validarSenhaAdministrador(String nome, char[] senha) throws SQLException {
        Usuario admin = buscarAdministradorAtivo(nome);
        if (admin == null || senha == null || senha.length == 0) return false;
        if (isHash(admin.senhaHash)) {
            return verificarSenha(senha, admin.senhaHash);
        }
        if (admin.senhaHash != null && admin.senhaHash.equals(new String(senha))) {
            gravarHash(admin.id, senha);
            return true;
        }
        return false;
    }

    private static void gravarHash(int id, char[] senha) throws SQLException {
        try (Connection con = conectar();
             PreparedStatement ps = con.prepareStatement("UPDATE usuario SET senha = ? WHERE id = ?")) {
            ps.setString(1, gerarHash(senha));
            ps.setInt(2, id);
            ps.executeUpdate();
        }
    }

    /**
     * Login: devolve o usuario se nome/senha conferem e ele esta ativo; senao null.
     * Senhas antigas em texto puro sao aceitas uma vez e convertidas para hash.
     */
    public static Usuario autenticar(String nome, char[] senha) throws SQLException {
        Usuario u;
        try (Connection con = conectar();
             PreparedStatement ps = con.prepareStatement(
                     "SELECT " + COLUNAS + " FROM usuario WHERE nome = ? AND ativo = 1")) {
            ps.setString(1, nome == null ? "" : nome.trim().toUpperCase());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                u = ler(rs);
            }
        }
        if (isHash(u.senhaHash)) {
            return verificarSenha(senha, u.senhaHash) ? u : null;
        }
        if (u.senhaHash != null && u.senhaHash.equals(new String(senha))) {
            gravarHash(u.id, senha);
            return u;
        }
        return null;
    }

    // ==================================================================
    // SENHA (PBKDF2) - formato: pbkdf2$iteracoes$salt$hash
    // ==================================================================
    private static final int ITERACOES = 120_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static String gerarHash(char[] senha) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        Base64.Encoder b = Base64.getEncoder();
        return "pbkdf2$" + ITERACOES + "$" + b.encodeToString(salt) + "$" + b.encodeToString(pbkdf2(senha, salt, ITERACOES));
    }

    public static boolean verificarSenha(char[] senha, String armazenado) {
        if (!isHash(armazenado)) return false;
        try {
            String[] p = armazenado.split("\\$");
            byte[] salt = Base64.getDecoder().decode(p[2]);
            byte[] esperado = Base64.getDecoder().decode(p[3]);
            return MessageDigest.isEqual(esperado, pbkdf2(senha, salt, Integer.parseInt(p[1])));
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isHash(String s) {
        return s != null && s.startsWith("pbkdf2$") && s.split("\\$").length == 4;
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
    // CNPJ
    // ==================================================================
    public static boolean cnpjValido(String cnpj) {
        String d = cnpj == null ? "" : cnpj.replaceAll("\\D", "");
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
        String d = cnpj == null ? "" : cnpj.replaceAll("\\D", "");
        if (d.length() != 14) return d;
        return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/"
             + d.substring(8, 12) + "-" + d.substring(12);
    }
}
