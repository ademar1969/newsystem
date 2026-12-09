package integracao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.function.Consumer;

/** Painel do Agente de Integracao (filial -> servidor externo MSSQL). */
public class TelaAgenteIntegracao extends JFrame {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);
    private static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONTE_B = new Font("Segoe UI", Font.BOLD, 12);

    private final JLabel lblSit = new JLabel();
    private final JLabel lblServidor = new JLabel();
    private final JLabel lblUltimo = new JLabel(" ");
    private final JCheckBox chkAuto = new JCheckBox("Enviar sozinho a cada");
    private final JSpinner spMin = new JSpinner(new SpinnerNumberModel(10, 2, 1440, 1));
    private final JCheckBox chkVendas = new JCheckBox("Vendas (faturamento)", true);
    private final JButton btnAgora = botao("Enviar agora", VERDE);
    private final JButton btnCompleto = botao("Sincronizacao completa", AZUL);
    private final JButton btnReenviar = botao("Reenviar todos os produtos", new Color(90, 100, 115));
    private final JButton btnTestar = botao("Testar conexao", new Color(90, 100, 115));
    private final JTextArea txtLog = new JTextArea();
    private final transient Consumer<String> ouvinte;
    private final Timer relogio;

    public TelaAgenteIntegracao() {
        super("Agente de Integracao (filial -> servidor externo)");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel topo = new JPanel();
        topo.setLayout(new BoxLayout(topo, BoxLayout.Y_AXIS));
        lblSit.setFont(FONTE_B.deriveFont(15f));
        lblServidor.setFont(FONTE);
        lblUltimo.setFont(FONTE);
        topo.add(lblSit);
        topo.add(lblServidor);
        topo.add(lblUltimo);
        JLabel o = new JLabel("<html><small>Envia as <b>vendas</b> (rotina de faturamento de sempre) e <b>so o cadastro dos produtos novos ou alterados</b> "
                + "(descricao, unidade, preco de venda, preco com margem, custo, margem, NCM, EAN, codigo, grupo, CFOP). "
                + "<b>Usuarios</b>: a matriz envia e as filiais recebem a cada ciclo (senha trocada na matriz vale na filial). "
                + "<b>Clientes</b> (com CPF/CNPJ) vao e voltam entre as lojas; vale a alteracao mais recente; crediario fica em cada loja. "
                + "<b>Estoque NAO e enviado</b>: cada loja tem o seu. 1x por dia envia o cadastro completo.</small></html>");
        topo.add(Box.createVerticalStrut(4));
        topo.add(o);

        JPanel cfg = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        cfg.setBorder(titulo("Configuracao"));
        spMin.setEditor(new JSpinner.NumberEditor(spMin, "#"));
        cfg.add(chkAuto);
        cfg.add(spMin);
        cfg.add(new JLabel("min    Enviar tambem:"));
        cfg.add(chkVendas);
        JButton salvar = new JButton("Salvar configuracao");
        salvar.addActionListener(e -> salvar());
        cfg.add(salvar);

        JPanel acoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        acoes.add(btnAgora);
        acoes.add(btnCompleto);
        acoes.add(btnReenviar);
        acoes.add(btnTestar);

        JPanel norte = new JPanel(new BorderLayout(4, 6));
        norte.add(topo, BorderLayout.NORTH);
        norte.add(cfg, BorderLayout.CENTER);
        norte.add(acoes, BorderLayout.SOUTH);
        add(norte, BorderLayout.NORTH);

        txtLog.setEditable(false);
        txtLog.setFont(new Font("Consolas", Font.PLAIN, 11));
        JScrollPane sp = new JScrollPane(txtLog);
        sp.setBorder(titulo("O que o agente esta fazendo"));
        add(sp, BorderLayout.CENTER);

        btnAgora.addActionListener(e -> executar(false));
        btnCompleto.addActionListener(e -> executar(true));
        btnReenviar.addActionListener(e -> reenviar());
        btnTestar.addActionListener(e -> testar());

        AgenteIntegracao.Config c = AgenteIntegracao.Config.carregar();
        chkAuto.setSelected(c.automatico);
        spMin.setValue(c.intervaloMin);
        chkVendas.setSelected(c.enviarVendas);

        for (String l : AgenteIntegracao.historico()) txtLog.append(l + "\n");
        ouvinte = l -> SwingUtilities.invokeLater(() -> {
            txtLog.append(l + "\n");
            txtLog.setCaretPosition(txtLog.getDocument().getLength());
            atualizar();
        });
        AgenteIntegracao.ouvir(ouvinte);
        atualizar();
        relogio = new Timer(5000, e -> atualizar());
        relogio.start();
        setSize(1000, 560);
        setLocationRelativeTo(null);
    }

    private void atualizar() {
        boolean on = AgenteIntegracao.ligado();
        lblSit.setText(on ? "●  Agente LIGADO - envia a cada " + AgenteIntegracao.Config.carregar().intervaloMin + " min"
                : "●  Agente DESLIGADO (so envia quando voce clicar)");
        lblSit.setForeground(on ? VERDE : LARANJA);
        try {
            ConfigIntegracao.carregar();
            lblServidor.setText("Filial " + ConfigIntegracao.FILIAL + (ConfigIntegracao.FILIAL_NOME.isEmpty() ? "" : " - " + ConfigIntegracao.FILIAL_NOME)
                    + "   ->   " + ConfigIntegracao.descricaoServidor());
        } catch (Throwable t) {
            lblServidor.setText("Configuracao da integracao nao carregada: " + t.getMessage());
        }
        AgenteIntegracao.Situacao s = AgenteIntegracao.ultimaSituacao();
        lblUltimo.setText("Ultimo envio: " + (s == null ? "ainda nao enviou nesta sessao." : s.resumo()));
        lblUltimo.setForeground(s == null ? Color.DARK_GRAY : s.ok ? VERDE : VERMELHO);
    }

    private void executar(boolean completo) {
        habilitar(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        lblUltimo.setText(completo ? "Sincronizacao completa em andamento..." : "Enviando...");
        new SwingWorker<AgenteIntegracao.Situacao, Void>() {
            @Override protected AgenteIntegracao.Situacao doInBackground() throws Exception { return AgenteIntegracao.executar(completo); }
            @Override protected void done() {
                habilitar(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    AgenteIntegracao.Situacao s = get();
                    if (!s.ok) JOptionPane.showMessageDialog(TelaAgenteIntegracao.this, "O envio falhou:\n" + s.erro
                            + "\n\nNada foi marcado como enviado: o agente tenta de novo no proximo ciclo.", "Integracao", JOptionPane.WARNING_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(TelaAgenteIntegracao.this, ex.getMessage(), "Integracao", JOptionPane.ERROR_MESSAGE);
                }
                atualizar();
            }
        }.execute();
    }

    private void reenviar() {
        if (JOptionPane.showConfirmDialog(this, "Reenviar TODOS os produtos desta filial no proximo envio?",
                "Integracao", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            AgenteIntegracao.reenviarTodos();
            executar(true);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Integracao", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void testar() {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return new RepositorioIntegrador().testar(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    JOptionPane.showMessageDialog(TelaAgenteIntegracao.this, get(), "Conexao com o servidor", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(TelaAgenteIntegracao.this, c.getMessage(), "Conexao com o servidor", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void salvar() {
        try {
            AgenteIntegracao.Config c = AgenteIntegracao.Config.carregar();
            c.automatico = chkAuto.isSelected();
            c.intervaloMin = (Integer) spMin.getValue();
            c.enviarVendas = chkVendas.isSelected();
            c.salvar();
            if (c.automatico) AgenteIntegracao.iniciar(c); else AgenteIntegracao.parar();
            atualizar();
            JOptionPane.showMessageDialog(this, "Configuracao salva.", "Integracao", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar: " + ex.getMessage(), "Integracao", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void habilitar(boolean b) {
        btnAgora.setEnabled(b);
        btnCompleto.setEnabled(b);
        btnReenviar.setEnabled(b);
    }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(FONTE_B);
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setMargin(new Insets(5, 12, 5, 12));
        return b;
    }

    private static TitledBorder titulo(String t) {
        return BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), t,
                TitledBorder.LEFT, TitledBorder.TOP, FONTE_B, AZUL);
    }

    @Override public void dispose() {
        relogio.stop();
        AgenteIntegracao.pararDeOuvir(ouvinte);
        super.dispose();
    }
}
