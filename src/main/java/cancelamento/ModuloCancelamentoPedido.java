package cancelamento;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  MODULO CANCELAMENTO DE PEDIDO DE VENDA (independente)
 * ============================================================================
 *  - Localiza o pedido (numero, cliente ou periodo) e mostra itens, pagamento e
 *    documentos fiscais vinculados.
 *  - Pedido com NF-e, NFC-e ou CF-e (SAT) vinculado NAO pode ser cancelado.
 *  - O cancelamento exige o motivo e a senha de DOIS administradores diferentes
 *    (lista da tabela usuario, perfil Administrador).
 *  - Ao cancelar: produtos voltam ao estoque, estorno lancado na ficha do cliente,
 *    pedido marcado como CANCELADO (aparece assim nos relatorios) e auditoria gravada.
 *
 *  Uso pelo menu: new ModuloCancelamentoPedido(usuarioLogado) dentro de uma aba.
 *  Execucao isolada: main().
 * ============================================================================
 */
public class ModuloCancelamentoPedido extends JPanel {

    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final Color LARANJA = new Color(190, 100, 0);
    private static final Color AZUL = new Color(10, 42, 74);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));

    private final String usuario;
    private final CancelamentoRepository repo = new CancelamentoRepository();

    // ---- filtros
    private final JTextField txtNumero = new JTextField(8);
    private final JTextField txtCliente = new JTextField(16);
    private final JTextField txtInicio = new JTextField(8);
    private final JTextField txtFim = new JTextField(8);
    private final JCheckBox chkCancelados = new JCheckBox("Mostrar cancelados", true);

    // ---- lista de pedidos
    private final DefaultTableModel mPedidos = new DefaultTableModel(
            new Object[]{"Nº Pedido", "Data", "Cliente", "Valor", "Pagamento", "Situação"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tPedidos = new JTable(mPedidos);
    private final List<CancelamentoRepository.Pedido> pedidos = new ArrayList<>();

    // ---- detalhe
    private final JLabel lblCabecalho = new JLabel(" ");
    private final JLabel lblSituacao = new JLabel(" ");
    private final DefaultTableModel mItens = new DefaultTableModel(
            new Object[]{"Código", "Descrição", "Qtd", "Vlr. Unit.", "Total"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextArea txtDocumentos = new JTextArea(3, 40);
    private final JTextArea txtMotivo = new JTextArea(3, 40);
    private final JButton btnCancelar = new JButton("Cancelar Pedido  (2 senhas de administrador)");
    private CancelamentoRepository.Pedido selecionado;
    private final JButton btnClonar = new JButton("Clonar para Orçamento");
    /** Abre o orçamento criado pela clonagem (Nº do orçamento). Null = só avisa o número. */
    private final java.util.function.LongConsumer aoClonar;

    // ---- historico
    private final JTextField txtHistInicio = new JTextField(8);
    private final JTextField txtHistFim = new JTextField(8);
    private final DefaultTableModel mHist = new DefaultTableModel(
            new Object[]{"Data Cancel.", "Nº Pedido", "Cliente", "Valor", "Estorno Ficha", "Pagamento", "Autorizado por", "Usuário", "Motivo"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tHist = new JTable(mHist);
    private final List<CancelamentoRepository.Cancelamento> historico = new ArrayList<>();

    public ModuloCancelamentoPedido(String usuario) {
        this(usuario, null);
    }

    /** aoClonar: recebe o Nº do orçamento criado por "Clonar para Orçamento" (ex.: abrir a tela de Orçamentos nele). */
    public ModuloCancelamentoPedido(String usuario, java.util.function.LongConsumer aoClonar) {
        this.aoClonar = aoClonar;
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(8, 8, 8, 8));

        Calendar cal = Calendar.getInstance();
        txtFim.setText(DATA.format(cal.getTime()));
        txtHistFim.setText(DATA.format(cal.getTime()));
        cal.add(Calendar.DAY_OF_MONTH, -30);
        txtInicio.setText(DATA.format(cal.getTime()));
        txtHistInicio.setText(DATA.format(cal.getTime()));

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Cancelar Pedido", montarAbaCancelar());
        abas.addTab("Pedidos Cancelados (histórico)", montarAbaHistorico());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) carregarHistorico(); });
        add(abas, BorderLayout.CENTER);

        SwingUtilities.invokeLater(this::buscar);
    }

    // =====================================================================
    // TELA - CANCELAR
    // =====================================================================
    private JComponent montarAbaCancelar() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("Nº Pedido:"));
        filtros.add(txtNumero);
        filtros.add(new JLabel("Cliente (nome ou código):"));
        filtros.add(txtCliente);
        filtros.add(new JLabel("De:"));
        filtros.add(txtInicio);
        filtros.add(new JLabel("Até:"));
        filtros.add(txtFim);
        filtros.add(chkCancelados);
        JButton btnBuscar = new JButton("Buscar");
        filtros.add(btnBuscar);
        btnBuscar.addActionListener(e -> buscar());
        txtNumero.addActionListener(e -> buscar());
        txtCliente.addActionListener(e -> buscar());

        tPedidos.setRowHeight(22);
        tPedidos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tPedidos.getColumnModel().getColumn(0).setPreferredWidth(70);
        tPedidos.getColumnModel().getColumn(1).setPreferredWidth(110);
        tPedidos.getColumnModel().getColumn(2).setPreferredWidth(220);
        tPedidos.getColumnModel().getColumn(5).setPreferredWidth(150);
        tPedidos.setDefaultRenderer(Object.class, new RenderSituacao(5));
        tPedidos.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) mostrarSelecionado();
        });
        JScrollPane spPedidos = new JScrollPane(tPedidos);
        spPedidos.setBorder(new TitledBorder("Pedidos de venda"));
        spPedidos.setPreferredSize(new Dimension(600, 400));

        // detalhe
        JPanel detalhe = new JPanel(new BorderLayout(6, 6));
        detalhe.setBorder(new TitledBorder("Pedido selecionado"));
        JPanel topo = new JPanel(new GridLayout(0, 1, 2, 2));
        lblCabecalho.setFont(lblCabecalho.getFont().deriveFont(Font.BOLD, 13f));
        lblCabecalho.setForeground(AZUL);
        lblSituacao.setFont(lblSituacao.getFont().deriveFont(Font.BOLD, 13f));
        topo.add(lblCabecalho);
        topo.add(lblSituacao);
        detalhe.add(topo, BorderLayout.NORTH);

        JTable tItens = new JTable(mItens);
        tItens.setRowHeight(20);
        tItens.getColumnModel().getColumn(1).setPreferredWidth(260);
        detalhe.add(new JScrollPane(tItens), BorderLayout.CENTER);

        JPanel baixo = new JPanel(new BorderLayout(4, 4));
        txtDocumentos.setEditable(false);
        txtDocumentos.setLineWrap(true);
        txtDocumentos.setWrapStyleWord(true);
        txtDocumentos.setBackground(new Color(250, 246, 235));
        JScrollPane spDocs = new JScrollPane(txtDocumentos);
        spDocs.setBorder(new TitledBorder("Documentos fiscais vinculados (NF-e / NFC-e / CF-e)"));
        baixo.add(spDocs, BorderLayout.NORTH);

        txtMotivo.setLineWrap(true);
        txtMotivo.setWrapStyleWord(true);
        JScrollPane spMotivo = new JScrollPane(txtMotivo);
        spMotivo.setBorder(new TitledBorder("Motivo do cancelamento (obrigatório, mínimo 10 caracteres)"));
        baixo.add(spMotivo, BorderLayout.CENTER);

        btnCancelar.setFont(btnCancelar.getFont().deriveFont(Font.BOLD, 13f));
        btnCancelar.setForeground(VERMELHO);
        btnCancelar.setEnabled(false);
        btnCancelar.addActionListener(e -> cancelarSelecionado());
        btnClonar.setFont(btnClonar.getFont().deriveFont(Font.BOLD, 13f));
        btnClonar.setForeground(new Color(90, 60, 140));
        btnClonar.setEnabled(false);
        btnClonar.setToolTipText("Cria um orçamento NOVO com o cliente e os itens deste pedido (também se ele estiver CANCELADO). "
                + "Não mexe no estoque, na ficha do cliente nem no pedido.");
        btnClonar.addActionListener(e -> clonarSelecionado());
        JPanel pBotao = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        pBotao.add(btnClonar);
        pBotao.add(btnCancelar);
        baixo.add(pBotao, BorderLayout.SOUTH);
        detalhe.add(baixo, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, spPedidos, detalhe);
        split.setResizeWeight(0.45);

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(filtros, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        JLabel regra = new JLabel("<html><b>Regras:</b> pedido com NF-e, NFC-e ou CF-e vinculado não pode ser cancelado. "
                + "O cancelamento devolve os produtos ao estoque, lança o estorno na ficha do cliente "
                + "e exige a senha de dois administradores diferentes.</html>");
        regra.setBorder(new EmptyBorder(4, 4, 0, 4));
        p.add(regra, BorderLayout.SOUTH);
        return p;
    }

    /** Abre ja pesquisando o pedido informado (chamado pelo Cancelamento de NF-e / NFC-e). */
    public void localizar(long numeroPedido) {
        txtNumero.setText(String.valueOf(numeroPedido));
        buscar();
    }

    private void buscar() {
        long numero = 0;
        String n = txtNumero.getText().trim();
        if (!n.isEmpty()) {
            try { numero = Long.parseLong(n.replaceAll("[^0-9]", "")); } catch (NumberFormatException e) { numero = 0; }
        }
        Date ini = lerData(txtInicio), fim = lerData(txtFim);
        if (numero == 0 && (ini == null || fim == null)) {
            aviso("Informe as datas no formato dd/mm/aaaa.");
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            pedidos.clear();
            pedidos.addAll(repo.listar(numero, txtCliente.getText(), ini, fim, chkCancelados.isSelected()));
            mPedidos.setRowCount(0);
            for (CancelamentoRepository.Pedido p : pedidos) {
                mPedidos.addRow(new Object[]{p.id, p.data == null ? "" : DATA_HORA.format(p.data), p.nomeCliente,
                        MOEDA.format(p.valorTotal), p.formaPagamento, p.situacaoTexto()});
            }
            limparDetalhe();
            if (pedidos.size() == 1) tPedidos.setRowSelectionInterval(0, 0);
            if (pedidos.isEmpty() && numero > 0) aviso("Pedido " + numero + " não encontrado.");
        } catch (Exception e) {
            erro("Não foi possível buscar os pedidos", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void mostrarSelecionado() {
        int row = tPedidos.getSelectedRow();
        if (row < 0 || row >= pedidos.size()) { limparDetalhe(); return; }
        long id = pedidos.get(row).id;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            selecionado = repo.carregar(id);
        } catch (Exception e) {
            erro("Não foi possível carregar o pedido " + id, e);
            selecionado = null;
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        if (selecionado == null) { limparDetalhe(); return; }

        CancelamentoRepository.Pedido p = selecionado;
        btnClonar.setEnabled(!p.itens.isEmpty());
        lblCabecalho.setText("Pedido Nº " + p.id + "   |   " + (p.data == null ? "" : DATA_HORA.format(p.data))
                + "   |   Cliente " + p.idCliente + " - " + p.nomeCliente
                + "   |   " + MOEDA.format(p.valorTotal) + " (" + p.formaPagamento + (p.crediario ? " - CREDIÁRIO" : "") + ")");
        mItens.setRowCount(0);
        for (CancelamentoRepository.Item it : p.itens) {
            mItens.addRow(new Object[]{it.codigoProduto, it.descricao, it.quantidade.stripTrailingZeros().toPlainString(),
                    MOEDA.format(it.valorUnitario), MOEDA.format(it.valorTotal)});
        }
        if (p.cancelado()) {
            CancelamentoRepository.Cancelamento c = p.cancelamento;
            lblSituacao.setForeground(VERMELHO);
            lblSituacao.setText("PEDIDO CANCELADO" + (c == null ? "" : " em " + DATA_HORA.format(c.data)
                    + " - autorizado por " + c.admin1 + " e " + c.admin2));
            txtDocumentos.setText(c == null ? "" : "Motivo: " + c.motivo + "\nUsuário: " + c.usuario
                    + "\nEstorno na ficha: " + MOEDA.format(c.valorEstorno));
            txtMotivo.setText("");
            txtMotivo.setEnabled(false);
            btnCancelar.setEnabled(false);
        } else if (!p.documentos.isEmpty()) {
            lblSituacao.setForeground(LARANJA);
            lblSituacao.setText("NÃO PODE SER CANCELADO: pedido com documento fiscal vinculado");
            txtDocumentos.setText(String.join("\n", p.documentos));
            txtMotivo.setEnabled(false);
            btnCancelar.setEnabled(false);
        } else {
            lblSituacao.setForeground(new Color(20, 110, 60));
            lblSituacao.setText("Pedido finalizado, sem documento fiscal: pode ser cancelado");
            txtDocumentos.setText("Nenhum documento fiscal vinculado.");
            txtMotivo.setEnabled(true);
            btnCancelar.setEnabled(true);
        }
    }

    private void limparDetalhe() {
        selecionado = null;
        lblCabecalho.setText("Selecione um pedido na lista.");
        lblSituacao.setText(" ");
        mItens.setRowCount(0);
        txtDocumentos.setText("");
        txtMotivo.setText("");
        txtMotivo.setEnabled(false);
        btnCancelar.setEnabled(false);
        btnClonar.setEnabled(false);
    }

    /** Cria um orçamento novo com o cliente e os itens do pedido selecionado (qualquer situação). */
    private void clonarSelecionado() {
        CancelamentoRepository.Pedido p = selecionado;
        if (p == null) return;
        int conf = JOptionPane.showConfirmDialog(this,
                "Criar um ORÇAMENTO novo com o cliente e os itens do pedido Nº " + p.id + "?\n\n"
                        + p.nomeCliente + " - " + MOEDA.format(p.valorTotal) + " - " + p.itens.size() + " item(ns)\n"
                        + "Situação do pedido: " + p.situacaoTexto() + "\n\n"
                        + "O pedido, o estoque e a ficha do cliente NÃO são alterados.\n"
                        + "No orçamento você pode mudar cliente, itens e preços e depois converter em venda.",
                "Clonar para Orçamento", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (conf != JOptionPane.YES_OPTION) return;
        java.util.Calendar val = java.util.Calendar.getInstance();
        val.add(java.util.Calendar.DAY_OF_MONTH, orcamento.ModuloOrcamento.DIAS_VALIDADE);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        orcamento.OrcamentoRepository.Clonagem r;
        try {
            r = new orcamento.OrcamentoRepository().clonarPedido(p.id, val.getTime(), usuario);
        } catch (Exception e) {
            erro("Não foi possível clonar o pedido " + p.id, e);
            return;
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        String msg = "Orçamento Nº " + r.orcamento.id + " criado a partir do pedido Nº " + p.id + ".";
        if (!r.itensFora.isEmpty())
            msg += "\n\nAtenção: itens não encontrados no cadastro de produtos ficaram de fora:\n" + String.join("\n", r.itensFora);
        msg += aoClonar != null ? "\n\nA tela de Orçamentos vai abrir com ele." : "\n\nAbra em Orçamentos > Consultar Orçamentos.";
        JOptionPane.showMessageDialog(this, msg, "Clonar para Orçamento",
                r.itensFora.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        if (aoClonar != null) aoClonar.accept(r.orcamento.id);
    }

    private void cancelarSelecionado() {
        CancelamentoRepository.Pedido p = selecionado;
        if (p == null) return;
        String motivo = txtMotivo.getText().trim();
        if (motivo.length() < 10) {
            aviso("Informe o motivo do cancelamento (mínimo 10 caracteres).");
            txtMotivo.requestFocusInWindow();
            return;
        }
        // confere de novo antes de pedir as senhas (outro caixa pode ter emitido nota)
        try {
            p = repo.carregar(p.id);
        } catch (Exception e) {
            erro("Não foi possível conferir o pedido", e);
            return;
        }
        if (p == null || !p.podeCancelar()) {
            aviso(p == null ? "Pedido não encontrado." : p.cancelado() ? "O pedido já está cancelado."
                    : "O pedido tem documento fiscal vinculado e NÃO pode ser cancelado:\n - " + String.join("\n - ", p.documentos));
            buscar();
            return;
        }

        String resumo = "Pedido Nº " + p.id + " - " + p.nomeCliente + "\nValor: " + MOEDA.format(p.valorTotal)
                + " (" + p.formaPagamento + (p.crediario ? " - CREDIÁRIO" : "") + ")\nItens: " + p.itens.size();
        int conf = JOptionPane.showConfirmDialog(this,
                "CANCELAR este pedido?\n\n" + resumo + "\n\nMotivo: " + motivo + "\n\n"
                        + "- os produtos voltam para o estoque;\n"
                        + "- o estorno será lançado na ficha do cliente;\n"
                        + "- o pedido ficará marcado como CANCELADO nos relatórios.\n\n"
                        + "Será pedida a senha de DOIS administradores diferentes.",
                "Confirmar cancelamento", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (conf != JOptionPane.YES_OPTION) return;

        String[] admins = visao.AutorizacaoAdmin.solicitarDoisAdministradores(this,
                "Cancelamento do Pedido " + p.id, "Cancelamento do pedido Nº " + p.id + " - " + MOEDA.format(p.valorTotal));
        if (admins == null) {
            aviso("Cancelamento NÃO autorizado. Nada foi alterado.");
            return;
        }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            CancelamentoRepository.Resultado r = repo.cancelar(p.id, motivo, admins[0], admins[1], usuario, ipLocal());
            StringBuilder sb = new StringBuilder("Pedido Nº " + p.id + " CANCELADO.\n\n");
            sb.append("Itens devolvidos ao estoque: ").append(r.itensDevolvidos).append(" de ").append(p.itens.size()).append('\n');
            if (r.equipamentosDevolvidos > 0) sb.append("Equipamentos (comodato) devolvidos: ").append(r.equipamentosDevolvidos).append('\n');
            if (p.crediario) sb.append("Estorno lançado na ficha do cliente: ").append(MOEDA.format(r.valorEstorno)).append('\n');
            else sb.append("Venda à vista: cancelamento registrado na ficha do cliente (sem valor).\n")
                    .append("Faça a devolução do dinheiro/estorno do cartão ao cliente, se for o caso.\n");
            if (r.saldoClienteDepois != null) {
                BigDecimal s = r.saldoClienteDepois;
                sb.append("Saldo do cliente agora: ").append(MOEDA.format(s))
                        .append(s.signum() < 0 ? "  (cliente ficou com CRÉDITO)" : "").append('\n');
            }
            sb.append("Autorizado por: ").append(admins[0]).append(" e ").append(admins[1]);
            if (!r.avisos.isEmpty()) sb.append("\n\nAvisos:\n - ").append(String.join("\n - ", r.avisos));
            JOptionPane.showMessageDialog(this, sb.toString(), "Pedido cancelado", JOptionPane.INFORMATION_MESSAGE);
            long id = p.id;
            buscar();
            selecionarPedido(id);
        } catch (Exception e) {
            erro("O pedido NÃO foi cancelado", e);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void selecionarPedido(long id) {
        for (int i = 0; i < pedidos.size(); i++) {
            if (pedidos.get(i).id == id) {
                tPedidos.setRowSelectionInterval(i, i);
                tPedidos.scrollRectToVisible(tPedidos.getCellRect(i, 0, true));
                return;
            }
        }
    }

    // =====================================================================
    // TELA - HISTORICO
    // =====================================================================
    private JComponent montarAbaHistorico() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("Cancelados de:"));
        filtros.add(txtHistInicio);
        filtros.add(new JLabel("Até:"));
        filtros.add(txtHistFim);
        JButton b = new JButton("Atualizar");
        b.addActionListener(e -> carregarHistorico());
        filtros.add(b);
        filtros.add(new JLabel("   (duplo clique mostra os itens e o motivo)"));

        tHist.setRowHeight(22);
        tHist.getColumnModel().getColumn(2).setPreferredWidth(200);
        tHist.getColumnModel().getColumn(8).setPreferredWidth(260);
        tHist.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                int row = tHist.getSelectedRow();
                if (row < 0 || row >= historico.size()) return;
                CancelamentoRepository.Cancelamento c = historico.get(row);
                JTextArea t = new JTextArea(
                        "Pedido Nº " + c.vendaId + " - cancelado em " + DATA_HORA.format(c.data) + "\n"
                                + "Cliente: " + c.idCliente + " - " + c.nomeCliente + "\n"
                                + "Valor do pedido: " + MOEDA.format(c.valorTotal) + " (" + c.formaPagamento + ")\n"
                                + "Estorno na ficha: " + MOEDA.format(c.valorEstorno) + "\n"
                                + "Autorizado por: " + c.admin1 + " e " + c.admin2 + "\n"
                                + "Usuário: " + c.usuario + "\n\n"
                                + "Motivo: " + c.motivo + "\n\n"
                                + "Itens devolvidos ao estoque:\n" + c.itens, 16, 70);
                t.setEditable(false);
                t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                JOptionPane.showMessageDialog(ModuloCancelamentoPedido.this, new JScrollPane(t),
                        "Cancelamento do pedido " + c.vendaId, JOptionPane.INFORMATION_MESSAGE);
            }
        });
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(filtros, BorderLayout.NORTH);
        p.add(new JScrollPane(tHist), BorderLayout.CENTER);
        return p;
    }

    private void carregarHistorico() {
        Date ini = lerData(txtHistInicio), fim = lerData(txtHistFim);
        if (ini == null || fim == null) { aviso("Informe as datas no formato dd/mm/aaaa."); return; }
        try {
            historico.clear();
            historico.addAll(repo.listarCancelamentos(ini, fim));
            mHist.setRowCount(0);
            for (CancelamentoRepository.Cancelamento c : historico) {
                mHist.addRow(new Object[]{DATA_HORA.format(c.data), c.vendaId, c.nomeCliente, MOEDA.format(c.valorTotal),
                        MOEDA.format(c.valorEstorno), c.formaPagamento, c.admin1 + " / " + c.admin2, c.usuario, c.motivo});
            }
        } catch (Exception e) {
            erro("Não foi possível carregar o histórico", e);
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    /** Pinta a linha conforme a situação (coluna indicada). */
    private static class RenderSituacao extends DefaultTableCellRenderer {
        private final int colSituacao;
        RenderSituacao(int colSituacao) { this.colSituacao = colSituacao; }
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, row, col);
            if (!sel) {
                String s = String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(row), colSituacao));
                if (s.startsWith("CANCEL")) { c.setForeground(VERMELHO); c.setBackground(new Color(253, 235, 235)); }
                else if (s.startsWith("COM DOC")) { c.setForeground(LARANJA); c.setBackground(new Color(255, 246, 230)); }
                else { c.setForeground(Color.BLACK); c.setBackground(Color.WHITE); }
            }
            return c;
        }
    }

    private static Date lerData(JTextField f) {
        try {
            SimpleDateFormat s = new SimpleDateFormat("dd/MM/yyyy");
            s.setLenient(false);
            return s.parse(f.getText().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String ipLocal() {
        try {
            return java.net.InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "";
        }
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Cancelamento de Pedido", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String msg, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(this, msg + ":\n\n" + e.getMessage(), "Cancelamento de Pedido", JOptionPane.ERROR_MESSAGE);
    }

    /** Execucao isolada do modulo. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("Cancelamento de Pedido de Venda");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new ModuloCancelamentoPedido(System.getProperty("user.name")));
            f.setSize(1250, 720);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
