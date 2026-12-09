package devolucao;

import java.awt.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
 *  MODULO DE DEVOLUCAO / TROCA DE PRODUTOS (independente)
 * ============================================================================
 *  - Ficha de devolucao amarrada ao NUMERO DO PEDIDO que fez a venda.
 *  - Cliente OBRIGATORIAMENTE cadastrado (pesquisa ou cadastro rapido).
 *  - Cada item escolhe o destino:
 *      VOLTA AO ESTOQUE  -> entrada no estoque (Kardex "Devolucao de cliente", doc = pedido)
 *      PERDA / QUEBRA    -> entra pela devolucao e sai na hora como quebra/avaria
 *                           (precisa de 2 administradores diferentes)
 *  - O valor devolvido vira CREDITO DE TROCA do cliente. No proximo pedido o PDV
 *    consulta o credito e da o desconto (cliente paga a diferenca ou nada).
 *  - O pedido de troca NAO emite cupom/NF (imposto ja foi pago na venda original):
 *    sai apenas o pedido sem efeito fiscal com "PRODUTO EM TROCA".
 * ============================================================================
 */
public class ModuloDevolucao extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERDE = new Color(20, 120, 50);
    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    static final String OPC_ESTOQUE = "Volta ao estoque";
    static final String OPC_PERDA = "Perda / quebra (baixa)";

    private final String usuario;
    private final DevolucaoRepository repo = new DevolucaoRepository();

    // ---- nova devolucao
    private final JTextField txtPedido = new JTextField(8);
    private final JLabel lblPedido = new JLabel("Informe o número do pedido de venda e tecle ENTER.");
    private final DefaultTableModel mItens = new DefaultTableModel(
            new Object[]{"Cód. Produto", "Descrição", "Vendido", "Já devolvido", "Disponível", "Vlr. Unit.",
                    "QTD DEVOLVER", "Destino", "Crédito"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c == 6 || c == 7; }
    };
    private final JTable tItens = new JTable(mItens);
    private final JLabel lblCliente = new JLabel("Nenhum cliente");
    private final JLabel lblSaldoCliente = new JLabel(" ");
    private final JTextArea txtMotivo = new JTextArea(3, 40);
    private final JLabel lblTotal = new JLabel("Crédito: R$ 0,00");
    private final JButton btnGravar = new JButton("Gravar Devolução e gerar crédito");
    private DevolucaoRepository.Pedido pedido;
    private int idCliente;
    private String nomeCliente = "";

    // ---- historico / creditos
    private final JTextField txtIni = new JTextField(8);
    private final JTextField txtFim = new JTextField(8);
    private final DefaultTableModel mHist = new DefaultTableModel(
            new Object[]{"Nº Devol.", "Data", "Nº Pedido", "Cliente", "Crédito", "Itens", "Motivo", "Usuário", "Autorizado por"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tHist = new JTable(mHist);
    private final List<DevolucaoRepository.Devolucao> historico = new ArrayList<>();
    private final DefaultTableModel mExtrato = new DefaultTableModel(
            new Object[]{"Data", "Tipo", "Valor", "Nº Devol.", "Nº Pedido", "Usuário", "Observação", "Saldo"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JLabel lblExtrato = new JLabel("Selecione uma devolução (ou pesquise um cliente) para ver o extrato de crédito.");

    public ModuloDevolucao(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(8, 8, 8, 8));
        Calendar cal = Calendar.getInstance();
        txtFim.setText(DATA.format(cal.getTime()));
        cal.add(Calendar.DAY_OF_MONTH, -30);
        txtIni.setText(DATA.format(cal.getTime()));

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Nova Devolução / Troca", montarAbaNova());
        abas.addTab("Devoluções e Créditos dos Clientes", montarAbaHistorico());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) carregarHistorico(); });
        add(abas, BorderLayout.CENTER);
        new Thread(() -> {
            try { DevolucaoRepository.garantirEstrutura(); } catch (Exception ex) {
                System.err.println("[Devolucao] estrutura: " + ex.getMessage());
            }
        }, "devolucao-estrutura").start();
    }

    // =====================================================================
    // ABA NOVA DEVOLUCAO
    // =====================================================================
    private JComponent montarAbaNova() {
        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        topo.add(new JLabel("Nº do Pedido de venda:"));
        txtPedido.setFont(txtPedido.getFont().deriveFont(Font.BOLD, 16f));
        topo.add(txtPedido);
        JButton btnBuscar = new JButton("Carregar pedido");
        topo.add(btnBuscar);
        JButton btnLimpar = new JButton("Limpar");
        topo.add(btnLimpar);
        lblPedido.setForeground(AZUL);
        lblPedido.setFont(lblPedido.getFont().deriveFont(Font.BOLD, 13f));
        JPanel norte = new JPanel(new BorderLayout());
        norte.add(topo, BorderLayout.NORTH);
        lblPedido.setBorder(new EmptyBorder(2, 8, 6, 8));
        norte.add(lblPedido, BorderLayout.SOUTH);
        btnBuscar.addActionListener(e -> carregarPedido());
        txtPedido.addActionListener(e -> carregarPedido());
        btnLimpar.addActionListener(e -> limpar());

        // itens
        tItens.setRowHeight(24);
        tItens.setSurrendersFocusOnKeystroke(true);
        tItens.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int[] larg = {90, 300, 70, 85, 75, 80, 95, 160, 90};
        for (int i = 0; i < larg.length; i++) tItens.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        JComboBox<String> cbDestino = new JComboBox<>(new String[]{OPC_ESTOQUE, OPC_PERDA});
        tItens.getColumnModel().getColumn(7).setCellEditor(new DefaultCellEditor(cbDestino));
        tItens.setDefaultRenderer(Object.class, new RenderItens());
        mItens.addTableModelListener(e -> {
            if (e.getColumn() == 6 || e.getColumn() == 7) recalcular();
        });
        JScrollPane sp = new JScrollPane(tItens);
        sp.setBorder(new TitledBorder("Produtos do pedido  —  digite a QTD DEVOLVER e escolha o DESTINO de cada item"));

        // cliente
        JPanel pCli = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        pCli.setBorder(new TitledBorder("Cliente (OBRIGATÓRIO - o crédito fica na ficha dele)"));
        lblCliente.setFont(lblCliente.getFont().deriveFont(Font.BOLD, 13f));
        pCli.add(lblCliente);
        JButton btnPesq = new JButton("Pesquisar cliente…");
        JButton btnCad = new JButton("Cadastrar cliente novo…");
        pCli.add(btnPesq);
        pCli.add(btnCad);
        lblSaldoCliente.setForeground(VERDE);
        pCli.add(lblSaldoCliente);
        btnPesq.addActionListener(e -> pesquisarCliente());
        btnCad.addActionListener(e -> cadastrarCliente());

        JPanel pMot = new JPanel(new BorderLayout());
        pMot.setBorder(new TitledBorder("Motivo da devolução (obrigatório)  —  ex.: cliente não gostou / produto com defeito / quebrado"));
        txtMotivo.setLineWrap(true);
        txtMotivo.setWrapStyleWord(true);
        pMot.add(new JScrollPane(txtMotivo), BorderLayout.CENTER);

        JPanel pBot = new JPanel(new BorderLayout());
        lblTotal.setFont(lblTotal.getFont().deriveFont(Font.BOLD, 20f));
        lblTotal.setForeground(VERDE);
        lblTotal.setBorder(new EmptyBorder(4, 8, 4, 8));
        btnGravar.setFont(btnGravar.getFont().deriveFont(Font.BOLD, 14f));
        btnGravar.setBackground(AZUL);
        btnGravar.setForeground(Color.WHITE);
        btnGravar.setOpaque(true);
        btnGravar.addActionListener(e -> {
            try {
                gravar();
            } catch (Throwable t) {
                t.printStackTrace();
                erro("Erro inesperado ao gravar a devolução:\n" + t);
            }
        });
        JLabel aviso = new JLabel("<html><small>Perda/quebra: o produto entra pela devolução e sai como QUEBRA na ficha Kardex "
                + "(2 senhas de administradores diferentes). O pedido de troca <b>não emite cupom/NF</b> — imposto já pago na venda original.</small></html>");
        aviso.setBorder(new EmptyBorder(0, 8, 0, 8));
        pBot.add(lblTotal, BorderLayout.WEST);
        pBot.add(aviso, BorderLayout.CENTER);
        pBot.add(btnGravar, BorderLayout.EAST);

        JPanel sul = new JPanel();
        sul.setLayout(new BoxLayout(sul, BoxLayout.Y_AXIS));
        sul.add(pCli);
        sul.add(pMot);
        sul.add(pBot);

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(norte, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        p.add(sul, BorderLayout.SOUTH);
        return p;
    }

    private void limpar() {
        pedido = null;
        idCliente = 0;
        nomeCliente = "";
        mItens.setRowCount(0);
        txtMotivo.setText("");
        txtPedido.setText("");
        lblPedido.setText("Informe o número do pedido de venda e tecle ENTER.");
        lblPedido.setForeground(AZUL);
        atualizarCliente();
        recalcular();
        txtPedido.requestFocusInWindow();
    }

    private void carregarPedido() {
        String t = txtPedido.getText().replaceAll("[^0-9]", "");
        if (t.isEmpty()) { aviso("Informe o número do pedido."); return; }
        try {
            DevolucaoRepository.Pedido p = repo.carregarPedido(Long.parseLong(t));
            if (p == null) { aviso("Pedido " + t + " não encontrado."); return; }
            pedido = p;
            mItens.setRowCount(0);
            for (DevolucaoRepository.ItemPedido it : p.itens) {
                mItens.addRow(new Object[]{it.codigoProduto, it.descricao, q(it.quantidadeVendida), q(it.quantidadeJaDevolvida),
                        q(it.disponivel()), MOEDA.format(it.valorUnitario), "", OPC_ESTOQUE, ""});
            }
            String sit = p.cancelado() ? "   —   PEDIDO CANCELADO (não aceita devolução)" : "";
            lblPedido.setText("Pedido " + p.id + "  |  " + (p.data == null ? "" : DATA_HORA.format(p.data)) + "  |  Cliente: "
                    + p.idCliente + " - " + p.nomeCliente + "  |  Total " + MOEDA.format(p.valorTotal) + "  |  " + p.formaPagamento + sit);
            lblPedido.setForeground(p.cancelado() ? VERMELHO : AZUL);
            if (p.idCliente > 1) {
                idCliente = p.idCliente;
                nomeCliente = p.nomeCliente;
            } else {
                idCliente = 0;
                nomeCliente = "";
            }
            atualizarCliente();
            recalcular();
            if (p.idCliente <= 1 && !p.cancelado()) {
                JOptionPane.showMessageDialog(this, "Este pedido foi feito para CONSUMIDOR / balcão.\n"
                        + "Para devolver é obrigatório identificar o cliente: pesquise ou cadastre o cliente.",
                        "Cliente obrigatório", JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception ex) {
            erro("Não foi possível carregar o pedido:\n" + ex.getMessage());
        }
    }

    private void atualizarCliente() {
        if (idCliente > 1) {
            lblCliente.setText(idCliente + " - " + nomeCliente);
            lblCliente.setForeground(AZUL);
            BigDecimal s = DevolucaoRepository.saldoCredito(idCliente);
            lblSaldoCliente.setText(s.signum() > 0 ? "   Crédito de troca atual: " + MOEDA.format(s) : "   Sem crédito de troca");
        } else {
            lblCliente.setText("NENHUM CLIENTE — pesquise ou cadastre");
            lblCliente.setForeground(VERMELHO);
            lblSaldoCliente.setText(" ");
        }
    }

    private void pesquisarCliente() {
        String termo = JOptionPane.showInputDialog(this, "Nome, código ou CPF/CNPJ do cliente:", "Pesquisar cliente",
                JOptionPane.QUESTION_MESSAGE);
        if (termo == null || termo.trim().isEmpty()) return;
        List<estoque.ClienteBusca.Cliente> l = estoque.ClienteBusca.buscar(termo.trim());
        l.removeIf(c -> c.id == null || c.id.trim().isEmpty() || "1".equals(c.id.trim()) || "0".equals(c.id.trim()));
        if (l.isEmpty()) {
            if (JOptionPane.showConfirmDialog(this, "Nenhum cliente encontrado. Deseja cadastrar agora?", "Pesquisar cliente",
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) cadastrarCliente();
            return;
        }
        JList<estoque.ClienteBusca.Cliente> lista = new JList<>(l.toArray(new estoque.ClienteBusca.Cliente[0]));
        lista.setSelectedIndex(0);
        lista.setVisibleRowCount(Math.min(12, l.size()));
        JScrollPane sp = new JScrollPane(lista);
        sp.setPreferredSize(new Dimension(520, 240));
        if (JOptionPane.showConfirmDialog(this, sp, "Selecione o cliente", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || lista.getSelectedValue() == null) return;
        estoque.ClienteBusca.Cliente c = lista.getSelectedValue();
        try {
            idCliente = Integer.parseInt(c.id.trim());
            nomeCliente = c.nome;
        } catch (NumberFormatException ex) {
            erro("Código de cliente inválido: " + c.id);
        }
        atualizarCliente();
    }

    private void cadastrarCliente() {
        JTextField nome = new JTextField(30), doc = new JTextField(18), fone = new JTextField(15);
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.add(new JLabel("Nome completo (obrigatório):")); p.add(nome);
        p.add(new JLabel("CPF / CNPJ (obrigatório):")); p.add(doc);
        p.add(new JLabel("Telefone:")); p.add(fone);
        while (true) {
            if (JOptionPane.showConfirmDialog(this, p, "Cadastro rápido do cliente", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            String n = nome.getText().trim(), d = doc.getText().replaceAll("[^0-9]", "");
            if (n.length() < 3) { aviso("Informe o nome do cliente."); continue; }
            if (d.length() != 11 && d.length() != 14) { aviso("Informe um CPF (11 dígitos) ou CNPJ (14 dígitos)."); continue; }
            try {
                idCliente = repo.cadastrarClienteRapido(n, d, fone.getText());
                nomeCliente = n.toUpperCase(Locale.ROOT);
                atualizarCliente();
                JOptionPane.showMessageDialog(this, "Cliente código " + idCliente + " (se o CPF/CNPJ já existia, foi usado o cadastro existente)"
                        + ".\nComplete o endereço depois em Cadastros > Clientes, se precisar.");
            } catch (Exception ex) {
                erro("Não foi possível cadastrar o cliente:\n" + ex.getMessage());
            }
            return;
        }
    }

    /** Le a grade e monta os itens a devolver; valida as quantidades. Retorna null em caso de erro (ja avisado). */
    private List<DevolucaoRepository.ItemDevolvido> itensDaGrade(boolean avisar) {
        List<DevolucaoRepository.ItemDevolvido> l = new ArrayList<>();
        if (pedido == null) return l;
        for (int r = 0; r < mItens.getRowCount() && r < pedido.itens.size(); r++) {
            String t = String.valueOf(mItens.getValueAt(r, 6) == null ? "" : mItens.getValueAt(r, 6)).trim();
            if (t.isEmpty()) continue;
            BigDecimal qtd;
            try {
                qtd = parseQtd(t);
            } catch (NumberFormatException ex) {
                if (avisar) aviso("Quantidade inválida na linha " + (r + 1) + ": " + t);
                return null;
            }
            if (qtd.signum() == 0) continue;
            DevolucaoRepository.ItemPedido it = pedido.itens.get(r);
            if (qtd.signum() < 0 || qtd.compareTo(it.disponivel()) > 0) {
                if (avisar) aviso(it.descricao + ":\nsó pode devolver até " + q(it.disponivel()) + ".");
                return null;
            }
            DevolucaoRepository.ItemDevolvido d = new DevolucaoRepository.ItemDevolvido();
            d.item = it;
            d.quantidade = qtd;
            d.destino = OPC_PERDA.equals(mItens.getValueAt(r, 7)) ? DevolucaoRepository.DESTINO_PERDA : DevolucaoRepository.DESTINO_ESTOQUE;
            l.add(d);
        }
        return l;
    }

    private boolean recalculando;

    private void recalcular() {
        if (recalculando) return;
        recalculando = true;
        try {
            BigDecimal total = BigDecimal.ZERO;
            if (pedido != null) {
                for (int r = 0; r < mItens.getRowCount() && r < pedido.itens.size(); r++) {
                    String t = String.valueOf(mItens.getValueAt(r, 6) == null ? "" : mItens.getValueAt(r, 6)).trim();
                    String v = "";
                    try {
                        if (!t.isEmpty()) {
                            BigDecimal qtd = parseQtd(t);
                            BigDecimal val = pedido.itens.get(r).valorUnitario.multiply(qtd).setScale(2, RoundingMode.HALF_UP);
                            total = total.add(val);
                            v = MOEDA.format(val);
                        }
                    } catch (NumberFormatException ignored) { v = "?"; }
                    mItens.setValueAt(v, r, 8);
                }
            }
            lblTotal.setText("Crédito: " + MOEDA.format(total));
            btnGravar.setEnabled(true);
        } finally {
            recalculando = false;
        }
    }

    private void gravar() {
        // confirma o que foi digitado na celula (o clique no botao nao encerra a edicao sozinho)
        if (tItens.isEditing() && !tItens.getCellEditor().stopCellEditing()) tItens.getCellEditor().cancelCellEditing();
        recalcular();
        if (pedido == null) { aviso("Carregue primeiro o pedido de venda (Nº do pedido + ENTER)."); txtPedido.requestFocusInWindow(); return; }
        if (pedido.cancelado()) { aviso("Pedido cancelado não aceita devolução."); return; }
        List<DevolucaoRepository.ItemDevolvido> itens = itensDaGrade(true);
        if (itens == null) return;
        if (itens.isEmpty()) { aviso("Digite a quantidade a devolver em pelo menos um produto."); return; }
        if (idCliente <= 1) {
            aviso("Cliente obrigatório: pesquise ou cadastre o cliente que está devolvendo.");
            return;
        }
        String motivo = txtMotivo.getText().trim();
        if (motivo.length() < 5) { aviso("Informe o motivo da devolução."); txtMotivo.requestFocusInWindow(); return; }

        boolean temPerda = false;
        for (DevolucaoRepository.ItemDevolvido d : itens) {
            if (DevolucaoRepository.DESTINO_PERDA.equals(d.destino)) {
                temPerda = true;
                String m = JOptionPane.showInputDialog(this, "Produto " + d.item.descricao
                        + " vai para PERDA / QUEBRA.\nDescreva o dano (ex.: tela quebrada, embalagem violada):",
                        "Perda / quebra", JOptionPane.WARNING_MESSAGE);
                if (m == null) return;
                d.motivoPerda = m.trim();
            }
        }
        BigDecimal total = BigDecimal.ZERO;
        StringBuilder resumo = new StringBuilder();
        for (DevolucaoRepository.ItemDevolvido d : itens) {
            total = total.add(d.valor());
            resumo.append("• ").append(d.item.descricao).append("  x ").append(q(d.quantidade)).append("  = ")
                    .append(MOEDA.format(d.valor())).append(DevolucaoRepository.DESTINO_PERDA.equals(d.destino) ? "  [PERDA/QUEBRA]" : "  [volta ao estoque]")
                    .append('\n');
        }
        String msg = "Devolução do pedido " + pedido.id + "\nCliente: " + idCliente + " - " + nomeCliente + "\n\n" + resumo
                + "\nCRÉDITO DE TROCA: " + MOEDA.format(total);
        if (JOptionPane.showConfirmDialog(this, msg + "\n\nConfirma a devolução?", "Confirmar devolução",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        String autorizado;
        if (temPerda) {
            String[] dois = visao.AutorizacaoAdmin.solicitarDoisAdministradores(this, "Devolução com perda / quebra",
                    msg + "\n\nHá produto para baixa por PERDA: exige 2 administradores diferentes.");
            if (dois == null) return;
            autorizado = dois[0] + " / " + dois[1];
        } else {
            autorizado = visao.AutorizacaoAdmin.autorizarSeNecessario(this, "Devolução de produtos", msg);
            if (autorizado == null) return;
        }
        // grava fora da tela (não trava o sistema) e mostra que está processando
        final DevolucaoRepository.Pedido ped = pedido;
        final int cli = idCliente;
        final String nome = nomeCliente;
        final BigDecimal totalCredito = total;
        final String aut = autorizado;
        btnGravar.setEnabled(false);
        btnGravar.setText("Gravando devolução...");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                long idDev = repo.gravar(ped, cli, nome, itens, motivo, usuario, aut);
                return new Object[]{idDev, DevolucaoRepository.saldoCredito(cli)};
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnGravar.setText("Gravar Devolução e gerar crédito");
                btnGravar.setEnabled(true);
                try {
                    Object[] r = get();
                    mostrarComprovante((Long) r[0], ped, cli, nome, itens, totalCredito, (BigDecimal) r[1], motivo, aut);
                    limpar();
                } catch (java.util.concurrent.ExecutionException ex) {
                    Throwable c = ex.getCause() == null ? ex : ex.getCause();
                    c.printStackTrace();
                    erro("A devolução NÃO foi gravada:\n" + (c.getMessage() == null ? c.toString() : c.getMessage()));
                } catch (Exception ex) {
                    erro("A devolução NÃO foi gravada:\n" + ex);
                }
            }
        }.execute();
    }

    private void mostrarComprovante(long idDev, DevolucaoRepository.Pedido p, int idCli, String nome,
                                    List<DevolucaoRepository.ItemDevolvido> itens, BigDecimal total, BigDecimal saldo,
                                    String motivo, String autorizado) {
        StringBuilder sb = new StringBuilder();
        sb.append("========================================\n");
        sb.append("   COMPROVANTE DE DEVOLUÇÃO / VALE-TROCA\n");
        sb.append("        *** SEM VALOR FISCAL ***\n");
        sb.append("========================================\n");
        sb.append("Devolução nº : ").append(idDev).append('\n');
        sb.append("Data         : ").append(DATA_HORA.format(new Date())).append('\n');
        sb.append("Pedido origem: ").append(p.id).append(p.data == null ? "" : "  de " + DATA.format(p.data)).append('\n');
        sb.append("Cliente      : ").append(idCli).append(" - ").append(nome).append('\n');
        sb.append("----------------------------------------\n");
        for (DevolucaoRepository.ItemDevolvido d : itens) {
            sb.append(d.item.codigoProduto).append(' ').append(d.item.descricao).append('\n');
            sb.append("   ").append(q(d.quantidade)).append(" x ").append(MOEDA.format(d.item.valorUnitario))
                    .append(" = ").append(MOEDA.format(d.valor()))
                    .append(DevolucaoRepository.DESTINO_PERDA.equals(d.destino) ? "  (PERDA/QUEBRA)" : "").append('\n');
        }
        sb.append("----------------------------------------\n");
        sb.append("CRÉDITO GERADO   : ").append(MOEDA.format(total)).append('\n');
        sb.append("SALDO DE CRÉDITO : ").append(MOEDA.format(saldo)).append('\n');
        sb.append("Motivo: ").append(motivo).append('\n');
        sb.append("Operador: ").append(usuario).append("   Autorizado: ").append(autorizado).append('\n');
        sb.append("\nO crédito será descontado automaticamente\nno próximo pedido deste cliente.\n\n");
        sb.append("\n________________________________________\n          Assinatura do cliente\n");
        JTextArea area = new JTextArea(sb.toString());
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setEditable(false);
        JScrollPane sp = new JScrollPane(area);
        sp.setPreferredSize(new Dimension(430, 460));
        Object[] ops = {"Imprimir", "Térmica direta", "Fechar"};
        int r = JOptionPane.showOptionDialog(this, sp, "Devolução " + idDev + " gravada", JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, ops, ops[0]);
        if (r == 0) {
            try { area.print(); } catch (Exception ex) { erro("Falha ao imprimir: " + ex.getMessage()); }
        } else if (r == 1) {
            termica.ImpressoraTermica.imprimirTexto(this, area.getText(), "Devolução " + idDev);
        }
    }

    // =====================================================================
    // ABA HISTORICO / CREDITOS
    // =====================================================================
    private JComponent montarAbaHistorico() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("De:"));
        filtros.add(txtIni);
        filtros.add(new JLabel("Até:"));
        filtros.add(txtFim);
        JButton btn = new JButton("Atualizar");
        filtros.add(btn);
        btn.addActionListener(e -> carregarHistorico());
        JButton btnCli = new JButton("Extrato de crédito de um cliente…");
        filtros.add(btnCli);
        btnCli.addActionListener(e -> {
            int antes = idCliente;
            String n = nomeCliente;
            pesquisarCliente();
            if (idCliente > 1) carregarExtrato(idCliente, nomeCliente);
            idCliente = antes;
            nomeCliente = n;
            atualizarCliente();
        });

        tHist.setRowHeight(22);
        int[] larg = {70, 115, 75, 200, 90, 320, 220, 90, 160};
        for (int i = 0; i < larg.length; i++) tHist.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tHist.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        tHist.getSelectionModel().addListSelectionListener(e -> {
            int r = tHist.getSelectedRow();
            if (!e.getValueIsAdjusting() && r >= 0 && r < historico.size()) {
                carregarExtrato(historico.get(r).idCliente, historico.get(r).nomeCliente);
            }
        });
        JScrollPane sp1 = new JScrollPane(tHist);
        sp1.setBorder(new TitledBorder("Fichas de devolução"));

        JTable tExt = new JTable(mExtrato);
        tExt.setRowHeight(22);
        JPanel pExt = new JPanel(new BorderLayout());
        lblExtrato.setFont(lblExtrato.getFont().deriveFont(Font.BOLD));
        lblExtrato.setBorder(new EmptyBorder(2, 4, 4, 4));
        pExt.add(lblExtrato, BorderLayout.NORTH);
        pExt.add(new JScrollPane(tExt), BorderLayout.CENTER);
        pExt.setBorder(new TitledBorder("Extrato do crédito de troca (CRÉDITO = devolução | USO = desconto em pedido)"));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, sp1, pExt);
        split.setResizeWeight(0.55);
        JPanel p = new JPanel(new BorderLayout());
        p.add(filtros, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        return p;
    }

    private void carregarHistorico() {
        try {
            Date ini = DATA.parse(txtIni.getText().trim()), fim = DATA.parse(txtFim.getText().trim());
            historico.clear();
            historico.addAll(repo.listar(ini, fim));
            mHist.setRowCount(0);
            for (DevolucaoRepository.Devolucao d : historico) {
                mHist.addRow(new Object[]{d.id, d.data == null ? "" : DATA_HORA.format(d.data), d.vendaId,
                        d.idCliente + " - " + d.nomeCliente, MOEDA.format(d.valor), d.itens, d.motivo, d.usuario, d.autorizadoPor});
            }
        } catch (java.text.ParseException ex) {
            aviso("Datas no formato dd/mm/aaaa.");
        } catch (Exception ex) {
            erro("Não foi possível listar as devoluções:\n" + ex.getMessage());
        }
    }

    private void carregarExtrato(int idCli, String nome) {
        try {
            mExtrato.setRowCount(0);
            BigDecimal saldo = BigDecimal.ZERO;
            for (DevolucaoRepository.MovCredito m : repo.extratoCredito(idCli)) {
                saldo = saldo.add(m.valor);
                mExtrato.addRow(new Object[]{m.data == null ? "" : DATA_HORA.format(m.data), m.tipo, MOEDA.format(m.valor),
                        m.devolucaoId == 0 ? "" : m.devolucaoId, m.vendaId == 0 ? "" : m.vendaId, m.usuario, m.obs, MOEDA.format(saldo)});
            }
            lblExtrato.setText("Cliente " + idCli + " - " + nome + "   |   SALDO DE CRÉDITO: " + MOEDA.format(saldo.max(BigDecimal.ZERO)));
        } catch (Exception ex) {
            erro("Não foi possível carregar o extrato:\n" + ex.getMessage());
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private class RenderItens extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, foco, r, c);
            setHorizontalAlignment(c >= 2 && c != 7 ? RIGHT : LEFT);
            if (!sel) {
                setBackground(c == 6 || c == 7 ? new Color(255, 250, 215) : Color.WHITE);
                setForeground(c == 7 && OPC_PERDA.equals(v) ? VERMELHO : Color.BLACK);
            }
            if (c == 6) setFont(getFont().deriveFont(Font.BOLD));
            return this;
        }
    }

    /** Aceita 1 / 1,5 / 1.5 / 1.600,500 */
    static BigDecimal parseQtd(String t) {
        String s = t.trim().replace(" ", "");
        if (s.contains(",")) s = s.replace(".", "").replace(',', '.');
        return new BigDecimal(s);
    }

    static String q(BigDecimal b) {
        if (b == null) return "0";
        String s = b.stripTrailingZeros().toPlainString();
        return s.replace('.', ',');
    }

    private void aviso(String m) { JOptionPane.showMessageDialog(this, m, "Devolução", JOptionPane.WARNING_MESSAGE); }

    private void erro(String m) { JOptionPane.showMessageDialog(this, m, "Devolução", JOptionPane.ERROR_MESSAGE); }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("Devolução / Troca de Produtos");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new ModuloDevolucao(visao.AutorizacaoAdmin.usuarioLogado()));
            f.setSize(1200, 760);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
