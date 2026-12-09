package fiscal;

import java.awt.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import javax.swing.*;
import javax.swing.text.JTextComponent;

/**
 * ============================================================================
 *  CONFIGURACAO FISCAL DO EMITENTE (chave de emissao da nota) - POR CLIENTE
 * ============================================================================
 *  Tela para criar/alterar o emitente.properties DESTE cliente: CNPJ, dados do
 *  emitente, certificado A1 (emissao direta na SEFAZ), CSC, serie, CFOP, tributacao, impressao.
 *
 *  O arquivo e gravado no local definido por ArquivoEmitente (por padrao, na
 *  pasta do sistema, junto do configuracao.xml). Nada fica fixo no codigo.
 *
 *  Aberta pelo menu: Cadastros > Configuracao Fiscal do Emitente [Admin]
 * ============================================================================
 */
public class TelaConfiguracaoEmitente extends JDialog {

    private final Map<String, JComponent> campos = new LinkedHashMap<>();
    private final JLabel lblArquivo = new JLabel();
    /** 1.12.0: emitente (vem do cadastro de Empresas). */
    private final JLabel lblEmitente = new JLabel();

    public static void abrir(Window dono) {
        new TelaConfiguracaoEmitente(dono).setVisible(true);
    }

    public TelaConfiguracaoEmitente(Window dono) {
        super(dono, "Configuração Fiscal do Emitente (chave de emissão NFC-e / NF-e)", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JTabbedPane abas = new JTabbedPane();
        // 1.12.0: a aba Emitente saiu. CNPJ, razao social, IE, IM, CRT, endereco, IBGE, CEP, telefone e o
        // certificado vem de Cadastros > Empresas / Filiais (a tela Empresas grava este arquivo ao salvar).
        abas.addTab("SEFAZ / Certificado", aba(new Object[][]{
                {"CERT_PATH", "Certificado A1 (.pfx) - vem de Empresas", somenteLeitura(texto(34))},
                {"CERT_PASSWORD", "Senha do certificado - vem de Empresas", somenteLeitura(senha(20))},
                {"AMBIENTE", "Ambiente (1=Produção, 2=Homologação)", combo("2", "1")},
                {"QRCODE_VERSAO", "QR Code NFC-e (3 = sem CSC, 2 = com CSC)", combo("3", "2")},
                {"CSC_ID", "ID do CSC (só QR Code versão 2)", texto(10)},
                {"CSC", "CSC (só QR Code versão 2)", senha(34)},
                {"RESP_TEC_CNPJ", "Resp. técnico: CNPJ (infRespTec)", texto(18)},
                {"RESP_TEC_CONTATO", "Resp. técnico: contato", texto(24)},
                {"RESP_TEC_EMAIL", "Resp. técnico: e-mail", texto(24)},
                {"RESP_TEC_FONE", "Resp. técnico: telefone", texto(14)},
        }));
        abas.addTab("Parâmetros", aba(new Object[][]{
                {"MODELO", "Modelo (65 = NFC-e)", texto(4)},
                {"SERIE", "Série NFC-e", texto(4)},
                {"SERIE_NFE", "Série NF-e", texto(4)},
                {"CFOP", "CFOP padrão", texto(6)},
                {"CST", "CST/CSOSN padrão", texto(6)},
                {"CST_ST", "CST/CSOSN com ST (CFOP 5405)", texto(6)},
                {"CEST", "CEST padrão (obrigatório com 5405)", texto(10)},
                {"ORIGEM", "Origem da mercadoria (0 = nacional)", texto(4)},
                {"ALIQ_ICMS", "Alíquota ICMS (só CST 00 - Regime Normal)", texto(6)},
                {"PIS_CST", "CST PIS (Simples: 49)", texto(4)},
                {"COFINS_CST", "CST COFINS (Simples: 49)", texto(4)},
                {"TERMINAL", "IP deste caixa (TERMINAL)", texto(16)},
                {"NUM_CAIXA", "Número do caixa", texto(4)},
                {"LOJA", "Código da loja na tabela produtos", texto(6)},
                {"PASTA_NFCE", "Pasta de logs / PDFs", pasta("Pasta de logs e PDFs (ex.: C:/nfce)")},
                // 1.9.9: XML organizado CNPJ/ANO/MÊS/NF-E|NFCE (ex.: X:/FISCAL ou caminho de rede do servidor)
                {"PASTA_FISCAL", "Pasta FISCAL no servidor (XML por CNPJ/ano/mês)", pastaServidor()},
                {"PASTA_FISCAL_LOCAL", "Pasta FISCAL local (se o servidor estiver fora)", pasta("Pasta FISCAL local (ex.: C:/FISCAL)")},
                {"IMPRESSAO_NFCE", "Impressão NFC-e", combo("ESCPOS", "IMPRIMIR", "ABRIR")},
                {"IMPRESSORA_NFCE", "Impressora NFC-e (nome ou parte)", texto(20)},
                {"COLUNAS_CUPOM", "Colunas do cupom", texto(4)},
                {"IMPRESSAO_NFE", "Impressão NF-e (DANFE A4)", combo("ABRIR", "IMPRIMIR")},
                {"LOGO_DANFE", "Logo da empresa (DANFE, CC-e e telas)", arquivoLogo()},
        }));
        // 1.12.0: quem recebe os arquivos fiscais do mês (agente de envio ao contador)
        abas.addTab("Responsável fiscal", aba(new Object[][]{
                {"RESP_FISCAL_NOME", "Nome do responsável fiscal (contador)", texto(34)},
                {"RESP_FISCAL_EMAIL", "E-mail (vazio = e-mail do contador da Configuração de E-mail)", texto(34)},
                {"RESP_FISCAL_COPIA", "Cópia para (outros e-mails, separe com ;)", texto(34)},
                {"RESP_FISCAL_FONE", "Telefone", texto(14)},
                {"RESP_FISCAL_AUTOMATICO", "Enviar sozinho no 1º dia útil do mês (ZIP dos XMLs + relatórios)", combo("NAO", "SIM")},
        }));

        JPanel topo = new JPanel(new BorderLayout(4, 4));
        topo.setBorder(BorderFactory.createEmptyBorder(8, 10, 0, 10));
        JLabel aviso = new JLabel("<html>Cada cliente tem o seu arquivo: certificado A1, CSC e dados <b>desta empresa</b>. "
                + "Não copie de outra instalação.</html>");
        topo.add(aviso, BorderLayout.NORTH);
        lblEmitente.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));
        topo.add(lblEmitente, BorderLayout.CENTER);
        lblArquivo.setFont(lblArquivo.getFont().deriveFont(Font.ITALIC, 11f));
        topo.add(lblArquivo, BorderLayout.SOUTH);

        JButton btnTestar = new JButton("Testar SEFAZ");
        btnTestar.setToolTipText("Salve antes. Abre o certificado e consulta o status do serviço da SEFAZ (NFC-e e NF-e).");
        btnTestar.addActionListener(e -> testarSefaz());
        JButton btnSalvar = new JButton("Salvar (F11)");
        JButton btnFechar = new JButton("Fechar (F12)");
        // 1.9.10: atalhos F11 = Salvar e F12 = Fechar
        JRootPane rp = getRootPane();
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F11, 0), "salvarEmitente");
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F12, 0), "fecharEmitente");
        rp.getActionMap().put("salvarEmitente", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { salvar(); }
        });
        rp.getActionMap().put("fecharEmitente", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { dispose(); }
        });
        btnSalvar.addActionListener(e -> salvar());
        btnFechar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(btnTestar);
        botoes.add(btnSalvar);
        botoes.add(btnFechar);

        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        raiz.add(topo, BorderLayout.NORTH);
        raiz.add(abas, BorderLayout.CENTER);
        raiz.add(botoes, BorderLayout.SOUTH);
        setContentPane(raiz);

        carregar();
        if (valor("PASTA_FISCAL_LOCAL").isEmpty()) definir("PASTA_FISCAL_LOCAL", "C:/FISCAL");   // 1.9.10
        if (valor("PASTA_FISCAL").isEmpty()) definir("PASTA_FISCAL", "C:/FISCAL");               // sem escolha = C:
        pack();
        // 1.9.10: mais largura (pastas e logo sem apertar) e sem passar da altura da tela
        Rectangle tela = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(Math.max(getWidth(), 900), tela.width - 20), Math.min(getHeight() + 10, tela.height - 20));
        setMinimumSize(new Dimension(700, Math.min(500, tela.height - 20)));
        setLocationRelativeTo(dono);
    }

    // ------------------------------------------------------------------
    // MONTAGEM
    // ------------------------------------------------------------------
    private JComponent aba(Object[][] linhas) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int y = 0;
        for (Object[] l : linhas) {
            String chave = (String) l[0];
            JComponent comp = (JComponent) l[2];
            campos.put(chave, comp);
            c.gridx = 0; c.gridy = y; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            p.add(new JLabel(l[1] + ":"), c);
            c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
            p.add(comp, c);
            y++;
        }
        c.gridy = y; c.weighty = 1;
        p.add(Box.createVerticalGlue(), c);
        return new JScrollPane(p);
    }

    private static JTextField texto(int colunas) { return new JTextField(colunas); }

    private static JPasswordField senha(int colunas) { return new JPasswordField(colunas); }

    private static JComboBox<String> combo(String... opcoes) {
        JComboBox<String> cb = new JComboBox<>(opcoes);
        cb.setEditable(true);
        return cb;
    }

    /** 1.9.10: campo de PASTA com botão "Escolher..." (o valor fica no JTextField interno). */
    private JComponent pasta(String titulo) {
        JTextField txt = new JTextField(28);
        JButton b = new JButton("Escolher...");
        b.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle(titulo);
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            String atual = txt.getText().trim();
            if (!atual.isEmpty()) {
                File f = new File(atual);
                if (f.isDirectory()) fc.setCurrentDirectory(f);
                else if (f.getParentFile() != null && f.getParentFile().isDirectory()) fc.setCurrentDirectory(f.getParentFile());
            }
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                txt.setText(fc.getSelectedFile().getAbsolutePath().replace('\\', '/'));
            }
        });
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(txt, BorderLayout.CENTER);
        p.add(b, BorderLayout.EAST);
        p.putClientProperty("campo", txt);
        return p;
    }

    /**
     * 1.9.10: Pasta FISCAL no servidor - lista com as UNIDADES DE REDE mapeadas neste computador (X:\FISCAL...)
     * e o C:\FISCAL. Também aceita digitar ou "Escolher...". Sem escolha = C:\FISCAL.
     */
    private JComponent pastaServidor() {
        JComboBox<String> cb = new JComboBox<>();
        cb.setEditable(true);
        Map<String, String> descricao = new LinkedHashMap<>();
        Runnable listar = () -> {
            Object atual = cb.getEditor().getItem();
            cb.removeAllItems();
            descricao.clear();
            javax.swing.filechooser.FileSystemView fsv = javax.swing.filechooser.FileSystemView.getFileSystemView();
            for (File raiz : File.listRoots()) {
                try {
                    String tipo = String.valueOf(fsv.getSystemTypeDescription(raiz)).toLowerCase();
                    boolean rede = tipo.contains("rede") || tipo.contains("network");
                    if (!rede) continue;
                    String caminho = raiz.getPath().replace('\\', '/') + "FISCAL";
                    cb.addItem(caminho);
                    descricao.put(caminho, "unidade de rede: " + fsv.getSystemDisplayName(raiz));
                } catch (Throwable ignorado) { }
            }
            cb.addItem("C:/FISCAL");
            descricao.put("C:/FISCAL", "neste computador (sem servidor)");
            if (atual != null && !atual.toString().trim().isEmpty()) cb.getEditor().setItem(atual);
        };
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
                String d = v == null ? "" : descricao.getOrDefault(v.toString(), "");
                return super.getListCellRendererComponent(l, v + (d.isEmpty() ? "" : "     (" + d + ")"), i, sel, foco);
            }
        });
        listar.run();
        cb.setToolTipText("Escolha a unidade mapeada do servidor (ex.: X:\\FISCAL). Sem servidor: C:\\FISCAL.");
        JButton atualizar = new JButton("Atualizar lista");
        atualizar.setToolTipText("Procura de novo as unidades de rede mapeadas");
        atualizar.addActionListener(e -> listar.run());
        JButton escolher = new JButton("Escolher...");
        JTextField editor = (JTextField) cb.getEditor().getEditorComponent();
        escolher.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Pasta FISCAL no servidor (ex.: X:/FISCAL)");
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            File f = new File(editor.getText().trim());
            if (f.isDirectory()) fc.setCurrentDirectory(f);
            else if (f.getParentFile() != null && f.getParentFile().isDirectory()) fc.setCurrentDirectory(f.getParentFile());
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                editor.setText(fc.getSelectedFile().getAbsolutePath().replace('\\', '/'));
            }
        });
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bts.add(atualizar);
        bts.add(escolher);
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(cb, BorderLayout.CENTER);
        p.add(bts, BorderLayout.EAST);
        p.putClientProperty("campo", editor);   // valor() / definir() usam o texto do editor da lista
        return p;
    }

    /**
     * Logo da empresa: o usuario escolhe o arquivo (PNG/JPG) em qualquer pasta. O caminho vai para
     * LOGO_DANFE no emitente.properties e e usado no DANFE, na Carta de Correcao e nas telas do sistema.
     */
    private JComponent arquivoLogo() {
        JTextField txt = new JTextField(28);
        JLabel previa = new JLabel("sem logo", SwingConstants.CENTER);
        previa.setPreferredSize(new Dimension(64, 64));
        previa.setBorder(BorderFactory.createLineBorder(new Color(200, 200, 200)));
        previa.setFont(previa.getFont().deriveFont(10f));
        Runnable atualizar = () -> {
            String c = txt.getText().trim();
            ImageIcon ic = null;
            try {
                if (!c.isEmpty() && new File(c).isFile()) {
                    java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new File(c));
                    if (img != null) {
                        int h = 60, w = Math.max(1, img.getWidth() * h / Math.max(1, img.getHeight()));
                        if (w > 60) { w = 60; h = Math.max(1, img.getHeight() * w / Math.max(1, img.getWidth())); }
                        ic = new ImageIcon(img.getScaledInstance(w, h, Image.SCALE_SMOOTH));
                    }
                }
            } catch (Exception ignored) { }
            previa.setIcon(ic);
            previa.setText(ic != null ? "" : c.isEmpty() ? "sem logo" : "não encontrado");
            previa.setForeground(ic == null && !c.isEmpty() ? new Color(180, 30, 30) : Color.GRAY);
        };
        txt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { atualizar.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { atualizar.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { atualizar.run(); }
        });
        JButton escolher = new JButton("Escolher...");
        escolher.setToolTipText("Escolha o arquivo do logo (PNG com fundo transparente fica melhor), em qualquer pasta.");
        escolher.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Escolha o logo da empresa (PNG ou JPG)");
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Imagens (*.png, *.jpg, *.jpeg)", "png", "jpg", "jpeg"));
            String atual = txt.getText().trim();
            File inicial = atual.isEmpty() ? new File("C:/certificados") : new File(atual);
            if (inicial.isFile()) fc.setSelectedFile(inicial);
            else if (inicial.isDirectory()) fc.setCurrentDirectory(inicial);
            else if (inicial.getParentFile() != null && inicial.getParentFile().isDirectory()) fc.setCurrentDirectory(inicial.getParentFile());
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                File f = fc.getSelectedFile();
                try {
                    if (javax.imageio.ImageIO.read(f) == null) throw new Exception("formato não reconhecido");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Não foi possível abrir esta imagem: " + ex.getMessage()
                            + "\nUse um arquivo PNG ou JPG.", "Logo", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                txt.setText(f.getAbsolutePath().replace('\\', '/'));
            }
        });
        JButton remover = new JButton("Remover");
        remover.setToolTipText("Deixa o DANFE e as telas sem logo (o arquivo não é apagado).");
        remover.addActionListener(e -> txt.setText(""));

        JPanel linha = new JPanel(new BorderLayout(4, 0));
        linha.add(txt, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bts.add(escolher);
        bts.add(remover);
        linha.add(bts, BorderLayout.EAST);
        // campo com altura normal, centralizado ao lado da previa
        JPanel centro = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        centro.add(linha, gc);
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.add(centro, BorderLayout.CENTER);
        p.add(previa, BorderLayout.EAST);
        p.putClientProperty("campo", txt);
        return p;
    }

    // ------------------------------------------------------------------
    // VALORES
    // ------------------------------------------------------------------
    private JTextComponent campoTexto(JComponent comp) {
        if (comp instanceof JTextComponent) return (JTextComponent) comp;
        Object interno = comp.getClientProperty("campo");
        return interno instanceof JTextComponent ? (JTextComponent) interno : null;
    }

    private String valor(String chave) {
        JComponent comp = campos.get(chave);
        if (comp instanceof JComboBox) {
            Object o = ((JComboBox<?>) comp).getEditor().getItem();
            if (o == null) o = ((JComboBox<?>) comp).getSelectedItem();
            return o == null ? "" : o.toString().trim();
        }
        if (comp instanceof JPasswordField) return new String(((JPasswordField) comp).getPassword()).trim();
        JTextComponent t = campoTexto(comp);
        return t == null ? "" : t.getText().trim();
    }

    private void definir(String chave, String v) {
        JComponent comp = campos.get(chave);
        if (comp == null) return;
        if (v == null) v = "";
        if (comp instanceof JComboBox) {
            if (!v.isEmpty()) ((JComboBox<?>) comp).setSelectedItem(v);
            return;
        }
        JTextComponent t = campoTexto(comp);
        if (t != null) t.setText(v);
    }

    private void carregar() {
        File f = ArquivoEmitente.localizar();
        if (f != null) {
            lblArquivo.setText("Arquivo deste cliente: " + f.getAbsolutePath());
            Properties p = ArquivoEmitente.lerSeExistir();
            for (String k : campos.keySet()) definir(k, p.getProperty(k, ""));
        } else {
            lblArquivo.setText("Nenhum arquivo configurado. Será criado em: "
                    + ArquivoEmitente.destinoGravacao().getAbsolutePath());
            definir("MODELO", "65");
            definir("SERIE", "1");
            definir("SERIE_NFE", "1");
            definir("CFOP", "5102");
            definir("PIS_CST", "49");
            definir("COFINS_CST", "49");
            definir("QRCODE_VERSAO", "3");
            definir("ORIGEM", "0");
            definir("NUM_CAIXA", "1");
            definir("PASTA_NFCE", "C:/nfce");
            definir("PASTA_FISCAL_LOCAL", "C:/FISCAL");
            definir("COLUNAS_CUPOM", "48");
        }
        mostrarEmitente();
    }

    /** 1.12.0: campo só para mostrar (o valor vem do cadastro de Empresas). */
    private static JComponent somenteLeitura(JTextComponent t) {
        t.setEditable(false);
        t.setToolTipText("Vem de Cadastros > Empresas / Filiais (campo Certificado A1 da filial). Altere lá.");
        return t;
    }

    /** 1.12.0: resumo do emitente no topo da tela; os dados vêm do cadastro de Empresas. */
    private void mostrarEmitente() {
        Properties p = ArquivoEmitente.lerSeExistir();
        String cnpj = p.getProperty("CNPJ_EMITENTE", "").replaceAll("[^0-9]", "");
        if (cnpj.length() != 14) {
            lblEmitente.setText("<html><font color='#B41E1E'><b>Emitente ainda não definido.</b></font> Cadastre a empresa "
                    + "(com o certificado A1) em <b>Cadastros &gt; Empresas / Filiais</b> e clique em Salvar.</html>");
            return;
        }
        String cert = p.getProperty("CERT_PATH", "").trim();
        String situacaoCert = cert.isEmpty() ? "<font color='#B41E1E'>sem certificado</font>"
                : new File(cert).isFile() ? "certificado " + esc(new File(cert).getName())
                : "<font color='#B41E1E'>certificado não encontrado</font>";
        String filial = p.getProperty("FILIAL_EMITENTE", "").trim();
        lblEmitente.setText("<html>Emitente: <b>" + esc(p.getProperty("NOME_EMITENTE", "")) + "</b> — CNPJ "
                + consulta.DadosCnpj.formatarCnpj(cnpj) + (filial.isEmpty() ? "" : " (filial " + esc(filial) + ")")
                + " — IE " + esc(p.getProperty("IE_EMITENTE", "")) + " — " + esc(p.getProperty("MUNICIPIO", ""))
                + "/" + esc(p.getProperty("UF", "")) + " — " + situacaoCert
                + "<br><i>Para alterar os dados da empresa ou o certificado: Cadastros &gt; Empresas / Filiais.</i></html>");
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void salvar() {
        String cnpj = ArquivoEmitente.lerSeExistir().getProperty("CNPJ_EMITENTE", "").replaceAll("[^0-9]", "");
        if (cnpj.length() != 14) {
            JOptionPane.showMessageDialog(this, "O emitente ainda não foi definido.\n\nCadastre a empresa (com o certificado A1) em\n"
                    + "Cadastros > Empresas / Filiais e clique em Salvar: os dados da empresa vêm para cá sozinhos.",
                    "Emitente", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // 1.12.0: e-mails do Responsável fiscal
        for (String k : new String[]{"RESP_FISCAL_EMAIL", "RESP_FISCAL_COPIA"}) {
            for (String e : email.ServicoEmail.enderecos(valor(k))) {
                if (!email.ServicoEmail.emailValido(e)) {
                    JOptionPane.showMessageDialog(this, "E-mail inválido na aba Responsável fiscal: " + e, "Validação",
                            JOptionPane.WARNING_MESSAGE);
                    return;
                }
            }
        }
        Map<String, String> valores = new LinkedHashMap<>();
        for (String k : campos.keySet()) valores.put(k, valor(k));
        valores.remove("CERT_PATH");       // 1.12.0: o certificado vem de Empresas (campos so leitura)
        valores.remove("CERT_PASSWORD");
        valores.put("CNPJ_EMITENTE", cnpj);
        boolean auto = valor("RESP_FISCAL_AUTOMATICO").toUpperCase().startsWith("S");
        valores.put("RESP_FISCAL_AUTOMATICO", auto ? "SIM" : "NAO");
        if (auto && EnvioContador.Config.carregar().desde <= 0) {
            // ligou agora: o automático começa pelo mês atual (meses antigos: Central dos Agentes > Enviar agora)
            valores.put("RESP_FISCAL_DESDE", String.valueOf(EnvioContador.anoMes(java.time.LocalDate.now())));
        }
        try {
            File f = ArquivoEmitente.gravar(valores);
            lblArquivo.setText("Arquivo deste cliente: " + f.getAbsolutePath());
            try {
                ConfigFiscal.recarregar();
                visao.LogoSistema.recarregar();   // logo novo vale para as proximas telas e DANFEs
                entrada.ConfigEntrada.carregar();
            } catch (Exception ignored) {
                // a validacao aparece na emissao
            }
            JOptionPane.showMessageDialog(this, "Configuração fiscal salva em:\n" + f.getAbsolutePath(),
                    "Salvo", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Abre o certificado e consulta o status do servico da SEFAZ (NFC-e e NF-e). */
    private void testarSefaz() {
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        StringBuilder sb = new StringBuilder();
        try {
            ConfigFiscal.recarregar();
            servico.CertificadoA1Service cert = fiscal.sefaz.SefazNfeClient.certificado();
            sb.append("Certificado: ").append(cert.getNomeTitular()).append("\nValidade: ")
                    .append(cert.getCertificado().getNotAfter()).append("\n\n");
            fiscal.sefaz.SefazNfeClient c = new fiscal.sefaz.SefazNfeClient();
            for (String modelo : new String[]{"65", "55"}) {
                sb.append("65".equals(modelo) ? "NFC-e: " : "NF-e:  ");
                try {
                    sb.append(c.statusServico(modelo));
                } catch (Exception e) {
                    sb.append("ERRO - ").append(e.getMessage());
                }
                sb.append('\n');
            }
            sb.append("\nAmbiente: ").append("1".equals(ConfigFiscal.AMBIENTE) ? "PRODUÇÃO" : "HOMOLOGAÇÃO")
                    .append("  (107 = serviço em operação)");
            JOptionPane.showMessageDialog(this, sb.toString(), "Teste da SEFAZ", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable e) {
            JOptionPane.showMessageDialog(this, sb + "Não foi possível testar: " + e.getMessage(), "Teste da SEFAZ",
                    JOptionPane.WARNING_MESSAGE);
        } finally {
            setCursor(java.awt.Cursor.getDefaultCursor());
        }
    }
}
