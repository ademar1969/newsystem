package visao;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;
import estoque.TabelasEstoque;
import estoque.VendaEquipamentoSync;
import util.Conexao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * CONSULTA DE EQUIPAMENTOS (chopeiras, barris, freezers...) - somente consulta.
 *
 *  - Pesquisa por descrição, código, identificação da unidade ou nome do cliente.
 *  - Mostra, por equipamento: total de unidades, DISPONÍVEIS e COM CLIENTE.
 *  - Embaixo, as unidades do equipamento selecionado (verde = disponível, vermelho = com cliente).
 *  - Botão / duplo clique abre o Controle de Equipamentos para enviar ou devolver.
 *
 * Abrir pelo menu:
 *     ConsultaEquipamentos.abrir(this, usuarioLogado());
 */
public class ConsultaEquipamentos extends JFrame {

    private static final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    private static final Color SAP_BLUE_HEADER = new Color(24, 76, 120);
    private static final Color SAP_BG_LIGHT = new Color(245, 247, 250);
    private static final Color VERDE = new Color(198, 239, 206);
    private static final Color VERDE_TXT = new Color(0, 110, 30);
    private static final Color VERMELHO = new Color(255, 199, 206);
    private static final Color VERMELHO_TXT = new Color(170, 0, 0);
    private static final Color AMARELO = new Color(255, 235, 156);
    private static final Font FONT_LABEL = new Font("SansSerif", Font.BOLD, 14);
    private static final Font FONT_FIELD = new Font("SansSerif", Font.PLAIN, 14);
    private static final SimpleDateFormat FMT_DATA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private static ConsultaEquipamentos aberta; // evita abrir duas vezes

    private final String usuario;
    private final EquipamentoRepository repo;
    private final JTextField txtPesquisa = new JTextField(30);
    private final ModeloResumo modeloResumo = new ModeloResumo();
    private final JTable tabResumo = new JTable(modeloResumo);
    private final ModeloUnidades modeloUnidades = new ModeloUnidades();
    private final JTable tabUnidades = new JTable(modeloUnidades);
    private final JLabel lblTotais = new JLabel(" ");
    private final JLabel lblUnidades = new JLabel(" ");
    private final JLabel lblPendencias = new JLabel(" ");

    /** Abre a consulta (ou traz para frente se já estiver aberta). */
    public static void abrir(Component origem, String usuario) {
        if (aberta != null && aberta.isDisplayable()) {
            aberta.setExtendedState(JFrame.NORMAL);
            aberta.toFront();
            aberta.atualizar(true);
            return;
        }
        aberta = new ConsultaEquipamentos(usuario);
        aberta.setLocationRelativeTo(origem);
        aberta.setVisible(true);
    }

    public ConsultaEquipamentos(String usuario) {
        this.usuario = usuario;
        this.repo = new EquipamentoRepository(usuario);

        setTitle("AGGM SD - Consulta de Equipamentos (Chopeiras / Comodato)");
        setSize(1200, 720);
        setMinimumSize(new Dimension(950, 560));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());

        add(criarTopo(), BorderLayout.NORTH);

        JPanel centro = new JPanel(new BorderLayout(5, 5));
        centro.setBackground(SAP_BG_LIGHT);
        centro.setBorder(new EmptyBorder(6, 8, 6, 8));
        centro.add(criarPesquisa(), BorderLayout.NORTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, criarPainelResumo(), criarPainelUnidades());
        split.setResizeWeight(0.45);
        split.setBorder(null);
        centro.add(split, BorderLayout.CENTER);
        add(centro, BorderLayout.CENTER);
        add(criarRodape(), BorderLayout.SOUTH);

        configurarAtalhos();
        atualizar(true);

        // Ao voltar para esta aba (ou janela), recarrega: pega produtos recém-cadastrados e vendas novas
        getRootPane().addHierarchyListener(new java.awt.event.HierarchyListener() {
            private boolean primeiraVez = true;
            @Override public void hierarchyChanged(java.awt.event.HierarchyEvent e) {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) return;
                if (!getRootPane().isShowing()) return;
                if (primeiraVez) { primeiraVez = false; return; }
                SwingUtilities.invokeLater(() -> atualizar(true));
            }
        });
        SwingUtilities.invokeLater(txtPesquisa::requestFocusInWindow);
    }

    // =========================================================================
    // TELA
    // =========================================================================
    private JPanel criarTopo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BLUE_DARK);
        p.setPreferredSize(new Dimension(800, 45));
        p.setBorder(new EmptyBorder(8, 15, 8, 15));
        JLabel titulo = new JLabel("CONSULTA DE EQUIPAMENTOS  -  CHOPEIRAS / COMODATO");
        titulo.setFont(new Font("SansSerif", Font.BOLD, 16));
        titulo.setForeground(Color.WHITE);
        JLabel legenda = new JLabel("Verde = disponível   |   Vermelho = com cliente");
        legenda.setFont(new Font("SansSerif", Font.ITALIC, 12));
        legenda.setForeground(Color.LIGHT_GRAY);
        p.add(titulo, BorderLayout.WEST);
        p.add(legenda, BorderLayout.EAST);
        return p;
    }

    private JPanel criarPesquisa() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BG_LIGHT);
        p.setBorder(borda(" PESQUISA "));

        JPanel linha = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        linha.setBackground(SAP_BG_LIGHT);
        JLabel l = new JLabel("Pesquisar:");
        l.setFont(FONT_LABEL);
        txtPesquisa.setFont(FONT_FIELD);
        txtPesquisa.setToolTipText("Descrição (ex.: CHOPEIRA), código do produto, identificação da unidade ou nome do cliente");
        JButton btnPesquisar = botao("Pesquisar (Enter)", SAP_BLUE_HEADER);
        JButton btnLimpar = botao("Limpar", Color.GRAY);
        linha.add(l);
        linha.add(txtPesquisa);
        linha.add(btnPesquisar);
        linha.add(btnLimpar);
        JLabel dica = new JLabel("  descrição, cód. produto, identificação (942557-001) ou cliente");
        dica.setForeground(Color.DARK_GRAY);
        linha.add(dica);

        txtPesquisa.addActionListener(e -> atualizar(false));
        btnPesquisar.addActionListener(e -> atualizar(false));
        btnLimpar.addActionListener(e -> { txtPesquisa.setText(""); atualizar(false); });

        JPanel totais = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 2));
        totais.setBackground(SAP_BG_LIGHT);
        lblTotais.setFont(new Font("SansSerif", Font.BOLD, 15));
        totais.add(lblTotais);
        lblPendencias.setFont(new Font("SansSerif", Font.BOLD, 13));
        lblPendencias.setForeground(new Color(200, 100, 0));
        totais.add(lblPendencias);

        p.add(linha, BorderLayout.NORTH);
        p.add(totais, BorderLayout.SOUTH);
        return p;
    }

    private JPanel criarPainelResumo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BG_LIGHT);
        p.setBorder(borda(" EQUIPAMENTOS (total por produto) "));

        tabResumo.setFont(new Font("SansSerif", Font.PLAIN, 14));
        tabResumo.setRowHeight(28);
        tabResumo.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        tabResumo.getTableHeader().setReorderingAllowed(false);
        tabResumo.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabResumo.setDefaultRenderer(Object.class, new RenderResumo());
        int[] larg = {90, 420, 80, 110, 110, 260};
        for (int i = 0; i < larg.length; i++) tabResumo.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

        tabResumo.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) carregarUnidadesSelecionado();
        });
        tabResumo.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) abrirControle();
            }
        });
        p.add(new JScrollPane(tabResumo), BorderLayout.CENTER);
        return p;
    }

    private JPanel criarPainelUnidades() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(SAP_BG_LIGHT);
        p.setBorder(borda(" UNIDADES DO EQUIPAMENTO SELECIONADO "));

        tabUnidades.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tabUnidades.setRowHeight(26);
        tabUnidades.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        tabUnidades.getTableHeader().setReorderingAllowed(false);
        tabUnidades.setDefaultRenderer(Object.class, new RenderUnidade());
        int[] larg = {110, 130, 320, 140, 60, 110, 250};
        for (int i = 0; i < larg.length; i++) tabUnidades.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tabUnidades.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) abrirControle();
            }
        });

        lblUnidades.setFont(FONT_LABEL);
        lblUnidades.setBorder(new EmptyBorder(2, 4, 2, 4));
        p.add(lblUnidades, BorderLayout.NORTH);
        p.add(new JScrollPane(tabUnidades), BorderLayout.CENTER);
        return p;
    }

    private JPanel criarRodape() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        p.setBackground(SAP_BG_LIGHT);
        JButton btnAtualizar = botao("Atualizar (F5)", SAP_BLUE_HEADER);
        JButton btnControle = botao("Abrir Controle de Equipamentos (F6)", new Color(180, 40, 40));
        JButton btnFechar = botao("Fechar (Esc)", Color.GRAY);
        btnAtualizar.addActionListener(e -> atualizar(true));
        btnControle.addActionListener(e -> abrirControle());
        btnFechar.addActionListener(e -> dispose());
        p.add(btnAtualizar);
        p.add(btnControle);
        p.add(btnFechar);
        return p;
    }

    private void configurarAtalhos() {
        JRootPane raiz = getRootPane();
        atalho(raiz, KeyEvent.VK_F5, "atualizar", () -> atualizar(true));
        atalho(raiz, KeyEvent.VK_F6, "controle", this::abrirControle);
        atalho(raiz, KeyEvent.VK_ESCAPE, "fechar", this::dispose);
    }

    private static void atalho(JComponent comp, int tecla, String nome, Runnable acao) {
        comp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), nome);
        comp.getActionMap().put(nome, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { acao.run(); }
        });
    }

    // =========================================================================
    // DADOS
    // =========================================================================
    private static class LinhaResumo {
        int controle;
        String codigoProduto;
        String descricao;
        int total, disponiveis, comCliente;
        String localizacao;
    }

    /**
     * @param lerVendas true = processa antes as vendas do PDV (chopeira vendida vira "com cliente")
     */
    private void atualizar(boolean lerVendas) {
        if (lerVendas) {
            VendaEquipamentoSync.Resultado r = new VendaEquipamentoSync(usuario).sincronizar();
            lblPendencias.setText(r.pendencias.isEmpty() ? " "
                    : "⚠ " + r.pendencias.size() + " venda(s) aguardando unidade disponível");
            lblPendencias.setToolTipText(r.pendencias.isEmpty() ? null : "<html>" + String.join("<br>", r.pendencias) + "</html>");
        }

        Integer controleSelecionado = controleSelecionado();
        try {
            List<LinhaResumo> linhas = carregarResumo(txtPesquisa.getText().trim());
            modeloResumo.setDados(linhas);

            int total = 0, disp = 0, cli = 0;
            for (LinhaResumo l : linhas) { total += l.total; disp += l.disponiveis; cli += l.comCliente; }
            lblTotais.setText("<html>Equipamentos: <b>" + linhas.size() + "</b> &nbsp;&nbsp; Unidades: <b>" + total
                    + "</b> &nbsp;&nbsp; <font color='#006E1E'>● Disponíveis: <b>" + disp + "</b></font>"
                    + " &nbsp;&nbsp; <font color='#AA0000'>● Com cliente: <b>" + cli + "</b></font></html>");

            // mantém a seleção; se não houver, seleciona a primeira linha
            int linhaSel = linhas.isEmpty() ? -1 : 0;
            if (controleSelecionado != null) {
                for (int i = 0; i < linhas.size(); i++) {
                    if (linhas.get(i).controle == controleSelecionado) { linhaSel = i; break; }
                }
            }
            if (linhaSel >= 0) tabResumo.setRowSelectionInterval(linhaSel, linhaSel);
            else carregarUnidadesSelecionado();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Erro ao pesquisar equipamentos:\n" + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private List<LinhaResumo> carregarResumo(String filtro) throws Exception {
        StringBuilder sql = new StringBuilder(
                "SELECT p.controle, MAX(p.codigo_produto) AS codigo_produto, p.descricao, " +
                "  COUNT(u.id) AS total, " +
                "  COALESCE(SUM(CASE WHEN u.status='DISPONIVEL' THEN 1 ELSE 0 END),0) AS disp, " +
                "  COALESCE(SUM(CASE WHEN u.status='EM_CLIENTE' THEN 1 ELSE 0 END),0) AS cli, " +
                "  MAX(c.armazem) AS armazem, MAX(c.corredor) AS corredor, " +
                "  MAX(c.prateleira) AS prateleira, MAX(c.posicao) AS posicao " +
                "FROM produtos p " +
                "LEFT JOIN produto_complemento c ON c.controle = p.controle " +
                "LEFT JOIN equipamento_unidade u ON u.controle = p.controle AND u.status <> 'DEVOLVIDO' " +
                "WHERE (c.controla_unidades = 1 OR u.id IS NOT NULL) ");
        List<String> params = new ArrayList<>();
        if (!filtro.isEmpty()) {
            sql.append("AND (p.descricao LIKE ? OR CAST(p.controle AS CHAR) = ? OR CAST(p.codigo_produto AS CHAR) = ? " +
                    "OR p.controle IN (SELECT controle FROM equipamento_unidade " +
                    "                  WHERE identificacao LIKE ? OR cliente_nome LIKE ?)) ");
            params.add("%" + filtro + "%");
            params.add(filtro);
            params.add(filtro);
            params.add("%" + filtro + "%");
            params.add("%" + filtro + "%");
        }
        sql.append("GROUP BY p.controle, p.descricao ORDER BY p.descricao");

        List<LinhaResumo> lista = new ArrayList<>();
        try (Connection c = Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) ps.setString(i + 1, params.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        LinhaResumo l = new LinhaResumo();
                        l.controle = rs.getInt("controle");
                        l.descricao = rs.getString("descricao");
                        l.codigoProduto = rs.getString("codigo_produto");
                        l.total = rs.getInt("total");
                        l.disponiveis = rs.getInt("disp");
                        l.comCliente = rs.getInt("cli");
                        l.localizacao = montarLocal(rs.getString("armazem"), rs.getString("corredor"),
                                rs.getString("prateleira"), rs.getString("posicao"));
                        lista.add(l);
                    }
                }
            }
        }
        return lista;
    }

    private void carregarUnidadesSelecionado() {
        Integer controle = controleSelecionado();
        if (controle == null) {
            modeloUnidades.setDados(new ArrayList<>());
            lblUnidades.setText("Selecione um equipamento na lista acima.");
            return;
        }
        try {
            List<Unidade> unidades = repo.listar(controle, null, null);

            // se a pesquisa for por cliente/identificação, mostra primeiro as unidades que batem
            String f = txtPesquisa.getText().trim().toUpperCase();
            if (!f.isEmpty()) {
                unidades.sort((a, b) -> Boolean.compare(bate(b, f), bate(a, f)));
            }
            modeloUnidades.setDados(unidades);

            LinhaResumo l = modeloResumo.get(tabResumo.getSelectedRow());
            if (unidades.isEmpty()) {
                lblUnidades.setForeground(new Color(200, 100, 0));
                lblUnidades.setText(nvlCod(l) + l.descricao
                        + ":  nenhuma unidade cadastrada (abra o Controle de Equipamentos → Nova Unidade)");
            } else {
                lblUnidades.setForeground(Color.BLACK);
                lblUnidades.setText("<html>" + nvlCod(l) + l.descricao + ": &nbsp; <b>" + l.total
                        + "</b> unidade(s) &nbsp; <font color='#006E1E'>● " + l.disponiveis + " disponível(is)</font>"
                        + " &nbsp; <font color='#AA0000'>● " + l.comCliente + " com cliente</font></html>");
            }
        } catch (Exception e) {
            lblUnidades.setText("Erro ao carregar unidades: " + e.getMessage());
        }
    }

    private static String nvlCod(LinhaResumo l) {
        return (l.codigoProduto == null || l.codigoProduto.isEmpty()) ? "" : "Cód. " + l.codigoProduto + " - ";
    }

    private static boolean bate(Unidade u, String f) {
        return (u.identificacao != null && u.identificacao.toUpperCase().contains(f))
                || (u.clienteNome != null && u.clienteNome.toUpperCase().contains(f));
    }

    private Integer controleSelecionado() {
        int linha = tabResumo.getSelectedRow();
        return linha < 0 || linha >= modeloResumo.getRowCount() ? null : modeloResumo.get(linha).controle;
    }

    private void abrirControle() {
        ModuloEquipamentos tela = new ModuloEquipamentos(usuario, controleSelecionado());
        tela.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { atualizar(false); }
        });
        tela.setLocationRelativeTo(this);
        tela.setVisible(true);
    }

    // =========================================================================
    // GRIDS
    // =========================================================================
    private static class ModeloResumo extends AbstractTableModel {
        private static final String[] COLS = {"Cód. Produto", "Descrição", "Total", "Disponíveis", "Com cliente", "Localização"};
        private List<LinhaResumo> dados = new ArrayList<>();

        void setDados(List<LinhaResumo> d) { dados = d; fireTableDataChanged(); }
        LinhaResumo get(int i) { return dados.get(i); }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            LinhaResumo l = dados.get(r);
            switch (c) {
                case 0: return l.codigoProduto == null ? "" : l.codigoProduto;
                case 1: return l.descricao;
                case 2: return l.total;
                case 3: return l.disponiveis;
                case 4: return l.comCliente;
                case 5: return l.localizacao;
                default: return "";
            }
        }
    }

    private class RenderResumo extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco,
                                                                 int linha, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, linha, col);
            LinhaResumo l = modeloResumo.get(linha);
            setHorizontalAlignment(col >= 2 && col <= 4 || col == 0 ? SwingConstants.CENTER : SwingConstants.LEFT);
            setFont(getFont().deriveFont(col >= 2 && col <= 4 ? Font.BOLD : Font.PLAIN));
            if (!sel) {
                c.setForeground(Color.BLACK);
                if (col == 3) { c.setBackground(l.disponiveis > 0 ? VERDE : Color.WHITE); c.setForeground(VERDE_TXT); }
                else if (col == 4) { c.setBackground(l.comCliente > 0 ? VERMELHO : Color.WHITE); c.setForeground(VERMELHO_TXT); }
                else if (l.total == 0) c.setBackground(AMARELO);           // sem unidade cadastrada
                else if (l.disponiveis == 0) c.setBackground(new Color(255, 228, 232)); // todas locadas
                else c.setBackground(Color.WHITE);
            }
            return c;
        }
    }

    private static class ModeloUnidades extends AbstractTableModel {
        private static final String[] COLS = {"Situação", "Identificação", "Cliente", "Saída", "Dias", "Pedido", "Observação"};
        private List<Unidade> dados = new ArrayList<>();

        void setDados(List<Unidade> d) { dados = d; fireTableDataChanged(); }
        Unidade get(int i) { return dados.get(i); }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            Unidade u = dados.get(r);
            switch (c) {
                case 0: return u.situacaoTexto();
                case 1: return u.identificacao;
                case 2: return u.noFornecedor() ? "FÁBRICA: " + (u.fornecedorNome == null ? "" : u.fornecedorNome) : (u.clienteNome == null ? "" : u.clienteNome);
                case 3: { java.sql.Timestamp d = u.noFornecedor() ? u.dataFornecedor : u.dataSaida; return d == null ? "" : FMT_DATA.format(d); }
                case 4: { java.sql.Timestamp d = u.noFornecedor() ? u.dataFornecedor : u.dataSaida; if (d == null) return "";
                        return TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - d.getTime()); }
                case 5: return u.pedido == null ? "" : u.pedido;
                case 6: return u.obs == null ? "" : u.obs;
                default: return "";
            }
        }
    }

    private class RenderUnidade extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco,
                                                                 int linha, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, linha, col);
            boolean disp = modeloUnidades.get(linha).disponivel();
            if (!sel) {
                boolean fab = modeloUnidades.get(linha).noFornecedor();
                c.setBackground(fab ? new Color(204, 224, 255) : disp ? VERDE : VERMELHO);
                c.setForeground(col == 0 ? (disp ? VERDE_TXT : VERMELHO_TXT) : Color.BLACK);
            }
            setFont(getFont().deriveFont(col == 0 ? Font.BOLD : Font.PLAIN));
            setHorizontalAlignment(col == 4 ? SwingConstants.CENTER : SwingConstants.LEFT);
            return c;
        }
    }

    // =========================================================================
    // UTILITÁRIOS
    // =========================================================================
    private static String montarLocal(String arm, String corr, String prat, String pos) {
        StringBuilder sb = new StringBuilder();
        if (arm != null && !arm.isEmpty()) sb.append("Arm ").append(arm);
        if (corr != null && !corr.isEmpty()) sb.append(sb.length() > 0 ? " / " : "").append("Corr ").append(corr);
        if (prat != null && !prat.isEmpty()) sb.append(sb.length() > 0 ? " / " : "").append("Prat ").append(prat);
        if (pos != null && !pos.isEmpty()) sb.append(sb.length() > 0 ? " / " : "").append("Pos ").append(pos);
        return sb.toString();
    }

    private static TitledBorder borda(String titulo) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(SAP_BLUE_HEADER, 2), titulo,
                TitledBorder.LEFT, TitledBorder.TOP, new Font("SansSerif", Font.BOLD, 13), SAP_BLUE_HEADER);
    }

    private static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        return b;
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            ConsultaEquipamentos.abrir(null, "ADMIN_TESTE");
        });
    }
}
