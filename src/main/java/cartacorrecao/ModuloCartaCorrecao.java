package cartacorrecao;

import fiscal.CancelamentoNotaService;
import fiscal.CancelamentoNotaService.Nota;
import fiscal.CartaCorrecaoService;
import fiscal.CartaCorrecaoService.Carta;
import fiscal.ConfigFiscal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * ============================================================================
 *  MODULO CARTA DE CORRECAO ELETRONICA - CC-e (independente)
 * ============================================================================
 *  - Lista as NF-e (modelo 55) autorizadas (caixa e Faturamento).
 *  - Mostra as cartas ja emitidas para a nota; a nova carta SUBSTITUI a anterior, por isso o texto
 *    da ultima vem preenchido para o usuario completar.
 *  - Envia o evento 110110 com a senha de um administrador, grava XML, DACCe (PDF) e historico.
 * ============================================================================
 */
public class ModuloCartaCorrecao extends JPanel {

    private static final Color AZUL = new Color(10, 42, 74);
    private static final Color VERDE = new Color(30, 130, 70);
    private static final Color VERMELHO = new Color(180, 30, 30);
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));

    private final String usuario;
    private final CancelamentoNotaService notasServ = new CancelamentoNotaService();
    private final CartaCorrecaoService servico = new CartaCorrecaoService();

    private final JTextField txtInicio = new JTextField(8);
    private final JTextField txtFim = new JTextField(8);
    private final JTextField txtBusca = new JTextField(16);

    private final DefaultTableModel mNotas = new DefaultTableModel(
            new Object[]{"Número", "Série", "Autorização", "Cliente", "CPF/CNPJ", "Valor", "Origem", "CC-e"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tNotas = new JTable(mNotas);
    private final List<Nota> notas = new ArrayList<>();

    private final DefaultTableModel mCartas = new DefaultTableModel(
            new Object[]{"Seq.", "Data", "Protocolo", "Usuário", "Correção"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tCartas = new JTable(mCartas);
    private final List<Carta> cartas = new ArrayList<>();

    private final JLabel lblDetalhe = new JLabel(" ");
    private final JTextArea txtCorrecao = new JTextArea(5, 60);
    private final JLabel lblContador = new JLabel(" ");
    private final JButton btnEnviar = new JButton("Enviar Carta de Correção  (senha de administrador)");
    private final JButton btnPdf = new JButton("Abrir / imprimir CC-e");

    private final JTextField txtHistInicio = new JTextField(8);
    private final JTextField txtHistFim = new JTextField(8);
    private final DefaultTableModel mHist = new DefaultTableModel(
            new Object[]{"Data", "NF-e", "Série", "Seq.", "Protocolo", "Autorizado por", "Usuário", "Correção", "Chave"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final List<Carta> hist = new ArrayList<>();
    private final JTable tHist = new JTable(mHist);

    public ModuloCartaCorrecao(String usuario) {
        this.usuario = usuario == null || usuario.trim().isEmpty() ? "SISTEMA" : usuario.trim();
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(8, 8, 8, 8));

        Calendar cal = Calendar.getInstance();
        txtFim.setText(DATA.format(cal.getTime()));
        txtHistFim.setText(DATA.format(cal.getTime()));
        cal.add(Calendar.DAY_OF_MONTH, -30);
        txtInicio.setText(DATA.format(cal.getTime()));
        txtHistInicio.setText(DATA.format(cal.getTime()));

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Emitir Carta de Correção (CC-e)", montarAbaEmitir());
        abas.addTab("Cartas emitidas (histórico)", montarAbaHistorico());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 1) carregarHistorico(); });
        add(abas, BorderLayout.CENTER);
        SwingUtilities.invokeLater(this::buscar);
    }

    // =====================================================================
    // ABA EMITIR
    // =====================================================================
    private JPanel montarAbaEmitir() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filtros.add(new JLabel("NF-e autorizadas de:"));
        filtros.add(txtInicio);
        filtros.add(new JLabel("até:"));
        filtros.add(txtFim);
        filtros.add(new JLabel("Nº da nota / CPF / CNPJ / cliente / chave:"));
        filtros.add(txtBusca);
        JButton btnBuscar = new JButton("Buscar");
        estilo(btnBuscar, AZUL);
        filtros.add(btnBuscar);
        btnBuscar.addActionListener(e -> buscar());
        txtBusca.addActionListener(e -> buscar());

        JLabel aviso = new JLabel("<html>A CC-e corrige erros que <b>não</b> mudam valores nem impostos. <b>Não pode</b> corrigir: "
                + "base de cálculo, alíquota, preço, quantidade, valor da operação, dados que mudem o remetente ou o destinatário, "
                + "data de emissão ou de saída. Prazo usual: <b>30 dias</b> após a autorização. Cada carta nova <b>substitui</b> a "
                + "anterior: escreva TODAS as correções.</html>");
        aviso.setForeground(new Color(90, 90, 90));
        aviso.setBorder(new EmptyBorder(0, 4, 4, 4));

        tNotas.setRowHeight(24);
        tNotas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tNotas.getTableHeader().setReorderingAllowed(false);
        int[] larg = {80, 45, 120, 260, 120, 90, 90, 45};
        for (int i = 0; i < larg.length; i++) tNotas.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        tNotas.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mostrarDetalhe(); });

        tCartas.setRowHeight(22);
        tCartas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        int[] lc = {40, 110, 120, 90, 500};
        for (int i = 0; i < lc.length; i++) tCartas.getColumnModel().getColumn(i).setPreferredWidth(lc[i]);
        tCartas.getSelectionModel().addListSelectionListener(e -> btnPdf.setEnabled(tCartas.getSelectedRow() >= 0));
        JScrollPane spCartas = new JScrollPane(tCartas);
        spCartas.setBorder(new TitledBorder("Cartas já emitidas para esta nota"));
        spCartas.setPreferredSize(new Dimension(800, 95));

        txtCorrecao.setLineWrap(true);
        txtCorrecao.setWrapStyleWord(true);
        txtCorrecao.setFont(txtCorrecao.getFont().deriveFont(13f));
        txtCorrecao.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { contar(); }
            @Override public void removeUpdate(DocumentEvent e) { contar(); }
            @Override public void changedUpdate(DocumentEvent e) { contar(); }
        });
        lblContador.setFont(lblContador.getFont().deriveFont(11f));

        estilo(btnEnviar, VERDE);
        btnEnviar.addActionListener(e -> enviar());
        btnPdf.addActionListener(e -> abrirPdf());
        JButton btnPasta = new JButton("Pasta dos XML");
        btnPasta.addActionListener(e -> abrirPasta());

        JPanel corr = new JPanel(new BorderLayout(4, 4));
        corr.setBorder(new TitledBorder("Correção (vai para a SEFAZ e substitui as cartas anteriores)"));
        corr.add(new JScrollPane(txtCorrecao), BorderLayout.CENTER);
        JPanel sul = new JPanel(new BorderLayout());
        sul.add(lblContador, BorderLayout.WEST);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnPasta);
        bts.add(btnPdf);
        bts.add(email.EnvioEmail.botao("E-mail da CC-e", this::documentoEmail));
        bts.add(btnEnviar);
        sul.add(bts, BorderLayout.EAST);
        corr.add(sul, BorderLayout.SOUTH);

        JPanel detalhe = new JPanel(new BorderLayout(6, 6));
        detalhe.setBorder(new TitledBorder("NF-e selecionada"));
        lblDetalhe.setBorder(new EmptyBorder(2, 6, 2, 6));
        JPanel norte = new JPanel(new BorderLayout(4, 4));
        norte.add(lblDetalhe, BorderLayout.NORTH);
        norte.add(spCartas, BorderLayout.CENTER);
        detalhe.add(norte, BorderLayout.NORTH);
        detalhe.add(corr, BorderLayout.CENTER);
        detalhe.setMinimumSize(new Dimension(200, 330));
        detalhe.setPreferredSize(new Dimension(800, 360));

        JScrollPane spNotas = new JScrollPane(tNotas);
        spNotas.setMinimumSize(new Dimension(200, 120));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, spNotas, detalhe);
        split.setResizeWeight(1.0);
        split.setBorder(null);

        JPanel topo = new JPanel(new BorderLayout());
        topo.add(filtros, BorderLayout.NORTH);
        topo.add(aviso, BorderLayout.SOUTH);

        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(topo, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        habilitar(null);
        contar();
        return p;
    }

    private void buscar() {
        Date ini = lerData(txtInicio), fim = lerData(txtFim);
        if (ini == null || fim == null) { aviso("Informe as datas no formato dd/mm/aaaa."); return; }
        String busca = txtBusca.getText();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<List<Object[]>, Void>() {
            final List<Nota> lidas = new ArrayList<>();
            @Override protected List<Object[]> doInBackground() throws Exception {
                lidas.addAll(notasServ.listar(ini, fim, "55", busca, false));
                List<Object[]> linhas = new ArrayList<>();
                for (Nota n : lidas) {
                    int qtd;
                    try { qtd = servico.cartasDaNota(n.chave).size(); } catch (Exception e) { qtd = 0; }
                    linhas.add(new Object[]{n.numero, n.serie, n.emissao == null ? "" : DATA_HORA.format(n.emissao), n.cliente,
                            formatarDoc(n.cpfCnpj), MOEDA.format(n.valor), n.origem, qtd == 0 ? "" : String.valueOf(qtd)});
                }
                return linhas;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    List<Object[]> linhas = get();
                    notas.clear();
                    notas.addAll(lidas);
                    mNotas.setRowCount(0);
                    for (Object[] l : linhas) mNotas.addRow(l);
                    if (notas.size() == 1) tNotas.setRowSelectionInterval(0, 0);
                    else habilitar(null);
                } catch (Exception ex) {
                    erro("Não foi possível listar as NF-e", ex);
                }
            }
        }.execute();
    }

    private Nota selecionada() {
        int v = tNotas.getSelectedRow();
        if (v < 0) return null;
        int i = tNotas.convertRowIndexToModel(v);
        return i >= 0 && i < notas.size() ? notas.get(i) : null;
    }

    private void mostrarDetalhe() {
        Nota n = selecionada();
        habilitar(n);
        cartas.clear();
        mCartas.setRowCount(0);
        if (n == null) { lblDetalhe.setText(" "); return; }
        try {
            cartas.addAll(servico.cartasDaNota(n.chave));
        } catch (Exception e) {
            erro("Cartas da nota", e);
        }
        for (Carta k : cartas) {
            mCartas.addRow(new Object[]{k.sequencia, k.data == null ? "" : DATA_HORA.format(k.data), k.protocolo, k.usuario, k.correcao});
        }
        long dias = n.emissao == null ? 0 : (System.currentTimeMillis() - n.emissao.getTime()) / 86_400_000L;
        String prazo = dias > 30
                ? "<font color='#b41e1e'><b>Autorizada há " + dias + " dias: passou o prazo usual de 30 dias (a SEFAZ pode recusar).</b></font>"
                : "<font color='#1e8246'>Autorizada há " + dias + " dia(s) - dentro do prazo usual de 30 dias.</font>";
        lblDetalhe.setText("<html><b>NF-e nº " + n.numero + "</b> série " + n.serie + " &nbsp;•&nbsp; " + esc(n.cliente) + " &nbsp;•&nbsp; "
                + MOEDA.format(n.valor) + "<br>Chave: " + formatarChave(n.chave) + "<br>" + prazo
                + (cartas.isEmpty() ? "" : "<br><b>Já tem " + cartas.size() + " carta(s). A próxima será a nº " + (cartas.get(0).sequencia + 1)
                + " e substitui a anterior - o texto da última foi copiado abaixo para você completar.</b>") + "</html>");
        txtCorrecao.setText(cartas.isEmpty() ? "" : cartas.get(0).correcao);
        txtCorrecao.setCaretPosition(txtCorrecao.getText().length());
        btnPdf.setEnabled(false);
        if (!cartas.isEmpty()) tCartas.setRowSelectionInterval(0, 0);
    }

    private void habilitar(Nota n) {
        boolean ok = n != null && n.autorizada();
        btnEnviar.setEnabled(ok);
        txtCorrecao.setEnabled(ok);
        btnPdf.setEnabled(ok && tCartas.getSelectedRow() >= 0);
    }

    private void contar() {
        int t = CartaCorrecaoService.limparTexto(txtCorrecao.getText()).length();
        lblContador.setText(t + " caracteres (mínimo " + CartaCorrecaoService.MIN_CARACTERES + ", máximo "
                + CartaCorrecaoService.MAX_CARACTERES + ")");
        lblContador.setForeground(t > 0 && (t < CartaCorrecaoService.MIN_CARACTERES || t > CartaCorrecaoService.MAX_CARACTERES)
                ? VERMELHO : Color.DARK_GRAY);
    }

    private void enviar() {
        Nota n = selecionada();
        if (n == null || !n.autorizada()) return;
        String texto = CartaCorrecaoService.limparTexto(txtCorrecao.getText());
        if (texto.length() < CartaCorrecaoService.MIN_CARACTERES || texto.length() > CartaCorrecaoService.MAX_CARACTERES) {
            aviso("Escreva a correção com " + CartaCorrecaoService.MIN_CARACTERES + " a " + CartaCorrecaoService.MAX_CARACTERES
                    + " caracteres (tem " + texto.length() + ").\nEx.: \"Onde se lê endereço de entrega Rua A, 10, leia-se Rua B, 20.\"");
            txtCorrecao.requestFocusInWindow();
            return;
        }
        if (!cartas.isEmpty() && texto.equals(CartaCorrecaoService.limparTexto(cartas.get(0).correcao))) {
            aviso("O texto é igual ao da última carta. Altere ou complete a correção antes de enviar.");
            return;
        }
        int op = JOptionPane.showConfirmDialog(this, "Enviar CARTA DE CORREÇÃO para a NF-e nº " + n.numero + " (série " + n.serie + ")?\n\n"
                        + "Correção:\n" + quebrar(texto, 90) + "\n\n"
                        + "Lembre-se: a CC-e NÃO pode alterar valores, impostos, quantidade, remetente/destinatário ou datas.\n"
                        + (cartas.isEmpty() ? "" : "Esta carta SUBSTITUI a carta nº " + cartas.get(0).sequencia + ".\n")
                        + "\nO evento fica registrado na SEFAZ e NÃO pode ser desfeito.",
                "Carta de Correção", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return;
        String admin = visao.AutorizacaoAdmin.solicitar(this, "Carta de Correção - NF-e nº " + n.numero,
                "A Carta de Correção é um evento fiscal e precisa da senha de um administrador.");
        if (admin == null) return;

        btnEnviar.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<CartaCorrecaoService.Resultado, Void>() {
            @Override protected CartaCorrecaoService.Resultado doInBackground() throws Exception {
                return servico.enviar(n, texto, admin, usuario);
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                CartaCorrecaoService.Resultado r;
                try {
                    r = get();
                } catch (Exception ex) {
                    erro("Carta de Correção", ex);
                    btnEnviar.setEnabled(true);
                    return;
                }
                if (!r.registrada) {
                    JOptionPane.showMessageDialog(ModuloCartaCorrecao.this, "A SEFAZ NÃO registrou a Carta de Correção:\n"
                            + r.cStat + " - " + r.motivo + dica(r.cStat), "CC-e rejeitada", JOptionPane.ERROR_MESSAGE);
                    btnEnviar.setEnabled(true);
                    return;
                }
                StringBuilder m = new StringBuilder("Carta de Correção nº " + r.sequencia + " REGISTRADA na SEFAZ.\n");
                m.append("Protocolo: ").append(r.protocolo).append("  (").append(r.cStat).append(" - ").append(r.motivo).append(")\n");
                if (r.xml != null) m.append("XML: ").append(r.xml.getAbsolutePath()).append("\n");
                for (String a : r.avisos) m.append("\nATENÇÃO: ").append(a);
                m.append("\n\nEnvie o PDF (DACCe) e o XML ao cliente junto com a nota.");
                JOptionPane.showMessageDialog(ModuloCartaCorrecao.this, m.toString(), "CC-e registrada", JOptionPane.INFORMATION_MESSAGE);
                if (r.pdf != null) abrir(r.pdf);
                buscarMantendo(n.chave);
            }
        }.execute();
    }

    private static String dica(String cStat) {
        switch (cStat == null ? "" : cStat) {
            case "501": case "502": return "\n\nPrazo da Carta de Correção esgotado. Fale com o contador.";
            case "580": case "590": case "594": return "\n\nConfira a sequência das cartas desta nota no portal da NF-e.";
            case "655": return "\n\nA nota está cancelada ou denegada na SEFAZ: não aceita Carta de Correção.";
            default: return "";
        }
    }

    /** Recarrega a lista e volta a selecionar a mesma nota. */
    private void buscarMantendo(String chave) {
        txtBusca.setText(chave);
        buscar();
    }

    private void abrirPdf() {
        Nota n = selecionada();
        int v = tCartas.getSelectedRow();
        if (n == null || v < 0 || v >= cartas.size()) return;
        Carta k = cartas.get(v);
        try {
            abrir(servico.pdfDaCarta(k, n));
        } catch (Exception e) {
            erro("PDF da carta", e);
        }
    }

    /** Botao "E-mail da CC-e": PDF (DACCe) + XML da carta selecionada, para o e-mail do cliente da nota. */
    private email.EnvioEmail.Documento documentoEmail() {
        Nota n = selecionada();
        int v = tCartas.getSelectedRow();
        if (n == null || v < 0 || v >= cartas.size()) { aviso("Selecione a nota e a carta de correção a enviar."); return null; }
        Carta k = cartas.get(v);
        File pdf = null;
        try { pdf = servico.pdfDaCarta(k, n); } catch (Exception e) { System.err.println("[CC-e] PDF: " + e.getMessage()); }
        email.EnvioEmail.Documento d = email.EnvioEmail.documento(email.ConfigEmail.Tipo.CCE, String.valueOf(n.numero))
                .descricao("Carta de Correção nº " + k.sequencia + " da NF-e nº " + n.numero)
                .anexo(pdf)
                .anexo(k.caminhoXml.isEmpty() ? null : new File(k.caminhoXml));
        String[] cli = email.EnvioEmail.clientePorDocumento(n.cpfCnpj);
        if (cli != null) d.cliente(cli[0], cli[1].isEmpty() ? n.cliente : cli[1], cli[2]);
        else d.cliente("", n.cliente, "");
        return d;
    }

    private void abrirPasta() {
        try {
            ConfigFiscal.carregar();
            File p = new File(new File(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE), "xml");
            p.mkdirs();
            Desktop.getDesktop().open(p);
        } catch (Exception e) {
            erro("Pasta dos XML", e);
        }
    }

    private void abrir(File f) {
        try {
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Arquivo salvo em:\n" + f.getAbsolutePath(), "CC-e", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    // =====================================================================
    // ABA HISTORICO
    // =====================================================================
    private JPanel montarAbaHistorico() {
        JPanel f = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        f.add(new JLabel("De:"));
        f.add(txtHistInicio);
        f.add(new JLabel("até:"));
        f.add(txtHistFim);
        JButton b = new JButton("Atualizar");
        estilo(b, AZUL);
        b.addActionListener(e -> carregarHistorico());
        f.add(b);
        JButton bPdf = new JButton("Abrir / imprimir CC-e");
        bPdf.addActionListener(e -> {
            int v = tHist.getSelectedRow();
            if (v < 0 || v >= hist.size()) { aviso("Selecione uma carta."); return; }
            Carta k = hist.get(v);
            Nota n = new Nota();
            n.modelo = "55";
            n.chave = k.chave;
            n.numero = k.numero;
            n.serie = k.serie;
            try { abrir(servico.pdfDaCarta(k, n)); } catch (Exception ex) { erro("PDF da carta", ex); }
        });
        f.add(bPdf);
        tHist.setRowHeight(22);
        int[] l = {110, 70, 45, 40, 120, 100, 90, 420, 300};
        for (int i = 0; i < l.length; i++) tHist.getColumnModel().getColumn(i).setPreferredWidth(l[i]);
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.add(f, BorderLayout.NORTH);
        p.add(new JScrollPane(tHist), BorderLayout.CENTER);
        return p;
    }

    private void carregarHistorico() {
        Date ini = lerData(txtHistInicio), fim = lerData(txtHistFim);
        if (ini == null || fim == null) { aviso("Informe as datas no formato dd/mm/aaaa."); return; }
        try {
            hist.clear();
            hist.addAll(servico.historico(ini, fim));
            mHist.setRowCount(0);
            for (Carta k : hist) {
                mHist.addRow(new Object[]{k.data == null ? "" : DATA_HORA.format(k.data), k.numero, k.serie, k.sequencia,
                        k.protocolo, k.admin, k.usuario, k.correcao, k.chave});
            }
        } catch (Exception e) {
            erro("Histórico", e);
        }
    }

    // =====================================================================
    private static void estilo(JButton b, Color cor) {
        b.setBackground(cor);
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.setMargin(new Insets(4, 10, 4, 10));
    }

    private static Date lerData(JTextField t) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
            f.setLenient(false);
            return f.parse(t.getText().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatarDoc(String d) {
        String n = d == null ? "" : d.replaceAll("[^0-9]", "");
        if (n.length() == 11) return n.replaceAll("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        if (n.length() == 14) return n.replaceAll("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return n;
    }

    private static String formatarChave(String c) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < c.length(); i += 4) sb.append(i == 0 ? "" : " ").append(c, i, Math.min(c.length(), i + 4));
        return sb.toString();
    }

    private static String quebrar(String s, int largura) {
        StringBuilder sb = new StringBuilder();
        int col = 0;
        for (String p : s.split(" ")) {
            if (col + p.length() > largura && col > 0) { sb.append('\n'); col = 0; }
            sb.append(col == 0 ? "" : " ").append(p);
            col += p.length() + 1;
        }
        return sb.toString();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void aviso(String m) {
        JOptionPane.showMessageDialog(this, m, "Carta de Correção", JOptionPane.WARNING_MESSAGE);
    }

    private void erro(String titulo, Exception ex) {
        Throwable c = ex.getCause() != null && ex instanceof java.util.concurrent.ExecutionException ? ex.getCause() : ex;
        JOptionPane.showMessageDialog(this, titulo + ":\n" + (c.getMessage() == null ? c.toString() : c.getMessage()),
                "Carta de Correção", JOptionPane.ERROR_MESSAGE);
    }
}
