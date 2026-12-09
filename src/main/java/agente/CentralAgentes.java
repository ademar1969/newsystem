package agente;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.function.Consumer;

/**
 * Central dos Agentes: uma aba com todos os agentes do sistema, a situacao de cada um
 * e os botoes de ligar / desligar / abrir o painel.
 *   - Agente do App de Vendas (celular)
 *   - Agente de Sequencia das Notas (pendentes, buracos, XMLs que faltam)
 *   - Agente de Integracao (vendas + produtos alterados -> servidor MSSQL externo)
 */
public class CentralAgentes extends JFrame {

    private static final long serialVersionUID = 1L;
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color LARANJA = new Color(196, 110, 0);
    private static final Color CINZA = new Color(110, 120, 132);
    private static final Font FONTE = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONTE_B = new Font("Segoe UI", Font.BOLD, 13);

    /** "app" = abre o painel do App de Vendas; "sequencia" = painel da Sequencia; "zip" = ZIP dos XMLs. */
    private final transient Consumer<String> abrir;

    // App de Vendas
    private final JLabel appSit = new JLabel();
    private final JLabel appDet = new JLabel();
    private final JButton appLiga = botao("", VERDE);
    // Sequencia
    private final JLabel seqSit = new JLabel();
    private final JLabel seqDet = new JLabel();
    private final JButton seqLiga = botao("", VERDE);
    private final JButton seqVerificar = botao("Verificar agora", AZUL);
    // Integracao com o servidor externo
    private final JLabel intSit = new JLabel();
    private final JLabel intDet = new JLabel();
    private final JButton intLiga = botao("", VERDE);
    private final JButton intEnviar = botao("Enviar agora", AZUL);
    // 1.12.0: Envio ao Responsavel fiscal (contador)
    private final JLabel ctSit = new JLabel();
    private final JLabel ctDet = new JLabel();
    private final JButton ctLiga = botao("", VERDE);

    private final Timer relogio;

    public CentralAgentes(Consumer<String> abrir) {
        super("Central dos Agentes");
        this.abrir = abrir;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel raiz = new JPanel();
        raiz.setLayout(new BoxLayout(raiz, BoxLayout.Y_AXIS));
        raiz.setBorder(new EmptyBorder(14, 14, 14, 14));

        JLabel titulo = new JLabel("Agentes do sistema");
        titulo.setFont(FONTE_B.deriveFont(18f));
        titulo.setForeground(AZUL);
        titulo.setAlignmentX(LEFT_ALIGNMENT);
        raiz.add(titulo);
        JLabel sub = new JLabel("Rotinas que trabalham sozinhas enquanto o sistema esta aberto. Fechar esta aba NAO desliga os agentes.");
        sub.setFont(FONTE);
        sub.setForeground(CINZA);
        sub.setAlignmentX(LEFT_ALIGNMENT);
        raiz.add(sub);
        raiz.add(Box.createVerticalStrut(12));

        JButton appPainel = botao("Abrir painel", AZUL);
        appPainel.addActionListener(e -> abrir.accept("app"));
        appLiga.addActionListener(e -> ligarApp());
        raiz.add(cartao("App de Vendas (celular)",
                "Cadastro de clientes pelo CNPJ, pre-vendas e NF-e pelo celular Android.",
                appSit, appDet, appLiga, appPainel));
        raiz.add(Box.createVerticalStrut(10));

        JButton seqPainel = botao("Abrir painel", AZUL);
        seqPainel.addActionListener(e -> abrir.accept("sequencia"));
        seqLiga.addActionListener(e -> ligarSequencia());
        seqVerificar.addActionListener(e -> verificarSequencia());
        JButton zip = botao("ZIP dos XMLs", new Color(90, 100, 115));
        zip.addActionListener(e -> abrir.accept("zip"));
        raiz.add(cartao("Sequencia das Notas (NF-e / NFC-e)",
                "Resolve notas PENDENTE / SEM RESPOSTA, mostra numeros pulados e gera os XMLs que faltam.",
                seqSit, seqDet, seqLiga, seqVerificar, seqPainel, zip));
        raiz.add(Box.createVerticalStrut(10));

        JButton intPainel = botao("Abrir painel", AZUL);
        intPainel.addActionListener(e -> abrir.accept("integracao"));
        intLiga.addActionListener(e -> ligarIntegracao());
        intEnviar.addActionListener(e -> enviarIntegracao());
        raiz.add(cartao("Integracao com a nuvem Aplica Digital",
                "Envia as vendas e so o cadastro dos produtos novos ou alterados (preco, custo, unidade, descricao...). Estoque nao.",
                intSit, intDet, intLiga, intEnviar, intPainel));
        raiz.add(Box.createVerticalStrut(10));

        // 1.12.0: Envio ao Responsavel fiscal
        ctLiga.addActionListener(e -> ligarContador());
        JButton ctAgora = botao("Enviar agora", AZUL);
        ctAgora.addActionListener(e -> fiscal.JanelaEnvioContador.enviarAgora(this, usuario(), this::atualizar));
        JButton ctNovo = botao("Enviar novamente", AZUL);
        ctNovo.addActionListener(e -> fiscal.JanelaEnvioContador.enviarNovamente(this, usuario(), this::atualizar));
        JButton ctHist = botao("Histórico", new Color(90, 100, 115));
        ctHist.addActionListener(e -> fiscal.JanelaEnvioContador.mostrarHistorico(this));
        raiz.add(cartao("Envio ao Responsavel fiscal (contador)",
                "No 1o dia util do mes, ao entrar o primeiro usuario: ZIP dos XMLs + relatorios analiticos (emitidas e canceladas) NF-e e NFC-e do mes anterior por e-mail.",
                ctSit, ctDet, ctLiga, ctAgora, ctNovo, ctHist));
        fiscal.EnvioContador.atualizarResumo();
        raiz.add(Box.createVerticalGlue());

        setLayout(new BorderLayout());
        add(new JScrollPane(raiz), BorderLayout.CENTER);
        atualizar();
        relogio = new Timer(3000, e -> atualizar());
        relogio.start();
        setSize(920, 600);
        setLocationRelativeTo(null);
    }

    private JPanel cartao(String nome, String descricao, JLabel sit, JLabel det, JButton... botoes) {
        JPanel c = new JPanel(new BorderLayout(10, 6));
        c.setBackground(Color.WHITE);
        c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)),
                new EmptyBorder(12, 14, 12, 14)));
        c.setAlignmentX(LEFT_ALIGNMENT);
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 150));
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel n = new JLabel(nome);
        n.setFont(FONTE_B.deriveFont(15f));
        txt.add(n);
        JLabel d = new JLabel(descricao);
        d.setFont(FONTE);
        d.setForeground(CINZA);
        txt.add(d);
        txt.add(Box.createVerticalStrut(6));
        sit.setFont(FONTE_B);
        txt.add(sit);
        det.setFont(FONTE);
        txt.add(det);
        c.add(txt, BorderLayout.CENTER);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        b.setOpaque(false);
        for (JButton x : botoes) b.add(x);
        c.add(b, BorderLayout.SOUTH);
        return c;
    }

    private void atualizar() {
        // ---- App de Vendas
        boolean app = AgenteVendas.rodando();
        appSit.setText((app ? "● LIGADO - porta " + AgenteVendas.porta() : "● DESLIGADO")
                + (PonteNuvem.ligada() ? (PonteNuvem.conectada() ? "  + nuvem" : "  + nuvem (sem conexao)") : ""));
        appSit.setForeground(app ? VERDE : CINZA);
        List<String> ends = app ? AgenteVendas.enderecos() : null;
        List<String> hist = AgenteVendas.historico();
        appDet.setText(app ? "Celular: " + String.join("  ou  ", ends) + (hist.isEmpty() ? "" : "   |   Ultimo: " + corta(hist.get(hist.size() - 1)))
                : "Clique em Ligar para os celulares poderem usar o app.");
        appLiga.setText(app ? "Desligar" : "Ligar");
        appLiga.setBackground(app ? VERMELHO : VERDE);

        // ---- Sequencia
        boolean seq = numeracao.AgenteSequencia.ligado();
        numeracao.AgenteSequencia.Relatorio r = numeracao.AgenteSequencia.ultimoRelatorio();
        String sit = seq ? "● LIGADO - verifica a cada " + numeracao.AgenteSequencia.Config.carregar().intervaloMin + " min"
                : "● DESLIGADO";
        Color cor = seq ? VERDE : CINZA;
        String det;
        if (r == null) {
            det = "Ainda nao verificou nesta sessao" + (seq ? " (a primeira verificacao roda 2 min depois de abrir o sistema)." : ".");
        } else {
            int alertas = 0;
            for (numeracao.AgenteSequencia.Problema p : r.problemas) {
                if (numeracao.AgenteSequencia.Problema.AUTORIZADA_SEM_VENDA.equals(p.tipo)
                        || numeracao.AgenteSequencia.Problema.CONFERIR.equals(p.tipo)) alertas++;
            }
            det = "Ultima verificacao " + new SimpleDateFormat("dd/MM HH:mm").format(r.quando) + ": "
                    + (r.problemas.isEmpty() ? "sequencia OK" : r.problemas.size() + " ponto(s) de atencao" + (alertas > 0 ? ", " + alertas + " precisam de voce" : ""))
                    + (r.acoes.isEmpty() ? "" : " | corrigiu: " + r.acoes.size())
                    + (r.xml == null || r.xml.faltando == 0 ? "" : " | XMLs: " + r.xml.gerados + " de " + r.xml.faltando + " gerados");
            if (alertas > 0) { sit += "  -  ATENCAO"; cor = VERMELHO; }
        }
        seqSit.setText(sit);
        seqSit.setForeground(cor);
        seqDet.setText(det);
        seqLiga.setText(seq ? "Desligar" : "Ligar");
        seqLiga.setBackground(seq ? VERMELHO : VERDE);

        // ---- Integracao
        boolean in = integracao.AgenteIntegracao.ligado();
        integracao.AgenteIntegracao.Situacao si = integracao.AgenteIntegracao.ultimaSituacao();
        intSit.setText(in ? "\u25CF LIGADO - envia a cada " + integracao.AgenteIntegracao.Config.carregar().intervaloMin + " min"
                + (si != null && !si.ok ? "  -  ULTIMO ENVIO FALHOU" : "") : "\u25CF DESLIGADO");
        intSit.setForeground(si != null && !si.ok ? VERMELHO : in ? VERDE : CINZA);
        intDet.setText("Ultimo envio: " + (si == null ? "ainda nao enviou nesta sessao." : si.resumo()));
        intLiga.setText(in ? "Desligar" : "Ligar");
        intLiga.setBackground(in ? VERMELHO : VERDE);

        // ---- Envio ao Responsavel fiscal
        fiscal.EnvioContador.Config cc = fiscal.EnvioContador.Config.carregar();
        String dest = cc.email.isEmpty() ? "e-mail do contador da Configuracao de E-mail" : cc.email;
        ctSit.setText(cc.automatico ? "● LIGADO - envia no 1o dia util do mes para " + dest : "● DESLIGADO (so envia pelos botoes)");
        ctSit.setForeground(cc.automatico ? VERDE : CINZA);
        ctDet.setText(fiscal.EnvioContador.ultimoResumo());
        ctLiga.setText(cc.automatico ? "Desligar" : "Ligar");
        ctLiga.setBackground(cc.automatico ? VERMELHO : VERDE);
    }

    private void ligarContador() {
        try {
            boolean ligar = !fiscal.EnvioContador.Config.carregar().automatico;
            fiscal.EnvioContador.definirAutomatico(ligar);
            if (ligar) fiscal.EnvioContador.iniciarAoEntrar(SwingUtilities.getWindowAncestor(this) != null
                    ? SwingUtilities.getWindowAncestor(this) : this);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar: " + ex.getMessage(), "Agentes", JOptionPane.ERROR_MESSAGE);
        }
        atualizar();
    }

    private static String usuario() {
        try {
            String u = visao.AutorizacaoAdmin.usuarioLogado();
            return u == null ? "CENTRAL" : u;
        } catch (Throwable t) {
            return "CENTRAL";
        }
    }

    private void ligarApp() {
        if (AgenteVendas.rodando()) {
            if (JOptionPane.showConfirmDialog(this, "Desligar o agente do App de Vendas? Os celulares param de funcionar.",
                    "Agentes", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            AgenteVendas.parar();
        } else {
            try {
                AgenteVendas.iniciar();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Nao foi possivel ligar o agente:\n" + ex.getMessage()
                        + "\n\nSe a porta estiver em uso, troque no painel do App de Vendas.", "Agentes", JOptionPane.ERROR_MESSAGE);
            }
        }
        atualizar();
    }

    private void ligarSequencia() {
        try {
            numeracao.AgenteSequencia.Config c = numeracao.AgenteSequencia.Config.carregar();
            c.automatico = !numeracao.AgenteSequencia.ligado();
            c.salvar();
            if (c.automatico) numeracao.AgenteSequencia.iniciar(c); else numeracao.AgenteSequencia.parar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar: " + ex.getMessage(), "Agentes", JOptionPane.ERROR_MESSAGE);
        }
        atualizar();
    }

    private void verificarSequencia() {
        seqVerificar.setEnabled(false);
        seqDet.setText("Verificando e consultando a SEFAZ...");
        String u;
        try { u = visao.AutorizacaoAdmin.usuarioLogado(); } catch (Throwable t) { u = null; }
        final String usuario = u == null ? "CENTRAL" : u;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                numeracao.AgenteSequencia.verificar(numeracao.AgenteSequencia.Config.carregar().corrigirSozinho, usuario);
                return null;
            }
            @Override protected void done() {
                seqVerificar.setEnabled(true);
                try { get(); } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(CentralAgentes.this, "Erro na verificacao: " + c.getMessage(), "Agentes",
                            JOptionPane.ERROR_MESSAGE);
                }
                atualizar();
            }
        }.execute();
    }

    private void ligarIntegracao() {
        try {
            integracao.AgenteIntegracao.Config c = integracao.AgenteIntegracao.Config.carregar();
            c.automatico = !integracao.AgenteIntegracao.ligado();
            c.salvar();
            if (c.automatico) integracao.AgenteIntegracao.iniciar(c); else integracao.AgenteIntegracao.parar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Nao foi possivel salvar: " + ex.getMessage(), "Agentes", JOptionPane.ERROR_MESSAGE);
        }
        atualizar();
    }

    private void enviarIntegracao() {
        intEnviar.setEnabled(false);
        intDet.setText("Enviando para o servidor...");
        new SwingWorker<integracao.AgenteIntegracao.Situacao, Void>() {
            @Override protected integracao.AgenteIntegracao.Situacao doInBackground() throws Exception {
                return integracao.AgenteIntegracao.executar(false);
            }
            @Override protected void done() {
                intEnviar.setEnabled(true);
                try {
                    integracao.AgenteIntegracao.Situacao s = get();
                    if (!s.ok) JOptionPane.showMessageDialog(CentralAgentes.this, "O envio falhou:\n" + s.erro, "Agentes",
                            JOptionPane.WARNING_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(CentralAgentes.this, ex.getMessage(), "Agentes", JOptionPane.ERROR_MESSAGE);
                }
                atualizar();
            }
        }.execute();
    }

    private static String corta(String s) { return s.length() > 70 ? s.substring(0, 67) + "..." : s; }

    private static JButton botao(String t, Color cor) {
        JButton b = new JButton(t);
        b.setFont(FONTE_B.deriveFont(12f));
        b.setForeground(Color.WHITE);
        b.setBackground(cor);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setMargin(new Insets(5, 14, 5, 14));
        return b;
    }

    @Override public void dispose() {
        relogio.stop();
        super.dispose();
    }
}
