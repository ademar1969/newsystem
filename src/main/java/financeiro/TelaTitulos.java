package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** FI01 Contas a pagar / FI02 Contas a receber (a mesma tela, muda o tipo). */
public class TelaTitulos extends JPanel {

    private static final int C_SEM = 0, C_VENC = 1, C_DIAS = 2, C_PESSOA = 3, C_DOC = 4, C_PARC = 5, C_DESC = 6, C_CAT = 7,
            C_VALOR = 8, C_PAGO = 9, C_SALDO = 10, C_SIT = 11, C_ULT = 12, C_FORMA = 13, C_ORIG = 14;

    private static final String[] FILTROS = {"ABERTOS", "VENCIDOS", "A_VENCER_7", "PAGOS", "CANCELADOS", "TODOS"};

    private final String tipo;
    private final boolean pagar;
    private final FinanceiroDAO dao = new FinanceiroDAO();
    private final JTextField txtDe = new JTextField(8);
    private final JTextField txtAte = new JTextField(8);
    private final JComboBox<String> cbFiltro;
    private final JTextField txtBusca = new JTextField(18);
    private final DefaultTableModel modelo;
    private final JTable tabela;
    private final List<Titulo> lista = new ArrayList<>();
    private final JLabel lblTotais = new JLabel(" ");
    private final JLabel lblGeral = new JLabel(" ");
    /** Titulo a selecionar quando a proxima consulta terminar (0 = nenhum). */
    private int selecionarAposConsulta;
    /** Descarta o resultado de uma consulta antiga que termine depois de uma mais nova. */
    private int consultaSeq;

    private final JButton btnBaixar;
    private final JButton btnEditar = Ui.botaoBarra("Alterar", Icones.Tipo.SALVAR, this::editar);
    private final JButton btnBaixas;
    private final JButton btnCancelar = Ui.botaoPerigo("Cancelar título", Icones.Tipo.CANCELAR);
    private final JButton btnExcluir = Ui.botaoPerigo("Excluir título", Icones.Tipo.ERRO);

    public TelaTitulos(String tipo) {
        super(new BorderLayout(0, 0));
        this.tipo = tipo;
        this.pagar = Titulo.PAGAR.equals(tipo);
        cbFiltro = new JComboBox<>(new String[]{"Em aberto", "Vencidos (qualquer data)", "A vencer em 7 dias",
                pagar ? "Pagos (pela data do pagamento)" : "Recebidos (pela data do recebimento)", "Cancelados", "Todos (menos cancelados)"});
        modelo = new DefaultTableModel(new Object[]{"", "Vencimento", "Dias", pagar ? "Fornecedor / favorecido" : "Cliente", "Documento", "Parcela",
                "Descrição", "Categoria", "Valor (R$)", pagar ? "Pago" : "Recebido", "Saldo", "Situação", pagar ? "Último pagto." : "Último receb.",
                "Forma", "Origem"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) {
                return c == C_VENC || c == C_ULT ? Date.class : c == C_DIAS ? Integer.class : c >= C_VALOR && c <= C_SALDO ? BigDecimal.class : Object.class;
            }
        };
        tabela = Ui.tabela(modelo, new int[]{26, 94, 48, 240, 100, 58, 220, 150, 95, 90, 95, 115, 95, 110, 95});
        tabela.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        btnBaixar = Ui.icone(Ui.botaoPrincipal(pagar ? "Pagar  F9" : "Receber  F9"), Icones.Tipo.CONFIRMAR);
        btnBaixas = Ui.botaoBarra(pagar ? "Pagamentos / estorno" : "Recebimentos / estorno", Icones.Tipo.INFO, this::verBaixas);

        Date hoje = Titulo.hoje();
        txtDe.setText(Fmt.data(DialogoTitulo.mais(hoje, -90)));
        txtAte.setText(Fmt.data(DialogoTitulo.mais(hoje, 90)));

        // ---------- criterios
        JPanel sel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        sel.setOpaque(false);
        JLabel lPer = Ui.rotulo("Vencimento de");
        sel.add(lPer);
        sel.add(txtDe);
        sel.add(Ui.rotulo("até"));
        sel.add(txtAte);
        sel.add(AtalhosPeriodo.botoes(txtDe, txtAte, this::consultar));
        sel.add(Box.createHorizontalStrut(6));
        sel.add(Ui.rotulo("Mostrar"));
        sel.add(cbFiltro);
        sel.add(Box.createHorizontalStrut(6));
        sel.add(Ui.rotulo("Pesquisar"));
        txtBusca.putClientProperty("JTextField.placeholderText", pagar ? "fornecedor, documento, descrição" : "cliente, documento, descrição");
        txtBusca.putClientProperty("JTextField.showClearButton", true);
        sel.add(txtBusca);
        JButton btnExecutar = Ui.botao("Executar  F8", Icones.Tipo.EXECUTAR);
        btnExecutar.addActionListener(e -> consultar());
        sel.add(btnExecutar);
        txtBusca.addActionListener(e -> consultar());
        cbFiltro.addActionListener(e -> {
            int i = cbFiltro.getSelectedIndex();
            boolean semPeriodo = i == 1 || i == 2;
            txtDe.setEnabled(!semPeriodo);
            txtAte.setEnabled(!semPeriodo);
            lPer.setText(i == 3 ? (pagar ? "Pagamento de" : "Recebimento de") : "Vencimento de");
            consultar();
        });
        JPanel criterios = Ui.grupo("Critérios de seleção", sel);
        criterios.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(6, 8, 4, 8), criterios.getBorder()));

        // ---------- barra
        btnBaixar.setFocusable(false);
        btnBaixar.setToolTipText(pagar ? "Registrar o pagamento (total ou parcial). Com vários selecionados: pagamento em lote."
                : "Registrar o recebimento (total ou parcial). Com vários selecionados: recebimento em lote.");
        btnBaixar.addActionListener(e -> baixar());
        btnCancelar.setFocusable(false);
        btnCancelar.addActionListener(e -> cancelar());
        btnEditar.setToolTipText("Alterar título em aberto e sem pagamento");
        JToolBar barra = Ui.barraAplicacao();
        barra.add(btnBaixar);
        barra.add(Ui.botaoBarra("Novo  F7", Icones.Tipo.NOVO, this::novo));
        barra.add(btnEditar);
        barra.addSeparator();
        barra.add(btnBaixas);
        barra.add(Ui.botaoBarra("Imprimir lista", Icones.Tipo.PDF, this::imprimir));
        barra.addSeparator();
        barra.add(btnCancelar);
        btnExcluir.setFocusable(false);
        btnExcluir.setToolTipText("Apaga o título de vez (sem pagamento ativo). Pede senha de administrador.");
        btnExcluir.addActionListener(e -> excluir());
        barra.add(btnExcluir);
        barra.add(Box.createHorizontalGlue());
        barra.add(Ui.botaoBarra("Atualizar", Icones.Tipo.ATUALIZAR, this::consultar));

        // ---------- grade
        tabela.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        Renderizador rend = new Renderizador();
        for (Class<?> k : new Class<?>[]{Object.class, Integer.class, BigDecimal.class, Date.class}) tabela.setDefaultRenderer(k, rend);
        tabela.getColumnModel().getColumn(C_SEM).setMaxWidth(30);
        tabela.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) habilitar(); });
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                Titulo t = selecionadoSemAviso();
                if (t == null) return;
                if (t.emAberto()) baixar(); else verBaixas();
            }
        });
        tabela.getActionMap().put("abrir", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { baixar(); }
        });
        JScrollPane sp = new JScrollPane(tabela);
        sp.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, TemaPadrao.BORDA));

        JPanel norte = new JPanel(new BorderLayout());
        norte.add(criterios, BorderLayout.NORTH);
        norte.add(barra, BorderLayout.SOUTH);
        JPanel sul = new JPanel(new GridLayout(0, 1));
        sul.setBorder(new EmptyBorder(4, 10, 5, 10));
        sul.add(lblTotais);
        sul.add(lblGeral);
        add(norte, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(sul, BorderLayout.SOUTH);

        Ui.atalho(this, KeyEvent.VK_F8, 0, this::consultar);
        Ui.atalho(this, KeyEvent.VK_F7, 0, this::novo);
        Ui.atalho(this, KeyEvent.VK_F9, 0, this::baixar);
        habilitar();
        consultar();
    }

    // =====================================================================
    String tipo() { return tipo; }

    /**
     * Posiciona a tela em um titulo: mostra todos (menos cancelados) do mes do vencimento, limpa a pesquisa
     * e seleciona a linha. Usado pelo detalhamento das contas do DRE.
     */
    void localizar(int tituloId, Date vencimento) {
        Date base = vencimento == null ? Titulo.hoje() : vencimento;
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(base);
        c.set(java.util.Calendar.DAY_OF_MONTH, 1);
        Date ini = c.getTime();
        c.add(java.util.Calendar.MONTH, 1);
        c.add(java.util.Calendar.DAY_OF_MONTH, -1);
        txtDe.setText(Fmt.data(ini));
        txtAte.setText(Fmt.data(c.getTime()));
        txtBusca.setText("");
        selecionarAposConsulta = tituloId;
        int todos = FILTROS.length - 1;              // "Todos (menos cancelados)"
        if (cbFiltro.getSelectedIndex() != todos) cbFiltro.setSelectedIndex(todos);   // o listener ja consulta
        else consultar();
    }

    void consultar() {
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        if (de == null || ate == null) {
            Ui.aviso(this, "Datas inválidas (dd/mm/aaaa).");
            return;
        }
        String filtro = FILTROS[cbFiltro.getSelectedIndex()];
        String termo = txtBusca.getText();
        final int alvo = selecionarAposConsulta;      // pertence a ESTA consulta (a do construtor pode terminar antes)
        selecionarAposConsulta = 0;
        final int seq = ++consultaSeq;
        Ui.segundoPlano(this, () -> new Object[]{dao.listar(tipo, de, ate, filtro, termo), dao.resumo(tipo)}, (Object[] r) -> {
            if (seq != consultaSeq) return;
            @SuppressWarnings("unchecked") List<Titulo> l = (List<Titulo>) r[0];
            mostrar(l, alvo);
            mostrarGeral((BigDecimal[]) r[1]);
        }, pagar ? "Erro ao consultar as contas a pagar" : "Erro ao consultar as contas a receber");
    }

    private void mostrar(List<Titulo> r, int selecionar) {
        lista.clear();
        lista.addAll(r);
        modelo.setRowCount(0);
        BigDecimal tv = BigDecimal.ZERO, tp = BigDecimal.ZERO, ts = BigDecimal.ZERO;
        for (Titulo t : r) {
            modelo.addRow(new Object[]{t.status, t.vencimento, t.emAberto() ? t.dias() : null, t.pessoa, t.documento, t.parcelaTexto(), t.descricao,
                    t.categoria, t.valor, t.valorPago, t.saldo(), t.situacao(), t.ultimoPagamento, t.forma, origem(t)});
            if (Titulo.CANCELADO.equals(t.status)) continue;
            tv = tv.add(t.valor);
            tp = tp.add(t.valorPago);
            ts = ts.add(t.saldo());
        }
        if (selecionar > 0) {
            for (int i = 0; i < lista.size(); i++) {
                if (lista.get(i).id != selecionar) continue;
                int v = tabela.convertRowIndexToView(i);
                tabela.setRowSelectionInterval(v, v);
                tabela.scrollRectToVisible(tabela.getCellRect(v, 0, true));
                tabela.requestFocusInWindow();
                break;
            }
        }
        lblTotais.setText("<html><b>" + r.size() + "</b> título(s) na lista &nbsp;|&nbsp; valor <b>" + Fmt.reais(tv) + "</b> &nbsp;|&nbsp; "
                + (pagar ? "pago" : "recebido") + " <b>" + Fmt.reais(tp) + "</b> &nbsp;|&nbsp; saldo <b>" + Fmt.reais(ts) + "</b></html>");
        habilitar();
    }

    private void mostrarGeral(BigDecimal[] g) {
        lblGeral.setText("<html><font color='#2E4F7A'>Situação geral " + (pagar ? "a pagar" : "a receber") + ":</font> &nbsp; em aberto <b>"
                + Fmt.reais(g[0]) + "</b> &nbsp;|&nbsp; <font color='#BB0000'>● vencido <b>" + Fmt.reais(g[1]) + "</b></font>"
                + " &nbsp;|&nbsp; <font color='#E9730C'>● vence nos próximos 7 dias <b>" + Fmt.reais(g[2]) + "</b></font></html>");
    }

    private static String origem(Titulo t) {
        if (Titulo.NFE_ENTRADA.equals(t.origem)) return "NF-e entrada";
        if (Titulo.PRE_VENDA.equals(t.origem)) return "Pré-venda " + t.origemId;
        if (Titulo.DESPESA.equals(t.origem)) return "Despesa " + t.origemId;
        return "Manual";
    }

    private Titulo selecionadoSemAviso() {
        int i = Ui.linha(tabela);
        return i < 0 || i >= lista.size() ? null : lista.get(i);
    }

    private Titulo selecionado() {
        Titulo t = selecionadoSemAviso();
        if (t == null) Ui.avisoStatus(this, "Selecione um título.");
        return t;
    }

    private List<Titulo> selecionados() {
        List<Titulo> l = new ArrayList<>();
        for (int v : tabela.getSelectedRows()) {
            int i = tabela.convertRowIndexToModel(v);
            if (i < lista.size()) l.add(lista.get(i));
        }
        return l;
    }

    private void habilitar() {
        List<Titulo> sel = selecionados();
        Titulo t = sel.size() == 1 ? sel.get(0) : null;
        boolean algumAberto = false;
        for (Titulo x : sel) algumAberto |= x.emAberto();
        btnBaixar.setEnabled(algumAberto);
        btnBaixar.setText(sel.size() > 1 ? (pagar ? "Pagar " : "Receber ") + sel.size() + " títulos  F9" : (pagar ? "Pagar  F9" : "Receber  F9"));
        boolean semPagamento = t != null && Titulo.ABERTO.equals(t.status) && t.valorPago.signum() == 0;
        btnEditar.setEnabled(semPagamento);
        btnCancelar.setEnabled(semPagamento);
        btnBaixas.setEnabled(t != null);
    }

    // =====================================================================
    private void novo() {
        if (DialogoTitulo.novo(this, tipo, null, null)) consultar();
    }

    private void editar() {
        Titulo t = selecionado();
        if (t == null) return;
        try {
            Titulo atual = dao.buscar(t.id);
            if (atual != null && DialogoTitulo.editar(this, atual)) consultar();
        } catch (Exception e) {
            Ui.erro(this, "Alterar", e);
        }
    }

    private void baixar() {
        List<Titulo> sel = new ArrayList<>();
        for (Titulo x : selecionados()) if (x.emAberto()) sel.add(x);
        if (sel.isEmpty()) {
            Ui.avisoStatus(this, "Selecione um título em aberto.");
            return;
        }
        if (sel.size() > 1) {
            if (DialogoBaixa.lote(this, sel) > 0) consultar();
            return;
        }
        try {
            Titulo atual = dao.buscar(sel.get(0).id);
            if (atual == null || !atual.emAberto()) {
                Ui.avisoStatus(this, "Este título não está mais em aberto.");
                consultar();
                return;
            }
            if (DialogoBaixa.abrir(this, atual)) consultar();
        } catch (Exception e) {
            Ui.erro(this, pagar ? "Pagar" : "Receber", e);
        }
    }

    private void verBaixas() {
        Titulo t = selecionado();
        if (t == null) return;
        if (DialogoBaixas.abrir(this, t)) consultar();
    }

    private void cancelar() {
        Titulo t = selecionado();
        if (t == null) return;
        String motivo = JOptionPane.showInputDialog(this, "Cancelar o título de " + t.pessoa + "\nvencimento " + Fmt.data(t.vencimento)
                + "  valor " + Fmt.reais(t.valor) + " (parcela " + t.parcelaTexto() + ")?\n\nMotivo:", "Cancelar título", JOptionPane.WARNING_MESSAGE);
        if (motivo == null) return;
        if (motivo.trim().length() < 5) {
            Ui.aviso(this, "Informe o motivo (mínimo 5 letras).");
            return;
        }
        try {
            dao.cancelar(t.id, motivo.trim(), Sessao.login());
            Ui.sucesso(this, "Título cancelado.");
            consultar();
        } catch (Exception e) {
            Ui.erro(this, "Não foi possível cancelar", e);
        }
    }

    /** Exclui de vez os titulos selecionados (sem pagamento ativo), com senha de administrador. */
    private void excluir() {
        List<Titulo> sel = selecionados();
        if (sel.isEmpty()) { Ui.aviso(this, "Selecione o(s) título(s) para excluir."); return; }
        BigDecimal soma = BigDecimal.ZERO;
        for (Titulo t : sel) soma = soma.add(t.valor);
        String quais = sel.size() == 1
                ? sel.get(0).pessoa + "  vencimento " + Fmt.data(sel.get(0).vencimento) + "  valor " + Fmt.reais(sel.get(0).valor)
                : sel.size() + " títulos, total " + Fmt.reais(soma);
        if (!Ui.confirma(this, "EXCLUIR DE VEZ " + quais + "?\n\nO título some do sistema (não fica como cancelado).\n"
                + "Títulos com pagamento ativo não são excluídos: estorne o pagamento antes.")) return;
        if (!Autorizacao.pedir(this, "Excluir " + (sel.size() == 1 ? "título" : sel.size() + " títulos") + " do " + (pagar ? "contas a pagar" : "contas a receber"))) return;
        int ok = 0;
        List<String> falhas = new ArrayList<>();
        for (Titulo t : sel) {
            try {
                dao.excluir(t.id);
                ok++;
            } catch (Exception e) {
                falhas.add(t.pessoa + " " + Fmt.data(t.vencimento) + ": " + e.getMessage());
            }
        }
        consultar();
        if (falhas.isEmpty()) Ui.sucesso(this, ok == 1 ? "Título excluído." : ok + " títulos excluídos.");
        else Ui.aviso(this, ok + " excluído(s). Não excluídos:\n• " + String.join("\n• ", falhas));
    }

    private void imprimir() {
        Date de = DialogoTitulo.lerData(txtDe.getText()), ate = DialogoTitulo.lerData(txtAte.getText());
        if (de == null || ate == null) return;
        List<Titulo> copia = new ArrayList<>(lista);
        String filtro = String.valueOf(cbFiltro.getSelectedItem());
        Ui.segundoPlano(this, () -> Relatorios.titulos(tipo, copia, filtro, de, ate), (File f) -> TelaPreVendas.abrirArquivo(this, f), "Erro ao gerar o PDF");
    }

    // =====================================================================
    private class Renderizador extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
            int mc = t.convertColumnIndexToModel(col);
            int i = t.convertRowIndexToModel(row);
            Titulo x = i < lista.size() ? lista.get(i) : null;
            Object m = v;
            if (v instanceof Date) m = Fmt.data((Date) v);
            else if (v instanceof BigDecimal) m = Fmt.moeda((BigDecimal) v);
            if (mc == C_SEM) m = "";
            if (mc == C_DIAS && v instanceof Integer) {
                int d = (Integer) v;
                m = d > 0 ? "+" + d : d == 0 ? "hoje" : String.valueOf(d);
            }
            super.getTableCellRendererComponent(t, m, sel, foco, row, col);
            setIcon(null);
            setHorizontalAlignment(v instanceof BigDecimal || mc == C_DIAS ? SwingConstants.RIGHT : SwingConstants.LEFT);
            if (mc == C_SEM && x != null) {
                setHorizontalAlignment(SwingConstants.CENTER);
                setIcon(Icones.semaforo(cor(x)));
            }
            if (!sel && x != null) {
                Color c = TemaPadrao.TEXTO;
                if (mc == C_SIT || mc == C_DIAS) c = cor(x);
                if (Titulo.CANCELADO.equals(x.status)) c = Ui.CINZA;
                setForeground(c);
            }
            setFont(getFont().deriveFont(mc == C_SALDO && x != null && x.emAberto() ? Font.BOLD : Font.PLAIN));
            return this;
        }
    }

    private static Color cor(Titulo x) {
        if (Titulo.CANCELADO.equals(x.status)) return Ui.CINZA;
        if (Titulo.PAGO.equals(x.status)) return Ui.VERDE;
        if (x.vencido()) return Ui.VERMELHO;
        if (x.dias() >= -7) return Ui.LARANJA;
        return TemaPadrao.DESTAQUE;
    }
}
