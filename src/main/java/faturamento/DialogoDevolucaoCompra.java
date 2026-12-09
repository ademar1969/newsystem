package faturamento;

import faturamento.DevolucaoCompraRepository.ItemCompra;
import faturamento.DevolucaoCompraRepository.ItemDevolvido;
import faturamento.DevolucaoCompraRepository.NotaCompra;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Faturamento > Devolução de compra: NF-e de devolução de mercadoria ao fornecedor.
 *  1) escolhe a nota de compra (Entrada de NF-e);  2) marca os itens e as quantidades;
 *  3) motivo / frete e emite. Autorizada: DANFE, e-mail ao fornecedor e baixa do estoque.
 */
public class DialogoDevolucaoCompra extends JDialog {

    private final String usuario;
    private final DevolucaoCompraRepository repo = new DevolucaoCompraRepository();
    private final DevolucaoCompraService service = new DevolucaoCompraService();

    private final JTextField txtFiltro = new JTextField(24);
    private final NotasModel notasModel = new NotasModel();
    private final JTable tabNotas = new JTable(notasModel);
    private final ItensModel itensModel = new ItensModel();
    private final JTable tabItens = new JTable(itensModel);
    private final JLabel lblNota = new JLabel(" ");
    private final JLabel lblXml = new JLabel(" ");
    private final JButton bXml = UiFat.botaoLeve("Localizar XML da compra...");
    private final JTextField txtNatureza = new JTextField(DevolucaoCompraService.NATUREZA_PADRAO, 32);
    private final JTextField txtMotivo = new JTextField(40);
    private final JComboBox<String> cbFrete = new JComboBox<>(new String[]{
            "9 - Sem frete", "0 - Por conta da loja (remetente)", "1 - Por conta do fornecedor (destinatário)"});
    private final JLabel lblTotal = new JLabel(" ");
    private final JTextArea txtLog = new JTextArea(4, 60);
    private final JButton bEmitir = UiFat.botao("Emitir NF-e de devolução", UiFat.VERDE);

    private NotaCompra nota;
    private entrada.ImpostosNFe impostos;
    private java.util.Map<Integer, String> cest = new java.util.HashMap<>();
    private fiscal.DestinatarioNfe fornecedor;
    /** 1.35.0: emitindo a NF-e de um pedido de devolução (o estoque já saiu; as quantidades ficam travadas). */
    private int idPedido = 0;

    public static void abrir(Component pai, String usuario) {
        Window w = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        new DialogoDevolucaoCompra(w, usuario).setVisible(true);
    }

    public DialogoDevolucaoCompra(Window dono, String usuario) {
        super(dono, "Devolução de compra - NF-e ao fornecedor", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario == null ? "" : usuario;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { fechar(); }
        });

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 12, 10, 12));
        raiz.setBackground(UiFat.FUNDO);

        // ---- topo: ambiente
        JLabel amb = new JLabel();
        try {
            fiscal.ConfigFiscal.carregar();
            boolean homolog = "2".equals(fiscal.ConfigFiscal.AMBIENTE.trim());
            amb.setText(homolog ? "AMBIENTE: HOMOLOGAÇÃO (teste, sem valor fiscal)" : "AMBIENTE: PRODUÇÃO (nota com valor fiscal)");
            amb.setForeground(homolog ? UiFat.LARANJA : UiFat.VERMELHO);
        } catch (Throwable t) {
            amb.setText("Configuração fiscal não carregada: " + t.getMessage());
            amb.setForeground(UiFat.VERMELHO);
        }
        amb.setFont(amb.getFont().deriveFont(Font.BOLD, 12f));

        // ---- 1) notas de compra
        JPanel p1 = new JPanel(new BorderLayout(4, 4));
        p1.setOpaque(false);
        p1.setBorder(UiFat.titulo("1 - Nota de compra (Entrada de NF-e)"));
        JPanel busca = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        busca.setOpaque(false);
        busca.add(new JLabel("Chave de origem (44 números), fornecedor, CNPJ ou número:"));
        busca.add(txtFiltro);
        JButton bPesq = UiFat.botao("Pesquisar", UiFat.AZUL);
        busca.add(bPesq);
        busca.add(Box.createHorizontalStrut(20));
        busca.add(amb);
        p1.add(busca, BorderLayout.NORTH);
        UiFat.estilizar(tabNotas);
        tabNotas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        UiFat.larguras(tabNotas, 70, 45, 300, 130, 85, 85, 95, 85);
        UiFat.direita(tabNotas, 0, 6);
        JScrollPane spNotas = new JScrollPane(tabNotas);
        spNotas.setPreferredSize(new Dimension(900, 150));
        p1.add(spNotas, BorderLayout.CENTER);

        // ---- 2) itens
        JPanel p2 = new JPanel(new BorderLayout(4, 4));
        p2.setOpaque(false);
        p2.setBorder(UiFat.titulo("2 - Itens a devolver (marque e informe a quantidade na unidade da nota de compra)"));
        JPanel info = new JPanel(new BorderLayout(8, 0));
        info.setOpaque(false);
        JPanel infoEsq = new JPanel(new GridLayout(2, 1));
        infoEsq.setOpaque(false);
        lblNota.setFont(lblNota.getFont().deriveFont(Font.BOLD));
        infoEsq.add(lblNota);
        infoEsq.add(lblXml);
        info.add(infoEsq, BorderLayout.CENTER);
        JPanel infoDir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        infoDir.setOpaque(false);
        JButton bTudo = UiFat.botaoLeve("Devolver tudo");
        JButton bNada = UiFat.botaoLeve("Desmarcar");
        infoDir.add(bXml);
        infoDir.add(bTudo);
        infoDir.add(bNada);
        info.add(infoDir, BorderLayout.EAST);
        p2.add(info, BorderLayout.NORTH);
        UiFat.estilizar(tabItens);
        tabItens.setSurrendersFocusOnKeystroke(true);
        tabItens.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        UiFat.larguras(tabItens, 30, 40, 80, 260, 40, 70, 70, 80, 75, 80, 55, 65, 65, 65);
        UiFat.direita(tabItens, 1, 5, 6, 7, 8, 9, 11, 12, 13);
        p2.add(new JScrollPane(tabItens), BorderLayout.CENTER);

        // ---- 3) dados e emissão
        JPanel p3 = new JPanel(new BorderLayout(6, 6));
        p3.setOpaque(false);
        p3.setBorder(UiFat.titulo("3 - Dados da nota"));
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; form.add(new JLabel("Natureza da operação:"), g);
        g.gridx = 1; g.weightx = 1; form.add(txtNatureza, g);
        g.gridx = 2; g.weightx = 0; form.add(new JLabel("Frete:"), g);
        g.gridx = 3; form.add(cbFrete, g);
        g.gridx = 0; g.gridy = 1; form.add(new JLabel("Motivo da devolução *:"), g);
        g.gridx = 1; g.gridwidth = 3; g.weightx = 1; form.add(txtMotivo, g);
        txtMotivo.setToolTipText("Ex.: MERCADORIA COM DEFEITO, ENVIADA EM DESACORDO COM O PEDIDO... (sai nas informações da nota)");
        p3.add(form, BorderLayout.NORTH);
        txtLog.setEditable(false);
        txtLog.setLineWrap(true);
        txtLog.setWrapStyleWord(true);
        txtLog.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        p3.add(new JScrollPane(txtLog), BorderLayout.CENTER);
        JPanel bots = new JPanel(new BorderLayout());
        bots.setOpaque(false);
        lblTotal.setFont(lblTotal.getFont().deriveFont(Font.BOLD, 14f));
        lblTotal.setForeground(UiFat.AZUL_ESCURO);
        bots.add(lblTotal, BorderLayout.WEST);
        JPanel bd = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bd.setOpaque(false);
        JButton bLista = UiFat.botaoLeve("Devoluções emitidas");
        JButton bPedidos = UiFat.botaoLeve("Pedidos de devolução");
        JButton bPedido = UiFat.botao("Lançar pedido (tira do estoque)", UiFat.LARANJA);
        bPedido.setToolTipText("Grava o pedido de devolução e TIRA DO ESTOQUE agora; a NF-e sai depois, em \"Pedidos de devolução\".");
        JButton bPrev = UiFat.botao("Pré-visualizar DANFE", UiFat.AZUL);
        JButton bFechar = UiFat.botaoLeve("Fechar (Esc)");
        bd.add(bLista);
        bd.add(bPedidos);
        bd.add(bPedido);
        bd.add(bPrev);
        bd.add(bEmitir);
        bd.add(bFechar);
        bots.add(bd, BorderLayout.EAST);
        p3.add(bots, BorderLayout.SOUTH);

        JSplitPane meio = new JSplitPane(JSplitPane.VERTICAL_SPLIT, p1, p2);
        meio.setResizeWeight(0.3);
        meio.setBorder(null);
        raiz.add(meio, BorderLayout.CENTER);
        raiz.add(p3, BorderLayout.SOUTH);
        setContentPane(raiz);

        // ---- ações
        bPesq.addActionListener(e -> pesquisar());
        txtFiltro.addActionListener(e -> pesquisar());
        tabNotas.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) selecionarNota(); });
        bXml.addActionListener(e -> escolherXml());
        bTudo.addActionListener(e -> itensModel.marcarTudo(true));
        bNada.addActionListener(e -> itensModel.marcarTudo(false));
        bPrev.addActionListener(e -> previa());
        bEmitir.addActionListener(e -> emitir());
        bLista.addActionListener(e -> listaDevolucoes());
        bPedido.addActionListener(e -> lancarPedido());
        bPedidos.addActionListener(e -> pedidos());
        bFechar.addActionListener(e -> fechar());
        getRootPane().registerKeyboardAction(e -> fechar(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setSize(1180, 760);
        setLocationRelativeTo(dono);
        limparNota();
        pesquisar();
    }

    // =====================================================================
    private void pesquisar() {
        try {
            notasModel.dados = repo.listarNotasCompra(txtFiltro.getText());
            notasModel.fireTableDataChanged();
            String chave = txtFiltro.getText().replaceAll("\\D", "");
            if (notasModel.dados.isEmpty() && chave.length() == 44) {
                log("A NF-e de compra com a chave " + chave + " não está na Entrada de NF-e.\n"
                        + "Dê entrada nela primeiro (Entrada de NF-e, F4: pela chave ou pelo XML) e volte aqui para devolver.", true);
            } else if (notasModel.dados.isEmpty()) {
                log("Nenhuma nota de compra encontrada. As notas vêm da Entrada de NF-e (F4).", false);
            } else if (notasModel.dados.size() == 1 && chave.length() == 44) {
                tabNotas.setRowSelectionInterval(0, 0);   // chave de origem digitada: já abre a nota
            }
        } catch (Exception e) {
            log("Erro ao pesquisar as notas de compra: " + e.getMessage(), true);
        }
    }

    private void limparNota() {
        idPedido = 0;
        nota = null;
        impostos = null;
        fornecedor = null;
        cest = new java.util.HashMap<>();
        itensModel.linhas.clear();
        itensModel.fireTableDataChanged();
        lblNota.setText("Escolha uma nota de compra acima.");
        lblXml.setText(" ");
        bXml.setVisible(false);
        atualizarTotal();
    }

    private void selecionarNota() {
        int r = tabNotas.getSelectedRow();
        if (r < 0) return;
        if (service.temNumeroPendente()) {
            log("Atenção: a NF-e de devolução " + service.getNumeroPendente() + " ainda não foi autorizada (mesmo número na "
                    + "próxima tentativa desta nota).", true);
        }
        limparNota();
        nota = notasModel.dados.get(tabNotas.convertRowIndexToModel(r));
        try {
            for (ItemCompra it : repo.itensDaNota(nota.id)) itensModel.linhas.add(new Linha(it));
        } catch (Exception e) {
            log("Erro ao carregar os itens: " + e.getMessage(), true);
        }
        itensModel.fireTableDataChanged();
        lblNota.setText("NF-e " + nota.numero + " série " + nota.serie + "  •  " + nota.nomeFornecedor
                + "  •  CNPJ " + nota.cnpjFornecedor + (nota.devolucoes > 0 ? "  •  já tem " + nota.devolucoes + " devolução(ões)" : ""));
        carregarXml(DevolucaoCompraService.localizarXml(nota.chave));
    }

    /** Lê o XML da compra (impostos, CEST e dados do fornecedor). */
    private void carregarXml(File xml) {
        impostos = null;
        cest = new java.util.HashMap<>();
        if (xml == null) {
            lblXml.setText("<html><font color='#B02020'><b>XML da nota de compra não encontrado</b> neste computador: "
                    + "clique em \"Localizar XML da compra...\" (ele traz os impostos de cada item).</font></html>");
            bXml.setVisible(true);
        } else {
            try {
                impostos = entrada.ImpostosNFe.ler(xml);
                cest = DevolucaoCompraService.lerCest(xml);
                lblXml.setText("<html><font color='#1C7A58'>XML da compra: " + xml.getName() + " (impostos carregados)</font></html>");
                bXml.setVisible(false);
            } catch (Exception e) {
                lblXml.setText("<html><font color='#B02020'>Não foi possível ler o XML: " + e.getMessage() + "</font></html>");
                bXml.setVisible(true);
            }
        }
        // fornecedor: dados do próprio XML (emitente da compra); se faltar, o cadastro de fornecedores
        fornecedor = null;
        try {
            fornecedor = repo.fornecedor(nota.cnpjFornecedor);
        } catch (Exception e) {
            log("Erro ao ler o cadastro do fornecedor: " + e.getMessage(), true);
        }
        if (impostos != null && impostos.emitente != null && !impostos.emitente.cnpj.isEmpty()) {
            fiscal.DestinatarioNfe x = doXml(impostos.emitente);
            if (x.pendencias().isEmpty() || fornecedor == null) fornecedor = x;
        }
        for (Linha l : itensModel.linhas) {
            entrada.ImpostosNFe.Item imp = impostos == null ? null : impostos.itens.get(l.it.nItem);
            l.cfop = DevolucaoCompraService.cfopPadrao(l.it, imp, fornecedor == null ? "" : fornecedor.uf);
        }
        itensModel.fireTableDataChanged();
        if (fornecedor == null) log("Fornecedor " + nota.cnpjFornecedor + " não encontrado no cadastro nem no XML.", true);
        else if (!fornecedor.pendencias().isEmpty()) log("Cadastro do fornecedor incompleto: " + fornecedor.pendencias(), true);
        atualizarTotal();
    }

    private static fiscal.DestinatarioNfe doXml(entrada.DadosFornecedor e) {
        fiscal.DestinatarioNfe d = new fiscal.DestinatarioNfe();
        d.cpfCnpj = e.cnpj.replaceAll("\\D", "");
        d.nome = e.razaoSocial;
        d.ie = e.ie;
        d.logradouro = e.endereco;
        d.numero = e.numero;
        d.complemento = e.complemento;
        d.bairro = e.bairro;
        d.codigoMunicipio = e.codMunicipio.replaceAll("\\D", "");
        d.municipio = e.cidade;
        d.uf = e.uf.toUpperCase();
        d.cep = e.cep.replaceAll("\\D", "");
        d.telefone = e.telefone;
        d.email = e.email;
        return d;
    }

    private void escolherXml() {
        if (nota == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("XML da NF-e de compra " + nota.numero);
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("XML da NF-e", "xml"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            String conteudo = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (!conteudo.contains(nota.chave)) {
                JOptionPane.showMessageDialog(this, "Este XML não é da NF-e " + nota.numero + " (a chave não confere).",
                        "XML da compra", JOptionPane.WARNING_MESSAGE);
                return;
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível ler o arquivo: " + e.getMessage(), "XML da compra",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        DevolucaoCompraService.guardarXml(nota.chave, f);
        File guardado = DevolucaoCompraService.localizarXml(nota.chave);
        carregarXml(guardado != null ? guardado : f);
    }

    // =====================================================================
    /** Dados da tela para o serviço. */
    private DevolucaoCompraService.Pedido pedido() {
        DevolucaoCompraService.Pedido p = new DevolucaoCompraService.Pedido();
        p.nota = nota;
        p.impostos = impostos;
        p.cest = cest;
        p.fornecedor = fornecedor;
        p.natureza = txtNatureza.getText();
        p.motivo = txtMotivo.getText().trim().toUpperCase();
        p.modalidadeFrete = Integer.parseInt(String.valueOf(cbFrete.getSelectedItem()).substring(0, 1));
        p.usuario = usuario;
        p.idPedido = idPedido;
        for (Linha l : itensModel.linhas) {
            if (!l.marcado || l.qtd.signum() <= 0) continue;
            ItemDevolvido d = new ItemDevolvido();
            d.origem = l.it;
            d.quantidade = l.qtd;
            d.cfop = l.cfop;
            p.itens.add(d);
        }
        return p;
    }

    private boolean pronto() {
        if (tabItens.isEditing()) tabItens.getCellEditor().stopCellEditing();
        if (nota == null) { log("Escolha a nota de compra.", true); return false; }
        if (impostos == null) {
            log("Sem o XML da nota de compra não dá para destacar os impostos (ICMS, ST, IPI). Clique em \"Localizar XML da compra...\".", true);
            return false;
        }
        return true;
    }

    private void previa() {
        if (!pronto()) return;
        DevolucaoCompraService.Pedido p = pedido();
        List<String> e = service.conferir(p);
        if (!e.isEmpty()) { log("Corrija antes:\n- " + String.join("\n- ", e), true); return; }
        try {
            File pdf = service.previa(p);
            Desktop.getDesktop().open(pdf);
            log("Pré-visualização gerada (SEM VALOR FISCAL, não usa número).", false);
        } catch (Exception ex) {
            log("Não foi possível gerar a pré-visualização: " + ex.getMessage(), true);
        }
    }

    private void emitir() {
        if (!pronto()) return;
        DevolucaoCompraService.Pedido p = pedido();
        List<String> e = service.conferir(p);
        if (!e.isEmpty()) { log("Corrija antes (nada foi enviado à SEFAZ):\n- " + String.join("\n- ", e), true); return; }
        int r = JOptionPane.showConfirmDialog(this,
                "Emitir a NF-e de DEVOLUÇÃO nº " + service.numeroPrevisto() + "?\n\n"
                        + "Fornecedor: " + p.fornecedor.nome + "\n"
                        + "Referente à NF-e de compra " + nota.numero + "\n"
                        + p.itens.size() + " item(ns)  •  Total da nota: R$ " + UiFat.moeda(DevolucaoCompraService.total(p)) + "\n\n"
                        + (idPedido > 0 ? "Nota do PEDIDO DE DEVOLUÇÃO " + idPedido + ": o estoque já saiu no pedido e NÃO baixa de novo."
                        : "Depois de autorizada, o estoque destes produtos é BAIXADO."),
                "Emitir devolução", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;

        bEmitir.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        log("Transmitindo a NF-e de devolução para a SEFAZ, aguarde...", false);
        new SwingWorker<DevolucaoCompraService.Resultado, Void>() {
            @Override protected DevolucaoCompraService.Resultado doInBackground() { return service.emitir(p); }

            @Override protected void done() {
                bEmitir.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                DevolucaoCompraService.Resultado res;
                try { res = get(); } catch (Exception ex) { log("Erro: " + ex.getMessage(), true); return; }
                if (!res.autorizada) { log(String.join("\n", res.erros), true); return; }
                log("NF-e de devolução " + res.numero + " AUTORIZADA.\nChave: " + res.chave + "\nProtocolo: " + res.protocolo
                        + (res.avisos.isEmpty() ? "" : "\n" + String.join("\n", res.avisos)), false);
                if (res.pdf != null) {
                    try { Desktop.getDesktop().open(res.pdf); } catch (Exception ignorado) { }
                }
                email.EnvioEmail.oferecerEnvio(DialogoDevolucaoCompra.this, "NF-e de devolução " + res.numero,
                        "NF-e de devolução " + res.numero + " autorizada. Enviar para o fornecedor?",
                        email.EnvioEmail.documento(email.ConfigEmail.Tipo.NFE, String.valueOf(res.numero))
                                .cliente(null, p.fornecedor.nome, p.fornecedor.email)
                                .anexo(res.pdf).anexo(res.xml));
                txtMotivo.setText("");
                int sel = tabNotas.getSelectedRow();
                pesquisar();
                if (sel >= 0 && sel < tabNotas.getRowCount()) tabNotas.setRowSelectionInterval(sel, sel);
            }
        }.execute();
    }

    // =====================================================================
    // 1.35.0: PEDIDO DE DEVOLUÇÃO
    // =====================================================================
    /** Grava o pedido de devolução com os itens marcados e TIRA DO ESTOQUE agora (a NF-e sai depois). */
    private void lancarPedido() {
        if (tabItens.isEditing()) tabItens.getCellEditor().stopCellEditing();
        if (nota == null) { log("Escolha a nota de compra (pesquise pela chave de origem, número ou fornecedor).", true); return; }
        if (idPedido > 0) { log("Este já é o pedido de devolução " + idPedido + ": emita a NF-e dele.", true); return; }
        DevolucaoCompraService.Pedido p = pedido();
        List<String> e = new ArrayList<>();
        if (p.itens.isEmpty()) e.add("Marque pelo menos um item com a quantidade a devolver.");
        for (ItemDevolvido d : p.itens) {
            if (d.quantidade.compareTo(d.origem.disponivel()) > 0)
                e.add("Item " + d.origem.nItem + ": só restam " + UiFat.QTD.format(d.origem.disponivel()) + " para devolver.");
        }
        if (p.motivo.length() < 5) e.add("Informe o motivo da devolução (vai para a nota depois).");
        if (!e.isEmpty()) { log("Corrija antes:\n- " + String.join("\n- ", e), true); return; }
        BigDecimal total = BigDecimal.ZERO;
        StringBuilder lista = new StringBuilder();
        for (ItemDevolvido d : p.itens) {
            total = total.add(d.valorTotal());
            lista.append("\n  • ").append(UiFat.QTD.format(d.quantidade)).append(' ').append(d.origem.unidade).append("  ")
                    .append(d.origem.descricao).append(d.origem.idProduto <= 0 ? "  (sem produto ligado: estoque não muda)" : "");
        }
        int r = JOptionPane.showConfirmDialog(this,
                "Lançar o PEDIDO DE DEVOLUÇÃO ao fornecedor " + nota.nomeFornecedor + "\n"
                        + "referente à NF-e de compra " + nota.numero + " (chave " + nota.chave + ")?\n" + lista + "\n\n"
                        + "Valor dos produtos: R$ " + UiFat.moeda(total) + "\n\n"
                        + "Estas quantidades SAEM DO ESTOQUE AGORA (ficha Kardex: devolução ao fornecedor).\n"
                        + "A NF-e de devolução é emitida depois, em \"Pedidos de devolução\" (não baixa de novo).\n"
                        + "Se desistir, cancele o pedido: a mercadoria volta para o estoque.",
                "Pedido de devolução", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        try {
            List<String> semProduto = new ArrayList<>();
            int id = repo.lancarPedido(nota, p.itens, total, p.motivo, usuario, semProduto);
            log("PEDIDO DE DEVOLUÇÃO " + id + " lançado: o estoque foi baixado.\n"
                    + "Para emitir a NF-e: \"Pedidos de devolução\" > escolha o pedido > \"Emitir NF-e deste pedido\"."
                    + (semProduto.isEmpty() ? "" : "\nEstoque NÃO baixado (item sem produto ligado na entrada): " + String.join("; ", semProduto)), false);
            reabrirNota();
            int emitir = JOptionPane.showConfirmDialog(this, "Pedido de devolução " + id + " lançado e estoque baixado.\n\n"
                    + "Emitir a NF-e de devolução deste pedido agora?", "Pedido de devolução", JOptionPane.YES_NO_OPTION);
            if (emitir == JOptionPane.YES_OPTION) {
                for (DevolucaoCompraRepository.Devolucao d : repo.listarPedidos()) {
                    if (d.id == id) { carregarPedido(d); break; }
                }
            }
        } catch (Exception ex) {
            log("Não foi possível lançar o pedido (nada foi baixado): " + ex.getMessage(), true);
        }
    }

    /** Recarrega a nota selecionada (o "já devolvido" mudou). */
    private void reabrirNota() {
        int sel = tabNotas.getSelectedRow();
        pesquisar();
        if (sel >= 0 && sel < tabNotas.getRowCount()) {
            tabNotas.clearSelection();
            tabNotas.setRowSelectionInterval(sel, sel);
        }
    }

    /** Pedidos de devolução ainda sem NF-e: emitir a nota ou cancelar (volta o estoque). */
    private void pedidos() {
        List<DevolucaoCompraRepository.Devolucao> l;
        try { l = repo.listarPedidos(); } catch (Exception e) { log("Erro: " + e.getMessage(), true); return; }
        if (l.isEmpty()) {
            log("Nenhum pedido de devolução aberto. Para lançar: escolha a nota de compra, marque os itens e clique em "
                    + "\"Lançar pedido (tira do estoque)\".", false);
            return;
        }
        String[] cols = {"Pedido", "Data", "Fornecedor", "Ref. NF-e compra", "Valor R$", "Motivo"};
        Object[][] dados = new Object[l.size()][];
        for (int i = 0; i < l.size(); i++) {
            DevolucaoCompraRepository.Devolucao d = l.get(i);
            dados[i] = new Object[]{d.id, UiFat.data(d.data), d.fornecedor, d.numeroOrigem, UiFat.moeda(d.valor), d.motivoDevolucao};
        }
        JTable t = new JTable(dados, cols) { @Override public boolean isCellEditable(int r, int c) { return false; } };
        UiFat.estilizar(t);
        UiFat.larguras(t, 60, 110, 260, 110, 90, 260);
        t.setRowSelectionInterval(0, 0);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(900, 300));
        Object[] op = {"Emitir NF-e deste pedido", "Cancelar pedido (volta o estoque)", "Fechar"};
        int r = JOptionPane.showOptionDialog(this, sp, "Pedidos de devolução (estoque já baixado, sem NF-e)", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
        if ((r != 0 && r != 1) || t.getSelectedRow() < 0) return;
        DevolucaoCompraRepository.Devolucao d = l.get(t.getSelectedRow());
        if (r == 0) { carregarPedido(d); return; }
        String motivo = JOptionPane.showInputDialog(this, "Cancelar o pedido de devolução " + d.id + " (" + d.fornecedor + ")?\n"
                + "As quantidades VOLTAM para o estoque (ficha Kardex).\n\nMotivo do cancelamento:", "Cancelar pedido", JOptionPane.WARNING_MESSAGE);
        if (motivo == null) return;
        try {
            repo.cancelarPedido(d.id, motivo.trim(), usuario);
            log("Pedido de devolução " + d.id + " cancelado: a mercadoria voltou para o estoque.", false);
            if (nota != null) reabrirNota();
        } catch (Exception e) {
            log("Não foi possível cancelar o pedido: " + e.getMessage(), true);
        }
    }

    /** Abre a nota de compra do pedido com os itens e as quantidades dele, pronta para emitir a NF-e. */
    private void carregarPedido(DevolucaoCompraRepository.Devolucao d) {
        txtFiltro.setText(d.chaveOrigem.isEmpty() ? String.valueOf(d.numeroOrigem) : d.chaveOrigem);
        try {
            notasModel.dados = repo.listarNotasCompra(txtFiltro.getText());
            notasModel.fireTableDataChanged();
        } catch (Exception e) {
            log("Erro ao pesquisar a nota de compra: " + e.getMessage(), true);
            return;
        }
        int linha = -1;
        for (int i = 0; i < notasModel.dados.size(); i++) if (notasModel.dados.get(i).id == d.idNotaEntrada) linha = i;
        if (linha < 0) { log("A nota de compra do pedido " + d.id + " não está mais na Entrada de NF-e.", true); return; }
        int v = tabNotas.convertRowIndexToView(linha);
        tabNotas.clearSelection();
        tabNotas.setRowSelectionInterval(v, v);   // carrega a nota, os itens e o XML
        java.util.Map<Integer, BigDecimal> q;
        try { q = repo.itensDoPedido(d.id); } catch (Exception e) { log("Erro ao ler os itens do pedido: " + e.getMessage(), true); return; }
        for (Linha l : itensModel.linhas) {
            BigDecimal qp = q.get(l.it.nItem);
            if (qp == null) { l.marcado = false; l.qtd = BigDecimal.ZERO; continue; }
            BigDecimal ja = l.it.jaDevolvido.subtract(qp);   // o próprio pedido não conta como "já devolvido"
            l.it.jaDevolvido = ja.signum() < 0 ? BigDecimal.ZERO : ja;
            l.marcado = true;
            l.qtd = qp;
        }
        idPedido = d.id;
        if (!d.motivoDevolucao.isEmpty()) txtMotivo.setText(d.motivoDevolucao);
        itensModel.fireTableDataChanged();
        lblNota.setText("<html>" + lblNota.getText() + "  •  <font color='#C05A00'>PEDIDO DE DEVOLUÇÃO " + d.id
                + " (estoque já baixado: itens e quantidades do pedido)</font></html>");
        atualizarTotal();
        log("Pedido de devolução " + d.id + " carregado. Confira e clique em \"Emitir NF-e de devolução\" (o estoque NÃO baixa de novo).", false);
    }

    private void listaDevolucoes() {
        List<DevolucaoCompraRepository.Devolucao> l;
        try { l = repo.listarDevolucoes(); } catch (Exception e) { log("Erro: " + e.getMessage(), true); return; }
        String[] cols = {"NF-e", "Situação", "Data", "Fornecedor", "Ref. compra", "Valor"};
        Object[][] dados = new Object[l.size()][];
        for (int i = 0; i < l.size(); i++) {
            DevolucaoCompraRepository.Devolucao d = l.get(i);
            dados[i] = new Object[]{d.numero, d.status, UiFat.data(d.data), d.fornecedor, d.numeroOrigem, UiFat.moeda(d.valor)};
        }
        JTable t = new JTable(dados, cols) { @Override public boolean isCellEditable(int r, int c) { return false; } };
        UiFat.estilizar(t);
        UiFat.larguras(t, 70, 100, 120, 300, 90, 90);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(820, 360));
        Object[] op = {"Abrir DANFE", "Fechar"};
        int r = JOptionPane.showOptionDialog(this, sp, "Devoluções de compra emitidas", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, op, op[1]);
        if (r != 0 || t.getSelectedRow() < 0) return;
        DevolucaoCompraRepository.Devolucao d = l.get(t.getSelectedRow());
        if (!"AUTORIZADA".equals(d.status)) { log("Só nota autorizada tem DANFE.", true); return; }
        try {
            File pdf = d.pdf.isEmpty() || !new File(d.pdf).isFile() ? new EmissorFaturamentoService().baixarDanfe(d.chave) : new File(d.pdf);
            Desktop.getDesktop().open(pdf);
        } catch (Exception e) {
            log("Não foi possível abrir o DANFE: " + e.getMessage(), true);
        }
    }

    private void fechar() {
        if (service.temNumeroPendente()) {
            int r = JOptionPane.showConfirmDialog(this, "A NF-e de devolução " + service.getNumeroPendente()
                            + " não foi autorizada.\nSe fechar, o número é reaproveitado na próxima nota.\n\nFechar mesmo assim?",
                    "Fechar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }
        dispose();
    }

    private void atualizarTotal() {
        DevolucaoCompraService.Pedido p = nota == null ? null : pedido();
        if (p == null || p.itens.isEmpty()) { lblTotal.setText("Nenhum item marcado"); return; }
        BigDecimal prod = BigDecimal.ZERO, icms = BigDecimal.ZERO, st = BigDecimal.ZERO, ipi = BigDecimal.ZERO;
        for (ItemDevolvido d : p.itens) {
            BigDecimal[] imp = DevolucaoCompraService.impostosDevolvidos(d, impostos);
            prod = prod.add(d.valorTotal());
            icms = icms.add(imp[0]);
            st = st.add(imp[1]);
            ipi = ipi.add(imp[2]);
        }
        lblTotal.setText(p.itens.size() + " item(ns)   Produtos R$ " + UiFat.moeda(prod) + "   ICMS R$ " + UiFat.moeda(icms)
                + "   ST R$ " + UiFat.moeda(st) + "   IPI R$ " + UiFat.moeda(ipi)
                + "   TOTAL DA NOTA R$ " + UiFat.moeda(prod.add(st).add(ipi)));
    }

    private void log(String s, boolean erro) {
        txtLog.setForeground(erro ? UiFat.VERMELHO : UiFat.AZUL_ESCURO);
        txtLog.setText(s);
        txtLog.setCaretPosition(0);
    }

    // =====================================================================
    // TABELAS
    // =====================================================================
    private static class NotasModel extends AbstractTableModel {
        List<NotaCompra> dados = new ArrayList<>();
        final String[] cols = {"Número", "Série", "Fornecedor", "CNPJ", "Emissão", "Entrada", "Valor R$", "Devoluções"};

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }

        @Override public Object getValueAt(int r, int c) {
            NotaCompra n = dados.get(r);
            switch (c) {
                case 0: return n.numero;
                case 1: return n.serie;
                case 2: return n.nomeFornecedor;
                case 3: return n.cnpjFornecedor;
                case 4: return UiFat.data(n.emissao);
                case 5: return UiFat.data(n.entrada);
                case 6: return UiFat.moeda(n.valorTotal);
                default: return n.devolucoes == 0 ? "" : n.devolucoes;
            }
        }
    }

    private static class Linha {
        final ItemCompra it;
        boolean marcado;
        BigDecimal qtd = BigDecimal.ZERO;
        String cfop = "";

        Linha(ItemCompra it) { this.it = it; }
    }

    private class ItensModel extends AbstractTableModel {
        final List<Linha> linhas = new ArrayList<>();
        final String[] cols = {"✔", "Item", "Código", "Descrição", "Un", "Comprado", "Já devolv.", "A devolver",
                "Vl. unit.", "Total R$", "CFOP", "ICMS", "ICMS-ST", "IPI"};

        @Override public int getRowCount() { return linhas.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }

        @Override public boolean isCellEditable(int r, int c) {
            if (idPedido > 0) return c == 10 && linhas.get(r).marcado;   // pedido: só o CFOP muda
            return (c == 0 || c == 7 || c == 10) && linhas.get(r).it.disponivel().signum() > 0;
        }

        @Override public Object getValueAt(int r, int c) {
            Linha l = linhas.get(r);
            ItemCompra it = l.it;
            ItemDevolvido d = null;
            if (c >= 9) {
                d = new ItemDevolvido();
                d.origem = it;
                d.quantidade = l.marcado ? l.qtd : BigDecimal.ZERO;
            }
            switch (c) {
                case 0: return l.marcado;
                case 1: return String.valueOf(it.nItem);
                case 2: return it.codigoFornecedor;
                case 3: return it.descricao + (it.idProduto <= 0 ? "  (sem produto ligado: estoque não baixa)" : "");
                case 4: return it.unidade;
                case 5: return UiFat.QTD.format(it.quantidade);
                case 6: return it.jaDevolvido.signum() == 0 ? "" : UiFat.QTD.format(it.jaDevolvido);
                case 7: return l.marcado ? UiFat.QTD.format(l.qtd) : "";
                case 8: return UiFat.moeda(it.valorUnitario);
                case 9: return l.marcado ? UiFat.moeda(d.valorTotal()) : "";
                case 10: return l.cfop;
                default: {
                    if (!l.marcado) return "";
                    BigDecimal[] imp = DevolucaoCompraService.impostosDevolvidos(d, impostos);
                    BigDecimal v = imp[c - 11];
                    return v.signum() == 0 ? "" : UiFat.moeda(v);
                }
            }
        }

        @Override public void setValueAt(Object v, int r, int c) {
            Linha l = linhas.get(r);
            if (c == 0) {
                l.marcado = Boolean.TRUE.equals(v);
                if (l.marcado && l.qtd.signum() <= 0) l.qtd = l.it.disponivel();
            } else if (c == 7) {
                try {
                    String s = String.valueOf(v).trim();
                    // "1.000,5" (com vírgula: ponto é milhar) ou "1.5" / "1,5"
                    s = s.contains(",") ? s.replace(".", "").replace(",", ".") : s;
                    BigDecimal q = new BigDecimal(s);
                    if (q.compareTo(l.it.disponivel()) > 0) {
                        Toolkit.getDefaultToolkit().beep();
                        log("Item " + l.it.nItem + ": só restam " + UiFat.QTD.format(l.it.disponivel()) + " para devolver.", true);
                        q = l.it.disponivel();
                    }
                    l.qtd = q.signum() < 0 ? BigDecimal.ZERO : q;
                    l.marcado = l.qtd.signum() > 0;
                } catch (Exception e) {
                    Toolkit.getDefaultToolkit().beep();
                }
            } else if (c == 10) {
                String cf = String.valueOf(v).replaceAll("\\D", "");
                if (cf.length() == 4) l.cfop = cf;
            }
            fireTableRowsUpdated(r, r);
            atualizarTotal();
        }

        void marcarTudo(boolean marcar) {
            if (idPedido > 0) { log("Pedido de devolução " + idPedido + ": os itens e as quantidades são os do pedido.", true); return; }
            for (Linha l : linhas) {
                if (l.it.disponivel().signum() <= 0) continue;
                l.marcado = marcar;
                l.qtd = marcar ? l.it.disponivel() : BigDecimal.ZERO;
            }
            fireTableDataChanged();
            atualizarTotal();
        }
    }
}
