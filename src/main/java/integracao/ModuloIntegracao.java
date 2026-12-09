package integracao;

import integracao.Modelos.FaturamentoDia;
import integracao.Modelos.Filial;
import integracao.Modelos.ItemTransferencia;
import integracao.Modelos.Movimento;
import integracao.Modelos.ProdutoLocal;
import integracao.Modelos.Transferencia;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * MODULO INTEGRACAO ENTRE FILIAIS (independente).
 *  - Produtos entre filiais: produtos desta filial que nao estao na outra
 *  - Ficha de transferencia: baixa o estoque desta filial e envia para a outra
 *  - Receber transferencias: confere e entra no estoque desta filial
 *  - Consultas: transferencias e ficha de movimento do produto nas duas filiais
 *  - Sincronizacao: produtos/estoque e resultados do faturamento para o integrador (app de celular)
 */
public class ModuloIntegracao extends JPanel {

    private final String usuario;
    private final IntegracaoService servico = new IntegracaoService();
    private final JLabel lblStatus = new JLabel(" ");
    private final JLabel lblFilial = new JLabel();
    private List<Filial> filiais = new ArrayList<>();
    private Timer timerAuto;

    public ModuloIntegracao(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "DESCONHECIDO" : usuario.trim();
        ConfigIntegracao.carregar();
        setLayout(new BorderLayout());
        setBackground(UiInt.FUNDO);
        add(cabecalho(), BorderLayout.NORTH);

        JTabbedPane abas = new JTabbedPane();
        abas.setFont(new Font(UiInt.FONTE, Font.BOLD, 13));
        abas.addTab("1. Produtos entre filiais", new PainelProdutos());
        abas.addTab("2. Ficha de transferência (enviar)", painelEnvio = new PainelEnvio());
        abas.addTab("3. Receber transferências", new PainelRecebimento());
        abas.addTab("4. Consultas / ficha de movimento", new PainelConsultas());
        abas.addTab("5. Sincronização (matriz e filial)", painelSinc = new PainelSincronizacao());
        abas.addTab("6. Gerar chaves das filiais", new PainelChaves());
        this.abas = abas;
        JPanel centro = new JPanel(new BorderLayout());
        centro.setBorder(new EmptyBorder(6, 8, 0, 8));
        centro.setOpaque(false);
        centro.add(abas);
        add(centro, BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout());
        rodape.setBackground(Color.WHITE);
        rodape.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiInt.BORDA),
                new EmptyBorder(6, 12, 6, 12)));
        lblStatus.setForeground(UiInt.CINZA);
        rodape.add(lblStatus);
        add(rodape, BorderLayout.SOUTH);

        try (java.sql.Connection c = servico.local().conexao()) {
            RepositorioFilial.garantirEstrutura(c);
        } catch (Exception e) {
            lblStatus.setText("Atenção: não foi possível preparar as tabelas locais: " + e.getMessage());
        }
        conferirFilial();
        carregarFiliais();
        iniciarAutomatico();
    }

    private final PainelEnvio painelEnvio;
    private final PainelSincronizacao painelSinc;
    private final JTabbedPane abas;

    /** Configurar a integracao (matriz, filial, chaves) e so para administrador: pede a senha de um admin se o logado nao for. */
    private boolean exigirAdmin(String acao) {
        return visao.AutorizacaoAdmin.autorizarSeNecessario(this, "Integração entre Filiais",
                "Só um ADMINISTRADOR pode " + acao + ".") != null;
    }

    private JComponent cabecalho() {
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(UiInt.AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(10, 16, 10, 16));
        JPanel txt = new JPanel(new GridLayout(2, 1));
        txt.setOpaque(false);
        txt.add(UiInt.rotuloForte("INTEGRAÇÃO ENTRE FILIAIS", 18, Color.WHITE));
        lblServidorTopo.setFont(new Font(UiInt.FONTE, Font.BOLD, 12));
        lblServidorTopo.setForeground(new Color(170, 190, 212));
        txt.add(lblServidorTopo);
        topo.add(txt, BorderLayout.WEST);
        lblFilial.setFont(new Font(UiInt.FONTE, Font.BOLD, 16));
        lblFilial.setForeground(new Color(255, 214, 120));
        atualizarRotuloFilial();
        topo.add(lblFilial, BorderLayout.EAST);
        return topo;
    }

    /**
     * A filial vem do MySQL da filial (int_config). Se o banco ainda nao tem, pergunta uma vez e grava:
     * assim todos os computadores ligados a esse banco ficam com a filial certa.
     */
    private void conferirFilial() {
        String aplicada;
        try {
            aplicada = servico.aplicarFilialDoBanco();
        } catch (Exception e) {
            lblStatus.setText("Não foi possível ler a filial no banco local: " + e.getMessage());
            return;
        }
        atualizarRotuloFilial();
        for (Runnable r : aoTrocarFilial) r.run();
        if (aplicada == null) SwingUtilities.invokeLater(() -> perguntarFilial(
                "Este banco de dados (MySQL) ainda não tem a filial definida.\n\nEste banco / computador é de qual filial?"));
    }

    /** Pergunta a filial e grava no MySQL da filial e no arquivo. */
    void perguntarFilial(String pergunta) {
        String[] op = {"Filial 1 (Matriz)", "Filial 2", "Outra..."};
        int r = JOptionPane.showOptionDialog(this, pergunta + "\n(Isso define quais transferências são enviadas e recebidas aqui.)",
                "Definir filial", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op,
                ConfigIntegracao.FILIAL == 2 ? op[1] : op[0]);
        int filial;
        if (r == 0) filial = 1;
        else if (r == 1) filial = 2;
        else if (r == 2) {
            String s = JOptionPane.showInputDialog(this, "Número da filial:", "3");
            try { filial = Integer.parseInt(s.trim()); } catch (Exception e) { return; }
        } else return;
        String nomePadrao = filial == ConfigIntegracao.FILIAL && !ConfigIntegracao.FILIAL_NOME.isEmpty() ? ConfigIntegracao.FILIAL_NOME
                : (filial == 1 ? "MATRIZ" : "FILIAL " + filial);
        String nome = JOptionPane.showInputDialog(this, "Nome desta filial:", nomePadrao);
        if (nome == null) return;
        aplicarFilial(filial, nome.trim().toUpperCase());
    }

    /** Grava e aplica na hora (sem precisar reabrir o modulo). */
    void aplicarFilial(int filial, String nome) {
        try {
            servico.definirFilial(filial, nome);
        } catch (Exception e) {
            UiInt.erro(this, "Definir filial", e);
            return;
        }
        atualizarRotuloFilial();
        carregarFiliais();
        for (Runnable r : aoTrocarFilial) r.run();
        JOptionPane.showMessageDialog(this, "Este banco / computador agora é a filial " + ConfigIntegracao.descricaoFilial() + ".\n\n"
                        + "Importante: clique em 'SINCRONIZAR TUDO' (aba 5) nesta filial e também na outra,\n"
                        + "para corrigir no integrador o estoque e o faturamento enviados com a filial errada.",
                "Filial definida", JOptionPane.INFORMATION_MESSAGE);
    }

    private final List<Runnable> aoTrocarFilial = new ArrayList<>();

    private final JLabel lblServidorTopo = new JLabel();

    private void atualizarRotuloFilial() {
        lblFilial.setText((ConfigIntegracao.FILIAL == 1 ? "MATRIZ: " : "FILIAL: ") + ConfigIntegracao.descricaoFilial() + "   |   Usuário: " + usuario);
        lblServidorTopo.setText("Produtos, estoque, transferências, vendas e faturamento — " + ConfigIntegracao.descricaoServidor());
    }

    // =====================================================================
    // UTILITARIOS
    // =====================================================================
    /** Executa em segundo plano (a tela nao trava) e depois chama 'depois' na tela. */
    private <T> void executar(String msg, Callable<T> tarefa, Consumer<T> depois) {
        lblStatus.setText(msg);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return tarefa.call(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    T r = get();
                    lblStatus.setText(" ");
                    if (depois != null) depois.accept(r);
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    lblStatus.setText("Erro: " + c.getMessage());
                    UiInt.erro(ModuloIntegracao.this, "Integração", c);
                }
            }
        }.execute();
    }

    /** Executa com janela de espera modal (operacoes que mexem no estoque). null = erro (ja mostrado). */
    private <T> T executarComEspera(String msg, Callable<T> tarefa) {
        Window dono = SwingUtilities.getWindowAncestor(this);
        JDialog espera = new JDialog(dono, "Aguarde", Dialog.ModalityType.APPLICATION_MODAL);
        espera.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel p = new JPanel(new BorderLayout(10, 10));
        p.setBorder(new EmptyBorder(18, 22, 18, 22));
        p.add(UiInt.rotuloForte(msg, 13, UiInt.AZUL_ESCURO), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar);
        espera.setContentPane(p);
        espera.pack();
        espera.setLocationRelativeTo(dono);
        final Object[] res = new Object[1];
        final Throwable[] erro = new Throwable[1];
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                try { res[0] = tarefa.call(); } catch (Throwable t) { erro[0] = t; }
                return null;
            }
            @Override protected void done() { espera.dispose(); }
        }.execute();
        espera.setVisible(true);
        if (erro[0] != null) {
            UiInt.erro(this, "Integração", erro[0]);
            return null;
        }
        @SuppressWarnings("unchecked") T t = (T) res[0];
        return t;
    }

    private static String q(BigDecimal v) { return v == null ? "" : UiInt.QTD.format(v); }

    private static String data(java.util.Date d) { return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(d); }

    private static BigDecimal lerQtd(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        if (s.isEmpty()) return null;
        if (s.contains(",")) s = s.replace(".", "").replace(",", ".");
        try { return new BigDecimal(s); } catch (Exception e) { return null; }
    }

    private List<Filial> outrasFiliais() {
        List<Filial> l = new ArrayList<>();
        for (Filial f : filiais) if (f.codigo != ConfigIntegracao.FILIAL) l.add(f);
        if (l.isEmpty()) {
            Filial f = new Filial();
            f.codigo = ConfigIntegracao.FILIAL == 1 ? 2 : 1;
            f.nome = "FILIAL " + f.codigo;
            l.add(f);
        }
        return l;
    }

    private final List<JComboBox<Filial>> combosDestino = new ArrayList<>();

    private JComboBox<Filial> novoComboDestino() {
        JComboBox<Filial> cb = new JComboBox<>();
        combosDestino.add(cb);
        for (Filial f : outrasFiliais()) cb.addItem(f);
        return cb;
    }

    private void carregarFiliais() {
        new SwingWorker<List<Filial>, Void>() {
            @Override protected List<Filial> doInBackground() throws Exception { return servico.integrador().listarFiliais(); }
            @Override protected void done() {
                try { aplicarFiliais(get()); }
                catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    lblStatus.setText("Integrador indisponível: " + String.valueOf(c.getMessage()).split("\n")[0]
                            + "  (confira em '5. Sincronização e configuração')");
                }
            }
        }.execute();
    }

    private void aplicarFiliais(List<Filial> l) {
        {
            filiais = l;
            for (JComboBox<Filial> cb : combosDestino) {
                Object sel = cb.getSelectedItem();
                int cod = sel instanceof Filial ? ((Filial) sel).codigo : -1;
                cb.removeAllItems();
                for (Filial f : outrasFiliais()) {
                    cb.addItem(f);
                    if (f.codigo == cod) cb.setSelectedItem(f);
                }
            }
        }
    }

    private void iniciarAutomatico() {
        if (ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS <= 0) return;
        timerAuto = new Timer(ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS * 60_000, e -> {
            if (!isDisplayable()) { timerAuto.stop(); return; }
            new SwingWorker<List<String>, Void>() {
                @Override protected List<String> doInBackground() { return servico.sincronizarTudo(); }
                @Override protected void done() {
                    try { lblStatus.setText("Sincronização automática " + data(new java.util.Date()) + ": " + String.join(" | ", get())); }
                    catch (Exception ignored) { }
                }
            }.execute();
        });
        timerAuto.start();
    }

    /** Ficha (HTML) para imprimir. */
    static String htmlFicha(Transferencia t, boolean recebimento) {
        StringBuilder h = new StringBuilder("<html><body style='font-family:Arial;font-size:10px'>");
        h.append("<h2>FICHA DE ").append("CADASTRO".equals(t.tipo) ? "ENVIO DE CADASTRO" : "TRANSFERÊNCIA").append(" Nº ").append(t.id).append("</h2>");
        h.append("<b>Origem:</b> ").append(t.filialOrigem).append(" ").append(esc(t.nomeOrigem))
                .append(" &nbsp;&nbsp; <b>Destino:</b> ").append(t.filialDestino).append(" ").append(esc(t.nomeDestino))
                .append("<br><b>Envio:</b> ").append(data(t.dataEnvio != null ? t.dataEnvio : t.dataCriacao)).append(" por ").append(esc(t.usuarioEnvio))
                .append(" &nbsp;&nbsp; <b>Situação:</b> ").append(esc(t.status));
        if (!t.observacao.isEmpty()) h.append("<br><b>Obs.:</b> ").append(esc(t.observacao));
        h.append("<br><br><table border='1' cellspacing='0' cellpadding='3' width='100%'><tr bgcolor='#EEEEEE'>")
                .append("<td><b>Código</b></td><td><b>Descrição</b></td><td><b>Un</b></td><td align='right'><b>Qtd enviada</b></td>")
                .append("<td align='right'><b>Qtd recebida</b></td><td><b>Conferido</b></td></tr>");
        for (ItemTransferencia it : t.itens) {
            h.append("<tr><td>").append(esc(it.chave)).append("</td><td>").append(esc(it.descricao)).append("</td><td>").append(esc(it.unidade))
                    .append("</td><td align='right'>").append(q(it.qtdEnviada)).append("</td><td align='right'>")
                    .append(it.qtdRecebida == null ? "&nbsp;" : q(it.qtdRecebida)).append("</td><td>&nbsp;</td></tr>");
        }
        h.append("</table><br><br><table width='100%'><tr><td>Enviado por: ____________________________</td>")
                .append("<td>Recebido por: ____________________________</td></tr></table>");
        if (recebimento && t.dataRecebimento != null) {
            h.append("<br>Recebimento: ").append(data(t.dataRecebimento)).append(" por ").append(esc(t.usuarioRecebimento));
        }
        return h.append("</body></html>").toString();
    }

    /** Pergunta onde imprimir a ficha: impressora do Windows (como sempre) ou direto na térmica. */
    private void imprimirFicha(Transferencia t, boolean recebimento) {
        Object[] ops = {"Impressora do Windows", "Térmica direta", "Cancelar"};
        int r = JOptionPane.showOptionDialog(this, "Onde imprimir a ficha Nº " + t.id + "?", "Imprimir ficha",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, ops, ops[0]);
        if (r == 0) imprimirHtml(htmlFicha(t, recebimento));
        else if (r == 1) {
            int col = termica.ImpressoraTermica.configurada() ? termica.ConfigTermica.carregar().colunas : 48;
            termica.ImpressoraTermica.imprimirLinhas(this, textoFicha(t, recebimento, col), "Ficha " + t.id);
        }
    }

    /** Mesma ficha do HTML, em texto para a bobina da térmica. */
    static List<String> textoFicha(Transferencia t, boolean recebimento, int col) {
        List<String> l = new ArrayList<>();
        String traco = repetirTexto('-', col);
        l.add(centralizar(("CADASTRO".equals(t.tipo) ? "FICHA DE ENVIO DE CADASTRO" : "FICHA DE TRANSFERENCIA") + " N. " + t.id, col));
        l.add(traco);
        l.add("Origem : " + t.filialOrigem + " " + t.nomeOrigem);
        l.add("Destino: " + t.filialDestino + " " + t.nomeDestino);
        l.add("Envio  : " + data(t.dataEnvio != null ? t.dataEnvio : t.dataCriacao) + " " + t.usuarioEnvio);
        l.add("Situacao: " + t.status);
        if (!t.observacao.isEmpty()) l.add("Obs.: " + t.observacao);
        l.add(traco);
        l.add(esqDir("CODIGO / DESCRICAO", "ENV.  REC.", col));
        l.add(traco);
        for (ItemTransferencia it : t.itens) {
            l.add(it.chave + " " + it.descricao);
            String rec = it.qtdRecebida == null ? "____" : q(it.qtdRecebida);
            l.add(esqDir("   " + it.unidade, q(it.qtdEnviada) + "  " + rec + "  [ ]", col));
        }
        l.add(traco);
        l.add("Itens: " + t.itens.size());
        if (recebimento && t.dataRecebimento != null) l.add("Recebimento: " + data(t.dataRecebimento) + " " + t.usuarioRecebimento);
        l.add("");
        l.add("");
        l.add(repetirTexto('_', Math.min(col, 40)));
        l.add("Enviado por");
        l.add("");
        l.add("");
        l.add(repetirTexto('_', Math.min(col, 40)));
        l.add("Recebido por");
        return l;
    }

    private static String repetirTexto(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String centralizar(String s, int col) {
        if (s.length() >= col) return s;
        return repetirTexto(' ', (col - s.length()) / 2) + s;
    }

    private static String esqDir(String esq, String dir, int col) {
        int esp = col - esq.length() - dir.length();
        if (esp < 1) { esq = esq.substring(0, Math.max(0, col - dir.length() - 1)); esp = 1; }
        return esq + repetirTexto(' ', esp) + dir;
    }

    private void imprimirHtml(String html) {
        try {
            JEditorPane ed = new JEditorPane("text/html", html);
            ed.setSize(750, 1000);
            if (!ed.print()) lblStatus.setText("Impressão cancelada.");
        } catch (Exception e) {
            UiInt.erro(this, "Imprimir", e);
        }
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // =====================================================================
    // 1. PRODUTOS ENTRE FILIAIS
    // =====================================================================
    private class PainelProdutos extends JPanel {
        final JComboBox<Filial> cbDestino = novoComboDestino();
        final JCheckBox chkSoFaltando = new JCheckBox("Somente os que NÃO estão cadastrados na filial destino", true);
        final JTextField txtFiltro = new JTextField(20);
        final List<ProdutoLocal> produtos = new ArrayList<>();
        final DefaultTableModel m = new DefaultTableModel(new String[]{"✓", "Código", "EAN", "Descrição", "Un", "Saldo aqui", "Na filial destino", "Custo"}, 0) {
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : Object.class; }
            @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        };
        final JTable t = new JTable(m);
        final TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(m);
        final JLabel lbl = new JLabel(" ");

        PainelProdutos() {
            super(new BorderLayout(6, 6));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            topo.add(UiInt.rotulo("Filial destino:"));
            topo.add(cbDestino);
            JButton bCarregar = UiInt.botao("Carregar", UiInt.AZUL);
            topo.add(bCarregar);
            topo.add(chkSoFaltando);
            topo.add(UiInt.rotulo("   Filtrar:"));
            topo.add(txtFiltro);
            JButton bSinc = UiInt.botaoLeve("Enviar meus produtos/estoque ao integrador");
            bSinc.setToolTipText("Atualiza no integrador o cadastro e o saldo de todos os produtos desta filial");
            topo.add(bSinc);
            add(topo, BorderLayout.NORTH);

            UiInt.estilizar(t);
            t.setAutoCreateRowSorter(false);
            t.setRowSorter(sorter);
            UiInt.larguras(t, 28, 80, 110, 380, 40, 80, 140, 80);
            UiInt.direita(t, 5, 7);
            add(new JScrollPane(t));

            JPanel sul = new JPanel(new BorderLayout());
            sul.add(lbl, BorderLayout.CENTER);
            JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            JButton bMarcar = UiInt.botaoLeve("Marcar / desmarcar visíveis");
            JButton bCadastro = UiInt.botao("Enviar SÓ o cadastro dos marcados", UiInt.LARANJA);
            bCadastro.setToolTipText("A filial destino cadastra os produtos com estoque zero (não mexe no estoque daqui)");
            JButton bFicha = UiInt.botao("Levar marcados para a ficha de transferência  >>", UiInt.VERDE);
            bt.add(bMarcar);
            bt.add(bCadastro);
            bt.add(bFicha);
            sul.add(bt, BorderLayout.EAST);
            add(sul, BorderLayout.SOUTH);

            bCarregar.addActionListener(e -> carregar());
            chkSoFaltando.addActionListener(e -> filtrar());
            txtFiltro.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { filtrar(); }
            });
            bSinc.addActionListener(e -> executar("Enviando produtos e estoque ao integrador...", servico::sincronizarProdutos,
                    n -> { JOptionPane.showMessageDialog(this, n + " produto(s) enviados ao integrador.", "Integração", JOptionPane.INFORMATION_MESSAGE); carregar(); }));
            bMarcar.addActionListener(e -> {
                boolean algum = false;
                for (int v = 0; v < t.getRowCount(); v++) if (!Boolean.TRUE.equals(m.getValueAt(t.convertRowIndexToModel(v), 0))) algum = true;
                for (int v = 0; v < t.getRowCount(); v++) m.setValueAt(algum, t.convertRowIndexToModel(v), 0);
                contar();
            });
            m.addTableModelListener(e -> { if (e.getColumn() == 0) contar(); });
            bFicha.addActionListener(e -> levarParaFicha());
            bCadastro.addActionListener(e -> enviarSoCadastro());
        }

        Filial destino() { return (Filial) cbDestino.getSelectedItem(); }

        void carregar() {
            Filial d = destino();
            if (d == null) return;
            executar("Comparando produtos desta filial com a filial " + d.codigo + "...", () -> servico.produtosComDestino(d.codigo), l -> {
                produtos.clear();
                produtos.addAll(l);
                m.setRowCount(0);
                for (ProdutoLocal p : produtos) {
                    m.addRow(new Object[]{false, p.codigoProduto, p.ean, p.descricao, p.unidade, q(p.saldo),
                            p.existeNoDestino ? "Sim (saldo " + q(p.saldoDestino == null ? BigDecimal.ZERO : p.saldoDestino) + ")" : "NÃO CADASTRADO",
                            UiInt.MOEDA.format(p.custo)});
                }
                filtrar();
            });
        }

        void filtrar() {
            String f = txtFiltro.getText().trim().toUpperCase();
            boolean so = chkSoFaltando.isSelected();
            sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> e) {
                    ProdutoLocal p = produtos.get(e.getIdentifier());
                    if (so && p.existeNoDestino) return false;
                    return f.isEmpty() || p.descricao.toUpperCase().contains(f) || p.codigoProduto.contains(f) || p.ean.contains(f);
                }
            });
            contar();
        }

        void contar() {
            int marcados = 0, faltando = 0;
            for (int i = 0; i < produtos.size(); i++) {
                if (Boolean.TRUE.equals(m.getValueAt(i, 0))) marcados++;
                if (!produtos.get(i).existeNoDestino) faltando++;
            }
            lbl.setText(produtos.size() + " produto(s) aqui  |  " + faltando + " não cadastrado(s) na filial destino  |  "
                    + t.getRowCount() + " na lista  |  marcados: " + marcados);
        }

        List<ProdutoLocal> marcados() {
            List<ProdutoLocal> l = new ArrayList<>();
            for (int i = 0; i < produtos.size(); i++) if (Boolean.TRUE.equals(m.getValueAt(i, 0))) l.add(produtos.get(i));
            return l;
        }

        void levarParaFicha() {
            List<ProdutoLocal> l = marcados();
            if (l.isEmpty()) { JOptionPane.showMessageDialog(this, "Marque (✓) os produtos.", "Ficha", JOptionPane.INFORMATION_MESSAGE); return; }
            painelEnvio.adicionar(l, destino());
            abas.setSelectedIndex(1);
        }

        void enviarSoCadastro() {
            List<ProdutoLocal> l = marcados();
            Filial d = destino();
            if (l.isEmpty() || d == null) { JOptionPane.showMessageDialog(this, "Marque (✓) os produtos.", "Cadastro", JOptionPane.INFORMATION_MESSAGE); return; }
            if (JOptionPane.showConfirmDialog(this, "Enviar o CADASTRO de " + l.size() + " produto(s) para a filial " + d
                            + "?\nNa filial destino eles serão cadastrados com estoque zero ao confirmar o recebimento.",
                    "Enviar cadastro", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            List<ItemTransferencia> itens = new ArrayList<>();
            for (ProdutoLocal p : l) itens.add(item(p, BigDecimal.ZERO));
            IntegracaoService.ResultadoEnvio r = executarComEspera("Enviando cadastro...",
                    () -> servico.enviar(d.codigo, itens, l, true, "ENVIO DE CADASTRO", usuario));
            if (r == null) return;
            JOptionPane.showMessageDialog(this, "Ficha de cadastro Nº " + r.id + " enviada para a filial " + d.codigo + "."
                    + (r.aviso.isEmpty() ? "" : "\n\n" + r.aviso), "Cadastro enviado",
                    r.concluido ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            carregar();
        }
    }

    static ItemTransferencia item(ProdutoLocal p, BigDecimal qtd) {
        ItemTransferencia it = new ItemTransferencia();
        it.chave = p.chave;
        it.descricao = p.descricao;
        it.unidade = p.unidade;
        it.qtdEnviada = qtd;
        it.custoUnitario = p.custo;
        it.controleLocal = p.controle;
        it.saldoLocal = p.saldo;
        return it;
    }

    // =====================================================================
    // 2. FICHA DE TRANSFERENCIA (ENVIO)
    // =====================================================================
    private class PainelEnvio extends JPanel {
        final JComboBox<Filial> cbDestino = novoComboDestino();
        final JTextField txtCodigo = new JTextField(14);
        final JTextField txtObs = new JTextField(50);
        final List<ProdutoLocal> produtos = new ArrayList<>();
        final DefaultTableModel m = new DefaultTableModel(new String[]{"Código", "Descrição", "Un", "Saldo aqui", "Qtd a transferir", "Custo unit.", "Total", "Saldo após"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == 4; }
        };
        final JTable t = new JTable(m);
        final JLabel lbl = UiInt.rotuloForte(" ", 13, UiInt.AZUL_ESCURO);
        boolean atualizando = false;

        PainelEnvio() {
            super(new BorderLayout(6, 6));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            topo.add(UiInt.rotuloForte("Transferir para:", 13, UiInt.AZUL_ESCURO));
            topo.add(cbDestino);
            topo.add(Box.createHorizontalStrut(16));
            topo.add(UiInt.rotuloForte("Código / EAN (leitor):", 12, UiInt.VERDE));
            txtCodigo.setFont(new Font(UiInt.FONTE, Font.BOLD, 14));
            txtCodigo.setToolTipText("Leia o código de barras ou digite o código e tecle Enter (cada leitura soma 1)");
            topo.add(txtCodigo);
            add(topo, BorderLayout.NORTH);

            UiInt.estilizar(t);
            t.setAutoCreateRowSorter(false);
            UiInt.larguras(t, 90, 380, 40, 90, 110, 90, 90, 90);
            UiInt.direita(t, 3, 5, 6, 7);
            t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int r, int c) {
                    Component comp = super.getTableCellRendererComponent(tb, v, s, f, r, c);
                    setHorizontalAlignment(c >= 3 ? RIGHT : LEFT);
                    if (!s) {
                        BigDecimal q = r < produtos.size() ? lerQtd(m.getValueAt(r, 4)) : null;
                        boolean neg = q != null && r < produtos.size() && produtos.get(r).saldo.subtract(q).signum() < 0;
                        comp.setBackground(c == 4 ? new Color(255, 250, 220) : neg ? UiInt.LINHA_ERRO : Color.WHITE);
                    }
                    return comp;
                }
            });
            add(new JScrollPane(t));

            JPanel sul = new JPanel(new BorderLayout(6, 6));
            JPanel obs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            obs.add(UiInt.rotulo("Observação:"));
            obs.add(txtObs);
            sul.add(obs, BorderLayout.NORTH);
            sul.add(lbl, BorderLayout.WEST);
            JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            JButton bRem = UiInt.botaoLeve("Remover item");
            JButton bLimpar = UiInt.botaoLeve("Limpar ficha");
            JButton bEnviar = UiInt.botao("ENVIAR TRANSFERÊNCIA (baixa o estoque desta filial)", UiInt.VERDE);
            bt.add(bRem);
            bt.add(bLimpar);
            bt.add(bEnviar);
            sul.add(bt, BorderLayout.EAST);
            add(sul, BorderLayout.SOUTH);

            txtCodigo.addActionListener(e -> lerCodigo());
            bRem.addActionListener(e -> {
                int r = t.getSelectedRow();
                if (r < 0) return;
                produtos.remove(r);
                m.removeRow(r);
                totalizar();
            });
            bLimpar.addActionListener(e -> limpar());
            bEnviar.addActionListener(e -> enviar());
            m.addTableModelListener(e -> { if (!atualizando && e.getColumn() == 4) recalcularLinha(e.getFirstRow()); });
            totalizar();
        }

        void limpar() {
            produtos.clear();
            m.setRowCount(0);
            txtObs.setText("");
            totalizar();
        }

        void adicionar(List<ProdutoLocal> novos, Filial destino) {
            if (destino != null) {
                for (int i = 0; i < cbDestino.getItemCount(); i++) if (cbDestino.getItemAt(i).codigo == destino.codigo) cbDestino.setSelectedIndex(i);
            }
            for (ProdutoLocal p : novos) somar(p, BigDecimal.ONE, false);
        }

        void somar(ProdutoLocal p, BigDecimal qtd, boolean incrementar) {
            for (int i = 0; i < produtos.size(); i++) {
                if (produtos.get(i).chave.equals(p.chave)) {
                    if (incrementar) {
                        BigDecimal atual = lerQtd(m.getValueAt(i, 4));
                        m.setValueAt(q((atual == null ? BigDecimal.ZERO : atual).add(qtd)), i, 4);
                    }
                    t.setRowSelectionInterval(i, i);
                    return;
                }
            }
            produtos.add(p);
            atualizando = true;
            m.addRow(new Object[]{p.codigoProduto.isEmpty() ? p.chave : p.codigoProduto, p.descricao, p.unidade, q(p.saldo), q(qtd),
                    UiInt.MOEDA.format(p.custo), "", ""});
            atualizando = false;
            recalcularLinha(m.getRowCount() - 1);
            t.setRowSelectionInterval(m.getRowCount() - 1, m.getRowCount() - 1);
        }

        void lerCodigo() {
            String cod = txtCodigo.getText().trim();
            txtCodigo.setText("");
            if (cod.isEmpty()) return;
            try {
                ProdutoLocal p = servico.local().buscarPorCodigo(cod);
                if (p == null) {
                    Toolkit.getDefaultToolkit().beep();
                    lblStatus.setText("Produto " + cod + " não encontrado nesta filial.");
                    return;
                }
                if (p.chave.isEmpty()) {
                    Toolkit.getDefaultToolkit().beep();
                    lblStatus.setText("Produto " + cod + " sem código para integração (CHAVE_PRODUTO=" + ConfigIntegracao.CHAVE_PRODUTO + ").");
                    return;
                }
                somar(p, BigDecimal.ONE, true);
                lblStatus.setText("Lido: " + p.descricao);
            } catch (Exception e) {
                UiInt.erro(this, "Produto", e);
            } finally {
                txtCodigo.requestFocusInWindow();
            }
        }

        void recalcularLinha(int r) {
            if (r < 0 || r >= produtos.size()) return;
            ProdutoLocal p = produtos.get(r);
            BigDecimal qtd = lerQtd(m.getValueAt(r, 4));
            atualizando = true;
            if (qtd == null || qtd.signum() <= 0) {
                m.setValueAt("", r, 6);
                m.setValueAt("", r, 7);
            } else {
                m.setValueAt(UiInt.MOEDA.format(qtd.multiply(p.custo).setScale(2, RoundingMode.HALF_UP)), r, 6);
                m.setValueAt(q(p.saldo.subtract(qtd)), r, 7);
            }
            atualizando = false;
            totalizar();
        }

        void totalizar() {
            BigDecimal tot = BigDecimal.ZERO;
            for (int i = 0; i < produtos.size(); i++) {
                BigDecimal qtd = lerQtd(m.getValueAt(i, 4));
                if (qtd != null) tot = tot.add(qtd.multiply(produtos.get(i).custo));
            }
            lbl.setText(produtos.size() + " item(ns)  |  Valor pelo custo: R$ " + UiInt.MOEDA.format(tot));
        }

        void enviar() {
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            Filial d = (Filial) cbDestino.getSelectedItem();
            if (d == null) return;
            if (produtos.isEmpty()) { JOptionPane.showMessageDialog(this, "A ficha está vazia.", "Transferência", JOptionPane.INFORMATION_MESSAGE); return; }
            List<ItemTransferencia> itens = new ArrayList<>();
            StringBuilder negativos = new StringBuilder();
            for (int i = 0; i < produtos.size(); i++) {
                ProdutoLocal p = produtos.get(i);
                BigDecimal qtd = lerQtd(m.getValueAt(i, 4));
                if (qtd == null || qtd.signum() <= 0) {
                    JOptionPane.showMessageDialog(this, "Quantidade inválida em: " + p.descricao, "Transferência", JOptionPane.WARNING_MESSAGE);
                    t.setRowSelectionInterval(i, i);
                    return;
                }
                if (p.saldo.subtract(qtd).signum() < 0) negativos.append("\n• ").append(p.descricao).append(" (saldo ").append(q(p.saldo)).append(")");
                itens.add(item(p, qtd));
            }
            if (negativos.length() > 0 && !ConfigIntegracao.PERMITIR_ESTOQUE_NEGATIVO) {
                JOptionPane.showMessageDialog(this, "Estoque insuficiente nesta filial:" + negativos, "Transferência", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(this, "Enviar " + itens.size() + " item(ns) para a filial " + d + "?\n\n"
                            + "O estoque DESTA filial (" + ConfigIntegracao.descricaoFilial() + ") será baixado agora.\n"
                            + "A filial " + d.codigo + " confere e dá entrada ao receber.",
                    "Enviar transferência", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            List<ProdutoLocal> prods = new ArrayList<>(produtos);
            String obs = txtObs.getText().trim();
            IntegracaoService.ResultadoEnvio r = executarComEspera("Enviando transferência...",
                    () -> servico.enviar(d.codigo, itens, prods, false, obs, usuario));
            if (r == null) return;
            JOptionPane.showMessageDialog(this, "Transferência Nº " + r.id + " enviada para a filial " + d.codigo + ".\nEstoque desta filial baixado."
                            + (r.aviso.isEmpty() ? "" : "\n\n" + r.aviso), "Transferência enviada",
                    r.concluido ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            if (JOptionPane.showConfirmDialog(this, "Imprimir a ficha de transferência?", "Imprimir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                Transferencia tr = executarComEspera("Carregando ficha...", () -> servico.integrador().carregar(r.id));
                if (tr != null) imprimirFicha(tr, false);
            }
            limpar();
        }
    }

    // =====================================================================
    // 3. RECEBIMENTO
    // =====================================================================
    private class PainelRecebimento extends JPanel {
        final JCheckBox chkTodas = new JCheckBox("Mostrar também as já recebidas");
        final List<Transferencia> lista = new ArrayList<>();
        Transferencia atual;
        final DefaultTableModel mT = new DefaultTableModel(new String[]{"Nº", "Tipo", "Origem", "Enviada em", "Por", "Itens", "Valor (custo)", "Situação", "Observação"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        final JTable tT = new JTable(mT);
        final DefaultTableModel mI = new DefaultTableModel(new String[]{"Código", "Descrição", "Un", "Qtd enviada", "Qtd recebida", "Diferença", "Produto novo aqui"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == 4 && atual != null && "ENVIADA".equals(atual.status); }
        };
        final JTable tI = new JTable(mI);
        final JTextField txtObs = new JTextField(40);
        final JButton bConfirmar = UiInt.botao("CONFIRMAR RECEBIMENTO (entra no estoque desta filial)", UiInt.VERDE);
        final JLabel lblDiagnostico = new JLabel();
        final JButton bCorrigir = UiInt.botao("Corrigir", UiInt.LARANJA);
        int filialSugerida = 0;
        boolean atualizando = false;

        PainelRecebimento() {
            super(new BorderLayout(6, 6));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            JButton bAtualizar = UiInt.botao("Atualizar lista", UiInt.AZUL);
            topo.add(bAtualizar);
            topo.add(chkTodas);
            JLabel lblPara = UiInt.rotulo("   Transferências enviadas PARA esta filial (" + ConfigIntegracao.descricaoFilial() + ")");
            topo.add(lblPara);
            aoTrocarFilial.add(() -> { lblPara.setText("   Transferências enviadas PARA esta filial (" + ConfigIntegracao.descricaoFilial() + ")"); atualizar(); });
            JPanel norte = new JPanel(new BorderLayout());
            norte.add(topo, BorderLayout.NORTH);
            JPanel diag = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            lblDiagnostico.setFont(new Font(UiInt.FONTE, Font.BOLD, 13));
            lblDiagnostico.setForeground(UiInt.VERMELHO);
            diag.add(lblDiagnostico);
            bCorrigir.setVisible(false);
            diag.add(bCorrigir);
            bCorrigir.addActionListener(e -> {
                if (filialSugerida <= 0) return;
                if (JOptionPane.showConfirmDialog(this, "Este computador / banco é a FILIAL " + filialSugerida + "?",
                        "Corrigir filial", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                String nome = JOptionPane.showInputDialog(this, "Nome desta filial:", filialSugerida == 1 ? "MATRIZ" : "FILIAL " + filialSugerida);
                if (nome != null) aplicarFilial(filialSugerida, nome.trim().toUpperCase());
            });
            norte.add(diag, BorderLayout.SOUTH);
            add(norte, BorderLayout.NORTH);
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) atualizar();
            });

            UiInt.estilizar(tT);
            tT.setAutoCreateRowSorter(false);
            UiInt.larguras(tT, 50, 100, 140, 120, 90, 50, 90, 150, 250);
            UiInt.estilizar(tI);
            tI.setAutoCreateRowSorter(false);
            UiInt.larguras(tI, 90, 360, 40, 90, 100, 80, 110);
            tI.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int r, int c) {
                    Component comp = super.getTableCellRendererComponent(tb, v, s, f, r, c);
                    setHorizontalAlignment(c >= 3 && c <= 5 ? RIGHT : LEFT);
                    if (!s) {
                        Object dif = mI.getValueAt(r, 5);
                        boolean div = dif != null && !dif.toString().isEmpty() && !"0".equals(dif.toString());
                        comp.setBackground(c == 4 && tb.getModel().isCellEditable(r, 4) ? new Color(255, 250, 220) : div ? UiInt.LINHA_AVISO : Color.WHITE);
                    }
                    return comp;
                }
            });
            JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, comTitulo(new JScrollPane(tT), "Transferências"),
                    comTitulo(new JScrollPane(tI), "Itens (confira e ajuste a quantidade recebida se chegou diferente)"));
            sp.setResizeWeight(0.4);
            add(sp);

            JPanel sul = new JPanel(new BorderLayout());
            JPanel obs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            obs.add(UiInt.rotulo("Obs. do recebimento:"));
            obs.add(txtObs);
            sul.add(obs, BorderLayout.WEST);
            JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            JButton bImp = UiInt.botaoLeve("Imprimir ficha");
            bt.add(bImp);
            bt.add(bConfirmar);
            sul.add(bt, BorderLayout.EAST);
            add(sul, BorderLayout.SOUTH);

            bAtualizar.addActionListener(e -> atualizar());
            chkTodas.addActionListener(e -> atualizar());
            tT.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) abrir(); });
            mI.addTableModelListener(e -> { if (!atualizando && e.getColumn() == 4) diferenca(e.getFirstRow()); });
            bConfirmar.addActionListener(e -> confirmar());
            bImp.addActionListener(e -> { if (atual != null) { lerTela(); imprimirFicha(atual, true); } });
            bConfirmar.setEnabled(false);
        }

        void atualizar() {
            List<String> st = chkTodas.isSelected() ? null : Arrays.asList("ENVIADA", "RECEBENDO");
            executar("Consultando transferências...", () -> servico.integrador().listarTransferencias(ConfigIntegracao.FILIAL, null, st, 300), l -> {
                lista.clear();
                lista.addAll(l);
                mT.setRowCount(0);
                for (Transferencia x : lista) {
                    mT.addRow(new Object[]{x.id, x.tipo, x.filialOrigem + " - " + x.nomeOrigem, data(x.dataEnvio), x.usuarioEnvio, x.qtdItens,
                            UiInt.MOEDA.format(x.valorTotal), x.status, x.observacao});
                }
                atual = null;
                mI.setRowCount(0);
                bConfirmar.setEnabled(false);
                lblStatus.setText(lista.isEmpty() ? "Nenhuma transferência pendente para esta filial." : lista.size() + " transferência(s).");
                diagnosticar();
            });
        }

        /** Explica por que nao aparece nada: filial configurada errada ou ficha parada em RASCUNHO. */
        void diagnosticar() {
            new SwingWorker<List<Object[]>, Void>() {
                @Override protected List<Object[]> doInBackground() throws Exception { return servico.integrador().fichasEmAberto(); }
                @Override protected void done() {
                    try {
                        List<Object[]> l = get();
                        int aqui = ConfigIntegracao.FILIAL;
                        StringBuilder outras = new StringBuilder(), rascunho = new StringBuilder();
                        java.util.Set<Integer> destinos = new java.util.TreeSet<>();
                        for (Object[] x : l) {
                            int dest = (Integer) x[0], orig = (Integer) x[1], qtd = (Integer) x[3], num = (Integer) x[4];
                            String st = (String) x[2];
                            if ("RASCUNHO".equals(st)) {
                                rascunho.append(qtd).append(" ficha(s) da filial ").append(orig).append(" para a ").append(dest)
                                        .append(" parada(s) em RASCUNHO (ex.: Nº ").append(num).append("). ");
                            } else if (dest != aqui && "ENVIADA".equals(st)) {
                                outras.append(qtd).append(" ficha(s) ENVIADA(s) para a FILIAL ").append(dest).append(" (ex.: Nº ").append(num).append("). ");
                                destinos.add(dest);
                            }
                        }
                        String msg = "";
                        if (lista.isEmpty() && outras.length() > 0) {
                            msg = "Nada para a filial " + aqui + ", mas há " + outras;
                        }
                        if (rascunho.length() > 0) {
                            msg += (msg.isEmpty() ? "" : "  |  ") + rascunho + "Na filial de ORIGEM use a aba 5 > 'Resolver pendências'.";
                        }
                        lblDiagnostico.setText(msg.isEmpty() ? "" : "<html>" + esc(msg) + "</html>");
                        filialSugerida = lista.isEmpty() && destinos.size() == 1 ? destinos.iterator().next() : 0;
                        bCorrigir.setText("Este computador é a FILIAL " + filialSugerida + " — corrigir agora");
                        bCorrigir.setVisible(filialSugerida > 0);
                    } catch (Exception e) {
                        lblDiagnostico.setText("");
                    }
                }
            }.execute();
        }

        void abrir() {
            int r = tT.getSelectedRow();
            if (r < 0 || r >= lista.size()) return;
            int id = lista.get(r).id;
            executar("Carregando itens...", () -> servico.integrador().carregar(id), tr -> {
                atual = tr;
                atualizando = true;
                mI.setRowCount(0);
                boolean pode = "ENVIADA".equals(tr.status);
                for (ItemTransferencia it : tr.itens) {
                    BigDecimal rec = it.qtdRecebida != null ? it.qtdRecebida : (pode ? it.qtdEnviada : null);
                    mI.addRow(new Object[]{it.chave, it.descricao, it.unidade, q(it.qtdEnviada), rec == null ? "" : q(rec), "",
                            it.qtdRecebida != null ? (it.produtoNovoDestino ? "Sim (cadastrado)" : "") : ""});
                }
                atualizando = false;
                for (int i = 0; i < mI.getRowCount(); i++) diferenca(i);
                bConfirmar.setEnabled(pode);
                txtObs.setText(tr.obsRecebimento);
            });
        }

        void diferenca(int r) {
            if (r < 0 || atual == null || r >= atual.itens.size()) return;
            BigDecimal rec = lerQtd(mI.getValueAt(r, 4));
            atualizando = true;
            mI.setValueAt(rec == null ? "" : q(rec.subtract(atual.itens.get(r).qtdEnviada)), r, 5);
            atualizando = false;
        }

        boolean lerTela() {
            if (tI.isEditing()) tI.getCellEditor().stopCellEditing();
            for (int i = 0; i < atual.itens.size(); i++) {
                BigDecimal rec = lerQtd(mI.getValueAt(i, 4));
                if (rec == null || rec.signum() < 0) {
                    JOptionPane.showMessageDialog(this, "Quantidade recebida inválida em: " + atual.itens.get(i).descricao, "Recebimento", JOptionPane.WARNING_MESSAGE);
                    return false;
                }
                atual.itens.get(i).qtdRecebida = rec;
            }
            return true;
        }

        void confirmar() {
            if (atual == null || !"ENVIADA".equals(atual.status)) return;
            if (!lerTela()) return;
            int div = 0;
            for (ItemTransferencia it : atual.itens) if (it.qtdRecebida.compareTo(it.qtdEnviada) != 0) div++;
            if (JOptionPane.showConfirmDialog(this, "Confirmar o recebimento da transferência Nº " + atual.id + " da filial "
                            + atual.filialOrigem + "?\n\nAs quantidades recebidas entram no estoque DESTA filial."
                            + "\nProdutos que esta filial não tem serão cadastrados automaticamente."
                            + (div > 0 ? "\n\nATENÇÃO: " + div + " item(ns) com quantidade diferente da enviada." : ""),
                    "Confirmar recebimento", JOptionPane.YES_NO_OPTION, div > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE)
                    != JOptionPane.YES_OPTION) return;
            Transferencia tr = atual;
            String obs = txtObs.getText().trim();
            IntegracaoService.ResultadoRecebimento r = executarComEspera("Dando entrada no estoque...", () -> servico.receber(tr, usuario, obs));
            if (r == null) { atualizar(); return; }
            JOptionPane.showMessageDialog(this, "Transferência Nº " + tr.id + " recebida. Estoque desta filial atualizado."
                            + (r.produtosNovos > 0 ? "\n" + r.produtosNovos + " produto(s) cadastrado(s) nesta filial." : "")
                            + (r.aviso.isEmpty() ? "" : "\n\n" + r.aviso), "Recebimento",
                    r.concluido ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            atualizar();
        }
    }

    private static JComponent comTitulo(JComponent c, String titulo) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(UiInt.titulo(titulo));
        p.add(c);
        return p;
    }

    // =====================================================================
    // 4. CONSULTAS
    // =====================================================================
    private class PainelConsultas extends JPanel {
        final List<Transferencia> lista = new ArrayList<>();
        final DefaultTableModel mT = new DefaultTableModel(new String[]{"Nº", "Tipo", "Origem", "Destino", "Criada", "Recebida", "Itens", "Valor", "Situação", "Enviada por", "Recebida por"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        final JTable tT = new JTable(mT);
        final JTextField txtProduto = new JTextField(14);
        final JLabel lblSaldos = UiInt.rotuloForte(" ", 13, UiInt.AZUL_ESCURO);
        final DefaultTableModel mM = new DefaultTableModel(new String[]{"Data", "Filial", "Tipo", "Quantidade", "Saldo anterior", "Saldo depois", "Transf.", "Usuário", "Obs."}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        final JTable tM = new JTable(mM);

        PainelConsultas() {
            super(new BorderLayout(6, 6));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            UiInt.estilizar(tT);
            tT.setAutoCreateRowSorter(false);
            UiInt.larguras(tT, 50, 100, 120, 120, 115, 115, 45, 80, 150, 90, 90);
            JPanel pT = new JPanel(new BorderLayout(4, 4));
            JPanel topoT = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            JButton bAtualizar = UiInt.botao("Atualizar", UiInt.AZUL);
            JButton bImp = UiInt.botaoLeve("Imprimir ficha selecionada");
            topoT.add(bAtualizar);
            topoT.add(bImp);
            topoT.add(UiInt.rotulo("  Transferências enviadas e recebidas por esta filial (últimas 300)"));
            pT.add(topoT, BorderLayout.NORTH);
            pT.add(new JScrollPane(tT));

            UiInt.estilizar(tM);
            tM.setAutoCreateRowSorter(false);
            UiInt.larguras(tM, 115, 50, 110, 90, 90, 90, 60, 90, 250);
            UiInt.direita(tM, 3, 4, 5);
            JPanel pM = new JPanel(new BorderLayout(4, 4));
            JPanel topoM = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            topoM.add(UiInt.rotulo("Ficha de movimento do produto — código / EAN:"));
            topoM.add(txtProduto);
            JButton bBuscar = UiInt.botao("Consultar", UiInt.AZUL);
            topoM.add(bBuscar);
            topoM.add(lblSaldos);
            pM.add(topoM, BorderLayout.NORTH);
            pM.add(new JScrollPane(tM));

            JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, comTitulo(pT, "Transferências"), comTitulo(pM, "Ficha de movimento (integração)"));
            sp.setResizeWeight(0.5);
            add(sp);

            bAtualizar.addActionListener(e -> atualizar());
            bImp.addActionListener(e -> {
                int r = tT.getSelectedRow();
                if (r < 0) return;
                int id = lista.get(r).id;
                executar("Carregando ficha...", () -> servico.integrador().carregar(id), tr -> imprimirFicha(tr, true));
            });
            tT.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() != 2) return;
                    int r = tT.getSelectedRow();
                    if (r < 0) return;
                    int id = lista.get(r).id;
                    executar("Carregando ficha...", () -> servico.integrador().carregar(id), tr -> {
                        JEditorPane ed = new JEditorPane("text/html", htmlFicha(tr, true));
                        ed.setEditable(false);
                        JScrollPane sc = new JScrollPane(ed);
                        sc.setPreferredSize(new Dimension(820, 520));
                        JOptionPane.showMessageDialog(ModuloIntegracao.this, sc, "Transferência Nº " + id, JOptionPane.PLAIN_MESSAGE);
                    });
                }
            });
            txtProduto.addActionListener(e -> consultarProduto());
            bBuscar.addActionListener(e -> consultarProduto());
        }

        void atualizar() {
            executar("Consultando transferências...", () -> servico.integrador().listarTransferencias(ConfigIntegracao.FILIAL, ConfigIntegracao.FILIAL, null, 300), l -> {
                lista.clear();
                lista.addAll(l);
                mT.setRowCount(0);
                for (Transferencia x : lista) {
                    mT.addRow(new Object[]{x.id, x.tipo, x.filialOrigem + " - " + x.nomeOrigem, x.filialDestino + " - " + x.nomeDestino,
                            data(x.dataCriacao), data(x.dataRecebimento), x.qtdItens, UiInt.MOEDA.format(x.valorTotal), x.status,
                            x.usuarioEnvio, x.usuarioRecebimento});
                }
            });
        }

        void consultarProduto() {
            String cod = txtProduto.getText().trim();
            if (cod.isEmpty()) return;
            executar("Consultando produto...", () -> {
                ProdutoLocal p = servico.local().buscarPorCodigo(cod);
                String chave = p != null && !p.chave.isEmpty() ? p.chave : cod;
                Object[] r = new Object[4];
                r[0] = chave;
                r[1] = p == null ? "(não cadastrado nesta filial)" : p.descricao;
                r[2] = servico.integrador().saldosPorFilial(chave);
                r[3] = servico.integrador().movimentosDoProduto(chave, 300);
                return r;
            }, r -> {
                @SuppressWarnings("unchecked") Map<Integer, BigDecimal> saldos = (Map<Integer, BigDecimal>) r[2];
                StringBuilder sb = new StringBuilder("  " + r[1] + "  —  Saldo: ");
                if (saldos.isEmpty()) sb.append("sem registro no integrador");
                for (Map.Entry<Integer, BigDecimal> e : new java.util.TreeMap<>(saldos).entrySet())
                    sb.append("Filial ").append(e.getKey()).append(": ").append(q(e.getValue())).append("   ");
                lblSaldos.setText(sb.toString());
                mM.setRowCount(0);
                @SuppressWarnings("unchecked") List<Movimento> movs = (List<Movimento>) r[3];
                for (Movimento mv : movs) {
                    mM.addRow(new Object[]{data(mv.data), mv.filial, mv.tipo, q(mv.quantidade), q(mv.saldoAnterior), q(mv.saldoPosterior),
                            mv.idTransferencia == null ? "" : mv.idTransferencia, mv.usuario, mv.observacao});
                }
            });
        }
    }

    // =====================================================================
    // 5. SINCRONIZACAO (1.8.0: tela simples - Matriz / Filial, ativacao e atualizacoes)
    // =====================================================================
    private class PainelSincronizacao extends JPanel {
        final JLabel lblLoja = UiInt.rotuloForte(" ", 18, UiInt.AZUL_ESCURO);
        final JLabel lblNuvem = UiInt.rotulo(" ");
        final JLabel lblAviso = UiInt.rotuloForte(" ", 12, UiInt.LARANJA);
        final JPanel botoesConexao = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        final JSpinner spAuto = new JSpinner(new SpinnerNumberModel(ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS, 0, 1440, 5));
        final JTextArea log = new JTextArea(8, 60);
        final DefaultTableModel mF = new DefaultTableModel(new String[]{"Data", "Filial", "Vendas", "Total", "À vista", "Crediário", "Receb. crediário", "Ticket médio", "NFC-e", "NF-e"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };

        PainelSincronizacao() {
            super(new BorderLayout(6, 6));
            setBorder(new EmptyBorder(8, 8, 8, 8));

            // ---- 1. esta loja
            JPanel loja = new JPanel(new BorderLayout(4, 4));
            loja.setBorder(UiInt.titulo("1. Esta loja"));
            JPanel txt = new JPanel(new GridLayout(0, 1, 0, 2));
            txt.setOpaque(false);
            txt.add(lblLoja);
            txt.add(lblNuvem);
            txt.add(lblAviso);
            loja.add(txt, BorderLayout.NORTH);
            botoesConexao.setOpaque(false);
            loja.add(botoesConexao, BorderLayout.CENTER);

            // ---- 2. sincronizar
            JPanel sinc = new JPanel(new GridLayout(0, 1, 0, 4));
            sinc.setBorder(UiInt.titulo("2. Sincronizar com a nuvem"));
            JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
            JButton bTudo = UiInt.botao("ENVIAR TUDO", UiInt.VERDE);
            bTudo.setToolTipText("Envia cadastro e estoque desta loja, vendas (com itens e nota) e faturamento, e resolve pendências.");
            JButton bReceber = UiInt.botao("RECEBER ATUALIZAÇÕES", UiInt.AZUL);
            bReceber.setToolTipText("Mostra preço, unidade e descrição que a outra loja mudou, e produtos que esta loja ainda não tem. O estoque desta loja não muda.");
            JButton bVendas = UiInt.botaoLeve("Só vendas e faturamento");
            JButton bPend = UiInt.botaoLeve("Resolver pendências");
            JButton bVer = UiInt.botaoLeve("Ver faturamento na nuvem");
            l1.add(bTudo); l1.add(bReceber); l1.add(bVendas); l1.add(bPend); l1.add(bVer);
            JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            l2.add(UiInt.rotulo("Enviar automático a cada")); l2.add(spAuto);
            l2.add(UiInt.rotulo("min (0 = desligado; funciona com esta aba aberta. Para o computador todo, ligue o Agente de Integração no menu Agentes)"));
            JButton bAuto = UiInt.botaoLeve("Salvar");
            l2.add(bAuto);
            sinc.add(l1);
            sinc.add(l2);

            JPanel norte = new JPanel(new BorderLayout(4, 4));
            norte.add(loja, BorderLayout.NORTH);
            norte.add(sinc, BorderLayout.SOUTH);
            add(norte, BorderLayout.NORTH);

            log.setEditable(false);
            log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            JTable tF = new JTable(mF);
            UiInt.estilizar(tF);
            UiInt.direita(tF, 2, 3, 4, 5, 6, 7, 8, 9);
            JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, comTitulo(new JScrollPane(log), "Registro"),
                    comTitulo(new JScrollPane(tF), "Faturamento das lojas na nuvem (o que o aplicativo mostra) — últimos 30 dias"));
            sp.setResizeWeight(0.4);
            add(sp);

            bTudo.addActionListener(e -> executar("Enviando tudo para a nuvem...", servico::sincronizarTudo,
                    l -> { for (String s : l) escrever(s); verFaturamento(); }));
            bReceber.addActionListener(e -> receberAtualizacoes());
            bVendas.addActionListener(e -> executar("Enviando vendas e faturamento...", () -> {
                int dias = servico.sincronizarFaturamento();
                int vendas = servico.sincronizarVendas();
                return "Faturamento: " + dias + " dia(s) com venda. Vendas com itens e nota: " + vendas + ".";
            }, s -> { escrever(s); verFaturamento(); }));
            bPend.addActionListener(e -> executar("Resolvendo pendências...", servico::resolverPendencias, l -> {
                if (l.isEmpty()) escrever("Nenhuma pendência.");
                for (String s : l) escrever(s);
            }));
            bVer.addActionListener(e -> verFaturamento());
            bAuto.addActionListener(e -> {
                ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS = (Integer) spAuto.getValue();
                try { ConfigIntegracao.salvar(); } catch (Exception ex) { UiInt.erro(this, "Configuração", ex); return; }
                if (timerAuto != null) timerAuto.stop();
                iniciarAutomatico();
                escrever(ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS == 0 ? "Envio automático desligado."
                        : "Envio automático a cada " + ConfigIntegracao.SINCRONIZAR_AUTO_MINUTOS + " min (com esta aba aberta).");
            });
            aoTrocarFilial.add(this::atualizarEstado);
            atualizarEstado();
        }

        private boolean conectada() { return ConfigIntegracao.CNPJ_CLIENTE.length() == 14 && !ConfigIntegracao.CHAVE_FILIAL.isEmpty(); }

        /** Mostra quem é esta loja e só os botões que fazem sentido agora. */
        void atualizarEstado() {
            boolean matriz = ConfigIntegracao.FILIAL == 1;
            lblLoja.setText((matriz ? "MATRIZ (loja 1)" : "FILIAL (loja " + ConfigIntegracao.FILIAL + ")")
                    + (ConfigIntegracao.FILIAL_NOME.isEmpty() ? "" : "  —  " + ConfigIntegracao.FILIAL_NOME));
            lblNuvem.setText(conectada() ? "Conectada à nuvem Aplica Digital  ·  CNPJ da matriz " + formatarCnpj(ConfigIntegracao.CNPJ_CLIENTE)
                    : "Ainda não conectada. Clique em \"Gerar chave pelo CNPJ\".");
            lblAviso.setText(!ConfigIntegracao.LOJA.isEmpty()
                    ? "Atenção: só os produtos com loja = " + ConfigIntegracao.LOJA + " são enviados (Opções avançadas). Deixe em branco para enviar todos."
                    : " ");
            botoesConexao.removeAll();
            JButton ch = UiInt.botao(conectada() ? "Ver a chave desta loja" : "Gerar chave pelo CNPJ", UiInt.VERDE);
            ch.setToolTipText("CNPJ da matriz + número da loja + senha do admin do aplicativo. Não precisa de código da Aplica Digital.");
            ch.addActionListener(e -> { if (exigirAdmin("gerar a chave desta loja")) chavePeloCnpj(); });
            botoesConexao.add(ch);
            if (!conectada()) {
                JButton a = UiInt.botaoLeve("Sou a MATRIZ (código)");
                a.setToolTipText("Primeira vez na matriz: código de ativação da Aplica Digital + senha do admin do aplicativo.");
                a.addActionListener(e -> { if (exigirAdmin("ativar a matriz")) ativarMatriz(); });
                JButton f = UiInt.botaoLeve("Sou uma FILIAL (chave da matriz)");
                f.setToolTipText("CNPJ da matriz (ou desta filial) + a chave que a matriz gerou na aba 6.");
                f.addActionListener(e -> { if (exigirAdmin("conectar esta filial")) conectarComChave(); });
                botoesConexao.add(a);
                botoesConexao.add(f);
            } else {
                if (matriz) {
                    JButton g = UiInt.botao("Gerar chaves das filiais", UiInt.AZUL);
                    g.addActionListener(e -> abas.setSelectedIndex(5));
                    botoesConexao.add(g);
                }
                JButton t = UiInt.botaoLeve("Testar conexão");
                t.addActionListener(e -> executar("Testando conexão...", () -> servico.integrador().testar(), s -> escrever(s)));
                botoesConexao.add(t);
                JButton n = UiInt.botaoLeve(matriz ? "Ativar de novo" : "Trocar a chave desta filial");
                n.addActionListener(e -> {
                    if (!exigirAdmin(matriz ? "ativar a matriz" : "trocar a chave desta filial")) return;
                    if (matriz) ativarMatriz(); else conectarComChave();
                });
                botoesConexao.add(n);
            }
            JButton av = UiInt.botaoLeve("Opções avançadas");
            av.addActionListener(e -> { if (exigirAdmin("mudar as opções da integração")) opcoesAvancadas(); });
            botoesConexao.add(av);
            botoesConexao.revalidate();
            botoesConexao.repaint();
        }

        // ---------------------------------------------------------------- ativação / conexão

        /** Campo de senha/chave com o botão do olho ao lado: clicou, mostra; clicou de novo, esconde. */
        private JPanel comOlho(JPasswordField campo, boolean comecarVisivel) {
            char eco = campo.getEchoChar() == 0 ? '•' : campo.getEchoChar();
            JToggleButton olho = new JToggleButton("👁");
            olho.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 14));
            olho.setMargin(new Insets(1, 6, 1, 6));
            olho.setFocusable(false);
            olho.setToolTipText("Mostrar / esconder");
            olho.addActionListener(e -> campo.setEchoChar(olho.isSelected() ? (char) 0 : eco));
            olho.setSelected(comecarVisivel);
            campo.setEchoChar(comecarVisivel ? (char) 0 : eco);
            JPanel p = new JPanel(new BorderLayout(4, 0));
            p.setOpaque(false);
            p.add(campo, BorderLayout.CENTER);
            p.add(olho, BorderLayout.EAST);
            return p;
        }

        /**
         * Chave de filial digitada de qualquer jeito (com ou sem hífen, espaço, minúscula, com ou sem "/N") vira
         * "XXXX-XXXX-XXXX-XXXX/N". Sem a barra, usa o número da filial informado. null se não tiver as 16 letras/números.
         */
        String formatarChaveFilial(String digitada, int filialPadrao) {
            String c = digitada == null ? "" : digitada.trim().toUpperCase();
            int filial = filialPadrao;
            int barra = c.lastIndexOf('/');
            if (barra >= 0) {
                try { filial = Integer.parseInt(c.substring(barra + 1).replaceAll("\\D", "")); } catch (NumberFormatException ignored) { }
                c = c.substring(0, barra);
            }
            c = c.replaceAll("[^A-Z0-9]", "");
            if (c.length() != 16) return null;
            return c.substring(0, 4) + "-" + c.substring(4, 8) + "-" + c.substring(8, 12) + "-" + c.substring(12) + "/" + filial;
        }

        private JPanel formulario(Object... rotuloCampo) {
            JPanel p = new JPanel(new GridBagLayout());
            GridBagConstraints g = new GridBagConstraints();
            g.insets = new Insets(4, 4, 4, 4);
            g.anchor = GridBagConstraints.WEST;
            for (int i = 0; i + 1 < rotuloCampo.length; i += 2) {
                g.gridy = i / 2;
                g.gridx = 0;
                g.fill = GridBagConstraints.NONE;
                p.add(rotuloCampo[i] instanceof JComponent ? (JComponent) rotuloCampo[i] : UiInt.rotulo(String.valueOf(rotuloCampo[i])), g);
                g.gridx = 1;
                g.fill = GridBagConstraints.HORIZONTAL;
                p.add((JComponent) rotuloCampo[i + 1], g);
            }
            return p;
        }

        /**
         * 1.16.0: chave desta loja pelo CNPJ da MATRIZ + número da loja + senha do admin do aplicativo de consulta.
         * Primeira vez do CNPJ na nuvem: cadastra sozinho e a senha digitada vira a do admin. É sempre a mesma chave.
         */
        void chavePeloCnpj() {
            String[] emp = servico.empresa();
            String cnpjEmpresa = emp == null ? "" : emp[0];
            String cnpjIni = ConfigIntegracao.CNPJ_CLIENTE.length() == 14 ? ConfigIntegracao.CNPJ_CLIENTE : cnpjEmpresa;
            JTextField tCnpj = new JTextField(formatarCnpj(cnpjIni), 18);
            JSpinner spLoja = new JSpinner(new SpinnerNumberModel(Math.max(1, ConfigIntegracao.FILIAL), 1, 99, 1));
            JTextField tNome = new JTextField(!ConfigIntegracao.FILIAL_NOME.isEmpty() ? ConfigIntegracao.FILIAL_NOME
                    : ConfigIntegracao.FILIAL == 1 ? "MATRIZ" : "", 22);
            JPasswordField tSenha = new JPasswordField(16);
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(UiInt.rotulo("<html><div style='width:460px'>"
                    + "<b>CNPJ:</b> sempre o <b>da matriz</b> (todas as lojas do cliente usam o mesmo).<br>"
                    + "<b>Número da loja:</b> 1 = matriz, 2, 3... = filiais.<br>"
                    + "<b>Senha:</b> a do usuário <b>admin</b> do aplicativo de consulta. Se este CNPJ ainda não está na nuvem, "
                    + "ele é cadastrado agora e <b>esta senha passa a ser a do admin</b> (mínimo 6).<br>"
                    + "A chave é sempre a mesma para o mesmo CNPJ e a mesma loja: se perder, é só gerar de novo.</div></html>"), BorderLayout.NORTH);
            p.add(formulario("CNPJ da matriz:", tCnpj, "Número desta loja:", spLoja, "Nome desta loja:", tNome, "Senha do admin:", comOlho(tSenha, false)));
            if (JOptionPane.showConfirmDialog(this, p, "Chave desta loja na nuvem", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                    != JOptionPane.OK_OPTION) return;
            String cnpj = tCnpj.getText().replaceAll("\\D", "");
            String senha = new String(tSenha.getPassword());
            int loja = (Integer) spLoja.getValue();
            if (cnpj.length() != 14) { JOptionPane.showMessageDialog(this, "Informe o CNPJ da matriz com 14 números."); return; }
            if (senha.length() < 6) { JOptionPane.showMessageDialog(this, "A senha do admin tem pelo menos 6 caracteres."); return; }
            executar("Gerando a chave na nuvem...", () -> servico.chavePorCnpj(cnpj, loja, tNome.getText(), senha), r -> {
                atualizarRotuloFilial();
                for (Runnable x : aoTrocarFilial) x.run();
                carregarFiliais();
                String chave = JsonInt.str(r, "chaveFormatada", "");
                boolean novo = Boolean.TRUE.equals(r.get("novo"));
                escrever("Chave desta loja gravada: " + JsonInt.str(r, "descricao", "").replace('\n', ' '));
                JTextField t = new JTextField(chave);
                t.setEditable(false);
                t.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
                JPanel res = new JPanel(new BorderLayout(6, 8));
                res.add(UiInt.rotulo("<html><div style='width:440px'>" + (novo ? "<b>CNPJ cadastrado na nuvem.</b> " : "")
                        + "Esta loja já está conectada: " + JsonInt.str(r, "descricao", "").replace("\n", "<br>") + "<br><br>"
                        + "Chave desta loja (já gravada aqui, guarde se quiser):</div></html>"), BorderLayout.NORTH);
                res.add(t, BorderLayout.CENTER);
                res.add(UiInt.rotulo("<html><div style='width:440px'>Agora clique em <b>ENVIAR TUDO</b>"
                        + (loja == 1 ? "." : " e depois em <b>RECEBER ATUALIZAÇÕES</b>.")
                        + " O app de vendas do celular também já pode usar a ponte pela nuvem.</div></html>"), BorderLayout.SOUTH);
                JOptionPane.showMessageDialog(this, res, "Chave desta loja", JOptionPane.INFORMATION_MESSAGE);
            });
        }

        void ativarMatriz() {
            String[] emp = servico.empresa();
            String cnpjEmpresa = emp == null ? "" : emp[0];
            JTextField tCnpj = new JTextField(formatarCnpj(cnpjEmpresa.isEmpty() ? ConfigIntegracao.CNPJ_CLIENTE : cnpjEmpresa), 18);
            JTextField tNome = new JTextField(ConfigIntegracao.FILIAL == 1 && !ConfigIntegracao.FILIAL_NOME.isEmpty() ? ConfigIntegracao.FILIAL_NOME : "MATRIZ", 22);
            JTextField tCodigo = new JTextField(16);
            JPasswordField tSenha = new JPasswordField(16), tConf = new JPasswordField(16);
            JLabel info = UiInt.rotulo("<html><div style='width:420px'>O <b>CNPJ vem do cadastro da empresa</b>" + (emp == null ? " (não encontrado: digite)" : "")
                    + ". O código de ativação é enviado pela Aplica Digital.<br>A senha abaixo será a do usuário <b>admin</b> no aplicativo de consulta "
                    + "(celular / computador).</div></html>");
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(info, BorderLayout.NORTH);
            p.add(formulario("CNPJ da matriz:", tCnpj, "Nome desta loja:", tNome, "Código de ativação:", tCodigo,
                    "Senha do admin (mín. 6):", comOlho(tSenha, false), "Confirme a senha:", comOlho(tConf, false)));
            if (JOptionPane.showConfirmDialog(this, p, "Ativar a MATRIZ na nuvem", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            String senha = new String(tSenha.getPassword());
            if (!senha.equals(new String(tConf.getPassword()))) { JOptionPane.showMessageDialog(this, "A confirmação da senha não confere."); return; }
            if (senha.length() < 6) { JOptionPane.showMessageDialog(this, "A senha precisa ter pelo menos 6 caracteres."); return; }
            String cnpj = tCnpj.getText().replaceAll("\\D", "");
            executar("Ativando a matriz...", () -> servico.ativarMatriz(cnpj, tCodigo.getText().trim(), senha, tNome.getText()), cliente -> {
                atualizarRotuloFilial();
                for (Runnable r : aoTrocarFilial) r.run();
                carregarFiliais();
                escrever("Matriz ativada: " + cliente + " (CNPJ " + formatarCnpj(cnpj) + ").");
                JOptionPane.showMessageDialog(this, "Matriz ativada na nuvem: " + cliente + "\n\n"
                                + "Aplicativo de consulta: entre com o CNPJ " + formatarCnpj(cnpj) + ", usuário admin e a senha que você criou.\n\n"
                                + "Agora:\n  1. Clique em ENVIAR TUDO (envia também os usuários do sistema).\n"
                                + "  2. Na aba 6 \"Gerar chaves das filiais\", gere a chave de cada filial e leve até ela.",
                        "Matriz ativada", JOptionPane.INFORMATION_MESSAGE);
            });
        }

        void conectarFilial() {
            JTextField tCodigo = new JTextField(16);
            JTextField tNome = new JTextField(ConfigIntegracao.FILIAL != 1 && !ConfigIntegracao.FILIAL_NOME.isEmpty() ? ConfigIntegracao.FILIAL_NOME : "FILIAL 2", 22);
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(UiInt.rotulo("<html><div style='width:420px'>Na <b>matriz</b>, clique em \"Gerar código para conectar a filial\" e digite aqui o código "
                    + "(vale 48 horas). Esta loja recebe sozinha o CNPJ da matriz, o número da filial e a chave.</div></html>"), BorderLayout.NORTH);
            p.add(formulario("Código de conexão:", tCodigo, "Nome desta loja:", tNome));
            if (JOptionPane.showConfirmDialog(this, p, "Conectar esta FILIAL", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            executar("Conectando a filial...", () -> servico.conectarFilial(tCodigo.getText().trim(), tNome.getText()), desc -> {
                atualizarRotuloFilial();
                for (Runnable r : aoTrocarFilial) r.run();
                carregarFiliais();
                escrever("Filial conectada: " + desc + ".");
                JOptionPane.showMessageDialog(this, "Filial conectada: " + desc + "\n\nAgora clique em ENVIAR TUDO e depois em RECEBER ATUALIZAÇÕES.",
                        "Filial conectada", JOptionPane.INFORMATION_MESSAGE);
            });
        }

        /** FILIAL: CNPJ da matriz (ou desta filial) + chave gerada na matriz ("XXXX-XXXX-XXXX-XXXX/2"). */
        void conectarComChave() {
            JTextField tCnpj = new JTextField(ConfigIntegracao.CNPJ_CLIENTE.isEmpty() ? "" : formatarCnpj(ConfigIntegracao.CNPJ_CLIENTE), 18);
            JTextField tChave = new JTextField(24);
            tChave.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
            JSpinner spNum = new JSpinner(new SpinnerNumberModel(Math.max(2, ConfigIntegracao.FILIAL), 2, 99, 1));
            JTextField tNome = new JTextField(ConfigIntegracao.FILIAL != 1 && !ConfigIntegracao.FILIAL_NOME.isEmpty() ? ConfigIntegracao.FILIAL_NOME : "", 22);
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(UiInt.rotulo("<html><div style='width:440px'>"
                    + "<b>1.</b> CNPJ: o <b>da matriz</b> (obrigatório) — ou o <b>desta filial</b>, se a matriz cadastrou o CNPJ dela ao gerar a chave.<br>"
                    + "<b>2.</b> Chave: a que a matriz gerou na aba 6. Pode digitar <b>sem os hífens</b> e em minúsculas "
                    + "(ex.: <b>abcdefghjklmnpqr</b>); se não digitar a barra, vale o número da filial abaixo.<br>"
                    + "Depois de conectar, esta loja já recebe os <b>usuários da matriz</b> para entrar no sistema.</div></html>"), BorderLayout.NORTH);
            p.add(formulario("CNPJ da matriz (ou da filial):", tCnpj, "Chave desta filial:", tChave, "Número desta filial:", spNum,
                    "Nome desta loja (opcional):", tNome));
            if (JOptionPane.showConfirmDialog(this, p, "Sou uma FILIAL", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            String cnpj = tCnpj.getText().replaceAll("\\D", "");
            String chave = formatarChaveFilial(tChave.getText(), (Integer) spNum.getValue());
            if (cnpj.length() != 14) { JOptionPane.showMessageDialog(this, "Informe o CNPJ com 14 números."); return; }
            if (chave == null) {
                JOptionPane.showMessageDialog(this, "A chave tem 16 letras/números (ex.: ABCD-EFGH-JKLM-NPQR/2). Confira o que foi digitado:\n"
                        + tChave.getText().trim());
                return;
            }
            executar("Conectando a filial...", () -> servico.conectarComChave(cnpj, chave, tNome.getText()), desc -> {
                atualizarRotuloFilial();
                for (Runnable r : aoTrocarFilial) r.run();
                carregarFiliais();
                escrever("Filial conectada: " + desc.replace('\n', ' '));
                JOptionPane.showMessageDialog(this, "Filial conectada: " + desc + "\n\nAgora clique em ENVIAR TUDO e depois em RECEBER ATUALIZAÇÕES.",
                        "Filial conectada", JOptionPane.INFORMATION_MESSAGE);
            });
        }

        void gerarCodigoFilial() {
            JSpinner sp = new JSpinner(new SpinnerNumberModel(2, 2, 99, 1));
            if (JOptionPane.showConfirmDialog(this, formulario("Número da filial:", sp), "Código para conectar a filial",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            int filial = (Integer) sp.getValue();
            executar("Gerando código...", () -> servico.integrador().codigoParaFilial(filial), codigo -> {
                JTextField t = new JTextField(codigo);
                t.setEditable(false);
                t.setFont(new Font(Font.MONOSPACED, Font.BOLD, 26));
                t.setHorizontalAlignment(JTextField.CENTER);
                JPanel p = new JPanel(new BorderLayout(6, 8));
                p.add(UiInt.rotulo("<html>Código da <b>filial " + filial + "</b> (vale 48 horas e uma vez só):</html>"), BorderLayout.NORTH);
                p.add(t);
                p.add(UiInt.rotulo("<html>Na filial: Integração entre Filiais › Sincronização › <b>Conectar esta FILIAL</b> e digite o código.</html>"), BorderLayout.SOUTH);
                escrever("Código gerado para a filial " + filial + ".");
                JOptionPane.showMessageDialog(this, p, "Código da filial " + filial, JOptionPane.INFORMATION_MESSAGE);
            });
        }

        // ---------------------------------------------------------------- receber atualizações

        void receberAtualizacoes() {
            executar("Buscando o que mudou nas outras lojas...", () -> {
                String usuarios = null;
                if (ConfigIntegracao.FILIAL != 1) {
                    try { usuarios = servico.sincronizarUsuarios(); } catch (Exception e) { usuarios = "ERRO usuários: " + e.getMessage(); }
                }
                IntegracaoService.Atualizacoes a = servico.buscarAtualizacoes();
                a.usuarios = usuarios;
                return a;
            }, a -> {
                if (a.usuarios != null) escrever(a.usuarios);
                if (a.lista.isEmpty()) {
                    try { servico.aplicarAtualizacoes(a); } catch (Exception ignorado) { }
                    escrever("Receber atualizações: nada novo. O cadastro desta loja já está igual ao das outras.");
                    JOptionPane.showMessageDialog(this, "Nada novo: o cadastro desta loja já está igual ao das outras lojas.");
                    return;
                }
                mostrarAtualizacoes(a);
            });
        }

        private void mostrarAtualizacoes(IntegracaoService.Atualizacoes a) {
            String[] cols = {"Aplicar", "Código", "Produto", "O que muda", "Preço aqui", "Preço novo", "Unid.", "Enviado por"};
            DefaultTableModel m = new DefaultTableModel(cols, 0) {
                @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
                @Override public boolean isCellEditable(int r, int c) { return c == 0; }
            };
            for (RepositorioFilial.AtualizacaoProduto x : a.lista) {
                List<String> muda = new ArrayList<>();
                if (x.novo) muda.add("PRODUTO NOVO (estoque zero)");
                else {
                    if (x.precoAtual.compareTo(x.precoNovo) != 0) muda.add("preço");
                    if (!x.unidadeAtual.equalsIgnoreCase(x.unidadeNova)) muda.add("unidade " + x.unidadeAtual + " → " + x.unidadeNova);
                    if (!x.descricaoAtual.equalsIgnoreCase(x.descricaoNova.trim())) muda.add("descrição (era: " + x.descricaoAtual + ")");
                    if (x.mudaAtivo()) muda.add(x.ativoNovo ? "REATIVAR produto" : "INATIVAR produto");   // 1.9.7
                    if (x.mudaEan()) muda.add("EAN");            // 1.10.1
                    if (x.mudaNcm()) muda.add("NCM");
                    if (x.mudaGrupo()) muda.add("grupo");
                    if (x.mudaCusto()) muda.add("custo");
                }
                m.addRow(new Object[]{Boolean.TRUE, x.chave, x.descricaoNova, String.join(", ", muda),
                        x.novo ? "—" : UiInt.moeda(x.precoAtual), UiInt.moeda(x.precoNovo), x.unidadeNova, x.origem});
            }
            JTable t = new JTable(m);
            UiInt.estilizar(t);
            UiInt.direita(t, 4, 5);
            UiInt.larguras(t, 60, 80, 300, 260, 90, 90, 50, 120);
            t.setDefaultRenderer(String.class, new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int r, int c) {
                    Component comp = super.getTableCellRendererComponent(tb, v, sel, foco, r, c);
                    setHorizontalAlignment(c == 4 || c == 5 ? RIGHT : LEFT);
                    RepositorioFilial.AtualizacaoProduto x = a.lista.get(tb.convertRowIndexToModel(r));
                    if (!sel) comp.setBackground(x.novo ? UiInt.LINHA_AVISO : Color.WHITE);
                    if (!sel && c == 5 && !x.novo && x.precoNovo.compareTo(x.precoAtual) < 0) comp.setForeground(UiInt.VERMELHO);
                    else if (!sel) comp.setForeground(Color.BLACK);
                    return comp;
                }
            });
            JScrollPane sc = new JScrollPane(t);
            sc.setPreferredSize(new Dimension(1050, 420));
            JPanel p = new JPanel(new BorderLayout(6, 6));
            p.add(UiInt.rotulo("<html><b>" + a.lista.size() + " produto(s)</b> com cadastro diferente nas outras lojas. Desmarque o que não quiser. "
                    + "<b>O estoque desta loja não é alterado.</b> Os desmarcados só aparecem de novo se a outra loja mudar outra vez.</html>"), BorderLayout.NORTH);
            p.add(sc);
            JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT));
            JButton todos = UiInt.botaoLeve("Marcar todos"), nenhum = UiInt.botaoLeve("Desmarcar todos");
            todos.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.TRUE, i, 0); });
            nenhum.addActionListener(e -> { for (int i = 0; i < m.getRowCount(); i++) m.setValueAt(Boolean.FALSE, i, 0); });
            b.add(todos);
            b.add(nenhum);
            p.add(b, BorderLayout.SOUTH);
            Object[] op = {"Aplicar os marcados", "Cancelar"};
            if (JOptionPane.showOptionDialog(this, p, "Receber atualizações de cadastro", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, op, op[0]) != 0) return;
            if (t.isEditing()) t.getCellEditor().stopCellEditing();
            int marcados = 0;
            for (int i = 0; i < m.getRowCount(); i++) {
                a.lista.get(i).marcado = Boolean.TRUE.equals(m.getValueAt(i, 0));
                if (a.lista.get(i).marcado) marcados++;
            }
            if (marcados == 0 && JOptionPane.showConfirmDialog(this, "Nenhum produto marcado. Marcar como recebido mesmo assim?",
                    "Receber atualizações", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            int[] r = executarComEspera("Atualizando o cadastro desta loja...", () -> servico.aplicarAtualizacoes(a));
            if (r == null) return;
            escrever("Cadastro atualizado: " + r[0] + " produto(s) alterado(s), " + r[1] + " cadastrado(s) (estoque desta loja não mudou).");
            JOptionPane.showMessageDialog(this, r[0] + " produto(s) atualizado(s) e " + r[1] + " cadastrado(s).\nO estoque desta loja não foi alterado.");
        }

        // ---------------------------------------------------------------- opções avançadas

        void opcoesAvancadas() {
            JComboBox<String> cbChave = new JComboBox<>(new String[]{"CODIGO", "EAN", "CONTROLE"});
            cbChave.setSelectedItem(ConfigIntegracao.CHAVE_PRODUTO);
            JTextField tLoja = new JTextField(ConfigIntegracao.LOJA, 6);
            JSpinner spDias = new JSpinner(new SpinnerNumberModel(ConfigIntegracao.DIAS_FATURAMENTO, 1, 3650, 1));
            JTextField tCnpj = new JTextField(formatarCnpj(ConfigIntegracao.CNPJ_CLIENTE), 18);
            JPasswordField tChave = new JPasswordField(ConfigIntegracao.CHAVE_FILIAL, 26);
            tChave.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
            JSpinner spFilial = new JSpinner(new SpinnerNumberModel(ConfigIntegracao.FILIAL, 1, 99, 1));
            JTextField tNome = new JTextField(ConfigIntegracao.FILIAL_NOME, 22);
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(UiInt.rotulo("<html><div style='width:460px'>Normalmente não precisa mexer aqui: a ativação e a conexão já preenchem tudo.</div></html>"),
                    BorderLayout.NORTH);
            p.add(formulario("Número desta loja (1 = matriz):", spFilial, "Nome desta loja:", tNome, "Produto igual nas lojas por:", cbChave,
                    "Só produtos da loja (produtos.loja):", tLoja, "Vendas e faturamento: últimos (dias):", spDias,
                    "CNPJ do cliente (matriz):", tCnpj, "Chave desta loja:", comOlho(tChave, true)));
            p.add(UiInt.rotulo("<html><div style='width:460px;color:#b06010'>\"Só produtos da loja\": deixe EM BRANCO para enviar todos os produtos. "
                    + "Preenchido, só vão os produtos com esse código na coluna loja do cadastro.</div></html>"), BorderLayout.SOUTH);
            if (JOptionPane.showConfirmDialog(this, p, "Opções avançadas da integração", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                    != JOptionPane.OK_OPTION) return;
            String cnpj = tCnpj.getText().replaceAll("\\D", "");
            if (!cnpj.isEmpty() && cnpj.length() != 14) { JOptionPane.showMessageDialog(this, "O CNPJ precisa ter 14 números."); return; }
            int filialAntes = ConfigIntegracao.FILIAL;
            String nomeAntes = ConfigIntegracao.FILIAL_NOME;
            try {
                ConfigIntegracao.CHAVE_PRODUTO = (String) cbChave.getSelectedItem();
                ConfigIntegracao.LOJA = tLoja.getText().trim();
                ConfigIntegracao.DIAS_FATURAMENTO = (Integer) spDias.getValue();
                ConfigIntegracao.CNPJ_CLIENTE = cnpj;
                int filial = (Integer) spFilial.getValue();
                String chaveDig = new String(tChave.getPassword()).trim();
                // chave de filial (16 letras/números) sai sempre no formato XXXX-XXXX-XXXX-XXXX; a chave antiga (32) fica como está
                String chaveFmt = filial >= 2 ? formatarChaveFilial(chaveDig, filial) : null;
                if (chaveFmt != null) {
                    int naChave = Integer.parseInt(chaveFmt.substring(chaveFmt.lastIndexOf('/') + 1));
                    if (naChave != filial) {
                        JOptionPane.showMessageDialog(this, "A chave é da filial " + naChave + ", mas o número desta loja está " + filial
                                + ".\nAcerte o número desta loja ou use a chave gerada para a filial " + filial + ".");
                        return;
                    }
                    chaveDig = chaveFmt.substring(0, chaveFmt.lastIndexOf('/'));
                }
                ConfigIntegracao.CHAVE_FILIAL = chaveDig;
                ConfigIntegracao.salvar();
                String nome = tNome.getText().trim().toUpperCase();
                if (filial != filialAntes || !nome.equals(nomeAntes)) aplicarFilial(filial, nome);
                escrever("Opções salvas em " + ConfigIntegracao.arquivo().getAbsolutePath() + ".");
            } catch (Exception ex) {
                UiInt.erro(this, "Configuração", ex);
            }
            atualizarEstado();
        }

        void escrever(String s) {
            log.append(new SimpleDateFormat("dd/MM HH:mm:ss").format(new java.util.Date()) + "  " + s + "\n");
            log.setCaretPosition(log.getDocument().getLength());
        }

        void verFaturamento() {
            executar("Consultando faturamento na nuvem...", () -> servico.integrador().listarFaturamento(30), l -> {
                mF.setRowCount(0);
                SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy");
                for (FaturamentoDia f : l) {
                    mF.addRow(new Object[]{df.format(f.data), f.filial + " - " + f.nomeFilial, f.qtdVendas, UiInt.MOEDA.format(f.total),
                            UiInt.MOEDA.format(f.aVista), UiInt.MOEDA.format(f.crediario), UiInt.MOEDA.format(f.recebidoCrediario),
                            UiInt.MOEDA.format(f.ticket), f.qtdNfce, f.qtdNfe});
                }
            });
        }
    }

    // =====================================================================
    // 6. GERAR CHAVES DAS FILIAIS (1.9.0) - so na matriz e so administrador
    // =====================================================================
    private class PainelChaves extends JPanel {
        final CardLayout cartas = new CardLayout();
        final JLabel lblMatriz = UiInt.rotuloForte(" ", 16, UiInt.AZUL_ESCURO);
        final JLabel lblAvisoCarta = UiInt.rotuloForte(" ", 14, UiInt.LARANJA);
        final JSpinner spFilial = new JSpinner(new SpinnerNumberModel(2, 2, 99, 1));
        final JTextField tNome = new JTextField(22);
        final JTextField tCnpj = new JTextField(18);
        final DefaultTableModel m = new DefaultTableModel(new String[]{"Loja", "Nome", "CNPJ", "Chave", "Último uso da chave", "Última sincronização"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };

        PainelChaves() {
            setLayout(cartas);
            setBorder(new EmptyBorder(8, 8, 8, 8));

            JPanel aviso = new JPanel(new GridBagLayout());
            aviso.add(lblAvisoCarta);
            add(aviso, "aviso");

            JPanel principal = new JPanel(new BorderLayout(6, 8));
            JPanel topo = new JPanel(new GridLayout(0, 1, 0, 4));
            topo.setBorder(UiInt.titulo("Matriz"));
            topo.add(lblMatriz);
            topo.add(UiInt.rotulo("<html>Gere aqui a chave de cada filial (ou depósito). Na filial: aba 5 › <b>Sou uma FILIAL</b> › CNPJ da matriz "
                    + "(ou o da filial, se cadastrar abaixo) + a chave. Ela recebe os produtos e os <b>usuários da matriz</b>.</html>"));

            JPanel form = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            form.setBorder(UiInt.titulo("Nova chave"));
            form.add(UiInt.rotulo("Número da filial:"));
            form.add(spFilial);
            form.add(UiInt.rotulo("Nome:"));
            form.add(tNome);
            form.add(UiInt.rotulo("CNPJ da filial (opcional):"));
            form.add(tCnpj);
            JButton bGerar = UiInt.botao("GERAR CHAVE", UiInt.VERDE);
            form.add(bGerar);
            form.add(UiInt.rotulo("<html><i>Depósito sem CNPJ: deixe o CNPJ em branco.</i></html>"));

            JPanel norte = new JPanel(new BorderLayout(4, 4));
            norte.add(topo, BorderLayout.NORTH);
            norte.add(form, BorderLayout.SOUTH);
            principal.add(norte, BorderLayout.NORTH);

            JTable t = new JTable(m);
            UiInt.estilizar(t);
            UiInt.larguras(t, 50, 220, 150, 90, 150, 150);
            t.getSelectionModel().addListSelectionListener(e -> {
                int r = t.getSelectedRow();
                if (e.getValueIsAdjusting() || r < 0) return;
                int loja = (Integer) m.getValueAt(t.convertRowIndexToModel(r), 0);
                if (loja < 2) return;
                spFilial.setValue(loja);
                tNome.setText(String.valueOf(m.getValueAt(t.convertRowIndexToModel(r), 1)));
                tCnpj.setText(String.valueOf(m.getValueAt(t.convertRowIndexToModel(r), 2)));
            });
            JPanel lista = new JPanel(new BorderLayout(4, 4));
            lista.add(comTitulo(new JScrollPane(t), "Lojas na nuvem (clique numa filial para gerar outra chave para ela)"));
            JPanel sul = new JPanel(new FlowLayout(FlowLayout.LEFT));
            JButton bAtualizar = UiInt.botaoLeve("Atualizar lista");
            sul.add(bAtualizar);
            sul.add(UiInt.rotulo("Gerar de novo para a mesma filial: a chave antiga para de funcionar (a filial digita a nova)."));
            lista.add(sul, BorderLayout.SOUTH);
            principal.add(lista);
            add(principal, "principal");

            bGerar.addActionListener(e -> gerar());
            bAtualizar.addActionListener(e -> carregar());
            aoTrocarFilial.add(this::atualizarCarta);
            atualizarCarta();
        }

        boolean matrizConectada() {
            return ConfigIntegracao.FILIAL == 1 && ConfigIntegracao.CNPJ_CLIENTE.length() == 14 && !ConfigIntegracao.CHAVE_FILIAL.isEmpty();
        }

        void atualizarCarta() {
            if (matrizConectada()) {
                lblMatriz.setText("CNPJ da matriz: " + formatarCnpj(ConfigIntegracao.CNPJ_CLIENTE)
                        + (ConfigIntegracao.FILIAL_NOME.isEmpty() ? "" : "  —  " + ConfigIntegracao.FILIAL_NOME) + "  (loja 1)");
                cartas.show(this, "principal");
                carregar();
            } else {
                lblAvisoCarta.setText(ConfigIntegracao.FILIAL == 1
                        ? "<html><center>Primeiro ative a matriz: aba 5 › <b>Sou a MATRIZ</b>.</center></html>"
                        : "<html><center>Esta loja é a FILIAL " + ConfigIntegracao.FILIAL + ". As chaves são geradas só na MATRIZ.</center></html>");
                cartas.show(this, "aviso");
            }
        }

        void carregar() {
            if (!matrizConectada()) return;
            executar("Buscando as lojas na nuvem...", () -> servico.integrador().filiaisDetalhe(), l -> {
                m.setRowCount(0);
                for (Map<String, Object> f : l) {
                    int loja = JsonInt.inteiro(f, "codigo", 0);
                    boolean ativa = Boolean.TRUE.equals(f.get("chaveAtiva"));
                    m.addRow(new Object[]{loja, JsonInt.str(f, "nome", ""), formatarCnpj(JsonInt.str(f, "cnpj", "")),
                            loja == 1 ? "matriz" : ativa ? "ATIVA" : "sem chave", JsonInt.str(f, "ultimoUso", ""),
                            JsonInt.str(f, "sincProdutos", "")});
                }
            });
        }

        void gerar() {
            if (!exigirAdmin("gerar chaves para as filiais")) return;
            int filial = (Integer) spFilial.getValue();
            String cnpj = tCnpj.getText().replaceAll("\\D", "");
            if (!cnpj.isEmpty() && cnpj.length() != 14) { JOptionPane.showMessageDialog(this, "O CNPJ precisa ter 14 números (ou deixe em branco)."); return; }
            if (cnpj.equals(ConfigIntegracao.CNPJ_CLIENTE)) cnpj = ""; // o da matriz ja vale
            boolean existe = false;
            for (int i = 0; i < m.getRowCount(); i++)
                if (Integer.valueOf(filial).equals(m.getValueAt(i, 0)) && "ATIVA".equals(m.getValueAt(i, 3))) existe = true;
            if (existe && JOptionPane.showConfirmDialog(this, "A filial " + filial + " já tem uma chave.\nGerar outra? A antiga para de funcionar "
                    + "e a filial terá de digitar a nova.", "Gerar chave", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            final String cnpjF = cnpj;
            executar("Gerando a chave da filial " + filial + "...", () -> servico.integrador().gerarChaveFilial(filial, tNome.getText().trim(), cnpjF), r -> {
                String chave = JsonInt.str(r, "chave", "");
                mostrarChave(filial, JsonInt.str(r, "nome", ""), cnpjF, chave);
                painelSinc.escrever("Chave gerada para a filial " + filial + " (" + JsonInt.str(r, "nome", "") + ").");
                carregar();
                carregarFiliais();
            });
        }

        void mostrarChave(int filial, String nome, String cnpj, String chave) {
            JTextField t = new JTextField(chave);
            t.setEditable(false);
            t.setFont(new Font(Font.MONOSPACED, Font.BOLD, 26));
            t.setHorizontalAlignment(JTextField.CENTER);
            JButton copiar = UiInt.botaoLeve("Copiar a chave");
            copiar.addActionListener(e -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(chave), null);
                copiar.setText("Copiada!");
            });
            JPanel p = new JPanel(new BorderLayout(6, 8));
            p.add(UiInt.rotulo("<html>Chave da <b>filial " + filial + "</b>" + (nome.isEmpty() ? "" : " — " + esc(nome)) + ":</html>"), BorderLayout.NORTH);
            JPanel c = new JPanel(new BorderLayout(6, 4));
            c.add(t);
            c.add(copiar, BorderLayout.EAST);
            p.add(c);
            p.add(UiInt.rotulo("<html><div style='width:520px'>Anote ou copie agora: por segurança ela <b>não aparece de novo</b> (se perder, gere outra).<br><br>"
                    + "<b>Na filial:</b> Integração entre Filiais › 5. Sincronização › <b>Sou uma FILIAL</b><br>"
                    + "&nbsp;&nbsp;CNPJ: <b>" + formatarCnpj(ConfigIntegracao.CNPJ_CLIENTE) + "</b> (matriz)"
                    + (cnpj.isEmpty() ? "" : " ou <b>" + formatarCnpj(cnpj) + "</b> (filial)") + "<br>"
                    + "&nbsp;&nbsp;Chave: <b>" + chave + "</b></div></html>"), BorderLayout.SOUTH);
            JOptionPane.showMessageDialog(this, p, "Chave da filial " + filial, JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static String formatarCnpj(String c) {
        String d = c == null ? "" : c.replaceAll("\\D", "");
        return d.length() != 14 ? d : d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12) + "-" + d.substring(12);
    }

    /** Apenas para uso externo (ex.: menu) - forca a leitura do arquivo de novo. */
    public static void recarregarConfiguracao() { ConfigIntegracao.recarregar(); }

}
