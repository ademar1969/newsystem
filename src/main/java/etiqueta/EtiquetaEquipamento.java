package etiqueta;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.10.0 - Etiqueta dos EQUIPAMENTOS CONTROLADOS (chopeira, cilindro, barril, transformador...): uma etiqueta por
 * unidade com a descricao, o numero da unidade (e a placa de ativo) e o CODIGO DE BARRAS da unidade - o mesmo codigo
 * que o Controle de Equipamentos e o Controle de Anexos leem com o leitor.
 */
public final class EtiquetaEquipamento {

    private EtiquetaEquipamento() { }

    /** Dados da etiqueta de uma unidade (codigo de barras = identificacao). */
    public static ImpressoraEtiqueta.Dados dados(Unidade u, int copias) {
        String desc = u.descricao == null ? "" : u.descricao.trim();
        String placa = u.placaAtivo == null || u.placaAtivo.trim().isEmpty() ? "" : "  PLACA " + u.placaAtivo.trim();
        String texto = desc + "\nNº " + nv(u.identificacao) + placa;
        return ImpressoraEtiqueta.Dados.textoLivre(texto, nv(u.identificacao), copias);
    }

    /** Imprime as etiquetas das unidades (fora da tela) e guarda no historico do ETQ. */
    public static void imprimir(Component pai, String usuario, List<Unidade> unidades, int copias) {
        if (unidades.isEmpty()) {
            JOptionPane.showMessageDialog(pai, "Selecione um ou mais equipamentos.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!Files.exists(ConfigEtiqueta.ARQUIVO)) {
            JOptionPane.showMessageDialog(pai, "Configure a impressora de etiquetas primeiro:\n"
                    + "Estoque > Impressão de Etiquetas (ETQ) > aba Impressora.", "Etiquetas", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<ImpressoraEtiqueta.Dados> lista = new ArrayList<>();
        for (Unidade u : unidades) lista.add(dados(u, copias));
        ConfigEtiqueta cfg = ConfigEtiqueta.carregar();
        Cursor antes = pai.getCursor();
        pai.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Integer, Void>() {
            String erroHistorico;

            @Override protected Integer doInBackground() throws Exception {
                int n = ImpressoraEtiqueta.imprimir(cfg, lista);
                erroHistorico = new EtiquetaRepository().gravarLote(usuario, "Equipamentos", lista);
                return n;
            }

            @Override protected void done() {
                pai.setCursor(antes);
                try {
                    int n = get();
                    JOptionPane.showMessageDialog(pai, n + " etiqueta(s) de equipamento enviada(s) para a impressora."
                                    + (erroHistorico != null ? "\n\n(Histórico: " + erroHistorico + ")" : ""),
                            "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(pai, "Não foi possível imprimir:\n" + t.getMessage(), "Etiquetas", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Pergunta quantas copias de cada e imprime. */
    public static void perguntarEImprimir(Component pai, String usuario, List<Unidade> unidades) {
        if (unidades.isEmpty()) {
            JOptionPane.showMessageDialog(pai, "Selecione um ou mais equipamentos na lista.", "Etiquetas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JSpinner sp = new JSpinner(new SpinnerNumberModel(1, 1, 50, 1));
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("<html>" + unidades.size() + " equipamento(s) - etiqueta com o <b>código de barras</b> de cada unidade.<br>"
                + "Cópias de cada etiqueta:</html>"), BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(pai, p, "Etiquetas dos equipamentos", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        imprimir(pai, usuario, unidades, (Integer) sp.getValue());
    }

    // =====================================================================
    // Aba "Equipamentos" do modulo ETQ
    // =====================================================================

    /** Lista de todas as unidades (chopeiras, cilindros, barris...) com filtro, previa e impressao. */
    public static class Painel extends JPanel {
        private final String usuario;
        private final Modelo modelo = new Modelo();
        private final JTable tabela = new JTable(modelo);
        private final JTextField txtFiltro = new JTextField(22);
        private final JComboBox<String> cbSituacao = new JComboBox<>(new String[]{"Todas", "Disponíveis (na empresa)", "Com cliente", "Na fábrica"});
        private final JSpinner spCopias = new JSpinner(new SpinnerNumberModel(1, 1, 50, 1));
        private final PreviaEtiqueta previa = new PreviaEtiqueta(ConfigEtiqueta.carregar());
        private final JLabel lblTotal = new JLabel(" ");
        private List<Unidade> todas = new ArrayList<>();

        public Painel(String usuario) {
            super(new BorderLayout(6, 6));
            this.usuario = usuario;
            setBorder(new EmptyBorder(6, 6, 6, 6));
            JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            topo.add(new JLabel("Procurar (descrição, nº, placa, cliente):"));
            topo.add(txtFiltro);
            topo.add(cbSituacao);
            JButton bAtualizar = new JButton("Atualizar");
            topo.add(bAtualizar);
            topo.add(lblTotal);
            add(topo, BorderLayout.NORTH);

            tabela.setAutoCreateRowSorter(true);
            tabela.setRowHeight(22);
            tabela.setFillsViewportHeight(true);
            tabela.getSelectionModel().addListSelectionListener(e -> mostrarPrevia());
            add(new JScrollPane(tabela), BorderLayout.CENTER);

            previa.setPreferredSize(new Dimension(300, 200));
            JPanel dir = new JPanel(new BorderLayout(4, 4));
            dir.setBorder(BorderFactory.createTitledBorder("Prévia"));
            dir.add(previa, BorderLayout.CENTER);
            dir.add(new JLabel("<html><small>Código de barras = nº da unidade<br>(o leitor acha o equipamento)</small></html>"), BorderLayout.SOUTH);
            add(dir, BorderLayout.EAST);

            JPanel sul = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            JButton bTodas = new JButton("Selecionar todas");
            JButton bImp = new JButton("Imprimir etiquetas selecionadas");
            bImp.setFont(bImp.getFont().deriveFont(Font.BOLD));
            sul.add(bTodas);
            sul.add(new JLabel("   Cópias de cada:"));
            sul.add(spCopias);
            sul.add(bImp);
            sul.add(new JLabel("   Ctrl/Shift + clique seleciona várias"));
            add(sul, BorderLayout.SOUTH);

            bAtualizar.addActionListener(e -> carregar());
            txtFiltro.addActionListener(e -> filtrar());
            txtFiltro.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
            });
            cbSituacao.addActionListener(e -> filtrar());
            bTodas.addActionListener(e -> tabela.selectAll());
            bImp.addActionListener(e -> {
                try { spCopias.commitEdit(); } catch (Exception ignorado) { }
                imprimir(this, usuario, selecionadas(), (Integer) spCopias.getValue());
            });
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && todas.isEmpty()) carregar();
            });
        }

        void carregar() {
            lblTotal.setText("carregando...");
            new SwingWorker<List<Unidade>, Void>() {
                @Override protected List<Unidade> doInBackground() throws Exception {
                    return new EquipamentoRepository(usuario).listar(null, null, null);
                }

                @Override protected void done() {
                    try {
                        setDados(get());
                    } catch (Exception e) {
                        Throwable t = e.getCause() != null ? e.getCause() : e;
                        lblTotal.setText("erro: " + t.getMessage());
                    }
                }
            }.execute();
        }

        /** Tambem usado nos testes. */
        void setDados(List<Unidade> l) {
            todas = new ArrayList<>();
            for (Unidade u : l) if (!u.semUnidade()) todas.add(u);
            filtrar();
        }

        private void filtrar() {
            String f = txtFiltro.getText().trim().toUpperCase(Locale.ROOT);
            int s = cbSituacao.getSelectedIndex();
            List<Unidade> v = new ArrayList<>();
            for (Unidade u : todas) {
                if (s == 1 && !u.disponivel()) continue;
                if (s == 2 && !u.comCliente()) continue;
                if (s == 3 && !u.noFornecedor()) continue;
                String tudo = (nv(u.descricao) + " " + nv(u.identificacao) + " " + nv(u.placaAtivo) + " " + nv(u.clienteNome)).toUpperCase(Locale.ROOT);
                if (!f.isEmpty() && !tudo.contains(f)) continue;
                v.add(u);
            }
            modelo.set(v);
            lblTotal.setText(v.size() + " de " + todas.size() + " equipamento(s)");
            if (!v.isEmpty()) tabela.setRowSelectionInterval(0, 0);
            mostrarPrevia();
        }

        private List<Unidade> selecionadas() {
            List<Unidade> l = new ArrayList<>();
            for (int r : tabela.getSelectedRows()) l.add(modelo.dados.get(tabela.convertRowIndexToModel(r)));
            return l;
        }

        private void mostrarPrevia() {
            List<Unidade> s = selecionadas();
            previa.mostrar(ConfigEtiqueta.carregar(), s.isEmpty() ? null : dados(s.get(0), 1));
        }
    }

    private static class Modelo extends AbstractTableModel {
        private static final String[] COLS = {"Equipamento", "Nº / código de barras", "Placa ativo", "Situação", "Cliente"};
        List<Unidade> dados = new ArrayList<>();

        void set(List<Unidade> l) { dados = l; fireTableDataChanged(); }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            Unidade u = dados.get(r);
            switch (c) {
                case 0: return nv(u.descricao);
                case 1: return nv(u.identificacao);
                case 2: return nv(u.placaAtivo);
                case 3: return u.situacaoTexto();
                case 4: return u.comCliente() ? nv(u.clienteNome) : u.noFornecedor() ? "FÁBRICA: " + nv(u.fornecedorNome) : "";
                default: return "";
            }
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
