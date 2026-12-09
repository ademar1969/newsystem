package visao;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;

/**
 * 1.28.0: Cadastro da Empresa > "Logo, telefones, redes e PIX dos documentos".
 * O que entra no comeco da Ordem de Entrega / Pedido e do Orcamento: logo, linhas abaixo do nome
 * (telefones, WhatsApp, Instagram, site...) e o quadro do PIX com QR Code.
 */
public final class DialogoDadosDocumento extends JDialog {

    private final String usuario;
    private final DadosDocumento d;
    private byte[] logoNovo;
    private boolean logoMudou;

    private final JLabel lblLogo = new JLabel("", SwingConstants.CENTER);
    private final JTextArea txtLinhas = new JTextArea(6, 46);
    private final JCheckBox chkPix = new JCheckBox("Mostrar o PIX com QR Code nos documentos");
    private final JTextField txtChave = new JTextField(30);
    private final JTextField txtNome = new JTextField(20);
    private final JTextField txtCidade = new JTextField(14);
    private final JTextField txtTexto = new JTextField(40);
    private final JCheckBox chkValor = new JCheckBox("QR Code ja com o valor do documento (o cliente so confirma)", true);

    public static void abrir(Component pai, String usuario) {
        Window w = pai instanceof Window ? (Window) pai : (pai == null ? null : SwingUtilities.getWindowAncestor(pai));
        new DialogoDadosDocumento(w, usuario).setVisible(true);
    }

    private DialogoDadosDocumento(Window dono, String usuario) {
        super(dono, "Logo, telefones, redes sociais e PIX dos documentos", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario;
        this.d = DadosDocumento.atual();
        montar();
        preencher();
        pack();
        setMinimumSize(new Dimension(760, getHeight()));
        setLocationRelativeTo(dono);
    }

    private void montar() {
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));
        JPanel centro = new JPanel();
        centro.setLayout(new BoxLayout(centro, BoxLayout.Y_AXIS));

        // ---- logo
        JPanel pLogo = new JPanel(new BorderLayout(10, 0));
        pLogo.setBorder(new TitledBorder("Logo (vai no comeco do Pedido / Ordem de Entrega e do Orcamento)"));
        lblLogo.setPreferredSize(new Dimension(200, 90));
        lblLogo.setBorder(BorderFactory.createLineBorder(new Color(200, 208, 218)));
        JPanel bl = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        JButton btnEscolher = new JButton("Escolher imagem...");
        JButton btnTirar = new JButton("Usar o logo do DANFE");
        bl.add(btnEscolher);
        bl.add(btnTirar);
        JLabel dicaLogo = new JLabel("<html>PNG ou JPG. Sem imagem aqui, usa o mesmo logo do DANFE (Configuração Fiscal).</html>");
        dicaLogo.setForeground(Color.DARK_GRAY);
        JPanel dir = new JPanel(new BorderLayout());
        dir.add(bl, BorderLayout.NORTH);
        dir.add(dicaLogo, BorderLayout.CENTER);
        pLogo.add(lblLogo, BorderLayout.WEST);
        pLogo.add(dir, BorderLayout.CENTER);
        centro.add(pLogo);

        // ---- linhas abaixo do nome
        JPanel pLinhas = new JPanel(new BorderLayout(4, 4));
        pLinhas.setBorder(new TitledBorder("Informações abaixo do nome da empresa (uma por linha)"));
        txtLinhas.setFont(new Font("SansSerif", Font.PLAIN, 13));
        txtLinhas.setLineWrap(false);
        pLinhas.add(new JScrollPane(txtLinhas), BorderLayout.CENTER);
        JLabel ex = new JLabel("<html>Ex.: <b>WhatsApp (19) 99999-0000</b>  |  <b>Fone (19) 3333-0000 / (19) 3333-1111</b>  |  "
                + "<b>Instagram @minhaloja</b>  |  <b>www.minhaloja.com.br</b><br>Até 6 linhas aparecem no documento.</html>");
        ex.setForeground(Color.DARK_GRAY);
        pLinhas.add(ex, BorderLayout.SOUTH);
        centro.add(pLinhas);

        // ---- PIX
        JPanel pPix = new JPanel(new GridBagLayout());
        pPix.setBorder(new TitledBorder("PIX (letra grande e QR Code para pagamento)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 6, 3, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2; chkPix.setFont(chkPix.getFont().deriveFont(Font.BOLD)); pPix.add(chkPix, g);
        g.gridwidth = 1;
        g.gridy = 1; pPix.add(new JLabel("Chave PIX:"), g); g.gridx = 1; pPix.add(txtChave, g);
        g.gridx = 0; g.gridy = 2; pPix.add(new JLabel("Nome do recebedor:"), g); g.gridx = 1; pPix.add(txtNome, g);
        g.gridx = 0; g.gridy = 3; pPix.add(new JLabel("Cidade:"), g); g.gridx = 1; pPix.add(txtCidade, g);
        g.gridx = 0; g.gridy = 4; pPix.add(new JLabel("Frase (opcional):"), g); g.gridx = 1; pPix.add(txtTexto, g);
        g.gridx = 0; g.gridy = 5; g.gridwidth = 2; pPix.add(chkValor, g);
        txtChave.setToolTipText("CNPJ, CPF, e-mail, telefone (+5519...) ou chave aleatoria, exatamente como no banco");
        txtNome.setToolTipText("Ate 25 letras, como aparece no banco (sem acento)");
        txtCidade.setToolTipText("Ate 15 letras (ex.: CAMPINAS)");
        txtTexto.setToolTipText("Ex.: Envie o comprovante pelo WhatsApp (19) 99999-0000");
        centro.add(pPix);

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnTeste = new JButton("Ver um exemplo (PDF)");
        JButton btnSalvar = new JButton("Salvar");
        JButton btnFechar = new JButton("Fechar");
        btnSalvar.setFont(btnSalvar.getFont().deriveFont(Font.BOLD));
        botoes.add(btnTeste);
        botoes.add(btnSalvar);
        botoes.add(btnFechar);

        raiz.add(centro, BorderLayout.CENTER);
        raiz.add(botoes, BorderLayout.SOUTH);
        setContentPane(raiz);

        btnEscolher.addActionListener(e -> escolherLogo());
        btnTirar.addActionListener(e -> { logoNovo = null; logoMudou = true; mostrarLogo(); });
        chkPix.addActionListener(e -> habilitarPix());
        btnSalvar.addActionListener(e -> { if (gravar()) { JOptionPane.showMessageDialog(this, "Dados dos documentos gravados."); } });
        btnTeste.addActionListener(e -> exemplo());
        btnFechar.addActionListener(e -> dispose());
    }

    private void preencher() {
        txtLinhas.setText(d.linhas);
        chkPix.setSelected(d.pixMostrar);
        txtChave.setText(d.pixChave);
        txtNome.setText(d.pixNome);
        txtCidade.setText(d.pixCidade);
        txtTexto.setText(d.pixTexto);
        chkValor.setSelected(d.pixComValor);
        logoNovo = d.logo;
        mostrarLogo();
        habilitarPix();
    }

    private void habilitarPix() {
        boolean on = chkPix.isSelected();
        for (JComponent c : new JComponent[]{txtChave, txtNome, txtCidade, txtTexto, chkValor}) c.setEnabled(on);
    }

    private void mostrarLogo() {
        BufferedImage img = null;
        try {
            if (logoNovo != null && logoNovo.length > 0) img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(logoNovo));
        } catch (Exception ignored) { }
        String origem = img != null ? "" : " (logo do DANFE)";
        if (img == null) img = LogoSistema.imagem();
        if (img == null) { lblLogo.setIcon(null); lblLogo.setText("sem logo"); return; }
        float esc = Math.min(190f / img.getWidth(), 80f / img.getHeight());
        Image r = img.getScaledInstance(Math.max(1, Math.round(img.getWidth() * esc)), Math.max(1, Math.round(img.getHeight() * esc)), Image.SCALE_SMOOTH);
        lblLogo.setIcon(new ImageIcon(r));
        lblLogo.setText(origem);
        lblLogo.setHorizontalTextPosition(SwingConstants.CENTER);
        lblLogo.setVerticalTextPosition(SwingConstants.BOTTOM);
    }

    private void escolherLogo() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Imagens (PNG, JPG)", "png", "jpg", "jpeg"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            BufferedImage img = javax.imageio.ImageIO.read(f);
            if (img == null) throw new IllegalArgumentException("Arquivo nao e uma imagem PNG/JPG.");
            // guarda no maximo 600 px de largura (o PDF nao precisa de mais)
            if (img.getWidth() > 600) {
                int h = Math.max(1, Math.round(img.getHeight() * 600f / img.getWidth()));
                BufferedImage r = new BufferedImage(600, h, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g2 = r.createGraphics();
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.drawImage(img, 0, 0, 600, h, null);
                g2.dispose();
                img = r;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            logoNovo = out.toByteArray();
            logoMudou = true;
            mostrarLogo();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel ler a imagem:\n" + ex.getMessage(), "Logo", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void lerTela() {
        d.linhas = txtLinhas.getText();
        d.pixMostrar = chkPix.isSelected();
        d.pixChave = txtChave.getText().trim();
        d.pixNome = txtNome.getText().trim();
        d.pixCidade = txtCidade.getText().trim();
        d.pixTexto = txtTexto.getText().trim();
        d.pixComValor = chkValor.isSelected();
        if (logoMudou) d.logo = logoNovo;
    }

    private boolean gravar() {
        lerTela();
        try {
            d.salvar(usuario);
            return true;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Dados dos documentos", JOptionPane.WARNING_MESSAGE);
            return false;
        }
    }

    /** Grava e abre uma Ordem de Entrega de exemplo com o ultimo pedido (ou um orcamento ficticio). */
    private void exemplo() {
        if (!gravar()) return;
        try {
            File arq = File.createTempFile("exemplo-documento-", ".pdf");
            orcamento.Orcamento o = new orcamento.Orcamento();
            o.id = 0;
            o.data = new java.sql.Timestamp(System.currentTimeMillis());
            o.validade = new java.util.Date(System.currentTimeMillis() + 7L * 86_400_000L);
            o.clienteNome = "CLIENTE DE EXEMPLO";
            o.usuario = usuario == null ? "" : usuario;
            orcamento.Orcamento.Item it = new orcamento.Orcamento.Item();
            it.descricao = "PRODUTO DE EXEMPLO";
            it.unidade = "UN";
            it.quantidade = 2;
            it.precoUnitario = 10.5;
            o.itens.add(it);
            orcamento.OrcamentoPdf.gerar(o, orcamento.OrcamentoPdf.carregarEmpresa(), arq);
            Desktop.getDesktop().open(arq);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel gerar o exemplo:\n" + ex.getMessage(), "Exemplo", JOptionPane.WARNING_MESSAGE);
        }
    }
}
