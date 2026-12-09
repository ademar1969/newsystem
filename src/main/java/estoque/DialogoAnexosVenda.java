package estoque;

import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.10.0 - CONTROLE DE ANEXOS (opcional): depois de gravar a venda, le com o leitor o codigo de barras da chopeira, do
 * barril, do cilindro de CO2, do transformador... Cada unidade lida vai para o cliente ligada a venda, e tudo fica no
 * campo "Acompanha" (observacao) da chopeira e no historico do Controle de Anexos.
 */
public class DialogoAnexosVenda extends JDialog {

    /** Produto controlado da venda (ex.: chopeira) com a quantidade e o texto da ficha. */
    public static class Principal {
        public final int controle;
        public final String descricao;
        public final int quantidade;
        public final String acompanha;

        public Principal(int controle, String descricao, int quantidade, String acompanha) {
            this.controle = controle;
            this.descricao = descricao == null ? "" : descricao;
            this.quantidade = Math.max(1, quantidade);
            this.acompanha = acompanha == null ? "" : acompanha;
        }
    }

    /** Uma linha a ler. */
    private class Linha {
        final JComboBox<String> tipo = new JComboBox<>(KitEquipamentoRepository.TIPOS);
        final JLabel esperado = new JLabel();
        final JTextField codigo = new JTextField(14);
        final JLabel resultado = new JLabel(" ");
        Unidade unidade;

        Linha(String t, String esperadoTxt) {
            tipo.setSelectedItem(t);
            esperado.setText(esperadoTxt);
            codigo.setFont(codigo.getFont().deriveFont(Font.BOLD, 14f));
            codigo.setToolTipText("Passe o leitor no código de barras da etiqueta (ou digite e Enter)");
            codigo.addActionListener(e -> { conferir(); proximo(this); });
            codigo.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusLost(java.awt.event.FocusEvent e) { conferir(); }
            });
        }

        void conferir() {
            String c = codigo.getText().trim();
            unidade = null;
            if (c.isEmpty()) { resultado.setText(" "); return; }
            try {
                Unidade u = repo.buscarPorCodigo(c);
                if (u == null) {
                    resultado.setText("código livre (não é equipamento controlado)");
                    resultado.setForeground(new Color(120, 120, 120));
                    return;
                }
                unidade = u;
                boolean ok = u.disponivel() || (u.comCliente() && nomeCliente.equalsIgnoreCase(u.clienteNome == null ? "" : u.clienteNome.trim()));
                resultado.setText(u.identificacao + " - " + (u.descricao == null ? "" : u.descricao.trim()) + "  [" + u.situacaoTexto()
                        + (u.comCliente() ? ": " + u.clienteNome : "") + "]");
                resultado.setForeground(ok ? new Color(46, 125, 50) : new Color(198, 40, 40));
            } catch (Exception e) {
                resultado.setText("erro: " + e.getMessage());
                resultado.setForeground(new Color(198, 40, 40));
            }
        }
    }

    private final EquipamentoRepository repo;
    private final String usuario;
    private final long vendaId;
    private final int idCliente;
    private final String nomeCliente;
    private final List<Principal> principais;
    private final List<Linha> linhas = new ArrayList<>();
    private final JPanel grade = new JPanel(new GridBagLayout());
    private boolean gravado;

    /** Abre (modal). Devolve true se gravou alguma leitura. */
    public static boolean abrir(Component pai, String usuario, long vendaId, int idCliente, String nomeCliente,
                                List<Principal> principais, BigDecimal litros) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        DialogoAnexosVenda d = new DialogoAnexosVenda(w, usuario, vendaId, idCliente, nomeCliente, principais, litros);
        d.setVisible(true);
        return d.gravado;
    }

    DialogoAnexosVenda(Window w, String usuario, long vendaId, int idCliente, String nomeCliente, List<Principal> principais,
                       BigDecimal litros) {
        super(w, "Controle de Anexos - venda " + vendaId, ModalityType.APPLICATION_MODAL);
        this.usuario = usuario;
        this.repo = new EquipamentoRepository(usuario);
        this.vendaId = vendaId;
        this.idCliente = idCliente;
        this.nomeCliente = nomeCliente == null ? "" : nomeCliente.trim().toUpperCase();
        this.principais = principais;

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));
        raiz.add(new JLabel("<html><span style='font-size:13pt'><b>Leitura dos códigos de barras</b></span> - venda " + vendaId
                + (this.nomeCliente.isEmpty() ? "" : " - " + esc(this.nomeCliente)) + "<br>"
                + "Passe o leitor na etiqueta de cada item (chopeira, barril, cilindro, transformador). "
                + (litros != null && litros.signum() > 0 ? "Chopp do pedido: <b>" + KitEquipamentoRepository.qtd(litros) + " L</b>. " : "")
                + "<i>Opcional: deixe em branco o que não for ler.</i></html>"), BorderLayout.NORTH);

        // linhas esperadas: cada chopeira + itens da ficha com "ler codigo" + barril (se tem chopp)
        Map<Integer, List<KitEquipamentoRepository.Item>> fichas = new LinkedHashMap<>();
        List<KitEquipamentoRepository.FaixaCo2> faixas = KitEquipamentoRepository.faixasPadrao();
        try (java.sql.Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            faixas = KitEquipamentoRepository.faixasCo2(c);
            for (Principal p : principais) fichas.put(p.controle, KitEquipamentoRepository.itens(c, p.controle));
        } catch (Exception e) {
            System.err.println("[Anexos] ficha: " + e.getMessage());
        }
        {
            for (Principal p : principais) {
                for (int i = 0; i < p.quantidade; i++) linhas.add(new Linha("CHOPEIRA", p.descricao));
                for (KitEquipamentoRepository.Item it : fichas.getOrDefault(p.controle, new ArrayList<>())) {
                    if (!it.lerCodigo) continue;
                    int q = Math.max(1, it.quantidade.intValue()) * p.quantidade;
                    String desc = it.descricao;
                    if (it.cilindro()) {
                        BigDecimal kg = KitEquipamentoRepository.pesoCo2(faixas, litros);
                        if (kg != null) desc += " " + KitEquipamentoRepository.qtd(kg) + " kg";
                    }
                    for (int k = 0; k < q; k++) linhas.add(new Linha(it.tipo, desc));
                }
            }
        }
        if (litros != null && litros.signum() > 0) linhas.add(new Linha("BARRIL", "BARRIL DE CHOPP"));
        if (linhas.isEmpty()) linhas.add(new Linha("ITEM", ""));
        montarGrade();
        JScrollPane sp = new JScrollPane(grade);
        sp.setPreferredSize(new Dimension(980, Math.min(420, 70 + linhas.size() * 36)));
        raiz.add(sp, BorderLayout.CENTER);

        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JButton bMais = new JButton("+ outra linha"), bGravar = new JButton("Gravar leituras"), bPular = new JButton("Pular (não ler agora)");
        bGravar.setFont(bGravar.getFont().deriveFont(Font.BOLD));
        bMais.addActionListener(e -> { linhas.add(new Linha("BARRIL", "")); montarGrade(); pack(); });
        bGravar.addActionListener(e -> gravar());
        bPular.addActionListener(e -> dispose());
        sul.add(bMais);
        sul.add(bPular);
        sul.add(bGravar);
        raiz.add(sul, BorderLayout.SOUTH);
        setContentPane(raiz);
        getRootPane().setDefaultButton(null);
        pack();
        setLocationRelativeTo(w);
        SwingUtilities.invokeLater(() -> { if (!linhas.isEmpty()) linhas.get(0).codigo.requestFocusInWindow(); });
    }

    private void montarGrade() {
        grade.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        String[] cab = {"Tipo", "Item", "Código de barras", "Equipamento encontrado"};
        for (int i = 0; i < cab.length; i++) {
            c.gridx = i;
            c.gridy = 0;
            JLabel l = new JLabel(cab[i]);
            l.setFont(l.getFont().deriveFont(Font.BOLD));
            grade.add(l, c);
        }
        int y = 1;
        for (Linha l : linhas) {
            c.gridy = y++;
            c.gridx = 0; grade.add(l.tipo, c);
            c.gridx = 1; grade.add(l.esperado, c);
            c.gridx = 2; grade.add(l.codigo, c);
            c.gridx = 3; c.weightx = 1; grade.add(l.resultado, c);
            c.weightx = 0;
        }
        grade.revalidate();
        grade.repaint();
    }

    private void proximo(Linha l) {
        int i = linhas.indexOf(l);
        if (i >= 0 && i + 1 < linhas.size()) linhas.get(i + 1).codigo.requestFocusInWindow();
    }

    private void gravar() {
        List<KitEquipamentoRepository.Anexo> anexos = new ArrayList<>();
        Map<String, List<String>> porTipo = new LinkedHashMap<>();
        for (Linha l : linhas) {
            l.conferir();
            String cod = l.codigo.getText().trim().toUpperCase();
            if (cod.isEmpty()) continue;
            KitEquipamentoRepository.Anexo a = new KitEquipamentoRepository.Anexo();
            a.vendaId = vendaId;
            a.tipo = String.valueOf(l.tipo.getSelectedItem());
            a.codigo = l.unidade != null ? l.unidade.identificacao : cod;
            a.unidadeId = l.unidade == null ? null : l.unidade.id;
            a.descricao = l.unidade != null && l.unidade.descricao != null ? l.unidade.descricao.trim() : l.esperado.getText();
            a.clienteId = idCliente > 0 ? String.valueOf(idCliente) : "";
            a.clienteNome = nomeCliente;
            a.usuario = usuario;
            anexos.add(a);
            porTipo.computeIfAbsent(a.tipo, k -> new ArrayList<>()).add(a.codigo);
        }
        if (anexos.isEmpty()) {
            if (JOptionPane.showConfirmDialog(this, "Nenhum código foi lido. Fechar sem gravar?", "Anexos",
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) dispose();
            return;
        }
        StringBuilder lidos = new StringBuilder("LIDOS: ");
        boolean prim = true;
        for (Map.Entry<String, List<String>> e : porTipo.entrySet()) {
            if (!prim) lidos.append("; ");
            prim = false;
            lidos.append(e.getKey()).append(' ').append(String.join(", ", e.getValue()));
        }
        String acompanhaBase = principais.isEmpty() ? "" : principais.get(0).acompanha;
        String acompanha = (acompanhaBase.isEmpty() ? "" : acompanhaBase + " | ") + lidos;
        List<String> avisos = new ArrayList<>();
        try {
            new KitEquipamentoRepository().gravarAnexos(anexos);
            // o texto completo tambem vai para a venda (chopeira ligada depois pela venda recebe o mesmo texto)
            for (Principal p : principais) {
                EquipamentoRepository.atualizarAcompanhaDaVenda(vendaId, p.controle,
                        (p.acompanha.isEmpty() ? "" : p.acompanha + " | ") + lidos);
            }
            for (KitEquipamentoRepository.Anexo a : anexos) {
                if (a.unidadeId == null) continue;
                String av = repo.enviarUnidadeLida(a.unidadeId, vendaId, a.clienteId, nomeCliente, acompanha);
                if (av != null) avisos.add(av);
            }
            gravado = true;
            JOptionPane.showMessageDialog(this, anexos.size() + " código(s) gravado(s) na venda " + vendaId + ".\n\n" + lidos
                            + (avisos.isEmpty() ? "" : "\n\nAtenção:\n• " + String.join("\n• ", avisos)),
                    "Controle de Anexos", avisos.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            dispose();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível gravar as leituras:\n" + e.getMessage(), "Anexos", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }
}
