package visao;

import javax.swing.*;
import java.awt.*;

public class TelaEmpresa extends JDialog {

    private JTextField txtCnpj, txtIE, txtRazaoSocial, txtNomeFantasia;
    private JTextField txtCodFilial, txtNomeFilial, txtLogradouro, txtBairro, txtCep, txtEmail, txtIpHost;
    private JComboBox<String> cbUf;
    private JButton btnIncluir, btnAlterar, btnConsultar, btnLimpar, btnSair;

    private EmpresaDAO empresaDAO = new EmpresaDAO();

    private static final String[] ESTADOS = {
            "AC", "AL", "AM", "AP", "BA", "CE", "DF", "ES", "GO", "MA",
            "MG", "MS", "MT", "PA", "PB", "PE", "PI", "PR", "RJ", "RN",
            "RO", "RR", "RS", "SC", "SE", "SP", "TO"
    };

    public TelaEmpresa(Frame parent) {
        super(parent, "Cadastro e Manutenção de Empresa / Filial", true);
        setSize(650, 520);
        setLocationRelativeTo(parent);
        setResizable(false);

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 5, 4, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Título
        JLabel lblTitulo = new JLabel("Parâmetros do Sistema e Filial", SwingConstants.CENTER);
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 18));
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 2;
        panel.add(lblTitulo, gbc);

        gbc.gridwidth = 1;

        // CAMPOS DA EMPRESA
        gbc.gridx = 0; gbc.gridy = 1; panel.add(new JLabel("CNPJ:"), gbc);
        txtCnpj = new JTextField(15);
        gbc.gridx = 1; gbc.gridy = 1; panel.add(txtCnpj, gbc);

        gbc.gridx = 0; gbc.gridy = 2; panel.add(new JLabel("Inscrição Estadual:"), gbc);
        txtIE = new JTextField(15);
        gbc.gridx = 1; gbc.gridy = 2; panel.add(txtIE, gbc);

        gbc.gridx = 0; gbc.gridy = 3; panel.add(new JLabel("Razão Social:"), gbc);
        txtRazaoSocial = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 3; panel.add(txtRazaoSocial, gbc);

        gbc.gridx = 0; gbc.gridy = 4; panel.add(new JLabel("Nome Fantasia:"), gbc);
        txtNomeFantasia = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 4; panel.add(txtNomeFantasia, gbc);

        // CAMPOS DA FILIAL
        gbc.gridx = 0; gbc.gridy = 5; panel.add(new JLabel("Cód./Nº Filial:"), gbc);
        txtCodFilial = new JTextField(10);
        gbc.gridx = 1; gbc.gridy = 5; panel.add(txtCodFilial, gbc);

        gbc.gridx = 0; gbc.gridy = 6; panel.add(new JLabel("Nome da Filial:"), gbc);
        txtNomeFilial = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 6; panel.add(txtNomeFilial, gbc);

        // CAMPOS DE ENDEREÇO
        gbc.gridx = 0; gbc.gridy = 7; panel.add(new JLabel("Endereço / Rua:"), gbc);
        txtLogradouro = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 7; panel.add(txtLogradouro, gbc);

        gbc.gridx = 0; gbc.gridy = 8; panel.add(new JLabel("Bairro:"), gbc);
        txtBairro = new JTextField(20);
        gbc.gridx = 1; gbc.gridy = 8; panel.add(txtBairro, gbc);

        JPanel panelEnderecoExtra = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        txtCep = new JTextField(10);
        cbUf = new JComboBox<>(ESTADOS);
        cbUf.setSelectedItem("SP");

        panelEnderecoExtra.add(new JLabel("CEP: "));
        panelEnderecoExtra.add(txtCep);
        panelEnderecoExtra.add(Box.createHorizontalStrut(15));
        panelEnderecoExtra.add(new JLabel("Estado (UF): "));
        panelEnderecoExtra.add(cbUf);

        gbc.gridx = 0; gbc.gridy = 9; panel.add(new JLabel("CEP e Estado:"), gbc);
        gbc.gridx = 1; gbc.gridy = 9; panel.add(panelEnderecoExtra, gbc);

        // EMAIL E BANCO DE DADOS
        gbc.gridx = 0; gbc.gridy = 10; panel.add(new JLabel("E-mail:"), gbc);
        txtEmail = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 10; panel.add(txtEmail, gbc);

        gbc.gridx = 0; gbc.gridy = 11; panel.add(new JLabel("IP Servidor BD:"), gbc);
        txtIpHost = new JTextField("127.0.0.1", 15);
        gbc.gridx = 1; gbc.gridy = 11; panel.add(txtIpHost, gbc);

        // BOTÕES
        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 5));
        btnIncluir = new JButton("Incluir");
        btnAlterar = new JButton("Alterar");
        btnConsultar = new JButton("Consultar");
        btnLimpar = new JButton("Limpar");
        btnSair = new JButton("Sair");

        btnIncluir.addActionListener(e -> incluirEmpresa());
        btnAlterar.addActionListener(e -> alterarEmpresa());
        btnConsultar.addActionListener(e -> carregarEmpresaCadastrada());
        btnLimpar.addActionListener(e -> limparCampos());
        btnSair.addActionListener(e -> dispose());

        panelBotoes.add(btnIncluir);
        panelBotoes.add(btnAlterar);
        panelBotoes.add(btnConsultar);
        panelBotoes.add(btnLimpar);
        panelBotoes.add(btnSair);

        gbc.gridx = 0; gbc.gridy = 12; gbc.gridwidth = 2;
        panel.add(panelBotoes, gbc);

        add(panel);

        carregarEmpresaCadastrada();
    }

    private void carregarEmpresaCadastrada() {
        try {
            EmpresaModel emp = empresaDAO.buscarEmpresaPrincipal();
            if (emp != null) {
                txtCnpj.setText(emp.getCnpj());
                txtIE.setText(emp.getIe());
                txtRazaoSocial.setText(emp.getRazaoSocial());
                txtNomeFantasia.setText(emp.getNomeFantasia());
                txtCodFilial.setText(emp.getCodFilial());
                txtNomeFilial.setText(emp.getNomeFilial());
                txtLogradouro.setText(emp.getLogradouro());
                txtBairro.setText(emp.getBairro());
                if (emp.getUf() != null) cbUf.setSelectedItem(emp.getUf());
                txtCep.setText(emp.getCep());
                txtEmail.setText(emp.getEmail());
                txtIpHost.setText(emp.getIpHost());
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Erro ao carregar dados: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void incluirEmpresa() {
        if (!validarCamposObrigatorios()) return;

        try {
            EmpresaModel emp = montarObjetoEmpresa();
            boolean sucesso = empresaDAO.incluir(emp);

            if (sucesso) {
                JOptionPane.showMessageDialog(this, "Empresa salva com sucesso no banco!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this, "O método incluir retornou FALSE. Verifique as mensagens de erro do banco de dados.", "Aviso", JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Exceção ao tentar incluir: " + ex.getMessage(), "Erro Grave", JOptionPane.ERROR_MESSAGE);
            ex.printStackTrace();
        }
    }

    private void alterarEmpresa() {
        if (txtCnpj.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Informe o CNPJ para realizar a alteração!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (!validarCamposObrigatorios()) return;

        try {
            EmpresaModel emp = montarObjetoEmpresa();
            boolean sucesso = empresaDAO.alterar(emp);

            if (sucesso) {
                JOptionPane.showMessageDialog(this, "Empresa alterada com sucesso no banco!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this, "Nenhum registro foi alterado. Verifique se o CNPJ digitado existe no banco de dados.", "Aviso", JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Exceção ao tentar alterar: " + ex.getMessage(), "Erro Grave", JOptionPane.ERROR_MESSAGE);
            ex.printStackTrace();
        }
    }

    private EmpresaModel montarObjetoEmpresa() {
        EmpresaModel emp = new EmpresaModel();
        emp.setCnpj(txtCnpj.getText().trim());
        emp.setIe(txtIE.getText().trim());
        emp.setRazaoSocial(txtRazaoSocial.getText().trim());
        emp.setNomeFantasia(txtNomeFantasia.getText().trim());
        emp.setCodFilial(txtCodFilial.getText().trim());
        emp.setNomeFilial(txtNomeFilial.getText().trim());
        emp.setLogradouro(txtLogradouro.getText().trim());
        emp.setBairro(txtBairro.getText().trim());
        emp.setUf(cbUf.getSelectedItem() != null ? cbUf.getSelectedItem().toString() : "SP");
        emp.setCep(txtCep.getText().trim());
        emp.setEmail(txtEmail.getText().trim());
        emp.setIpHost(txtIpHost.getText().trim());
        return emp;
    }

    private void limparCampos() {
        txtCnpj.setText("");
        txtIE.setText("");
        txtRazaoSocial.setText("");
        txtNomeFantasia.setText("");
        txtCodFilial.setText("");
        txtNomeFilial.setText("");
        txtLogradouro.setText("");
        txtBairro.setText("");
        txtCep.setText("");
        cbUf.setSelectedItem("SP");
        txtEmail.setText("");
        txtIpHost.setText("127.0.0.1");
    }

    private boolean validarCamposObrigatorios() {
        if (txtCnpj.getText().trim().isEmpty() ||
                txtRazaoSocial.getText().trim().isEmpty() ||
                txtNomeFantasia.getText().trim().isEmpty()) {

            JOptionPane.showMessageDialog(this,
                    "Campos obrigatórios em branco!\nPreencha ao menos: CNPJ, Razão Social e Nome Fantasia.",
                    "Campo Obrigatório", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }
}