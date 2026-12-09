package visao;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.sql.*;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public class ConsultaProdutosMSSQL extends JFrame {

    // Configurações do Microsoft SQL Server (Origem dos Dados)
    // Valores padrao do servidor; o usuario pode trocar na tela (ficam lembrados neste computador)
    // Sem servidor/usuario/senha fixos no codigo: cada cliente informa na tela
    // e os dados ficam lembrados neste computador.
    private static final String HOST_PADRAO = "";
    private static final String PORTA_PADRAO = "1433";
    /** Banco padrao; o usuario pode escolher outro na tela. */
    private static final String BANCO_PADRAO = "";
    private static final String USUARIO_PADRAO = "";
    private static final String SENHA_PADRAO = "";

    private String hostMssql = HOST_PADRAO;
    private String portaMssql = PORTA_PADRAO;
    private String usuarioMssql = USUARIO_PADRAO;
    private String senhaMssql = SENHA_PADRAO;

    private final JComboBox<String> cbHost = new JComboBox<>();
    private final JTextField txtPorta = new JTextField(5);
    private final JTextField txtUsuario = new JTextField(10);
    private final JPasswordField txtSenha = new JPasswordField(10);
    private final JCheckBox chkLembrarSenha = new JCheckBox("Lembrar senha", true);

    private String bancoMssql = BANCO_PADRAO;

    private String urlMssql() {
        return "jdbc:sqlserver://" + hostMssql + ":" + portaMssql +
                ";databaseName=" + bancoMssql + ";encrypt=false;trustServerCertificate=true;";
    }

    private JTable table;
    private DefaultTableModel tableModel;
    private final Set<Integer> linhasModificadas = new HashSet<>();

    /** Tabela de preços do MSSQL escolhida na tela (ex.: TabPrecoLoja22092026). */
    private String tabelaAtual = "";
    private final JComboBox<String> cbTabela = new JComboBox<>();
    /** Colunas logicas da grade (mesma ordem das colunas da tabela na tela). */
    /** Acréscimo (%) sobre o preço para o campo preco_margem: preco_margem = preco + 5%. */
    private static final BigDecimal ACRESCIMO_PRECO_MARGEM = new BigDecimal("5.00");

    /** preco_margem = preço acrescido de ACRESCIMO_PRECO_MARGEM %, arredondado em 2 casas. */
    static BigDecimal calcularPrecoMargem(BigDecimal preco) {
        if (preco == null) return BigDecimal.ZERO;
        BigDecimal fator = BigDecimal.ONE.add(ACRESCIMO_PRECO_MARGEM.divide(new BigDecimal("100")));
        return preco.multiply(fator).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static final String[] COLUNAS_GRADE = {
            "controle", "produto", "descricao", "preco", "custo", "unidade", "un", "ean13", "cfop",
            "cstICMS", "cstCofins", "IPI", "cstPIS", "saldoestoque", "NCM",
            "status"};   // 1.9.8: status 9 = INATIVO (só leitura; não volta para o MSSQL)
    private static final int COL_STATUS = 15;
    /** Colunas que existem na tabela aberta: nome em minusculas -> nome real no banco. */
    private final Map<String, String> colunasTabela = new LinkedHashMap<>();
    private final JCheckBox chkContabil = new JCheckBox("Só contábil = 'C'", true);
    /** 1.9.12: a grade atual foi carregada so com as linhas contabil = 'C'? (exigido para gravar no MySQL) */
    private boolean ultimoCarregadoSoC = false;
    /** Filtro pela coluna loja da tabela MSSQL (ex.: 000701, 000986). */
    private static final String TODAS_LOJAS = "(todas)";
    private final JComboBox<String> cbLojaOrigem = new JComboBox<>();
    private final JLabel lblLojaOrigem = new JLabel("Loja:");
    private String lojasListadasDe = "";
    private boolean montandoLojas = false;
    private String ultimoFiltroLoja = null;
    /** Loja de cada linha da grade (para o UPDATE nao atingir o mesmo controle de outra loja). */
    private final java.util.List<String> lojaDaLinha = new java.util.ArrayList<>();
    private final JComboBox<String> cbBanco = new JComboBox<>();
    /** Destino no MySQL (tabela e loja gravada nos produtos inseridos). */
    private final JComboBox<String> cbDestinoMySQL = new JComboBox<>();
    private final JTextField txtLoja = new JTextField(4);
    private boolean montandoCombos = false;
    private static final java.util.prefs.Preferences PREF =
            java.util.prefs.Preferences.userNodeForPackage(ConsultaProdutosMSSQL.class);

    public ConsultaProdutosMSSQL() {
        super("Edição MSSQL e Gravação MySQL");
        setSize(1200, 550);
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);

        initComponents();
        carregarServidorLembrado();
        listarBancos();
        listarTabelasMySQL();
        listarTabelas();
        // So abre sozinho a tabela usada da ultima vez; na primeira vez espera o usuario escolher
        String ultima = PREF.get("tabela", "");
        String escolhida = (String) cbTabela.getSelectedItem();
        if (!ultima.isEmpty() && escolhida != null && escolhida.equalsIgnoreCase(ultima)) {
            selecionarTabela(escolhida);
        }
    }

    /** Servidor usado da ultima vez neste computador (e a lista dos ultimos hosts). */
    private void carregarServidorLembrado() {
        hostMssql = PREF.get("host", HOST_PADRAO);
        portaMssql = PREF.get("porta", PORTA_PADRAO);
        usuarioMssql = PREF.get("usuario", USUARIO_PADRAO);
        boolean lembrar = PREF.getBoolean("lembrar_senha", true);
        senhaMssql = lembrar ? PREF.get("senha", SENHA_PADRAO) : "";
        chkLembrarSenha.setSelected(lembrar);
        cbHost.removeAllItems();
        for (String h : PREF.get("hosts", hostMssql).split(";")) {
            if (!h.trim().isEmpty()) cbHost.addItem(h.trim());
        }
        if (cbHost.getItemCount() == 0) cbHost.addItem(hostMssql);
        cbHost.setSelectedItem(hostMssql);
        txtPorta.setText(portaMssql);
        txtUsuario.setText(usuarioMssql);
        txtSenha.setText(senhaMssql);
        if (!lembrar) txtSenha.requestFocusInWindow();
    }

    /** Le host/porta/usuario/senha da tela, testa a conexao e recarrega bancos e tabelas. */
    private void conectarServidor() {
        String host = String.valueOf(cbHost.getEditor().getItem()).trim();
        String porta = txtPorta.getText().trim();
        String usuario = txtUsuario.getText().trim();
        String senha = new String(txtSenha.getPassword());
        if (!host.matches("[A-Za-z0-9._\\\\-]{1,120}")) {
            JOptionPane.showMessageDialog(this, "Servidor inválido: " + host, "Servidor", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!porta.matches("\\d{1,5}")) {
            JOptionPane.showMessageDialog(this, "Porta inválida (padrão do SQL Server: 1433).", "Servidor", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!linhasModificadas.isEmpty() && JOptionPane.showConfirmDialog(this,
                "Há alterações não salvas. Trocar de servidor e descartar?", "Alterações pendentes",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;

        String hostAnt = hostMssql, portaAnt = portaMssql, usuAnt = usuarioMssql, senhaAnt = senhaMssql, bancoAnt = bancoMssql;
        hostMssql = host; portaMssql = porta; usuarioMssql = usuario; senhaMssql = senha;
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            DriverManager.setLoginTimeout(15);
            try (Connection c = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql)) {
                // conectou
            } catch (SQLException semBanco) {
                // o banco atual pode nao existir neste servidor: tenta o master
                bancoMssql = "master";
                try (Connection c = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql)) { /* ok */ }
            }
        } catch (Exception e) {
            hostMssql = hostAnt; portaMssql = portaAnt; usuarioMssql = usuAnt; senhaMssql = senhaAnt; bancoMssql = bancoAnt;
            JOptionPane.showMessageDialog(this, "Não foi possível conectar em " + host + ":" + porta + "\n" + e.getMessage(),
                    "Servidor MSSQL", JOptionPane.ERROR_MESSAGE);
            return;
        }
        // lembra o servidor (e os ultimos 10 hosts usados)
        PREF.put("host", host);
        PREF.put("porta", porta);
        PREF.put("usuario", usuario);
        PREF.putBoolean("lembrar_senha", chkLembrarSenha.isSelected());
        if (chkLembrarSenha.isSelected()) PREF.put("senha", senha); else PREF.remove("senha");
        java.util.LinkedHashSet<String> hosts = new java.util.LinkedHashSet<>();
        hosts.add(host);
        for (String h : PREF.get("hosts", "").split(";")) if (!h.trim().isEmpty() && hosts.size() < 10) hosts.add(h.trim());
        PREF.put("hosts", String.join(";", hosts));
        cbHost.removeAllItems();
        for (String h : hosts) cbHost.addItem(h);
        cbHost.setSelectedItem(host);

        tabelaAtual = "";
        linhasModificadas.clear();
        tableModel.setRowCount(0);
        if (!host.equals(hostAnt)) PREF.remove("banco");
        listarBancos();
        listarTabelas();
        setTitle("Edição MSSQL e Gravação MySQL - " + host + " / " + bancoMssql);
        JOptionPane.showMessageDialog(this, "Conectado em " + host + ". Escolha o banco e a tabela.", "Servidor MSSQL",
                JOptionPane.INFORMATION_MESSAGE);
    }

    /** Bancos do servidor MSSQL (o usuario escolhe de qual banco vem a tabela de precos). */
    private void listarBancos() {
        montandoCombos = true;
        cbBanco.removeAllItems();
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            try (Connection conn = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql);
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT name FROM sys.databases WHERE database_id > 4 AND HAS_DBACCESS(name) = 1 ORDER BY name");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) cbBanco.addItem(rs.getString(1));
            }
        } catch (Exception e) {
            cbBanco.addItem(bancoMssql);
        }
        String ultimo = PREF.get("banco", bancoMssql);
        boolean achou = false;
        for (int i = 0; i < cbBanco.getItemCount(); i++) {
            if (cbBanco.getItemAt(i).equalsIgnoreCase(ultimo)) { cbBanco.setSelectedIndex(i); bancoMssql = cbBanco.getItemAt(i); achou = true; }
        }
        if (!achou && cbBanco.getItemCount() > 0) {
            for (int i = 0; i < cbBanco.getItemCount(); i++) if (cbBanco.getItemAt(i).equalsIgnoreCase(bancoMssql)) cbBanco.setSelectedIndex(i);
            bancoMssql = (String) cbBanco.getSelectedItem();
        }
        montandoCombos = false;
    }

    /** Troca o banco MSSQL: recarrega a lista de tabelas dele. */
    private void trocarBanco() {
        if (montandoCombos) return;
        String b = (String) cbBanco.getSelectedItem();
        if (b == null || b.equals(bancoMssql)) return;
        if (!b.matches("[A-Za-z0-9_\\-]{1,128}")) return;
        if (!linhasModificadas.isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this, "Há alterações não salvas. Trocar de banco e descartar?",
                    "Alterações pendentes", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) { montandoCombos = true; cbBanco.setSelectedItem(bancoMssql); montandoCombos = false; return; }
        }
        bancoMssql = b;
        PREF.put("banco", b);
        tabelaAtual = "";
        linhasModificadas.clear();
        tableModel.setRowCount(0);
        setTitle("Edição MSSQL e Gravação MySQL - " + b);
        listarTabelas();
    }

    /** Tabelas do MySQL (destino da gravacao); padrao "produtos". */
    private void listarTabelasMySQL() {
        cbDestinoMySQL.removeAllItems();
        String[] cred = obterParametrosXML();
        try (Connection conn = DriverManager.getConnection(cred[0], cred[1], cred[2]);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) cbDestinoMySQL.addItem(rs.getString(1));
        } catch (Exception e) {
            cbDestinoMySQL.addItem("produtos");
        }
        String ultimo = PREF.get("destino_mysql", "produtos");
        for (int i = 0; i < cbDestinoMySQL.getItemCount(); i++) {
            if (cbDestinoMySQL.getItemAt(i).equalsIgnoreCase(ultimo)) { cbDestinoMySQL.setSelectedIndex(i); break; }
        }
        txtLoja.setText(PREF.get("loja_mysql", "1"));
    }

    /** Tabela MySQL de destino validada (so nomes existentes). null = invalida (mensagem ja mostrada). */
    private String destinoMySQL() {
        String t = (String) cbDestinoMySQL.getSelectedItem();
        if (t == null || !t.matches("[A-Za-z0-9_]{1,64}")) {
            JOptionPane.showMessageDialog(this, "Escolha a tabela de destino no MySQL.", "Destino", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        PREF.put("destino_mysql", t);
        return t;
    }

    private Integer lojaMySQL() {
        try {
            int l = Integer.parseInt(txtLoja.getText().trim());
            PREF.put("loja_mysql", String.valueOf(l));
            return l;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Informe o número da loja (ex.: 1).", "Loja", JOptionPane.WARNING_MESSAGE);
            txtLoja.requestFocusInWindow();
            return null;
        }
    }

    /** Lista as tabelas do banco MSSQL (as TabPreco* primeiro, mais recentes no topo). */
    private void listarTabelas() {
        cbTabela.removeAllItems();
        java.util.List<String> tabPreco = new java.util.ArrayList<>();
        java.util.List<String> outras = new java.util.ArrayList<>();
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            try (Connection conn = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql);
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_TYPE IN ('BASE TABLE','VIEW') ORDER BY TABLE_NAME");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String t = rs.getString(1);
                    if (t.toUpperCase().startsWith("TABPRECO")) tabPreco.add(t); else outras.add(t);
                }
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível listar as tabelas do MSSQL:\n" + e.getMessage(),
                    "Tabelas", JOptionPane.WARNING_MESSAGE);
        }
        // TabPrecoLojaDDMMAAAA: ordena pela data do nome, mais recente primeiro
        tabPreco.sort((a, b) -> chaveData(b).compareTo(chaveData(a)));
        for (String t : tabPreco) cbTabela.addItem(t);
        for (String t : outras) cbTabela.addItem(t);
        String ultima = PREF.get("tabela", "");
        if (!ultima.isEmpty()) {
            for (int i = 0; i < cbTabela.getItemCount(); i++) {
                if (cbTabela.getItemAt(i).equalsIgnoreCase(ultima)) { cbTabela.setSelectedIndex(i); return; }
            }
        }
        if (cbTabela.getItemCount() > 0) cbTabela.setSelectedIndex(0);
    }

    /** "TabPrecoLoja22092026" -> "20260922" (para ordenar pela data); sem data -> "". */
    private static String chaveData(String nome) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{2})(\\d{2})(\\d{4})$").matcher(nome);
        return m.find() ? m.group(3) + m.group(2) + m.group(1) : "";
    }

    /** Troca a tabela (so nomes existentes no banco, validados) e carrega. */
    private void selecionarTabela(String nome) {
        String t = nome == null ? "" : nome.trim();
        if (!t.matches("[A-Za-z0-9_]{1,128}")) {
            JOptionPane.showMessageDialog(this, "Nome de tabela inválido: " + t, "Tabela", JOptionPane.WARNING_MESSAGE);
            return;
        }
        boolean existe = false;
        for (int i = 0; i < cbTabela.getItemCount(); i++) if (cbTabela.getItemAt(i).equalsIgnoreCase(t)) existe = true;
        if (!existe) {
            JOptionPane.showMessageDialog(this, "A tabela " + t + " não existe no banco " + bancoMssql + ".", "Tabela",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!linhasModificadas.isEmpty() && !t.equalsIgnoreCase(tabelaAtual)) {
            int op = JOptionPane.showConfirmDialog(this, "Há " + linhasModificadas.size()
                            + " linha(s) alteradas e não salvas na tabela " + tabelaAtual + ".\nTrocar de tabela e descartar?",
                    "Alterações pendentes", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) { cbTabela.setSelectedItem(tabelaAtual); return; }
        }
        if (!t.equalsIgnoreCase(tabelaAtual)) { lojasListadasDe = ""; ultimoFiltroLoja = null; }
        tabelaAtual = t;
        PREF.put("tabela", t);
        setTitle("Edição MSSQL e Gravação MySQL - " + t);
        carregarDadosMSSQL();
    }

    private void initComponents() {
        // Mapeamento das colunas solicitadas (com ean13)
        String[] colunas = {
                "controle", "produto", "descricao", "preco", "custo",
                "unidade", "un", "ean13", "cfop", "cstICMS",
                "cstCofins", "IPI", "cstPIS", "saldoestoque", "ncm", "status (9 = inativo)"
        };

        // Modelo de tabela com bloqueio de edição na coluna 0 ('controle') e no status (só leitura)
        tableModel = new DefaultTableModel(colunas, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column != 0 && column != COL_STATUS;
            }
        };

        // Listener para identificar quais linhas foram modificadas
        tableModel.addTableModelListener(e -> {
            if (e.getType() == javax.swing.event.TableModelEvent.UPDATE) {
                int row = e.getFirstRow();
                if (row >= 0) {
                    linhasModificadas.add(row);
                }
            }
        });

        table = new JTable(tableModel);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);

        JScrollPane scrollPane = new JScrollPane(table);

        // Painel Superior: linha 1 = origem (MSSQL), linha 2 = destino (MySQL) e ações
        JPanel panelTop = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JPanel linhaDestino = new JPanel(new FlowLayout(FlowLayout.LEFT));
        cbBanco.setToolTipText("Banco do SQL Server de onde vem a tabela de preços");
        cbBanco.addActionListener(e -> trocarBanco());
        panelTop.add(new JLabel("Banco MSSQL:"));
        panelTop.add(cbBanco);
        cbDestinoMySQL.setPrototypeDisplayValue("produtos_complemento_xx");
        cbBanco.setPrototypeDisplayValue("BERNARDO_CARO_XXXXXX");
        cbDestinoMySQL.setToolTipText("Tabela do MySQL que recebe os produtos (normalmente 'produtos')");
        txtLoja.setToolTipText("Código da loja gravado nos produtos inseridos");
        JButton btnListarMySQL = new JButton("Atualizar");
        btnListarMySQL.addActionListener(e -> listarTabelasMySQL());
        linhaDestino.add(new JLabel("Destino MySQL - tabela:"));
        linhaDestino.add(cbDestinoMySQL);
        linhaDestino.add(new JLabel("Loja:"));
        linhaDestino.add(txtLoja);
        linhaDestino.add(btnListarMySQL);
        linhaDestino.add(Box.createHorizontalStrut(12));
        cbTabela.setEditable(true);
        cbTabela.setPrototypeDisplayValue("TabPrecoLoja00000000XXXX");
        cbTabela.setToolTipText("Escolha ou digite o nome da tabela de preços no MSSQL");
        JButton btnAbrirTabela = new JButton("Abrir tabela");
        JButton btnListar = new JButton("Atualizar lista");
        btnAbrirTabela.addActionListener(e -> selecionarTabela(String.valueOf(cbTabela.getEditor().getItem())));
        btnListar.addActionListener(e -> listarTabelas());
        panelTop.add(new JLabel("Tabela MSSQL:"));
        panelTop.add(cbTabela);
        panelTop.add(btnAbrirTabela);
        panelTop.add(btnListar);
        chkContabil.setToolTipText("Filtra contabil = 'C' (só aparece se a tabela tiver a coluna contabil)");
        chkContabil.setVisible(false);
        chkContabil.addActionListener(e -> carregarDadosMSSQL());
        panelTop.add(chkContabil);
        cbLojaOrigem.setEditable(true);
        cbLojaOrigem.setPrototypeDisplayValue("000000000000");
        cbLojaOrigem.setToolTipText("Filtra a coluna loja da tabela MSSQL (ex.: 000701). Escolha (todas) para não filtrar.");
        cbLojaOrigem.addActionListener(e -> {
            if (montandoLojas || tabelaAtual.isEmpty()) return;
            if (lojaSelecionada().equals(ultimoFiltroLoja)) return; // evita carregar duas vezes (Enter + troca)
            carregarDadosMSSQL();
        });
        lblLojaOrigem.setVisible(false);
        cbLojaOrigem.setVisible(false);
        panelTop.add(lblLojaOrigem);
        panelTop.add(cbLojaOrigem);
        panelTop.add(Box.createHorizontalStrut(12));
        JButton btnRecarregar = new JButton("Recarregar MSSQL");
        JButton btnSalvarMSSQL = new JButton("Salvar Alterações MSSQL");
        JButton btnGravarMySQL = new JButton("Gravar no MySQL");
        JButton btnAtualizarNcm = new JButton("Atualizar NCM no MySQL");
        btnAtualizarNcm.setToolTipText("Preenche o NCM dos produtos que JÁ EXISTEM no MySQL (não insere produtos)");

        btnRecarregar.addActionListener(e -> carregarDadosMSSQL());
        btnSalvarMSSQL.addActionListener(e -> salvarAlteracoesMSSQL());
        btnGravarMySQL.addActionListener(e -> gravarNoMySQL());
        btnAtualizarNcm.addActionListener(e -> atualizarNcmNoMySQL());
        // 1.9.12: confere ATIVO/INATIVO pela linha contábil 'C' do MSSQL (status 9 = inativo, outro = ativo).
        // Só muda o campo ativo: não cadastra, não altera preço, custo, estoque nem descrição.
        JButton btnInativos = new JButton("Conferir ativo/inativo (contábil C)");
        btnInativos.setToolTipText("<html>Compara o MySQL com as linhas <b>contábil = 'C'</b> do MSSQL: status 9 = INATIVO, outro status = ATIVO.<br>"
                + "Mostra o que vai inativar e reativar para você conferir. Só muda o ativo/inativo:<br>"
                + "não cadastra de novo, não altera preço, custo, estoque nem descrição. Produto que não está no MSSQL não é tocado.</html>");
        btnInativos.addActionListener(e -> conferirAtivosContabilC());

        panelTop.add(btnRecarregar);
        linhaDestino.add(btnSalvarMSSQL);
        linhaDestino.add(btnGravarMySQL);
        linhaDestino.add(btnAtualizarNcm);
        linhaDestino.add(btnInativos);

        // Linha 0: servidor MSSQL (host, porta, usuario, senha)
        JPanel linhaServidor = new JPanel(new FlowLayout(FlowLayout.LEFT));
        cbHost.setEditable(true);
        cbHost.setPrototypeDisplayValue("000.000.000.000\\INSTANCIA");
        cbHost.setToolTipText("IP ou nome do servidor SQL Server (ex.: 177.118.168.150, 192.168.0.10, SERVIDOR\\SQLEXPRESS)");
        JButton btnConectar = new JButton("Conectar");
        btnConectar.addActionListener(e -> conectarServidor());
        txtSenha.addActionListener(e -> conectarServidor());
        linhaServidor.add(new JLabel("Servidor MSSQL:"));
        linhaServidor.add(cbHost);
        linhaServidor.add(new JLabel("Porta:"));
        linhaServidor.add(txtPorta);
        linhaServidor.add(new JLabel("Usuário:"));
        linhaServidor.add(txtUsuario);
        linhaServidor.add(new JLabel("Senha:"));
        linhaServidor.add(txtSenha);
        linhaServidor.add(chkLembrarSenha);
        linhaServidor.add(btnConectar);

        JPanel topo = new JPanel(new GridLayout(3, 1));
        topo.add(linhaServidor);
        topo.add(panelTop);
        topo.add(linhaDestino);
        add(topo, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
    }

    // 1. CARREGAR DADOS DO MSSQL (filtro: contabil = 'C' | campo: ean13)
    private void carregarDadosMSSQL() {
        if (tabelaAtual.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Escolha a tabela MSSQL e clique em 'Abrir tabela'.", "Tabela", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        tableModel.setRowCount(0);
        linhasModificadas.clear();

        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            try (Connection conn = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql)) {
                // Quais colunas esta tabela tem (cada tabela pode ser diferente)
                colunasTabela.clear();
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = ? ORDER BY ORDINAL_POSITION")) {
                    ps.setString(1, tabelaAtual);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) colunasTabela.put(rs.getString(1).toLowerCase(), rs.getString(1));
                    }
                }
                if (!colunasTabela.containsKey("controle")) {
                    JOptionPane.showMessageDialog(this, "A tabela " + tabelaAtual + " não tem a coluna 'controle' (código do registro).\n"
                                    + "Colunas encontradas: " + String.join(", ", colunasTabela.values()),
                            "Tabela incompatível", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                boolean temContabil = colunasTabela.containsKey("contabil");
                chkContabil.setVisible(temContabil);
                String colLoja = colunasTabela.get("loja");
                lblLojaOrigem.setVisible(colLoja != null);
                cbLojaOrigem.setVisible(colLoja != null);
                if (colLoja != null && !tabelaAtual.equals(lojasListadasDe)) {
                    // lista as lojas desta tabela (uma vez por tabela aberta)
                    montandoLojas = true;
                    String anterior = PREF.get("loja_origem", TODAS_LOJAS);
                    cbLojaOrigem.removeAllItems();
                    cbLojaOrigem.addItem(TODAS_LOJAS);
                    try (PreparedStatement ps = conn.prepareStatement("SELECT DISTINCT [" + colLoja + "] FROM [" + tabelaAtual
                            + "] WHERE [" + colLoja + "] IS NOT NULL ORDER BY 1");
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) cbLojaOrigem.addItem(rs.getString(1).trim());
                    }
                    cbLojaOrigem.setSelectedItem(anterior);
                    lojasListadasDe = tabelaAtual;
                    montandoLojas = false;
                }
                String lojaFiltro = colLoja == null ? "" : lojaSelecionada();
                ultimoFiltroLoja = lojaFiltro;
                if (!lojaFiltro.isEmpty()) PREF.put("loja_origem", lojaFiltro); else if (colLoja != null) PREF.put("loja_origem", TODAS_LOJAS);
                java.util.List<String> faltando = new java.util.ArrayList<>();
                StringBuilder sql = new StringBuilder("SELECT ");
                for (int i = 0; i < COLUNAS_GRADE.length; i++) {
                    String logico = COLUNAS_GRADE[i];
                    String real = colunasTabela.get(logico.toLowerCase());
                    if (i > 0) sql.append(", ");
                    if (real != null) sql.append("[").append(real).append("] AS [").append(logico).append("]");
                    else { sql.append("NULL AS [").append(logico).append("]"); faltando.add(logico); }
                }
                if (colLoja != null) sql.append(", [").append(colLoja).append("] AS [__loja]");
                sql.append(" FROM [").append(tabelaAtual).append("]");
                java.util.List<String> filtros = new java.util.ArrayList<>();
                if (temContabil && chkContabil.isSelected()) filtros.add("[" + colunasTabela.get("contabil") + "] = 'C'");
                ultimoCarregadoSoC = temContabil && chkContabil.isSelected();
                if (!lojaFiltro.isEmpty()) filtros.add("LTRIM(RTRIM([" + colLoja + "])) = ?");
                if (!filtros.isEmpty()) sql.append(" WHERE ").append(String.join(" AND ", filtros));

                lojaDaLinha.clear();
                try (PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
                    if (!lojaFiltro.isEmpty()) stmt.setString(1, lojaFiltro);
                    try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        lojaDaLinha.add(colLoja == null ? null : rs.getString("__loja"));
                        tableModel.addRow(new Object[]{
                                rs.getObject("controle"),
                                rs.getObject("produto"),
                                rs.getString("descricao"),
                                decimal(rs.getObject("preco")),
                                decimal(rs.getObject("custo")),
                                rs.getString("unidade"),
                                rs.getString("un"),
                                rs.getString("ean13"),
                                rs.getString("cfop"),
                                rs.getString("cstICMS"),
                                rs.getString("cstCofins"),
                                rs.getString("IPI"),
                                rs.getString("cstPIS"),
                                decimal(rs.getObject("saldoestoque")),
                                rs.getString("NCM"),
                                textoStatus(rs.getString("status"))
                        });
                    }
                    }
                }
                linhasModificadas.clear();
                JOptionPane.showMessageDialog(this, tableModel.getRowCount() + " registro(s) carregados de " + tabelaAtual
                                + (lojaFiltro.isEmpty() ? "" : " (loja " + lojaFiltro + ")") + "."
                                + (faltando.isEmpty() ? "" : "\n\nColunas que esta tabela não tem (ficam vazias e não são gravadas): "
                                + String.join(", ", faltando)),
                        "Tabela " + tabelaAtual, JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (ClassNotFoundException e) {
            JOptionPane.showMessageDialog(this, "Driver JDBC do MSSQL não encontrado nas bibliotecas!", "Erro de Driver", JOptionPane.ERROR_MESSAGE);
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this, "Erro ao carregar dados do MSSQL: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
        }
    }

    /** 1.9.8: status do MSSQL na grade: "9 - INATIVO" ou o valor como veio. */
    private static String textoStatus(String s) {
        String t = s == null ? "" : s.trim();
        return "9".equals(t) ? "9 - INATIVO" : t;
    }

    /** 1.9.8: a linha da grade é de produto inativo (status 9)? */
    private boolean linhaInativa(int row) {
        Object v = tableModel.getValueAt(row, COL_STATUS);
        return v != null && v.toString().trim().startsWith("9");
    }

    /** Loja escolhida no filtro ("" = todas). Aceita so letras/numeros. */
    private String lojaSelecionada() {
        Object o = cbLojaOrigem.isEditable() ? cbLojaOrigem.getEditor().getItem() : cbLojaOrigem.getSelectedItem();
        String l = o == null ? "" : o.toString().trim();
        if (l.isEmpty() || TODAS_LOJAS.equals(l)) return "";
        return l.replaceAll("[^A-Za-z0-9]", "");
    }

    /** Numero de qualquer tipo de coluna (decimal, float, texto "12,50"). */
    private static BigDecimal decimal(Object o) {
        if (o == null) return null;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        if (o instanceof Number) return new BigDecimal(o.toString());
        String t = o.toString().trim();
        if (t.isEmpty()) return null;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try { return new BigDecimal(t); } catch (Exception e) { return null; }
    }

    // 2. ATUALIZAR ALTERAÇÕES VOLTANDO PARA O MSSQL
    private void salvarAlteracoesMSSQL() {
        if (linhasModificadas.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nenhuma alteração pendente para salvar no MSSQL.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (table.isEditing()) table.getCellEditor().stopCellEditing();

        if (tabelaAtual.isEmpty() || !colunasTabela.containsKey("controle")) return;
        // So grava as colunas que existem nesta tabela
        java.util.List<Integer> idx = new java.util.ArrayList<>();
        StringBuilder sets = new StringBuilder();
        for (int i = 1; i < COLUNAS_GRADE.length; i++) {
            if (i == COL_STATUS) continue;   // 1.9.8: status é só leitura (nunca volta para o MSSQL)
            String real = colunasTabela.get(COLUNAS_GRADE[i].toLowerCase());
            if (real == null) continue;
            if (sets.length() > 0) sets.append(", ");
            sets.append("[").append(real).append("] = ?");
            idx.add(i);
        }
        if (idx.isEmpty()) return;
        boolean filtroContabil = colunasTabela.containsKey("contabil") && chkContabil.isSelected();
        String colLojaUpd = colunasTabela.get("loja");
        String sqlUpdate = "UPDATE [" + tabelaAtual + "] SET " + sets + " WHERE [" + colunasTabela.get("controle") + "] = ?"
                + (filtroContabil ? " AND [" + colunasTabela.get("contabil") + "] = 'C'" : "")
                + (colLojaUpd != null ? " AND [" + colLojaUpd + "] = ?" : "");

        try (Connection conn = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql);
             PreparedStatement stmt = conn.prepareStatement(sqlUpdate)) {

            conn.setAutoCommit(false);

            for (int row : linhasModificadas) {
                int p = 1;
                for (int i : idx) {
                    Object v = tableModel.getValueAt(row, i);
                    switch (COLUNAS_GRADE[i]) {
                        case "produto": stmt.setObject(p++, parseLong(v)); break;
                        case "preco": case "custo": case "saldoestoque": stmt.setBigDecimal(p++, parseBigDecimal(v)); break;
                        case "NCM": stmt.setString(p++, somenteNumeros(v)); break;
                        default: stmt.setString(p++, parseString(v));
                    }
                }
                stmt.setObject(p++, tableModel.getValueAt(row, 0));
                if (colLojaUpd != null) stmt.setString(p, row < lojaDaLinha.size() ? lojaDaLinha.get(row) : null);
                stmt.addBatch();
            }

            int[] resultados = stmt.executeBatch();
            conn.commit();

            JOptionPane.showMessageDialog(this, resultados.length + " registro(s) atualizado(s) no MSSQL!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            linhasModificadas.clear();

        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this, "Erro ao salvar no MSSQL: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
        }
    }

    // 3. GRAVAR DADOS NA TABELA PRODUTOS DO MYSQL
    private void gravarNoMySQL() {
        if (tableModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Não há registros na grid para gravar.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (table.isEditing()) table.getCellEditor().stopCellEditing();

        String destino = destinoMySQL();
        Integer loja = lojaMySQL();
        if (destino == null || loja == null) return;
        // 1.9.12: cada produto tem linha contabil 'C' e 'D' no MSSQL; so a 'C' vale (senao entra em dobro / com status errado)
        if (colunasTabela.containsKey("contabil") && (!chkContabil.isSelected() || !ultimoCarregadoSoC)) {
            JOptionPane.showMessageDialog(this, "Para gravar no MySQL marque \"Só contábil = 'C'\" e clique em Recarregar MSSQL.\n\n"
                    + "No MSSQL cada produto tem uma linha contábil C e outra D: só a C deve vir para o NewSystem\n"
                    + "(com as duas, o produto entra em dobro e o ativo/inativo pode vir errado).", "Gravar no MySQL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int qtdInativos = 0;
        for (int i = 0; i < tableModel.getRowCount(); i++) if (linhaInativa(i)) qtdInativos++;
        if (JOptionPane.showConfirmDialog(this, "Inserir os produtos de " + tabelaAtual
                        + " na tabela MySQL '" + destino + "' (loja " + loja + ")?\n\n"
                        + "- Vêm só os ATIVOS (status diferente de 9)" + (qtdInativos > 0 ? ": " + qtdInativos + " com status 9 ficam de fora" : "") + ";\n"
                        + "- Código que JÁ EXISTE nesta loja do MySQL é pulado (não duplica nem muda preço).",
                "Gravar no MySQL", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;

        String[] credenciais = obterParametrosXML();

        try (Connection conn = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2])) {
            // 1.9.8: grava o ativo (status 9 do MSSQL = inativo) se a tabela destino tiver a coluna
            if ("produtos".equalsIgnoreCase(destino)) util.ProdutoAtivo.garantir(conn);
            boolean comAtivo;
            try (PreparedStatement pc = conn.prepareStatement("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = 'ativo'")) {
                pc.setString(1, destino);
                try (ResultSet rc = pc.executeQuery()) { comAtivo = rc.next() && rc.getInt(1) > 0; }
            }
            String sqlInsert = "INSERT INTO `" + destino + "` (" +
                    "codigo_produto, ean, descricao, preco, custo, unidade, cfop, saldo_estoque, " +
                    "data_cadastro, estoque, loja, margem, estoque_minimo, estoque_maximo, " +
                    "aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, ncm, preco_margem" + (comAtivo ? ", ativo" : "") + ") " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURDATE(), ?, " + loja + ", ?, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, ?, ?"
                    + (comAtivo ? ", ?" : "") + ")";
            int inativosGravados = 0, pulados9 = 0, jaExistiam = 0;
            // 1.9.12: codigos que ja existem nesta loja (nao duplica)
            java.util.Set<Long> existentes = new java.util.HashSet<>();
            try (PreparedStatement pe = conn.prepareStatement("SELECT codigo_produto FROM `" + destino + "` WHERE codigo_produto IS NOT NULL AND (loja = ? OR loja IS NULL)")) {
                pe.setInt(1, loja);
                try (ResultSet re = pe.executeQuery()) { while (re.next()) existentes.add(re.getLong(1)); }
            }
            try (PreparedStatement stmt = conn.prepareStatement(sqlInsert)) {

            conn.setAutoCommit(false);
            int inseridos = 0;

            for (int i = 0; i < tableModel.getRowCount(); i++) {
                if (linhaInativa(i)) { pulados9++; continue; }                    // 1.9.12: status 9 nao vem
                Long codigoProd = parseLong(tableModel.getValueAt(i, 1));
                if (codigoProd != null && !existentes.add(codigoProd)) { jaExistiam++; continue; }   // ja existe (ou repetido na grade)
                String ean13 = truncar(parseString(tableModel.getValueAt(i, 7)), 20); // Lê a coluna ean13
                String descricao = truncar(parseString(tableModel.getValueAt(i, 2)), 255);
                BigDecimal preco = parseBigDecimal(tableModel.getValueAt(i, 3));
                BigDecimal custo = parseBigDecimal(tableModel.getValueAt(i, 4));

                String unidadeStr = parseString(tableModel.getValueAt(i, 5));
                if (unidadeStr == null || unidadeStr.isEmpty()) {
                    unidadeStr = parseString(tableModel.getValueAt(i, 6));
                }
                String unidade = truncar(unidadeStr, 10);

                String cfop = truncar(parseString(tableModel.getValueAt(i, 8)), 10);
                BigDecimal saldoEstoque = parseBigDecimal(tableModel.getValueAt(i, 13));

                if (descricao == null || descricao.isEmpty()) continue;

                stmt.setObject(1, codigoProd, Types.BIGINT);
                stmt.setString(2, ean13);
                stmt.setString(3, descricao);
                stmt.setBigDecimal(4, preco);
                stmt.setBigDecimal(5, custo);
                stmt.setString(6, unidade);
                stmt.setString(7, cfop);
                stmt.setBigDecimal(8, saldoEstoque);
                stmt.setDouble(9, saldoEstoque.doubleValue());
                stmt.setBigDecimal(10, ACRESCIMO_PRECO_MARGEM);                 // margem (%) = 5.00
                String ncm = somenteNumeros(tableModel.getValueAt(i, 14));
                stmt.setString(11, ncmValido(ncm) ? ncm : null);
                stmt.setBigDecimal(12, calcularPrecoMargem(preco));             // preco_margem = preco + 5%
                if (comAtivo) {                                                 // 1.9.8: status 9 = inativo
                    boolean inativo = linhaInativa(i);
                    stmt.setInt(13, inativo ? 0 : 1);
                    if (inativo) inativosGravados++;
                }

                stmt.addBatch();
                inseridos++;

                if (inseridos % 500 == 0) {
                    stmt.executeBatch();
                }
            }

            stmt.executeBatch();
            conn.commit();

            JOptionPane.showMessageDialog(this,
                    "Gravação no MySQL executada com sucesso!\nRegistros inseridos: " + inseridos
                            + "\nCom status 9 (inativos, não vieram): " + pulados9
                            + "\nJá existiam nesta loja (pulados, preço não mudou): " + jaExistiam,
                    "Sucesso",
                    JOptionPane.INFORMATION_MESSAGE);
            }

        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this, "Erro ao gravar no MySQL: " + e.getMessage(), "Erro MySQL", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
        }
    }

    // 3A. 1.9.5: STATUS = 9 NO MSSQL -> PRODUTO INATIVO NO MYSQL
    /**
     * Lê da tabela MSSQL aberta os produtos com status = '9' (respeitando "Só contábil" e a loja escolhida)
     * e marca produtos.ativo = 0 no MySQL, procurando pelo código (codigo_produto = produto) na loja informada.
     * SÓ o status muda: não insere produto, não mexe em preço, custo nem estoque.
     */
    private void inativarNoMySQL() {
        if (tabelaAtual.isEmpty() || !colunasTabela.containsKey("produto") || !colunasTabela.containsKey("status")) {
            JOptionPane.showMessageDialog(this, "Abra a tabela de preços do MSSQL primeiro (ela precisa ter as colunas produto e status).",
                    "Inativar", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String destino = destinoMySQL();
        if (destino == null) return;
        final String[] credenciais = obterParametrosXML();
        final boolean filtroContabil = colunasTabela.containsKey("contabil") && chkContabil.isSelected();
        final String colLoja = colunasTabela.get("loja");
        final String lojaOrigem = lojaSelecionada();
        final String sqlOrigem = "SELECT DISTINCT RTRIM([" + colunasTabela.get("produto") + "]) FROM [" + tabelaAtual + "] WHERE RTRIM(["
                + colunasTabela.get("status") + "]) = '9'"
                + (filtroContabil ? " AND [" + colunasTabela.get("contabil") + "] = 'C'" : "")
                + (colLoja != null && !lojaOrigem.isEmpty() ? " AND RTRIM([" + colLoja + "]) = ?" : "");

        final String colDescMs = colunasTabela.get("descricao");

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<java.util.List<Object[]>, Void>() {
            int totalMs = 0, encontrados = 0;
            @Override protected java.util.List<Object[]> doInBackground() throws Exception {
                // 1) códigos com status 9 no MSSQL (+ descrição de lá, para conferir)
                Map<Long, String> origem = new LinkedHashMap<>();
                String sql = sqlOrigem.replaceFirst("SELECT DISTINCT RTRIM\\(\\[[^\\]]+\\]\\)",
                        "SELECT RTRIM([" + colunasTabela.get("produto") + "]), "
                                + (colDescMs != null ? "RTRIM([" + colDescMs + "])" : "''"));
                try (Connection ms = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql);
                     PreparedStatement ps = ms.prepareStatement(sql)) {
                    if (colLoja != null && !lojaOrigem.isEmpty()) ps.setString(1, lojaOrigem);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String c = rs.getString(1) == null ? "" : rs.getString(1).replaceAll("\\D", "");
                            if (c.isEmpty()) continue;
                            try { origem.putIfAbsent(Long.parseLong(c), rs.getString(2) == null ? "" : rs.getString(2).trim()); }
                            catch (NumberFormatException ignored) { }
                        }
                    }
                }
                totalMs = origem.size();
                // 2) os que existem no MySQL e ainda estão ATIVOS (só leitura, nada gravado)
                java.util.List<Object[]> linhas = new java.util.ArrayList<>();
                try (Connection my = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2])) {
                    util.ProdutoAtivo.garantir(my);
                    try (PreparedStatement ps = my.prepareStatement("SELECT controle, descricao, preco, saldo_estoque, COALESCE(ativo,1) AS ativo FROM `"
                            + destino + "` WHERE codigo_produto = ?")) {
                        for (Map.Entry<Long, String> e : origem.entrySet()) {
                            ps.setLong(1, e.getKey());
                            boolean achou = false;
                            try (ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    achou = true;
                                    if (rs.getInt("ativo") == 0) continue;
                                    linhas.add(new Object[]{Boolean.TRUE, rs.getInt("controle"), e.getKey(),
                                            rs.getString("descricao"), e.getValue(), rs.getBigDecimal("preco"), rs.getBigDecimal("saldo_estoque")});
                                }
                            }
                            if (achou) encontrados++;
                        }
                    }
                }
                return linhas;
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                java.util.List<Object[]> linhas;
                try { linhas = get(); } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Erro ao comparar: " + c.getMessage(), "Inativar", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (linhas.isEmpty()) {
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Produtos com status 9 no MSSQL: " + totalMs
                            + "\nEncontrados no MySQL: " + encontrados
                            + "\n\nNenhum produto para inativar: todos já estão inativos.", "Inativar", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                mostrarGradeInativar(linhas, totalMs, encontrados, destino, credenciais);
            }
        }.execute();
    }

    /** 1.9.5: grade com os produtos ATIVOS no MySQL e INATIVOS (status 9) no MSSQL; o usuário confere e confirma. */
    private void mostrarGradeInativar(java.util.List<Object[]> linhas, int totalMs, int encontrados, String destino, String[] credenciais) {
        String[] cols = {"Inativar", "Controle", "Cód. Produto", "Descrição no MySQL", "Descrição no MSSQL", "Preço", "Estoque"};
        DefaultTableModel m = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == 0; }
            @Override public Class<?> getColumnClass(int c) {
                return c == 0 ? Boolean.class : c == 1 ? Integer.class : c == 2 ? Long.class : c >= 5 ? BigDecimal.class : String.class;
            }
        };
        for (Object[] l : linhas) m.addRow(l);
        JTable t = new JTable(m);
        t.setRowHeight(22);
        t.setAutoCreateRowSorter(true);
        int[] larg = {60, 70, 90, 330, 330, 80, 80};
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Inativar no MySQL - conferência", Dialog.ModalityType.APPLICATION_MODAL);
        JLabel info = new JLabel("<html><b>Status 9 (inativo) no MSSQL:</b> " + totalMs + " &nbsp; | &nbsp; <b>encontrados no MySQL:</b> "
                + encontrados + " &nbsp; | &nbsp; <b style='color:#bb0000'>ainda ATIVOS no MySQL: " + linhas.size() + "</b><br>"
                + "Desmarque os que NÃO devem ser inativados. Só o status muda: não cadastra de novo e não altera preço nem estoque.</html>");
        info.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        JButton btnConfirmar = new JButton();
        btnConfirmar.setFont(btnConfirmar.getFont().deriveFont(Font.BOLD, 13f));
        btnConfirmar.setBackground(new Color(187, 0, 0));
        btnConfirmar.setForeground(Color.WHITE);
        btnConfirmar.setOpaque(true);
        Runnable contar = () -> {
            int n = 0;
            for (int i = 0; i < m.getRowCount(); i++) if (Boolean.TRUE.equals(m.getValueAt(i, 0))) n++;
            btnConfirmar.setText("Confirmar inativação (" + n + ")");
            btnConfirmar.setEnabled(n > 0);
        };
        m.addTableModelListener(e -> contar.run());
        contar.run();
        JButton btnTodos = new JButton("Marcar todos");
        JButton btnNenhum = new JButton("Desmarcar todos");
        JButton btnCancelar = new JButton("Cancelar");
        btnTodos.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.TRUE, i, 0); });
        btnNenhum.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.FALSE, i, 0); });
        btnCancelar.addActionListener(e -> d.dispose());
        btnConfirmar.addActionListener(e -> {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            java.util.List<Integer> controles = new java.util.ArrayList<>();
            for (int i = 0; i < m.getRowCount(); i++) if (Boolean.TRUE.equals(m.getValueAt(i, 0))) controles.add((Integer) m.getValueAt(i, 1));
            if (JOptionPane.showConfirmDialog(d, "Inativar " + controles.size() + " produto(s) no MySQL '" + destino + "'?",
                    "Confirmar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            d.dispose();
            gravarInativos(controles, destino, credenciais);
        });
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        botoes.add(btnTodos);
        botoes.add(btnNenhum);
        botoes.add(Box.createHorizontalStrut(20));
        botoes.add(btnCancelar);
        botoes.add(btnConfirmar);

        d.setLayout(new BorderLayout());
        d.add(info, BorderLayout.NORTH);
        d.add(new JScrollPane(t), BorderLayout.CENTER);
        d.add(botoes, BorderLayout.SOUTH);
        d.setSize(1150, 620);
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    /** Grava SÓ produtos.ativo = 0 nos controles escolhidos (não insere, não mexe em preço/estoque). */
    private void gravarInativos(java.util.List<Integer> controles, String destino, String[] credenciais) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Integer, Void>() {
            @Override protected Integer doInBackground() throws Exception {
                int n = 0;
                try (Connection my = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2]);
                     PreparedStatement ps = my.prepareStatement("UPDATE `" + destino + "` SET ativo = 0 WHERE controle = ? AND COALESCE(ativo,1) <> 0")) {
                    my.setAutoCommit(false);
                    try {
                        for (Integer c : controles) {
                            ps.setInt(1, c);
                            n += ps.executeUpdate();
                        }
                        my.commit();
                    } catch (Exception e) {
                        my.rollback();
                        throw e;
                    }
                }
                return n;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int n = get();
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, n + " produto(s) INATIVADO(S) no MySQL.\n"
                            + "Eles não aparecem mais no PDV, orçamento e celular (feche e abra a tela de vendas).\n"
                            + "Para reativar um produto: Cadastro de Produtos, marque \"Produto ATIVO\".", "Inativar", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Erro ao inativar (nada foi gravado): " + c.getMessage(),
                            "Inativar", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // 3A2. 1.9.12: CONFERIR ATIVO/INATIVO PELA LINHA CONTÁBIL 'C' DO MSSQL
    /**
     * No MSSQL cada produto pode ter duas linhas: contabil = 'C' e contabil = 'D'. A que vale é a 'C':
     *   status 9 na linha C  -> o produto deve estar INATIVO no MySQL;
     *   outro status na C    -> deve estar ATIVO.
     * Produto do MySQL que so existe como 'D' no MSSQL aparece separado (desmarcado). Produto que nao existe no MSSQL
     * (cadastrado depois no NewSystem) nao e tocado. So o campo ativo muda: preco, custo, estoque e descricao ficam como estao.
     */
    private void conferirAtivosContabilC() {
        if (tabelaAtual.isEmpty() || !colunasTabela.containsKey("produto") || !colunasTabela.containsKey("status")) {
            JOptionPane.showMessageDialog(this, "Abra a tabela de preços do MSSQL primeiro (ela precisa ter as colunas produto e status).",
                    "Conferir ativo/inativo", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String colContabil = colunasTabela.get("contabil");
        if (colContabil == null && JOptionPane.showConfirmDialog(this, "Esta tabela não tem a coluna contábil.\n"
                + "A conferência vai usar todas as linhas do produto (status 9 em todas = inativo). Continuar?",
                "Conferir ativo/inativo", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        final String destino = destinoMySQL();
        if (destino == null) return;
        final String[] credenciais = obterParametrosXML();
        final String colLoja = colunasTabela.get("loja");
        final String lojaOrigem = lojaSelecionada();
        final String colProd = colunasTabela.get("produto"), colStatus = colunasTabela.get("status"), colDesc = colunasTabela.get("descricao");
        final String sqlMs = "SELECT RTRIM([" + colProd + "]), RTRIM([" + colStatus + "]), "
                + (colContabil != null ? "UPPER(RTRIM([" + colContabil + "]))" : "'C'") + ", "
                + (colDesc != null ? "RTRIM([" + colDesc + "])" : "''")
                + " FROM [" + tabelaAtual + "]"
                + (colLoja != null && !lojaOrigem.isEmpty() ? " WHERE RTRIM([" + colLoja + "]) = ?" : "");

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<java.util.List<Object[]>, Void>() {
            final int[] resumo = new int[6]; // 0 MySQL total, 1 com C, 2 so D, 3 fora do MSSQL, 4 inativar, 5 reativar
            @Override protected java.util.List<Object[]> doInBackground() throws Exception {
                // 1) MSSQL: por codigo, se tem linha C, se alguma C esta ativa (status <> 9), se tem D
                java.util.Map<Long, boolean[]> st = new java.util.HashMap<>();        // {temC, cAtiva, temD, dAtiva}
                java.util.Map<Long, String> descMs = new java.util.HashMap<>();
                try (Connection ms = DriverManager.getConnection(urlMssql(), usuarioMssql, senhaMssql);
                     PreparedStatement ps = ms.prepareStatement(sqlMs)) {
                    if (colLoja != null && !lojaOrigem.isEmpty()) ps.setString(1, lojaOrigem);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String c = rs.getString(1) == null ? "" : rs.getString(1).replaceAll("\\D", "");
                            if (c.isEmpty()) continue;
                            long cod;
                            try { cod = Long.parseLong(c); } catch (NumberFormatException e) { continue; }
                            boolean ativa = !"9".equals(rs.getString(2) == null ? "" : rs.getString(2).trim());
                            boolean ehC = "C".equals(rs.getString(3));
                            boolean[] v = st.computeIfAbsent(cod, k -> new boolean[4]);
                            if (ehC) { v[0] = true; v[1] |= ativa; descMs.put(cod, nvl(rs.getString(4))); }
                            else { v[2] = true; v[3] |= ativa; descMs.putIfAbsent(cod, nvl(rs.getString(4))); }
                        }
                    }
                }
                // 2) MySQL: todos os produtos com codigo; compara o ativo atual com o da linha C
                java.util.List<Object[]> linhas = new java.util.ArrayList<>();
                try (Connection my = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2])) {
                    util.ProdutoAtivo.garantir(my);
                    // le tudo primeiro para achar os codigos REPETIDOS no MySQL (linha C e linha D que entraram juntas)
                    java.util.List<Object[]> my1 = new java.util.ArrayList<>();   // {controle, cod, descricao, preco, estoque, ativo}
                    try (PreparedStatement ps = my.prepareStatement("SELECT controle, codigo_produto, descricao, preco, saldo_estoque, "
                            + "COALESCE(ativo,1) AS ativo FROM `" + destino + "` WHERE codigo_produto IS NOT NULL ORDER BY codigo_produto, controle");
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) my1.add(new Object[]{rs.getInt("controle"), rs.getLong("codigo_produto"), rs.getString("descricao"),
                                rs.getBigDecimal("preco"), rs.getBigDecimal("saldo_estoque"), rs.getInt("ativo") != 0});
                    }
                    // codigo repetido: a linha "principal" e a 1a com descricao parecida com a da linha C (as outras vieram a mais)
                    java.util.Map<Long, Integer> qtdPorCod = new java.util.HashMap<>();
                    java.util.Map<Long, Integer> principal = new java.util.HashMap<>();
                    for (Object[] r : my1) qtdPorCod.merge((Long) r[1], 1, Integer::sum);
                    for (Object[] r : my1) {
                        long cod = (Long) r[1];
                        if (qtdPorCod.get(cod) > 1 && !principal.containsKey(cod) && descricaoParecida((String) r[2], descMs.get(cod)))
                            principal.put(cod, (Integer) r[0]);
                    }
                    for (Object[] r : my1) {
                        resumo[0]++;
                        int controle = (Integer) r[0];
                        long cod = (Long) r[1];
                        String descMy = (String) r[2];
                        boolean ativoAtual = (Boolean) r[5];
                        boolean[] v = st.get(cod);
                        if (v == null) { resumo[3]++; continue; }                     // nao esta no MSSQL (produto novo): nao mexe
                        boolean repetido = qtdPorCod.get(cod) > 1;
                        boolean parecida = descricaoParecida(descMy, descMs.get(cod));
                        boolean deveAtivo;
                        String motivo;
                        boolean marcar = true;
                        if (v[0]) {                                                   // tem linha C: ela manda
                            resumo[1]++;
                            if (repetido && !Integer.valueOf(controle).equals(principal.get(cod))) {
                                deveAtivo = false;                                    // copia a mais (veio da linha D)
                                motivo = "código repetido no MySQL - esta cópia veio a mais (linha D)";
                            } else {
                                deveAtivo = v[1];
                                motivo = deveAtivo ? "contábil C ativo no MSSQL" : "contábil C com status 9 no MSSQL";
                                if (!parecida) { marcar = false; motivo += " - DESCRIÇÃO DIFERENTE, conferir"; }
                            }
                        } else {                                                      // so existe como D: veio a mais
                            resumo[2]++;
                            deveAtivo = false;
                            motivo = "só existe como contábil D no MSSQL (veio a mais)";
                            if (!parecida) { marcar = false; motivo += " - DESCRIÇÃO DIFERENTE, conferir"; }
                        }
                        if (deveAtivo == ativoAtual) continue;                        // ja esta certo
                        if (deveAtivo) resumo[5]++; else resumo[4]++;
                        linhas.add(new Object[]{marcar, deveAtivo ? "REATIVAR" : "INATIVAR", controle, cod, descMy,
                                descMs.get(cod), ativoAtual ? "ATIVO" : "INATIVO", motivo, r[3], r[4]});
                    }
                }
                return linhas;
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                java.util.List<Object[]> linhas;
                try { linhas = get(); } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Erro ao comparar: " + c.getMessage(), "Conferir ativo/inativo",
                            JOptionPane.ERROR_MESSAGE);
                    return;
                }
                String txt = "Produtos no MySQL: " + resumo[0] + "  |  com linha C no MSSQL: " + resumo[1]
                        + "  |  só D: " + resumo[2] + "  |  fora do MSSQL (não mexe): " + resumo[3];
                if (linhas.isEmpty()) {
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, txt + "\n\nNada a corrigir: o ativo/inativo do MySQL já confere com o MSSQL.",
                            "Conferir ativo/inativo", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                mostrarGradeAtivos(linhas, txt + "<br><b style='color:#bb0000'>Inativar: " + resumo[4] + "</b> &nbsp; | &nbsp; "
                        + "<b style='color:#006600'>Reativar: " + resumo[5] + "</b> &nbsp; | &nbsp; desmarcados para conferir (descrição diferente): "
                        + linhas.stream().filter(l -> !Boolean.TRUE.equals(l[0])).count(), destino, credenciais);
            }
        }.execute();
    }

    private static String nvl(String s) { return s == null ? "" : s.trim(); }

    /** Descricoes "parecidas": uma comeca com o comeco da outra (ignora espacos, pontuacao e maiusculas). */
    static boolean descricaoParecida(String a, String b) {
        String x = a == null ? "" : java.text.Normalizer.normalize(a, java.text.Normalizer.Form.NFD).replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        String y = b == null ? "" : java.text.Normalizer.normalize(b, java.text.Normalizer.Form.NFD).replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        if (x.isEmpty() || y.isEmpty()) return true;   // sem descricao para comparar: nao bloqueia
        int n = Math.min(10, Math.min(x.length(), y.length()));
        return x.startsWith(y.substring(0, n)) || y.startsWith(x.substring(0, n));
    }

    /** 1.9.12: grade da conferencia ativo/inativo (contábil C); o usuario confere, desmarca o que quiser e confirma. */
    private void mostrarGradeAtivos(java.util.List<Object[]> linhas, String resumoHtml, String destino, String[] credenciais) {
        String[] cols = {"Aplicar", "Ação", "Controle", "Cód. Produto", "Descrição no MySQL", "Descrição no MSSQL", "Hoje no MySQL",
                "Motivo", "Preço", "Estoque"};
        DefaultTableModel m = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == 0; }
            @Override public Class<?> getColumnClass(int c) {
                return c == 0 ? Boolean.class : c == 2 ? Integer.class : c == 3 ? Long.class : c >= 8 ? BigDecimal.class : String.class;
            }
        };
        for (Object[] l : linhas) m.addRow(l);
        JTable t = new JTable(m);
        t.setRowHeight(22);
        t.setAutoCreateRowSorter(true);
        int[] larg = {55, 75, 65, 85, 260, 260, 85, 230, 70, 70};
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        t.setDefaultRenderer(String.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(tb, v, sel, f, r, c);
                if (!sel) {
                    String acao = String.valueOf(tb.getValueAt(r, 1));
                    comp.setForeground("REATIVAR".equals(acao) ? new Color(0, 110, 0) : new Color(170, 0, 0));
                }
                return comp;
            }
        });

        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Conferir ativo/inativo pelo contábil C", Dialog.ModalityType.APPLICATION_MODAL);
        JLabel info = new JLabel("<html>" + resumoHtml + "<br>Confira a lista e desmarque o que NÃO deve mudar. "
                + "<b>Só o ativo/inativo muda</b>: preço, custo, estoque e descrição ficam como estão.</html>");
        info.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        JButton btnConfirmar = new JButton();
        btnConfirmar.setFont(btnConfirmar.getFont().deriveFont(Font.BOLD, 13f));
        Runnable contar = () -> {
            int n = 0;
            for (int i = 0; i < m.getRowCount(); i++) if (Boolean.TRUE.equals(m.getValueAt(i, 0))) n++;
            btnConfirmar.setText("Aplicar (" + n + ")");
            btnConfirmar.setEnabled(n > 0);
        };
        m.addTableModelListener(e -> contar.run());
        contar.run();
        JButton btnTodos = new JButton("Marcar todos");
        JButton btnNenhum = new JButton("Desmarcar todos");
        JButton btnCancelar = new JButton("Cancelar");
        btnTodos.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.TRUE, i, 0); });
        btnNenhum.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.FALSE, i, 0); });
        btnCancelar.addActionListener(e -> d.dispose());
        btnConfirmar.addActionListener(e -> {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            Map<Integer, Boolean> mudar = new LinkedHashMap<>();
            int ina = 0, rea = 0;
            for (int i = 0; i < m.getRowCount(); i++) {
                if (!Boolean.TRUE.equals(m.getValueAt(i, 0))) continue;
                boolean reativar = "REATIVAR".equals(m.getValueAt(i, 1));
                mudar.put((Integer) m.getValueAt(i, 2), reativar);
                if (reativar) rea++; else ina++;
            }
            if (JOptionPane.showConfirmDialog(d, "Inativar " + ina + " e reativar " + rea + " produto(s) no MySQL '" + destino + "'?\n"
                    + "Preço, custo e estoque NÃO mudam.", "Confirmar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            d.dispose();
            gravarAtivos(mudar, destino, credenciais);
        });
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        botoes.add(btnTodos);
        botoes.add(btnNenhum);
        botoes.add(Box.createHorizontalStrut(20));
        botoes.add(btnCancelar);
        botoes.add(btnConfirmar);

        d.setLayout(new BorderLayout());
        d.add(info, BorderLayout.NORTH);
        d.add(new JScrollPane(t), BorderLayout.CENTER);
        d.add(botoes, BorderLayout.SOUTH);
        d.setSize(1300, 650);
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    /** Grava SÓ produtos.ativo (true = reativar, false = inativar) nos controles escolhidos, numa transacao. */
    private void gravarAtivos(Map<Integer, Boolean> mudar, String destino, String[] credenciais) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<int[], Void>() {
            String backup = "";
            @Override protected int[] doInBackground() throws Exception {
                // backup do MySQL antes de mudar (para voltar pela tela Restaurar Backup, se precisar)
                backup = RotinaSaida.fazerBackupAgora("ANTES_CONFERIR_ATIVOS");
                int[] n = new int[2];
                try (Connection my = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2]);
                     PreparedStatement ps = my.prepareStatement("UPDATE `" + destino + "` SET ativo = ? WHERE controle = ?")) {
                    my.setAutoCommit(false);
                    try {
                        for (Map.Entry<Integer, Boolean> e : mudar.entrySet()) {
                            ps.setInt(1, e.getValue() ? 1 : 0);
                            ps.setInt(2, e.getKey());
                            if (ps.executeUpdate() > 0) n[e.getValue() ? 1 : 0]++;
                        }
                        my.commit();
                    } catch (Exception ex) {
                        my.rollback();
                        throw ex;
                    }
                }
                return n;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int[] n = get();
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Pronto: " + n[0] + " produto(s) INATIVADO(S) e " + n[1]
                            + " REATIVADO(S) no MySQL.\nPreço, custo e estoque não foram alterados.\n"
                            + "Backup feito antes: " + backup + "\n"
                            + "Feche e abra a tela de vendas para atualizar a lista de produtos.", "Conferir ativo/inativo", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this, "Erro ao gravar (nada foi alterado): " + c.getMessage(),
                            "Conferir ativo/inativo", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // 3B. ATUALIZAR O NCM DOS PRODUTOS QUE JÁ EXISTEM NO MYSQL
    /**
     * Procura cada produto da grid no MySQL e grava o NCM:
     *   1º pelo código (produtos.codigo_produto = produto)
     *   2º pelo EAN   (produtos.ean = ean13)
     *   3º pela descrição exata (produtos.descricao = descricao)
     * Não insere produtos. Por padrão só preenche quem está SEM NCM.
     */
    private void atualizarNcmNoMySQL() {
        if (tableModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Carregue os dados do MSSQL primeiro.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (table.isEditing()) table.getCellEditor().stopCellEditing();

        Object[] opcoes = {"Só produtos SEM NCM (recomendado)", "Todos (substitui o NCM existente)", "Cancelar"};
        int op = JOptionPane.showOptionDialog(this,
                "Atualizar o NCM de quais produtos do MySQL?",
                "Atualizar NCM", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opcoes, opcoes[0]);
        if (op != 0 && op != 1) return;
        final boolean somenteVazios = (op == 0);

        // Copia os dados da grid (a gravação roda em segundo plano)
        final java.util.List<String[]> linhas = new java.util.ArrayList<>();
        int semNcmNaOrigem = 0;
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            String ncm = somenteNumeros(tableModel.getValueAt(i, 14));
            if (!ncmValido(ncm)) { semNcmNaOrigem++; continue; }
            linhas.add(new String[]{
                    somenteNumeros(tableModel.getValueAt(i, 1)),                       // codigo
                    somenteNumeros(tableModel.getValueAt(i, 7)),                       // ean
                    parseString(tableModel.getValueAt(i, 2)),                          // descricao
                    ncm});
        }
        final int semNcmOrigem = semNcmNaOrigem;
        final String destino = destinoMySQL();
        if (destino == null) return;
        final String[] credenciais = obterParametrosXML();
        final String filtro = somenteVazios ? " AND (ncm IS NULL OR TRIM(ncm) = '')" : "";

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Map<String, Integer>, Void>() {
            @Override
            protected Map<String, Integer> doInBackground() throws Exception {
                Map<String, Integer> r = new LinkedHashMap<>();
                r.put("codigo", 0); r.put("ean", 0); r.put("descricao", 0); r.put("naoEncontrado", 0);

                try (Connection conn = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2]);
                     PreparedStatement porCodigo = conn.prepareStatement(
                             "UPDATE `" + destino + "` SET ncm = ? WHERE codigo_produto = ?" + filtro);
                     PreparedStatement porEan = conn.prepareStatement(
                             "UPDATE `" + destino + "` SET ncm = ? WHERE ean = ?" + filtro);
                     PreparedStatement porDescricao = conn.prepareStatement(
                             "UPDATE `" + destino + "` SET ncm = ? WHERE UPPER(TRIM(descricao)) = UPPER(TRIM(?))" + filtro)) {

                    conn.setAutoCommit(false);
                    for (String[] l : linhas) {
                        String codigo = l[0], ean = l[1], descricao = l[2], ncm = l[3];
                        int n = 0;
                        if (!codigo.isEmpty()) {
                            porCodigo.setString(1, ncm);
                            porCodigo.setLong(2, Long.parseLong(codigo));
                            n = porCodigo.executeUpdate();
                            if (n > 0) { r.put("codigo", r.get("codigo") + n); continue; }
                        }
                        if (ean.length() == 8 || ean.length() == 12 || ean.length() == 13 || ean.length() == 14) {
                            porEan.setString(1, ncm);
                            porEan.setString(2, ean);
                            n = porEan.executeUpdate();
                            if (n > 0) { r.put("ean", r.get("ean") + n); continue; }
                        }
                        if (descricao != null && !descricao.isEmpty()) {
                            porDescricao.setString(1, ncm);
                            porDescricao.setString(2, descricao);
                            n = porDescricao.executeUpdate();
                            if (n > 0) { r.put("descricao", r.get("descricao") + n); continue; }
                        }
                        r.put("naoEncontrado", r.get("naoEncontrado") + 1);
                    }
                    conn.commit();

                    // Quantos continuam sem NCM no MySQL
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT COUNT(*) FROM `" + destino + "` WHERE ncm IS NULL OR TRIM(ncm) = ''");
                         ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        r.put("restantes", rs.getInt(1));
                    }
                }
                return r;
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    Map<String, Integer> r = get();
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this,
                            "NCM atualizado no MySQL (nenhum produto foi inserido):\n\n"
                                    + "• Pelo código do produto: " + r.get("codigo") + "\n"
                                    + "• Pelo EAN: " + r.get("ean") + "\n"
                                    + "• Pela descrição: " + r.get("descricao") + "\n"
                                    + "• Não encontrados no MySQL (ou já tinham NCM): " + r.get("naoEncontrado") + "\n"
                                    + "• Sem NCM válido no MSSQL (ignorados): " + semNcmOrigem + "\n\n"
                                    + "Produtos que continuam SEM NCM no MySQL: " + r.get("restantes"),
                            "Atualizar NCM", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(ConsultaProdutosMSSQL.this,
                            "Erro ao atualizar NCM (nada foi gravado): " + c.getMessage(),
                            "Erro MySQL", JOptionPane.ERROR_MESSAGE);
                    c.printStackTrace();
                }
            }
        }.execute();
    }

    // 4. LER CONFIGURAÇÕES DE CONEXÃO DO configuracao.xml
    private String[] obterParametrosXML() {
        // MySQL do sistema: configuracao.xml localizado por util.Conexao (mesmos parametros extras de antes)
        String url = util.Conexao.getUrl() + "&useUnicode=true&characterEncoding=UTF-8&sessionVariables=sql_mode=''";
        return new String[]{url, util.Conexao.getUsuario(), util.Conexao.getSenha()};
    }

    // 5. FUNÇÕES AUXILIARES DE TRATAMENTO E FORMATAÇÃO
    private String parseString(Object val) {
        return val != null ? val.toString().trim() : null;
    }

    private Long parseLong(Object val) {
        if (val == null || val.toString().trim().isEmpty()) return null;
        try {
            return Long.parseLong(val.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private BigDecimal parseBigDecimal(Object val) {
        if (val == null || val.toString().trim().isEmpty()) return BigDecimal.ZERO;
        try {
            if (val instanceof BigDecimal) return (BigDecimal) val;
            if (val instanceof Number) return new BigDecimal(val.toString());
            String str = val.toString().trim().replace("R$", "").replace(" ", "");
            // "1.234,56" (formato brasileiro) -> "1234.56"; "12,50" -> "12.50"
            if (str.contains(",")) str = str.replace(".", "").replace(",", ".");
            return new BigDecimal(str);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private String somenteNumeros(Object val) {
        return val == null ? "" : val.toString().replaceAll("[^0-9]", "");
    }

    /** NCM válido: 8 números, diferente de 00000000 e 99999999. */
    private boolean ncmValido(String ncm) {
        return ncm != null && ncm.matches("\\d{8}") && !ncm.equals("00000000") && !ncm.equals("99999999");
    }

    private String truncar(String valor, int max) {
        if (valor == null || valor.trim().isEmpty()) return null;
        return valor.length() > max ? valor.substring(0, max) : valor;
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ConsultaProdutosMSSQL().setVisible(true));
    }
}