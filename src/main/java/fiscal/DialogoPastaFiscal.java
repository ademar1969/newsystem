package fiscal;

import cadastro.EstiloCadastro;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;

/**
 * 1.9.9: Pasta Fiscal (Utilitários).
 * Define a pasta do servidor (ex.: X:\FISCAL, a unidade mapeada) e a pasta local (C:\FISCAL, quando o servidor
 * não está acessível), mostra a situação e organiza / envia os XMLs:
 *     FISCAL \ CNPJ \ ANO \ MES \ NF-E | NFCE
 */
public final class DialogoPastaFiscal extends JDialog {

    private final JTextField txtServidor = new JTextField(30), txtLocal = new JTextField(30);
    private final JLabel lblSituacao = new JLabel(" ");
    private final JTextArea log = new JTextArea(14, 70);
    private final JButton[] botoes;

    public static void abrir(Component pai) {
        new DialogoPastaFiscal(pai == null ? null : SwingUtilities.getWindowAncestor(pai)).setVisible(true);
    }

    private DialogoPastaFiscal(Window pai) {
        super(pai, "Pasta Fiscal - XML de NF-e e NFC-e no servidor", ModalityType.APPLICATION_MODAL);
        mostrarCaminhos();
        txtServidor.setFont(EstiloCadastro.FONTE_B);
        txtLocal.setFont(EstiloCadastro.FONTE);
        txtServidor.setEditable(false);   // 1.9.9: os caminhos são informados na Configuração do Emitente > Parâmetros
        txtLocal.setEditable(false);

        EstiloCadastro.Form f = new EstiloCadastro.Form();
        f.secao("Onde gravar (Configuração do Emitente > Parâmetros)")
                .campo("Pasta FISCAL no servidor", txtServidor, 3, 1).linha()
                .campo("Sem servidor, gravar em", txtLocal, 3, 1).linha()
                .campo("Situação", lblSituacao, 3, 1).linha();
        JLabel ajuda = new JLabel("<html><span style='color:#6a6d70'>Estrutura: <b>FISCAL \\ CNPJ \\ ANO \\ MÊS \\ NF-E</b> ou <b>NFCE</b>.<br>"
                + "Os caminhos são informados em <b>Configuração Fiscal do Emitente &gt; Parâmetros</b> (\"Pasta FISCAL no servidor\": "
                + "a unidade mapeada da estação ou o caminho de rede). Em branco ou servidor fora: as notas vão para a pasta local "
                + "e são enviadas ao servidor sozinhas quando ele voltar (ou pelo botão abaixo).</span></html>");
        ajuda.setFont(EstiloCadastro.FONTE.deriveFont(12f));

        JButton bSalvar = EstiloCadastro.botaoPrincipal("Testar de novo", this::testar);
        JButton bOrganizar = EstiloCadastro.botaoBarra("Organizar TODAS as notas do sistema", () -> executar(true));
        JButton bEnviar = EstiloCadastro.botaoBarra("Enviar pendentes do C: para o servidor", () -> executar(false));
        JButton bAbrir = EstiloCadastro.botaoBarra("Abrir pasta", this::abrirPasta);
        JButton bFechar = EstiloCadastro.botaoBarra("Fechar", this::dispose);
        botoes = new JButton[]{bSalvar, bOrganizar, bEnviar};
        bOrganizar.setToolTipText("Copia para a pasta fiscal todos os XMLs já emitidos que ainda não estão lá (não apaga nada)");
        bEnviar.setToolTipText("Copia para o servidor o que foi gravado no C: enquanto ele estava fora (a cópia no C: fica)");

        JPanel acoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        acoes.setOpaque(false);
        acoes.add(bSalvar);
        acoes.add(bOrganizar);
        acoes.add(bEnviar);
        acoes.add(bAbrir);

        log.setEditable(false);
        log.setFont(new Font("Consolas", Font.PLAIN, 12));
        JScrollPane sp = new JScrollPane(log);
        sp.setBorder(BorderFactory.createTitledBorder("Andamento"));

        JPanel topo = new JPanel(new BorderLayout(0, 8));
        topo.setBackground(Color.WHITE);
        topo.setBorder(new EmptyBorder(10, 14, 6, 14));
        topo.add(f, BorderLayout.NORTH);
        topo.add(ajuda, BorderLayout.CENTER);
        topo.add(acoes, BorderLayout.SOUTH);

        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        sul.add(bFechar);

        setLayout(new BorderLayout());
        add(topo, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(sul, BorderLayout.SOUTH);
        setSize(900, 600);
        setLocationRelativeTo(pai);
        atualizarSituacao();
    }

    private void atualizarSituacao() {
        boolean ok = XmlMensal.servidorDisponivel();
        int pend = XmlMensal.pendentesLocais();
        lblSituacao.setFont(EstiloCadastro.FONTE_B);
        boolean soLocal = XmlMensal.baseServidor().equalsIgnoreCase(XmlMensal.baseLocal());
        if (ok && soLocal) {
            lblSituacao.setForeground(EstiloCadastro.LARANJA);
            lblSituacao.setText("Gravando só neste computador: " + XmlMensal.baseLocal().replace('/', '\\')
                    + "   (para o servidor, escolha a unidade mapeada na Configuração do Emitente)");
        } else if (ok) {
            lblSituacao.setForeground(EstiloCadastro.VERDE);
            lblSituacao.setText("✔ Servidor acessível: as notas são gravadas em " + XmlMensal.baseServidor().replace('/', '\\')
                    + (pend > 0 ? "   |   " + pend + " arquivo(s) no C: esperando envio" : ""));
        } else if (XmlMensal.baseServidor().isEmpty()) {
            lblSituacao.setForeground(EstiloCadastro.LARANJA);
            lblSituacao.setText("Pasta do servidor não informada: gravando em " + XmlMensal.baseLocal().replace('/', '\\'));
        } else {
            lblSituacao.setForeground(EstiloCadastro.LARANJA);
            lblSituacao.setText("Servidor NÃO acessível (unidade não mapeada ou rede fora): gravando em "
                    + XmlMensal.baseLocal().replace('/', '\\') + (pend > 0 ? "   |   " + pend + " arquivo(s) esperando" : ""));
        }
    }

    private void mostrarCaminhos() {
        String s = XmlMensal.baseServidor();
        txtServidor.setText(s.isEmpty() ? "(não informada - grava só na pasta local)" : s.replace('/', '\\'));
        txtLocal.setText(XmlMensal.baseLocal().replace('/', '\\'));
    }

    /** Relê a Configuração do Emitente (se acabou de mudar) e testa o acesso ao servidor. */
    private void testar() {
        try { ConfigFiscal.recarregar(); } catch (Throwable ignorado) { }
        mostrarCaminhos();
        atualizarSituacao();
        escrever(XmlMensal.servidorDisponivel() ? "Servidor acessível: " + XmlMensal.baseServidor()
                : "Servidor NÃO acessível agora (as notas vão para " + XmlMensal.baseLocal() + ").");
    }

    private void executar(boolean organizarTudo) {
        for (JButton b : botoes) b.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<String, String>() {
            @Override protected String doInBackground() {
                if (organizarTudo) {
                    publish("Organizando todas as notas do sistema (" + ConfigFiscal.PASTA_NFCE + ")...");
                    int[] e = XmlMensal.enviarPendentes(this::publish);
                    if (e != null && e[0] + e[2] > 0) publish("Pendentes do C:: " + e[0] + " enviado(s), " + e[2] + " falha(s).");
                    int[] r = XmlMensal.organizar(0, this::publish);
                    return "Concluído: " + r[0] + " XML(s) copiado(s), " + r[1] + " já estavam na pasta (de " + r[2] + ").";
                }
                publish("Enviando para o servidor o que está em " + XmlMensal.baseLocal() + "...");
                int[] r = XmlMensal.enviarPendentes(this::publish);
                if (r == null) return "Servidor NÃO acessível: confira se a unidade está mapeada e tente de novo.";
                return "Concluído: " + r[0] + " enviado(s), " + r[1] + " já estavam no servidor, " + r[2] + " falha(s).";
            }
            @Override protected void process(java.util.List<String> l) { for (String s : l) escrever(s); }
            @Override protected void done() {
                try { escrever(get()); } catch (Exception ex) { escrever("Erro: " + ex.getMessage()); }
                for (JButton b : botoes) b.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                atualizarSituacao();
            }
        }.execute();
    }

    private void abrirPasta() {
        File d = new File(XmlMensal.baseEmUso());
        try {
            if (!d.exists()) d.mkdirs();
            Desktop.getDesktop().open(d);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível abrir " + d + ":\n" + ex.getMessage());
        }
    }

    private void escrever(String s) {
        log.append(s + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }
}
