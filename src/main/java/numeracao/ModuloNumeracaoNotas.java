package numeracao;

import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  MODULO SEQUENCIA DE NOTAS FISCAIS (independente)
 * ============================================================================
 *  Mostra e altera a numeracao da NF-e (modelo 55) e da NFC-e (modelo 65),
 *  tabela controle_numeracao. Toda alteracao ou nova serie exige:
 *    - motivo (minimo 10 caracteres);
 *    - senha de DOIS administradores diferentes (tabela usuario, perfil 1).
 *  Permite voltar a sequencia para usar numeros livres (os ja usados sao pulados
 *  automaticamente na emissao); avisa quando pular numeros (precisam ser
 *  inutilizados na SEFAZ). Tudo fica no historico.
 *
 *  Uso pelo menu: new ModuloNumeracaoNotas(usuarioLogado) em uma aba.
 *  Execucao isolada: main().
 * ============================================================================
 */
public class ModuloNumeracaoNotas extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final Color LARANJA = new Color(190, 100, 0);
    private static final Color VERDE = new Color(20, 110, 60);
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private final String usuario;
    private final NumeracaoRepository repo = new NumeracaoRepository();

    private final DefaultTableModel mSeq = new DefaultTableModel(new Object[]{
            "Documento", "Modelo", "Série", "Último nº emitido", "Próxima nota", "Maior nº usado",
            "Maior autorizado", "Em aberto", "Rejeitados", "Neste caixa"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tSeq = new JTable(mSeq);
    private final List<NumeracaoRepository.Sequencia> sequencias = new ArrayList<>();

    private final DefaultTableModel mHist = new DefaultTableModel(new Object[]{
            "Data", "Tipo", "Documento", "Série", "Nº anterior", "Nº novo", "Autorizado por", "Usuário", "Motivo"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tHist = new JTable(mHist);
    private final List<NumeracaoRepository.Alteracao> historico = new ArrayList<>();

    private final JButton btnAlterar = new JButton("Alterar sequência...");

    public ModuloNumeracaoNotas(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JLabel titulo = new JLabel("<html><span style='font-size:13pt'><b>Sequência de Notas Fiscais</b></span>"
                + " &nbsp; NF-e (modelo 55) e NFC-e (modelo 65) - tabela controle_numeracao</html>");
        titulo.setForeground(AZUL);
        add(titulo, BorderLayout.NORTH);

        // ---- sequencias
        tSeq.setRowHeight(24);
        tSeq.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tSeq.setDefaultRenderer(Object.class, new RenderSeq());
        tSeq.getSelectionModel().addListSelectionListener(e -> btnAlterar.setEnabled(tSeq.getSelectedRow() >= 0));
        tSeq.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) alterarSelecionada();
            }
        });
        JScrollPane spSeq = new JScrollPane(tSeq);
        spSeq.setBorder(new TitledBorder("Sequências cadastradas (duplo clique para alterar)"));
        spSeq.setPreferredSize(new Dimension(900, 190));

        JButton btnNova = new JButton("Nova série...");
        JButton btnAtualizar = new JButton("Atualizar");
        btnAlterar.setFont(btnAlterar.getFont().deriveFont(Font.BOLD));
        btnAlterar.setEnabled(false);
        btnAlterar.addActionListener(e -> alterarSelecionada());
        btnNova.addActionListener(e -> novaSerie());
        btnAtualizar.addActionListener(e -> carregar());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        botoes.add(btnAlterar);
        botoes.add(btnNova);
        botoes.add(btnAtualizar);
        JLabel regra = new JLabel("   Alterar ou incluir exige o motivo e a senha de 2 administradores diferentes.");
        regra.setForeground(VERMELHO);
        botoes.add(regra);

        JPanel topo = new JPanel(new BorderLayout(4, 4));
        topo.add(spSeq, BorderLayout.CENTER);
        topo.add(botoes, BorderLayout.SOUTH);

        JTextArea explica = new JTextArea(
                "Como funciona: \"Último nº emitido\" é o número da última nota desta série. A próxima nota usa esse número + 1 "
                        + "(se houver número REJEITADO, ele é reaproveitado antes).\n"
                        + "Pode VOLTAR a sequência para usar números livres: os números já usados são PULADOS automaticamente "
                        + "(nunca repete nota). Se pular números para frente, eles precisam ser INUTILIZADOS na SEFAZ.\n"
                        + "\"Neste caixa\" = série configurada no emitente.properties deste computador.");
        explica.setEditable(false);
        explica.setLineWrap(true);
        explica.setWrapStyleWord(true);
        explica.setOpaque(false);
        explica.setBorder(new EmptyBorder(4, 4, 4, 4));
        topo.add(explica, BorderLayout.NORTH);

        // ---- historico
        tHist.setRowHeight(22);
        tHist.getColumnModel().getColumn(0).setPreferredWidth(110);
        tHist.getColumnModel().getColumn(6).setPreferredWidth(170);
        tHist.getColumnModel().getColumn(8).setPreferredWidth(320);
        JScrollPane spHist = new JScrollPane(tHist);
        spHist.setBorder(new TitledBorder("Histórico de alterações (auditoria)"));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topo, spHist);
        split.setResizeWeight(0.5);
        add(split, BorderLayout.CENTER);

        SwingUtilities.invokeLater(this::carregar);
    }

    // =====================================================================
    private void carregar() {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            sequencias.clear();
            sequencias.addAll(repo.listar());
            mSeq.setRowCount(0);
            for (NumeracaoRepository.Sequencia s : sequencias) {
                mSeq.addRow(new Object[]{s.documento(), s.modelo, s.serie, s.ultimoNumero, s.proximoNumero(),
                        s.maiorUsado, s.maiorAutorizado, s.emAberto, s.rejeitadosParaReaproveitar, s.emUso ? "SIM" : ""});
            }
            historico.clear();
            historico.addAll(repo.historico(500));
            mHist.setRowCount(0);
            for (NumeracaoRepository.Alteracao a : historico) {
                mHist.addRow(new Object[]{DATA_HORA.format(a.data), a.tipo, a.documento(), a.serie,
                        a.numeroAnterior == null ? "-" : a.numeroAnterior, a.numeroNovo,
                        a.admin1 + " / " + a.admin2, a.usuario, a.motivo});
            }
            btnAlterar.setEnabled(false);
        } catch (Exception e) {
            erro("Não foi possível carregar a numeração", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void alterarSelecionada() {
        int row = tSeq.getSelectedRow();
        if (row < 0 || row >= sequencias.size()) {
            aviso("Selecione a sequência na lista.");
            return;
        }
        NumeracaoRepository.Sequencia s;
        try {
            s = repo.buscar(sequencias.get(row).modelo, sequencias.get(row).serie); // dados atuais do banco
        } catch (Exception e) {
            erro("Não foi possível ler a sequência", e);
            return;
        }
        if (s == null) { carregar(); return; }

        JTextField txtNovo = new JTextField(String.valueOf(s.ultimoNumero), 10);
        JTextArea txtMotivo = new JTextArea(3, 38);
        txtMotivo.setLineWrap(true);
        txtMotivo.setWrapStyleWord(true);
        JLabel lblProxima = new JLabel(" ");
        JTextArea txtAvisos = new JTextArea(4, 38);
        txtAvisos.setEditable(false);
        txtAvisos.setLineWrap(true);
        txtAvisos.setWrapStyleWord(true);
        txtAvisos.setBackground(new Color(255, 248, 235));

        Runnable atualizar = () -> {
            Integer n = numero(txtNovo.getText());
            if (n == null) {
                lblProxima.setForeground(VERMELHO);
                lblProxima.setText("Digite somente números.");
                txtAvisos.setText("");
                return;
            }
            String err = NumeracaoRepository.validar(s, n);
            if (err != null) {
                lblProxima.setForeground(VERMELHO);
                lblProxima.setText("NÃO PERMITIDO");
                txtAvisos.setText(err);
                return;
            }
            lblProxima.setForeground(VERDE);
            int prox = s.proximoApos(n);
            lblProxima.setText("Próxima " + s.documento() + " será a nº " + prox
                    + (prox <= n ? "  (número rejeitado reaproveitado)" : prox > n + 1 ? "  (pula números já usados)" : ""));
            txtAvisos.setText(String.join("\n", NumeracaoRepository.avisos(s, n)));
        };
        txtNovo.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { atualizar.run(); }
            public void removeUpdate(DocumentEvent e) { atualizar.run(); }
            public void changedUpdate(DocumentEvent e) { atualizar.run(); }
        });
        atualizar.run();

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;
        JLabel cab = new JLabel(s.documento() + " (modelo " + s.modelo + ") - série " + s.serie);
        cab.setFont(cab.getFont().deriveFont(Font.BOLD, 14f));
        cab.setForeground(AZUL);
        c.gridx = 0; c.gridy = y++; c.gridwidth = 2; p.add(cab, c);
        c.gridwidth = 1;
        linha(p, c, y++, "Último nº emitido (atual):", new JLabel(String.valueOf(s.ultimoNumero)));
        linha(p, c, y++, "Maior nº já usado:", new JLabel(s.maiorUsado + "   (maior autorizado: " + s.maiorAutorizado + ")"));
        linha(p, c, y++, "NOVO último nº emitido:", txtNovo);
        c.gridx = 1; c.gridy = y++; p.add(lblProxima, c);
        c.gridx = 0; c.gridy = y++; c.gridwidth = 2;
        JScrollPane spAv = new JScrollPane(txtAvisos);
        spAv.setBorder(new TitledBorder("Conferência"));
        p.add(spAv, c);
        c.gridy = y++;
        JScrollPane spMot = new JScrollPane(txtMotivo);
        spMot.setBorder(new TitledBorder("Motivo da alteração (obrigatório, mínimo 10 caracteres)"));
        p.add(spMot, c);

        while (true) {
            int r = JOptionPane.showConfirmDialog(this, p, "Alterar sequência - " + s.documento() + " série " + s.serie,
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return;
            Integer novo = numero(txtNovo.getText());
            String motivo = txtMotivo.getText().trim();
            if (novo == null) { aviso("Digite o novo último número (somente números)."); continue; }
            if (novo == s.ultimoNumero) { aviso("O número informado é igual ao atual."); continue; }
            String err = NumeracaoRepository.validar(s, novo);
            if (err != null) { aviso(err); continue; }
            if (motivo.length() < 10) { aviso("Informe o motivo (mínimo 10 caracteres)."); continue; }

            List<String> av = NumeracaoRepository.avisos(s, novo);
            int conf = JOptionPane.showConfirmDialog(this,
                    "Alterar a " + s.documento() + " série " + s.serie + "\n\n"
                            + "Último nº emitido: " + s.ultimoNumero + "  →  " + novo + "\n"
                            + "Próxima nota: nº " + s.proximoApos(novo) + "\n"
                            + (av.isEmpty() ? "" : "\nATENÇÃO:\n - " + String.join("\n - ", av) + "\n")
                            + "\nSerá pedida a senha de DOIS administradores diferentes.",
                    "Confirmar alteração", JOptionPane.YES_NO_OPTION,
                    av.isEmpty() ? JOptionPane.QUESTION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            if (conf != JOptionPane.YES_OPTION) return;

            String[] admins = visao.AutorizacaoAdmin.solicitarDoisAdministradores(this,
                    "Sequência " + s.documento() + " série " + s.serie,
                    s.documento() + " série " + s.serie + ": " + s.ultimoNumero + " → " + novo);
            if (admins == null) { aviso("Alteração NÃO autorizada. Nada foi alterado."); return; }
            try {
                repo.alterar(s.modelo, s.serie, s.ultimoNumero, novo, motivo, admins[0], admins[1], usuario, ipLocal());
                JOptionPane.showMessageDialog(this, s.documento() + " série " + s.serie + " alterada.\n\n"
                                + "Último nº emitido: " + novo + "\nPróxima nota: nº " + s.proximoApos(novo) + "\n"
                                + "Autorizado por: " + admins[0] + " e " + admins[1],
                        "Sequência alterada", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception e) {
                erro("A sequência NÃO foi alterada", e);
            }
            carregar();
            return;
        }
    }

    private void novaSerie() {
        JComboBox<String> cbModelo = new JComboBox<>(new String[]{"65 - NFC-e (cupom)", "55 - NF-e"});
        JTextField txtSerie = new JTextField("1", 5);
        JTextField txtUltimo = new JTextField("0", 10);
        JTextArea txtMotivo = new JTextArea(3, 36);
        txtMotivo.setLineWrap(true);
        txtMotivo.setWrapStyleWord(true);

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        linha(p, c, 0, "Documento:", cbModelo);
        linha(p, c, 1, "Série:", txtSerie);
        linha(p, c, 2, "Último nº JÁ emitido nesta série:", txtUltimo);
        c.gridx = 0; c.gridy = 3; c.gridwidth = 2;
        p.add(new JLabel("<html><i>Série nova: 0. Série que já emitia em outro sistema: o último número usado lá.</i></html>"), c);
        c.gridy = 4;
        JScrollPane spMot = new JScrollPane(txtMotivo);
        spMot.setBorder(new TitledBorder("Motivo (obrigatório, mínimo 10 caracteres)"));
        p.add(spMot, c);

        while (true) {
            int r = JOptionPane.showConfirmDialog(this, p, "Nova série de numeração",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return;
            String modelo = cbModelo.getSelectedIndex() == 0 ? "65" : "55";
            Integer serie = numero(txtSerie.getText());
            Integer ultimo = numero(txtUltimo.getText());
            String motivo = txtMotivo.getText().trim();
            if (serie == null || serie > 999) { aviso("Série inválida (0 a 999)."); continue; }
            if (ultimo == null) { aviso("Último número inválido."); continue; }
            if (motivo.length() < 10) { aviso("Informe o motivo (mínimo 10 caracteres)."); continue; }
            String doc = NumeracaoRepository.nomeDocumento(modelo);
            String[] admins = visao.AutorizacaoAdmin.solicitarDoisAdministradores(this,
                    "Nova série " + doc + " " + serie, "Nova série: " + doc + " série " + serie + ", último nº " + ultimo);
            if (admins == null) { aviso("Inclusão NÃO autorizada. Nada foi alterado."); return; }
            try {
                repo.incluir(modelo, serie, ultimo, motivo, admins[0], admins[1], usuario, ipLocal());
                JOptionPane.showMessageDialog(this, doc + " série " + serie + " cadastrada.\nPróxima nota: nº " + (ultimo + 1),
                        "Série cadastrada", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception e) {
                erro("A série NÃO foi cadastrada", e);
            }
            carregar();
            return;
        }
    }

    // =====================================================================
    private static void linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent campo) {
        c.gridwidth = 1;
        c.gridx = 0; c.gridy = y; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.weightx = 1;
        p.add(campo, c);
    }

    private static Integer numero(String s) {
        String t = s == null ? "" : s.trim().replace(".", "");
        if (!t.matches("\\d{1,9}")) return null;
        return Integer.parseInt(t);
    }

    private class RenderSeq extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, row, col);
            setHorizontalAlignment(col >= 2 && col <= 8 ? SwingConstants.RIGHT : SwingConstants.LEFT);
            if (!sel && row < sequencias.size()) {
                NumeracaoRepository.Sequencia s = sequencias.get(row);
                c.setBackground(s.emUso ? new Color(235, 245, 255) : Color.WHITE);
                c.setForeground(col == 7 && s.emAberto > 0 ? LARANJA : Color.BLACK);
            }
            if (col == 3 || col == 4) setFont(getFont().deriveFont(Font.BOLD));
            return c;
        }
    }

    private static String ipLocal() {
        try { return java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception e) { return ""; }
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Sequência de Notas", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String msg, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(this, msg + ":\n\n" + e.getMessage(), "Sequência de Notas", JOptionPane.ERROR_MESSAGE);
    }

    /** Execucao isolada. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Sequência de Notas Fiscais (NF-e / NFC-e)");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new ModuloNumeracaoNotas(System.getProperty("user.name")));
            f.setSize(1150, 650);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
