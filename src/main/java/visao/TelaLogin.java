package visao;

import javax.swing.*;
import java.awt.*;

public class TelaLogin extends JFrame {

    /** Lista os usuarios ativos da tabela usuario: o operador seleciona o seu nome. */
    private JComboBox<String> cbUsuario;
    private JPasswordField txtSenha;

    public TelaLogin() {
        // Instalação nova: cria o configuracao.xml (root/100219) antes de qualquer conexão
        implantacao.Implantacao.garantirConfiguracaoXml();

        // Mesmo visual do login do VendasNFe: faixa no topo, formulário, rodapé com banco e versão
        setTitle("NewSystem - Acesso  v" + util.Versao.VERSAO);
        LogoSistema.aplicarIcone(this);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setResizable(false);
        // janela sem a barra do Windows, com cantos arredondados (o título continua na barra de tarefas)
        setUndecorated(true);

        // ---- topo ----
        JPanel topo = new JPanel(new BorderLayout(12, 0));
        topo.setBackground(COR_TOPO);
        topo.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        JPanel textosTopo = new JPanel(new BorderLayout());
        textosTopo.setOpaque(false);
        JLabel nome = new JLabel("NewSystem");
        nome.setFont(nome.getFont().deriveFont(Font.BOLD, 24f));
        nome.setForeground(Color.WHITE);
        JLabel sub = new JLabel("Vendas • Orçamentos • Estoque • NF-e");
        sub.setForeground(new Color(200, 215, 235));
        textosTopo.add(nome, BorderLayout.NORTH);
        textosTopo.add(sub, BorderLayout.SOUTH);
        topo.add(textosTopo, BorderLayout.CENTER);
        ImageIcon logo = LogoSistema.icone(48); // logo da empresa (mesmo arquivo do DANFE), se houver
        if (logo != null) topo.add(new JLabel(logo), BorderLayout.EAST);

        // ---- formulário ----
        cbUsuario = new JComboBox<>();
        try {
            for (String n : AutorizacaoAdmin.listarUsuariosAtivos()) cbUsuario.addItem(n);
        } catch (Exception ex) {
            System.err.println("[Login] Nao foi possivel listar os usuarios: " + ex.getMessage());
        }
        // Se a lista nao carregar (banco fora do ar), permite digitar o nome
        cbUsuario.setEditable(cbUsuario.getItemCount() == 0);
        cbUsuario.setPreferredSize(new Dimension(220, cbUsuario.getPreferredSize().height));
        txtSenha = new JPasswordField(16);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 20, 8, 20));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 4);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0;
        form.add(new JLabel("Usuário:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(cbUsuario, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0;
        form.add(new JLabel("Senha:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(txtSenha, g);

        JButton btnSair = new JButton("Sair");
        JButton btnEntrar = new JButton("Entrar");
        btnEntrar.setFont(btnEntrar.getFont().deriveFont(Font.BOLD));
        btnEntrar.putClientProperty("FlatLaf.style", "background:#0A6ED1;foreground:#FFFFFF;borderColor:#0A6ED1;"
                + "hoverBackground:#085CAF;hoverBorderColor:#085CAF;pressedBackground:#0854A0;focusedBackground:#0A6ED1");
        btnEntrar.setBackground(new Color(0x0A6ED1));
        btnEntrar.setForeground(Color.WHITE);
        btnEntrar.addActionListener(e -> efetuarLogin());
        btnSair.addActionListener(e -> System.exit(0));
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bts.add(btnSair);
        bts.add(btnEntrar);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 2;
        form.add(bts, g);

        // ---- rodapé: banco conectado + versão ----
        JLabel lblBanco = new JLabel(textoBanco());
        lblBanco.setToolTipText(util.Conexao.descricao());
        lblBanco.setFont(lblBanco.getFont().deriveFont(11f));
        lblBanco.setForeground(COR_SUAVE);
        JLabel lblVersao = new JLabel(util.Versao.texto());
        lblVersao.setFont(lblVersao.getFont().deriveFont(Font.BOLD, 11f));
        lblVersao.setForeground(COR_SUAVE);
        JPanel rodape = new JPanel(new BorderLayout(8, 0));
        rodape.setBorder(BorderFactory.createEmptyBorder(6, 20, 10, 20));
        rodape.add(lblBanco, BorderLayout.CENTER);
        // à direita: selo Aplica Digital + versão
        JPanel dirRodape = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        dirRodape.setOpaque(false);
        dirRodape.add(MarcaAplicaDigital.selo(16, 11f, COR_SUAVE));
        dirRodape.add(lblVersao);
        rodape.add(dirRodape, BorderLayout.EAST);

        JPanel raiz = new JPanel(new BorderLayout());
        raiz.add(topo, BorderLayout.NORTH);
        raiz.add(form, BorderLayout.CENTER);
        raiz.add(rodape, BorderLayout.SOUTH);
        // fonte 12 em toda a tela (menos o nome "NewSystem" do cabeçalho), igual ao VendasNFe
        fonte(raiz, FONTE, nome);
        raiz.setBorder(new BordaArredondada());
        setContentPane(raiz);

        // sem a barra do Windows: arrasta a janela pelo cabeçalho
        java.awt.event.MouseAdapter arrastar = new java.awt.event.MouseAdapter() {
            private Point inicio;
            @Override public void mousePressed(java.awt.event.MouseEvent e) { inicio = e.getPoint(); }
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if (inicio == null) return;
                Point p = getLocation();
                setLocation(p.x + e.getX() - inicio.x, p.y + e.getY() - inicio.y);
            }
        };
        topo.addMouseListener(arrastar);
        topo.addMouseMotionListener(arrastar);
        topo.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));

        // ENTER no campo de senha (ou em qualquer campo) já faz o login; ESC sai
        getRootPane().setDefaultButton(btnEntrar);
        getRootPane().registerKeyboardAction(e -> System.exit(0),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        pack();
        setSize(Math.max(getWidth(), 480), getHeight());
        arredondar();
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { arredondar(); }
        });
        setLocationRelativeTo(null);

        // foco na senha ao abrir (o usuario ja vem na lista)
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) {
                if (cbUsuario.getItemCount() > 0) txtSenha.requestFocusInWindow();
            }
        });
    }

    private void efetuarLogin() {
        Object sel = cbUsuario.isEditable() ? cbUsuario.getEditor().getItem() : cbUsuario.getSelectedItem();
        String usuario = sel == null ? "" : sel.toString().trim();
        char[] senha = txtSenha.getPassword();

        try {
            if (usuario.isEmpty() || senha.length == 0) {
                JOptionPane.showMessageDialog(this, "Selecione o usuário e informe a senha!", "Aviso", JOptionPane.WARNING_MESSAGE);
                return;
            }

            // IMPLANTAÇÃO: ADMIN / 123456 com o banco ainda não preparado -> cria tudo do zero
            String erroImplantacao = null;
            if (implantacao.Implantacao.USUARIO_ADMIN.equalsIgnoreCase(usuario)
                    && implantacao.Implantacao.SENHA_ADMIN.equals(new String(senha))) {
                try {
                    if (implantacao.Implantacao.precisaImplantar()) {
                        if (!implantacao.DialogoImplantacao.executar(this)) return;
                        recarregarUsuarios();
                    }
                } catch (java.sql.SQLException ex) {
                    // segue para o login normal; se ele também falhar, mostra o motivo
                    erroImplantacao = implantacao.Implantacao.explicarErro(ex);
                }
            }

            // Confere a senha com hash (gravada pelo Cadastro de Usuários) e também
            // a senha antiga em texto puro, que é convertida para hash neste login.
            // Só aceita usuário ativo.
            ManutencaoUsuario.Usuario u;
            try {
                u = ManutencaoUsuario.autenticar(usuario, senha);
            } catch (Exception ex) {
                ex.printStackTrace();
                JOptionPane.showMessageDialog(this,
                        "Não foi possível conectar ao banco de dados.\n\nDetalhe: " + ex.getMessage()
                                + (erroImplantacao == null ? "" : "\n\nImplantação (ADMIN/123456): " + erroImplantacao),
                        "Erro de Conexão", JOptionPane.ERROR_MESSAGE);
                return;
            }

            if (u != null) {
                // Armazena a sessão global com o perfil do banco (1 = Administrador).
                // Usa o nome como está gravado no banco.
                SessaoUsuario.getInstancia().iniciarSessao(u.perfilAcesso, u.nome);

                this.dispose(); // Fecha o Login

                // ABRE A TELA MENU PRINCIPAL
                final int perfil = u.perfilAcesso;
                SwingUtilities.invokeLater(() -> {
                    // Primeiro acesso (empresa ainda não cadastrada): a primeira tela é o cadastro da empresa
                    if (perfil == 1 && implantacao.Implantacao.empresaPendente()) {
                        implantacao.DialogoPrimeiroAcesso.abrir(null);
                    }
                    try {
                        new TelaMenuPrincipal().setVisible(true);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                        JOptionPane.showMessageDialog(null, "Erro ao carregar TelaMenuPrincipal: " + ex.getMessage());
                    }
                });

            } else {
                JOptionPane.showMessageDialog(this, "Usuário ou senha inválidos, ou usuário inativo.",
                        "Erro de Acesso", JOptionPane.ERROR_MESSAGE);
                txtSenha.setText("");
                txtSenha.requestFocusInWindow();
            }
        } finally {
            java.util.Arrays.fill(senha, '\0'); // apaga a senha da memória
        }
    }

    /** Tamanho da fonte da tela de login. */
    private static final float FONTE = 12f;
    /** Raio dos cantos da janela. */
    private static final int RAIO = 18;
    private static final Color COR_BORDA = new Color(0xC8, 0xCE, 0xD3);

    /** Recorta a janela com cantos arredondados (se o Windows/Java permitir). */
    private void arredondar() {
        try {
            setShape(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), RAIO, RAIO));
        } catch (UnsupportedOperationException | IllegalComponentStateException semRecorte) {
            // sem suporte a janela recortada: fica retangular, com a borda
        }
    }

    /** Muda a fonte de tudo dentro do componente para o tamanho dado (mantendo negrito), menos os excluídos. */
    private static void fonte(Component c, float tamanho, Component... excluir) {
        for (Component x : excluir) if (x == c) return;
        Font f = c.getFont();
        if (f != null) c.setFont(f.deriveFont(tamanho));
        if (c instanceof Container) for (Component filho : ((Container) c).getComponents()) fonte(filho, tamanho, excluir);
    }

    /** Borda fina que acompanha os cantos arredondados. */
    private static final class BordaArredondada extends javax.swing.border.AbstractBorder {
        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(COR_BORDA);
            g.draw(new java.awt.geom.RoundRectangle2D.Double(x, y, w - 1, h - 1, RAIO, RAIO));
            g.dispose();
        }
        @Override public Insets getBorderInsets(Component c) { return new Insets(1, 1, 1, 1); }
    }

    private static final Color COR_TOPO = new Color(0x35, 0x4A, 0x5F);
    private static final Color COR_SUAVE = new Color(0x6A, 0x6D, 0x70);

    /** "Banco: servidor:porta/banco" (o caminho completo do configuracao.xml fica na dica). */
    private static String textoBanco() {
        try {
            if (util.Conexao.getArquivo() == null) return "Banco: configuracao.xml não encontrado";
            return "Banco: " + util.Conexao.getServidor() + ":" + util.Conexao.getPorta() + "/" + util.Conexao.getNomeBanco();
        } catch (Exception e) {
            return "Banco: não configurado";
        }
    }

    /** Recarrega a lista de usuários (depois da implantação aparece o ADMIN). */
    private void recarregarUsuarios() {
        try {
            java.util.List<String> nomes = AutorizacaoAdmin.listarUsuariosAtivos();
            if (nomes.isEmpty()) return;
            cbUsuario.removeAllItems();
            for (String nome : nomes) cbUsuario.addItem(nome);
            cbUsuario.setEditable(false);
            cbUsuario.setSelectedItem(implantacao.Implantacao.USUARIO_ADMIN);
        } catch (Exception ex) {
            System.err.println("[Login] Nao foi possivel recarregar os usuarios: " + ex.getMessage());
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            TelaLogin tela = new TelaLogin();
            tela.setVisible(true);
        });
    }
}