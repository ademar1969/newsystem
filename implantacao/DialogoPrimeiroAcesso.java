package implantacao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PRIMEIRO ACESSO: cadastro da empresa + certificado digital + chave da BrasilNFe.
 * Grava a empresa na tabela "empresa" (trocando a empresa provisoria da implantacao)
 * e gera o arquivo emitente.properties (fiscal.ArquivoEmitente).
 */
public class DialogoPrimeiroAcesso extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final String FONTE = "Segoe UI";
    private static final Color AZUL = new Color(24, 76, 120);
    private static final Color VERDE = new Color(28, 122, 88);
    private static final Color VERMELHO = new Color(176, 32, 32);
    private static final Color CINZA = new Color(84, 98, 116);

    // empresa
    private final JTextField txtCnpj = new JTextField(14);
    private final JTextField txtRazao = new JTextField(20);
    private final JTextField txtFantasia = new JTextField(20);
    private final JTextField txtIe = new JTextField(14);
    private final JTextField txtLogradouro = new JTextField(18);
    private final JTextField txtNumero = new JTextField(6);
    private final JTextField txtBairro = new JTextField(18);
    private final JTextField txtCidade = new JTextField(18);
    private final JTextField txtIbge = new JTextField(8);
    private final JTextField txtUf = new JTextField(3);
    private final JTextField txtCep = new JTextField(9);
    private final JTextField txtEmail = new JTextField(16);
    private final JComboBox<String> cbCrt = new JComboBox<>(new String[]{
            "1 - Simples Nacional", "2 - Simples Nacional (excesso de sublimite)", "3 - Regime Normal", "4 - MEI"});
    // certificado
    private final JTextField txtCert = new JTextField(20);
    private final JPasswordField txtSenhaCert = new JPasswordField(14);
    private final JLabel lblCert = new JLabel(" ");
    // BrasilNFe
    private final JTextField txtToken = new JTextField(20);
    private final JComboBox<String> cbAmbiente = new JComboBox<>(new String[]{"2 - Homologação (testes)", "1 - Produção"});
    private final JTextField txtCscId = new JTextField(6);
    private final JTextField txtCsc = new JTextField(14);

    private boolean salvou;

    private DialogoPrimeiroAcesso(Window pai) {
        super(pai, "Primeiro acesso - Cadastro da empresa", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(12, 14, 10, 14));

        JLabel titulo = new JLabel("<html><span style='font-size:15pt;color:#184c78'><b>Bem-vindo ao NewSystem</b></span><br>"
                + "Cadastre a empresa que vai emitir as notas. Com o CNPJ, clique em <b>Consultar Receita</b> para preencher os dados.</html>");
        titulo.setFont(new Font(FONTE, Font.PLAIN, 12));
        raiz.add(titulo, BorderLayout.NORTH);

        JPanel corpo = new PainelLarguraFixa();
        corpo.setLayout(new BoxLayout(corpo, BoxLayout.Y_AXIS));
        corpo.add(secaoEmpresa());
        corpo.add(Box.createVerticalStrut(6));
        corpo.add(secaoCertificado());
        corpo.add(Box.createVerticalStrut(6));
        corpo.add(secaoBrasilNfe());
        JScrollPane sp = new JScrollPane(corpo, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        raiz.add(sp, BorderLayout.CENTER);

        JPanel rodape = new JPanel(new BorderLayout());
        JLabel dica = new JLabel("<html>O arquivo do emitente será criado em: <b>"
                + esc(fiscal.ArquivoEmitente.destinoGravacao().getAbsolutePath()) + "</b></html>");
        dica.setFont(new Font(FONTE, Font.PLAIN, 11));
        dica.setForeground(CINZA);
        rodape.add(dica, BorderLayout.CENTER);
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnPular = new JButton("Fazer depois");
        JButton btnSalvar = new JButton("Salvar e entrar");
        btnSalvar.setFont(new Font(FONTE, Font.BOLD, 12));
        btnSalvar.setBackground(VERDE);
        btnSalvar.setForeground(Color.WHITE);
        btnSalvar.setOpaque(true);
        bts.add(btnPular);
        bts.add(btnSalvar);
        rodape.add(bts, BorderLayout.EAST);
        raiz.add(rodape, BorderLayout.SOUTH);

        btnPular.addActionListener(e -> {
            JOptionPane.showMessageDialog(this, "Sem a empresa cadastrada não é possível emitir notas.\n"
                    + "Esta tela vai abrir de novo no próximo acesso do ADMIN.", "Primeiro acesso", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        });
        btnSalvar.addActionListener(e -> salvar());
        getRootPane().setDefaultButton(btnSalvar);

        carregarExistente();
        setContentPane(raiz);
        pack();
        Dimension tela = Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.max(760, Math.min(getWidth() + 20, 860)), Math.min(getHeight() + 10, tela.height - 60));
        setLocationRelativeTo(pai);
    }

    // ------------------------------------------------------------------ montagem

    /** Painel que acompanha a largura da janela (sem rolagem horizontal). */
    private static final class PainelLarguraFixa extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 32; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private JPanel secaoEmpresa() {
        JPanel p = secao("1. Dados da empresa");
        GridBagConstraints g = gbc();
        JButton btnReceita = consulta.DialogoConsultaCnpj.criarBotao();
        btnReceita.addActionListener(e -> consultarReceita());
        JPanel cnpj = linhaCom(txtCnpj, btnReceita);
        int y = 0;
        campo(p, g, y, 0, "CNPJ *", cnpj, 1);
        campo(p, g, y++, 2, "Insc. Estadual *", txtIe, 1);
        campo(p, g, y++, 0, "Razão social *", txtRazao, 3);
        campo(p, g, y++, 0, "Nome fantasia", txtFantasia, 3);
        campo(p, g, y, 0, "Logradouro *", txtLogradouro, 1);
        campo(p, g, y++, 2, "Número *", txtNumero, 1);
        campo(p, g, y, 0, "Bairro *", txtBairro, 1);
        campo(p, g, y++, 2, "CEP *", txtCep, 1);
        campo(p, g, y, 0, "Cidade *", txtCidade, 1);
        JPanel ufIbge = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ufIbge.add(txtUf);
        ufIbge.add(new JLabel("  Cód. IBGE *"));
        ufIbge.add(txtIbge);
        campo(p, g, y++, 2, "UF *", ufIbge, 1);
        campo(p, g, y, 0, "E-mail", txtEmail, 1);
        campo(p, g, y++, 2, "Regime (CRT) *", cbCrt, 1);
        return p;
    }

    private JPanel secaoCertificado() {
        JPanel p = secao("2. Certificado digital A1 (.pfx)");
        GridBagConstraints g = gbc();
        JButton btnProcurar = new JButton("Procurar...");
        btnProcurar.addActionListener(e -> escolherCertificado());
        JButton btnTestar = new JButton("Testar certificado");
        btnTestar.addActionListener(e -> testarCertificado(true));
        campo(p, g, 0, 0, "Arquivo", linhaCom(txtCert, btnProcurar), 3);
        campo(p, g, 1, 0, "Senha", linhaCom(txtSenhaCert, btnTestar), 1);
        lblCert.setFont(new Font(FONTE, Font.PLAIN, 12));
        g.gridx = 1; g.gridy = 2; g.gridwidth = 3;
        p.add(lblCert, g);
        return p;
    }

    private JPanel secaoBrasilNfe() {
        JPanel p = secao("3. Emissão de notas - BrasilNFe");
        GridBagConstraints g = gbc();
        txtToken.setToolTipText("Chave (token) da sua conta na BrasilNFe");
        campo(p, g, 0, 0, "KeyCode / Token *", txtToken, 3);
        campo(p, g, 1, 0, "Ambiente", cbAmbiente, 1);
        campo(p, g, 2, 0, "ID do CSC (NFC-e)", txtCscId, 1);
        campo(p, g, 2, 2, "CSC (NFC-e)", txtCsc, 1);
        JLabel ajuda = new JLabel("<html><div style='width:520px'>Comece em <b>Homologação</b> para testar; troque para Produção em "
                + "Cadastros &gt; Configuração Fiscal do Emitente. O CSC é obtido no site da SEFAZ (só para NFC-e).</div></html>");
        ajuda.setFont(new Font(FONTE, Font.PLAIN, 11));
        ajuda.setForeground(CINZA);
        g.gridx = 1; g.gridy = 3; g.gridwidth = 3;
        p.add(ajuda, g);
        return p;
    }

    private static JPanel secao(String titulo) {
        JPanel p = new JPanel(new GridBagLayout());
        TitledBorder tb = BorderFactory.createTitledBorder(BorderFactory.createLineBorder(new Color(214, 221, 230)), titulo);
        tb.setTitleFont(new Font(FONTE, Font.BOLD, 13));
        tb.setTitleColor(AZUL);
        p.setBorder(BorderFactory.createCompoundBorder(tb, new EmptyBorder(4, 6, 6, 6)));
        return p;
    }

    private static GridBagConstraints gbc() {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        return g;
    }

    private static void campo(JPanel p, GridBagConstraints g, int y, int x, String rotulo, JComponent comp, int largura) {
        g.gridx = x; g.gridy = y; g.gridwidth = 1; g.weightx = 0;
        JLabel l = new JLabel(rotulo + ":");
        l.setFont(new Font(FONTE, Font.PLAIN, 12));
        p.add(l, g);
        g.gridx = x + 1; g.gridwidth = largura; g.weightx = 1;
        p.add(comp, g);
    }

    private static JPanel linhaCom(JComponent campo, JComponent botao) {
        JPanel l = new JPanel(new BorderLayout(4, 0));
        l.add(campo, BorderLayout.CENTER);
        l.add(botao, BorderLayout.EAST);
        return l;
    }

    // ------------------------------------------------------------------ acoes

    /** Reinstalacao: aproveita o emitente.properties que ja existir neste computador. */
    private void carregarExistente() {
        Properties p = fiscal.ArquivoEmitente.lerSeExistir();
        if (p.isEmpty()) return;
        txtCnpj.setText(consulta.DadosCnpj.formatarCnpj(p.getProperty("CNPJ_EMITENTE", "")));
        txtRazao.setText(p.getProperty("NOME_EMITENTE", ""));
        txtIe.setText(p.getProperty("IE_EMITENTE", ""));
        txtLogradouro.setText(p.getProperty("ENDERECO", ""));
        txtNumero.setText(p.getProperty("NRO", ""));
        txtBairro.setText(p.getProperty("BAIRRO", ""));
        txtCidade.setText(p.getProperty("MUNICIPIO", ""));
        txtIbge.setText(p.getProperty("COD_MUNICIPIO", ""));
        txtUf.setText(p.getProperty("UF", ""));
        txtCep.setText(p.getProperty("CEP", ""));
        selecionarPorCodigo(cbCrt, p.getProperty("CRT", "1"));
        txtCert.setText(p.getProperty("CERT_PATH", ""));
        txtSenhaCert.setText(p.getProperty("CERT_PASSWORD", ""));
        txtToken.setText(p.getProperty("MEU_TOKEN", ""));
        selecionarPorCodigo(cbAmbiente, p.getProperty("AMBIENTE", "2"));
        txtCscId.setText(p.getProperty("CSC_ID", ""));
        txtCsc.setText(p.getProperty("CSC", ""));
    }

    private void consultarReceita() {
        consulta.DadosCnpj d = consulta.DialogoConsultaCnpj.consultar(this, txtCnpj.getText());
        if (d == null) return;
        txtCnpj.setText(d.cnpjFormatado());
        definir(txtRazao, d.razaoSocial);
        definir(txtFantasia, d.nomeFantasia);
        definir(txtIe, d.inscricaoEstadual);
        definir(txtLogradouro, d.logradouroCompleto() + (d.complemento.isEmpty() ? "" : " " + d.complemento));
        definir(txtNumero, d.numero);
        definir(txtBairro, d.bairro);
        definir(txtCidade, d.cidade);
        definir(txtIbge, d.codigoIbge);
        definir(txtUf, d.uf);
        definir(txtCep, d.cepFormatado());
        definir(txtEmail, d.email);
        if (!d.crt().isEmpty()) selecionarPorCodigo(cbCrt, d.crt());
        if (d.inscricaoEstadual.isEmpty()) txtIe.requestFocusInWindow();
    }

    private void escolherCertificado() {
        JFileChooser fc = new JFileChooser(txtCert.getText().isEmpty() ? null : new File(txtCert.getText()).getParentFile());
        fc.setDialogTitle("Selecione o certificado A1");
        fc.setFileFilter(new FileNameExtensionFilter("Certificado A1 (*.pfx, *.p12)", "pfx", "p12"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            txtCert.setText(fc.getSelectedFile().getAbsolutePath().replace('\\', '/'));
            lblCert.setText(" ");
            txtSenhaCert.requestFocusInWindow();
        }
    }

    /** Abre o .pfx com a senha. Devolve true se abriu; mostra titular e validade. */
    private boolean testarCertificado(boolean avisarSucesso) {
        String caminho = txtCert.getText().trim();
        char[] senha = txtSenhaCert.getPassword();
        if (caminho.isEmpty()) { status("Informe o arquivo do certificado.", VERMELHO); return false; }
        File f = new File(caminho);
        if (!f.isFile()) { status("Arquivo não encontrado: " + caminho, VERMELHO); return false; }
        try (InputStream in = new FileInputStream(f)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, senha);
            X509Certificate cert = null;
            for (Enumeration<String> a = ks.aliases(); a.hasMoreElements(); ) {
                String alias = a.nextElement();
                if (ks.isKeyEntry(alias)) { cert = (X509Certificate) ks.getCertificate(alias); break; }
            }
            if (cert == null) { status("O arquivo não tem certificado com chave privada.", VERMELHO); return false; }
            String titular = cert.getSubjectX500Principal().getName();
            Matcher cn = Pattern.compile("CN=([^,]+)").matcher(titular);
            String nome = cn.find() ? cn.group(1) : titular;
            Date validade = cert.getNotAfter();
            String venc = new SimpleDateFormat("dd/MM/yyyy").format(validade);
            boolean vencido = validade.before(new Date());
            Matcher m14 = Pattern.compile("(\\d{14})").matcher(titular);
            String cnpjCert = m14.find() ? m14.group(1) : "";
            String cnpjTela = txtCnpj.getText().replaceAll("[^0-9]", "");
            boolean outroCnpj = !cnpjCert.isEmpty() && cnpjTela.length() == 14 && !cnpjCert.equals(cnpjTela);
            String msg = (vencido ? "VENCIDO em " : "OK — válido até ") + venc + " — " + nome
                    + (outroCnpj ? "  (ATENÇÃO: CNPJ do certificado " + consulta.DadosCnpj.formatarCnpj(cnpjCert) + " é diferente)" : "");
            status(msg, vencido || outroCnpj ? VERMELHO : VERDE);
            if (avisarSucesso && !vencido && !outroCnpj)
                JOptionPane.showMessageDialog(this, "Certificado aberto com sucesso.\n\n" + nome + "\nVálido até " + venc,
                        "Certificado", JOptionPane.INFORMATION_MESSAGE);
            return true;
        } catch (java.io.IOException e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            status(m.contains("password") || m.contains("mac") || e.getCause() instanceof java.security.UnrecoverableKeyException
                    ? "Senha do certificado incorreta." : "Não foi possível abrir o certificado: " + e.getMessage(), VERMELHO);
            return false;
        } catch (Exception e) {
            status("Não foi possível abrir o certificado: " + e.getMessage(), VERMELHO);
            return false;
        } finally {
            java.util.Arrays.fill(senha, '\0');
        }
    }

    private void status(String msg, Color cor) {
        lblCert.setText("<html>" + esc(msg) + "</html>");
        lblCert.setForeground(cor);
    }

    private void salvar() {
        String cnpj = txtCnpj.getText().replaceAll("[^0-9]", "");
        String cep = txtCep.getText().replaceAll("[^0-9]", "");
        String ibge = txtIbge.getText().replaceAll("[^0-9]", "");
        String uf = txtUf.getText().trim().toUpperCase();

        // obrigatorios para emitir nota
        if (!consulta.ConsultaCnpjService.cnpjValido(cnpj)) { aviso("CNPJ inválido.", txtCnpj); return; }
        if (vazio(txtRazao)) { aviso("Informe a razão social.", txtRazao); return; }
        if (vazio(txtIe)) { aviso("Informe a Inscrição Estadual (ou ISENTO).", txtIe); return; }
        if (vazio(txtLogradouro) || vazio(txtNumero)) { aviso("Informe o logradouro e o número.", vazio(txtLogradouro) ? txtLogradouro : txtNumero); return; }
        if (vazio(txtBairro)) { aviso("Informe o bairro.", txtBairro); return; }
        if (vazio(txtCidade)) { aviso("Informe a cidade.", txtCidade); return; }
        if (!uf.matches("[A-Z]{2}")) { aviso("Informe a UF com 2 letras.", txtUf); return; }
        if (cep.length() != 8) { aviso("O CEP precisa ter 8 números.", txtCep); return; }
        if (ibge.length() != 7) { aviso("O código IBGE do município precisa ter 7 números.\n(Clique em Consultar Receita para preencher.)", txtIbge); return; }

        // certificado e token: avisa o que falta; certificado informado precisa abrir
        boolean temCert = !txtCert.getText().trim().isEmpty();
        if (temCert && !testarCertificado(false)) {
            JOptionPane.showMessageDialog(this, "Não foi possível abrir o certificado com a senha informada.\nConfira o arquivo e a senha.",
                    "Certificado", JOptionPane.WARNING_MESSAGE);
            return;
        }
        StringBuilder falta = new StringBuilder();
        if (!temCert) falta.append("\n  • certificado digital e senha");
        if (vazio(txtToken)) falta.append("\n  • KeyCode / Token da BrasilNFe");
        if (falta.length() > 0) {
            int op = JOptionPane.showConfirmDialog(this, "Sem estes dados o sistema não emite notas:" + falta
                            + "\n\nSalvar assim mesmo? (dá para completar depois em Cadastros > Configuração Fiscal do Emitente)",
                    "Primeiro acesso", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
        }

        String endereco = txtLogradouro.getText().trim() + ", " + txtNumero.getText().trim();
        String cepFmt = cep.substring(0, 5) + "-" + cep.substring(5);
        String fantasia = vazio(txtFantasia) ? txtRazao.getText().trim() : txtFantasia.getText().trim();
        try {
            gravarEmpresa(cnpj, endereco, cepFmt, uf, fantasia);
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Não foi possível gravar a empresa no banco:\n" + e.getMessage(),
                    "Primeiro acesso", JOptionPane.ERROR_MESSAGE);
            return;
        }

        File arquivo;
        try {
            arquivo = gravarEmitente(cnpj, cep, ibge, uf);
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "A empresa foi gravada, mas o arquivo do emitente não pôde ser criado:\n"
                    + e.getMessage() + "\n\nConfigure em Cadastros > Configuração Fiscal do Emitente.",
                    "Primeiro acesso", JOptionPane.WARNING_MESSAGE);
            salvou = true;
            dispose();
            return;
        }
        try {
            fiscal.ConfigFiscal.recarregar();
            entrada.ConfigEntrada.carregar();
        } catch (Throwable ignorada) {
            // a validacao completa aparece na emissao
        }
        salvou = true;
        JOptionPane.showMessageDialog(this, "Empresa cadastrada com sucesso!\n\nArquivo do emitente criado em:\n"
                        + arquivo.getAbsolutePath() + "\n\nAmbiente: " + cbAmbiente.getSelectedItem(),
                "Primeiro acesso", JOptionPane.INFORMATION_MESSAGE);
        dispose();
    }

    /** Troca a empresa provisoria pela real (o usuario ADMIN acompanha pela chave estrangeira em cascata). */
    private void gravarEmpresa(String cnpj, String endereco, String cep, String uf, String fantasia) throws Exception {
        String host = Implantacao.lerServidor().host;
        try (Connection c = Implantacao.conectarBanco()) {
            Integer id = null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id FROM empresa WHERE REPLACE(REPLACE(REPLACE(cnpj,'.',''),'/',''),'-','') IN (?, ?) OR TRIM(cnpj) = '' ORDER BY id LIMIT 1")) {
                ps.setString(1, Implantacao.CNPJ_PROVISORIO);
                ps.setString(2, cnpj);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) id = rs.getInt(1); }
            }
            String campos = "nome_fantasia=?, codigo_filial=?, nome_filial=?, logradouro=?, bairro=?, uf=?, cep=?, "
                    + "razao_social=?, cnpj=?, inscricao_estadual=?, endereco=?, email=?, ip_host_servidor=?";
            String sql = id != null ? "UPDATE empresa SET " + campos + " WHERE id = ?"
                    : "INSERT INTO empresa (nome_fantasia, codigo_filial, nome_filial, logradouro, bairro, uf, cep, razao_social, "
                    + "cnpj, inscricao_estadual, endereco, email, ip_host_servidor) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                ps.setString(i++, fantasia.toUpperCase());
                ps.setString(i++, Implantacao.FILIAL_PADRAO);
                ps.setString(i++, "MATRIZ");
                ps.setString(i++, endereco.toUpperCase());
                ps.setString(i++, txtBairro.getText().trim().toUpperCase());
                ps.setString(i++, uf);
                ps.setString(i++, cep);
                ps.setString(i++, txtRazao.getText().trim().toUpperCase());
                ps.setString(i++, cnpj);
                ps.setString(i++, txtIe.getText().trim().toUpperCase());
                ps.setString(i++, endereco.toUpperCase());
                ps.setString(i++, txtEmail.getText().trim().toUpperCase());
                ps.setString(i++, host);
                if (id != null) ps.setInt(i, id);
                ps.executeUpdate();
            }
        }
    }

    private File gravarEmitente(String cnpj, String cep, String ibge, String uf) throws Exception {
        String crt = codigo(cbCrt);
        boolean normal = "3".equals(crt);
        Properties atual = fiscal.ArquivoEmitente.lerSeExistir();
        Map<String, String> v = new LinkedHashMap<>();
        v.put("CNPJ_EMITENTE", cnpj);
        v.put("NOME_EMITENTE", txtRazao.getText().trim().toUpperCase());
        v.put("IE_EMITENTE", txtIe.getText().replaceAll("[^0-9A-Za-z]", "").toUpperCase());
        v.put("CRT", crt);
        v.put("ENDERECO", txtLogradouro.getText().trim().toUpperCase());
        v.put("NRO", txtNumero.getText().trim());
        v.put("BAIRRO", txtBairro.getText().trim().toUpperCase());
        v.put("MUNICIPIO", txtCidade.getText().trim().toUpperCase());
        v.put("COD_MUNICIPIO", ibge);
        v.put("UF", uf);
        v.put("CODIGO_UF", ibge.substring(0, 2));
        v.put("CEP", cep);
        v.put("MEU_TOKEN", txtToken.getText().trim());
        v.put("AMBIENTE", codigo(cbAmbiente));
        v.put("CSC_ID", txtCscId.getText().trim());
        v.put("CSC", txtCsc.getText().trim());
        v.put("CERT_PATH", txtCert.getText().trim().replace('\\', '/'));
        v.put("CERT_PASSWORD", new String(txtSenhaCert.getPassword()));
        // parametros: so preenche o padrao se o arquivo ainda nao tiver (reinstalacao mantem os do cliente)
        padrao(atual, v, "MODELO", "65");
        padrao(atual, v, "SERIE", "1");
        padrao(atual, v, "SERIE_NFE", "1");
        padrao(atual, v, "CFOP", "5102");
        padrao(atual, v, "CST", normal ? "00" : "102");
        padrao(atual, v, "CST_ST", normal ? "60" : "500");
        padrao(atual, v, "PIS_CST", "07");
        padrao(atual, v, "COFINS_CST", "07");
        padrao(atual, v, "NUM_CAIXA", "1");
        padrao(atual, v, "LOJA", "1");
        padrao(atual, v, "PASTA_NFCE", "C:/nfce");
        padrao(atual, v, "IMPRESSAO_NFCE", "ABRIR");
        padrao(atual, v, "COLUNAS_CUPOM", "48");
        padrao(atual, v, "IMPRESSAO_NFE", "ABRIR");
        return fiscal.ArquivoEmitente.gravar(v);
    }

    // ------------------------------------------------------------------ utilitarios

    private static void padrao(Properties atual, Map<String, String> v, String chave, String valor) {
        String a = atual.getProperty(chave);
        v.put(chave, a == null || a.trim().isEmpty() ? valor : a.trim());
    }

    private static void definir(JTextField t, String v) {
        if (v != null && !v.trim().isEmpty()) { t.setText(v.trim()); t.setCaretPosition(0); }
    }

    private static boolean vazio(JTextField t) { return t.getText().trim().isEmpty(); }

    private void aviso(String msg, JComponent foco) {
        JOptionPane.showMessageDialog(this, msg, "Primeiro acesso", JOptionPane.WARNING_MESSAGE);
        foco.requestFocusInWindow();
    }

    private static String codigo(JComboBox<String> cb) {
        Object s = cb.getSelectedItem();
        return s == null ? "" : s.toString().split(" ")[0];
    }

    private static void selecionarPorCodigo(JComboBox<String> cb, String cod) {
        for (int i = 0; i < cb.getItemCount(); i++) if (cb.getItemAt(i).startsWith(cod.trim() + " ")) { cb.setSelectedIndex(i); return; }
    }

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    /** Abre o cadastro do primeiro acesso. Devolve true se a empresa foi gravada. */
    public static boolean abrir(Component pai) {
        Window janela = pai == null ? null : pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        DialogoPrimeiroAcesso d = new DialogoPrimeiroAcesso(janela);
        d.setVisible(true);
        return d.salvou;
    }
}
