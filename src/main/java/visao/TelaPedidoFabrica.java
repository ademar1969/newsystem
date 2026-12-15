package visao;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Produto;
import estoque.EquipamentoRepository.Unidade;
import estoque.PedidoFabricaRepository;
import estoque.PedidoFabricaRepository.Item;
import estoque.PedidoFabricaRepository.Pedido;
import relatoriovendas.RelatorioTabela;
import relatoriovendas.RelatorioTabelaPdf;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * 1.9.4 - PEDIDO À FÁBRICA (menu Controle de Equipamentos).
 *  Aba 1: monta o pedido de CHEIOS e lê o código de barras dos VAZIOS que vão. Avisa empréstimo (vazios a menos)
 *         e devolução (barril da fábrica sendo devolvido). Grava, manda os vazios para a fábrica e gera o PDF.
 *  Aba 2: pedidos feitos; receber os cheios (lendo os códigos); aceite da devolução pela fábrica; saldo com cada fábrica.
 */
public class TelaPedidoFabrica extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74), VERMELHO = new Color(176, 32, 32), VERDE = new Color(20, 120, 60);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private final String usuario;
    private final PedidoFabricaRepository repo;
    private final EquipamentoRepository equip;

    // ---- aba 1: novo pedido
    private final JComboBox<String> cbFabrica = new JComboBox<>();
    private final JTextField txtDoc = new JTextField(12), txtObs = new JTextField(25);
    private final JComboBox<Produto> cbProduto = new JComboBox<>();
    private final JSpinner spQtd = new JSpinner(new SpinnerNumberModel(1, 1, 999, 1));
    private final DefaultTableModel mPedido = modelo("Equipamento (cheios pedidos)", "Qtd");
    private final Map<Integer, Integer> qtdPedida = new LinkedHashMap<>();
    private final Map<Integer, String> nomeProduto = new HashMap<>();
    private final JTextField txtCodigo = new JTextField(18);
    private final DefaultTableModel mVazios = modelo("Código", "Placa", "Equipamento", "Vai como");
    private final List<Unidade> vazios = new ArrayList<>();
    private final DefaultTableModel mResumo = modelo("Equipamento", "Pedido (cheios)", "Vazios nossos", "Devolução", "Situação");

    // ---- aba 2: pedidos
    private final DefaultTableModel mPedidos = modelo("Nº", "Data", "Fábrica", "Documento", "Pedido", "Recebido", "Empréstimo", "Devolução", "Situação");
    private final List<Pedido> pedidos = new ArrayList<>();
    private final JTable tPedidos = new JTable(mPedidos);
    private final DefaultTableModel mSaldo = modelo("Fábrica", "Equipamento", "Barris da fábrica conosco", "Devolução aguardando aceite", "Nossos na fábrica");

    public TelaPedidoFabrica(String usuario) {
        this.usuario = usuario == null ? "" : usuario;
        this.repo = new PedidoFabricaRepository(this.usuario);
        this.equip = repo.equipamentos();
        setLayout(new BorderLayout());
        JTabbedPane abas = new JTabbedPane();
        abas.setFont(abas.getFont().deriveFont(Font.BOLD, 13f));
        abas.addTab("1. Novo pedido (enviar vazios)", abaNovo());
        abas.addTab("2. Pedidos / receber cheios / devolução", abaPedidos());
        abas.addTab("3. Chopp à Kremer (internet)", new TelaPedidoKremer(this.usuario));   // 1.36.0
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) carregarPedidos(); });
        add(abas);
        carregarListas();
    }

    // =====================================================================
    // ABA 1
    // =====================================================================
    private JComponent abaNovo() {
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        topo.setBorder(new TitledBorder("Fábrica"));
        cbFabrica.setEditable(true);
        cbFabrica.setPreferredSize(new Dimension(260, 26));
        topo.add(new JLabel("Fábrica / fornecedor:"));
        topo.add(cbFabrica);
        topo.add(new JLabel("  Documento (NF / romaneio):"));
        topo.add(txtDoc);
        topo.add(new JLabel("  Obs.:"));
        topo.add(txtObs);
        p.add(topo, BorderLayout.NORTH);

        // pedido de cheios
        JPanel ped = new JPanel(new BorderLayout(4, 4));
        ped.setBorder(new TitledBorder("1) Cheios que estou pedindo"));
        JPanel addP = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        cbProduto.setPreferredSize(new Dimension(280, 26));
        JButton bAdd = new JButton("Adicionar");
        JButton bRem = new JButton("Tirar");
        addP.add(cbProduto);
        addP.add(spQtd);
        addP.add(bAdd);
        addP.add(bRem);
        ped.add(addP, BorderLayout.NORTH);
        JTable tPed = tabela(mPedido);
        ped.add(new JScrollPane(tPed));
        bAdd.addActionListener(e -> {
            Produto pr = (Produto) cbProduto.getSelectedItem();
            if (pr == null) return;
            nomeProduto.put(pr.controle, pr.descricao);
            qtdPedida.merge(pr.controle, (Integer) spQtd.getValue(), Integer::sum);
            atualizarPedido();
        });
        bRem.addActionListener(e -> {
            int r = tPed.getSelectedRow();
            if (r < 0) return;
            Integer ctrl = new ArrayList<>(qtdPedida.keySet()).get(r);
            qtdPedida.remove(ctrl);
            atualizarPedido();
        });

        // vazios lidos
        JPanel vaz = new JPanel(new BorderLayout(4, 4));
        vaz.setBorder(new TitledBorder("2) Vazios que estão indo - leia o código de barras (ou digite e Enter)"));
        JPanel lei = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        txtCodigo.setFont(txtCodigo.getFont().deriveFont(Font.BOLD, 15f));
        txtCodigo.setBackground(new Color(255, 236, 210));
        JButton bTirarV = new JButton("Tirar selecionado");
        lei.add(new JLabel("Código:"));
        lei.add(txtCodigo);
        lei.add(bTirarV);
        vaz.add(lei, BorderLayout.NORTH);
        JTable tVaz = tabela(mVazios);
        vaz.add(new JScrollPane(tVaz));
        txtCodigo.addActionListener(e -> lerVazio());
        bTirarV.addActionListener(e -> {
            int r = tVaz.getSelectedRow();
            if (r < 0) return;
            vazios.remove(r);
            atualizarVazios();
        });

        JPanel meio = new JPanel(new GridLayout(1, 2, 8, 0));
        meio.add(ped);
        meio.add(vaz);

        // resumo
        JPanel res = new JPanel(new BorderLayout(4, 4));
        res.setBorder(new TitledBorder("3) Conferência"));
        JTable tRes = tabela(mResumo);
        tRes.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
                String sit = String.valueOf(t.getModel().getValueAt(r, 4));
                if (!s) comp.setForeground(c == 4 ? (sit.startsWith("OK") ? VERDE : VERMELHO) : Color.BLACK);
                setFont(getFont().deriveFont(c == 4 ? Font.BOLD : Font.PLAIN));
                return comp;
            }
        });
        JScrollPane spRes = new JScrollPane(tRes);
        spRes.setPreferredSize(new Dimension(100, 150));
        res.add(spRes);
        JButton bGravar = new JButton("GRAVAR PEDIDO E ENVIAR OS VAZIOS");
        bGravar.setFont(bGravar.getFont().deriveFont(Font.BOLD, 14f));
        bGravar.setBackground(new Color(30, 80, 170));
        bGravar.setForeground(Color.WHITE);
        bGravar.addActionListener(e -> gravarPedido());
        JPanel sul = new JPanel(new BorderLayout(6, 6));
        sul.add(res);
        sul.add(bGravar, BorderLayout.SOUTH);

        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, meio, sul);
        sp.setResizeWeight(0.6);
        p.add(sp);
        return p;
    }

    private void carregarListas() {
        try {
            cbFabrica.removeAllItems();
            for (String f : equip.fornecedoresUsados()) cbFabrica.addItem(f);
            cbFabrica.setSelectedItem("");
            cbProduto.removeAllItems();
            for (Produto pr : equip.produtosControlados()) { cbProduto.addItem(pr); nomeProduto.put(pr.controle, pr.descricao); }
            cbProduto.setToolTipText(cbProduto.getItemCount() == 0
                    ? "Nenhum equipamento controlado. Marque o produto (barril) como \"controla unidades\" no Controle de Equipamentos."
                    : null);
        } catch (Exception e) {
            erro("Erro ao carregar listas", e);
        }
    }

    private String fabrica() {
        Object o = cbFabrica.getEditor().getItem();
        return o == null ? "" : o.toString().trim().toUpperCase();
    }

    private void lerVazio() {
        String cod = txtCodigo.getText().trim();
        txtCodigo.setText("");
        if (cod.isEmpty()) return;
        try {
            Unidade u = equip.buscarPorCodigo(cod);
            if (u == null) { avisoLeitura("Código " + cod + " não está cadastrado no Controle de Equipamentos."); return; }
            for (Unidade v : vazios) if (v.id == u.id) { avisoLeitura("O barril " + u.identificacao + " já foi lido."); return; }
            if (!u.disponivel()) { avisoLeitura("O barril " + u.identificacao + " não está na empresa: " + u.situacaoTexto()
                    + (u.comCliente() ? " (" + u.clienteNome + ")" : "") + "."); return; }
            if (u.emprestado() && !fabrica().isEmpty() && !u.proprietario.trim().equalsIgnoreCase(fabrica())) {
                avisoLeitura("O barril " + u.identificacao + " é da fábrica " + u.proprietario + ", não de " + fabrica() + "."); return;
            }
            if (u.emprestado() && fabrica().isEmpty()) cbFabrica.setSelectedItem(u.proprietario);
            vazios.add(u);
            nomeProduto.putIfAbsent(u.controle, u.descricao);
            atualizarVazios();
        } catch (Exception e) {
            erro("Erro ao ler o código", e);
        } finally {
            txtCodigo.requestFocusInWindow();
        }
    }

    private void avisoLeitura(String msg) {
        Toolkit.getDefaultToolkit().beep();
        JOptionPane.showMessageDialog(this, msg, "Leitura", JOptionPane.WARNING_MESSAGE);
    }

    private void atualizarPedido() {
        mPedido.setRowCount(0);
        for (Map.Entry<Integer, Integer> e : qtdPedida.entrySet()) mPedido.addRow(new Object[]{nome(e.getKey()), e.getValue()});
        atualizarResumo();
    }

    private void atualizarVazios() {
        mVazios.setRowCount(0);
        for (Unidade u : vazios)
            mVazios.addRow(new Object[]{u.identificacao, nv(u.placaAtivo), nome(u.controle),
                    u.emprestado() ? "DEVOLUÇÃO (barril da fábrica)" : "TROCA (nosso)"});
        atualizarResumo();
    }

    /** Por equipamento: {pedida, nossos, devolucao}. */
    private Map<Integer, int[]> contagem() {
        Map<Integer, int[]> m = new LinkedHashMap<>();
        for (Map.Entry<Integer, Integer> e : qtdPedida.entrySet()) m.computeIfAbsent(e.getKey(), k -> new int[3])[0] = e.getValue();
        for (Unidade u : vazios) m.computeIfAbsent(u.controle, k -> new int[3])[u.emprestado() ? 2 : 1]++;
        return m;
    }

    private static String situacao(int[] t) {
        List<String> s = new ArrayList<>();
        if (t[0] > t[1]) s.add("PEGANDO " + (t[0] - t[1]) + " EMPRESTADO(S)");
        if (t[1] > t[0]) s.add("enviando " + (t[1] - t[0]) + " vazio(s) a mais que o pedido");
        if (t[2] > 0) s.add("DEVOLVENDO " + t[2] + " (aguarda aceite da fábrica)");
        return s.isEmpty() ? "OK - troca exata" : String.join(" / ", s);
    }

    private void atualizarResumo() {
        mResumo.setRowCount(0);
        for (Map.Entry<Integer, int[]> e : contagem().entrySet()) {
            int[] t = e.getValue();
            mResumo.addRow(new Object[]{nome(e.getKey()), t[0], t[1], t[2], situacao(t)});
        }
    }

    private void gravarPedido() {
        String forn = fabrica();
        if (forn.isEmpty()) { aviso("Informe a fábrica / fornecedor."); cbFabrica.requestFocusInWindow(); return; }
        if (qtdPedida.isEmpty() && vazios.isEmpty()) { aviso("Monte o pedido: os cheios pedidos e/ou leia os vazios que estão indo."); return; }
        StringBuilder avisos = new StringBuilder();
        for (Map.Entry<Integer, int[]> e : contagem().entrySet()) {
            String s = situacao(e.getValue());
            if (!s.startsWith("OK")) avisos.append("\n   • ").append(nome(e.getKey())).append(": ").append(s);
        }
        String msg = "Gravar o pedido para " + forn + " e enviar " + vazios.size() + " vazio(s)?"
                + (avisos.length() == 0 ? "\n\nTroca exata: nada emprestado." : "\n\nATENÇÃO:" + avisos
                + "\n\n(Isso vai escrito no pedido para a fábrica.)");
        if (JOptionPane.showConfirmDialog(this, msg, "Pedido à fábrica",
                JOptionPane.YES_NO_OPTION, avisos.length() == 0 ? JOptionPane.QUESTION_MESSAGE : JOptionPane.WARNING_MESSAGE)
                != JOptionPane.YES_OPTION) return;
        try {
            List<Integer> ids = new ArrayList<>();
            for (Unidade u : vazios) ids.add(u.id);
            int id = repo.criarPedido(forn, txtDoc.getText(), txtObs.getText(), qtdPedida, ids);
            qtdPedida.clear();
            vazios.clear();
            txtDoc.setText("");
            txtObs.setText("");
            atualizarPedido();
            atualizarVazios();
            carregarListas();
            if (JOptionPane.showConfirmDialog(this, "Pedido nº " + id + " gravado. Os vazios saíram do estoque.\n\nGerar o PDF do pedido para a fábrica?",
                    "Pedido gravado", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) imprimir(id);
        } catch (Exception e) {
            erro("Não foi possível gravar o pedido", e);
        }
    }

    // =====================================================================
    // ABA 2
    // =====================================================================
    private JComponent abaPedidos() {
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton bReceber = new JButton("Receber cheios (ler códigos)");
        JButton bAceite = new JButton("Fábrica aceitou a devolução");
        JButton bPdf = new JButton("PDF do pedido");
        JButton bAtualizar = new JButton("Atualizar");
        bReceber.setFont(bReceber.getFont().deriveFont(Font.BOLD));
        bts.add(bReceber);
        bts.add(bAceite);
        bts.add(bPdf);
        bts.add(bAtualizar);
        p.add(bts, BorderLayout.NORTH);
        estilo(tPedidos);
        tPedidos.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
                if (!s) comp.setForeground((c == 6 || c == 7) && !"0".equals(String.valueOf(v)) && !String.valueOf(v).isEmpty() ? VERMELHO : Color.BLACK);
                return comp;
            }
        });
        JTable tSaldo = tabela(mSaldo);
        JScrollPane spS = new JScrollPane(tSaldo);
        spS.setBorder(new TitledBorder("Saldo com as fábricas (barris dela conosco = quanto devemos devolver)"));
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(tPedidos), spS);
        sp.setResizeWeight(0.65);
        p.add(sp);
        bAtualizar.addActionListener(e -> carregarPedidos());
        bReceber.addActionListener(e -> { Pedido x = pedidoSelecionado(); if (x != null) receber(x); });
        bAceite.addActionListener(e -> { Pedido x = pedidoSelecionado(); if (x != null) aceitar(x); });
        bPdf.addActionListener(e -> { Pedido x = pedidoSelecionado(); if (x != null) imprimir(x.id); });
        return p;
    }

    private Pedido pedidoSelecionado() {
        int r = tPedidos.getSelectedRow();
        if (r < 0) { aviso("Selecione um pedido na lista."); return null; }
        return pedidos.get(tPedidos.convertRowIndexToModel(r));
    }

    private void carregarPedidos() {
        try {
            pedidos.clear();
            pedidos.addAll(repo.listar(200));
            mPedidos.setRowCount(0);
            for (Pedido x : pedidos) {
                String sit = PedidoFabricaRepository.RECEBIDO.equals(x.status) ? "Recebido" : "Aguardando cheios";
                if (x.totalDevolucao() > 0) sit += x.devolucaoAceita ? " / devolução aceita" : " / DEVOLUÇÃO AGUARDA ACEITE";
                mPedidos.addRow(new Object[]{x.id, x.data == null ? "" : DATA.format(x.data), x.fornecedor, nv(x.documento),
                        x.totalPedido(), x.totalRecebido(), x.totalEmprestimo(), x.totalDevolucao(), sit});
            }
            mSaldo.setRowCount(0);
            for (String[] s : repo.saldos()) mSaldo.addRow(s);
        } catch (Exception e) {
            erro("Erro ao carregar os pedidos", e);
        }
    }

    /** Recebimento dos cheios: lê os códigos. Nosso -> estoque. Desconhecido -> barril da fábrica (emprestado). */
    private void receber(Pedido ped) {
        DefaultTableModel m = modelo("Código", "Equipamento", "O que é");
        List<Integer> ids = new ArrayList<>();
        Map<String, Integer> novos = new LinkedHashMap<>();
        JTextField cod = new JTextField(18);
        cod.setFont(cod.getFont().deriveFont(Font.BOLD, 15f));
        cod.setBackground(new Color(255, 236, 210));
        JLabel lbl = new JLabel(" ");
        Runnable contar = () -> lbl.setText((ids.size() + novos.size()) + " de " + ped.totalPedido() + " cheio(s) pedido(s) lidos");
        cod.addActionListener(e -> {
            String c = cod.getText().trim().toUpperCase();
            cod.setText("");
            if (c.isEmpty()) return;
            try {
                if (novos.containsKey(c)) { avisoLeitura("Código " + c + " já lido."); return; }
                PedidoFabricaRepository.Leitura l = repo.conferirRecebimento(c);
                if (l.unidade != null) {
                    if (l.problema != null) { avisoLeitura("Barril " + c + ": " + l.problema + "."); return; }
                    if (ids.contains(l.unidade.id)) { avisoLeitura("Código " + c + " já lido."); return; }
                    ids.add(l.unidade.id);
                    m.addRow(new Object[]{c, nome(l.unidade.controle), l.unidade.emprestado() ? "barril da fábrica voltando" : "NOSSO (volta ao estoque)"});
                } else {
                    Integer ctrl = escolherProduto(ped, c);
                    if (ctrl == null) return;
                    novos.put(c, ctrl);
                    m.addRow(new Object[]{c, nome(ctrl), "DA FÁBRICA - entra como EMPRESTADO"});
                }
                contar.run();
            } catch (Exception ex) {
                erro("Erro ao ler", ex);
            } finally {
                cod.requestFocusInWindow();
            }
        });
        JPanel pn = new JPanel(new BorderLayout(6, 6));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Pedido nº " + ped.id + " - " + ped.fornecedor + "   |   Código:"));
        top.add(cod);
        pn.add(top, BorderLayout.NORTH);
        JScrollPane sc = new JScrollPane(tabela(m));
        sc.setPreferredSize(new Dimension(640, 300));
        pn.add(sc);
        pn.add(lbl, BorderLayout.SOUTH);
        contar.run();
        SwingUtilities.invokeLater(cod::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(this, pn, "Receber cheios da fábrica", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION || (ids.isEmpty() && novos.isEmpty())) return;
        try {
            int n = repo.receber(ped.id, ids, novos, "Cheio - recebido no PEDIDO " + ped.id);
            carregarPedidos();
            JOptionPane.showMessageDialog(this, n + " barril(is) entraram no estoque."
                    + (novos.isEmpty() ? "" : "\n" + novos.size() + " são da fábrica e ficaram como EMPRESTADOS."));
        } catch (Exception e) {
            erro("Não foi possível receber", e);
        }
    }

    /** Código desconhecido no recebimento: de qual equipamento é (sugere o que ainda falta receber no pedido). */
    private Integer escolherProduto(Pedido ped, String codigo) {
        JComboBox<Produto> cb = new JComboBox<>();
        Produto sugerido = null;
        for (int i = 0; i < cbProduto.getItemCount(); i++) {
            Produto pr = cbProduto.getItemAt(i);
            cb.addItem(pr);
            for (Item it : ped.itens) if (it.controle == pr.controle && it.recebida < it.pedida && sugerido == null) sugerido = pr;
        }
        if (sugerido != null) cb.setSelectedItem(sugerido);
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 4));
        p.add(new JLabel("<html>O código <b>" + codigo + "</b> não é nosso: é um barril da fábrica <b>" + ped.fornecedor
                + "</b>.<br>Ele será cadastrado como EMPRESTADO. Qual é o equipamento?</html>"));
        p.add(cb);
        if (JOptionPane.showConfirmDialog(this, p, "Barril da fábrica", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION || cb.getSelectedItem() == null) return null;
        return ((Produto) cb.getSelectedItem()).controle;
    }

    private void aceitar(Pedido ped) {
        if (ped.totalDevolucao() == 0) { aviso("Este pedido não tem devolução de barril da fábrica."); return; }
        if (ped.devolucaoAceita) { aviso("A devolução deste pedido já foi aceita."); return; }
        if (JOptionPane.showConfirmDialog(this, "A fábrica " + ped.fornecedor + " aceitou a devolução de " + ped.totalDevolucao()
                        + " barril(is) dela (pedido nº " + ped.id + ")?\n\nEles saem do nosso controle (o histórico fica).",
                "Aceite da devolução", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            int n = repo.aceitarDevolucao(ped.id);
            carregarPedidos();
            JOptionPane.showMessageDialog(this, n + " barril(is) da fábrica baixados do controle.");
        } catch (Exception e) {
            erro("Não foi possível registrar o aceite", e);
        }
    }

    /** PDF do pedido para mandar / entregar à fábrica. */
    private void imprimir(int id) {
        try {
            Pedido p = repo.carregar(id);
            if (p == null) return;
            RelatorioTabela r = new RelatorioTabela();
            r.titulo = "Pedido à Fábrica nº " + p.id;
            r.subtitulo = p.fornecedor;
            r.nomeArquivo = "Pedido_Fabrica_" + p.id;
            r.paisagem = false;
            r.filtros.add("Fábrica: " + p.fornecedor);
            r.filtros.add("Data: " + (p.data == null ? "" : DATA.format(p.data)));
            if (p.documento != null && !p.documento.isEmpty()) r.filtros.add("Documento: " + p.documento);
            if (p.obs != null && !p.obs.isEmpty()) r.filtros.add("Obs.: " + p.obs);
            r.coluna("Equipamento", 40, false).coluna("Cheios pedidos", 12, true).coluna("Vazios enviados", 12, true)
                    .coluna("Devolução", 11, true).coluna("Empréstimo", 11, true).coluna("Recebidos", 11, true);
            for (Item i : p.itens) {
                RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, i.descricao, String.valueOf(i.pedida), String.valueOf(i.enviada),
                        String.valueOf(i.devolucao), String.valueOf(i.emprestimo), String.valueOf(i.recebida));
                l.alerta = i.emprestimo > 0 || i.devolucao > 0;
            }
            r.grupo("Barris (códigos)");
            for (String[] u : repo.unidadesDoPedido(id)) {
                String tipo = PedidoFabricaRepository.U_ENVIO.equals(u[0]) ? "Vazio enviado (troca)"
                        : PedidoFabricaRepository.U_DEVOLUCAO.equals(u[0]) ? "DEVOLUÇÃO de empréstimo" : "Cheio recebido";
                r.linha(RelatorioTabela.Tipo.NORMAL, u[3], u[1], u[2].isEmpty() ? "" : "placa " + u[2], tipo, u[4].isEmpty() ? "" : "da fábrica", "");
            }
            if (p.totalEmprestimo() > 0)
                r.notas.add("EMPRÉSTIMO: estamos pegando " + p.totalEmprestimo() + " barril(is) EMPRESTADO(S) da fábrica neste pedido.");
            if (p.totalDevolucao() > 0)
                r.notas.add("DEVOLUÇÃO: " + p.totalDevolucao() + " barril(is) da fábrica devolvido(s) - a fábrica deve ACEITAR e baixar do controle dela"
                        + (p.devolucaoAceita ? " (ACEITO)." : "."));
            r.resumo.add(new String[]{"Cheios pedidos", String.valueOf(p.totalPedido())});
            r.resumo.add(new String[]{"Empréstimo", String.valueOf(p.totalEmprestimo())});
            r.resumo.add(new String[]{"Devolução", String.valueOf(p.totalDevolucao())});
            File f = RelatorioTabelaPdf.gerar(r, usuario);
            try { Desktop.getDesktop().open(f); } catch (Exception ex) { JOptionPane.showMessageDialog(this, "PDF salvo em:\n" + f.getAbsolutePath()); }
        } catch (Exception e) {
            erro("Não foi possível gerar o PDF do pedido", e);
        }
    }

    // =====================================================================
    // utilidades
    // =====================================================================
    private String nome(int controle) {
        String n = nomeProduto.get(controle);
        return n == null || n.trim().isEmpty() ? "Produto controle " + controle : n;
    }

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

    private static String nv(String s) { return s == null ? "" : s; }

    private void aviso(String msg) { JOptionPane.showMessageDialog(this, msg, "Pedido à fábrica", JOptionPane.WARNING_MESSAGE); }

    private void erro(String msg, Exception e) {
        JOptionPane.showMessageDialog(this, msg + ":\n" + e.getMessage(), "Pedido à fábrica", JOptionPane.ERROR_MESSAGE);
    }
}
