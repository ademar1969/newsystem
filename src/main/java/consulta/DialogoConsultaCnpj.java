package consulta;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.concurrent.ExecutionException;

/**
 * Tela de consulta de CNPJ na Receita: consulta em segundo plano, mostra os dados para o usuario
 * conferir e, se ele confirmar, devolve os dados para a ficha (cliente, fornecedor...) preencher.
 *
 * Uso nas telas:
 * <pre>
 *   DadosCnpj d = DialogoConsultaCnpj.consultar(this, txtCnpj.getText());
 *   if (d != null) { txtNome.setText(d.razaoSocial); ... }
 * </pre>
 */
public class DialogoConsultaCnpj extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final String FONTE = "Segoe UI";
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color CINZA = new Color(84, 98, 116);
    private static final Color BORDA = new Color(214, 221, 230);

    private final JPanel centro = new JPanel(new BorderLayout());
    private final JButton btnPreencher = botao("Preencher a ficha", VERDE);
    private final JButton btnTentar = botaoLeve("Tentar de novo");
    private final JLabel lblRodape = new JLabel(" ");
    private final String cnpj;
    private transient DadosCnpj dados;
    private transient DadosCnpj confirmado;
    private transient SwingWorker<DadosCnpj, Void> tarefa;

    private DialogoConsultaCnpj(Window pai, String cnpj) {
        super(pai, "Consulta CNPJ na Receita Federal", ModalityType.APPLICATION_MODAL);
        this.cnpj = cnpj;

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(12, 14, 10, 14));
        raiz.add(centro, BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout());
        lblRodape.setFont(new Font(FONTE, Font.PLAIN, 11));
        lblRodape.setForeground(CINZA);
        rodape.add(lblRodape, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnCancelar = botaoLeve("Cancelar");
        bts.add(btnTentar);
        bts.add(btnPreencher);
        bts.add(btnCancelar);
        rodape.add(bts, BorderLayout.EAST);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnPreencher.addActionListener(e -> { confirmado = dados; dispose(); });
        btnTentar.addActionListener(e -> consultar());
        btnCancelar.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(btnPreencher);

        setContentPane(raiz);
        setSize(720, 480);
        setLocationRelativeTo(pai);
        consultar();
    }

    private void consultar() {
        btnPreencher.setEnabled(false);
        btnTentar.setVisible(false);
        mostrarMensagem("Consultando o CNPJ " + DadosCnpj.formatarCnpj(cnpj) + " na Receita Federal...", CINZA, true);
        lblRodape.setText(" ");
        tarefa = new SwingWorker<DadosCnpj, Void>() {
            @Override protected DadosCnpj doInBackground() throws Exception { return ConsultaCnpjService.consultar(cnpj); }

            @Override protected void done() {
                if (isCancelled() || !isDisplayable()) return;
                try {
                    dados = get();
                    mostrarDados(dados);
                    btnPreencher.setEnabled(true);
                    btnPreencher.requestFocusInWindow();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable c = ex.getCause() == null ? ex : ex.getCause();
                    boolean naoAchou = c instanceof ConsultaCnpjService.CnpjNaoEncontradoException;
                    mostrarMensagem(c.getMessage(), VERMELHO, false);
                    btnTentar.setVisible(!naoAchou);
                }
            }
        };
        tarefa.execute();
    }

    private void mostrarMensagem(String msg, Color cor, boolean carregando) {
        centro.removeAll();
        JPanel p = new JPanel(new GridBagLayout());
        JPanel caixa = new JPanel(new BorderLayout(0, 10));
        JLabel l = new JLabel("<html><div style='width:520px;text-align:center'>"
                + esc(msg).replace("\n", "<br>") + "</div></html>", SwingConstants.CENTER);
        l.setFont(new Font(FONTE, carregando ? Font.PLAIN : Font.BOLD, 13));
        l.setForeground(cor);
        caixa.add(l, BorderLayout.CENTER);
        if (carregando) {
            JProgressBar barra = new JProgressBar();
            barra.setIndeterminate(true);
            caixa.add(barra, BorderLayout.SOUTH);
        }
        p.add(caixa);
        centro.add(p, BorderLayout.CENTER);
        centro.revalidate();
        centro.repaint();
    }

    private void mostrarDados(DadosCnpj d) {
        centro.removeAll();

        JPanel topo = new JPanel(new BorderLayout(8, 2));
        JLabel nome = new JLabel("<html>" + esc(d.razaoSocial) + "</html>");
        nome.setFont(new Font(FONTE, Font.BOLD, 16));
        nome.setForeground(AZUL);
        topo.add(nome, BorderLayout.CENTER);
        JLabel sit = new JLabel(" " + (d.situacao.isEmpty() ? "SITUAÇÃO NÃO INFORMADA" : d.situacao) + " ");
        sit.setOpaque(true);
        sit.setFont(new Font(FONTE, Font.BOLD, 12));
        sit.setForeground(Color.WHITE);
        sit.setBackground(d.ativa() ? VERDE : VERMELHO);
        sit.setBorder(new EmptyBorder(3, 6, 3, 6));
        topo.add(sit, BorderLayout.EAST);
        JLabel sub = new JLabel("CNPJ " + d.cnpjFormatado() + (d.nomeFantasia.isEmpty() ? "" : "  •  " + d.nomeFantasia));
        sub.setFont(new Font(FONTE, Font.PLAIN, 12));
        sub.setForeground(CINZA);
        topo.add(sub, BorderLayout.SOUTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(8, 0, 0, 0));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 2, 3, 8);
        g.anchor = GridBagConstraints.NORTHWEST;
        int[] y = {0};
        linha(form, g, y, "Endereço", juntar(", ", d.enderecoComNumero(), d.complemento));
        linha(form, g, y, "Bairro", d.bairro);
        linha(form, g, y, "Cidade / UF", juntar(" / ", d.cidade, d.uf) + (d.codigoIbge.isEmpty() ? "" : "   (IBGE " + d.codigoIbge + ")"));
        linha(form, g, y, "CEP", d.cepFormatado());
        linha(form, g, y, "Telefone", juntar("   ", d.telefone, d.telefone2));
        linha(form, g, y, "E-mail", d.email);
        linha(form, g, y, "Insc. Estadual", d.inscricaoEstadual.isEmpty() ? "(não informada pela fonte — confira no Sintegra)" : d.inscricaoEstadual);
        linha(form, g, y, "Regime", d.descricaoRegime());
        linha(form, g, y, "Atividade", d.atividadePrincipal);
        linha(form, g, y, "Natureza / porte", juntar("  •  ", d.naturezaJuridica, d.porte));
        linha(form, g, y, "Abertura", d.dataAbertura);
        if (!d.ativa()) linha(form, g, y, "Situação", juntar(" — ", d.situacao + (d.dataSituacao.isEmpty() ? "" : " desde " + d.dataSituacao), d.motivoSituacao));
        if (!d.socios.isEmpty()) linha(form, g, y, "Sócios", String.join("; ", d.socios.subList(0, Math.min(5, d.socios.size())))
                + (d.socios.size() > 5 ? " (+" + (d.socios.size() - 5) + ")" : ""));
        g.gridy = y[0]; g.weighty = 1; g.gridx = 0;
        form.add(Box.createVerticalStrut(1), g);

        JPanel cont = new JPanel(new BorderLayout(0, 6));
        cont.add(topo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(form, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDA));
        cont.add(sp, BorderLayout.CENTER);
        if (!d.ativa()) {
            JLabel aviso = new JLabel("<html><b>Atenção:</b> este CNPJ não está ATIVO na Receita. Não é possível emitir NF-e para ele "
                    + "enquanto a situação não for regularizada.</html>");
            aviso.setForeground(VERMELHO);
            aviso.setFont(new Font(FONTE, Font.PLAIN, 12));
            cont.add(aviso, BorderLayout.SOUTH);
        }
        centro.add(cont, BorderLayout.CENTER);
        lblRodape.setText("Fonte: " + d.fonte + " (dados abertos da Receita Federal). Confira antes de gravar.");
        centro.revalidate();
        centro.repaint();
    }

    private static void linha(JPanel p, GridBagConstraints g, int[] y, String rotulo, String valor) {
        if (valor == null || valor.trim().isEmpty()) return;
        JLabel r = new JLabel(rotulo + ":");
        r.setFont(new Font(FONTE, Font.PLAIN, 12));
        r.setForeground(CINZA);
        JLabel v = new JLabel("<html><div style='width:420px'>" + esc(valor) + "</div></html>");
        v.setFont(new Font(FONTE, Font.PLAIN, 13));
        g.gridy = y[0]++;
        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(r, g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(v, g);
    }

    private static String juntar(String sep, String... partes) {
        StringBuilder sb = new StringBuilder();
        for (String s : partes) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(s.trim());
        }
        return sb.toString();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JButton botao(String texto, Color cor) {
        JButton b = new JButton(texto);
        b.setFont(new Font(FONTE, Font.BOLD, 12));
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(8, 14, 8, 14));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JButton botaoLeve(String texto) {
        JButton b = new JButton(texto);
        b.setFont(new Font(FONTE, Font.PLAIN, 12));
        b.setFocusPainted(false);
        return b;
    }

    @Override public void dispose() {
        if (tarefa != null && !tarefa.isDone()) tarefa.cancel(true);
        super.dispose();
    }

    // ------------------------------------------------------------------ uso pelas telas

    /**
     * Consulta o CNPJ e mostra os dados. Devolve os dados se o usuario clicar em "Preencher a ficha",
     * ou null se cancelar / o documento nao for um CNPJ valido (o aviso ja e mostrado).
     */
    public static DadosCnpj consultar(Component pai, String documento) {
        Window janela = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        String d = ConsultaCnpjService.digitos(documento);
        if (d.length() == 11) {
            JOptionPane.showMessageDialog(janela, "A consulta na Receita é só para CNPJ (empresas).\n"
                    + "Para CPF a Receita não disponibiliza os dados cadastrais: preencha a ficha manualmente.",
                    "Consulta CNPJ", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        if (d.length() != 14) {
            JOptionPane.showMessageDialog(janela, "Digite o CNPJ (14 números) antes de consultar.", "Consulta CNPJ",
                    JOptionPane.WARNING_MESSAGE);
            return null;
        }
        if (!ConsultaCnpjService.cnpjValido(d)) {
            JOptionPane.showMessageDialog(janela, "CNPJ inválido: " + DadosCnpj.formatarCnpj(d)
                    + "\nConfira os números digitados.", "Consulta CNPJ", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        DialogoConsultaCnpj dlg = new DialogoConsultaCnpj(janela, d);
        dlg.setVisible(true);
        return dlg.confirmado;
    }

    /** Botao padrao "Consultar CNPJ na Receita" (cada tela pode estilizar do seu jeito). */
    public static JButton criarBotao() {
        JButton b = new JButton("Consultar Receita");
        b.setToolTipText("Busca os dados do CNPJ na Receita Federal e preenche a ficha");
        b.setFocusable(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** true se o texto e um CNPJ completo e valido (para disparar a consulta automatica). */
    public static boolean isCnpjCompleto(String documento) {
        String d = ConsultaCnpjService.digitos(documento);
        return d.length() == 14 && ConsultaCnpjService.cnpjValido(d);
    }
}
