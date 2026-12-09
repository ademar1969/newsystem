package visao;

import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;

/**
 * ============================================================================
 *  EMISSAO DE NFC-e / NF-e DE UM PEDIDO JA FINALIZADO
 * ============================================================================
 *  Usada pelos botoes "NFC-e" e "NF-e" do painel Pedidos Finalizados (PDV).
 *  Emite com o MESMO emissor da tela de Recebimento (F9 / F10): mesma numeracao,
 *  mesma emissao direta na SEFAZ, mesmo PDF / cupom na termica. So os itens vem do pedido
 *  (tabelas vendas / itens_venda), e a nota fica ligada ao pedido.
 *
 *  Nao deixa emitir quando:
 *   - o pedido esta CANCELADO;
 *   - o pedido ja tem NFC-e / NF-e / CF-e (emitida no caixa, no Faturamento ou aqui).
 *  Se a SEFAZ rejeitar, a tela continua aberta: corrija e transmita de novo
 *  (usa o mesmo numero, como no caixa).
 * ============================================================================
 */
public class EmissaoPedidoFinalizado extends JDialog {

    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    private static final String[] FORMAS = {"DINHEIRO", "PIX", "CARTAO DEBITO", "CARTAO CREDITO", "CREDIARIO"};
    private static final String[] CFOPS = {"5102 - Venda de mercadoria adquirida de terceiros",
            "5405 - Venda de mercadoria ST", "6102 - Venda Interestadual"};

    private final boolean nfe;
    private final long idVenda;
    private final int idCliente;
    private final String nomeCliente;
    private final double total;

    private final fiscal.EmissorNfceService emissorNfce = new fiscal.EmissorNfceService();
    private final fiscal.EmissorNfeService emissorNfe = new fiscal.EmissorNfeService();

    private final JTextField txtDoc = new JTextField(16);
    private final JComboBox<String> cbForma = new JComboBox<>(FORMAS);
    private final JComboBox<String> cbCfop = new JComboBox<>(CFOPS);
    private final JTextArea txtLog = new JTextArea(9, 56);
    private final JButton btnTransmitir;
    private boolean emitindo = false;
    private boolean autorizada = false;

    /** Ponto de entrada dos botoes do painel. nfe = false -> NFC-e (cupom). */
    public static void emitir(Component pai, long idVenda, boolean nfe) {
        String doc = nfe ? "NF-e" : "NFC-e";

        // 1) Pedido
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        if (cab.isEmpty()) {
            JOptionPane.showMessageDialog(pai, "Pedido " + idVenda + " não encontrado.", doc, JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (texto(cab.get("status")).toUpperCase().contains("CANCEL")) {
            JOptionPane.showMessageDialog(pai, "O pedido " + idVenda + " está CANCELADO.\nNão é possível emitir " + doc + ".",
                    "Pedido cancelado", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (devolucao.TrocaCheckout.ehTroca(texto(cab.get("forma_pagamento")))) {
            JOptionPane.showMessageDialog(pai, "O pedido " + idVenda + " é de PRODUTO EM TROCA (crédito de devolução).\n"
                    + "Não emite NFC-e / NF-e: o imposto já foi recolhido na venda original.\n"
                    + "Use apenas o Pedido (sem valor fiscal).", "Produto em troca", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // 2) Ja tem documento fiscal? (caixa, Faturamento, este painel, CF-e)
        try {
            cancelamento.CancelamentoRepository.Pedido p = new cancelamento.CancelamentoRepository().carregar(idVenda);
            if (p != null && !p.documentos.isEmpty()) {
                JOptionPane.showMessageDialog(pai,
                        "O pedido " + idVenda + " JÁ TEM documento fiscal:\n - " + String.join("\n - ", p.documentos)
                                + "\n\nNão será emitida outra nota para o mesmo pedido.\n"
                                + "Para imprimir de novo use Vendas > Reimprimir NFC-e (2ª via).",
                        doc + " já emitida", JOptionPane.WARNING_MESSAGE);
                return;
            }
        } catch (Exception e) {
            System.err.println("[Emissao Pedido] Não foi possível conferir documentos do pedido: " + e.getMessage());
        }

        Window dono = pai == null ? null : (pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai));
        new EmissaoPedidoFinalizado(dono, idVenda, cab, nfe).setVisible(true);
    }

    private EmissaoPedidoFinalizado(Window dono, long idVenda, Map<String, Object> cab, boolean nfe) {
        super(dono, (nfe ? "Emitir NF-e" : "Emitir Cupom NFC-e") + " - Pedido " + idVenda, ModalityType.APPLICATION_MODAL);
        this.nfe = nfe;
        this.idVenda = idVenda;
        this.idCliente = inteiro(cab.get("id_cliente"));
        this.nomeCliente = texto(cab.get("nome_cliente")).isEmpty() ? "CONSUMIDOR" : texto(cab.get("nome_cliente"));
        this.total = numero(cab.get("valor_total"));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { fechar(); }
        });

        cbForma.setEditable(true);
        cbForma.setSelectedItem(formaDaVenda(texto(cab.get("forma_pagamento"))));
        // CPF/CNPJ do cadastro do cliente (NFC-e: opcional; NF-e: obrigatorio no cadastro)
        try {
            if (idCliente > 1) {
                fiscal.DestinatarioNfe d = new fiscal.NfceRepository().carregarDestinatario(idCliente);
                if (d != null && d.cpfCnpj != null) txtDoc.setText(d.cpfCnpj);
            }
        } catch (Exception ignorado) { }

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        JLabel titulo = new JLabel((nfe ? "NF-e" : "Cupom NFC-e") + " do Pedido Nº " + idVenda);
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 15f));
        titulo.setForeground(new Color(10, 42, 74));
        c.gridx = 0; c.gridy = 0; c.gridwidth = 2; form.add(titulo, c);
        c.gridwidth = 1;
        int y = 1;
        linha(form, c, y++, "Cliente:", new JLabel(idCliente + " - " + nomeCliente));
        linha(form, c, y++, "Total do pedido:", new JLabel(MOEDA.format(total)));
        linha(form, c, y++, "Forma de pagamento:", cbForma);
        linha(form, c, y++, nfe ? "CPF/CNPJ (do cadastro):" : "CPF/CNPJ na nota (opcional):", txtDoc);
        fiscal.ConfigFiscal.selecionarCfopPadrao(cbCfop);   // abre no CFOP do emitente (ex.: 5405)
        if (nfe) linha(form, c, y++, "CFOP:", cbCfop);

        txtLog.setEditable(false);
        txtLog.setLineWrap(true);
        txtLog.setWrapStyleWord(true);
        txtLog.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        txtLog.setText(nfe
                ? "A NF-e usa o cadastro do cliente " + idCliente + " (endereço, CPF/CNPJ, IE).\nConfira e clique em Transmitir."
                : "Confira a forma de pagamento e clique em Transmitir.");
        JScrollPane spLog = new JScrollPane(txtLog);
        spLog.setBorder(new TitledBorder("Situação"));

        btnTransmitir = new JButton(nfe ? "Transmitir NF-e (F10)" : "Transmitir NFC-e (F9)");
        btnTransmitir.setFont(btnTransmitir.getFont().deriveFont(Font.BOLD, 13f));
        btnTransmitir.setBackground(new Color(28, 122, 88));
        btnTransmitir.setForeground(Color.WHITE);
        btnTransmitir.addActionListener(e -> transmitir());
        JButton btnFechar = new JButton("Fechar (ESC)");
        btnFechar.addActionListener(e -> fechar());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(btnTransmitir);
        botoes.add(btnFechar);

        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(new EmptyBorder(10, 12, 10, 12));
        raiz.add(form, BorderLayout.NORTH);
        raiz.add(spLog, BorderLayout.CENTER);
        raiz.add(botoes, BorderLayout.SOUTH);
        setContentPane(raiz);

        JRootPane rp = getRootPane();
        rp.setDefaultButton(btnTransmitir);
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(nfe ? "F10" : "F9"), "transmitir");
        rp.getActionMap().put("transmitir", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { transmitir(); }
        });
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "fechar");
        rp.getActionMap().put("fechar", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { fechar(); }
        });

        pack();
        setMinimumSize(new Dimension(560, getHeight()));
        setLocationRelativeTo(dono);

        // Cupom (F9): ao abrir, confere o NCM dos produtos e pergunta o CPF/CNPJ do consumidor
        if (!nfe) {
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowOpened(java.awt.event.WindowEvent e) {
                    SwingUtilities.invokeLater(EmissaoPedidoFinalizado.this::prepararCupom);
                }
            });
        }
    }

    /** F9: 1) produtos sem NCM -> pede e grava no cadastro; 2) pergunta o CPF/CNPJ na nota. */
    private void prepararCupom() {
        if (!completarNcmFaltante()) {
            txtLog.setForeground(Color.RED);
            txtLog.setText("Existe produto sem NCM: o cupom não será autorizado sem ele.\n"
                    + "Clique em Transmitir para informar o NCM, ou feche esta tela.");
            return;
        }
        txtLog.setForeground(new Color(0, 110, 60));
        txtLog.setText("Produtos conferidos: todos com NCM.");

        String atual = txtDoc.getText().trim();
        Object[] op = {"Sim, informar", "Não (consumidor não identificado)"};
        int r = JOptionPane.showOptionDialog(this,
                "Deseja informar o CPF / CNPJ do consumidor no cupom?"
                        + (atual.isEmpty() ? "" : "\n(cadastro do cliente: " + atual + ")"),
                "CPF / CNPJ na nota", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[atual.isEmpty() ? 1 : 0]);
        if (r == 0) {
            while (true) {
                String dig = (String) JOptionPane.showInputDialog(this, "CPF (11 números) ou CNPJ (14 números):",
                        "CPF / CNPJ na nota", JOptionPane.QUESTION_MESSAGE, null, null, atual);
                if (dig == null) break;                                   // cancelou: mantém o que está no campo
                String n = dig.replaceAll("\\D", "");
                if (n.isEmpty() || n.length() == 11 || n.length() == 14) {
                    txtDoc.setText(n);
                    break;
                }
                JOptionPane.showMessageDialog(this, "Informe 11 números (CPF) ou 14 números (CNPJ).", "CPF / CNPJ",
                        JOptionPane.WARNING_MESSAGE);
            }
        } else if (r == 1) {
            txtDoc.setText("");
        }
        txtLog.setText(txtLog.getText() + "\nCPF/CNPJ na nota: "
                + (txtDoc.getText().trim().isEmpty() ? "não informado" : txtDoc.getText().trim())
                + "\nConfira a forma de pagamento e tecle F9 (ou Enter) para transmitir.");
        btnTransmitir.requestFocusInWindow();
    }

    // =====================================================================
    private void transmitir() {
        if (emitindo || autorizada) return;
        if (!completarNcmFaltante()) {
            txtLog.setForeground(Color.RED);
            txtLog.setText("Emissão cancelada: existe produto sem NCM.");
            return;
        }
        emitindo = true;
        final String doc = txtDoc.getText().trim();
        final String forma = String.valueOf(cbForma.getEditor().getItem()).trim().toUpperCase();
        final String cfop = String.valueOf(cbCfop.getSelectedItem());
        final String ip = ipTerminal();

        txtLog.setForeground(new Color(0, 90, 160));
        txtLog.setText("Transmitindo " + (nfe ? "NF-e" : "NFC-e") + " para a SEFAZ, aguarde...");
        btnTransmitir.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        new SwingWorker<fiscal.EmissorNfceService.Resultado, Void>() {
            @Override
            protected fiscal.EmissorNfceService.Resultado doInBackground() {
                return nfe
                        ? emissorNfe.emitirVenda(idVenda, idCliente, idCliente, ip, doc, cfop, forma, total)
                        : emissorNfce.emitirVenda(idVenda, idCliente, ip, doc, nomeCliente, forma, total);
            }

            @Override
            protected void done() {
                emitindo = false;
                setCursor(Cursor.getDefaultCursor());
                fiscal.EmissorNfceService.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    btnTransmitir.setEnabled(true);
                    txtLog.setForeground(Color.RED);
                    txtLog.setText("Erro inesperado: " + ex.getMessage());
                    return;
                }
                if (!r.autorizada) {
                    btnTransmitir.setEnabled(true);
                    txtLog.setForeground(Color.RED);
                    txtLog.setText((nfe ? "NF-e" : "NFC-e") + " NÃO EMITIDA.\nCorrija e clique em Transmitir de novo"
                            + " (será usado o mesmo número).\n\n" + String.join("\n", r.erros));
                    txtLog.setCaretPosition(0);
                    // 1.12.1: NCM recusado pela SEFAZ -> corrige o cadastro aqui mesmo (com a pesquisa na internet)
                    final fiscal.EmissorNfceService.Resultado rej = r;
                    SwingUtilities.invokeLater(() -> {
                        DialogoNcmRejeitado.Acao a = DialogoNcmRejeitado.corrigir(EmissaoPedidoFinalizado.this, rej.erros, rej.itensEnviados);
                        if (a == DialogoNcmRejeitado.Acao.GRAVADO_TRANSMITIR) transmitir();
                        else if (a == DialogoNcmRejeitado.Acao.GRAVADO)
                            txtLog.setText("NCM corrigido no cadastro do produto.\nClique em Transmitir de novo (será usado o mesmo número).\n\n"
                                    + txtLog.getText());
                    });
                    return;
                }
                autorizada = true;
                txtLog.setForeground(new Color(0, 128, 0));
                txtLog.setText((nfe ? "NF-e" : "NFC-e") + " AUTORIZADA\nNúmero: " + r.numero + "\nChave: " + r.chave
                        + "\nProtocolo: " + r.protocolo + "\nPedido: " + idVenda);
                imprimir(r, forma);
                // Mensagem com o botao "Enviar por e-mail" (PDF + XML; cliente do pedido traz o e-mail do cadastro)
                email.EnvioEmail.Documento de = email.EnvioEmail.documento(
                                nfe ? email.ConfigEmail.Tipo.NFE : email.ConfigEmail.Tipo.NFCE, String.valueOf(r.numero))
                        .anexo(r.pdf)
                        .anexo(email.EnvioEmail.xmlFiscal(r.chave, nfe ? "nfe" : "nfce"));
                if (idCliente > 1 && !nomeCliente.toUpperCase().contains("CONSUMIDOR")) de.cliente(idCliente, nomeCliente, null);
                email.EnvioEmail.oferecerEnvio(EmissaoPedidoFinalizado.this, "Sucesso",
                        (nfe ? "NF-e" : "NFC-e") + " nº " + r.numero + " autorizada para o pedido " + idVenda + "!", de);
                Window dono = getOwner();
                dispose();
                // 1.13.0: os servicos do pedido vao na NFS-e
                nfse.NfseTelas.oferecerAposNota(dono, idVenda);
            }
        }.execute();
    }

    /** Mesma impressão da tela de Recebimento: térmica (ESC/POS) ou PDF (abrir / imprimir). */
    private void imprimir(fiscal.EmissorNfceService.Resultado r, String forma) {
        if (!nfe) {
            // NFC-e: pergunta Térmica (80mm) / A4 / Não imprimir
            ImpressaoNfceAutorizada.perguntarEImprimir(this, r);
            return;
        }
        if (!nfe && r.cupom != null
                && ("ESCPOS".equals(fiscal.ConfigFiscal.IMPRESSAO_NFCE)
                    || (r.pdf == null && !fiscal.ConfigFiscal.IMPRESSORA_NFCE.isEmpty()))) {
            try {
                fiscal.DanfeNfceEscPos.imprimir(r.cupom);
                return;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Nota autorizada, mas não foi possível imprimir na térmica:\n"
                        + ex.getMessage() + "\n\nO cupom pode ser reimpresso em Vendas > Reimprimir NFC-e.",
                        "Impressão", JOptionPane.WARNING_MESSAGE);
            }
        }
        if (r.pdf == null) {
            if (!nfe) {
                JOptionPane.showMessageDialog(this, "Nota autorizada, mas não foi possível gerar o PDF.\nChave: " + r.chave
                        + "\nReimprima depois em Vendas > Reimprimir NFC-e.", "Impressão", JOptionPane.WARNING_MESSAGE);
            }
            return;
        }
        String modo = nfe ? fiscal.ConfigFiscal.IMPRESSAO_NFE : fiscal.ConfigFiscal.IMPRESSAO_NFCE;
        try {
            Desktop d = Desktop.getDesktop();
            if ("IMPRIMIR".equals(modo) && d.isSupported(Desktop.Action.PRINT)) {
                try {
                    d.print(r.pdf);
                    return;
                } catch (Exception semLeitor) {
                    System.err.println("[Emissao Pedido] Impressão direta falhou, abrindo o PDF: " + semLeitor);
                }
            }
            d.open(r.pdf);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nota autorizada, mas não foi possível abrir o PDF:\n" + r.pdf.getAbsolutePath());
        }
    }

    /** Produto sem NCM: pede o NCM e grava no cadastro (igual à tela de Recebimento). */
    private boolean completarNcmFaltante() {
        List<fiscal.ItemNfce> semNcm;
        try {
            semNcm = emissorNfce.itensSemNcmDaVenda(idVenda);
        } catch (Exception e) {
            return true; // o erro aparece na própria emissão
        }
        for (fiscal.ItemNfce it : semNcm) {
            while (true) {
                String digitado = (String) JOptionPane.showInputDialog(this,
                        "<html>O produto abaixo está <b>sem NCM</b> no cadastro.<br>Sem NCM a nota não é autorizada.<br><br>"
                                + "<b>" + it.idProduto + " - " + it.descricao + "</b><br><br>"
                                + "Digite o NCM (8 números). Ele será gravado no cadastro do produto:</html>",
                        "Produto sem NCM", JOptionPane.WARNING_MESSAGE, null, null, "");
                if (digitado == null) return false;
                String ncm = digitado.replaceAll("[^0-9]", "");
                if (!fiscal.EmissorNfceService.ncmValido(ncm)) {
                    JOptionPane.showMessageDialog(this, "NCM inválido. Digite os 8 números do NCM.", "NCM", JOptionPane.ERROR_MESSAGE);
                    continue;
                }
                try {
                    emissorNfce.gravarNcm(it.idProduto, ncm);
                    break;
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this, "Não foi possível gravar o NCM: " + e.getMessage(), "NCM", JOptionPane.ERROR_MESSAGE);
                    return false;
                }
            }
        }
        return true;
    }

    private void fechar() {
        if (emitindo) {
            JOptionPane.showMessageDialog(this, "Aguarde o retorno da SEFAZ.", "Transmitindo", JOptionPane.WARNING_MESSAGE);
            return;
        }
        boolean pendente = nfe ? emissorNfe.temNumeroPendente() : emissorNfce.temNumeroPendente();
        if (pendente && !autorizada) {
            int n = nfe ? emissorNfe.getNumeroPendente() : emissorNfce.getNumeroPendente();
            int r = JOptionPane.showConfirmDialog(this, "A nota nº " + n + " não foi autorizada.\n"
                            + "Se fechar, o número será reaproveitado na próxima nota (não fica buraco).\n\nFechar mesmo assim?",
                    "Fechar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }
        dispose();
    }

    // =====================================================================
    private static void linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent campo) {
        c.gridx = 0; c.gridy = y; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.weightx = 1;
        p.add(campo, c);
    }

    /** Converte a forma gravada na venda para as opções da NFC-e. */
    static String formaDaVenda(String f) {
        String t = f == null ? "" : f.toUpperCase(Locale.ROOT)
                .replace("É", "E").replace("Á", "A").replace("Ã", "A");
        if (t.contains("PIX")) return "PIX";
        if (t.contains("CREDIARIO") || t.contains("FIADO")) return "CREDIARIO";
        if (t.contains("DEBIT")) return "CARTAO DEBITO";
        if (t.contains("CREDIT") || t.contains("CARTAO")) return "CARTAO CREDITO";
        return "DINHEIRO";
    }

    private static String ipTerminal() {
        String ip = "";
        try { ip = fiscal.ConfigFiscal.terminalConfigurado(); } catch (Throwable ignored) { }
        if (ip == null || ip.trim().isEmpty()) {
            try { ip = java.net.InetAddress.getLocalHost().getHostAddress(); } catch (Exception e) { ip = ""; }
        }
        return ip.trim();
    }

    private static String texto(Object o) { return o == null ? "" : o.toString().trim(); }

    private static int inteiro(Object o) {
        try { return o == null ? 0 : (o instanceof Number ? ((Number) o).intValue() : Integer.parseInt(o.toString().trim())); }
        catch (Exception e) { return 0; }
    }

    private static double numero(Object o) {
        try {
            if (o instanceof BigDecimal) return ((BigDecimal) o).doubleValue();
            if (o instanceof Number) return ((Number) o).doubleValue();
            return o == null ? 0 : Double.parseDouble(o.toString().replace(",", "."));
        } catch (Exception e) { return 0; }
    }
}
