package estoque;

import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  MARCAR PRODUTOS CONTROLADOS EM LOTE (chopeiras, barris, freezers...)
 * ============================================================================
 *  Em vez de abrir produto por produto e marcar "Controlar por unidade":
 *   1. pesquisa pela descrição (ex.: CHOPEIRA;CHOPERIA - vários termos separados por ";")
 *   2. marca os produtos na lista (ou "Marcar todos")
 *   3. "Tornar CONTROLADOS": marca todos de uma vez e, se escolhido, já cria as
 *      unidades que faltam conforme o estoque atual (identificação automática
 *      CONTROLE-001, CONTROLE-002...; dá para renomear depois no Controle de Equipamentos).
 *  Também desfaz ("Tirar o controle"), desde que nenhuma unidade esteja com cliente.
 * ============================================================================
 */
public class MarcarControladosLote extends JDialog {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(170, 30, 30);

    private final String usuario;
    private final JTextField txtTermos = new JTextField("CHOPEIRA;CHOPERIA", 20);
    private final JCheckBox chkSoNaoControlados = new JCheckBox("Só os que ainda NÃO são controlados", false);
    private final JCheckBox chkCriarUnidades = new JCheckBox(
            "Criar as unidades que faltam conforme o estoque atual (identificação automática)", true);
    private final JLabel lblStatus = new JLabel(" ");

    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"✓", "Controle", "Cód. Produto", "Descrição", "Estoque", "Controlado?", "Unidades", "Com cliente"}, 0) {
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0; }
    };
    private final JTable tabela = new JTable(modelo);

    public MarcarControladosLote(Window dono, String usuario) {
        super(dono, "Marcar produtos CONTROLADOS em lote", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        montar();
        Rectangle util = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1050, util.width), Math.min(600, util.height));
        setLocationRelativeTo(dono);
        SwingUtilities.invokeLater(this::pesquisar);
    }

    public static void abrir(Component pai, String usuario) {
        Window w = pai instanceof Window ? (Window) pai : (pai == null ? null : SwingUtilities.getWindowAncestor(pai));
        new MarcarControladosLote(w, usuario).setVisible(true);
    }

    private void montar() {
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel filtro = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtro.setBorder(new TitledBorder(" Pesquisar produtos pela descrição "));
        filtro.add(new JLabel("Descrição contém (separe com ;):"));
        filtro.add(txtTermos);
        filtro.add(chkSoNaoControlados);
        JButton btnPesq = new JButton("Pesquisar");
        filtro.add(btnPesq);
        btnPesq.addActionListener(e -> pesquisar());
        txtTermos.addActionListener(e -> pesquisar());
        chkSoNaoControlados.addActionListener(e -> pesquisar());

        tabela.setRowHeight(22);
        int[] larg = {30, 70, 110, 420, 70, 90, 75, 85};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tabela.setDefaultRenderer(Object.class, new Render());
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(new TitledBorder(" Marque os produtos que serão controlados por unidade (comodato) "));

        JPanel acoes = new JPanel(new BorderLayout(6, 4));
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton bTodos = new JButton("Marcar todos");
        JButton bNenhum = new JButton("Desmarcar todos");
        bTodos.addActionListener(e -> marcarTodos(true));
        bNenhum.addActionListener(e -> marcarTodos(false));
        esq.add(bTodos);
        esq.add(bNenhum);
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JButton bTirar = new JButton("Tirar o controle");
        JButton bAplicar = new JButton("Tornar CONTROLADOS");
        bAplicar.setBackground(VERDE);
        bAplicar.setForeground(Color.WHITE);
        bAplicar.setFont(bAplicar.getFont().deriveFont(Font.BOLD, 13f));
        JButton bFechar = new JButton("Fechar");
        bTirar.addActionListener(e -> tirarControle());
        bAplicar.addActionListener(e -> tornarControlados());
        bFechar.addActionListener(e -> dispose());
        dir.add(bTirar);
        dir.add(bAplicar);
        dir.add(bFechar);
        lblStatus.setFont(lblStatus.getFont().deriveFont(Font.BOLD));
        lblStatus.setBorder(new EmptyBorder(0, 6, 0, 0));
        JPanel topoAcoes = new JPanel(new GridLayout(2, 1));
        topoAcoes.add(lblStatus);
        chkCriarUnidades.setFont(chkCriarUnidades.getFont().deriveFont(Font.BOLD));
        topoAcoes.add(chkCriarUnidades);
        acoes.add(topoAcoes, BorderLayout.NORTH);
        acoes.add(esq, BorderLayout.CENTER);
        acoes.add(dir, BorderLayout.EAST);

        raiz.add(filtro, BorderLayout.NORTH);
        raiz.add(sp, BorderLayout.CENTER);
        raiz.add(acoes, BorderLayout.SOUTH);
        setContentPane(raiz);
    }

    // ------------------------------------------------------------------ pesquisa
    private void pesquisar() {
        List<String> termos = new ArrayList<>();
        for (String t : txtTermos.getText().split(";")) if (!t.trim().isEmpty()) termos.add(t.trim().toUpperCase(Locale.ROOT));
        if (termos.isEmpty()) { aviso("Digite pelo menos um termo (ex.: CHOPEIRA)."); return; }
        modelo.setRowCount(0);
        try (Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            String saldo = Kardex.colunaSaldo(c);
            StringBuilder where = new StringBuilder();
            for (int i = 0; i < termos.size(); i++) where.append(i == 0 ? "" : " OR ").append("UPPER(p.descricao) LIKE ?");
            String sql = "SELECT p.controle, p.codigo_produto, p.descricao, COALESCE(p." + saldo + ",0) AS saldo, "
                    + " COALESCE(pc.controla_unidades,0) AS ctrl, "
                    + " (SELECT COUNT(*) FROM equipamento_unidade u WHERE u.controle = p.controle) AS unid, "
                    + " (SELECT COUNT(*) FROM equipamento_unidade u WHERE u.controle = p.controle AND u.status = 'EM_CLIENTE') AS cli "
                    + "FROM produtos p LEFT JOIN produto_complemento pc ON pc.controle = p.controle "
                    + "WHERE (" + where + ")"
                    + (chkSoNaoControlados.isSelected() ? " AND COALESCE(pc.controla_unidades,0) = 0" : "")
                    + " ORDER BY p.descricao";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (int i = 0; i < termos.size(); i++) ps.setString(i + 1, "%" + termos.get(i) + "%");
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        boolean ctrl = rs.getInt("ctrl") == 1;
                        modelo.addRow(new Object[]{!ctrl, rs.getInt("controle"), nv(rs.getString("codigo_produto")),
                                nv(rs.getString("descricao")), fmt(rs.getDouble("saldo")), ctrl ? "SIM" : "não",
                                rs.getInt("unid"), rs.getInt("cli")});
                    }
                }
            }
            int nao = 0;
            for (int r = 0; r < modelo.getRowCount(); r++) if ("não".equals(modelo.getValueAt(r, 5))) nao++;
            status(modelo.getRowCount() + " produto(s) encontrado(s): " + nao + " ainda não controlado(s) (já vêm marcados).", AZUL);
        } catch (Exception e) {
            status("Erro na pesquisa.", VERMELHO);
            erro("Não foi possível pesquisar os produtos:\n" + e.getMessage());
        }
    }

    private void marcarTodos(boolean v) {
        for (int r = 0; r < modelo.getRowCount(); r++) modelo.setValueAt(v, r, 0);
    }

    private List<Integer> marcadas() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        List<Integer> l = new ArrayList<>();
        for (int r = 0; r < modelo.getRowCount(); r++) if (Boolean.TRUE.equals(modelo.getValueAt(r, 0))) l.add(r);
        return l;
    }

    // ------------------------------------------------------------------ aplicar
    private void tornarControlados() {
        List<Integer> linhas = marcadas();
        if (linhas.isEmpty()) { aviso("Marque pelo menos um produto."); return; }
        boolean criar = chkCriarUnidades.isSelected();
        int unidadesNovas = 0;
        for (int r : linhas) unidadesNovas += Math.max(0, (int) Math.floor(num(modelo.getValueAt(r, 4))) - (Integer) modelo.getValueAt(r, 6));
        String msg = linhas.size() + " produto(s) passarão a ser CONTROLADOS por unidade."
                + (criar ? "\n\nSerão criadas " + unidadesNovas + " unidade(s) disponíveis (uma para cada item do estoque que\n"
                + "ainda não tem unidade), com identificação automática CONTROLE-001, -002...\n"
                + "Você pode renomear (ex.: nº de patrimônio) no Controle de Equipamentos."
                : "\n\nNenhuma unidade será criada: cadastre as unidades depois no Controle de Equipamentos.\n"
                + "(Produto controlado sem unidade não pode ser vendido.)")
                + "\n\nConfirma?";
        if (JOptionPane.showConfirmDialog(this, msg, "Tornar controlados", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;

        EquipamentoRepository repo = new EquipamentoRepository(usuario);
        int marcados = 0, criadas = 0;
        List<String> falhas = new ArrayList<>();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            for (int r : linhas) {
                int controle = (Integer) modelo.getValueAt(r, 1);
                String desc = String.valueOf(modelo.getValueAt(r, 3));
                try {
                    try (Connection c = util.Conexao.getConexao()) {
                        ProdutoComplementoRepository.marcarControlado(c, controle);
                    }
                    marcados++;
                    if (criar) {
                        int faltam = Math.max(0, (int) Math.floor(num(modelo.getValueAt(r, 4))) - (Integer) modelo.getValueAt(r, 6));
                        for (int i = 0; i < faltam; i++) {
                            repo.cadastrarUnidade(controle, repo.sugerirIdentificacao(controle),
                                    "Criada automaticamente (marcação em lote) por " + usuario);
                            criadas++;
                        }
                    }
                } catch (Exception e) {
                    falhas.add(controle + " - " + desc + ": " + e.getMessage());
                }
            }
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        pesquisar();
        String fim = marcados + " produto(s) agora são CONTROLADOS." + (criar ? "\n" + criadas + " unidade(s) criada(s)." : "");
        if (!falhas.isEmpty()) fim += "\n\nNão foi possível em " + falhas.size() + ":\n" + String.join("\n", falhas);
        JOptionPane.showMessageDialog(this, fim, "Produtos controlados",
                falhas.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private void tirarControle() {
        List<Integer> linhas = marcadas();
        if (linhas.isEmpty()) { aviso("Marque os produtos que vão deixar de ser controlados."); return; }
        if (JOptionPane.showConfirmDialog(this, linhas.size() + " produto(s) deixarão de ser controlados por unidade.\n"
                        + "Produtos com unidade em cliente (comodato) continuam controlados.\n\nConfirma?",
                "Tirar o controle", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        int ok = 0;
        List<String> mantidos = new ArrayList<>();
        try (Connection c = util.Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("UPDATE produto_complemento SET controla_unidades = 0 WHERE controle = ?")) {
            for (int r : linhas) {
                int controle = (Integer) modelo.getValueAt(r, 1);
                if ((Integer) modelo.getValueAt(r, 7) > 0) {
                    mantidos.add(controle + " - " + modelo.getValueAt(r, 3) + " (" + modelo.getValueAt(r, 7) + " com cliente)");
                    continue;
                }
                ps.setInt(1, controle);
                ok += ps.executeUpdate() > 0 ? 1 : 0;
            }
        } catch (Exception e) {
            erro("Não foi possível tirar o controle:\n" + e.getMessage());
        }
        pesquisar();
        JOptionPane.showMessageDialog(this, ok + " produto(s) deixaram de ser controlados."
                + (mantidos.isEmpty() ? "" : "\n\nMantidos (unidade com cliente):\n" + String.join("\n", mantidos)));
    }

    // ------------------------------------------------------------------ auxiliares
    private class Render extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            setHorizontalAlignment(c == 1 || c >= 4 ? CENTER : LEFT);
            if (!sel) {
                boolean ctrl = "SIM".equals(modelo.getValueAt(t.convertRowIndexToModel(r), 5));
                setBackground(ctrl ? new Color(232, 246, 236) : Color.WHITE);
                setForeground(c == 5 && ctrl ? VERDE : Color.BLACK);
            }
            return this;
        }
    }

    private static double num(Object o) {
        try { return Double.parseDouble(String.valueOf(o).replace(",", ".")); } catch (Exception e) { return 0; }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.3f", d);
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private void status(String m, Color cor) { lblStatus.setForeground(cor); lblStatus.setText(m); }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Produtos controlados", JOptionPane.WARNING_MESSAGE); }

    private void erro(String m) { JOptionPane.showMessageDialog(this, m, "Produtos controlados", JOptionPane.ERROR_MESSAGE); }
}
