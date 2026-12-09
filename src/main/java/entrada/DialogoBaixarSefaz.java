package entrada;

import servico.CertificadoA1Service;
import servico.CertificadoSessao;

import java.awt.*;
import java.io.File;
import java.util.prefs.Preferences;
import javax.swing.*;

/**
 * Pede os dados para baixar a NF-e da SEFAZ: loja (matriz ou filial), ambiente, UF e chave.
 * 1.14.0: o certificado e a senha vêm do cadastro (emitente.properties / Cadastros > Empresas) da loja escolhida;
 * só são pedidos se não houver certificado cadastrado ou se ele não abrir (LojasEmpresa.certificado).
 * O ambiente, a UF e a última loja ficam lembrados.
 */
public class DialogoBaixarSefaz extends JDialog {

    private static final Preferences PREFS = Preferences.userNodeForPackage(DialogoBaixarSefaz.class);

    private final JComboBox<LojasEmpresa.Loja> cbLoja = new JComboBox<>();
    /** Loja de um certificado escolhido à mão (fora do cadastro). */
    private LojasEmpresa.Loja lojaManual;
    private final JComboBox<String> cbAmbiente = new JComboBox<>(new String[]{"Produção", "Homologação"});
    private final JTextField txtUF = new JTextField(3);
    private final JTextField txtChave = new JTextField(36);
    private final JCheckBox chkAuto = new JCheckBox("Incluir automaticamente se todos os itens estiverem vinculados (verdes)");
    private final JLabel lblCert = new JLabel(" ");

    private boolean confirmado;
    private String chave = "";
    private String cnpjLoja = "";
    private CertificadoA1Service certificado;

    public DialogoBaixarSefaz(Frame dono, String chaveInicial) {
        super(dono, "Baixar NF-e da SEFAZ", true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        String ultima = PREFS.get("lojaEntrada", "");
        for (LojasEmpresa.Loja l : LojasEmpresa.listar()) {
            cbLoja.addItem(l);
            if (l.cnpj.equals(ultima)) cbLoja.setSelectedItem(l);
        }
        cbLoja.addActionListener(e -> atualizarStatusCertificado());
        cbAmbiente.setSelectedIndex(PREFS.getInt("ambiente", 0));
        txtUF.setText(PREFS.get("uf", "35"));
        chkAuto.setSelected(PREFS.getBoolean("incluirAuto", true));
        String ch = chaveInicial == null ? "" : chaveInicial.replaceAll("[^0-9]", "");
        if (ch.length() == 44) txtChave.setText(ch);
        atualizarStatusCertificado();

        JButton btnCert = new JButton("Outro certificado...");
        btnCert.setToolTipText("Usar um certificado que não está no cadastro (a senha não é gravada)");
        btnCert.addActionListener(e -> escolherCertificado());

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        linha(form, c, 0, "Nota da loja (destinatário):", cbLoja, btnCert);
        c.gridx = 1; c.gridy = 1; c.gridwidth = 2;
        form.add(lblCert, c);
        c.gridy = 2;
        form.add(new JLabel("<html><small>O certificado e a senha vêm do cadastro da loja (Cadastros &gt; Empresas). "
                + "A nota de uma filial entra no mesmo estoque.</small></html>"), c);

        JPanel amb = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        amb.add(cbAmbiente);
        amb.add(new JLabel("     UF da loja (cód. IBGE, ex.: 35 = SP): "));
        amb.add(txtUF);
        linha(form, c, 3, "Ambiente:", amb, null);
        linha(form, c, 4, "Chave de acesso (44 dígitos):", txtChave, null);
        c.gridx = 1; c.gridy = 5; c.gridwidth = 2;
        form.add(new JLabel("<html><small>Dica: dá para ler a chave com o leitor de código de barras direto no DANFE.</small></html>"), c);
        c.gridy = 6;
        form.add(chkAuto, c);

        JButton btnBaixar = new JButton("Baixar");
        JButton btnCancelar = new JButton("Cancelar");
        btnBaixar.setFont(btnBaixar.getFont().deriveFont(Font.BOLD));
        btnBaixar.addActionListener(e -> confirmar());
        btnCancelar.addActionListener(e -> dispose());
        txtChave.addActionListener(e -> confirmar()); // Enter do leitor de código de barras
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bts.add(btnCancelar);
        bts.add(btnBaixar);
        getRootPane().setDefaultButton(btnBaixar);

        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(bts, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(dono);

        SwingUtilities.invokeLater(txtChave::requestFocusInWindow);
    }

    private static void linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent comp, JComponent extra) {
        c.gridx = 0; c.gridy = y; c.gridwidth = 1; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.weightx = 1; c.gridwidth = extra == null ? 2 : 1;
        p.add(comp, c);
        if (extra != null) {
            c.gridx = 2; c.weightx = 0; c.gridwidth = 1;
            p.add(extra, c);
        }
    }

    private void escolherCertificado() {
        CertificadoA1Service cert = LojasEmpresa.pedirCertificado(this, "Certificado fora do cadastro (a senha não é gravada).",
                PREFS.get("certificado", ""));
        if (cert == null) return;
        if (cert.getCnpjTitular().isEmpty()) {
            aviso("O certificado foi aberto, mas não é um e-CNPJ. A SEFAZ exige o certificado da empresa.");
            return;
        }
        LojasEmpresa.Loja l = null;
        for (int i = 0; i < cbLoja.getItemCount(); i++) {
            if (cbLoja.getItemAt(i).cnpj.equals(cert.getCnpjTitular())) l = cbLoja.getItemAt(i);
        }
        if (l == null) {
            l = new LojasEmpresa.Loja();
            l.cnpj = cert.getCnpjTitular();
            l.nome = cert.getNomeTitular();
            cbLoja.addItem(l);
        }
        lojaManual = l;
        cbLoja.setSelectedItem(l);
        atualizarStatusCertificado();
    }

    private boolean manualCarregado(LojasEmpresa.Loja l) {
        return l != null && l == lojaManual && CertificadoSessao.isCarregado()
                && l.cnpj.equals(CertificadoSessao.get().getCnpjTitular());
    }

    private void atualizarStatusCertificado() {
        LojasEmpresa.Loja l = (LojasEmpresa.Loja) cbLoja.getSelectedItem();
        if (l == null) {
            lblCert.setText("<html><font color='#b00000'>Nenhuma loja configurada: use \"Outro certificado...\" "
                    + "ou cadastre em Cadastros &gt; Empresas.</font></html>");
        } else if (manualCarregado(l)) {
            lblCert.setText("<html><font color='#008000'>Certificado carregado: " + CertificadoSessao.get().getNomeTitular()
                    + "</font></html>");
        } else if (l.temCertificado()) {
            lblCert.setText("<html><font color='#008000'>Certificado cadastrado: " + new File(l.certArquivo).getName()
                    + (l.certSenha.isEmpty() ? "</font> <font color='#b00000'>(sem senha: será pedida)</font>" : " (senha salva)</font>")
                    + "</html>");
        } else {
            lblCert.setText("<html><font color='#b05000'>Sem certificado próprio: usa o da matriz (mesma raiz do CNPJ) "
                    + "ou pede o arquivo.</font></html>");
        }
    }

    private void confirmar() {
        LojasEmpresa.Loja loja = (LojasEmpresa.Loja) cbLoja.getSelectedItem();
        String uf = txtUF.getText().trim();
        String ch = txtChave.getText().replaceAll("[^0-9]", "");

        if (loja == null) { aviso("Escolha a loja (ou use \"Outro certificado...\")."); return; }
        if (!uf.matches("\\d{2}")) { aviso("Informe o código IBGE da UF da loja (2 dígitos)."); return; }
        if (ch.length() != 44) { aviso("A chave de acesso deve ter 44 dígitos."); return; }
        if (!digitoVerificadorOk(ch)) { aviso("Chave de acesso inválida (dígito verificador não confere). Confira a digitação."); return; }

        CertificadoA1Service cert = manualCarregado(loja) ? CertificadoSessao.get() : LojasEmpresa.certificado(this, loja);
        if (cert == null) return;
        if (cert.getCnpjTitular().isEmpty()) {
            aviso("O certificado foi aberto, mas o CNPJ não foi identificado. A SEFAZ exige um e-CNPJ.");
            return;
        }
        if (!CertificadoSessao.raizCnpj(cert.getCnpjTitular()).equals(CertificadoSessao.raizCnpj(loja.cnpj))) {
            aviso("O certificado é do CNPJ " + cert.getCnpjTitular() + " e não pode baixar notas da loja " + loja.cnpj
                    + ".\nCadastre o certificado desta loja em Cadastros > Empresas.");
            return;
        }
        certificado = cert;
        cnpjLoja = loja.cnpj;

        PREFS.put("lojaEntrada", loja.cnpj);
        PREFS.putInt("ambiente", cbAmbiente.getSelectedIndex());
        PREFS.put("uf", uf);
        PREFS.putBoolean("incluirAuto", chkAuto.isSelected());

        chave = ch;
        confirmado = true;
        dispose();
    }

    /** Módulo 11 com pesos 2..9 da direita para a esquerda, sobre os 43 primeiros dígitos. */
    static boolean digitoVerificadorOk(String chave) {
        int soma = 0, peso = 2;
        for (int i = 42; i >= 0; i--) {
            soma += (chave.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        int dv = resto < 2 ? 0 : 11 - resto;
        return dv == chave.charAt(43) - '0';
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Baixar da SEFAZ", JOptionPane.WARNING_MESSAGE);
    }

    public boolean isConfirmado() { return confirmado; }
    public String getChave() { return chave; }
    public boolean isProducao() { return cbAmbiente.getSelectedIndex() == 0; }
    public String getUF() { return txtUF.getText().trim(); }
    public boolean isIncluirAutomatico() { return chkAuto.isSelected(); }
    public CertificadoA1Service getCertificado() { return certificado; }
    /** CNPJ da loja (matriz ou filial) destinatária da nota: é o interessado na consulta e o autor da Ciência. */
    public String getCnpjLoja() { return cnpjLoja; }
}
