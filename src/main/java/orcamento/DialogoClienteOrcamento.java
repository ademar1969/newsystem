package orcamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1.9.3: consulta de cliente do Orçamento com a MESMA cara do F2 da Tela de Vendas ("Consulta de Clientes - Seleção"):
 * grade com ID, nome, CPF/CNPJ, telefone e cidade/UF. Pesquisa enquanto digita (nome, CPF/CNPJ, telefone, código),
 * Enter / duplo clique escolhe, ESC fecha. Também lista os PRÉ-CADASTROS do orçamento (clientes sem cadastro completo).
 */
final class DialogoClienteOrcamento {

    /** Cliente escolhido. codigoCadastro vazio = pré-cadastro sem código no Cadastro de Clientes. */
    static final class Escolha {
        String nome = "", doc = "", telefone = "", email = "", codigoCadastro = "";
    }

    private static final Color AZUL = new Color(0, 82, 147);

    private DialogoClienteOrcamento() { }

    static Escolha escolher(Component pai, OrcamentoRepository repo, String termoInicial) {
        Window dono = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog popup = new JDialog(dono, "Consulta de Clientes - Seleção", Dialog.ModalityType.APPLICATION_MODAL);
        popup.setSize(900, 500);
        popup.setLocationRelativeTo(pai);
        popup.setLayout(new BorderLayout(5, 5));

        String[] colunas = {"ID", "Razão Social / Nome", "CPF / CNPJ", "Telefone", "Cidade/UF"};
        DefaultTableModel modelo = new DefaultTableModel(colunas, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable tabela = new JTable(modelo);
        tabela.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tabela.setRowHeight(24);
        tabela.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setShowGrid(true);
        tabela.setGridColor(new Color(220, 220, 220));
        tabela.setSelectionBackground(AZUL);
        tabela.setSelectionForeground(Color.WHITE);
        int[] larg = {70, 350, 140, 120, 140};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

        List<Escolha> linhas = new ArrayList<>();
        JTextField txt = new JTextField(termoInicial == null ? "" : termoInicial.trim(), 30);
        txt.setFont(new Font("SansSerif", Font.PLAIN, 14));
        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        topo.setBorder(new EmptyBorder(4, 4, 0, 4));
        topo.add(new JLabel("Pesquisar Cliente (nome, CPF/CNPJ, telefone ou código):"));
        topo.add(txt);
        JLabel lblQtd = new JLabel(" ");
        topo.add(lblQtd);

        Runnable pesquisar = () -> {
            linhas.clear();
            modelo.setRowCount(0);
            String t = txt.getText().trim();
            try {
                for (OrcamentoRepository.PreCadastro p : repo.buscarPreCadastros(t)) {
                    Escolha e = new Escolha();
                    e.nome = p.nome; e.doc = p.doc; e.telefone = p.telefone; e.email = p.email; e.codigoCadastro = p.cadastroId;
                    linhas.add(e);
                    modelo.addRow(new Object[]{p.cadastroId.isEmpty() ? "PRÉ" : p.cadastroId, p.nome + "  (pré-cadastro)", p.doc, p.telefone, ""});
                }
            } catch (Exception ex) {
                System.err.println("[Orçamento] Pré-cadastros: " + ex.getMessage());
            }
            try {
                buscarCadastro(t, linhas, modelo);
            } catch (Exception ex) {
                System.err.println("[Orçamento] Clientes: " + ex.getMessage());
            }
            lblQtd.setText(modelo.getRowCount() + " cliente(s)");
            if (modelo.getRowCount() > 0) tabela.setRowSelectionInterval(0, 0);
        };

        Escolha[] escolhido = {null};
        Runnable confirmar = () -> {
            int v = tabela.getSelectedRow();
            if (v < 0) return;
            escolhido[0] = linhas.get(tabela.convertRowIndexToModel(v));
            popup.dispose();
        };

        // pesquisa enquanto digita (com uma pequena espera para não consultar a cada tecla)
        Timer espera = new Timer(350, e -> pesquisar.run());
        espera.setRepeats(false);
        txt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
        });
        // Enter no campo: vai para a grade (como no F2 do PDV); seta para baixo também
        txt.addActionListener(e -> { espera.stop(); pesquisar.run(); if (tabela.getRowCount() > 0) tabela.requestFocusInWindow(); });
        txt.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "irGrade");
        txt.getActionMap().put("irGrade", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { if (tabela.getRowCount() > 0) tabela.requestFocusInWindow(); }
        });

        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) confirmar.run(); }
        });
        tabela.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "confirmar");
        tabela.getActionMap().put("confirmar", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { confirmar.run(); }
        });
        // ESC fecha a consulta (sem escolher)
        popup.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fechar");
        // 1.9.9: a grade "engolia" o ESC quando estava com o foco: liga o ESC nela também
        AbstractAction fecharAcao = new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { popup.dispose(); }
        };
        for (int cond : new int[]{JComponent.WHEN_FOCUSED, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT}) {
            tabela.getInputMap(cond).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharConsulta");
            txt.getInputMap(cond).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharConsulta");
        }
        tabela.getActionMap().put("fecharConsulta", fecharAcao);
        txt.getActionMap().put("fecharConsulta", fecharAcao);
        popup.getRootPane().getActionMap().put("fechar", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { popup.dispose(); }
        });

        JButton btnConfirmar = new JButton("Confirmar Seleção (Enter / Duplo Clique)   |   ESC: fechar");
        btnConfirmar.setBackground(AZUL);
        btnConfirmar.setForeground(Color.WHITE);
        btnConfirmar.setFont(new Font("SansSerif", Font.BOLD, 13));
        btnConfirmar.setFocusPainted(false);
        btnConfirmar.addActionListener(e -> confirmar.run());

        popup.add(topo, BorderLayout.NORTH);
        popup.add(new JScrollPane(tabela), BorderLayout.CENTER);
        popup.add(btnConfirmar, BorderLayout.SOUTH);

        pesquisar.run();
        SwingUtilities.invokeLater(() -> {
            if (tabela.getRowCount() > 0 && !txt.getText().trim().isEmpty()) tabela.requestFocusInWindow();
            else { txt.requestFocusInWindow(); txt.selectAll(); }
        });
        popup.setVisible(true);
        espera.stop();
        return escolhido[0];
    }

    /** Clientes da tabela cadastro (a mesma do F2 da Tela de Vendas). */
    private static void buscarCadastro(String termo, List<Escolha> linhas, DefaultTableModel modelo) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            Set<String> cols = new HashSet<>();
            try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "cadastro", null)) {
                while (rs.next()) cols.add(rs.getString("COLUMN_NAME").toLowerCase());
            }
            if (!cols.contains("nome")) return;
            String num = termo.replaceAll("\\D", "");
            StringBuilder sql = new StringBuilder("SELECT * FROM cadastro WHERE 1=1");
            List<Object> p = new ArrayList<>();
            if (!termo.isEmpty()) {
                sql.append(" AND (nome LIKE ?");
                p.add("%" + termo + "%");
                if (cols.contains("cpf_cnpj")) { sql.append(" OR cpf_cnpj LIKE ?"); p.add("%" + termo + "%"); }
                if (!num.isEmpty() && cols.contains("cpf_cnpj")) {
                    sql.append(" OR REPLACE(REPLACE(REPLACE(cpf_cnpj,'.',''),'/',''),'-','') LIKE ?"); p.add("%" + num + "%");
                }
                if (num.length() >= 3 && cols.contains("telefone")) {
                    sql.append(" OR REPLACE(REPLACE(REPLACE(REPLACE(telefone,'(',''),')',''),'-',''),' ','') LIKE ?"); p.add("%" + num + "%");
                }
                if (!num.isEmpty() && num.equals(termo) && cols.contains("id")) { sql.append(" OR id = ?"); p.add(Long.parseLong(num.length() > 18 ? num.substring(0, 18) : num)); }
                sql.append(")");
            }
            sql.append(" ORDER BY nome ASC LIMIT 300");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < p.size(); i++) ps.setObject(i + 1, p.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Escolha e = new Escolha();
                        e.codigoCadastro = cols.contains("id") ? txt(rs, "id") : "";
                        e.nome = txt(rs, "nome");
                        e.doc = cols.contains("cpf_cnpj") ? txt(rs, "cpf_cnpj") : "";
                        e.telefone = cols.contains("telefone") ? txt(rs, "telefone") : "";
                        e.email = cols.contains("email") ? txt(rs, "email") : "";
                        String cidade = (cols.contains("cidade") ? txt(rs, "cidade") : "") + (cols.contains("estado") ? "/" + txt(rs, "estado") : "");
                        linhas.add(e);
                        modelo.addRow(new Object[]{e.codigoCadastro, e.nome, e.doc, e.telefone, cidade});
                    }
                }
            }
        }
    }

    private static String txt(ResultSet rs, String col) {
        try { String s = rs.getString(col); return s == null ? "" : s.trim(); } catch (Exception e) { return ""; }
    }
}
