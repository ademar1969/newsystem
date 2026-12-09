package visao;

import java.awt.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.sql.*;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  IMPORTAR CLIENTES - do banco MSSQL (tabela Cadastro) para o MySQL (tabela cadastro)
 * ============================================================================
 *  Semelhante a "Consulta de Produtos MSSQL": informe o servidor, escolha o banco e a
 *  loja, clique em "Carregar clientes" (prévia na grade) e depois em "Gravar no MySQL".
 *
 *  Origem (MSSQL):
 *     Cadastro c  (controle, loja, nome, apelido, cnpjcpf)
 *     Endereco e  (controlecli -> endereco, nro, bairro, cidade, complemento, uf, cep)
 *     Telefones t (controlecli -> ddd, telefone)
 *     Email m     (controlecli -> email)
 *  Um endereço / telefone / e-mail por cliente (OUTER APPLY TOP 1): o JOIN simples
 *  repetia o cliente quando ele tinha mais de um telefone ou e-mail.
 *
 *  Destino (MySQL cadastro): nome, cpf_cnpj, telefone, email, endereco (+ nº),
 *  bairro, cidade, estado, cep, complemento, controle = 'Ativo', filial = loja.
 *  Cliente que já existe (mesmo CPF/CNPJ, ou mesmo nome quando não tem documento)
 *  não é duplicado: é atualizado (opção da tela) ou ignorado.
 *
 *  Servidor / usuário / senha ficam lembrados neste computador (os mesmos da
 *  Consulta de Produtos MSSQL). Nenhuma senha fica no código.
 *  O importador antigo do arquivo CADASTRO.RPT continua no botão "Arquivo .RPT".
 * ============================================================================
 */
public class ImportarClientes extends JFrame {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final String LOJA_PADRAO = "000952";

    // mesmo nó de preferências da Consulta de Produtos MSSQL (pacote visao): servidor já lembrado
    private static final java.util.prefs.Preferences PREF =
            java.util.prefs.Preferences.userNodeForPackage(ImportarClientes.class);

    private String host = "", porta = "1433", usuario = "", senha = "", banco = "";

    private final JComboBox<String> cbHost = new JComboBox<>();
    private final JTextField txtPorta = new JTextField(5);
    private final JTextField txtUsuario = new JTextField(10);
    private final JPasswordField txtSenha = new JPasswordField(10);
    private final JCheckBox chkLembrar = new JCheckBox("Lembrar senha", true);
    private final JComboBox<String> cbBanco = new JComboBox<>();
    private final JComboBox<String> cbLoja = new JComboBox<>();
    private final JTextField txtFiltro = new JTextField(16);
    private final JCheckBox chkAtualizar = new JCheckBox("Atualizar os que já existem no MySQL", true);
    private final JCheckBox chkSoComDoc = new JCheckBox("Só clientes com CPF/CNPJ", false);
    private final JLabel lblStatus = new JLabel(" ");
    private final JProgressBar barra = new JProgressBar();
    private final JButton btnCarregar = new JButton("Carregar clientes");
    private final JButton btnGravar = new JButton("Gravar no MySQL");

    private static final String[] COLUNAS = {"Cód. MSSQL", "Nome", "Apelido", "CPF/CNPJ", "Endereço", "Nº", "Bairro",
            "Cidade", "Complemento", "UF", "CEP", "Telefone", "E-mail", "Situação no MySQL"};
    private final DefaultTableModel modelo = new DefaultTableModel(COLUNAS, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c >= 1 && c <= 12; }
    };
    private final JTable tabela = new JTable(modelo);
    private boolean montandoCombos = false;

    /** Chamado pelo menu (Utilitários > Importar Clientes). */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ImportarClientes().setVisible(true));
    }

    public ImportarClientes() {
        super("Importar Clientes - MSSQL (Cadastro) para MySQL (cadastro)");
        Rectangle util = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1250, util.width), Math.min(680, util.height));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        montarTela();
        carregarServidorLembrado();
        if (!host.isEmpty()) {
            listarBancos();
            listarLojas();
        }
    }

    // =====================================================================
    // TELA
    // =====================================================================
    private void montarTela() {
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL);
        topo.setBorder(new EmptyBorder(8, 12, 8, 12));
        JLabel t = new JLabel("IMPORTAR CLIENTES DO MSSQL");
        t.setFont(new Font("SansSerif", Font.BOLD, 16));
        t.setForeground(Color.WHITE);
        JLabel d = new JLabel("Cadastro + Endereco + Telefones + Email  →  tabela cadastro do MySQL");
        d.setForeground(new Color(200, 210, 225));
        d.setHorizontalAlignment(SwingConstants.RIGHT);
        topo.add(t, BorderLayout.WEST);
        topo.add(d, BorderLayout.CENTER);

        // servidor
        JPanel servidor = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        servidor.setBorder(new TitledBorder(" Servidor MSSQL "));
        cbHost.setEditable(true);
        cbHost.setPrototypeDisplayValue("SERVIDOR\\INSTANCIA-XXXXX");
        servidor.add(new JLabel("Servidor:"));
        servidor.add(cbHost);
        servidor.add(new JLabel("Porta:"));
        servidor.add(txtPorta);
        servidor.add(new JLabel("Usuário:"));
        servidor.add(txtUsuario);
        servidor.add(new JLabel("Senha:"));
        servidor.add(txtSenha);
        servidor.add(chkLembrar);
        JButton btnConectar = new JButton("Conectar");
        servidor.add(btnConectar);
        btnConectar.addActionListener(e -> conectar());
        txtSenha.addActionListener(e -> conectar());

        // origem / filtros
        JPanel origem = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        origem.setBorder(new TitledBorder(" Origem dos clientes "));
        cbBanco.setPrototypeDisplayValue("BANCO_DE_DADOS_XXXXXXXX");
        cbLoja.setEditable(true);
        cbLoja.setPrototypeDisplayValue("0000000000");
        origem.add(new JLabel("Banco:"));
        origem.add(cbBanco);
        origem.add(new JLabel("Loja:"));
        origem.add(cbLoja);
        origem.add(new JLabel("Nome contém:"));
        origem.add(txtFiltro);
        origem.add(chkSoComDoc);
        btnCarregar.setFont(btnCarregar.getFont().deriveFont(Font.BOLD));
        origem.add(btnCarregar);
        JButton btnRpt = new JButton("Arquivo .RPT (antigo)...");
        btnCarregar.addActionListener(e -> carregarClientes());
        txtFiltro.addActionListener(e -> carregarClientes());
        btnRpt.addActionListener(e -> importarArquivoRpt(this, lojaEscolhida()));
        cbBanco.addActionListener(e -> {
            if (montandoCombos || cbBanco.getSelectedItem() == null) return;
            banco = String.valueOf(cbBanco.getSelectedItem());
            PREF.put("cli_banco", banco);
            listarLojas();
        });

        JPanel norte = new JPanel();
        norte.setLayout(new BoxLayout(norte, BoxLayout.Y_AXIS));
        norte.add(topo);
        norte.add(servidor);
        norte.add(origem);

        tabela.setRowHeight(22);
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] larg = {80, 260, 140, 120, 240, 60, 150, 130, 140, 40, 80, 120, 200, 190};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tabela.setDefaultRenderer(Object.class, new RenderSituacao());
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(new TitledBorder(" Prévia (pode corrigir os dados na grade antes de gravar) "));

        JPanel sul = new JPanel(new BorderLayout(8, 4));
        JPanel esq = new JPanel(new BorderLayout(4, 2));
        lblStatus.setFont(lblStatus.getFont().deriveFont(Font.BOLD));
        esq.add(lblStatus, BorderLayout.NORTH);
        barra.setStringPainted(true);
        barra.setVisible(false);
        esq.add(barra, BorderLayout.SOUTH);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        dir.add(btnRpt);
        dir.add(chkAtualizar);
        btnGravar.setBackground(VERDE);
        btnGravar.setForeground(Color.WHITE);
        btnGravar.setFont(btnGravar.getFont().deriveFont(Font.BOLD, 13f));
        btnGravar.setEnabled(false);
        btnGravar.addActionListener(e -> gravarNoMySQL());
        dir.add(btnGravar);
        JButton btnFechar = new JButton("Fechar");
        btnFechar.addActionListener(e -> dispose());
        dir.add(btnFechar);
        sul.add(esq, BorderLayout.CENTER);
        sul.add(dir, BorderLayout.EAST);

        raiz.add(norte, BorderLayout.NORTH);
        raiz.add(sp, BorderLayout.CENTER);
        raiz.add(sul, BorderLayout.SOUTH);
        setContentPane(raiz);
    }

    private String lojaEscolhida() {
        Object o = cbLoja.isEditable() ? cbLoja.getEditor().getItem() : cbLoja.getSelectedItem();
        String l = o == null ? "" : o.toString().trim();
        return l.isEmpty() ? LOJA_PADRAO : l;
    }

    // =====================================================================
    // CONEXÃO MSSQL
    // =====================================================================
    private void carregarServidorLembrado() {
        host = PREF.get("host", "");
        porta = PREF.get("porta", "1433");
        usuario = PREF.get("usuario", "");
        boolean lembrar = PREF.getBoolean("lembrar_senha", true);
        senha = lembrar ? PREF.get("senha", "") : "";
        banco = PREF.get("cli_banco", PREF.get("banco", ""));
        chkLembrar.setSelected(lembrar);
        cbHost.removeAllItems();
        for (String h : PREF.get("hosts", host).split(";")) if (!h.trim().isEmpty()) cbHost.addItem(h.trim());
        if (cbHost.getItemCount() == 0) cbHost.addItem(host);
        cbHost.setSelectedItem(host);
        txtPorta.setText(porta);
        txtUsuario.setText(usuario);
        txtSenha.setText(senha);
        cbLoja.removeAllItems();
        cbLoja.addItem(PREF.get("cli_loja", LOJA_PADRAO));
    }

    private String url(String bancoUsado) {
        return "jdbc:sqlserver://" + host + ":" + porta
                + (bancoUsado == null || bancoUsado.isEmpty() ? "" : ";databaseName=" + bancoUsado)
                + ";encrypt=false;trustServerCertificate=true;loginTimeout=15;";
    }

    private Connection conexaoMssql() throws Exception {
        Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        return DriverManager.getConnection(url(banco), usuario, senha);
    }

    private void conectar() {
        String h = String.valueOf(cbHost.getEditor().getItem()).trim();
        String p = txtPorta.getText().trim();
        if (!h.matches("[A-Za-z0-9._\\\\-]{1,120}")) { aviso("Servidor inválido: " + h); return; }
        if (!p.matches("\\d{1,5}")) { aviso("Porta inválida (padrão do SQL Server: 1433)."); return; }
        String hAnt = host, pAnt = porta, uAnt = usuario, sAnt = senha;
        host = h; porta = p; usuario = txtUsuario.getText().trim(); senha = new String(txtSenha.getPassword());
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            try (Connection c = DriverManager.getConnection(url(""), usuario, senha)) { /* ok */ }
        } catch (Exception e) {
            host = hAnt; porta = pAnt; usuario = uAnt; senha = sAnt;
            erro("Não foi possível conectar em " + h + ":" + p + "\n" + e.getMessage());
            return;
        }
        PREF.put("host", host);
        PREF.put("porta", porta);
        PREF.put("usuario", usuario);
        PREF.putBoolean("lembrar_senha", chkLembrar.isSelected());
        if (chkLembrar.isSelected()) PREF.put("senha", senha); else PREF.remove("senha");
        LinkedHashSet<String> hosts = new LinkedHashSet<>();
        hosts.add(host);
        for (String x : PREF.get("hosts", "").split(";")) if (!x.trim().isEmpty() && hosts.size() < 10) hosts.add(x.trim());
        PREF.put("hosts", String.join(";", hosts));
        listarBancos();
        listarLojas();
        status("Conectado em " + host + ". Escolha o banco e a loja e clique em Carregar clientes.", VERDE);
    }

    /** Bancos do servidor que têm a tabela Cadastro (os outros não servem para importar clientes). */
    private void listarBancos() {
        montandoCombos = true;
        cbBanco.removeAllItems();
        List<String> todos = new ArrayList<>();
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            try (Connection c = DriverManager.getConnection(url(""), usuario, senha);
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT name FROM sys.databases WHERE database_id > 4 AND state = 0 ORDER BY name")) {
                while (rs.next()) todos.add(rs.getString(1));
            }
            for (String b : todos) {
                try (Connection c = DriverManager.getConnection(url(b), usuario, senha);
                     Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'Cadastro'")) {
                    if (rs.next() && rs.getInt(1) > 0) cbBanco.addItem(b);
                } catch (Exception ignored) { /* sem permissão neste banco */ }
            }
        } catch (Exception e) {
            status("Servidor MSSQL não acessível: " + e.getMessage(), Color.RED);
        } finally {
            if (cbBanco.getItemCount() == 0) for (String b : todos) cbBanco.addItem(b);
            if (!banco.isEmpty()) cbBanco.setSelectedItem(banco);
            if (cbBanco.getSelectedItem() != null) banco = String.valueOf(cbBanco.getSelectedItem());
            montandoCombos = false;
        }
    }

    /** Lojas que existem na tabela Cadastro do banco escolhido. */
    private void listarLojas() {
        String atual = lojaEscolhida();
        cbLoja.removeAllItems();
        try (Connection c = conexaoMssql();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT loja, COUNT(*) FROM Cadastro WHERE nome IS NOT NULL AND nome <> '' "
                     + "GROUP BY loja ORDER BY loja")) {
            while (rs.next()) {
                String l = rs.getString(1);
                if (l != null && !l.trim().isEmpty()) cbLoja.addItem(l.trim());
            }
        } catch (Exception ignored) { /* digita a loja à mão */ }
        if (((DefaultComboBoxModel<String>) cbLoja.getModel()).getIndexOf(atual) < 0) cbLoja.addItem(atual);
        cbLoja.setSelectedItem(atual);
    }

    // =====================================================================
    // CARREGAR (prévia)
    // =====================================================================
    private void carregarClientes() {
        if (host.isEmpty()) { aviso("Conecte no servidor MSSQL primeiro."); return; }
        final String loja = lojaEscolhida();
        final String filtro = txtFiltro.getText().trim();
        final boolean soComDoc = chkSoComDoc.isSelected();
        PREF.put("cli_loja", loja);
        btnCarregar.setEnabled(false);
        btnGravar.setEnabled(false);
        modelo.setRowCount(0);
        status("Lendo clientes da loja " + loja + " em " + banco + "...", AZUL);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        new SwingWorker<List<Object[]>, Void>() {
            @Override protected List<Object[]> doInBackground() throws Exception {
                String sql = "SELECT c.controle, c.nome, c.apelido, c.cnpjcpf, "
                        + " e.endereco, e.nro, e.bairro, e.cidade, e.complemento, e.uf, e.cep, "
                        + " t.ddd, t.telefone, m.email "
                        + "FROM Cadastro c "
                        + "OUTER APPLY (SELECT TOP 1 x.endereco, x.nro, x.bairro, x.cidade, x.complemento, x.uf, x.cep "
                        + "             FROM Endereco x WHERE x.controlecli = c.controle) e "
                        + "OUTER APPLY (SELECT TOP 1 y.ddd, y.telefone FROM Telefones y "
                        + "             WHERE y.controlecli = c.controle AND y.telefone IS NOT NULL AND y.telefone <> '') t "
                        + "OUTER APPLY (SELECT TOP 1 z.email FROM Email z "
                        + "             WHERE z.controlecli = c.controle AND z.email IS NOT NULL AND z.email <> '') m "
                        + "WHERE c.loja = ? AND c.nome IS NOT NULL AND LTRIM(RTRIM(c.nome)) <> '' "
                        + (filtro.isEmpty() ? "" : "AND c.nome LIKE ? ")
                        + "ORDER BY c.nome";
                List<Object[]> linhas = new ArrayList<>();
                try (Connection c = conexaoMssql(); PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, loja);
                    if (!filtro.isEmpty()) ps.setString(2, "%" + filtro + "%");
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String doc = digitos(rs.getString("cnpjcpf"));
                            if (soComDoc && doc.isEmpty()) continue;
                            String ddd = digitos(rs.getString("ddd"));
                            String fone = txt(rs.getString("telefone"));
                            String telefone = fone.isEmpty() ? "" : (ddd.isEmpty() ? fone : "(" + ddd + ") " + fone);
                            linhas.add(new Object[]{txt(rs.getString("controle")), maiusc(rs.getString("nome")),
                                    maiusc(rs.getString("apelido")), doc, maiusc(rs.getString("endereco")),
                                    txt(rs.getString("nro")), maiusc(rs.getString("bairro")), maiusc(rs.getString("cidade")),
                                    maiusc(rs.getString("complemento")), maiusc(rs.getString("uf")),
                                    digitos(rs.getString("cep")), telefone, txt(rs.getString("email")).toLowerCase(Locale.ROOT), ""});
                        }
                    }
                }
                marcarSituacao(linhas);
                return linhas;
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnCarregar.setEnabled(true);
                try {
                    List<Object[]> linhas = get();
                    int novos = 0, existentes = 0;
                    for (Object[] l : linhas) {
                        modelo.addRow(l);
                        if (String.valueOf(l[13]).startsWith("Novo")) novos++; else existentes++;
                    }
                    btnGravar.setEnabled(!linhas.isEmpty());
                    status(linhas.size() + " cliente(s) da loja " + loja + ":  " + novos + " novo(s)  |  "
                            + existentes + " já existem no MySQL. Confira e clique em Gravar no MySQL.", AZUL);
                } catch (Exception e) {
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    status("Erro ao ler os clientes.", Color.RED);
                    erro("Não foi possível ler os clientes do MSSQL:\n" + c.getMessage()
                            + "\n\nConfira se o banco tem as tabelas Cadastro, Endereco, Telefones e Email.");
                }
            }
        }.execute();
    }

    // =====================================================================
    // DUPLICIDADE: o CPF/CNPJ manda. Cliente com documento já cadastrado NUNCA é incluído de novo.
    // =====================================================================
    /** O que já existe no MySQL: documento (chave sem pontuação/zeros) -> id; nome -> id; nomes sem documento. */
    static final class Indice {
        final Map<String, Integer> porDoc = new HashMap<>();
        final Map<String, Integer> porNome = new HashMap<>();
        final Map<String, Integer> porNomeSemDoc = new HashMap<>();
        final Set<String> docsDestaImportacao = new HashSet<>();
        final Set<String> nomesDestaImportacao = new HashSet<>();

        static Indice carregar(Connection c) throws SQLException {
            Indice x = new Indice();
            String pk = util.ClienteDocumento.chavePrimaria(c);
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT " + pk + ", cpf_cnpj, nome FROM cadastro")) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    String k = util.ClienteDocumento.chave(rs.getString(2));
                    String nome = maiusc(rs.getString(3));
                    if (!k.isEmpty()) x.porDoc.putIfAbsent(k, id);
                    else x.porNomeSemDoc.putIfAbsent(nome, id);
                    x.porNome.putIfAbsent(nome, id);
                }
            }
            return x;
        }
    }

    static final String NOVO = "Novo", NOVO_SEM_DOC = "Novo (sem CPF/CNPJ)", NOVO_DOC_INVALIDO = "Novo (CPF/CNPJ inválido - confira)",
            EXISTE_DOC = "Já existe (mesmo CPF/CNPJ)", EXISTE_NOME = "Já existe (mesmo nome, sem CPF/CNPJ)",
            REPETIDO = "Repetido nesta lista (ignorado)";

    /**
     * Classifica um cliente da importação. Retorna {situação, id existente ou null}.
     * Regra: 1) CPF/CNPJ igual a um cadastrado -> já existe (não inclui);
     *        2) com CPF/CNPJ novo, mas mesmo nome de um cadastro SEM documento -> já existe (completa o CPF/CNPJ);
     *        3) sem CPF/CNPJ -> já existe se tiver o mesmo nome;
     *        4) mesmo CPF/CNPJ (ou nome, sem doc) duas vezes na lista -> repetido.
     */
    static Object[] classificar(Indice x, String doc, String nome) {
        String k = util.ClienteDocumento.chave(doc);
        if (!k.isEmpty()) {
            if (!x.docsDestaImportacao.add(k)) return new Object[]{REPETIDO, null};
            Integer id = x.porDoc.get(k);
            if (id != null) return new Object[]{EXISTE_DOC, id};
            id = x.porNomeSemDoc.get(nome);
            if (id != null) return new Object[]{EXISTE_NOME, id};
            return new Object[]{util.ClienteDocumento.valido(doc) ? NOVO : NOVO_DOC_INVALIDO, null};
        }
        if (!x.nomesDestaImportacao.add(nome)) return new Object[]{REPETIDO, null};
        Integer id = x.porNome.get(nome);
        return id != null ? new Object[]{EXISTE_NOME, id} : new Object[]{NOVO_SEM_DOC, null};
    }

    /** Coluna "Situação no MySQL" da prévia. */
    private void marcarSituacao(List<Object[]> linhas) {
        Indice x;
        try (Connection c = util.Conexao.getConexao()) {
            x = Indice.carregar(c);
        } catch (Exception e) {
            for (Object[] l : linhas) l[13] = "? (MySQL não acessível)";
            return;
        }
        for (Object[] l : linhas) l[13] = classificar(x, String.valueOf(l[3]), String.valueOf(l[1]))[0];
    }

    // =====================================================================
    // GRAVAR NO MYSQL
    // =====================================================================
    private void gravarNoMySQL() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        final int total = modelo.getRowCount();
        if (total == 0) return;
        final boolean atualizar = chkAtualizar.isSelected();
        final String filial = lojaEscolhida();
        if (JOptionPane.showConfirmDialog(this, "Gravar " + total + " cliente(s) na tabela cadastro do MySQL?\n\n"
                        + "• Novos: incluídos com situação Ativo e filial " + filial + "\n"
                        + "• Já cadastrados (mesmo CPF/CNPJ): NÃO são incluídos de novo - "
                        + (atualizar ? "só têm endereço, telefone e e-mail atualizados" : "ficam como estão") + "\n"
                        + "• Repetidos na lista: ignorados",
                "Importar clientes", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;

        final List<Object[]> linhas = new ArrayList<>();
        for (int r = 0; r < total; r++) {
            Object[] l = new Object[COLUNAS.length];
            for (int c = 0; c < COLUNAS.length; c++) l[c] = modelo.getValueAt(r, c);
            linhas.add(l);
        }
        btnGravar.setEnabled(false);
        btnCarregar.setEnabled(false);
        barra.setVisible(true);
        barra.setMaximum(total);
        barra.setValue(0);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        new SwingWorker<int[], Integer>() {
            @Override protected int[] doInBackground() throws Exception {
                return gravar(linhas, filial, atualizar, this::publicar);
            }

            void publicar(int n) { publish(n); }

            @Override protected void process(List<Integer> v) { barra.setValue(v.get(v.size() - 1)); }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                barra.setVisible(false);
                btnCarregar.setEnabled(true);
                try {
                    int[] r = get();
                    status("Importação concluída: " + r[0] + " incluído(s), " + r[1] + " atualizado(s), " + r[2] + " ignorado(s).", VERDE);
                    JOptionPane.showMessageDialog(ImportarClientes.this, "Importação concluída!\n\n"
                            + "Incluídos: " + r[0] + "\nAtualizados: " + r[1] + "\nIgnorados: " + r[2]
                            + (r[3] > 0 ? "\nCom erro: " + r[3] + " (veja o console)" : ""),
                            "Importar clientes", JOptionPane.INFORMATION_MESSAGE);
                    carregarClientes();
                } catch (Exception e) {
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    btnGravar.setEnabled(true);
                    status("A importação foi desfeita (nada gravado).", Color.RED);
                    erro("Erro ao gravar no MySQL (nada foi gravado):\n" + c.getMessage());
                }
            }
        }.execute();
    }

    interface Progresso { void avancou(int n); }

    /** @return {incluídos, atualizados, ignorados, com erro} */
    static int[] gravar(List<Object[]> linhas, String filial, boolean atualizar, Progresso prog) throws Exception {
        int inc = 0, atu = 0, ign = 0, err = 0;
        try (Connection c = util.Conexao.getConexao()) {
            Map<String, Integer> tam = tamanhos(c);
            String colNumero = tam.containsKey("numero") ? "numero" : tam.containsKey("nro") ? "nro" : null;
            String colApelido = tam.containsKey("apelido") ? "apelido"
                    : tam.containsKey("nome_fantasia") ? "nome_fantasia" : tam.containsKey("fantasia") ? "fantasia" : null;

            // o que já existe (lido de novo aqui, dentro da gravação): CPF/CNPJ manda
            String pk = util.ClienteDocumento.chavePrimaria(c);
            Indice indice = Indice.carregar(c);

            String cols = "nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle, filial"
                    + (colNumero != null ? ", " + colNumero : "") + (colApelido != null ? ", " + colApelido : "");
            int n = cols.split(",").length;
            StringBuilder marc = new StringBuilder();
            for (int i = 0; i < n; i++) marc.append(i == 0 ? "?" : ", ?");
            String sqlIns = "INSERT INTO cadastro (" + cols + ") VALUES (" + marc + ")";
            String sqlUpd = "UPDATE cadastro SET nome = ?, cpf_cnpj = COALESCE(NULLIF(cpf_cnpj, ''), ?), telefone = COALESCE(NULLIF(?, ''), telefone), "
                    + "email = COALESCE(NULLIF(?, ''), email), endereco = COALESCE(NULLIF(?, ''), endereco), "
                    + "bairro = COALESCE(NULLIF(?, ''), bairro), cidade = COALESCE(NULLIF(?, ''), cidade), "
                    + "estado = COALESCE(NULLIF(?, ''), estado), cep = COALESCE(NULLIF(?, ''), cep), "
                    + "complemento = COALESCE(NULLIF(?, ''), complemento)"
                    + (colNumero != null ? ", " + colNumero + " = COALESCE(NULLIF(?, ''), " + colNumero + ")" : "")
                    + " WHERE " + pk + " = ?";

            c.setAutoCommit(false);
            try (PreparedStatement ins = c.prepareStatement(sqlIns); PreparedStatement upd = c.prepareStatement(sqlUpd)) {
                int k = 0;
                for (Object[] l : linhas) {
                    k++;
                    String nome = maiusc(s(l[1])), apelido = maiusc(s(l[2])), doc = util.ClienteDocumento.normalizar(s(l[3]));
                    String end = maiusc(s(l[4])), nro = s(l[5]).trim();
                    String endCompleto = colNumero == null && !nro.isEmpty() && !end.isEmpty() ? end + ", " + nro : end;
                    String bairro = maiusc(s(l[6])), cidade = maiusc(s(l[7])), compl = maiusc(s(l[8]));
                    String uf = maiusc(s(l[9])), cep = digitos(s(l[10])), fone = s(l[11]).trim(), email = s(l[12]).trim();
                    if (uf.length() > 2) uf = uf.substring(0, 2);
                    if (nome.isEmpty()) { ign++; continue; }

                    Object[] cl = classificar(indice, doc, nome);
                    if (REPETIDO.equals(cl[0])) { ign++; continue; }
                    Integer id = (Integer) cl[1];
                    try {
                        if (id != null) {
                            // JÁ EXISTE: nunca inclui de novo; só atualiza (se marcado)
                            if (!atualizar) { ign++; continue; }
                            int i = 1;
                            upd.setString(i++, corta(nome, tam, "nome"));
                            upd.setString(i++, corta(doc, tam, "cpf_cnpj"));
                            upd.setString(i++, corta(fone, tam, "telefone"));
                            upd.setString(i++, corta(email, tam, "email"));
                            upd.setString(i++, corta(endCompleto, tam, "endereco"));
                            upd.setString(i++, corta(bairro, tam, "bairro"));
                            upd.setString(i++, corta(cidade, tam, "cidade"));
                            upd.setString(i++, corta(uf, tam, "estado"));
                            upd.setString(i++, corta(cep, tam, "cep"));
                            upd.setString(i++, corta(compl, tam, "complemento"));
                            if (colNumero != null) upd.setString(i++, corta(nro, tam, colNumero));
                            upd.setInt(i, id);
                            upd.executeUpdate();
                            atu++;
                        } else {
                            int i = 1;
                            ins.setString(i++, corta(nome, tam, "nome"));
                            ins.setString(i++, corta(doc, tam, "cpf_cnpj"));
                            ins.setString(i++, "");
                            ins.setString(i++, corta(fone, tam, "telefone"));
                            ins.setString(i++, corta(email, tam, "email"));
                            ins.setString(i++, corta(endCompleto, tam, "endereco"));
                            ins.setString(i++, corta(bairro, tam, "bairro"));
                            ins.setString(i++, corta(cidade, tam, "cidade"));
                            ins.setString(i++, corta(uf, tam, "estado"));
                            ins.setString(i++, corta(cep, tam, "cep"));
                            ins.setString(i++, corta(compl, tam, "complemento"));
                            ins.setString(i++, "Ativo");
                            ins.setString(i++, corta(filial, tam, "filial"));
                            if (colNumero != null) ins.setString(i++, corta(nro, tam, colNumero));
                            if (colApelido != null) ins.setString(i, corta(apelido, tam, colApelido));
                            ins.executeUpdate();
                            inc++;
                        }
                    } catch (SQLException e) {
                        err++;
                        System.err.println("[Importar clientes] " + nome + " (" + doc + "): " + e.getMessage());
                    }
                    if (prog != null && (k % 50 == 0 || k == linhas.size())) prog.avancou(k);
                }
                c.commit();
            } catch (Exception e) {
                try { c.rollback(); } catch (Exception ignored) { }
                throw e;
            } finally {
                try { c.setAutoCommit(true); } catch (Exception ignored) { }
            }
        }
        return new int[]{inc, atu, ign, err};
    }

    /** Tamanho das colunas texto da tabela cadastro (para cortar sem erro de "Data too long"). */
    private static Map<String, Integer> tamanhos(Connection c) {
        Map<String, Integer> m = new HashMap<>();
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "cadastro", null)) {
            while (rs.next()) m.put(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT), rs.getInt("COLUMN_SIZE"));
        } catch (Exception ignored) { }
        return m;
    }

    private static String corta(String v, Map<String, Integer> tam, String col) {
        if (v == null) return "";
        Integer max = tam.get(col);
        return max != null && max > 0 && v.length() > max ? v.substring(0, max) : v;
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private static String s(Object o) { return o == null ? "" : o.toString(); }

    private static String txt(String v) { return v == null ? "" : v.trim().replaceAll("\\s+", " "); }

    private static String maiusc(String v) { return txt(v).toUpperCase(new Locale("pt", "BR")); }

    private static String digitos(String v) { return v == null ? "" : v.replaceAll("[^0-9]", ""); }

    private void status(String m, Color cor) {
        lblStatus.setForeground(cor);
        lblStatus.setText(m);
    }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Importar clientes", JOptionPane.WARNING_MESSAGE); }

    private void erro(String m) { JOptionPane.showMessageDialog(this, m, "Importar clientes", JOptionPane.ERROR_MESSAGE); }

    private class RenderSituacao extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            if (!sel) {
                String sit = String.valueOf(modelo.getValueAt(t.convertRowIndexToModel(r), 13));
                setBackground(sit.startsWith("Novo") ? new Color(232, 246, 236)
                        : sit.startsWith("Repetido") ? new Color(250, 232, 232) : new Color(255, 248, 225));
                setForeground(Color.BLACK);
            }
            return this;
        }
    }

    // =====================================================================
    // IMPORTADOR ANTIGO: arquivo CADASTRO.RPT (mantido como alternativa)
    // =====================================================================
    static void importarArquivoRpt(Component pai, String filial) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Selecione o arquivo CADASTRO.RPT");
        fc.setFileFilter(new FileNameExtensionFilter("Arquivos RPT (*.rpt)", "rpt"));
        fc.setCurrentDirectory(new File("C:\\temp"));
        if (fc.showOpenDialog(pai) != JFileChooser.APPROVE_OPTION) return;
        File file = fc.getSelectedFile();

        String sql = "INSERT INTO cadastro (filial, cpf_cnpj, nome, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = util.Conexao.getConexao();
             PreparedStatement stmt = conn.prepareStatement(sql);
             BufferedReader reader = new BufferedReader(new FileReader(file))) {
            conn.setAutoCommit(false);
            String linha;
            int importados = 0, ignorados = 0;
            while ((linha = reader.readLine()) != null) {
                String l = linha.trim();
                if (l.isEmpty() || l.toLowerCase().contains("relatorio") || l.toLowerCase().contains("horário de conclusão")
                        || l.toLowerCase().contains("nome") || l.length() < 20) continue;
                try {
                    l = l.replaceAll("(?i)(\\d{4}-\\d{2}-\\d{2}.*|NULL|NUL)", "").trim();
                    String estado = "SP";
                    Matcher m = Pattern.compile("\\b([A-Z]{2})$").matcher(l);
                    if (m.find()) { estado = m.group(1); l = l.substring(0, m.start()).trim(); }
                    String cidade = "";
                    m = Pattern.compile("\\b(VALINHOS|CAMPINAS|VINHEDO|JUNDIAI|SUMARE|HORTOLANDIA)\\b", Pattern.CASE_INSENSITIVE).matcher(l);
                    if (m.find()) { cidade = m.group(1).toUpperCase(); l = l.replace(m.group(0), "").trim(); }
                    String cep = null;
                    m = Pattern.compile("\\b(\\d{8})\\b").matcher(l);
                    if (m.find()) { cep = m.group(1); l = l.replace(cep, "").trim(); }
                    String doc = null;
                    m = Pattern.compile("\\b(\\d{2,3}\\.?\\d{3}\\.?\\d{3}/?\\d{4}-?\\d{2}|\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}|\\d{11}|\\d{14})\\b").matcher(l);
                    if (m.find()) { doc = m.group(1).replaceAll("\\D", ""); l = l.replace(m.group(0), "").trim(); }
                    String nro = "";
                    m = Pattern.compile("\\b(\\d{1,5})\\b$").matcher(l);
                    if (m.find()) { nro = m.group(1); l = l.substring(0, m.start()).trim(); }
                    String bairro = "";
                    m = Pattern.compile("\\((.*?)\\)").matcher(l);
                    if (m.find()) { bairro = m.group(1).trim(); l = l.replace(m.group(0), "").trim(); }
                    else {
                        m = Pattern.compile("\\b(JD|JARDIM|PARQUE|PQ|VILA|VL|RESIDENCIAL|CENTRO)\\b.*", Pattern.CASE_INSENSITIVE).matcher(l);
                        if (m.find()) { bairro = m.group(0).trim(); l = l.substring(0, m.start()).trim(); }
                    }
                    m = Pattern.compile("^(\\d{5,6})\\b").matcher(l);
                    if (m.find()) l = l.substring(m.end()).trim();
                    String nome, end = "";
                    m = Pattern.compile("\\b(AVENIDA|AV|RUA|R|ALAMEDA|AL|PRACA|PC|ESTRADA|EST)\\b.*", Pattern.CASE_INSENSITIVE).matcher(l);
                    if (m.find()) { end = m.group(0).trim(); nome = l.substring(0, m.start()).trim(); }
                    else { String[] p = l.split("\\s{2,}"); nome = p[0].trim(); if (p.length > 1) end = p[1].trim(); }
                    if (!nro.isEmpty() && !end.isEmpty()) end = end + " " + nro;
                    if (nome.isEmpty()) { ignorados++; continue; }
                    stmt.setString(1, filial);
                    stmt.setString(2, doc);
                    stmt.setString(3, nome.length() > 100 ? nome.substring(0, 100) : nome);
                    stmt.setString(4, "");
                    stmt.setString(5, "");
                    stmt.setString(6, end.length() > 150 ? end.substring(0, 150) : end);
                    stmt.setString(7, bairro.length() > 50 ? bairro.substring(0, 50) : bairro);
                    stmt.setString(8, cidade);
                    stmt.setString(9, estado);
                    stmt.setString(10, cep);
                    stmt.setString(11, "");
                    stmt.setString(12, "Ativo");
                    stmt.addBatch();
                    if (++importados % 500 == 0) stmt.executeBatch();
                } catch (Exception e) {
                    ignorados++;
                }
            }
            stmt.executeBatch();
            conn.commit();
            JOptionPane.showMessageDialog(pai, "Importação do arquivo concluída!\nImportados: " + importados
                    + "\nIgnorados: " + ignorados, "Importar clientes", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Erro na importação: " + e.getMessage(), "Importar clientes", JOptionPane.ERROR_MESSAGE);
        }
    }
}
