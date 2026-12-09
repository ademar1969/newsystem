package pix;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Manutencao das chaves / contas PIX (banco, agencia, conta, chave e credenciais da API Bradesco)
 * e consulta das cobrancas geradas no F12, com conciliacao (baixa) dos PIX recebidos.
 */
public class TelaManutencaoPix extends JPanel {

    private static final String[] TIPOS_CHAVE = {"CNPJ", "CPF", "EMAIL", "TELEFONE", "ALEATORIA"};
    private static final String[] BANCOS = {"237 - BRADESCO"};

    private final PixRepository repo = new PixRepository();
    private final String usuario;

    // ---- contas ----
    private final DefaultListModel<PixConta> modeloContas = new DefaultListModel<>();
    private final JList<PixConta> listaContas = new JList<>(modeloContas);
    private PixConta atual = new PixConta();

    private final JTextField txtDescricao = new JTextField(24);
    private final JComboBox<String> cbBanco = new JComboBox<>(BANCOS);
    private final JTextField txtAgencia = new JTextField(6);
    private final JTextField txtConta = new JTextField(10);
    private final JTextField txtDigito = new JTextField(2);
    private final JComboBox<String> cbTipoChave = new JComboBox<>(TIPOS_CHAVE);
    private final JTextField txtChave = new JTextField(30);
    private final JTextField txtNome = new JTextField(25);
    private final JTextField txtCidade = new JTextField(15);
    private final JComboBox<String> cbModo = new JComboBox<>(new String[]{
            "API - QR dinâmico com baixa automática (Bradesco)", "ESTATICO - QR com a chave, baixa manual"});
    private final JComboBox<String> cbAmbiente = new JComboBox<>(new String[]{"Homologação (teste)", "Produção"});
    private final JTextField txtClientId = new JTextField(30);
    private final JPasswordField txtClientSecret = new JPasswordField(30);
    private final JTextField txtCertificado = new JTextField(26);
    private final JPasswordField txtSenhaCert = new JPasswordField(16);
    private final JTextField txtUrlApi = new JTextField(30);
    private final JTextField txtUrlToken = new JTextField(30);
    private final JSpinner spExpiracao = new JSpinner(new SpinnerNumberModel(900, 60, 86400, 60));
    private final JSpinner spIntervalo = new JSpinner(new SpinnerNumberModel(3, 2, 60, 1));
    private final JCheckBox chkManual = new JCheckBox("Permite baixa manual no caixa");
    private final JCheckBox chkPadrao = new JCheckBox("Conta padrão do F12");
    private final JCheckBox chkAtivo = new JCheckBox("Ativa", true);
    private final JLabel lblQrPrevia = new JLabel("", SwingConstants.CENTER);

    // ---- cobrancas ----
    private final JTextField txtDe = new JTextField(10);
    private final JTextField txtAte = new JTextField(10);
    private final JComboBox<String> cbStatus = new JComboBox<>(new String[]{"TODOS", "PAGA", "BAIXA_MANUAL", "ATIVA",
            "GERADA", "EXPIRADA", "CANCELADA", "ERRO"});
    private final DefaultTableModel modeloCob = new DefaultTableModel(new String[]{"Criada", "TXID", "Valor", "Status",
            "Pago em", "Valor pago", "Cliente", "Pagador", "Venda", "Usuário", "E2E / Obs"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabelaCob = new JTable(modeloCob);
    private final JLabel lblTotais = new JLabel(" ");
    private final List<PixRepository.CobrancaRegistro> cobrancas = new ArrayList<>();

    public TelaManutencaoPix(String usuario) {
        super(new BorderLayout());
        this.usuario = usuario == null ? "" : usuario;
        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Contas / Chaves PIX", criarAbaContas());
        abas.addTab("Cobranças e Baixas", criarAbaCobrancas());
        add(abas, BorderLayout.CENTER);
        carregarContas();
        novo();
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        txtDe.setText(f.format(new Date()));
        txtAte.setText(f.format(new Date()));
        consultarCobrancas();
    }

    // =====================================================================
    // ABA CONTAS
    // =====================================================================
    private JComponent criarAbaContas() {
        listaContas.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        listaContas.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && listaContas.getSelectedValue() != null) editar(listaContas.getSelectedValue());
        });
        listaContas.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                JLabel c = (JLabel) super.getListCellRendererComponent(l, v, i, s, f);
                PixConta p = (PixConta) v;
                c.setText("<html><b>" + esc(p.descricao) + "</b>" + (p.padrao ? " <font color='#008c46'>[PADRÃO]</font>" : "")
                        + (p.ativo ? "" : " <font color='#b00000'>[INATIVA]</font>")
                        + "<br>" + esc(p.bancoNome) + " " + esc(p.contaFormatada())
                        + "<br><font color='#666666'>" + esc(p.tipoChave) + ": " + esc(p.chave) + " • "
                        + (p.usaApi() ? "API " + (p.producao() ? "PRODUÇÃO" : "HOMOLOGAÇÃO") : "ESTÁTICO") + "</font></html>");
                c.setBorder(new EmptyBorder(6, 8, 6, 8));
                return c;
            }
        });
        JScrollPane spLista = new JScrollPane(listaContas);
        spLista.setPreferredSize(new Dimension(320, 400));
        spLista.setBorder(BorderFactory.createTitledBorder("Contas cadastradas"));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(8, 8, 8, 8));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;

        y = secao(form, g, y, "Dados bancários");
        y = linha(form, g, y, "Descrição:", txtDescricao);
        y = linha(form, g, y, "Banco:", cbBanco);
        JPanel agConta = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        agConta.add(new JLabel("Agência")); agConta.add(txtAgencia);
        agConta.add(new JLabel("Conta")); agConta.add(txtConta);
        agConta.add(new JLabel("Dígito")); agConta.add(txtDigito);
        y = linha(form, g, y, "Agência / Conta:", agConta);

        y = secao(form, g, y, "Chave PIX e recebedor (aparece no app do cliente)");
        y = linha(form, g, y, "Tipo de chave:", cbTipoChave);
        y = linha(form, g, y, "Chave PIX:", txtChave);
        y = linha(form, g, y, "Nome recebedor (25):", txtNome);
        y = linha(form, g, y, "Cidade (15):", txtCidade);

        y = secao(form, g, y, "API Pix Bradesco (baixa automática)");
        y = linha(form, g, y, "Modo:", cbModo);
        y = linha(form, g, y, "Ambiente:", cbAmbiente);
        y = linha(form, g, y, "Client ID:", txtClientId);
        y = linha(form, g, y, "Client Secret:", txtClientSecret);
        JPanel cert = new JPanel(new BorderLayout(4, 0));
        cert.add(txtCertificado, BorderLayout.CENTER);
        JButton btnCert = new JButton("...");
        btnCert.addActionListener(e -> escolherCertificado());
        cert.add(btnCert, BorderLayout.EAST);
        y = linha(form, g, y, "Certificado (.pfx):", cert);
        y = linha(form, g, y, "Senha do certificado:", txtSenhaCert);
        JPanel urlApi = new JPanel(new BorderLayout(4, 0));
        urlApi.add(txtUrlApi, BorderLayout.CENTER);
        JButton btnPadrao = new JButton("Padrão Bradesco");
        btnPadrao.addActionListener(e -> { txtUrlApi.setText(""); txtUrlToken.setText(""); atualizarDicaUrl(); });
        urlApi.add(btnPadrao, BorderLayout.EAST);
        y = linha(form, g, y, "URL da API:", urlApi);
        y = linha(form, g, y, "URL do token:", txtUrlToken);
        JPanel tempos = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tempos.add(new JLabel("Expira em (s)")); tempos.add(spExpiracao);
        tempos.add(new JLabel("  Consultar banco a cada (s)")); tempos.add(spIntervalo);
        y = linha(form, g, y, "Tempos:", tempos);
        JPanel opcoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        opcoes.add(chkManual); opcoes.add(chkPadrao); opcoes.add(chkAtivo);
        y = linha(form, g, y, "", opcoes);

        g.gridx = 0; g.gridy = y; g.gridwidth = 2; g.weighty = 1;
        form.add(new JLabel(" "), g);

        cbModo.addActionListener(e -> habilitarApi());
        cbAmbiente.addActionListener(e -> atualizarDicaUrl());

        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        JButton btnNovo = new JButton("Novo");
        JButton btnSalvar = new JButton("Salvar");
        JButton btnExcluir = new JButton("Excluir");
        JButton btnTestar = new JButton("Testar conexão com o banco");
        JButton btnPrevia = new JButton("Prévia do QR (R$ 1,00)");
        btnSalvar.setBackground(new Color(40, 167, 69));
        btnSalvar.setForeground(Color.WHITE);
        btnNovo.addActionListener(e -> { listaContas.clearSelection(); novo(); });
        btnSalvar.addActionListener(e -> salvar());
        btnExcluir.addActionListener(e -> excluir());
        btnTestar.addActionListener(e -> testarConexao());
        btnPrevia.addActionListener(e -> previaQr());
        botoes.add(btnNovo); botoes.add(btnSalvar); botoes.add(btnExcluir);
        botoes.add(btnTestar); botoes.add(btnPrevia);

        JPanel direita = new JPanel(new BorderLayout());
        direita.add(new JScrollPane(form), BorderLayout.CENTER);
        direita.add(botoes, BorderLayout.SOUTH);

        lblQrPrevia.setPreferredSize(new Dimension(240, 240));
        lblQrPrevia.setBorder(BorderFactory.createTitledBorder("Prévia"));
        lblQrPrevia.setVerticalAlignment(SwingConstants.TOP);

        JPanel painel = new JPanel(new BorderLayout(8, 8));
        painel.setBorder(new EmptyBorder(8, 8, 8, 8));
        painel.add(spLista, BorderLayout.WEST);
        painel.add(direita, BorderLayout.CENTER);
        painel.add(lblQrPrevia, BorderLayout.EAST);
        return painel;
    }

    private int secao(JPanel p, GridBagConstraints g, int y, String titulo) {
        JLabel l = new JLabel(titulo.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
        l.setForeground(new Color(204, 9, 47));
        l.setBorder(new EmptyBorder(y == 0 ? 0 : 10, 0, 2, 0));
        g.gridx = 0; g.gridy = y; g.gridwidth = 2; g.weightx = 1;
        p.add(l, g);
        g.gridwidth = 1;
        return y + 1;
    }

    private int linha(JPanel p, GridBagConstraints g, int y, String rotulo, JComponent campo) {
        g.gridx = 0; g.gridy = y; g.weightx = 0;
        p.add(new JLabel(rotulo), g);
        g.gridx = 1; g.weightx = 1;
        p.add(campo, g);
        return y + 1;
    }

    private void habilitarApi() {
        boolean api = cbModo.getSelectedIndex() == 0;
        for (JComponent c : new JComponent[]{cbAmbiente, txtClientId, txtClientSecret, txtCertificado, txtSenhaCert,
                txtUrlApi, txtUrlToken, spIntervalo}) c.setEnabled(api);
        atualizarDicaUrl();
    }

    private void atualizarDicaUrl() {
        boolean prod = cbAmbiente.getSelectedIndex() == 1;
        txtUrlApi.setToolTipText("Em branco = " + (prod ? PixConta.BRADESCO_API_PRODUCAO : PixConta.BRADESCO_API_HOMOLOGACAO));
        txtUrlToken.setToolTipText("Em branco = " + (prod ? PixConta.BRADESCO_TOKEN_PRODUCAO : PixConta.BRADESCO_TOKEN_HOMOLOGACAO));
    }

    private void escolherCertificado() {
        JFileChooser fc = new JFileChooser(txtCertificado.getText().trim().isEmpty() ? null
                : new java.io.File(txtCertificado.getText().trim()).getParentFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Certificado (*.pfx, *.p12)", "pfx", "p12"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            txtCertificado.setText(fc.getSelectedFile().getAbsolutePath());
        }
    }

    private void carregarContas() {
        modeloContas.clear();
        try {
            for (PixConta p : repo.listarContas(false)) modeloContas.addElement(p);
        } catch (Exception e) {
            erro("Não foi possível carregar as contas PIX", e);
        }
    }

    private void novo() {
        atual = new PixConta();
        atual.descricao = "BRADESCO PIX";
        editar(atual);
        txtDescricao.requestFocusInWindow();
    }

    private void editar(PixConta p) {
        atual = p;
        txtDescricao.setText(p.descricao);
        cbBanco.setSelectedIndex(0);
        txtAgencia.setText(p.agencia);
        txtConta.setText(p.conta);
        txtDigito.setText(p.contaDigito);
        cbTipoChave.setSelectedItem(p.tipoChave.isEmpty() ? "CNPJ" : p.tipoChave);
        txtChave.setText(p.chave);
        txtNome.setText(p.nomeRecebedor);
        txtCidade.setText(p.cidadeRecebedor);
        cbModo.setSelectedIndex(p.usaApi() ? 0 : 1);
        cbAmbiente.setSelectedIndex(p.producao() ? 1 : 0);
        txtClientId.setText(p.clientId);
        txtClientSecret.setText(p.clientSecret);
        txtCertificado.setText(p.certificadoCaminho);
        txtSenhaCert.setText(p.certificadoSenha);
        txtUrlApi.setText(p.urlApi);
        txtUrlToken.setText(p.urlToken);
        spExpiracao.setValue(Math.max(60, p.expiracaoSeg));
        spIntervalo.setValue(Math.max(2, p.intervaloConsultaSeg));
        chkManual.setSelected(p.permiteBaixaManual);
        chkPadrao.setSelected(p.padrao);
        chkAtivo.setSelected(p.ativo);
        lblQrPrevia.setIcon(null);
        lblQrPrevia.setText("");
        habilitarApi();
    }

    /** Copia a tela para um objeto (sem gravar). */
    private PixConta lerTela() {
        PixConta p = new PixConta();
        p.id = atual.id;
        p.descricao = txtDescricao.getText().trim();
        String banco = (String) cbBanco.getSelectedItem();
        p.bancoCodigo = banco.substring(0, 3);
        p.bancoNome = banco.substring(6).trim();
        p.agencia = txtAgencia.getText().replaceAll("[^0-9]", "");
        p.conta = txtConta.getText().replaceAll("[^0-9]", "");
        p.contaDigito = txtDigito.getText().trim().toUpperCase();
        p.tipoChave = (String) cbTipoChave.getSelectedItem();
        p.chave = txtChave.getText().trim();
        p.nomeRecebedor = txtNome.getText().trim();
        p.cidadeRecebedor = txtCidade.getText().trim();
        p.modo = cbModo.getSelectedIndex() == 0 ? "API" : "ESTATICO";
        p.ambiente = cbAmbiente.getSelectedIndex() == 1 ? "P" : "H";
        p.clientId = txtClientId.getText().trim();
        p.clientSecret = new String(txtClientSecret.getPassword()).trim();
        p.certificadoCaminho = txtCertificado.getText().trim();
        p.certificadoSenha = new String(txtSenhaCert.getPassword());
        p.urlApi = txtUrlApi.getText().trim();
        p.urlToken = txtUrlToken.getText().trim();
        p.expiracaoSeg = (Integer) spExpiracao.getValue();
        p.intervaloConsultaSeg = (Integer) spIntervalo.getValue();
        p.permiteBaixaManual = chkManual.isSelected();
        p.padrao = chkPadrao.isSelected();
        p.ativo = chkAtivo.isSelected();
        return p;
    }

    private String validar(PixConta p) {
        if (p.descricao.isEmpty()) return "Informe a descrição.";
        if (p.agencia.isEmpty() || p.conta.isEmpty()) return "Informe a agência e a conta.";
        String ch = p.chaveNormalizada();
        if (ch.isEmpty()) return "Informe a chave PIX.";
        switch (p.tipoChave) {
            case "CPF": if (ch.length() != 11) return "Chave CPF deve ter 11 números."; break;
            case "CNPJ": if (ch.length() != 14) return "Chave CNPJ deve ter 14 números."; break;
            case "EMAIL": if (!ch.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) return "E-mail da chave inválido."; break;
            case "TELEFONE": if (!ch.matches("^\\+55\\d{10,11}$")) return "Telefone: DDD + número (ex.: 11999998888)."; break;
            case "ALEATORIA":
                if (!ch.matches("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"))
                    return "Chave aleatória inválida (formato 8-4-4-4-12).";
                break;
            default:
        }
        if (p.nomeRecebedor.isEmpty()) return "Informe o nome do recebedor (até 25 letras).";
        if (p.cidadeRecebedor.isEmpty()) return "Informe a cidade do recebedor (até 15 letras).";
        if (p.usaApi()) {
            if (p.clientId.isEmpty() || p.clientSecret.isEmpty())
                return "No modo API informe o Client ID e o Client Secret fornecidos pelo Bradesco.";
            if (p.certificadoCaminho.isEmpty()) return "No modo API informe o certificado (.pfx) cadastrado no Bradesco.";
            if (!new java.io.File(p.certificadoCaminho).exists()) return "Arquivo do certificado não encontrado.";
        }
        return null;
    }

    private void salvar() {
        PixConta p = lerTela();
        String erro = validar(p);
        if (erro != null) {
            JOptionPane.showMessageDialog(this, erro, "Conta PIX", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (PixBrCode.limpar(p.nomeRecebedor, 0).length() > 25 || PixBrCode.limpar(p.cidadeRecebedor, 0).length() > 15) {
            JOptionPane.showMessageDialog(this, "Nome (25) ou cidade (15) passou do limite do PIX e será cortado.",
                    "Conta PIX", JOptionPane.INFORMATION_MESSAGE);
        }
        try {
            int id = repo.salvarConta(p, usuario);
            carregarContas();
            for (int i = 0; i < modeloContas.size(); i++) {
                if (modeloContas.get(i).id == id) { listaContas.setSelectedIndex(i); break; }
            }
            JOptionPane.showMessageDialog(this, "Conta PIX salva.", "Conta PIX", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível salvar a conta PIX", e);
        }
    }

    private void excluir() {
        if (atual.id <= 0) return;
        if (JOptionPane.showConfirmDialog(this, "Excluir a conta \"" + atual.descricao + "\"?", "Conta PIX",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            boolean excluida = repo.excluirOuDesativar(atual.id);
            JOptionPane.showMessageDialog(this, excluida ? "Conta excluída."
                    : "A conta já tem cobranças no histórico: foi DESATIVADA (não aparece mais no F12).");
            carregarContas();
            novo();
        } catch (Exception e) {
            erro("Não foi possível excluir", e);
        }
    }

    private void testarConexao() {
        PixConta p = lerTela();
        if (!p.usaApi()) {
            JOptionPane.showMessageDialog(this, "Modo ESTÁTICO não usa a API do banco. Use a prévia do QR.");
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return new BradescoPixClient(p).testarConexao();
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    JOptionPane.showMessageDialog(TelaManutencaoPix.this, "Conexão OK com o Bradesco ("
                            + (p.producao() ? "PRODUÇÃO" : "HOMOLOGAÇÃO") + ").\n" + get(), "API Pix",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(TelaManutencaoPix.this, "Falha na conexão:\n" + c.getMessage(),
                            "API Pix", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void previaQr() {
        PixConta p = lerTela();
        if (p.chaveNormalizada().isEmpty() || p.nomeRecebedor.isEmpty() || p.cidadeRecebedor.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Preencha chave, nome e cidade para a prévia.");
            return;
        }
        try {
            String payload = PixBrCode.estatico(p.chaveNormalizada(), p.nomeRecebedor, p.cidadeRecebedor,
                    new BigDecimal("1.00"), "TESTE", null);
            lblQrPrevia.setIcon(new ImageIcon(PixQrImagem.gerar(payload, 210)));
            lblQrPrevia.setText("");
            lblQrPrevia.setToolTipText(payload);
            int op = JOptionPane.showConfirmDialog(this, "QR estático de R$ 1,00 gerado ao lado.\n"
                    + "Leia no app do banco para conferir nome / chave (não precisa pagar).\n\nCopiar o Copia e Cola?",
                    "Prévia", JOptionPane.YES_NO_OPTION);
            if (op == JOptionPane.YES_OPTION) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(payload), null);
            }
        } catch (Exception e) {
            erro("Não foi possível gerar a prévia", e);
        }
    }

    // =====================================================================
    // ABA COBRANCAS / BAIXAS
    // =====================================================================
    private JComponent criarAbaCobrancas() {
        JPanel filtros = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        filtros.add(new JLabel("De:")); filtros.add(txtDe);
        filtros.add(new JLabel("Até:")); filtros.add(txtAte);
        filtros.add(new JLabel("Status:")); filtros.add(cbStatus);
        JButton btnConsultar = new JButton("Consultar");
        JButton btnConciliar = new JButton("Conciliar com o banco (dar baixa nos PIX recebidos)");
        JButton btnManual = new JButton("Baixa manual");
        JButton btnCopia = new JButton("Ver QR / Copia e Cola");
        btnConsultar.addActionListener(e -> consultarCobrancas());
        btnConciliar.addActionListener(e -> conciliar());
        btnManual.addActionListener(e -> baixaManualSelecionada());
        btnCopia.addActionListener(e -> verQrSelecionado());
        filtros.add(btnConsultar);
        filtros.add(btnConciliar);
        filtros.add(btnManual);
        filtros.add(btnCopia);

        tabelaCob.setRowHeight(22);
        tabelaCob.setAutoCreateRowSorter(true);
        int[] larguras = {120, 230, 80, 100, 120, 80, 180, 160, 60, 80, 260};
        for (int i = 0; i < larguras.length; i++) tabelaCob.getColumnModel().getColumn(i).setPreferredWidth(larguras[i]);
        tabelaCob.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, f, r, c);
                String st = String.valueOf(v);
                if (!s) comp.setForeground("PAGA".equals(st) || "BAIXA_MANUAL".equals(st) ? new Color(0, 130, 60)
                        : "ATIVA".equals(st) || "GERADA".equals(st) ? new Color(0, 90, 160) : new Color(170, 30, 30));
                setFont(getFont().deriveFont(Font.BOLD));
                return comp;
            }
        });
        tabelaCob.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);

        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        p.add(filtros, BorderLayout.NORTH);
        p.add(new JScrollPane(tabelaCob), BorderLayout.CENTER);
        p.add(lblTotais, BorderLayout.SOUTH);
        return p;
    }

    private Date data(JTextField t) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        return f.parse(t.getText().trim());
    }

    private void consultarCobrancas() {
        Date de, ate;
        try {
            de = data(txtDe);
            ate = data(txtAte);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Datas inválidas (use dd/mm/aaaa).");
            return;
        }
        String st = cbStatus.getSelectedIndex() == 0 ? null : (String) cbStatus.getSelectedItem();
        modeloCob.setRowCount(0);
        cobrancas.clear();
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yy HH:mm:ss");
        DecimalFormat df = new DecimalFormat("#,##0.00", PixConta.BR);
        BigDecimal recebido = BigDecimal.ZERO;
        int qtdPagas = 0;
        try {
            for (PixRepository.CobrancaRegistro r : repo.listarCobrancas(de, ate, st)) {
                cobrancas.add(r);
                modeloCob.addRow(new Object[]{
                        r.criadaEm == null ? "" : f.format(r.criadaEm), r.txid, df.format(r.valor), r.status,
                        r.pagaEm == null ? "" : f.format(r.pagaEm), r.valorPago == null ? "" : df.format(r.valorPago),
                        r.idCliente + " - " + r.nomeCliente, r.pagador, r.idVenda == null ? "" : r.idVenda,
                        r.baixaUsuario.isEmpty() ? r.usuario : r.baixaUsuario,
                        r.e2eid.isEmpty() ? r.obs : r.e2eid});
                if (("PAGA".equals(r.status) || "BAIXA_MANUAL".equals(r.status)) && r.valorPago != null) {
                    recebido = recebido.add(r.valorPago);
                    qtdPagas++;
                }
            }
        } catch (Exception e) {
            erro("Não foi possível consultar as cobranças", e);
        }
        lblTotais.setText("<html><b>" + modeloCob.getRowCount() + "</b> cobrança(s) &nbsp;•&nbsp; <b>" + qtdPagas
                + "</b> recebida(s) &nbsp;•&nbsp; Total recebido: <b>R$ " + df.format(recebido) + "</b></html>");
    }

    private PixRepository.CobrancaRegistro selecionada() {
        int v = tabelaCob.getSelectedRow();
        if (v < 0) {
            JOptionPane.showMessageDialog(this, "Selecione uma cobrança.");
            return null;
        }
        return cobrancas.get(tabelaCob.convertRowIndexToModel(v));
    }

    /**
     * Conciliação: consulta no Bradesco cada cobrança não paga dos últimos 7 dias.
     * As que o banco devolver como CONCLUIDA recebem a baixa (PAGA). Pega PIX pagos depois que o
     * operador fechou a janela, queda de internet no caixa etc.
     */
    private void conciliar() {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                int consultadas = 0, baixadas = 0, falhas = 0;
                StringBuilder detalhes = new StringBuilder();
                java.util.Map<Integer, PixConta> contas = new java.util.HashMap<>();
                for (PixRepository.CobrancaRegistro r : repo.pendentes(7)) {
                    PixConta c = contas.computeIfAbsent(r.contaId, id -> {
                        try { return repo.buscarConta(id); } catch (Exception e) { return null; }
                    });
                    if (c == null || !c.usaApi()) continue;
                    consultadas++;
                    try {
                        BradescoPixClient.Cobranca cob = new BradescoPixClient(c).consultarCobranca(r.txid);
                        if (cob.paga()) {
                            if (repo.baixarPago(r.txid, cob.e2eid, cob.valorPago != null ? cob.valorPago : r.valor,
                                    cob.pagador, usuario + " (CONCILIACAO)", cob.json)) {
                                baixadas++;
                                detalhes.append("• ").append(r.txid).append("  ").append(PixConta.reais(r.valor))
                                        .append("  ").append(r.nomeCliente)
                                        .append(r.idVenda == null ? "  (SEM VENDA VINCULADA - conferir)" : "").append('\n');
                            }
                        } else if (cob.removida()) {
                            repo.atualizarStatus(r.txid, "CANCELADA", cob.status, cob.json);
                        }
                    } catch (Exception e) {
                        falhas++;
                    }
                }
                return "Cobranças consultadas no banco: " + consultadas + "\nBaixas de PIX recebido: " + baixadas
                        + "\nFalhas de consulta: " + falhas + (detalhes.length() > 0 ? "\n\n" + detalhes : "");
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    JOptionPane.showMessageDialog(TelaManutencaoPix.this, get(), "Conciliação PIX", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    erro("Falha na conciliação", e);
                }
                consultarCobrancas();
            }
        }.execute();
    }

    private void baixaManualSelecionada() {
        PixRepository.CobrancaRegistro r = selecionada();
        if (r == null) return;
        if ("PAGA".equals(r.status) || "BAIXA_MANUAL".equals(r.status)) {
            JOptionPane.showMessageDialog(this, "Esta cobrança já está baixada.");
            return;
        }
        String obs = JOptionPane.showInputDialog(this, "Confirme no extrato do banco o PIX de " + PixConta.reais(r.valor)
                + ".\nObservação da baixa manual:", "Baixa manual", JOptionPane.WARNING_MESSAGE);
        if (obs == null) return;
        try {
            repo.baixarManual(r.txid, usuario, "MANUAL (MANUTENCAO): " + obs.trim());
            consultarCobrancas();
        } catch (Exception e) {
            erro("Não foi possível dar a baixa", e);
        }
    }

    private void verQrSelecionado() {
        PixRepository.CobrancaRegistro r = selecionada();
        if (r == null || r.emv.isEmpty()) return;
        try {
            JTextArea t = new JTextArea(r.emv, 4, 40);
            t.setLineWrap(true);
            t.setEditable(false);
            JPanel p = new JPanel(new BorderLayout(6, 6));
            p.add(new JLabel(new ImageIcon(PixQrImagem.gerar(r.emv, 260))), BorderLayout.CENTER);
            p.add(new JScrollPane(t), BorderLayout.SOUTH);
            JOptionPane.showMessageDialog(this, p, "TXID " + r.txid + " - " + r.status, JOptionPane.PLAIN_MESSAGE);
        } catch (Exception e) {
            erro("Não foi possível mostrar o QR", e);
        }
    }

    // =====================================================================
    private void erro(String msg, Exception e) {
        JOptionPane.showMessageDialog(this, msg + ":\n" + e.getMessage(), "PIX", JOptionPane.ERROR_MESSAGE);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Usado so para teste isolado da tela. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("Contas PIX");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setContentPane(new TelaManutencaoPix("TESTE"));
            f.setSize(1250, 760);
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }
}
