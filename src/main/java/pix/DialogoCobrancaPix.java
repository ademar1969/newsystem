package pix;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.text.DecimalFormat;

/**
 * Janela do PIX no fechamento da venda (F12).
 *
 *  1. Cria a cobranca no Bradesco (ou o QR estatico, se a conta estiver no modo ESTATICO)
 *  2. Mostra o QR Code + Pix Copia e Cola para o cliente pagar
 *  3. Consulta o banco a cada N segundos; quando o banco devolve CONCLUIDA, faz a BAIXA
 *     do PIX recebido (pix_cobranca.status = PAGA) e fecha a janela liberando a venda
 *
 * Teclas: F5 verificar agora | F6 gerar novo QR | F8 baixa manual | F9 imprimir QR | ESC cancelar
 */
public class DialogoCobrancaPix extends JDialog {

    private static final Color VERDE = new Color(0, 140, 70);
    private static final Color VERMELHO = new Color(190, 30, 30);
    private static final Color AZUL = new Color(0, 90, 160);
    private static final Color BRADESCO = new Color(204, 9, 47);

    private final PixConta conta;
    private final BigDecimal valor;
    private final int idCliente;
    private final String nomeCliente;
    private final String cpfCnpj;
    private final String ipTerminal;
    private final String usuario;
    private final String descricaoVenda;
    private final PixRepository repo = new PixRepository();

    private final JLabel lblQr = new JLabel("", SwingConstants.CENTER);
    private final JLabel lblStatus = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblTempo = new JLabel(" ", SwingConstants.CENTER);
    private final JTextArea txtCopiaCola = new JTextArea(3, 40);
    private final JButton btnVerificar = new JButton("<html><b>[F5]</b> Verificar agora</html>");
    private final JButton btnNovo = new JButton("<html><b>[F6]</b> Gerar novo QR</html>");
    private final JButton btnManual = new JButton("<html><b>[F8]</b> Baixa manual</html>");
    private final JButton btnImprimir = new JButton("<html><b>[F9]</b> Imprimir QR</html>");
    private final JButton btnCopiar = new JButton("Copiar");
    private final JButton btnCancelar = new JButton("<html><b>[ESC]</b> Cancelar</html>");

    private Timer timerConsulta;
    private Timer timerRelogio;
    private volatile boolean consultando = false;
    private long expiraEmMs;

    private String txid = "";
    private String emv = "";
    private boolean pago = false;
    private boolean baixaManual = false;
    private String e2eid = "";
    private boolean fechando = false;

    public DialogoCobrancaPix(Window dono, PixConta conta, BigDecimal valor, int idCliente, String nomeCliente,
                              String cpfCnpj, String ipTerminal, String usuario, String descricaoVenda) {
        super(dono, "Recebimento via PIX - " + conta.bancoNome, ModalityType.APPLICATION_MODAL);
        this.conta = conta;
        this.valor = valor;
        this.idCliente = idCliente;
        this.nomeCliente = nomeCliente;
        this.cpfCnpj = cpfCnpj;
        this.ipTerminal = ipTerminal;
        this.usuario = usuario;
        this.descricaoVenda = descricaoVenda;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        montarTela();
        configurarTeclas();
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { gerarCobranca(); }
            @Override public void windowClosing(WindowEvent e) { cancelar(); }
        });
        pack();
        setMinimumSize(new Dimension(560, getHeight()));
        setLocationRelativeTo(dono);
    }

    // =====================================================================
    // TELA
    // =====================================================================
    private void montarTela() {
        JPanel raiz = new JPanel(new BorderLayout(10, 10));
        raiz.setBorder(new EmptyBorder(14, 18, 14, 18));
        raiz.setBackground(Color.WHITE);

        JPanel topo = new JPanel(new GridLayout(0, 1, 0, 2));
        topo.setOpaque(false);
        JLabel lblBanco = new JLabel(conta.bancoNome + "  •  " + conta.contaFormatada(), SwingConstants.CENTER);
        lblBanco.setFont(new Font("SansSerif", Font.BOLD, 13));
        lblBanco.setForeground(BRADESCO);
        JLabel lblRecebedor = new JLabel(conta.nomeRecebedor + "  •  Chave " + conta.tipoChave + ": " + conta.chaveNormalizada(),
                SwingConstants.CENTER);
        lblRecebedor.setForeground(new Color(90, 90, 90));
        JLabel lblValor = new JLabel(new DecimalFormat("R$ #,##0.00", PixConta.BR).format(valor), SwingConstants.CENTER);
        lblValor.setFont(new Font("SansSerif", Font.BOLD, 34));
        lblValor.setForeground(AZUL);
        topo.add(lblBanco);
        topo.add(lblRecebedor);
        topo.add(lblValor);
        if (!conta.producao() && conta.usaApi()) {
            JLabel h = new JLabel("AMBIENTE DE HOMOLOGAÇÃO (TESTE) - não é pagamento real", SwingConstants.CENTER);
            h.setForeground(VERMELHO);
            h.setFont(new Font("SansSerif", Font.BOLD, 12));
            topo.add(h);
        }
        raiz.add(topo, BorderLayout.NORTH);

        lblQr.setPreferredSize(new Dimension(320, 320));
        lblQr.setText("Gerando QR Code...");
        lblQr.setFont(new Font("SansSerif", Font.PLAIN, 14));
        JPanel centro = new JPanel(new BorderLayout(6, 6));
        centro.setOpaque(false);
        centro.add(lblQr, BorderLayout.CENTER);

        JPanel baixoCentro = new JPanel(new BorderLayout(6, 4));
        baixoCentro.setOpaque(false);
        lblStatus.setFont(new Font("SansSerif", Font.BOLD, 16));
        lblTempo.setForeground(new Color(110, 110, 110));
        JPanel status = new JPanel(new GridLayout(0, 1));
        status.setOpaque(false);
        status.add(lblStatus);
        status.add(lblTempo);
        baixoCentro.add(status, BorderLayout.NORTH);

        txtCopiaCola.setEditable(false);
        txtCopiaCola.setLineWrap(true);
        txtCopiaCola.setWrapStyleWord(false);
        txtCopiaCola.setFont(new Font("Monospaced", Font.PLAIN, 11));
        JPanel copia = new JPanel(new BorderLayout(6, 0));
        copia.setOpaque(false);
        copia.setBorder(BorderFactory.createTitledBorder("Pix Copia e Cola"));
        copia.add(new JScrollPane(txtCopiaCola), BorderLayout.CENTER);
        btnCopiar.addActionListener(e -> copiar());
        copia.add(btnCopiar, BorderLayout.EAST);
        baixoCentro.add(copia, BorderLayout.CENTER);
        centro.add(baixoCentro, BorderLayout.SOUTH);
        raiz.add(centro, BorderLayout.CENTER);

        JPanel botoes = new JPanel(new GridLayout(1, 0, 6, 0));
        botoes.setOpaque(false);
        botoes.add(btnVerificar);
        botoes.add(btnNovo);
        if (conta.permiteBaixaManual) botoes.add(btnManual);
        botoes.add(btnImprimir);
        botoes.add(btnCancelar);
        raiz.add(botoes, BorderLayout.SOUTH);

        btnVerificar.addActionListener(e -> consultarAgora(true));
        btnNovo.addActionListener(e -> gerarNovo());
        btnManual.addActionListener(e -> baixaManual());
        btnImprimir.addActionListener(e -> imprimir());
        btnCancelar.addActionListener(e -> cancelar());
        btnVerificar.setEnabled(false);
        btnNovo.setEnabled(false);
        btnManual.setEnabled(false);
        btnImprimir.setEnabled(false);
        btnCopiar.setEnabled(false);
        // modo estatico: nao ha como consultar o banco
        if (!conta.usaApi()) btnVerificar.setVisible(false);

        setContentPane(raiz);
    }

    private void configurarTeclas() {
        JRootPane r = getRootPane();
        r.registerKeyboardAction(e -> { if (btnVerificar.isEnabled() && btnVerificar.isVisible()) consultarAgora(true); },
                KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> { if (btnNovo.isEnabled()) gerarNovo(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_F6, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> { if (btnManual.isEnabled() && conta.permiteBaixaManual) baixaManual(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> { if (btnImprimir.isEnabled()) imprimir(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> cancelar(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    private void status(String texto, Color cor) {
        lblStatus.setText(texto);
        lblStatus.setForeground(cor);
    }

    // =====================================================================
    // GERACAO DA COBRANCA
    // =====================================================================
    private void gerarCobranca() {
        pararTimers();
        btnNovo.setEnabled(false);
        btnVerificar.setEnabled(false);
        btnManual.setEnabled(false);
        btnImprimir.setEnabled(false);
        btnCopiar.setEnabled(false);
        lblQr.setIcon(null);
        lblQr.setText("Gerando QR Code no " + conta.bancoNome + "...");
        txtCopiaCola.setText("");
        status("Aguarde...", AZUL);
        lblTempo.setText(" ");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        final String novoTxid = BradescoPixClient.novoTxid();
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                if (conta.usaApi()) {
                    BradescoPixClient.Cobranca c = new BradescoPixClient(conta).criarCobranca(novoTxid, valor, cpfCnpj,
                            nomeCliente, descricaoVenda);
                    repo.registrarCobranca(conta, novoTxid, valor, c.emv, c.location, "ATIVA", idCliente, nomeCliente,
                            cpfCnpj, ipTerminal, usuario, c.json);
                    return new String[]{novoTxid, c.emv};
                }
                // Estatico: txid curto (ate 25) para aparecer no extrato e permitir conferencia manual
                String curto = novoTxid.substring(0, 25);
                String payload = PixBrCode.estatico(conta.chaveNormalizada(), conta.nomeRecebedor, conta.cidadeRecebedor,
                        valor, curto, null);
                repo.registrarCobranca(conta, curto, valor, payload, null, "GERADA", idCliente, nomeCliente,
                        cpfCnpj, ipTerminal, usuario, null);
                return new String[]{curto, payload};
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                btnNovo.setEnabled(true);
                try {
                    String[] r = get();
                    txid = r[0];
                    emv = r[1];
                } catch (Exception ex) {
                    Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
                    lblQr.setText("<html><div style='width:280px;text-align:center'>Não foi possível gerar o QR Code."
                            + "<br><br><font color='#b00000'>" + escapar(causa.getMessage()) + "</font></div></html>");
                    status("ERRO AO GERAR A COBRANÇA", VERMELHO);
                    lblTempo.setText("Confira a conta PIX em Financeiro > Contas PIX e aperte F6 para tentar de novo.");
                    System.err.println("[PIX] Falha ao gerar cobrança: " + causa);
                    return;
                }
                mostrarQr();
            }
        }.execute();
    }

    private void mostrarQr() {
        try {
            BufferedImage img = PixQrImagem.gerar(emv, 320);
            lblQr.setText("");
            lblQr.setIcon(new ImageIcon(img));
        } catch (Exception e) {
            lblQr.setText("Falha ao desenhar o QR: " + e.getMessage());
        }
        txtCopiaCola.setText(emv);
        txtCopiaCola.setCaretPosition(0);
        btnCopiar.setEnabled(true);
        btnImprimir.setEnabled(true);
        btnManual.setEnabled(conta.permiteBaixaManual);
        expiraEmMs = System.currentTimeMillis() + Math.max(60, conta.expiracaoSeg) * 1000L;

        if (conta.usaApi()) {
            btnVerificar.setEnabled(true);
            status("AGUARDANDO PAGAMENTO...", AZUL);
            int intervalo = Math.max(2, conta.intervaloConsultaSeg) * 1000;
            timerConsulta = new Timer(intervalo, e -> consultarAgora(false));
            timerConsulta.setInitialDelay(intervalo);
            timerConsulta.start();
        } else {
            status("QR ESTÁTICO - confira o pagamento no app do banco", new Color(170, 100, 0));
        }
        timerRelogio = new Timer(1000, e -> atualizarRelogio());
        timerRelogio.start();
        atualizarRelogio();
    }

    private void atualizarRelogio() {
        long resta = (expiraEmMs - System.currentTimeMillis()) / 1000;
        if (resta <= 0) {
            lblTempo.setText("QR Code expirado. Aperte F6 para gerar outro.");
            if (timerRelogio != null) timerRelogio.stop();
            if (conta.usaApi()) {
                // ultima consulta: o cliente pode ter pago no ultimo segundo
                consultarAgora(false);
                if (timerConsulta != null) timerConsulta.stop();
                if (!pago) {
                    status("QR CODE EXPIRADO", VERMELHO);
                    try { repo.atualizarStatus(txid, "EXPIRADA", null, null); } catch (Exception ignorado) { }
                }
            }
            return;
        }
        lblTempo.setText(String.format("Expira em %02d:%02d  •  ID %s", resta / 60, resta % 60, txid));
    }

    // =====================================================================
    // RETORNO DO BANCO (consulta) E BAIXA
    // =====================================================================
    private void consultarAgora(final boolean manual) {
        if (!conta.usaApi() || txid.isEmpty() || consultando || pago) return;
        consultando = true;
        if (manual) status("Consultando o " + conta.bancoNome + "...", AZUL);
        final String t = txid;
        new SwingWorker<BradescoPixClient.Cobranca, Void>() {
            @Override
            protected BradescoPixClient.Cobranca doInBackground() throws Exception {
                return new BradescoPixClient(conta).consultarCobranca(t);
            }

            @Override
            protected void done() {
                consultando = false;
                if (!t.equals(txid) || pago) return; // ja gerou outro QR
                BradescoPixClient.Cobranca c;
                try {
                    c = get();
                } catch (Exception ex) {
                    Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
                    System.err.println("[PIX] Falha na consulta do txid " + t + ": " + causa);
                    if (manual) status("Sem resposta do banco: " + resumo(causa.getMessage()), VERMELHO);
                    return;
                }
                if (c.paga()) {
                    registrarPagamento(c);
                } else if (c.removida()) {
                    pararTimers();
                    status("COBRANÇA REMOVIDA NO BANCO (" + c.status + ")", VERMELHO);
                    try { repo.atualizarStatus(t, "CANCELADA", c.status, c.json); } catch (Exception ignorado) { }
                } else if (manual) {
                    status("AINDA NÃO PAGO (" + (c.status.isEmpty() ? "ATIVA" : c.status) + ")", AZUL);
                }
            }
        }.execute();
    }

    private void registrarPagamento(BradescoPixClient.Cobranca c) {
        pararTimers();
        BigDecimal recebido = c.valorPago != null ? c.valorPago : valor;
        try {
            repo.baixarPago(txid, c.e2eid, recebido, c.pagador, usuario, c.json);
        } catch (Exception e) {
            // o dinheiro entrou: nao trava a venda, mas avisa para conferir a baixa
            JOptionPane.showMessageDialog(this, "PIX recebido no banco, mas não foi possível gravar a baixa:\n"
                    + e.getMessage() + "\n\nID (txid): " + txid + "\nAnote e confira em Financeiro > Contas PIX.",
                    "Baixa do PIX", JOptionPane.WARNING_MESSAGE);
        }
        pago = true;
        e2eid = c.e2eid;
        if (recebido.compareTo(valor) != 0) {
            JOptionPane.showMessageDialog(this, "Atenção: valor pago (" + PixConta.reais(recebido) + ") diferente do cobrado ("
                    + PixConta.reais(valor) + ").", "PIX", JOptionPane.WARNING_MESSAGE);
        }
        lblQr.setIcon(null);
        lblQr.setText("<html><div style='text-align:center;font-size:28px;color:#008c46'>✔<br>PIX RECEBIDO</div></html>");
        status("PAGAMENTO CONFIRMADO PELO " + conta.bancoNome, VERDE);
        lblTempo.setText("E2E: " + (c.e2eid.isEmpty() ? "-" : c.e2eid) + (c.pagador.isEmpty() ? "" : "  •  " + c.pagador));
        Toolkit.getDefaultToolkit().beep();
        // fecha sozinho depois de 1,5 s para seguir com o fechamento da venda
        Timer fechar = new Timer(1500, e -> fecharJanela());
        fechar.setRepeats(false);
        fechar.start();
    }

    private void baixaManual() {
        if (txid.isEmpty() || pago) return;
        String aviso = conta.usaApi()
                ? "O banco ainda NÃO confirmou este PIX.\n\nSó faça a baixa manual se você CONFERIU o crédito\n"
                  + "de " + new DecimalFormat("R$ #,##0.00", PixConta.BR).format(valor) + " no app / internet banking do " + conta.bancoNome + ".\n\n"
                : "QR estático: confira no app / internet banking do " + conta.bancoNome + "\n"
                  + "se o PIX de " + new DecimalFormat("R$ #,##0.00", PixConta.BR).format(valor) + " entrou na conta.\n\n";
        String obs = JOptionPane.showInputDialog(this, aviso + "Observação (ex.: nome do pagador / horário):",
                "Baixa manual do PIX", JOptionPane.WARNING_MESSAGE);
        if (obs == null) return;
        // ultima conferencia no banco antes da baixa manual
        if (conta.usaApi()) {
            try {
                BradescoPixClient.Cobranca c = new BradescoPixClient(conta).consultarCobranca(txid);
                if (c.paga()) { registrarPagamento(c); return; }
            } catch (Exception ignorado) { }
        }
        try {
            repo.baixarManual(txid, usuario, "MANUAL: " + obs.trim());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível gravar a baixa manual:\n" + e.getMessage(),
                    "PIX", JOptionPane.ERROR_MESSAGE);
            return;
        }
        pararTimers();
        pago = true;
        baixaManual = true;
        fecharJanela();
    }

    private void gerarNovo() {
        if (pago) return;
        final String antigo = txid;
        if (!antigo.isEmpty()) cancelarNoBanco(antigo, "SUBSTITUIDA POR NOVO QR");
        txid = "";
        gerarCobranca();
    }

    private void cancelar() {
        if (pago) { fecharJanela(); return; }
        if (!txid.isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this,
                    "Cancelar o PIX e voltar para a tela de recebimento?\n(o QR Code deixa de valer)",
                    "Cancelar PIX", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            // o cliente pode ter acabado de pagar: confere antes de cancelar
            if (conta.usaApi()) {
                try {
                    BradescoPixClient.Cobranca c = new BradescoPixClient(conta).consultarCobranca(txid);
                    if (c.paga()) {
                        JOptionPane.showMessageDialog(this, "Este PIX acabou de ser PAGO. A venda será finalizada.",
                                "PIX", JOptionPane.INFORMATION_MESSAGE);
                        registrarPagamento(c);
                        return;
                    }
                } catch (Exception ignorado) { }
            }
            cancelarNoBanco(txid, "CANCELADA PELO OPERADOR");
        }
        pararTimers();
        fecharJanela();
    }

    /** Remove a cobranca no banco em segundo plano e marca como CANCELADA. */
    private void cancelarNoBanco(final String t, final String motivo) {
        try { repo.atualizarStatus(t, "CANCELADA", motivo, null); } catch (Exception ignorado) { }
        if (!conta.usaApi()) return;
        new Thread(() -> {
            try {
                new BradescoPixClient(conta).cancelarCobranca(t);
            } catch (Exception e) {
                System.err.println("[PIX] Não foi possível remover a cobrança " + t + " no banco (ela expira sozinha): " + e);
            }
        }, "pix-cancelar").start();
    }

    private void imprimir() {
        if (emv.isEmpty()) return;
        try {
            PixQrImagem.imprimirNaTermica(conta, emv, valor, txid);
        } catch (Throwable e) {
            JOptionPane.showMessageDialog(this, "Não foi possível imprimir o QR na térmica:\n" + e.getMessage(),
                    "Impressão", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void copiar() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(emv), null);
            status("Copia e Cola copiado!", AZUL);
        } catch (Exception ignorado) { }
    }

    private void pararTimers() {
        if (timerConsulta != null) timerConsulta.stop();
        if (timerRelogio != null) timerRelogio.stop();
    }

    private void fecharJanela() {
        if (fechando) return;
        fechando = true;
        pararTimers();
        dispose();
    }

    private static String escapar(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String resumo(String s) {
        if (s == null) return "";
        return s.length() > 80 ? s.substring(0, 80) + "..." : s;
    }

    // =====================================================================
    // RESULTADO
    // =====================================================================
    public boolean isPago() { return pago; }
    public boolean isBaixaManual() { return baixaManual; }
    public String getTxid() { return txid; }
    public String getE2eid() { return e2eid; }
}
