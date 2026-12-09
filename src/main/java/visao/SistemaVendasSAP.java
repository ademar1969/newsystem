package visao;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/*abrirPopupBuscaCliente*/
/*btnAlterarCli*/
/*btnRelatorios*/
/*JMenuBar CREDIARIO*/
/**
 * LocalizarTabelaClientes carregarClienteSelecionado
 * filtrarProdutosMateriaisEstoque
 */

public class SistemaVendasSAP extends JFrame {

    // Configurações do Banco de Dados Dinâmicas (Lidas do XML)
    // Preenchidos pelo util.Conexao (configuracao.xml na pasta do sistema; <servidor> ou <host>)
    public static String DB_URL = util.Conexao.getUrl();
    public static String DB_USER = util.Conexao.getUsuario();
    public static String DB_PASS = util.Conexao.getSenha();
    // Em SistemaVendasSAP.java

    public static String perfilAcessoLogado = "1"; // Ou int perfilAcessoLogado = 1;

    // Cores Padrão SAP (SAP Fiori / Classic Theme)
    public final Color SAP_BLUE_DARK = new Color(10, 42, 74);
    public final Color SAP_BLUE_HEADER = new Color(30, 80, 130);
    public final Color SAP_BG_LIGHT = new Color(240, 243, 246);
    public final Color SAP_BTN_GREEN = new Color(40, 140, 60);
    public final Color SAP_BTN_RED = new Color(180, 40, 40);

    // Controle de Pisca-Pisca (Timer)
    public Timer timerPisca;
    public boolean piscaVisivel = true;

    // Liberação de desconto excedente: o operador seleciona um administrador da
    // tabela usuario e ele digita a própria senha (AutorizacaoAdmin). Sem senha fixa no código.
    /** Nome do administrador que autorizou a última liberação (para auditoria/log). */
    public String adminAutorizadorDesconto = null;

    // Variáveis da Sessão
    public String usuarioLogado = "ADMIN";

    // Componentes Gerais / Abas
    public JTabbedPane tabbedPane;

    // Componentes da Venda - Header
    public JTextField txtOperador;
    public JTextField txtCliNome, txtCliDoc, txtCliTel, txtCliEmail, txtCliEnd, txtCliComplemento, txtCliBairro, txtCliCep, txtCliCidadeUf, txtCliTipo, txtCliStatus;

    // Componentes da Ficha do Cliente (Acessíveis externamente)
    public JTextField txtBuscaCliente;
    public JTextField txtCpfCnpj, txtRgIe, txtNome, txtTelefone, txtEmail, txtEndereco, txtBairro, txtCidade, txtEstado, txtCep, txtComplemento;
    /** Codigo IBGE do municipio (cadastro.cod_municipio) - obrigatorio na NF-e. */
    public JTextField txtIbge;


    // Componentes da Venda - Header

    public JTextField txtCliCodigo; // <-- ADICIONE ESTA LINHA CASO NÃO EXISTA

    // ... restante da classe


    public JComboBox<String> cbTipoPessoa, cbStatusCliente;
    public JLabel lblStatusDoc;

    // Guarda o ID real do cliente carregado na Ficha (via popup de busca), para não se perder ao ir p/ Dados da Venda (F3)
    protected int idClienteCarregadoNaFicha = 0;

    // Guarda o ID real do cliente efetivamente selecionado para a venda.
    // ID 1 = Consumidor Padrão.
    protected int idClienteSelecionadoVenda = 1;

    // Componentes de Produtos e Pedido
    public JTextField txtFiltroProd;
    public JTable gridProdutos;
    public DefaultTableModel tableModelProdutos;
    public JTable gridItensPedido;
    public DefaultTableModel tableModelItens;
    public JLabel lblTotalPedido;
    public double totalVenda = 0.00;

    // Base de Dados de Produtos em Memória
    public Object[][] baseProdutos;

    // Base de Dados Fictícia de Clientes (Fallback)
    public Object[][] baseClientes = {
            {"CLIENTE PADRÃO - CONSUMIDOR FINAL", "000.000.000-00", "(00) 0000-0000", "CONSUMIDOR@AGGM.COM", "BALCÃO DE VENDAS", "CENTRO", "SÃO PAULO", "SP", "01000-000", "", "Cliente", "Ativo"}
    };

    public SistemaVendasSAP() {
        setTitle("Sistema de Vendas PDV - Interface AGGM SD [ESC: Ir p/ Busca | F1: Nova Venda | F2: Ficha Cliente | F3: Selecionar p/ Venda | F12: Finalizar]");
        setSize(1280, 768);
        setMinimumSize(new Dimension(1024, 700));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        carregarConfiguracoesXML();
        carregarProdutosDoBanco();

        add(criarPainelSuperior(), BorderLayout.NORTH);
        add(criarPainelCentral(), BorderLayout.CENTER);
        add(criarPainelInferior(), BorderLayout.SOUTH);

        configurarAtalhosTeclado();
        iniciarTimerPisca();
    }

    public void carregarConfiguracoesXML() {
        // Antes lia so a tag <host>: com <servidor> o host ficava vazio e o driver ia para localhost.
        util.Conexao.carregar();
        DB_URL = util.Conexao.getUrl();
        DB_USER = util.Conexao.getUsuario();
        DB_PASS = util.Conexao.getSenha();
        System.out.println("Banco: " + util.Conexao.descricao());
    }

    public String getTagValue(String tag, Element element) {
        try {
            return element.getElementsByTagName(tag).item(0).getTextContent().trim();
        } catch (Exception e) {
            return "";
        }
    }

    public void carregarProdutosDoBanco() {
        List<Object[]> lista = new ArrayList<>();
        String sql = "SELECT * FROM produtos";
        java.util.Map<String, String[]> localizacoes = carregarLocalizacoes();

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            util.ProdutoAtivo.garantir(conn);   // 1.9.5: produto inativo não aparece para vender
            while (rs.next()) {
                if (!util.ProdutoAtivo.ativo(rs)) continue;
                String codigo = getValOrEmpty(rs, "controle", "id", "codigo", "codigo_produto");
                String ean = getValOrEmpty(rs, "codigo_barras", "ean", "ean13");
                String descricao = getValOrEmpty(rs, "descricao", "nome", "produto");
                double precoTabela = getDoubleOrZero(rs, "preco_venda", "preco", "valor");
                double precoMinimo = getDoubleOrZero(rs, "preco_margem", "preco_minimo");
                double precoCusto = getDoubleOrZero(rs, "custo", "preco_custo");
                String produtoRef = getValOrEmpty(rs, "produto", "codigo_produto", "referencia");
                double estoque = getDoubleOrZero(rs, "saldo_estoque", "saldoestoque", "estoque", "quantidade", "qtd");

                // preco_margem = preço de venda sugerido (preço + 5%). Se o cadastro estiver sem ele, calcula.
                if (precoMinimo <= 0) {
                    precoMinimo = ControlePreco.precoMargemPadrao(precoTabela);
                }

                String[] loc = localizacoes.getOrDefault(codigo, new String[]{"", "", "", ""});
                lista.add(new Object[]{
                        codigo,
                        ean,
                        descricao.toUpperCase(),
                        precoTabela,
                        precoMinimo,
                        estoque,
                        precoCusto,  // prod[6] = custo
                        produtoRef,  // prod[7] = produto
                        loc[0],      // prod[8]  = armazém
                        loc[1],      // prod[9]  = corredor
                        loc[2],      // prod[10] = prateleira
                        loc[3]       // prod[11] = posição
                });
            }
        } catch (Exception e) {
            System.err.println("Erro ao carregar produtos do banco de dados: " + e.getMessage());
        }

        baseProdutos = lista.toArray(new Object[0][0]);
    }

    public String getValOrEmpty(ResultSet rs, String... colNames) {
        for (String col : colNames) {
            try {
                String val = rs.getString(col);
                if (val != null) return val;
            } catch (Exception ignored) {}
        }
        return "";
    }

    public double getDoubleOrZero(ResultSet rs, String... colNames) {
        for (String col : colNames) {
            try {
                double val = rs.getDouble(col);
                if (!rs.wasNull()) {
                    return val;
                }
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    /** Localização de cada produto (Cadastro de Produtos → Localização). Chave = controle. */
    public java.util.Map<String, String[]> carregarLocalizacoes() {
        java.util.Map<String, String[]> mapa = new java.util.HashMap<>();
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT controle, armazem, corredor, prateleira, posicao FROM produto_complemento")) {
            while (rs.next()) {
                mapa.put(rs.getString(1), new String[]{
                        nvlLoc(rs.getString(2)), nvlLoc(rs.getString(3)),
                        nvlLoc(rs.getString(4)), nvlLoc(rs.getString(5))});
            }
        } catch (Exception e) {
            // tabela ainda não criada: a grid mostra a localização em branco
            System.err.println("Localização dos produtos não carregada: " + e.getMessage());
        }
        return mapa;
    }

    private static String nvlLoc(String s) { return s == null ? "" : s.trim(); }

    /** Valor do produto na posição i (vazio se o registro não tiver essa informação). */
    private static Object campoProd(Object[] prod, int i) {
        return prod != null && prod.length > i && prod[i] != null ? prod[i] : "";
    }

    /** Uma linha da grid Consulta de Materiais (mesma ordem das colunas). */
    public Object[] linhaGridProduto(Object[] prod) {
        return new Object[]{
                prod[2],                                  // Descrição do Material
                String.format("%.2f", (Double) prod[4]),  // Preço Venda (Margem) = preco_margem
                String.format("%.2f", (Double) prod[3]),  // Preço Mínimo = preco (limite com senha)
                prod[5],                                  // Estoque
                prod[0],                                  // Controle
                campoProd(prod, 7),                       // Código Produto (codigo_produto)
                prod[1],                                  // EAN
                campoProd(prod, 8),                       // Armazém
                campoProd(prod, 9),                       // Corredor
                campoProd(prod, 10),                      // Prateleira
                campoProd(prod, 11)                       // Posição
        };
    }

    /**
     * Descrição do Material com a largura do MAIOR texto da lista (sem cortar),
     * deixando o restante da largura para as demais colunas.
     */
    public void ajustarLarguraDescricaoProdutos() {
        if (gridProdutos == null || baseProdutos == null) return;
        FontMetrics fm = gridProdutos.getFontMetrics(gridProdutos.getFont());
        int maior = fm.stringWidth("Descrição do Material");
        for (Object[] prod : baseProdutos) {
            if (prod[2] != null) maior = Math.max(maior, fm.stringWidth(prod[2].toString()));
        }
        // 1.9.8: a coluna se ajusta ao tamanho da MAIOR descrição; as outras colunas são justas ao título.
        // 1.9.9: em tela menor ela encolhe para caber (as outras colunas continuam visíveis); o texto
        // completo aparece passando o mouse.
        larguraMaiorDescricao = Math.max(maior + 18, 220);
        gridProdutos.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        if (!ouvindoTamanhoGridProdutos && gridProdutos.getParent() instanceof JViewport) {
            ouvindoTamanhoGridProdutos = true;
            gridProdutos.getParent().addComponentListener(new ComponentAdapter() {
                @Override public void componentResized(ComponentEvent e) { aplicarLarguraDescricao(); }
            });
        }
        aplicarLarguraDescricao();
    }

    private int larguraMaiorDescricao = 260;
    private boolean ouvindoTamanhoGridProdutos = false;

    /** Descrição = maior descrição, mas sem passar do espaço que sobra na tela (mínimo 200). */
    private void aplicarLarguraDescricao() {
        if (gridProdutos == null) return;
        javax.swing.table.TableColumnModel cm = gridProdutos.getColumnModel();
        int outras = 0;
        for (int i = 1; i < cm.getColumnCount(); i++) outras += cm.getColumn(i).getWidth() > 0 ? cm.getColumn(i).getWidth() : cm.getColumn(i).getPreferredWidth();
        int visivel = gridProdutos.getParent() instanceof JViewport ? gridProdutos.getParent().getWidth() : 0;
        int largura = larguraMaiorDescricao;
        if (visivel > 0) largura = Math.max(200, Math.min(larguraMaiorDescricao, visivel - outras - 2));
        javax.swing.table.TableColumn col = cm.getColumn(0);
        if (col.getWidth() == largura && col.getMaxWidth() == largura) return;
        col.setMinWidth(largura);
        col.setMaxWidth(largura);
        col.setPreferredWidth(largura);
        col.setWidth(largura);
    }

    public void iniciarTimerPisca() {
        System.out.println("[PDV] Versão com validação de preço/custo e observação piscante carregada (22/09/2026)");
        timerPisca = new Timer(500, e -> {
            piscaVisivel = !piscaVisivel;
            if (gridItensPedido != null) {
                gridItensPedido.repaint();
            }
        });
        timerPisca.start();
    }

    @Override
    public void dispose() {
        if (timerPisca != null && timerPisca.isRunning()) {
            timerPisca.stop();
        }
        super.dispose();
    }

    public void configurarAtalhosTeclado() {
        JRootPane rootPane = this.getRootPane();

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "atalhoEscBuscaProduto");
        rootPane.getActionMap().put("atalhoEscBuscaProduto", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { focarPesquisaProduto(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), "atalhoF1NovaVenda");
        rootPane.getActionMap().put("atalhoF1NovaVenda", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarNovaVendaF1(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "atalhoF2FichaCliente");
        rootPane.getActionMap().put("atalhoF2FichaCliente", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarAberturaFichaF2(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), "atalhoF3SelecionarCliente");
        rootPane.getActionMap().put("atalhoF3SelecionarCliente", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { executarSelecionarClienteParaVenda(); }
        });

        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0), "atalhoF12Finalizar");
        rootPane.getActionMap().put("atalhoF12Finalizar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { finalizarVenda(); }
        });
    }

    /**
     * TAB na Pesquisa -> Consulta de Materiais -> Itens do Pedido.
     * Nos Itens do Pedido: TAB desce uma linha (Shift+TAB sobe), já deixando a linha
     * selecionada para as teclas + e - alterarem a quantidade.
     */
    public void configurarNavegacaoTab() {
        KeyStroke tab = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0);
        KeyStroke shiftTab = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);

        // 1) Campo de pesquisa
        if (txtFiltroProd != null) {
            txtFiltroProd.setFocusTraversalKeysEnabled(false);
            txtFiltroProd.getInputMap(JComponent.WHEN_FOCUSED).put(tab, "TAB_PARA_MATERIAIS");
            txtFiltroProd.getActionMap().put("TAB_PARA_MATERIAIS", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { irParaConsultaMateriais(); }
            });
        }

        // 2) Grade de materiais / estoque
        if (gridProdutos != null) {
            gridProdutos.setFocusTraversalKeysEnabled(false);
            InputMap im = gridProdutos.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            im.put(tab, "TAB_PARA_ITENS");
            im.put(shiftTab, "SHIFT_TAB_PARA_PESQUISA");
            gridProdutos.getActionMap().put("TAB_PARA_ITENS", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { irParaItensPedido(); }
            });
            gridProdutos.getActionMap().put("SHIFT_TAB_PARA_PESQUISA", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { focarPesquisaProduto(); }
            });
        }

        // 3) Grade de itens do pedido
        if (gridItensPedido != null) {
            gridItensPedido.setFocusTraversalKeysEnabled(false);
            InputMap im = gridItensPedido.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            im.put(tab, "TAB_PROXIMO_ITEM");
            im.put(shiftTab, "SHIFT_TAB_ITEM_ANTERIOR");
            gridItensPedido.getActionMap().put("TAB_PROXIMO_ITEM", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { moverSelecaoItemPedido(+1); }
            });
            gridItensPedido.getActionMap().put("SHIFT_TAB_ITEM_ANTERIOR", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { moverSelecaoItemPedido(-1); }
            });
        }
    }

    public void irParaConsultaMateriais() {
        if (gridProdutos != null && gridProdutos.getRowCount() > 0) {
            gridProdutos.requestFocusInWindow();
            if (gridProdutos.getSelectedRow() == -1) {
                gridProdutos.setRowSelectionInterval(0, 0);
            }
        } else {
            irParaItensPedido();
        }
    }

    public void irParaItensPedido() {
        if (gridItensPedido == null || gridItensPedido.getRowCount() == 0) {
            focarPesquisaProduto();
            return;
        }
        gridItensPedido.requestFocusInWindow();
        if (gridItensPedido.getSelectedRow() == -1) {
            gridItensPedido.setRowSelectionInterval(0, 0); // topo = último lançado
        }
        gridItensPedido.setColumnSelectionInterval(0, 0);
    }

    public void moverSelecaoItemPedido(int passo) {
        if (gridItensPedido == null) return;
        int total = gridItensPedido.getRowCount();
        if (total == 0) {
            focarPesquisaProduto();
            return;
        }
        if (gridItensPedido.isEditing()) {
            gridItensPedido.getCellEditor().stopCellEditing();
        }
        int atual = gridItensPedido.getSelectedRow();
        int nova = (atual == -1) ? 0 : (atual + passo + total) % total; // dá a volta no fim da lista
        gridItensPedido.setRowSelectionInterval(nova, nova);
        gridItensPedido.setColumnSelectionInterval(0, 0);
        gridItensPedido.scrollRectToVisible(gridItensPedido.getCellRect(nova, 0, true));
    }

    /** 1.9.12: true enquanto o sistema limpa o campo de pesquisa sem refazer a grade. */
    private boolean limpandoPesquisa = false;
    /** 1.9.12: campo limpo pelo sistema depois de incluir: a grade continua usando a ultima pesquisa (termoDaGrade). */
    private boolean manterGradeAnterior = false;
    /** 1.9.12: ultimo texto pesquisado que montou a grade. */
    private String termoDaGrade = "";

    /**
     * 1.9.12: depois de incluir um item, o cursor volta para a pesquisa VAZIA, mas a grade continua com os produtos
     * da ultima pesquisa (ex.: as lixas). A grade so muda quando comecar a digitar outro produto.
     */
    public void limparPesquisaMantendoGrade() {
        if (txtFiltroProd == null) return;
        limpandoPesquisa = true;
        try { txtFiltroProd.setText(""); } finally { limpandoPesquisa = false; }
        manterGradeAnterior = true;
        if (tabbedPane != null) tabbedPane.setSelectedIndex(0);
        txtFiltroProd.requestFocusInWindow();
    }

    public void focarPesquisaProduto() {
        if (tabbedPane != null) tabbedPane.setSelectedIndex(0);
        if (txtFiltroProd != null) {
            txtFiltroProd.requestFocusInWindow();
            txtFiltroProd.selectAll();
        }
    }

    public void executarNovaVendaF1() {
        int qtdItens = tableModelItens != null ? tableModelItens.getRowCount() : 0;

        if (qtdItens > 0) {
            int opcao = JOptionPane.showConfirmDialog(
                    this,
                    "Existem itens digitados na venda atual.\nDeseja cancelar esta venda e iniciar uma NOVA VENDA?",
                    "Confirmação - Nova Venda (F1)",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );

            if (opcao != JOptionPane.YES_OPTION) return;

            tableModelItens.setRowCount(0);
            atualizarGridProdutos();
        }

        carregarClientePadrao();
        atualizarTotalVenda();
        focarPesquisaProduto();
    }

    public void executarAberturaFichaF2() {
        if (tabbedPane != null) {
            tabbedPane.setSelectedIndex(1);
            if (txtBuscaCliente != null) txtBuscaCliente.requestFocus();
        }
    }

    public void executarSelecionarClienteParaVenda() {

        // O F3 deve trabalhar somente com um cliente que foi realmente carregado
        // pela Ficha / Cadastro de Cliente. Isso evita cair no ID 1 por engano.
        this.idClienteSelecionadoVenda = this.idClienteCarregadoNaFicha;

        // 2. Atualiza os campos visíveis do cabeçalho
        if (txtCliCodigo != null) {
            txtCliCodigo.setText(String.valueOf(this.idClienteSelecionadoVenda));
        }

        txtCliNome.setText(txtNome.getText());
        txtCliDoc.setText(txtCpfCnpj.getText());

        if (idClienteCarregadoNaFicha <= 0) {
            JOptionPane.showMessageDialog(
                    this,
                    "Nenhum cliente válido foi carregado na Ficha / Cadastro de Cliente!\n" +
                            "Use o botão Buscar (Popup) e selecione o cliente antes de pressionar F3.",
                    "Aviso",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        if (cbStatusCliente != null && cbStatusCliente.getSelectedItem() != null &&
                "Inativo".equalsIgnoreCase(cbStatusCliente.getSelectedItem().toString())) {
            JOptionPane.showMessageDialog(this, "Não é possível selecionar cliente INATIVO!", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (txtNome != null && txtNome.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nenhum cliente carregado para selecionar para a venda!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // =========================================================
        // CORREÇÃO PRINCIPAL:
        // transfere o ID que veio do popup da ficha para a venda.
        // Exemplo: 585 - ADEMAR GONCALVES DE OLIVEIRA
        // =========================================================
        idClienteSelecionadoVenda = idClienteCarregadoNaFicha;

        txtCliNome.setText(txtNome.getText().trim());
        txtCliDoc.setText(txtCpfCnpj.getText().trim());
        txtCliTel.setText(txtTelefone.getText().trim());
        txtCliEmail.setText(txtEmail.getText().trim());
        txtCliEnd.setText(txtEndereco.getText().trim());
        txtCliComplemento.setText(txtComplemento.getText().trim());
        txtCliBairro.setText(txtBairro.getText().trim());
        txtCliCep.setText(txtCep.getText().trim());
        txtCliCidadeUf.setText(txtCidade.getText().trim() + "/" + txtEstado.getText().trim());
        txtCliTipo.setText(cbTipoPessoa.getSelectedItem() != null ? cbTipoPessoa.getSelectedItem().toString() : "");
        txtCliStatus.setText(cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "");

        focarPesquisaProduto();

        JOptionPane.showMessageDialog(
                this,
                "Cliente selecionado com sucesso para a venda!\n\n" +
                        "ID: " + idClienteSelecionadoVenda + "\n" +
                        "Nome: " + txtCliNome.getText() + "\n" +
                        "CPF/CNPJ: " + txtCliDoc.getText(),
                "Cliente Selecionado",
                JOptionPane.INFORMATION_MESSAGE
        );
    }

    // =========================================================
    // CEP / CÓDIGO IBGE (NF-e direto na SEFAZ precisa do cMun)
    // =========================================================

    /**
     * Busca o CEP da ficha na internet e preenche cidade, UF e código IBGE (e rua/bairro se estiverem vazios).
     * @param avisar true = mostra mensagem (botão CEP); false = silencioso (ao sair do campo CEP)
     */
    public void buscarCepParaFicha(boolean avisar) {
        String cep = txtCep.getText();
        if (cep.replaceAll("[^0-9]", "").length() != 8) {
            if (avisar) JOptionPane.showMessageDialog(this, "Digite o CEP com 8 números.", "CEP", JOptionPane.WARNING_MESSAGE);
            txtCep.requestFocusInWindow();
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<consulta.CepService.Endereco, Void>() {
            @Override protected consulta.CepService.Endereco doInBackground() throws Exception {
                return consulta.CepService.consultar(cep);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                consulta.CepService.Endereco e;
                try {
                    e = get();
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    if (avisar) JOptionPane.showMessageDialog(SistemaVendasSAP.this, c.getMessage()
                            + "\n\nSe não tiver internet, digite o código IBGE da cidade no campo IBGE.", "CEP", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                txtCep.setText(consulta.CepService.formatar(e.cep));
                if (txtEndereco.getText().trim().isEmpty() && !e.logradouro.isEmpty()) {
                    txtEndereco.setText(e.logradouro + ", ");
                }
                if (txtBairro.getText().trim().isEmpty() && !e.bairro.isEmpty()) txtBairro.setText(e.bairro.toUpperCase());
                txtCidade.setText(e.cidade.toUpperCase());
                txtEstado.setText(e.uf);
                if (!e.ibge.isEmpty()) txtIbge.setText(e.ibge);
                if (avisar) {
                    JOptionPane.showMessageDialog(SistemaVendasSAP.this, "CEP " + consulta.CepService.formatar(e.cep) + ":\n" + e
                                    + (e.ibge.isEmpty() ? "\n\nO código IBGE não veio: digite no campo IBGE." : "")
                                    + "\n\nConfira e clique em Incluir ou Alterar para gravar.",
                            "CEP", JOptionPane.INFORMATION_MESSAGE);
                }
                if (txtEndereco.getText().trim().endsWith(",")) {
                    txtEndereco.requestFocusInWindow();
                    txtEndereco.setCaretPosition(txtEndereco.getText().length());
                }
            }
        }.execute();
    }

    /** Código IBGE para gravar: o digitado ou, se vazio, procurado pelo CEP / cidade (pode usar a internet). */
    private String ibgeParaGravar() {
        String atual = txtIbge.getText().replaceAll("[^0-9]", "");
        if (fiscal.CodigoMunicipio.valido(atual)) return atual;
        if (txtCidade.getText().trim().isEmpty() && txtCep.getText().replaceAll("[^0-9]", "").length() != 8) return "";
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            String cod = fiscal.CodigoMunicipio.resolver(txtCep.getText(), txtCidade.getText(), txtEstado.getText());
            if (fiscal.CodigoMunicipio.valido(cod)) txtIbge.setText(cod);
            return fiscal.CodigoMunicipio.valido(cod) ? cod : "";
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private String avisoIbge(String ibge) {
        if (fiscal.CodigoMunicipio.valido(ibge) || txtCidade.getText().trim().isEmpty()) return "";
        return "\n\nATENÇÃO: o código IBGE da cidade não foi encontrado (sem internet?).\n"
                + "Sem ele a NF-e não é emitida. Clique em CEP para buscar, ou digite o código no campo IBGE.";
    }

    public JTextField criarCampoSomenteLeitura(int colunas) {
        JTextField tf = new JTextField(colunas);
        tf.setEditable(false);
        tf.setBackground(new Color(245, 245, 245));
        tf.setFont(new Font("SansSerif", Font.PLAIN, 11));
        return tf;
    }

    /**
     * Consulta o CNPJ digitado na Receita Federal e preenche a Ficha do Cliente com os dados confirmados.
     * Não grava nada: o usuário confere e clica em Incluir (cliente novo) ou Alterar.
     * @return true se a ficha foi preenchida.
     */
    public boolean consultarReceitaParaFicha() {
        if (txtCpfCnpj == null) return false;
        consulta.DadosCnpj d = consulta.DialogoConsultaCnpj.consultar(this, txtCpfCnpj.getText());
        if (d == null) return false;

        // Ficha com cliente já carregado: confirma antes de trocar os dados
        if (idClienteCarregadoNaFicha > 0 && !txtNome.getText().trim().isEmpty()) {
            int op = JOptionPane.showConfirmDialog(this,
                    "Substituir os dados da ficha de '" + txtNome.getText().trim() + "' pelos dados da Receita?\n"
                            + "(Telefone e e-mail só são trocados se a Receita informar.)",
                    "Consulta CNPJ", JOptionPane.YES_NO_OPTION);
            if (op != JOptionPane.YES_OPTION) return false;
        }

        txtCpfCnpj.setText(d.cnpjFormatado());
        preencherSeInformado(txtNome, d.razaoSocial);
        preencherSeInformado(txtRgIe, d.inscricaoEstadual);
        preencherSeInformado(txtTelefone, d.telefone);
        preencherSeInformado(txtEmail, d.email);
        preencherSeInformado(txtEndereco, d.enderecoComNumero());
        preencherSeInformado(txtBairro, d.bairro);
        preencherSeInformado(txtCidade, d.cidade);
        preencherSeInformado(txtEstado, d.uf);
        preencherSeInformado(txtCep, d.cepFormatado());
        if (txtComplemento != null) txtComplemento.setText(d.complemento);
        if (txtIbge != null) {
            if (fiscal.CodigoMunicipio.valido(d.codigoIbge)) txtIbge.setText(d.codigoIbge);
            else txtIbge.setText(fiscal.CodigoMunicipio.resolver(d.cep, d.cidade, d.uf));
        }
        if (cbStatusCliente != null) cbStatusCliente.setSelectedItem(d.ativa() ? "Ativo" : "Inativo");

        String falta = d.inscricaoEstadual.isEmpty() ? "\n\nA Inscrição Estadual não veio na consulta: confira no Sintegra e "
                + "preencha o campo RG/IE (ou ISENTO)." : "";
        String acao = idClienteCarregadoNaFicha > 0 ? "Alterar" : "Incluir";
        JOptionPane.showMessageDialog(this, "Ficha preenchida com os dados da Receita Federal.\n"
                        + "Confira e clique em " + acao + " para gravar." + falta,
                "Consulta CNPJ", d.ativa() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        txtNome.requestFocusInWindow();
        txtNome.setCaretPosition(0);
        return true;
    }

    private static void preencherSeInformado(JTextField campo, String valor) {
        if (campo == null || valor == null || valor.trim().isEmpty()) return;
        campo.setText(valor.trim());
        campo.setCaretPosition(0);
    }

    public void validarEmTempoReal() {
        if (txtCpfCnpj == null || lblStatusDoc == null) return;
        String doc = txtCpfCnpj.getText().replaceAll("\\D", "");
        if (doc.length() == 11 || doc.length() == 14) {
            lblStatusDoc.setText("VÁLIDO");
            lblStatusDoc.setForeground(new Color(0, 130, 0));
        } else {
            lblStatusDoc.setText("Status Doc");
            lblStatusDoc.setForeground(Color.GRAY);
        }
    }

    public void carregarClientePadrao() {
        // Consumidor Padrão = ID 1
        idClienteCarregadoNaFicha = 1;
        idClienteSelecionadoVenda = 1;

        if (baseClientes.length > 0) {
            Object[] cli = baseClientes[0];
            if (txtCliNome != null) txtCliNome.setText(cli[0].toString());
            if (txtCliDoc != null) txtCliDoc.setText(cli[1].toString());
            if (txtCliTel != null) txtCliTel.setText(cli[2].toString());
            if (txtCliEmail != null) txtCliEmail.setText(cli[3].toString());
            if (txtCliEnd != null) txtCliEnd.setText(cli[4].toString());
            if (txtCliBairro != null) txtCliBairro.setText(cli[5].toString());
            if (txtCliCidadeUf != null) txtCliCidadeUf.setText(cli[6].toString() + "/" + cli[7].toString());
            if (txtCliCep != null) txtCliCep.setText(cli[8].toString());
            if (txtCliComplemento != null) txtCliComplemento.setText(cli[9].toString());
            if (txtCliTipo != null) txtCliTipo.setText(cli[10].toString());
            if (txtCliStatus != null) txtCliStatus.setText(cli[11].toString());
        }
    }

    public Border criarBordaTituloSAP(String titulo) {
        return BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER, 1),
                titulo,
                0, 0,
                new Font("SansSerif", Font.BOLD, 12),
                SAP_BLUE_DARK
        );
    }

    public void estilarBotao(JButton btn, Color bg) {
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFont(new Font("SansSerif", Font.BOLD, 11));
        btn.setFocusPainted(false);
    }

    /** 1.9.8: fonte miúda do EAN na pesquisa de produtos (só para constar). */
    static final Font FONTE_EAN_GRID = new Font("SansSerif", Font.PLAIN, 6);

    public void estilarTabela(JTable table) {
        table.setRowHeight(22);
        table.setFont(new Font("SansSerif", Font.PLAIN, 11));
        JTableHeader header = table.getTableHeader();
        header.setBackground(SAP_BLUE_HEADER);
        header.setForeground(Color.WHITE);
        header.setFont(new Font("SansSerif", Font.BOLD, 11));
    }

    public JPanel criarPainelSuperior() {
        JPanel panelSuperior = new JPanel(new BorderLayout());
        panelSuperior.setBorder(criarBordaTituloSAP("Cabeçalho do Documento - AGGM SD"));
        panelSuperior.setBackground(SAP_BG_LIGHT);

        tabbedPane = new JTabbedPane();
        tabbedPane.setFont(new Font("SansSerif", Font.BOLD, 11));

        JPanel panelGerais = new JPanel(new GridBagLayout());
        panelGerais.setBackground(Color.WHITE);
        panelGerais.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        GridBagConstraints gbcGerais = new GridBagConstraints();
        gbcGerais.insets = new Insets(2, 4, 2, 4);
        gbcGerais.fill = GridBagConstraints.HORIZONTAL;

        txtOperador = new JTextField(usuarioLogado, 6);
        txtOperador.setEditable(false);
        txtOperador.setFont(new Font("SansSerif", Font.BOLD, 11));

        txtCliNome = criarCampoSomenteLeitura(14);
        txtCliDoc = criarCampoSomenteLeitura(11);
        txtCliTel = criarCampoSomenteLeitura(9);
        txtCliEmail = criarCampoSomenteLeitura(13);
        txtCliEnd = criarCampoSomenteLeitura(14);
        txtCliComplemento = criarCampoSomenteLeitura(8);
        txtCliBairro = criarCampoSomenteLeitura(9);
        txtCliCep = criarCampoSomenteLeitura(7);
        txtCliCidadeUf = criarCampoSomenteLeitura(9);
        txtCliTipo = criarCampoSomenteLeitura(8);
        txtCliStatus = criarCampoSomenteLeitura(6);

        JButton btnUsarPadrao = new JButton("Usar Consumidor Padrão");
        estilarBotao(btnUsarPadrao, SAP_BLUE_DARK);
        btnUsarPadrao.addActionListener(e -> carregarClientePadrao());

        gbcGerais.gridx = 0; gbcGerais.gridy = 0; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("Operador:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 0; panelGerais.add(txtOperador, gbcGerais);
        gbcGerais.gridx = 2; gbcGerais.gridy = 0; panelGerais.add(btnUsarPadrao, gbcGerais);
        gbcGerais.gridx = 3; gbcGerais.gridy = 0; panelGerais.add(new JLabel("Cliente:"), gbcGerais);
        gbcGerais.gridx = 4; gbcGerais.gridy = 0; gbcGerais.weightx = 0.3; panelGerais.add(txtCliNome, gbcGerais);
        gbcGerais.gridx = 5; gbcGerais.gridy = 0; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("CPF/CNPJ:"), gbcGerais);
        gbcGerais.gridx = 6; gbcGerais.gridy = 0; gbcGerais.weightx = 0.2; panelGerais.add(txtCliDoc, gbcGerais);

        gbcGerais.gridx = 0; gbcGerais.gridy = 1; gbcGerais.weightx = 0.0; panelGerais.add(new JLabel("Telefone:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 1; gbcGerais.gridwidth = 2; panelGerais.add(txtCliTel, gbcGerais);
        gbcGerais.gridwidth = 1;
        gbcGerais.gridx = 3; gbcGerais.gridy = 1; panelGerais.add(new JLabel("E-mail:"), gbcGerais);
        gbcGerais.gridx = 4; gbcGerais.gridy = 1; panelGerais.add(txtCliEmail, gbcGerais);
        gbcGerais.gridx = 5; gbcGerais.gridy = 1; panelGerais.add(new JLabel("End./Compl:"), gbcGerais);

        JPanel panelEndComp = new JPanel(new BorderLayout(2, 0));
        panelEndComp.setBackground(Color.WHITE);
        panelEndComp.add(txtCliEnd, BorderLayout.CENTER);
        panelEndComp.add(txtCliComplemento, BorderLayout.EAST);
        gbcGerais.gridx = 6; gbcGerais.gridy = 1; panelGerais.add(panelEndComp, gbcGerais);

        gbcGerais.gridx = 0; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Bairro:"), gbcGerais);
        gbcGerais.gridx = 1; gbcGerais.gridy = 2; gbcGerais.gridwidth = 2; panelGerais.add(txtCliBairro, gbcGerais);
        gbcGerais.gridwidth = 1;
        gbcGerais.gridx = 3; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Cidade/CEP:"), gbcGerais);

        JPanel panelCepCid = new JPanel(new BorderLayout(2, 0));
        panelCepCid.setBackground(Color.WHITE);
        panelCepCid.add(txtCliCidadeUf, BorderLayout.CENTER);
        panelCepCid.add(txtCliCep, BorderLayout.EAST);
        gbcGerais.gridx = 4; gbcGerais.gridy = 2; panelGerais.add(panelCepCid, gbcGerais);

        gbcGerais.gridx = 5; gbcGerais.gridy = 2; panelGerais.add(new JLabel("Tipo/Status:"), gbcGerais);
        JPanel panelTipoStatus = new JPanel(new BorderLayout(2, 0));
        panelTipoStatus.setBackground(Color.WHITE);
        panelTipoStatus.add(txtCliTipo, BorderLayout.CENTER);
        panelTipoStatus.add(txtCliStatus, BorderLayout.EAST);
        gbcGerais.gridx = 6; gbcGerais.gridy = 2; panelGerais.add(panelTipoStatus, gbcGerais);

        carregarClientePadrao();

        JPanel panelGeraisWrapper = new JPanel(new BorderLayout());
        panelGeraisWrapper.setBackground(Color.WHITE);
        panelGeraisWrapper.add(panelGerais, BorderLayout.NORTH);

        JPanel panelFichaContainer = new JPanel(new BorderLayout(2, 2));
        panelFichaContainer.setBackground(Color.WHITE);
        panelFichaContainer.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JPanel panelBuscaCliente = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        panelBuscaCliente.setBackground(Color.WHITE);
        txtBuscaCliente = new JTextField(15);
        JButton btnBuscarCliente = new JButton("Buscar (Popup)");
        JButton btnLimparBuscaCliente = new JButton("Limpar");
        estilarBotao(btnBuscarCliente, SAP_BLUE_DARK);
        estilarBotao(btnLimparBuscaCliente, Color.GRAY);

        panelBuscaCliente.add(new JLabel("Pesquisar Cliente:"));
        panelBuscaCliente.add(txtBuscaCliente);
        panelBuscaCliente.add(btnBuscarCliente);
        panelBuscaCliente.add(btnLimparBuscaCliente);

        btnBuscarCliente.addActionListener(e -> abrirPopupBuscaCliente());
        txtBuscaCliente.addActionListener(e -> abrirPopupBuscaCliente());
        btnLimparBuscaCliente.addActionListener(e -> txtBuscaCliente.setText(""));

        JPanel panelFichaCampos = new JPanel(new GridBagLayout());
        panelFichaCampos.setBackground(Color.WHITE);
        panelFichaCampos.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(SAP_BLUE_HEADER), "Ficha do Cliente", 0, 0, new Font("SansSerif", Font.BOLD, 10), SAP_BLUE_DARK));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 4, 2, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtCpfCnpj = new JTextField(10);
        txtRgIe = new JTextField(10);
        txtNome = new JTextField(16);
        txtTelefone = new JTextField(9);
        txtEmail = new JTextField(14);
        txtEndereco = new JTextField(16);
        txtBairro = new JTextField(10);
        txtCidade = new JTextField(10);
        txtEstado = new JTextField(2);
        txtCep = new JTextField(7);
        txtComplemento = new JTextField(7);
        txtIbge = new JTextField(6);
        txtIbge.setToolTipText("Código IBGE da cidade (7 números). Obrigatório na NF-e. O botão CEP preenche sozinho.");

        cbTipoPessoa = new JComboBox<>(new String[]{"Cliente", "Fornecedor", "Vendedor", "Transportadora"});
        cbStatusCliente = new JComboBox<>(new String[]{"Ativo", "Inativo"});

        lblStatusDoc = new JLabel("Status Doc");
        lblStatusDoc.setFont(new Font("SansSerif", Font.BOLD, 10));
        lblStatusDoc.setForeground(Color.GRAY);

        txtCpfCnpj.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { validarEmTempoReal(); }
            @Override public void removeUpdate(DocumentEvent e) { validarEmTempoReal(); }
            @Override public void changedUpdate(DocumentEvent e) { validarEmTempoReal(); }
        });

        JPanel panelDoc = new JPanel(new BorderLayout(3, 0));
        panelDoc.setBackground(Color.WHITE);
        panelDoc.add(txtCpfCnpj, BorderLayout.CENTER);
        // Consulta o CNPJ na Receita e preenche a ficha (módulo independente: pacote consulta)
        JButton btnConsultarReceita = consulta.DialogoConsultaCnpj.criarBotao();
        estilarBotao(btnConsultarReceita, new Color(28, 122, 88));
        btnConsultarReceita.setMargin(new Insets(1, 6, 1, 6));
        btnConsultarReceita.addActionListener(e -> consultarReceitaParaFicha());
        JPanel panelDocDireita = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        panelDocDireita.setBackground(Color.WHITE);
        panelDocDireita.add(lblStatusDoc);
        panelDocDireita.add(btnConsultarReceita);
        panelDoc.add(panelDocDireita, BorderLayout.EAST);

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("CNPJ/CPF:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 0.5; panelFichaCampos.add(panelDoc, gbc);
        gbc.gridx = 2; gbc.gridy = 0; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Nome:"), gbc);
        gbc.gridx = 3; gbc.gridy = 0; gbc.weightx = 0.5; panelFichaCampos.add(txtNome, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("RG/IE:"), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 0.5; panelFichaCampos.add(txtRgIe, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Telefone:"), gbc);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 0.5; panelFichaCampos.add(txtTelefone, gbc);
        gbc.gridx = 2; gbc.gridy = 2; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("E-mail:"), gbc);
        gbc.gridx = 3; gbc.gridy = 2; gbc.weightx = 0.5; panelFichaCampos.add(txtEmail, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Endereço:"), gbc);
        gbc.gridx = 1; gbc.gridy = 3; gbc.weightx = 0.5; panelFichaCampos.add(txtEndereco, gbc);
        gbc.gridx = 2; gbc.gridy = 3; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Bairro:"), gbc);
        gbc.gridx = 3; gbc.gridy = 3; gbc.weightx = 0.5; panelFichaCampos.add(txtBairro, gbc);

        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Cidade/UF:"), gbc);
        JPanel panelCidUf = new JPanel(new BorderLayout(2, 0));
        panelCidUf.setBackground(Color.WHITE);
        panelCidUf.add(txtCidade, BorderLayout.CENTER);
        JPanel panelUfIbge = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        panelUfIbge.setBackground(Color.WHITE);
        panelUfIbge.add(txtEstado);
        JLabel lblIbge = new JLabel("IBGE:");
        lblIbge.setFont(new Font("SansSerif", Font.PLAIN, 10));
        panelUfIbge.add(lblIbge);
        panelUfIbge.add(txtIbge);
        panelCidUf.add(panelUfIbge, BorderLayout.EAST);
        txtEstado.setPreferredSize(new Dimension(30, 20));
        txtIbge.setPreferredSize(new Dimension(58, 20));
        gbc.gridx = 1; gbc.gridy = 4; gbc.weightx = 0.5; panelFichaCampos.add(panelCidUf, gbc);

        gbc.gridx = 2; gbc.gridy = 4; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("CEP/Compl:"), gbc);
        JPanel panelCepComp = new JPanel(new BorderLayout(2, 0));
        panelCepComp.setBackground(Color.WHITE);
        JPanel panelCepBtn = new JPanel(new BorderLayout(1, 0));
        panelCepBtn.setBackground(Color.WHITE);
        panelCepBtn.add(txtCep, BorderLayout.CENTER);
        JButton btnBuscarCep = new JButton("CEP");
        btnBuscarCep.setToolTipText("Buscar o endereço e o código IBGE pelo CEP (internet)");
        estilarBotao(btnBuscarCep, new Color(28, 122, 88));
        btnBuscarCep.setMargin(new Insets(0, 4, 0, 4));
        btnBuscarCep.addActionListener(e -> buscarCepParaFicha(true));
        panelCepBtn.add(btnBuscarCep, BorderLayout.EAST);
        panelCepComp.add(panelCepBtn, BorderLayout.WEST);
        panelCepComp.add(txtComplemento, BorderLayout.CENTER);
        txtCep.setPreferredSize(new Dimension(75, 20));
        // saiu do CEP com 8 números e falta cidade ou IBGE: busca sozinho
        txtCep.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                if (txtCep.getText().replaceAll("[^0-9]", "").length() == 8
                        && (txtCidade.getText().trim().isEmpty() || txtIbge.getText().trim().isEmpty())) {
                    buscarCepParaFicha(false);
                }
            }
        });
        gbc.gridx = 3; gbc.gridy = 4; gbc.weightx = 0.5; panelFichaCampos.add(panelCepComp, gbc);

        gbc.gridx = 0; gbc.gridy = 5; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Tipo:"), gbc);
        gbc.gridx = 1; gbc.gridy = 5; gbc.weightx = 0.5; panelFichaCampos.add(cbTipoPessoa, gbc);
        gbc.gridx = 2; gbc.gridy = 5; gbc.weightx = 0.0; panelFichaCampos.add(new JLabel("Status:"), gbc);
        gbc.gridx = 3; gbc.gridy = 5; gbc.weightx = 0.5; panelFichaCampos.add(cbStatusCliente, gbc);

        JPanel panelBotoesCliente = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        panelBotoesCliente.setBackground(Color.WHITE);

        JButton btnSelecionarCli = new JButton("Selecionar p/ Venda (F3)");
        JButton btnNovoCli = new JButton("Novo");
        JButton btnIncluirCli = new JButton("Incluir");
        JButton btnAlterarCli = new JButton("Alterar");
        JButton btnInativarCli = new JButton("Inativar");

        estilarBotao(btnSelecionarCli, SAP_BLUE_HEADER);
        estilarBotao(btnNovoCli, new Color(70, 130, 180));
        estilarBotao(btnIncluirCli, SAP_BTN_GREEN);
        estilarBotao(btnAlterarCli, SAP_BLUE_DARK);
        estilarBotao(btnInativarCli, SAP_BTN_RED);

        // AÇÃO DO BOTÃO INCLUIR
        btnIncluirCli.addActionListener(e -> {
            String nome = txtNome.getText().trim();
            String endereco = txtEndereco.getText().trim();
            String cpfCnpj = txtCpfCnpj.getText().trim();

            if (nome.isEmpty()) {
                JOptionPane.showMessageDialog(this, "O campo Nome é obrigatório!", "Aviso", JOptionPane.WARNING_MESSAGE);
                txtNome.requestFocus();
                return;
            }

            // CPF/CNPJ já cadastrado: não inclui de novo (evita cliente duplicado)
            if (!util.ClienteDocumento.digitos(cpfCnpj).isEmpty()) {
                try (Connection cx = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS)) {
                    util.ClienteDocumento.Existente ja = util.ClienteDocumento.buscar(cx, cpfCnpj, 0);
                    if (ja != null) {
                        JOptionPane.showMessageDialog(this, "Já existe um cliente com este CPF/CNPJ:\n\n" + ja
                                        + "\n\nO cliente não foi incluído de novo. Pesquise pelo CPF/CNPJ e use Alterar.",
                                "Cliente já cadastrado", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Não foi possível conferir se o CPF/CNPJ já existe:\n" + ex.getMessage(),
                            "Cliente", JOptionPane.ERROR_MESSAGE);
                    return;
                }
            }

            String rgIe = txtRgIe.getText().trim();

            String ibge = ibgeParaGravar();
            String sql = "INSERT INTO cadastro (nome, cpf_cnpj, rg_ie, telefone, email, endereco, bairro, cidade, estado, cep, complemento, controle, filial, "
                    + fiscal.CodigoMunicipio.COLUNA + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS)) {
                fiscal.CodigoMunicipio.garantirColuna(conn);
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {

                conn.setAutoCommit(true);

                stmt.setString(1, nome);
                stmt.setString(2, cpfCnpj);
                stmt.setString(3, rgIe);
                stmt.setString(4, txtTelefone.getText().trim());
                stmt.setString(5, txtEmail.getText().trim());
                stmt.setString(6, endereco);
                stmt.setString(7, txtBairro.getText().trim());
                stmt.setString(8, txtCidade.getText().trim());
                stmt.setString(9, txtEstado.getText().trim());
                stmt.setString(10, txtCep.getText().trim());
                stmt.setString(11, txtComplemento.getText().trim());

                String status = cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "Ativo";
                stmt.setString(12, status);
                stmt.setString(13, "000701");
                stmt.setString(14, ibge.isEmpty() ? null : ibge);

                int linhasAfetadas = stmt.executeUpdate();

                if (linhasAfetadas > 0) {
                    JOptionPane.showMessageDialog(this, "Cliente '" + nome + "' gravado com sucesso na tabela cadastro!" + avisoIbge(ibge), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                    btnNovoCli.doClick();
                } else {
                    JOptionPane.showMessageDialog(this, "O comando foi executado, mas nenhuma linha foi inserida no banco.", "Aviso", JOptionPane.WARNING_MESSAGE);
                }
                }

            } catch (SQLException ex) {
                ex.printStackTrace();
                JOptionPane.showMessageDialog(this, "Erro SQL ao gravar cliente:\n" + ex.getMessage(), "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
            }
        });

        // AÇÃO DO BOTÃO ALTERAR IMPLEMENTADA
        // AÇÃO DO BOTÃO ALTERAR (CORRIGIDA E COMPATÍVEL COM O BANCO)
        // AÇÃO DO BOTÃO ALTERAR (CORRIGIDA - GRAVANDO CNPJ/CPF)
        btnAlterarCli.addActionListener(e -> {
            String nome = txtNome.getText().trim();
            String cpfCnpj = txtCpfCnpj.getText().trim();

            if (nome.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Selecione um cliente ou preencha o Nome para alterar!", "Aviso", JOptionPane.WARNING_MESSAGE);
                txtNome.requestFocus();
                return;
            }

            int resposta = JOptionPane.showConfirmDialog(this,
                    "Deseja realmente salvar as alterações para o cliente '" + nome + "'?",
                    "Confirmar Alteração",
                    JOptionPane.YES_NO_OPTION);

            if (resposta != JOptionPane.YES_OPTION) return;

            String rgIe = txtRgIe.getText().trim();

            // Incluído 'cpf_cnpj = ?' e 'rg_ie = ?' na cláusula SET para gravar a alteração do documento
            String ibge = ibgeParaGravar();
            String sql = "UPDATE cadastro SET cpf_cnpj = ?, rg_ie = ?, nome = ?, telefone = ?, email = ?, endereco = ?, " +
                    "bairro = ?, cidade = ?, estado = ?, cep = ?, complemento = ?, controle = ?, " + fiscal.CodigoMunicipio.COLUNA + " = ? " +
                    "WHERE (cpf_cnpj = ? AND cpf_cnpj <> '') OR nome = ?";

            try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS)) {
                fiscal.CodigoMunicipio.garantirColuna(conn);
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, cpfCnpj); // Grava o novo CPF/CNPJ digitado
                stmt.setString(2, rgIe);
                stmt.setString(3, nome);
                stmt.setString(4, txtTelefone.getText().trim());
                stmt.setString(5, txtEmail.getText().trim());
                stmt.setString(6, txtEndereco.getText().trim());
                stmt.setString(7, txtBairro.getText().trim());
                stmt.setString(8, txtCidade.getText().trim());
                stmt.setString(9, txtEstado.getText().trim());
                stmt.setString(10, txtCep.getText().trim());
                stmt.setString(11, txtComplemento.getText().trim());

                String status = cbStatusCliente.getSelectedItem() != null ? cbStatusCliente.getSelectedItem().toString() : "Ativo";
                stmt.setString(12, status);
                stmt.setString(13, ibge.isEmpty() ? null : ibge);

                // Condições de busca no WHERE
                stmt.setString(14, cpfCnpj);
                stmt.setString(15, nome);

                int rows = stmt.executeUpdate();
                if (rows > 0) {
                    JOptionPane.showMessageDialog(this, "Cliente '" + nome + "' e CNPJ/CPF atualizados com sucesso!" + avisoIbge(ibge), "Sucesso", JOptionPane.INFORMATION_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this, "Nenhum registro localizado para alterar com o CPF/CNPJ ou Nome informado.", "Aviso", JOptionPane.WARNING_MESSAGE);
                }
                }

            } catch (SQLException ex) {
                ex.printStackTrace();
                JOptionPane.showMessageDialog(this, "Erro SQL ao alterar dados:\n" + ex.getMessage(), "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
            }
        });

        btnNovoCli.addActionListener(e -> {
            idClienteCarregadoNaFicha = 0;
            idClienteSelecionadoVenda = 1;
            txtCpfCnpj.setText(""); txtRgIe.setText(""); txtNome.setText(""); txtTelefone.setText("");
            txtEmail.setText(""); txtEndereco.setText(""); txtBairro.setText("");
            txtCidade.setText(""); txtEstado.setText(""); txtCep.setText("");
            txtComplemento.setText(""); txtIbge.setText(""); cbTipoPessoa.setSelectedIndex(0);
            cbStatusCliente.setSelectedIndex(0); lblStatusDoc.setText("Status Doc");
            lblStatusDoc.setForeground(Color.GRAY); txtCpfCnpj.requestFocus();
        });

        btnSelecionarCli.addActionListener(e -> executarSelecionarClienteParaVenda());

        panelBotoesCliente.add(btnSelecionarCli);
        panelBotoesCliente.add(btnNovoCli);
        panelBotoesCliente.add(btnIncluirCli);
        panelBotoesCliente.add(btnAlterarCli);
        panelBotoesCliente.add(btnInativarCli);

        JScrollPane scrollFichaCampos = new JScrollPane(panelFichaCampos);
        scrollFichaCampos.setBorder(null);

        panelFichaContainer.add(panelBuscaCliente, BorderLayout.NORTH);
        panelFichaContainer.add(scrollFichaCampos, BorderLayout.CENTER);
        panelFichaContainer.add(panelBotoesCliente, BorderLayout.SOUTH);

        tabbedPane.addTab("Dados da Venda", panelGeraisWrapper);
        tabbedPane.addTab("Ficha / Cadastro de Cliente", panelFichaContainer);
        // Altura do cabeçalho:
        //  - aba "Dados da Venda": compacta, só as 3 linhas de dados do cliente
        //  - aba "Ficha / Cadastro de Cliente": altura cheia (230) para editar o cadastro
        // O espaço que sobra vai para Consulta de Materiais e Itens do Pedido (metade para cada).
        final int alturaCompacta = panelGerais.getPreferredSize().height + 34;
        final int alturaFicha = 230;
        tabbedPane.setPreferredSize(new Dimension(800, alturaCompacta));
        tabbedPane.addChangeListener(e -> {
            int h = tabbedPane.getSelectedIndex() == 0 ? alturaCompacta : alturaFicha;
            if (tabbedPane.getPreferredSize().height != h) {
                tabbedPane.setPreferredSize(new Dimension(800, h));
                tabbedPane.revalidate();
                Container raiz = tabbedPane.getTopLevelAncestor();
                if (raiz != null) raiz.revalidate();
                tabbedPane.repaint();
            }
        });

        panelSuperior.add(tabbedPane, BorderLayout.CENTER);
        return panelSuperior;
    }

    public void abrirPopupBuscaCliente() {
        JDialog popup = new JDialog(this, "Consulta de Clientes - Seleção", true);
        popup.setSize(850, 480); // Largura expandida para evitar cortes de texto
        popup.setLocationRelativeTo(this);
        popup.setLayout(new BorderLayout(5, 5));

        String[] colunasGridCli = {"ID", "Razão Social / Nome", "CPF / CNPJ", "Telefone", "Cidade/UF"};
        DefaultTableModel modelPopup = new DefaultTableModel(colunasGridCli, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };

        JTable tablePopup = new JTable(modelPopup);
        estilarTabela(tablePopup);

        // --- MELHORIAS DE VISUAL E LARGURA DE COLUNAS ---
        tablePopup.setShowGrid(true);
        tablePopup.setGridColor(new Color(220, 220, 220));
        tablePopup.setSelectionBackground(SAP_BLUE_HEADER);
        tablePopup.setSelectionForeground(Color.WHITE);

        // Ajuste fino das larguras para eliminar o corte de texto (ex: "CONDOMINIO...")
        tablePopup.getColumnModel().getColumn(0).setPreferredWidth(60);   // ID
        tablePopup.getColumnModel().getColumn(1).setPreferredWidth(350);  // Razão Social / Nome
        tablePopup.getColumnModel().getColumn(2).setPreferredWidth(140);  // CPF / CNPJ
        tablePopup.getColumnModel().getColumn(3).setPreferredWidth(120);  // Telefone
        tablePopup.getColumnModel().getColumn(4).setPreferredWidth(130);  // Cidade/UF

        String termo = txtBuscaCliente.getText().trim();

        String sql = "SELECT * FROM cadastro " +
                "WHERE (nome LIKE ? OR cpf_cnpj LIKE ? OR id = ?) " +
                "ORDER BY nome ASC";

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            String busca = "%" + termo + "%";
            stmt.setString(1, busca);
            stmt.setString(2, busca);

            int idBusca = 0;
            try {
                idBusca = Integer.parseInt(termo);
            } catch (NumberFormatException ignored) {}

            stmt.setInt(3, idBusca);

            ResultSet rs = stmt.executeQuery();
            modelPopup.setRowCount(0);

            while (rs.next()) {
                modelPopup.addRow(new Object[]{
                        rs.getInt("id"),
                        getValOrEmpty(rs, "nome"),
                        getValOrEmpty(rs, "cpf_cnpj"),
                        getValOrEmpty(rs, "telefone"),
                        getValOrEmpty(rs, "cidade") + "/" + getValOrEmpty(rs, "estado")
                });
            }

        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Erro ao buscar clientes: " + e.getMessage(), "Erro SQL", JOptionPane.ERROR_MESSAGE);
        }

        // --- AÇÃO DE CONFIRMAÇÃO E CARREGAMENTO ---
        // Dentro do método abrirPopupBuscaCliente() no arquivo SistemaVendasSAP.java:

        Runnable carregarClienteSelecionado = () -> {
            int viewRow = tablePopup.getSelectedRow();

            if (viewRow != -1) {
                int modelRow = tablePopup.convertRowIndexToModel(viewRow);
                int idSel = Integer.parseInt(modelPopup.getValueAt(modelRow, 0).toString());

                String sqlDet = "SELECT * FROM cadastro WHERE id = ?";

                try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
                     PreparedStatement stmtDet = conn.prepareStatement(sqlDet)) {

                    stmtDet.setInt(1, idSel);
                    ResultSet rs = stmtDet.executeQuery();

                    if (rs.next()) {
                        // =========================================================
                        // ATUALIZAÇÃO AQUI: Carrega o ID imediatamente para a Venda
                        // =========================================================
                        idClienteCarregadoNaFicha = idSel;
                        idClienteSelecionadoVenda = idSel; // Atualiza a variável que o F12 lê!

                        // Preenche os campos do Cadastro
                        txtNome.setText(getValOrEmpty(rs, "nome"));
                        txtCpfCnpj.setText(getValOrEmpty(rs, "cpf_cnpj"));
                        txtRgIe.setText(getValOrEmpty(rs, "rg_ie"));
                        txtTelefone.setText(getValOrEmpty(rs, "telefone"));
                        txtEmail.setText(getValOrEmpty(rs, "email"));
                        txtEndereco.setText(getValOrEmpty(rs, "endereco"));
                        txtBairro.setText(getValOrEmpty(rs, "bairro"));
                        txtCidade.setText(getValOrEmpty(rs, "cidade"));
                        txtEstado.setText(getValOrEmpty(rs, "estado"));
                        txtCep.setText(getValOrEmpty(rs, "cep"));
                        txtComplemento.setText(getValOrEmpty(rs, "complemento"));
                        txtIbge.setText(getValOrEmpty(rs, fiscal.CodigoMunicipio.COLUNA));

                        // Atualiza também os campos visíveis no cabeçalho da Venda (Aba Dados da Venda)
                        if (txtCliCodigo != null) txtCliCodigo.setText(String.valueOf(idSel));
                        txtCliNome.setText(getValOrEmpty(rs, "nome"));
                        txtCliDoc.setText(getValOrEmpty(rs, "cpf_cnpj"));
                        txtCliTel.setText(getValOrEmpty(rs, "telefone"));
                        txtCliEmail.setText(getValOrEmpty(rs, "email"));
                        txtCliEnd.setText(getValOrEmpty(rs, "endereco"));
                        txtCliBairro.setText(getValOrEmpty(rs, "bairro"));
                        txtCliCidadeUf.setText(getValOrEmpty(rs, "cidade") + "/" + getValOrEmpty(rs, "estado"));
                    }
                } catch (Exception ex) {
                    ex.printStackTrace();
                }

                popup.dispose();
            }
        };


        // --- EVENTOS DE TECLADO E RATO (ENTER / DUPLO CLIQUE) ---
        tablePopup.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) carregarClienteSelecionado.run();
            }
        });

        tablePopup.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    e.consume(); // Impede a quebra/avanço padrão da tabela
                    carregarClienteSelecionado.run();
                }
            }
        });

        // --- EVENTO NO CAMPO DE BUSCA SUPERIOR (ENTER VAI PARA A GRID) ---
        txtBuscaCliente.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (tablePopup.getRowCount() > 0) {
                        tablePopup.requestFocusInWindow();
                        tablePopup.setRowSelectionInterval(0, 0);
                    }
                }
            }
        });

        // 1.9.9: ESC fecha a consulta de clientes (sem escolher). Ligado na janela e na grade (a JTable engole o ESC).
        AbstractAction fecharConsulta = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { popup.dispose(); }
        };
        popup.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharConsulta");
        popup.getRootPane().getActionMap().put("fecharConsulta", fecharConsulta);
        for (int cond : new int[]{JComponent.WHEN_FOCUSED, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT}) {
            tablePopup.getInputMap(cond).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "fecharConsulta");
        }
        tablePopup.getActionMap().put("fecharConsulta", fecharConsulta);

        JButton btnConfirmar = new JButton("Confirmar Seleção (Enter / Duplo Clique)   |   ESC: fechar");
        estilarBotao(btnConfirmar, SAP_BLUE_HEADER);
        btnConfirmar.addActionListener(e -> carregarClienteSelecionado.run());

        popup.add(new JScrollPane(tablePopup), BorderLayout.CENTER);
        popup.add(btnConfirmar, BorderLayout.SOUTH);

        // --- POSICIONA E SELECIONA A PRIMEIRA LINHA AO ABRIR ---
        if (tablePopup.getRowCount() > 0) {
            tablePopup.setRowSelectionInterval(0, 0);
            SwingUtilities.invokeLater(() -> tablePopup.requestFocusInWindow());
        }

        popup.setVisible(true);
    }

    public JPanel criarPainelCentral() {
        JPanel panelCentral = new JPanel(new GridLayout(2, 1, 5, 5));
        panelCentral.setBackground(SAP_BG_LIGHT);

        JPanel panelBuscaProd = new JPanel(new BorderLayout(5, 5));
        panelBuscaProd.setBorder(criarBordaTituloSAP("Consulta de Materiais / Estoque"));
        panelBuscaProd.setBackground(Color.WHITE);

        JPanel panelFiltro = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        panelFiltro.setBackground(Color.WHITE);

        txtFiltroProd = new JTextField(40);
        // 1.9.3: campo maior e com fundo laranja bem claro enquanto o cursor está nele (dá para ver onde está o foco)
        txtFiltroProd.setFont(txtFiltroProd.getFont().deriveFont(Font.BOLD, 15f));
        final Color fundoFoco = new Color(255, 236, 210), bordaFoco = new Color(230, 126, 34);
        final javax.swing.border.Border bordaNormal = txtFiltroProd.getBorder();
        txtFiltroProd.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                txtFiltroProd.setBackground(fundoFoco);
                txtFiltroProd.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(bordaFoco, 2), BorderFactory.createEmptyBorder(2, 4, 2, 4)));
            }
            @Override public void focusLost(FocusEvent e) {
                txtFiltroProd.setBackground(Color.WHITE);
                txtFiltroProd.setBorder(bordaNormal);
            }
        });
        JButton btnPesquisar = new JButton("Pesquisar / Filtrar");
        JButton btnLimparFiltro = new JButton("Limpar Filtro");

        estilarBotao(btnPesquisar, SAP_BLUE_DARK);
        estilarBotao(btnLimparFiltro, Color.GRAY);

        panelFiltro.add(new JLabel("Pesquisar Produto (Código, EAN13 ou Descrição):"));
        panelFiltro.add(txtFiltroProd);
        panelFiltro.add(btnPesquisar);
        panelFiltro.add(btnLimparFiltro);

        // Colunas: 4 = Controle (usada para abrir a ficha), 5 = Código do Produto, 6 = EAN
        String[] colunasProdutos = {"Descrição do Material", "Preço Venda", "Preço Mín.", "Estoque",
                "Controle", "Cód. Produto", "EAN", "Armazém", "Corredor", "Prateleira", "Posição"};
        tableModelProdutos = new DefaultTableModel(colunasProdutos, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };

        gridProdutos = new JTable(tableModelProdutos) {
            // 1.9.8: mouse sobre a descrição mostra o texto completo
            @Override public String getToolTipText(MouseEvent e) {
                int r = rowAtPoint(e.getPoint()), c = columnAtPoint(e.getPoint());
                if (r < 0 || c < 0 || convertColumnIndexToModel(c) != 0) return null;
                Object v = getValueAt(r, c);
                return v == null || v.toString().trim().isEmpty() ? null : v.toString();
            }

            // 1.9.8: EAN em letra miúda (só para constar), para sobrar espaço para a descrição
            @Override public Component prepareRenderer(javax.swing.table.TableCellRenderer rend, int row, int column) {
                Component comp = super.prepareRenderer(rend, row, column);
                comp.setFont(convertColumnIndexToModel(column) == 6 ? FONTE_EAN_GRID : getFont());
                pintarEquipamento(this, comp, row, column); // 1.10.0: chopeira verde / laranja
                return comp;
            }
        };
        gridProdutos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        estilarTabela(gridProdutos);
        tableModelProdutos.addTableModelListener(e -> atualizarStatusEquipamentos(false)); // 1.10.0
        ToolTipManager.sharedInstance().registerComponent(gridProdutos);

        // 1.9.8: Descrição do Material fica com todo o espaço que sobra; as demais colunas ficam justas ao
        // título (ou ao maior valor esperado), sem crescer.
        gridProdutos.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        FontMetrics fmCab = gridProdutos.getTableHeader().getFontMetrics(gridProdutos.getTableHeader().getFont());
        FontMetrics fmVal = gridProdutos.getFontMetrics(gridProdutos.getFont());
        String[] maiorValor = {null, "99.999,99", "99.999,99", "99.999", "999999", "99999999",
                "7891234567890", "", "", "", ""};
        for (int i = 1; i < colunasProdutos.length; i++) {
            int w = fmCab.stringWidth(colunasProdutos[i]) + 12;
            if (i == 6) w = Math.max(w, gridProdutos.getFontMetrics(FONTE_EAN_GRID).stringWidth(maiorValor[i]) + 8);
            else if (!maiorValor[i].isEmpty()) w = Math.max(w, fmVal.stringWidth(maiorValor[i]) + 10);
            javax.swing.table.TableColumn tc = gridProdutos.getColumnModel().getColumn(i);
            tc.setMinWidth(w);
            tc.setPreferredWidth(w);
            tc.setMaxWidth(w);
        }

        atualizarGridProdutos();

        txtFiltroProd.getDocument().addDocumentListener(new DocumentListener() {
            // 1.9.12: quando o sistema limpa a pesquisa depois de incluir o item, a grade NAO muda (so muda ao digitar)
            @Override public void insertUpdate(DocumentEvent e) { if (!limpandoPesquisa) { manterGradeAnterior = false; filtrarGridProdutos(); } }
            @Override public void removeUpdate(DocumentEvent e) { if (!limpandoPesquisa) { manterGradeAnterior = false; filtrarGridProdutos(); } }
            @Override public void changedUpdate(DocumentEvent e) { if (!limpandoPesquisa) { manterGradeAnterior = false; filtrarGridProdutos(); } }
        });

        // 1.9.3: seta para baixo na pesquisa vai direto para o 1º produto da lista
        txtFiltroProd.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "irPrimeiroProduto");
        txtFiltroProd.getActionMap().put("irPrimeiroProduto", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (gridProdutos.getRowCount() > 0) { gridProdutos.setRowSelectionInterval(0, 0); gridProdutos.requestFocusInWindow(); }
            }
        });
        // 1.9.3: ESC na lista de produtos volta para a pesquisa (a JTable "engolia" o ESC e o atalho da janela não rodava)
        gridProdutos.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "voltarPesquisa");
        gridProdutos.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "voltarPesquisa");
        gridProdutos.getActionMap().put("voltarPesquisa", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { focarPesquisaProduto(); }
        });

        // ENTER (ou leitor de código de barras): EAN / controle / código do produto exato,
        // com ou sem quantidade na frente ("10X7891234567894", "1,600X7891234567894"),
        // inclui direto na venda. Se não for código exato, continua a pesquisa na lista.
        txtFiltroProd.addActionListener(e -> {
            if (!incluirPorCodigoDigitado(txtFiltroProd.getText())) focarPrimeiroItemGridProdutos();
        });
        btnPesquisar.addActionListener(e -> {
            if (!incluirPorCodigoDigitado(txtFiltroProd.getText())) focarPrimeiroItemGridProdutos();
        });

        btnLimparFiltro.addActionListener(e -> {
            txtFiltroProd.setText("");
            atualizarGridProdutos();
        });

        gridProdutos.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 || e.getClickCount() == 1) {
                    abrirFichaDoMaterialSelecionado();
                }
            }
        });

        gridProdutos.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    e.consume();
                    abrirFichaDoMaterialSelecionado();
                }
            }
        });

        panelBuscaProd.add(panelFiltro, BorderLayout.NORTH);
        panelBuscaProd.add(new JScrollPane(gridProdutos), BorderLayout.CENTER);

        JPanel panelItens = new JPanel(new BorderLayout(5, 5));
        panelItens.setBorder(criarBordaTituloSAP("Itens do Pedido de Venda (último lançado no topo)"));
        panelItens.setBackground(Color.WHITE);

        String[] colunasItens = {"Item", "Controle", "Descrição do Material", "Qtd", "Preço Mín.", "Preço Praticado", "Subtotal (R$)"};
        tableModelItens = new DefaultTableModel(colunasItens, 0) {
            @Override public boolean isCellEditable(int row, int column) {
                return column == 3 || column == 5 || COL_DESCONTO.equalsIgnoreCase(getColumnName(column));   // 1.32.0
            }
        };

        // Renderer próprio da coluna Observação (não interfere nas outras colunas)
        final javax.swing.table.DefaultTableCellRenderer rendererObservacao = new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                int modelRow = table.convertRowIndexToModel(row);
                if (isLinhaAbaixoPrecoTabela(modelRow)) {
                    // Abaixo do custo: vermelho escuro (2 senhas) / abaixo do preço de venda: vermelho (1 senha)
                    setBackground(isLinhaAbaixoCusto(modelRow) ? new Color(110, 0, 0) : new Color(204, 0, 0));
                    setForeground(Color.WHITE);
                    setFont(new Font("SansSerif", Font.BOLD, 11));
                    String texto = (value == null || value.toString().trim().isEmpty()) ? OBS_ABAIXO_PRECO : value.toString();
                    setText(texto);
                    setToolTipText(texto);
                } else if (!tipoItemSemValor(modelRow).isEmpty()) {
                    // 1.31.4: item sem valor (F9) - brinde / bonificado / troca / consignado
                    setBackground(new Color(110, 50, 150));
                    setForeground(Color.WHITE);
                    setFont(new Font("SansSerif", Font.BOLD, 11));
                    setText(tipoItemSemValor(modelRow) + " (sem valor)");
                    setToolTipText("Item sem valor: não vai como item na nota, vai nas observações. F9 para mudar.");
                } else {
                    setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
                    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                    setFont(new Font("SansSerif", Font.PLAIN, 11));
                    setToolTipText(null);
                }
                return this;
            }
        };

        gridItensPedido = new JTable(tableModelItens) {
            @Override
            public javax.swing.table.TableCellRenderer getCellRenderer(int row, int column) {
                if (convertColumnIndexToModel(column) == getIndiceColunaObservacao()) {
                    return rendererObservacao;
                }
                return super.getCellRenderer(row, column);
            }
        };
        estilarTabela(gridItensPedido);
        // Fonte maior nos itens do pedido
        gridItensPedido.setFont(new Font("SansSerif", Font.PLAIN, 15));
        gridItensPedido.setRowHeight(30);
        gridItensPedido.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));

        // Último item lançado aparece no topo
        aplicarOrdenacaoDecrescenteItens();
        tableModelItens.addTableModelListener(e -> {
            if (e.getFirstRow() == javax.swing.event.TableModelEvent.HEADER_ROW) {
                // coluna adicionada (ex.: Observação) -> reaplica a ordenação
                SwingUtilities.invokeLater(this::aplicarOrdenacaoDecrescenteItens);
            }
        });

        gridItensPedido.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        gridItensPedido.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "confirmarEdicaoEnter");

        gridItensPedido.getActionMap().put("confirmarEdicaoEnter", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (gridItensPedido.isEditing()) {
                    gridItensPedido.getCellEditor().stopCellEditing();
                }
            }
        });

        tableModelItens.addTableModelListener(e -> {
            if (e.getType() == javax.swing.event.TableModelEvent.UPDATE) {
                int row = e.getFirstRow();
                int col = e.getColumn();
                if (col == 3 || col == 5 || (col >= 0 && col == getIndiceColunaDesconto())) {
                    SwingUtilities.invokeLater(() -> recalculaLinhaItem(row, col));
                }
            }
        });

        panelItens.add(new JScrollPane(gridItensPedido), BorderLayout.CENTER);

        panelCentral.add(panelBuscaProd);
        panelCentral.add(panelItens);

        configurarNavegacaoTab();

        return panelCentral;
    }

    public void atualizarGridProdutos() {
        if (tableModelProdutos == null) return;
        tableModelProdutos.setRowCount(0);
        for (Object[] prod : baseProdutos) {
            tableModelProdutos.addRow(linhaGridProduto(prod));
        }
        ajustarLarguraDescricaoProdutos();
    }

    public void filtrarGridProdutos() {
        if (tableModelProdutos == null || baseProdutos == null) return;
        String termo = txtFiltroProd.getText().trim().toLowerCase();
        // 1.9.12: campo limpo pelo sistema apos incluir item: a grade continua com a ultima pesquisa
        if (termo.isEmpty() && manterGradeAnterior) termo = termoDaGrade;
        else { termoDaGrade = termo; manterGradeAnterior = false; }
        // "10X7891234567894" / "1,600*789..." : filtra só pelo código (a quantidade fica de fora)
        java.util.regex.Matcher mq = PADRAO_QTD_CODIGO.matcher(termo);
        if (mq.matches()) termo = mq.group(2).trim();
        tableModelProdutos.setRowCount(0);

        if (termo.isEmpty()) {
            for (Object[] prod : baseProdutos) {
                tableModelProdutos.addRow(linhaGridProduto(prod));
            }
            return;
        }

        String[] termosBusca = termo.split("\\s+");
        // 1.9.3: o mais parecido primeiro (ver relevancia) e a 1ª linha já selecionada
        List<Object[]> achados = new ArrayList<>();
        List<Integer> notas = new ArrayList<>();

        for (Object[] prod : baseProdutos) {
            String codigo = prod[0] != null ? prod[0].toString().toLowerCase() : "";
            String ean = prod[1] != null ? prod[1].toString().toLowerCase() : "";
            String desc = prod[2] != null ? prod[2].toString().toLowerCase() : "";
            String codProduto = textoProd(prod, 7).toLowerCase(); // codigo_produto / referência

            // a pesquisa também encontra pela localização (ex.: "P2", "CORREDOR 3")
            String local = (campoProd(prod, 8) + " " + campoProd(prod, 9) + " "
                    + campoProd(prod, 10) + " " + campoProd(prod, 11)).toLowerCase();
            String textoCompleto = codigo + " " + ean + " " + codProduto + " " + desc + " " + local;

            boolean atendeTodosOsTermos = true;
            for (String t : termosBusca) {
                if (!textoCompleto.contains(t)) {
                    atendeTodosOsTermos = false;
                    break;
                }
            }

            if (atendeTodosOsTermos) {
                achados.add(prod);
                notas.add(relevancia(termo, termosBusca[0], codigo, ean, codProduto, desc));
            }
        }

        Integer[] ordem = new Integer[achados.size()];
        for (int i = 0; i < ordem.length; i++) ordem[i] = i;
        java.util.Arrays.sort(ordem, (a, b) -> {
            int c = Integer.compare(notas.get(a), notas.get(b));
            if (c != 0) return c;
            return textoProd(achados.get(a), 2).compareToIgnoreCase(textoProd(achados.get(b), 2));
        });
        for (Integer i : ordem) tableModelProdutos.addRow(linhaGridProduto(achados.get(i)));
        if (gridProdutos != null && gridProdutos.getRowCount() > 0) {
            gridProdutos.setRowSelectionInterval(0, 0);
            gridProdutos.scrollRectToVisible(gridProdutos.getCellRect(0, 0, true));
        }
    }

    /**
     * Quanto menor, mais parecido: 0 = código/EAN/cód. produto igual ao digitado; 1 = descrição começa com o texto
     * todo; 2 = descrição começa com a 1ª palavra; 3 = alguma palavra da descrição começa com ela; 4 = só contém.
     * Ex.: "lixa" -> "LIXA D'AGUA..." vem antes de "DISCO LIXA...".
     */
    private static int relevancia(String termo, String primeiro, String codigo, String ean, String codProduto, String desc) {
        if (termo.equals(codigo) || termo.equals(ean) || termo.equals(codProduto)) return 0;
        if (desc.startsWith(termo)) return 1;
        if (desc.startsWith(primeiro)) return 2;
        for (String palavra : desc.split("[\\s/\\-.,()]+")) if (palavra.startsWith(primeiro)) return 3;
        return 4;
    }

    public void focarPrimeiroItemGridProdutos() {
        if (gridProdutos.getRowCount() > 0) {
            gridProdutos.setRowSelectionInterval(0, 0);
            gridProdutos.requestFocus();
        } else {
            JOptionPane.showMessageDialog(this, "Nenhum produto encontrado.", "Aviso", JOptionPane.WARNING_MESSAGE);
        }
    }

    // =====================================================================
    // INCLUSÃO DIRETA POR CÓDIGO (leitor de código de barras)
    // =====================================================================
    /** "quantidade X código": 10X789..., 1,600x789..., 2*123 (X, x ou *; vírgula ou ponto). */
    public static final java.util.regex.Pattern PADRAO_QTD_CODIGO =
            java.util.regex.Pattern.compile("^\\s*(\\d{1,6}(?:[.,]\\d{1,4})?)\\s*[xX*]\\s*(\\S+)\\s*$");

    /**
     * Tenta incluir direto na venda pelo texto da pesquisa.
     * Procura o produto pelo código EXATO, nesta ordem: EAN13, controle, código do produto.
     * Encontrou UM produto: inclui com o Preço de Venda (preco_margem), quantidade 1
     * (ou a quantidade informada antes do X) e baixa o estoque.
     *
     * @return true se tratou o texto (incluiu ou avisou); false = não é código exato,
     *         a pesquisa normal continua (lista filtrada).
     */
    public boolean incluirPorCodigoDigitado(String texto) {
        if (texto == null || texto.trim().isEmpty() || baseProdutos == null) return false;
        String t = texto.trim();
        double qtd = 1.0;
        boolean comQuantidade = false;
        java.util.regex.Matcher m = PADRAO_QTD_CODIGO.matcher(t);
        if (m.matches()) {
            try {
                qtd = Double.parseDouble(m.group(1).replace(",", "."));
            } catch (Exception e) {
                qtd = 0;
            }
            t = m.group(2).trim();
            comQuantidade = true;
            if (qtd <= 0) {
                avisarCodigo("Quantidade inválida: " + m.group(1));
                return true;
            }
        }
        if (t.contains(" ")) return false; // texto com espaço = pesquisa por descrição

        Object[] prod = localizarPorCodigoExato(t);
        if (prod == AMBIGUO) {
            if (comQuantidade) {
                avisarCodigo("O código " + t + " pertence a mais de um produto. Escolha na lista.");
            }
            return false; // lista filtrada para o operador escolher
        }
        if (prod == null) {
            if (comQuantidade || t.matches("\\d{8,14}")) {
                // leitura de código de barras (ou quantidade X código) que não existe no cadastro
                avisarCodigo("Produto não encontrado para o código: " + t);
                return true;
            }
            return false; // pode ser parte de descrição: segue a pesquisa normal
        }

        // Equipamento controlado (chopeira): confere as unidades disponíveis
        if (!verificarEquipamentoControlado(prod[0].toString(), quantidadeNoPedido(prod[0].toString(), -1) + qtd)) {
            focarPesquisaProduto();
            return true;
        }
        double precoTabela = (Double) prod[3];
        double precoVenda = (Double) prod[4];   // preco_margem
        if (precoVenda <= 0) precoVenda = precoTabela;
        double estoqueAtual = 0;
        try { estoqueAtual = Double.parseDouble(prod[5].toString()); } catch (Exception ignored) { }
        if (estoqueAtual - qtd < 0) {
            Toolkit.getDefaultToolkit().beep();
            System.out.println("[PDV] Estoque insuficiente para " + prod[0] + " (" + estoqueAtual + "), incluído assim mesmo.");
        }
        incluirLinhaItem(prod, qtd, precoTabela, precoVenda);
        return true;
    }

    /** Campo do produto como texto ("" se não existir). */
    private static String textoProd(Object[] p, int i) {
        return (p != null && i < p.length && p[i] != null) ? p[i].toString().trim() : "";
    }

    /** Marca de "mais de um produto com o mesmo código". */
    private static final Object[] AMBIGUO = new Object[0];

    /** Produto pelo código exato: EAN13, depois controle, depois código do produto. */
    public Object[] localizarPorCodigoExato(String codigo) {
        String c = codigo.trim();
        for (int campo : new int[]{1, 0, 7}) {       // 1 = EAN, 0 = controle, 7 = codigo_produto
            Object[] achado = null;
            boolean repetido = false;
            for (Object[] p : baseProdutos) {
                if (codigoIgual(textoProd(p, campo), c)) {
                    if (achado == null) achado = p;
                    else if (achado != p) { repetido = true; break; }
                }
            }
            if (repetido) return AMBIGUO;
            if (achado != null) return achado;
        }
        return null;
    }

    /** Igual ignorando maiúsculas e zeros à esquerda em códigos numéricos (0789... = 789...). */
    private static boolean codigoIgual(String a, String b) {
        if (a == null || a.trim().isEmpty()) return false;
        String x = a.trim(), y = b.trim();
        if (x.equalsIgnoreCase(y)) return true;
        if (x.matches("\\d+") && y.matches("\\d+")) {
            return x.replaceFirst("^0+(?=\\d)", "").equals(y.replaceFirst("^0+(?=\\d)", ""));
        }
        return false;
    }

    private void avisarCodigo(String msg) {
        Toolkit.getDefaultToolkit().beep();
        JOptionPane.showMessageDialog(this, msg, "Leitura de Código", JOptionPane.WARNING_MESSAGE);
        focarPesquisaProduto();
    }

    /**
     * Inclui a linha na venda (usado pela ficha do material e pelo leitor de código):
     * grade, estoque da tela, observação de preço e baixa do estoque no banco.
     */
    public void incluirLinhaItem(Object[] prod, double qtd, double precoTabela, double valorVendaPraticado) {
        int itemNum = tableModelItens.getRowCount() + 1;
        double subtotal = qtd * valorVendaPraticado;
        tableModelItens.addRow(new Object[]{
                itemNum,
                prod[0],
                prod[2],
                qtd,
                String.format("%.2f", precoTabela),
                String.format("%.2f", valorVendaPraticado),
                String.format("%.2f", subtotal)
        });
        double estoqueAtual = 0;
        try { estoqueAtual = Double.parseDouble(prod[5].toString()); } catch (Exception ignored) { }
        prod[5] = Math.round((estoqueAtual - qtd) * 1000.0) / 1000.0; // 3 casas (ex.: metros, kg)

        int novaLinha = tableModelItens.getRowCount() - 1;
        aposIncluirItem(prod[0].toString(), qtd, valorVendaPraticado);

        // 1.9.12: a grade CONTINUA com a ultima pesquisa (ex.: "lixa", com o estoque ja atualizado) para escolher outro
        // item parecido; o campo de pesquisa fica VAZIO com o cursor nele - a grade so muda ao digitar outro produto.
        filtrarGridProdutos();
        atualizarTotalVenda();
        limparPesquisaMantendoGrade();

        atualizarObservacaoPreco(novaLinha);
        preencherColunasIdentificacao(novaLinha);
        gridItensPedido.repaint();
        int linhaView = gridItensPedido.convertRowIndexToView(novaLinha);
        if (linhaView >= 0) gridItensPedido.setRowSelectionInterval(linhaView, linhaView);
    }

    /** Gancho: a Tela de Vendas (SistemaVendasSAPExtendido) baixa o estoque no banco aqui. */
    protected void aposIncluirItem(String codProduto, double qtd, double preco) { }

    public void abrirFichaDoMaterialSelecionado() {
        int selRow = gridProdutos.getSelectedRow();
        if (selRow != -1) {
            String codGrid = gridProdutos.getValueAt(selRow, 4).toString();
            for (Object[] prod : baseProdutos) {
                if (prod[0].toString().equals(codGrid)) {
                    exibirFichaEInserirItem(prod);
                    break;
                }
            }
        }
    }

    public double converterQuantidade(String valStr) {
        try {
            return Double.parseDouble(valStr.replace(",", "."));
        } catch (Exception e) {
            return 1.0;
        }
    }

    public static final String OBS_ABAIXO_PRECO = "ABAIXO DO PREÇO DE VENDA";
    public static final String OBS_ABAIXO_CUSTO = "ABAIXO DO CUSTO";

    /** Tolerância de centavos nas comparações de preço (evita erro de arredondamento do double). */
    public static final double TOLERANCIA_PRECO = ControlePreco.TOLERANCIA;

    public int getIndiceColunaObservacao() {
        if (tableModelItens == null) return -1;
        for (int i = 0; i < tableModelItens.getColumnCount(); i++) {
            if ("Observação".equalsIgnoreCase(tableModelItens.getColumnName(i))) return i;
        }
        return -1;
    }

    public Object[] buscarProdutoPorCodigo(String codigo) {
        if (baseProdutos == null || codigo == null) return null;
        for (Object[] p : baseProdutos) {
            if (p[0] != null && p[0].toString().trim().equals(codigo.trim())) return p;
        }
        return null;
    }

    public double converterValor(Object valor) {
        if (valor == null) return 0.0;
        try {
            return Double.parseDouble(valor.toString().trim().replace(",", "."));
        } catch (Exception e) {
            return 0.0;
        }
    }

    public void aplicarOrdenacaoDecrescenteItens() {
        if (gridItensPedido == null || tableModelItens == null) return;
        javax.swing.table.TableRowSorter<DefaultTableModel> sorter = new javax.swing.table.TableRowSorter<>(tableModelItens);
        sorter.setComparator(0, (java.util.Comparator<Object>) (a, b) -> Double.compare(converterValor(a), converterValor(b)));
        sorter.setSortKeys(java.util.Collections.singletonList(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
        sorter.setSortsOnUpdates(true);
        gridItensPedido.setRowSorter(sorter);
        ajustarLargurasColunasItens();
    }

    /** Descrição mais larga; colunas numéricas mais estreitas */
    public void ajustarLargurasColunasItens() {
        if (gridItensPedido == null) return;
        javax.swing.table.TableColumnModel cm = gridItensPedido.getColumnModel();
        // 1.32.0: a coluna Desconto fica no fim do modelo, mas aparece antes do Subtotal
        int colDesc = getIndiceColunaDesconto();
        int vDesc = colDesc < 0 ? -1 : gridItensPedido.convertColumnIndexToView(colDesc);
        int vSub = gridItensPedido.convertColumnIndexToView(6);
        if (vDesc >= 0 && vSub >= 0 && vDesc != vSub - 1) {
            cm.moveColumn(vDesc, vDesc > vSub ? vSub : vSub - 1);
        }
        // larguras pela coluna do modelo:
        // Item, Controle, Descrição, Qtd, Preço Mín., Preço Praticado, Subtotal, Observação, Cód. Produto, EAN
        int[] larguras = {50, 90, 330, 60, 100, 130, 120, 220, 120, 135};
        for (int i = 0; i < cm.getColumnCount(); i++) {
            int m = cm.getColumn(i).getModelIndex();
            if (m == colDesc) {
                cm.getColumn(i).setPreferredWidth(110);
                cm.getColumn(i).setHeaderValue("Desconto (R$ ou %)");
            } else if (m < larguras.length) {
                cm.getColumn(i).setPreferredWidth(larguras[m]);
            }
        }
    }

    /** Preço Tabela da linha: do cadastro do produto; se não achar, da coluna "Preço Tab." */
    public double getPrecoTabelaLinha(int row) {
        Object cod = tableModelItens.getValueAt(row, 1);
        Object[] prod = buscarProdutoPorCodigo(cod != null ? cod.toString() : null);
        if (prod != null) return (Double) prod[3];
        Object col4 = tableModelItens.getValueAt(row, 4);
        if (col4 != null && col4.toString().trim().matches("[0-9]+([.,][0-9]+)?")) {
            return converterValor(col4);
        }
        return -1; // desconhecido
    }

    /**
     * Preço de VENDA da linha = preco_margem do cadastro (preço + 5%).
     * É o valor que aparece na venda; abaixo dele precisa da senha de um administrador.
     */
    public double getPrecoMargemLinha(int row) {
        Object cod = tableModelItens.getValueAt(row, 1);
        Object[] prod = buscarProdutoPorCodigo(cod != null ? cod.toString() : null);
        if (prod != null && prod.length > 4 && prod[4] != null) {
            double pm = (Double) prod[4];
            if (pm > 0) return pm;
        }
        return getPrecoTabelaLinha(row);
    }

    // =====================================================================
    // CONTROLE DE PREÇO (exemplo: custo 22,00 / preço de venda 50,00 / preço margem 52,50)
    //   praticado <  custo                    -> permite lançar; no F12 pede a senha de 2 ADMINISTRADORES
    //   custo <= praticado < preço de venda   -> permite lançar; no F12 pede a senha de 1 ADMINISTRADOR
    //   praticado >= preço de venda           -> liberado (inclui a faixa até o preço margem e acima dele)
    // Ao lançar/alterar o item o sistema só AVISA; as senhas são pedidas ao finalizar (F12).
    // =====================================================================

    /** Custo da linha (campo custo do cadastro); 0 se não houver. */
    public double getCustoLinha(int row) {
        Object cod = tableModelItens.getValueAt(row, 1);
        Object[] prod = buscarProdutoPorCodigo(cod != null ? cod.toString() : null);
        return prod != null ? getCustoProduto(prod) : 0.0;
    }

    /** true se o Preço Praticado estiver abaixo do CUSTO: no F12 exige a senha de 2 administradores. */
    /** 1.31.4: BRINDE / BONIFICADO / TROCA / CONSIGNADO se a linha for item sem valor (F9); "" se for item normal. */
    public String tipoItemSemValor(int row) {
        int c = getIndiceColunaObservacao();
        if (tableModelItens == null || c < 0 || row < 0 || row >= tableModelItens.getRowCount()) return "";
        return fiscal.ItemEspecial.normalizar(tableModelItens.getValueAt(row, c));
    }

    public boolean isLinhaAbaixoCusto(int row) {
        if (tableModelItens == null || row < 0 || row >= tableModelItens.getRowCount()) return false;
        if (!tipoItemSemValor(row).isEmpty()) return false;   // item sem valor (F9): não pede senha
        double custo = getCustoLinha(row);
        if (custo <= 0) return false;
        double precoPraticado = precoEfetivoLinha(row);
        return precoPraticado < custo - TOLERANCIA_PRECO;
    }

    /**
     * true se o Preço Praticado estiver abaixo do PREÇO DE VENDA (campo preco do cadastro).
     * Inclui os itens abaixo do custo. No F12 exige senha (1 administrador; 2 se abaixo do custo).
     * Entre o preço de venda e o preço margem a venda é liberada.
     * (Nome mantido por compatibilidade com as outras telas.)
     */
    public boolean isLinhaAbaixoPrecoTabela(int row) {
        if (tableModelItens == null || row < 0 || row >= tableModelItens.getRowCount()) return false;
        if (isLinhaAbaixoCusto(row)) return true;
        if (!tipoItemSemValor(row).isEmpty()) return false;   // item sem valor (F9)
        double precoVenda = getPrecoTabelaLinha(row);
        if (precoVenda <= 0) return false;
        double precoPraticado = precoEfetivoLinha(row);
        return precoPraticado < precoVenda - TOLERANCIA_PRECO;
    }

    /** Mesmo que isLinhaAbaixoPrecoTabela (mantido por compatibilidade). Não bloqueia mais a venda. */
    public boolean isLinhaAbaixoLimite(int row) {
        return isLinhaAbaixoPrecoTabela(row);
    }

    /**
     * Aviso no momento em que o item é lançado/alterado (só mensagem, a senha é pedida no F12).
     * Não mostra nada se o valor estiver liberado (>= preço de venda).
     */
    public void avisarFaixaDePreco(Object descricao, double precoPraticado, double precoVenda, double custo) {
        ControlePreco.avisar(this, descricao, precoPraticado, precoVenda, custo, "ao FINALIZAR A VENDA (F12)");
    }

    /** Escreve (ou limpa) o aviso de preço abaixo do custo / do preço de venda na coluna Observação */
    public void atualizarObservacaoPreco(int row) {
        int colObs = getIndiceColunaObservacao();
        if (colObs < 0 || row < 0 || row >= tableModelItens.getRowCount()) return;
        if (!tipoItemSemValor(row).isEmpty()) return;   // a Observação guarda o tipo do item sem valor (F9)

        Object atual = tableModelItens.getValueAt(row, colObs);
        String textoAtual = atual != null ? atual.toString() : "";
        double praticado = precoEfetivoLinha(row);

        String novoTexto = null;
        if (isLinhaAbaixoCusto(row)) {
            novoTexto = String.format("%s - 2 SENHAS ADM (Custo R$ %.2f / Prat. R$ %.2f)",
                    OBS_ABAIXO_CUSTO, getCustoLinha(row), praticado);
        } else if (isLinhaAbaixoPrecoTabela(row)) {
            novoTexto = String.format("%s (Venda R$ %.2f / Prat. R$ %.2f)",
                    OBS_ABAIXO_PRECO, getPrecoTabelaLinha(row), praticado);
        }

        if (novoTexto != null) {
            if (!novoTexto.equals(textoAtual)) {
                tableModelItens.setValueAt(novoTexto, row, colObs);
            }
        } else if (textoAtual.startsWith(OBS_ABAIXO_PRECO) || textoAtual.startsWith(OBS_ABAIXO_CUSTO)) {
            tableModelItens.setValueAt("", row, colObs);
        }
    }

    public void atualizarObservacoesTodasLinhas() {
        if (tableModelItens == null) return;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            preencherDescontoCarregado(i);   // 1.32.0: antes do aviso de preço (usa o preço com desconto)
            atualizarObservacaoPreco(i);
            preencherColunasIdentificacao(i);
        }
    }

    // ===== Colunas Controle / Produto / EAN (ficam no final da grade de itens) =====
    public static final String COL_CONTROLE = "Controle";
    public static final String COL_PRODUTO = "Cód. Produto";
    public static final String COL_EAN = "EAN";
    /** 1.32.0: desconto no item - digite o valor em R$ (ex.: 5,00) ou a porcentagem (ex.: 10%). */
    public static final String COL_DESCONTO = "Desconto";

    /** 1.32.0: índice da coluna Desconto no modelo (-1 se ainda não existe). */
    public int getIndiceColunaDesconto() {
        return getIndiceColunaItens(COL_DESCONTO);
    }

    /** 1.32.0: valor bruto da linha (quantidade x preço praticado), em centavos arredondados. */
    public double valorBrutoLinha(int row) {
        double qtd = converterQuantidade(String.valueOf(tableModelItens.getValueAt(row, 3)));
        double preco = converterValor(tableModelItens.getValueAt(row, 5));
        return Math.round(qtd * preco * 100.0) / 100.0;
    }

    /**
     * 1.32.0: desconto da linha em R$, pelo texto da coluna Desconto ("5,00" = R$ 5,00; "10%" = 10% do bruto).
     * Nunca deixa o item zerado (no máximo o bruto menos 1 centavo).
     */
    public double descontoLinha(int row) {
        int col = getIndiceColunaDesconto();
        if (col < 0 || row < 0 || row >= tableModelItens.getRowCount()) return 0.0;
        if (!tipoItemSemValor(row).isEmpty()) return 0.0;   // item sem valor (F9) não tem desconto
        Object v = tableModelItens.getValueAt(row, col);
        String s = v == null ? "" : v.toString().trim().replace("R$", "").replace(" ", "");
        if (s.isEmpty()) return 0.0;
        double bruto = valorBrutoLinha(row);
        double d;
        try {
            boolean pct = s.endsWith("%");
            if (pct) s = s.substring(0, s.length() - 1);
            // "1.234,56" / "5,50" (vírgula decimal) ou "5.50" (ponto decimal)
            double n = Double.parseDouble(s.contains(",") ? s.replace(".", "").replace(",", ".") : s);
            d = pct ? bruto * n / 100.0 : n;
        } catch (Exception e) {
            return 0.0;
        }
        d = Math.round(d * 100.0) / 100.0;
        if (d <= 0) return 0.0;
        return Math.min(d, Math.max(0.0, bruto - 0.01));
    }

    /** 1.32.0: preço unitário efetivo da linha (preço praticado menos o desconto rateado na quantidade). */
    public double precoEfetivoLinha(int row) {
        double preco = converterValor(tableModelItens.getValueAt(row, 5));
        double desc = descontoLinha(row);
        if (desc <= 0) return preco;
        double qtd = converterQuantidade(String.valueOf(tableModelItens.getValueAt(row, 3)));
        return qtd > 0 ? preco - desc / qtd : preco;
    }

    /**
     * 1.32.0: pré-venda carregada do banco: o desconto não fica gravado à parte, é a diferença
     * entre quantidade x preço e o subtotal. Preenche a coluna Desconto (em R$) sem disparar eventos.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void preencherDescontoCarregado(int row) {
        int col = getIndiceColunaDesconto();
        if (col < 0 || row < 0 || row >= tableModelItens.getRowCount()) return;
        Object atual = tableModelItens.getValueAt(row, col);
        if (atual != null && !atual.toString().trim().isEmpty()) return;
        if (!tipoItemSemValor(row).isEmpty()) return;
        double dif = valorBrutoLinha(row) - converterValor(tableModelItens.getValueAt(row, 6));
        if (dif > 0.005) {
            java.util.Vector linha = (java.util.Vector) tableModelItens.getDataVector().get(row);
            definirValorSemEvento(linha, col, String.format("%.2f", dif));
        }
    }

    public int getIndiceColunaItens(String nome) {
        if (tableModelItens == null) return -1;
        for (int i = 0; i < tableModelItens.getColumnCount(); i++) {
            if (nome.equalsIgnoreCase(tableModelItens.getColumnName(i))) return i;
        }
        return -1;
    }

    /** Adiciona as colunas no FINAL da grade, sem mudar a posição das colunas existentes */
    public void garantirColunasIdentificacao() {
        for (String nome : new String[]{COL_CONTROLE, COL_PRODUTO, COL_EAN, COL_DESCONTO}) {
            if (getIndiceColunaItens(nome) < 0) {
                tableModelItens.addColumn(nome);
            }
        }
        preencherIdentificacaoTodasLinhas();
    }

    public void preencherIdentificacaoTodasLinhas() {
        if (tableModelItens == null) return;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            preencherColunasIdentificacao(i);
        }
        if (gridItensPedido != null) gridItensPedido.repaint();
    }

    /**
     * Preenche Controle / Produto / EAN da linha direto nos dados da grade,
     * sem disparar eventos (não salva pré-venda nem mexe em estoque).
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void preencherColunasIdentificacao(int row) {
        if (tableModelItens == null || row < 0 || row >= tableModelItens.getRowCount()) return;
        Object cod = tableModelItens.getValueAt(row, 1);
        Object[] prod = buscarProdutoPorCodigo(cod != null ? cod.toString() : null);
        if (prod == null) return;

        java.util.Vector linha = (java.util.Vector) tableModelItens.getDataVector().get(row);
        definirValorSemEvento(linha, getIndiceColunaItens(COL_CONTROLE), prod[0]);
        definirValorSemEvento(linha, getIndiceColunaItens(COL_PRODUTO), prod.length > 7 ? prod[7] : "");
        definirValorSemEvento(linha, getIndiceColunaItens(COL_EAN), prod[1]);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void definirValorSemEvento(java.util.Vector linha, int indice, Object valor) {
        if (indice < 0) return;
        while (linha.size() <= indice) linha.add(null);
        linha.set(indice, valor);
    }

    /**
     * Valida os preços antes de finalizar (F12):
     *  - algum item abaixo do CUSTO          -> informa os itens e pede a senha de 2 administradores
     *  - algum item abaixo do PREÇO DE VENDA -> pede a senha de 1 administrador
     *  - preço de venda até o preço margem, ou acima -> liberado
     * Quando há item abaixo do custo, as 2 senhas também autorizam os itens abaixo do preço de venda.
     * Retorna true se a venda pode continuar.
     */
    public boolean validarPrecosParaFinalizacao() {
        if (gridItensPedido != null && gridItensPedido.isEditing()) {
            gridItensPedido.getCellEditor().stopCellEditing();
        }
        adminAutorizadorDesconto = null;

        List<String> itensAbaixoCusto = new ArrayList<>();
        List<String> itensAbaixoVenda = new ArrayList<>();
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            if (!tipoItemSemValor(i).isEmpty()) continue;   // 1.31.4: brinde / bonificado / troca / consignado
            Object cod = tableModelItens.getValueAt(i, 1);
            Object[] prod = buscarProdutoPorCodigo(cod != null ? cod.toString() : null);
            if (prod == null) {
                System.out.println("[PDV F12] Produto não encontrado na base para o código: " + cod);
            }

            double precoPraticado = precoEfetivoLinha(i);
            double precoVenda = getPrecoTabelaLinha(i);
            double precoCusto = (prod != null) ? getCustoProduto(prod) : 0.0;
            Object descricao = tableModelItens.getValueAt(i, 2);
            System.out.printf("[PDV F12] Item %d cod=%s praticado=%.2f venda=%.2f margem=%.2f custo=%.2f%n",
                    i + 1, cod, precoPraticado, precoVenda, getPrecoMargemLinha(i), precoCusto);

            ControlePreco.Faixa faixa = ControlePreco.classificar(precoPraticado, precoVenda, precoCusto);
            if (faixa == ControlePreco.Faixa.ABAIXO_CUSTO) {
                itensAbaixoCusto.add(String.format("Item %d - %s: R$ %.2f (custo R$ %.2f)",
                        i + 1, descricao, precoPraticado, precoCusto));
            } else if (faixa == ControlePreco.Faixa.ABAIXO_PRECO_VENDA) {
                itensAbaixoVenda.add(String.format("Item %d - %s: R$ %.2f (preço de venda R$ %.2f)",
                        i + 1, descricao, precoPraticado, precoVenda));
            }
        }

        String autorizador = ControlePreco.autorizar(this, itensAbaixoCusto, itensAbaixoVenda, "Venda");
        if (autorizador == null) {
            JOptionPane.showMessageDialog(this, "Venda não autorizada. Não foi possível finalizar a venda.", "Acesso Negado", JOptionPane.ERROR_MESSAGE);
            return false;
        }
        if (!autorizador.isEmpty()) {
            adminAutorizadorDesconto = autorizador;
            System.out.println("[PDV F12] Venda abaixo do " + (itensAbaixoCusto.isEmpty() ? "preço de venda" : "custo")
                    + " autorizada por: " + autorizador);
        }
        return true;
    }

    public double getCustoProduto(Object[] prod) {
        if (prod.length > 6 && prod[6] != null) {
            try {
                return Double.parseDouble(prod[6].toString());
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    public void recalculaLinhaItem(int row, int colAlterada) {
        if (row < 0 || row >= tableModelItens.getRowCount()) return;

        String codProd = tableModelItens.getValueAt(row, 1).toString();
        Object[] prodOriginal = null;
        for (Object[] p : baseProdutos) {
            if (p[0].toString().equals(codProd)) {
                prodOriginal = p;
                break;
            }
        }

        if (prodOriginal == null) return;

        double precoTab = (Double) prodOriginal[3];
        double qtd = converterQuantidade(tableModelItens.getValueAt(row, 3).toString());
        double precoPraticado;

        try {
            precoPraticado = Double.parseDouble(tableModelItens.getValueAt(row, 5).toString().replace(",", "."));
        } catch (Exception e) {
            precoPraticado = precoTab;
        }

        // 1.31.4: item sem valor (F9) com preço digitado volta a ser item normal
        boolean semValor = !tipoItemSemValor(row).isEmpty();
        if (semValor && precoPraticado > TOLERANCIA_PRECO) {
            tableModelItens.setValueAt("", row, getIndiceColunaObservacao());
            semValor = false;
        }

        // Valor digitado na grade: só avisa (abaixo do custo = 2 senhas, abaixo do preço de venda = 1 senha no F12)
        if (colAlterada == 5 && !semValor) {
            avisarFaixaDePreco(tableModelItens.getValueAt(row, 2), precoPraticado, precoTab,
                    getCustoProduto(prodOriginal));
        } else if (!semValor && colAlterada >= 0 && colAlterada == getIndiceColunaDesconto() && descontoLinha(row) > 0) {
            // 1.32.0: desconto no item -> mesmo aviso, com o preço unitário já descontado
            avisarFaixaDePreco(tableModelItens.getValueAt(row, 2), precoEfetivoLinha(row), precoTab,
                    getCustoProduto(prodOriginal));
        }

        // 1.32.0: subtotal = quantidade x preço - desconto do item
        double subtotal = Math.round(qtd * precoPraticado * 100.0) / 100.0 - descontoLinha(row);
        tableModelItens.setValueAt(String.format("%.2f", subtotal), row, 6);
        atualizarObservacaoPreco(row);
        atualizarTotalVenda();
    }

    public void atualizarTotalVenda() {
        totalVenda = 0.0;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            try {
                totalVenda += Double.parseDouble(tableModelItens.getValueAt(i, 6).toString().replace(",", "."));
            } catch (Exception ignored) {}
        }
        if (lblTotalPedido != null) {
            lblTotalPedido.setText(String.format("TOTAL DO PEDIDO: R$ %.2f", totalVenda));
        }
    }

    public JPanel criarPainelInferior() {
        JPanel panelInferior = new JPanel(new BorderLayout(5, 5));
        panelInferior.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        lblTotalPedido = new JLabel(String.format("TOTAL DO PEDIDO: R$ %.2f", totalVenda));
        lblTotalPedido.setFont(new Font("SansSerif", Font.BOLD, 18));
        lblTotalPedido.setForeground(SAP_BLUE_DARK);

        JPanel panelBotoesAcao = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 5));
        JButton btnFinalizar = new JButton("Finalizar Venda (F12)");
        JButton btnRemoverItem = new JButton("Remover Item");

        estilarBotao(btnFinalizar, SAP_BTN_GREEN);
        estilarBotao(btnRemoverItem, SAP_BTN_RED);

        btnFinalizar.addActionListener(e -> finalizarVenda());
        btnRemoverItem.addActionListener(e -> removerItemSelecionado());

        panelBotoesAcao.add(btnRemoverItem);
        panelBotoesAcao.add(btnFinalizar);

        panelInferior.add(lblTotalPedido, BorderLayout.WEST);
        panelInferior.add(panelBotoesAcao, BorderLayout.EAST);

        return panelInferior;
    }

    public void removerItemSelecionado() {
        int selView = gridItensPedido.getSelectedRow();
        int selRow = (selView != -1) ? gridItensPedido.convertRowIndexToModel(selView) : -1;
        if (selRow != -1) {
            String codProd = tableModelItens.getValueAt(selRow, 1).toString();
            double qtd = converterQuantidade(tableModelItens.getValueAt(selRow, 3).toString());

            for (Object[] prod : baseProdutos) {
                if (prod[0].toString().equals(codProd)) {
                    double est = Double.parseDouble(prod[5].toString());
                    prod[5] = est + qtd;
                    break;
                }
            }

            tableModelItens.removeRow(selRow);
            atualizarGridProdutos();
            atualizarTotalVenda();
        } else {
            JOptionPane.showMessageDialog(this, "Selecione um item da lista para remover.", "Aviso", JOptionPane.WARNING_MESSAGE);
        }
    }

    public void finalizarVenda() {
        if (tableModelItens.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Não há itens no pedido para finalizar a venda!", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (!validarPrecosParaFinalizacao()) {
            return;
        }

        JOptionPane.showMessageDialog(this,
                String.format(
                        "Venda realizada com sucesso!\n" +
                                "Cliente: %d - %s\n" +
                                "CPF/CNPJ: %s\n" +
                                "Total: R$ %.2f",
                        idClienteSelecionadoVenda,
                        txtCliNome.getText(),
                        txtCliDoc.getText(),
                        totalVenda
                ),
                "Sucesso",
                JOptionPane.INFORMATION_MESSAGE);

        tableModelItens.setRowCount(0);
        atualizarTotalVenda();
        focarPesquisaProduto();
    }

    // =========================================================================
    // EQUIPAMENTOS CONTROLADOS (chopeira etc.): bloqueia se não houver unidade livre
    // =========================================================================
    /** Soma a quantidade do produto já lançada no pedido (ignorarLinha = -1 para somar todas). */
    public double quantidadeNoPedido(String codProd, int ignorarLinha) {
        double total = 0;
        if (tableModelItens == null || codProd == null) return 0;
        for (int i = 0; i < tableModelItens.getRowCount(); i++) {
            if (i == ignorarLinha) continue;
            Object cod = tableModelItens.getValueAt(i, 1);
            if (cod != null && cod.toString().trim().equals(codProd.trim())) {
                try {
                    total += converterQuantidade(tableModelItens.getValueAt(i, 3).toString());
                } catch (Exception ignored) {}
            }
        }
        return total;
    }

    /**
     * Produto "controlado por unidade": só deixa vender se houver unidades disponíveis
     * para a quantidade total. Se não houver, mostra para qual cliente cada uma está locada.
     * Produtos comuns: retorna true sem mostrar nada.
     */
    public boolean verificarEquipamentoControlado(String codProd, double quantidadeTotal) {
        try {
            int controle = Integer.parseInt(codProd.replaceAll("[^0-9]", ""));
            boolean ok = estoque.AvisoEquipamento.podeVender(this, controle, quantidadeTotal, usuarioLogado);
            if (ok && quantidadeTotal > 0) perguntarAgendaEquipamento(codProd, controle);
            return ok;
        } catch (Exception e) {
            return true;
        }
    }

    // ------------------------------------------------------------------ 1.10.0: situacao das chopeiras na pesquisa
    /** controle -> {disponiveis, com cliente, outros}; lido em segundo plano, no maximo a cada 15 s. */
    private volatile java.util.Map<Integer, int[]> statusEquipamentos = new java.util.HashMap<>();
    private volatile long statusEquipamentosLido;
    private volatile boolean lendoStatusEquipamentos;
    private static final Color VERDE_EQUIP = new Color(200, 240, 205), LARANJA_EQUIP = new Color(255, 214, 160),
            VERDE_EQUIP_TXT = new Color(27, 94, 32), LARANJA_EQUIP_TXT = new Color(191, 54, 12);

    /** Recarrega a situacao das chopeiras (fora da tela) e repinta a lista de produtos. */
    protected void atualizarStatusEquipamentos(boolean forcar) {
        if (lendoStatusEquipamentos) return;
        if (!forcar && System.currentTimeMillis() - statusEquipamentosLido < 15000) return;
        lendoStatusEquipamentos = true;
        new SwingWorker<java.util.Map<Integer, int[]>, Void>() {
            @Override protected java.util.Map<Integer, int[]> doInBackground() { return estoque.EquipamentoRepository.resumoPorControle(); }
            @Override protected void done() {
                lendoStatusEquipamentos = false;
                try {
                    statusEquipamentos = get();
                    statusEquipamentosLido = System.currentTimeMillis();
                    if (gridProdutos != null) gridProdutos.repaint();
                } catch (Exception ignorado) { }
            }
        }.execute();
    }

    /** Linha de produto controlado: verde = tem disponivel, laranja = todas com cliente; contagem na descricao. */
    private void pintarEquipamento(JTable t, Component comp, int row, int column) {
        if (statusEquipamentos.isEmpty()) return;
        int mr = t.convertRowIndexToModel(row);
        Object v = t.getModel().getValueAt(mr, 4);
        if (v == null) return;
        int controle;
        try { controle = Integer.parseInt(v.toString().replaceAll("[^0-9]", "")); } catch (Exception e) { return; }
        int[] s = statusEquipamentos.get(controle);
        if (s == null) return;
        boolean disp = s[0] > 0;
        if (!t.isRowSelected(row)) {
            comp.setBackground(disp ? VERDE_EQUIP : LARANJA_EQUIP);
            comp.setForeground(disp ? VERDE_EQUIP_TXT : LARANJA_EQUIP_TXT);
        }
        if (t.convertColumnIndexToModel(column) == 0 && comp instanceof JLabel) {
            JLabel l = (JLabel) comp;
            String txt = s[0] + s[1] + s[2] == 0 ? "sem unidade cadastrada"
                    : s[0] + (s[0] == 1 ? " disponível" : " disponíveis") + " · " + s[1] + " com cliente"
                    + (s[2] > 0 ? " · " + s[2] + " na fábrica" : "");
            l.setText(l.getText() + "   [ " + txt + " ]");
            l.setFont(l.getFont().deriveFont(Font.BOLD));
        }
    }

    /** 1.10.0: datas (entrega / evento / retirada) digitadas nesta venda, por codigo do produto controlado. */
    protected final java.util.Map<String, Object[]> agendaEquipamentosVenda = new java.util.LinkedHashMap<>();

    /** 1.10.0: venda nova / cancelada - esquece a agenda da chopeira da venda anterior. */
    protected void limparAgendaEquipamentos() { agendaEquipamentosVenda.clear(); }

    /** Ao escolher a chopeira: abre a agenda (opcional) uma vez por produto nesta venda. */
    private void perguntarAgendaEquipamento(String codProd, int controle) {
        // a venda confere a chopeira mais de uma vez (ao escolher e depois da quantidade): pergunta UMA vez por venda.
        // So esquece o que nao esta no pedido ha mais de 10 minutos (item removido / venda abandonada).
        long agora = System.currentTimeMillis();
        agendaEquipamentosVenda.entrySet().removeIf(e -> quantidadeNoPedido(e.getKey(), -1) <= 0
                && e.getValue().length > 2 && agora - (Long) e.getValue()[2] > 10 * 60 * 1000L);
        if (agendaEquipamentosVenda.containsKey(codProd.trim())) return;
        if (!estoque.AvisoEquipamento.controlado(controle)) return;
        String desc = "";
        try (java.sql.Connection c = util.Conexao.getConexao();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT descricao FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (java.sql.ResultSet rs = ps.executeQuery()) { if (rs.next() && rs.getString(1) != null) desc = rs.getString(1); }
        } catch (Exception ignorado) { }
        String cliente = txtBuscaCliente == null ? "" : txtBuscaCliente.getText();
        String kit = "";
        try (java.sql.Connection c = util.Conexao.getConexao()) {
            estoque.TabelasEstoque.garantir(c);
            kit = estoque.KitEquipamentoRepository.textoAcompanha(c, controle, null);
        } catch (Exception ignorado) { }
        java.util.List<estoque.EquipamentoRepository.Unidade> unidades = null;
        try {
            unidades = new estoque.EquipamentoRepository(usuarioLogado).listar(controle, null, null);
            unidades.removeIf(estoque.EquipamentoRepository.Unidade::semUnidade);
        } catch (Exception ignorado) { }
        // 1.10.0: unidades do equipamento (verde = disponivel / laranja = com cliente) + agenda
        estoque.AvisoEquipamento.Escolha esc = estoque.AvisoEquipamento.perguntarAgendaEUnidades(this, controle, desc, cliente, kit, unidades);
        agendaEquipamentosVenda.put(codProd.trim(), new Object[]{controle, esc == null ? null : esc.datas, System.currentTimeMillis(),
                esc == null ? new java.util.ArrayList<Integer>() : esc.unidades});
    }

    /** Depois de gravar a venda: guarda as datas para a chopeira (aplicadas quando a unidade for ligada a venda). */
    protected void gravarAgendaEquipamentosDaVenda(long idVenda) {
        gravarAgendaEquipamentosDaVenda(idVenda, 0, "");
    }

    /**
     * 1.10.0: depois de gravar a venda - datas da chopeira + o que acompanha (ficha / kit, CO2 pelos litros do pedido);
     * com o Controle de Anexos ligado, abre a leitura dos codigos de barras (chopeira, barril, cilindro, transformador).
     */
    protected void gravarAgendaEquipamentosDaVenda(long idVenda, int idCliente, String nomeCliente) {
        try {
            java.math.BigDecimal litros = java.math.BigDecimal.ZERO;
            java.util.List<estoque.DialogoAnexosVenda.Principal> principais = new java.util.ArrayList<>();
            java.util.List<String> avisosEscolha = new java.util.ArrayList<>();
            try (java.sql.Connection c = util.Conexao.getConexao()) {
                estoque.TabelasEstoque.garantir(c);
                litros = estoque.KitEquipamentoRepository.litrosDaVenda(c, idVenda);
                for (java.util.Map.Entry<String, Object[]> e : agendaEquipamentosVenda.entrySet()) {
                    int qtd = Math.max(1, (int) Math.round(quantidadeNoPedido(e.getKey(), -1)));
                    int controle = (Integer) e.getValue()[0];
                    java.time.LocalDate[] d = (java.time.LocalDate[]) e.getValue()[1];
                    if (d == null) d = new java.time.LocalDate[3];
                    String acomp = estoque.KitEquipamentoRepository.textoAcompanha(c, controle, litros);
                    try {
                        estoque.EquipamentoRepository.gravarAgendaDaVenda(idVenda, controle, d[0], d[1], d[2], acomp);
                    } catch (Exception ex) {
                        System.err.println("[Agenda equipamento] venda " + idVenda + ": " + ex.getMessage());
                    }
                    principais.add(new estoque.DialogoAnexosVenda.Principal(controle, descricaoProduto(c, controle), qtd, acomp));
                    // 1.10.0: chopeira(s) escolhida(s) na lista (verdes) vao para o cliente ligadas a esta venda
                    if (e.getValue().length > 3 && e.getValue()[3] instanceof java.util.List) {
                        @SuppressWarnings("unchecked")
                        java.util.List<Integer> escolhidas = (java.util.List<Integer>) e.getValue()[3];
                        int n = 0;
                        for (Integer id : escolhidas) {
                            if (n++ >= qtd) break; // no maximo a quantidade vendida
                            try {
                                String av = new estoque.EquipamentoRepository(usuarioLogado).enviarUnidadeLida(id, idVenda,
                                        idCliente > 0 ? String.valueOf(idCliente) : "", nomeCliente, acomp);
                                if (av != null) avisosEscolha.add(av);
                            } catch (Exception ex) {
                                avisosEscolha.add("Unidade " + id + ": " + ex.getMessage());
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                System.err.println("[Agenda equipamento] venda " + idVenda + ": " + ex.getMessage());
            }
            if (!avisosEscolha.isEmpty()) {
                javax.swing.JOptionPane.showMessageDialog(this, "Equipamento escolhido:\n\n• " + String.join("\n• ", avisosEscolha)
                        + "\n\nO sistema manda outra unidade disponível no lugar.", "Equipamento", javax.swing.JOptionPane.WARNING_MESSAGE);
            }
            if ((!principais.isEmpty() || litros.signum() > 0) && estoque.KitEquipamentoRepository.anexosAtivo()) {
                estoque.DialogoAnexosVenda.abrir(this, usuarioLogado, idVenda, idCliente, nomeCliente, principais, litros);
            }
        } finally {
            agendaEquipamentosVenda.clear();
            atualizarStatusEquipamentos(true);
        }
    }

    private static String descricaoProduto(java.sql.Connection c, int controle) {
        try (java.sql.PreparedStatement ps = c.prepareStatement("SELECT descricao FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (java.sql.ResultSet rs = ps.executeQuery()) { if (rs.next() && rs.getString(1) != null) return rs.getString(1).trim(); }
        } catch (Exception ignorado) { }
        return "PRODUTO " + controle;
    }

    public void exibirFichaEInserirItem(Object[] prod) {
        // Equipamento controlado (chopeira): confere antes de abrir a ficha
        if (!verificarEquipamentoControlado(prod[0].toString(), quantidadeNoPedido(prod[0].toString(), -1) + 1)) {
            focarPesquisaProduto();
            return;
        }

        double precoTabela = (Double) prod[3];
        double precoMinimo = (Double) prod[4];
        double estoqueAtual = Double.parseDouble(prod[5].toString());

        JPanel panelFicha = new JPanel(new GridLayout(7, 2, 5, 5));
        panelFicha.add(new JLabel("Código:"));
        panelFicha.add(new JLabel(prod[0].toString()));

        panelFicha.add(new JLabel("Descrição:"));
        panelFicha.add(new JLabel(prod[2].toString()));

        panelFicha.add(new JLabel("Estoque Atual:"));
        panelFicha.add(new JLabel(String.valueOf(estoqueAtual)));

        panelFicha.add(new JLabel("Preço Margem (R$):"));
        JLabel lblPrecoVenda = new JLabel(String.format("%.2f", precoMinimo));
        lblPrecoVenda.setFont(lblPrecoVenda.getFont().deriveFont(Font.BOLD));
        panelFicha.add(lblPrecoVenda);
        panelFicha.add(new JLabel("Preço de Venda - abaixo pede senha (R$):"));
        panelFicha.add(new JLabel(String.format("%.2f", precoTabela)));

        panelFicha.add(new JLabel("Quantidade desejada:"));
        JTextField txtQtdInput = new JTextField("1");
        panelFicha.add(txtQtdInput);

        panelFicha.add(new JLabel("Valor de Venda (R$):"));
        JTextField txtValorVendaInput = new JTextField(String.format("%.2f", precoMinimo));
        panelFicha.add(txtValorVendaInput);

        // Ao abrir a janela, o cursor já fica na Quantidade desejada (com o valor selecionado)
        txtQtdInput.addAncestorListener(new javax.swing.event.AncestorListener() {
            @Override
            public void ancestorAdded(javax.swing.event.AncestorEvent ev) {
                txtQtdInput.removeAncestorListener(this);
                txtQtdInput.requestFocusInWindow();
                SwingUtilities.invokeLater(() -> {
                    txtQtdInput.requestFocusInWindow();
                    txtQtdInput.selectAll();
                });
            }
            @Override public void ancestorRemoved(javax.swing.event.AncestorEvent ev) { }
            @Override public void ancestorMoved(javax.swing.event.AncestorEvent ev) { }
        });
        txtQtdInput.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent ev) {
                SwingUtilities.invokeLater(txtQtdInput::selectAll);
            }
        });

        // 1.9.3: só teclado - Quantidade selecionada; Enter -> Valor de Venda (selecionado); Enter -> OK; Enter grava; ESC fecha
        int res = DialogoQuantidadeValor.mostrar(this, "Ficha do Material - Confirmar Inclusão", panelFicha,
                txtQtdInput, txtValorVendaInput) ? JOptionPane.OK_OPTION : JOptionPane.CANCEL_OPTION;

        if (res == JOptionPane.OK_OPTION) {
            double qtd;
            try {
                qtd = Double.parseDouble(txtQtdInput.getText().replace(",", "."));
                if (qtd <= 0) qtd = 1;
            } catch (Exception e) {
                qtd = 1;
            }

            // Equipamento controlado: confere a quantidade digitada
            if (!verificarEquipamentoControlado(prod[0].toString(), quantidadeNoPedido(prod[0].toString(), -1) + qtd)) {
                focarPesquisaProduto();
                return;
            }

            double valorVendaPraticado;
            try {
                valorVendaPraticado = Double.parseDouble(txtValorVendaInput.getText().replace(",", "."));
            } catch (Exception e) {
                valorVendaPraticado = precoMinimo; // valor inválido: usa o preço de venda
            }

            if (valorVendaPraticado <= 0) {
                JOptionPane.showMessageDialog(this, "Informe um valor de venda maior que zero.",
                        "Valor Inválido", JOptionPane.ERROR_MESSAGE);
                exibirFichaEInserirItem(prod); // reabre a ficha para corrigir
                return;
            }

            // Abaixo do custo (2 senhas) ou do preço de venda (1 senha): só avisa, a senha é pedida no F12.
            // Do preço de venda até o preço margem, ou acima: liberado, sem aviso.
            avisarFaixaDePreco(prod[2], valorVendaPraticado, precoTabela, getCustoProduto(prod));

            if (estoqueAtual <= 0) {
                JOptionPane.showMessageDialog(this, "Atenção: Produto com estoque zerado (" + estoqueAtual + "). Registrando assim mesmo.", "Aviso de Estoque", JOptionPane.WARNING_MESSAGE);
            }

            incluirLinhaItem(prod, qtd, precoTabela, valorVendaPraticado);
            // 1.9.12: o cursor fica na pesquisa vazia (incluirLinhaItem); a grade continua com a ultima pesquisa.
            // Seta para baixo na pesquisa volta para a grade.
        }
    }

    /** Seleciona na lista de produtos a linha do controle informado e põe o cursor nela. */
    public void selecionarProdutoNaGrade(String controle) {
        if (gridProdutos == null || tableModelProdutos == null) return;
        for (int i = 0; i < tableModelProdutos.getRowCount(); i++) {
            Object v = tableModelProdutos.getValueAt(i, 4); // coluna Controle
            if (v != null && controle.equals(v.toString())) {
                int r = gridProdutos.convertRowIndexToView(i);
                if (r < 0) break;
                if (tabbedPane != null) tabbedPane.setSelectedIndex(0);
                gridProdutos.setRowSelectionInterval(r, r);
                gridProdutos.scrollRectToVisible(gridProdutos.getCellRect(r, 0, true));
                gridProdutos.requestFocusInWindow();
                return;
            }
        }
        focarPesquisaProduto(); // o produto saiu da lista: volta para a pesquisa
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            new SistemaVendasSAP().setVisible(true);
            // Abre o painel com as 5 abas ativas

            GerenciadorRelatorios.exibirTodosOsRelatorios(null);
        });
    }


}