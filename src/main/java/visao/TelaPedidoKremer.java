package visao;

import integracao.KremerPedidoRepository;
import integracao.KremerPedidoRepository.Chopp;
import integracao.KremerPedidoRepository.Pedido;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.36.0 - PEDIDO DE CHOPP À KREMER PELA INTERNET (aba 3 do Pedido à Fábrica).
 *  Esquerda: monta o pedido (chopp x tamanho do barril, cascos vazios que vão, quem retira) e envia.
 *  Direita: pedidos enviados com a situação que a fábrica devolve (atualiza sozinha a cada 1 minuto com a tela aberta).
 */
public class TelaPedidoKremer extends JPanel {

    private static final Color AZUL = new Color(30, 80, 170), VERDE = new Color(20, 120, 60), VERMELHO = new Color(176, 32, 32),
            LARANJA = new Color(200, 110, 0);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private final KremerPedidoRepository repo;

    private final JComboBox<String> cbChopp = new JComboBox<>(KremerPedidoRepository.CHOPPS);
    private final JComboBox<String> cbLitros = new JComboBox<>();
    private final JSpinner spQtd = new JSpinner(new SpinnerNumberModel(1, 1, 999, 1));
    private final DefaultTableModel mChopp = modelo("Chopp", "Barril", "Qtd");
    private final List<Chopp> chopps = new ArrayList<>();
    private final Map<Integer, JSpinner> cascos = new LinkedHashMap<>();
    /** Tamanhos em que o usuário mudou os cascos à mão: esses não são mais preenchidos sozinhos. */
    private final java.util.Set<Integer> cascoManual = new java.util.HashSet<>();
    private boolean preenchendo;
    private final JLabel lblCascosPedido = new JLabel(" ");
    private final JComboBox<String> cbTipo = new JComboBox<>(new String[]{"DONO (o próprio dono da loja)", "MOTORISTA", "TRANSPORTADORA"});
    private final JTextField txtNome = new JTextField(22), txtRg = new JTextField(12), txtPlaca = new JTextField(8),
            txtTransp = new JTextField(18), txtObs = new JTextField(30);
    private final JLabel lblPrevia = new JLabel(" ");

    private final DefaultTableModel mPedidos = modelo("Data", "Pedido", "Quem retira", "Nº na fábrica", "Situação", "Último aviso");
    private final List<Pedido> pedidos = new ArrayList<>();
    private final JTable tPedidos = new JTable(mPedidos);
    private final JLabel lblAtual = new JLabel(" ");

    public TelaPedidoKremer(String usuario) {
        this.repo = new KremerPedidoRepository(usuario);
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(8, 8, 8, 8));
        for (int l : KremerPedidoRepository.LITROS) cbLitros.addItem(l + " L");
        JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, montar(), lista());
        sp.setResizeWeight(0.45);
        add(sp);
        carregar();
        // situação devolvida pela fábrica: com a tela aberta, pergunta à nuvem a cada 1 minuto
        new Timer(60_000, e -> { if (isShowing()) atualizarSituacoes(false); }).start();
    }

    // =====================================================================
    // montar o pedido
    // =====================================================================
    private JComponent montar() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));

        JPanel ch = new JPanel(new BorderLayout(4, 4));
        ch.setBorder(new TitledBorder("1) Chopp que estou pedindo (barris cheios)"));
        JPanel add = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton bAdd = new JButton("Adicionar"), bRem = new JButton("Tirar");
        add.add(cbChopp);
        add.add(cbLitros);
        add.add(spQtd);
        add.add(bAdd);
        add.add(bRem);
        ch.add(add, BorderLayout.NORTH);
        JTable tCh = tabela(mChopp);
        JScrollPane sc = new JScrollPane(tCh);
        sc.setPreferredSize(new Dimension(380, 120));
        ch.add(sc);
        bAdd.addActionListener(e -> {
            String prod = (String) cbChopp.getSelectedItem();
            int litros = KremerPedidoRepository.LITROS[cbLitros.getSelectedIndex()];
            int qtd = (Integer) spQtd.getValue();
            for (int i = 0; i < chopps.size(); i++) {
                Chopp c = chopps.get(i);
                if (c.produto.equals(prod) && c.litros == litros) { chopps.set(i, new Chopp(prod, litros, c.qtd + qtd)); preencherCascos(); return; }
            }
            chopps.add(new Chopp(prod, litros, qtd));
            preencherCascos();
        });
        bRem.addActionListener(e -> { int r = tCh.getSelectedRow(); if (r >= 0) { chopps.remove(r); preencherCascos(); } });
        p.add(ch);

        JPanel cs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        cs.setBorder(new TitledBorder("2) Cascos (barris vazios) que vão junto - vem igual ao pedido; mude se for diferente"));
        for (int l : KremerPedidoRepository.LITROS) {
            JSpinner s = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
            final int litrosCasco = l;
            s.addChangeListener(e -> { if (!preenchendo) cascoManual.add(litrosCasco); atualizar(); });
            cascos.put(l, s);
            cs.add(new JLabel(l + " L:"));
            cs.add(s);
        }
        lblCascosPedido.setForeground(new Color(0x1F5F99));
        lblCascosPedido.setFont(lblCascosPedido.getFont().deriveFont(Font.BOLD));
        cs.add(lblCascosPedido);
        p.add(cs);

        JPanel rt = new JPanel(new GridBagLayout());
        rt.setBorder(new TitledBorder("3) Quem vai retirar na fábrica"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 4, 2, 4);
        g.anchor = GridBagConstraints.WEST;
        linha(rt, g, 0, "Quem:", cbTipo);
        linha(rt, g, 1, "Nome:", txtNome);
        linha(rt, g, 2, "RG:", txtRg);
        linha(rt, g, 3, "Placa (opcional):", txtPlaca);
        linha(rt, g, 4, "Transportadora:", txtTransp);
        linha(rt, g, 5, "Obs.:", txtObs);
        cbTipo.addActionListener(e -> txtTransp.setEnabled(cbTipo.getSelectedIndex() == 2));
        txtTransp.setEnabled(false);
        p.add(rt);

        lblPrevia.setFont(lblPrevia.getFont().deriveFont(Font.BOLD, 13f));
        lblPrevia.setBorder(new EmptyBorder(6, 6, 6, 6));
        lblPrevia.setAlignmentX(LEFT_ALIGNMENT);
        JPanel pv = new JPanel(new BorderLayout());
        pv.setBorder(new TitledBorder("4) Conferência"));
        pv.add(lblPrevia);
        p.add(pv);

        JButton bEnviar = new JButton("ENVIAR PEDIDO À KREMER PELA INTERNET");
        bEnviar.setFont(bEnviar.getFont().deriveFont(Font.BOLD, 14f));
        bEnviar.setBackground(AZUL);
        bEnviar.setForeground(Color.WHITE);
        bEnviar.addActionListener(e -> enviar());
        JPanel bp = new JPanel(new BorderLayout());
        bp.setBorder(new EmptyBorder(6, 0, 0, 0));
        bp.add(bEnviar);
        p.add(bp);
        for (Component c : p.getComponents()) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
        atualizar();
        return new JScrollPane(p);
    }

    private static void linha(JPanel p, GridBagConstraints g, int y, String rotulo, JComponent campo) {
        g.gridx = 0; g.gridy = y; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(new JLabel(rotulo), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(campo, g);
    }

    private Map<Integer, Integer> cascosLidos() {
        Map<Integer, Integer> m = new LinkedHashMap<>();
        for (Map.Entry<Integer, JSpinner> e : cascos.entrySet()) m.put(e.getKey(), (Integer) e.getValue().getValue());
        return m;
    }

    /**
     * Ao adicionar ou tirar chopp, os cascos de cada tamanho vêm com a mesma quantidade pedida (troca exata), que é o
     * normal. Se a loja mudar o número de cascos de um tamanho, aquele tamanho fica como ela deixou.
     */
    private void preencherCascos() {
        Map<Integer, Integer> porLitro = new LinkedHashMap<>();
        for (Chopp c : chopps) porLitro.merge(c.litros, c.qtd, Integer::sum);
        // a cada Adicionar / Tirar os cascos voltam a ser o TOTAL do pedido por tamanho (somando todos os chopps);
        // a loja muda depois, se for devolver uma quantidade diferente
        cascoManual.clear();
        preenchendo = true;
        try {
            for (Map.Entry<Integer, JSpinner> e : cascos.entrySet())
                e.getValue().setValue(porLitro.getOrDefault(e.getKey(), 0));
        } finally {
            preenchendo = false;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : porLitro.entrySet())
            sb.append(sb.length() == 0 ? "" : "  ·  ").append(e.getKey()).append(" L = ").append(e.getValue());
        lblCascosPedido.setText(sb.length() == 0 ? " " : "   Barris do pedido: " + sb);
        atualizar();
    }

    /** Tabela do chopp + conferência por tamanho: cheios pedidos x cascos que vão (empréstimo / devolução). */
    private void atualizar() {
        mChopp.setRowCount(0);
        Map<Integer, Integer> pedidosPorLitro = new LinkedHashMap<>();
        for (Chopp c : chopps) {
            mChopp.addRow(new Object[]{c.produto, c.litros + " L", c.qtd});
            pedidosPorLitro.merge(c.litros, c.qtd, Integer::sum);
        }
        StringBuilder sb = new StringBuilder("<html>");
        boolean algum = false;
        for (int l : KremerPedidoRepository.LITROS) {
            int ped = pedidosPorLitro.getOrDefault(l, 0), cas = (Integer) cascos.get(l).getValue();
            if (ped == 0 && cas == 0) continue;
            algum = true;
            String cor, txt;
            if (ped == cas) { cor = "#14783C"; txt = "troca exata"; }
            else if (ped > cas) { cor = "#C86E00"; txt = "a fábrica EMPRESTA " + (ped - cas) + " barril(is) (comodato)"; }
            else { cor = "#1E50AA"; txt = "DEVOLVENDO " + (cas - ped) + " barril(is) à fábrica"; }
            sb.append("Barril ").append(l).append(" L: ").append(ped).append(" cheio(s) x ").append(cas).append(" casco(s) → <font color='")
                    .append(cor).append("'>").append(txt).append("</font><br>");
        }
        lblPrevia.setText(algum ? sb.append("</html>").toString() : "Adicione o chopp e/ou os cascos.");
    }

    private void enviar() {
        String tipo = KremerPedidoRepository.RETIRADA[cbTipo.getSelectedIndex()];
        Map<Integer, Integer> cas = cascosLidos();
        String erro = KremerPedidoRepository.validar(chopps, cas, tipo, txtNome.getText(), txtRg.getText(), txtPlaca.getText(), txtTransp.getText());
        if (erro != null) { JOptionPane.showMessageDialog(this, erro, "Pedido à Kremer", JOptionPane.WARNING_MESSAGE); return; }
        if (JOptionPane.showConfirmDialog(this, "<html>Enviar este pedido à Kremer pela internet?<br><br>" + lblPrevia.getText()
                .replace("<html>", "").replace("</html>", "") + "<br>Retira: <b>" + txtNome.getText().trim() + "</b></html>",
                "Pedido à Kremer", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        final List<Chopp> lc = new ArrayList<>(chopps);
        final String nome = txtNome.getText(), rg = txtRg.getText(), placa = txtPlaca.getText(), transp = txtTransp.getText(), obs = txtObs.getText();
        new SwingWorker<Pedido, Void>() {
            Exception falha;
            @Override protected Pedido doInBackground() {
                try { return repo.gravarEEnviar(lc, cas, tipo, nome, rg, placa, transp, obs); } catch (Exception e) { falha = e; return null; }
            }
            @Override protected void done() {
                Pedido p = null;
                try { p = get(); } catch (Exception ignored) { }
                if (falha instanceof IllegalArgumentException) {
                    JOptionPane.showMessageDialog(TelaPedidoKremer.this, falha.getMessage(), "Pedido à Kremer", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                limpar();
                carregar();
                if (falha != null)
                    JOptionPane.showMessageDialog(TelaPedidoKremer.this, "O pedido foi GRAVADO aqui, mas não foi enviado:\n" + falha.getMessage()
                            + "\n\nQuando a internet voltar, selecione-o na lista e clique em Reenviar.", "Pedido à Kremer", JOptionPane.WARNING_MESSAGE);
                else if (p != null)
                    JOptionPane.showMessageDialog(TelaPedidoKremer.this, "Pedido enviado à Kremer.\nA fábrica recebe em até 30 segundos;"
                            + " acompanhe a situação na lista ao lado.", "Pedido à Kremer", JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    private void limpar() {
        chopps.clear();
        preenchendo = true;
        for (JSpinner s : cascos.values()) s.setValue(0);
        preenchendo = false;
        cascoManual.clear();
        lblCascosPedido.setText(" ");
        txtNome.setText("");
        txtRg.setText("");
        txtPlaca.setText("");
        txtTransp.setText("");
        txtObs.setText("");
        cbTipo.setSelectedIndex(0);
        atualizar();
    }

    // =====================================================================
    // pedidos enviados
    // =====================================================================
    private JComponent lista() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(new TitledBorder("Pedidos enviados à Kremer - situação na fábrica"));
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton bAtual = new JButton("Atualizar situação"), bReenviar = new JButton("Reenviar selecionado");
        bAtual.setFont(bAtual.getFont().deriveFont(Font.BOLD));
        bts.add(bAtual);
        bts.add(bReenviar);
        bts.add(lblAtual);
        p.add(bts, BorderLayout.NORTH);
        estilo(tPedidos);
        tPedidos.getColumnModel().getColumn(1).setPreferredWidth(260);
        tPedidos.getColumnModel().getColumn(4).setPreferredWidth(190);
        tPedidos.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
                int m = t.convertRowIndexToModel(r);
                String sit = m < pedidos.size() ? pedidos.get(m).situacao : "";
                if (!s) {
                    Color cor = Color.BLACK;
                    if (c == 4) cor = "NAO_ENVIADO".equals(sit) ? VERMELHO : "LIBERADO_FATURAMENTO".equals(sit) || "FATURADO".equals(sit) ? VERDE
                            : "CANCELADO".equals(sit) ? Color.GRAY : LARANJA;
                    comp.setForeground(cor);
                }
                setFont(getFont().deriveFont(c == 4 ? Font.BOLD : Font.PLAIN));
                if (c == 1 && v != null) setToolTipText(v.toString());
                return comp;
            }
        });
        p.add(new JScrollPane(tPedidos));
        bAtual.addActionListener(e -> atualizarSituacoes(true));
        bReenviar.addActionListener(e -> reenviar());
        return p;
    }

    private void carregar() {
        try {
            pedidos.clear();
            pedidos.addAll(repo.listar(200));
            mPedidos.setRowCount(0);
            for (Pedido x : pedidos)
                mPedidos.addRow(new Object[]{x.data == null ? "" : DATA.format(x.data), x.resumo, x.retirada,
                        x.numeroFabrica == null ? "" : x.numeroFabrica, KremerPedidoRepository.texto(x.situacao), x.detalhe == null ? "" : x.detalhe});
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Erro ao carregar os pedidos:\n" + e.getMessage(), "Pedido à Kremer", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void atualizarSituacoes(boolean avisarErro) {
        lblAtual.setText("consultando a nuvem...");
        new SwingWorker<Integer, Void>() {
            Exception falha;
            @Override protected Integer doInBackground() {
                try { return repo.atualizarSituacoes(); } catch (Exception e) { falha = e; return 0; }
            }
            @Override protected void done() {
                carregar();
                int n = 0;
                try { n = get(); } catch (Exception ignored) { }
                lblAtual.setText(falha != null ? "sem conexão com a nuvem" : "atualizado " + new SimpleDateFormat("HH:mm:ss").format(new java.util.Date())
                        + (n > 0 ? " - " + n + " mudança(s)" : ""));
                lblAtual.setForeground(falha != null ? VERMELHO : n > 0 ? VERDE : Color.DARK_GRAY);
                if (n > 0) Toolkit.getDefaultToolkit().beep();
                if (falha != null && avisarErro)
                    JOptionPane.showMessageDialog(TelaPedidoKremer.this, falha.getMessage(), "Pedido à Kremer", JOptionPane.WARNING_MESSAGE);
            }
        }.execute();
    }

    private void reenviar() {
        int r = tPedidos.getSelectedRow();
        if (r < 0) { JOptionPane.showMessageDialog(this, "Selecione um pedido na lista."); return; }
        Pedido p = pedidos.get(tPedidos.convertRowIndexToModel(r));
        if (p.enviado) { JOptionPane.showMessageDialog(this, "Este pedido já chegou à nuvem."); return; }
        new SwingWorker<Void, Void>() {
            Exception falha;
            @Override protected Void doInBackground() { try { repo.enviar(p.uuid); } catch (Exception e) { falha = e; } return null; }
            @Override protected void done() {
                carregar();
                JOptionPane.showMessageDialog(TelaPedidoKremer.this, falha == null ? "Pedido enviado à Kremer." : "Ainda não foi: " + falha.getMessage(),
                        "Pedido à Kremer", falha == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            }
        }.execute();
    }

    // =====================================================================
    private static DefaultTableModel modelo(String... cols) {
        return new DefaultTableModel(cols, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
    }

    private static JTable tabela(DefaultTableModel m) {
        JTable t = new JTable(m);
        estilo(t);
        return t;
    }

    private static void estilo(JTable t) {
        t.setRowHeight(22);
        t.setFont(new Font("SansSerif", Font.PLAIN, 13));
        t.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setFillsViewportHeight(true);
    }
}
