package cadastro;

import consulta.CepService;
import consulta.ConsultaCnpjService;
import consulta.DadosCnpj;
import entrada.DadosFornecedor;
import entrada.FornecedorRepository;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import static cadastro.EstiloCadastro.*;

/**
 * 1.9.4 - Cadastro de Fornecedores (menu Cadastros), no visual do VendasNFe.
 * Usa a mesma tabela de fornecedores da Entrada de NF-e (fornecedores / fornecedor). Os fornecedores daqui
 * aparecem também no Pedido à Fábrica (Controle de Equipamentos).
 */
public class TelaFornecedores extends JPanel {

    private final FornecedorRepository repo = new FornecedorRepository();
    private final JTextField txtBusca = new JTextField(20);
    private final DefaultTableModel modelo = modelo("CNPJ / CPF", "Razão social", "Fantasia", "Cidade", "UF");
    private final JTable tabela = tabela(modelo, 125, 230, 140, 110, 32);
    private final List<String[]> lista = new ArrayList<>();

    private boolean novoRegistro = true;
    private final JLabel lblCodigo = new JLabel("(novo)");
    private final JLabel lblSituacao = new JLabel(" ");
    private final JLabel lblConsulta = new JLabel(" ");
    private final JTextField txtDoc = new JTextField(16), txtRazao = new JTextField(8), txtFantasia = new JTextField(8);
    private final JTextField txtIe = new JTextField(10), txtFone = new JTextField(10), txtEmail = new JTextField(8);
    private final JTextField txtCep = new JTextField(9), txtEndereco = new JTextField(8), txtNumero = new JTextField(5);
    private final JTextField txtComplemento = new JTextField(8), txtBairro = new JTextField(8), txtCidade = new JTextField(8);
    private final JTextField txtIbge = new JTextField(7), txtUf = new JTextField(3);

    public TelaFornecedores() {
        super(new BorderLayout());
        setBackground(FUNDO);

        tabela.getSelectionModel().addListSelectionListener(e -> {
            int r = tabela.getSelectedRow();
            if (!e.getValueIsAdjusting() && r >= 0) editar(lista.get(tabela.convertRowIndexToModel(r))[0]);
        });
        JPanel esqC = new JPanel(new BorderLayout(4, 6));
        esqC.add(linhaBusca(txtBusca, "razão social, fantasia ou CNPJ", this::consultar), BorderLayout.NORTH);
        esqC.add(new JScrollPane(tabela));
        JPanel esq = quadro("Lista de fornecedores", esqC);

        for (JTextField t : new JTextField[]{txtDoc, txtRazao}) t.setFont(FONTE_B);
        txtDoc.setMinimumSize(new Dimension(170, txtDoc.getPreferredSize().height));
        JPanel doc = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        doc.setOpaque(false);
        doc.add(txtDoc);
        doc.add(Box.createHorizontalStrut(8));
        doc.add(botaoCampo("Receita", this::consultarReceita));
        txtDoc.addActionListener(e -> { if (txtDoc.getText().replaceAll("\\D", "").length() == 14) consultarReceita(); });
        txtDoc.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { txtDoc.setText(documento(txtDoc.getText())); }
        });
        JPanel cep = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        cep.setOpaque(false);
        cep.add(txtCep);
        cep.add(Box.createHorizontalStrut(6));
        cep.add(botaoCampo("Buscar CEP", this::buscarCep));
        txtCep.addActionListener(e -> buscarCep());
        for (JTextField t : new JTextField[]{txtIbge, txtUf, txtNumero, txtCep}) t.setMinimumSize(t.getPreferredSize());
        lblConsulta.setFont(FONTE.deriveFont(11.5f));

        Form f = new Form();
        f.secao("Identificação");
        f.campo("CNPJ / CPF:", doc, 5, 1).linha();
        f.campo("", lblConsulta, 5, 1).linha();
        f.campo("Razão social:", txtRazao, 5, 1).linha();
        f.campo("Fantasia:", txtFantasia, 5, 1).linha();
        f.campo("Inscr. estadual:", txtIe, 1, 1).campo("Telefone:", txtFone, 3, 1).linha();
        f.campo("E-mail:", txtEmail, 5, 1).linha();
        f.secao("Endereço");
        f.campo("CEP:", cep, 3, 0).linha();
        f.campo("Logradouro:", txtEndereco, 3, 1).campo("Número:", txtNumero, 1, 0).linha();
        f.campo("Complemento:", txtComplemento, 1, 1).campo("Bairro:", txtBairro, 3, 1).linha();
        f.campo("Cidade:", txtCidade, 1, 1).campo("Cód. IBGE:", txtIbge, 1, 0.4).campo("UF:", txtUf, 1, 0).linha();
        f.fim();

        JToolBar barra = barra();
        barra.add(botaoBarra("Novo  F7", this::novo));
        barra.add(Box.createHorizontalStrut(6));
        barra.add(botaoPrincipal("Salvar  F8", this::salvar));
        barra.addSeparator();
        barra.add(botaoBarra("Consultar CNPJ na Receita", this::consultarReceita));
        barra.add(Box.createHorizontalStrut(6));
        barra.add(botaoBarra("Buscar CEP", this::buscarCep));
        barra.addSeparator();
        barra.add(botaoBarra("Excluir", this::excluir));                       // 1.9.8
        barra.add(Box.createHorizontalStrut(6));
        barra.add(botaoBarra("Fornecedores excluídos", this::abrirExcluidos)); // 1.9.8
        barra.add(Box.createHorizontalGlue());
        barra.add(botaoBarra("Atualizar lista", this::consultar));

        add(barra, BorderLayout.NORTH);
        add(divisao(esq, ficha(cabecalho("Fornecedor", lblCodigo, lblSituacao), f, null)));
        atalho(this, KeyEvent.VK_F7, this::novo);
        atalho(this, KeyEvent.VK_F8, this::salvar);
        novo();
        consultar();
    }

    private void consultar() {
        String termo = txtBusca.getText();
        new SwingWorker<List<String[]>, Void>() {
            @Override protected List<String[]> doInBackground() throws Exception { return repo.listar(termo); }
            @Override protected void done() {
                try {
                    lista.clear();
                    lista.addAll(get());
                    modelo.setRowCount(0);
                    for (String[] r : lista) modelo.addRow(new Object[]{documento(r[0]), r[1], r[2], r[3], r[4]});
                } catch (Exception e) {
                    erro("Erro na busca de fornecedores", e);
                }
            }
        }.execute();
    }

    /** 1.9.8: documento do fornecedor aberto, como está gravado na tabela (null = novo). */
    private String docAtual;

    /** 1.9.8: exclui SÓ se o fornecedor não tiver nenhum registro (notas de entrada, produtos, pedidos à fábrica...). */
    private void excluir() {
        if (novoRegistro || docAtual == null) {
            JOptionPane.showMessageDialog(this, "Abra um fornecedor da lista primeiro.", "Excluir", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String nome = txtRazao.getText().trim();
        try (java.sql.Connection c = util.Conexao.getConexao()) {
            String[] e = repo.estrutura();   // tabela, cnpj, razão, fantasia
            List<String> usos = ExclusaoCadastro.usos(c, ExclusaoCadastro.REFS_FORNECEDOR, null, docAtual,
                    nome, txtFantasia.getText().trim());
            if (!usos.isEmpty()) {
                JOptionPane.showMessageDialog(this, "O fornecedor " + nome + " NÃO pode ser excluído: ele tem registros no sistema:\n\n• "
                        + String.join("\n• ", usos), "Excluir fornecedor", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(this, "Excluir o fornecedor " + documento(docAtual) + " - " + nome + "?\n\n"
                            + "Ele não tem nenhum registro no sistema. Fica guardado em \"Fornecedores excluídos\" para consulta\n"
                            + "e pode ser restaurado depois.", "Excluir fornecedor", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                    != JOptionPane.YES_OPTION) return;
            ExclusaoCadastro.excluir(c, e[0], e[1], docAtual, visao.AutorizacaoAdmin.usuarioLogado());
            novo();
            consultar();
            JOptionPane.showMessageDialog(this, "Fornecedor excluído (fica em \"Fornecedores excluídos\").", "Excluir fornecedor",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            erro("Não foi possível excluir o fornecedor", ex);
        }
    }

    /** 1.9.8: consulta dos fornecedores excluídos (com Restaurar). */
    private void abrirExcluidos() {
        try {
            String[] e = repo.estrutura();
            List<String> cols = new java.util.ArrayList<>(java.util.Arrays.asList(e[1], e[2]));
            List<String> tit = new java.util.ArrayList<>(java.util.Arrays.asList("CNPJ/CPF", "Razão social"));
            if (e[3] != null) { cols.add(e[3]); tit.add("Fantasia"); }
            ExclusaoCadastro.abrirExcluidos(this, "Fornecedores excluídos", e[0], cols.toArray(new String[0]),
                    tit.toArray(new String[0]), this::consultar);
        } catch (Exception ex) {
            erro("Não foi possível abrir os excluídos", ex);
        }
    }

    private void novo() {
        docAtual = null;
        tabela.clearSelection();
        novoRegistro = true;
        mostrar(new DadosFornecedor());
        lblCodigo.setText("(novo)");
        txtDoc.setEditable(true);
        txtDoc.requestFocusInWindow();
    }

    private void editar(String documento) {
        try {
            DadosFornecedor d = repo.carregar(documento);
            if (d == null) return;
            novoRegistro = false;
            docAtual = documento;
            mostrar(d);
            lblCodigo.setText(documento(d.cnpj));
            txtDoc.setEditable(false); // o CNPJ identifica o fornecedor
        } catch (Exception e) {
            erro("Não foi possível abrir o fornecedor", e);
        }
    }

    private void mostrar(DadosFornecedor d) {
        lblConsulta.setText(" ");
        txtDoc.setText(documento(d.cnpj));
        txtRazao.setText(d.razaoSocial);
        txtFantasia.setText(d.fantasia);
        txtIe.setText(d.ie);
        txtFone.setText(d.telefone);
        txtEmail.setText(d.email);
        txtCep.setText(d.cep);
        txtEndereco.setText(d.endereco);
        txtNumero.setText(d.numero);
        txtComplemento.setText(d.complemento);
        txtBairro.setText(d.bairro);
        txtCidade.setText(d.cidade);
        txtIbge.setText(d.codMunicipio);
        txtUf.setText(d.uf);
        situacao();
    }

    private DadosFornecedor ler() {
        DadosFornecedor d = new DadosFornecedor();
        d.cnpj = txtDoc.getText().replaceAll("\\D", "");
        d.razaoSocial = txtRazao.getText().trim();
        d.fantasia = txtFantasia.getText().trim();
        d.ie = txtIe.getText().trim();
        d.telefone = txtFone.getText().trim();
        d.email = txtEmail.getText().trim();
        d.cep = txtCep.getText().replaceAll("\\D", "");
        d.endereco = txtEndereco.getText().trim();
        d.numero = txtNumero.getText().trim();
        d.complemento = txtComplemento.getText().trim();
        d.bairro = txtBairro.getText().trim();
        d.cidade = txtCidade.getText().trim();
        d.codMunicipio = txtIbge.getText().replaceAll("\\D", "");
        d.uf = txtUf.getText().trim().toUpperCase();
        return d;
    }

    /** Aviso do cabeçalho: o que falta para usar o fornecedor numa NF-e (devolução de compra). */
    private void situacao() {
        List<String> falta = new ArrayList<>();
        DadosFornecedor d = ler();
        if (d.cnpj.isEmpty()) { lblSituacao.setText(" "); return; }
        if (d.razaoSocial.isEmpty()) falta.add("razão social");
        if (d.endereco.isEmpty()) falta.add("logradouro");
        if (d.cidade.isEmpty()) falta.add("cidade");
        if (d.uf.length() != 2) falta.add("UF");
        if (d.codMunicipio.length() != 7) falta.add("cód. IBGE");
        lblSituacao.setText(falta.isEmpty() ? "<html><font color='#107E3E'><b>✔ Cadastro completo</b></font></html>"
                : "<html><font color='#B45F00'><b>Falta:</b> " + String.join(", ", falta) + "</font></html>");
    }

    private void salvar() {
        DadosFornecedor d = ler();
        List<String> erros = new ArrayList<>();
        if (d.cnpj.length() != 14 && d.cnpj.length() != 11) erros.add("Informe o CNPJ (14 números) ou CPF (11 números).");
        else if (d.cnpj.length() == 14 && !ConsultaCnpjService.cnpjValido(d.cnpj)) erros.add("CNPJ inválido.");
        if (d.razaoSocial.length() < 2) erros.add("Informe a razão social.");
        if (!d.codMunicipio.isEmpty() && d.codMunicipio.length() != 7) erros.add("Código IBGE deve ter 7 números.");
        if (!erros.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Corrija antes de salvar:\n• " + String.join("\n• ", erros), "Fornecedor", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            if (novoRegistro) repo.cadastrar(d); else repo.atualizar(d);
            novoRegistro = false;
            lblCodigo.setText(documento(d.cnpj));
            txtDoc.setEditable(false);
            situacao();
            consultar();
            JOptionPane.showMessageDialog(this, "Fornecedor " + d.razaoSocial.toUpperCase() + " gravado.", "Fornecedor", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível salvar o fornecedor", e);
        }
    }

    private void consultarReceita() {
        String cnpj = txtDoc.getText().replaceAll("\\D", "");
        if (cnpj.length() == 11) { JOptionPane.showMessageDialog(this, "A consulta na Receita é para CNPJ. Para CPF preencha à mão."); return; }
        if (!ConsultaCnpjService.cnpjValido(cnpj)) { JOptionPane.showMessageDialog(this, "Digite um CNPJ válido."); return; }
        lblConsulta.setText("Consultando o CNPJ na Receita...");
        new SwingWorker<DadosCnpj, Void>() {
            @Override protected DadosCnpj doInBackground() throws Exception { return ConsultaCnpjService.consultar(cnpj); }
            @Override protected void done() {
                try {
                    DadosCnpj r = get();
                    if (!txtRazao.getText().trim().isEmpty() && JOptionPane.showConfirmDialog(TelaFornecedores.this,
                            r.razaoSocial + "\n" + r.logradouroCompleto() + ", " + r.numero + " - " + r.cidade + "/" + r.uf
                                    + "\n\nSubstituir os dados da tela pelos da Receita?", "Receita", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                        lblConsulta.setText(" ");
                        return;
                    }
                    txtDoc.setText(documento(cnpj));
                    txtRazao.setText(r.razaoSocial.toUpperCase());
                    txtFantasia.setText(r.nomeFantasia.toUpperCase());
                    txtEndereco.setText(r.logradouroCompleto().toUpperCase());
                    txtNumero.setText(r.numero.isEmpty() ? "S/N" : r.numero.toUpperCase());
                    txtComplemento.setText(r.complemento.toUpperCase());
                    txtBairro.setText(r.bairro.toUpperCase());
                    txtCidade.setText(r.cidade.toUpperCase());
                    txtIbge.setText(r.codigoIbge);
                    txtUf.setText(r.uf);
                    txtCep.setText(r.cep);
                    if (!r.telefone.isEmpty()) txtFone.setText(r.telefone);
                    if (!r.email.isEmpty() && txtEmail.getText().trim().isEmpty()) txtEmail.setText(r.email.toLowerCase());
                    if (!r.inscricaoEstadual.isEmpty() && txtIe.getText().trim().isEmpty()) txtIe.setText(r.inscricaoEstadual);
                    lblConsulta.setText("<html>" + (r.ativa() ? "<font color='#107E3E'><b>Receita: " + r.situacao + "</b></font>"
                            : "<font color='#BB0000'><b>Receita: " + r.situacao + " - atenção: CNPJ não está ativo</b></font>")
                            + " &nbsp;•&nbsp; " + r.descricaoRegime() + "</html>");
                    situacao();
                } catch (Exception e) {
                    lblConsulta.setText(" ");
                    erro("Não foi possível consultar o CNPJ", e);
                }
            }
        }.execute();
    }

    private void buscarCep() {
        String cep = txtCep.getText().replaceAll("\\D", "");
        if (cep.length() != 8) { JOptionPane.showMessageDialog(this, "Digite o CEP com 8 números."); return; }
        new SwingWorker<CepService.Endereco, Void>() {
            @Override protected CepService.Endereco doInBackground() throws Exception { return CepService.consultar(cep); }
            @Override protected void done() {
                try {
                    CepService.Endereco e = get();
                    txtCep.setText(CepService.formatar(cep));
                    if (!e.logradouro.isEmpty()) txtEndereco.setText(e.logradouro.toUpperCase());
                    if (!e.bairro.isEmpty()) txtBairro.setText(e.bairro.toUpperCase());
                    txtCidade.setText(e.cidade.toUpperCase());
                    txtUf.setText(e.uf);
                    if (!e.ibge.isEmpty()) txtIbge.setText(e.ibge);
                    situacao();
                    txtNumero.requestFocusInWindow();
                } catch (Exception ex) {
                    erro("CEP", ex);
                }
            }
        }.execute();
    }

    private void erro(String msg, Exception e) {
        Throwable t = e.getCause() != null && e instanceof java.util.concurrent.ExecutionException ? e.getCause() : e;
        JOptionPane.showMessageDialog(this, msg + ":\n" + t.getMessage(), "Fornecedores", JOptionPane.ERROR_MESSAGE);
    }
}
