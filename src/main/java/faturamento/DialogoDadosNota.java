package faturamento;

import fiscal.ConfigFiscal;
import fiscal.DestinatarioNfe;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.prefs.Preferences;

/** Ultima etapa: CFOP, condicao de pagamento, transportadora, mensagens e EMITIR. */
class DialogoDadosNota extends JDialog {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Preferences PREF = Preferences.userNodeForPackage(DialogoDadosNota.class);

    static final String[][] CFOPS = {
            {"5102", "VENDA DE MERCADORIA", "Venda de mercadoria adquirida de terceiros (dentro do estado)"},
            {"6102", "VENDA DE MERCADORIA", "Venda de mercadoria adquirida de terceiros (fora do estado)"},
            {"5405", "VENDA DE MERCADORIA", "Venda c/ ICMS por substituição tributária (dentro do estado)"},
            {"6404", "VENDA DE MERCADORIA", "Venda c/ ICMS por substituição tributária (fora do estado)"},
            {"5101", "VENDA DE PRODUCAO", "Venda de produção do estabelecimento (dentro do estado)"},
            {"5949", "OUTRAS SAIDAS", "Outra saída não especificada (dentro do estado)"},
            {"6949", "OUTRAS SAIDAS", "Outra saída não especificada (fora do estado)"},
    };

    /** {descricao, tPag, indicador (0 vista / 1 prazo)} */
    static final String[][] CONDICOES = {
            {"CREDIÁRIO DA LOJA (a prazo)", "05", "1"},
            {"BOLETO BANCÁRIO (a prazo)", "15", "1"},
            {"DUPLICATA MERCANTIL (a prazo)", "14", "1"},
            {"À VISTA - DINHEIRO", "01", "0"},
            {"À VISTA - PIX", "17", "0"},
            {"À VISTA - CARTÃO DE DÉBITO", "04", "0"},
            {"CARTÃO DE CRÉDITO", "03", "0"},
            {"DEPÓSITO / TRANSFERÊNCIA", "18", "0"},
            {"SEM PAGAMENTO", "90", "0"},
    };

    static final String[] FRETES = {
            "9 - Sem ocorrência de transporte",
            "0 - Por conta do remetente (CIF)",
            "1 - Por conta do destinatário (FOB)",
            "2 - Por conta de terceiros",
            "3 - Transporte próprio do remetente",
            "4 - Transporte próprio do destinatário"};

    static String descricaoFrete(int m) {
        for (String f : FRETES) if (f.startsWith(m + " ")) return f.substring(4);
        return String.valueOf(m);
    }

    private final BigDecimal totalNota;
    private final DestinatarioNfe dest;

    // Operacao
    private final JComboBox<String> cbCfop = new JComboBox<>();
    private final JTextField txtNatureza = new JTextField(30);
    private final JCheckBox chkConsumidorFinal = new JCheckBox("Consumidor final (uso/consumo)");
    private final JComboBox<String> cbPresenca = new JComboBox<>(new String[]{
            "1 - Operação presencial", "9 - Não presencial (outros)", "2 - Pela internet", "3 - Teleatendimento", "0 - Não se aplica"});
    private final JCheckBox chkAgrupar = new JCheckBox("Agrupar itens iguais (mesmo produto, preço e observação) de pedidos diferentes — no mesmo pedido nunca agrupa", true);
    // Condicao
    private final JComboBox<String> cbCondicao = new JComboBox<>();
    private final JSpinner spParcelas = new JSpinner(new SpinnerNumberModel(1, 1, 36, 1));
    private final JTextField txtPrimeiroVenc = new JTextField(10);
    private final JSpinner spIntervalo = new JSpinner(new SpinnerNumberModel(30, 1, 365, 1));
    private final DefaultTableModel mParcelas = new DefaultTableModel(new String[]{"Parcela", "Vencimento", "Valor (R$)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return c > 0; }
    };
    private final JTable tbParcelas = new JTable(mParcelas);
    private final JLabel lblSomaParcelas = new JLabel();
    // Transporte
    private final JComboBox<String> cbFrete = new JComboBox<>(FRETES);
    private final JTextField tNome = new JTextField(30), tDoc = new JTextField(16), tIe = new JTextField(14),
            tEnd = new JTextField(30), tMun = new JTextField(20), tUf = new JTextField(3), tPlaca = new JTextField(8),
            tPlacaUf = new JTextField(3), tVolQtd = new JTextField(6), tVolEsp = new JTextField(12), tVolMarca = new JTextField(12),
            tPesoB = new JTextField(8), tPesoL = new JTextField(8);
    // Mensagens
    private final JTextArea txtObs = new JTextArea(6, 60);
    /** Observacao guardada no cliente (fat_obs_cliente) - "" se nao tem. */
    private final String obsCliente;
    private final JTextArea txtObsFisco = new JTextArea(3, 60);

    private final Predicate<DadosNotaFat> emitir;

    DialogoDadosNota(Window pai, List<PedidoFat> pedidos, BigDecimal totalNota, DestinatarioNfe dest,
                     Consumer<DadosNotaFat> verificar, Consumer<DadosNotaFat> previa, Predicate<DadosNotaFat> emitir) {
        super(pai, "Dados da NF-e — CFOP, condição, transportadora e emissão", ModalityType.APPLICATION_MODAL);
        this.totalNota = totalNota;
        this.dest = dest;
        this.emitir = emitir;
        // observacao guardada no cliente na ultima NF-e (volta preenchida)
        this.obsCliente = pedidos.isEmpty() ? "" : new FaturamentoRepository().obsDoCliente(pedidos.get(0).idCliente);

        // ---------- cabecalho ----------
        JPanel cab = new JPanel(new BorderLayout());
        cab.setBackground(UiFat.AZUL_ESCURO);
        cab.setBorder(new EmptyBorder(10, 14, 10, 14));
        StringBuilder peds = new StringBuilder();
        for (PedidoFat p : pedidos) peds.append(peds.length() > 0 ? ", " : "").append(p.idVenda);
        JLabel l1 = UiFat.rotuloForte(dest.nome + "  (" + PreviaNotaHtml.fmtDoc(dest.cpfCnpj) + ")  —  " + dest.municipio + "/" + dest.uf, 15, Color.WHITE);
        JLabel l2 = UiFat.rotuloForte("Pedidos: " + peds + "     Total da nota: R$ " + UiFat.moeda(totalNota), 13, new Color(190, 210, 230));
        JPanel txt = new JPanel(new GridLayout(2, 1));
        txt.setOpaque(false);
        txt.add(l1);
        txt.add(l2);
        cab.add(txt, BorderLayout.CENTER);

        JTabbedPane abas = new JTabbedPane();
        abas.setFont(new Font(UiFat.FONTE, Font.PLAIN, 13));
        abas.addTab("1. Operação e condição", abaOperacao(pedidos));
        abas.addTab("2. Transportadora / volumes", abaTransporte());
        abas.addTab("3. Mensagem / observação", abaMensagens(peds.toString()));

        JPanel rodape = new JPanel(new BorderLayout());
        rodape.setBorder(new EmptyBorder(8, 10, 8, 10));
        JLabel amb = UiFat.rotuloForte("1".equals(ConfigFiscal.AMBIENTE.trim()) ? "Ambiente: PRODUÇÃO" : "Ambiente: HOMOLOGAÇÃO (teste)", 12,
                "1".equals(ConfigFiscal.AMBIENTE.trim()) ? UiFat.VERDE : UiFat.LARANJA);
        rodape.add(amb, BorderLayout.WEST);
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton bVer = UiFat.botao("Verificar erros", UiFat.CINZA);
        JButton bPrev = UiFat.botao("Pré-visualizar", UiFat.AZUL);
        JButton bEmitir = UiFat.botao("EMITIR NF-e", UiFat.VERDE);
        bEmitir.setFont(new Font(UiFat.FONTE, Font.BOLD, 14));
        JButton bCancelar = UiFat.botaoLeve("Cancelar");
        botoes.add(bVer);
        botoes.add(bPrev);
        botoes.add(bEmitir);
        botoes.add(bCancelar);
        rodape.add(botoes, BorderLayout.EAST);

        bVer.addActionListener(e -> { DadosNotaFat d = coletar(); if (d != null) verificar.accept(d); });
        bPrev.addActionListener(e -> { DadosNotaFat d = coletar(); if (d != null) previa.accept(d); });
        bEmitir.addActionListener(e -> emitirAgora());
        bCancelar.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        JPanel raiz = new JPanel(new BorderLayout());
        raiz.add(cab, BorderLayout.NORTH);
        raiz.add(abas, BorderLayout.CENTER);
        raiz.add(rodape, BorderLayout.SOUTH);
        setContentPane(raiz);
        setSize(960, 640);
        setLocationRelativeTo(pai);
    }

    // =====================================================================
    private JPanel abaOperacao(List<PedidoFat> pedidos) {
        boolean fora = dest.uf.trim().length() == 2 && !dest.uf.trim().equalsIgnoreCase(ConfigFiscal.UF);
        for (String[] c : CFOPS) cbCfop.addItem(c[0] + " - " + c[2]);
        cbCfop.setEditable(true);
        cbCfop.setSelectedIndex(fora ? 1 : 0);
        txtNatureza.setText("VENDA DE MERCADORIA");
        cbCfop.addActionListener(e -> {
            String cf = cfopSelecionado();
            for (String[] c : CFOPS) if (c[0].equals(cf)) txtNatureza.setText(c[1]);
        });
        chkConsumidorFinal.setSelected(dest.indicadorIe() != 1);
        chkConsumidorFinal.setToolTipText("Desmarque quando o cliente com IE compra para revenda/industrialização.");

        for (String[] c : CONDICOES) cbCondicao.addItem(c[0]);
        boolean temSaldo = false;
        for (PedidoFat p : pedidos) if (p.saldoDevedor().signum() > 0) temSaldo = true;
        cbCondicao.setSelectedIndex(temSaldo ? 0 : 3);
        txtPrimeiroVenc.setText(LocalDate.now().format(DATA));   // 1.30.0: vence no dia da emissao (so muda se alterar)
        cbCondicao.addActionListener(e -> ajustarParcelas());

        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        GridBagConstraints g = base();
        linha(p, g, 0, "CFOP:", cbCfop);
        linha(p, g, 1, "Natureza da operação:", txtNatureza);
        JPanel op = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        op.add(chkConsumidorFinal);
        op.add(Box.createHorizontalStrut(20));
        op.add(UiFat.rotulo("Presença: "));
        op.add(cbPresenca);
        linha(p, g, 2, "", op);
        linha(p, g, 3, "", chkAgrupar);

        JPanel cond = new JPanel(new BorderLayout(6, 6));
        cond.setBorder(UiFat.titulo("Condição de pagamento"));
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        l1.add(UiFat.rotulo("Condição:"));
        l1.add(cbCondicao);
        l1.add(UiFat.rotulo("  Parcelas:"));
        l1.add(spParcelas);
        l1.add(UiFat.rotulo("1º vencimento:"));
        l1.add(txtPrimeiroVenc);
        l1.add(UiFat.rotulo("Intervalo (dias):"));
        l1.add(spIntervalo);
        JButton gerar = UiFat.botaoLeve("Gerar parcelas");
        l1.add(gerar);
        cond.add(l1, BorderLayout.NORTH);
        UiFat.estilizar(tbParcelas);
        tbParcelas.setAutoCreateRowSorter(false);
        JScrollPane sp = new JScrollPane(tbParcelas);
        sp.setPreferredSize(new Dimension(400, 150));
        cond.add(sp, BorderLayout.CENTER);
        cond.add(lblSomaParcelas, BorderLayout.SOUTH);
        gerar.addActionListener(e -> gerarParcelas());
        mParcelas.addTableModelListener(e -> atualizarSoma());

        g.gridx = 0; g.gridy = 4; g.gridwidth = 2; g.weightx = 1; g.weighty = 1; g.fill = GridBagConstraints.BOTH;
        p.add(cond, g);
        gerarParcelas();
        ajustarParcelas();
        return p;
    }

    private JPanel abaTransporte() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        GridBagConstraints g = base();
        linha(p, g, 0, "Modalidade do frete:", cbFrete);
        linha(p, g, 1, "Transportadora (razão social):", tNome);
        linha(p, g, 2, "CNPJ / CPF:", pares(tDoc, "IE:", tIe));
        linha(p, g, 3, "Endereço:", tEnd);
        linha(p, g, 4, "Município:", pares(tMun, "UF:", tUf));
        linha(p, g, 5, "Placa do veículo:", pares(tPlaca, "UF da placa:", tPlacaUf));
        JPanel vol = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        vol.add(UiFat.rotulo("Quantidade:")); vol.add(tVolQtd);
        vol.add(UiFat.rotulo("Espécie:")); vol.add(tVolEsp);
        vol.add(UiFat.rotulo("Marca:")); vol.add(tVolMarca);
        linha(p, g, 6, "Volumes:", vol);
        linha(p, g, 7, "Peso bruto (kg):", pares(tPesoB, "Peso líquido (kg):", tPesoL));
        JButton ultima = UiFat.botaoLeve("Usar a última transportadora");
        JButton limpar = UiFat.botaoLeve("Limpar");
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        bt.add(ultima);
        bt.add(limpar);
        linha(p, g, 8, "", bt);
        g.gridy = 9; g.weighty = 1;
        p.add(new JLabel(), g);
        ultima.addActionListener(e -> carregarUltimaTransportadora());
        limpar.addActionListener(e -> {
            for (JTextField t : new JTextField[]{tNome, tDoc, tIe, tEnd, tMun, tUf, tPlaca, tPlacaUf, tVolQtd, tVolEsp, tVolMarca, tPesoB, tPesoL}) t.setText("");
            cbFrete.setSelectedIndex(0);
        });
        return p;
    }

    private JPanel abaMensagens(String pedidos) {
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        txtObs.setLineWrap(true);
        txtObs.setWrapStyleWord(true);
        txtObsFisco.setLineWrap(true);
        txtObsFisco.setWrapStyleWord(true);
        String padrao = PREF.get("obs_padrao", "");
        // 1o a observacao guardada neste cliente; sem ela, a mensagem padrao
        txtObs.setText(obsCliente.isEmpty() ? padrao : obsCliente);
        JPanel a = new JPanel(new BorderLayout(4, 4));
        a.add(UiFat.rotulo("<html>Informações complementares (vão no DANFE). A referência \"PEDIDOS: " + pedidos + "\" é incluída automaticamente."
                + "<br>Este texto fica guardado no cadastro do cliente ao emitir e volta preenchido no próximo faturamento"
                + (obsCliente.isEmpty() ? "." : " <b>(preenchido com a observação da última nota deste cliente)</b>.") + "</html>"), BorderLayout.NORTH);
        a.add(new JScrollPane(txtObs), BorderLayout.CENTER);
        JCheckBox salvarPadrao = new JCheckBox("Guardar este texto como mensagem padrão");
        salvarPadrao.addActionListener(e -> { if (salvarPadrao.isSelected()) PREF.put("obs_padrao", txtObs.getText().trim()); });
        a.add(salvarPadrao, BorderLayout.SOUTH);
        JPanel b = new JPanel(new BorderLayout(4, 4));
        b.add(UiFat.rotulo("Informações de interesse do fisco (opcional):"), BorderLayout.NORTH);
        b.add(new JScrollPane(txtObsFisco), BorderLayout.CENTER);
        p.add(a, BorderLayout.CENTER);
        p.add(b, BorderLayout.SOUTH);
        return p;
    }

    // =====================================================================
    private String cfopSelecionado() {
        Object o = cbCfop.getEditor().getItem();
        String s = o == null ? "" : o.toString();
        s = s.replaceAll("[^0-9].*$", "").trim();
        if (s.isEmpty() && o != null) s = o.toString().replaceAll("[^0-9]", "");
        return s.length() > 4 ? s.substring(0, 4) : s;
    }

    private String[] condicao() { return CONDICOES[Math.max(0, cbCondicao.getSelectedIndex())]; }

    private void ajustarParcelas() {
        boolean prazo = "1".equals(condicao()[2]);
        spParcelas.setEnabled(prazo);
        txtPrimeiroVenc.setEnabled(prazo);
        spIntervalo.setEnabled(prazo);
        tbParcelas.setEnabled(prazo);
        atualizarSoma();
    }

    private void gerarParcelas() {
        LocalDate venc;
        try {
            venc = LocalDate.parse(txtPrimeiroVenc.getText().trim(), DATA);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "1º vencimento inválido (use dd/mm/aaaa).", "Parcelas", JOptionPane.WARNING_MESSAGE);
            return;
        }
        DadosNotaFat tmp = new DadosNotaFat();
        tmp.gerarParcelas(totalNota, (Integer) spParcelas.getValue(), venc, (Integer) spIntervalo.getValue());
        mParcelas.setRowCount(0);
        int i = 1;
        for (DadosNotaFat.Parcela p : tmp.parcelas) {
            mParcelas.addRow(new Object[]{String.format("%03d", i++), p.vencimento.format(DATA), UiFat.moeda(p.valor)});
        }
        atualizarSoma();
    }

    private void atualizarSoma() {
        if (!"1".equals(condicao()[2])) {
            lblSomaParcelas.setText("Pagamento à vista: sem parcelas na nota.");
            lblSomaParcelas.setForeground(UiFat.CINZA);
            return;
        }
        BigDecimal s = BigDecimal.ZERO;
        for (int r = 0; r < mParcelas.getRowCount(); r++) {
            try { s = s.add(dec(String.valueOf(mParcelas.getValueAt(r, 2)))); } catch (Exception ignored) { }
        }
        boolean ok = s.subtract(totalNota).abs().compareTo(new BigDecimal("0.01")) <= 0;
        lblSomaParcelas.setText("Soma das parcelas: R$ " + UiFat.moeda(s) + "   |   Total da nota: R$ " + UiFat.moeda(totalNota)
                + (ok ? "" : "   ← diferente"));
        lblSomaParcelas.setForeground(ok ? UiFat.VERDE : UiFat.VERMELHO);
    }

    private void carregarUltimaTransportadora() {
        cbFrete.setSelectedIndex(Math.max(0, Math.min(FRETES.length - 1, PREF.getInt("t_frete", 0))));
        tNome.setText(PREF.get("t_nome", ""));
        tDoc.setText(PREF.get("t_doc", ""));
        tIe.setText(PREF.get("t_ie", ""));
        tEnd.setText(PREF.get("t_end", ""));
        tMun.setText(PREF.get("t_mun", ""));
        tUf.setText(PREF.get("t_uf", ""));
        tPlaca.setText(PREF.get("t_placa", ""));
        tPlacaUf.setText(PREF.get("t_placa_uf", ""));
        tVolEsp.setText(PREF.get("t_esp", ""));
        tVolMarca.setText(PREF.get("t_marca", ""));
    }

    private void guardarTransportadora() {
        if (tNome.getText().trim().isEmpty()) return;
        PREF.putInt("t_frete", cbFrete.getSelectedIndex());
        PREF.put("t_nome", tNome.getText().trim());
        PREF.put("t_doc", tDoc.getText().trim());
        PREF.put("t_ie", tIe.getText().trim());
        PREF.put("t_end", tEnd.getText().trim());
        PREF.put("t_mun", tMun.getText().trim());
        PREF.put("t_uf", tUf.getText().trim());
        PREF.put("t_placa", tPlaca.getText().trim());
        PREF.put("t_placa_uf", tPlacaUf.getText().trim());
        PREF.put("t_esp", tVolEsp.getText().trim());
        PREF.put("t_marca", tVolMarca.getText().trim());
    }

    /** Le a tela. null = algum campo invalido (a mensagem ja foi mostrada). */
    DadosNotaFat coletar() {
        if (tbParcelas.isEditing()) tbParcelas.getCellEditor().stopCellEditing();
        DadosNotaFat d = new DadosNotaFat();
        d.cfop = cfopSelecionado();
        d.naturezaOperacao = txtNatureza.getText().trim();
        d.consumidorFinal = chkConsumidorFinal.isSelected();
        d.indicadorPresenca = Integer.parseInt(String.valueOf(cbPresenca.getSelectedItem()).substring(0, 1));
        d.agruparItensIguais = chkAgrupar.isSelected();
        String[] c = condicao();
        d.descricaoCondicao = c[0].replace(" (a prazo)", "");
        d.formaPagamento = c[1];
        d.indicadorPagamento = Integer.parseInt(c[2]);
        if (d.indicadorPagamento == 1) {
            for (int r = 0; r < mParcelas.getRowCount(); r++) {
                try {
                    LocalDate v = LocalDate.parse(String.valueOf(mParcelas.getValueAt(r, 1)).trim(), DATA);
                    BigDecimal val = dec(String.valueOf(mParcelas.getValueAt(r, 2)));
                    d.parcelas.add(new DadosNotaFat.Parcela(v, val));
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this, "Parcela " + (r + 1) + " com vencimento ou valor inválido.", "Parcelas",
                            JOptionPane.WARNING_MESSAGE);
                    return null;
                }
            }
        }
        d.modalidadeFrete = Integer.parseInt(String.valueOf(cbFrete.getSelectedItem()).substring(0, 1));
        d.transpNome = tNome.getText().trim();
        d.transpCnpjCpf = tDoc.getText().trim();
        d.transpIe = tIe.getText().trim();
        d.transpEndereco = tEnd.getText().trim();
        d.transpMunicipio = tMun.getText().trim();
        d.transpUf = tUf.getText().trim();
        d.veiculoPlaca = tPlaca.getText().trim();
        d.veiculoUf = tPlacaUf.getText().trim();
        d.volumesEspecie = tVolEsp.getText().trim();
        d.volumesMarca = tVolMarca.getText().trim();
        try {
            d.volumesQuantidade = tVolQtd.getText().trim().isEmpty() ? 0 : Integer.parseInt(tVolQtd.getText().trim());
            d.pesoBruto = tPesoB.getText().trim().isEmpty() ? BigDecimal.ZERO : dec(tPesoB.getText());
            d.pesoLiquido = tPesoL.getText().trim().isEmpty() ? BigDecimal.ZERO : dec(tPesoL.getText());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Quantidade de volumes ou peso inválido.", "Transportadora", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        d.observacao = txtObs.getText().trim();
        d.observacaoFisco = txtObsFisco.getText().trim();
        return d;
    }

    private void emitirAgora() {
        DadosNotaFat d = coletar();
        if (d == null) return;
        int op = JOptionPane.showConfirmDialog(this,
                "Emitir a NF-e DEFINITIVA agora?\n\nCliente: " + dest.nome + "\nCFOP: " + d.cfop + " - " + d.naturezaOperacao
                        + "\nCondição: " + d.descricaoCondicao + (d.parcelas.isEmpty() ? "" : " (" + d.parcelas.size() + " parcela(s))")
                        + "\nTotal: R$ " + UiFat.moeda(totalNota)
                        + ("1".equals(ConfigFiscal.AMBIENTE.trim()) ? "\n\nAMBIENTE DE PRODUÇÃO — a nota terá valor fiscal." : "\n\nAmbiente de HOMOLOGAÇÃO (teste)."),
                "Emitir NF-e", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return;
        guardarTransportadora();
        if (emitir.test(d)) dispose();
    }

    // =====================================================================
    private static GridBagConstraints base() {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.anchor = GridBagConstraints.WEST;
        return g;
    }

    private static void linha(JPanel p, GridBagConstraints g, int y, String rotulo, JComponent campo) {
        g.gridy = y; g.gridwidth = 1; g.weighty = 0;
        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(UiFat.rotulo(rotulo), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(campo, g);
    }

    private static JPanel pares(JComponent a, String rotuloB, JComponent b) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.add(a);
        p.add(UiFat.rotulo(rotuloB));
        p.add(b);
        return p;
    }

    static BigDecimal dec(String s) {
        String t = s == null ? "" : s.trim().replace("R$", "").trim();
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        return new BigDecimal(t.isEmpty() ? "0" : t).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
