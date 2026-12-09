package entrada;

import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Mostra os dados do fornecedor (vindos do XML) para conferir/editar e cadastrar. */
public class DialogoFornecedor extends JDialog {

    private final JTextField txtCnpj = new JTextField(18);
    private final JTextField txtRazao = new JTextField(40);
    private final JTextField txtFantasia = new JTextField(40);
    private final JTextField txtIe = new JTextField(18);
    private final JTextField txtEndereco = new JTextField(40);
    private final JTextField txtNumero = new JTextField(8);
    private final JTextField txtComplemento = new JTextField(20);
    private final JTextField txtBairro = new JTextField(25);
    private final JTextField txtCidade = new JTextField(25);
    private final JTextField txtCodMun = new JTextField(8);
    private final JTextField txtUf = new JTextField(3);
    private final JTextField txtCep = new JTextField(10);
    private final JTextField txtTelefone = new JTextField(15);
    private final JTextField txtEmail = new JTextField(30);

    private final FornecedorRepository repo;
    private final DadosFornecedor dados;
    private boolean cadastrado;

    public DialogoFornecedor(Frame dono, FornecedorRepository repo, DadosFornecedor dados) {
        super(dono, "Cadastrar fornecedor", true);
        this.repo = repo;
        this.dados = dados;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        txtCnpj.setText(FornecedorRepository.formatarDocumento(dados.cnpj.replaceAll("[^0-9]", "")));
        txtRazao.setText(dados.razaoSocial);
        txtFantasia.setText(dados.fantasia);
        txtIe.setText(dados.ie);
        txtEndereco.setText(dados.endereco);
        txtNumero.setText(dados.numero);
        txtComplemento.setText(dados.complemento);
        txtBairro.setText(dados.bairro);
        txtCidade.setText(dados.cidade);
        txtCodMun.setText(dados.codMunicipio);
        txtUf.setText(dados.uf);
        txtCep.setText(dados.cep);
        txtTelefone.setText(dados.telefone);
        txtEmail.setText(dados.email);

        JPanel f = new JPanel(new GridBagLayout());
        f.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        // CNPJ + botão que consulta a Receita e preenche a ficha (módulo independente: pacote consulta)
        JButton btnReceita = consulta.DialogoConsultaCnpj.criarBotao();
        btnReceita.addActionListener(e -> consultarReceita());
        JPanel cnpjBusca = new JPanel(new BorderLayout(4, 0));
        cnpjBusca.add(txtCnpj, BorderLayout.CENTER);
        cnpjBusca.add(btnReceita, BorderLayout.EAST);

        int y = 0;
        par(f, c, y, 0, "CNPJ/CPF:", cnpjBusca, 1);
        par(f, c, y++, 2, "Insc. Estadual:", txtIe, 1);
        par(f, c, y++, 0, "Razão social:", txtRazao, 3);
        par(f, c, y++, 0, "Nome fantasia:", txtFantasia, 3);
        par(f, c, y, 0, "Endereço:", txtEndereco, 1);
        par(f, c, y++, 2, "Número:", txtNumero, 1);
        par(f, c, y, 0, "Complemento:", txtComplemento, 1);
        par(f, c, y++, 2, "Bairro:", txtBairro, 1);
        par(f, c, y, 0, "Cidade:", txtCidade, 1);
        JPanel ufCep = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ufCep.add(txtUf);
        ufCep.add(new JLabel("  CEP:"));
        ufCep.add(txtCep);
        ufCep.add(new JLabel("  Cód. IBGE:"));
        ufCep.add(txtCodMun);
        par(f, c, y++, 2, "UF:", ufCep, 1);
        par(f, c, y, 0, "Telefone:", txtTelefone, 1);
        par(f, c, y++, 2, "E-mail:", txtEmail, 1);

        String regime = dados.descricaoRegime();
        String info = regime.isEmpty() ? "" : "Regime tributário do fornecedor: <b>" + regime + "</b><br>";
        try {
            List<String> ign = repo.camposIgnorados();
            info += "Será gravado na tabela <b>" + repo.nomeTabela() + "</b>."
                    + (ign.isEmpty() ? "" : " Campos que a tabela não possui (serão ignorados): " + ign);
        } catch (Exception ex) {
            info += "<font color='#b00000'>Não foi possível ler a tabela de fornecedores: " + ex.getMessage() + "</font>";
        }
        c.gridx = 0; c.gridy = y; c.gridwidth = 4;
        f.add(new JLabel("<html><div style='width:520px'>" + info + "</div></html>"), c);

        JButton btnSalvar = new JButton("Cadastrar");
        JButton btnCancelar = new JButton("Cancelar");
        btnSalvar.setFont(btnSalvar.getFont().deriveFont(Font.BOLD));
        btnSalvar.addActionListener(e -> salvar());
        btnCancelar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bts.add(btnCancelar);
        bts.add(btnSalvar);
        getRootPane().setDefaultButton(btnSalvar);

        setLayout(new BorderLayout());
        add(f, BorderLayout.CENTER);
        add(bts, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(dono);
    }

    private static void par(JPanel p, GridBagConstraints c, int y, int x, String rotulo, JComponent comp, int largura) {
        c.gridx = x; c.gridy = y; c.gridwidth = 1; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = x + 1; c.gridwidth = largura; c.weightx = 1;
        p.add(comp, c);
    }

    /** Consulta o CNPJ na Receita e preenche os campos com os dados confirmados (nada é gravado ainda). */
    private void consultarReceita() {
        consulta.DadosCnpj d = consulta.DialogoConsultaCnpj.consultar(this, txtCnpj.getText());
        if (d == null) return;
        txtCnpj.setText(FornecedorRepository.formatarDocumento(d.cnpj));
        preencher(txtRazao, d.razaoSocial);
        preencher(txtFantasia, d.nomeFantasia);
        preencher(txtIe, d.inscricaoEstadual);
        preencher(txtEndereco, d.logradouroCompleto());
        preencher(txtNumero, d.numero);
        txtComplemento.setText(d.complemento);
        preencher(txtBairro, d.bairro);
        preencher(txtCidade, d.cidade);
        preencher(txtCodMun, d.codigoIbge);
        preencher(txtUf, d.uf);
        preencher(txtCep, d.cep);
        preencher(txtTelefone, d.telefone);
        preencher(txtEmail, d.email);
        if (dados.crt == null || dados.crt.isEmpty()) dados.crt = d.crt();
        String aviso = d.inscricaoEstadual.isEmpty() ? "\n\nA Inscrição Estadual não veio na consulta: confira no Sintegra." : "";
        if (!d.ativa()) aviso += "\n\nAtenção: CNPJ com situação " + d.situacao + " na Receita.";
        JOptionPane.showMessageDialog(this, "Dados da Receita preenchidos. Confira e clique em Cadastrar." + aviso,
                "Consulta CNPJ", d.ativa() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private static void preencher(JTextField campo, String valor) {
        if (valor != null && !valor.trim().isEmpty()) {
            campo.setText(valor.trim());
            campo.setCaretPosition(0);
        }
    }

    private void salvar() {
        dados.cnpj = txtCnpj.getText().replaceAll("[^0-9]", "");
        dados.razaoSocial = txtRazao.getText();
        dados.fantasia = txtFantasia.getText();
        dados.ie = txtIe.getText();
        dados.endereco = txtEndereco.getText();
        dados.numero = txtNumero.getText();
        dados.complemento = txtComplemento.getText();
        dados.bairro = txtBairro.getText();
        dados.cidade = txtCidade.getText();
        dados.codMunicipio = txtCodMun.getText();
        dados.uf = txtUf.getText();
        dados.cep = txtCep.getText();
        dados.telefone = txtTelefone.getText();
        dados.email = txtEmail.getText();
        try {
            repo.cadastrar(dados);
            cadastrado = true;
            JOptionPane.showMessageDialog(this, "Fornecedor cadastrado com sucesso!");
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível cadastrar:\n" + ex.getMessage(),
                    "Fornecedor", JOptionPane.ERROR_MESSAGE);
        }
    }

    public boolean isCadastrado() { return cadastrado; }
}
