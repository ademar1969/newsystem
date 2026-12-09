package email;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Tela de envio de um documento por e-mail (aberta pelo botao "Enviar por e-mail" das telas). */
class DialogoEmail extends JDialog {

    private final EnvioEmail.Documento doc;
    private ConfigEmail cfg;

    private final JTextField txtPara = new JTextField(40);
    private final JTextField txtCopia = new JTextField(40);
    private final JTextField txtAssunto = new JTextField(40);
    private final JTextArea txtMensagem = new JTextArea(9, 50);
    private final DefaultListModel<File> mAnexos = new DefaultListModel<>();
    private final JList<File> lAnexos = new JList<>(mAnexos);
    private final JCheckBox chkGravar = new JCheckBox("Gravar este e-mail no cadastro do cliente");
    private final JLabel lblCliente = new JLabel(" ");
    private final JLabel lblStatus = new JLabel(" ");
    private final JButton btnEnviar = new JButton("Enviar");
    private String emailCadastro = "";

    DialogoEmail(Window dono, EnvioEmail.Documento doc) {
        super(dono, "Enviar por e-mail - " + doc.descricao, ModalityType.APPLICATION_MODAL);
        this.doc = doc;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        try {
            cfg = ConfigEmail.carregar();
        } catch (Exception e) {
            cfg = new ConfigEmail();
            lblStatus.setText("<html><div style='width:420px'>Não foi possível ler a configuração de e-mail: "
                    + esc(String.valueOf(e.getMessage())) + "</div></html>");
        }

        // ---- destinatario: cliente selecionado traz o e-mail; sem cliente fica livre para digitar
        if (!doc.idCliente.isEmpty()) {
            emailCadastro = EnvioEmail.emailDoCliente(doc.idCliente);
            String email = !doc.emailCliente.isEmpty() ? doc.emailCliente : emailCadastro;
            txtPara.setText(email);
            lblCliente.setText("<html>Cliente: <b>" + esc(doc.idCliente + " - " + doc.nomeCliente) + "</b>"
                    + (email.isEmpty() ? " &nbsp;<font color='#b46400'>(sem e-mail no cadastro: digite abaixo)</font>" : "") + "</html>");
        } else {
            txtPara.setText(doc.emailCliente);
            lblCliente.setText(doc.tipo == ConfigEmail.Tipo.RELATORIO && !cfg.emailContador.isEmpty()
                    ? "<html>Destinatário padrão: <b>contador</b> (Configuração de E-mail). Pode alterar.</html>"
                    : "<html>Sem cliente selecionado: digite o e-mail do destinatário.</html>");
            if (doc.tipo == ConfigEmail.Tipo.RELATORIO && txtPara.getText().isEmpty()) txtPara.setText(cfg.emailContador);
        }
        chkGravar.setVisible(!doc.idCliente.isEmpty());
        chkGravar.setSelected(!doc.idCliente.isEmpty() && emailCadastro.isEmpty());

        String[] modelo = cfg.modelo(doc.tipo);
        txtAssunto.setText(EnvioEmail.preencher(modelo[0], doc));
        txtMensagem.setText(EnvioEmail.preencher(modelo[1], doc));
        txtMensagem.setLineWrap(true);
        txtMensagem.setWrapStyleWord(true);
        for (File f : doc.anexos) mAnexos.addElement(f);
        lAnexos.setVisibleRowCount(4);
        lAnexos.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                File a = (File) v;
                setText(a.getName() + "   (" + Math.max(1, a.length() / 1024) + " KB)");
                setToolTipText(a.getAbsolutePath());
                return this;
            }
        });

        // ---- layout
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(10, 12, 4, 12));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int y = 0;
        c.gridx = 0; c.gridy = y; c.gridwidth = 2; form.add(lblCliente, c); y++;
        c.gridwidth = 1;
        linha(form, c, y++, "Para:", txtPara);
        c.gridx = 1; c.gridy = y++; form.add(chkGravar, c);
        linha(form, c, y++, "Cópia (opcional):", txtCopia);
        linha(form, c, y++, "Assunto:", txtAssunto);
        c.gridx = 0; c.gridy = y; c.anchor = GridBagConstraints.NORTHWEST; form.add(new JLabel("Mensagem:"), c);
        c.gridx = 1; c.fill = GridBagConstraints.BOTH; c.weightx = 1; c.weighty = 1;
        form.add(new JScrollPane(txtMensagem), c);
        c.fill = GridBagConstraints.NONE; c.weighty = 0; c.anchor = GridBagConstraints.WEST; y++;

        JPanel anexos = new JPanel(new BorderLayout(4, 4));
        anexos.setBorder(new TitledBorder("Anexos"));
        anexos.add(new JScrollPane(lAnexos), BorderLayout.CENTER);
        JPanel ba = new JPanel(new GridLayout(3, 1, 0, 4));
        JButton bAdd = new JButton("Adicionar...");
        JButton bRem = new JButton("Remover");
        JButton bVer = new JButton("Abrir");
        bAdd.addActionListener(e -> adicionarAnexo());
        bRem.addActionListener(e -> { for (File f : lAnexos.getSelectedValuesList()) mAnexos.removeElement(f); });
        bVer.addActionListener(e -> {
            File f = lAnexos.getSelectedValue();
            if (f != null) try { Desktop.getDesktop().open(f); } catch (Exception ex) { lblStatus.setText(ex.getMessage()); }
        });
        ba.add(bAdd);
        ba.add(bRem);
        ba.add(bVer);
        anexos.add(ba, BorderLayout.EAST);
        c.gridx = 0; c.gridy = y; c.gridwidth = 2; c.fill = GridBagConstraints.HORIZONTAL; form.add(anexos, c);

        btnEnviar.setBackground(new Color(0, 105, 120));
        btnEnviar.setForeground(Color.WHITE);
        btnEnviar.setFont(btnEnviar.getFont().deriveFont(Font.BOLD, 13f));
        btnEnviar.addActionListener(e -> enviar());
        JButton btnCancelar = new JButton("Cancelar");
        btnCancelar.addActionListener(e -> dispose());
        JButton btnConfig = new JButton("Configuração de e-mail...");
        btnConfig.addActionListener(e -> configurar());
        JPanel sul = new JPanel(new BorderLayout());
        sul.setBorder(new EmptyBorder(4, 12, 8, 12));
        lblStatus.setForeground(new Color(90, 90, 90));
        sul.add(lblStatus, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnConfig);
        bts.add(btnCancelar);
        bts.add(btnEnviar);
        sul.add(bts, BorderLayout.EAST);

        JPanel raiz = new JPanel(new BorderLayout());
        raiz.add(form, BorderLayout.CENTER);
        raiz.add(sul, BorderLayout.SOUTH);
        setContentPane(raiz);
        getRootPane().setDefaultButton(null);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        // largura fixa: textos longos (ex.: mensagens de erro) quebram linha em vez de alargar a janela
        setSize(new Dimension(Math.min(Math.max(getWidth(), 680), 820), getHeight()));
        setMinimumSize(new Dimension(640, getHeight()));
        setLocationRelativeTo(dono);
        if (!cfg.configurado()) {
            lblStatus.setText("<html><font color='#b41e1e'><b>E-mail do sistema não configurado.</b></font> Clique em \"Configuração de e-mail...\".</html>");
        }
        SwingUtilities.invokeLater(() -> (txtPara.getText().isEmpty() ? txtPara : txtMensagem).requestFocusInWindow());
    }

    private void linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent campo) {
        c.gridx = 0; c.gridy = y; c.fill = GridBagConstraints.NONE; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
        p.add(campo, c);
        c.fill = GridBagConstraints.NONE; c.weightx = 0;
    }

    private void adicionarAnexo() {
        JFileChooser fc = new JFileChooser();
        fc.setMultiSelectionEnabled(true);
        fc.setDialogTitle("Anexar arquivos");
        if (!mAnexos.isEmpty()) fc.setCurrentDirectory(mAnexos.get(0).getParentFile());
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            for (File f : fc.getSelectedFiles()) if (!mAnexos.contains(f)) mAnexos.addElement(f);
        }
    }

    private void configurar() {
        String admin = visao.AutorizacaoAdmin.solicitar(this, "Configuração de E-mail",
                "A configuração do e-mail do sistema precisa da senha de um administrador.");
        if (admin == null) return;
        TelaConfiguracaoEmail.abrir(this, admin);
        try {
            cfg = ConfigEmail.carregar();
            lblStatus.setText(cfg.configurado() ? "Configuração atualizada." : "E-mail do sistema ainda não configurado.");
        } catch (Exception e) {
            lblStatus.setText(e.getMessage());
        }
    }

    private void enviar() {
        String para = txtPara.getText().trim();
        List<String> dest = ServicoEmail.enderecos(para);
        if (dest.isEmpty()) { aviso("Informe o e-mail do destinatário."); txtPara.requestFocusInWindow(); return; }
        for (String d : dest) if (!ServicoEmail.emailValido(d)) { aviso("E-mail inválido: " + d); txtPara.requestFocusInWindow(); return; }
        if (!cfg.configurado()) { aviso("Configure o e-mail do sistema primeiro (botão \"Configuração de e-mail...\")."); return; }
        if (mAnexos.isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this, "Nenhum arquivo anexado. Enviar assim mesmo?", "E-mail",
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }
        final List<File> anexos = new ArrayList<>();
        for (int i = 0; i < mAnexos.size(); i++) anexos.add(mAnexos.get(i));
        final String copia = txtCopia.getText().trim(), assunto = txtAssunto.getText().trim(), corpo = txtMensagem.getText();
        final boolean gravar = chkGravar.isVisible() && chkGravar.isSelected() && dest.size() == 1
                && !dest.get(0).equalsIgnoreCase(emailCadastro);
        StringBuilder nomes = new StringBuilder();
        for (File f : anexos) nomes.append(nomes.length() == 0 ? "" : "; ").append(f.getName());

        btnEnviar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblStatus.setText("Enviando para " + para + "...");
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                ServicoEmail.enviar(cfg, para, copia, assunto, corpo, anexos);
                return null;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    get();
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    ConfigEmail.registrar(EnvioEmail.usuario(), doc.tipo, doc.descricao, doc.idCliente, para, assunto,
                            nomes.toString(), false, c.getMessage());
                    btnEnviar.setEnabled(true);
                    lblStatus.setText("Falha no envio.");
                    JOptionPane.showMessageDialog(DialogoEmail.this, ServicoEmail.explicar(c), "E-mail não enviado",
                            JOptionPane.ERROR_MESSAGE);
                    return;
                }
                ConfigEmail.registrar(EnvioEmail.usuario(), doc.tipo, doc.descricao, doc.idCliente, para, assunto,
                        nomes.toString(), true, null);
                String extra = "";
                if (gravar) {
                    try {
                        EnvioEmail.gravarEmailCliente(doc.idCliente, dest.get(0));
                        extra = "\nO e-mail foi gravado no cadastro do cliente.";
                    } catch (Exception e) {
                        extra = "\n(Não foi possível gravar o e-mail no cadastro: " + e.getMessage() + ")";
                    }
                }
                JOptionPane.showMessageDialog(DialogoEmail.this, "E-mail enviado para " + para + "." + extra, "E-mail",
                        JOptionPane.INFORMATION_MESSAGE);
                dispose();
            }
        }.execute();
    }

    private void aviso(String m) {
        JOptionPane.showMessageDialog(this, m, "E-mail", JOptionPane.WARNING_MESSAGE);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
