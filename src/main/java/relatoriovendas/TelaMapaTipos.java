package relatoriovendas;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Menu: Relatorios > Fechamento Fiscal por Tipo de Produto (litros)
 * Execucao isolada: java -cp NewSystemV1.jar relatoriovendas.TelaMapaTipos
 */
public class TelaMapaTipos extends PainelRelatorio {

    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MM/yyyy");
    private JTextField txtImpostos;

    public TelaMapaTipos(String usuario) {
        super(usuario, "Fechamento Fiscal por Tipo de Produto (litros)",
                "Saldo do mês anterior  +  NF-e fábrica  -  NF-e loja  -  cupons  =  saldo do mês, por tipo (Pilsen, Escuro, Vinho, IPA...).");
        rbSintetico.setText("Cupons somados por dia");
        rbAnalitico.setText("Cupom a cupom");
        // padrao: mes anterior inteiro (fechamento)
        LocalDate p = LocalDate.now().minusMonths(1).withDayOfMonth(1);
        txtIni.setText(p.format(DIA));
        txtFim.setText(p.withDayOfMonth(p.lengthOfMonth()).format(DIA));
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        txtImpostos = new JTextField("4,50", 5);
        txtImpostos.setToolTipText("Percentual de impostos sobre o valor das NF-e da loja (0 = não mostra)");
        JButton bTipos = new JButton("Tipos dos produtos...");
        bTipos.setToolTipText("Qual produto é Pilsen, Escuro, Vinho... e quantos litros tem cada unidade");
        bTipos.addActionListener(e -> new DialogoTipos(SwingUtilities.getWindowAncestor(this)).setVisible(true));
        JButton bSaldo = new JButton("Saldo inicial do mês...");
        bSaldo.setToolTipText("Saldo em litros, por tipo, no 1º dia do mês (ex.: SALDO AGOSTO para o fechamento de setembro)");
        bSaldo.addActionListener(e -> {
            YearMonth m;
            try { m = YearMonth.from(LocalDate.parse(txtIni.getText().trim(), DIA)); } catch (Exception ex) { m = YearMonth.now(); }
            new DialogoSaldo(SwingUtilities.getWindowAncestor(this), m, usuario).setVisible(true);
        });
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(txtImpostos);
        l1.add(new JLabel("%  sobre o valor das NF-e da loja        "));
        l1.add(bTipos);
        l1.add(bSaldo);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Impostos:"), c);
        c.gridx = 1; p.add(l1, c);
        return linha + 1;
    }

    @Override protected String validar() {
        try { percentual(); return null; } catch (Exception e) { return "Percentual de impostos inválido."; }
    }

    private BigDecimal percentual() {
        String s = txtImpostos.getText().trim().replace("%", "").replace(".", "").replace(',', '.');
        return s.isEmpty() ? BigDecimal.ZERO : new BigDecimal(s);
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        MapaTiposRepository.Filtro f = new MapaTiposRepository.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        f.percImpostos = percentual();
        return new MapaTiposRepository().gerar(f);
    }

    static BigDecimal numero(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        String s = o.toString().trim();
        if (s.isEmpty()) return BigDecimal.ZERO;
        if (s.contains(",")) s = s.replace(".", "").replace(',', '.');
        return new BigDecimal(s);
    }

    // =====================================================================
    //  TIPOS DOS PRODUTOS
    // =====================================================================
    static class DialogoTipos extends JDialog {
        private final List<MapaTiposRepository.TipoProduto> lista = new ArrayList<>();
        private final Set<Integer> alterados = new java.util.HashSet<>();
        private final ModeloTipos modelo = new ModeloTipos();
        private final JTable tabela = new JTable(modelo);
        private final JTextField txtBusca = new JTextField(24);
        private final JCheckBox ckSoComTipo = new JCheckBox("Só produtos com tipo", true);
        private final TableRowSorter<ModeloTipos> sorter = new TableRowSorter<>(modelo);

        DialogoTipos(Window dono) {
            super(dono, "Tipos dos produtos (fechamento em litros)", ModalityType.APPLICATION_MODAL);
            JPanel p = new JPanel(new BorderLayout(6, 6));
            p.setBorder(new EmptyBorder(8, 8, 8, 8));
            p.add(new JLabel("<html>Escolha o <b>tipo</b> de cada produto (vazio = não entra no fechamento) e quantos "
                    + "<b>litros</b> tem 1 unidade do produto (chopp vendido em litro = 1; barril de 50 L em UN = 50).<br>"
                    + "\"Sugerido\" = tipo achado pela descrição; ao salvar ele fica gravado.</html>"), BorderLayout.NORTH);

            JComboBox<String> combo = new JComboBox<>();
            combo.setEditable(true);
            combo.addItem("");
            for (String t : MapaTiposRepository.TIPOS_PADRAO) combo.addItem(t);
            tabela.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(combo));
            tabela.setRowHeight(22);
            tabela.setRowSorter(sorter);
            tabela.setSurrendersFocusOnKeystroke(true);
            int[] larg = {70, 330, 50, 100, 70, 80};
            for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);

            JPanel filtro = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            filtro.add(new JLabel("Procurar:"));
            filtro.add(txtBusca);
            filtro.add(ckSoComTipo);
            txtBusca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
            });
            ckSoComTipo.addActionListener(e -> filtrar());
            JPanel centro = new JPanel(new BorderLayout(4, 4));
            centro.add(filtro, BorderLayout.NORTH);
            centro.add(new JScrollPane(tabela), BorderLayout.CENTER);
            p.add(centro, BorderLayout.CENTER);

            JButton bSalvar = new JButton("Salvar");
            JButton bFechar = new JButton("Fechar");
            bSalvar.addActionListener(e -> salvar());
            bFechar.addActionListener(e -> dispose());
            JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            bts.add(bSalvar);
            bts.add(bFechar);
            p.add(bts, BorderLayout.SOUTH);
            setContentPane(p);
            setSize(820, 560);
            setLocationRelativeTo(dono);
            carregar();
        }

        private void carregar() {
            try {
                lista.clear();
                lista.addAll(MapaTiposRepository.listarProdutos());
                alterados.clear();
                modelo.fireTableDataChanged();
                filtrar();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível carregar os produtos:\n" + e.getMessage(), "Tipos", JOptionPane.ERROR_MESSAGE);
            }
        }

        private void filtrar() {
            String b = txtBusca.getText().trim().toUpperCase(Locale.ROOT);
            boolean so = ckSoComTipo.isSelected();
            sorter.setRowFilter(new RowFilter<ModeloTipos, Integer>() {
                @Override public boolean include(Entry<? extends ModeloTipos, ? extends Integer> e) {
                    MapaTiposRepository.TipoProduto t = lista.get(e.getIdentifier());
                    if (so && t.tipo.isEmpty() && !alterados.contains(t.controle)) return false;
                    return b.isEmpty() || t.descricao.toUpperCase(Locale.ROOT).contains(b) || t.codigo.contains(b);
                }
            });
        }

        private void salvar() {
            if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
            List<MapaTiposRepository.TipoProduto> gravar = new ArrayList<>();
            for (MapaTiposRepository.TipoProduto t : lista) {
                // grava: o que foi mexido, os sugeridos (passam a valer fixos) e os ja gravados
                if (alterados.contains(t.controle) || t.gravado || !t.tipo.isEmpty()) gravar.add(t);
            }
            try {
                MapaTiposRepository.gravarTipos(gravar);
                JOptionPane.showMessageDialog(this, gravar.size() + " produto(s) gravado(s).", "Tipos", JOptionPane.INFORMATION_MESSAGE);
                carregar();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível gravar:\n" + e.getMessage(), "Tipos", JOptionPane.ERROR_MESSAGE);
            }
        }

        private class ModeloTipos extends AbstractTableModel {
            final String[] cols = {"Código", "Descrição", "Un", "Tipo", "Litros / un", "Situação"};
            @Override public int getRowCount() { return lista.size(); }
            @Override public int getColumnCount() { return cols.length; }
            @Override public String getColumnName(int c) { return cols[c]; }
            @Override public boolean isCellEditable(int l, int c) { return c == 3 || c == 4; }
            @Override public Object getValueAt(int l, int c) {
                MapaTiposRepository.TipoProduto t = lista.get(l);
                switch (c) {
                    case 0: return t.codigo;
                    case 1: return t.descricao;
                    case 2: return t.unidade;
                    case 3: return t.tipo;
                    case 4: return RelatorioTabela.qtd(t.litros);
                    default: return alterados.contains(t.controle) ? "ALTERADO" : t.gravado ? "Gravado" : t.tipo.isEmpty() ? "" : "Sugerido";
                }
            }
            @Override public void setValueAt(Object v, int l, int c) {
                MapaTiposRepository.TipoProduto t = lista.get(l);
                try {
                    if (c == 3) t.tipo = v == null ? "" : v.toString().trim().toUpperCase(Locale.ROOT);
                    if (c == 4) {
                        BigDecimal n = numero(v);
                        if (n.signum() <= 0) throw new NumberFormatException();
                        t.litros = n;
                    }
                    if (t.tipo.length() > 20) t.tipo = t.tipo.substring(0, 20);
                    alterados.add(t.controle);
                    fireTableRowsUpdated(l, l);
                } catch (Exception e) {
                    Toolkit.getDefaultToolkit().beep();
                }
            }
        }
    }

    // =====================================================================
    //  SALDO INICIAL DO MES
    // =====================================================================
    static class DialogoSaldo extends JDialog {
        private final String usuario;
        private final JTextField txtMes = new JTextField(7);
        private final List<String> tipos = new ArrayList<>();
        private final Map<String, BigDecimal> valores = new HashMap<>();
        private final JLabel lblOrigem = new JLabel(" ");
        private final AbstractTableModel modelo = new AbstractTableModel() {
            @Override public int getRowCount() { return tipos.size(); }
            @Override public int getColumnCount() { return 2; }
            @Override public String getColumnName(int c) { return c == 0 ? "Tipo" : "Saldo (litros)"; }
            @Override public boolean isCellEditable(int l, int c) { return c == 1; }
            @Override public Object getValueAt(int l, int c) {
                return c == 0 ? tipos.get(l) : RelatorioTabela.qtd(valores.getOrDefault(tipos.get(l), BigDecimal.ZERO));
            }
            @Override public void setValueAt(Object v, int l, int c) {
                try { valores.put(tipos.get(l), numero(v)); fireTableRowsUpdated(l, l); }
                catch (Exception e) { Toolkit.getDefaultToolkit().beep(); }
            }
        };
        private final JTable tabela = new JTable(modelo);

        DialogoSaldo(Window dono, YearMonth mes, String usuario) {
            super(dono, "Saldo inicial do mês (litros por tipo)", ModalityType.APPLICATION_MODAL);
            this.usuario = usuario;
            txtMes.setText(mes.format(MES));
            JPanel p = new JPanel(new BorderLayout(6, 6));
            p.setBorder(new EmptyBorder(8, 8, 8, 8));
            JPanel topo = new JPanel(new BorderLayout(4, 4));
            topo.add(new JLabel("<html>Saldo em litros no <b>1º dia do mês</b> (na planilha: \"SALDO AGOSTO\" para o fechamento de setembro).<br>"
                    + "Informe uma vez: os meses seguintes saem calculados a partir dele. Pode ser negativo.</html>"), BorderLayout.NORTH);
            JPanel lm = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            lm.add(new JLabel("Mês (mm/aaaa):"));
            lm.add(txtMes);
            JButton bLer = new JButton("Carregar");
            bLer.addActionListener(e -> carregar());
            lm.add(bLer);
            topo.add(lm, BorderLayout.CENTER);
            topo.add(lblOrigem, BorderLayout.SOUTH);
            p.add(topo, BorderLayout.NORTH);
            tabela.setRowHeight(22);
            tabela.setSurrendersFocusOnKeystroke(true);
            p.add(new JScrollPane(tabela), BorderLayout.CENTER);

            JButton bSalvar = new JButton("Salvar saldo");
            JButton bApagar = new JButton("Apagar (voltar a calcular)");
            JButton bFechar = new JButton("Fechar");
            bSalvar.addActionListener(e -> salvar());
            bApagar.addActionListener(e -> apagar());
            bFechar.addActionListener(e -> dispose());
            JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            bts.add(bSalvar);
            bts.add(bApagar);
            bts.add(bFechar);
            p.add(bts, BorderLayout.SOUTH);
            setContentPane(p);
            setSize(520, 470);
            setLocationRelativeTo(dono);
            carregar();
        }

        private YearMonth mes() {
            return YearMonth.parse(txtMes.getText().trim(), MES);
        }

        private void carregar() {
            try {
                YearMonth m = mes();
                MapaTiposRepository rep = new MapaTiposRepository();
                Map<String, BigDecimal> s = rep.saldoSugerido(m);
                Set<String> ts = new LinkedHashSet<>(java.util.Arrays.asList(MapaTiposRepository.TIPOS_PADRAO));
                for (MapaTiposRepository.TipoProduto t : MapaTiposRepository.listarProdutos()) if (!t.tipo.isEmpty()) ts.add(t.tipo);
                ts.addAll(s.keySet());
                tipos.clear();
                tipos.addAll(ts);
                valores.clear();
                valores.putAll(s);
                lblOrigem.setText("Saldo de " + MapaTiposRepository.nomeMes(m) + "/" + m.getYear() + ": " + rep.getOrigemSaldo());
                modelo.fireTableDataChanged();
            } catch (java.time.format.DateTimeParseException e) {
                JOptionPane.showMessageDialog(this, "Mês inválido. Use mm/aaaa.", "Saldo", JOptionPane.WARNING_MESSAGE);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível carregar:\n" + e.getMessage(), "Saldo", JOptionPane.ERROR_MESSAGE);
            }
        }

        private void salvar() {
            if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
            try {
                YearMonth m = mes();
                Map<String, BigDecimal> g = new HashMap<>();
                for (String t : tipos) g.put(t, valores.getOrDefault(t, BigDecimal.ZERO));
                MapaTiposRepository.gravarSaldo(m, g, usuario);
                JOptionPane.showMessageDialog(this, "Saldo de " + MapaTiposRepository.nomeMes(m) + "/" + m.getYear() + " gravado.",
                        "Saldo", JOptionPane.INFORMATION_MESSAGE);
                carregar();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível gravar:\n" + e.getMessage(), "Saldo", JOptionPane.ERROR_MESSAGE);
            }
        }

        private void apagar() {
            try {
                YearMonth m = mes();
                if (JOptionPane.showConfirmDialog(this, "Apagar o saldo informado de " + m.format(MES)
                        + "?\nO saldo deste mês volta a ser calculado pelo mês anterior.", "Saldo", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                MapaTiposRepository.apagarSaldo(m);
                carregar();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Não foi possível apagar:\n" + e.getMessage(), "Saldo", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Fechamento Fiscal por Tipo de Produto");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new TelaMapaTipos(System.getProperty("user.name")));
            f.setSize(1250, 780);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
