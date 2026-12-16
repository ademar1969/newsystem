package fiscal;

import fiscal.sefaz.SefazNfeClient;

import javax.swing.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Ferramentas da emissao direta na SEFAZ: status do servico, consulta pela chave,
 * cancelamento (evento 110111) e inutilizacao de numeracao.
 * Os XMLs de cancelamento/inutilizacao ficam em PASTA_NFCE/CNPJ/xml (guardar por 5 anos).
 */
public class TelaFerramentasSefaz extends JDialog {

    private final JTextArea saida = new JTextArea(12, 70);
    private final SefazNfeClient sefaz = new SefazNfeClient();

    public static void abrir(Window dono) {
        new TelaFerramentasSefaz(dono).setVisible(true);
    }

    public TelaFerramentasSefaz(Window dono) {
        super(dono, "Ferramentas SEFAZ (NFC-e / NF-e)", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Status / Consulta", abaConsulta());
        abas.addTab("Cancelar nota", abaCancelar());
        abas.addTab("Inutilizar números", abaInutilizar());
        abas.addTab("Clientes: código IBGE", abaIbge());

        saida.setEditable(false);
        saida.setFont(new Font("Monospaced", Font.PLAIN, 12));
        saida.setLineWrap(true);
        saida.setWrapStyleWord(true);

        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        raiz.add(abas, BorderLayout.NORTH);
        raiz.add(new JScrollPane(saida), BorderLayout.CENTER);
        setContentPane(raiz);
        pack();
        setLocationRelativeTo(dono);
        try {
            ConfigFiscal.carregar();
            log("Emitente " + ConfigFiscal.CNPJ_EMITENTE + " - " + ConfigFiscal.NOME_EMITENTE + " | Ambiente: "
                    + ("1".equals(ConfigFiscal.AMBIENTE) ? "PRODUÇÃO" : "HOMOLOGAÇÃO"));
        } catch (Throwable e) {
            log("Configuração fiscal com problema: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ abas

    private JPanel abaConsulta() {
        JPanel p = form();
        JTextField txtChave = new JTextField(46);
        JButton btnStatus = new JButton("Status do serviço");
        JButton btnConsultar = new JButton("Consultar chave");
        btnStatus.addActionListener(e -> executar(() -> {
            log("NFC-e: " + sefaz.statusServico("65"));
            log("NF-e:  " + sefaz.statusServico("55"));
        }));
        btnConsultar.addActionListener(e -> executar(() -> {
            String chave = ConfigFiscal.somenteNumeros(txtChave.getText());
            if (chave.length() != 44) throw new IllegalArgumentException("Informe a chave de acesso (44 números).");
            RetornoNfce r = sefaz.consultarProtocolo(chave);
            log("Chave " + chave + ": " + (r.semResposta ? r.motivo : r.cStat + " - " + r.motivo)
                    + (r.protocolo.isEmpty() ? "" : " | Protocolo " + r.protocolo));
        }));
        JButton btnCadeia = new JButton("Instalar certificados da SEFAZ");
        btnCadeia.setToolTipText("Resolve o erro \"PKIX path building failed\": grava a cadeia ICP-Brasil do servidor da SEFAZ");
        btnCadeia.addActionListener(e -> executar(this::instalarCadeia));
        linha(p, 0, "Chave de acesso", txtChave);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        b.add(btnStatus);
        b.add(Box.createHorizontalStrut(8));
        b.add(btnConsultar);
        b.add(Box.createHorizontalStrut(8));
        b.add(btnCadeia);
        linha(p, 1, "", b);
        return p;
    }

    private JPanel abaCancelar() {
        JPanel p = form();
        JTextField txtChave = new JTextField(46);
        JTextField txtJust = new JTextField(46);
        JButton btn = new JButton("Cancelar nota na SEFAZ");
        JLabel dica = new JLabel("<html><small>Mais fácil: menu Vendas &gt; <b>Cancelamento de NF-e / NFC-e</b> (escolhe a nota numa lista "
                + "e já oferece cancelar o pedido).</small></html>");
        btn.addActionListener(e -> {
            String chave = ConfigFiscal.somenteNumeros(txtChave.getText());
            String just = txtJust.getText().trim();
            if (chave.length() != 44) { aviso("Informe a chave de acesso (44 números)."); return; }
            if (just.length() < 15) { aviso("A justificativa precisa ter pelo menos 15 caracteres."); return; }
            int op = JOptionPane.showConfirmDialog(this, "Cancelar na SEFAZ a nota\n" + chave + "?\n\n"
                            + "Prazo: NFC-e até 30 minutos e NF-e até 24 horas após a autorização.\n"
                            + "O cancelamento fiscal NÃO estorna a venda nem o estoque no sistema\n"
                            + "(use o Cancelamento de Pedido para isso).",
                    "Cancelar nota", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            executar(() -> {
                RetornoNfce c = sefaz.consultarProtocolo(chave);
                if (c.semResposta) throw new Exception(c.motivo);
                if (c.protocolo.isEmpty()) throw new Exception("A SEFAZ não devolveu o protocolo de autorização: " + c.cStat + " - " + c.motivo);
                // mesmo servico do modulo de cancelamento: grava XML, marca CANCELADA em todas as tabelas e audita
                CancelamentoNotaService.Nota n = new CancelamentoNotaService.Nota();
                n.chave = chave;
                n.modelo = chave.substring(20, 22);
                n.serie = Integer.parseInt(chave.substring(22, 25));
                n.numero = Integer.parseInt(chave.substring(25, 34));
                n.protocolo = c.protocolo;
                CancelamentoNotaService.Resultado r = new CancelamentoNotaService().cancelar(n, just, "Ferramentas SEFAZ", "");
                log("Cancelamento " + chave + ": " + r.cStat + " - " + r.motivo + (r.protocolo.isEmpty() ? "" : " | Protocolo " + r.protocolo)
                        + (r.jaEstavaCancelada ? " (já estava cancelada; banco acertado)" : ""));
                if (!r.caminhoXml.isEmpty()) log("XML salvo em " + r.caminhoXml);
            });
        });
        linha(p, 0, "Chave de acesso", txtChave);
        linha(p, 1, "Justificativa (mín. 15)", txtJust);
        linha(p, 2, "", btn);
        linha(p, 3, "", dica);
        return p;
    }

    private JPanel abaInutilizar() {
        JPanel p = form();
        JComboBox<String> cbModelo = new JComboBox<>(new String[]{"65 - NFC-e", "55 - NF-e"});
        JTextField txtSerie = new JTextField("1", 4);
        JTextField txtIni = new JTextField(9);
        JTextField txtFim = new JTextField(9);
        JTextField txtJust = new JTextField(46);
        JButton btn = new JButton("Inutilizar faixa na SEFAZ");
        btn.addActionListener(e -> {
            String modelo = String.valueOf(cbModelo.getSelectedItem()).substring(0, 2);
            int serie, ini, fim;
            try {
                serie = Integer.parseInt(txtSerie.getText().trim());
                ini = Integer.parseInt(txtIni.getText().trim());
                fim = txtFim.getText().trim().isEmpty() ? ini : Integer.parseInt(txtFim.getText().trim());
            } catch (NumberFormatException ex) {
                aviso("Informe série e números válidos.");
                return;
            }
            String just = txtJust.getText().trim();
            if (just.length() < 15) { aviso("A justificativa precisa ter pelo menos 15 caracteres."); return; }
            int op = JOptionPane.showConfirmDialog(this, "Inutilizar na SEFAZ os números " + ini + " a " + fim
                            + " (modelo " + modelo + ", série " + serie + ")?\nEsses números nunca mais poderão ser usados.",
                    "Inutilizar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            executar(() -> {
                SefazNfeClient.ResultadoEvento r = sefaz.inutilizar(modelo, serie, ini, fim, just);
                log("Inutilização " + modelo + "/" + serie + " " + ini + "-" + fim + ": " + r.cStat + " - " + r.motivo
                        + (r.protocolo.isEmpty() ? "" : " | Protocolo " + r.protocolo));
                if (r.sucesso) {
                    salvar("INUT_" + modelo + "_" + serie + "_" + ini + "_" + fim + ".xml", r.xml);
                    // grava a faixa no banco (Relatorio Fiscal) e marca os numeros como INUTILIZADA na nfce_notas
                    try {
                        log(new relatoriofiscal.InutilizacaoRepository().registrar(modelo, serie, ini, fim, null,
                                r.protocolo, just, "SEFAZ", visao.AutorizacaoAdmin.usuarioLogado()));
                    } catch (Exception ex) {
                        log("ATENÇÃO: inutilizada na SEFAZ, mas não foi gravada no banco: " + ex.getMessage()
                                + " - registre pelo Relatório Fiscal (botão \"Registrar inutilização\").");
                    }
                }
            });
        });
        JPanel faixa = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        faixa.add(cbModelo);
        faixa.add(new JLabel("Série"));
        faixa.add(txtSerie);
        faixa.add(new JLabel("Do nº"));
        faixa.add(txtIni);
        faixa.add(new JLabel("ao nº"));
        faixa.add(txtFim);
        linha(p, 0, "Faixa", faixa);
        linha(p, 1, "Justificativa (mín. 15)", txtJust);
        linha(p, 2, "", btn);
        return p;
    }

    /** Preenche cadastro.cod_municipio de todos os clientes que ainda nao tem (obrigatorio na NF-e). */
    private JPanel abaIbge() {
        JPanel p = form();
        JLabel info = new JLabel("<html>Emitindo direto na SEFAZ, a NF-e exige o <b>código IBGE da cidade</b> do cliente.<br>"
                + "Este botão procura o código de todos os clientes que ainda não têm (pela cidade e, se preciso, pelo CEP)<br>"
                + "e grava no cadastro. Precisa de internet. Pode ser usado quantas vezes quiser.</html>");
        JButton btn = new JButton("Preencher código IBGE dos clientes");
        btn.addActionListener(e -> executar(() -> {
            log("Procurando o código IBGE dos clientes sem código...");
            try (java.sql.Connection c = util.Conexao.getConexao()) {
                final int[] ultimo = {0};
                CodigoMunicipio.Resumo r = CodigoMunicipio.preencherTodos(c, (feitos, total, cli) -> {
                    if (feitos == 1 || feitos == total || feitos - ultimo[0] >= 50) {
                        ultimo[0] = feitos;
                        log("  " + feitos + " de " + total + "...");
                    }
                });
                log("Pronto: " + r.preenchidos + " de " + r.analisados + " cliente(s) receberam o código IBGE.");
                if (!r.semCodigo.isEmpty()) {
                    log("Sem código (confira cidade/UF/CEP no cadastro ou digite o código):");
                    for (String s : r.semCodigo) log("  " + s);
                }
            }
        }));
        linha(p, 0, "", info);
        linha(p, 1, "", btn);
        return p;
    }

    /**
     * Erro "PKIX path building failed": captura a cadeia de certificados dos servidores da SEFAZ (NFC-e e NF-e),
     * completa ate a AC Raiz, mostra para conferir e grava na pasta cadeia (o Java passa a confiar).
     */
    private void instalarCadeia() throws Exception {
        ConfigFiscal.carregar();
        javax.net.ssl.KeyManager[] km = null;
        try {
            km = SefazNfeClient.certificado().gerentesChave();
        } catch (Exception e) {
            log("Certificado A1 não carregado (" + e.getMessage() + "); tentando sem ele.");
        }
        java.util.Map<String, servico.ConfiancaSefaz.Captura> porHost = new java.util.LinkedHashMap<>();
        java.util.List<String> urls = new java.util.ArrayList<>();
        for (String modelo : new String[]{"65", "55"}) {
            try {
                urls.add(fiscal.sefaz.WebServicesSefaz.url(ConfigFiscal.UF, modelo, ConfigFiscal.AMBIENTE,
                        fiscal.sefaz.WebServicesSefaz.Servico.STATUS_SERVICO));
            } catch (Exception e) {
                // UF/modelo sem web service configurado
            }
        }
        // busca pela chave (DistribuicaoDFe) e manifestacao vao no Ambiente Nacional, que tem outra cadeia
        urls.addAll(java.util.Arrays.asList(servico.ConfiancaSefaz.URLS_AMBIENTE_NACIONAL));
        for (String url : urls) {
            String host = java.net.URI.create(url).getHost();
            if (porHost.containsKey(host)) continue;
            log("Conectando em " + host + "...");
            servico.ConfiancaSefaz.Captura c = servico.ConfiancaSefaz.capturar(url, km);
            porHost.put(host, c);
            for (String a : c.avisos) log("  aviso: " + a);
            log("  " + host + (c.jaConfiavel ? ": já é confiável." : ": NÃO confiável - cadeia encontrada:"));
            for (java.security.cert.X509Certificate x : c.cadeia) log("    - " + servico.ConfiancaSefaz.cn(x));
        }
        java.util.List<java.security.cert.X509Certificate> gravar = new java.util.ArrayList<>();
        StringBuilder txt = new StringBuilder();
        boolean todasIcp = true;
        for (servico.ConfiancaSefaz.Captura c : porHost.values()) {
            if (c.jaConfiavel) continue;
            todasIcp &= c.raizIcpBrasil();
            txt.append("Servidor ").append(c.host).append(":\n");
            for (java.security.cert.X509Certificate x : c.paraGravar()) {
                if (gravar.stream().noneMatch(y -> y.equals(x))) gravar.add(x);
                txt.append("  • ").append(servico.ConfiancaSefaz.cn(x)).append("\n    SHA-256 ")
                        .append(servico.ConfiancaSefaz.sha256(x).substring(0, 32)).append("...\n");
            }
        }
        if (gravar.isEmpty()) {
            log("Nada a instalar: os servidores da SEFAZ já são confiáveis. Se o erro continuar, confira data/hora do Windows e o antivírus.");
            return;
        }
        final boolean icp = todasIcp;
        final int[] resp = {JOptionPane.NO_OPTION};
        SwingUtilities.invokeAndWait(() -> resp[0] = JOptionPane.showConfirmDialog(this,
                "Certificados encontrados:\n\n" + txt + "\n"
                        + (icp ? "A raiz é da ICP-Brasil (Autoridade Certificadora oficial)." : "ATENÇÃO: a raiz NÃO é da ICP-Brasil. "
                        + "Só confirme se tiver certeza de que está na rede da empresa (pode ser um proxy/antivírus).")
                        + "\n\nGravar em " + servico.ConfiancaSefaz.pastaGravacao().getAbsolutePath() + "?",
                "Instalar certificados da SEFAZ", JOptionPane.YES_NO_OPTION,
                icp ? JOptionPane.QUESTION_MESSAGE : JOptionPane.WARNING_MESSAGE));
        if (resp[0] != JOptionPane.YES_OPTION) { log("Instalação cancelada."); return; }
        for (java.io.File f : servico.ConfiancaSefaz.gravar(gravar)) log("Gravado: " + f.getAbsolutePath());
        log("Pronto. Clique em \"Status do serviço\" para conferir (deve dar 107) e emita a nota de novo.");
    }

    // ------------------------------------------------------------------ auxiliares

    private interface Acao { void rodar() throws Exception; }

    private void executar(Acao a) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Void, Void>() {
            Throwable erro;
            @Override protected Void doInBackground() {
                try { a.rodar(); } catch (Throwable t) { erro = t; }
                return null;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                if (erro != null) log("ERRO: " + (erro.getMessage() == null ? erro.toString() : erro.getMessage()));
            }
        }.execute();
    }

    private void salvar(String nome, String xml) throws Exception {
        Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
        Files.createDirectories(pasta);
        Path arq = pasta.resolve(nome);
        Files.write(arq, xml.getBytes(StandardCharsets.UTF_8));
        log("XML salvo em " + arq);
    }

    /** Marca a nota como CANCELADA nas tabelas do sistema (se existirem). */
    private void marcarCancelada(String chave) {
        String[] sqls = {
                "UPDATE nfce_notas SET STATUS = 'CANCELADA' WHERE CHAVE = ?",
                "UPDATE notas_fiscais SET status = 'CANCELADA' WHERE chave_acesso = ?"};
        try (java.sql.Connection c = util.Conexao.getConexao()) {
            for (String sql : sqls) {
                try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, chave);
                    ps.executeUpdate();
                } catch (Exception ignorado) { }
            }
        } catch (Exception e) {
            log("Cancelada na SEFAZ, mas não foi possível atualizar o banco: " + e.getMessage());
        }
    }

    private void log(String s) {
        SwingUtilities.invokeLater(() -> saida.append(s + "\n"));
    }

    private void aviso(String s) {
        JOptionPane.showMessageDialog(this, s, "Ferramentas SEFAZ", JOptionPane.WARNING_MESSAGE);
    }

    private static JPanel form() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        return p;
    }

    private static void linha(JPanel p, int y, String rotulo, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = y;
        g.insets = new Insets(3, 3, 3, 3);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0;
        p.add(new JLabel(rotulo), g);
        g.gridx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.weightx = 1;
        p.add(c, g);
    }
}
