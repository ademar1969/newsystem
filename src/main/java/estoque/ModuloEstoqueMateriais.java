package estoque;

import java.awt.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * ============================================================================
 *  EST - ESTOQUE DE MATERIAIS (modulo independente)
 * ============================================================================
 *  1. Ficha Kardex: todas as movimentacoes de um produto, com saldo linha a linha
 *     (vendas, retornos, cancelamentos, notas de entrada, transferencias, ajustes,
 *     inventario), usuario, quem autorizou e motivo.
 *  2. Lancar movimentacao: entrada (ajuste), entrada por nota (fornecedor/numero),
 *     baixa (perda, avaria...) e INVENTARIO (informa a contagem fisica e o sistema
 *     lanca a diferenca). Exige ADMINISTRADOR: logado como administrador ou
 *     login + senha de um administrador.
 *  3. Movimentacoes: consulta geral para auditoria.
 *
 *  Movimentos NAO podem ser excluidos nem alterados (correcao = novo movimento).
 * ============================================================================
 */
public class ModuloEstoqueMateriais extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERDE = new Color(20, 110, 60);
    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");

    private final String usuario;
    private final EstoqueMateriaisRepository repo = new EstoqueMateriaisRepository();
    private final JTabbedPane abas = new JTabbedPane();

    // ---- ficha
    private final JTextField txtProdFicha = new JTextField(22);
    private final JTextField txtFichaIni = new JTextField(8);
    private final JTextField txtFichaFim = new JTextField(8);
    private final JLabel lblFichaProduto = new JLabel("Informe o produto (EAN, controle, código ou descrição) e tecle ENTER.");
    private final JLabel lblFichaResumo = new JLabel(" ");
    private final DefaultTableModel mFicha = modelo("Data / Hora", "Tipo", "Documento", "Fornecedor / Cliente",
            "Entrada", "Saída", "Saldo", "Usuário", "Autorizado por", "Motivo");
    private final JTable tFicha = new JTable(mFicha);
    private EstoqueMateriaisRepository.Produto produtoFicha;

    // ---- lancamento
    private final JTextField txtProdLanc = new JTextField(22);
    private final JLabel lblProdLanc = new JLabel("Nenhum produto selecionado.");
    private final JComboBox<EstoqueMateriaisRepository.Operacao> cbOperacao = new JComboBox<>();
    private final JToggleButton btnModoEntrada = new JToggleButton("ENTRADA  (+)");
    private final JToggleButton btnModoSaida = new JToggleButton("SAÍDA  (−)");
    private final JToggleButton btnModoInventario = new JToggleButton("INVENTÁRIO  (contagem)");
    private final JLabel lblRegraAutorizacao = new JLabel(" ");
    private final JLabel lblQuantidade = new JLabel("Quantidade:");
    private final JTextField txtQuantidade = new JTextField(10);
    private final JTextField txtDocumento = new JTextField(20);
    private final JTextField txtFornecedor = new JTextField(30);
    private final JTextArea txtMotivo = new JTextArea(3, 40);
    private final JLabel lblPrevia = new JLabel(" ");
    private final JButton btnGravar = new JButton("Gravar movimento (exige administrador)");
    private EstoqueMateriaisRepository.Produto produtoLanc;

    // ---- movimentos
    private final JTextField txtMovIni = new JTextField(8);
    private final JTextField txtMovFim = new JTextField(8);
    private final JComboBox<String> cbTipo = new JComboBox<>();
    private final JTextField txtMovUsuario = new JTextField(10);
    private final JTextField txtMovProduto = new JTextField(14);
    private final DefaultTableModel mMov = modelo("Data / Hora", "Controle", "Produto", "Tipo", "Quantidade",
            "Saldo antes", "Saldo depois", "SALDO HOJE", "Documento", "Fornecedor / Cliente", "Usuário", "Autorizado por", "Motivo");
    private final JTable tMov = new JTable(mMov);

    public ModuloEstoqueMateriais(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout(6, 6));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        JLabel titulo = new JLabel("<html><span style='font-size:13pt'><b>EST - Estoque de Materiais</b></span>"
                + " &nbsp; Ficha Kardex, ajustes e inventário &nbsp; <i>(movimentos não podem ser excluídos)</i></html>");
        titulo.setForeground(AZUL);
        add(titulo, BorderLayout.NORTH);

        Calendar cal = Calendar.getInstance();
        String hoje = DATA.format(cal.getTime());
        cal.add(Calendar.DAY_OF_MONTH, -30);
        String ha30 = DATA.format(cal.getTime());
        txtFichaIni.setText(ha30);
        txtFichaFim.setText(hoje);
        txtMovIni.setText(hoje);
        txtMovFim.setText(hoje);

        abas.addTab("Ficha Kardex", montarFicha());
        abas.addTab("Lançar Movimentação / Inventário", montarLancamento());
        abas.addTab("Movimentações (auditoria)", montarMovimentos());
        // Ao trocar de aba os dados são lidos de novo do banco (vendas feitas no caixa
        // enquanto a tela estava aberta aparecem sem precisar clicar em Pesquisar)
        abas.addChangeListener(e -> SwingUtilities.invokeLater(this::atualizarAbaAtual));
        add(abas, BorderLayout.CENTER);
    }

    /** Relê do banco os dados da aba que ficou visível. */
    private void atualizarAbaAtual() {
        switch (abas.getSelectedIndex()) {
            case 0: if (produtoFicha != null) carregarFicha(); break;
            case 1: if (produtoLanc != null) selecionarProdutoLancamento(produtoLanc); break;
            case 2: if (lerData(txtMovIni) != null && lerData(txtMovFim) != null) carregarMovimentos(); break;
            default: break;
        }
    }

    // =====================================================================
    // 1. FICHA KARDEX
    // =====================================================================
    private JComponent montarFicha() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("Produto:"));
        filtros.add(txtProdFicha);
        filtros.add(new JLabel("De:"));
        filtros.add(txtFichaIni);
        filtros.add(new JLabel("Até:"));
        filtros.add(txtFichaFim);
        JButton btnVer = new JButton("Ver ficha");
        JButton btnLancar = new JButton("Lançar movimento deste produto");
        JButton btnCsv = new JButton("Exportar (CSV/Excel)");
        filtros.add(btnVer);
        filtros.add(btnLancar);
        filtros.add(btnCsv);
        txtProdFicha.addActionListener(e -> escolherProdutoFicha());
        btnVer.addActionListener(e -> {
            if (produtoFicha == null || !txtProdFicha.getText().trim().isEmpty()) escolherProdutoFicha();
            else carregarFicha();
        });
        btnLancar.addActionListener(e -> {
            if (produtoFicha == null) { aviso("Abra a ficha de um produto primeiro."); return; }
            selecionarProdutoLancamento(produtoFicha);
            abas.setSelectedIndex(1);
        });
        btnCsv.addActionListener(e -> exportar(mFicha, "kardex_" + (produtoFicha == null ? "produto" : produtoFicha.controle)));

        lblFichaProduto.setFont(lblFichaProduto.getFont().deriveFont(Font.BOLD, 13f));
        lblFichaProduto.setForeground(AZUL);
        JPanel topo = new JPanel(new GridLayout(0, 1, 2, 2));
        topo.add(filtros);
        topo.add(lblFichaProduto);
        topo.add(lblFichaResumo);

        configurarTabela(tFicha, new int[]{135, 190, 170, 170, 75, 75, 80, 100, 110, 260});
        tFicha.setDefaultRenderer(Object.class, new RenderKardex());

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(topo, BorderLayout.NORTH);
        p.add(new JScrollPane(tFicha), BorderLayout.CENTER);
        return p;
    }

    private void escolherProdutoFicha() {
        EstoqueMateriaisRepository.Produto p = escolherProduto(txtProdFicha.getText());
        if (p == null) return;
        produtoFicha = p;
        txtProdFicha.setText("");
        carregarFicha();
    }

    private void carregarFicha() {
        if (produtoFicha == null) return;
        Date ini = lerData(txtFichaIni), fim = lerData(txtFichaFim);
        if (ini == null || fim == null) { aviso("Datas no formato dd/mm/aaaa."); return; }
        try {
            EstoqueMateriaisRepository.Ficha f = repo.ficha(produtoFicha.controle, ini, fim);
            produtoFicha = f.produto;
            lblFichaProduto.setText("Produto " + f.produto.controle + " - " + f.produto.descricao
                    + (f.produto.ean.isEmpty() ? "" : "   EAN " + f.produto.ean)
                    + (f.produto.codigoProduto.isEmpty() ? "" : "   Cód. " + f.produto.codigoProduto)
                    + "   |   SALDO ATUAL: " + EstoqueMateriaisRepository.fmt(f.produto.saldo) + " " + f.produto.unidade);
            lblFichaResumo.setText("Período " + txtFichaIni.getText() + " a " + txtFichaFim.getText()
                    + "   |   Saldo anterior: " + EstoqueMateriaisRepository.fmt(f.saldoInicialPeriodo)
                    + "   |   Entradas: " + EstoqueMateriaisRepository.fmt(f.totalEntradas)
                    + "   |   Saídas: " + EstoqueMateriaisRepository.fmt(f.totalSaidas)
                    + "   |   Movimentos: " + f.movimentos.size());
            mFicha.setRowCount(0);
            mFicha.addRow(new Object[]{txtFichaIni.getText(), "SALDO ANTERIOR", "", "", "", "",
                    EstoqueMateriaisRepository.fmt(f.saldoInicialPeriodo), "", "", ""});
            for (EstoqueMateriaisRepository.Movimento m : f.movimentos) {
                mFicha.addRow(new Object[]{DATA_HORA.format(m.data), Kardex.descricaoTipo(m.tipo), m.documento, m.pessoa,
                        m.quantidade > 0 ? EstoqueMateriaisRepository.fmt(m.quantidade) : "",
                        m.quantidade < 0 ? EstoqueMateriaisRepository.fmt(-m.quantidade) : "",
                        EstoqueMateriaisRepository.fmt(m.saldoPosterior), m.usuario, m.autorizado, m.motivo});
            }
            if (f.divergencia != null) {
                mFicha.addRow(new Object[]{"", "DIFERENÇA SEM MOVIMENTO", "saldo do cadastro alterado fora do Kardex", "",
                        f.divergencia > 0 ? EstoqueMateriaisRepository.fmt(f.divergencia) : "",
                        f.divergencia < 0 ? EstoqueMateriaisRepository.fmt(-f.divergencia) : "",
                        EstoqueMateriaisRepository.fmt(f.produto.saldo), "", "",
                        "Faça um INVENTÁRIO para registrar o saldo correto"});
            }
        } catch (Exception e) {
            erro("Não foi possível abrir a ficha", e);
        }
    }

    // =====================================================================
    // 2. LANCAMENTO (AJUSTE / INVENTARIO)
    // =====================================================================
    private JComponent montarLancamento() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new TitledBorder("Movimentação de estoque - somente administrador"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;

        JPanel linhaProd = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        linhaProd.add(txtProdLanc);
        JButton btnBuscar = new JButton("Buscar");
        linhaProd.add(btnBuscar);
        linhaProd.add(new JLabel("  (EAN, controle, código ou descrição + ENTER)"));
        linha(form, c, y++, "Produto:", linhaProd);
        lblProdLanc.setFont(lblProdLanc.getFont().deriveFont(Font.BOLD, 13f));
        lblProdLanc.setForeground(AZUL);
        linha(form, c, y++, "", lblProdLanc);
        ButtonGroup grupo = new ButtonGroup();
        JPanel linhaModo = new JPanel(new GridLayout(1, 3, 8, 0));
        estilizarModo(btnModoEntrada, VERDE);
        estilizarModo(btnModoSaida, VERMELHO);
        estilizarModo(btnModoInventario, AZUL);
        for (JToggleButton b : new JToggleButton[]{btnModoEntrada, btnModoSaida, btnModoInventario}) {
            grupo.add(b);
            linhaModo.add(b);
            b.addActionListener(e -> trocarModo());
        }
        linha(form, c, y++, "Movimento:", linhaModo);
        linha(form, c, y++, "Tipo / motivo:", cbOperacao);
        lblRegraAutorizacao.setFont(lblRegraAutorizacao.getFont().deriveFont(Font.BOLD));
        linha(form, c, y++, "", lblRegraAutorizacao);
        JPanel linhaQtd = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        linhaQtd.add(txtQuantidade);
        linhaQtd.add(lblPrevia);
        c.gridx = 0; c.gridy = y; c.weightx = 0; form.add(lblQuantidade, c);
        c.gridx = 1; c.weightx = 1; form.add(linhaQtd, c);
        y++;
        linha(form, c, y++, "Documento / Nº da nota:", txtDocumento);
        linha(form, c, y++, "Fornecedor:", txtFornecedor);
        txtMotivo.setLineWrap(true);
        txtMotivo.setWrapStyleWord(true);
        linha(form, c, y++, "Motivo (obrigatório):", new JScrollPane(txtMotivo));
        btnGravar.setFont(btnGravar.getFont().deriveFont(Font.BOLD, 13f));
        btnGravar.setEnabled(false);
        JPanel linhaBtn = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        linhaBtn.add(btnGravar);
        linha(form, c, y++, "", linhaBtn);

        JTextArea ajuda = new JTextArea(
                "Exemplos:\n"
                        + " • Produto quebrou / perdeu / venceu:  SAÍDA, escolha o motivo, quantidade  →  baixa do estoque (senha de 2 administradores).\n"
                        + " • Produto tem 10 no sistema e você achou mais 10:  ENTRADA - ajuste, quantidade 10  →  saldo 20.\n"
                        + " • Sistema tem 20, mas fisicamente só há 5:  INVENTÁRIO, contagem física 5  →  o sistema baixa 15 (2 administradores).\n"
                        + " • Chegou mercadoria com nota sem importar o XML:  ENTRADA - por nota fiscal, fornecedor e número da nota.\n"
                        + "Entrada: 1 administrador (ou administrador logado).  Saída / inventário com baixa: senha de 2 administradores diferentes.\n"
                        + "Cada movimento grava data, hora, usuário, administrador que autorizou e motivo. Não pode ser excluído:\n"
                        + "um lançamento errado se corrige com outro movimento.");
        ajuda.setEditable(false);
        ajuda.setOpaque(false);
        ajuda.setBorder(new EmptyBorder(8, 8, 8, 8));

        txtProdLanc.addActionListener(e -> buscarProdutoLancamento());
        btnBuscar.addActionListener(e -> buscarProdutoLancamento());
        cbOperacao.addActionListener(e -> atualizarFormulario());
        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { atualizarPrevia(); }
            public void removeUpdate(DocumentEvent e) { atualizarPrevia(); }
            public void changedUpdate(DocumentEvent e) { atualizarPrevia(); }
        };
        txtQuantidade.getDocument().addDocumentListener(dl);
        btnGravar.addActionListener(e -> gravarMovimento());
        btnModoSaida.setSelected(true);
        trocarModo();

        JPanel p = new JPanel(new BorderLayout());
        p.add(form, BorderLayout.NORTH);
        p.add(ajuda, BorderLayout.CENTER);
        return new JScrollPane(p);
    }

    private void buscarProdutoLancamento() {
        EstoqueMateriaisRepository.Produto p = escolherProduto(txtProdLanc.getText());
        if (p != null) selecionarProdutoLancamento(p);
    }

    private void selecionarProdutoLancamento(EstoqueMateriaisRepository.Produto p) {
        try {
            produtoLanc = repo.buscar(p.controle); // saldo atualizado
        } catch (Exception e) {
            erro("Não foi possível ler o produto", e);
            return;
        }
        txtProdLanc.setText("");
        lblProdLanc.setForeground(produtoLanc.controlaUnidades ? VERMELHO : AZUL);
        lblProdLanc.setText(produtoLanc.controle + " - " + produtoLanc.descricao
                + (produtoLanc.ean.isEmpty() ? "" : "  [EAN " + produtoLanc.ean + "]")
                + "   |   SALDO NO SISTEMA: " + EstoqueMateriaisRepository.fmt(produtoLanc.saldo) + " " + produtoLanc.unidade
                + (produtoLanc.controlaUnidades ? "   (controlado por unidade: ajuste em Produtos Controlados)" : ""));
        btnGravar.setEnabled(!produtoLanc.controlaUnidades);
        atualizarPrevia();
        txtQuantidade.requestFocusInWindow();
    }

    private static void estilizarModo(JToggleButton b, Color cor) {
        b.setFont(b.getFont().deriveFont(Font.BOLD, 15f));
        b.setForeground(cor);
        b.setFocusPainted(false);
        b.setPreferredSize(new Dimension(200, 38));
    }

    /** ENTRADA / SAÍDA / INVENTÁRIO: troca a lista de tipos (motivos) e a regra de autorização. */
    private void trocarModo() {
        cbOperacao.removeAllItems();
        for (EstoqueMateriaisRepository.Operacao o : EstoqueMateriaisRepository.Operacao.values()) {
            boolean entra = btnModoEntrada.isSelected() ? o.entrada()
                    : btnModoSaida.isSelected() ? o.saida()
                    : o == EstoqueMateriaisRepository.Operacao.INVENTARIO;
            if (entra) cbOperacao.addItem(o);
        }
        cbOperacao.setEnabled(cbOperacao.getItemCount() > 1);
        atualizarFormulario();
    }

    private void atualizarFormulario() {
        EstoqueMateriaisRepository.Operacao op = (EstoqueMateriaisRepository.Operacao) cbOperacao.getSelectedItem();
        if (op == null) return;
        boolean inventario = op == EstoqueMateriaisRepository.Operacao.INVENTARIO;
        boolean usaFornecedor = op.entrada() || op == EstoqueMateriaisRepository.Operacao.SAIDA_DEVOLUCAO;
        lblQuantidade.setText(inventario ? "Contagem física:" : op.saida() ? "Quantidade de SAÍDA:" : "Quantidade de ENTRADA:");
        txtFornecedor.setEnabled(usaFornecedor);
        if (!usaFornecedor) txtFornecedor.setText("");
        if (op.saida()) {
            lblRegraAutorizacao.setForeground(VERMELHO);
            lblRegraAutorizacao.setText("Saída de estoque: exige a senha de DOIS administradores diferentes.");
            btnGravar.setText("Gravar SAÍDA (2 administradores)");
        } else if (inventario) {
            lblRegraAutorizacao.setForeground(AZUL);
            lblRegraAutorizacao.setText("Inventário: se a contagem for MENOR que o sistema (baixa), exige 2 administradores.");
            btnGravar.setText("Gravar INVENTÁRIO");
        } else {
            lblRegraAutorizacao.setForeground(VERDE);
            lblRegraAutorizacao.setText("Entrada: administrador logado ou login + senha de um administrador.");
            btnGravar.setText("Gravar ENTRADA (administrador)");
        }
        txtDocumento.setToolTipText(op == EstoqueMateriaisRepository.Operacao.ENTRADA_NOTA
                ? "Número da nota fiscal (obrigatório)" : "Opcional (ex.: nº da contagem, ocorrência)");
        atualizarPrevia();
    }

    private void atualizarPrevia() {
        if (produtoLanc == null) { lblPrevia.setText(" "); return; }
        Double v = numero(txtQuantidade.getText());
        if (v == null) { lblPrevia.setForeground(VERMELHO); lblPrevia.setText("  digite a quantidade"); return; }
        EstoqueMateriaisRepository.Operacao op = (EstoqueMateriaisRepository.Operacao) cbOperacao.getSelectedItem();
        double saldo = produtoLanc.saldo;
        if (op == null) return;
        double delta = EstoqueMateriaisRepository.calcularDelta(op, v, saldo);
        double novo = Kardex.arred(saldo + delta);
        String acao = delta > 0 ? "ENTRADA de " + EstoqueMateriaisRepository.fmt(delta)
                : delta < 0 ? "BAIXA de " + EstoqueMateriaisRepository.fmt(-delta) : "sem diferença";
        lblPrevia.setForeground(delta < 0 ? VERMELHO : VERDE);
        lblPrevia.setText("   saldo " + EstoqueMateriaisRepository.fmt(saldo) + "  →  " + EstoqueMateriaisRepository.fmt(novo)
                + "   (" + acao + ")" + (novo < 0 ? "   ATENÇÃO: saldo ficará NEGATIVO" : ""));
    }

    private void gravarMovimento() {
        if (produtoLanc == null) { aviso("Selecione o produto."); return; }
        EstoqueMateriaisRepository.Operacao op = (EstoqueMateriaisRepository.Operacao) cbOperacao.getSelectedItem();
        Double v = numero(txtQuantidade.getText());
        String motivo = txtMotivo.getText().trim();
        if (v == null || v < 0 || (op != EstoqueMateriaisRepository.Operacao.INVENTARIO && v == 0)) {
            aviso(op == EstoqueMateriaisRepository.Operacao.INVENTARIO ? "Informe a contagem física." : "Informe a quantidade.");
            return;
        }
        if (motivo.length() < 5) { aviso("Informe o motivo (mínimo 5 caracteres)."); return; }
        if (op == EstoqueMateriaisRepository.Operacao.ENTRADA_NOTA
                && (txtFornecedor.getText().trim().isEmpty() || txtDocumento.getText().trim().isEmpty())) {
            aviso("Entrada por nota: informe o fornecedor e o número da nota.");
            return;
        }
        if (op == EstoqueMateriaisRepository.Operacao.SAIDA_DEVOLUCAO && txtFornecedor.getText().trim().isEmpty()) {
            aviso("Devolução ao fornecedor: informe o fornecedor.");
            return;
        }
        double saldo = produtoLanc.saldo;
        double delta = EstoqueMateriaisRepository.calcularDelta(op, v, saldo);
        int conf = JOptionPane.showConfirmDialog(this,
                "Produto: " + produtoLanc.controle + " - " + produtoLanc.descricao + "\n"
                        + "Operação: " + op.descricao + "\n"
                        + (op == EstoqueMateriaisRepository.Operacao.INVENTARIO
                            ? "Contagem física: " + EstoqueMateriaisRepository.fmt(v) + "\n" : "")
                        + "Saldo: " + EstoqueMateriaisRepository.fmt(saldo) + "  →  " + EstoqueMateriaisRepository.fmt(saldo + delta)
                        + (delta > 0 ? "  (entrada de " + EstoqueMateriaisRepository.fmt(delta) + ")"
                           : delta < 0 ? "  (baixa de " + EstoqueMateriaisRepository.fmt(-delta) + ")" : "  (sem diferença)") + "\n"
                        + "Motivo: " + motivo + "\n\nConfirma? O movimento NÃO poderá ser excluído.",
                "Confirmar movimentação", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (conf != JOptionPane.YES_OPTION) return;

        String admin;
        if (delta < 0) {
            // SAÍDA (ou inventário que baixa): senha de DOIS administradores diferentes
            String[] dois = visao.AutorizacaoAdmin.solicitarDoisAdministradores(this, "Saída de Estoque",
                    "Saída de " + EstoqueMateriaisRepository.fmt(-delta) + " - " + produtoLanc.descricao);
            if (dois == null) { aviso("Saída NÃO autorizada. Nada foi gravado."); return; }
            admin = dois[0] + " / " + dois[1];
        } else {
            // ENTRADA: administrador logado direto; operador: login (lista de administradores) + senha
            admin = visao.AutorizacaoAdmin.autorizarSeNecessario(this, "Movimentação de Estoque",
                    "Movimentação de estoque exige autorização de um administrador.");
            if (admin == null) { aviso("Movimentação NÃO autorizada. Nada foi gravado."); return; }
        }

        try {
            double gravado = repo.lancar(produtoLanc.controle, op, v, motivo, txtDocumento.getText(),
                    txtFornecedor.getText(), usuario, admin, saldo);
            JOptionPane.showMessageDialog(this, "Movimento gravado.\n\nSaldo: " + EstoqueMateriaisRepository.fmt(saldo)
                            + "  →  " + EstoqueMateriaisRepository.fmt(saldo + gravado)
                            + "\nUsuário: " + usuario + "   Autorizado por: " + admin,
                    "Estoque", JOptionPane.INFORMATION_MESSAGE);
            txtQuantidade.setText("");
            txtDocumento.setText("");
            txtFornecedor.setText("");
            txtMotivo.setText("");
            int controle = produtoLanc.controle;
            selecionarProdutoLancamento(produtoLanc);
            if (produtoFicha != null && produtoFicha.controle == controle) carregarFicha();
            if (mMov.getRowCount() > 0) carregarMovimentos();
        } catch (Exception e) {
            erro("O movimento NÃO foi gravado", e);
            selecionarProdutoLancamento(produtoLanc);
        }
    }

    // =====================================================================
    // 3. MOVIMENTACOES (AUDITORIA)
    // =====================================================================
    private JComponent montarMovimentos() {
        cbTipo.addItem("(todos)");
        for (String t : new String[]{Kardex.VENDA_PDV, Kardex.RETORNO_PDV, Kardex.CANCELAMENTO_PEDIDO, Kardex.VENDA_ORCAMENTO,
                Kardex.ENTRADA_NF, Kardex.ENTRADA_NF_MANUAL, Kardex.AJUSTE_ENTRADA, Kardex.SAIDA_AVARIA, Kardex.SAIDA_PERDA,
                Kardex.SAIDA_VENCIDO, Kardex.SAIDA_USO_INTERNO, Kardex.SAIDA_DEVOLUCAO_FORNECEDOR, Kardex.SAIDA_OUTROS,
                Kardex.AJUSTE_SAIDA, Kardex.INVENTARIO,
                Kardex.TRANSFERENCIA_SAIDA, Kardex.TRANSFERENCIA_ENTRADA, Kardex.ALTERACAO_CADASTRO, Kardex.DEVOLUCAO_CLIENTE, Kardex.SALDO_INICIAL,
                Kardex.FRACIONAMENTO_SAIDA, Kardex.FRACIONAMENTO_ENTRADA}) {
            cbTipo.addItem(t);
        }
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("De:"));
        filtros.add(txtMovIni);
        filtros.add(new JLabel("Até:"));
        filtros.add(txtMovFim);
        filtros.add(new JLabel("Tipo:"));
        filtros.add(cbTipo);
        filtros.add(new JLabel("Usuário:"));
        filtros.add(txtMovUsuario);
        filtros.add(new JLabel("Produto:"));
        filtros.add(txtMovProduto);
        JButton btn = new JButton("Pesquisar");
        JButton btnCsv = new JButton("Exportar (CSV/Excel)");
        filtros.add(btn);
        filtros.add(btnCsv);
        btn.addActionListener(e -> carregarMovimentos());
        btnCsv.addActionListener(e -> exportar(mMov, "movimentos_estoque"));
        configurarTabela(tMov, new int[]{135, 65, 230, 170, 80, 80, 85, 90, 150, 150, 90, 100, 220});
        tMov.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, foco, row, col);
                setHorizontalAlignment(col >= 4 && col <= 7 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                if (!sel) {
                    String q = String.valueOf(t.getModel().getValueAt(row, 4));
                    c.setForeground(col == 4 ? (q.startsWith("-") ? VERMELHO : VERDE) : col == 7 ? AZUL : Color.BLACK);
                    c.setBackground(col == 7 ? new Color(235, 241, 248) : Color.WHITE);
                }
                c.setFont(c.getFont().deriveFont(col == 6 || col == 7 ? Font.BOLD : Font.PLAIN));
                return c;
            }
        });
        JLabel legenda = new JLabel("  Saldo antes / depois = saldo no momento de cada movimento.  SALDO HOJE = estoque atual do produto."
                + "  A lista se atualiza ao abrir esta aba.");
        legenda.setFont(legenda.getFont().deriveFont(Font.ITALIC, 11f));
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(filtros, BorderLayout.NORTH);
        p.add(new JScrollPane(tMov), BorderLayout.CENTER);
        p.add(legenda, BorderLayout.SOUTH);
        return p;
    }

    private void carregarMovimentos() {
        Date ini = lerData(txtMovIni), fim = lerData(txtMovFim);
        if (ini == null || fim == null) { aviso("Datas no formato dd/mm/aaaa."); return; }
        String tipo = cbTipo.getSelectedIndex() <= 0 ? "" : String.valueOf(cbTipo.getSelectedItem());
        try {
            mMov.setRowCount(0);
            for (EstoqueMateriaisRepository.Movimento m : repo.movimentos(ini, fim, tipo, txtMovUsuario.getText(), txtMovProduto.getText())) {
                mMov.addRow(new Object[]{DATA_HORA.format(m.data), m.controle, m.descricao, Kardex.descricaoTipo(m.tipo),
                        (m.quantidade > 0 ? "+" : "") + EstoqueMateriaisRepository.fmt(m.quantidade),
                        EstoqueMateriaisRepository.fmt(m.saldoAnterior), EstoqueMateriaisRepository.fmt(m.saldoPosterior),
                        m.saldoAtualProduto == null ? "-" : EstoqueMateriaisRepository.fmt(m.saldoAtualProduto),
                        m.documento, m.pessoa, m.usuario, m.autorizado, m.motivo});
            }
        } catch (Exception e) {
            erro("Não foi possível pesquisar", e);
        }
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    /** Pesquisa e, se houver mais de um, deixa escolher na lista. */
    private EstoqueMateriaisRepository.Produto escolherProduto(String termo) {
        if (termo == null || termo.trim().isEmpty()) { aviso("Digite o EAN, o controle, o código ou parte da descrição."); return null; }
        List<EstoqueMateriaisRepository.Produto> lista;
        try {
            lista = repo.pesquisar(termo);
        } catch (Exception e) {
            erro("Erro na pesquisa", e);
            return null;
        }
        if (lista.isEmpty()) { aviso("Nenhum produto encontrado para: " + termo); return null; }
        // EAN / controle / codigo exato tem prioridade
        for (EstoqueMateriaisRepository.Produto p : lista) {
            String t = termo.trim();
            if (t.equals(p.ean) || t.equals(String.valueOf(p.controle)) || t.equalsIgnoreCase(p.codigoProduto)) return p;
        }
        if (lista.size() == 1) return lista.get(0);
        JList<EstoqueMateriaisRepository.Produto> jl = new JList<>(lista.toArray(new EstoqueMateriaisRepository.Produto[0]));
        jl.setSelectedIndex(0);
        jl.setVisibleRowCount(15);
        int r = JOptionPane.showConfirmDialog(this, new JScrollPane(jl), "Escolha o produto (" + lista.size() + ")",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        return r == JOptionPane.OK_OPTION ? jl.getSelectedValue() : null;
    }

    private static DefaultTableModel modelo(String... colunas) {
        return new DefaultTableModel(colunas, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    private static void configurarTabela(JTable t, int[] larguras) {
        t.setRowHeight(22);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int i = 0; i < larguras.length && i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
    }

    private static void linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent campo) {
        c.gridx = 0; c.gridy = y; c.weightx = 0;
        p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.weightx = 1;
        p.add(campo, c);
    }

    /** Entradas em verde, saídas em vermelho, linhas informativas em destaque. */
    private static class RenderKardex extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int row, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, foco, row, col);
            String tipo = String.valueOf(t.getModel().getValueAt(row, 1));
            setHorizontalAlignment(col >= 4 && col <= 6 ? SwingConstants.RIGHT : SwingConstants.LEFT);
            if (!sel) {
                boolean info = tipo.startsWith("SALDO ANTERIOR") || tipo.startsWith("DIFERENÇA");
                c.setBackground(tipo.startsWith("DIFERENÇA") ? new Color(255, 240, 220) : info ? new Color(235, 241, 248) : Color.WHITE);
                c.setForeground(col == 4 ? VERDE : col == 5 ? VERMELHO : Color.BLACK);
                c.setFont(c.getFont().deriveFont(info || col == 6 ? Font.BOLD : Font.PLAIN));
            }
            return c;
        }
    }

    private void exportar(DefaultTableModel m, String nome) {
        if (m.getRowCount() == 0) { aviso("Nada para exportar."); return; }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(nome + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(fc.getSelectedFile()), StandardCharsets.UTF_8)) {
            w.write('﻿'); // Excel reconhece UTF-8
            List<String> cab = new ArrayList<>();
            for (int c = 0; c < m.getColumnCount(); c++) cab.add(m.getColumnName(c));
            w.write(String.join(";", cab) + "\r\n");
            for (int r = 0; r < m.getRowCount(); r++) {
                List<String> l = new ArrayList<>();
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object v = m.getValueAt(r, c);
                    l.add(v == null ? "" : v.toString().replace(";", ",").replace("\n", " "));
                }
                w.write(String.join(";", l) + "\r\n");
            }
            JOptionPane.showMessageDialog(this, "Arquivo salvo:\n" + fc.getSelectedFile().getAbsolutePath());
        } catch (Exception e) {
            erro("Não foi possível exportar", e);
        }
    }

    private static Double numero(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return null;
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try { return Double.parseDouble(t); } catch (Exception e) { return null; }
    }

    private static Date lerData(JTextField f) {
        try {
            SimpleDateFormat s = new SimpleDateFormat("dd/MM/yyyy");
            s.setLenient(false);
            return s.parse(f.getText().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private void aviso(String msg) {
        JOptionPane.showMessageDialog(this, msg, "EST - Estoque de Materiais", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String msg, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(this, msg + ":\n\n" + e.getMessage(), "EST - Estoque de Materiais", JOptionPane.ERROR_MESSAGE);
    }

    /** Execucao isolada. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("EST - Estoque de Materiais");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new ModuloEstoqueMateriais(System.getProperty("user.name")));
            f.setSize(1250, 720);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
