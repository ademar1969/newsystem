package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** Busca de cliente ou produto: digite, setas, Enter escolhe. */
public class DialogoBusca<T> extends JDialog {

    interface Busca<T> { List<T> buscar(String termo) throws Exception; }
    interface Linha<T> { Object[] linha(T t); }

    private final JTextField txt = new JTextField(30);
    private final DefaultTableModel modelo;
    private final JTable tabela;
    private final List<T> lista = new ArrayList<>();
    private final Busca<T> busca;
    private final Linha<T> linha;
    private T escolhido;

    private DialogoBusca(Component pai, String titulo, String[] colunas, int[] larguras, int[] direita,
                         Busca<T> busca, Linha<T> linha, String termoInicial) {
        super(SwingUtilities.getWindowAncestor(pai), titulo, ModalityType.APPLICATION_MODAL);
        this.busca = busca;
        this.linha = linha;
        modelo = Ui.modelo(colunas);
        tabela = Ui.tabela(modelo, larguras, direita);

        JPanel topo = new JPanel(new BorderLayout(6, 0));
        topo.add(new JLabel("Buscar:"), BorderLayout.WEST);
        topo.add(txt, BorderLayout.CENTER);
        txt.setText(termoInicial == null ? "" : termoInicial);
        txt.addActionListener(e -> {
            if (modelo.getRowCount() == 1) { tabela.setRowSelectionInterval(0, 0); escolher(); }
            else consultar();
        });
        txt.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_DOWN && modelo.getRowCount() > 0) {
                    tabela.requestFocusInWindow();
                    tabela.setRowSelectionInterval(0, 0);
                }
            }
        });
        // busca enquanto digita (espera uma pausa de 350 ms)
        javax.swing.Timer espera = new javax.swing.Timer(350, e -> consultar());
        espera.setRepeats(false);
        txt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
        });
        tabela.getActionMap().put("abrir", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { escolher(); }
        });
        tabela.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) escolher(); }
        });
        JButton ok = Ui.icone(Ui.botaoPrincipal("Escolher"), Icones.Tipo.CONFIRMAR);
        JButton cancelar = Ui.botao("Cancelar", Icones.Tipo.CANCELAR);
        ok.addActionListener(e -> escolher());
        cancelar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(new JLabel("<html><small>Enter escolhe • setas navegam • Esc fecha</small></html>"));
        bts.add(ok);
        bts.add(cancelar);

        JPanel conteudo = new JPanel(new BorderLayout(6, 6));
        conteudo.add(topo, BorderLayout.NORTH);
        conteudo.add(new JScrollPane(tabela), BorderLayout.CENTER);
        setContentPane(Ui.janela(conteudo, bts));
        Ui.atalho(getRootPane(), KeyEvent.VK_ESCAPE, 0, this::dispose);
        setSize(760, 460);
        setLocationRelativeTo(pai);
        consultar();
    }

    private void consultar() {
        String termo = txt.getText();
        Ui.segundoPlano(this, () -> busca.buscar(termo), r -> {
            lista.clear();
            lista.addAll(r);
            modelo.setRowCount(0);
            for (T t : r) modelo.addRow(linha.linha(t));
            if (!r.isEmpty()) tabela.setRowSelectionInterval(0, 0);
        }, "Erro na busca");
    }

    private void escolher() {
        int i = Ui.linha(tabela);
        if (i < 0) return;
        escolhido = lista.get(i);
        dispose();
    }

    /** 1.34.0: cliente do NewSystem (tabela cadastro) por nome, CPF/CNPJ ou código. */
    public static Cliente cliente(Component pai, String termo) {
        faturamento.FaturamentoRepository repo = new faturamento.FaturamentoRepository();
        DialogoBusca<faturamento.FaturamentoRepository.ClienteResumo> d = new DialogoBusca<>(pai, "Escolher cliente",
                new String[]{"Cód.", "Nome", "CPF / CNPJ", "Cidade"}, new int[]{60, 300, 130, 160}, new int[]{0},
                repo::buscarClientes, c -> new Object[]{c.id, c.nome, Fmt.documento(c.documento), c.cidade}, termo);
        d.setVisible(true);
        if (d.escolhido == null) return null;
        Cliente c = new Cliente();
        c.id = d.escolhido.id;
        c.nome = d.escolhido.nome;
        c.cpfCnpj = d.escolhido.documento == null ? "" : d.escolhido.documento.replaceAll("[^0-9]", "");
        c.municipio = d.escolhido.cidade;
        return c;
    }

    /** 1.34.0: fornecedor do NewSystem (o mesmo cadastro da Entrada de NF-e) por nome, fantasia ou CNPJ. */
    /** FI04: bem de consumo (BC01). */
    public static BemConsumo bem(Component pai, String termo) {
        BemConsumoDAO dao = new BemConsumoDAO();
        DialogoBusca<BemConsumo> d = new DialogoBusca<>(pai, "Escolher bem de consumo",
                new String[]{"Código", "Descrição", "Un", "Categoria", "Saldo", "Último custo"}, new int[]{70, 300, 40, 160, 70, 90}, new int[]{4, 5},
                t -> dao.buscar(t, true), b -> new Object[]{b.codigo, b.descricao, b.unidade, b.categoria, Fmt.qtd(b.saldo), Fmt.moeda(b.ultimoCusto)}, termo);
        d.setVisible(true);
        return d.escolhido;
    }

    public static Fornecedor fornecedor(Component pai, String termo) {
        entrada.FornecedorRepository repo = new entrada.FornecedorRepository();
        DialogoBusca<String[]> d = new DialogoBusca<>(pai, "Escolher fornecedor  (CNPJ, nome, parte do nome ou fantasia)",
                new String[]{"CPF / CNPJ", "Razão social / nome", "Fantasia", "Cidade / UF"}, new int[]{130, 280, 170, 150}, new int[]{},
                repo::listar, f -> new Object[]{Fmt.documento(f[0].replaceAll("[^0-9]", "")), f[1], f[2], f[3] + (f[4].isEmpty() ? "" : "/" + f[4])}, termo);
        d.setSize(820, 480);
        d.setLocationRelativeTo(pai);
        d.setVisible(true);
        if (d.escolhido == null) return null;
        Fornecedor f = new Fornecedor();
        f.cpfCnpj = d.escolhido[0].replaceAll("[^0-9]", "");
        f.nome = d.escolhido[1];
        f.fantasia = d.escolhido[2];
        f.municipio = d.escolhido[3];
        f.uf = d.escolhido[4];
        return f;
    }

    /** Cliente escolhido (o que o financeiro precisa). */
    public static class Cliente {
        public int id;
        public String nome = "", cpfCnpj = "", municipio = "", uf = "";
    }

    /** Fornecedor escolhido (o que o financeiro precisa). */
    public static class Fornecedor {
        public int id;
        public String nome = "", fantasia = "", cpfCnpj = "", municipio = "", uf = "";
    }
}
