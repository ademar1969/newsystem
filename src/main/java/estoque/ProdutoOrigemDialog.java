package estoque;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;

/**
 * 1.27.0: regra "produto origem" do produto (ex.: CHOPP KREMER BARRIL 50L tira 50 L do
 * 100294 CHOPP KREMER PILSEN). Aberta pelo Cadastro de Produtos; lista todas as regras.
 */
public final class ProdutoOrigemDialog extends JDialog {

    private final String usuario;
    private EstoqueMateriaisRepository.Produto produto, origem;

    private final JLabel lblProduto = new JLabel("(digite e clique em Buscar produto)");
    private final JTextField txtBuscaProduto = new JTextField(18);
    private final JTextField txtBusca = new JTextField(18);
    private final JLabel lblOrigem = new JLabel("(nenhuma)");
    private final JTextField txtFator = new JTextField(8);
    private final JLabel lblUnOrigem = new JLabel("");
    private final JLabel lblExemplo = new JLabel(" ");
    private final DefaultTableModel modelo = new DefaultTableModel(
            new Object[]{"Controle", "Produto vendido", "Un", "Saldo", "Tira de (origem)", "Por unidade", "Saldo origem", "Alterado"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<ProdutoOrigem.Regra> regras = new java.util.ArrayList<>();

    public static void abrir(Component pai, int controle, String usuario) {
        Window w = pai instanceof Window ? (Window) pai : (pai == null ? null : SwingUtilities.getWindowAncestor(pai));
        ProdutoOrigemDialog d = new ProdutoOrigemDialog(w, usuario);
        if (controle > 0) d.carregarProduto(controle);
        d.setVisible(true);
    }

    /** Texto curto para o cadastro: "Tira 50 L de 100294 CHOPP KREMER PILSEN" (ou ""). */
    public static String resumo(int controle) {
        try {
            ProdutoOrigem.Regra r = controle > 0 ? ProdutoOrigem.carregar(controle) : null;
            if (r == null) return "";
            return "Tira " + ProdutoOrigem.fmt(r.fator) + " " + r.origemUnidade.trim() + " de " + r.origemCodigo + " " + r.origemDescricao;
        } catch (Exception e) {
            return "";
        }
    }

    private ProdutoOrigemDialog(Window dono, String usuario) {
        super(dono, "Produto origem (fracionamento de estoque)", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario;
        montar();
        recarregarTabela();
        setSize(980, 620);
        setLocationRelativeTo(dono);
    }

    private void montar() {
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));

        // 1.28.1: layout refeito (texto nao fica espremido, botao Buscar e campo de quantidade sempre visiveis)
        // e o produto vendido pode ser escolhido aqui mesmo.
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new TitledBorder("Regra do produto"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.anchor = GridBagConstraints.WEST;

        Font negrito = new Font("SansSerif", Font.BOLD, 13);
        lblProduto.setFont(negrito);
        lblOrigem.setFont(negrito);
        Dimension campo = new Dimension(200, 26);
        txtBuscaProduto.setPreferredSize(campo); txtBuscaProduto.setMinimumSize(campo);
        txtBusca.setPreferredSize(campo); txtBusca.setMinimumSize(campo);
        Dimension campoFator = new Dimension(90, 26);
        txtFator.setPreferredSize(campoFator); txtFator.setMinimumSize(campoFator);
        txtFator.setFont(negrito);
        txtFator.setHorizontalAlignment(JTextField.RIGHT);

        JButton btnBuscarProduto = new JButton("Buscar produto");
        JButton btnBuscar = new JButton("Buscar origem");

        // linha 0: produto vendido
        g.gridy = 0;
        g.gridx = 0; form.add(new JLabel("Produto vendido (barril):"), g);
        g.gridx = 1; form.add(txtBuscaProduto, g);
        g.gridx = 2; form.add(btnBuscarProduto, g);
        g.gridx = 3; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; form.add(lblProduto, g);
        g.weightx = 0; g.fill = GridBagConstraints.NONE;
        txtBuscaProduto.setToolTipText("Codigo, EAN ou parte da descricao do produto vendido (ex.: PILSEN 50L)");

        // linha 1: origem
        g.gridy = 1;
        g.gridx = 0; form.add(new JLabel("Tira o estoque de (origem):"), g);
        g.gridx = 1; form.add(txtBusca, g);
        g.gridx = 2; form.add(btnBuscar, g);
        g.gridx = 3; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; form.add(lblOrigem, g);
        g.weightx = 0; g.fill = GridBagConstraints.NONE;
        txtBusca.setToolTipText("Codigo, EAN ou parte da descricao do produto que tem o estoque (ex.: 100294)");

        // linha 2: quantidade
        g.gridy = 2;
        g.gridx = 0; form.add(new JLabel("Quanto da origem em 1 unidade vendida:"), g);
        JPanel fator = new JPanel(new BorderLayout(6, 0));
        fator.add(txtFator, BorderLayout.WEST);
        fator.add(lblUnOrigem, BorderLayout.CENTER);
        g.gridx = 1; form.add(fator, g);
        JLabel dicaFator = new JLabel("Ex.: barril de 50 litros = 50;  barril de 10 litros = 10");
        dicaFator.setForeground(Color.GRAY);
        g.gridx = 2; g.gridwidth = 2; form.add(dicaFator, g); g.gridwidth = 1;
        txtFator.setToolTipText("Ex.: barril de 50 litros = 50; barril de 10 litros = 10");

        // linha 3: exemplo calculado; linha 4: explicacao (largura inteira)
        g.gridx = 0; g.gridwidth = 4; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
        g.gridy = 3;
        lblExemplo.setForeground(new Color(0, 90, 160));
        form.add(lblExemplo, g);
        g.gridy = 4;
        JLabel ajuda = new JLabel("<html><div style='width:620px'>Na venda (PDV, App de Vendas, orçamento) o sistema transfere da origem para o produto "
                + "vendido o que falta para ele não ficar negativo, e depois baixa a venda. Tudo vai para o Kardex (Fracionamento). "
                + "Item devolvido / venda cancelada volta para o produto vendido e é usado na próxima venda.</div></html>");
        ajuda.setForeground(Color.DARK_GRAY);
        form.add(ajuda, g);
        g.fill = GridBagConstraints.NONE; g.weightx = 0;

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton btnSalvar = new JButton("Salvar regra");
        JButton btnRemover = new JButton("Remover regra");
        JButton btnTransferir = new JButton("Transferir agora...");
        JButton btnFechar = new JButton("Fechar");
        btnSalvar.setFont(negrito);
        btnTransferir.setToolTipText("Passa estoque da origem para o produto vendido (ex.: barris enchidos antes, ou acertar saldo negativo)");
        botoes.add(btnSalvar); botoes.add(btnRemover); botoes.add(btnTransferir); botoes.add(btnFechar);
        g.gridy = 5; form.add(botoes, g);

        JPanel lista = new JPanel(new BorderLayout());
        lista.setBorder(new TitledBorder("Todas as regras (duplo clique abre)"));
        tabela.setRowHeight(22);
        tabela.setAutoCreateRowSorter(true);
        lista.add(new JScrollPane(tabela), BorderLayout.CENTER);

        raiz.add(form, BorderLayout.NORTH);
        raiz.add(lista, BorderLayout.CENTER);
        setContentPane(raiz);

        btnBuscar.addActionListener(e -> buscarOrigem());
        txtBusca.addActionListener(e -> buscarOrigem());
        btnBuscarProduto.addActionListener(e -> buscarProduto());
        txtBuscaProduto.addActionListener(e -> buscarProduto());
        txtFator.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { exemplo(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { exemplo(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { exemplo(); }
        });
        btnSalvar.addActionListener(e -> salvar());
        btnRemover.addActionListener(e -> remover());
        btnTransferir.addActionListener(e -> transferir());
        btnFechar.addActionListener(e -> dispose());
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || tabela.getSelectedRow() < 0) return;
                carregarProduto((Integer) modelo.getValueAt(tabela.convertRowIndexToModel(tabela.getSelectedRow()), 0));
            }
        });
    }

    private void carregarProduto(int controle) {
        produto = porControle(controle);
        origem = null;
        txtFator.setText("");
        txtBusca.setText("");
        if (produto == null) {
            lblProduto.setText("Produto " + controle + " nao encontrado");
        } else {
            lblProduto.setText(produto.codigoProduto + " - " + produto.descricao + "  (" + produto.unidade + ")   saldo " + ProdutoOrigem.fmt(produto.saldo));
            try {
                ProdutoOrigem.Regra r = ProdutoOrigem.carregar(controle);
                if (r != null) {
                    origem = porControle(r.origem);
                    txtFator.setText(ProdutoOrigem.fmt(r.fator));
                }
            } catch (Exception e) {
                erro(e);
            }
        }
        mostrarOrigem();
    }

    private void buscarOrigem() {
        EstoqueMateriaisRepository.Produto p = escolher(txtBusca, "Escolha o produto que tem o estoque:", produto == null ? 0 : produto.controle);
        if (p == null) return;
        origem = p;
        mostrarOrigem();
        txtFator.requestFocus();
    }

    /** 1.28.1: escolhe o produto vendido aqui mesmo (tela aberta sem produto carregado). */
    private void buscarProduto() {
        EstoqueMateriaisRepository.Produto p = escolher(txtBuscaProduto, "Escolha o produto vendido (ex.: o barril):", 0);
        if (p == null) return;
        carregarProduto(p.controle);
        txtBusca.requestFocus();
    }

    private EstoqueMateriaisRepository.Produto escolher(JTextField campo, String pergunta, int excluir) {
        String t = campo.getText().trim();
        if (t.isEmpty()) { campo.requestFocus(); return null; }
        try {
            List<EstoqueMateriaisRepository.Produto> l = new EstoqueMateriaisRepository().pesquisar(t);
            if (excluir > 0) l.removeIf(p -> p.controle == excluir);
            if (l.isEmpty()) { JOptionPane.showMessageDialog(this, "Nenhum produto encontrado."); return null; }
            if (l.size() == 1) return l.get(0);
            Object[] op = l.toArray();
            return (EstoqueMateriaisRepository.Produto) JOptionPane.showInputDialog(this, pergunta,
                    "Produto origem", JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
        } catch (Exception e) {
            erro(e);
            return null;
        }
    }

    private void mostrarOrigem() {
        if (origem == null) {
            lblOrigem.setText("(nenhuma)");
            lblUnOrigem.setText("");
        } else {
            lblOrigem.setText(origem.codigoProduto + " - " + origem.descricao + "  (saldo " + ProdutoOrigem.fmt(origem.saldo) + " " + origem.unidade + ")");
            lblUnOrigem.setText(origem.unidade);
        }
        exemplo();
    }

    private void exemplo() {
        double f = fator();
        if (produto == null || origem == null || !(f > 0)) { lblExemplo.setText(" "); return; }
        lblExemplo.setText("Ex.: vendeu 2 " + produto.unidade + " de " + produto.descricao + "  ->  baixa " + ProdutoOrigem.fmt(2 * f) + " "
                + origem.unidade + " de " + origem.descricao + " (saldo " + ProdutoOrigem.fmt(origem.saldo) + " -> "
                + ProdutoOrigem.fmt(origem.saldo - 2 * f) + ")");
    }

    private double fator() {
        String t = txtFator.getText().trim();
        if (t.indexOf(',') >= 0) t = t.replace(".", "").replace(',', '.');
        try { return Double.parseDouble(t); } catch (Exception e) { return Double.NaN; }
    }

    private void salvar() {
        if (produto == null) { JOptionPane.showMessageDialog(this, "Busque o produto vendido (ex.: o barril) no primeiro campo, ou de duplo clique na lista."); return; }
        if (origem == null) { JOptionPane.showMessageDialog(this, "Busque o produto origem (o que tem o estoque)."); txtBusca.requestFocus(); return; }
        double f = fator();
        if (!(f > 0)) { JOptionPane.showMessageDialog(this, "Informe quanto da origem vai em 1 unidade (ex.: 50)."); txtFator.requestFocus(); return; }
        try {
            ProdutoOrigem.salvar(produto.controle, origem.controle, f, usuario);
            JOptionPane.showMessageDialog(this, "Regra gravada:\n" + produto.descricao + " tira " + ProdutoOrigem.fmt(f) + " " + origem.unidade
                    + " de " + origem.descricao + " a cada unidade vendida.");
            recarregarTabela();
        } catch (Exception e) {
            erro(e);
        }
    }

    private void remover() {
        if (produto == null) return;
        if (JOptionPane.showConfirmDialog(this, "Remover a regra de " + produto.descricao + "?\nAs vendas passam a baixar so o proprio produto.",
                "Remover regra", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            ProdutoOrigem.remover(produto.controle);
            origem = null;
            txtFator.setText("");
            mostrarOrigem();
            recarregarTabela();
        } catch (Exception e) {
            erro(e);
        }
    }

    private void transferir() {
        if (produto == null) return;
        try {
            ProdutoOrigem.Regra r = ProdutoOrigem.carregar(produto.controle);
            if (r == null) { JOptionPane.showMessageDialog(this, "Salve a regra primeiro."); return; }
            String sug = produto.saldo < 0 ? ProdutoOrigem.fmt(-produto.saldo) : "";
            String t = (String) JOptionPane.showInputDialog(this, "Quantas unidades de " + r.descricao + " passar da origem?\n"
                    + "(cada uma tira " + ProdutoOrigem.fmt(r.fator) + " " + r.origemUnidade + " de " + r.origemDescricao + ")"
                    + (produto.saldo < 0 ? "\nO saldo esta negativo (" + ProdutoOrigem.fmt(produto.saldo) + "): " + sug + " zera." : ""),
                    "Transferir da origem", JOptionPane.QUESTION_MESSAGE, null, null, sug);
            if (t == null) return;
            t = t.trim();
            if (t.indexOf(',') >= 0) t = t.replace(".", "").replace(',', '.');
            double q = Double.parseDouble(t);
            if (JOptionPane.showConfirmDialog(this, "Transferir " + ProdutoOrigem.fmt(q) + " " + r.unidade + " para " + r.descricao + "?\n"
                    + "Baixa " + ProdutoOrigem.fmt(q * r.fator) + " " + r.origemUnidade + " de " + r.origemDescricao + ".",
                    "Confirmar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            ProdutoOrigem.transferirManual(produto.controle, q, usuario, "Transferencia pela tela Produto origem");
            carregarProduto(produto.controle);
            recarregarTabela();
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Quantidade invalida.");
        } catch (Exception e) {
            erro(e);
        }
    }

    private void recarregarTabela() {
        modelo.setRowCount(0);
        try {
            regras = ProdutoOrigem.listar(0);
            for (ProdutoOrigem.Regra r : regras) {
                modelo.addRow(new Object[]{r.controle, r.codigo + " - " + r.descricao, r.unidade, ProdutoOrigem.fmt(r.saldo),
                        r.origemCodigo + " - " + r.origemDescricao, ProdutoOrigem.fmt(r.fator) + " " + r.origemUnidade.trim(),
                        ProdutoOrigem.fmt(r.origemSaldo), r.atualizado + (r.usuario.isEmpty() ? "" : " " + r.usuario)});
            }
        } catch (Exception e) {
            erro(e);
        }
    }

    private static EstoqueMateriaisRepository.Produto porControle(int controle) {
        try {
            for (EstoqueMateriaisRepository.Produto p : new EstoqueMateriaisRepository().pesquisar(String.valueOf(controle)))
                if (p.controle == controle) return p;
        } catch (Exception ignored) { }
        return null;
    }

    private void erro(Exception e) {
        JOptionPane.showMessageDialog(this, e.getMessage() == null ? e.toString() : e.getMessage(), "Produto origem", JOptionPane.WARNING_MESSAGE);
    }
}
