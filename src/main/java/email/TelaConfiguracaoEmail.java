package email;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * ============================================================================
 *  CONFIGURACAO DE E-MAIL (modulo) - Cadastros > Configuracao de E-mail [Admin]
 * ============================================================================
 *  Aba Servidor: provedor (preenche servidor/porta/seguranca), usuario, senha de app, remetente,
 *                responder para, copia oculta, e-mail do contador e assinatura. Botao "Testar envio".
 *  Aba Mensagens padrao: assunto e texto por tipo de documento, com {cliente} {numero} {documento}
 *                {empresa} {data}.
 *  Aba Historico: ultimos e-mails enviados (ou com erro).
 * ============================================================================
 */
public class TelaConfiguracaoEmail extends JDialog {

    private final String usuario;
    private final JComboBox<String> cbProvedor = new JComboBox<>();
    private final JTextField txtServidor = new JTextField(28);
    private final JTextField txtPorta = new JTextField(6);
    private final JComboBox<String> cbSeguranca = new JComboBox<>(new String[]{"STARTTLS", "SSL", "NENHUMA"});
    private final JTextField txtUsuario = new JTextField(28);
    private final JPasswordField txtSenha = new JPasswordField(28);
    private final JTextField txtNome = new JTextField(28);
    private final JTextField txtRemetente = new JTextField(28);
    private final JTextField txtResponder = new JTextField(28);
    private final JTextField txtOculta = new JTextField(28);
    private final JTextField txtContador = new JTextField(28);
    private final JTextArea txtAssinatura = new JTextArea(4, 40);

    private final JComboBox<ConfigEmail.Tipo> cbTipo = new JComboBox<>(ConfigEmail.Tipo.values());
    private final JTextField txtAssuntoModelo = new JTextField(40);
    private final JTextArea txtMensagemModelo = new JTextArea(10, 50);
    private final Map<ConfigEmail.Tipo, String[]> modelos = new EnumMap<>(ConfigEmail.Tipo.class);
    private ConfigEmail.Tipo tipoAtual;

    private final DefaultTableModel mHist = new DefaultTableModel(
            new Object[]{"Data", "Usuário", "Documento", "Para", "Assunto", "Anexos", "Situação", "Erro"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    public static void abrir(Component pai, String usuario) {
        new TelaConfiguracaoEmail(EnvioEmail.janela(pai), usuario).setVisible(true);
    }

    public TelaConfiguracaoEmail(Window dono, String usuario) {
        super(dono, "Configuração de E-mail (envio de documentos)", ModalityType.APPLICATION_MODAL);
        this.usuario = usuario == null ? "SISTEMA" : usuario;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Servidor de e-mail", abaServidor());
        abas.addTab("Mensagens padrão", abaModelos());
        abas.addTab("Histórico de envios", abaHistorico());
        abas.addChangeListener(e -> { if (abas.getSelectedIndex() == 2) carregarHistorico(); });

        JButton bTestar = new JButton("Testar envio...");
        JButton bSalvar = new JButton("Salvar");
        JButton bFechar = new JButton("Fechar");
        bTestar.addActionListener(e -> testar());
        bSalvar.addActionListener(e -> { if (salvar()) JOptionPane.showMessageDialog(this, "Configuração de e-mail salva.\nVale para todos os computadores.", "E-mail", JOptionPane.INFORMATION_MESSAGE); });
        bFechar.addActionListener(e -> dispose());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bts.add(bTestar);
        bts.add(bSalvar);
        bts.add(bFechar);

        JLabel aviso = new JLabel("<html>Um e-mail para o sistema todo (gravado no banco). <b>Gmail / Outlook:</b> use uma <b>senha de app</b> "
                + "(a senha normal da conta é recusada). Os documentos são enviados pelo botão <b>✉ Enviar por e-mail</b> de cada tela.</html>");
        aviso.setBorder(new EmptyBorder(8, 10, 2, 10));
        JPanel raiz = new JPanel(new BorderLayout(4, 4));
        raiz.add(aviso, BorderLayout.NORTH);
        raiz.add(abas, BorderLayout.CENTER);
        raiz.add(bts, BorderLayout.SOUTH);
        setContentPane(raiz);
        carregar();
        pack();
        setSize(new Dimension(Math.min(Math.max(getWidth(), 740), 900), getHeight()));
        setMinimumSize(new Dimension(720, getHeight()));
        setLocationRelativeTo(dono);
    }

    // =====================================================================
    private JComponent abaServidor() {
        for (String[] p : ConfigEmail.PROVEDORES) cbProvedor.addItem(p[0]);
        cbProvedor.setSelectedIndex(-1);
        cbProvedor.addActionListener(e -> {
            int i = cbProvedor.getSelectedIndex();
            if (i < 0) return;
            String[] p = ConfigEmail.PROVEDORES[i];
            if (!p[1].isEmpty()) txtServidor.setText(p[1]);
            txtPorta.setText(p[2]);
            cbSeguranca.setSelectedItem(p[3]);
        });
        JCheckBox chkMostrar = new JCheckBox("mostrar");
        char eco = txtSenha.getEchoChar();
        chkMostrar.addActionListener(e -> txtSenha.setEchoChar(chkMostrar.isSelected() ? (char) 0 : eco));
        JPanel senha = new JPanel(new BorderLayout(4, 0));
        senha.add(txtSenha, BorderLayout.CENTER);
        senha.add(chkMostrar, BorderLayout.EAST);
        JPanel porta = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        porta.add(txtPorta);
        porta.add(Box.createHorizontalStrut(12));
        porta.add(new JLabel("Segurança: "));
        porta.add(cbSeguranca);
        txtAssinatura.setLineWrap(true);
        txtAssinatura.setWrapStyleWord(true);

        Object[][] linhas = {
                {"Provedor", cbProvedor},
                {"Servidor SMTP *", txtServidor},
                {"Porta *", porta},
                {"Usuário (e-mail da conta) *", txtUsuario},
                {"Senha (senha de app) *", senha},
                {"Nome do remetente", txtNome},
                {"E-mail do remetente (vazio = usuário)", txtRemetente},
                {"Responder para (opcional)", txtResponder},
                {"Cópia oculta de todos (opcional)", txtOculta},
                {"E-mail do contador (relatórios)", txtContador},
                {"Assinatura (vai no fim de todos)", rolagem(txtAssinatura, 80)},
        };
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(8, 8, 8, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int y = 0;
        for (Object[] l : linhas) {
            c.gridx = 0; c.gridy = y; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            p.add(new JLabel(l[0] + ":"), c);
            c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
            p.add((Component) l[1], c);
            y++;
        }
        return p;
    }

    private static JScrollPane rolagem(JTextArea t, int altura) {
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(300, altura));
        sp.setMinimumSize(new Dimension(200, altura));
        return sp;
    }

    private JComponent abaModelos() {
        txtMensagemModelo.setLineWrap(true);
        txtMensagemModelo.setWrapStyleWord(true);
        cbTipo.addActionListener(e -> trocarTipo());
        JButton bPadrao = new JButton("Restaurar texto padrão");
        bPadrao.addActionListener(e -> {
            ConfigEmail.Tipo t = (ConfigEmail.Tipo) cbTipo.getSelectedItem();
            String[] m = ConfigEmail.modeloPadrao(t);
            txtAssuntoModelo.setText(m[0]);
            txtMensagemModelo.setText(m[1]);
        });
        JPanel topo = new JPanel(new FlowLayout(FlowLayout.LEFT));
        topo.add(new JLabel("Documento:"));
        topo.add(cbTipo);
        topo.add(bPadrao);
        JPanel campos = new JPanel(new BorderLayout(4, 4));
        JPanel a = new JPanel(new BorderLayout(4, 0));
        a.add(new JLabel("Assunto: "), BorderLayout.WEST);
        a.add(txtAssuntoModelo, BorderLayout.CENTER);
        campos.add(a, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(txtMensagemModelo);
        sp.setBorder(new TitledBorder("Mensagem"));
        campos.add(sp, BorderLayout.CENTER);
        JLabel dica = new JLabel("<html>Campos automáticos: <b>{cliente}</b> nome do cliente &nbsp; <b>{numero}</b> número do documento &nbsp; "
                + "<b>{documento}</b> descrição &nbsp; <b>{empresa}</b> nome da empresa &nbsp; <b>{data}</b> data de hoje. "
                + "O texto pode ser alterado na hora de enviar.</html>");
        campos.add(dica, BorderLayout.SOUTH);
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(new EmptyBorder(6, 8, 6, 8));
        p.add(topo, BorderLayout.NORTH);
        p.add(campos, BorderLayout.CENTER);
        return p;
    }

    private JComponent abaHistorico() {
        JTable t = new JTable(mHist);
        t.setRowHeight(22);
        int[] l = {110, 80, 150, 180, 200, 200, 70, 250};
        for (int i = 0; i < l.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(l[i]);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(700, 300));
        return sp;
    }

    // =====================================================================
    private void carregar() {
        ConfigEmail cfg;
        try {
            cfg = ConfigEmail.carregar();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível ler a configuração: " + e.getMessage(), "E-mail", JOptionPane.ERROR_MESSAGE);
            cfg = new ConfigEmail();
        }
        txtServidor.setText(cfg.servidor);
        txtPorta.setText(String.valueOf(cfg.porta));
        cbSeguranca.setSelectedItem(cfg.seguranca);
        txtUsuario.setText(cfg.usuario);
        txtSenha.setText(cfg.senha);
        txtNome.setText(cfg.nomeRemetente);
        txtRemetente.setText(cfg.emailRemetente);
        txtResponder.setText(cfg.responderPara);
        txtOculta.setText(cfg.copiaOculta);
        txtContador.setText(cfg.emailContador);
        txtAssinatura.setText(cfg.assinatura);
        for (int i = 0; i < ConfigEmail.PROVEDORES.length; i++) {
            if (!cfg.servidor.isEmpty() && ConfigEmail.PROVEDORES[i][1].equalsIgnoreCase(cfg.servidor)) {
                ActionListenerSilencioso.semAcao(cbProvedor, i);
            }
        }
        if (cfg.servidor.isEmpty() && txtNome.getText().isEmpty()) {
            try {
                fiscal.ConfigFiscal.carregar();
                txtNome.setText(fiscal.ConfigFiscal.NOME_EMITENTE);
            } catch (Throwable ignorado) { }
        }
        for (ConfigEmail.Tipo t : ConfigEmail.Tipo.values()) modelos.put(t, cfg.modelo(t).clone());
        tipoAtual = null;
        cbTipo.setSelectedIndex(0);
        trocarTipo();
    }

    private void trocarTipo() {
        if (tipoAtual != null) modelos.put(tipoAtual, new String[]{txtAssuntoModelo.getText(), txtMensagemModelo.getText()});
        tipoAtual = (ConfigEmail.Tipo) cbTipo.getSelectedItem();
        String[] m = modelos.get(tipoAtual);
        txtAssuntoModelo.setText(m == null ? "" : m[0]);
        txtMensagemModelo.setText(m == null ? "" : m[1]);
        txtMensagemModelo.setCaretPosition(0);
    }

    private ConfigEmail lerTela() throws Exception {
        ConfigEmail cfg = new ConfigEmail();
        cfg.servidor = txtServidor.getText().trim();
        try {
            cfg.porta = Integer.parseInt(txtPorta.getText().trim());
        } catch (NumberFormatException e) {
            throw new Exception("Porta inválida (ex.: 587 ou 465).");
        }
        cfg.seguranca = String.valueOf(cbSeguranca.getSelectedItem());
        // 465 = SSL, 587 = STARTTLS: corrige a combinacao trocada na propria tela
        if (cfg.porta == 587 && "SSL".equals(cfg.seguranca)) { cfg.seguranca = "STARTTLS"; cbSeguranca.setSelectedItem("STARTTLS"); }
        if (cfg.porta == 465 && "STARTTLS".equals(cfg.seguranca)) { cfg.seguranca = "SSL"; cbSeguranca.setSelectedItem("SSL"); }
        cfg.usuario = txtUsuario.getText().trim();
        cfg.senha = new String(txtSenha.getPassword());
        cfg.nomeRemetente = txtNome.getText().trim();
        cfg.emailRemetente = txtRemetente.getText().trim();
        cfg.responderPara = txtResponder.getText().trim();
        cfg.copiaOculta = txtOculta.getText().trim();
        cfg.emailContador = txtContador.getText().trim();
        cfg.assinatura = txtAssinatura.getText();
        if (tipoAtual != null) modelos.put(tipoAtual, new String[]{txtAssuntoModelo.getText(), txtMensagemModelo.getText()});
        cfg.modelos.putAll(modelos);
        for (String e : new String[]{cfg.usuario, cfg.emailRemetente, cfg.responderPara}) {
            if (!e.isEmpty() && !ServicoEmail.emailValido(e)) throw new Exception("E-mail inválido: " + e);
        }
        for (String e : ServicoEmail.enderecos(cfg.copiaOculta + ";" + cfg.emailContador)) {
            if (!ServicoEmail.emailValido(e)) throw new Exception("E-mail inválido: " + e);
        }
        return cfg;
    }

    private boolean salvar() {
        try {
            ConfigEmail cfg = lerTela();
            if (cfg.servidor.isEmpty() || cfg.usuario.isEmpty() || cfg.senha.isEmpty()) {
                int op = JOptionPane.showConfirmDialog(this, "Servidor, usuário e senha são obrigatórios para enviar e-mails.\nSalvar assim mesmo?",
                        "E-mail", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (op != JOptionPane.YES_OPTION) return false;
            }
            cfg.salvar(usuario);
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar: " + e.getMessage(), "E-mail", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void testar() {
        ConfigEmail cfg;
        try {
            cfg = lerTela();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "E-mail", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String para = JOptionPane.showInputDialog(this, "Enviar um e-mail de teste para:", cfg.usuario);
        if (para == null || para.trim().isEmpty()) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                ServicoEmail.enviar(cfg, para.trim(), "", "Teste de e-mail - NewSystem",
                        "Este é um e-mail de teste enviado pela Configuração de E-mail do sistema.\nSe você recebeu, está tudo certo.",
                        Collections.emptyList());
                return null;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    get();
                    ConfigEmail.registrar(usuario, ConfigEmail.Tipo.OUTRO, "Teste de configuração", "", para.trim(), "Teste", "", true, null);
                    int op = JOptionPane.showConfirmDialog(TelaConfiguracaoEmail.this, "E-mail de teste enviado para " + para.trim()
                            + ".\nSalvar esta configuração agora?", "Teste OK", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
                    if (op == JOptionPane.YES_OPTION && salvar()) {
                        JOptionPane.showMessageDialog(TelaConfiguracaoEmail.this, "Configuração salva.", "E-mail", JOptionPane.INFORMATION_MESSAGE);
                    }
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(TelaConfiguracaoEmail.this, ServicoEmail.explicar(c), "Teste falhou", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void carregarHistorico() {
        mHist.setRowCount(0);
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        try (Connection c = util.Conexao.getConexao()) {
            ConfigEmail.garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT DATA, USUARIO, DOCUMENTO, PARA, ASSUNTO, ANEXOS, SITUACAO, ERRO "
                    + "FROM email_enviado ORDER BY DATA DESC LIMIT 300");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mHist.addRow(new Object[]{util.DataBanco.ler(rs, 1) == null ? "" : f.format(util.DataBanco.ler(rs, 1)), rs.getString(2),
                            rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)});
                }
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Histórico indisponível: " + e.getMessage(), "E-mail", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Seleciona o provedor na lista sem disparar o preenchimento automatico. */
    private static final class ActionListenerSilencioso {
        static void semAcao(JComboBox<String> cb, int indice) {
            java.awt.event.ActionListener[] ls = cb.getActionListeners();
            for (java.awt.event.ActionListener l : ls) cb.removeActionListener(l);
            cb.setSelectedIndex(indice);
            for (java.awt.event.ActionListener l : ls) cb.addActionListener(l);
        }
    }
}
