package visao;

import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * 1.12.1: quando a SEFAZ rejeita a NFC-e / NF-e pelo NCM (ex.: "Rejeicao 778 - Informado NCM inexistente [nItem:1]"),
 * mostra o(s) produto(s) com o NCM recusado, um campo para o NCM novo e o botao de pesquisa na internet
 * (a mesma do Faturamento). O NCM corrigido e gravado no cadastro do produto e a nota pode ser transmitida de novo
 * (com o mesmo numero).
 */
public final class DialogoNcmRejeitado extends JDialog {

    private static final Pattern N_ITEM = Pattern.compile("nItem\\s*[:=]\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    /** Resultado do dialogo. */
    public enum Acao { CANCELADO, GRAVADO, GRAVADO_TRANSMITIR }

    private Acao acao = Acao.CANCELADO;
    private final List<fiscal.ItemNfce> itens;
    private final List<JTextField> campos = new ArrayList<>();
    private final List<JLabel> avisos = new ArrayList<>();

    /** true se algum erro da SEFAZ fala de NCM (cStat 778 ou o texto "NCM"). */
    public static boolean ehRejeicaoNcm(List<String> erros) {
        for (String e : erros) {
            String t = e == null ? "" : e.toUpperCase();
            if (t.contains("778") && t.contains("REJEI")) return true;
            if (t.contains("NCM") && (t.contains("REJEI") || t.contains("INEXISTENTE") || t.contains("INVALID"))) return true;
        }
        return false;
    }

    /** Itens que a SEFAZ apontou (nItem); sem nItem no retorno = todos os itens. So produtos do cadastro, sem repetir. */
    static List<fiscal.ItemNfce> itensApontados(List<String> erros, List<fiscal.ItemNfce> enviados) {
        Map<Integer, fiscal.ItemNfce> porProduto = new LinkedHashMap<>();
        boolean achouNItem = false;
        for (String e : erros) {
            if (e == null || !e.toUpperCase().contains("NCM")) continue;
            Matcher m = N_ITEM.matcher(e);
            while (m.find()) {
                achouNItem = true;
                int n = Integer.parseInt(m.group(1));
                if (n >= 1 && n <= enviados.size()) {
                    fiscal.ItemNfce it = enviados.get(n - 1);
                    if (it.idProduto > 0) porProduto.putIfAbsent(it.idProduto, it);
                }
            }
        }
        if (!achouNItem) for (fiscal.ItemNfce it : enviados) if (it.idProduto > 0) porProduto.putIfAbsent(it.idProduto, it);
        return new ArrayList<>(porProduto.values());
    }

    /**
     * Abre o dialogo se a rejeicao for de NCM.
     * @return CANCELADO (nao era NCM, ou o usuario fechou), GRAVADO ou GRAVADO_TRANSMITIR.
     */
    public static Acao corrigir(Component pai, List<String> erros, List<fiscal.ItemNfce> enviados) {
        if (erros == null || enviados == null || !ehRejeicaoNcm(erros)) return Acao.CANCELADO;
        List<fiscal.ItemNfce> itens = itensApontados(erros, enviados);
        if (itens.isEmpty()) return Acao.CANCELADO;
        Window w = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        DialogoNcmRejeitado d = new DialogoNcmRejeitado(w, itens, erros);
        d.setVisible(true);
        return d.acao;
    }

    private DialogoNcmRejeitado(Window pai, List<fiscal.ItemNfce> itens, List<String> erros) {
        super(pai, "NCM recusado pela SEFAZ", ModalityType.APPLICATION_MODAL);
        this.itens = itens;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel raiz = new JPanel(new BorderLayout(10, 10));
        raiz.setBorder(new EmptyBorder(14, 16, 12, 16));

        String motivo = "";
        for (String e : erros) if (e != null && e.toUpperCase().contains("NCM")) { motivo = e.trim(); break; }
        JLabel topo = new JLabel("<html><div style='width:560px'><b style='color:#B00020'>A SEFAZ recusou o NCM "
                + (itens.size() == 1 ? "deste produto" : "destes produtos") + ".</b><br>"
                + esc(motivo) + "<br><br>O NCM pode estar errado ou não existir mais na tabela oficial. "
                + "Digite o NCM correto ou clique em <b>Pesquisar na internet</b>. "
                + "Ele será gravado no <b>cadastro do produto</b>.</div></html>");
        raiz.add(topo, BorderLayout.NORTH);

        JPanel lista = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        int y = 0;
        for (fiscal.ItemNfce it : itens) {
            g.gridy = y++; g.gridx = 0; g.gridwidth = 4; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
            lista.add(new JLabel("<html><b>" + it.idProduto + " - " + esc(it.descricao) + "</b>"
                    + "&nbsp;&nbsp;NCM recusado: <b style='color:#B00020'>" + esc(faturamento.NcmPublico.formatar(it.ncm)) + "</b></html>"), g);

            g.gridy = y++; g.gridwidth = 1; g.fill = GridBagConstraints.NONE; g.weightx = 0;
            g.gridx = 0;
            lista.add(new JLabel("NCM novo:"), g);
            JTextField tf = new JTextField(12);
            tf.setFont(tf.getFont().deriveFont(Font.BOLD, tf.getFont().getSize2D() + 2f));
            tf.setMinimumSize(tf.getPreferredSize());
            campos.add(tf);
            g.gridx = 1;
            lista.add(tf, g);
            JButton pesquisar = new JButton("Pesquisar na internet");
            g.gridx = 2;
            lista.add(pesquisar, g);
            JLabel aviso = new JLabel(" ");
            avisos.add(aviso);
            g.gridx = 3; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
            lista.add(aviso, g);

            pesquisar.addActionListener(e -> {
                String escolhido = faturamento.NcmPublico.pesquisar(this, it.descricao, tf.getText().trim().isEmpty() ? it.ncm : tf.getText());
                if (escolhido != null) {
                    tf.setText(faturamento.NcmPublico.formatar(escolhido));
                    conferir(tf, aviso);
                }
            });
            tf.addActionListener(e -> conferir(tf, aviso));
            tf.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusLost(java.awt.event.FocusEvent e) { conferir(tf, aviso); }
            });

            g.gridy = y++; g.gridx = 0; g.gridwidth = 4;
            lista.add(new JSeparator(), g);
        }
        JScrollPane rolagem = new JScrollPane(lista);
        rolagem.setBorder(null);
        rolagem.setPreferredSize(new Dimension(640, Math.min(360, 40 + itens.size() * 100)));
        raiz.add(rolagem, BorderLayout.CENTER);

        JButton gravarTransmitir = new JButton("Gravar e transmitir de novo");
        JButton gravar = new JButton("Só gravar");
        JButton cancelar = new JButton("Cancelar");
        gravarTransmitir.setFont(gravarTransmitir.getFont().deriveFont(Font.BOLD));
        gravarTransmitir.addActionListener(e -> salvar(Acao.GRAVADO_TRANSMITIR));
        gravar.addActionListener(e -> salvar(Acao.GRAVADO));
        cancelar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        botoes.add(cancelar);
        botoes.add(gravar);
        botoes.add(gravarTransmitir);
        raiz.add(botoes, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(gravarTransmitir);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setContentPane(raiz);
        pack();
        setLocationRelativeTo(pai);
        SwingUtilities.invokeLater(() -> { if (!campos.isEmpty()) campos.get(0).requestFocusInWindow(); });
    }

    /** Confere o NCM digitado na tabela oficial (em segundo plano) e mostra a descricao ao lado. */
    private void conferir(JTextField tf, JLabel aviso) {
        String n = tf.getText().replaceAll("[^0-9]", "");
        if (n.isEmpty()) { aviso.setText(" "); return; }
        if (n.length() != 8) {
            aviso.setText("<html><font color='#B00020'>O NCM tem 8 números.</font></html>");
            return;
        }
        aviso.setText("conferindo na tabela oficial...");
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() { return faturamento.NcmPublico.descricaoOficial(n); }
            @Override protected void done() {
                String d;
                try { d = get(); } catch (Exception e) { d = null; }
                if (!n.equals(tf.getText().replaceAll("[^0-9]", ""))) return;   // mudou enquanto conferia
                if (d == null) aviso.setText("<html><font color='#8A6D00'>Não deu para conferir agora (sem internet).</font></html>");
                else if (d.isEmpty()) aviso.setText("<html><font color='#B00020'><b>Não existe</b> na tabela oficial vigente.</font></html>");
                else aviso.setText("<html><font color='#107E3E'>OK: " + esc(d.length() > 60 ? d.substring(0, 60) + "..." : d) + "</font></html>");
            }
        }.execute();
    }

    private void salvar(Acao depois) {
        List<String> novos = new ArrayList<>();
        for (int i = 0; i < itens.size(); i++) {
            String n = campos.get(i).getText().replaceAll("[^0-9]", "");
            if (!fiscal.EmissorNfceService.ncmValido(n)) {
                JOptionPane.showMessageDialog(this, "Digite o NCM novo (8 números) de:\n" + itens.get(i).idProduto + " - " + itens.get(i).descricao,
                        "NCM", JOptionPane.WARNING_MESSAGE);
                campos.get(i).requestFocusInWindow();
                return;
            }
            if (n.equals(itens.get(i).ncm == null ? "" : itens.get(i).ncm.replaceAll("[^0-9]", ""))) {
                JOptionPane.showMessageDialog(this, "O NCM de " + itens.get(i).descricao + " é o mesmo que a SEFAZ recusou.\n"
                        + "Use Pesquisar na internet para achar o NCM vigente.", "NCM", JOptionPane.WARNING_MESSAGE);
                campos.get(i).requestFocusInWindow();
                return;
            }
            novos.add(n);
        }
        fiscal.EmissorNfceService gravador = new fiscal.EmissorNfceService();
        for (int i = 0; i < itens.size(); i++) {
            try {
                gravador.gravarNcm(itens.get(i).idProduto, novos.get(i));
                itens.get(i).ncm = novos.get(i);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível gravar o NCM de " + itens.get(i).descricao + ":\n" + e.getMessage(),
                        "NCM", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        acao = depois;
        dispose();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
