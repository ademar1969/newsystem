package agente;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Tela de controle do agente do App de Vendas: liga/desliga, mostra o endereco e o QR Code
 * para abrir no celular e o registro do que o agente esta fazendo.
 * 1.11.0: ponte pela nuvem (celular em qualquer lugar com internet) e natureza padrao.
 */
public class TelaAgenteVendas extends JFrame {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);
    private static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONTE_B = new Font("Segoe UI", Font.BOLD, 12);

    private final JLabel lblSituacao = new JLabel();
    private final JLabel lblPonte = new JLabel();
    private final JLabel lblQr = new JLabel();
    private final JComboBox<String> cbEndereco = new JComboBox<>();
    private final JTextArea txtLog = new JTextArea();
    private final JSpinner spPorta = new JSpinner(new SpinnerNumberModel(8085, 1024, 65535, 1));
    private final JCheckBox chkIniciar = new JCheckBox("Iniciar o agente (Wi-Fi) junto com o sistema");
    private final JCheckBox chkPonte = new JCheckBox("Ligar a ponte pela nuvem junto com o sistema");
    private final JCheckBox chkEmail = new JCheckBox("App ja vem marcado para enviar a nota por e-mail");
    private final JComboBox<String> cbNatureza = new JComboBox<>();
    private final JButton btnLigar = new JButton();
    private final JButton btnPonte = new JButton();
    private final transient Consumer<String> ouvinte;
    private final Timer relogio;
    private boolean atualizandoEnderecos;

    public TelaAgenteVendas() {
        super("Agente do App de Vendas (celular)");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        // ---- topo: situacao do Wi-Fi e da ponte + botoes
        JPanel topo = new JPanel(new GridLayout(2, 1, 0, 4));
        JPanel l1 = new JPanel(new BorderLayout(8, 0));
        lblSituacao.setFont(FONTE_B.deriveFont(15f));
        l1.add(lblSituacao, BorderLayout.CENTER);
        botao(btnLigar);
        btnLigar.addActionListener(e -> ligarDesligar());
        l1.add(btnLigar, BorderLayout.EAST);
        JPanel l2 = new JPanel(new BorderLayout(8, 0));
        lblPonte.setFont(FONTE_B.deriveFont(14f));
        l2.add(lblPonte, BorderLayout.CENTER);
        botao(btnPonte);
        btnPonte.addActionListener(e -> ligarDesligarPonte());
        l2.add(btnPonte, BorderLayout.EAST);
        topo.add(l1);
        topo.add(l2);
        add(topo, BorderLayout.NORTH);

        // ---- esquerda: QR + endereco
        JPanel esq = new JPanel(new BorderLayout(4, 6));
        esq.setBorder(titulo("Abrir no celular"));
        lblQr.setHorizontalAlignment(SwingConstants.CENTER);
        // 1.16.1: QR menor e que se ajusta ao espaco da tela (antes 230 px fixos cortava em telas baixas)
        lblQr.setPreferredSize(new Dimension(170, 170));
        lblQr.setMinimumSize(new Dimension(110, 110));
        lblQr.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { desenharQr(); }
        });
        esq.add(lblQr, BorderLayout.CENTER);
        JPanel end = new JPanel(new BorderLayout(4, 4));
        cbEndereco.setFont(FONTE_B);
        cbEndereco.addActionListener(e -> { if (!atualizandoEnderecos) desenharQr(); });
        end.add(cbEndereco, BorderLayout.NORTH);
        JLabel dica = new JLabel("<html>Wi-Fi: celular na mesma rede deste computador (http://IP:porta).<br>"
                + "Nuvem: celular em qualquer internet (https://.../celular/codigo/).<br>"
                + "1. Leia o QR Code com a camera.<br>"
                + "2. Entre com o usuario e senha do sistema.<br>"
                + "3. Menu do Chrome &gt; <b>Adicionar a tela inicial</b>.</html>");
        dica.setFont(FONTE.deriveFont(11f));
        end.add(dica, BorderLayout.CENTER);
        JButton trocar = new JButton("Trocar codigo da nuvem");
        trocar.setFont(FONTE.deriveFont(11f));
        trocar.setToolTipText("Gera outro endereco da nuvem (o endereco antigo para de funcionar)");
        trocar.addActionListener(e -> trocarCodigo());
        end.add(trocar, BorderLayout.SOUTH);
        esq.add(end, BorderLayout.SOUTH);
        esq.setPreferredSize(new Dimension(330, 100));

        // ---- centro: log
        txtLog.setEditable(false);
        txtLog.setFont(new Font("Consolas", Font.PLAIN, 11));
        JScrollPane sp = new JScrollPane(txtLog);
        sp.setBorder(titulo("O que o agente esta fazendo"));

        JPanel meio = new JPanel(new BorderLayout(8, 0));
        meio.add(esq, BorderLayout.WEST);
        meio.add(sp, BorderLayout.CENTER);
        add(meio, BorderLayout.CENTER);

        // ---- rodape: configuracao
        JPanel cfg = new JPanel(new GridLayout(2, 1, 0, 0));
        cfg.setBorder(titulo("Configuracao"));
        JPanel c1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        spPorta.setEditor(new JSpinner.NumberEditor(spPorta, "#"));
        c1.add(new JLabel("Porta (Wi-Fi):"));
        c1.add(spPorta);
        c1.add(new JLabel("  Natureza que ja vem escolhida no celular:"));
        for (String[] n : VendaAgente.NATUREZAS) cbNatureza.addItem(n[0] + "/" + n[1] + " - " + n[3]);
        c1.add(cbNatureza);
        JPanel c2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        c2.add(chkIniciar);
        c2.add(chkPonte);
        c2.add(chkEmail);
        JButton salvar = new JButton("Salvar configuracao");
        salvar.addActionListener(e -> salvarConfig());
        c2.add(salvar);
        cfg.add(c1);
        cfg.add(c2);
        add(cfg, BorderLayout.SOUTH);

        AgenteConfig c = AgenteConfig.carregar();
        spPorta.setValue(c.porta);
        String[] nat = VendaAgente.natureza(c.cfopPadrao);
        for (int i = 0; i < VendaAgente.NATUREZAS.length; i++) if (VendaAgente.NATUREZAS[i] == nat) cbNatureza.setSelectedIndex(i);
        chkIniciar.setSelected(c.iniciarComSistema);
        chkPonte.setSelected(c.ponteNuvem);
        chkEmail.setSelected(c.enviarEmailPadrao);

        for (String l : AgenteVendas.historico()) txtLog.append(l + "\n");
        ouvinte = linha -> SwingUtilities.invokeLater(() -> {
            txtLog.append(linha + "\n");
            txtLog.setCaretPosition(txtLog.getDocument().getLength());
        });
        AgenteVendas.ouvir(ouvinte);

        atualizar();
        relogio = new Timer(3000, e -> situacaoPonte());
        relogio.start();
        setSize(1120, 640);
        setLocationRelativeTo(null);
    }

    public static TelaAgenteVendas abrir() {
        TelaAgenteVendas t = new TelaAgenteVendas();
        t.setVisible(true);
        return t;
    }

    private static void botao(JButton b) {
        b.setFont(FONTE_B);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setMargin(new Insets(6, 16, 6, 16));
        b.setPreferredSize(new Dimension(190, 30));
    }

    private void ligarDesligar() {
        if (AgenteVendas.rodando()) {
            if (JOptionPane.showConfirmDialog(this, "Parar o agente do Wi-Fi? Os celulares da rede da loja deixam de funcionar ate ligar de novo.",
                    "Agente", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            AgenteVendas.parar();
        } else {
            try {
                salvarConfigSilencioso();
                AgenteVendas.iniciar();
            } catch (java.net.BindException be) {
                JOptionPane.showMessageDialog(this, "A porta " + spPorta.getValue() + " ja esta em uso neste computador.\n"
                        + "Escolha outra porta e salve a configuracao.", "Agente", JOptionPane.ERROR_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Nao foi possivel iniciar o agente:\n" + ex.getMessage(), "Agente",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
        atualizar();
    }

    private void ligarDesligarPonte() {
        if (PonteNuvem.ligada()) {
            if (JOptionPane.showConfirmDialog(this, "Desligar a ponte pela nuvem? Os celulares fora da loja deixam de funcionar.",
                    "Agente", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            PonteNuvem.desligar();
        } else {
            try {
                salvarConfigSilencioso();
                PonteNuvem.ligar();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Nao foi possivel ligar a ponte:\n" + ex.getMessage(), "Agente",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
        atualizar();
    }

    private void trocarCodigo() {
        if (JOptionPane.showConfirmDialog(this, "Gerar outro endereco da nuvem?\n\nO endereco atual para de funcionar e os "
                + "celulares precisam ler o QR Code novo.", "Agente", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            PonteNuvem.trocarCodigo();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel trocar o codigo:\n" + ex.getMessage(), "Agente", JOptionPane.ERROR_MESSAGE);
        }
        atualizar();
    }

    private void atualizar() {
        boolean on = AgenteVendas.rodando();
        lblSituacao.setText(on ? "●  Wi-Fi da loja: LIGADO - porta " + AgenteVendas.porta() : "●  Wi-Fi da loja: DESLIGADO");
        lblSituacao.setForeground(on ? VERDE : VERMELHO);
        btnLigar.setText(on ? "Parar Wi-Fi" : "Iniciar Wi-Fi");
        btnLigar.setBackground(on ? VERMELHO : VERDE);
        btnPonte.setText(PonteNuvem.ligada() ? "Desligar nuvem" : "Ligar nuvem");
        btnPonte.setBackground(PonteNuvem.ligada() ? VERMELHO : VERDE);
        spPorta.setEnabled(!on);
        situacaoPonte();

        Object antes = cbEndereco.getSelectedItem();
        atualizandoEnderecos = true;
        cbEndereco.removeAllItems();
        if (PonteNuvem.ligada()) cbEndereco.addItem(PonteNuvem.endereco());
        if (on) {
            List<String> ends = AgenteVendas.enderecos();
            for (String e : ends) cbEndereco.addItem(e);
        }
        if (antes != null) cbEndereco.setSelectedItem(antes);
        atualizandoEnderecos = false;
        desenharQr();
    }

    private void situacaoPonte() {
        if (!PonteNuvem.ligada()) {
            lblPonte.setText("●  Nuvem (fora da loja): DESLIGADA");
            lblPonte.setForeground(VERMELHO);
        } else if (PonteNuvem.conectada()) {
            lblPonte.setText("●  Nuvem (fora da loja): CONECTADA");
            lblPonte.setForeground(VERDE);
        } else {
            lblPonte.setText("●  Nuvem: " + PonteNuvem.situacao());
            lblPonte.setForeground(LARANJA);
        }
    }

    private void desenharQr() {
        String url = (String) cbEndereco.getSelectedItem();
        if (url == null) {
            lblQr.setIcon(null);
            lblQr.setText("<html><center>Inicie o Wi-Fi ou<br>ligue a nuvem<br>para ver o QR Code</center></html>");
            return;
        }
        try {
            Map<EncodeHintType, Object> h = new EnumMap<>(EncodeHintType.class);
            h.put(EncodeHintType.MARGIN, 1);
            int lado = Math.min(lblQr.getWidth(), lblQr.getHeight()) - 8;
            if (lado < 100) lado = 160;          // ainda sem tamanho na tela
            lado = Math.min(lado, 200);
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, lado, lado, h);
            BufferedImage img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < m.getWidth(); x++)
                for (int y = 0; y < m.getHeight(); y++)
                    img.setRGB(x, y, m.get(x, y) ? 0x000000 : 0xFFFFFF);
            lblQr.setText(null);
            lblQr.setIcon(new ImageIcon(img));
        } catch (Throwable t) {
            lblQr.setIcon(null);
            lblQr.setText("<html><center>" + url + "</center></html>");
        }
    }

    private void salvarConfig() {
        try {
            salvarConfigSilencioso();
            JOptionPane.showMessageDialog(this, "Configuracao salva em " + AgenteConfig.arquivo()
                    + (AgenteVendas.rodando() ? "\n\nA porta nova vale depois de parar e iniciar o agente." : ""), "Agente",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar:\n" + ex.getMessage(), "Agente", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void salvarConfigSilencioso() throws Exception {
        AgenteConfig c = AgenteConfig.carregar();
        c.porta = (Integer) spPorta.getValue();
        int i = Math.max(0, cbNatureza.getSelectedIndex());
        c.cfopPadrao = VendaAgente.NATUREZAS[i][0];
        c.iniciarComSistema = chkIniciar.isSelected();
        c.ponteNuvem = chkPonte.isSelected();
        c.enviarEmailPadrao = chkEmail.isSelected();
        c.salvar();
    }

    private static TitledBorder titulo(String t) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), t,
                TitledBorder.LEFT, TitledBorder.TOP, FONTE_B, AZUL);
    }

    @Override public void dispose() {
        relogio.stop();
        AgenteVendas.pararDeOuvir(ouvinte);
        super.dispose();   // fechar a tela NAO para o agente nem a ponte
    }
}
