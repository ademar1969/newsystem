package visao;

import javax.swing.*;
import java.awt.*;
import java.util.List;

public class TelaUsuario extends JDialog {

    private JTextField txtId, txtNome, txtCnpjEmpresa;
    private JPasswordField txtSenha;
    private JComboBox<FilialComboItem> cbFilial;
    private JComboBox<String> cbPerfilAcesso;
    private JCheckBox chkAtivo;
    private JButton btnIncluir, btnAlterar, btnConsultar, btnInativar, btnExcluir, btnLimpar, btnSair;

    private UsuarioDAO usuarioDAO = new UsuarioDAO();
    private EmpresaDAO empresaDAO = new EmpresaDAO();

    private static final String[] PERFIS = {
            "1 - Geral",
            "2 - Vendas",
            "3 - Relatório",
            "4 - Operação"
    };

    public TelaUsuario(Frame parent) {
        super(parent, "Cadastro e Controle de Usuários", true);
        setSize(600, 450);
        setLocationRelativeTo(parent);
        setResizable(false);

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Título
        JLabel lblTitulo = new JLabel("Gestão de Usuários do Sistema", SwingConstants.CENTER);
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 18));
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 2;
        panel.add(lblTitulo, gbc);

        gbc.gridwidth = 1;

        // ID
        gbc.gridx = 0; gbc.gridy = 1; panel.add(new JLabel("Código (ID):"), gbc);
        txtId = new JTextField(10);
        txtId.setEditable(false);
        gbc.gridx = 1; gbc.gridy = 1; panel.add(txtId, gbc);

        // CNPJ Empresa (Apenas Leitura - preenchido via ComboBox)
        gbc.gridx = 0; gbc.gridy = 2; panel.add(new JLabel("CNPJ Empresa:"), gbc);
        txtCnpjEmpresa = new JTextField(18);
        txtCnpjEmpresa.setEditable(false);
        gbc.gridx = 1; gbc.gridy = 2; panel.add(txtCnpjEmpresa, gbc);

        // Seletor de Filial (ComboBox)
        gbc.gridx = 0; gbc.gridy = 3; panel.add(new JLabel("Selecione a Filial:"), gbc);
        cbFilial = new JComboBox<>();
        carregarFiliais();

        // Atualiza o CNPJ na tela sempre que mudar a Filial selecionada
        cbFilial.addActionListener(e -> atualizarCnpjEmpresaSelecionada());

        gbc.gridx = 1; gbc.gridy = 3; panel.add(cbFilial, gbc);

        // Dados do Usuário
        gbc.gridx = 0; gbc.gridy = 4; panel.add(new JLabel("Nome do Usuário:"), gbc);
        txtNome = new JTextField(25);
        gbc.gridx = 1; gbc.gridy = 4; panel.add(txtNome, gbc);

        gbc.gridx = 0; gbc.gridy = 5; panel.add(new JLabel("Senha:"), gbc);
        txtSenha = new JPasswordField(15);
        gbc.gridx = 1; gbc.gridy = 5; panel.add(txtSenha, gbc);

        // Perfil de Acesso
        gbc.gridx = 0; gbc.gridy = 6; panel.add(new JLabel("Perfil de Acesso:"), gbc);
        cbPerfilAcesso = new JComboBox<>(PERFIS);
        gbc.gridx = 1; gbc.gridy = 6; panel.add(cbPerfilAcesso, gbc);

        // Status
        gbc.gridx = 0; gbc.gridy = 7; panel.add(new JLabel("Status:"), gbc);
        chkAtivo = new JCheckBox("Usuário Ativo");
        chkAtivo.setSelected(true);
        gbc.gridx = 1; gbc.gridy = 7; panel.add(chkAtivo, gbc);

        // Painel de Botões
        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 5));
        btnIncluir = new JButton("Incluir");
        btnAlterar = new JButton("Alterar");
        btnConsultar = new JButton("Consultar");
        btnInativar = new JButton("Inativar/Ativar");
        btnExcluir = new JButton("Excluir");
        btnLimpar = new JButton("Limpar");
        btnSair = new JButton("Sair");

        btnIncluir.addActionListener(e -> incluirUsuario());
        btnAlterar.addActionListener(e -> alterarUsuario());
        btnConsultar.addActionListener(e -> consultarUsuario());
        btnInativar.addActionListener(e -> alternarStatusUsuario());
        btnExcluir.addActionListener(e -> excluirUsuario());
        btnLimpar.addActionListener(e -> limparCampos());
        btnSair.addActionListener(e -> dispose());

        panelBotoes.add(btnIncluir);
        panelBotoes.add(btnAlterar);
        panelBotoes.add(btnConsultar);
        panelBotoes.add(btnInativar);
        panelBotoes.add(btnExcluir);
        panelBotoes.add(btnLimpar);
        panelBotoes.add(btnSair);

        gbc.gridx = 0; gbc.gridy = 8; gbc.gridwidth = 2;
        panel.add(panelBotoes, gbc);

        add(panel);

        atualizarCnpjEmpresaSelecionada();
    }

    private void carregarFiliais() {
        cbFilial.removeAllItems();
        List<FilialComboItem> listaFiliais = empresaDAO.listarFiliais();

        for (FilialComboItem item : listaFiliais) {
            cbFilial.addItem(item);
        }
    }

    private void atualizarCnpjEmpresaSelecionada() {
        FilialComboItem itemSel = (FilialComboItem) cbFilial.getSelectedItem();
        if (itemSel != null) {
            txtCnpjEmpresa.setText(itemSel.getCnpj());
        } else {
            txtCnpjEmpresa.setText("");
        }
    }

    private void incluirUsuario() {
        if (!validarCampos()) return;

        FilialComboItem filialSel = (FilialComboItem) cbFilial.getSelectedItem();

        Usuario usr = new Usuario();
        usr.setNome(txtNome.getText().trim());
        usr.setSenha(new String(txtSenha.getPassword()).trim());
        usr.setCnpjEmpresa(txtCnpjEmpresa.getText().trim());
        usr.setCodigoFilial(filialSel.getCodigo());
        usr.setPerfilAcesso(cbPerfilAcesso.getSelectedIndex() + 1);
        usr.setAtivo(chkAtivo.isSelected());

        if (usuarioDAO.incluir(usr)) {
            JOptionPane.showMessageDialog(this, "Usuário salvo com sucesso!", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
            limparCampos();
        } else {
            JOptionPane.showMessageDialog(this, "Erro ao gravar usuário no banco!", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void consultarUsuario() {
        String idInput = JOptionPane.showInputDialog(this, "Digite o ID do Usuário:", "Consultar Usuário", JOptionPane.QUESTION_MESSAGE);
        if (idInput != null && !idInput.trim().isEmpty()) {
            try {
                int id = Integer.parseInt(idInput);
                Usuario usr = usuarioDAO.buscarPorId(id);

                if (usr != null) {
                    txtId.setText(String.valueOf(usr.getId()));
                    txtNome.setText(usr.getNome());
                    txtSenha.setText(usr.getSenha());
                    cbPerfilAcesso.setSelectedIndex(usr.getPerfilAcesso() - 1);
                    chkAtivo.setSelected(usr.isAtivo());

                    // Seleciona a filial correspondente ao usuário
                    for (int i = 0; i < cbFilial.getItemCount(); i++) {
                        FilialComboItem item = cbFilial.getItemAt(i);
                        if (item.getCodigo().equalsIgnoreCase(usr.getCodigoFilial())) {
                            cbFilial.setSelectedIndex(i);
                            break;
                        }
                    }
                    atualizarCnpjEmpresaSelecionada();
                } else {
                    JOptionPane.showMessageDialog(this, "Usuário ID " + id + " não encontrado!", "Aviso", JOptionPane.WARNING_MESSAGE);
                }
            } catch (NumberFormatException e) {
                JOptionPane.showMessageDialog(this, "Digite um número de ID válido!", "Aviso", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private void alterarUsuario() {
        if (txtId.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Consulte um usuário primeiro antes de alterar!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!validarCampos()) return;

        FilialComboItem filialSel = (FilialComboItem) cbFilial.getSelectedItem();

        Usuario usr = new Usuario();
        usr.setId(Integer.parseInt(txtId.getText().trim()));
        usr.setNome(txtNome.getText().trim());
        usr.setSenha(new String(txtSenha.getPassword()).trim());
        usr.setCnpjEmpresa(txtCnpjEmpresa.getText().trim());
        usr.setCodigoFilial(filialSel.getCodigo());
        usr.setPerfilAcesso(cbPerfilAcesso.getSelectedIndex() + 1);
        usr.setAtivo(chkAtivo.isSelected());

        if (usuarioDAO.alterar(usr)) {
            JOptionPane.showMessageDialog(this, "Usuário alterado com sucesso!", "Alteração", JOptionPane.INFORMATION_MESSAGE);
            limparCampos();
        } else {
            JOptionPane.showMessageDialog(this, "Erro ao alterar usuário!", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void alternarStatusUsuario() {
        if (txtId.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Consulte um usuário primeiro!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int id = Integer.parseInt(txtId.getText().trim());
        boolean novoStatus = !chkAtivo.isSelected();

        if (usuarioDAO.alterarStatus(id, novoStatus)) {
            chkAtivo.setSelected(novoStatus);
            String msg = novoStatus ? "Usuário REATIVADO com sucesso!" : "Usuário INATIVADO com sucesso!";
            JOptionPane.showMessageDialog(this, msg, "Status", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void excluirUsuario() {
        if (txtId.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Consulte um usuário primeiro!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int id = Integer.parseInt(txtId.getText().trim());
        int resp = JOptionPane.showConfirmDialog(this, "Deseja EXCLUIR o usuário ID " + id + "?", "Confirmação", JOptionPane.YES_NO_OPTION);

        if (resp == JOptionPane.YES_OPTION && usuarioDAO.excluir(id)) {
            limparCampos();
            JOptionPane.showMessageDialog(this, "Usuário excluído com sucesso!", "Exclusão", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void limparCampos() {
        txtId.setText("");
        if (cbFilial.getItemCount() > 0) cbFilial.setSelectedIndex(0);
        atualizarCnpjEmpresaSelecionada();
        txtNome.setText("");
        txtSenha.setText("");
        cbPerfilAcesso.setSelectedIndex(0);
        chkAtivo.setSelected(true);
    }

    private boolean validarCampos() {
        if (txtNome.getText().trim().isEmpty() || new String(txtSenha.getPassword()).trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nome e Senha são obrigatórios!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (cbFilial.getSelectedItem() == null) {
            JOptionPane.showMessageDialog(this, "Selecione uma filial!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }
}