package implantacao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.sql.SQLException;
import java.util.List;

/** Confirma e executa a implantacao do banco, mostrando o andamento. */
public class DialogoImplantacao extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);

    private final JTextArea log = new JTextArea(12, 56);
    private final JProgressBar barra = new JProgressBar();
    private final JButton btnFechar = new JButton("Continuar");
    private final JLabel titulo = new JLabel("Criando o banco de dados do NewSystem...");
    private boolean concluido;

    private DialogoImplantacao(Window pai) {
        super(pai, "Implantação do sistema", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(12, 14, 12, 14));
        titulo.setFont(new Font("Segoe UI", Font.BOLD, 15));
        titulo.setForeground(AZUL);
        raiz.add(titulo, BorderLayout.NORTH);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        raiz.add(new JScrollPane(log), BorderLayout.CENTER);
        JPanel sul = new JPanel(new BorderLayout(8, 0));
        barra.setIndeterminate(true);
        sul.add(barra, BorderLayout.CENTER);
        btnFechar.setEnabled(false);
        btnFechar.addActionListener(e -> dispose());
        sul.add(btnFechar, BorderLayout.EAST);
        raiz.add(sul, BorderLayout.SOUTH);
        setContentPane(raiz);
        pack();
        setLocationRelativeTo(pai);
        getRootPane().setDefaultButton(btnFechar);
    }

    private void iniciar() {
        new SwingWorker<Implantacao.Resultado, String>() {
            @Override protected Implantacao.Resultado doInBackground() throws Exception {
                return Implantacao.executar(this::publish);
            }

            @Override protected void process(List<String> msgs) {
                for (String m : msgs) log.append(m + "\n");
                log.setCaretPosition(log.getDocument().getLength());
            }

            @Override protected void done() {
                barra.setIndeterminate(false);
                barra.setValue(100);
                try {
                    Implantacao.Resultado r = get();
                    concluido = true;
                    titulo.setText("Implantação concluída");
                    titulo.setForeground(VERDE);
                    log.append("\nBanco: " + r.banco + "\n");
                    log.append("Tabelas criadas: " + r.tabelasCriadas
                            + (r.tabelasExistentes > 0 ? "   (já existiam: " + r.tabelasExistentes + ")" : "") + "\n");
                    if (!r.dadosIniciais.isEmpty()) {
                        log.append("Dados iniciais:\n");
                        for (String d : r.dadosIniciais) log.append("  - " + d + "\n");
                    }
                    log.append("\nClique em Continuar para entrar. A primeira tela será o cadastro da empresa.\n");
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    titulo.setText("A implantação não foi concluída");
                    titulo.setForeground(VERMELHO);
                    log.append("\nERRO: " + (c instanceof SQLException ? Implantacao.explicarErro((SQLException) c) : c.getMessage()) + "\n");
                    log.append("Nada foi apagado. Corrija o problema e entre de novo com ADMIN / 123456.\n");
                    c.printStackTrace();
                    btnFechar.setText("Fechar");
                }
                log.setCaretPosition(log.getDocument().getLength());
                btnFechar.setEnabled(true);
                btnFechar.requestFocusInWindow();
            }
        }.execute();
    }

    /**
     * Pergunta, executa e mostra o resultado. Devolve true se o banco ficou pronto.
     */
    public static boolean executar(Component pai) {
        Window janela = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        Implantacao.Servidor s = Implantacao.lerServidor();
        int op = JOptionPane.showConfirmDialog(janela,
                "<html><b>Implantação do NewSystem</b><br><br>"
                        + "O banco <b>" + s.banco + "</b> ainda não está preparado neste servidor (" + s.host + ":" + s.porta + ").<br><br>"
                        + "O sistema vai criar todas as tabelas e deixar:<br>"
                        + "&nbsp;• o usuário <b>ADMIN</b> (senha 123456);<br>"
                        + "&nbsp;• o <b>" + Implantacao.PRODUTO_TESTE + "</b> com estoque de 100 unidades;<br>"
                        + "&nbsp;• o cliente 1 = Consumidor Final e a numeração das notas a partir do nº 1.<br><br>"
                        + "Nada que já exista no banco será apagado. Continuar?</html>",
                "Implantação do sistema", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return false;
        DialogoImplantacao d = new DialogoImplantacao(janela);
        d.iniciar();
        d.setVisible(true);
        return d.concluido;
    }
}
