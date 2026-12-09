package compras;

import relatoriovendas.RelatorioTabela;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Relatorio "Produtos a Comprar": os produtos marcados com F10 na tela de Vendas.
 * Tela (editar quantidade a comprar e observacao), impressao A4 (PDF), e-mail e impressora termica.
 * Marcar como comprado / voltar para pendente / excluir da lista.
 */
public class TelaProdutosComprar extends JPanel {

    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");

    private final String usuario;
    private final ProdutoComprarRepository repo = new ProdutoComprarRepository();

    private final JComboBox<String> cbSituacao = new JComboBox<>(new String[]{"A comprar (pendentes)", "Já comprados", "Todos"});
    private final JCheckBox chkPeriodo = new JCheckBox("Marcados de", false);
    private final JSpinner spDe = campoData(-30);
    private final JSpinner spAte = campoData(0);
    private final JTextField txtFiltro = new JTextField(18);
    private final Modelo modelo = new Modelo();
    private final JTable tabela = new JTable(modelo);
    private final JLabel lblTotal = new JLabel(" ");

    public TelaProdutosComprar(String usuario) {
        super(new BorderLayout(0, 6));
        this.usuario = usuario == null ? "" : usuario;
        setBorder(new EmptyBorder(8, 10, 8, 10));

        JLabel titulo = new JLabel("Produtos a Comprar");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, titulo.getFont().getSize2D() + 4f));
        JLabel dica = new JLabel("Na tela de Vendas, aperte F10 sobre a linha do produto para colocá-lo nesta lista.");
        dica.setForeground(new Color(0x55, 0x5B, 0x61));
        JPanel cab = new JPanel(new BorderLayout());
        cab.add(titulo, BorderLayout.WEST);
        cab.add(dica, BorderLayout.EAST);

        JButton btnBuscar = new JButton("Buscar");
        btnBuscar.addActionListener(e -> consultar());
        txtFiltro.addActionListener(e -> consultar());
        txtFiltro.setToolTipText("Descrição, código, controle, quem marcou ou observação");
        cbSituacao.addActionListener(e -> consultar());
        chkPeriodo.addActionListener(e -> { spDe.setEnabled(chkPeriodo.isSelected()); spAte.setEnabled(chkPeriodo.isSelected()); });
        spDe.setEnabled(false);
        spAte.setEnabled(false);
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtros.add(new JLabel("Situação:")); filtros.add(cbSituacao);
        filtros.add(Box.createHorizontalStrut(8));
        filtros.add(chkPeriodo); filtros.add(spDe); filtros.add(new JLabel("até")); filtros.add(spAte);
        filtros.add(Box.createHorizontalStrut(8));
        filtros.add(new JLabel("Filtro:")); filtros.add(txtFiltro);
        filtros.add(btnBuscar);

        JPanel topo = new JPanel(new BorderLayout(0, 4));
        topo.add(cab, BorderLayout.NORTH);
        topo.add(filtros, BorderLayout.SOUTH);
        add(topo, BorderLayout.NORTH);

        tabela.setAutoCreateRowSorter(true);
        tabela.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tabela.setRowHeight(Math.max(tabela.getRowHeight(), 24));
        tabela.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int[] larg = {115, 90, 60, 330, 40, 80, 95, 200, 80, 90, 180, 90};
        for (int i = 0; i < larg.length; i++) tabela.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        DefaultTableCellRenderer dir = new DefaultTableCellRenderer();
        dir.setHorizontalAlignment(SwingConstants.RIGHT);
        for (int c : new int[]{5, 8}) tabela.getColumnModel().getColumn(c).setCellRenderer(dir);
        tabela.getColumnModel().getColumn(Modelo.COL_QTD).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                setHorizontalAlignment(SwingConstants.RIGHT);
                setFont(getFont().deriveFont(Font.BOLD));
                if (!s) setBackground(new Color(0xFF, 0xF8, 0xD6));
                return this;
            }
        });
        add(new JScrollPane(tabela), BorderLayout.CENTER);

        JButton btnA4 = botao("Imprimir A4", new Color(0x1F, 0x6F, 0xC5));
        btnA4.setToolTipText("Gera o relatório em PDF (folha A4) e abre para imprimir");
        btnA4.addActionListener(e -> imprimirA4());
        JButton btnEmail = email.EnvioEmail.botao(this::documentoEmail);
        JButton btnTermica = botao("Imprimir na térmica", new Color(0x45, 0x5A, 0x64));
        btnTermica.addActionListener(e -> imprimirTermica());
        JButton btnComprado = botao("Marcar como comprado", new Color(0x2E, 0x7D, 0x32));
        btnComprado.addActionListener(e -> marcarComprado());
        JButton btnPendente = new JButton("Voltar para \"a comprar\"");
        btnPendente.addActionListener(e -> voltarPendente());
        JButton btnExcluir = botao("Excluir da lista", new Color(0xC6, 0x28, 0x28));
        btnExcluir.addActionListener(e -> excluir());

        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        esq.add(btnComprado); esq.add(btnPendente); esq.add(btnExcluir);
        JPanel dirP = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        dirP.add(lblTotal); dirP.add(btnA4); dirP.add(btnEmail); dirP.add(btnTermica);
        JPanel sul = new JPanel(new BorderLayout());
        sul.add(esq, BorderLayout.WEST);
        sul.add(dirP, BorderLayout.EAST);
        JLabel obs = new JLabel("Edite \"Qtd a comprar\" e \"Observação\" na grade. Sem nenhuma linha selecionada, "
                + "a impressão e o e-mail levam a lista inteira; com linhas selecionadas, só elas.");
        obs.setForeground(new Color(0x55, 0x5B, 0x61));
        JPanel baixo = new JPanel(new BorderLayout(0, 2));
        baixo.add(sul, BorderLayout.CENTER);
        baixo.add(obs, BorderLayout.SOUTH);
        add(baixo, BorderLayout.SOUTH);

        // a aba fica aberta no menu: toda vez que ela volta a aparecer, consulta de novo
        // (senao o produto marcado com F10 depois de abrir a aba nao aparecia na lista / no relatorio)
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) consultar();
        });
        consultar();
    }

    // =====================================================================
    private void consultar() {
        String st = cbSituacao.getSelectedIndex() == 0 ? ProdutoComprarRepository.PENDENTE
                : cbSituacao.getSelectedIndex() == 1 ? ProdutoComprarRepository.COMPRADO : null;
        Date de = chkPeriodo.isSelected() ? (Date) spDe.getValue() : null;
        Date ate = chkPeriodo.isSelected() ? (Date) spAte.getValue() : null;
        String f = txtFiltro.getText();
        emSegundoPlano(() -> repo.listar(st, de, ate, f), l -> {
            modelo.definir(l);
            lblTotal.setText("<html><b>" + l.size() + "</b> produto(s)&nbsp;&nbsp;</html>");
        });
    }

    /** Linhas selecionadas (na ordem da tela) ou todas. */
    private List<ProdutoComprarRepository.Item> escolhidos() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        List<ProdutoComprarRepository.Item> l = new ArrayList<>();
        int[] sel = tabela.getSelectedRows();
        if (sel.length == 0) {
            for (int v = 0; v < tabela.getRowCount(); v++) l.add(modelo.lista.get(tabela.convertRowIndexToModel(v)));
        } else {
            for (int v : sel) l.add(modelo.lista.get(tabela.convertRowIndexToModel(v)));
        }
        return l;
    }

    private List<Integer> idsSelecionados() {
        if (tabela.isEditing()) tabela.getCellEditor().stopCellEditing();
        List<Integer> ids = new ArrayList<>();
        for (int v : tabela.getSelectedRows()) ids.add(modelo.lista.get(tabela.convertRowIndexToModel(v)).id);
        if (ids.isEmpty()) JOptionPane.showMessageDialog(this, "Selecione os produtos na grade.", "Produtos a Comprar",
                JOptionPane.INFORMATION_MESSAGE);
        return ids;
    }

    private void marcarComprado() {
        List<Integer> ids = idsSelecionados();
        if (ids.isEmpty()) return;
        emSegundoPlano(() -> { repo.marcarComprado(ids, usuario); return null; }, x -> consultar());
    }

    private void voltarPendente() {
        List<Integer> ids = idsSelecionados();
        if (ids.isEmpty()) return;
        emSegundoPlano(() -> { repo.voltarPendente(ids); return null; }, x -> consultar());
    }

    private void excluir() {
        List<Integer> ids = idsSelecionados();
        if (ids.isEmpty()) return;
        if (JOptionPane.showConfirmDialog(this, "Tirar " + ids.size() + " produto(s) da lista de compras?", "Produtos a Comprar",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        emSegundoPlano(() -> { repo.excluir(ids); return null; }, x -> consultar());
    }

    // =====================================================================
    // SAIDAS: A4, E-MAIL E TERMICA
    // =====================================================================
    private RelatorioTabela montarRelatorio(List<ProdutoComprarRepository.Item> itens) {
        RelatorioTabela r = new RelatorioTabela();
        r.titulo = "PRODUTOS A COMPRAR";
        r.subtitulo = "Marcados na tela de Vendas (F10)";
        r.nomeArquivo = "Produtos_a_Comprar";
        r.paisagem = true;
        r.filtros.add("Situação: " + cbSituacao.getSelectedItem());
        if (chkPeriodo.isSelected()) r.filtros.add("Marcados de " + DATA.format((Date) spDe.getValue()) + " até "
                + DATA.format((Date) spAte.getValue()));
        if (!txtFiltro.getText().trim().isEmpty()) r.filtros.add("Filtro: " + txtFiltro.getText().trim());
        r.coluna("Cód. Produto", 9, false).coluna("Ctrl", 5, true).coluna("Descrição", 34, false).coluna("Un", 4, false)
                .coluna("Estoque", 7, true).coluna("Comprar", 7, true).coluna("Último fornecedor", 20, false)
                .coluna("Últ. custo", 7, true).coluna("Marcado em", 10, false).coluna("Observação", 15, false);
        for (ProdutoComprarRepository.Item it : itens) {
            RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, it.codigo, String.valueOf(it.controle), it.descricao,
                    it.unidade, RelatorioTabela.qtd(it.estoqueAtual), it.quantidade == null ? "" : RelatorioTabela.qtd(it.quantidade),
                    it.ultimoFornecedor, it.ultimoCusto == null ? "" : RelatorioTabela.moeda(it.ultimoCusto),
                    it.marcadoEm == null ? "" : DATA_HORA.format(it.marcadoEm) + (it.marcadoPor.isEmpty() ? "" : " " + it.marcadoPor),
                    it.observacao + (it.pendente() ? "" : " (comprado)"));
            l.alerta = it.estoqueAtual != null && it.estoqueAtual.signum() <= 0;
        }
        r.resumo.add(new String[]{"Produtos", String.valueOf(itens.size())});
        r.notas.add("Estoque = estoque atual do cadastro. Em vermelho: estoque zerado ou negativo. "
                + "Último fornecedor e custo vêm da última nota de entrada do produto.");
        return r;
    }

    private File gerarPdf() throws Exception {
        List<ProdutoComprarRepository.Item> itens = escolhidos();
        if (itens.isEmpty()) throw new Exception("A lista está vazia.");
        return relatoriovendas.RelatorioTabelaPdf.gerar(montarRelatorio(itens), usuario);
    }

    private void imprimirA4() {
        emSegundoPlano(this::gerarPdf, pdf -> {
            try {
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(pdf);
                else JOptionPane.showMessageDialog(this, "PDF gerado em:\n" + pdf.getAbsolutePath());
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "PDF gerado em:\n" + pdf.getAbsolutePath() + "\n\n(não foi possível abrir: "
                        + e.getMessage() + ")");
            }
        });
    }

    private email.EnvioEmail.Documento documentoEmail() {
        try {
            File pdf = gerarPdf();
            return email.EnvioEmail.documento(email.ConfigEmail.Tipo.RELATORIO, "")
                    .descricao("Produtos a comprar - " + DATA.format(new Date()))
                    .anexo(pdf)
                    .campo("relatorio", "Produtos a comprar");
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    private void imprimirTermica() {
        List<ProdutoComprarRepository.Item> itens = escolhidos();
        if (itens.isEmpty()) {
            JOptionPane.showMessageDialog(this, "A lista está vazia.", "Produtos a Comprar", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int col = Math.max(32, termica.ConfigTermica.carregar().colunas);
        List<String> l = new ArrayList<>();
        l.add(centro("PRODUTOS A COMPRAR", col));
        l.add(centro(DATA_HORA.format(new Date()) + (usuario.isEmpty() ? "" : " - " + usuario), col));
        l.add(repetir('=', col));
        for (ProdutoComprarRepository.Item it : itens) {
            l.add(semAcento((it.codigo.isEmpty() ? String.valueOf(it.controle) : it.codigo) + " " + it.descricao));
            String linha2 = "  Est: " + RelatorioTabela.qtd(it.estoqueAtual) + (it.unidade.isEmpty() ? "" : " " + it.unidade)
                    + (it.quantidade == null ? "" : "  Comprar: " + RelatorioTabela.qtd(it.quantidade));
            l.add(semAcento(linha2));
            if (!it.ultimoFornecedor.isEmpty()) l.add(semAcento("  Forn: " + it.ultimoFornecedor
                    + (it.ultimoCusto == null ? "" : "  R$ " + RelatorioTabela.moeda(it.ultimoCusto))));
            if (!it.observacao.trim().isEmpty()) l.add(semAcento("  Obs: " + it.observacao.trim()));
            l.add(repetir('-', col));
        }
        l.add("Total: " + itens.size() + " produto(s)");
        termica.ImpressoraTermica.imprimirLinhas(this, l, "Produtos a Comprar");
    }

    // =====================================================================
    private static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.setFocusPainted(false);
        return b;
    }

    private static JSpinner campoData(int dias) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, dias);
        JSpinner s = new JSpinner(new SpinnerDateModel(c.getTime(), null, null, Calendar.DAY_OF_MONTH));
        s.setEditor(new JSpinner.DateEditor(s, "dd/MM/yyyy"));
        return s;
    }

    private static String centro(String s, int col) {
        int esp = Math.max(0, (col - s.length()) / 2);
        return repetir(' ', esp) + s;
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String semAcento(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    private interface Tarefa<T> { T executar() throws Exception; }

    private interface Retorno<T> { void ok(T valor); }

    private <T> void emSegundoPlano(Tarefa<T> tarefa, Retorno<T> retorno) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return tarefa.executar(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    retorno.ok(get());
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(TelaProdutosComprar.this, "Erro: " + t.getMessage(), "Produtos a Comprar",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // =====================================================================
    private class Modelo extends AbstractTableModel {
        static final int COL_QTD = 6, COL_OBS = 10;
        private final String[] cols = {"Marcado em", "Cód. Produto", "Ctrl", "Descrição", "Un", "Estoque", "Qtd a comprar",
                "Último fornecedor", "Últ. custo", "Marcado por", "Observação", "Situação"};
        final List<ProdutoComprarRepository.Item> lista = new ArrayList<>();

        void definir(List<ProdutoComprarRepository.Item> l) { lista.clear(); lista.addAll(l); fireTableDataChanged(); }

        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public boolean isCellEditable(int r, int c) { return c == COL_QTD || c == COL_OBS; }

        @Override public Object getValueAt(int r, int c) {
            ProdutoComprarRepository.Item it = lista.get(r);
            switch (c) {
                case 0: return it.marcadoEm == null ? "" : DATA_HORA.format(it.marcadoEm);
                case 1: return it.codigo;
                case 2: return it.controle;
                case 3: return it.descricao;
                case 4: return it.unidade;
                case 5: return RelatorioTabela.qtd(it.estoqueAtual);
                case 6: return it.quantidade == null ? "" : RelatorioTabela.qtd(it.quantidade);
                case 7: return it.ultimoFornecedor;
                case 8: return it.ultimoCusto == null ? "" : RelatorioTabela.moeda(it.ultimoCusto);
                case 9: return it.marcadoPor;
                case 10: return it.observacao;
                default: return it.pendente() ? "A comprar"
                        : "Comprado" + (it.compradoEm == null ? "" : " " + DATA.format(it.compradoEm));
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            ProdutoComprarRepository.Item it = lista.get(r);
            if (c == COL_QTD) {
                String s = v == null ? "" : v.toString().trim();
                if (s.contains(",")) s = s.replace(".", "").replace(',', '.');      // 1.234,5 -> 1234.5
                try {
                    it.quantidade = s.isEmpty() ? null : new BigDecimal(s);
                } catch (NumberFormatException e) {
                    JOptionPane.showMessageDialog(TelaProdutosComprar.this, "Quantidade inválida.", "Produtos a Comprar",
                            JOptionPane.WARNING_MESSAGE);
                    return;
                }
            } else if (c == COL_OBS) {
                it.observacao = v == null ? "" : v.toString();
            } else {
                return;
            }
            fireTableRowsUpdated(r, r);
            final int id = it.id;
            final BigDecimal q = it.quantidade;
            final String o = it.observacao;
            emSegundoPlano(() -> { repo.atualizar(id, q, o); return null; }, x -> { });
        }
    }
}
