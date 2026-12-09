package termica;

import termica.conexao.SerialConexao;
import termica.conexao.SpoolerConexao;
import termica.conexao.UsbConexao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Configuracao da impressora termica (Epson, Elgin i9, Bematech, Tanca, generica ESC/POS)
 * com os testes do programa TesteImpressora. Grava em config/impressora.properties.
 */
public class TelaConfiguracaoTermica extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final String FONTE = "Segoe UI";
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color CINZA = new Color(84, 98, 116);

    private static final String[] MODOS = {"SPOOLER", "USB", "REDE", "SERIAL"};
    private static final String[] MODOS_TXT = {
            "Fila do Windows em modo RAW (bytes direto, o driver não desenha)",
            "USB direto (sem Windows / driver; requer WinUSB via Zadig)",
            "Rede - placa Ethernet/Wi-Fi da impressora (porta 9100)",
            "Serial / COM (inclusive USB-Serial virtual)"};

    private final JComboBox<String> cbModo = new JComboBox<>(MODOS_TXT);
    private final JComboBox<String> cbMarca = new JComboBox<>();
    private final CardLayout cartoes = new CardLayout();
    private final JPanel painelModo = new JPanel(cartoes);
    // spooler
    private final JComboBox<String> cbImpressora = new JComboBox<>();
    // usb
    private final JTextField txtVid = new JTextField(6);
    private final JTextField txtPid = new JTextField(6);
    // rede
    private final JTextField txtIp = new JTextField(14);
    private final JTextField txtPortaIp = new JTextField(6);
    // serial
    private final JComboBox<String> cbSerial = new JComboBox<>();
    private final JComboBox<String> cbBaud = new JComboBox<>(new String[]{"9600", "19200", "38400", "57600", "115200"});
    // papel / texto
    private final JComboBox<String> cbColunas = new JComboBox<>(new String[]{"48 - bobina 80 mm", "42 - bobina 80 mm (Epson 42 col.)",
            "32 - bobina 58 mm", "64 - bobina 80 mm com fonte B"});
    private final JCheckBox chkFonteB = new JCheckBox("Fonte B (menor)");
    private final JSpinner spCodePage = new JSpinner(new SpinnerNumberModel(3, 0, 255, 1));
    private final JComboBox<String> cbCharset = new JComboBox<>(new String[]{"Cp860", "Cp850", "windows-1252", "Cp437", "ISO-8859-1"});
    private final JComboBox<String> cbQrModo = new JComboBox<>(new String[]{"NATIVO", "IMAGEM"});
    private final JSpinner spQrTam = new JSpinner(new SpinnerNumberModel(6, 1, 400, 1));
    private final JComboBox<String> cbCorte = new JComboBox<>(new String[]{"GSV", "ESCM"});
    private final JCheckBox chkAtiva = new JCheckBox("Usar esta impressora no sistema (cupom NFC-e e botões \"Térmica direta\")");
    private final JLabel lblStatus = new JLabel(" ");

    private TelaConfiguracaoTermica(Window pai) {
        super(pai, "Configuração da impressora térmica", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        for (Marca m : Marca.values()) cbMarca.addItem(m.nome);
        cbColunas.setEditable(true);
        cbImpressora.setEditable(true);
        cbSerial.setEditable(true);
        cbBaud.setEditable(true);

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(12, 14, 10, 14));
        JLabel titulo = new JLabel("<html><span style='font-size:14pt;color:#184c78'><b>Impressora térmica (ESC/POS)</b></span><br>"
                + "Epson, Elgin i9, Bematech, Tanca e compatíveis. A impressão vai direto para a impressora, "
                + "sem o desenho da impressora do Windows.</html>");
        titulo.setFont(new Font(FONTE, Font.PLAIN, 12));
        raiz.add(titulo, BorderLayout.NORTH);

        JPanel corpo = new JPanel();
        corpo.setLayout(new BoxLayout(corpo, BoxLayout.Y_AXIS));
        corpo.add(secaoConexao());
        corpo.add(Box.createVerticalStrut(6));
        corpo.add(secaoPapel());
        corpo.add(Box.createVerticalStrut(6));
        corpo.add(secaoTestes());
        raiz.add(corpo, BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout(8, 4));
        rodape.add(chkAtiva, BorderLayout.NORTH);
        lblStatus.setFont(new Font(FONTE, Font.PLAIN, 12));
        rodape.add(lblStatus, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnSalvar = new JButton("Salvar");
        btnSalvar.setFont(new Font(FONTE, Font.BOLD, 12));
        JButton btnFechar = new JButton("Fechar");
        bts.add(btnSalvar);
        bts.add(btnFechar);
        rodape.add(bts, BorderLayout.EAST);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnSalvar.addActionListener(e -> salvar());
        btnFechar.addActionListener(e -> dispose());
        cbModo.addActionListener(e -> cartoes.show(painelModo, MODOS[cbModo.getSelectedIndex()]));
        cbMarca.addActionListener(e -> {
            Marca m = Marca.values()[cbMarca.getSelectedIndex()];
            spCodePage.setValue(m.codePagePadrao);
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        carregar(ConfigTermica.carregar());
        setContentPane(raiz);
        pack();
        setLocationRelativeTo(pai);
    }

    // ------------------------------------------------------------------ montagem

    private JPanel secaoConexao() {
        JPanel p = secao("1. Conexão");
        GridBagConstraints g = gbc();
        campo(p, g, 0, "Marca", cbMarca);
        campo(p, g, 1, "Como enviar", cbModo);

        JButton btnListarWin = new JButton("Atualizar lista");
        btnListarWin.addActionListener(e -> listarWindows());
        painelModo.add(linha(rot("Impressora do Windows:"), cbImpressora, btnListarWin), "SPOOLER");

        JButton btnListarUsb = new JButton("Escolher dispositivo USB...");
        btnListarUsb.addActionListener(e -> escolherUsb());
        JPanel usb = new JPanel(new BorderLayout(0, 2));
        usb.add(linha(rot("VID (hex):"), txtVid, rot("  PID (hex):"), txtPid, btnListarUsb), BorderLayout.NORTH);
        JLabel dicaUsb = rot("<html>No Windows, instale uma vez o driver <b>WinUSB</b> para a impressora com o programa Zadig. "
                + "PID vazio = qualquer modelo do fabricante.</html>");
        dicaUsb.setForeground(CINZA);
        usb.add(dicaUsb, BorderLayout.CENTER);
        painelModo.add(usb, "USB");

        painelModo.add(linha(rot("IP:"), txtIp, rot("  Porta:"), txtPortaIp), "REDE");

        JButton btnListarCom = new JButton("Atualizar portas");
        btnListarCom.addActionListener(e -> listarSerial());
        painelModo.add(linha(rot("Porta:"), cbSerial, rot("  Velocidade:"), cbBaud, btnListarCom), "SERIAL");

        g.gridx = 1; g.gridy = 2; g.gridwidth = 1; g.weightx = 1;
        p.add(painelModo, g);
        return p;
    }

    private JPanel secaoPapel() {
        JPanel p = secao("2. Papel, acentos e QR Code");
        GridBagConstraints g = gbc();
        campo(p, g, 0, "Colunas", linha(cbColunas, chkFonteB));
        campo(p, g, 1, "Code page (ESC t n)", linha(spCodePage, rot("  Charset:"), cbCharset,
                rot("  (se os acentos saírem errados, use o Teste de acentuação)")));
        campo(p, g, 2, "QR Code", linha(cbQrModo, rot("  Tamanho:"), spQrTam,
                rot("  (NATIVO: módulo 1 a 16 | IMAGEM: largura em pixels, ex.: 250)")));
        campo(p, g, 3, "Corte do papel", linha(cbCorte, rot("  (GSV = GS V 66 0  |  ESCM = ESC m)")));
        return p;
    }

    private JPanel secaoTestes() {
        JPanel p = secao("3. Testes (usam os valores da tela, mesmo sem salvar)");
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        bts.add(botaoTeste("Teste simples", () -> CupomTeste.simples(lerTela())));
        bts.add(botaoTeste("Cupom NFC-e com QR", () -> CupomTeste.nfce(lerTela())));
        bts.add(botaoTeste("Só QR Code", () -> CupomTeste.soQr(lerTela())));
        bts.add(botaoTeste("Teste de acentuação (0 a 20)", () -> CupomTeste.acentuacao(lerTela(), 0, 20)));
        bts.add(botaoTeste("Abrir gaveta", CupomTeste::gaveta));
        p.setLayout(new BorderLayout());
        p.add(bts, BorderLayout.CENTER);
        return p;
    }

    private JButton botaoTeste(String texto, Callable<byte[]> gerar) {
        JButton b = new JButton(texto);
        b.addActionListener(e -> testar(texto, gerar));
        return b;
    }

    private static JPanel secao(String titulo) {
        JPanel p = new JPanel(new GridBagLayout());
        TitledBorder tb = BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), titulo);
        tb.setTitleFont(new Font(FONTE, Font.BOLD, 13));
        tb.setTitleColor(AZUL);
        p.setBorder(BorderFactory.createCompoundBorder(tb, new EmptyBorder(4, 6, 6, 6)));
        return p;
    }

    private static GridBagConstraints gbc() {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        return g;
    }

    private static void campo(JPanel p, GridBagConstraints g, int y, String rotulo, JComponent comp) {
        g.gridx = 0; g.gridy = y; g.weightx = 0; g.gridwidth = 1;
        p.add(rot(rotulo + ":"), g);
        g.gridx = 1; g.weightx = 1;
        p.add(comp, g);
    }

    private static JPanel linha(JComponent... comps) {
        JPanel l = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JComponent c : comps) l.add(c);
        return l;
    }

    private static JLabel rot(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font(FONTE, Font.PLAIN, 12));
        return l;
    }

    // ------------------------------------------------------------------ dados

    private void carregar(ConfigTermica c) {
        int iModo = 0;
        for (int i = 0; i < MODOS.length; i++) if (MODOS[i].equalsIgnoreCase(c.modo)) iModo = i;
        cbModo.setSelectedIndex(iModo);
        cartoes.show(painelModo, MODOS[iModo]);
        cbMarca.setSelectedIndex(Marca.de(c.marca).ordinal());
        listarWindows();
        cbImpressora.setSelectedItem(c.impressora);
        txtVid.setText(c.usbVid);
        txtPid.setText(c.usbPid);
        txtIp.setText(c.ip);
        txtPortaIp.setText(String.valueOf(c.portaIp));
        listarSerial();
        cbSerial.setSelectedItem(c.serial);
        cbBaud.setSelectedItem(String.valueOf(c.baud));
        String col = String.valueOf(c.colunas);
        cbColunas.setSelectedItem(col);
        for (int i = 0; i < cbColunas.getItemCount(); i++) if (cbColunas.getItemAt(i).startsWith(col + " ")) cbColunas.setSelectedIndex(i);
        chkFonteB.setSelected(c.fonteB);
        spCodePage.setValue(c.codePage);
        cbCharset.setSelectedItem(c.charset);
        cbQrModo.setSelectedItem(c.qrModo.toUpperCase());
        spQrTam.setValue(c.qrTamanho);
        cbCorte.setSelectedItem(c.corte.toUpperCase());
        chkAtiva.setSelected(!ConfigTermica.existe() || c.ativa);
    }

    /** Valores da tela (sem salvar). */
    private ConfigTermica lerTela() {
        ConfigTermica c = new ConfigTermica();
        c.modo = MODOS[cbModo.getSelectedIndex()];
        c.marca = Marca.values()[cbMarca.getSelectedIndex()].name();
        c.impressora = texto(cbImpressora.getEditor().getItem());
        c.usbVid = txtVid.getText().trim().toUpperCase();
        c.usbPid = txtPid.getText().trim().toUpperCase();
        c.ip = txtIp.getText().trim();
        c.portaIp = inteiro(txtPortaIp.getText(), 9100);
        String serial = texto(cbSerial.getEditor().getItem());
        c.serial = serial.contains(" - ") ? serial.substring(0, serial.indexOf(" - ")).trim() : serial;
        c.baud = inteiro(texto(cbBaud.getEditor().getItem()), 115200);
        c.colunas = inteiro(texto(cbColunas.getEditor().getItem()).split(" ")[0], 48);
        c.fonteB = chkFonteB.isSelected();
        c.codePage = (Integer) spCodePage.getValue();
        c.charset = texto(cbCharset.getSelectedItem());
        c.qrModo = texto(cbQrModo.getSelectedItem());
        c.qrTamanho = (Integer) spQrTam.getValue();
        c.corte = texto(cbCorte.getSelectedItem());
        c.ativa = chkAtiva.isSelected();
        return c;
    }

    private String validar(ConfigTermica c) {
        switch (c.modo) {
            case "SPOOLER": return c.impressora.isEmpty() ? "Escolha a impressora do Windows." : null;
            case "USB":
                if (!c.usbVid.matches("[0-9A-F]{1,4}")) return "Informe o VID USB em hexadecimal (ex.: 04B8). Use \"Escolher dispositivo USB\".";
                if (!c.usbPid.isEmpty() && !c.usbPid.matches("[0-9A-F]{1,4}")) return "O PID USB deve ser hexadecimal (ex.: 0E15) ou vazio.";
                return null;
            case "REDE": return c.ip.isEmpty() ? "Informe o IP da impressora." : null;
            default: return c.serial.isEmpty() ? "Informe a porta serial (ex.: COM3)." : null;
        }
    }

    private void salvar() {
        ConfigTermica c = lerTela();
        String erro = validar(c);
        if (erro != null) { status(erro, VERMELHO); return; }
        try {
            c.salvar();
            status("Configuração salva em " + ConfigTermica.ARQUIVO.toAbsolutePath(), VERDE);
        } catch (Exception e) {
            status("Não foi possível salvar: " + e.getMessage(), VERMELHO);
        }
    }

    private void testar(String nome, Callable<byte[]> gerar) {
        ConfigTermica c = lerTela();
        String erro = validar(c);
        if (erro != null) { status(erro, VERMELHO); return; }
        status("Enviando \"" + nome + "\"...", CINZA);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Integer, Void>() {
            @Override protected Integer doInBackground() throws Exception {
                byte[] dados = gerar.call();
                ImpressoraTermica.enviar(c, dados);
                return dados.length;
            }

            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    int n = get();
                    status("OK - \"" + nome + "\" enviado (" + n + " bytes). Confira a impressão.", VERDE);
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    if (t instanceof NoClassDefFoundError) t = new IllegalStateException(
                            "biblioteca ausente (" + t.getMessage() + "): gere o sistema com o pom.xml atualizado");
                    status("ERRO: " + t.getMessage(), VERMELHO);
                }
            }
        }.execute();
    }

    private void listarWindows() {
        Object atual = cbImpressora.getEditor().getItem();
        cbImpressora.removeAllItems();
        try {
            for (String s : SpoolerConexao.listar()) cbImpressora.addItem(s);
        } catch (Throwable t) {
            status("Não foi possível listar as impressoras do Windows: " + t.getMessage(), VERMELHO);
        }
        if (atual != null && !texto(atual).isEmpty()) cbImpressora.setSelectedItem(atual);
    }

    private void listarSerial() {
        Object atual = cbSerial.getEditor().getItem();
        cbSerial.removeAllItems();
        try {
            for (String s : SerialConexao.listar()) cbSerial.addItem(s);
        } catch (Throwable t) {
            // biblioteca serial ausente: deixa digitar a porta
        }
        if (atual != null && !texto(atual).isEmpty()) cbSerial.setSelectedItem(atual);
    }

    private void escolherUsb() {
        List<UsbConexao.Info> lista;
        try {
            lista = UsbConexao.listar();
        } catch (Throwable t) {
            status("Não foi possível listar o USB: " + t.getMessage(), VERMELHO);
            return;
        }
        if (lista.isEmpty()) { status("Nenhum dispositivo USB encontrado.", VERMELHO); return; }
        String[] opcoes = new String[lista.size()];
        int sugerido = 0;
        for (int i = 0; i < lista.size(); i++) {
            UsbConexao.Info u = lista.get(i);
            opcoes[i] = (u.impressora ? "* " : "   ") + u.vid + ":" + u.pid + "  " + u.descricao;
            if (u.impressora && sugerido == 0) sugerido = i;
        }
        Object esc = JOptionPane.showInputDialog(this, "Dispositivos USB (* = interface de impressora):", "USB",
                JOptionPane.PLAIN_MESSAGE, null, opcoes, opcoes[sugerido]);
        if (esc == null) return;
        UsbConexao.Info u = lista.get(java.util.Arrays.asList(opcoes).indexOf(esc));
        txtVid.setText(u.vid);
        txtPid.setText(u.pid);
    }

    private void status(String msg, Color cor) {
        lblStatus.setText("<html>" + msg.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</html>");
        lblStatus.setForeground(cor);
    }

    private static String texto(Object o) { return o == null ? "" : o.toString().trim(); }

    private static int inteiro(String s, int padrao) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return padrao; }
    }

    /** Abre a configuracao (modal). */
    public static void abrir(Component pai) {
        Window janela = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        new TelaConfiguracaoTermica(janela).setVisible(true);
    }

    /** Para testar a tela sozinha. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> { abrir(null); System.exit(0); });
    }
}
