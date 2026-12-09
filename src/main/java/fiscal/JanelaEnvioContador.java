package fiscal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalDate;
import java.util.List;

/**
 * 1.12.0 - Janela do agente de envio ao Responsavel fiscal: mostra o andamento, a contagem dos arquivos
 * enviados e a hora, e fecha sozinha 15 s depois de enviar (com erro ela fica aberta).
 * Tambem tem a escolha do mes ("Enviar agora" / "Enviar novamente") e o historico.
 */
public class JanelaEnvioContador extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);

    private final JLabel status = new JLabel("Iniciando...");
    private final JTextArea log = new JTextArea(9, 46);
    private final JButton fechar = new JButton("Fechar");

    private JanelaEnvioContador(Window dono, int anoMes) {
        super(dono, "Agente: envio ao Responsável fiscal - " + EnvioContador.mesTxt(anoMes), ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(new EmptyBorder(10, 12, 10, 12));
        status.setFont(new Font("Segoe UI", Font.BOLD, 13));
        status.setForeground(AZUL);
        raiz.add(status, BorderLayout.NORTH);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        raiz.add(new JScrollPane(log), BorderLayout.CENTER);
        fechar.addActionListener(e -> dispose());
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        b.add(fechar);
        raiz.add(b, BorderLayout.SOUTH);
        setContentPane(raiz);
        pack();
        // canto inferior direito da tela
        Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setLocation(tela.x + tela.width - getWidth() - 16, tela.y + tela.height - getHeight() - 16);
    }

    private void escrever(String s) {
        SwingUtilities.invokeLater(() -> {
            log.append(s + "\n");
            log.setCaretPosition(log.getDocument().getLength());
            status.setText(s.length() > 90 ? s.substring(0, 87) + "..." : s);
        });
    }

    private void terminar(EnvioContador.Resultado r) {
        SwingUtilities.invokeLater(() -> {
            if (r.ok) {
                status.setText("✔ " + r.xmls + " XML(s) + 2 relatório(s) enviados às "
                        + new java.text.SimpleDateFormat("HH:mm").format(r.quando));
                status.setForeground(VERDE);
                fechar.setText("Fechar (fecha sozinha em 15 s)");
                Timer t = new Timer(15_000, e -> dispose());
                t.setRepeats(false);
                t.start();
            } else if ("IGNORADO".equals(r.situacao)) {
                status.setText(r.mensagem);
                status.setForeground(LARANJA);
            } else {
                status.setText("✖ Não enviado - veja o motivo abaixo");
                status.setForeground(VERMELHO);
            }
        });
    }

    /**
     * Abre a janelinha e envia (bloqueia a thread que chamou ate terminar; nunca chame no EDT).
     * @param automatico true = chamado pelo agente (se o mes ja foi enviado / outro PC esta enviando, nem abre a janela)
     */
    public static EnvioContador.Resultado executar(Window dono, int anoMes, String tipo, boolean forcar, String usuario,
                                                   boolean automatico) {
        JanelaEnvioContador[] j = new JanelaEnvioContador[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                j[0] = new JanelaEnvioContador(dono, anoMes);
                j[0].setVisible(true);
            });
        } catch (Exception e) {
            return EnvioContador.enviar(anoMes, tipo, forcar, usuario, null);
        }
        j[0].escrever((automatico ? "Envio automático" : "Envio") + " de " + EnvioContador.mesTxt(anoMes)
                + " pelo computador " + EnvioContador.computador() + ".");
        EnvioContador.Resultado r = EnvioContador.enviar(anoMes, tipo, forcar, usuario, j[0]::escrever);
        if (automatico && "IGNORADO".equals(r.situacao)) {
            SwingUtilities.invokeLater(j[0]::dispose);   // outro computador ja cuidou disso
        } else {
            j[0].terminar(r);
        }
        return r;
    }

    // =====================================================================
    // ENVIAR AGORA / ENVIAR NOVAMENTE / HISTORICO (Central dos Agentes)
    // =====================================================================

    /** "Enviar agora": escolhe qualquer mes (padrao: o anterior) e envia em segundo plano. */
    public static void enviarAgora(Component pai, String usuario, Runnable depois) {
        DefaultComboBoxModel<String> m = new DefaultComboBoxModel<>();
        LocalDate d = LocalDate.now();
        for (int i = 0; i < 24; i++) m.addElement(EnvioContador.mesTxt(EnvioContador.anoMes(d.minusMonths(i))));
        JComboBox<String> cb = new JComboBox<>(m);
        cb.setSelectedIndex(1);
        if (JOptionPane.showConfirmDialog(pai, new Object[]{"Mês de referência (mês de emissão das notas):", cb,
                        "Destinatário: " + destinoTxt()},
                "Enviar agora ao Responsável fiscal", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        int anoMes = EnvioContador.anoMes(d.minusMonths(cb.getSelectedIndex()));
        String[] s = EnvioContador.situacao(anoMes);
        boolean forcar = false;
        if ("ENVIADO".equals(s[0])) {
            if (JOptionPane.showConfirmDialog(pai, EnvioContador.mesTxt(anoMes) + " já foi " + s[1] + ".\n\nEnviar de novo?",
                    "Enviar agora", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            forcar = true;
        }
        rodar(pai, anoMes, forcar ? "REENVIO" : "MANUAL", forcar, usuario, depois);
    }

    /** "Enviar novamente": escolhe um mes ja enviado e reenvia. */
    public static void enviarNovamente(Component pai, String usuario, Runnable depois) {
        List<Integer> meses;
        try {
            meses = EnvioContador.mesesEnviados();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Não foi possível consultar o banco: " + e.getMessage(), "Enviar novamente",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (meses.isEmpty()) {
            JOptionPane.showMessageDialog(pai, "Nenhum mês foi enviado ainda. Use \"Enviar agora\".", "Enviar novamente",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DefaultComboBoxModel<String> m = new DefaultComboBoxModel<>();
        for (int am : meses) m.addElement(EnvioContador.mesTxt(am));
        JComboBox<String> cb = new JComboBox<>(m);
        JLabel info = new JLabel(EnvioContador.situacao(meses.get(0))[1]);
        cb.addActionListener(e -> info.setText(EnvioContador.situacao(meses.get(cb.getSelectedIndex()))[1]));
        if (JOptionPane.showConfirmDialog(pai, new Object[]{"Mês já enviado:", cb, info, " ", "Destinatário agora: " + destinoTxt()},
                "Enviar novamente ao Responsável fiscal", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        rodar(pai, meses.get(cb.getSelectedIndex()), "REENVIO", true, usuario, depois);
    }

    private static String destinoTxt() {
        String d = EnvioContador.Config.carregar().destinatario();
        return d.isEmpty() ? "(NÃO CONFIGURADO - Configuração Fiscal do Emitente > aba Responsável fiscal)" : d;
    }

    private static void rodar(Component pai, int anoMes, String tipo, boolean forcar, String usuario, Runnable depois) {
        Window w = pai == null ? null : SwingUtilities.getWindowAncestor(pai);
        if (pai instanceof Window) w = (Window) pai;
        final Window dono = w;
        new Thread(() -> {
            executar(dono, anoMes, tipo, forcar, usuario, false);
            if (depois != null) SwingUtilities.invokeLater(depois);
        }, "envio-contador-manual").start();
    }

    /** Historico dos envios (todos os computadores). */
    public static void mostrarHistorico(Component pai) {
        List<Object[]> l;
        try {
            l = EnvioContador.listarHistorico(500);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Não foi possível consultar o banco: " + e.getMessage(), "Histórico",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        String[] cols = {"Data e hora", "Mês", "Tipo", "Quem enviou", "Computador", "Destinatário", "Arquivos", "E-mails", "Situação", "Detalhe"};
        DefaultTableModel mod = new DefaultTableModel(cols, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        for (Object[] o : l) mod.addRow(o);
        JTable t = new JTable(mod);
        t.setAutoCreateRowSorter(true);
        int[] larg = {110, 60, 80, 90, 100, 180, 60, 55, 85, 360};
        for (int i = 0; i < larg.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(larg[i]);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(1000, 380));
        JOptionPane.showMessageDialog(pai, sp, "Histórico de envios ao Responsável fiscal", JOptionPane.PLAIN_MESSAGE);
    }
}
